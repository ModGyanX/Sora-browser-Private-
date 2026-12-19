package com.sora.browser;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Sora WiFi Drop — phone pe chhota local HTTP server (foreground service).
 *  Same WiFi pe PC/dusra phone browser me url() khole to dark-glass portal milta hai:
 *  link/text phone pe bhejna, tabs + notes dekhna (sirf Listener jo de wahi),
 *  Downloads/Sora files download karna, aur files upload karke Downloads/Sora me save karna.
 *  Incognito / vault / API keys kabhi expose nahi hote — server ke paas unka access hi nahi hai.
 *  PIN lock pref "wifi_pin_lock" (prefs "sora", default true): 4-digit PIN, cookie/header check.
 *  15 minute inactivity pe khud band ho jata hai.
 *
 *  Manifest me chahiye (parent add karega):
 *  <service android:name=".SoraWifiDropService" android:exported="false"
 *      android:foregroundServiceType="dataSync"/>
 *  FOREGROUND_SERVICE + FOREGROUND_SERVICE_DATA_SYNC permissions pehle se manifest me hain. */
public class SoraWifiDropService extends Service {

    /** Portal ko data dene wala. tabsJson()/notesJson() server thread pe call hote hain —
     *  quick + thread-safe rakho, JSON array string do (null = khaali list).
     *  Item object me title/url (tabs) ya title/text (notes) fields portal samajh leta hai.
     *  onReceivedText main thread pe call hota hai. */
    public interface Listener {
        void onReceivedText(String text);
        String tabsJson();
        String notesJson();
    }

    public static final int DEFAULT_PORT = 8484;
    private static final int PORT_TRIES = 20;
    private static final long IDLE_STOP_MS = 15 * 60 * 1000L;
    private static final String CHANNEL_ID = "sora_wifi_drop";
    private static final int NOTIF_ID = 31;
    private static final String PREFS = "sora";
    private static final String PREF_PIN_LOCK = "wifi_pin_lock";

