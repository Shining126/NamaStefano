package com.namastefano.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Vista animata 3D realistica su {@link Canvas} (proiezione prospettica pura, zero librerie esterne):
 * <ol>
 *   <li><b>Apparizione</b>: il logo diamante a 4 quadranti arrotondati (3 grigi + 1 blu a destra)
 *       emerge su sfondo ossidiana;</li>
 *   <li><b>Rotazione 3D verso destra</b>: il logo ruota di lato ({@code rotY: 0° -> +58° -> +84°}) senza mai
 *       tornare dritto: il quadrante blu destro si estrude verso destra come un palazzo di vetro blu a più piani;</li>
 *   <li><b>Ingresso laterale nel palazzo</b>: la camera si avvicina ed entra direttamente <b>di lato</b>
 *       attraverso la vetrata azzurra tra i piani luminosi tutti blu;</li>
 *   <li><b>Traslucenza cristallina</b>: un velo blu traslucido avvolge lo schermo lasciando affiorare
 *       la schermata Benvenuto che avvia il Wizard.</li>
 * </ol>
 */
public class DiamondTowerIntroView extends View {

    /** Callback per sincronizzare l'affiorare traslucido del Benvenuto e il termine della sequenza. */
    public interface Listener {
        void onTranslucencyStart();
        void onFinished();
    }

    // Geometria del logo 2023 in coordinate locali [-1..+1] (ruotate +45°)
    private static final float HALF_EXTENT = 1.0f;
    private static final float HALF_GAP = 0.074f;
    private static final float CORNER_RADIUS = 0.275f;
    private static final int ARC_SEGMENTS = 7;

    // Parametri architettonici del palazzo compatto (5 piani: corto, ben proporzionato e visibile interamente)
    private static final int FLOOR_COUNT = 5;
    private static final float FLOOR_SPACING = 0.44f;

    // Colori coordinati con la schermata Benvenuto
    private static final int BG_OBSIDIAN = Color.parseColor("#04070F");
    private static final int BLUE_TOP = Color.parseColor("#1E40AF");
    private static final int BLUE_MID = Color.parseColor("#2563EB");
    private static final int BLUE_BOTTOM = Color.parseColor("#1D4ED8");

    // Poligoni 2D dei 4 quadranti (0=Alto, 1=Sinistra, 2=Basso, 3=Destro Blu)
    private final float[][] quadX = new float[4][];
    private final float[][] quadY = new float[4][];
    private final float rightCenterX;

    // Buffer pre-allocati (zero GC per frame)
    private final float[] projFrontX;
    private final float[] projFrontY;
    private final float[] projBackX;
    private final float[] projBackY;
    private final float[] tmpRot = new float[3];
    private final float[] tmpProj = new float[3];
    private final Path path = new Path();
    private final Path innerPath = new Path();

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint veilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private ValueAnimator animator;
    private float progress = 0f;
    private boolean translucencyNotified = false;
    private boolean canceled = false;
    private Listener listener;

    private int cachedW = -1;
    private int cachedH = -1;
    private Shader welcomeGradientShader;

    public DiamondTowerIntroView(Context context) {
        super(context);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.FILL);
        veilPaint.setStyle(Paint.Style.FILL);

        // 0 = Alto (grigio), 1 = Sinistra (grigio), 2 = Basso (grigio), 3 = Destro (blu zaffiro)
        buildQuadrant(0, -HALF_EXTENT, -HALF_GAP, -HALF_EXTENT, -HALF_GAP, 0);
        buildQuadrant(1, -HALF_EXTENT, -HALF_GAP, HALF_GAP, HALF_EXTENT, 3);
        buildQuadrant(2, HALF_GAP, HALF_EXTENT, HALF_GAP, HALF_EXTENT, 2);
        buildQuadrant(3, HALF_GAP, HALF_EXTENT, -HALF_EXTENT, -HALF_GAP, 1);

