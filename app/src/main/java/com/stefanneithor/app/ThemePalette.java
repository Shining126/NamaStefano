package com.stefanneithor.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

/**
 * Palette cromatica immutabile usata dall'intera UI programmatica dell'applicazione.
 * <p>
 * Risolve i temi predefiniti (Dark, Light, Auto di sistema, Purple, Orange, Celestial)
 * e le varianti Dark/Light con colore accento personalizzato scelto tra 30 tinte curate,
 * calcolando automaticamente il colore del testo ad alto contrasto sull'accento.
 */
public class ThemePalette {
    // 30 colori curati, leggibili e armoniosi sia su Dark Mode che su Light Mode
    public static final String[] CUSTOM_COLORS = {
            "#EF4444", "#DC2626", "#F43F5E", "#EC4899", "#D946EF", "#A855F7",
            "#8B5CF6", "#6366F1", "#3B82F6", "#2563EB", "#0EA5E9", "#06B6D4",
            "#14B8A6", "#10B981", "#22C55E", "#84CC16", "#EAB308", "#F59E0B",
            "#F97316", "#EA580C", "#FB7185", "#C084FC", "#38BDF8", "#2DD4BF",
            "#4ADE80", "#FACC15", "#FB923C", "#B45309", "#A16207", "#64748B"
    };

    /** Sfondo principale della finestra. */
    public final int bg;
    /** Sfondo delle card, dialog e intestazione. */
    public final int surface;
    /** Sfondo secondario (campi input, badge inattivi, righe interne). */
    public final int surfaceAlt;
    /** Colore di accento primario (pulsanti CTA, tab attiva, badge). */
    public final int accent;
    /** Colore del testo/icone sopra {@link #accent} (calcolato per leggibilità). */
    public final int accentText;
    /** Colore del testo principale. */
    public final int textPrimary;
    /** Colore del testo secondario e dei sottotitoli. */
    public final int textSecondary;
    /** Colore di bordi e divisori. */
    public final int border;
    /** Colore usato per azioni distruttive, errori e Modalità Debug. */
    public final int danger;
    /** Sfondo della barra di navigazione inferiore. */
    public final int navBg;
    /** {@code true} se il tema è chiaro (usato per impostare icone scure nelle barre di sistema). */
    public final boolean isLight;

    private ThemePalette(int bg, int surface, int surfaceAlt, int accent,
                         int accentText, int textPrimary, int textSecondary,
                         int border, int danger, int navBg, boolean isLight) {
        this.bg = bg;
        this.surface = surface;
        this.surfaceAlt = surfaceAlt;
        this.accent = accent;
        this.accentText = accentText;
        this.textPrimary = textPrimary;
        this.textSecondary = textSecondary;
        this.border = border;
        this.danger = danger;
        this.navBg = navBg;
        this.isLight = isLight;
    }

    private ThemePalette(String bg, String surface, String surfaceAlt, String accent,
                         String accentText, String textPrimary, String textSecondary,
                         String border, String danger, String navBg, boolean isLight) {
        this(
                Color.parseColor(bg), Color.parseColor(surface), Color.parseColor(surfaceAlt),
                Color.parseColor(accent), Color.parseColor(accentText),
                Color.parseColor(textPrimary), Color.parseColor(textSecondary),
                Color.parseColor(border), Color.parseColor(danger), Color.parseColor(navBg),
                isLight
        );
    }

