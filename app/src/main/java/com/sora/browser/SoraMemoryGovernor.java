package com.sora.browser;

import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Debug;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sora Memory Governor — system memory pressure pe caches trim karta hai
 * taaki Android app ko kill na kare (tabs/session bache rahein).
 *
 * Integration (MainActivity/Application onCreate me, ek baar):
 *     SoraMemoryGovernor gov = SoraMemoryGovernor.register(this);
 *     gov.registerCache("favicons", severity -> faviconCache.trim(severity));
 *     gov.addListener((level, severity) -> { if (severity >= SoraMemoryGovernor.CRITICAL)
 *         suspendBackgroundTabs(); });
 *
 * Severity scale:
 *   LIGHT    — UI hidden / background; halki safai (image caches aadhe).
 *   MODERATE — system pressure badh raha; caches lagbhag khaali.
 *   CRITICAL — kill hone ke kareeb; sab cache drop, background kaam band.
 */
public final class SoraMemoryGovernor implements ComponentCallbacks2 {

    public static final int LIGHT = 1;
    public static final int MODERATE = 2;
    public static final int CRITICAL = 3;

    /** Cache trim callback — severity ke hisaab se kitna khaali karna hai, khud tay karo. */
    public interface CacheTrimmer {
        void trim(int severity);
    }

    /** Har trim event ki khabar (tabs suspend, prefetch band, waghera ke liye). */
    public interface TrimListener {
        void onTrim(int level, int severity);
    }

    private static SoraMemoryGovernor instance;

    private final Context appCtx;
    private final Map<String, CacheTrimmer> caches = new ConcurrentHashMap<>();
    private final List<WeakReference<TrimListener>> listeners = new ArrayList<>();
    private volatile int lastLevel = -1;
    private volatile long lastTrimAt = 0;
    private volatile int trimCount = 0;

