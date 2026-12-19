package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.webkit.WebView;

import java.io.File;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Sora v11 static helpers: theme accent/glass/rim, sleep timer, Focus Guard,
 * cache size/clear/quota and capped WebView state saving.
 *
 * <p>All methods are static and defensive: bad prefs values, a missing
 * androidx.webkit library or a broken cache tree never crash the caller.
 * Cache size/clear do recursive file IO, so call them off the main thread.
 * {@link #safeSaveState(WebView)} touches a WebView, so call it on the UI thread.
 */
public final class SoraV11 {

    private SoraV11() {}

    // ------------------------------------------------------------------ prefs

    /** Main app prefs file (theme, sleep timer, cache quota). */
    public static final String PREFS = "sora";
    /** Focus Guard prefs file (budgets, daily usage, snoozes). */
    public static final String PREFS_FOCUS = "sora_focus";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SharedPreferences focusPrefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_FOCUS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ theme

    /** Accent keys stored in pref "accent" of {@link #PREFS}. */
    public static final String[] ACCENT_NAMES = {"crimson", "cyan", "violet", "gold", "mono"};
    /** Display labels aligned with {@link #ACCENT_NAMES}. */
    public static final String[] ACCENT_LABELS = {"Crimson", "Cyan", "Violet", "Gold", "Mono"};
    /** ARGB colours aligned with {@link #ACCENT_NAMES}. */
    public static final int[] ACCENT_COLORS = {
            0xFFF43F5E, // crimson
            0xFF22D3EE, // cyan
            0xFFA855F7, // violet
            0xFFF59E0B, // gold
            0xFFE5E7EB  // mono (silver-white)
    };
    public static final String DEFAULT_ACCENT = "crimson";

    /** Rim (glass edge highlight) modes stored in pref "rim_mode". */
    public static final String[] RIM_MODES = {"off", "subtle", "normal", "strong"};
    public static final String DEFAULT_RIM_MODE = "subtle";

    public static final int GLASS_OPACITY_MIN = 25;
    public static final int GLASS_OPACITY_MAX = 85;
    public static final int GLASS_OPACITY_DEFAULT = 55;

    /** Copy of {@link #ACCENT_NAMES} (safe for the caller to mutate). */
    public static String[] accentNames() { return ACCENT_NAMES.clone(); }

    /** Copy of {@link #ACCENT_LABELS} (safe for the caller to mutate). */
    public static String[] accentLabels() { return ACCENT_LABELS.clone(); }

    /** Stored accent name, normalised; unknown/missing values give the default. */
    public static String accentName(Context ctx) {
        if (ctx == null) return DEFAULT_ACCENT;
        String raw = null;
        try { raw = prefs(ctx).getString("accent", null); } catch (Exception ignored) {}
        if (raw == null) {
            try { raw = prefs(ctx).getString("accent_name", null); } catch (Exception ignored) {}
        }
        return normaliseAccent(raw);
    }

    /** Stores an accent name (unknown names fall back to the default). */
    public static void setAccent(Context ctx, String name) {
        if (ctx == null) return;
        try { prefs(ctx).edit().putString("accent", normaliseAccent(name)).apply(); }
        catch (Exception ignored) {}
    }

    private static String normaliseAccent(String name) {
        if (name != null) {
            String n = name.trim().toLowerCase(Locale.US);
            for (String known : ACCENT_NAMES) if (known.equals(n)) return n;
        }
        return DEFAULT_ACCENT;
    }

    /** ARGB colour for an accent name; unknown names give the default colour. */
    public static int accentColorForName(String name) {
        String n = normaliseAccent(name);
        for (int i = 0; i < ACCENT_NAMES.length; i++)
            if (ACCENT_NAMES[i].equals(n)) return ACCENT_COLORS[i];
        return ACCENT_COLORS[0];
    }

    /** Current accent colour (ARGB) from pref "accent" in {@link #PREFS}. */
    public static int accentColor(Context ctx) {
        return accentColorForName(accentName(ctx));
    }

    /** Glass opacity percent, clamped to 25..85 (pref "glass_opacity"). */
    public static int glassOpacity(Context ctx) {
        int value = GLASS_OPACITY_DEFAULT;
        if (ctx != null) {
            try { value = prefs(ctx).getInt("glass_opacity", GLASS_OPACITY_DEFAULT); }
            catch (Exception ignored) {}
        }
        return Math.max(GLASS_OPACITY_MIN, Math.min(GLASS_OPACITY_MAX, value));
    }

    /** Stores glass opacity percent, clamped to 25..85. */
    public static void setGlassOpacity(Context ctx, int percent) {
        if (ctx == null) return;
        int value = Math.max(GLASS_OPACITY_MIN, Math.min(GLASS_OPACITY_MAX, percent));
        try { prefs(ctx).edit().putInt("glass_opacity", value).apply(); }
        catch (Exception ignored) {}
    }

    /** Glass background alpha 0..255 derived from {@link #glassOpacity(Context)}. */
    public static int glassAlpha(Context ctx) {
        return Math.round(glassOpacity(ctx) * 255f / 100f);
    }

    /** Stored rim mode, normalised to one of {@link #RIM_MODES}. */
    public static String rimMode(Context ctx) {
        if (ctx == null) return DEFAULT_RIM_MODE;
        String raw = null;
        try { raw = prefs(ctx).getString("rim_mode", null); } catch (Exception ignored) {}
        if (raw != null) return normaliseRimMode(raw);
        // Tolerate an int-encoded mode (0=off, 1=subtle, 2=normal, 3=strong).
        try {
            int idx = prefs(ctx).getInt("rim_mode", -1);
            if (idx >= 0 && idx < RIM_MODES.length) return RIM_MODES[idx];
        } catch (Exception ignored) {}
        return DEFAULT_RIM_MODE;
    }

    /** Stores a rim mode (unknown modes fall back to the default). */
    public static void setRimMode(Context ctx, String mode) {
        if (ctx == null) return;
        try { prefs(ctx).edit().putString("rim_mode", normaliseRimMode(mode)).apply(); }
        catch (Exception ignored) {}
    }

    private static String normaliseRimMode(String mode) {
        if (mode != null) {
            String m = mode.trim().toLowerCase(Locale.US);
            if (m.equals("glow")) return "strong";
            if (m.equals("none")) return "off";
            for (String known : RIM_MODES) if (known.equals(m)) return m;
        }
        return DEFAULT_RIM_MODE;
    }

    /** Rim highlight alpha 0..255 for the stored rim mode. */
    public static int rimAlpha(Context ctx) {
        switch (rimMode(ctx)) {
            case "off":    return 0;
            case "normal": return 112;
            case "strong": return 176;
            case "subtle":
            default:       return 64;
        }
    }

    // ------------------------------------------------------------ sleep timer

    /** Sleep timer callbacks, always delivered on the main thread. */
    public interface SleepListener {
        /** Remaining time; fires every 1s, and every 250ms in the last 5s
         *  so the caller can fade volume/brightness out smoothly. */
        void onTick(long remainMs);
        /** Timer reached zero. Fires exactly once per started timer. */
        void onExpire();
    }

    private static final Object SLEEP_LOCK = new Object();
    private static Handler sleepHandler;
    private static SleepListener sleepListener;
    private static Context sleepCtx;      // application context, for pref cleanup
    private static long sleepEndMs;       // epoch ms, 0 = no timer
    private static int sleepGeneration;   // invalidates stale runnables

    private static Handler sleepHandlerLocked() {
        if (sleepHandler == null) sleepHandler = new Handler(Looper.getMainLooper());
        return sleepHandler;
    }

    /**
     * Starts (or replaces) the sleep timer. The end time is persisted in pref
     * "sleep_end" so {@link #resumeSleep(Context, SleepListener)} can re-arm it
     * after a process restart. {@code minutes <= 0} cancels any running timer.
     *
     * @return epoch ms when the timer will expire, or 0 if cancelled/invalid.
     */
    public static long startSleep(Context ctx, long minutes, SleepListener listener) {
        if (ctx == null || minutes <= 0) {
            cancelSleep(ctx);
            return 0L;
        }
        long cappedMinutes = Math.min(minutes, 7L * 24L * 60L);
        long end = System.currentTimeMillis() + cappedMinutes * 60_000L;
        armSleep(ctx, end, listener);
        return end;
    }

    /**
     * Re-arms a persisted sleep timer after restart, if its end time is still
     * in the future. An already-passed end time is cleared silently (no
     * onExpire) and false is returned so the caller can decide what to do.
     */
    public static boolean resumeSleep(Context ctx, SleepListener listener) {
        if (ctx == null) return false;
        long end = 0L;
        try { end = prefs(ctx).getLong("sleep_end", 0L); } catch (Exception ignored) {}
        if (end <= System.currentTimeMillis()) {
            if (end != 0L) {
                try { prefs(ctx).edit().remove("sleep_end").apply(); } catch (Exception ignored) {}
            }
            return false;
        }
        armSleep(ctx, end, listener);
        return true;
    }

    private static void armSleep(Context ctx, long endMs, SleepListener listener) {
        final int generation;
        synchronized (SLEEP_LOCK) {
            sleepCtx = ctx.getApplicationContext();
            sleepListener = listener;
            sleepEndMs = endMs;
            generation = ++sleepGeneration;
            try { prefs(ctx).edit().putLong("sleep_end", endMs).apply(); }
            catch (Exception ignored) {}
        }
        postSleepTick(generation, 0L);
    }

    private static void postSleepTick(final int generation, long delayMs) {
        synchronized (SLEEP_LOCK) {
            if (generation != sleepGeneration) return;
            sleepHandlerLocked().postDelayed(new Runnable() {
                @Override public void run() { sleepTick(generation); }
            }, Math.max(0L, delayMs));
        }
    }

    private static void sleepTick(int generation) {
        SleepListener listener;
        long remain;
        synchronized (SLEEP_LOCK) {
            if (generation != sleepGeneration || sleepEndMs == 0L) return;
            remain = sleepEndMs - System.currentTimeMillis();
            listener = sleepListener;
            if (remain <= 0L) {
                // Expire exactly once: clear state before the callback.
                sleepEndMs = 0L;
                sleepListener = null;
                sleepGeneration++;
                if (sleepCtx != null) {
                    try { prefs(sleepCtx).edit().remove("sleep_end").apply(); }
                    catch (Exception ignored) {}
                }
            }
        }
        if (remain <= 0L) {
            if (listener != null) {
                try { listener.onExpire(); } catch (Exception ignored) {}
            }
            return;
        }
        if (listener != null) {
            try { listener.onTick(remain); } catch (Exception ignored) {}
        }
        // 1s cadence normally; land exactly on the 5s boundary, then 250ms
        // ticks through the fade-out window.
        long delay = remain > 5_000L ? Math.min(1_000L, remain - 5_000L)
                                     : Math.min(250L, remain);
        postSleepTick(generation, delay);
    }

    /** Cancels the running sleep timer (no onExpire) and clears "sleep_end". */
    public static void cancelSleep() {
        Context ctx;
        synchronized (SLEEP_LOCK) {
            sleepEndMs = 0L;
            sleepListener = null;
            sleepGeneration++;
            ctx = sleepCtx;
        }
        if (ctx != null) {
            try { prefs(ctx).edit().remove("sleep_end").apply(); } catch (Exception ignored) {}
        }
    }

    /** Like {@link #cancelSleep()}, but also clears the persisted end time
     *  even if this process never started the timer. */
    public static void cancelSleep(Context ctx) {
        cancelSleep();
        if (ctx != null) {
            try { prefs(ctx).edit().remove("sleep_end").apply(); } catch (Exception ignored) {}
        }
    }

    /** Milliseconds left on the running timer, or 0 if none is running. */
    public static long sleepRemainingMs() {
        synchronized (SLEEP_LOCK) {
            if (sleepEndMs == 0L) return 0L;
            return Math.max(0L, sleepEndMs - System.currentTimeMillis());
        }
    }

    /** Milliseconds left, falling back to the persisted "sleep_end" pref
     *  when no timer is armed in this process (e.g. after a restart). */
    public static long sleepRemainingMs(Context ctx) {
        long live = sleepRemainingMs();
        if (live > 0L || ctx == null) return live;
        try {
            long end = prefs(ctx).getLong("sleep_end", 0L);
            return Math.max(0L, end - System.currentTimeMillis());
        } catch (Exception ignored) {
            return 0L;
        }
    }

    /** "12:34" under an hour, "1:23:45" above it. Rounds up so the display
     *  shows 0:01 until the timer actually expires; negatives clamp to 0:00. */
    public static String formatCountdown(long ms) {
        long totalSec = ms <= 0L ? 0L : (ms + 999L) / 1000L;
        long hours = totalSec / 3600L;
        long minutes = (totalSec % 3600L) / 60L;
        long seconds = totalSec % 60L;
        if (hours > 0L)
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    // ------------------------------------------------------------ Focus Guard

    /**
     * Normalises a host/URL to a bare domain key: strips scheme, credentials,
     * port, path and a leading "www.", lowercases. Returns "" for null/blank.
     */
    public static String normalizeDomain(String domain) {
        if (domain == null) return "";
        String d = domain.trim().toLowerCase(Locale.US);
        int scheme = d.indexOf("://");
        if (scheme >= 0) d = d.substring(scheme + 3);
        int at = d.lastIndexOf('@');
        if (at >= 0) d = d.substring(at + 1);
        int cut = d.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int i = d.indexOf(c);
            if (i >= 0 && i < cut) cut = i;
        }
        d = d.substring(0, cut);
        if (d.startsWith("[")) { // IPv6 literal: keep up to ']'
            int close = d.indexOf(']');
            if (close >= 0) d = d.substring(0, close + 1);
        } else {
            int colon = d.indexOf(':');
            if (colon >= 0) d = d.substring(0, colon);
        }
        while (d.endsWith(".")) d = d.substring(0, d.length() - 1);
        if (d.startsWith("www.")) d = d.substring(4);
        return d;
    }

    private static String todayKey() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }

    /** Daily budget in minutes for a domain; 0 means Focus Guard is off. */
    public static int focusBudgetMin(Context ctx, String domain) {
        String d = normalizeDomain(domain);
        if (ctx == null || d.isEmpty()) return 0;
        try { return Math.max(0, focusPrefs(ctx).getInt("budget_" + d, 0)); }
        catch (Exception ignored) { return 0; }
    }

    /** Sets the daily budget in minutes (0 or negative turns it off). */
    public static void setFocusBudget(Context ctx, String domain, int minutes) {
        String d = normalizeDomain(domain);
        if (ctx == null || d.isEmpty()) return;
        int value = Math.max(0, Math.min(minutes, 24 * 60));
        try {
            SharedPreferences.Editor e = focusPrefs(ctx).edit();
            if (value == 0) e.remove("budget_" + d);
            else e.putInt("budget_" + d, value);
            e.apply();
        } catch (Exception ignored) {}
    }

    /**
     * Seconds used today on a domain. Usage is keyed by calendar date, so it
     * resets by itself at midnight; stale day keys are pruned on write.
     */
    public static long focusUsedSecToday(Context ctx, String domain) {
        String d = normalizeDomain(domain);
        if (ctx == null || d.isEmpty()) return 0L;
        try { return Math.max(0L, focusPrefs(ctx).getLong("used_" + todayKey() + "_" + d, 0L)); }
        catch (Exception ignored) { return 0L; }
    }

    /** Adds used seconds for today; returns the new total for today. */
    public static long addFocusSec(Context ctx, String domain, long sec) {
        String d = normalizeDomain(domain);
        if (ctx == null || d.isEmpty()) return 0L;
        synchronized (SoraV11.class) {
            try {
                SharedPreferences p = focusPrefs(ctx);
                String today = todayKey();
                String key = "used_" + today + "_" + d;
                long total = Math.max(0L, p.getLong(key, 0L)) + Math.max(0L, sec);
                SharedPreferences.Editor e = p.edit().putLong(key, total);
                // Midnight reset housekeeping: drop usage keys from past days.
                for (String k : p.getAll().keySet()) {
                    if (k.startsWith("used_") && !k.startsWith("used_" + today + "_"))
                        e.remove(k);
                }
                e.apply();
                return total;
            } catch (Exception ignored) {
                return focusUsedSecToday(ctx, domain);
            }
        }
    }

    /** Epoch ms until which Focus Guard is snoozed for a domain, or 0 if not
     *  snoozed (an expired snooze is cleared and reported as 0). */
    public static long focusSnoozeUntil(Context ctx, String domain) {
        String d = normalizeDomain(domain);
        if (ctx == null || d.isEmpty()) return 0L;
        try {
            long until = focusPrefs(ctx).getLong("snooze_" + d, 0L);
            if (until <= System.currentTimeMillis()) {
                if (until != 0L)
                    focusPrefs(ctx).edit().remove("snooze_" + d).apply();
                return 0L;
            }
            return until;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    /** Snoozes Focus Guard for a domain until an epoch-ms time; a time in the
     *  past (or 0) clears the snooze. */
    public static void setFocusSnoozeUntil(Context ctx, String domain, long untilMs) {
        String d = normalizeDomain(domain);
        if (ctx == null || d.isEmpty()) return;
        try {
            SharedPreferences.Editor e = focusPrefs(ctx).edit();
            if (untilMs <= System.currentTimeMillis()) e.remove("snooze_" + d);
            else e.putLong("snooze_" + d, untilMs);
            e.apply();
        } catch (Exception ignored) {}
    }

    /** Alias for {@link #setFocusSnoozeUntil(Context, String, long)}. */
    public static void setFocusSnooze(Context ctx, String domain, long untilMs) {
        setFocusSnoozeUntil(ctx, domain, untilMs);
    }

    // ------------------------------------------------------------------ cache

    /** Allowed HTTP cache quota values in MB (pref "cache_quota_mb"). */
    public static final int[] CACHE_QUOTA_MB_OPTIONS = {25, 50, 150, 300};
    public static final int CACHE_QUOTA_MB_DEFAULT = 150;

    private static List<File> cacheRoots(Context ctx) {
        List<File> roots = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Context app = ctx.getApplicationContext();
        List<File> candidates = new ArrayList<>();
        try { candidates.add(app.getCacheDir()); } catch (Exception ignored) {}
        try { candidates.add(app.getCodeCacheDir()); } catch (Exception ignored) {}
        try {
            File[] external = app.getExternalCacheDirs();
            if (external != null) for (File f : external) candidates.add(f);
        } catch (Exception ignored) {}
        try { candidates.add(app.getExternalCacheDir()); } catch (Exception ignored) {}
        for (File f : candidates) {
            if (f == null) continue;
            String key;
            try { key = f.getCanonicalPath(); }
            catch (Exception e) { key = f.getAbsolutePath(); }
            if (seen.add(key)) roots.add(f);
        }
        return roots;
    }

    private static boolean isSymlink(File f) {
        try { return java.nio.file.Files.isSymbolicLink(f.toPath()); }
        catch (Throwable t) { return false; }
    }

    /**
     * Total bytes under the app cache, code cache and external cache dirs
     * (recursive, symlinked dirs not followed, duplicate roots counted once).
     * Background-safe: pure file IO, no UI, never throws. Call off main thread.
     */
    public static long cacheSizeBytes(Context ctx) {
        if (ctx == null) return 0L;
        long total = 0L;
        ArrayDeque<File> stack = new ArrayDeque<>();
        for (File root : cacheRoots(ctx)) stack.push(root);
        while (!stack.isEmpty()) {
            File f = stack.pop();
            try {
                if (f.isDirectory() && !isSymlink(f)) {
                    File[] children = f.listFiles();
                    if (children != null) for (File child : children) stack.push(child);
                } else if (f.isFile()) {
                    total += Math.max(0L, f.length());
                }
            } catch (Exception ignored) {}
        }
        return total;
    }

    /**
     * Deletes the contents of the cache/code-cache/external-cache dirs (the
     * dirs themselves stay). Logins are untouched: cookies, WebStorage and
     * app data are never cleared here. Returns bytes freed. Call off main thread.
     */
    public static long clearCacheOnly(Context ctx) {
        if (ctx == null) return 0L;
        long freed = 0L;
        for (File root : cacheRoots(ctx)) {
            File[] children = null;
            try { children = root.listFiles(); } catch (Exception ignored) {}
            if (children == null) continue;
            for (File child : children) freed += deleteTree(child);
        }
        return freed;
    }

    private static long deleteTree(File start) {
        long freed = 0L;
        // Collect first, then delete deepest-first so dirs empty out.
        List<File> all = new ArrayList<>();
        ArrayDeque<File> stack = new ArrayDeque<>();
        stack.push(start);
        while (!stack.isEmpty()) {
            File f = stack.pop();
            all.add(f);
            try {
                if (f.isDirectory() && !isSymlink(f)) {
                    File[] children = f.listFiles();
                    if (children != null) for (File child : children) stack.push(child);
                }
            } catch (Exception ignored) {}
        }
        for (int i = all.size() - 1; i >= 0; i--) {
            File f = all.get(i);
            try {
                long size = f.isFile() && !isSymlink(f) ? Math.max(0L, f.length()) : 0L;
                if (f.delete()) freed += size;
            } catch (Exception ignored) {}
        }
        return freed;
    }

    /** Stored cache quota in MB, snapped to {@link #CACHE_QUOTA_MB_OPTIONS}. */
    public static int cacheQuotaMb(Context ctx) {
        int value = CACHE_QUOTA_MB_DEFAULT;
        if (ctx != null) {
            try { value = prefs(ctx).getInt("cache_quota_mb", CACHE_QUOTA_MB_DEFAULT); }
            catch (Exception ignored) {}
        }
        int best = CACHE_QUOTA_MB_OPTIONS[0];
        for (int option : CACHE_QUOTA_MB_OPTIONS)
            if (Math.abs(option - value) < Math.abs(best - value)) best = option;
        return best;
    }

    /** Stores the cache quota in MB, snapped to {@link #CACHE_QUOTA_MB_OPTIONS}. */
    public static void setCacheQuotaMb(Context ctx, int mb) {
        if (ctx == null) return;
        int best = CACHE_QUOTA_MB_OPTIONS[0];
        for (int option : CACHE_QUOTA_MB_OPTIONS)
            if (Math.abs(option - mb) < Math.abs(best - mb)) best = option;
        try { prefs(ctx).edit().putInt("cache_quota_mb", best).apply(); }
        catch (Exception ignored) {}
    }

    /**
     * Applies the stored cache quota to the WebView HTTP cache through
     * androidx.webkit's multi-profile API (ProfileStore/Profile), entirely by
     * reflection so the app builds and runs without that library.
     *
     * @return true only if a quota setter was found and invoked without error
     *         on at least one profile; false when androidx.webkit is absent,
     *         multi-profile is unsupported, or no quota API exists.
     */
    public static boolean applyCacheQuota(Context ctx) {
        if (ctx == null) return false;
        long quotaBytes = (long) cacheQuotaMb(ctx) * 1024L * 1024L;
        try {
            Class<?> feature = Class.forName("androidx.webkit.WebViewFeature");
            try {
                Object supported = feature.getMethod("isFeatureSupported", String.class)
                        .invoke(null, "MULTI_PROFILE");
                if (!Boolean.TRUE.equals(supported)) return false;
            } catch (Throwable ignored) {
                // Unknown feature name on this version: still try the setter.
            }

            Class<?> storeClass = Class.forName("androidx.webkit.ProfileStore");
            Object store = storeClass.getMethod("getInstance").invoke(null);
            if (store == null) return false;

            List<Object> targets = new ArrayList<>();
            try {
                Object def = storeClass.getMethod("getDefaultProfile").invoke(store);
                if (def != null) targets.add(def);
            } catch (Throwable ignored) {}
            // Cover every existing profile, not just the default one.
            try {
                Object names = storeClass.getMethod("getAllProfileNames").invoke(store);
                for (String name : profileNames(names)) {
                    try {
                        Object profile = storeClass
                                .getMethod("getOrCreateProfile", String.class)
                                .invoke(store, name);
                        if (profile != null && !targets.contains(profile)) targets.add(profile);
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
            if (targets.isEmpty()) targets.add(store);

            boolean applied = false;
            for (Object target : targets) {
                if (invokeQuotaSetter(target, quotaBytes)) applied = true;
            }
            if (!applied) applied = invokeQuotaSetter(store, quotaBytes);
            return applied;
        } catch (Throwable t) {
            return false;
        }
    }

    private static List<String> profileNames(Object names) {
        List<String> out = new ArrayList<>();
        if (names instanceof Iterable) {
            for (Object n : (Iterable<?>) names) if (n instanceof String) out.add((String) n);
        } else if (names instanceof String[]) {
            for (String n : (String[]) names) if (n != null) out.add(n);
        }
        return out;
    }

    /** Finds and invokes a cache-quota setter (long/int bytes) on a target. */
    private static boolean invokeQuotaSetter(Object target, long quotaBytes) {
        if (target == null) return false;
        String[] exact = {
                "setHttpCacheQuota", "setCacheQuota",
                "setHttpCacheSize", "setCacheSize", "setQuota"
        };
        Method method = null;
        for (String name : exact) {
            method = findNumericSetter(target.getClass(), name);
            if (method != null) break;
        }
        if (method == null) {
            // Fallback scan: any public 1-arg numeric setter whose name
            // mentions both cache and quota/size.
            for (Method m : target.getClass().getMethods()) {
                String n = m.getName().toLowerCase(Locale.US);
                if (n.startsWith("set") && n.contains("cache")
                        && (n.contains("quota") || n.contains("size"))
                        && m.getParameterTypes().length == 1
                        && isNumeric(m.getParameterTypes()[0])) {
                    method = m;
                    break;
                }
            }
        }
        if (method == null) return false;
        try {
            Class<?> type = method.getParameterTypes()[0];
            Object arg;
            if (type == int.class || type == Integer.class) arg = (int) Math.min(quotaBytes, Integer.MAX_VALUE);
            else if (type == double.class || type == Double.class) arg = (double) quotaBytes;
            else if (type == float.class || type == Float.class) arg = (float) quotaBytes;
            else arg = quotaBytes;
            method.invoke(target, arg);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Method findNumericSetter(Class<?> cls, String name) {
        for (Class<?> type : new Class<?>[]{long.class, int.class, Long.class, Integer.class}) {
            try { return cls.getMethod(name, type); } catch (Throwable ignored) {}
        }
        return null;
    }

    private static boolean isNumeric(Class<?> type) {
        return type == long.class || type == int.class
                || type == double.class || type == float.class
                || Number.class.isAssignableFrom(type);
    }

    // ------------------------------------------------------------- safe state

    /** Hard cap for a saved WebView state bundle: 256 KB. */
    public static final int MAX_STATE_BYTES = 256 * 1024;

    /**
     * Saves WebView back/forward state into a Bundle capped at ~256 KB, so a
     * huge history can never blow the saved-instance-state transaction.
     *
     * <p>Prefers androidx.webkit's WebViewCompat.saveState(wv, bundle, cap,
     * false) by reflection when that library is present; otherwise falls back
     * to {@link WebView#saveState(Bundle)} and discards the result if its
     * marshalled parcel size exceeds the cap.
     *
     * @return the state bundle, or null if the WebView is null, has no state,
     *         or the state is too large. Never throws. Call on the UI thread.
     */
    public static Bundle safeSaveState(WebView wv) {
        if (wv == null) return null;
        try {
            Bundle bundle = new Bundle();
            boolean saved = false;
            try {
                Class<?> compat = Class.forName("androidx.webkit.WebViewCompat");
                Method save = compat.getMethod("saveState",
                        WebView.class, Bundle.class, int.class, boolean.class);
                save.invoke(null, wv, bundle, MAX_STATE_BYTES, false);
                saved = true;
            } catch (Throwable ignored) {
                saved = false;
            }
            if (!saved) {
                bundle = new Bundle();
                try {
                    if (wv.saveState(bundle) == null && bundle.isEmpty()) return null;
                } catch (Throwable t) {
                    return null;
                }
            }
            if (bundle.isEmpty()) return null;
            if (parcelSize(bundle) > MAX_STATE_BYTES) return null;
            return bundle;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Marshalled parcel size of a bundle in bytes; -1 if it cannot be measured. */
    private static int parcelSize(Bundle bundle) {
        Parcel parcel = null;
        try {
            parcel = Parcel.obtain();
            bundle.writeToParcel(parcel, 0);
            byte[] bytes = parcel.marshall();
            return bytes == null ? -1 : bytes.length;
        } catch (Throwable t) {
            return -1;
        } finally {
            if (parcel != null) {
                try { parcel.recycle(); } catch (Throwable ignored) {}
            }
        }
    }
}
