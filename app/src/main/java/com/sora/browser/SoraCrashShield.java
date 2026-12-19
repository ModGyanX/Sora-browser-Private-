package com.sora.browser;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Process;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Sora Crash Shield — global uncaught-exception handler.
 *
 * Kaam:
 *  1. Crash pe stack trace ko REDACT karke (API keys / tokens / cookies /
 *     passwords / emails mask) private internal storage me likhta hai
 *     (filesDir/crash/ — koi doosri app nahi padh sakti).
 *  2. SoraCrashRecoveryActivity launch karta hai (Safe Restart / Fresh
 *     Start / Copy Log), phir crashed process ko khatam kar deta hai.
 *  3. Crash-loop guard: agar recovery khud crash ho ya 60s me 3+ crash
 *     ho jayein, to default handler ko de deta hai (loop nahi banta).
 *
 * Integration (sirf ek line, MainActivity/Application onCreate me):
 *     SoraCrashShield.install(this);
 * Fresh Start ke baad session clear karne ke liye MainActivity onCreate me:
 *     if (SoraCrashShield.consumeClearSessionFlag(this)) { ...tabs/session clear... }
 *     if (SoraCrashShield.consumeSafeRestartFlag(this)) { ...heavy features skip... }
 */
public final class SoraCrashShield {

    public static final String EXTRA_LOG_PATH = "sora_crash_log_path";
    public static final String EXTRA_SUMMARY = "sora_crash_summary";
    public static final String EXTRA_TIME = "sora_crash_time";
    public static final String EXTRA_SAFE_RESTART = "sora_safe_restart";
    public static final String EXTRA_FRESH_START = "sora_fresh_start";

    private static final String PREFS = "sora_crash";
    private static final String KEY_CLEAR_SESSION = "clear_session";
    private static final String KEY_SAFE_RESTART = "safe_restart";
    private static final String KEY_LAST_CRASH_AT = "last_crash_at";
    private static final String KEY_CRASH_WINDOW_START = "crash_window_start";
    private static final String KEY_CRASH_WINDOW_COUNT = "crash_window_count";
    private static final String KEY_LAST_SUMMARY = "last_summary";
    private static final String KEY_LAST_LOG = "last_log";

    private static final int MAX_LOG_FILES = 5;
    private static final int MAX_LOG_CHARS = 64 * 1024;
    private static final long LOOP_WINDOW_MS = 60_000L;
    private static final int LOOP_MAX_CRASHES = 3;

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean HANDLING = new AtomicBoolean(false);
    private static Context appCtx;
    private static Thread.UncaughtExceptionHandler previousHandler;

    /** Optional breadcrumb trail (last actions) — crash log me jud jata hai. */
    private static final List<String> BREADCRUMBS = new ArrayList<>();
    private static final int MAX_BREADCRUMBS = 30;

    private SoraCrashShield() {}

    // ---------------------------------------------------------------- install

    public static void install(Context ctx) {
        if (ctx == null || !INSTALLED.compareAndSet(false, true)) return;
        appCtx = ctx.getApplicationContext();
        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(SoraCrashShield::onCrash);
    }

    public static boolean isInstalled() { return INSTALLED.get(); }

    /** Chhoti action note chhodo, e.g. breadcrumb("tab opened"), breadcrumb("download start").
     *  Note me secret kabhi mat dalo — phir bhi redaction lagta hai. */
    public static void breadcrumb(String note) {
        if (note == null) return;
        synchronized (BREADCRUMBS) {
            String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
            BREADCRUMBS.add(ts + " " + note);
            while (BREADCRUMBS.size() > MAX_BREADCRUMBS) BREADCRUMBS.remove(0);
        }
    }

    // ---------------------------------------------------------------- crash path

    private static void onCrash(Thread thread, Throwable error) {
        // Recovery screen khud crash ho rahi hai ya handler re-enter hua -> default.
        if (!HANDLING.compareAndSet(false, true) || isRecoveryCrash(error) || isCrashLoop()) {
            delegate(thread, error);
            return;
        }
        try {
            long now = System.currentTimeMillis();
            String summary = summarize(error);
            String report = buildReport(thread, error, now);
            File logFile = writeLog(report, now);

            SharedPreferences p = prefs();
            if (p != null) {
                p.edit()
                        .putLong(KEY_LAST_CRASH_AT, now)
                        .putString(KEY_LAST_SUMMARY, summary)
                        .putString(KEY_LAST_LOG, logFile != null ? logFile.getAbsolutePath() : "")
                        .commit(); // process marne wala hai, commit zaroori
            }
            noteCrashForLoopGuard(now);

            if (appCtx != null) {
                Intent i = new Intent(appCtx, SoraCrashRecoveryActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                if (logFile != null) i.putExtra(EXTRA_LOG_PATH, logFile.getAbsolutePath());
                i.putExtra(EXTRA_SUMMARY, summary);
                i.putExtra(EXTRA_TIME, now);
                appCtx.startActivity(i);
            }
        } catch (Throwable ignored) {
            // Shield khud kabhi crash ka kaaran nahi banna chahiye.
        } finally {
            // Crashed process saaf khatam — recovery fresh process me khulegi.
            Process.killProcess(Process.myPid());
            System.exit(10);
        }
    }

    private static void delegate(Thread thread, Throwable error) {
        if (previousHandler != null) {
            previousHandler.uncaughtException(thread, error);
        } else {
            Process.killProcess(Process.myPid());
            System.exit(10);
        }
    }

    private static boolean isRecoveryCrash(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            for (StackTraceElement el : t.getStackTrace()) {
                if (el.getClassName().contains("SoraCrashRecoveryActivity")
                        || el.getClassName().contains("SoraCrashShield")) return true;
            }
        }
        return false;
    }