    private SoraMemoryGovernor(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    /** Ek baar register karo; dobara call pe wahi instance milta hai. */
    public static synchronized SoraMemoryGovernor register(Context ctx) {
        if (instance == null) {
            instance = new SoraMemoryGovernor(ctx);
            instance.appCtx.registerComponentCallbacks(instance);
        }
        return instance;
    }

    public static SoraMemoryGovernor get() { return instance; }

    public static synchronized void unregister() {
        if (instance != null) {
            try { instance.appCtx.unregisterComponentCallbacks(instance); }
            catch (Throwable ignored) { }
            instance = null;
        }
    }

    // ---------------------------------------------------------------- registration

    /** Naam ke saath cache register karo; same naam dobara = purana replace. */
    public void registerCache(String name, CacheTrimmer trimmer) {
        if (name != null && trimmer != null) caches.put(name, trimmer);
    }

    public void unregisterCache(String name) {
        if (name != null) caches.remove(name);
    }

    /** Listener weak rakha jata hai — Activity leak nahi hoga. */
    public void addListener(TrimListener listener) {
        if (listener == null) return;
        synchronized (listeners) { listeners.add(new WeakReference<>(listener)); }
    }

    public void removeListener(TrimListener listener) {
        synchronized (listeners) {
            Iterator<WeakReference<TrimListener>> it = listeners.iterator();
            while (it.hasNext()) {
                TrimListener l = it.next().get();
                if (l == null || l == listener) it.remove();
            }
        }
    }

    // ---------------------------------------------------------------- ComponentCallbacks2

    @Override public void onTrimMemory(int level) {
        int severity = severityFor(level);
        if (severity == 0) return;
        lastLevel = level;
        lastTrimAt = System.currentTimeMillis();
        trimCount++;
        for (CacheTrimmer t : caches.values()) {
            try { t.trim(severity); } catch (Throwable ignored) { }
        }
        notifyListeners(level, severity);
        if (level == TRIM_MEMORY_COMPLETE) {
            // Aakhri warning — GC hint sirf yahin, har trim pe nahi (jank hota hai).
            System.gc();
        }
    }

    @Override public void onLowMemory() {
        onTrimMemory(TRIM_MEMORY_COMPLETE);
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        // Kuch nahi — sirf interface ki majboori.
    }

    private void notifyListeners(int level, int severity) {
        List<TrimListener> alive = new ArrayList<>();
        synchronized (listeners) {
            Iterator<WeakReference<TrimListener>> it = listeners.iterator();
            while (it.hasNext()) {
                TrimListener l = it.next().get();
                if (l == null) it.remove(); else alive.add(l);
            }
        }
        for (TrimListener l : alive) {
            try { l.onTrim(level, severity); } catch (Throwable ignored) { }
        }
    }

    /** Android trim level -> Sora severity (0 = ignore). */
    public static int severityFor(int level) {
        switch (level) {
            case TRIM_MEMORY_UI_HIDDEN:
            case TRIM_MEMORY_RUNNING_MODERATE:
                return LIGHT;
            case TRIM_MEMORY_BACKGROUND:
            case TRIM_MEMORY_RUNNING_LOW:
                return MODERATE;
            case TRIM_MEMORY_MODERATE:
            case TRIM_MEMORY_RUNNING_CRITICAL:
            case TRIM_MEMORY_COMPLETE:
                return CRITICAL;
            default:
                return level >= TRIM_MEMORY_COMPLETE ? CRITICAL : LIGHT;
        }
    }

    public static String levelName(int level) {
        switch (level) {
            case TRIM_MEMORY_UI_HIDDEN: return "UI hidden";
            case TRIM_MEMORY_RUNNING_MODERATE: return "Running moderate";
            case TRIM_MEMORY_RUNNING_LOW: return "Running low";
            case TRIM_MEMORY_RUNNING_CRITICAL: return "Running critical";
            case TRIM_MEMORY_BACKGROUND: return "Background";
            case TRIM_MEMORY_MODERATE: return "Moderate";
            case TRIM_MEMORY_COMPLETE: return "Complete";
            default: return "Level " + level;
        }
    }

    // ---------------------------------------------------------------- stats (UI/diagnostics)

    public int lastTrimLevel() { return lastLevel; }
    public long lastTrimAt() { return lastTrimAt; }
    public int trimCount() { return trimCount; }
    public int registeredCacheCount() { return caches.size(); }

    /** Java heap used (bytes). */
    public long heapUsedBytes() {
        Runtime r = Runtime.getRuntime();
        return r.totalMemory() - r.freeMemory();
    }

    public long heapMaxBytes() { return Runtime.getRuntime().maxMemory(); }

    /** 0..100 — heap kitna bhara hai. */
    public int heapUsedPercent() {
        long max = heapMaxBytes();
        return max <= 0 ? 0 : (int) Math.min(100, heapUsedBytes() * 100 / max);
    }

    public long nativeHeapBytes() { return Debug.getNativeHeapAllocatedSize(); }

    /** System low-memory state me hai ya nahi. */
    public boolean systemLowMemory() {
        ActivityManager am = (ActivityManager) appCtx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return false;
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        return info.lowMemory;
    }

    /** Device ki total RAM (bytes), 0 agar na mile. */
    public long deviceTotalRamBytes() {
        ActivityManager am = (ActivityManager) appCtx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return 0;
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        return info.totalMem;
    }

    /** Ek-line summary, settings/diagnostics row ke liye. */
    public String summary() {
        return "Heap " + mb(heapUsedBytes()) + " / " + mb(heapMaxBytes())
                + " (" + heapUsedPercent() + "%)"
                + (lastLevel >= 0 ? " • Last trim: " + levelName(lastLevel) : "")
                + (systemLowMemory() ? " • System low memory" : "");
    }

    public static String mb(long bytes) {
        return String.format(java.util.Locale.US, "%.0f MB", bytes / 1048576.0);
    }
}
