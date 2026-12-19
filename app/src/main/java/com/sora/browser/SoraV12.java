package com.sora.browser;

import android.app.Notification;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Sora v12 static helpers: element Zapper, search Bangs, custom filter lists
 * + manual whitelist/blocklist, Pulse RSS, Page Watcher (JobScheduler),
 * trusted sites / Safe Browsing toggle and dock-slot config.
 *
 * <p>Plain Java, no AndroidX. All state lives in the "sora" prefs file.
 * Every method is defensive: bad prefs JSON, dead networks or a missing
 * permission return empty/false instead of crashing the caller.
 *
 * <p>Threading: {@link #parseFeed(String)}, {@link #fetchAllFeeds(Context)},
 * {@link #checkOne(Context, JSONObject)} and {@link #checkDueWatchers(Context)}
 * do blocking network IO — call them off the main thread.
 * {@link #updateFilterLists(Context, CountCallback)} spawns its own thread
 * and delivers the callback on the main thread.
 */
public final class SoraV12 {

    private SoraV12() {}

    public static final String PREFS = "sora";

    /** Serialises every prefs read-modify-write below. */
    private static final Object LOCK = new Object();

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------ domains

    private static final Pattern DOMAIN_RE =
            Pattern.compile("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$");

    /**
     * Normalises a URL or bare host to a lowercase domain without scheme,
     * port, path or a leading "www.". Returns "" for junk input.
     */
    public static String normalizeDomain(String urlOrHost) {
        if (urlOrHost == null) return "";
        String s = urlOrHost.trim().toLowerCase(Locale.US);
        if (s.isEmpty()) return "";
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int at = s.lastIndexOf('@');
        if (at >= 0 && (s.indexOf('/') < 0 || at < s.indexOf('/'))) s = s.substring(at + 1);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        int query = s.indexOf('?');
        if (query >= 0) s = s.substring(0, query);
        int frag = s.indexOf('#');
        if (frag >= 0) s = s.substring(0, frag);
        int colon = s.indexOf(':');
        if (colon >= 0) s = s.substring(0, colon);
        if (s.startsWith("*.")) s = s.substring(2);
        if (s.startsWith(".")) s = s.substring(1);
        if (s.startsWith("www.")) s = s.substring(4);
        return s;
    }

    /** True if {@code host} equals {@code domain} or is a subdomain of it. */
    public static boolean domainMatches(String host, String domain) {
        if (host == null || domain == null) return false;
        String h = normalizeDomain(host);
        String d = normalizeDomain(domain);
        return !d.isEmpty() && (h.equals(d) || h.endsWith("." + d));
    }

    private static boolean isValidDomain(String d) {
        return d != null && d.length() >= 4 && d.length() <= 253 && DOMAIN_RE.matcher(d).matches();
    }

    // ==================================================================
    // Zapper — tap-to-hide page elements, persisted per domain
    // ==================================================================

    /**
     * JS to evaluate in the page to arm the zapper. Tapping an element
     * highlights it with a crimson outline, hides it, and reports a minimal
     * CSS selector (unique id, else unique class combo, else structural
     * nth-of-type path) via {@code window.SoraZap.onZap(selector)} when the
     * bridge exists. Hover/touch-drag previews the crimson outline.
     * Disarm with {@link #zapOffJs()}.
     */
    public static String zapJs() {
        return "(function(){"
            + "if(window.__soraZapOn)return;"
            + "window.__soraZapOn=true;"
            + "var last=null,lastOutline='';"
            + "function esc(s){return(window.CSS&&CSS.escape)?CSS.escape(s):String(s).replace(/[^a-zA-Z0-9_-]/g,function(c){return'\\\\'+c;});}"
            + "function unique(sel){try{return document.querySelectorAll(sel).length===1;}catch(e){return false;}}"
            + "function selectorFor(el){"
            +   "if(el.id){var s='#'+esc(el.id);if(unique(s))return s;}"
            +   "var tag=el.tagName.toLowerCase();"
            +   "var cls=[];try{cls=Array.prototype.slice.call(el.classList||[]);}catch(e){}"
            +   "cls=cls.filter(function(c){return c&&!/^(active|hover|focus|selected|open|show|visible|ng-|css-)/.test(c);});"
            +   "for(var i=0;i<cls.length;i++){var s1=tag+'.'+esc(cls[i]);if(unique(s1))return s1;}"
            +   "if(cls.length>1){var s2=tag+'.'+cls.map(esc).join('.');if(unique(s2))return s2;}"
            +   "var parts=[],node=el;"
            +   "while(node&&node.nodeType===1&&node!==document.body){"
            +     "if(node.id){var si='#'+esc(node.id);if(unique(si)){parts.unshift(si);return parts.join(' > ');}}"
            +     "var t=node.tagName.toLowerCase(),idx=1,sib=node;"
            +     "while((sib=sib.previousElementSibling)!=null){if(sib.tagName===node.tagName)idx++;}"
            +     "parts.unshift(t+':nth-of-type('+idx+')');"
            +     "node=node.parentElement;"
            +   "}"
            +   "parts.unshift('body');return parts.join(' > ');"
            + "}"
            + "function highlight(el){"
            +   "if(last===el)return;unhighlight();"
            +   "last=el;lastOutline=el.style.outline||'';"
            +   "el.style.outline='2px solid crimson';el.style.outlineOffset='-2px';"
            + "}"
            + "function unhighlight(){if(last){try{last.style.outline=lastOutline;}catch(e){}last=null;lastOutline='';}}"
            + "function onMove(e){var t=e.target;if(t&&t.nodeType===1&&t!==document.body&&t!==document.documentElement)highlight(t);}"
            + "function onTap(e){"
            +   "var t=e.target;"
            +   "if(!t||t.nodeType!==1||t===document.body||t===document.documentElement)return;"
            +   "e.preventDefault();e.stopPropagation();if(e.stopImmediatePropagation)e.stopImmediatePropagation();"
            +   "var sel=selectorFor(t);"
            +   "highlight(t);"
            +   "try{t.__soraPrevDisplay=t.style.display||'';}catch(err){}"
            +   "setTimeout(function(){try{t.style.setProperty('display','none','important');}catch(err){}if(last===t)last=null;},300);"
            +   "try{if(window.SoraZap&&window.SoraZap.onZap)window.SoraZap.onZap(sel);}catch(err){}"
            + "}"
            + "document.addEventListener('mouseover',onMove,true);"
            + "document.addEventListener('touchstart',onMove,true);"
            + "document.addEventListener('click',onTap,true);"
            + "window.__soraZapOff=function(){"
            +   "document.removeEventListener('mouseover',onMove,true);"
            +   "document.removeEventListener('touchstart',onMove,true);"
            +   "document.removeEventListener('click',onTap,true);"
            +   "unhighlight();window.__soraZapOn=false;"
            + "};"
            + "})();";
    }

    /** JS that removes the zapper interceptor installed by {@link #zapJs()}. */
    public static String zapOffJs() {
        return "(function(){try{if(window.__soraZapOff)window.__soraZapOff();}catch(e){}})();";
    }

    /** JS that un-hides one previously zapped element (restores its display). */
    public static String undoZapJs(String selector) {
        String quoted = JSONObject.quote(selector == null ? "" : selector);
        return "(function(){try{var e=document.querySelector(" + quoted + ");"
            + "if(e){e.style.removeProperty('display');"
            + "if(e.__soraPrevDisplay)e.style.display=e.__soraPrevDisplay;"
            + "e.style.outline='';}}catch(err){}})();";
    }

    /** JS that hides every selector in the list (apply on page load). */
    public static String applyZappedJs(List<String> selectors) {
        JSONArray arr = new JSONArray();
        if (selectors != null) {
            for (String s : selectors) if (s != null && !s.trim().isEmpty()) arr.put(s);
        }
        return "(function(){var s=" + arr.toString() + ";"
            + "s.forEach(function(x){try{var e=document.querySelector(x);"
            + "if(e){e.__soraPrevDisplay=e.style.display||'';"
            + "e.style.setProperty('display','none','important');}}catch(err){}});})();";
    }

    private static String zapKey(String domain) {
        return "zap_" + normalizeDomain(domain);
    }

    /** Zapped selectors saved for a domain (empty list when none). */
    public static List<String> getZapped(Context ctx, String domain) {
        List<String> out = new ArrayList<>();
        if (ctx == null || normalizeDomain(domain).isEmpty()) return out;
        try {
            String raw = prefs(ctx).getString(zapKey(domain), null);
            if (raw == null) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Persists one zapped selector for a domain. False if duplicate/junk. */
    public static boolean addZapped(Context ctx, String domain, String selector) {
        if (ctx == null || normalizeDomain(domain).isEmpty()
                || selector == null || selector.trim().isEmpty()) return false;
        synchronized (LOCK) {
            List<String> list = getZapped(ctx, domain);
            String sel = selector.trim();
            if (list.contains(sel)) return false;
            list.add(sel);
            prefs(ctx).edit().putString(zapKey(domain), new JSONArray(list).toString()).apply();
            return true;
        }
    }

    /** Removes one zapped selector for a domain. False if it was not saved. */
    public static boolean removeZapped(Context ctx, String domain, String selector) {
        if (ctx == null || normalizeDomain(domain).isEmpty() || selector == null) return false;
        synchronized (LOCK) {
            List<String> list = getZapped(ctx, domain);
            if (!list.remove(selector.trim())) return false;
            if (list.isEmpty()) prefs(ctx).edit().remove(zapKey(domain)).apply();
            else prefs(ctx).edit().putString(zapKey(domain), new JSONArray(list).toString()).apply();
            return true;
        }
    }

    /** Clears every zapped selector for a domain. */
    public static void resetZapped(Context ctx, String domain) {
        if (ctx == null || normalizeDomain(domain).isEmpty()) return;
        synchronized (LOCK) {
            prefs(ctx).edit().remove(zapKey(domain)).apply();
        }
    }

    /** How many selectors are zapped on a domain (for badge/UI). */
    public static int zappedCount(Context ctx, String domain) {
        return getZapped(ctx, domain).size();
    }

    /** Alias of {@link #zappedCount(Context, String)}. */
    public static int countZapped(Context ctx, String domain) {
        return zappedCount(ctx, domain);
    }

    // ==================================================================
    // Bangs — "!yt lofi" style search shortcuts
    // ==================================================================

    /** Built-in bangs: shortcut -> {label, URL template with %s}. "AI" is special. */
    private static final Map<String, String[]> BUILTIN_BANGS = new LinkedHashMap<>();
    static {
        BUILTIN_BANGS.put("yt",  new String[]{"YouTube",   "https://www.youtube.com/results?search_query=%s"});
        BUILTIN_BANGS.put("amz", new String[]{"Amazon.in", "https://www.amazon.in/s?k=%s"});
        BUILTIN_BANGS.put("fk",  new String[]{"Flipkart",  "https://www.flipkart.com/search?q=%s"});
        BUILTIN_BANGS.put("w",   new String[]{"Wikipedia", "https://en.wikipedia.org/wiki/Special:Search?search=%s"});
        BUILTIN_BANGS.put("gh",  new String[]{"GitHub",    "https://github.com/search?q=%s"});
        BUILTIN_BANGS.put("r",   new String[]{"Reddit",    "https://www.reddit.com/search/?q=%s"});
        BUILTIN_BANGS.put("g",   new String[]{"Google",    "https://www.google.com/search?q=%s"});
        BUILTIN_BANGS.put("ai",  new String[]{"Ask AI",    "AI"});
    }

    public static boolean isBangsOn(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean("bangs_on", true);
    }

    public static void setBangsOn(Context ctx, boolean on) {
        if (ctx != null) prefs(ctx).edit().putBoolean("bangs_on", on).apply();
    }

    /** Custom bangs from pref "bangs_custom": shortcut (no "!") -> template with %s. */
    public static Map<String, String> getCustomBangs(Context ctx) {
        Map<String, String> out = new LinkedHashMap<>();
        if (ctx == null) return out;
        try {
            String raw = prefs(ctx).getString("bangs_custom", null);
            if (raw == null) return out;
            JSONObject obj = new JSONObject(raw);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                String v = obj.optString(k, "");
                if (!k.isEmpty() && !v.isEmpty()) out.put(k.toLowerCase(Locale.US), v);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Adds/replaces a custom bang. Shortcut may be given with or without "!". */
    public static boolean setCustomBang(Context ctx, String shortcut, String template) {
        if (ctx == null || shortcut == null || template == null) return false;
        String key = shortcut.trim().toLowerCase(Locale.US);
        if (key.startsWith("!")) key = key.substring(1);
        String tpl = template.trim();
        if (key.isEmpty() || key.contains(" ") || tpl.isEmpty()) return false;
        synchronized (LOCK) {
            Map<String, String> map = getCustomBangs(ctx);
            map.put(key, tpl);
            prefs(ctx).edit().putString("bangs_custom", new JSONObject(map).toString()).apply();
            return true;
        }
    }

    public static boolean removeCustomBang(Context ctx, String shortcut) {
        if (ctx == null || shortcut == null) return false;
        String key = shortcut.trim().toLowerCase(Locale.US);
        if (key.startsWith("!")) key = key.substring(1);
        synchronized (LOCK) {
            Map<String, String> map = getCustomBangs(ctx);
            if (map.remove(key) == null) return false;
            prefs(ctx).edit().putString("bangs_custom", new JSONObject(map).toString()).apply();
            return true;
        }
    }

    /**
     * Resolves a bang query. Returns {@code {url, restOfQuery}}, or
     * {@code {"AI", restOfQuery}} for !ai (caller routes it to the AI), or
     * null when bangs are off / the text is not a known bang. Custom bangs
     * override built-ins with the same shortcut.
     */
    public static String[] resolveBang(Context ctx, String query) {
        if (ctx == null || query == null || !isBangsOn(ctx)) return null;
        String q = query.trim();
        if (!q.startsWith("!") || q.length() < 2) return null;
        int space = q.indexOf(' ');
        String shortcut = (space < 0 ? q.substring(1) : q.substring(1, space))
                .toLowerCase(Locale.US);
        String rest = space < 0 ? "" : q.substring(space + 1).trim();
        if (shortcut.isEmpty()) return null;

        String template = getCustomBangs(ctx).get(shortcut);
        if (template == null) {
            String[] builtin = BUILTIN_BANGS.get(shortcut);
            if (builtin == null) return null;
            template = builtin[1];
        }
        if ("AI".equals(template)) return new String[]{"AI", rest};
        String encoded;
        try {
            encoded = URLEncoder.encode(rest, "UTF-8");
        } catch (Exception e) {
            encoded = Uri.encode(rest);
        }
        String url = template.contains("%s")
                ? template.replace("%s", encoded)
                : template + encoded;
        return new String[]{url, rest};
    }

    /**
     * Every bang for UI/badge: rows of {@code {"!yt", "YouTube", template}}.
     * Custom bangs are labelled "Custom" and replace a built-in row with the
     * same shortcut.
     */
    public static List<String[]> bangList(Context ctx) {
        Map<String, String[]> rows = new LinkedHashMap<>();
        for (Map.Entry<String, String[]> e : BUILTIN_BANGS.entrySet()) {
            rows.put(e.getKey(), new String[]{"!" + e.getKey(), e.getValue()[0], e.getValue()[1]});
        }
        for (Map.Entry<String, String> e : getCustomBangs(ctx).entrySet()) {
            rows.put(e.getKey(), new String[]{"!" + e.getKey(), "Custom", e.getValue()});
        }
        return new ArrayList<>(rows.values());
    }

    // ==================================================================
    // Filter lists + manual whitelist/blocklist
    // ==================================================================

    /** Callback for {@link #updateFilterLists(Context, CountCallback)}. */
    public interface CountCallback {
        /** Total custom hosts now active; delivered on the main thread. */
        void onCount(int count);
    }

    private static final String FILTER_URLS_KEY = "filter_list_urls";
    private static final String FILTER_COUNT_KEY = "filter_hosts_count";
    private static final String FILTER_UPDATED_KEY = "filter_hosts_updated";
    private static final String CUSTOM_HOSTS_FILE = "custom_hosts.txt";

    // Manual lists share the exact StringSet keys SoraAdBlocker/DevTools use.
    private static final String MANUAL_WHITE_KEY = "adblock_whitelist";
    private static final String MANUAL_BLOCK_KEY = "adblock_custom_block";

    public static List<String> getFilterListUrls(Context ctx) {
        List<String> out = new ArrayList<>();
        if (ctx == null) return out;
        try {
            String raw = prefs(ctx).getString(FILTER_URLS_KEY, null);
            if (raw == null) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Alias of {@link #getFilterListUrls(Context)}. */
    public static List<String> listFilterListUrls(Context ctx) {
        return getFilterListUrls(ctx);
    }

    public static boolean addFilterListUrl(Context ctx, String url) {
        if (ctx == null || url == null) return false;
        String u = url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false;
        synchronized (LOCK) {
            List<String> list = getFilterListUrls(ctx);
            if (list.contains(u)) return false;
            list.add(u);
            prefs(ctx).edit().putString(FILTER_URLS_KEY, new JSONArray(list).toString()).apply();
            return true;
        }
    }

    public static boolean removeFilterListUrl(Context ctx, String url) {
        if (ctx == null || url == null) return false;
        synchronized (LOCK) {
            List<String> list = getFilterListUrls(ctx);
            if (!list.remove(url.trim())) return false;
            prefs(ctx).edit().putString(FILTER_URLS_KEY, new JSONArray(list).toString()).apply();
            return true;
        }
    }

    /** Host count from the last successful filter-list update. */
    public static int customHostsCount(Context ctx) {
        return ctx == null ? 0 : prefs(ctx).getInt(FILTER_COUNT_KEY, 0);
    }

    /** Epoch millis of the last successful filter-list update (0 = never). */
    public static long filterListsUpdatedAt(Context ctx) {
        return ctx == null ? 0 : prefs(ctx).getLong(FILTER_UPDATED_KEY, 0);
    }

    private static volatile Set<String> customHostsCache = null;

    /**
     * Custom filter hosts from filesDir/custom_hosts.txt, cached in memory.
     * Returns a copy so callers cannot mutate the cache. First call does
     * file IO; keep it off the hot path (SoraAdBlocker merges the same file
     * into its own blocklist).
     */
    public static Set<String> loadCustomHosts(Context ctx) {
        Set<String> cache = customHostsCache;
        if (cache != null) return new HashSet<>(cache);
        return reloadCustomHostsCache(ctx);
    }

    /** Forces a re-read of custom_hosts.txt into the cache; returns a copy. */
    public static Set<String> reloadCustomHostsCache(Context ctx) {
        Set<String> hosts = new HashSet<>();
        if (ctx != null) {
            File f = new File(ctx.getApplicationContext().getFilesDir(), CUSTOM_HOSTS_FILE);
            if (f.exists()) {
                BufferedReader r = null;
                try {
                    r = new BufferedReader(new FileReader(f));
                    String line;
                    while ((line = r.readLine()) != null && hosts.size() < 500000) {
                        String h = line.trim().toLowerCase(Locale.US);
                        if (!h.isEmpty() && !h.startsWith("#")) hosts.add(h);
                    }
                } catch (Exception ignored) {
                } finally {
                    if (r != null) try { r.close(); } catch (Exception ignored) {}
                }
            }
        }
        customHostsCache = hosts;
        return new HashSet<>(hosts);
    }

    /**
     * Downloads every saved filter list on a background thread, parses
     * hosts-file lines ("0.0.0.0 domain") and Adblock domain rules
     * ("||domain^") into filesDir/custom_hosts.txt, refreshes this cache
     * and SoraAdBlocker's merged blocklist, then reports the host count.
     * If every download fails or parses to zero hosts, the previous file
     * and count are kept (a dead list URL never wipes working filters).
     */
    public static void updateFilterLists(final Context ctx, final CountCallback callback) {
        if (ctx == null) {
            if (callback != null) callback.onCount(0);
            return;
        }
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                int count = downloadAndStoreFilterLists(app);
                if (callback != null) {
                    final int result = count;
                    new Handler(Looper.getMainLooper()).post(new Runnable() {
                        @Override public void run() {
                            try { callback.onCount(result); } catch (Exception ignored) {}
                        }
                    });
                }
            }
        }, "sora-filter-update").start();
    }

    private static int downloadAndStoreFilterLists(Context app) {
        List<String> urls = getFilterListUrls(app);
        Set<String> hosts = new TreeSet<>();
        for (String url : urls) {
            try {
                String body = httpGetText(url, 16 * 1024 * 1024);
                if (body != null) parseFilterLines(body, hosts);
            } catch (Exception ignored) {}
            if (hosts.size() >= 500000) break;
        }
        if (hosts.isEmpty()) {
            // Nothing usable came back: keep whatever already works.
            return customHostsCount(app);
        }
        File dir = app.getFilesDir();
        File tmp = new File(dir, CUSTOM_HOSTS_FILE + ".tmp");
        File dst = new File(dir, CUSTOM_HOSTS_FILE);
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            StringBuilder sb = new StringBuilder();
            for (String h : hosts) sb.append(h).append('\n');
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.close();
            out = null;
            if (!tmp.renameTo(dst)) {
                // Rename can fail across odd filesystems; fall back to copy.
                FileOutputStream copy = new FileOutputStream(dst);
                copy.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                copy.close();
                tmp.delete();
            }
        } catch (Exception e) {
            try { tmp.delete(); } catch (Exception ignored) {}
            return customHostsCount(app);
        } finally {
            if (out != null) try { out.close(); } catch (Exception ignored) {}
        }
        prefs(app).edit()
                .putInt(FILTER_COUNT_KEY, hosts.size())
                .putLong(FILTER_UPDATED_KEY, System.currentTimeMillis())
                .apply();
        reloadCustomHostsCache(app);
        try { SoraAdBlocker.get(app).reloadCustomHosts(); } catch (Exception ignored) {}
        return hosts.size();
    }

    /** Extracts blockable domains from hosts/Adblock list text into {@code into}. */
    static void parseFilterLines(String body, Set<String> into) {
        if (body == null) return;
        String[] lines = body.split("\n");
        for (String rawLine : lines) {
            if (into.size() >= 500000) return;
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")
                    || line.startsWith("[")) continue;
            if (line.startsWith("@@")) continue;              // exception rule
            if (line.contains("##") || line.contains("#@#")) continue; // cosmetic
            String domain = null;
            if (line.startsWith("||")) {
                String rest = line.substring(2);
                int end = rest.length();
                for (char c : new char[]{'^', '/', '$', ':', '*', '|', ' '}) {
                    int i = rest.indexOf(c);
                    if (i >= 0 && i < end) end = i;
                }
                domain = rest.substring(0, end);
            } else if (line.startsWith("|http://") || line.startsWith("|https://")) {
                domain = normalizeDomain(line.substring(1));
            } else {
                // hosts format: "0.0.0.0 domain" / "127.0.0.1 domain" / "::1 domain",
                // or a bare domain line. Inline comments start with #.
                int hash = line.indexOf('#');
                if (hash >= 0) line = line.substring(0, hash).trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                if (parts.length >= 2 && isIpToken(parts[0])) domain = parts[1];
                else if (parts.length == 1) domain = parts[0];
            }
            if (domain == null) continue;
            domain = normalizeDomain(domain);
            if (isValidDomain(domain)
                    && !domain.equals("localhost")
                    && !domain.endsWith(".localhost")
                    && !domain.endsWith(".local")) {
                into.add(domain);
            }
        }
    }

    private static boolean isIpToken(String s) {
        if (s == null || s.isEmpty()) return false;
        if (s.contains(":")) return true; // IPv6 literal
        boolean digitOrDot = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isDigit(c) && c != '.') { digitOrDot = false; break; }
        }
        return digitOrDot && s.contains(".");
    }

    // ---- manual whitelist / blocklist (shared keys with SoraAdBlocker) ----

    private static List<String> manualList(Context ctx, String key) {
        List<String> out = new ArrayList<>();
        if (ctx == null) return out;
        try {
            Set<String> set = prefs(ctx).getStringSet(key, null);
            if (set != null) out.addAll(set);
        } catch (Exception ignored) {}
        Collections.sort(out);
        return out;
    }

    private static boolean manualAdd(Context ctx, String key, String domain) {
        if (ctx == null) return false;
        String d = normalizeDomain(domain);
        if (!isValidDomain(d)) return false;
        synchronized (LOCK) {
            Set<String> set = new HashSet<>();
            try {
                Set<String> cur = prefs(ctx).getStringSet(key, null);
                if (cur != null) set.addAll(cur);
            } catch (Exception ignored) {}
            if (!set.add(d)) return false;
            prefs(ctx).edit().putStringSet(key, set).apply();
        }
        refreshAdBlocker(ctx);
        return true;
    }

    private static boolean manualRemove(Context ctx, String key, String domain) {
        if (ctx == null) return false;
        String d = normalizeDomain(domain);
        if (d.isEmpty()) return false;
        synchronized (LOCK) {
            Set<String> set = new HashSet<>();
            try {
                Set<String> cur = prefs(ctx).getStringSet(key, null);
                if (cur != null) set.addAll(cur);
            } catch (Exception ignored) {}
            if (!set.remove(d)) return false;
            prefs(ctx).edit().putStringSet(key, set).apply();
        }
        refreshAdBlocker(ctx);
        return true;
    }

    private static void refreshAdBlocker(Context ctx) {
        try { SoraAdBlocker.get(ctx).refreshManualLists(); } catch (Exception ignored) {}
    }

    public static boolean addManualWhitelist(Context ctx, String domain) {
        return manualAdd(ctx, MANUAL_WHITE_KEY, domain);
    }

    public static boolean removeManualWhitelist(Context ctx, String domain) {
        return manualRemove(ctx, MANUAL_WHITE_KEY, domain);
    }

    public static List<String> listManualWhitelist(Context ctx) {
        return manualList(ctx, MANUAL_WHITE_KEY);
    }

    public static boolean isManualWhitelisted(Context ctx, String host) {
        String h = normalizeDomain(host);
        if (h.isEmpty()) return false;
        for (String d : manualList(ctx, MANUAL_WHITE_KEY)) {
            if (h.equals(d) || h.endsWith("." + d)) return true;
        }
        return false;
    }

    public static boolean addManualBlock(Context ctx, String domain) {
        return manualAdd(ctx, MANUAL_BLOCK_KEY, domain);
    }

    public static boolean removeManualBlock(Context ctx, String domain) {
        return manualRemove(ctx, MANUAL_BLOCK_KEY, domain);
    }

    public static List<String> listManualBlock(Context ctx) {
        return manualList(ctx, MANUAL_BLOCK_KEY);
    }

    public static boolean isManualBlocked(Context ctx, String host) {
        String h = normalizeDomain(host);
        if (h.isEmpty()) return false;
        for (String d : manualList(ctx, MANUAL_BLOCK_KEY)) {
            if (h.equals(d) || h.endsWith("." + d)) return true;
        }
        return false;
    }

    // ==================================================================
    // Pulse RSS
    // ==================================================================

    private static final String FEEDS_KEY = "pulse_feeds";

    public static List<String> getFeeds(Context ctx) {
        List<String> out = new ArrayList<>();
        if (ctx == null) return out;
        try {
            String raw = prefs(ctx).getString(FEEDS_KEY, null);
            if (raw == null) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static boolean addFeed(Context ctx, String url) {
        if (ctx == null || url == null) return false;
        String u = url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false;
        synchronized (LOCK) {
            List<String> list = getFeeds(ctx);
            if (list.contains(u)) return false;
            list.add(u);
            prefs(ctx).edit().putString(FEEDS_KEY, new JSONArray(list).toString()).apply();
            return true;
        }
    }

    public static boolean removeFeed(Context ctx, String url) {
        if (ctx == null || url == null) return false;
        synchronized (LOCK) {
            List<String> list = getFeeds(ctx);
            if (!list.remove(url.trim())) return false;
            prefs(ctx).edit().putString(FEEDS_KEY, new JSONArray(list).toString()).apply();
            return true;
        }
    }

    /**
     * Blocking RSS/Atom fetch+parse. Rows are
     * {@code {title, link, description, date, source}}; description is
     * plain text (HTML stripped, max ~500 chars). Never null — an
     * unreachable or malformed feed returns an empty list. Call off the
     * main thread.
     */
    public static List<String[]> parseFeed(String url) {
        List<String[]> items = new ArrayList<>();
        if (url == null || url.trim().isEmpty()) return items;
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            conn = openGet(url.trim(), 12000, 15000);
            if (conn == null) return items;
            in = bodyStream(conn);
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(true);
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(in, null); // encoding from XML declaration

            String feedTitle = "";
            String sourceFallback = normalizeDomain(url);
            boolean inItem = false;
            String title = "", link = "", desc = "", date = "";
            String currentTag = null;
            StringBuilder text = new StringBuilder();

            int event = parser.getEventType();
            while (event != XmlPullParser.END_DOCUMENT && items.size() < 100) {
                if (event == XmlPullParser.START_TAG) {
                    String tag = localName(parser);
                    if (tag.equals("item") || tag.equals("entry")) {
                        inItem = true;
                        title = ""; link = ""; desc = ""; date = "";
                    } else if (inItem && tag.equals("link")) {
                        // Atom carries the URL in href; RSS in element text.
                        String href = parser.getAttributeValue(null, "href");
                        String rel = parser.getAttributeValue(null, "rel");
                        if (href != null && !href.isEmpty()
                                && (rel == null || rel.equals("alternate"))) {
                            link = href.trim();
                        }
                    }
                    currentTag = tag;
                    text.setLength(0);
                } else if (event == XmlPullParser.TEXT) {
                    if (currentTag != null && parser.getText() != null) {
                        text.append(parser.getText());
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    String tag = localName(parser);
                    String value = text.toString().trim();
                    if (tag.equals("item") || tag.equals("entry")) {
                        if (!title.isEmpty() || !link.isEmpty()) {
                            items.add(new String[]{
                                    title, link, cleanText(desc, 500), date,
                                    feedTitle.isEmpty() ? sourceFallback : feedTitle});
                        }
                        inItem = false;
                    } else if (!inItem && tag.equals("title") && feedTitle.isEmpty()
                            && !value.isEmpty()) {
                        feedTitle = cleanText(value, 120);
                    } else if (inItem) {
                        if (tag.equals("title") && title.isEmpty()) title = cleanText(value, 300);
                        else if (tag.equals("link") && link.isEmpty() && !value.isEmpty()) link = value;
                        else if ((tag.equals("description") || tag.equals("summary"))
                                && desc.isEmpty()) desc = value;
                        else if (tag.equals("encoded") && desc.isEmpty()) desc = value;
                        else if (tag.equals("content") && desc.isEmpty()) desc = value;
                        else if ((tag.equals("pubDate") || tag.equals("published")
                                || tag.equals("updated") || tag.equals("date"))
                                && date.isEmpty()) date = value;
                    }
                    currentTag = null;
                    text.setLength(0);
                }
                event = parser.next();
            }
        } catch (Exception ignored) {
            // Partial items already collected are still useful.
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
        return items;
    }

    private static String localName(XmlPullParser parser) {
        String name = parser.getName();
        if (name == null) return "";
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        return name;
    }

    /** Blocking: parses every saved feed and merges rows in feed order. */
    public static List<String[]> fetchAllFeeds(Context ctx) {
        List<String[]> all = new ArrayList<>();
        for (String url : getFeeds(ctx)) {
            all.addAll(parseFeed(url));
            if (all.size() >= 300) break;
        }
        return all;
    }

    // ==================================================================
    // Page Watcher
    // ==================================================================

    private static final String WATCHERS_KEY = "watchers";
    /** JobScheduler id for the single periodic watcher job. */
    public static final int WATCH_JOB_ID = 12012;
    private static final String WATCH_CHANNEL = "sora_watch";

    // Watcher JSON fields, exactly: url, label, keyword, intervalH, wifi,
    // paused, lastChecked, hash, title.

    /** All watchers as fresh JSONObject copies (safe to mutate for UI). */
    public static List<JSONObject> getWatchers(Context ctx) {
        List<JSONObject> out = new ArrayList<>();
        if (ctx == null) return out;
        try {
            String raw = prefs(ctx).getString(WATCHERS_KEY, null);
            if (raw == null) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && !o.optString("url", "").isEmpty()) out.add(normalizeWatcher(o));
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Fills any missing field with its default; keeps only the known fields. */
    private static JSONObject normalizeWatcher(JSONObject o) {
        JSONObject w = new JSONObject();
        try {
            w.put("url", o.optString("url", ""));
            w.put("label", o.optString("label", ""));
            w.put("keyword", o.optString("keyword", ""));
            double intervalH = o.optDouble("intervalH", 6);
            if (intervalH < 0.25) intervalH = 0.25;
            if (intervalH > 24 * 7) intervalH = 24 * 7;
            w.put("intervalH", intervalH);
            w.put("wifi", o.optBoolean("wifi", false));
            w.put("paused", o.optBoolean("paused", false));
            w.put("lastChecked", o.optLong("lastChecked", 0));
            w.put("hash", o.optString("hash", ""));
            w.put("title", o.optString("title", ""));
        } catch (Exception ignored) {}
        return w;
    }

    private static void saveWatchers(Context ctx, List<JSONObject> watchers) {
        JSONArray arr = new JSONArray();
        for (JSONObject w : watchers) arr.put(normalizeWatcher(w));
        prefs(ctx).edit().putString(WATCHERS_KEY, arr.toString()).apply();
    }

    /**
     * Adds a watcher (or replaces the one with the same URL, keeping its
     * hash/lastChecked/title). intervalH may be fractional; minimum 0.25h
     * (JobScheduler's 15-minute floor). Returns the stored watcher, or null
     * for a bad URL. Call {@link #schedule(Context)} afterwards.
     */
    public static JSONObject addWatcher(Context ctx, String url, String label,
                                        String keyword, double intervalH, boolean wifiOnly) {
        if (ctx == null || url == null) return null;
        String u = url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) return null;
        synchronized (LOCK) {
            List<JSONObject> list = getWatchers(ctx);
            JSONObject existing = null;
            for (JSONObject w : list) {
                if (u.equals(w.optString("url", ""))) { existing = w; break; }
            }
            JSONObject w = existing != null ? existing : new JSONObject();
            try {
                w.put("url", u);
                w.put("label", label == null ? "" : label.trim());
                w.put("keyword", keyword == null ? "" : keyword.trim());
                w.put("intervalH", intervalH);
                w.put("wifi", wifiOnly);
                if (existing == null) {
                    w.put("paused", false);
                    w.put("lastChecked", 0);
                    w.put("hash", "");
                    w.put("title", "");
                    list.add(w);
                }
            } catch (Exception ignored) {}
            JSONObject stored = normalizeWatcher(w);
            if (existing != null) list.set(list.indexOf(existing), stored);
            saveWatchers(ctx, list);
            return stored;
        }
    }

    public static boolean removeWatcher(Context ctx, String url) {
        if (ctx == null || url == null) return false;
        synchronized (LOCK) {
            List<JSONObject> list = getWatchers(ctx);
            boolean removed = false;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (url.trim().equals(list.get(i).optString("url", ""))) {
                    list.remove(i);
                    removed = true;
                }
            }
            if (removed) saveWatchers(ctx, list);
            return removed;
        }
    }

    /** Replaces the stored watcher with the same URL. False if not found. */
    public static boolean updateWatcher(Context ctx, JSONObject watcher) {
        if (ctx == null || watcher == null) return false;
        String url = watcher.optString("url", "");
        if (url.isEmpty()) return false;
        synchronized (LOCK) {
            List<JSONObject> list = getWatchers(ctx);
            for (int i = 0; i < list.size(); i++) {
                if (url.equals(list.get(i).optString("url", ""))) {
                    list.set(i, normalizeWatcher(watcher));
                    saveWatchers(ctx, list);
                    return true;
                }
            }
            return false;
        }
    }

    public static boolean setWatcherPaused(Context ctx, String url, boolean paused) {
        if (ctx == null || url == null) return false;
        synchronized (LOCK) {
            List<JSONObject> list = getWatchers(ctx);
            for (JSONObject w : list) {
                if (url.trim().equals(w.optString("url", ""))) {
                    try { w.put("paused", paused); } catch (Exception ignored) {}
                    saveWatchers(ctx, list);
                    return true;
                }
            }
            return false;
        }
    }

    public static JSONObject getWatcher(Context ctx, String url) {
        if (url == null) return null;
        for (JSONObject w : getWatchers(ctx)) {
            if (url.trim().equals(w.optString("url", ""))) return w;
        }
        return null;
    }

    /**
     * (Re)schedules the single periodic watcher job at the smallest active
     * interval (15-minute floor). Network constraint is UNMETERED when every
     * active watcher is wifi-only, else ANY (wifi-only watchers are then
     * skipped on metered networks inside the check). Cancels the job when
     * no watcher is active. Persisted across reboot when the
     * RECEIVE_BOOT_COMPLETED permission is present, plain otherwise.
     * Returns true when a job is scheduled (or correctly cancelled).
     */
    public static boolean schedule(Context ctx) {
        if (ctx == null) return false;
        Context app = ctx.getApplicationContext();
        try {
            JobScheduler scheduler =
                    (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return false;
            List<JSONObject> active = new ArrayList<>();
            for (JSONObject w : getWatchers(app)) {
                if (!w.optBoolean("paused", false)) active.add(w);
            }
            if (active.isEmpty()) {
                scheduler.cancel(WATCH_JOB_ID);
                return true;
            }
            double minHours = Double.MAX_VALUE;
            boolean allWifi = true;
            for (JSONObject w : active) {
                minHours = Math.min(minHours, w.optDouble("intervalH", 6));
                if (!w.optBoolean("wifi", false)) allWifi = false;
            }
            long periodMs = Math.max(15L * 60L * 1000L, (long) (minHours * 3600000.0));
            long flexMs = Math.max(5L * 60L * 1000L, periodMs / 2);
            int network = allWifi
                    ? JobInfo.NETWORK_TYPE_UNMETERED
                    : JobInfo.NETWORK_TYPE_ANY;
            ComponentName component = new ComponentName(app, SoraWatchJobService.class);
            JobInfo.Builder builder = new JobInfo.Builder(WATCH_JOB_ID, component)
                    .setPeriodic(periodMs, flexMs)
                    .setRequiredNetworkType(network);
            try {
                builder.setPersisted(true);
                return scheduler.schedule(builder.build()) == JobScheduler.RESULT_SUCCESS;
            } catch (SecurityException noBootPermission) {
                JobInfo plain = new JobInfo.Builder(WATCH_JOB_ID, component)
                        .setPeriodic(periodMs, flexMs)
                        .setRequiredNetworkType(network)
                        .build();
                return scheduler.schedule(plain) == JobScheduler.RESULT_SUCCESS;
            }
        } catch (Exception e) {
            return false;
        }
    }

    public static void cancelSchedule(Context ctx) {
        if (ctx == null) return;
        try {
            JobScheduler scheduler = (JobScheduler) ctx.getApplicationContext()
                    .getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler != null) scheduler.cancel(WATCH_JOB_ID);
        } catch (Exception ignored) {}
    }

    /**
     * Blocking check of one watcher: fetches the page, strips
     * script/style/tags, normalises whitespace and hashes the text (or,
     * when a keyword is set, the text window around the keyword — so only
     * changes near the keyword count). Updates lastChecked/hash/title in
     * the store and in the passed object. Returns true only on a real
     * change; the first successful check just sets the baseline.
     * Call off the main thread.
     */
    public static boolean checkOne(Context ctx, JSONObject watcher) {
        if (ctx == null || watcher == null) return false;
        String url = watcher.optString("url", "");
        if (url.isEmpty()) return false;
        String oldHash = watcher.optString("hash", "");
        String keyword = watcher.optString("keyword", "").trim();

        String html = null;
        try {
            html = httpGetText(url, 1500 * 1024);
        } catch (Exception ignored) {}
        long now = System.currentTimeMillis();
        if (html == null) {
            persistWatcherFields(ctx, watcher, now, oldHash, watcher.optString("title", ""));
            return false;
        }
        String title = extractTitle(html);
        String text = htmlToText(html);
        String basis;
        if (!keyword.isEmpty()) {
            basis = snippetFor(text, keyword);
            if (basis == null) basis = ""; // keyword absent is its own state
        } else {
            basis = text;
        }
        String newHash = sha256Hex(basis.toLowerCase(Locale.US));
        persistWatcherFields(ctx, watcher, now, newHash,
                title.isEmpty() ? watcher.optString("title", "") : title);
        if (oldHash.isEmpty()) return false; // baseline
        return !newHash.equals(oldHash);
    }

    /** Writes lastChecked/hash/title back without clobbering other fields. */
    private static void persistWatcherFields(Context ctx, JSONObject watcher,
                                             long lastChecked, String hash, String title) {
        try {
            watcher.put("lastChecked", lastChecked);
            watcher.put("hash", hash);
            watcher.put("title", title);
        } catch (Exception ignored) {}
        String url = watcher.optString("url", "");
        synchronized (LOCK) {
            List<JSONObject> list = getWatchers(ctx);
            for (JSONObject w : list) {
                if (url.equals(w.optString("url", ""))) {
                    try {
                        w.put("lastChecked", lastChecked);
                        w.put("hash", hash);
                        w.put("title", title);
                    } catch (Exception ignored) {}
                    saveWatchers(ctx, list);
                    return;
                }
            }
        }
    }

    /**
     * Blocking: checks every due, unpaused watcher (wifi-only ones are
     * skipped on a metered network) and notifies on change. Returns how
     * many watchers changed. Used by SoraWatchJobService; also safe to call
     * for a manual "check now" (due-ness still applies).
     */
    public static int checkDueWatchers(Context ctx) {
        if (ctx == null) return 0;
        Context app = ctx.getApplicationContext();
        boolean metered = isMetered(app);
        long now = System.currentTimeMillis();
        int changed = 0;
        for (JSONObject w : getWatchers(app)) {
            if (w.optBoolean("paused", false)) continue;
            if (w.optBoolean("wifi", false) && metered) continue;
            long intervalMs = (long) (w.optDouble("intervalH", 6) * 3600000.0);
            long last = w.optLong("lastChecked", 0);
            if (last > 0 && now - last < intervalMs) continue;
            try {
                if (checkOne(app, w)) {
                    changed++;
                    String label = w.optString("label", "");
                    String title = !label.isEmpty() ? label : w.optString("title", "");
                    if (title.isEmpty()) title = normalizeDomain(w.optString("url", ""));
                    notifyChanged(app, title, w.optString("url", ""));
                }
            } catch (Exception ignored) {}
        }
        return changed;
    }

    private static boolean isMetered(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            return cm != null && cm.isActiveNetworkMetered();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Posts a "page changed" notification that opens the URL in
     * MainActivity (ACTION_VIEW). Silently no-ops if notifications are off.
     */
    public static void notifyChanged(Context ctx, String title, String url) {
        if (ctx == null || url == null || url.isEmpty()) return;
        Context app = ctx.getApplicationContext();
        try {
            NotificationManager nm = (NotificationManager)
                    app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (nm.getNotificationChannel(WATCH_CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        WATCH_CHANNEL, "Sora Page Watcher",
                        NotificationManager.IMPORTANCE_DEFAULT));
            }
            Intent intent = new Intent(app, MainActivity.class)
                    .setAction(Intent.ACTION_VIEW)
                    .setData(Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(
                    app, url.hashCode(), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            String heading = (title == null || title.trim().isEmpty())
                    ? "Page changed" : title.trim();
            Notification notification = new Notification.Builder(app, WATCH_CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setContentTitle(heading)
                    .setContentText("Page changed: " + normalizeDomain(url))
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .build();
            nm.notify(WATCH_CHANNEL, url.hashCode(), notification);
        } catch (Exception ignored) {}
    }

    /** Overload taking the watcher object (label, else page title). */
    public static void notifyChanged(Context ctx, JSONObject watcher) {
        if (watcher == null) return;
        String label = watcher.optString("label", "");
        String title = !label.isEmpty() ? label : watcher.optString("title", "");
        notifyChanged(ctx, title, watcher.optString("url", ""));
    }

    // ---- page text extraction ----

    static String extractTitle(String html) {
        if (html == null) return "";
        try {
            java.util.regex.Matcher m = Pattern
                    .compile("(?is)<title[^>]*>(.*?)</title>")
                    .matcher(html);
            if (m.find()) return cleanText(decodeEntities(m.group(1)), 200);
        } catch (Exception ignored) {}
        return "";
    }

    /** Strips script/style/noscript/comments/tags; normalised plain text. */
    static String htmlToText(String html) {
        if (html == null) return "";
        String s = html;
        s = Pattern.compile("(?is)<!--.*?-->").matcher(s).replaceAll(" ");
        s = Pattern.compile("(?is)<(script|style|noscript|svg|iframe)[^>]*>.*?</\\1>")
                .matcher(s).replaceAll(" ");
        s = Pattern.compile("(?is)<br\\s*/?>|</(p|div|li|tr|h[1-6])>")
                .matcher(s).replaceAll("\n");
        s = Pattern.compile("(?s)<[^>]+>").matcher(s).replaceAll(" ");
        s = decodeEntities(s);
        return s.replaceAll("[ \\t\\x0B\\f]+", " ")
                .replaceAll("\\n\\s*\\n+", "\n")
                .trim();
    }

    /**
     * The text window around the first keyword hit (about 160 chars each
     * side), or null when the keyword is absent.
     */
    public static String snippetFor(String text, String keyword) {
        if (text == null || keyword == null || keyword.trim().isEmpty()) return null;
        int idx = text.toLowerCase(Locale.US)
                .indexOf(keyword.trim().toLowerCase(Locale.US));
        if (idx < 0) return null;
        int from = Math.max(0, idx - 160);
        int to = Math.min(text.length(), idx + keyword.trim().length() + 160);
        return text.substring(from, to).trim();
    }

    private static String sha256Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format(Locale.US, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }

    // ==================================================================
    // Trusted sites + Safe Browsing toggle
    // ==================================================================

    private static final String TRUSTED_KEY = "trusted_sites";

    public static boolean addTrusted(Context ctx, String domain) {
        if (ctx == null) return false;
        String d = normalizeDomain(domain);
        if (!isValidDomain(d)) return false;
        synchronized (LOCK) {
            Set<String> set = trustedSet(ctx);
            if (!set.add(d)) return false;
            prefs(ctx).edit().putStringSet(TRUSTED_KEY, set).apply();
            return true;
        }
    }

    public static boolean removeTrusted(Context ctx, String domain) {
        if (ctx == null) return false;
        String d = normalizeDomain(domain);
        if (d.isEmpty()) return false;
        synchronized (LOCK) {
            Set<String> set = trustedSet(ctx);
            if (!set.remove(d)) return false;
            prefs(ctx).edit().putStringSet(TRUSTED_KEY, set).apply();
            return true;
        }
    }

    private static Set<String> trustedSet(Context ctx) {
        Set<String> set = new HashSet<>();
        try {
            Set<String> cur = prefs(ctx).getStringSet(TRUSTED_KEY, null);
            if (cur != null) set.addAll(cur);
        } catch (Exception ignored) {}
        return set;
    }

    public static List<String> getTrustedSites(Context ctx) {
        List<String> out = new ArrayList<>(trustedSet(ctx));
        Collections.sort(out);
        return out;
    }

    /** True when the host equals a trusted domain or is its subdomain. */
    public static boolean isTrusted(Context ctx, String hostOrUrl) {
        String h = normalizeDomain(hostOrUrl);
        if (h.isEmpty() || ctx == null) return false;
        for (String d : trustedSet(ctx)) {
            if (h.equals(d) || h.endsWith("." + d)) return true;
        }
        return false;
    }

    public static boolean isSafeBrowsingOn(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean("safe_browsing", true);
    }

    public static void setSafeBrowsing(Context ctx, boolean on) {
        if (ctx != null) prefs(ctx).edit().putBoolean("safe_browsing", on).apply();
    }

    // ==================================================================
    // Dock config
    // ==================================================================

    /** Every action the dock can show, in picker order. */
    public static final String[] AVAILABLE_DOCK_ACTIONS = {
            "Back", "Forward", "Home", "Tabs", "Menu",
            "Reload", "NewTab", "Search", "Share", "Bookmark",
            "History", "Downloads", "Find", "Reader", "Translate",
            "Desktop", "Incognito", "Voice", "Settings"
    };

    public static final String DEFAULT_DOCK_SLOTS = "Back,Forward,Home,Tabs,Menu";
    private static final int MAX_DOCK_SLOTS = 6;

    /** Dock slots in order; falls back to the default when unset/invalid. */
    public static List<String> getDockSlots(Context ctx) {
        List<String> out = new ArrayList<>();
        String raw = ctx == null ? null : prefs(ctx).getString("dock_slots", null);
        if (raw == null || raw.trim().isEmpty()) raw = DEFAULT_DOCK_SLOTS;
        for (String part : raw.split(",")) {
            String action = canonicalDockAction(part.trim());
            if (action != null && !out.contains(action) && out.size() < MAX_DOCK_SLOTS) {
                out.add(action);
            }
        }
        if (out.isEmpty()) {
            for (String part : DEFAULT_DOCK_SLOTS.split(",")) out.add(part);
        }
        return out;
    }

    /**
     * Saves dock slots (unknown/duplicate actions dropped, max 6).
     * An empty/invalid list resets to the default.
     */
    public static void setDockSlots(Context ctx, List<String> slots) {
        if (ctx == null) return;
        List<String> clean = new ArrayList<>();
        if (slots != null) {
            for (String s : slots) {
                String action = s == null ? null : canonicalDockAction(s.trim());
                if (action != null && !clean.contains(action)
                        && clean.size() < MAX_DOCK_SLOTS) {
                    clean.add(action);
                }
            }
        }
        String csv = clean.isEmpty() ? DEFAULT_DOCK_SLOTS : joinCsv(clean);
        prefs(ctx).edit().putString("dock_slots", csv).apply();
    }

    private static String canonicalDockAction(String name) {
        if (name == null || name.isEmpty()) return null;
        for (String action : AVAILABLE_DOCK_ACTIONS) {
            if (action.equalsIgnoreCase(name)) return action;
        }
        return null;
    }

    private static String joinCsv(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    // ==================================================================
    // Shared HTTP / text helpers
    // ==================================================================

    /** Opens a GET connection, following redirects manually (http<->https). */
    private static HttpURLConnection openGet(String url, int connectMs, int readMs)
            throws Exception {
        String current = url;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android) SoraBrowser/12");
            conn.setRequestProperty("Accept-Encoding", "gzip");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) return null;
                current = new URL(new URL(current), location).toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                return null;
            }
            return conn;
        }
        return null;
    }

    private static InputStream bodyStream(HttpURLConnection conn) throws Exception {
        InputStream in = conn.getInputStream();
        String encoding = conn.getContentEncoding();
        if (encoding != null && encoding.toLowerCase(Locale.US).contains("gzip")) {
            return new GZIPInputStream(in);
        }
        return in;
    }

    /** Blocking GET as UTF-8 text, capped at maxBytes; null on any failure. */
    private static String httpGetText(String url, int maxBytes) {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            conn = openGet(url, 12000, 20000);
            if (conn == null) return null;
            in = bodyStream(conn);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                int room = maxBytes - buffer.size();
                if (room <= 0) break;
                buffer.write(chunk, 0, Math.min(read, room));
                if (buffer.size() >= maxBytes) break;
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    /** HTML -> single-line plain text, truncated to maxChars. */
    static String cleanText(String raw, int maxChars) {
        if (raw == null) return "";
        String s = Pattern.compile("(?s)<[^>]+>").matcher(raw).replaceAll(" ");
        s = decodeEntities(s).replaceAll("\\s+", " ").trim();
        if (s.length() > maxChars) s = s.substring(0, maxChars).trim() + "...";
        return s;
    }

    private static String decodeEntities(String s) {
        if (s == null) return "";
        String out = s
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'");
        // Numeric entities (decimal and hex), bounded loop.
        try {
            java.util.regex.Matcher m = Pattern.compile("&#(x[0-9a-fA-F]+|\\d+);")
                    .matcher(out);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String code = m.group(1);
                int cp;
                try {
                    cp = code.startsWith("x")
                            ? Integer.parseInt(code.substring(1), 16)
                            : Integer.parseInt(code);
                } catch (NumberFormatException e) {
                    cp = ' ';
                }
                String replacement = (cp > 0 && cp < 0x110000)
                        ? new String(Character.toChars(cp)) : " ";
                m.appendReplacement(sb,
                        java.util.regex.Matcher.quoteReplacement(replacement));
            }
            m.appendTail(sb);
            out = sb.toString();
        } catch (Exception ignored) {}
        return out.replace("&amp;", "&");
    }
}