    private static boolean isCrashLoop() {
        SharedPreferences p = prefs();
        if (p == null) return false;
        long now = System.currentTimeMillis();
        long start = p.getLong(KEY_CRASH_WINDOW_START, 0);
        int count = p.getInt(KEY_CRASH_WINDOW_COUNT, 0);
        return now - start < LOOP_WINDOW_MS && count >= LOOP_MAX_CRASHES;
    }

    private static void noteCrashForLoopGuard(long now) {
        SharedPreferences p = prefs();
        if (p == null) return;
        long start = p.getLong(KEY_CRASH_WINDOW_START, 0);
        int count = p.getInt(KEY_CRASH_WINDOW_COUNT, 0);
        if (now - start >= LOOP_WINDOW_MS) { start = now; count = 0; }
        p.edit().putLong(KEY_CRASH_WINDOW_START, start)
                .putInt(KEY_CRASH_WINDOW_COUNT, count + 1).commit();
    }

    // ---------------------------------------------------------------- report

    private static String summarize(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String msg = root.getMessage();
        String s = root.getClass().getSimpleName() + (msg != null ? ": " + msg : "");
        if (s.length() > 160) s = s.substring(0, 160) + "…";
        return redact(s);
    }

    private static String buildReport(Thread thread, Throwable error, long now) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("SORA CRASH REPORT");
        pw.println("Time: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(now)));
        pw.println("Thread: " + (thread != null ? thread.getName() : "?"));
        pw.println("Device: " + Build.MANUFACTURER + " " + Build.MODEL
                + " (Android " + Build.VERSION.RELEASE + ", SDK " + Build.VERSION.SDK_INT + ")");
        if (appCtx != null) {
            try {
                pw.println("App: " + appCtx.getPackageName() + " v"
                        + appCtx.getPackageManager().getPackageInfo(appCtx.getPackageName(), 0).versionName);
            } catch (Throwable ignored) { }
        }
        synchronized (BREADCRUMBS) {
            if (!BREADCRUMBS.isEmpty()) {
                pw.println("\n--- Breadcrumbs (last actions) ---");
                for (String b : BREADCRUMBS) pw.println(b);
            }
        }
        pw.println("\n--- Stack trace ---");
        error.printStackTrace(pw);
        pw.flush();
        String text = redact(sw.toString());
        if (text.length() > MAX_LOG_CHARS) text = text.substring(0, MAX_LOG_CHARS) + "\n…[truncated]";
        return text;
    }

    private static File crashDir() {
        if (appCtx == null) return null;
        File dir = new File(appCtx.getFilesDir(), "crash");
        if (!dir.exists() && !dir.mkdirs()) return null;
        return dir;
    }

    private static File writeLog(String report, long now) {
        File dir = crashDir();
        if (dir == null) return null;
        String name = "crash-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(new Date(now)) + ".log";
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(report.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Throwable t) {
            return null;
        }
        pruneOldLogs(dir);
        return f;
    }

    private static void pruneOldLogs(File dir) {
        File[] files = dir.listFiles((d, n) -> n.startsWith("crash-") && n.endsWith(".log"));
        if (files == null || files.length <= MAX_LOG_FILES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < files.length - MAX_LOG_FILES; i++) {
            //noinspection ResultOfMethodCallIgnored
            files[i].delete();
        }
    }

    // ---------------------------------------------------------------- public read API

    /** Last crash ka redacted log text, ya null agar koi crash nahi hua. */
    public static String readLastLog(Context ctx) {
        if (appCtx == null && ctx != null) appCtx = ctx.getApplicationContext();
        SharedPreferences p = prefs();
        String path = p != null ? p.getString(KEY_LAST_LOG, "") : "";
        if (path != null && !path.isEmpty()) {
            String t = readFile(new File(path));
            if (t != null) return t;
        }
        File dir = crashDir();
        if (dir == null) return null;
        File[] files = dir.listFiles((d, n) -> n.endsWith(".log"));
        if (files == null || files.length == 0) return null;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        return readFile(files[files.length - 1]);
    }

    public static String readLogFile(String path) {
        return path == null ? null : readFile(new File(path));
    }

