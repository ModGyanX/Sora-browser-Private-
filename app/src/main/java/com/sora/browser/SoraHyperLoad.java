package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Hyper-Load speculative engine (v9).
 * androidx.webkit Profile.preconnect/prefetchUrlAsync reflection guards se —
 * library runtime pe ho to use, warna DNS + TLS socket warm-up + halka
 * prefetch (HEAD, phir chhota ranged GET) background me. HTTPS only,
 * incognito me kabhi nahi, Wi-Fi Only option, query badle to purana cancel.
 */
public class SoraHyperLoad {
    private final Context ctx;
    private final SharedPreferences prefs;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final ConcurrentHashMap<String, Long> warmed = new ConcurrentHashMap<>();
    private volatile Future<?> prefetchFuture;
    private volatile int generation;
    private volatile Object cancelSignal; // androidx.webkit CancellationSignal (reflection)

    public SoraHyperLoad(Context c) {
        ctx = c.getApplicationContext();
        prefs = ctx.getSharedPreferences("sora", Context.MODE_PRIVATE);
    }

    public boolean enabled() { return prefs.getBoolean("hyperload", true); }
    public boolean wifiOnly() { return prefs.getBoolean("hyperload_wifi", false); }

    private boolean networkOk() {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            if (cap == null) return false;
            if (!cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false;
            // Data Saver ON: mobile data pe prefetch/preconnect band (Wi-Fi pe chalega)
            if (prefs.getBoolean("data_saver", false)
                    && !cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return false;
            if (wifiOnly() && !cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return false;
            // Data saver guardrail: metered + saver on ho to prefetch nahi
            try {
                if (cm.getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
                        && cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false)
                    return false;
            } catch (Exception ignored) {}
            return true;
        } catch (Exception e) { return false; }
    }

    private boolean guard(String url, boolean incognito) {
        if (incognito || !enabled() || url == null) return false;
        if (!url.startsWith("https://")) return false;
        return networkOk();
    }

    /** Origin preconnect: DNS resolve + TCP/TLS socket warm (ya webkit Profile). */
    public void preconnect(String url, boolean incognito) {
        if (!guard(url, incognito)) return;
        final String host;
        try { host = Uri.parse(url).getHost(); } catch (Exception e) { return; }
        if (host == null || host.isEmpty()) return;
        long now = System.currentTimeMillis();
        Long last = warmed.get(host);
        if (last != null && now - last < 60000) return;
        warmed.put(host, now);
        if (webkitPreconnect(url)) return;
        pool.execute(() -> {
            Socket s = null;
            try {
                InetAddress addr = InetAddress.getByName(host);
                s = new Socket();
                s.connect(new InetSocketAddress(addr, 443), 2500);
                // TLS handshake warm-up ki koshish (fail ho to bhi DNS/TCP cache garam)
                try {
                    javax.net.ssl.SSLSocketFactory f =
                            (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
                    javax.net.ssl.SSLSocket ssl = (javax.net.ssl.SSLSocket)
                            f.createSocket(s, host, 443, true);
                    ssl.setSoTimeout(2500);
                    ssl.startHandshake();
                    ssl.close();
                    s = null;
                } catch (Exception ignored) {}
            } catch (Exception ignored) {
            } finally {
                if (s != null) try { s.close(); } catch (Exception ignored) {}
            }
        });
    }

    /** Top 1-2 HTTPS URLs prefetch. Query badle to cancelPrefetch() purana rokta hai. */
    public void prefetch(List<String> urls, boolean incognito) {
        cancelPrefetch();
        if (urls == null || urls.isEmpty() || incognito || !enabled() || !networkOk()) return;
        final int gen = generation;
        Set<String> picked = new LinkedHashSet<>();
        for (String u : urls) {
            if (u != null && u.startsWith("https://")) picked.add(u);
            if (picked.size() >= 2) break;
        }
        if (picked.isEmpty()) return;
        if (webkitPrefetch(picked)) return;
        prefetchFuture = pool.submit(() -> {
            for (String u : picked) {
                if (gen != generation || Thread.currentThread().isInterrupted()) return;
                preconnect(u, false);
                HttpURLConnection c = null;
                InputStream in = null;
                try {
                    c = (HttpURLConnection) new URL(u).openConnection();
                    c.setConnectTimeout(3500); c.setReadTimeout(3500);
                    c.setRequestMethod("GET");
                    c.setRequestProperty("Range", "bytes=0-65535");
                    c.setRequestProperty("User-Agent", "SoraBrowser/9.0 HyperLoad");
                    c.setInstanceFollowRedirects(true);
                    int code = c.getResponseCode();
                    if (code >= 200 && code < 400) {
                        in = c.getInputStream();
                        byte[] buf = new byte[8192]; int total = 0, n;
                        while (total < 65536 && (n = in.read(buf)) > 0) {
                            total += n;
                            if (gen != generation) return;
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (in != null) try { in.close(); } catch (Exception ignored) {}
                    if (c != null) c.disconnect();
                }
            }
        });
    }

    public void cancelPrefetch() {
        generation++;
        try {
            if (cancelSignal != null) {
                Method m = cancelSignal.getClass().getMethod("cancel");
                m.invoke(cancelSignal);
                cancelSignal = null;
            }
        } catch (Exception ignored) {}
        Future<?> f = prefetchFuture;
        if (f != null) { f.cancel(true); prefetchFuture = null; }
    }

    /** QUIC/HTTP3 prefer hints frequent HTTPS origins ke liye.
     *  androidx.webkit Profile.preferQuicFor reflection-guarded — library/API
     *  na ho to chup-chaap skip (WebView khud HTTP3 negotiate karta hai). */
    public void preferQuic(List<String> origins) {
        if (origins == null || origins.isEmpty() || !enabled()) return;
        pool.execute(() -> {
            try {
                Object profile = webkitProfile();
                if (profile == null) return;
                Method m = null;
                for (Method mm : profile.getClass().getMethods())
                    if (mm.getName().toLowerCase(java.util.Locale.US).contains("quic")) { m = mm; break; }
                if (m == null) return;
                Class<?>[] pt = m.getParameterTypes();
                for (String o : origins) {
                    if (o == null || !o.startsWith("https://")) continue;
                    try {
                        if (pt.length == 1 && pt[0] == String.class) m.invoke(profile, o);
                        else if (pt.length == 1 && java.util.Collection.class.isAssignableFrom(pt[0]))
                            m.invoke(profile, java.util.Collections.singletonList(o));
                        else if (pt.length >= 1 && pt[0] == String.class) {
                            Object[] args = new Object[pt.length]; args[0] = o;
                            for (int i = 1; i < pt.length; i++)
                                args[i] = pt[i] == boolean.class ? Boolean.TRUE : null;
                            m.invoke(profile, args);
                        }
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        });
    }

    public void shutdown() {
        cancelPrefetch();
        try { pool.shutdownNow(); } catch (Exception ignored) {}
    }

    // ---- androidx.webkit reflection guards (library na ho to chup-chaap fallback) ----
    private Object webkitProfile() {
        try {
            Class<?> feature = Class.forName("androidx.webkit.WebViewFeature");
            Method supported = feature.getMethod("isFeatureSupported", String.class);
            Object ok = supported.invoke(null, "PROFILE_STORE");
            if (!Boolean.TRUE.equals(ok)) return null;
            Class<?> store = Class.forName("androidx.webkit.ProfileStore");
            Method getInstance = store.getMethod("getInstance");
            Object inst = getInstance.invoke(null);
            Method getDefault = store.getMethod("getDefaultProfile");
            return getDefault.invoke(inst);
        } catch (Throwable t) { return null; }
    }
    private boolean webkitPreconnect(String url) {
        try {
            Object profile = webkitProfile();
            if (profile == null) return false;
            Method m = profile.getClass().getMethod("preconnect", String.class);
            m.invoke(profile, url);
            return true;
        } catch (Throwable t) { return false; }
    }
    private boolean webkitPrefetch(Set<String> urls) {
        try {
            Object profile = webkitProfile();
            if (profile == null) return false;
            Class<?> csClass = Class.forName("androidx.webkit.CancellationSignal");
            Object signal = csClass.getDeclaredConstructor().newInstance();
            cancelSignal = signal;
            Method m = null;
            for (Method mm : profile.getClass().getMethods())
                if (mm.getName().equals("prefetchUrlAsync")) { m = mm; break; }
            if (m == null) return false;
            for (String u : urls) {
                Class<?>[] pt = m.getParameterTypes();
                Object[] args = new Object[pt.length];
                args[0] = u;
                for (int i = 1; i < pt.length; i++)
                    args[i] = pt[i].isAssignableFrom(csClass) ? signal : null;
                m.invoke(profile, args);
            }
            return true;
        } catch (Throwable t) { return false; }
    }
}
