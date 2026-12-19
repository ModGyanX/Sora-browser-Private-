package com.sora.browser;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Refined "S" monogram: sleek serif S with a diagonal liquid-pearl +
 *  cyan-violet-rose specular sheen gliding inside the letterform every 3s,
 *  plus 3 tiny understated breathing 4-point sparkles. No rainbow ring.
 *  Pure Canvas + ValueAnimator, stops on detach. */
public class SoraAiEmblemView extends View {
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final Rect bounds = new Rect();
    private ValueAnimator animator;
    private float phase; // 0..1 over 3s

    public SoraAiEmblemView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // shadow layer
        textPaint.setTypeface(Typeface.create("serif", Typeface.BOLD_ITALIC));
        textPaint.setTextAlign(Paint.Align.CENTER);
        sparkPaint.setStyle(Paint.Style.FILL);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(3000);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> { phase = (Float) a.getAnimatedValue(); invalidate(); });
        animator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) { animator.cancel(); animator = null; }
        super.onDetachedFromWindow();
    }

    private Path sparkle(float cx, float cy, float r) {
        Path p = new Path();
        float w = r * 0.22f;
        p.moveTo(cx, cy - r);
        p.quadTo(cx + w, cy - w, cx + r, cy);
        p.quadTo(cx + w, cy + w, cx, cy + r);
        p.quadTo(cx - w, cy + w, cx - r, cy);
        p.quadTo(cx - w, cy - w, cx, cy - r);
        p.close();
        return p;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f, cy = h / 2f;
        float density = getResources().getDisplayMetrics().density;
        float textSize = Math.min(w, h) * 0.72f;
        textPaint.setTextSize(textSize);

        // Diagonal liquid-pearl gradient; sheen band glides across every 3s.
        float span = Math.min(w, h);
        LinearGradient pearl = new LinearGradient(
                cx - span / 2f, cy - span / 2f, cx + span / 2f, cy + span / 2f,
                new int[]{0xFFF4F6FF, 0xFFD9E6FF, 0xFFB9A7E8, 0xFFF3C6D3, 0xFFFFFFFF},
                new float[]{0f, 0.34f, 0.52f, 0.68f, 1f}, Shader.TileMode.CLAMP);
        float travel = (phase * 1.8f - 0.4f) * span;
        matrix.reset();
        matrix.setTranslate(travel * 0.7f, travel * 0.7f);
        pearl.setLocalMatrix(matrix);
        textPaint.setShader(pearl);
        textPaint.setShadowLayer(14f * density, 0, 3f * density, 0x408A7CFF);
        textPaint.getTextBounds("S", 0, 1, bounds);
        canvas.drawText("S", cx, cy - bounds.exactCenterY(), textPaint);
        textPaint.setShadowLayer(0, 0, 0, 0);

        // 3 understated breathing sparkles.
        float[][] spots = {{0.82f, 0.24f}, {0.16f, 0.36f}, {0.74f, 0.80f}};
        int[] colors = {0xFFBFE9FF, 0xFFE3D7FF, 0xFFFFD1DA};
        for (int i = 0; i < 3; i++) {
            float breathe = 0.55f + 0.45f * (float) Math.sin(phase * Math.PI * 2 + i * 2.1);
            sparkPaint.setColor(colors[i]);
            sparkPaint.setAlpha((int) (170 * breathe));
            float r = Math.min(w, h) * 0.045f * (0.7f + 0.5f * breathe);
            canvas.drawPath(sparkle(w * spots[i][0], h * spots[i][1], Math.max(r, 2.5f * density)), sparkPaint);
        }
    }
}
