package com.sora.browser;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReference;

/** Pro download engine: direct file, HLS (non-DRM), pause/resume Range,
 *  MediaStore Downloads/Sora + Movies/Sora, persistent history, foreground service.
 *
 *  Accelerator (direct downloads only; HLS path unchanged apart from Wi-Fi queue):
 *  - File >= 4 MB and server proves Range support (206 to a bytes=0-0 probe, or
 *    Accept-Ranges: bytes) -> 4 parallel range chunks writing into one
 *    preallocated .part file via RandomAccessFile at their own offsets.
 *  - Progress/speed are AtomicLong/AtomicLongArray based; Item.done/speed are
 *    volatile snapshots for the UI/notification threads.
 *  - Per-chunk checkpoint (bytes done per chunk + total + ETag/Last-Modified)
 *    is persisted with the item list (commit() while chunking, ~1.6 s cadence,
 *    and on every pause/fail), so pause, app restart and process death resume
 *    each chunk from its own offset instead of restarting the file.
 *  - If a chunk request is answered 200/416 or with a wrong Content-Range
 *    (range rejected), the checkpoint is dropped and the download falls back
 *    to the original single-stream path from byte 0. Nothing from a 200 body
 *    is ever written at a chunk offset.
 *  - Wi-Fi-only queue: persisted toggle (isWifiOnly/setWifiOnly). While on and
 *    not on Wi-Fi/Ethernet, new/resumed downloads wait as ST_PAUSED with
 *    waitingWifi=true (existing UI shows Paused + Resume, no UI change needed)
 *    and auto-resume via a default-network callback + periodic recheck.
 *    Losing Wi-Fi mid-download parks the item in the same waiting state.
 *  - Duplicate guard: start() and finish auto-rename "name.ext" ->
 *    "name (1).ext" when the name is already used by another download item or
 *    an existing file in Downloads/Sora / Movies/Sora. isDuplicateName() /
 *    uniqueName() are public so a future UI can prompt instead. */
public class SoraDownloadEngine {
    public static final int ST_ACTIVE = 0, ST_PAUSED = 1, ST_DONE = 2, ST_FAILED = 3, ST_CANCELLED = 4;
    public static final String PREF_WIFI_ONLY = "sora_dl_wifi_only";
    /** Same "sora" SharedPreferences file MainActivity uses; UI toggle key. */
    public static final String PREF_ACCELERATOR = "dl_accelerator";
    public static final long PARALLEL_MIN_BYTES = 4L * 1024 * 1024;
    public static final int PARALLEL_CHUNKS = 4;
    static final String WAIT_MSG = "Wi-Fi ka wait kar raha hai — Wi-Fi aate hi khud shuru hoga";

    // runParallel outcomes
    private static final int R_READY = 0, R_PAUSED = 1, R_CANCELLED = 2, R_WAITING = 3,
            R_FAILED = 4, R_RANGE_REJECTED = 5, R_INCOMPLETE = 6;

    public static class Item {
        public String id, url, name, mime = "", referer = "", cookie = "", ua = "";
        public String uri = "";      // final MediaStore/file uri
        public String error = "";
        public volatile int status = ST_ACTIVE;
        public volatile long total = -1, done = 0;
        public long date = System.currentTimeMillis();
        public volatile long speed;           // bytes/sec transient
        public int segDone, segTotal; // HLS
        public boolean hls;
        /** True while parked in the Wi-Fi-only queue (status stays ST_PAUSED). */
        public volatile boolean waitingWifi;
        /** Parallel chunk count in use/last used: 0 = single stream/HLS, 4 = accelerator. */
        public volatile int chunks;
        volatile boolean pauseReq, cancelReq, wifiStopReq;
        volatile long[] ckpt;                 // bytes done per chunk, null = no checkpoint
        String etag = "", lastMod = "";       // validators for checkpoint resume
    }
    public interface Listener { void onChanged(); }
    public interface AnalyzeCb { void onResult(String kind, String finalUrl, String mime, long size, String name, String error); }
    // kind: direct | hls | html | error

    private static SoraDownloadEngine inst;
    public static synchronized SoraDownloadEngine get(Context c) {
        if (inst == null) inst = new SoraDownloadEngine(c.getApplicationContext());
        return inst;
    }
    private final Context ctx;
    private final SharedPreferences prefs;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final List<Item> items = new ArrayList<>();
    private final ConcurrentHashMap<String, Item> byId = new ConcurrentHashMap<>();
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Set<HttpURLConnection>> activeConns = new ConcurrentHashMap<>();
    private final AtomicLong idSeq = new AtomicLong();
    private final AtomicBoolean wifiRecheckScheduled = new AtomicBoolean();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Listener listener;
    private long lastNotify; private long lastServiceMs;

    private SoraDownloadEngine(Context c) {
        ctx = c; prefs = c.getSharedPreferences("sora", Context.MODE_PRIVATE);
        load();
        registerNetworkCallback();
        // Queue left over from a previous process: resume it if allowed now.
        main.postDelayed(this::resumeWaiting, 1200);
        if (waitingCount() > 0) scheduleWifiRecheck();
    }
    public void setListener(Listener l) { listener = l; }
    public synchronized List<Item> items() { return new ArrayList<>(items); }
    public int activeCount() { int n = 0; for (Item i : items()) if (i.status == ST_ACTIVE) n++; return n; }
    public int waitingCount() { int n = 0; for (Item i : items()) if (i.waitingWifi && i.status == ST_PAUSED) n++; return n; }

