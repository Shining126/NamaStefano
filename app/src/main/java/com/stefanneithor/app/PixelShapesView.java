package com.stefanneithor.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link View} personalizzata che disegna forme geometriche organiche animate in stile Material You / Google Pixel,
 * trasformandole continuamente (morphing fluido) tra 6 sagome polari: cerchio, fiore 8 lobi,
 * quadrifoglio, squircle, diamante e sole a 12 punte.
 * <p>
 * Supporta due modalità:
 * <ul>
 *   <li>{@link #MODE_WELCOME_HERO}: 6 forme flottanti di sfondo nella schermata di benvenuto;</li>
 *   <li>{@link #MODE_STEP_BADGE}: singola forma rotante usata come badge dietro l'icona di ogni step del wizard.</li>
 * </ul>
 */
public class PixelShapesView extends View {

    public static final int MODE_WELCOME_HERO = 0;
    public static final int MODE_STEP_BADGE = 1;

    // Indici delle 6 forme base usate nel ciclo di morphing polare
    private static final int SHAPE_CIRCLE = 0;
    private static final int SHAPE_SCALLOP_8 = 1;
    private static final int SHAPE_CLOVER_4 = 2;
    private static final int SHAPE_SQUIRCLE = 3;
    private static final int SHAPE_DIAMOND = 4;
    private static final int SHAPE_SUNBURST_12 = 5;
    public static final int SHAPE_COUNT = 6;
    /** Numero di vertici campionati lungo i 360° per approssimare il contorno curvo. */
    private static final int SEGMENTS = 72;

    /** Parametri di posizione, dimensione, deriva, rotazione e ciclo di morphing di una singola forma. */
    private static class MorphShape {
        final float normX;
        final float normY;
        final float radiusDp;
        final int color;
        final int alpha;
        final float rotSpeedDegPerSec;
        final float driftDpX;
        final float driftDpY;
        final float phase;
        final float morphPeriodSec;
        final float appearDelaySec;
        final int startShapeIndex;

        MorphShape(float normX, float normY, float radiusDp, int color, int alpha,
                   float rotSpeedDegPerSec, float driftDpX, float driftDpY,
                   float phase, float morphPeriodSec, float appearDelaySec, int startShapeIndex) {
            this.normX = normX;
            this.normY = normY;
            this.radiusDp = radiusDp;
            this.color = color;
            this.alpha = alpha;
            this.rotSpeedDegPerSec = rotSpeedDegPerSec;
            this.driftDpX = driftDpX;
            this.driftDpY = driftDpY;
            this.phase = phase;
            this.morphPeriodSec = morphPeriodSec;
            this.appearDelaySec = appearDelaySec;
            this.startShapeIndex = startShapeIndex;
        }
    }

    private final int mode;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final List<MorphShape> shapes = new ArrayList<>();

    private ValueAnimator ticker;
    private long startTimeMs = 0L;
    private float elapsedSec = 0f;
    private boolean entranceStarted = false;

    /** Crea la vista hero a tutto schermo con le 6 forme decorative blu/azzurre. */
    public static PixelShapesView createWelcomeHero(Context context) {
        return new PixelShapesView(context, MODE_WELCOME_HERO, Color.TRANSPARENT, SHAPE_SCALLOP_8);
    }

    /** Crea un singolo badge animato del colore specificato per l'intestazione degli step dell'onboarding. */
    public static PixelShapesView createStepBadge(Context context, int fillColor) {
        return new PixelShapesView(context, MODE_STEP_BADGE, fillColor, SHAPE_SCALLOP_8);
    }

    /** Crea un singolo badge animato partendo dalla forma geometrica indicata (0..{@link #SHAPE_COUNT}-1). */
    public static PixelShapesView createStepBadge(Context context, int fillColor, int startShapeIndex) {
        int safeIdx = ((startShapeIndex % SHAPE_COUNT) + SHAPE_COUNT) % SHAPE_COUNT;
        return new PixelShapesView(context, MODE_STEP_BADGE, fillColor, safeIdx);
    }

    private PixelShapesView(Context context, int mode, int badgeColor, int startShapeIndex) {
        super(context);
        this.mode = mode;
        this.density = context.getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.FILL);
        setClickable(false);
        setFocusable(false);

        if (mode == MODE_WELCOME_HERO) {
            setupWelcomeShapes();
        } else {
            shapes.add(new MorphShape(
                    0.50f, 0.50f, 24f, badgeColor, 255,
                    16f, 0f, 0f, 0f, 3.6f, 0f, startShapeIndex
            ));
            entranceStarted = true;
        }
    }

    private void setupWelcomeShapes() {
        // Palette Material You espressiva armonizzata sul blu zaffiro
        shapes.add(new MorphShape(
                0.15f, 0.16f, 76f, Color.parseColor("#60A5FA"), 95,
                14f, 10f, 12f, 0.0f, 3.8f, 0.00f, SHAPE_SCALLOP_8
        ));
        shapes.add(new MorphShape(
                0.86f, 0.21f, 62f, Color.parseColor("#38BDF8"), 115,
                -18f, 12f, 8f, 1.3f, 3.2f, 0.12f, SHAPE_CLOVER_4
        ));
        shapes.add(new MorphShape(
                0.78f, 0.67f, 88f, Color.parseColor("#93C5FD"), 85,
                11f, 9f, 14f, 2.4f, 4.2f, 0.24f, SHAPE_SQUIRCLE
        ));
        shapes.add(new MorphShape(
                0.18f, 0.72f, 56f, Color.parseColor("#7DD3FC"), 110,
                -15f, 11f, 10f, 3.7f, 3.4f, 0.36f, SHAPE_DIAMOND
        ));
        shapes.add(new MorphShape(
                0.52f, 0.30f, 44f, Color.parseColor("#DBEAFE"), 75,
                22f, 14f, 9f, 4.9f, 2.9f, 0.48f, SHAPE_SUNBURST_12
        ));
        shapes.add(new MorphShape(
                0.88f, 0.86f, 46f, Color.parseColor("#3B82F6"), 130,
                -20f, 8f, 8f, 5.6f, 3.5f, 0.60f, SHAPE_CIRCLE
        ));
    }

    /** Riavvia da t=0 l'animazione elastica di comparsa sfalsata delle forme di benvenuto. */
    public void restartEntrance() {
        startTimeMs = System.currentTimeMillis();
        elapsedSec = 0f;
        entranceStarted = true;
        startTickerIfNeeded();
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (entranceStarted || mode == MODE_STEP_BADGE) {
            if (startTimeMs == 0L) {
                startTimeMs = System.currentTimeMillis();
            }
            startTickerIfNeeded();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopTicker();
        super.onDetachedFromWindow();
    }

    /** Avvia un {@link ValueAnimator} infinito come ticker a 60fps per aggiornare {@code elapsedSec} e ridisegnare. */
    private void startTickerIfNeeded() {
        if (ticker != null && ticker.isRunning()) return;
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(1000);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(anim -> {
            if (startTimeMs == 0L) startTimeMs = System.currentTimeMillis();
            elapsedSec = (System.currentTimeMillis() - startTimeMs) / 1000f;
            invalidate();
        });
        ticker.start();
    }

    private void stopTicker() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    /** Disegna tutte le forme calcolando deriva sinusoidale, respiro, rotazione e morphing tra forma A e forma B. */
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        for (int i = 0; i < shapes.size(); i++) {
            MorphShape s = shapes.get(i);
            float scaleIn = computePopScale(elapsedSec - s.appearDelaySec);
            if (scaleIn <= 0.005f) continue;

            // Movimento galleggiante lento (lissajous) attorno alla posizione normalizzata
            float cx = w * s.normX + (float) Math.sin(elapsedSec * 0.75 + s.phase) * s.driftDpX * density;
            float cy = h * s.normY + (float) Math.cos(elapsedSec * 0.62 + s.phase) * s.driftDpY * density;

            float baseRadius;
            if (mode == MODE_STEP_BADGE) {
                baseRadius = Math.min(w, h) * 0.46f;
            } else {
                float breathe = 1f + 0.06f * (float) Math.sin(elapsedSec * 1.15 + s.phase);
                baseRadius = s.radiusDp * density * scaleIn * breathe;
            }

            // Smoothstep cubico 3t^2 - 2t^3 per rendere morbido il passaggio tra due sagome consecutive
            float cycle = elapsedSec / s.morphPeriodSec;
            int step = (int) Math.floor(cycle);
            float localT = cycle - step;
            float smoothT = localT * localT * (3f - 2f * localT);

            int shapeA = (s.startShapeIndex + step) % SHAPE_COUNT;
            int shapeB = (shapeA + 1) % SHAPE_COUNT;

            buildMorphedPath(path, baseRadius, shapeA, shapeB, smoothT);

            paint.setColor(s.color);
            paint.setAlpha(Math.min(255, Math.round(s.alpha * Math.min(1f, scaleIn))));

            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(elapsedSec * s.rotSpeedDegPerSec + s.phase * 25f);
            canvas.drawPath(path, paint);
            canvas.restore();
        }
    }

    private float computePopScale(float dt) {
        if (mode == MODE_STEP_BADGE) return 1f;
        if (dt <= 0f) return 0f;
        float t = Math.min(1f, dt / 0.65f);
        // Curva con leggero rimbalzo elastico (overshoot stile Pixel)
        float inv = 1f - t;
        float overshoot = 1f - inv * inv * inv * (float) Math.cos(t * Math.PI * 1.5);
        return Math.max(0f, overshoot);
    }

    /** Costruisce il {@link Path} interpolando linearmente il raggio polare tra {@code shapeA} e {@code shapeB}. */
    private void buildMorphedPath(Path out, float radius, int shapeA, int shapeB, float t) {
        out.reset();
        for (int i = 0; i <= SEGMENTS; i++) {
            double theta = (2.0 * Math.PI * i) / SEGMENTS;
            double rA = sampleShapeRadius(shapeA, theta);
            double rB = sampleShapeRadius(shapeB, theta);
            double r = radius * ((1.0 - t) * rA + t * rB);
            float x = (float) (r * Math.cos(theta));
            float y = (float) (r * Math.sin(theta));
            if (i == 0) out.moveTo(x, y);
            else out.lineTo(x, y);
        }
        out.close();
    }

    /**
     * Equazione polare {@code r(theta)} normalizzata per ciascuna delle 6 forme geometriche
     * (superellissi per squircle/diamante, armoniche coseno per lobi e raggi).
     */
    private double sampleShapeRadius(int shapeType, double theta) {
        switch (shapeType) {
            case SHAPE_SCALLOP_8:
                return 0.87 + 0.13 * Math.cos(8.0 * theta);
            case SHAPE_CLOVER_4:
                return 0.82 + 0.18 * Math.cos(4.0 * theta);
            case SHAPE_SQUIRCLE: {
                double c = Math.abs(Math.cos(theta));
                double s = Math.abs(Math.sin(theta));
                double denom = Math.pow(Math.pow(c, 4.0) + Math.pow(s, 4.0), 0.25);
                return 0.90 / Math.max(0.001, denom);
            }
            case SHAPE_DIAMOND: {
                double c = Math.abs(Math.cos(theta));
                double s = Math.abs(Math.sin(theta));
                double denom = Math.pow(Math.pow(c, 1.45) + Math.pow(s, 1.45), 1.0 / 1.45);
                return 0.92 / Math.max(0.001, denom);
            }
            case SHAPE_SUNBURST_12:
                return 0.90 + 0.10 * Math.cos(12.0 * theta);
            case SHAPE_CIRCLE:
            default:
                return 0.95;
        }
    }
}