        int n = quadX[0].length;
        projFrontX = new float[n];
        projFrontY = new float[n];
        projBackX = new float[n];
        projBackY = new float[n];

        float mid = (HALF_GAP + HALF_EXTENT) * 0.5f;
        rightCenterX = (mid - (-mid)) * 0.70710678f;
    }

    private void buildQuadrant(int idx, float uMin, float uMax, float vMin, float vMax, int roundCorner) {
        int count = 3 + (ARC_SEGMENTS + 1);
        float[] xs = new float[count];
        float[] ys = new float[count];
        int p = 0;

        for (int c = 0; c < 4; c++) {
            if (c == roundCorner) {
                float cx;
                float cy;
                float startDeg;
                if (c == 0) {
                    cx = uMin + CORNER_RADIUS;
                    cy = vMin + CORNER_RADIUS;
                    startDeg = 180f;
                } else if (c == 1) {
                    cx = uMax - CORNER_RADIUS;
                    cy = vMin + CORNER_RADIUS;
                    startDeg = 270f;
                } else if (c == 2) {
                    cx = uMax - CORNER_RADIUS;
                    cy = vMax - CORNER_RADIUS;
                    startDeg = 0f;
                } else {
                    cx = uMin + CORNER_RADIUS;
                    cy = vMax - CORNER_RADIUS;
                    startDeg = 90f;
                }
                for (int s = 0; s <= ARC_SEGMENTS; s++) {
                    double rad = Math.toRadians(startDeg + (90f * s / ARC_SEGMENTS));
                    float u = cx + (float) Math.cos(rad) * CORNER_RADIUS;
                    float v = cy + (float) Math.sin(rad) * CORNER_RADIUS;
                    xs[p] = (u - v) * 0.70710678f;
                    ys[p] = (u + v) * 0.70710678f;
                    p++;
                }
            } else {
                float u = (c == 0 || c == 3) ? uMin : uMax;
                float v = (c == 0 || c == 1) ? vMin : vMax;
                xs[p] = (u - v) * 0.70710678f;
                ys[p] = (u + v) * 0.70710678f;
                p++;
            }
        }
        quadX[idx] = xs;
        quadY[idx] = ys;
    }

    /** Avvia la sequenza animata 3D con ingresso profondo nel 1º piano del palazzo blu (~3,55 secondi). */
    public void start(Listener listener) {
        cancel();
        this.listener = listener;
        this.progress = 0f;
        this.translucencyNotified = false;
        this.canceled = false;

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(3550L);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(anim -> {
            progress = (float) anim.getAnimatedValue();
            if (!translucencyNotified && progress >= 0.88f) {
                translucencyNotified = true;
                if (this.listener != null) {
                    this.listener.onTranslucencyStart();
                }
            }
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) {
                canceled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!canceled && DiamondTowerIntroView.this.listener != null) {
                    DiamondTowerIntroView.this.listener.onFinished();
                }
            }
        });
        animator.start();
    }

    /** Interrompe in sicurezza l'animazione corrente. */
    public void cancel() {
        canceled = true;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (w != cachedW || h != cachedH) {
            cachedW = w;
            cachedH = h;
            welcomeGradientShader = new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{BLUE_TOP, BLUE_MID, BLUE_BOTTOM},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP);
        }

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float focal = Math.min(w, h) * 0.96f;
        float t = progress;

        // 1) Sfondo ossidiana profondo + alone zaffiro atmosferico
        canvas.drawColor(BG_OBSIDIAN);

        float appearT = clamp01(t / 0.20f);
        float appearScale = 0.74f + 0.26f * easeOutBack(appearT);
        float appearAlpha = smoothstep(0f, 0.15f, t);

        // Fase 2: rotazione continua di lato (+Y positivo: il palazzo si estende a DESTRA, mai sui grigi)
        float sideTurnT = easeInOutCubic(clamp01((t - 0.16f) / 0.34f));
        float extrudeT = easeInOutCubic(clamp01((t - 0.20f) / 0.30f));

        // Fase 3: prosegue di lato (+54° -> +76°) ed ENTRA IN PROFONDITÀ nel 1º PIANO del palazzo blu!
        float enterT = clamp01((t - 0.46f) / 0.48f);
        float enterEase = easeInCubic(enterT);
        float enterSmooth = easeInOutCubic(enterT);

        float rotYDeg = lerp(0f, 54f, sideTurnT) + lerp(0f, 22f, enterSmooth);
        float rotXDeg = lerp(0f, 10f, sideTurnT) - lerp(0f, 7f, enterSmooth);
        float rotZDeg = lerp(0f, -4f, sideTurnT) + lerp(0f, 4f, enterSmooth);

        // Bersaglio di ingresso: centro del PRIMO PIANO del palazzo blu (tra z=0 e z=FLOOR_SPACING)
        float firstFloorZ = (FLOOR_SPACING * 0.52f) * extrudeT;
        rotatePoint(rightCenterX * appearScale, 0f, firstFloorZ, rotXDeg, rotYDeg, rotZDeg, tmpRot);
        float targetFirstX = tmpRot[0];
        float targetFirstY = tmpRot[1];
        float targetFirstZ = tmpRot[2];

        // La camera supera la vetrata esterna ed entra fisicamente DENTRO il 1º piano (+0.85 oltre il centro!)
        float trackSide = easeInOutCubic(clamp01((t - 0.28f) / 0.38f));
        float camX = lerp(0f, targetFirstX, trackSide);
        float camY = lerp(0f, targetFirstY, trackSide);
        float camStartZ = -5.8f;
        float camEndZ = targetFirstZ + 0.85f;
        float camZ = lerp(camStartZ, camStartZ + 0.70f, sideTurnT)
                + lerp(0f, (camEndZ - (camStartZ + 0.70f)), enterEase);

        // Alone luminoso blu che si intensifica mentre superiamo la vetrata entrando nel 1º piano
        float insideBoost = smoothstep(0.66f, 0.88f, t);
        float glowAlpha = clamp01(0.16f * appearAlpha + 0.54f * extrudeT + 0.42f * insideBoost);
        float glowRadius = Math.min(w, h) * (0.44f + 0.65f * enterEase);
        glowPaint.setShader(new RadialGradient(
                cx + w * 0.08f * (1f - enterSmooth), cy, Math.max(1f, glowRadius),
                new int[]{
                        argb(Math.round(205 * glowAlpha), 59, 130, 246),
                        argb(Math.round(98 * glowAlpha), 29, 78, 216),
                        Color.TRANSPARENT
                },
                new float[]{0f, 0.50f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, w, h, glowPaint);
        glowPaint.setShader(null);

        // 2) Disegna i 3 palazzi grigi con i loro piani appena accennati (poco visibili, dietro al palazzo blu)
        float grayAlpha = appearAlpha * (1f - smoothstep(0.58f, 0.76f, t));
        if (grayAlpha > 0.01f) {
            drawSubtleGrayBuilding(canvas, 1, extrudeT, appearScale, grayAlpha,
                    rotXDeg, rotYDeg, rotZDeg, camX, camY, camZ, cx, cy, focal);
            drawSubtleGrayBuilding(canvas, 0, extrudeT, appearScale, grayAlpha,
                    rotXDeg, rotYDeg, rotZDeg, camX, camY, camZ, cx, cy, focal);
            drawSubtleGrayBuilding(canvas, 2, extrudeT, appearScale, grayAlpha,
                    rotXDeg, rotYDeg, rotZDeg, camX, camY, camZ, cx, cy, focal);
        }

        // 3) Disegna il PALAZZO DI VETRO BLU con tutti i suoi piani blu luminosi (visto ed entrato DI LATO!)
        drawBlueGlassBuilding(canvas, extrudeT, enterSmooth, appearScale, appearAlpha,
                rotXDeg, rotYDeg, rotZDeg, camX, camY, camZ, cx, cy, focal);

        // 4) Traslucenza blu cristallina finale: parte SOLO dopo che siamo entrati bene dentro il 1º piano
        float veilT = smoothstep(0.82f, 0.99f, t);
        if (veilT > 0.005f) {
            // Bagliore traslucido di vetro retroilluminato (effetto ingresso in atrio luminoso blu)
            float glassBloom = (float) Math.sin(veilT * Math.PI) * 0.65f;
            if (glassBloom > 0.01f) {
                glowPaint.setShader(new RadialGradient(
                        cx, cy, Math.max(w, h) * 0.78f,
                        new int[]{
                                argb(Math.round(235 * glassBloom), 219, 234, 254),
                                argb(Math.round(165 * glassBloom), 96, 165, 250),
                                Color.TRANSPARENT
                        },
                        new float[]{0f, 0.46f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawRect(0f, 0f, w, h, glowPaint);
                glowPaint.setShader(null);
            }

            // Velo blu traslucido che chiude sul gradiente esatto della schermata Benvenuto
            veilPaint.setShader(welcomeGradientShader);
            veilPaint.setAlpha(Math.round(255f * easeInOutCubic(veilT)));
            canvas.drawRect(0f, 0f, w, h, veilPaint);
            veilPaint.setShader(null);
            veilPaint.setAlpha(255);
        }
    }

    /**
     * Disegna uno dei 3 palazzi grigi con la stessa struttura a 5 piani ma molto discreta
     * e semi-trasparente (poco visibile, così il palazzo blu resta protagonista assoluto).
     */
    private void drawSubtleGrayBuilding(Canvas canvas, int qIdx, float extrudeT, float scale, float alpha,
                                        float rx, float ry, float rz,
                                        float camX, float camY, float camZ,
                                        float cx, float cy, float focal) {
        float[] qx = quadX[qIdx];
        float[] qy = quadY[qIdx];
        int n = qx.length;
        float dp = getResources().getDisplayMetrics().density;

        if (extrudeT > 0.02f) {
            boolean hasPrev = false;
            for (int f = FLOOR_COUNT; f >= 0; f--) {
                float zFloor = f * FLOOR_SPACING * extrudeT;
                if (!projectPolygon(qx, qy, zFloor, scale, rx, ry, rz,
                        camX, camY, camZ, cx, cy, focal, projFrontX, projFrontY)) {
                    hasPrev = false;
                    continue;
                }

                float depthFade = 1f - 0.55f * ((float) f / FLOOR_COUNT);
                float subtleVis = alpha * extrudeT * depthFade;

                // Vetrate laterali grigie molto tenui (effetto vetro fumé appena percettibile)
                if (hasPrev) {
                    int wallAlpha = Math.round(16 * subtleVis);
                    fillPaint.setColor(argb(wallAlpha, 148, 163, 184));
                    strokePaint.setStrokeWidth(Math.max(0.8f, 0.9f * dp));
                    strokePaint.setColor(argb(Math.round(30 * subtleVis), 203, 213, 225));
                    for (int i = 0; i < n; i++) {
                        int j = (i + 1) % n;
                        path.reset();
                        path.moveTo(projFrontX[i], projFrontY[i]);
                        path.lineTo(projFrontX[j], projFrontY[j]);
                        path.lineTo(projBackX[j], projBackY[j]);
                        path.lineTo(projBackX[i], projBackY[i]);
                        path.close();
                        canvas.drawPath(path, fillPaint);

                        if (i == 0 || i == ARC_SEGMENTS / 2 || i == ARC_SEGMENTS + 1 || i == ARC_SEGMENTS + 2) {
                            canvas.drawLine(projFrontX[i], projFrontY[i], projBackX[i], projBackY[i], strokePaint);
                        }
                    }
                }

                if (f > 0) {
                    // Piani interni grigi appena accennati
                    buildPath(path, projFrontX, projFrontY, n);
                    fillPaint.setColor(argb(Math.round(22 * subtleVis), 148, 163, 184));
                    canvas.drawPath(path, fillPaint);

                    strokePaint.setStrokeWidth(Math.max(0.8f, 1.0f * dp));
                    strokePaint.setColor(argb(Math.round(44 * subtleVis), 203, 213, 225));
                    canvas.drawPath(path, strokePaint);
                } else {
                    // Facciata frontale grigia pulita identica al logo
                    buildPath(path, projFrontX, projFrontY, n);
                    fillPaint.setColor(argb(Math.round(255 * alpha), 176, 181, 188));
                    canvas.drawPath(path, fillPaint);

                    strokePaint.setStrokeWidth(Math.max(1.0f, 1.1f * dp));
                    strokePaint.setColor(argb(Math.round(75 * alpha), 241, 245, 249));
                    canvas.drawPath(path, strokePaint);
                }

                System.arraycopy(projFrontX, 0, projBackX, 0, n);
                System.arraycopy(projFrontY, 0, projBackY, 0, n);
                hasPrev = true;
            }
        } else if (projectPolygon(qx, qy, 0f, scale, rx, ry, rz,
                camX, camY, camZ, cx, cy, focal, projFrontX, projFrontY)) {
            buildPath(path, projFrontX, projFrontY, n);
            fillPaint.setColor(argb(Math.round(255 * alpha), 176, 181, 188));
            canvas.drawPath(path, fillPaint);
        }
    }

    /**
     * Disegna il palazzo di vetro blu del quadrante destro visto ed entrato DI LATO:
     * 10 piani blu luminosi ordinati dal più lontano al più vicino, con vetrate laterali
     * semi-trasparenti, solette blu retroilluminate e riflessi cristallini realistici.
     */
    private void drawBlueGlassBuilding(Canvas canvas, float extrudeT, float enterSmooth,
                                       float scale, float alpha,
                                       float rx, float ry, float rz,
                                       float camX, float camY, float camZ,
                                       float cx, float cy, float focal) {
        float[] qx = quadX[3];
        float[] qy = quadY[3];
        int n = qx.length;
        float dp = getResources().getDisplayMetrics().density;

        // 1) Disegna i piani dal più profondo (FLOOR_COUNT) fino a z = 0 (Painter's Algorithm):
        //    con rotY > 0 ogni piano si apre lateralmente a destra con vetrate blu e luci interne!
        if (extrudeT > 0.02f) {
            boolean hasPrev = false;

            for (int f = FLOOR_COUNT; f >= 0; f--) {
                float zFloor = f * FLOOR_SPACING * extrudeT;
                if (!projectPolygon(qx, qy, zFloor, scale, rx, ry, rz,
                        camX, camY, camZ, cx, cy, focal, projFrontX, projFrontY)) {
                    hasPrev = false;
                    continue;
                }

                // Calcola la distanza reale di questo piano dalla camera
                rotatePoint(rightCenterX * scale, 0f, zFloor, rx, ry, rz, tmpRot);
                float dist = Math.max(0.2f, tmpRot[2] - camZ);
                float depthFog = clamp01(1.18f - (dist / 12.0f));
                float vis = alpha * depthFog;

                // Pareti vetrate blu laterali (la facciata del palazzo che vediamo e attraversiamo di lato!)
                if (hasPrev) {
                    drawSideGlassPanels(canvas, n, vis * extrudeT, enterSmooth, dp, f);
                }

                if (f > 0) {
                    // Soletta del singolo piano blu (vetro blu luminoso con leggera traslucenza)
                    buildPath(path, projFrontX, projFrontY, n);
                    int slabAlpha = Math.round((86 + 38 * (1f - (float) f / FLOOR_COUNT)) * vis * extrudeT);
                    fillPaint.setColor(argb(slabAlpha, 37, 99, 235));
                    canvas.drawPath(path, fillPaint);

                    // Fascia luminosa interna del piano (luce azzurra diffusa all'interno del piano)
                    buildScaledInnerPath(innerPath, projFrontX, projFrontY, n, 0.78f);
                    fillPaint.setColor(argb(Math.round(72 * vis * extrudeT), 96, 165, 250));
                    canvas.drawPath(innerPath, fillPaint);

                    // Bordo cristallino nitido del piano (definisce chiaramente ogni piano del palazzo)
                    strokePaint.setStrokeWidth(Math.max(1.2f, 1.6f * dp));
                    strokePaint.setColor(argb(Math.round(185 * vis * extrudeT), 147, 197, 253));
                    canvas.drawPath(path, strokePaint);
                } else {
                    // Facciata frontale del quadrante destro (z = 0): parte piena come il logo e poi
                    // sfuma leggermente in vetro blu lucido per coerenza col resto del palazzo
                    buildPath(path, projFrontX, projFrontY, n);
                    float frontOpacity = lerp(1.0f, 0.88f, extrudeT) * alpha;
                    fillPaint.setColor(argb(Math.round(255 * frontOpacity), 37, 99, 235));
                    canvas.drawPath(path, fillPaint);

                    if (extrudeT > 0.05f) {
                        strokePaint.setStrokeWidth(Math.max(1.3f, 1.6f * dp));
                        strokePaint.setColor(argb(Math.round(180 * extrudeT * alpha), 191, 219, 254));
                        canvas.drawPath(path, strokePaint);
                    }
                }

                System.arraycopy(projFrontX, 0, projBackX, 0, n);
                System.arraycopy(projFrontY, 0, projBackY, 0, n);
                hasPrev = true;
            }
        } else {
            // Logo ancora piatto (Fase 1): disegna il quadrante destro blu pieno e nitido
            if (projectPolygon(qx, qy, 0f, scale, rx, ry, rz,
                    camX, camY, camZ, cx, cy, focal, projFrontX, projFrontY)) {
                buildPath(path, projFrontX, projFrontY, n);
                fillPaint.setColor(argb(Math.round(255 * alpha), 37, 99, 235));
                canvas.drawPath(path, fillPaint);
            }
        }
    }

    /**
     * Disegna le vetrate blu della facciata laterale tra due piani consecutivi,
     * con pannelli traslucidi, fasce di luce dei piani e riflessi vetrosi verticali.
     */
    private void drawSideGlassPanels(Canvas canvas, int n, float vis, float enterSmooth, float dp, int floorIdx) {
        // Scegliamo alternanza morbida di luminosità per dare realismo architettonico ai piani
        boolean brightFloor = (floorIdx % 2 == 0);
        int glassAlpha = Math.round((brightFloor ? 78 : 54) * vis * lerp(1f, 0.72f, enterSmooth));
        int r = brightFloor ? 59 : 29;
        int g = brightFloor ? 130 : 78;
        int b = brightFloor ? 246 : 216;

        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            path.reset();
            path.moveTo(projFrontX[i], projFrontY[i]);
            path.lineTo(projFrontX[j], projFrontY[j]);
            path.lineTo(projBackX[j], projBackY[j]);
            path.lineTo(projBackX[i], projBackY[i]);
            path.close();

            fillPaint.setColor(argb(glassAlpha, r, g, b));
            canvas.drawPath(path, fillPaint);

            // Riflesso vetrato luminoso sui bordi principali della facciata laterale
            boolean isCorner = (i == 0 || i == ARC_SEGMENTS / 2 || i == ARC_SEGMENTS + 1 || i == ARC_SEGMENTS + 2);
            if (isCorner) {
                strokePaint.setStrokeWidth(Math.max(1.1f, 1.35f * dp));
                strokePaint.setColor(argb(Math.round(135 * vis), 191, 219, 254));
                canvas.drawLine(projFrontX[i], projFrontY[i], projBackX[i], projBackY[i], strokePaint);
            }
        }
    }

    private boolean projectPolygon(float[] qx, float[] qy, float zLocal, float scale,
                                   float rxDeg, float ryDeg, float rzDeg,
                                   float camX, float camY, float camZ,
                                   float cx, float cy, float focal,
                                   float[] outX, float[] outY) {
        int n = qx.length;
        for (int i = 0; i < n; i++) {
            if (!projectPoint(qx[i] * scale, qy[i] * scale, zLocal,
                    rxDeg, ryDeg, rzDeg, camX, camY, camZ, cx, cy, focal)) {
                return false;
            }
            outX[i] = tmpProj[0];
            outY[i] = tmpProj[1];
        }
        return true;
    }

    private void rotatePoint(float x, float y, float z,
                             float rxDeg, float ryDeg, float rzDeg,
                             float[] out) {
        double rz = Math.toRadians(rzDeg);
        float cosZ = (float) Math.cos(rz);
        float sinZ = (float) Math.sin(rz);
        float x1 = x * cosZ - y * sinZ;
        float y1 = x * sinZ + y * cosZ;
        float z1 = z;

        double ry = Math.toRadians(ryDeg);
        float cosY = (float) Math.cos(ry);
        float sinY = (float) Math.sin(ry);
        float x2 = x1 * cosY + z1 * sinY;
        float y2 = y1;
        float z2 = -x1 * sinY + z1 * cosY;

        double rx = Math.toRadians(rxDeg);
        float cosX = (float) Math.cos(rx);
        float sinX = (float) Math.sin(rx);
        out[0] = x2;
        out[1] = y2 * cosX - z2 * sinX;
        out[2] = y2 * sinX + z2 * cosX;
    }

    private boolean projectPoint(float x, float y, float z,
                                 float rxDeg, float ryDeg, float rzDeg,
                                 float camX, float camY, float camZ,
                                 float cx, float cy, float focal) {
        rotatePoint(x, y, z, rxDeg, ryDeg, rzDeg, tmpRot);
        float dx = tmpRot[0] - camX;
        float dy = tmpRot[1] - camY;
        float dz = tmpRot[2] - camZ;
        if (dz <= 0.14f) return false;

        float invZ = focal / dz;
        tmpProj[0] = cx + dx * invZ;
        tmpProj[1] = cy + dy * invZ;
        tmpProj[2] = dz;
        return true;
    }

    private void buildPath(Path dst, float[] xs, float[] ys, int n) {
        dst.reset();
        dst.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) {
            dst.lineTo(xs[i], ys[i]);
        }
        dst.close();
    }

    private void buildScaledInnerPath(Path dst, float[] xs, float[] ys, int n, float factor) {
        float mx = 0f;
        float my = 0f;
        for (int i = 0; i < n; i++) {
            mx += xs[i];
            my += ys[i];
        }
        mx /= n;
        my /= n;

        dst.reset();
        dst.moveTo(mx + (xs[0] - mx) * factor, my + (ys[0] - my) * factor);
        for (int i = 1; i < n; i++) {
            dst.lineTo(mx + (xs[i] - mx) * factor, my + (ys[i] - my) * factor);
        }
        dst.close();
    }

    private static int argb(int a, int r, int g, int b) {
        return Color.argb(Math.max(0, Math.min(255, a)), r, g, b);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp01((x - edge0) / (edge1 - edge0));
        return t * t * (3f - 2f * t);
    }

    private static float easeInOutCubic(float t) {
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
    }

    private static float easeInCubic(float t) {
        return t * t * t;
    }

    private static float easeOutBack(float t) {
        float c1 = 1.35f;
        float c3 = c1 + 1f;
        return 1f + c3 * (float) Math.pow(t - 1f, 3) + c1 * (float) Math.pow(t - 1f, 2);
    }
}
