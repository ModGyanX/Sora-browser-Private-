package com.sora.browser;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** v8 Sora Glass Media Player: downloaded video/audio, MediaPlayer + TextureView.
 *  Gestures brightness/volume/seek, speed, fit/fill, rotation/touch lock, PiP,
 *  background audio (SoraMediaService), external app open.
 *  Codec limit: jo format phone ka MediaPlayer decode kare wahi chalega
 *  (mkv/ts ke kuch codecs nahi chal sakte — error pe external app option). */
public class SoraMediaPlayerActivity extends Activity {
    private TextureView texture;
    private MediaPlayer mp;
    private Uri uri; private String name = "Media", mime = "";
    private boolean audioOnly, prepared, playing, touchLocked, rotationLocked, fillMode, scrubbing;
    private float speed = 1f;
    private TextView titleTv, timeTv, playBtn, speedBtn, hud;
    private SeekBar seek;
    private LinearLayout controls;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float downX, downY, startVal; private long lastTap; private boolean gestureMoved;
    private int videoW, videoH;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Intent in = getIntent();
        uri = in != null ? in.getData() : null;
        if (in != null) {
            name = in.getStringExtra("name") != null ? in.getStringExtra("name") : "Media";
            mime = in.getStringExtra("mime") != null ? in.getStringExtra("mime") : "";
        }
        audioOnly = mime.startsWith("audio") || name.toLowerCase(Locale.US).matches(".*\\.(mp3|m4a|aac|ogg|wav|flac)$");
        if (uri == null) { Toast.makeText(this, "File nahi mili", Toast.LENGTH_SHORT).show(); finish(); return; }
        buildUi();
        setupPlayer();
    }

    private TextView tv(String t, float sp, boolean bold) {
        TextView v = new TextView(this); v.setText(t); v.setTextColor(0xFFFFFFFF);
        v.setTextSize(sp); if (bold) v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return v;
    }
    private TextView pill(String t) {
        TextView v = tv(t, 12.5f, true); v.setGravity(Gravity.CENTER);
        v.setBackgroundResource(R.drawable.bg_glass_pill_button);
        v.setPadding(dp(13), dp(9), dp(13), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8); lp.topMargin = dp(8); v.setLayoutParams(lp);
        press(v); return v;
    }
    private void press(View v) {
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                try { view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
                view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start();
            } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                view.animate().scaleX(1f).scaleY(1f).setDuration(160)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
            return false;
        });
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF05070D);
        texture = new TextureView(this);
        root.addView(texture, new FrameLayout.LayoutParams(-1, -1));
        if (audioOnly) {
            ImageView art = new ImageView(this);
            art.setImageResource(R.drawable.ic_audio);
            art.setPadding(dp(70), dp(70), dp(70), dp(70));
            FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(dp(240), dp(240));
            alp.gravity = Gravity.CENTER; art.setLayoutParams(alp);
            art.setBackgroundResource(R.drawable.bg_glass_circle);
            root.addView(art);
        }
        // Gesture layer
        View gestures = new View(this);
        gestures.setOnTouchListener(this::onGesture);
        root.addView(gestures, new FrameLayout.LayoutParams(-1, -1));

        hud = tv("", 14, true); hud.setGravity(Gravity.CENTER);
        hud.setBackgroundResource(R.drawable.bg_glass_pill_button);
        hud.setPadding(dp(16), dp(10), dp(16), dp(10)); hud.setVisibility(View.GONE);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(-2, -2);
        hlp.gravity = Gravity.CENTER; hud.setLayoutParams(hlp);
        root.addView(hud);

        // Top bar: back + title + external
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL); top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(34), dp(14), dp(10));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(42)));
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setBackgroundResource(R.drawable.bg_glass_circle);
        press(back); back.setOnClickListener(v -> finish());
        top.addView(back);
        titleTv = tv(name, 14.5f, true);
        titleTv.setMaxLines(1); titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1);
        tlp.leftMargin = dp(12); titleTv.setLayoutParams(tlp);
        top.addView(titleTv);
        ImageView ext = new ImageView(this);
        ext.setImageResource(R.drawable.ic_external);
        ext.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(42)));
        ext.setPadding(dp(10), dp(10), dp(10), dp(10));
        ext.setBackgroundResource(R.drawable.bg_glass_circle);
        press(ext); ext.setOnClickListener(v -> openExternal());
        top.addView(ext);
        FrameLayout.LayoutParams toplp = new FrameLayout.LayoutParams(-1, -2);
        toplp.gravity = Gravity.TOP; top.setLayoutParams(toplp);
        root.addView(top);

        // Bottom controls glass
        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setBackgroundResource(R.drawable.bg_smoked_sheet);
        controls.setPadding(dp(16), dp(12), dp(16), dp(20));
        timeTv = tv("0:00 / 0:00", 12, false); timeTv.setTextColor(0xE6FFFFFF);
        controls.addView(timeTv);
        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                if (user && prepared && mp != null) {
                    try {
                        int dur = mp.getDuration();
                        if (dur > 0) showHud(fmtTime(dur * p / 1000) + " / " + fmtTime(dur));
                    } catch (Exception ignored) {}
                }
            }
            public void onStartTrackingTouch(SeekBar sb) { scrubbing = true; }
            public void onStopTrackingTouch(SeekBar sb) {
                scrubbing = false;
                if (prepared && mp != null) {
                    try { int dur = mp.getDuration(); if (dur > 0) mp.seekTo(dur * sb.getProgress() / 1000); }
                    catch (Exception ignored) {}
                }
            }
        });
        controls.addView(seek);
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL); row1.setGravity(Gravity.CENTER_VERTICAL);
        TextView back10 = pill("-10s"); back10.setOnClickListener(v -> seekBy(-10000)); row1.addView(back10);
        playBtn = pill("Pause"); playBtn.setOnClickListener(v -> togglePlay()); row1.addView(playBtn);
        TextView fwd10 = pill("+10s"); fwd10.setOnClickListener(v -> seekBy(10000)); row1.addView(fwd10);
        speedBtn = pill("1.0x"); speedBtn.setOnClickListener(v -> cycleSpeed()); row1.addView(speedBtn);
        controls.addView(row1);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        TextView fit = pill(audioOnly ? "Audio" : "Fit / Fill");
        fit.setOnClickListener(v -> { fillMode = !fillMode; applyTransform(); showHud(fillMode ? "Fill screen" : "Fit screen"); });
        row2.addView(fit);
        TextView rot = pill("Rotation Lock");
        rot.setOnClickListener(v -> {
            rotationLocked = !rotationLocked;
            setRequestedOrientation(rotationLocked
                    ? ActivityInfo.SCREEN_ORIENTATION_LOCKED : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            showHud(rotationLocked ? "Rotation lock ON" : "Rotation lock OFF");
        });
        row2.addView(rot);
        TextView lock = pill("Touch Lock");
        lock.setOnClickListener(v -> { touchLocked = !touchLocked; showHud(touchLocked ? "Touch lock ON — pill dobara dabao kholne ke liye" : "Touch lock OFF"); });
        row2.addView(lock);
        controls.addView(row2);
        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        TextView pip = pill("PiP Mode"); pip.setOnClickListener(v -> enterPip()); row3.addView(pip);
        TextView bg = pill("Background Audio");
        bg.setOnClickListener(v -> {
            try {
                Intent i = new Intent(this, SoraMediaService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            } catch (Exception ignored) {}
            showHud("Background audio ON — Home dabao, gaana/video chalega");
            moveTaskToBack(true);
        });
        row3.addView(bg);
        TextView sleep = pill("Sleep Timer");
        sleep.setOnClickListener(v -> cycleSleep(sleep));
        row3.addView(sleep);
        controls.addView(row3);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -2);
        clp.gravity = Gravity.BOTTOM; clp.leftMargin = dp(10); clp.rightMargin = dp(10); clp.bottomMargin = dp(10);
        controls.setLayoutParams(clp);
        root.addView(controls);
        setContentView(root);
    }

    private void setupPlayer() {
        mp = new MediaPlayer();
        try {
            mp.setDataSource(this, uri);
            mp.setAudioAttributes(new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(audioOnly ? android.media.AudioAttributes.CONTENT_TYPE_MUSIC
                            : android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build());
            mp.setOnPreparedListener(p -> {
                prepared = true; videoW = p.getVideoWidth(); videoH = p.getVideoHeight();
                applyTransform(); p.start(); playing = true; playBtn.setText("Pause");
                handler.post(tick);
            });
            mp.setOnCompletionListener(p -> { playing = false; playBtn.setText("Play"); });
            mp.setOnErrorListener((p, what, extra) -> {
                Toast.makeText(this, "Ye format phone player me nahi chala — upar wale button se external app me kholo",
                        Toast.LENGTH_LONG).show();
                return true;
            });
            mp.setOnVideoSizeChangedListener((p, w, h) -> { videoW = w; videoH = h; applyTransform(); });
            if (audioOnly) mp.prepareAsync();
            else texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                    try { mp.setSurface(new Surface(st)); mp.prepareAsync(); } catch (Exception ignored) {}
                }
                public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { applyTransform(); }
                public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                    try { if (mp != null) mp.setSurface(null); } catch (Exception ignored) {}
                    return true;
                }
                public void onSurfaceTextureUpdated(SurfaceTexture st) {}
            });
        } catch (Exception e) {
            Toast.makeText(this, "File khul nahi payi — external app try karo", Toast.LENGTH_LONG).show();
        }
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            try {
                if (prepared && mp != null && !scrubbing) {
                    int pos = mp.getCurrentPosition(), dur = mp.getDuration();
                    if (dur > 0) seek.setProgress(pos * 1000 / dur);
                    timeTv.setText(fmtTime(pos) + " / " + fmtTime(Math.max(dur, 0)));
                }
            } catch (Exception ignored) {}
            handler.postDelayed(this, 500);
        }
    };
    private static String fmtTime(int ms) {
        int s = Math.max(0, ms / 1000);
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }
    private void togglePlay() {
        if (!prepared || mp == null) return;
        try {
            if (mp.isPlaying()) { mp.pause(); playing = false; playBtn.setText("Play"); }
            else { mp.start(); playing = true; playBtn.setText("Pause"); }
            try { playBtn.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
        } catch (Exception ignored) {}
    }
    private void seekBy(int deltaMs) {
        if (!prepared || mp == null) return;
        try {
            int target = Math.max(0, Math.min(mp.getDuration(), mp.getCurrentPosition() + deltaMs));
            mp.seekTo(target); showHud(deltaMs < 0 ? "-10s" : "+10s");
        } catch (Exception ignored) {}
    }
    private void cycleSleep(TextView btn) {
        long remain = SoraV11.sleepRemainingMs();
        int next = remain <= 0 ? 15 : remain <= 16 * 60000L ? 30 : remain <= 31 * 60000L ? 45
                : remain <= 46 * 60000L ? 60 : 0;
        if (next == 0) {
            SoraV11.cancelSleep(); btn.setText("Sleep Timer"); showHud("Sleep timer band");
            return;
        }
        SoraV11.startSleep(this, next, new SoraV11.SleepListener() {
            public void onTick(long remainMs) {
                runOnUiThread(() -> {
                    btn.setText("Sleep " + SoraV11.formatCountdown(remainMs));
                    if (remainMs <= 5000 && mp != null) {
                        try { float v = Math.max(0f, remainMs / 5000f); mp.setVolume(v, v); }
                        catch (Exception ignored) {}
                    }
                });
            }
            public void onExpire() {
                runOnUiThread(() -> {
                    try { if (mp != null && mp.isPlaying()) mp.pause(); } catch (Exception ignored) {}
                    playing = false; if (playBtn != null) playBtn.setText("Play");
                    btn.setText("Sleep Timer"); showHud("Sleep timer: playback band");
                });
            }
        });
        btn.setText("Sleep " + next + "m");
        showHud("Sleep timer: " + next + " minute baad band hoga");
    }
    private void cycleSpeed() {
        float[] speeds = {0.5f, 1f, 1.25f, 1.5f, 2f};
        int idx = 0;
        for (int i = 0; i < speeds.length; i++) if (speeds[i] == speed) idx = i;
        speed = speeds[(idx + 1) % speeds.length];
        speedBtn.setText(speed + "x");
        if (prepared && mp != null && Build.VERSION.SDK_INT >= 23) {
            try { mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(speed)); } catch (Exception ignored) {}
        }
        showHud("Speed " + speed + "x");
    }
    private void applyTransform() {
        if (audioOnly || videoW <= 0 || videoH <= 0 || texture.getWidth() == 0) return;
        float viewW = texture.getWidth(), viewH = texture.getHeight();
        float scaleX = viewW / videoW, scaleY = viewH / videoH;
        float scale = fillMode ? Math.max(scaleX, scaleY) : Math.min(scaleX, scaleY);
        Matrix m = new Matrix();
        m.setScale(videoW * scale / viewW, videoH * scale / viewH, viewW / 2f, viewH / 2f);
        texture.setTransform(m);
    }
    private boolean onGesture(View v, MotionEvent e) {
        if (touchLocked) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                controls.setVisibility(View.VISIBLE);
                showHud("Touch lock ON — neeche Touch Lock pill dabao kholne ke liye");
            }
            return true;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); gestureMoved = false;
                if (e.getX() < v.getWidth() / 2f) {
                    float b = getWindow().getAttributes().screenBrightness;
                    startVal = b < 0 ? 0.5f : b;
                } else {
                    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                    startVal = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dy = downY - e.getY();
                if (Math.abs(dy) < dp(24) && Math.abs(e.getX() - downX) < dp(24)) return true;
                gestureMoved = true;
                float frac = dy / Math.max(1, v.getHeight());
                if (downX < v.getWidth() / 2f) {
                    float nb = Math.max(0.02f, Math.min(1f, startVal + frac));
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = nb; getWindow().setAttributes(lp);
                    showHud("Brightness " + Math.round(nb * 100) + "%");
                } else {
                    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                    if (am != null) {
                        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                        int nv = Math.max(0, Math.min(max, Math.round(startVal + frac * max)));
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0);
                        showHud("Volume " + (max > 0 ? nv * 100 / max : 0) + "%");
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (!gestureMoved) {
                    long now = System.currentTimeMillis();
                    if (now - lastTap < 320) { seekBy(e.getX() < v.getWidth() / 2f ? -10000 : 10000); lastTap = 0; }
                    else {
                        lastTap = now;
                        handler.postDelayed(() -> {
                            if (lastTap != 0 && System.currentTimeMillis() - lastTap >= 320) {
                                boolean show = controls.getVisibility() != View.VISIBLE;
                                controls.setVisibility(show ? View.VISIBLE : View.GONE);
                            }
                        }, 340);
                    }
                }
                return true;
            }
        }
        return true;
    }
    private void showHud(String text) {
        hud.setText(text); hud.setVisibility(View.VISIBLE); hud.setAlpha(1f);
        handler.removeCallbacks(hideHud);
        handler.postDelayed(hideHud, 900);
    }
    private final Runnable hideHud = () -> hud.animate().alpha(0f).setDuration(220)
            .withEndAction(() -> hud.setVisibility(View.GONE)).start();
    private void enterPip() {
        if (audioOnly) { showHud("Audio ke liye Background Audio use karo"); return; }
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Rational ratio = videoW > 0 && videoH > 0 ? new Rational(videoW, videoH) : new Rational(16, 9);
                enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(ratio).build());
            } catch (Exception e) { showHud("PiP is device pe nahi khula"); }
        }
    }
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (playing && !audioOnly) enterPip();
    }
    @Override public void onPictureInPictureModeChanged(boolean inPip, android.content.res.Configuration cfg) {
        super.onPictureInPictureModeChanged(inPip, cfg);
        controls.setVisibility(inPip ? View.GONE : View.VISIBLE);
    }
    private void openExternal() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri,
                    mime.isEmpty() ? (audioOnly ? "audio/*" : "video/*") : mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) { Toast.makeText(this, "Koi external app nahi mili", Toast.LENGTH_SHORT).show(); }
    }
    @Override protected void onPause() {
        super.onPause();
        // Background audio mode me chalta rahe; warna PiP ke bahar pause
        if (!isInPictureInPictureMode() && mp != null && prepared) {
            // Sirf tab pause jab user ne background audio nahi chuna — service
            // notification dikh raha ho to playback jaari rakho.
            try { if (!SoraMediaService.isRunning() && mp.isPlaying()) { mp.pause(); playing = false; playBtn.setText("Play"); } }
            catch (Exception ignored) {}
        }
    }
    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (mp != null) { try { mp.stop(); } catch (Exception ignored) {} mp.release(); mp = null; }
        super.onDestroy();
    }
}
