package com.sora.browser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Crash Recovery screen — SoraCrashShield crash ke baad ise kholta hai.
 *
 * Teen raaste:
 *  - Safe Restart : app wapas khulta hai, safe-restart flag + extra ke saath
 *                   (MainActivity heavy/optional features skip kar sakta hai).
 *  - Fresh Start  : clear-session flag set hota hai (MainActivity tabs/session
 *                   saaf kare), cache wipe hota hai, keys/passwords safe rehte hain.
 *  - Copy / Share Log : redacted crash log clipboard ya share sheet me.
 *
 * Manifest hook chahiye (parent integration):
 *   <activity android:name=".SoraCrashRecoveryActivity" android:exported="false"
 *       android:excludeFromRecents="true" android:launchMode="singleTop"
 *       android:theme="@style/Theme.Sora"/>
 */
public class SoraCrashRecoveryActivity extends Activity {

    private static final int BG = 0xFF05070D;
    private static final int GLASS = 0x1AFFFFFF;
    private static final int GLASS_BORDER = 0x33FFFFFF;
    private static final int TEXT = 0xFFF2F5FA;
    private static final int MUTED = 0xFF9AA7BD;
    private static final int ACCENT = 0xFF22D3EE;
    private static final int DANGER = 0xFFF43F5E;

    private String logText;
    private boolean logExpanded = false;
    private TextView logView;
    private TextView toggleLogBtn;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(BG);