    /**
     * Risolve il tema richiesto nella corrispondente {@link ThemePalette}.
     * In modalità {@code auto} ispeziona la modalità notte corrente del sistema Android.
     */
    public static ThemePalette resolve(Context context, String mode, String customColorHex) {
        if (PrefsManager.THEME_AUTO.equals(mode)) {
            int uiMode = context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            mode = (uiMode == Configuration.UI_MODE_NIGHT_YES)
                    ? PrefsManager.THEME_DARK
                    : PrefsManager.THEME_LIGHT;
        }

        if (PrefsManager.THEME_DARK_CUSTOM.equals(mode)) {
            int accent = safeParseColor(customColorHex, "#38BDF8");
            return new ThemePalette(
                    Color.parseColor("#0F1117"),
                    Color.parseColor("#1A1E28"),
                    Color.parseColor("#252A38"),
                    accent,
                    contrastTextFor(accent),
                    Color.parseColor("#F1F5F9"),
                    Color.parseColor("#94A3B8"),
                    Color.parseColor("#2E3547"),
                    Color.parseColor("#EF5350"),
                    Color.parseColor("#141821"),
                    false
            );
        }

        if (PrefsManager.THEME_LIGHT_CUSTOM.equals(mode)) {
            int accent = safeParseColor(customColorHex, "#1A73E8");
            return new ThemePalette(
                    Color.parseColor("#F3F5F9"),
                    Color.parseColor("#FFFFFF"),
                    Color.parseColor("#E8EDF5"),
                    accent,
                    contrastTextFor(accent),
                    Color.parseColor("#111827"),
                    Color.parseColor("#5A6475"),
                    Color.parseColor("#D6DEE8"),
                    Color.parseColor("#D93025"),
                    Color.parseColor("#FFFFFF"),
                    true
            );
        }

        switch (mode) {
            case PrefsManager.THEME_LIGHT:
                return new ThemePalette(
                        "#F3F5F9", "#FFFFFF", "#E8EDF5", "#1A73E8",
                        "#FFFFFF", "#111827", "#5A6475",
                        "#D6DEE8", "#D93025", "#FFFFFF", true
                );
            case PrefsManager.THEME_PURPLE:
                return new ThemePalette(
                        "#130D24", "#1F1638", "#2B1F4D", "#B388FF",
                        "#170B33", "#F5EEFF", "#B5A3D6",
                        "#3D2D66", "#FF6B81", "#19112E", false
                );
            case PrefsManager.THEME_ORANGE:
                return new ThemePalette(
                        "#19120D", "#271B14", "#36261C", "#FF8A3D",
                        "#261004", "#FFF4EC", "#C9A892",
                        "#4D3526", "#FF5252", "#201610", false
                );
            case PrefsManager.THEME_CELESTIAL:
                return new ThemePalette(
                        "#081424", "#10213A", "#193254", "#56CFE1",
                        "#041B24", "#ECF8FF", "#8FB4CF",
                        "#24456E", "#FF6B6B", "#0C1B30", false
                );
            case PrefsManager.THEME_DARK:
            default:
                return new ThemePalette(
                        "#0F1117", "#1A1E28", "#252A38", "#4EA8DE",
                        "#071520", "#F1F5F9", "#94A3B8",
                        "#2E3547", "#EF5350", "#141821", false
                );
        }
    }

    /** Converte una stringa esadecimale in colore Android ripiegando su {@code fallback} se non valida. */
    public static int safeParseColor(String hex, String fallback) {
        try {
            return Color.parseColor(hex);
        } catch (Exception e) {
            return Color.parseColor(fallback);
        }
    }

    /**
     * Calcola la luminanza percepita (formula Rec. 601) di {@code bgColor} e restituisce
     * testo scuro su sfondi luminosi o bianco su sfondi scuri per garantire il contrasto.
     */
    public static int contrastTextFor(int bgColor) {
        double lum = (0.299 * Color.red(bgColor)
                + 0.587 * Color.green(bgColor)
                + 0.114 * Color.blue(bgColor)) / 255.0;
        return lum > 0.60 ? Color.parseColor("#0F172A") : Color.WHITE;
    }

    /** Factory rapida per creare un rettangolo con angoli arrotondati e bordo opzionale. */
    public static GradientDrawable roundedRect(int fillColor, int strokeColor,
                                               int strokeWidthPx, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        if (strokeWidthPx > 0) {
            d.setStroke(strokeWidthPx, strokeColor);
        }
        return d;
    }

    /** Converte una misura in {@code dp} nei corrispondenti pixel fisici dello schermo. */
    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}