package com.namastefano.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Libreria di componenti Material You (Material Design 3 Expressive) in Java puro senza dipendenze esterne.
 * <p>
 * Fornisce card tonali arrotondate ({@code 24dp}), pulsanti pill con {@link android.graphics.drawable.RippleDrawable}
 * (Filled, Tonal, Outlined, Danger), campi di testo M3, chip selezionabili, dialog arrotondati ({@code 28dp})
 * e i selettori riutilizzabili di Tema e Brand.
 */
public class UiKit {

    private final MainActivity host;

    public UiKit(MainActivity host) {
        this.host = host;
    }

    /** Scorciatoia interna per accedere alla palette Material You attiva di {@link MainActivity}. */
    private ThemePalette p() {
        return host.getPalette();
    }

    /** Converte {@code dp} in pixel usando la densità del display corrente. */
    public int dp(int value) {
        return ThemePalette.dp(host, value);
    }

    /** Mostra un breve messaggio {@link Toast} all'utente. */
    public void toast(String msg) {
        Toast.makeText(host, msg, Toast.LENGTH_SHORT).show();
    }

    /** Copia un testo negli appunti di sistema e notifica l'utente con un Toast. */
    public void copyToClipboard(String label, String text) {
        copyToClipboard(label, text, false);
    }

    /**
     * Copia un testo negli appunti di sistema; se {@code sensitive} è {@code true}, contrassegna
     * il contenuto come sensibile su Android 13+ ({@code EXTRA_IS_SENSITIVE}) per nasconderlo
     * dall'anteprima visiva degli appunti.
     */
    public void copyToClipboard(String label, String text, boolean sensitive) {
        ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            ClipData clip = ClipData.newPlainText(label, text != null ? text : "");
            if (sensitive && Build.VERSION.SDK_INT >= 33) {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            cm.setPrimaryClip(clip);
            toast("Copiato negli appunti");
        }
    }

