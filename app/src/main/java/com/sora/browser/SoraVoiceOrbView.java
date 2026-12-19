package com.sora.browser;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;

/**
 * Breathing liquid pearl orb for Sora Voice: crimson / violet / cyan layers,
 * level-reactive ripples, orbiting thinking arcs. Plain canvas, all paints
 * and paths preallocated; gradients rebuilt only on size change and scaled
 * with the canvas each frame, so onDraw allocates nothing.
 *
 * Modes: 0 idle, 1 listening, 2 thinking, 3 speaking.
 * The frame loop runs only while attached + visible (and not stop()ed).
 */
public class SoraVoiceOrbView extends View {
    public static final int MODE_IDLE = 0;
    public static final int MODE_LISTENING = 1;
    public static final int MODE_THINKING = 2;
    public static final int MODE_SPEAKING = 3;

    private static final long FRAME_MS = 16L; // ~60fps
    private static final int BLOB_POINTS = 72;

    // Palette: pearl highlight -> violet body -> crimson-violet rim, cyan accents.
    private static final int PEARL = 0xFFF6F1FF;
    private static final int VIOLET_LIGHT = 0xFFB79CFF;
    private static final int VIOLET = 0xFF7C4DFF;
    private static final int CRIMSON = 0xFFE11D63;
    private static final int CYAN = 0xFF22D3EE;

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint swirlPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path blobPath = new Path();
    private final RectF arcRect = new RectF();
    private final float[] blobX = new float[BLOB_POINTS];
    private final float[] blobY = new float[BLOB_POINTS];

    private int mode = MODE_IDLE;
    private float level;        // target level 0..1 from setLevel
    private float levelSmooth;  // eased level actually drawn
    private float rippleEnergy; // decays slowly, fed by level peaks
    private float phase;        // seconds, advanced by frame dt
    private long lastFrameMs;
    private boolean running = true;   // start()/stop() gate
    private boolean loopActive;