    private static String readFile(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), MAX_LOG_CHARS)];
            int read = 0, n;
            while (read < buf.length && (n = in.read(buf, read, buf.length - read)) > 0) read += n;
            return new String(buf, 0, read, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String lastCrashSummary(Context ctx) {
        if (appCtx == null && ctx != null) appCtx = ctx.getApplicationContext();
        SharedPreferences p = prefs();
        return p != null ? p.getString(KEY_LAST_SUMMARY, null) : null;
    }

    public static long lastCrashAt(Context ctx) {
        if (appCtx == null && ctx != null) appCtx = ctx.getApplicationContext();
        SharedPreferences p = prefs();
        return p != null ? p.getLong(KEY_LAST_CRASH_AT, 0) : 0;
    }

    public static void clearLogs(Context ctx) {
        if (appCtx == null && ctx != null) appCtx = ctx.getApplicationContext();
        File dir = crashDir();
        if (dir != null) {
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
        SharedPreferences p = prefs();
        if (p != null) p.edit().remove(KEY_LAST_LOG).remove(KEY_LAST_SUMMARY).apply();
    }

    // ---------------------------------------------------------------- session flags
    // Recovery screen ye flags set karti hai; MainActivity onCreate me consume kare.

    public static void requestClearSession(Context ctx) {
        SharedPreferences p = prefsOf(ctx);
        if (p != null) p.edit().putBoolean(KEY_CLEAR_SESSION, true).commit();
    }

    /** True sirf ek baar — flag padhte hi clear ho jata hai. */
    public static boolean consumeClearSessionFlag(Context ctx) {
        SharedPreferences p = prefsOf(ctx);
        if (p == null || !p.getBoolean(KEY_CLEAR_SESSION, false)) return false;
        p.edit().remove(KEY_CLEAR_SESSION).apply();
        return true;
    }

    public static void requestSafeRestart(Context ctx) {
        SharedPreferences p = prefsOf(ctx);
        if (p != null) p.edit().putBoolean(KEY_SAFE_RESTART, true).commit();
    }

    /** True sirf ek baar — Safe Restart pe heavy/optional features skip karne ke liye. */
    public static boolean consumeSafeRestartFlag(Context ctx) {
        SharedPreferences p = prefsOf(ctx);
        if (p == null || !p.getBoolean(KEY_SAFE_RESTART, false)) return false;
        p.edit().remove(KEY_SAFE_RESTART).apply();
        return true;
    }

    private static SharedPreferences prefs() {
        return appCtx != null ? appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) : null;
    }

    private static SharedPreferences prefsOf(Context ctx) {
        if (ctx != null) return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs();
    }

    // ---------------------------------------------------------------- redaction

    private static final String MASK = "[REDACTED]";

    // key=value / key: value / "key":"value" — sensitive key names
    private static final Pattern KV = Pattern.compile(
            "(?i)\\b(api[_-]?key|apikey|access[_-]?token|refresh[_-]?token|id[_-]?token|token|"
            + "password|passwd|pwd|secret|client[_-]?secret|authorization|auth|cookie|set-cookie|"
            + "session|sessionid|private[_-]?key|x-api-key|x-goog-api-key)\\b"
            + "(\\s*[:=]\\s*|\"\\s*:\\s*\")"
            + "((?i:Bearer|Basic)\\s+[^\\s,;\\]}&\"']+|\"[^\"]*\"|'[^']*'|[^\\s,;\\]}&\"']+)");

    // Bearer / Basic credentials
    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}");

    // URL query params: ?key=...&token=... etc.
    private static final Pattern URL_PARAM = Pattern.compile(
            "(?i)([?&](?:key|api[_-]?key|token|access_token|auth|password|secret|session)=)"
            + "[^&\\s\"']+");

    // Known key shapes: Google AQ./AIza, OpenAI sk-, Groq gsk_, GitHub ghp_/github_pat_,
    // Slack xox*, AWS AKIA, JWT (eyJ...), generic long hex/base64 blobs
    private static final Pattern KEY_SHAPES = Pattern.compile(
            "\\b(AQ\\.[A-Za-z0-9_-]{10,}|AIza[0-9A-Za-z_-]{20,}|sk-[A-Za-z0-9_-]{16,}"
            + "|gsk_[A-Za-z0-9]{16,}|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}"
            + "|xox[baprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}"
            + "|eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{2,})\\b");

    private static final Pattern LONG_BLOB = Pattern.compile(
            "\\b[A-Za-z0-9+/=_-]{48,}\\b");

    private static final Pattern EMAIL = Pattern.compile(
            "\\b([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})\\b");

    /** Kisi bhi text se secrets mask karo. Log likhne/copy/share se pehle hamesha lagao. */
    public static String redact(String text) {
        if (text == null) return null;
        String out = KV.matcher(text).replaceAll("$1$2" + MASK);
        out = BEARER.matcher(out).replaceAll("$1 " + MASK);
        out = URL_PARAM.matcher(out).replaceAll("$1" + MASK);
        out = KEY_SHAPES.matcher(out).replaceAll(MASK);
        out = EMAIL.matcher(out).replaceAll("$1***@$2");
        out = LONG_BLOB.matcher(out).replaceAll(MASK);
        return out;
    }
}