    private static volatile boolean running = false;
    private static volatile int port = 0;
    private static volatile String pin = "";
    private static volatile Listener listener;
    private static volatile SoraWifiDropService instance;

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private final Set<Socket> clientSockets = Collections.synchronizedSet(new HashSet<Socket>());
    private volatile long lastActivity = 0;
    private volatile int pinFails = 0;
    private volatile long pinLockUntil = 0;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, Uri> mediaStoreFiles = new HashMap<>();
    private final Runnable idleCheck = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (System.currentTimeMillis() - lastActivity >= IDLE_STOP_MS) {
                stopSelf();
                return;
            }
            mainHandler.postDelayed(this, 60 * 1000L);
        }
    };

    // ---------- Static API ----------

    public static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx, SoraWifiDropService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) {}
    }

    public static void stop(Context ctx) {
        try { ctx.stopService(new Intent(ctx, SoraWifiDropService.class)); } catch (Exception ignored) {}
        SoraWifiDropService s = instance;
        if (s != null) s.shutdown();
    }

    public static boolean isRunning() { return running; }

    /** Portal ka LAN URL, jaise http://192.168.1.5:8484/ — band ho ya WiFi IP na mile to "". */
    public static String url() {
        if (!running || port <= 0) return "";
        String ip = localIp();
        if (ip == null) return "";
        return "http://" + ip + ":" + port + "/";
    }

    /** Chal raha ho to current 4-digit PIN, warna "". PIN lock off ho tab bhi PIN banta hai,
     *  bas portal use maangta nahi. */
    public static String pin() { return running ? pin : ""; }

    public static void setListener(Listener l) { listener = l; }

    // ---------- Lifecycle ----------

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForegroundGuarded(buildNotification());
            if (serverSocket == null || serverSocket.isClosed()) {
                pin = String.format(Locale.US, "%04d", new SecureRandom().nextInt(10000));
                pinFails = 0;
                pinLockUntil = 0;
                lastActivity = System.currentTimeMillis();
                acceptThread = new Thread(this::acceptLoop, "sora-wifi-drop");
                acceptThread.setDaemon(true);
                acceptThread.start();
                mainHandler.removeCallbacks(idleCheck);
                mainHandler.postDelayed(idleCheck, 60 * 1000L);
            } else {
                lastActivity = System.currentTimeMillis();
            }
        } catch (Exception e) {
            shutdown();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        shutdown();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    private void shutdown() {
        running = false;
        port = 0;
        mainHandler.removeCallbacks(idleCheck);
        try { if (serverSocket != null) serverSocket.close(); } catch (Exception ignored) {}
        serverSocket = null;
        synchronized (clientSockets) {
            for (Socket s : clientSockets) {
                try { s.close(); } catch (Exception ignored) {}
            }
            clientSockets.clear();
        }
        try { stopForeground(true); } catch (Exception ignored) {}
    }

    private void startForegroundGuarded(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTIF_ID, n);
        } catch (Exception e) {
            try { startForeground(NOTIF_ID, n); } catch (Exception ignored) {}
        }
    }

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Sora WiFi Drop",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("WiFi Drop portal chal raha hai");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 31, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        String u = url();
        b.setSmallIcon(R.drawable.ic_wifi)
                .setContentTitle("Sora WiFi Drop")
                .setContentText(u.isEmpty() ? "Portal chal raha hai" : u)
                .setSubText("15 min idle pe khud band")
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        return b.build();
    }

    private void refreshNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) {}
    }

    // ---------- Server ----------

    private void acceptLoop() {
        ServerSocket ss = null;
        for (int i = 0; i < PORT_TRIES && ss == null; i++) {
            try {
                ServerSocket cand = new ServerSocket();
                cand.setReuseAddress(true);
                cand.bind(new java.net.InetSocketAddress(DEFAULT_PORT + i));
                ss = cand;
            } catch (IOException ignored) {}
        }
        if (ss == null) {
            mainHandler.post(() -> { shutdown(); stopSelf(); });
            return;
        }
        serverSocket = ss;
        port = ss.getLocalPort();
        running = true;
        lastActivity = System.currentTimeMillis();
        mainHandler.post(this::refreshNotification);
        while (running && !ss.isClosed()) {
            try {
                Socket client = ss.accept();
                clientSockets.add(client);
                Thread t = new Thread(() -> handleClient(client), "sora-wifi-client");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                if (running && !ss.isClosed()) {
                    try { Thread.sleep(200); } catch (InterruptedException ignored) {}
                }
            }
        }
    }

    private void touch() { lastActivity = System.currentTimeMillis(); }

    private boolean pinRequired() {
        try {
            SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
            return p.getBoolean(PREF_PIN_LOCK, true);
        } catch (Exception e) {
            return true;
        }
    }

    private boolean authorized(Map<String, String> headers) {
        if (!pinRequired()) return true;
        String cur = pin;
        if (cur == null || cur.isEmpty()) return false;
        String header = headers.get("x-sora-pin");
        if (cur.equals(header)) return true;
        String cookie = headers.get("cookie");
        if (cookie != null) {
            for (String part : cookie.split(";")) {
                String kv = part.trim();
                if (kv.startsWith("sora_pin=") && cur.equals(kv.substring("sora_pin=".length())))
                    return true;
            }
        }
        return false;
    }

    private void handleClient(Socket client) {
        try {
            client.setSoTimeout(5 * 60 * 1000);
            BufferedInputStream in = new BufferedInputStream(client.getInputStream(), 65536);
            BufferedOutputStream out = new BufferedOutputStream(client.getOutputStream(), 65536);
            String requestLine = readLine(in, 8192);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) { sendText(out, 400, "text/plain", "Bad request"); return; }
            String method = parts[0].toUpperCase(Locale.US);
            String target = parts[1];
            Map<String, String> headers = new HashMap<>();
            String line;
            int headerBytes = 0;
            while ((line = readLine(in, 8192)) != null && !line.isEmpty()) {
                headerBytes += line.length();
                if (headerBytes > 65536) { sendText(out, 431, "text/plain", "Headers too large"); return; }
                int colon = line.indexOf(':');
                if (colon > 0)
                    headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                            line.substring(colon + 1).trim());
            }
            if ("100-continue".equalsIgnoreCase(headers.get("expect"))) {
                out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            long contentLength = parseLong(headers.get("content-length"), 0);

            String path = target;
            String query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            Map<String, String> params = parseForm(query);
            boolean auth = authorized(headers);

            if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
                if (!auth) { sendHtml(out, 200, pinPage("")); return; }
                touch();
                sendHtml(out, 200, PORTAL_HTML);
            } else if ("POST".equals(method) && "/pin".equals(path)) {
                handlePin(in, out, contentLength);
            } else if (!auth) {
                sendJson(out, 401, "{\"ok\":false,\"error\":\"pin\"}");
            } else if ("POST".equals(method) && "/send".equals(path)) {
                touch();
                handleSend(in, out, contentLength);
            } else if ("GET".equals(method) && "/api/tabs".equals(path)) {
                touch();
                Listener l = listener;
                String json = null;
                try { if (l != null) json = l.tabsJson(); } catch (Exception ignored) {}
                sendJson(out, 200, (json == null || json.trim().isEmpty()) ? "[]" : json);
            } else if ("GET".equals(method) && "/api/notes".equals(path)) {
                touch();
                Listener l = listener;
                String json = null;
                try { if (l != null) json = l.notesJson(); } catch (Exception ignored) {}
                sendJson(out, 200, (json == null || json.trim().isEmpty()) ? "[]" : json);
            } else if ("GET".equals(method) && "/api/files".equals(path)) {
                touch();
                sendJson(out, 200, filesJson());
            } else if ("GET".equals(method) && "/file".equals(path)) {
                touch();
                handleFileDownload(out, params.get("name"));
            } else if ("POST".equals(method) && "/upload".equals(path)) {
                touch();
                handleUpload(in, out, headers, contentLength);
                touch();
            } else {
                sendText(out, 404, "text/plain", "Not found");
            }
            out.flush();
        } catch (Exception ignored) {
        } finally {
            clientSockets.remove(client);
            try { client.close(); } catch (Exception ignored) {}
        }
    }

    private void handlePin(InputStream in, OutputStream out, long contentLength) throws IOException {
        if (System.currentTimeMillis() < pinLockUntil) {
            drain(in, contentLength);
            sendHtml(out, 429, pinPage("Bahut galat try ho gaye. 1 minute ruk ke dobara try karo."));
            return;
        }
        String body = readBodyText(in, contentLength, 4096);
        String given = parseForm(body).get("pin");
        if (given != null && given.trim().equals(pin)) {
            pinFails = 0;
            touch();
            String head = "HTTP/1.1 303 See Other\r\n"
                    + "Location: /\r\n"
                    + "Set-Cookie: sora_pin=" + pin + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=86400\r\n"
                    + "Content-Length: 0\r\nConnection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.UTF_8));
        } else {
            pinFails++;
            if (pinFails >= 10) { pinLockUntil = System.currentTimeMillis() + 60 * 1000L; pinFails = 0; }
            try { Thread.sleep(600); } catch (InterruptedException ignored) {}
            sendHtml(out, 401, pinPage("Galat PIN. Phone pe dikh raha 4-digit PIN dalo."));
        }
    }

    private void handleSend(InputStream in, OutputStream out, long contentLength) throws IOException {
        String body = readBodyText(in, contentLength, 1024 * 1024);
        Map<String, String> form = parseForm(body);
        String text = form.get("text");
        if (text == null) text = form.get("url");
        if (text == null || text.trim().isEmpty()) {
            sendJson(out, 400, "{\"ok\":false,\"error\":\"empty\"}");
            return;
        }
        final String deliver = text.trim();
        final Listener l = listener;
        if (l != null) mainHandler.post(() -> {
            try { l.onReceivedText(deliver); } catch (Exception ignored) {}
        });
        sendJson(out, 200, "{\"ok\":true}");
    }

    // ---------- Files: list + download ----------

    private List<File> soraDirs() {
        List<File> dirs = new ArrayList<>();
        try {
            File pub = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "Sora");
            dirs.add(pub);
        } catch (Exception ignored) {}
        try {
            File ext = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (ext != null) dirs.add(new File(ext, "Sora"));
        } catch (Exception ignored) {}
        return dirs;
    }

    private static final class FileEntry {
        String name;
        long size;
        long modified;
        File file;   // null ho to MediaStore uri se milega
        Uri uri;
    }

    /** Dono jagah (public Downloads/Sora + app external Downloads/Sora) list karke dedupe,
     *  saath me MediaStore Downloads/Sora bhi — scoped storage me public dir seedha
     *  list nahi hota, wahan MediaStore hi asal source hai. */
    private List<FileEntry> listFiles() {
        Map<String, FileEntry> byName = new LinkedHashMap<>();
        for (File dir : soraDirs()) {
            try {
                File[] kids = dir.listFiles();
                if (kids == null) continue;
                for (File f : kids) {
                    if (!f.isFile() || f.getName().startsWith(".")) continue;
                    if (byName.containsKey(f.getName())) continue;
                    FileEntry e = new FileEntry();
                    e.name = f.getName();
                    e.size = f.length();
                    e.modified = f.lastModified();
                    e.file = f;
                    byName.put(e.name, e);
                }
            } catch (Exception ignored) {}
        }
        if (Build.VERSION.SDK_INT >= 29) {
            Cursor c = null;
            try {
                Uri coll = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                c = getContentResolver().query(coll,
                        new String[]{MediaStore.MediaColumns._ID,
                                MediaStore.MediaColumns.DISPLAY_NAME,
                                MediaStore.MediaColumns.SIZE,
                                MediaStore.MediaColumns.DATE_MODIFIED},
                        "(" + MediaStore.MediaColumns.RELATIVE_PATH + " = ? OR "
                                + MediaStore.MediaColumns.RELATIVE_PATH + " = ?)",
                        new String[]{Environment.DIRECTORY_DOWNLOADS + "/Sora/",
                                Environment.DIRECTORY_DOWNLOADS + "/Sora"},
                        MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
                if (c != null) {
                    synchronized (mediaStoreFiles) { mediaStoreFiles.clear(); }
                    while (c.moveToNext()) {
                        String name = c.getString(1);
                        if (name == null || name.startsWith(".")) continue;
                        Uri uri = Uri.withAppendedPath(coll, String.valueOf(c.getLong(0)));
                        synchronized (mediaStoreFiles) { mediaStoreFiles.put(name, uri); }
                        if (byName.containsKey(name)) continue;
                        FileEntry e = new FileEntry();
                        e.name = name;
                        e.size = c.getLong(2);
                        e.modified = c.getLong(3) * 1000L;
                        e.uri = uri;
                        byName.put(name, e);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) try { c.close(); } catch (Exception ignored) {}
            }
        }
        List<FileEntry> list = new ArrayList<>(byName.values());
        Collections.sort(list, (a, b) -> Long.compare(b.modified, a.modified));
        return list;
    }

    private String filesJson() {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (FileEntry e : listFiles()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"name\":").append(jsonStr(e.name))
                    .append(",\"size\":").append(e.size)
                    .append(",\"modified\":").append(e.modified).append('}');
        }
        return sb.append(']').toString();
    }

    private void handleFileDownload(OutputStream out, String name) throws IOException {
        String safe = safeBaseName(name);
        if (safe == null) { sendText(out, 400, "text/plain", "Bad name"); return; }
        File found = null;
        for (File dir : soraDirs()) {
            try {
                File cand = new File(dir, safe);
                // Path traversal guard: canonical path dir ke andar hi hona chahiye.
                String dirPath = dir.getCanonicalPath();
                String candPath = cand.getCanonicalPath();
                if (candPath.startsWith(dirPath + File.separator) && cand.isFile()) {
                    found = cand;
                    break;
                }
            } catch (Exception ignored) {}
        }
        InputStream src = null;
        long length = -1;
        if (found != null) {
            src = new FileInputStream(found);
            length = found.length();
        } else if (Build.VERSION.SDK_INT >= 29) {
            listFiles(); // mediaStoreFiles map fresh karo
            Uri uri;
            synchronized (mediaStoreFiles) { uri = mediaStoreFiles.get(safe); }
            if (uri != null) {
                try {
                    src = getContentResolver().openInputStream(uri);
                    Cursor c = getContentResolver().query(uri,
                            new String[]{MediaStore.MediaColumns.SIZE}, null, null, null);
                    if (c != null) {
                        if (c.moveToFirst()) length = c.getLong(0);
                        c.close();
                    }
                } catch (Exception ignored) {}
            }
        }
        if (src == null) { sendText(out, 404, "text/plain", "File nahi mili"); return; }
        try {
            String mime = mimeForName(safe);
            String ascii = safe.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "_");
            String encoded = URLEncoder.encode(safe, "UTF-8").replace("+", "%20");
            StringBuilder head = new StringBuilder();
            head.append("HTTP/1.1 200 OK\r\n");
            head.append("Content-Type: ").append(mime).append("\r\n");
            head.append("Content-Disposition: attachment; filename=\"").append(ascii)
                    .append("\"; filename*=UTF-8''").append(encoded).append("\r\n");
            if (length >= 0) head.append("Content-Length: ").append(length).append("\r\n");
            head.append("Connection: close\r\n\r\n");
            out.write(head.toString().getBytes(StandardCharsets.UTF_8));
            byte[] buf = new byte[65536];
            int n;
            while ((n = src.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try { src.close(); } catch (Exception ignored) {}
        }
    }

    // ---------- Upload (multipart, streaming) ----------

    private void handleUpload(InputStream in, OutputStream out, Map<String, String> headers,
                              long contentLength) throws IOException {
        String ctype = headers.get("content-type");
        String boundary = null;
        if (ctype != null) {
            for (String part : ctype.split(";")) {
                String p = part.trim();
                if (p.startsWith("boundary=")) {
                    boundary = p.substring("boundary=".length()).trim();
                    if (boundary.startsWith("\"") && boundary.endsWith("\"") && boundary.length() > 1)
                        boundary = boundary.substring(1, boundary.length() - 1);
                }
            }
        }
        if (boundary == null || boundary.isEmpty()) {
            drain(in, contentLength);
            sendJson(out, 400, "{\"ok\":false,\"error\":\"multipart chahiye\"}");
            return;
        }
        if (contentLength > 4L * 1024 * 1024 * 1024) {
            sendJson(out, 413, "{\"ok\":false,\"error\":\"file bahut badi hai\"}");
            return;
        }
        List<String> saved = new ArrayList<>();
        String firstLine = readLine(in, 8192);
        if (firstLine == null || !firstLine.startsWith("--" + boundary)) {
            sendJson(out, 400, "{\"ok\":false,\"error\":\"bad multipart\"}");
            return;
        }
        if (!firstLine.endsWith("--")) {
            boolean done = false;
            while (!done) {
                String disposition = null;
                String partType = null;
                String line;
                while ((line = readLine(in, 8192)) != null && !line.isEmpty()) {
                    String low = line.toLowerCase(Locale.US);
                    if (low.startsWith("content-disposition:")) disposition = line;
                    else if (low.startsWith("content-type:"))
                        partType = line.substring(line.indexOf(':') + 1).trim();
                }
                String filename = dispositionValue(disposition, "filename");
                File tmp = null;
                OutputStream sink;
                if (filename != null && !filename.trim().isEmpty()) {
                    File tmpDir = new File(getCacheDir(), "wifi_drop");
                    if (!tmpDir.exists()) tmpDir.mkdirs();
                    tmp = File.createTempFile("up_", ".part", tmpDir);
                    sink = new BufferedOutputStream(new FileOutputStream(tmp), 65536);
                } else {
                    sink = new OutputStream() {
                        @Override public void write(int b) {}
                        @Override public void write(byte[] b, int off, int len) {}
                    };
                }
                try {
                    done = streamUntilBoundary(in, sink, boundary);
                } finally {
                    try { sink.close(); } catch (Exception ignored) {}
                }
                if (tmp != null) {
                    String name = saveUploaded(tmp, filename, partType);
                    if (name != null) saved.add(name);
                    try { tmp.delete(); } catch (Exception ignored) {}
                }
                touch();
            }
        }
        StringBuilder sb = new StringBuilder("{\"ok\":true,\"saved\":[");
        for (int i = 0; i < saved.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(jsonStr(saved.get(i)));
        }
        sb.append("]}");
        sendJson(out, saved.isEmpty() ? 400 : 200, sb.toString());
    }

    /** Part body ko "\r\n--boundary" tak stream karta hai (poori file memory me nahi aati).
     *  Return true = aakhri part tha ("--" end), false = aur parts hain. */
    private boolean streamUntilBoundary(InputStream in, OutputStream sink, String boundary)
            throws IOException {
        byte[] delim = ("\r\n--" + boundary).getBytes(StandardCharsets.UTF_8);
        int[] fail = kmpTable(delim);
        int matched = 0;
        int b;
        while ((b = in.read()) != -1) {
            while (matched > 0 && b != (delim[matched] & 0xFF)) {
                int keep = fail[matched - 1];
                sink.write(delim, 0, matched - keep);
                matched = keep;
            }
            if (b == (delim[matched] & 0xFF)) {
                matched++;
                if (matched == delim.length) {
                    String rest = readLine(in, 8192);
                    return rest != null && rest.startsWith("--");
                }
            } else {
                sink.write(b);
            }
        }
        return true;
    }

    private static int[] kmpTable(byte[] pat) {
        int[] fail = new int[pat.length];
        for (int i = 1, len = 0; i < pat.length; i++) {
            while (len > 0 && pat[i] != pat[len]) len = fail[len - 1];
            if (pat[i] == pat[len]) len++;
            fail[i] = len;
        }
        return fail;
    }

    private static String dispositionValue(String disposition, String key) {
        if (disposition == null) return null;
        String needle = key + "=\"";
        int i = disposition.indexOf(needle);
        if (i < 0) return null;
        int start = i + needle.length();
        int end = disposition.indexOf('"', start);
        if (end < 0) return null;
        String v = disposition.substring(start, end);
        // Kuch browsers filename UTF-8 bytes ko latin1 bana ke bhejte hain — theek karne ki koshish.
        try {
            String fixed = new String(v.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
            if (fixed.indexOf('\uFFFD') < 0) v = fixed;
        } catch (Exception ignored) {}
        return v;
    }

    /** Upload hui temp file ko Downloads/Sora me rakhta hai.
     *  API 29+ MediaStore, warna public dir; dono fail ho to app external Downloads/Sora. */
    private String saveUploaded(File tmp, String rawName, String partType) {
        String name = safeBaseName(rawName);
        if (name == null) name = "file";
        name = dedupeName(name);
        String mime = (partType != null && partType.contains("/")) ? partType : mimeForName(name);
        if (Build.VERSION.SDK_INT >= 29) {
            Uri uri = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Sora");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri coll = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                uri = getContentResolver().insert(coll, v);
                if (uri != null) {
                    try (InputStream src = new FileInputStream(tmp);
                         OutputStream dst = getContentResolver().openOutputStream(uri)) {
                        if (dst == null) throw new IOException("no stream");
                        copy(src, dst);
                    }
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(uri, done, null, null);
                    return name;
                }
            } catch (Exception e) {
                if (uri != null) try { getContentResolver().delete(uri, null, null); }
                catch (Exception ignored) {}
            }
        }
        List<File> dirs = soraDirs();
        // Pre-29 pehle public Downloads/Sora, API 29+ pe MediaStore fail ho to app external.
        if (Build.VERSION.SDK_INT >= 29 && dirs.size() > 1)
            dirs = dirs.subList(1, dirs.size());
        for (File dir : dirs) {
            try {
                if (!dir.exists()) dir.mkdirs();
                File dest = new File(dir, name);
                String dirPath = dir.getCanonicalPath();
                if (!dest.getCanonicalPath().startsWith(dirPath + File.separator)) continue;
                try (InputStream src = new FileInputStream(tmp);
                     OutputStream dst = new FileOutputStream(dest)) {
                    copy(src, dst);
                }
                return name;
            } catch (Exception ignored) {}
        }
        return null;
    }

    private String dedupeName(String name) {
        Set<String> taken = new HashSet<>();
        for (FileEntry e : listFiles()) taken.add(e.name.toLowerCase(Locale.US));
        if (!taken.contains(name.toLowerCase(Locale.US))) return name;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            String cand = base + " (" + i + ")" + ext;
            if (!taken.contains(cand.toLowerCase(Locale.US))) return cand;
        }
        return base + " " + System.currentTimeMillis() + ext;
    }

    private static void copy(InputStream src, OutputStream dst) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = src.read(buf)) > 0) dst.write(buf, 0, n);
        dst.flush();
    }

    // ---------- Helpers ----------

    /** Sirf base name — path separators / traversal bilkul nahi. Galat ho to null. */
    private static String safeBaseName(String name) {
        if (name == null) return null;
        String n = name.replace('\\', '/');
        int slash = n.lastIndexOf('/');
        if (slash >= 0) n = n.substring(slash + 1);
        n = n.replaceAll("[\\x00-\\x1F\\x7F]", "").trim();
        if (n.isEmpty() || ".".equals(n) || "..".equals(n)) return null;
        if (n.length() > 180) {
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 ? n.substring(dot) : "";
            if (ext.length() > 20) ext = "";
            n = n.substring(0, 180 - ext.length()) + ext;
        }
        return n;
    }

    private static String mimeForName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            String ext = name.substring(dot + 1).toLowerCase(Locale.US);
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
        }
        return "application/octet-stream";
    }

    private static String localIp() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    String ip = a.getHostAddress();
                    String name = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.US);
                    if (a.isSiteLocalAddress()
                            && (name.startsWith("wlan") || name.startsWith("ap")
                            || name.contains("softap") || name.startsWith("swlan")))
                        return ip;
                    if (a.isSiteLocalAddress() && fallback == null) fallback = ip;
                    else if (fallback == null) fallback = ip;
                }
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    private static long parseLong(String s, long def) {
        try { return s == null ? def : Long.parseLong(s.trim()); }
        catch (Exception e) { return def; }
    }

    private static String readLine(InputStream in, int max) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        boolean any = false;
        while ((b = in.read()) != -1) {
            any = true;
            if (b == '\n') break;
            if (buf.size() < max) buf.write(b);
        }
        if (!any) return null;
        String s = new String(buf.toByteArray(), StandardCharsets.UTF_8);
        if (s.endsWith("\r")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String readBodyText(InputStream in, long contentLength, int cap)
            throws IOException {
        long toRead = Math.min(contentLength, cap);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        long left = toRead;
        while (left > 0) {
            int n = in.read(chunk, 0, (int) Math.min(chunk.length, left));
            if (n < 0) break;
            buf.write(chunk, 0, n);
            left -= n;
        }
        if (contentLength > toRead) drain(in, contentLength - toRead);
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void drain(InputStream in, long bytes) {
        try {
            byte[] chunk = new byte[8192];
            long left = bytes;
            while (left > 0) {
                int n = in.read(chunk, 0, (int) Math.min(chunk.length, left));
                if (n < 0) break;
                left -= n;
            }
        } catch (Exception ignored) {}
    }

    private static Map<String, String> parseForm(String s) {
        Map<String, String> map = new HashMap<>();
        if (s == null || s.isEmpty()) return map;
        for (String pair : s.split("&")) {
            int eq = pair.indexOf('=');
            try {
                if (eq > 0)
                    map.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                            URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                else if (!pair.isEmpty())
                    map.put(URLDecoder.decode(pair, "UTF-8"), "");
            } catch (Exception ignored) {}
        }
        return map;
    }

    private static String jsonStr(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    private static void sendHtml(OutputStream out, int code, String html) throws IOException {
        sendBytes(out, code, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendJson(OutputStream out, int code, String json) throws IOException {
        sendBytes(out, code, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendText(OutputStream out, int code, String type, String text)
            throws IOException {
        sendBytes(out, code, type + "; charset=utf-8", text.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendBytes(OutputStream out, int code, String type, byte[] body)
            throws IOException {
        String status;
        switch (code) {
            case 200: status = "OK"; break;
            case 400: status = "Bad Request"; break;
            case 401: status = "Unauthorized"; break;
            case 404: status = "Not Found"; break;
            case 413: status = "Payload Too Large"; break;
            case 429: status = "Too Many Requests"; break;
            case 431: status = "Request Header Fields Too Large"; break;
            default: status = "OK"; break;
        }
        String head = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
    }

    // ---------- Portal HTML (dark glass) ----------

    private String pinPage(String error) {
        return "<!DOCTYPE html><html lang='en'><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>Sora WiFi Drop</title><style>" + STYLE + "</style></head><body>"
                + "<div class='wrap pinwrap'><div class='card pin-card'>"
                + "<div class='logo'>Sora</div><h1>WiFi Drop</h1>"
                + "<p class='sub'>Phone pe dikh raha 4-digit PIN dalo</p>"
                + (error == null || error.isEmpty() ? ""
                        : "<p class='err'>" + error + "</p>")
                + "<form method='post' action='/pin'>"
                + "<input class='pin-input' name='pin' inputmode='numeric' pattern='[0-9]*' "
                + "maxlength='4' autocomplete='one-time-code' placeholder='----' autofocus>"
                + "<button class='btn' type='submit'>Kholo</button></form>"
                + "</div></div></body></html>";
    }

    private static final String STYLE =
            "*{box-sizing:border-box;margin:0;padding:0}"
            + "body{font-family:-apple-system,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#f2f4ff;"
            + "min-height:100vh;background:radial-gradient(900px 500px at 15% -10%,rgba(124,92,255,.45),transparent 60%),"
            + "radial-gradient(800px 500px at 110% 10%,rgba(34,211,238,.35),transparent 60%),"
            + "radial-gradient(700px 600px at 50% 115%,rgba(244,63,94,.28),transparent 60%),#070812}"
            + ".wrap{max-width:880px;margin:0 auto;padding:28px 16px 48px}"
            + ".logo{font-size:34px;font-weight:800;letter-spacing:.5px;"
            + "background:linear-gradient(90deg,#a78bfa,#22d3ee);-webkit-background-clip:text;"
            + "background-clip:text;color:transparent}"
            + "h1{font-size:22px;margin:2px 0 4px}.sub{color:#aab3d6;font-size:14px;margin-bottom:14px}"
            + ".card{background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.13);"
            + "border-radius:20px;padding:18px;margin:14px 0;backdrop-filter:blur(18px);"
            + "-webkit-backdrop-filter:blur(18px);box-shadow:0 18px 40px rgba(0,0,0,.35)}"
            + ".card h2{font-size:16px;margin-bottom:10px;display:flex;justify-content:space-between;align-items:center}"
            + "textarea,input[type=text]{width:100%;background:rgba(0,0,0,.32);color:#f2f4ff;"
            + "border:1px solid rgba(255,255,255,.16);border-radius:14px;padding:12px 14px;font-size:15px;outline:none}"
            + "textarea:focus,input:focus{border-color:#8b5cf6}"
            + ".btn{display:inline-block;margin-top:12px;border:0;cursor:pointer;color:#fff;font-weight:700;"
            + "font-size:15px;padding:12px 22px;border-radius:999px;"
            + "background:linear-gradient(90deg,#7c5cff,#06b6d4);box-shadow:0 8px 22px rgba(124,92,255,.4)}"
            + ".btn:active{transform:scale(.98)}"
            + ".mini{border:1px solid rgba(255,255,255,.2);background:rgba(255,255,255,.08);color:#dbe4ff;"
            + "border-radius:999px;padding:6px 14px;font-size:13px;cursor:pointer;font-weight:600}"
            + ".row{display:flex;gap:10px;align-items:center;padding:11px 4px;"
            + "border-bottom:1px solid rgba(255,255,255,.08)}"
            + ".row:last-child{border-bottom:0}"
            + ".grow{flex:1;min-width:0}.t{font-weight:600;font-size:15px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
            + ".s{color:#98a2c8;font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:2px}"
            + ".note-text{white-space:pre-wrap;word-break:break-word;font-size:14px;color:#e6eaff}"
            + "a{color:#7dd3fc;text-decoration:none}a:hover{text-decoration:underline}"
            + ".empty{color:#98a2c8;font-size:14px;padding:8px 4px}"
            + ".drop{border:1.5px dashed rgba(255,255,255,.3);border-radius:16px;padding:26px 16px;"
            + "text-align:center;color:#c6cffb;cursor:pointer;transition:.15s}"
            + ".drop.over{border-color:#22d3ee;background:rgba(34,211,238,.1)}"
            + ".bar{height:10px;border-radius:999px;background:rgba(255,255,255,.12);overflow:hidden;margin-top:14px;display:none}"
            + ".bar i{display:block;height:100%;width:0;border-radius:999px;"
            + "background:linear-gradient(90deg,#7c5cff,#22d3ee);transition:width .15s}"
            + ".status{font-size:13px;color:#aab3d6;margin-top:8px;min-height:18px}"
            + ".pinwrap{display:flex;align-items:center;justify-content:center;min-height:100vh}"
            + ".pin-card{width:100%;max-width:380px;text-align:center}"
            + ".pin-input{width:100%;text-align:center;font-size:34px;letter-spacing:14px;font-weight:800;"
            + "background:rgba(0,0,0,.32);color:#fff;border:1px solid rgba(255,255,255,.2);"
            + "border-radius:16px;padding:14px 8px 14px 22px;outline:none}"
            + ".pin-card .btn{width:100%}"
            + ".err{color:#fda4af;font-size:14px;margin-bottom:12px}"
            + "#toast{position:fixed;left:50%;bottom:26px;transform:translateX(-50%) translateY(20px);"
            + "background:rgba(20,22,44,.92);border:1px solid rgba(255,255,255,.18);color:#fff;"
            + "padding:12px 20px;border-radius:999px;font-size:14px;font-weight:600;opacity:0;"
            + "pointer-events:none;transition:.25s;backdrop-filter:blur(12px)}"
            + "#toast.show{opacity:1;transform:translateX(-50%) translateY(0)}";

    private static final String PORTAL_HTML =
            "<!DOCTYPE html><html lang='en'><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<title>Sora WiFi Drop</title><style>" + STYLE + "</style></head><body>"
            + "<div class='wrap'>"
            + "<div class='logo'>Sora</div><h1>WiFi Drop</h1>"
            + "<p class='sub'>Phone se connected ho. Link bhejo, tabs-notes dekho, files le lo ya bhej do.</p>"

            + "<div class='card'><h2>Phone pe bhejo</h2>"
            + "<textarea id='sendText' rows='2' placeholder='Link ya text yahan paste karo'></textarea>"
            + "<button class='btn' id='sendBtn'>Bhejo</button>"
            + "<div class='status' id='sendStatus'></div></div>"

            + "<div class='card'><h2>File phone pe bhejo</h2>"
            + "<div class='drop' id='drop'>File yahan drop karo, ya tap karke chuno"
            + "<div class='s'>Downloads/Sora me save hogi</div></div>"
            + "<input type='file' id='fileInput' multiple hidden>"
            + "<div class='bar' id='upBar'><i id='upFill'></i></div>"
            + "<div class='status' id='upStatus'></div></div>"

            + "<div class='card'><h2>Phone ke tabs <button class='mini' data-refresh='tabs'>Refresh</button></h2>"
            + "<div id='tabs'><div class='empty'>Load ho raha hai...</div></div></div>"

            + "<div class='card'><h2>Notes <button class='mini' data-refresh='notes'>Refresh</button></h2>"
            + "<div id='notes'><div class='empty'>Load ho raha hai...</div></div></div>"

            + "<div class='card'><h2>Downloads/Sora files <button class='mini' data-refresh='files'>Refresh</button></h2>"
            + "<div id='files'><div class='empty'>Load ho raha hai...</div></div></div>"
            + "</div><div id='toast'></div>"

            + "<script>"
            + "function esc(s){return String(s==null?'':s).replace(/&/g,'&amp;').replace(/</g,'&lt;')"
            + ".replace(/>/g,'&gt;').replace(/\"/g,'&quot;').replace(/'/g,'&#39;')}"
            + "function fmt(b){b=+b||0;if(b<1024)return b+' B';if(b<1048576)return (b/1024).toFixed(0)+' KB';"
            + "if(b<1073741824)return (b/1048576).toFixed(1)+' MB';return (b/1073741824).toFixed(2)+' GB'}"
            + "var toastT;function toast(m){var t=document.getElementById('toast');t.textContent=m;"
            + "t.className='show';clearTimeout(toastT);toastT=setTimeout(function(){t.className=''},2400)}"
            + "function copyText(s){if(navigator.clipboard&&navigator.clipboard.writeText)"
            + "{navigator.clipboard.writeText(s).then(function(){toast('Copy ho gaya')})}else toast('Copy nahi hua')}"

            + "document.getElementById('sendBtn').onclick=function(){"
            + "var v=document.getElementById('sendText').value.trim();"
            + "var st=document.getElementById('sendStatus');"
            + "if(!v){st.textContent='Pehle kuch likho ya paste karo';return}"
            + "st.textContent='Bhej raha hai...';"
            + "fetch('/send',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},"
            + "body:'text='+encodeURIComponent(v)}).then(function(r){return r.json()}).then(function(j){"
            + "if(j.ok){st.textContent='Phone pe bhej diya';document.getElementById('sendText').value='';toast('Phone pe bhej diya')}"
            + "else st.textContent='Nahi gaya, dobara try karo'}).catch(function(){st.textContent='Connection gaya'})};"

            + "var drop=document.getElementById('drop'),fi=document.getElementById('fileInput');"
            + "drop.onclick=function(){fi.click()};"
            + "fi.onchange=function(){upload(fi.files);fi.value=''};"
            + "['dragenter','dragover'].forEach(function(e){drop.addEventListener(e,function(ev){"
            + "ev.preventDefault();drop.className='drop over'})});"
            + "['dragleave','drop'].forEach(function(e){drop.addEventListener(e,function(ev){"
            + "ev.preventDefault();drop.className='drop'})});"
            + "drop.addEventListener('drop',function(ev){upload(ev.dataTransfer.files)});"
            + "function upload(files){if(!files||!files.length)return;"
            + "var fd=new FormData(),total=0;"
            + "for(var i=0;i<files.length;i++){fd.append('file',files[i]);total+=files[i].size}"
            + "var bar=document.getElementById('upBar'),fill=document.getElementById('upFill'),"
            + "st=document.getElementById('upStatus');"
            + "bar.style.display='block';fill.style.width='0%';"
            + "st.textContent=files.length+' file ('+fmt(total)+') ja rahi hai...';"
            + "var xhr=new XMLHttpRequest();xhr.open('POST','/upload');"
            + "xhr.upload.onprogress=function(e){if(e.lengthComputable){"
            + "var p=Math.round(e.loaded*100/e.total);fill.style.width=p+'%';"
            + "st.textContent=p+'% — '+fmt(e.loaded)+' / '+fmt(e.total)}};"
            + "xhr.onload=function(){var ok=false,names=[];"
            + "try{var j=JSON.parse(xhr.responseText);ok=j.ok;names=j.saved||[]}catch(e){}"
            + "if(ok){fill.style.width='100%';st.textContent='Save ho gaya: '+names.join(', ');"
            + "toast('File phone pe save ho gayi');loadFiles()}"
            + "else st.textContent='Upload fail ho gaya ('+xhr.status+')'};"
            + "xhr.onerror=function(){st.textContent='Connection gaya, upload ruk gaya'};"
            + "xhr.send(fd)}"

            + "function loadTabs(){fetch('/api/tabs').then(function(r){return r.json()}).then(function(list){"
            + "var el=document.getElementById('tabs');"
            + "if(!list||!list.length){el.innerHTML='<div class=empty>Koi tab nahi hai</div>';return}"
            + "el.innerHTML=list.map(function(t){"
            + "if(typeof t==='string')t={url:t};"
            + "var title=t.title||t.name||t.url||'Tab',url=t.url||'';"
            + "var link=/^https?:\\/\\//.test(url)?'<a class=mini href=\"'+esc(url)+'\" target=_blank rel=noopener>Kholo</a>':'';"
            + "return '<div class=row><div class=grow><div class=t>'+esc(title)+'</div>'"
            + "+(url?'<div class=s>'+esc(url)+'</div>':'')+'</div>'+link+'</div>'}).join('')"
            + "}).catch(function(){document.getElementById('tabs').innerHTML='<div class=empty>Tabs nahi aaye</div>'})}"

            + "function loadNotes(){fetch('/api/notes').then(function(r){return r.json()}).then(function(list){"
            + "var el=document.getElementById('notes');"
            + "if(!list||!list.length){el.innerHTML='<div class=empty>Koi note nahi hai</div>';return}"
            + "window._notes=list;"
            + "el.innerHTML=list.map(function(n,i){"
            + "if(typeof n==='string')n={text:n};"
            + "var title=n.title||n.name||'',text=n.text||n.body||n.note||n.content||'';"
            + "return '<div class=row><div class=grow>'"
            + "+(title?'<div class=t>'+esc(title)+'</div>':'')"
            + "+'<div class=note-text>'+esc(text)+'</div></div>'"
            + "+'<button class=mini onclick=\"copyNote('+i+')\">Copy</button></div>'}).join('')"
            + "}).catch(function(){document.getElementById('notes').innerHTML='<div class=empty>Notes nahi aaye</div>'})}"
            + "function copyNote(i){var n=window._notes[i];"
            + "if(typeof n==='string')copyText(n);"
            + "else copyText(n.text||n.body||n.note||n.content||n.title||'')}"

            + "function loadFiles(){fetch('/api/files').then(function(r){return r.json()}).then(function(list){"
            + "var el=document.getElementById('files');"
            + "if(!list||!list.length){el.innerHTML='<div class=empty>Downloads/Sora khaali hai</div>';return}"
            + "el.innerHTML=list.map(function(f){"
            + "return '<div class=row><div class=grow><div class=t>'+esc(f.name)+'</div>'"
            + "+'<div class=s>'+fmt(f.size)+'</div></div>'"
            + "+'<a class=mini href=\"/file?name='+encodeURIComponent(f.name)+'\">Download</a></div>'}).join('')"
            + "}).catch(function(){document.getElementById('files').innerHTML='<div class=empty>Files nahi aayi</div>'})}"

            + "document.querySelectorAll('[data-refresh]').forEach(function(b){b.onclick=function(){"
            + "var k=b.getAttribute('data-refresh');"
            + "if(k==='tabs')loadTabs();else if(k==='notes')loadNotes();else loadFiles()}});"
            + "loadTabs();loadNotes();loadFiles();"
            + "</script></body></html>";
}