    private float cx, cy, baseRadius;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            loopActive = false;
            if (!shouldRun()) return;
            long now = System.currentTimeMillis();
            float dt = lastFrameMs == 0 ? 0.016f : Math.min(0.05f, (now - lastFrameMs) / 1000f);
            lastFrameMs = now;
            phase += dt;
            // Ease level toward target; ripples keep a little memory of peaks.
            float ease = mode == MODE_LISTENING || mode == MODE_SPEAKING ? 0.35f : 0.12f;
            levelSmooth += (level - levelSmooth) * ease;
            rippleEnergy = Math.max(levelSmooth, rippleEnergy * 0.965f);
            invalidate();
            schedule();
        }
    };

    public SoraVoiceOrbView(Context c) { super(c); init(); }
    public SoraVoiceOrbView(Context c, AttributeSet a) { super(c, a); init(); }
    public SoraVoiceOrbView(Context c, AttributeSet a, int defStyle) { super(c, a, defStyle); init(); }

    private void init() {
        setLayerType(LAYER_TYPE_HARDWARE, null);
        glowPaint.setStyle(Paint.Style.FILL);
        orbPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeCap(Paint.Cap.ROUND);
        swirlPaint.setStyle(Paint.Style.STROKE);
        swirlPaint.setStrokeCap(Paint.Cap.ROUND);
        ripplePaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStrokeCap(Paint.Cap.ROUND);
        highlightPaint.setStyle(Paint.Style.FILL);
        highlightPaint.setColor(Color.WHITE);
        dotPaint.setStyle(Paint.Style.FILL);
    }

    /** Audio level 0..1 (mic RMS while listening, TTS envelope while speaking). */
    public void setLevel(float value) {
        if (Float.isNaN(value)) value = 0f;
        level = Math.max(0f, Math.min(1f, value));
    }

    public float getLevel() { return level; }

    /** 0 idle, 1 listening, 2 thinking, 3 speaking. Out-of-range clamps to idle. */
    public void setMode(int newMode) {
        mode = (newMode >= MODE_IDLE && newMode <= MODE_SPEAKING) ? newMode : MODE_IDLE;
        if (mode == MODE_IDLE || mode == MODE_THINKING) level = 0f;
        invalidate();
    }

    public int getMode() { return mode; }

    public void start() {
        running = true;
        lastFrameMs = 0;
        schedule();
    }

    public void stop() {
        running = false;
        removeCallbacks(frame);
        loopActive = false;
    }

    private boolean shouldRun() {
        return running && isAttachedToWindow()
                && getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE;
    }

    private void schedule() {
        if (loopActive || !shouldRun()) return;
        loopActive = true;
        postDelayed(frame, FRAME_MS);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        lastFrameMs = 0;
        schedule();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(frame);
        loopActive = false;
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) { lastFrameMs = 0; schedule(); }
        else { removeCallbacks(frame); loopActive = false; }
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) { lastFrameMs = 0; schedule(); }
        else { removeCallbacks(frame); loopActive = false; }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cx = w / 2f;
        cy = h / 2f;
        baseRadius = Math.min(w, h) * 0.30f;
        if (baseRadius <= 0f) return;
        float density = getResources().getDisplayMetrics().density;
        rimPaint.setStrokeWidth(Math.max(1f, 1.25f * density));
        swirlPaint.setStrokeWidth(Math.max(1f, 1.5f * density));
        ripplePaint.setStrokeWidth(Math.max(1f, 1.5f * density));

        // Outer ambient glow (drawn in unscaled space).
        glowPaint.setShader(new RadialGradient(cx, cy, baseRadius * 1.9f,
                new int[]{0x4D7C4DFF, 0x26E11D63, 0x0022D3EE},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        // Orb body: pearl light source top-left melting into violet/crimson rim.
        // Built around (cx,cy) at baseRadius; canvas scale animates it for free.
        orbPaint.setShader(new RadialGradient(
                cx - baseRadius * 0.38f, cy - baseRadius * 0.42f, baseRadius * 1.55f,
                new int[]{PEARL, VIOLET_LIGHT, VIOLET, CRIMSON},
                new float[]{0f, 0.38f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        // Rim sweep: cyan -> violet -> crimson around the edge.
        rimPaint.setShader(new SweepGradient(cx, cy,
                new int[]{CYAN, VIOLET, CRIMSON, VIOLET_LIGHT, CYAN},
                new float[]{0f, 0.3f, 0.55f, 0.8f, 1f}));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (baseRadius <= 0f) return;
        try {
            drawOrb(canvas);
        } catch (Exception ignored) {
            // Never let a decorative view crash the voice sheet.
        }
    }

    private void drawOrb(Canvas canvas) {
        // Mode character: breathing speed/depth + how much level drives scale.
        float breathSpeed, breathDepth, levelGain;
        switch (mode) {
            case MODE_LISTENING: breathSpeed = 2.4f; breathDepth = 0.030f; levelGain = 0.34f; break;
            case MODE_THINKING:  breathSpeed = 3.6f; breathDepth = 0.045f; levelGain = 0.00f; break;
            case MODE_SPEAKING:  breathSpeed = 3.0f; breathDepth = 0.035f; levelGain = 0.30f; break;
            case MODE_IDLE:
            default:             breathSpeed = 1.4f; breathDepth = 0.035f; levelGain = 0.05f; break;
        }
        float breath = (float) Math.sin(phase * breathSpeed);
        float speakPulse = mode == MODE_SPEAKING
                ? 0.05f * (0.5f + 0.5f * (float) Math.sin(phase * 9.0f)) * (0.35f + levelSmooth)
                : 0f;
        float scale = 1f + breath * breathDepth + levelSmooth * levelGain + speakPulse;
        float radius = baseRadius * scale;

        // 1) Ambient glow, swelling gently with energy.
        int glowAlpha = 150 + (int) (70f * Math.min(1f, rippleEnergy + 0.25f + 0.15f * breath));
        glowPaint.setAlpha(Math.max(0, Math.min(255, glowAlpha)));
        canvas.drawCircle(cx, cy, baseRadius * 1.9f * (0.96f + 0.10f * scale - 0.06f), glowPaint);

        // 2) Ripples: three rings expanding out, alpha fading; reach and
        //    brightness follow level so voice visibly pushes rings outward.
        float rippleSpeed = mode == MODE_THINKING ? 0.55f : 0.85f;
        float rippleReach = 0.45f + 0.85f * rippleEnergy;
        int rippleBaseAlpha = mode == MODE_IDLE ? 42 : 110;
        for (int i = 0; i < 3; i++) {
            float t = frac(phase * rippleSpeed + i / 3f);
            float rr = radius * (1.08f + t * rippleReach);
            int alpha = (int) (rippleBaseAlpha * (1f - t) * (0.45f + 0.55f * Math.max(rippleEnergy, mode == MODE_THINKING ? 0.5f : 0.15f)));
            if (alpha <= 2) continue;
            ripplePaint.setColor(i == 1 ? CYAN : (i == 0 ? VIOLET_LIGHT : CRIMSON));
            ripplePaint.setAlpha(Math.min(255, alpha));
            canvas.drawCircle(cx, cy, rr, ripplePaint);
        }

        // 3) Liquid blob body, scaled around centre so gradients ride along.
        canvas.save();
        canvas.scale(scale, scale, cx, cy);
        buildBlob(radius / scale); // base-radius space; scale applied by canvas
        canvas.drawPath(blobPath, orbPaint);
        rimPaint.setAlpha(mode == MODE_THINKING ? 210 : 170);
        canvas.drawPath(blobPath, rimPaint);

        // 4) Inner swirl arcs rotating against each other (liquid layers).
        float swirlR = baseRadius * 0.72f;
        arcRect.set(cx - swirlR, cy - swirlR, cx + swirlR, cy + swirlR);
        swirlPaint.setColor(CYAN);
        swirlPaint.setAlpha(90);
        canvas.drawArc(arcRect, phase * 55f, 105f, false, swirlPaint);
        float swirlR2 = baseRadius * 0.52f;
        arcRect.set(cx - swirlR2, cy - swirlR2, cx + swirlR2, cy + swirlR2);
        swirlPaint.setColor(PEARL);
        swirlPaint.setAlpha(80);
        canvas.drawArc(arcRect, -phase * 75f + 140f, 85f, false, swirlPaint);

        // 5) Specular pearl highlight, upper-left.
        highlightPaint.setAlpha(120 + (int) (50f * levelSmooth));
        canvas.save();
        canvas.rotate(-32f, cx - baseRadius * 0.36f, cy - baseRadius * 0.44f);
        arcRect.set(cx - baseRadius * 0.62f, cy - baseRadius * 0.56f,
                cx - baseRadius * 0.10f, cy - baseRadius * 0.32f);
        canvas.drawOval(arcRect, highlightPaint);
        canvas.restore();
        canvas.restore();

        // 6) Thinking: three dots orbiting the rim; listening/speaking get a
        //    single level dot riding the top of the orb instead.
        if (mode == MODE_THINKING) {
            float orbitR = radius * 1.22f;
            float dotR = Math.max(2f, baseRadius * 0.055f);
            for (int i = 0; i < 3; i++) {
                double a = phase * 2.6f + i * (Math.PI * 2.0 / 3.0);
                dotPaint.setColor(i == 0 ? CYAN : (i == 1 ? VIOLET_LIGHT : CRIMSON));
                dotPaint.setAlpha(200);
                canvas.drawCircle(cx + (float) Math.cos(a) * orbitR,
                        cy + (float) Math.sin(a) * orbitR, dotR, dotPaint);
            }
        }
    }

    /** Closed wobbly circle: radius modulated by two travelling sine waves,
     *  amplitude grows with level (listening/speaking) or thinking churn. */
    private void buildBlob(float r) {
        float wobble = mode == MODE_THINKING ? 0.045f
                : 0.022f + 0.075f * levelSmooth;
        float w1 = phase * (mode == MODE_THINKING ? 3.2f : 1.9f);
        float w2 = -phase * 2.7f;
        for (int i = 0; i < BLOB_POINTS; i++) {
            double a = i * (Math.PI * 2.0 / BLOB_POINTS);
            float rr = r * (1f
                    + wobble * (float) Math.sin(3.0 * a + w1)
                    + wobble * 0.6f * (float) Math.sin(5.0 * a + w2));
            blobX[i] = cx + (float) Math.cos(a) * rr;
            blobY[i] = cy + (float) Math.sin(a) * rr;
        }
        blobPath.reset();
        // Quadratic smoothing through midpoints keeps the liquid edge soft.
        float midX = (blobX[BLOB_POINTS - 1] + blobX[0]) / 2f;
        float midY = (blobY[BLOB_POINTS - 1] + blobY[0]) / 2f;
        blobPath.moveTo(midX, midY);
        for (int i = 0; i < BLOB_POINTS; i++) {
            int next = (i + 1) % BLOB_POINTS;
            blobPath.quadTo(blobX[i], blobY[i],
                    (blobX[i] + blobX[next]) / 2f, (blobY[i] + blobY[next]) / 2f);
        }
        blobPath.close();
    }

    private static float frac(float v) {
        return v - (float) Math.floor(v);
    }
}