    // ---------- Wi-Fi-only queue ----------
    /** Accelerator toggle (default on). Off = always original single stream. */
    public boolean isAcceleratorEnabled() { return prefs.getBoolean(PREF_ACCELERATOR, true); }
    public void setAcceleratorEnabled(boolean on) {
        prefs.edit().putBoolean(PREF_ACCELERATOR, on).commit();
    }
    public boolean isWifiOnly() { return prefs.getBoolean(PREF_WIFI_ONLY, false); }
    public void setWifiOnly(boolean on) {
        prefs.edit().putBoolean(PREF_WIFI_ONLY, on).commit();
        if (on) {
            if (!isOnWifi()) wifiStopActive();
            if (waitingCount() > 0) scheduleWifiRecheck();
        } else {
            resumeWaiting();
        }
        persist(); notifyChanged(true);
    }
    /** Wi-Fi (or wired Ethernet — not metered mobile data) currently the default network. */
    public boolean isOnWifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network net = cm.getActiveNetwork();
            if (net == null) return false;
            NetworkCapabilities cap = cm.getNetworkCapabilities(net);
            return cap != null && (cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        } catch (Exception e) { return false; }
    }
    private boolean wifiBlocked() { return isWifiOnly() && !isOnWifi(); }

    private void registerNetworkCallback() {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) { onNetworkMaybeChanged(); }
                @Override public void onLost(Network network) { onNetworkMaybeChanged(); }
                @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    onNetworkMaybeChanged();
                }
            });
        } catch (Exception ignored) {}
    }
    private void onNetworkMaybeChanged() {
        if (!isWifiOnly()) return;
        // Let the default route settle before judging Wi-Fi vs mobile.
        main.postDelayed(() -> {
            if (!isWifiOnly()) return;
            if (isOnWifi()) resumeWaiting();
            else { wifiStopActive(); if (waitingCount() > 0) scheduleWifiRecheck(); }
        }, 600);
    }
    /** Park every active download in the Wi-Fi queue (mid-download Wi-Fi loss). */
    private void wifiStopActive() {
        boolean changed = false;
        for (Item it : items()) {
            if (it.status == ST_ACTIVE && !it.cancelReq) {
                it.waitingWifi = true; it.wifiStopReq = true; it.error = WAIT_MSG;
                disconnectConns(it); changed = true;
            }
        }
        if (changed) { persist(); notifyChanged(true); }
    }
    private void resumeWaiting() {
        boolean changed = false;
        for (Item it : items()) {
            if (!it.waitingWifi || it.status != ST_PAUSED) continue;
            if (wifiBlocked()) { scheduleWifiRecheck(); continue; }
            it.waitingWifi = false; it.wifiStopReq = false; it.pauseReq = false;
            it.cancelReq = false; it.error = ""; it.status = ST_ACTIVE;
            changed = true;
            pool.execute(() -> run(it));
        }
        if (changed) { persist(); notifyChanged(true); }
    }
    private void scheduleWifiRecheck() {
        if (!wifiRecheckScheduled.compareAndSet(false, true)) return;
        main.postDelayed(() -> {
            wifiRecheckScheduled.set(false);
            if (waitingCount() == 0) return;
            resumeWaiting();
            if (waitingCount() > 0) scheduleWifiRecheck();
        }, 15000);
    }
    /** Queue an item instead of running it. Returns true if queued. */
    private boolean queueIfWifiBlocked(Item it) {
        if (!wifiBlocked()) return false;
        it.status = ST_PAUSED; it.waitingWifi = true; it.wifiStopReq = true;
        it.error = WAIT_MSG; it.speed = 0;
        scheduleWifiRecheck();
        return true;
    }

    // ---------- connection registry (pause/cancel can unblock a stuck read) ----------
    private void registerConn(Item it, HttpURLConnection con) {
        if (it == null || it.id == null || con == null) return;
        activeConns.computeIfAbsent(it.id, k -> Collections.newSetFromMap(new ConcurrentHashMap<>())).add(con);
    }
    private void unregisterConn(Item it, HttpURLConnection con) {
        if (it == null || it.id == null || con == null) return;
        Set<HttpURLConnection> s = activeConns.get(it.id);
        if (s != null) { s.remove(con); if (s.isEmpty()) activeConns.remove(it.id, s); }
    }
    private void disconnectConns(Item it) {
        if (it == null || it.id == null) return;
        Set<HttpURLConnection> s = activeConns.get(it.id);
        if (s == null) return;
        for (HttpURLConnection con : new ArrayList<>(s)) {
            try { con.disconnect(); } catch (Exception ignored) {}
        }
    }

    private void load() {
        try {
            JSONArray a = new JSONArray(prefs.getString("sora_dl_items", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i); Item it = new Item();
                it.id = o.optString("id"); it.url = o.optString("url"); it.name = o.optString("name");
                it.mime = o.optString("mime"); it.uri = o.optString("uri"); it.error = o.optString("error");
                it.referer = o.optString("referer"); it.cookie = o.optString("cookie"); it.ua = o.optString("ua");
                it.status = o.optInt("status", ST_FAILED); it.total = o.optLong("total", -1);
                it.done = o.optLong("done", 0); it.date = o.optLong("date", 0);
                it.segDone = o.optInt("segDone", 0); it.segTotal = o.optInt("segTotal", 0);
                it.hls = o.optBoolean("hls", false);
                it.waitingWifi = o.optBoolean("waitingWifi", false);
                it.chunks = o.optInt("chunks", 0);
                it.etag = o.optString("etag", ""); it.lastMod = o.optString("lastMod", "");
                JSONArray ck = o.optJSONArray("ckpt");
                if (ck != null && ck.length() == PARALLEL_CHUNKS) {
                    long[] arr = new long[PARALLEL_CHUNKS];
                    for (int j = 0; j < PARALLEL_CHUNKS; j++) arr[j] = ck.optLong(j, 0);
                    it.ckpt = arr;
                }
                if (it.status == ST_ACTIVE) it.status = ST_PAUSED; // app restart: resume ready
                if (it.waitingWifi && it.status != ST_DONE) it.status = ST_PAUSED;
                items.add(it); byId.put(it.id, it);
            }
        } catch (Exception ignored) {}
    }
    private void persist() { persistInternal(false); }
    /** commit() variant for chunk checkpoints: survives process death. Worker threads only. */
    private void persistSync() { persistInternal(true); }
    private synchronized void persistInternal(boolean sync) {
        try {
            JSONArray a = new JSONArray();
            for (Item it : items) {
                JSONObject o = new JSONObject();
                o.put("id", it.id); o.put("url", it.url); o.put("name", it.name); o.put("mime", it.mime);
                o.put("uri", it.uri); o.put("error", it.error); o.put("referer", it.referer);
                o.put("cookie", it.cookie); o.put("ua", it.ua); o.put("status", it.status);
                o.put("total", it.total); o.put("done", it.done); o.put("date", it.date);
                o.put("segDone", it.segDone); o.put("segTotal", it.segTotal); o.put("hls", it.hls);
                o.put("waitingWifi", it.waitingWifi); o.put("chunks", it.chunks);
                o.put("etag", it.etag); o.put("lastMod", it.lastMod);
                long[] ck = it.ckpt;
                if (ck != null) {
                    JSONArray ca = new JSONArray();
                    for (long v : ck) ca.put(v);
                    o.put("ckpt", ca);
                }
                a.put(o);
            }
            SharedPreferences.Editor e = prefs.edit().putString("sora_dl_items", a.toString());
            if (sync) e.commit(); else e.apply();
        } catch (Exception ignored) {}
    }
    private void notifyChanged(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastNotify < 400) return;
        lastNotify = now;
        main.post(() -> { if (listener != null) try { listener.onChanged(); } catch (Exception ignored) {} });
        try {
            Intent i = new Intent(ctx, SoraDownloadService.class);
            if (activeCount() > 0) {
                if (!force && now - lastServiceMs < 900) return; // notification ~1s update
                lastServiceMs = now;
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
            } else ctx.stopService(i);
        } catch (Exception ignored) {}
    }

    // ---------- Analyze ----------
    public void analyze(String rawUrl, String referer, AnalyzeCb cb) {
        pool.execute(() -> {
            String url = rawUrl == null ? "" : rawUrl.trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
            HttpURLConnection con = null;
            try {
                con = open(url, referer, null, null);
                con.setRequestMethod("HEAD");
                int code = con.getResponseCode();
                if (code == 405 || code == 403 || code >= 400) { // ranged GET fallback
                    con.disconnect();
                    con = open(url, referer, null, null);
                    con.setRequestProperty("Range", "bytes=0-1");
                    code = con.getResponseCode();
                }
                String finalUrl = con.getURL().toString();
                String mime = con.getContentType() != null ? con.getContentType().split(";")[0].trim().toLowerCase(Locale.US) : "";
                long size = -1;
                String cr = con.getHeaderField("Content-Range");
                if (cr != null && cr.contains("/")) try { size = Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1).trim()); } catch (Exception ignored) {}
                if (size < 0) size = con.getContentLengthLong();
                String disp = con.getHeaderField("Content-Disposition");
                String name = URLUtil.guessFileName(finalUrl, disp, mime);
                String low = finalUrl.toLowerCase(Locale.US);
                String path = low.split("\\?")[0];
                boolean hls = path.endsWith(".m3u8") || mime.contains("mpegurl") || mime.contains("x-mpegurl");
                boolean direct = hls || mime.startsWith("video/") || mime.startsWith("audio/") || mime.startsWith("image/")
                        || mime.equals("application/octet-stream") || mime.equals("application/pdf")
                        || mime.equals("application/zip") || mime.contains("android.package")
                        || path.matches(".*\\.(mp4|mkv|webm|mov|mp3|m4a|zip|pdf|apk|jpg|jpeg|png|gif|ts)$")
                        || (disp != null && disp.toLowerCase(Locale.US).contains("attachment"));
                boolean html = mime.contains("text/html") || mime.contains("application/xhtml");
                final String kind = hls ? "hls" : direct ? "direct" : html ? "html" : "html";
                final String fu = finalUrl, fm = mime, fn = name; final long fs = size;
                main.post(() -> cb.onResult(kind, fu, fm, fs, fn, null));
            } catch (Exception e) {
                String eu=url; main.post(() -> cb.onResult("error", eu, "", -1, "", "Link khul nahi paya — net ya link check karo"));
            } finally { if (con != null) try { con.disconnect(); } catch (Exception ignored) {} }
        });
    }

    private HttpURLConnection open(String url, String referer, String cookie, String ua) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15000); con.setReadTimeout(30000);
        con.setInstanceFollowRedirects(true);
        con.setRequestProperty("User-Agent", ua != null && !ua.isEmpty() ? ua
                : "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36");
        if (referer != null && !referer.isEmpty()) con.setRequestProperty("Referer", referer);
        String ck = cookie;
        if (ck == null || ck.isEmpty()) try { ck = CookieManager.getInstance().getCookie(url); } catch (Exception ignored) {}
        if (ck != null && !ck.isEmpty()) con.setRequestProperty("Cookie", ck);
        return con;
    }

    // ---------- Duplicate guard ----------
    /** True if this file name is already taken by another download or an
     *  existing file in Downloads/Sora / Movies/Sora. UI can prompt with this;
     *  start()/finish auto-rename via uniqueName() when no prompt happens. */
    public boolean isDuplicateName(String name) {
        return name != null && !uniqueName(name, null).equals(name);
    }
    /** "name.ext" -> "name (1).ext", "name (2).ext", ... until free. */
    public String uniqueName(String name, Item exclude) {
        String base = sanitizeName(name);
        String candidate = base;
        for (int n = 1; n <= 999; n++) {
            if (!nameTaken(candidate, exclude)) return candidate;
            candidate = withSuffix(base, n);
        }
        return withSuffix(base, (int) (System.currentTimeMillis() % 100000));
    }
    private String withSuffix(String name, int n) {
        int dot = name.lastIndexOf('.');
        if (dot > 0) return name.substring(0, dot) + " (" + n + ")" + name.substring(dot);
        return name + " (" + n + ")";
    }
    private String sanitizeName(String name) {
        String s = name == null ? "" : name.trim().replaceAll("[/\\\\:*?\"<>|]", "_");
        while (s.startsWith(".")) s = s.substring(1);
        return s.isEmpty() ? "download.bin" : s;
    }
    private boolean nameTaken(String candidate, Item exclude) {
        for (Item it : items()) {
            if (it == exclude || it.status == ST_CANCELLED) continue;
            if (candidate.equalsIgnoreCase(it.name)) return true;
        }
        return existsInSoraFolders(candidate);
    }
    private boolean existsInSoraFolders(String name) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                Uri[] colls = {
                        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)};
                for (Uri coll : colls) {
                    Cursor c = null;
                    try {
                        c = ctx.getContentResolver().query(coll,
                                new String[]{MediaStore.MediaColumns.RELATIVE_PATH},
                                MediaStore.MediaColumns.DISPLAY_NAME + "=?", new String[]{name}, null);
                        if (c != null) {
                            while (c.moveToNext()) {
                                String rel = c.getString(0);
                                if (rel != null && rel.replace('\\', '/').contains("Sora")) return true;
                            }
                        }
                    } catch (Exception ignored) {
                    } finally { if (c != null) try { c.close(); } catch (Exception ignored) {} }
                }
                return false;
            }
            File dl = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "Sora/" + name);
            File mv = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_MOVIES), "Sora/" + name);
            return dl.exists() || mv.exists();
        } catch (Exception e) { return false; }
    }

    // ---------- Start / control ----------
    public Item start(String url, String name, String mime, String referer, String cookie, String ua) {
        Item it = new Item();
        it.id = "d" + System.currentTimeMillis() + "_" + idSeq.incrementAndGet();
        it.url = url; it.referer = referer != null ? referer : "";
        it.cookie = cookie != null ? cookie : ""; it.ua = ua != null ? ua : "";
        it.mime = mime != null ? mime : "";
        it.hls = url.toLowerCase(Locale.US).split("\\?")[0].endsWith(".m3u8") || it.mime.contains("mpegurl");
        String wanted = (name != null && !name.isEmpty()) ? name : URLUtil.guessFileName(url, null, mime);
        wanted = sanitizeName(wanted);
        if (it.hls && !wanted.toLowerCase(Locale.US).endsWith(".ts") && !wanted.toLowerCase(Locale.US).endsWith(".mp4"))
            wanted = wanted.replaceAll("\\.[^.]+$", "") + ".ts";
        it.name = uniqueName(wanted, null); // duplicate guard: auto-rename
        synchronized (this) {
            // Two starts racing with the same name: re-check against items under lock.
            for (int n = 1; nameTakenByItem(it.name, it); n++) it.name = withSuffix(wanted, n);
            items.add(0, it); byId.put(it.id, it);
        }
        if (queueIfWifiBlocked(it)) { persist(); notifyChanged(true); return it; }
        it.status = ST_ACTIVE;
        persist(); notifyChanged(true);
        pool.execute(() -> run(it));
        return it;
    }
    private boolean nameTakenByItem(String candidate, Item exclude) {
        for (Item other : items) {
            if (other == exclude || other.status == ST_CANCELLED) continue;
            if (candidate.equalsIgnoreCase(other.name)) return true;
        }
        return false;
    }
    public void pause(Item it) {
        it.pauseReq = true;
        boolean wasWaiting = it.waitingWifi;
        it.waitingWifi = false; it.wifiStopReq = false; // user pause beats the Wi-Fi queue
        disconnectConns(it); // unblock a stuck read now, not at read-timeout
        if (!running.contains(it.id)) {
            if (it.status == ST_ACTIVE || wasWaiting) {
                it.status = ST_PAUSED; if (wasWaiting) it.error = "";
                persist(); notifyChanged(true);
            }
        }
    }
    public void cancel(Item it) {
        it.cancelReq = true; it.pauseReq = false; it.waitingWifi = false; it.wifiStopReq = false;
        disconnectConns(it);
        if (!running.contains(it.id) && it.status != ST_DONE) {
            it.status = ST_CANCELLED; it.error = "Cancel ho gaya"; it.speed = 0;
            it.ckpt = null; it.chunks = 0;
            pool.execute(() -> { try { File f = partFile(it); if (f.exists()) f.delete(); } catch (Exception ignored) {} });
            persist(); notifyChanged(true);
        }
    }
    public void resume(Item it) {
        if (it.status == ST_ACTIVE || it.status == ST_DONE || running.contains(it.id)) return;
        it.pauseReq = false; it.cancelReq = false; it.wifiStopReq = false; it.error = "";
        if (queueIfWifiBlocked(it)) { persist(); notifyChanged(true); return; }
        it.waitingWifi = false; it.status = ST_ACTIVE;
        persist(); notifyChanged(true);
        pool.execute(() -> run(it));
    }
    public void retry(Item it) { resume(it); }
    public void delete(Item it) {
        it.cancelReq = true; it.waitingWifi = false; it.wifiStopReq = false;
        disconnectConns(it);
        boolean wasRunning = running.contains(it.id);
        synchronized (this) { items.remove(it); byId.remove(it.id); }
        pool.execute(() -> {
            // If a worker is still running, its cancel path deletes the .part;
            // deleting under it here could race the checkpoint/final write.
            if (!wasRunning) try { File f = partFile(it); if (f.exists()) f.delete(); } catch (Exception ignored) {}
            try {
                if (it.uri != null && it.uri.startsWith("content://"))
                    ctx.getContentResolver().delete(Uri.parse(it.uri), null, null);
                else if (it.uri != null && it.uri.startsWith("file://")) new File(Uri.parse(it.uri).getPath()).delete();
            } catch (Exception ignored) {}
        });
        persist(); notifyChanged(true);
    }

    private File partFile(Item it) {
        File dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = ctx.getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, it.id + ".part");
    }

    private void run(Item it) {
        if (!running.add(it.id)) return; // double resume/start guard
        try {
            if (it.cancelReq) {
                it.status = ST_CANCELLED; it.error = "Cancel ho gaya";
                try { File f = partFile(it); if (f.exists()) f.delete(); } catch (Exception ignored) {}
                it.ckpt = null; it.chunks = 0;
            } else if (it.pauseReq) {
                it.status = ST_PAUSED;
            } else if (queueIfWifiBlocked(it)) {
                // parked; network callback / recheck will resume it
            } else {
                it.status = ST_ACTIVE; it.waitingWifi = false; it.wifiStopReq = false;
                if (it.hls) runHls(it); else runDirect(it);
            }
        } catch (Exception e) {
            if (it.cancelReq) { it.status = ST_CANCELLED; it.error = "Cancel ho gaya"; }
            else if (it.waitingWifi || it.wifiStopReq) { it.status = ST_PAUSED; it.waitingWifi = true; it.error = WAIT_MSG; }
            else if (it.pauseReq) { it.status = ST_PAUSED; }
            else { it.status = ST_FAILED; it.error = it.error.isEmpty() ? "Download fail — dobara try karo" : it.error; }
        } finally {
            running.remove(it.id);
            it.speed = 0;
            if (it.status == ST_DONE) it.waitingWifi = false;
            persist(); notifyChanged(true);
            if (it.waitingWifi) scheduleWifiRecheck();
        }
    }

    // ---------- Direct download: probe -> parallel chunks or single stream ----------
    private static class Probe {
        HttpURLConnection con; int code; long total = -1;
        boolean acceptRanges; String etag = "", lastMod = "", mime = "";
    }
    /** One-byte ranged GET: proves Range support (206) and learns total size
     *  without downloading the file. Caller owns probe.con. */
    private Probe probe(Item it) throws Exception {
        Probe p = new Probe();
        p.con = open(it.url, it.referer, it.cookie, it.ua);
        registerConn(it, p.con);
        p.con.setRequestProperty("Range", "bytes=0-0");
        p.code = p.con.getResponseCode();
        String ar = p.con.getHeaderField("Accept-Ranges");
        p.acceptRanges = ar != null && ar.trim().equalsIgnoreCase("bytes");
        String cr = p.con.getHeaderField("Content-Range");
        if (cr != null && cr.contains("/")) {
            try { p.total = Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1).trim()); }
            catch (Exception ignored) { p.total = -1; }
        }
        if (p.total < 0 && p.code == 200) p.total = p.con.getContentLengthLong();
        String et = p.con.getHeaderField("ETag"); if (et != null) p.etag = et.trim();
        String lm = p.con.getHeaderField("Last-Modified"); if (lm != null) p.lastMod = lm.trim();
        String ct = p.con.getContentType();
        if (ct != null) p.mime = ct.split(";")[0].trim();
        return p;
    }
    private void closeProbe(Item it, Probe p) {
        if (p == null || p.con == null) return;
        unregisterConn(it, p.con);
        try { p.con.disconnect(); } catch (Exception ignored) {}
        p.con = null;
    }
    private static long chunkLen(long total) { return (total + PARALLEL_CHUNKS - 1) / PARALLEL_CHUNKS; }
    private static long chunkSize(long total, int i) {
        long start = i * chunkLen(total);
        return Math.max(0, Math.min(total, start + chunkLen(total)) - start);
    }
    /** Checkpoint is only trusted if the preallocated .part is exactly total
     *  bytes and every chunk offset is inside its own range. */
    private boolean validCheckpoint(Item it, File part) {
        long[] ck = it.ckpt;
        if (ck == null) return false;
        boolean ok = ck.length == PARALLEL_CHUNKS && it.total >= PARALLEL_MIN_BYTES
                && part.exists() && part.length() == it.total;
        long sum = 0;
        if (ok) {
            for (int i = 0; i < PARALLEL_CHUNKS; i++) {
                if (ck[i] < 0 || ck[i] > chunkSize(it.total, i)) { ok = false; break; }
                sum += ck[i];
            }
            if (sum > it.total) ok = false;
        }
        if (!ok) {
            // Preallocated file without a trustworthy checkpoint is mostly
            // zeros — never present it as downloaded bytes.
            it.ckpt = null; it.chunks = 0;
            if (part.exists() && it.total > 0 && part.length() == it.total) part.delete();
        }
        return ok;
    }
    /** Bytes [0, prefix) guaranteed present: full leading chunks + partial next. */
    private long contiguousPrefix(Item it) {
        long[] ck = it.ckpt;
        if (ck == null) return 0;
        long prefix = 0;
        for (int i = 0; i < PARALLEL_CHUNKS; i++) {
            prefix += ck[i];
            if (ck[i] < chunkSize(it.total, i)) break;
        }
        return Math.min(prefix, it.total);
    }
    /** Drop chunk layout, keep contiguous prefix bytes for single-stream resume. */
    private long collapseCheckpoint(Item it, File part) {
        long prefix = contiguousPrefix(it);
        clearCheckpoint(it, part, false);
        try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
            raf.setLength(prefix);
        } catch (Exception ignored) {}
        it.done = prefix;
        return prefix;
    }
    private void clearCheckpoint(Item it, File part, boolean truncate) {
        it.ckpt = null; it.chunks = 0;
        if (truncate) {
            try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) { raf.setLength(0); }
            catch (Exception ignored) { try { part.delete(); } catch (Exception ignored2) {} }
        }
    }
    /** Build a checkpoint, converting a legacy contiguous .part prefix
     *  (old single-stream resume) into per-chunk offsets, then preallocate. */
    private void initCheckpoint(Item it, File part, long legacyHave) throws Exception {
        long cl = chunkLen(it.total);
        long[] ck = new long[PARALLEL_CHUNKS];
        long sum = 0;
        for (int i = 0; i < PARALLEL_CHUNKS; i++) {
            ck[i] = Math.max(0, Math.min(chunkSize(it.total, i), legacyHave - i * cl));
            sum += ck[i];
        }
        try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
            if (raf.length() != it.total) raf.setLength(it.total);
        }
        it.ckpt = ck; it.chunks = PARALLEL_CHUNKS; it.done = sum;
        persistSync();
    }

    private void runDirect(Item it) throws Exception {
        File part = partFile(it);
        boolean hasCkpt = validCheckpoint(it, part);
        long legacyHave = hasCkpt ? 0 : (part.exists() ? part.length() : 0);
        if (!hasCkpt && legacyHave > 0 && it.total > 0 && legacyHave >= it.total) {
            it.done = legacyHave; finishToMediaStore(it, part); return; // already complete on disk
        }
        if (!hasCkpt && it.total > 0 && it.total < PARALLEL_MIN_BYTES) {
            runSingle(it, part, legacyHave, null, 0); return; // known small: no probe needed
        }
        if (!isAcceleratorEnabled()) {
            // Toggle off: original single stream, no probe. A checkpoint from
            // when it was on collapses to its contiguous prefix and resumes
            // single-stream from there instead of throwing all progress away.
            if (hasCkpt) {
                runSingle(it, part, collapseCheckpoint(it, part), null, 0);
            } else {
                runSingle(it, part, legacyHave, null, 0);
            }
            return;
        }
        Probe p;
        try {
            p = probe(it);
        } catch (Exception e) {
            if (it.cancelReq || it.pauseReq || it.waitingWifi) { applyStopState(it, part); return; }
            if (hasCkpt || legacyHave > 0) {
                it.status = ST_PAUSED; it.error = "Connection toota — Resume dabao";
                persistSync(); return;
            }
            throw e;
        }
        if (it.cancelReq || it.pauseReq || it.waitingWifi) { closeProbe(it, p); applyStopState(it, part); return; }
        if (p.code < 200 || p.code >= 300) {
            // Server may reject Range specifically; plain single GET gets its
            // chance. Checkpoint is kept until that GET actually writes: if it
            // also fails (e.g. expired signed URL), chunk progress survives
            // for Retry instead of being thrown away here.
            closeProbe(it, p);
            runSingle(it, part, hasCkpt ? 0 : legacyHave, null, 0);
            return;
        }
        if (!p.mime.isEmpty() && it.mime.isEmpty()) it.mime = p.mime;
        boolean changed = hasCkpt && ((p.total > 0 && p.total != it.total)
                || (!p.etag.isEmpty() && !it.etag.isEmpty() && !p.etag.equals(it.etag))
                || (p.etag.isEmpty() && !p.lastMod.isEmpty() && !it.lastMod.isEmpty()
                    && !p.lastMod.equals(it.lastMod)));
        if (changed) { // file changed on server: checkpoint bytes are stale
            clearCheckpoint(it, part, true); hasCkpt = false; legacyHave = 0;
        }
        if (p.total > 0) it.total = p.total;
        if (!p.etag.isEmpty()) it.etag = p.etag;
        if (!p.lastMod.isEmpty()) it.lastMod = p.lastMod;

        boolean canParallel = isAcceleratorEnabled()
                && p.total >= PARALLEL_MIN_BYTES && (p.code == 206 || p.acceptRanges);
        if (canParallel) {
            closeProbe(it, p);
            if (!hasCkpt) initCheckpoint(it, part, legacyHave);
            int r = runParallel(it, part);
            if (r == R_READY) { finishToMediaStore(it, part); return; }
            if (r == R_RANGE_REJECTED) {
                // Honest fallback: discard chunk layout, single stream from 0.
                clearCheckpoint(it, part, true);
                it.done = 0; it.error = "";
                runSingle(it, part, 0, null, 0);
            }
            return; // paused/waiting/cancelled/failed/incomplete already set
        }
        // Single stream. Reuse the probe body when it is a full 200 from byte 0.
        if (p.code == 200 && legacyHave == 0 && !hasCkpt) {
            HttpURLConnection con = p.con; p.con = null; // ownership moves to runSingle
            runSingle(it, part, 0, con, 200);
        } else {
            closeProbe(it, p);
            // Ranges gone / file shrank below threshold: salvage the
            // contiguous prefix, resume the rest single-stream.
            runSingle(it, part, hasCkpt ? collapseCheckpoint(it, part) : legacyHave, null, 0);
        }
    }
    private void applyStopState(Item it, File part) {
        if (it.cancelReq) {
            part.delete(); it.ckpt = null; it.chunks = 0;
            it.status = ST_CANCELLED; it.error = "Cancel ho gaya";
        } else if (it.waitingWifi || it.wifiStopReq) {
            it.status = ST_PAUSED; it.waitingWifi = true; it.error = WAIT_MSG;
        } else {
            it.status = ST_PAUSED;
        }
        persistSync();
    }

    /** 4 parallel range chunks into the preallocated .part. Returns R_* and
     *  sets item status/error for every outcome except R_READY/R_RANGE_REJECTED. */
    private int runParallel(Item it, File part) {
        final long total = it.total;
        final long cl = chunkLen(total);
        final AtomicLongArray chunkDone = new AtomicLongArray(PARALLEL_CHUNKS);
        long initial = 0;
        for (int i = 0; i < PARALLEL_CHUNKS; i++) {
            chunkDone.set(i, it.ckpt != null ? it.ckpt[i] : 0);
            initial += chunkDone.get(i);
        }
        final AtomicLong doneBytes = new AtomicLong(initial);
        final AtomicBoolean rangeRejected = new AtomicBoolean();
        final AtomicBoolean failed = new AtomicBoolean();
        final AtomicBoolean incomplete = new AtomicBoolean();
        final AtomicReference<String> failMsg = new AtomicReference<>("");
        it.done = initial; it.chunks = PARALLEL_CHUNKS;

        ExecutorService exec = Executors.newFixedThreadPool(PARALLEL_CHUNKS);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < PARALLEL_CHUNKS; i++) {
            final int idx = i;
            futures.add(exec.submit(() -> chunkWorker(it, part, idx, total, cl,
                    chunkDone, doneBytes, rangeRejected, failed, incomplete, failMsg)));
        }
        // Monitor: atomic progress -> volatile UI snapshot, speed, checkpoint
        // persistence, Wi-Fi-loss parking. Workers only touch atomics.
        long lastT = System.currentTimeMillis(), lastB = initial, lastPersist = lastT;
        try {
            while (true) {
                boolean allDone = true;
                for (Future<?> f : futures) if (!f.isDone()) { allDone = false; break; }
                if (allDone) break;
                Thread.sleep(400);
                long now = System.currentTimeMillis();
                it.done = doneBytes.get();
                if (now - lastT >= 700) {
                    it.speed = Math.max(0, (it.done - lastB) * 1000 / Math.max(1, now - lastT));
                    lastT = now; lastB = it.done;
                }
                if (!it.waitingWifi && wifiBlocked()) {
                    it.waitingWifi = true; it.wifiStopReq = true; it.error = WAIT_MSG;
                    disconnectConns(it);
                }
                if (now - lastPersist >= 1600) {
                    lastPersist = now;
                    snapshotCheckpoint(it, chunkDone);
                    persistSync();
                }
                notifyChanged(false);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            disconnectConns(it);
        } finally {
            exec.shutdown();
        }
        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ignored) {}
        }
        snapshotCheckpoint(it, chunkDone);
        it.done = doneBytes.get(); it.speed = 0;

        if (it.cancelReq) {
            part.delete(); it.ckpt = null; it.chunks = 0;
            it.status = ST_CANCELLED; it.error = "Cancel ho gaya";
            persistSync(); return R_CANCELLED;
        }
        if (doneBytes.get() >= total) { persistSync(); return R_READY; }
        if (it.waitingWifi || it.wifiStopReq) {
            it.status = ST_PAUSED; it.waitingWifi = true; it.error = WAIT_MSG;
            persistSync(); return R_WAITING;
        }
        if (it.pauseReq) {
            it.status = ST_PAUSED; it.error = "";
            persistSync(); return R_PAUSED;
        }
        if (rangeRejected.get()) return R_RANGE_REJECTED;
        if (failed.get()) {
            it.status = ST_FAILED;
            it.error = failMsg.get().isEmpty() ? "Download fail — dobara try karo" : failMsg.get();
            persistSync(); return R_FAILED;
        }
        it.status = ST_PAUSED; it.error = "Connection toota — Resume dabao";
        persistSync(); return R_INCOMPLETE;
    }
    private void snapshotCheckpoint(Item it, AtomicLongArray chunkDone) {
        long[] ck = new long[PARALLEL_CHUNKS];
        for (int i = 0; i < PARALLEL_CHUNKS; i++) ck[i] = chunkDone.get(i);
        it.ckpt = ck;
    }
    private boolean chunkAbort(Item it, AtomicBoolean rangeRejected,
                               AtomicBoolean failed, AtomicBoolean incomplete) {
        return it.cancelReq || it.pauseReq || it.waitingWifi || it.wifiStopReq
                || rangeRejected.get() || failed.get() || incomplete.get();
    }
    private void chunkWorker(Item it, File part, int idx, long total, long cl,
                             AtomicLongArray chunkDone, AtomicLong doneBytes,
                             AtomicBoolean rangeRejected, AtomicBoolean failed,
                             AtomicBoolean incomplete, AtomicReference<String> failMsg) {
        long start = idx * cl;
        long end = Math.min(total, start + cl) - 1;
        long size = end - start + 1;
        if (size <= 0 || chunkDone.get(idx) >= size) return;
        int attempts = 0;
        while (attempts < 3) {
            if (chunkAbort(it, rangeRejected, failed, incomplete)) return;
            HttpURLConnection con = null;
            InputStream in = null;
            RandomAccessFile raf = null;
            try {
                long from = start + chunkDone.get(idx);
                con = open(it.url, it.referer, it.cookie, it.ua);
                registerConn(it, con);
                con.setReadTimeout(20000);
                con.setRequestProperty("Range", "bytes=" + from + "-" + end);
                int code = con.getResponseCode();
                if (code == 200 || code == 416) {
                    // Range rejected: never write a full body at a chunk offset.
                    rangeRejected.set(true); disconnectConns(it); return;
                }
                if (code == 403 || code == 404 || code == 410) {
                    failed.set(true); failMsg.set("Server ne mana kiya (" + code + ")");
                    disconnectConns(it); return;
                }
                if (code != 206) throw new IOException("http " + code); // 408/429/5xx: retry
                String cr = con.getHeaderField("Content-Range");
                if (cr != null) {
                    long crStart = parseContentRangeStart(cr);
                    if (crStart >= 0 && crStart != from) {
                        rangeRejected.set(true); disconnectConns(it); return;
                    }
                }
                raf = new RandomAccessFile(part, "rw");
                raf.seek(from);
                in = con.getInputStream();
                byte[] buf = new byte[65536];
                long remaining = end - from + 1;
                while (remaining > 0) {
                    if (chunkAbort(it, rangeRejected, failed, incomplete)) return;
                    int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n < 0) break;
                    raf.write(buf, 0, n);
                    chunkDone.addAndGet(idx, n);
                    doneBytes.addAndGet(n);
                    remaining -= n;
                }
                if (remaining == 0) return;
                if (chunkAbort(it, rangeRejected, failed, incomplete)) return;
                throw new IOException("eof early");
            } catch (Exception e) {
                if (chunkAbort(it, rangeRejected, failed, incomplete)) return;
                attempts++;
                if (attempts >= 3) {
                    incomplete.set(true); disconnectConns(it); return;
                }
                try { Thread.sleep(500L * attempts); }
                catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
            } finally {
                if (raf != null) try { raf.close(); } catch (Exception ignored) {}
                if (in != null) try { in.close(); } catch (Exception ignored) {}
                if (con != null) {
                    unregisterConn(it, con);
                    try { con.disconnect(); } catch (Exception ignored) {}
                }
            }
        }
    }
    private long parseContentRangeStart(String cr) {
        try {
            // "bytes 123-456/789"
            String s = cr.trim().toLowerCase(Locale.US);
            if (!s.startsWith("bytes")) return -1;
            s = s.substring(5).trim();
            int dash = s.indexOf('-');
            if (dash <= 0) return -1;
            return Long.parseLong(s.substring(0, dash).trim());
        } catch (Exception e) { return -1; }
    }

    /** Original single-stream path (also the range-rejected fallback).
     *  existingCon: an already-open 200 response to reuse, or null. */
    private void runSingle(Item it, File part, long have,
                           HttpURLConnection existingCon, int existingCode) throws Exception {
        HttpURLConnection con = existingCon;
        int code = existingCode;
        if (con == null) {
            con = open(it.url, it.referer, it.cookie, it.ua);
            registerConn(it, con);
            if (have > 0) con.setRequestProperty("Range", "bytes=" + have + "-");
            code = con.getResponseCode();
            if (code == 416) {
                have = 0; part.delete();
                unregisterConn(it, con); con.disconnect();
                con = open(it.url, it.referer, it.cookie, it.ua);
                registerConn(it, con);
                code = con.getResponseCode();
            }
        }
        try {
            if (code < 200 || code >= 300) { it.error = "Server ne mana kiya (" + code + ")"; throw new Exception("http " + code); }
            boolean append = have > 0 && code == 206;
            if (!append) have = 0;
            long len = con.getContentLengthLong();
            if (len > 0) it.total = have + len;
            else if (code != 206) it.total = -1;
            String ct = con.getContentType();
            if (ct != null && it.mime.isEmpty()) it.mime = ct.split(";")[0].trim();
            String et = con.getHeaderField("ETag"); if (et != null) it.etag = et.trim();
            String lm = con.getHeaderField("Last-Modified"); if (lm != null) it.lastMod = lm.trim();
            it.done = have; it.chunks = 0;
            InputStream in = con.getInputStream();
            OutputStream out = new FileOutputStream(part, append);
            byte[] buf = new byte[65536]; int n; long lastT = System.currentTimeMillis(); long lastB = it.done;
            try {
                while ((n = in.read(buf)) > 0) {
                    if (it.cancelReq || it.pauseReq || it.waitingWifi) break;
                    out.write(buf, 0, n); it.done += n;
                    long now = System.currentTimeMillis();
                    if (now - lastT >= 700) {
                        it.speed = (it.done - lastB) * 1000 / Math.max(1, now - lastT);
                        lastT = now; lastB = it.done; persist(); notifyChanged(false);
                        if (wifiBlocked()) {
                            it.waitingWifi = true; it.wifiStopReq = true; it.error = WAIT_MSG;
                            break;
                        }
                    }
                }
            } finally { try { out.close(); } catch (Exception ignored) {} try { in.close(); } catch (Exception ignored) {} }
        } catch (Exception e) {
            if (it.cancelReq || it.pauseReq || it.waitingWifi) { applyStopState(it, part); return; }
            throw e;
        } finally {
            unregisterConn(it, con);
            try { con.disconnect(); } catch (Exception ignored) {}
        }
        if (it.cancelReq) { part.delete(); it.status = ST_CANCELLED; it.error = "Cancel ho gaya"; return; }
        if (it.total > 0 && it.done >= it.total) { finishToMediaStore(it, part); return; }
        if (it.waitingWifi || it.wifiStopReq) {
            it.status = ST_PAUSED; it.waitingWifi = true; it.error = WAIT_MSG; return;
        }
        if (it.pauseReq) { it.status = ST_PAUSED; return; }
        if (it.total > 0 && it.done < it.total) { it.status = ST_PAUSED; it.error = "Connection toota — Resume dabao"; return; }
        finishToMediaStore(it, part);
    }

    // ---------- HLS ----------
    private String fetchText(String url, Item it) throws Exception {
        HttpURLConnection con = open(url, it.referer, it.cookie, it.ua);
        registerConn(it, con);
        try {
            if (con.getResponseCode() >= 300) throw new Exception("http");
            InputStream in = con.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) bos.write(b, 0, n);
            in.close();
            return bos.toString("UTF-8");
        } finally { unregisterConn(it, con); con.disconnect(); }
    }
    /** Variants list for quality picker: [label, url]. Empty = single media playlist. */
    public void hlsVariants(String url, String referer, java.util.function.Consumer<List<String[]>> cb) {
        pool.execute(() -> {
            List<String[]> out = new ArrayList<>();
            try {
                Item tmp = new Item(); tmp.referer = referer != null ? referer : "";
                String text = fetchText(url, tmp);
                String[] lines = text.split("\n");
                for (int i = 0; i < lines.length; i++) {
                    String l = lines[i].trim();
                    if (l.startsWith("#EXT-X-STREAM-INF")) {
                        String res = "Auto";
                        java.util.regex.Matcher m = java.util.regex.Pattern.compile("RESOLUTION=(\\d+x\\d+)").matcher(l);
                        if (m.find()) res = m.group(1).split("x")[1] + "p";
                        java.util.regex.Matcher bw = java.util.regex.Pattern.compile("BANDWIDTH=(\\d+)").matcher(l);
                        if (bw.find()) res += " • " + (Long.parseLong(bw.group(1)) / 1000) + " kbps";
                        for (int j = i + 1; j < lines.length; j++) {
                            String u = lines[j].trim();
                            if (!u.isEmpty() && !u.startsWith("#")) { out.add(new String[]{res, resolve(url, u)}); break; }
                        }
                    }
                }
            } catch (Exception ignored) {}
            main.post(() -> cb.accept(out));
        });
    }
    private String resolve(String base, String rel) {
        try { return new URL(new URL(base), rel).toString(); } catch (Exception e) { return rel; }
    }
    private void runHls(Item it) throws Exception {
        String text = fetchText(it.url, it);
        if (text.contains("#EXT-X-KEY") && !text.contains("METHOD=NONE")) {
            it.status = ST_FAILED; it.error = "Protected/DRM stream hai — download nahi ho sakta"; return;
        }
        // Master playlist: sabse achhi variant khud chuno (picker pehle ho chuka hota hai)
        if (text.contains("#EXT-X-STREAM-INF")) {
            String best = null; long bestBw = -1;
            String[] lines = text.split("\n");
            for (int i = 0; i < lines.length; i++) {
                String l = lines[i].trim();
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    long bw = 0;
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("BANDWIDTH=(\\d+)").matcher(l);
                    if (m.find()) bw = Long.parseLong(m.group(1));
                    for (int j = i + 1; j < lines.length; j++) {
                        String u = lines[j].trim();
                        if (!u.isEmpty() && !u.startsWith("#")) { if (bw >= bestBw) { bestBw = bw; best = resolve(it.url, u); } break; }
                    }
                }
            }
            if (best != null) { it.url = best; text = fetchText(it.url, it); }
            if (text.contains("#EXT-X-KEY") && !text.contains("METHOD=NONE")) {
                it.status = ST_FAILED; it.error = "Protected/DRM stream hai — download nahi ho sakta"; return;
            }
        }
        List<String> segs = new ArrayList<>();
        for (String l : text.split("\n")) {
            String s = l.trim();
            if (!s.isEmpty() && !s.startsWith("#")) segs.add(resolve(it.url, s));
        }
        if (segs.isEmpty()) { it.status = ST_FAILED; it.error = "Video segments nahi mile"; return; }
        it.segTotal = segs.size();
        File part = partFile(it);
        if (it.segDone == 0 && part.exists()) part.delete();
        OutputStream out = new FileOutputStream(part, it.segDone > 0);
        long lastT = System.currentTimeMillis(); long lastB = part.length();
        it.done = part.length();
        try {
            for (int i = it.segDone; i < segs.size(); i++) {
                if (it.cancelReq || it.pauseReq || it.waitingWifi) break;
                if (wifiBlocked()) {
                    it.waitingWifi = true; it.wifiStopReq = true; it.error = WAIT_MSG;
                    break;
                }
                long segStartLen = part.length();
                HttpURLConnection con = open(segs.get(i), it.referer, it.cookie, it.ua);
                registerConn(it, con);
                try {
                    if (con.getResponseCode() >= 300) throw new Exception("seg http");
                    InputStream in = con.getInputStream();
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); it.done += n; }
                    in.close();
                } catch (Exception e) {
                    // Partial segment must not stay: resume re-fetches this
                    // segment from segDone, so truncate back to its start.
                    try { out.flush(); } catch (Exception ignored) {}
                    try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                        raf.setLength(segStartLen);
                    } catch (Exception ignored) {}
                    it.done = segStartLen;
                    if (it.cancelReq || it.pauseReq || it.waitingWifi) break;
                    throw e;
                } finally { unregisterConn(it, con); con.disconnect(); }
                it.segDone = i + 1;
                long now = System.currentTimeMillis();
                if (now - lastT >= 700) {
                    it.speed = (it.done - lastB) * 1000 / Math.max(1, now - lastT);
                    lastT = now; lastB = it.done;
                }
                persist(); notifyChanged(false);
            }
        } finally { try { out.close(); } catch (Exception ignored) {} }
        if (it.cancelReq) { part.delete(); it.segDone = 0; it.status = ST_CANCELLED; it.error = "Cancel ho gaya"; return; }
        if (it.segDone >= segs.size()) {
            it.total = it.done;
            if (it.mime.isEmpty()) it.mime = "video/mp2t";
            finishToMediaStore(it, part);
            return;
        }
        if (it.waitingWifi || it.wifiStopReq) {
            it.status = ST_PAUSED; it.waitingWifi = true; it.error = WAIT_MSG; return;
        }
        if (it.pauseReq) { it.status = ST_PAUSED; return; }
        if (it.segDone < segs.size()) { it.status = ST_PAUSED; it.error = "Connection toota — Resume dabao"; return; }
    }

    private void finishToMediaStore(Item it, File part) throws Exception {
        // Duplicate guard again at finish: a same-name file may have appeared
        // (or another download finished first) while this one was running.
        it.name = uniqueName(it.name, it);
        boolean video = it.mime.startsWith("video/") || it.name.toLowerCase(Locale.US).matches(".*\\.(mp4|mkv|webm|mov|ts)$");
        String mime = it.mime.isEmpty() ? "application/octet-stream" : it.mime;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, it.name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    (video ? Environment.DIRECTORY_MOVIES + "/Sora" : Environment.DIRECTORY_DOWNLOADS + "/Sora"));
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri coll = video ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                             : MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            Uri uri = ctx.getContentResolver().insert(coll, v);
            if (uri == null) throw new Exception("mediastore");
            try (InputStream in = new FileInputStream(part);
                 OutputStream out = ctx.getContentResolver().openOutputStream(uri)) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            v.clear(); v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            ctx.getContentResolver().update(uri, v, null, null);
            it.uri = uri.toString();
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_DOWNLOADS), "Sora");
            if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, it.name);
            try (InputStream in = new FileInputStream(part); OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            it.uri = Uri.fromFile(dest).toString();
            try { ctx.sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(dest))); } catch (Exception ignored) {}
        }
        part.delete();
        it.ckpt = null; it.waitingWifi = false; it.wifiStopReq = false;
        it.status = ST_DONE; it.error = ""; it.done = Math.max(it.done, it.total);
    }

    public static String fmtSize(long b) {
        if (b < 0) return "?";
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.0f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(Locale.US, "%.2f GB", b / 1073741824.0);
    }
    public static String fmtSpeed(long bps) {
        if (bps <= 0) return "";
        return " • " + fmtSize(bps) + "/s";
    }
}
