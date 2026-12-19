package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Sora Privacy Stats — ad/tracker blocking ke counters, total + aaj ke.
 * Apni alag prefs file ("sora_privacy") use karta hai, existing "sora"
 * prefs ko haath nahi lagata.
 *
 * Integration:
 *     SoraPrivacyStats stats = SoraPrivacyStats.get(this);
 *     stats.recordAdBlocked();            // har block pe (ya batch me recordAds(n))
 *     stats.syncAdBlockTotal(SoraAdBlocker.get(this).blockedCount()); // delta khud nikalta hai
 *     SoraPrivacyStats.Snapshot s = stats.snapshot();  // UI ke liye
 */
public final class SoraPrivacyStats {

    private static final String PREFS = "sora_privacy";
    private static final String K_DAY = "day";
    private static final String K_SYNCED_AD_TOTAL = "synced_ad_total";
    /** Ek blocked ad/tracker request ka andazan size — data-saved estimate ke liye. */
    private static final long EST_BYTES_PER_BLOCK = 48 * 1024L;

    private static SoraPrivacyStats instance;
    private final SharedPreferences prefs;

    private SoraPrivacyStats(Context ctx) {
        prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        rollDayIfNeeded();
    }

    public static synchronized SoraPrivacyStats get(Context ctx) {
        if (instance == null) instance = new SoraPrivacyStats(ctx);
        return instance;
    }

    // ---------------------------------------------------------------- recording

    public void recordAdBlocked() { recordAds(1); }
    public void recordTrackerBlocked() { recordTrackers(1); }
    public void recordCookieBlocked() { bump("cookies", 1); }
    public void recordHttpsUpgrade() { bump("https", 1); }
    public void recordFingerprintBlock() { bump("fingerprint", 1); }

    public void recordAds(long n) { if (n > 0) bump("ads", n); }
    public void recordTrackers(long n) { if (n > 0) bump("trackers", n); }

    /**
     * SoraAdBlocker.blockedCount() jaisa cumulative total do — pichle sync se
     * delta nikal ke aaj/total me jud jayega. Counter reset ho gaya ho to
     * naya total hi delta mana jata hai.
     */
    public synchronized void syncAdBlockTotal(long cumulativeTotal) {
        long last = prefs.getLong(K_SYNCED_AD_TOTAL, 0);
        long delta = cumulativeTotal >= last ? cumulativeTotal - last : cumulativeTotal;
        if (delta > 0) bump("ads", delta);
        prefs.edit().putLong(K_SYNCED_AD_TOTAL, cumulativeTotal).apply();
    }

    private synchronized void bump(String key, long n) {
        rollDayIfNeeded();
        prefs.edit()
                .putLong("total_" + key, prefs.getLong("total_" + key, 0) + n)
                .putLong("today_" + key, prefs.getLong("today_" + key, 0) + n)
                .apply();
    }

    private void rollDayIfNeeded() {
        String today = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        if (!today.equals(prefs.getString(K_DAY, ""))) {
            SharedPreferences.Editor e = prefs.edit().putString(K_DAY, today);
            for (String k : new String[]{"ads", "trackers", "cookies", "https", "fingerprint"})
                e.putLong("today_" + k, 0);
            e.apply();
        }
    }

    // ---------------------------------------------------------------- reading

    public static final class Snapshot {
        public final long adsTotal, adsToday;
        public final long trackersTotal, trackersToday;
        public final long cookiesTotal, cookiesToday;
        public final long httpsTotal, httpsToday;
        public final long fingerprintTotal, fingerprintToday;

        Snapshot(SharedPreferences p) {
            adsTotal = p.getLong("total_ads", 0);
            adsToday = p.getLong("today_ads", 0);
            trackersTotal = p.getLong("total_trackers", 0);
            trackersToday = p.getLong("today_trackers", 0);
            cookiesTotal = p.getLong("total_cookies", 0);
            cookiesToday = p.getLong("today_cookies", 0);
            httpsTotal = p.getLong("total_https", 0);
            httpsToday = p.getLong("today_https", 0);
            fingerprintTotal = p.getLong("total_fingerprint", 0);
            fingerprintToday = p.getLong("today_fingerprint", 0);
        }

        public long blockedTotal() { return adsTotal + trackersTotal; }
        public long blockedToday() { return adsToday + trackersToday; }

        /** Andazan data bacha (bytes) — estimate hai, UI me "~" ke saath dikhao. */
        public long estimatedDataSavedBytes() { return blockedTotal() * EST_BYTES_PER_BLOCK; }
        public long estimatedDataSavedTodayBytes() { return blockedToday() * EST_BYTES_PER_BLOCK; }

        /** Chart ke liye ready values: Ads, Trackers, Cookies, HTTPS, Fingerprint. */
        public long[] chartValues(boolean today) {
            return today
                    ? new long[]{adsToday, trackersToday, cookiesToday, httpsToday, fingerprintToday}
                    : new long[]{adsTotal, trackersTotal, cookiesTotal, httpsTotal, fingerprintTotal};
        }
    }

    public synchronized Snapshot snapshot() {
        rollDayIfNeeded();
        return new Snapshot(prefs);
    }

    public void resetAll() {
        prefs.edit().clear().apply();
        rollDayIfNeeded();
    }

    // ---------------------------------------------------------------- formatting

    /** 1234 -> "1.2K", 1234567 -> "1.2M" */
    public static String compact(long n) {
        if (n < 1000) return String.valueOf(n);
        if (n < 1_000_000) return trimZero(n / 1000.0) + "K";
        if (n < 1_000_000_000L) return trimZero(n / 1_000_000.0) + "M";
        return trimZero(n / 1_000_000_000.0) + "B";
    }

    private static String trimZero(double v) {
        String s = String.format(Locale.US, "%.1f", v);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    public static String humanBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return trimZero(bytes / 1024.0) + " KB";
        if (bytes < 1024L * 1024 * 1024) return trimZero(bytes / 1048576.0) + " MB";
        return trimZero(bytes / 1073741824.0) + " GB";
    }
}
