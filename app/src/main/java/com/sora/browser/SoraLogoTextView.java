package com.sora.browser;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.animation.LinearInterpolator;
import android.widget.TextView;

/** Home "Sora" wordmark: pearl-white base with a silky liquid-glass sheen
 *  (white -> crimson-rose #FFD1DA -> white) sweeping every 4.5s, plus a
 *  subtle breathing crimson glow. Paused while browsing / onPause so
 *  WebView FPS and battery stay untouched. (Plain TextView — project has
 *  zero AndroidX, so no AppCompatTextView.) */
public class SoraLogoTextView extends TextView {
    private ValueAnimator animator;
    private LinearGradient gradient;
    private final Matrix matrix = new Matrix();
    private boolean enabled = true;
    private float sweep; // 0..1
    private int accent = 0xFFFF2A4B, sheen = 0xFFFFD1DA;
    public void setAccent(int accentColor, int sheenColor) { accent = accentColor; sheen = sheenColor; gradient = null; applySheen(); invalidate(); }

    public SoraLogoTextView(Context c) { super(c); init(); }
    public SoraLogoTextView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        setLayerType(LAYER_TYPE_SOFTWARE, null); // shadow + shader
    }

    public void setAnimationEnabled(boolean on) {
        enabled = on;
        if (on) startAnim(); else stopAnim();
        if (!on) { getPaint().setShader(null); setTextColor(0xFFFFFFFF); invalidate(); }
    }

    private void startAnim() {
        if (animator != null || !isAttachedToWindow()) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(4500);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            sweep = (Float) a.getAnimatedValue();
            applySheen();
            invalidate();
        });
        animator.start();
    }

    private void stopAnim() {
        if (animator != null) { animator.cancel(); animator = null; }
    }

    private void applySheen() {
        int w = getWidth();
        if (w <= 0) return;
        if (gradient == null) {
            gradient = new LinearGradient(0, 0, w, 0,
                    new int[]{0xFFFFFFFF, 0xFFFFFFFF, sheen, 0xFFFFFFFF, 0xFFFFFFFF},
                    new float[]{0f, 0.38f, 0.5f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        }
        // Sheen band travels left -> right across the letters, then rests.
        float travel = (sweep * 1.7f - 0.35f) * w;
        matrix.reset();
        matrix.setTranslate(travel - w * 0.5f, 0);
        gradient.setLocalMatrix(matrix);
        getPaint().setShader(gradient);
        // Breathing glow synced with the crimson eye theme.
        float breathe = 0.5f + 0.5f * (float) Math.sin(sweep * Math.PI * 2);
        float density = getResources().getDisplayMetrics().density;
        setShadowLayer((6f + 5f * breathe) * density, 0, 2f * density,
                (int) ((0x55 + 0x35 * breathe)) << 24 | (accent & 0x00FFFFFF));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        gradient = null;
        if (enabled) applySheen();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (enabled) startAnim();
    }

    @Override protected void onDetachedFromWindow() {
        stopAnim();
        super.onDetachedFromWindow();
    }
}