        Intent in = getIntent();
        String logPath = in != null ? in.getStringExtra(SoraCrashShield.EXTRA_LOG_PATH) : null;
        String summary = in != null ? in.getStringExtra(SoraCrashShield.EXTRA_SUMMARY) : null;
        long when = in != null ? in.getLongExtra(SoraCrashShield.EXTRA_TIME, 0) : 0;
        if (summary == null) summary = SoraCrashShield.lastCrashSummary(this);
        logText = SoraCrashShield.readLogFile(logPath);
        if (logText == null) logText = SoraCrashShield.readLastLog(this);
        if (logText == null) logText = "No crash log found.";
        logText = SoraCrashShield.redact(logText); // belt-and-braces

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(22), dp(64), dp(22), dp(32));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        // Shield icon in glass circle
        LinearLayout badge = new LinearLayout(this);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(glass(36, GLASS, GLASS_BORDER));
        ImageView icon = new ImageView(this);
        try { icon.setImageResource(R.drawable.ic_shield); } catch (Throwable ignored) { }
        icon.setColorFilter(ACCENT);
        badge.addView(icon, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        badgeLp.bottomMargin = dp(18);
        root.addView(badge, badgeLp);

        root.addView(tv("Sora hit a snag", 24, true, TEXT));
        TextView sub = tv("The app crashed, but your data, keys and passwords are safe. "
                + "Pick how to continue — the crash log below has secrets removed automatically.",
                14, false, MUTED);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(dp(6), dp(8), dp(6), 0);
        root.addView(sub);

        // Summary card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(20, GLASS, GLASS_BORDER));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.topMargin = dp(22);
        TextView cardTitle = tv("WHAT HAPPENED", 11, true, ACCENT);
        card.addView(cardTitle);
        TextView sum = tv(summary != null ? summary : "Unknown error", 14, false, TEXT);
        sum.setPadding(0, dp(6), 0, 0);
        card.addView(sum);
        if (when > 0) {
            TextView time = tv(new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.US)
                    .format(new Date(when)), 12, false, MUTED);
            time.setPadding(0, dp(4), 0, 0);
            card.addView(time);
        }
        root.addView(card, cardLp);

        // Actions
        root.addView(primaryButton("Safe Restart", v -> safeRestart()));
        root.addView(ghostButton("Fresh Start (clear session)", v -> confirmFreshStart()));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.topMargin = dp(10);
        TextView copy = ghostButton("Copy Log", v -> copyLog());
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(0, -2, 1f);
        copyLp.rightMargin = dp(5);
        row.addView(copy, copyLp);
        TextView share = ghostButton("Share Log", v -> shareLog());
        LinearLayout.LayoutParams shareLp = new LinearLayout.LayoutParams(0, -2, 1f);
        shareLp.leftMargin = dp(5);
        row.addView(share, shareLp);
        root.addView(row, rowLp);

        // Collapsible log preview
        toggleLogBtn = tv("Show crash log  ▾", 13, true, ACCENT);
        toggleLogBtn.setGravity(Gravity.CENTER);
        toggleLogBtn.setPadding(0, dp(20), 0, dp(8));
        toggleLogBtn.setOnClickListener(v -> toggleLog());
        root.addView(toggleLogBtn);

        logView = tv(previewText(), 11, false, MUTED);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setBackground(glass(16, 0x14FFFFFF, GLASS_BORDER));
        logView.setPadding(dp(14), dp(12), dp(14), dp(12));
        logView.setTextIsSelectable(true);
        logView.setVisibility(View.GONE);
        root.addView(logView, new LinearLayout.LayoutParams(-1, -2));

        TextView close = tv("Close", 13, false, MUTED);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(18), 0, 0);
        close.setOnClickListener(v -> finish());
        root.addView(close);

        setContentView(scroll);
    }

    // ---------------------------------------------------------------- actions

    private void safeRestart() {
        SoraCrashShield.requestSafeRestart(this);
        restartApp(false);
    }

    private void confirmFreshStart() {
        new AlertDialog.Builder(this)
                .setTitle("Fresh Start?")
                .setMessage("Open tabs and the current session will be cleared, and the app "
                        + "cache will be wiped. Your API keys, passwords, bookmarks and "
                        + "downloads stay untouched.")
                .setPositiveButton("Fresh Start", (d, w) -> {
                    SoraCrashShield.requestClearSession(this);
                    wipeCache();
                    restartApp(true);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void restartApp(boolean fresh) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch == null) { finish(); return; }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        launch.putExtra(fresh ? SoraCrashShield.EXTRA_FRESH_START
                : SoraCrashShield.EXTRA_SAFE_RESTART, true);
        startActivity(launch);
        finish();
    }

    private void copyLog() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Sora crash log", logText));
            toast("Crash log copied (secrets removed)");
        }
    }

    private void shareLog() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "Sora crash log");
        send.putExtra(Intent.EXTRA_TEXT, logText);
        try {
            startActivity(Intent.createChooser(send, "Share crash log"));
        } catch (Throwable t) {
            toast("No app found to share with");
        }
    }

    private void wipeCache() {
        try { deleteRecursive(getCacheDir()); } catch (Throwable ignored) { }
        try { deleteRecursive(getCodeCacheDir()); } catch (Throwable ignored) { }
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    // ---------------------------------------------------------------- ui helpers

    private void toggleLog() {
        logExpanded = !logExpanded;
        logView.setVisibility(logExpanded ? View.VISIBLE : View.GONE);
        toggleLogBtn.setText(logExpanded ? "Hide crash log  ▴" : "Show crash log  ▾");
    }

    private String previewText() {
        return logText.length() > 6000 ? logText.substring(0, 6000) + "\n…[full log in Copy/Share]"
                : logText;
    }

    private TextView tv(String text, int sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView primaryButton(String label, View.OnClickListener click) {
        TextView b = tv(label, 16, true, 0xFF04121A);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(16), 0, dp(16));
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF22D3EE, 0xFF38BDF8});
        g.setCornerRadius(dp(18));
        b.setBackground(g);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(22);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView ghostButton(String label, View.OnClickListener click) {
        TextView b = tv(label, 15, true, TEXT);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(15), 0, dp(15));
        b.setBackground(glass(18, GLASS, GLASS_BORDER));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable glass(int radiusDp, int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        g.setStroke(dp(1), stroke);
        return g;
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }
}