    /**
     * Punto unico per verificare un link esterno: accetta esclusivamente {@code https://} con un host
     * valido e rifiuta qualsiasi altro schema ({@code http:}, {@code file:}, {@code intent:}, {@code javascript:}).
     */
    public static boolean isSafeExternalHttpsUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return false;
        try {
            java.net.URI uri = new java.net.URI(rawUrl.trim());
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(java.util.Locale.ROOT) : "";
            String host = uri.getHost();
            return "https".equals(scheme)
                    && host != null && !host.trim().isEmpty()
                    && (uri.getRawUserInfo() == null || uri.getRawUserInfo().isEmpty());
        } catch (Exception e) {
            return false;
        }
    }

    /** Punto unico per aprire link esterni nel browser: accetta solo URL HTTPS validi. */
    public void openExternalHttpsLink(String rawUrl) {
        if (!isSafeExternalHttpsUrl(rawUrl)) {
            toast("Link non valido o non sicuro.");
            return;
        }
        try {
            host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl.trim())));
        } catch (Exception e) {
            toast("Nessun browser trovato per aprire il link.");
        }
    }

    /**
     * Apre un dialog Material 3 con area scrollabile in font monospaziato selezionabile e pulsante "Copia",
     * usato per visualizzare log completi, JSON grezzi di Gemini/OTA, SharedPrefs e dump SQLite.
     */
    public void showRawTextDialog(String title, String content, String copyLabel) {
        ThemePalette palette = p();
        LinearLayout box = createDialogContainer(title);

        ScrollView scroll = new ScrollView(host);
        scroll.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, dp(1), dp(16)));

        TextView tv = new TextView(host);
        tv.setText(content != null ? content : "");
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11);
        tv.setTextColor(palette.textPrimary);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(14), dp(14), dp(14), dp(14));
        scroll.addView(tv);

        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(360));
        scLp.topMargin = dp(6);
        box.addView(scroll, scLp);

        AlertDialog dialog = showThemedDialog(box, true);

        LinearLayout btnRow = createDialogButtonRow();
        Button copyBtn = createSecondaryButton("Copia");
        copyBtn.setOnClickListener(v -> copyToClipboard(copyLabel, content));

        Button closeBtn = createPrimaryButton("Chiudi");
        closeBtn.setOnClickListener(v -> dialog.dismiss());

        addTwoButtons(btnRow, copyBtn, closeBtn);
        box.addView(btnRow);
    }

    /** Callback invocato in tempo reale al variare del testo nella barra di ricerca unificata. */
    public interface SearchQueryListener {
        void onQueryChanged(String query);
    }

    /** Contenitore della barra di ricerca Material 3 unificata (modello di riferimento: sezione Stock). */
    public static class SearchBarHandle {
        public final LinearLayout container;
        public final EditText input;
        public final TextView clearBtn;

        SearchBarHandle(LinearLayout container, EditText input, TextView clearBtn) {
            this.container = container;
            this.input = input;
            this.clearBtn = clearBtn;
        }
    }

    /**
     * Crea la barra di ricerca Material 3 Pill (28dp) unificata per tutte le sezioni dell'app
     * (Stock, Movimenti, Impostazioni), ricalcando fedelmente stile, dimensioni e spaziature della barra di Stock.
     */
    public SearchBarHandle createSearchBar(String hint, String initialQuery, SearchQueryListener listener) {
        ThemePalette palette = p();
        String safeInitial = initialQuery != null ? initialQuery : "";

        LinearLayout searchBar = new LinearLayout(host);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(dp(16), dp(4), dp(10), dp(4));
        searchBar.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, dp(28)));

        ImageView searchIc = new ImageView(host);
        searchIc.setImageResource(R.drawable.ic_search);
        searchIc.setColorFilter(palette.textSecondary);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        siLp.rightMargin = dp(10);
        searchBar.addView(searchIc, siLp);

        EditText searchInput = new EditText(host);
        searchInput.setHint(hint);
        searchInput.setHintTextColor(palette.textSecondary);
        searchInput.setTextColor(palette.textPrimary);
        searchInput.setTextSize(14);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setPadding(0, dp(10), dp(8), dp(10));
        searchInput.setText(safeInitial);
        searchInput.setSelection(safeInitial.length());
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView clearBtn = new TextView(host);
        clearBtn.setText("✕");
        clearBtn.setTextSize(14);
        clearBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearBtn.setTextColor(palette.textSecondary);
        clearBtn.setPadding(dp(8), dp(6), dp(8), dp(6));
        clearBtn.setVisibility(safeInitial.isEmpty() ? View.GONE : View.VISIBLE);
        clearBtn.setOnClickListener(v -> searchInput.setText(""));
        searchBar.addView(clearBtn);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                String text = s != null ? s.toString() : "";
                clearBtn.setVisibility(text.trim().isEmpty() ? View.GONE : View.VISIBLE);
                if (listener != null) {
                    listener.onQueryChanged(text);
                }
            }
        });

        return new SearchBarHandle(searchBar, searchInput, clearBtn);
    }

    /** Crea una card verticale Material 3 Expressive con angoli {@code 24dp} e superficie tonale morbida. */
    public LinearLayout createCard() {
        ThemePalette palette = p();
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(ThemePalette.roundedRect(
                palette.surface,
                palette.isLight ? palette.border : Color.TRANSPARENT,
                palette.isLight ? dp(1) : 0,
                dp(24)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    /** Crea una card tonale compatta (M3 {@code surfaceContainerHigh}, angoli {@code 20dp}). */
    public LinearLayout createTonalCard() {
        ThemePalette palette = p();
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, dp(20)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    /** Crea un titolo di sezione espressivo Material 3 (17sp grassetto). */
    public TextView sectionTitle(String text) {
        TextView tv = new TextView(host);
        tv.setText(text);
        tv.setTextSize(17);
        tv.setLetterSpacing(-0.01f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(p().textPrimary);
        return tv;
    }

    /** Crea un testo descrittivo secondario (13sp) posizionato sotto il titolo di sezione. */
    public TextView sectionSubtitle(String text) {
        TextView tv = new TextView(host);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setLineSpacing(dp(2), 1f);
        tv.setTextColor(p().textSecondary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        tv.setLayoutParams(lp);
        return tv;
    }

    /** Crea un badge tonale arrotondato Material 3 con icona vettoriale centrata. */
    public FrameLayout createIconBadge(int iconRes, int bgColor, int iconTint, int boxDp, int iconDp, int radiusDp) {
        FrameLayout badge = new FrameLayout(host);
        badge.setBackground(ThemePalette.roundedRect(bgColor, 0, 0, dp(radiusDp)));
        ImageView iv = new ImageView(host);
        iv.setImageResource(iconRes);
        iv.setColorFilter(iconTint);
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp));
        ivLp.gravity = Gravity.CENTER;
        badge.addView(iv, ivLp);
        badge.setLayoutParams(new LinearLayout.LayoutParams(dp(boxDp), dp(boxDp)));
        return badge;
    }

    /**
     * Crea un'intestazione di card Material 3 con badge icona tonale a sinistra (40dp)
     * e titolo + sottotitolo puliti a destra.
     */
    public LinearLayout createSectionHeader(int iconRes, String title, String subtitle, int badgeBg, int iconTint) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = createIconBadge(iconRes, badgeBg, iconTint, 40, 20, 14);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        bLp.rightMargin = dp(12);
        row.addView(badge, bLp);

        LinearLayout textCol = new LinearLayout(host);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(sectionTitle(title));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = sectionSubtitle(subtitle);
            LinearLayout.LayoutParams sLp = (LinearLayout.LayoutParams) sub.getLayoutParams();
            sLp.topMargin = dp(2);
            textCol.addView(sub, sLp);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** Crea un'intestazione compatta con badge icona (30dp) per le sotto-sezioni interne. */
    public LinearLayout createSubHeader(int iconRes, String title, int badgeBg, int iconTint, int titleColor) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = createIconBadge(iconRes, badgeBg, iconTint, 30, 16, 10);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(30), dp(30));
        bLp.rightMargin = dp(10);
        row.addView(badge, bLp);

        TextView tv = new TextView(host);
        tv.setText(title);
        tv.setTextSize(14.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(titleColor);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** Crea una Filter Chip pill Material 3 con ripple e sfondo tonale quando selezionata. */
    public TextView createChipButton(String label, boolean selected) {
        ThemePalette palette = p();
        TextView tv = new TextView(host);
        tv.setText(selected ? ("✓ " + label) : label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(13);
        tv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setPadding(dp(12), dp(12), dp(12), dp(12));
        tv.setTextColor(selected ? palette.onSecondaryContainer : palette.textPrimary);
        tv.setBackground(ThemePalette.rippleRect(
                selected ? palette.secondaryContainer : palette.surfaceAlt,
                palette.ripple,
                selected ? palette.accent : Color.TRANSPARENT,
                selected ? dp(1) : 0,
                dp(22)));
        return tv;
    }

    /** Crea un {@link EditText} a riga singola in stile Material 3 Filled Rounded ({@code 16dp}). */
    public EditText createStyledEditText(String hint) {
        ThemePalette palette = p();
        EditText et = new EditText(host);
        et.setHint(hint);
        et.setHintTextColor(palette.textSecondary);
        et.setTextColor(palette.textPrimary);
        et.setTextSize(14);
        et.setSingleLine(true);
        et.setPadding(dp(16), dp(13), dp(16), dp(13));
        et.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, dp(1), dp(16)));
        return et;
    }

    /** Aggiunge al contenitore una coppia etichetta + campo di testo e restituisce l'{@link EditText}. */
    public EditText addLabeledField(LinearLayout parent, String label, String hint) {
        TextView tv = new TextView(host);
        tv.setText(label);
        tv.setTextColor(p().textSecondary);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.topMargin = dp(12);
        parent.addView(tv, tvLp);

        EditText et = createStyledEditText(hint);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = dp(6);
        parent.addView(et, etLp);
        return et;
    }

    /** Pulsante principale Material 3 Filled Pill (pieno con colore {@code primary} + ripple). */
    public Button createPrimaryButton(String text) {
        ThemePalette palette = p();
        Button b = new Button(host);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(palette.accentText);
        b.setStateListAnimator(null);
        b.setPadding(dp(18), dp(13), dp(18), dp(13));
        b.setBackground(ThemePalette.rippleRect(
                palette.accent,
                ThemePalette.withAlpha(palette.accentText, 64),
                0, 0, dp(24)));
        return b;
    }

    /** Pulsante secondario Material 3 Filled Tonal Pill ({@code secondaryContainer} + ripple). */
    public Button createSecondaryButton(String text) {
        ThemePalette palette = p();
        Button b = new Button(host);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(palette.onSecondaryContainer);
        b.setStateListAnimator(null);
        b.setPadding(dp(18), dp(13), dp(18), dp(13));
        b.setBackground(ThemePalette.rippleRect(
                palette.secondaryContainer,
                palette.ripple,
                0, 0, dp(24)));
        return b;
    }

    /** Pulsante Outlined Pill Material 3 (sfondo trasparente, bordo sottile + ripple). */
    public Button createOutlinedButton(String text) {
        ThemePalette palette = p();
        Button b = new Button(host);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(palette.textPrimary);
        b.setStateListAnimator(null);
        b.setPadding(dp(18), dp(13), dp(18), dp(13));
        b.setBackground(ThemePalette.rippleRect(
                Color.TRANSPARENT,
                palette.ripple,
                palette.border, dp(1), dp(24)));
        return b;
    }

    /** Pulsante distruttivo tonale Material 3 ({@code errorContainer} / {@code onErrorContainer}). */
    public Button createDangerTonalButton(String text) {
        ThemePalette palette = p();
        Button b = new Button(host);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(palette.onDangerContainer);
        b.setStateListAnimator(null);
        b.setPadding(dp(18), dp(13), dp(18), dp(13));
        b.setBackground(ThemePalette.rippleRect(
                palette.dangerContainer,
                ThemePalette.withAlpha(palette.danger, 64),
                0, 0, dp(24)));
        return b;
    }

    /** Pulsante pill compatto per la barra contestuale di selezione multipla nella scheda Stock. */
    public Button createCompactActionButton(String text, int bg, int fg) {
        Button b = new Button(host);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setStateListAnimator(null);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setBackground(ThemePalette.rippleRect(
                bg, ThemePalette.withAlpha(fg, 56), 0, 0, dp(20)));
        return b;
    }

    /** Crea il contenitore Material 3 Dialog ({@code 28dp} corner radius, spaziatura generosa). */
    public LinearLayout createDialogContainer(String title) {
        ThemePalette palette = p();
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(22), dp(24), dp(22));
        box.setBackground(ThemePalette.roundedRect(
                palette.surface,
                palette.isLight ? palette.border : Color.TRANSPARENT,
                palette.isLight ? dp(1) : 0,
                dp(28)));

        TextView titleTv = new TextView(host);
        titleTv.setText(title);
        titleTv.setTextSize(20);
        titleTv.setLetterSpacing(-0.01f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(palette.textPrimary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        box.addView(titleTv, lp);
        return box;
    }

    /**
     * Mostra un {@link AlertDialog} con sfondo finestra trasparente, lasciando visibile solo
     * il contenitore arrotondato Material 3 creato da {@link #createDialogContainer}.
     */
    public AlertDialog showThemedDialog(View content, boolean cancelable) {
        AlertDialog dialog = new AlertDialog.Builder(host)
                .setView(content)
                .setCancelable(cancelable)
                .create();
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        return dialog;
    }

    /** Crea una riga orizzontale per i pulsanti di conferma/annulla in fondo a un dialog. */
    public LinearLayout createDialogButtonRow() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        row.setLayoutParams(lp);
        return row;
    }

    /**
     * Distribuisce equamente (peso 1:1) due pulsanti affiancati dentro una riga orizzontale,
     * disattivando l'allineamento per baseline e uniformando l'altezza anche se uno dei testi va su 2 righe.
     */
    public void addTwoButtons(LinearLayout row, Button left, Button right) {
        row.setBaselineAligned(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp1.rightMargin = dp(6);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp2.leftMargin = dp(6);
        row.addView(left, lp1);
        row.addView(right, lp2);
    }

    /** Crea una linea divisoria orizzontale sottile M3 ({@code outlineVariant}). */
    public View dividerView() {
        View v = new View(host);
        v.setBackgroundColor(p().border);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return v;
    }

    // ==================== SELETTORI CONDIVISI TEMA & BRAND ====================

    /**
     * Popola una card Material You con la griglia 2x4 dei temi disponibili (incluso Material You dinamico
     * su Android 12+) e, se è attivo un tema personalizzato, la griglia dei 30 colori accento.
     */
    public void populateThemeSelectorCard(LinearLayout themeCard, Runnable onThemeChanged) {
        PrefsManager prefs = host.getPrefs();
        ThemePalette palette = p();

        themeCard.addView(sectionTitle("Tema dell'app"));
        themeCard.addView(sectionSubtitle(
                "Predefinito segue automaticamente Dark o Light Mode del dispositivo; oppure scegli un tema o uno dei 30 colori"));

        String[][] themes = {
                {PrefsManager.THEME_AUTO, "Predefinito"},
                {PrefsManager.THEME_DARK, "Dark Mode"},
                {PrefsManager.THEME_LIGHT, "Light Mode"},
                {PrefsManager.THEME_PURPLE, "Purple Mode"},
                {PrefsManager.THEME_ORANGE, "Orange Mode"},
                {PrefsManager.THEME_CELESTIAL, "Celestial Mode"},
                {PrefsManager.THEME_DARK_CUSTOM, "Dark + Colore"},
                {PrefsManager.THEME_LIGHT_CUSTOM, "Light + Colore"}
        };
        String currentTheme = prefs.getTheme();

        for (int i = 0; i < themes.length; i += 2) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(8);
            row.setLayoutParams(rowLp);

            for (int j = 0; j < 2 && (i + j) < themes.length; j++) {
                final String key = themes[i + j][0];
                final String label = themes[i + j][1];
                boolean selected = key.equals(currentTheme);

                TextView chip = createChipButton(label, selected);
                chip.setTextSize(12);
                chip.setOnClickListener(v -> {
                    prefs.setTheme(key);
                    onThemeChanged.run();
                });
                LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (j == 0) chipLp.rightMargin = dp(6);
                else chipLp.leftMargin = dp(6);
                row.addView(chip, chipLp);
            }
            themeCard.addView(row);
        }

        if (PrefsManager.THEME_DARK_CUSTOM.equals(currentTheme)
                || PrefsManager.THEME_LIGHT_CUSTOM.equals(currentTheme)) {
            View sep = dividerView();
            LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            sepLp.topMargin = dp(16);
            sepLp.bottomMargin = dp(12);
            themeCard.addView(sep, sepLp);

            TextView colorLabel = new TextView(host);
            colorLabel.setText("Colore personalizzato (30 tonalità)");
            colorLabel.setTextSize(13);
            colorLabel.setTypeface(Typeface.DEFAULT_BOLD);
            colorLabel.setTextColor(palette.textPrimary);
            themeCard.addView(colorLabel);

            String currentCustomColor = prefs.getCustomColor();
            int colsPerRow = 6;
            for (int i = 0; i < ThemePalette.CUSTOM_COLORS.length; i += colsPerRow) {
                LinearLayout swatchRow = new LinearLayout(host);
                swatchRow.setOrientation(LinearLayout.HORIZONTAL);
                swatchRow.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                srLp.topMargin = dp(8);
                swatchRow.setLayoutParams(srLp);

                for (int j = 0; j < colsPerRow && (i + j) < ThemePalette.CUSTOM_COLORS.length; j++) {
                    final String hex = ThemePalette.CUSTOM_COLORS[i + j];
                    int swatchColor = Color.parseColor(hex);
                    boolean isPicked = hex.equalsIgnoreCase(currentCustomColor);

                    FrameLayout cell = new FrameLayout(host);
                    cell.setLayoutParams(new LinearLayout.LayoutParams(0, dp(42), 1f));

                    TextView dot = new TextView(host);
                    dot.setGravity(Gravity.CENTER);
                    dot.setTextSize(15);
                    dot.setTypeface(Typeface.DEFAULT_BOLD);
                    dot.setText(isPicked ? "✓" : "");
                    dot.setTextColor(ThemePalette.contrastTextFor(swatchColor));
                    dot.setBackground(ThemePalette.rippleRect(
                            swatchColor,
                            ThemePalette.withAlpha(Color.WHITE, 90),
                            isPicked ? palette.textPrimary : Color.TRANSPARENT,
                            isPicked ? dp(2) : 0,
                            dp(19)));
                    dot.setOnClickListener(v -> {
                        prefs.setCustomColor(hex);
                        onThemeChanged.run();
                    });

                    FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dp(36), dp(36));
                    dotLp.gravity = Gravity.CENTER;
                    cell.addView(dot, dotLp);
                    swatchRow.addView(cell);
                }
                themeCard.addView(swatchRow);
            }
        }
    }

    /**
     * Popola una card Material 3 con i brand selezionabili (i 4 predefiniti + quelli aggiunti dall'utente,
     * provvisti di pulsante "✕" per la rimozione) e il pulsante per aggiungere nuovi brand.
     */
    public void populateBrandSelectorCard(LinearLayout brandCard, Runnable onBrandChanged) {
        PrefsManager prefs = host.getPrefs();
        ThemePalette palette = p();

        brandCard.addView(sectionTitle("Brand attivo"));
        brandCard.addView(sectionSubtitle(
                "Usato come contesto nell'analisi AI dei fogli giacenza (puoi aggiungerne di personalizzati)"));

        List<String> allBrands = prefs.getAllBrands();
        String currentBrand = prefs.getBrand();

        for (int i = 0; i < allBrands.size(); i += 2) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(8);
            row.setLayoutParams(rowLp);

            for (int j = 0; j < 2; j++) {
                LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (j == 0) chipLp.rightMargin = dp(6);
                else chipLp.leftMargin = dp(6);

                if (i + j < allBrands.size()) {
                    final String brand = allBrands.get(i + j);
                    boolean selected = brand.equalsIgnoreCase(currentBrand);
                    boolean isCustom = !prefs.isDefaultBrand(brand);

                    if (isCustom) {
                        LinearLayout chipBox = new LinearLayout(host);
                        chipBox.setOrientation(LinearLayout.HORIZONTAL);
                        chipBox.setGravity(Gravity.CENTER_VERTICAL);
                        chipBox.setBackground(ThemePalette.rippleRect(
                                selected ? palette.secondaryContainer : palette.surfaceAlt,
                                palette.ripple,
                                selected ? palette.accent : Color.TRANSPARENT,
                                selected ? dp(1) : 0,
                                dp(22)));

                        TextView nameTv = new TextView(host);
                        nameTv.setText(selected ? ("✓ " + brand) : brand);
                        nameTv.setGravity(Gravity.CENTER);
                        nameTv.setTextSize(13);
                        nameTv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                        nameTv.setTextColor(selected ? palette.onSecondaryContainer : palette.textPrimary);
                        nameTv.setPadding(dp(12), dp(12), dp(4), dp(12));
                        nameTv.setOnClickListener(v -> {
                            prefs.setBrand(brand);
                            host.updateBrandBadge(brand);
                            onBrandChanged.run();
                        });
                        chipBox.addView(nameTv, new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                        TextView delTv = new TextView(host);
                        delTv.setText("✕");
                        delTv.setTextSize(12);
                        delTv.setTypeface(Typeface.DEFAULT_BOLD);
                        delTv.setTextColor(selected ? palette.onSecondaryContainer : palette.danger);
                        delTv.setPadding(dp(8), dp(12), dp(12), dp(12));
                        delTv.setOnClickListener(v -> confirmRemoveCustomBrand(brand, onBrandChanged));
                        chipBox.addView(delTv);

                        row.addView(chipBox, chipLp);
                    } else {
                        TextView chip = createChipButton(brand, selected);
                        chip.setOnClickListener(v -> {
                            prefs.setBrand(brand);
                            host.updateBrandBadge(brand);
                            onBrandChanged.run();
                        });
                        row.addView(chip, chipLp);
                    }
                } else {
                    row.addView(new View(host), chipLp);
                }
            }
            brandCard.addView(row);
        }

        Button addBrandBtn = createOutlinedButton("+ Aggiungi brand");
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.topMargin = dp(12);
        addBrandBtn.setOnClickListener(v -> showAddBrandDialog(onBrandChanged));
        brandCard.addView(addBrandBtn, addLp);
    }

    /** Mostra il dialog di inserimento per aggiungere un nuovo brand personalizzato e attivarlo subito. */
    public void showAddBrandDialog(Runnable onBrandChanged) {
        PrefsManager prefs = host.getPrefs();
        LinearLayout box = createDialogContainer("Nuovo brand");

        TextView info = new TextView(host);
        info.setText("Inserisci il nome del brand da aggiungere alla lista (es. Apple, Honor, OPPO, Nothing):");
        info.setTextColor(p().textSecondary);
        info.setTextSize(13);
        box.addView(info);

        EditText input = createStyledEditText("Nome del brand...");
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inLp.topMargin = dp(12);
        box.addView(input, inLp);

        AlertDialog dialog = showThemedDialog(box, true);

        LinearLayout btnRow = createDialogButtonRow();
        Button cancelBtn = createOutlinedButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button addBtn = createPrimaryButton("Aggiungi");
        addBtn.setOnClickListener(v -> {
            String raw = input.getText().toString().trim();
            if (raw.isEmpty()) {
                toast("Inserisci un nome valido");
                return;
            }
            if (!prefs.addCustomBrand(raw)) {
                toast("Questo brand è già presente");
                return;
            }
            prefs.setBrand(raw);
            host.updateBrandBadge(raw);
            dialog.dismiss();
            toast("Brand \"" + raw + "\" aggiunto e selezionato");
            onBrandChanged.run();
        });

        addTwoButtons(btnRow, cancelBtn, addBtn);
        box.addView(btnRow);
    }

    /** Chiede conferma prima di rimuovere un brand personalizzato dalla lista. */
    public void confirmRemoveCustomBrand(String brand, Runnable onBrandChanged) {
        PrefsManager prefs = host.getPrefs();
        LinearLayout box = createDialogContainer("Rimuovi brand");

        TextView msg = new TextView(host);
        msg.setText("Vuoi rimuovere il brand personalizzato \"" + brand + "\" dalla lista?");
        msg.setTextColor(p().textSecondary);
        msg.setTextSize(14);
        box.addView(msg);

        AlertDialog dialog = showThemedDialog(box, true);

        LinearLayout btnRow = createDialogButtonRow();
        Button cancelBtn = createOutlinedButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button removeBtn = createDangerTonalButton("Rimuovi");
        removeBtn.setOnClickListener(v -> {
            prefs.removeCustomBrand(brand);
            host.updateBrandBadge(prefs.getBrand());
            dialog.dismiss();
            toast("Brand rimosso");
            onBrandChanged.run();
        });

        addTwoButtons(btnRow, cancelBtn, removeBtn);
        box.addView(btnRow);
    }
}
