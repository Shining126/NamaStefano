package com.stefanneithor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

/**
 * {@link View} decorativa non interattiva che disegna un nastro rosso diagonale con la scritta
 * "DEBUG" nell'angolo in alto a destra dello schermo quando la Modalità Debug è attiva.
 */
public class DebugBannerView extends View {

    private final Paint ribbonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path ribbonPath = new Path();
    private final Path shadowPath = new Path();

    public DebugBannerView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);

        ribbonPaint.setColor(Color.parseColor("#E11D48"));
        ribbonPaint.setStyle(Paint.Style.FILL);

        shadowPaint.setColor(Color.parseColor("#44000000"));
        shadowPaint.setStyle(Paint.Style.FILL);

        textPaint.setColor(Color.WHITE);
        textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setLetterSpacing(0.10f);
        textPaint.setTextSize(10f * context.getResources().getDisplayMetrics().scaledDensity);
    }

    /** Disegna l'ombra del nastro, il trapezio diagonale rosso e il testo "DEBUG" ruotato a 45°. */
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float s = Math.min(getWidth(), getHeight());
        if (s <= 0) return;

        // Ombra proiettata leggermente verso il basso
        float off = s * 0.03f;
        shadowPath.reset();
        shadowPath.moveTo(s * 0.22f, off);
        shadowPath.lineTo(s * 0.62f, off);
        shadowPath.lineTo(s, s * 0.38f + off);
        shadowPath.lineTo(s, s * 0.78f + off);
        shadowPath.close();
        canvas.drawPath(shadowPath, shadowPaint);

        // Nastro diagonale principale tagliato sull'angolo superiore destro
        ribbonPath.reset();
        ribbonPath.moveTo(s * 0.22f, 0f);
        ribbonPath.lineTo(s * 0.62f, 0f);
        ribbonPath.lineTo(s, s * 0.38f);
        ribbonPath.lineTo(s, s * 0.78f);
        ribbonPath.close();
        canvas.drawPath(ribbonPath, ribbonPaint);

        // Centratura verticale del testo lungo la diagonale a 45°
        float cx = s * 0.71f;
        float cy = s * 0.29f;
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = -(fm.ascent + fm.descent) / 2f;

        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(45f);
        canvas.drawText("DEBUG", 0f, textY, textPaint);
        canvas.restore();
    }
}