package com.sora.browser;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Soft ambient aurora aura behind the AI header: low-alpha blurred radial
 *  mesh ovals drifting on sine waves. Atmospheric, never garish. */
public class AmbientAuroraView extends View {
    private static final int[] COLORS = {0x334F7CFF, 0x29A855F7, 0x26FF3366, 0x1F00D4FF};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator animator;
    private float phase;

    public AmbientAuroraView(Context c) {
        super(c);
        setClickable(false); setFocusable(false);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
        animator.setDuration(9000);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> { phase = (Float) a.getAnimatedValue(); invalidate(); });
        animator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) { animator.cancel(); animator = null; }
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        // Four soft ovals, sine-drifted, radial falloff to transparent.
        float[][] base = {{0.28f, 0.42f}, {0.72f, 0.34f}, {0.55f, 0.72f}, {0.40f, 0.18f}};
        for (int i = 0; i < COLORS.length; i++) {
            float cx = w * base[i][0] + (float) Math.sin(phase + i * 1.7) * w * 0.055f;
            float cy = h * base[i][1] + (float) Math.cos(phase * 0.8 + i * 2.3) * h * 0.10f;
            float r = Math.max(w, h) * (0.42f + 0.05f * (float) Math.sin(phase + i));
            paint.setShader(new RadialGradient(cx, cy, r,
                    new int[]{COLORS[i], COLORS[i] & 0x00FFFFFF},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.save();
            canvas.scale(1f, 0.72f, cx, cy);
            canvas.drawCircle(cx, cy, r, paint);
            canvas.restore();
        }
        paint.setShader(null);
    }
}
