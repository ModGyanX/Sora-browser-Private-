package com.sora.browser;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Sleek liquid-shimmer thinking bars: subtle pearl-violet-cyan pulse +
 *  one small breathing sparkle. Refined, never neon. */
public class SoraThinkingView extends View {
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private ValueAnimator animator;
    private float phase;

    public SoraThinkingView(Context c) {
        super(c);
        spark.setStyle(Paint.Style.FILL);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1400);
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
        float density = getResources().getDisplayMetrics().density;
        float[] widths = {0.92f, 0.74f, 0.55f};
        float barH = 11f * density, gap = 9f * density, left = 30f * density;
        for (int i = 0; i < 3; i++) {
            float bw = (w - left) * widths[i];
            float top = i * (barH + gap) + 2f * density;
            float shift = ((phase + i * 0.18f) % 1f) * bw * 2f - bw;
            LinearGradient g = new LinearGradient(left + shift, top, left + shift + bw, top,
                    new int[]{0x1AFFFFFF, 0x66C9B8FF, 0x809FE8FF, 0x1AFFFFFF},
                    null, Shader.TileMode.CLAMP);
            bar.setShader(g);
            rect.set(left, top, left + bw, top + barH);
            canvas.drawRoundRect(rect, barH / 2f, barH / 2f, bar);
        }
        float cx = 14f * density, cy = h / 2f;
        float breathe = 0.6f + 0.4f * (float) Math.sin(phase * Math.PI * 2);
        float r = 9f * density * breathe;
        Path p = new Path();
        float ww = r * 0.22f;
        p.moveTo(cx, cy - r); p.quadTo(cx + ww, cy - ww, cx + r, cy);
        p.quadTo(cx + ww, cy + ww, cx, cy + r); p.quadTo(cx - ww, cy + ww, cx - r, cy);
        p.quadTo(cx - ww, cy - ww, cx, cy - r); p.close();
        spark.setColor(0xFFCFE9FF);
        spark.setAlpha((int) (200 * breathe));
        canvas.drawPath(p, spark);
    }
}
