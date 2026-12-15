package com.namastefano.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;

/**
 * Sistema cromatico Material You (Material Design 3) immutabile, senza dipendenze esterne.
 * <p>
 * Su Android 12+ (API 31+) in modalità {@link PrefsManager#THEME_AUTO} estrae automaticamente
 * la palette tonale dinamica dallo sfondo del dispositivo ({@code android.R.color.system_accent1_*},
 * {@code system_accent2_*}, {@code system_neutral1_*}, {@code system_neutral2_*}).
 * Per tutti gli altri temi e su Android 8–11 genera ruoli tonali M3 coerenti (surface,
 * surfaceContainer, primaryContainer, secondaryContainer, outlineVariant e ripple).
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

    /** Sfondo principale della finestra (M3 {@code surface}). */
    public final int bg;
    /** Sfondo delle card principali e dialog (M3 {@code surfaceContainerLow}). */
    public final int surface;
    /** Sfondo secondario per input, badge e riquadri interni (M3 {@code surfaceContainerHigh}). */
    public final int surfaceAlt;
    /** Colore di accento primario (M3 {@code primary}). */
    public final int accent;
    /** Colore testo/icone sopra {@link #accent} (M3 {@code onPrimary}). */
    public final int accentText;
    /** Contenitore tonale primario per FAB e card in evidenza (M3 {@code primaryContainer}). */
    public final int primaryContainer;
    /** Testo/icone sopra {@link #primaryContainer} (M3 {@code onPrimaryContainer}). */
    public final int onPrimaryContainer;
    /** Contenitore tonale secondario per pill barra navigazione e pulsanti tonali (M3 {@code secondaryContainer}). */
    public final int secondaryContainer;
    /** Testo/icone sopra {@link #secondaryContainer} (M3 {@code onSecondaryContainer}). */
    public final int onSecondaryContainer;
    /** Colore del testo principale (M3 {@code onSurface}). */
    public final int textPrimary;
    /** Colore del testo secondario e sottotitoli (M3 {@code onSurfaceVariant}). */
    public final int textSecondary;
    /** Colore di bordi leggeri e divisori (M3 {@code outlineVariant}). */
    public final int border;
    /** Colore per errori, azioni distruttive e Modalità Debug (M3 {@code error}). */
    public final int danger;
    /** Contenitore tonale per azioni distruttive (M3 {@code errorContainer}). */
    public final int dangerContainer;
    /** Testo sopra {@link #dangerContainer} (M3 {@code onErrorContainer}). */
    public final int onDangerContainer;
    /** Sfondo della barra di navigazione inferiore (M3 {@code surfaceContainer}). */
    public final int navBg;
    /** Colore dell'effetto onda al tocco ({@link RippleDrawable}). */
    public final int ripple;
    /** {@code true} se il tema è chiaro (imposta icone scure nelle barre di sistema). */
    public final boolean isLight;
    /** {@code true} se la palette è stata estratta dinamicamente dallo sfondo Android 12+ (Material You). */
    public final boolean isDynamic;

    private ThemePalette(int bg, int surface, int surfaceAlt,
                         int accent, int accentText,
                         int primaryContainer, int onPrimaryContainer,
                         int secondaryContainer, int onSecondaryContainer,
                         int textPrimary, int textSecondary, int border,
                         int danger, int dangerContainer, int onDangerContainer,
                         int navBg, int ripple, boolean isLight, boolean isDynamic) {
        this.bg = bg;
        this.surface = surface;
        this.surfaceAlt = surfaceAlt;
        this.accent = accent;
        this.accentText = accentText;
        this.primaryContainer = primaryContainer;
        this.onPrimaryContainer = onPrimaryContainer;
        this.secondaryContainer = secondaryContainer;
        this.onSecondaryContainer = onSecondaryContainer;
        this.textPrimary = textPrimary;
        this.textSecondary = textSecondary;
        this.border = border;
        this.danger = danger;
        this.dangerContainer = dangerContainer;
        this.onDangerContainer = onDangerContainer;
        this.navBg = navBg;
        this.ripple = ripple;
        this.isLight = isLight;
        this.isDynamic = isDynamic;
    }

    /**
     * Risolve il tema richiesto nella corrispondente {@link ThemePalette} Material You.
     * In modalità {@code Predefinito} ({@code auto}) segue automaticamente Dark/Light Mode del sistema;
     * {@code Light Mode} e {@code Dark Mode} usano la stessa identica palette dinamica di sistema su Android 12+.
     */
    public static ThemePalette resolve(Context context, String mode, String customColorHex) {
        if (PrefsManager.THEME_AUTO.equals(mode)) {
            boolean night = (context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            mode = night ? PrefsManager.THEME_DARK : PrefsManager.THEME_LIGHT;
        }

        if (PrefsManager.THEME_DARK_CUSTOM.equals(mode)) {
            int seed = safeParseColor(customColorHex, "#38BDF8");
            return buildFromSeed(seed, false, false);
        }

        if (PrefsManager.THEME_LIGHT_CUSTOM.equals(mode)) {
            int seed = safeParseColor(customColorHex, "#1A73E8");
            return buildFromSeed(seed, true, false);
        }

        switch (mode) {
            case PrefsManager.THEME_LIGHT: {
                if (Build.VERSION.SDK_INT >= 31) {
                    ThemePalette dyn = resolveSystemDynamic(context, false);
                    if (dyn != null) return dyn;
                }
                return buildFromSeed(Color.parseColor("#1A73E8"), true, false);
            }
            case PrefsManager.THEME_PURPLE:
                return buildFromSeed(Color.parseColor("#9C6BFF"), false, false);
            case PrefsManager.THEME_ORANGE:
                return buildFromSeed(Color.parseColor("#F97316"), false, false);
            case PrefsManager.THEME_CELESTIAL:
                return buildFromSeed(Color.parseColor("#38BDF8"), false, false);
            case PrefsManager.THEME_DARK:
            default: {
                if (Build.VERSION.SDK_INT >= 31) {
                    ThemePalette dyn = resolveSystemDynamic(context, true);
                    if (dyn != null) return dyn;
                }
                return buildFromSeed(Color.parseColor("#4EA8DE"), false, false);
            }
        }
    }

    /**
     * Legge la palette tonale Material You direttamente dalle risorse di sistema Android 12+ (API 31+)
     * senza alcuna libreria esterna.
     */
    private static ThemePalette resolveSystemDynamic(Context ctx, boolean dark) {
        if (Build.VERSION.SDK_INT < 31) return null;
        try {
            if (dark) {
                int n900 = ctx.getColor(android.R.color.system_neutral1_900);
                int n800 = ctx.getColor(android.R.color.system_neutral1_800);
                int n1000 = ctx.getColor(android.R.color.system_neutral1_1000);
                int n100 = ctx.getColor(android.R.color.system_neutral1_100);
                int nv200 = ctx.getColor(android.R.color.system_neutral2_200);
                int nv700 = ctx.getColor(android.R.color.system_neutral2_700);
                int a1_200 = ctx.getColor(android.R.color.system_accent1_200);
                int a1_800 = ctx.getColor(android.R.color.system_accent1_800);
                int a1_700 = ctx.getColor(android.R.color.system_accent1_700);
                int a1_100 = ctx.getColor(android.R.color.system_accent1_100);
                int a2_700 = ctx.getColor(android.R.color.system_accent2_700);
                int a2_100 = ctx.getColor(android.R.color.system_accent2_100);

                int bg = blend(n900, n1000, 0.48f);
                int surface = blend(n900, n800, 0.14f);
                int surfaceAlt = blend(n900, n800, 0.45f);
                int navBg = blend(n900, n800, 0.24f);

                return new ThemePalette(
                        bg, surface, surfaceAlt,
                        a1_200, a1_800,
                        a1_700, a1_100,
                        a2_700, a2_100,
                        n100, nv200, withAlpha(nv700, 140),
                        Color.parseColor("#FFB4AB"), Color.parseColor("#93000A"), Color.parseColor("#FFDAD6"),
                        navBg, withAlpha(a1_200, 48), false, true
                );
            } else {
                int n0 = ctx.getColor(android.R.color.system_neutral1_0);
                int n10 = ctx.getColor(android.R.color.system_neutral1_10);
                int n50 = ctx.getColor(android.R.color.system_neutral1_50);
                int n100 = ctx.getColor(android.R.color.system_neutral1_100);
                int n900 = ctx.getColor(android.R.color.system_neutral1_900);
                int nv700 = ctx.getColor(android.R.color.system_neutral2_700);
                int nv200 = ctx.getColor(android.R.color.system_neutral2_200);
                int a1_600 = ctx.getColor(android.R.color.system_accent1_600);
                int a1_100 = ctx.getColor(android.R.color.system_accent1_100);
                int a1_900 = ctx.getColor(android.R.color.system_accent1_900);
                int a2_100 = ctx.getColor(android.R.color.system_accent2_100);
                int a2_900 = ctx.getColor(android.R.color.system_accent2_900);

                int bg = blend(n10, n50, 0.42f);
                int surface = n0;
                int surfaceAlt = blend(n50, n100, 0.45f);
                int navBg = blend(n10, n50, 0.72f);

                return new ThemePalette(
                        bg, surface, surfaceAlt,
                        a1_600, Color.WHITE,
                        a1_100, a1_900,
                        a2_100, a2_900,
                        n900, nv700, withAlpha(nv200, 175),
                        Color.parseColor("#BA1A1A"), Color.parseColor("#FFDAD6"), Color.parseColor("#410002"),
                        navBg, withAlpha(a1_600, 38), true, true
                );
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Genera una palette tonale Material Design 3 completa a partire da un singolo colore seme,
     * tingendo delicatamente le superfici neutre per ottenere armonia Material You su ogni tema.
     */
    private static ThemePalette buildFromSeed(int seed, boolean light, boolean dynamic) {
        if (light) {
            int bg = blend(Color.parseColor("#F7F9FC"), seed, 0.045f);
            int surface = blend(Color.WHITE, seed, 0.015f);
            int surfaceAlt = blend(Color.parseColor("#ECF0F6"), seed, 0.09f);
            int navBg = blend(Color.parseColor("#F1F4FA"), seed, 0.07f);
            int primary = ensureLightPrimaryContrast(seed);
            int onPrimary = contrastTextFor(primary);
            int primaryContainer = blend(Color.WHITE, seed, 0.22f);
            int onPrimaryContainer = blend(Color.parseColor("#0B1220"), seed, 0.28f);
            int secondaryContainer = blend(Color.parseColor("#E6ECF5"), seed, 0.20f);
            int onSecondaryContainer = blend(Color.parseColor("#111827"), seed, 0.25f);
            int textPrimary = Color.parseColor("#111827");
            int textSecondary = blend(Color.parseColor("#525B6B"), seed, 0.10f);
            int border = withAlpha(blend(Color.parseColor("#CBD5E1"), seed, 0.16f), 170);

            return new ThemePalette(
                    bg, surface, surfaceAlt,
                    primary, onPrimary,
                    primaryContainer, onPrimaryContainer,
                    secondaryContainer, onSecondaryContainer,
                    textPrimary, textSecondary, border,
                    Color.parseColor("#BA1A1A"), Color.parseColor("#FFDAD6"), Color.parseColor("#410002"),
                    navBg, withAlpha(primary, 38), true, dynamic
            );
        } else {
            int bg = blend(Color.parseColor("#0E1117"), seed, 0.055f);
            int surface = blend(Color.parseColor("#171C26"), seed, 0.075f);
            int surfaceAlt = blend(Color.parseColor("#212836"), seed, 0.11f);
            int navBg = blend(Color.parseColor("#141923"), seed, 0.08f);
            int primary = blend(seed, Color.WHITE, 0.18f);
            int onPrimary = contrastTextFor(primary);
            int primaryContainer = blend(Color.parseColor("#18202E"), seed, 0.36f);
            int onPrimaryContainer = blend(Color.WHITE, seed, 0.16f);
            int secondaryContainer = blend(Color.parseColor("#1D2534"), seed, 0.28f);
            int onSecondaryContainer = blend(Color.parseColor("#E8EFFA"), seed, 0.14f);
            int textPrimary = Color.parseColor("#F1F5F9");
            int textSecondary = blend(Color.parseColor("#9AA6B8"), seed, 0.12f);
            int border = withAlpha(blend(Color.parseColor("#3B4559"), seed, 0.18f), 150);

            return new ThemePalette(
                    bg, surface, surfaceAlt,
                    primary, onPrimary,
                    primaryContainer, onPrimaryContainer,
                    secondaryContainer, onSecondaryContainer,
                    textPrimary, textSecondary, border,
                    Color.parseColor("#FFB4AB"), Color.parseColor("#7F1D1D"), Color.parseColor("#FEE2E2"),
                    navBg, withAlpha(primary, 52), false, dynamic
            );
        }
    }

    /** Scurisce leggermente colori troppo chiari in Light Mode per mantenerli leggibili come accento. */
    private static int ensureLightPrimaryContrast(int color) {
        double lum = (0.299 * Color.red(color)
                + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) / 255.0;
        if (lum > 0.72) {
            return blend(color, Color.parseColor("#1E293B"), 0.24f);
        }
        return color;
    }

    /** Mescola due colori RGB in proporzione {@code ratio} (0 = base, 1 = tint). */
    public static int blend(int base, int tint, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(base) * inv + Color.red(tint) * ratio);
        int g = Math.round(Color.green(base) * inv + Color.green(tint) * ratio);
        int b = Math.round(Color.blue(base) * inv + Color.blue(tint) * ratio);
        return Color.rgb(clamp(r), clamp(g), clamp(b));
    }

    /** Restituisce lo stesso colore RGB con canale alpha personalizzato (0..255). */
    public static int withAlpha(int color, int alpha) {
        return Color.argb(clamp(alpha), Color.red(color), Color.green(color), Color.blue(color));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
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

    /**
     * Crea un {@link RippleDrawable} Material 3 arrotondato con effetto onda al tocco,
     * mascherato perfettamente sugli angoli arrotondati.
     */
    public static Drawable rippleRect(int fillColor, int rippleColor,
                                      int strokeColor, int strokeWidthPx, float radiusPx) {
        GradientDrawable content = roundedRect(fillColor, strokeColor, strokeWidthPx, radiusPx);
        GradientDrawable mask = roundedRect(Color.WHITE, 0, 0, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    /** Converte una misura in {@code dp} nei corrispondenti pixel fisici dello schermo. */
    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
