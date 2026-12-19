package com.sora.browser;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;

/** v9 PWA Web App: home-screen shortcut se fullscreen app jaisa khulta hai.
 *  Mini glass header, ad-blocker, background audio (SoraWebView + media service),
 *  external links Sora Browser me. */
public class SoraWebAppActivity extends Activity {
    private SoraWebView wv;
    private ProgressBar progress;
    private String appUrl = "", appName = "Web App", appHost = "";

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        getWindow().setDecorFitsSystemWindows(false);
        Intent in = getIntent();
        if (in != null) {
            appUrl = in.getStringExtra("url") != null ? in.getStringExtra("url")
                    : (in.getData() != null ? in.getDataString() : "");
            appName = in.getStringExtra("name") != null ? in.getStringExtra("name") : "Web App";
        }
        if (appUrl == null || !appUrl.startsWith("http")) { finish(); return; }
        try { appHost = Uri.parse(appUrl).getHost(); } catch (Exception ignored) {}
        String theme = in != null ? in.getStringExtra("theme") : null;
        int themeColor = 0xFF0B0D14;
        try { if (theme != null && theme.startsWith("#")) themeColor = Color.parseColor(theme); }
        catch (Exception ignored) {}

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF05070D);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        // Mini header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(themeColor);
        head.setPadding(dp(14), dp(38), dp(10), dp(10));
        ImageView fav = new ImageView(this);
        fav.setImageResource(R.drawable.ic_globe);
        fav.setLayoutParams(new LinearLayout.LayoutParams(dp(22), dp(22)));
        head.addView(fav);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
        mlp.leftMargin = dp(10); mid.setLayoutParams(mlp);
        TextView name = new TextView(this);
        name.setText(appName); name.setTextColor(0xFFFFFFFF); name.setTextSize(15);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(name);
        TextView host = new TextView(this);
        host.setText(appHost != null ? appHost : ""); host.setTextColor(0x99FFFFFF); host.setTextSize(11);
        host.setSingleLine(true);
        mid.addView(host);
        head.addView(mid);
        head.addView(headBtn(R.drawable.ic_refresh, v -> { if (wv != null) wv.reload(); }));
        head.addView(headBtn(R.drawable.ic_external, v -> openInSora()));
        head.addView(headBtn(R.drawable.ic_close, v -> finish()));
        col.addView(head);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        col.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));

        wv = new SoraWebView(this);
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true); ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT); ws.setLoadsImagesAutomatically(true);
        ws.setLoadWithOverviewMode(true); ws.setUseWideViewPort(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        if (Build.VERSION.SDK_INT >= 26) ws.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, false);
        SoraAdBlocker.get(this);
        wv.setWebViewClient(new WebViewClient() {
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                String url = req.getUrl().toString();
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    // App ke host se bahar ka main-frame link Sora Browser me
                    String h = req.getUrl().getHost();
                    if (req.isForMainFrame() && req.hasGesture() && h != null && appHost != null
                            && !h.equals(appHost) && !h.endsWith("." + appHost)) {
                        try {
                            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                            i.setPackage(getPackageName());
                            startActivity(i);
                            return true;
                        } catch (Exception ignored) { return false; }
                    }
                    return false;
                }
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (Exception ignored) {}
                return true;
            }
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                if (!req.isForMainFrame()) {
                    String host = req.getUrl().getHost();
                    if (SoraAdBlocker.get(SoraWebAppActivity.this).shouldBlock(host, appHost)) {
                        SoraAdBlocker.get(SoraWebAppActivity.this).recordBlocked();
                        return new WebResourceResponse("text/plain", "utf-8",
                                new ByteArrayInputStream("".getBytes()));
                    }
                }
                return null;
            }
            public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                try { v.reload(); } catch (Exception ignored) {}
                return true;
            }
        });
        wv.setWebChromeClient(new WebChromeClient() {
            public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
            }
        });
        col.addView(wv, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        if (s != null) wv.restoreState(s); else wv.loadUrl(appUrl);
    }

    private ImageView headBtn(int icon, View.OnClickListener click) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setBackgroundResource(R.drawable.bg_glass_circle);
        iv.setPadding(dp(9), dp(9), dp(9), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        lp.leftMargin = dp(8);
        iv.setLayoutParams(lp);
        iv.setOnClickListener(v -> {
            try { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
            click.onClick(v);
        });
        return iv;
    }
    private void openInSora() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(wv != null && wv.getUrl() != null ? wv.getUrl() : appUrl));
            i.setPackage(getPackageName());
            i.setClassName(getPackageName(), "com.sora.browser.MainActivity");
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Sora me nahi khula", Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void onBackPressed() {
        if (wv != null && wv.canGoBack()) wv.goBack();
        else super.onBackPressed();
    }
    @Override protected void onPause() {
        super.onPause();
        // Background audio: media chal raha ho to service zinda rakho
        try {
            if (SoraWebView.backgroundPlay) {
                Intent svc = new Intent(this, SoraMediaService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
                else startService(svc);
            } else if (wv != null) wv.onPause();
        } catch (Exception ignored) {}
    }
    @Override protected void onResume() {
        super.onResume();
        if (wv != null) wv.onResume();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (wv != null) wv.saveState(out);
    }
    @Override protected void onDestroy() {
        super.onDestroy();
        try {
            if (wv != null) { wv.stopLoading(); wv.destroy(); wv = null; }
        } catch (Exception ignored) {}
    }
}
