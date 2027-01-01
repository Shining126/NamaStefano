package com.namastefano.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Controller della scheda **Impostazioni**.
 * <p>
 * Organizza le opzioni in modo ordinato con barra di ricerca live, filtraggio granulare
 * fino alle singole sotto-sezioni ed evidenziazione delle parole chiave trovate:
 * <ol>
 *   <li><b>Profilo &amp; Identità</b>: foto profilo circolare (colore casuale + iniziali primo nome/cognome),
 *       Nome, Cognome e Brand attivo;</li>
 *   <li><b>Impostazioni di Stile</b> (espandibile): temi e 30 colori personalizzati;</li>
 *   <li><b>Aggiornamento app</b>: controllo OTA tramite {@code version.json};</li>
 *   <li><b>Impostazioni avanzate</b> (espandibile): Gemini API Key, <b>DiamdSync</b>, configurazione {@code .conf},
 *       dati grezzi CSV/Excel, Snapshot, Debug, File di log e Cheats;</li>
 *   <li><b>Info &amp; Licenza</b>: versione, autore ({@code Shining.126 - Luis Stefano Pislaru}) e licenza Apache 2.0.</li>
 * </ol>
 */
public class SettingsTabController {

    /** Elemento ricercabile (card principale o singolo riquadro interno) con parole chiave extra. */
    private static class SearchBlock {
        final View view;
        final String extraKeywords;
        final List<SearchBlock> children = new ArrayList<>();
        Runnable onExpand;
        Runnable onRestoreState;

        SearchBlock(View view, String extraKeywords) {
            this.view = view;
            this.extraKeywords = extraKeywords != null ? extraKeywords.toLowerCase(Locale.ROOT) : "";
        }
    }

    private final MainActivity host;
    private boolean styleExpanded = false;     // Impostazioni di Stile chiusa di default
    private boolean advancedExpanded = false;  // Impostazioni avanzate chiusa di default
    private boolean cheatsExpanded = false;    // Sotto-sezione Cheats chiusa di default
    private String searchQuery = "";
    /** Posizione verticale di scorrimento preservata durante i re-render (es. cambio tema/colore). */
    private int savedScrollY = 0;
    /** Scelta dell'utente sull'inclusione dei Movimenti nel prossimo export .zip. */
    private boolean pendingExportZipIncludeMovements = true;
    /** Scelta esplicita dell'utente sull'inclusione della Gemini API Key nel prossimo export .zip / .conf. */
    private boolean pendingExportZipIncludeSecrets = false;
    private boolean pendingExportConfIncludeSecrets = false;

    public SettingsTabController(MainActivity host) {
        this.host = host;
    }

    public boolean isPendingExportZipIncludeMovements() {
        return pendingExportZipIncludeMovements;
    }

    public void setPendingExportZipIncludeMovements(boolean includeMovements) {
        this.pendingExportZipIncludeMovements = includeMovements;
    }

    /** Azzera lo scroll salvato quando si lascia la scheda Impostazioni verso un altro tab. */
    public void resetScrollPosition() {
        savedScrollY = 0;
    }

    /** Costruisce l'intera schermata scrollabile delle Impostazioni con ricerca live ed evidenziazione. */
    public View buildView() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        final ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> savedScrollY = scrollY);

        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(32));

        // 0) Barra di ricerca live Material 3 Pill (28dp) unificata sullo stile esatto della sezione Stock
        final Runnable[] applySearchRef = new Runnable[1];
        UiKit.SearchBarHandle searchBar = ui.createSearchBar(
                "Cerca nelle impostazioni...",
                searchQuery,
                q -> {
                    searchQuery = q;
                    if (applySearchRef[0] != null) applySearchRef[0].run();
                });
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.bottomMargin = ui.dp(14);
        col.addView(searchBar.container, srLp);

        final List<SearchBlock> topBlocks = new ArrayList<>();

        // 1) Profilo & Identità (Avatar + Nome/Cognome + Brand)
        LinearLayout profileCard = buildProfileIdentityCard();
        topBlocks.add(new SearchBlock(
                profileCard,
                "utente avatar foto iniziale nome cognome brand"));
        col.addView(profileCard);

        // 2) Impostazioni di Stile (Tema + 30 colori)
        SearchBlock styleBlock = buildStyleDropdownBlock();
        topBlocks.add(styleBlock);
        col.addView(styleBlock.view);

        // 3) Autorizzazioni (solo Notifiche — separata dall'Informativa Privacy)
        LinearLayout permCard = buildPermissionsCard();
        topBlocks.add(new SearchBlock(
                permCard,
                "autorizzazioni permessi notifiche"));
        col.addView(permCard);

        // 4) Backup e Trasferimento (.zip con .conf + .xlsx + movimenti opzionali)
        LinearLayout backupZipCard = buildBackupZipCard();
        topBlocks.add(new SearchBlock(
                backupZipCard,
                "backup zip trasferimento esporta importa archivio dati movimenti cronologia"));
        col.addView(backupZipCard);

        // 4) Aggiornamento app (OTA)
        LinearLayout updateCard = buildUpdateCard();
        topBlocks.add(new SearchBlock(
                updateCard,
                "ota update aggiornamento"));
        col.addView(updateCard);

        // 5) Impostazioni avanzate (API Key, Diamond Sync System, URL OTA, .conf, CSV/Excel, Snapshot, Debug, Log, Cheats)
        SearchBlock advBlock = buildAdvancedDropdownBlock();
        topBlocks.add(advBlock);
        col.addView(advBlock.view);

        // 6) Informazioni (Info app, Licenza Apache 2.0 & Informativa Privacy)
        LinearLayout infoCard = buildInfoCard();
        topBlocks.add(new SearchBlock(
                infoCard,
                "info autore creatore shining.126 luis stefano pislaru licenza apache 2.0 privacy informativa consenso gemini claude screenshot schermata flag secure"));
        col.addView(infoCard);

        // Messaggio vuoto se nessun blocco corrisponde alla ricerca
        final TextView emptySearchTv = new TextView(host);
        emptySearchTv.setText("Nessuna impostazione trovata per questa ricerca.");
        emptySearchTv.setTextColor(palette.textSecondary);
        emptySearchTv.setTextSize(14);
        emptySearchTv.setGravity(Gravity.CENTER);
        emptySearchTv.setPadding(ui.dp(16), ui.dp(28), ui.dp(16), ui.dp(16));
        emptySearchTv.setVisibility(View.GONE);
        col.addView(emptySearchTv);

        final Runnable applySearchFilter = () -> {
            String rawQ = searchQuery.trim().toLowerCase(Locale.ROOT);
            searchBar.clearBtn.setVisibility(rawQ.isEmpty() ? View.GONE : View.VISIBLE);

            if (rawQ.isEmpty()) {
                for (SearchBlock block : topBlocks) {
                    restoreBlockVisibilityAndClearHighlights(block);
                }
                emptySearchTv.setVisibility(View.GONE);
                return;
            }

            String[] tokens = rawQ.split("\\s+");
            int visibleCount = 0;
            for (SearchBlock block : topBlocks) {
                boolean matched = filterAndHighlightBlock(block, tokens, palette.accent, palette.accentText);
                if (matched) visibleCount++;
            }
            emptySearchTv.setVisibility(visibleCount == 0 ? View.VISIBLE : View.GONE);
        };
        applySearchRef[0] = applySearchFilter;

        applySearchFilter.run();

        scroll.addView(col);

        // Ripristina la posizione di scorrimento dopo il layout (es. al cambio tema/colore senza saltare in cima)
        if (savedScrollY > 0) {
            final int targetY = savedScrollY;
            scroll.getViewTreeObserver().addOnGlobalLayoutListener(
                    new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            scroll.scrollTo(0, targetY);
                        }
                    });
        }
        return scroll;
    }

    // ==================== MOTORE RICERCA & EVIDENZIAZIONE LIVE ====================

    /** Ripristina visibilità, stato chiuso/aperto utente e rimuove tutte le evidenziazioni dai testi. */
    private void restoreBlockVisibilityAndClearHighlights(SearchBlock block) {
        block.view.setVisibility(View.VISIBLE);
        if (block.onRestoreState != null) {
            block.onRestoreState.run();
        }
        for (SearchBlock child : block.children) {
            restoreBlockVisibilityAndClearHighlights(child);
        }
        highlightTree(block.view, null, 0, 0);
    }

    /**
     * Filtra un blocco (e gli eventuali sotto-riquadri figli) verificando che tutti i token cercati
     * siano presenti nei testi visibili o nelle parole chiave extra, espandendo automaticamente i menu
     * che contengono risultati ed evidenziando ogni occorrenza trovata.
     */
    private boolean filterAndHighlightBlock(SearchBlock block, String[] tokens, int hlBg, int hlFg) {
        if (!block.children.isEmpty()) {
            boolean anyChildMatch = false;
            for (SearchBlock child : block.children) {
                if (filterAndHighlightBlock(child, tokens, hlBg, hlFg)) {
                    anyChildMatch = true;
                }
            }

            if (anyChildMatch) {
                block.view.setVisibility(View.VISIBLE);
                if (block.onExpand != null) block.onExpand.run();
                highlightTree(block.view, tokens, hlBg, hlFg);
                return true;
            }

            // Se l'utente ha cercato il titolo del contenitore stesso (es. "avanzate"), mostra tutti i figli
            boolean selfMatches = matchesAllTokens(collectVisibleText(block.view) + " " + block.extraKeywords, tokens);
            if (selfMatches) {
                block.view.setVisibility(View.VISIBLE);
                if (block.onExpand != null) block.onExpand.run();
                for (SearchBlock child : block.children) {
                    child.view.setVisibility(View.VISIBLE);
                }
                highlightTree(block.view, tokens, hlBg, hlFg);
                return true;
            }

            block.view.setVisibility(View.GONE);
            highlightTree(block.view, null, 0, 0);
            return false;
        }

        boolean matches = matchesAllTokens(collectVisibleText(block.view) + " " + block.extraKeywords, tokens);
        block.view.setVisibility(matches ? View.VISIBLE : View.GONE);
        if (matches) {
            if (block.onExpand != null) block.onExpand.run();
            highlightTree(block.view, tokens, hlBg, hlFg);
        } else {
            highlightTree(block.view, null, 0, 0);
        }
        return matches;
    }

    /** Verifica che ogni parola della query sia contenuta nel corpus del blocco. */
    private boolean matchesAllTokens(String haystack, String[] tokens) {
        String lower = haystack.toLowerCase(Locale.ROOT);
        for (String tok : tokens) {
            if (!tok.isEmpty() && !lower.contains(tok)) {
                return false;
            }
        }
        return true;
    }

    /** Raccoglie tutto il testo visibile dai TextView (esclusi EditText) di una gerarchia View. */
    private String collectVisibleText(View root) {
        StringBuilder sb = new StringBuilder();
        collectVisibleTextRec(root, sb);
        return sb.toString();
    }

    private void collectVisibleTextRec(View v, StringBuilder sb) {
        if (v instanceof EditText) return;
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null && cs.length() > 0) {
                sb.append(' ').append(cs);
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectVisibleTextRec(vg.getChildAt(i), sb);
            }
        }
    }

    /**
     * Evidenzia tutte le occorrenze dei token cercati nei {@link TextView} (non EditText)
     * applicando uno sfondo ad alto contrasto; con {@code tokens == null} rimuove gli span.
     */
    private void highlightTree(View v, String[] tokens, int hlBg, int hlFg) {
        if (v instanceof EditText) return;
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            CharSequence current = tv.getText();
            if (current == null || current.length() == 0) return;
            String plain = current.toString();

            if (tokens == null || tokens.length == 0) {
                // TextView converte internamente SpannableString in SpannedString (che implementa Spanned, non Spannable)
                if (current instanceof Spanned) {
                    tv.setText(plain);
                }
                return;
            }

            String lower = plain.toLowerCase(Locale.ROOT);
            SpannableString span = null;
            for (String tok : tokens) {
                if (tok.isEmpty()) continue;
                int start = lower.indexOf(tok);
                while (start >= 0) {
                    if (span == null) span = new SpannableString(plain);
                    int end = start + tok.length();
                    span.setSpan(new BackgroundColorSpan(hlBg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    span.setSpan(new ForegroundColorSpan(hlFg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    span.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    start = lower.indexOf(tok, end);
                }
            }
            if (span != null) {
                tv.setText(span);
            } else if (current instanceof Spanned) {
                tv.setText(plain);
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                highlightTree(vg.getChildAt(i), tokens, hlBg, hlFg);
            }
        }
    }

    // ==================== 1) PROFILO & IDENTITÀ (UTENTE + BRAND) ====================

    /**
     * Costruisce la sezione dedicata all'utente: avatar circolare con colore casuale persistente
     * e iniziali (solo primo nome + cognome), campi Nome e Cognome, e selettore Brand attivo.
     */
    private LinearLayout buildProfileIdentityCard() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout card = ui.createCard();
        card.addView(ui.createSectionHeader(
                R.drawable.ic_person,
                "Profilo & Identità",
                "Nome, avatar e brand attivo",
                palette.primaryContainer,
                palette.onPrimaryContainer));

        LinearLayout profileHeader = new LinearLayout(host);
        profileHeader.setOrientation(LinearLayout.HORIZONTAL);
        profileHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        phLp.topMargin = ui.dp(12);

        final TextView avatarTv = new TextView(host);
        avatarTv.setText(prefs.getUserInitials());
        avatarTv.setTextSize(20);
        avatarTv.setTypeface(Typeface.DEFAULT_BOLD);
        avatarTv.setTextColor(Color.WHITE);
        avatarTv.setShadowLayer(6f, 0f, 2f, Color.parseColor("#88000000"));
        avatarTv.setGravity(Gravity.CENTER);
        avatarTv.setBackground(AvatarWaveDrawable.resolveProfileDrawable(host, prefs));
        avatarTv.setOnClickListener(v -> {
            long newSeed = prefs.regenerateUserAvatarSeed();
            avatarTv.setBackground(new AvatarWaveDrawable(newSeed));
            ui.toast("Nuovo stile profilo generato!");
            host.getSyncController().pushAvatarAsync();
        });
        profileHeader.addView(avatarTv, new LinearLayout.LayoutParams(ui.dp(58), ui.dp(58)));

        LinearLayout nameCol = new LinearLayout(host);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        nameCol.setPadding(ui.dp(14), 0, 0, 0);

        final TextView fullNameTv = new TextView(host);
        fullNameTv.setText(prefs.getUserFullName());
        fullNameTv.setTextSize(17);
        fullNameTv.setTypeface(Typeface.DEFAULT_BOLD);
        fullNameTv.setTextColor(palette.textPrimary);
        nameCol.addView(fullNameTv);

        // L'e-mail compare nel profilo SOLO se la sincronizzazione remota è abilitata e collegata
        final boolean hasServer = prefs.isSyncFeatureEnabled() && prefs.isDiamdSyncAuthenticated();
        final TextView brandSubTv = new TextView(host);
        String savedEmail = hasServer ? prefs.getDiamdSyncEmail() : "";
        brandSubTv.setText(savedEmail.isEmpty()
                ? ("Brand attivo: " + prefs.getBrand())
                : (savedEmail + "\nBrand attivo: " + prefs.getBrand()));
        brandSubTv.setTextSize(13);
        brandSubTv.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bsLp.topMargin = ui.dp(2);
        nameCol.addView(brandSubTv, bsLp);

        profileHeader.addView(nameCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(profileHeader, phLp);

        LinearLayout fieldsRow = new LinearLayout(host);
        fieldsRow.setOrientation(LinearLayout.HORIZONTAL);
        fieldsRow.setBaselineAligned(false);
        LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frLp.topMargin = ui.dp(12);

        final EditText firstNameEt = ui.createStyledEditText("Nome (es. Mario)");
        firstNameEt.setText(prefs.getUserFirstName());
        LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        fnLp.rightMargin = ui.dp(6);
        fieldsRow.addView(firstNameEt, fnLp);

        final EditText lastNameEt = ui.createStyledEditText("Cognome (opzionale)");
        lastNameEt.setText(prefs.getUserLastName());
        LinearLayout.LayoutParams lnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lnLp.leftMargin = ui.dp(6);
        fieldsRow.addView(lastNameEt, lnLp);

        card.addView(fieldsRow, frLp);

        final EditText emailEt;
        if (hasServer) {
            emailEt = ui.createStyledEditText("E-mail account (es. mario@esempio.it)");
            emailEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            emailEt.setText(savedEmail);
            LinearLayout.LayoutParams emLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            emLp.topMargin = ui.dp(10);
            card.addView(emailEt, emLp);
        } else {
            emailEt = null;
        }

        Button saveProfileBtn = ui.createPrimaryButton("Salva profilo");
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.topMargin = ui.dp(10);
        saveProfileBtn.setOnClickListener(v -> {
            String f = firstNameEt.getText().toString().trim();
            String l = lastNameEt.getText().toString().trim();
            if (f.isEmpty()) {
                ui.toast("Inserisci almeno il nome");
                return;
            }
            String em = "";
            if (hasServer && emailEt != null) {
                em = emailEt.getText().toString().trim();
                if (em.isEmpty() || !em.contains("@")) {
                    ui.toast("Inserisci un indirizzo e-mail valido");
                    return;
                }
            }
            prefs.setUserFirstName(f);
            prefs.setUserLastName(l);
            if (hasServer) {
                prefs.setDiamdSyncEmail(em);
            }
            avatarTv.setText(prefs.getUserInitials());
            fullNameTv.setText(prefs.getUserFullName());
            brandSubTv.setText((!hasServer || em.isEmpty())
                    ? ("Brand attivo: " + prefs.getBrand())
                    : (em + "\nBrand attivo: " + prefs.getBrand()));
            AppLogger.ok("PROFILE", "Profilo utente aggiornato (" + prefs.getUserInitials() + ")");
            ui.toast("Profilo salvato");
            if (hasServer) {
                host.getSyncController().pushProfileAsync();
            }
        });
        card.addView(saveProfileBtn, spLp);

        View sep = ui.dividerView();
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1));
        sepLp.topMargin = ui.dp(16);
        sepLp.bottomMargin = ui.dp(12);
        card.addView(sep, sepLp);

        ui.populateBrandSelectorCard(card, () -> {
            host.getSyncController().pushProfileAsync();
            host.renderActiveTab();
        });
        return card;
    }

    // ==================== 2) IMPOSTAZIONI DI STILE ====================

    /** Costruisce la card espandibile "Impostazioni di Stile" contenente temi e 30 colori accento. */
    private SearchBlock buildStyleDropdownBlock() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout styleCard = ui.createCard();

        LinearLayout headerRow = new LinearLayout(host);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setClickable(true);
        headerRow.setFocusable(true);

        String themeLabel = friendlyThemeName(prefs.getTheme(), palette.isLight);
        LinearLayout titleWrap = ui.createSectionHeader(
                R.drawable.ic_palette,
                "Impostazioni di Stile",
                "Tema: " + themeLabel + "  •  30 colori",
                palette.secondaryContainer,
                palette.onSecondaryContainer);
        headerRow.addView(titleWrap, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView arrowTv = createChevronBadge(styleExpanded);
        headerRow.addView(arrowTv);

        styleCard.addView(headerRow);

        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(styleExpanded ? View.VISIBLE : View.GONE);

        View sep = ui.dividerView();
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1));
        sepLp.topMargin = ui.dp(12);
        sepLp.bottomMargin = ui.dp(10);
        body.addView(sep, sepLp);

        ui.populateThemeSelectorCard(body, () -> {
            host.getSyncController().pushProfileAsync();
            host.rebuildFullUi();
        });
        styleCard.addView(body);

        headerRow.setOnClickListener(v -> {
            styleExpanded = !styleExpanded;
            body.setVisibility(styleExpanded ? View.VISIBLE : View.GONE);
            arrowTv.setText(styleExpanded ? "▾" : "▸");
        });

        SearchBlock block = new SearchBlock(
                styleCard,
                "stile tema dark light auto purple orange celestial colore personalizzato aspetto");
        block.onExpand = () -> {
            body.setVisibility(View.VISIBLE);
            arrowTv.setText("▾");
        };
        block.onRestoreState = () -> {
            body.setVisibility(styleExpanded ? View.VISIBLE : View.GONE);
            arrowTv.setText(styleExpanded ? "▾" : "▸");
        };
        return block;
    }

    // ==================== 3) AUTORIZZAZIONI (SOLO NOTIFICHE) ====================

    /** Card dedicata esclusivamente alle autorizzazioni di sistema (Notifiche). */
    private LinearLayout buildPermissionsCard() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        boolean notifOn = host.areNotificationsEnabled();

        LinearLayout card = ui.createCard();
        card.addView(ui.createSectionHeader(
                R.drawable.ic_notifications,
                "Autorizzazioni",
                "Gestione delle notifiche dell'app",
                palette.primaryContainer,
                palette.onPrimaryContainer));

        LinearLayout notifRow = buildPermissionRow(
                R.drawable.ic_notifications,
                "Notifiche",
                notifOn ? "Attive" : "Disattivate",
                notifOn,
                notifOn ? "Gestisci" : "Attiva",
                v -> {
                    if (host.areNotificationsEnabled()) {
                        host.openAppNotificationSettings();
                    } else {
                        host.requestNotificationPermission(MainActivity.REQ_SETTINGS_NOTIFICATIONS);
                    }
                });
        LinearLayout.LayoutParams nrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nrLp.topMargin = ui.dp(12);
        card.addView(notifRow, nrLp);

        return card;
    }

    private LinearLayout buildPermissionRow(int iconRes, String title, String statusText,
                                            boolean granted, String actionLabel, View.OnClickListener onClick) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        row.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(16)));

        int green = Color.parseColor("#16A34A");
        android.widget.FrameLayout iconBadge = ui.createIconBadge(
                iconRes,
                granted ? ThemePalette.withAlpha(green, 34) : palette.secondaryContainer,
                granted ? green : palette.onSecondaryContainer,
                34, 18, 12);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(ui.dp(34), ui.dp(34));
        ibLp.rightMargin = ui.dp(10);
        row.addView(iconBadge, ibLp);

        LinearLayout textCol = new LinearLayout(host);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(host);
        titleTv.setText(title);
        titleTv.setTextSize(14);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(palette.textPrimary);
        textCol.addView(titleTv);

        TextView statusTv = new TextView(host);
        statusTv.setText(statusText);
        statusTv.setTextSize(12);
        statusTv.setTypeface(Typeface.DEFAULT_BOLD);
        statusTv.setTextColor(granted ? green : palette.danger);
        textCol.addView(statusTv);

        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button actionBtn = ui.createCompactActionButton(
                actionLabel,
                granted ? palette.secondaryContainer : palette.accent,
                granted ? palette.onSecondaryContainer : palette.accentText);
        actionBtn.setOnClickListener(onClick);
        row.addView(actionBtn);

        return row;
    }

    // ==================== 4) BACKUP E TRASFERIMENTO (.ZIP) ====================

    /** Widget principale per esportare o importare il pacchetto .zip completo (.conf + .xlsx + movimenti opzionali). */
    private LinearLayout buildBackupZipCard() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        int itemCount = host.getDb().getAllItems().size();
        int movCount = host.getDb().getDiffEventCount();

        LinearLayout card = ui.createCard();
        card.addView(ui.createSectionHeader(
                R.drawable.ic_backup,
                "Backup e Trasferimento",
                "Archivio unico .zip con impostazioni, stock (" + itemCount + " articoli) e movimenti (" + movCount + ")",
                palette.primaryContainer,
                palette.onPrimaryContainer));

        LinearLayout btnRow = new LinearLayout(host);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = ui.dp(12);

        Button importZipBtn = ui.createSecondaryButton("Ripristina");
        importZipBtn.setOnClickListener(v -> launchImportBackupZipPicker());

        Button exportZipBtn = ui.createPrimaryButton("Esporta");
        exportZipBtn.setOnClickListener(v -> showExportBackupZipDialog());

        ui.addTwoButtons(btnRow, importZipBtn, exportZipBtn);
        card.addView(btnRow, brLp);
        return card;
    }

    // ==================== 4) AGGIORNAMENTO APP (OTA) ====================

    private LinearLayout buildUpdateCard() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();
        UpdateController updater = host.getUpdateController();

        LinearLayout updateCard = ui.createCard();
        String verStr = "Installata: v" + AppUpdater.getInstalledVersionName(host)
                + " (build " + AppUpdater.getInstalledVersionCode(host) + ")";
        updateCard.addView(ui.createSectionHeader(
                R.drawable.ic_update,
                "Aggiornamento app",
                verStr,
                palette.secondaryContainer,
                palette.onSecondaryContainer));

        CheckBox autoCheckCb = new CheckBox(host);
        autoCheckCb.setText("Controlla automaticamente all'avvio");
        autoCheckCb.setTextColor(palette.textPrimary);
        autoCheckCb.setTextSize(13);
        autoCheckCb.setChecked(prefs.isAutoCheckUpdate());
        autoCheckCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        autoCheckCb.setOnCheckedChangeListener((buttonView, isChecked) -> prefs.setAutoCheckUpdate(isChecked));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = ui.dp(10);
        updateCard.addView(autoCheckCb, cbLp);

        Button checkUpdBtn = ui.createPrimaryButton(
                updater.isCheckingUpdate() ? "Controllo..." : "Controlla aggiornamenti");
        checkUpdBtn.setEnabled(!updater.isCheckingUpdate());
        checkUpdBtn.setOnClickListener(v -> updater.checkForAppUpdate(false));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = ui.dp(10);
        updateCard.addView(checkUpdBtn, btnLp);

        String lastStatus = updater.getLastUpdateStatus();
        if (!lastStatus.isEmpty()) {
            TextView updStatusTv = new TextView(host);
            updStatusTv.setText(lastStatus);
            updStatusTv.setTextSize(12);
            updStatusTv.setTextColor(palette.textSecondary);
            LinearLayout.LayoutParams usLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            usLp.topMargin = ui.dp(8);
            updateCard.addView(updStatusTv, usLp);
        }
        return updateCard;
    }

    // ==================== 4) IMPOSTAZIONI AVANZATE (RIQUADRI RICERCABILI) ====================

    /**
     * Costruisce la card espandibile "Impostazioni avanzate" (chiusa di default) che raccoglie
     * in 8 riquadri ricercabili singolarmente: Gemini API Key, DiamdSync, Configurazione (.conf),
     * Dati grezzi (CSV/Excel), Snapshot, Debug, File di log e Cheats.
     */
    private SearchBlock buildAdvancedDropdownBlock() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        StockDbHelper db = host.getDb();
        UiKit ui = host.ui();
        SnapshotDialogHelper snapshots = host.getSnapshotHelper();

        LinearLayout advCard = ui.createCard();

        LinearLayout headerRow = new LinearLayout(host);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setClickable(true);
        headerRow.setFocusable(true);

        boolean dbgOn = prefs.isDebugMode();
        boolean syncEnabled = prefs.isSyncFeatureEnabled();
        String advSubtitle;
        if (dbgOn) {
            advSubtitle = syncEnabled
                    ? "Debug Mode ATTIVA  •  Motore AI, Sync, Dati, Snapshot, Cheats e Log"
                    : "Debug Mode ATTIVA  •  Motore AI, URL OTA, Dati, Snapshot, Cheats e Log";
        } else {
            advSubtitle = "Motore AI (Gemini/Claude), URL OTA, Dati, Snapshot, Log e Cancella tutto";
        }
        LinearLayout advHead = ui.createSectionHeader(
                R.drawable.ic_tune,
                "Impostazioni avanzate",
                advSubtitle,
                dbgOn ? palette.dangerContainer : palette.primaryContainer,
                dbgOn ? palette.onDangerContainer : palette.onPrimaryContainer);
        headerRow.addView(advHead, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView arrowTv = createChevronBadge(advancedExpanded);
        headerRow.addView(arrowTv);

        advCard.addView(headerRow);

        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);

        View sep = ui.dividerView();
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1));
        sepLp.topMargin = ui.dp(12);
        sepLp.bottomMargin = ui.dp(10);
        body.addView(sep, sepLp);

        SearchBlock advBlock = new SearchBlock(advCard, "impostazioni avanzate");

        // --- Riquadro 1: Motore AI & API Key (esclusivo: Google Gemini OPPURE Anthropic Claude) ---
        boolean isClaude = prefs.isClaudeSelected();
        String providerName = prefs.getActiveAiProviderDisplayName();
        String existingApiKey = prefs.getActiveAiApiKey();

        LinearLayout apiBox = createSubBox(palette.border, 0);
        apiBox.addView(ui.createSubHeader(R.drawable.ic_key, "Motore AI & API Key",
                palette.primaryContainer, palette.onPrimaryContainer, palette.textPrimary));
        apiBox.addView(ui.sectionSubtitle(
                "Scegli un solo motore AI (non possono essere configurati entrambi contemporaneamente):"));

        LinearLayout providerRow = new LinearLayout(host);
        providerRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = ui.dp(8);

        TextView geminiChip = ui.createChipButton("Google Gemini", !isClaude);
        geminiChip.setOnClickListener(v -> {
            if (isClaude) {
                showSwitchAiProviderDialog(PrefsManager.AI_PROVIDER_GEMINI);
            }
        });
        LinearLayout.LayoutParams gcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        gcLp.rightMargin = ui.dp(8);
        providerRow.addView(geminiChip, gcLp);

        TextView claudeChip = ui.createChipButton("Anthropic Claude", isClaude);
        claudeChip.setOnClickListener(v -> {
            if (!isClaude) {
                showSwitchAiProviderDialog(PrefsManager.AI_PROVIDER_CLAUDE);
            }
        });
        providerRow.addView(claudeChip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        apiBox.addView(providerRow, prLp);

        String maskedStatus = existingApiKey.isEmpty()
                ? ("Stato (" + providerName + "): nessuna chiave salvata.")
                : ("Stato (" + providerName + "): salvata nel Keystore (" + SecretStore.maskForDisplay(existingApiKey) + ")"
                        + (prefs.isLastSecretWriteMemoryOnly() ? " — solo in memoria" : ""));
        String billingHint = isClaude
                ? "Richiede account e crediti API su Anthropic Console; costi e limiti sono gestiti esclusivamente da Anthropic."
                : "Gratuito fino ai limiti di quota Google AI Studio; oltre tali limiti si applica il tariffario Google.";
        TextView apiSub = ui.sectionSubtitle(maskedStatus + "\n" + billingHint);
        LinearLayout.LayoutParams asLp = (LinearLayout.LayoutParams) apiSub.getLayoutParams();
        asLp.topMargin = ui.dp(10);
        apiBox.addView(apiSub, asLp);

        TextView apiLink = new TextView(host);
        apiLink.setText(isClaude
                ? "Apri Anthropic Console (API Keys) ↗"
                : "Crea o gestisci la tua API Key su Google AI Studio ↗");
        apiLink.setTextSize(12.5f);
        apiLink.setTypeface(Typeface.DEFAULT_BOLD);
        apiLink.setTextColor(palette.accent);
        apiLink.setPaintFlags(apiLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        apiLink.setPadding(0, ui.dp(6), 0, ui.dp(4));
        final String consoleUrl = isClaude
                ? MainActivity.CLAUDE_CONSOLE_KEYS_URL
                : MainActivity.AI_STUDIO_KEYS_URL;
        apiLink.setOnClickListener(v -> ui.openExternalHttpsLink(consoleUrl));
        apiBox.addView(apiLink);

        final EditText apiInput = ui.createStyledEditText(existingApiKey.isEmpty()
                ? (isClaude ? "Incolla la tua Claude API Key (sk-ant-...)..." : "Incolla la tua API Key Gemini...")
                : ("Incolla una nuova API Key " + providerName + " per sostituirla..."));
        apiInput.setBackground(ThemePalette.roundedRect(palette.surface, palette.border, ui.dp(1), ui.dp(10)));
        apiInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams inpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inpLp.topMargin = ui.dp(8);
        apiBox.addView(apiInput, inpLp);

        LinearLayout apiBtnRow = new LinearLayout(host);
        apiBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams abrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abrLp.topMargin = ui.dp(10);

        Button clearKeyBtn = ui.createSecondaryButton("Rimuovi chiave");
        clearKeyBtn.setTextColor(existingApiKey.isEmpty() ? palette.textSecondary : palette.danger);
        clearKeyBtn.setEnabled(!existingApiKey.isEmpty());
        clearKeyBtn.setAlpha(existingApiKey.isEmpty() ? 0.5f : 1f);
        clearKeyBtn.setOnClickListener(v -> {
            prefs.clearActiveAiApiKey();
            AppLogger.i("SETTINGS", "API Key " + providerName + " rimossa dall'archivio sicuro");
            ui.toast("API Key rimossa");
            host.renderActiveTab();
        });

        Button saveKeyBtn = ui.createPrimaryButton("Salva API Key");
        saveKeyBtn.setOnClickListener(v -> {
            String entered = apiInput.getText().toString().trim();
            if (entered.isEmpty()) {
                ui.toast("Inserisci una chiave valida (o premi Rimuovi chiave per cancellarla).");
                return;
            }
            if (!prefs.isActiveAiPrivacyConsentAccepted()) {
                ui.toast("Accetta prima l'informativa privacy per " + providerName + " in Informazioni → Informativa Privacy.");
                return;
            }
            boolean savedEncrypted = prefs.setActiveAiApiKeySecure(entered);
            AppLogger.ok("SETTINGS", "API Key " + providerName + " aggiornata");
            if (!savedEncrypted) {
                ui.toast("Archivio sicuro non disponibile: chiave tenuta solo in memoria per questa sessione.");
            } else if (!isClaude && prefs.isSyncFeatureEnabled() && prefs.isDiamdSyncAuthenticated() && prefs.isSyncGeminiApiKeyEnabled()) {
                host.getSyncController().pushProfileAsync();
                ui.toast("API Key salvata e sincronizzata");
            } else {
                ui.toast("API Key " + providerName + " cifrata e salvata nel Keystore");
            }
            host.renderActiveTab();
        });

        ui.addTwoButtons(apiBtnRow, clearKeyBtn, saveKeyBtn);
        apiBox.addView(apiBtnRow, abrLp);
        body.addView(apiBox);
        advBlock.children.add(new SearchBlock(apiBox, "api key gemini claude anthropic google ai studio console motore chiave keystore"));

        // --- Riquadro 2: Sincronizzazione remota (nascosto graficamente finché disattivata) ---
        if (prefs.isSyncFeatureEnabled()) {
            LinearLayout syncBox = buildDiamdSyncSubBox();
            body.addView(syncBox);
            advBlock.children.add(new SearchBlock(
                    syncBox, "diamond sync system account server indirizzo email password accesso autentica login"));
        }

        // --- Riquadro OTA: URL sorgente aggiornamenti (spostato in Impostazioni avanzate) ---
        LinearLayout otaUrlBox = createSubBox(palette.border, 12);
        otaUrlBox.addView(ui.createSubHeader(R.drawable.ic_link, "URL Aggiornamenti (OTA)",
                palette.secondaryContainer, palette.onSecondaryContainer, palette.textPrimary));
        otaUrlBox.addView(ui.sectionSubtitle(
                "Indirizzo remoto del file version.json oppure endpoint GitHub Releases (/releases/latest):"));

        final EditText updateUrlInput = ui.createStyledEditText("https://.../version.json");
        updateUrlInput.setSingleLine(false);
        updateUrlInput.setMaxLines(3);
        updateUrlInput.setHorizontallyScrolling(false);
        updateUrlInput.setInputType(
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        updateUrlInput.setText(prefs.getUpdateUrl());
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.topMargin = ui.dp(10);
        otaUrlBox.addView(updateUrlInput, uLp);

        LinearLayout otaBtnRow = new LinearLayout(host);
        otaBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams otaRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        otaRowLp.topMargin = ui.dp(10);

        Button resetUrlBtn = ui.createOutlinedButton("Predefinito");
        resetUrlBtn.setOnClickListener(v -> {
            prefs.setUpdateUrl(PrefsManager.DEFAULT_UPDATE_URL);
            updateUrlInput.setText(PrefsManager.DEFAULT_UPDATE_URL);
            AppLogger.i("SETTINGS", "URL aggiornamenti OTA ripristinato al predefinito");
            ui.toast("URL OTA predefinito ripristinato");
        });

        Button saveUrlBtn = ui.createPrimaryButton("Salva URL");
        saveUrlBtn.setOnClickListener(v -> {
            String cleanUrl = updateUrlInput.getText().toString()
                    .replace("\n", "").replace("\r", "").trim();
            if (!prefs.setUpdateUrl(cleanUrl)) {
                updateUrlInput.setText(prefs.getUpdateUrl());
                ui.toast("URL non consentito: usa solo link HTTPS ufficiali GitHub della repository NamaStefano.");
                return;
            }
            updateUrlInput.setText(prefs.getUpdateUrl());
            AppLogger.ok("SETTINGS", "URL aggiornamenti salvato");
            ui.toast("URL aggiornamenti salvato");
        });

        ui.addTwoButtons(otaBtnRow, resetUrlBtn, saveUrlBtn);
        otaUrlBox.addView(otaBtnRow, otaRowLp);
        body.addView(otaUrlBox);
        advBlock.children.add(new SearchBlock(
                otaUrlBox, "ota update url version.json github releases server aggiornamento"));

        // --- Riquadro 3: Configurazione (.conf) ---
        LinearLayout confBox = createSubBox(palette.border, 12);
        confBox.addView(ui.createSubHeader(R.drawable.ic_description, "Impostazioni (.conf)",
                palette.primaryContainer, palette.onPrimaryContainer, palette.textPrimary));
        confBox.addView(ui.sectionSubtitle(
                "Trasferisci tutte le impostazioni (profilo, API Key, tema, brand e URL OTA) tramite file .conf."));

        LinearLayout confBtnRow = new LinearLayout(host);
        confBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams cbrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbrLp.topMargin = ui.dp(10);

        Button importConfBtn = ui.createSecondaryButton("Importa .conf");
        importConfBtn.setOnClickListener(v -> launchImportConfPicker());
        Button exportConfBtn = ui.createPrimaryButton("Esporta .conf");
        exportConfBtn.setOnClickListener(v -> showExportConfDialog());

        ui.addTwoButtons(confBtnRow, importConfBtn, exportConfBtn);
        confBox.addView(confBtnRow, cbrLp);
        body.addView(confBox);
        advBlock.children.add(new SearchBlock(confBox, "conf configurazione backup trasferisci impostazioni"));

        // --- Riquadro 4: Dati grezzi / Database locale (CSV / Excel) ---
        LinearLayout dbBox = createSubBox(palette.border, 12);
        dbBox.addView(ui.createSubHeader(R.drawable.ic_stock, "Dati grezzi (CSV / Excel)",
                palette.secondaryContainer, palette.onSecondaryContainer, palette.textPrimary));
        int totalRows = db.getAllItems().size();
        dbBox.addView(ui.sectionSubtitle(
                "Articoli salvati sul telefono: " + totalRows
                        + "\nEsporta o importa il database locale in formato .xlsx o .csv."));

        LinearLayout dbBtnRow = new LinearLayout(host);
        dbBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dbrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbrLp.topMargin = ui.dp(10);

        Button importDbBtn = ui.createSecondaryButton("Importa");
        importDbBtn.setOnClickListener(v -> launchImportPicker());
        Button exportDbBtn = ui.createPrimaryButton("Esporta");
        exportDbBtn.setOnClickListener(v -> showExportFormatDialog());

        ui.addTwoButtons(dbBtnRow, importDbBtn, exportDbBtn);
        dbBox.addView(dbBtnRow, dbrLp);
        body.addView(dbBox);
        advBlock.children.add(new SearchBlock(dbBox, "dati grezzi database csv excel xlsx importa esporta"));

        // --- Riquadro 5: Recupero (Snapshot) ---
        LinearLayout snapBox = createSubBox(palette.border, 12);
        snapBox.addView(ui.createSubHeader(R.drawable.ic_history, "Recupero (Snapshot)",
                palette.primaryContainer, palette.onPrimaryContainer, palette.textPrimary));
        int snapCount = db.getSnapshotCount();
        long snapBytes = db.getSnapshotsTotalBytes();
        String snapSizeStr = String.format(Locale.ITALY, "%.1f KB", snapBytes / 1024.0);
        snapBox.addView(ui.sectionSubtitle(
                "Snapshot salvati: " + snapCount + "  •  Spazio: " + snapSizeStr
                        + "\nConsulta le giacenze dei giorni passati o ripristina in caso di errore."));

        LinearLayout snapBtnRow = new LinearLayout(host);
        snapBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams sbrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbrLp.topMargin = ui.dp(10);

        Button viewSnapBtn = ui.createPrimaryButton("Vedi / Ripristina");
        viewSnapBtn.setOnClickListener(v -> snapshots.showSnapshotListDialog());

        Button clearSnapBtn = ui.createSecondaryButton("Svuota snapshot");
        clearSnapBtn.setTextColor(snapCount > 0 ? palette.danger : palette.textSecondary);
        clearSnapBtn.setEnabled(snapCount > 0);
        clearSnapBtn.setAlpha(snapCount > 0 ? 1f : 0.5f);
        clearSnapBtn.setOnClickListener(v -> snapshots.confirmClearAllSnapshots(snapCount));

        ui.addTwoButtons(snapBtnRow, viewSnapBtn, clearSnapBtn);
        snapBox.addView(snapBtnRow, sbrLp);
        body.addView(snapBox);
        advBlock.children.add(new SearchBlock(snapBox, "snapshot recupero storico ripristina backup"));

        // --- Riquadro 6: Modalità Debug (visibile solo quando sbloccata tenendo premuto "Diamond Stock IA" in Stock) ---
        if (prefs.isDebugMode()) {
            LinearLayout debugBox = createSubBox(palette.danger, 12);
            debugBox.addView(ui.createSubHeader(R.drawable.ic_debug, "Debug",
                    palette.dangerContainer, palette.onDangerContainer, palette.danger));

            CheckBox debugCb = new CheckBox(host);
            debugCb.setText("Modalità Debug");
            debugCb.setTextColor(palette.textPrimary);
            debugCb.setTextSize(13);
            debugCb.setTypeface(Typeface.DEFAULT_BOLD);
            debugCb.setChecked(prefs.isDebugMode());
            debugCb.setButtonTintList(ColorStateList.valueOf(palette.danger));
            debugCb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                prefs.setDebugMode(isChecked);
                AppLogger.i("DEBUG", "Modalità Debug " + (isChecked ? "ATTIVATA" : "DISATTIVATA"));
                ui.toast(isChecked ? "Modalità Debug attivata" : "Modalità Debug disattivata");
                host.onDebugModeChanged(isChecked);
            });
            LinearLayout.LayoutParams debugCbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            debugCbLp.topMargin = ui.dp(6);
            debugBox.addView(debugCb, debugCbLp);

            debugBox.addView(ui.sectionSubtitle(
                    "Mostra il nastro rosso DEBUG in alto a destra e sblocca scheda Debug, PDF AI e Unit Test (3 tocchi sul titolo)."));
            body.addView(debugBox);
            advBlock.children.add(new SearchBlock(debugBox, "debug modalita banner unit test"));
        }

        // --- Riquadro 7: File di log ---
        LinearLayout logBox = createSubBox(palette.border, 12);
        logBox.addView(ui.createSubHeader(R.drawable.ic_description, "File di log",
                palette.secondaryContainer, palette.onSecondaryContainer, palette.textPrimary));

        CheckBox logCb = new CheckBox(host);
        logCb.setText("Salva file di log sul telefono");
        logCb.setTextColor(palette.textPrimary);
        logCb.setTextSize(13);
        logCb.setChecked(prefs.isLoggingEnabled());
        logCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        logCb.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setLoggingEnabled(isChecked);
            AppLogger.setEnabled(isChecked);
            if (isChecked) {
                AppLogger.i("LOG", "Registrazione file di log riattivata");
            }
            ui.toast(isChecked ? "Registrazione log attivata" : "Registrazione log disattivata");
        });
        LinearLayout.LayoutParams logCbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        logCbLp.topMargin = ui.dp(6);
        logBox.addView(logCb, logCbLp);

        String logSize = String.format(Locale.ITALY, "%.1f KB", AppLogger.getLogSizeBytes() / 1024.0);
        logBox.addView(ui.sectionSubtitle(
                "Dimensione log (archivio interno privato, segreti oscurati): " + logSize));

        LinearLayout logBtnRow = new LinearLayout(host);
        logBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lbrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lbrLp.topMargin = ui.dp(10);

        Button viewLogBtn = ui.createSecondaryButton("Vedi log");
        viewLogBtn.setTextSize(13);
        viewLogBtn.setOnClickListener(v -> {
            String full = AppLogger.readAllLogs();
            ui.showRawTextDialog("File di log",
                    full.isEmpty() ? "(Nessun evento registrato)" : full, "DiamondStockLog");
        });

        Button exportLogBtn = ui.createPrimaryButton("Esporta .log");
        exportLogBtn.setTextSize(13);
        exportLogBtn.setOnClickListener(v -> launchExportLogPicker());

        ui.addTwoButtons(logBtnRow, viewLogBtn, exportLogBtn);
        logBox.addView(logBtnRow, lbrLp);

        Button clearLogBtn = ui.createSecondaryButton("Svuota file di log");
        clearLogBtn.setTextColor(palette.danger);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clLp.topMargin = ui.dp(8);
        clearLogBtn.setOnClickListener(v -> confirmClearLogs());
        logBox.addView(clearLogBtn, clLp);
        body.addView(logBox);
        advBlock.children.add(new SearchBlock(logBox, "log file registro errori esporta svuota"));

        // --- Riquadro 8: Cheats (visibile solo quando la Modalità Debug è attiva) ---
        if (prefs.isDebugMode()) {
            SearchBlock cheatsBlock = buildCheatsDropdownBlock();
            body.addView(cheatsBlock.view);
            advBlock.children.add(cheatsBlock);
        }

        // --- Riquadro 9: Cancella tutti i dati (reset completo con doppia conferma) ---
        LinearLayout wipeBox = createSubBox(palette.danger, 12);
        wipeBox.addView(ui.createSubHeader(R.drawable.ic_shield, "Cancella tutto",
                palette.dangerContainer, palette.onDangerContainer, palette.danger));
        wipeBox.addView(ui.sectionSubtitle(
                "Elimina definitivamente inventario, movimenti, snapshot, profilo, API Key dal Keystore, cache e log locali. I file già esportati sul dispositivo non vengono toccati."));

        Button wipeAllBtn = ui.createSecondaryButton("Cancella tutti i dati dell'app");
        wipeAllBtn.setTextColor(palette.danger);
        LinearLayout.LayoutParams waLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        waLp.topMargin = ui.dp(10);
        wipeAllBtn.setOnClickListener(v -> showWipeAllFirstConfirmDialog());
        wipeBox.addView(wipeAllBtn, waLp);
        body.addView(wipeBox);
        advBlock.children.add(new SearchBlock(wipeBox, "cancella tutto elimina reset fabbrica azzera dati segreti"));

        advCard.addView(body);

        headerRow.setOnClickListener(v -> {
            advancedExpanded = !advancedExpanded;
            body.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);
            arrowTv.setText(advancedExpanded ? "▾" : "▸");
        });

        advBlock.onExpand = () -> {
            body.setVisibility(View.VISIBLE);
            arrowTv.setText("▾");
        };
        advBlock.onRestoreState = () -> {
            body.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);
            arrowTv.setText(advancedExpanded ? "▾" : "▸");
        };

        return advBlock;
    }

    /**
     * Costruisce il riquadro "Diamond Sync System" dentro Impostazioni avanzate:
     * <ul>
     *   <li>se nessun account è ancora collegato, mostra solo il pulsante "+ Aggiungi server" che apre
     *       il dialog di accesso con test immediato;</li>
     *   <li>solo dopo test e accesso riusciti mostra la schermata completa con dettagli account,
     *       sincronizzazione manuale, cambio server e disconnessione.</li>
     * </ul>
     */
    private LinearLayout buildDiamdSyncSubBox() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();
        DiamondSyncController sync = host.getSyncController();

        boolean connected = prefs.isDiamdSyncAuthenticated();
        LinearLayout box = createSubBox(connected ? palette.accent : palette.border, 12);
        box.addView(ui.createSubHeader(R.drawable.ic_cloud_sync, "Diamond Sync System",
                palette.primaryContainer, palette.onPrimaryContainer, palette.textPrimary));

        if (!connected) {
            box.addView(ui.sectionSubtitle(
                    "Modalità solo locale. Collega un server Diamond Sync System per sincronizzare account, impostazioni dell'app, stock e snapshot tra più dispositivi."));

            Button addServerBtn = ui.createPrimaryButton("+ Aggiungi server");
            LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            asLp.topMargin = ui.dp(10);
            addServerBtn.setOnClickListener(v -> showAddServerDialog());
            box.addView(addServerBtn, asLp);
            return box;
        }

        // Schermata completa visibile SOLO dopo connessione verificata al server
        long rev = prefs.getDiamdSyncLastRevision();
        String statusLine = !sync.getLastSyncStatusText().isEmpty()
                ? sync.getLastSyncStatusText()
                : ("Account connesso: " + prefs.getDiamdSyncEmail()
                + (rev >= 0 ? ("  •  Revisione " + rev) : "  •  In attesa primo sync"));

        TextView statusTv = new TextView(host);
        statusTv.setText(statusLine);
        statusTv.setTextSize(12.5f);
        statusTv.setTypeface(Typeface.DEFAULT_BOLD);
        statusTv.setTextColor(palette.accent);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = ui.dp(6);
        box.addView(statusTv, stLp);

        box.addView(ui.sectionSubtitle(
                "Server: " + prefs.getDiamdSyncServer()
                        + "\nE-mail: " + prefs.getDiamdSyncEmail()));

        // Opzione separata per includere/escludere la Gemini API Key nella sincronizzazione server
        CheckBox syncApiKeyCb = new CheckBox(host);
        syncApiKeyCb.setText("Sincronizza anche la Gemini API Key");
        syncApiKeyCb.setTextColor(palette.textPrimary);
        syncApiKeyCb.setTextSize(13.5f);
        syncApiKeyCb.setTypeface(Typeface.DEFAULT_BOLD);
        syncApiKeyCb.setChecked(prefs.isSyncGeminiApiKeyEnabled());
        syncApiKeyCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        LinearLayout.LayoutParams sakLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sakLp.topMargin = ui.dp(10);
        syncApiKeyCb.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setSyncGeminiApiKeyEnabled(isChecked);
            AppLogger.i("SETTINGS", "Sync Gemini API Key su Diamond Sync System: " + (isChecked ? "ON" : "OFF"));
            sync.pushProfileAsync();
            ui.toast(isChecked
                    ? "Gemini API Key inclusa nella sincronizzazione server"
                    : "Gemini API Key esclusa dal server (resta solo locale)");
        });
        box.addView(syncApiKeyCb, sakLp);
        box.addView(ui.sectionSubtitle(
                "Opzionale: se attiva, salva e ripristina anche la tua chiave Google Gemini sull'account Diamond Sync System."));

        LinearLayout syncRow = new LinearLayout(host);
        syncRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = ui.dp(10);

        Button syncNowBtn = ui.createPrimaryButton(sync.isBusy() ? "Sync..." : "Sincronizza ora");
        syncNowBtn.setEnabled(!sync.isBusy());
        syncNowBtn.setOnClickListener(v -> sync.syncNow(false));

        Button editSrvBtn = ui.createSecondaryButton("Cambia server");
        editSrvBtn.setEnabled(!sync.isBusy());
        editSrvBtn.setOnClickListener(v -> showAddServerDialog());

        ui.addTwoButtons(syncRow, syncNowBtn, editSrvBtn);
        box.addView(syncRow, srLp);

        Button logoutBtn = ui.createSecondaryButton("Disconnetti (torna a solo locale)");
        logoutBtn.setTextColor(palette.danger);
        logoutBtn.setEnabled(!sync.isBusy());
        LinearLayout.LayoutParams loLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        loLp.topMargin = ui.dp(8);
        logoutBtn.setOnClickListener(v -> sync.disconnect(host::renderActiveTab));
        box.addView(logoutBtn, loLp);
        return box;
    }

    /**
     * Dialog "Aggiungi server Diamond Sync System": permette sia di accedere a un account esistente
     * sia di registrare un nuovo account direttamente dall'app ({@code POST /api/v1/auth/register}),
     * eseguendo subito il test live e sincronizzando profilo, impostazioni, stock e snapshot.
     */
    private void showAddServerDialog() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();
        DiamondSyncController sync = host.getSyncController();

        LinearLayout box = ui.createDialogContainer("Diamond Sync System");

        final boolean[] isRegisterMode = {false};

        LinearLayout modeRow = new LinearLayout(host);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrLp.bottomMargin = ui.dp(10);

        final TextView tabLogin = ui.createChipButton("Accedi", true);
        LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlLp.rightMargin = ui.dp(5);
        modeRow.addView(tabLogin, tlLp);

        final TextView tabRegister = ui.createChipButton("Registrati", false);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        trLp.leftMargin = ui.dp(5);
        modeRow.addView(tabRegister, trLp);
        box.addView(modeRow, mrLp);

        final TextView intro = new TextView(host);
        intro.setText("Accedi con indirizzo server, e-mail e password. Verrà eseguito subito il test di connessione.");
        intro.setTextColor(palette.textSecondary);
        intro.setTextSize(13);
        box.addView(intro);

        final EditText serverEt = ui.addLabeledField(box, "Indirizzo server", "https://sync.esempio.it");
        serverEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        serverEt.setText(prefs.getDiamdSyncServer());

        final EditText emailEt = ui.addLabeledField(box, "E-mail account", "mario@esempio.it");
        emailEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailEt.setText(prefs.getDiamdSyncEmail());

        final EditText passEt = ui.addLabeledField(box, "Password", "••••••••");
        passEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        passEt.setText(prefs.getDiamdSyncPassword());

        final LinearLayout confirmPassWrap = new LinearLayout(host);
        confirmPassWrap.setOrientation(LinearLayout.VERTICAL);
        confirmPassWrap.setVisibility(View.GONE);
        final EditText confirmPassEt = ui.addLabeledField(confirmPassWrap, "Conferma password", "Ripeti la password");
        confirmPassEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(confirmPassWrap);

        LinearLayout helperRow = new LinearLayout(host);
        helperRow.setOrientation(LinearLayout.HORIZONTAL);
        helperRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrLp.topMargin = ui.dp(8);

        final boolean[] passVisible = {false};
        TextView togglePass = new TextView(host);
        togglePass.setText("Mostra password");
        togglePass.setTextSize(12.5f);
        togglePass.setTypeface(Typeface.DEFAULT_BOLD);
        togglePass.setTextColor(palette.textSecondary);
        togglePass.setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5));
        togglePass.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(12)));
        togglePass.setOnClickListener(v -> {
            passVisible[0] = !passVisible[0];
            int t = passVisible[0]
                    ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
                    : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            passEt.setInputType(t);
            confirmPassEt.setInputType(t);
            passEt.setSelection(passEt.getText().length());
            togglePass.setText(passVisible[0] ? "Nascondi password" : "Mostra password");
        });
        helperRow.addView(togglePass);
        box.addView(helperRow, hrLp);

        CheckBox dialogSyncApiCb = new CheckBox(host);
        dialogSyncApiCb.setText("Sincronizza anche la Gemini API Key");
        dialogSyncApiCb.setTextColor(palette.textPrimary);
        dialogSyncApiCb.setTextSize(13);
        dialogSyncApiCb.setChecked(prefs.isSyncGeminiApiKeyEnabled());
        dialogSyncApiCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        LinearLayout.LayoutParams dsaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dsaLp.topMargin = ui.dp(10);
        box.addView(dialogSyncApiCb, dsaLp);

        final TextView liveStatusTv = new TextView(host);
        liveStatusTv.setTextSize(12.5f);
        liveStatusTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lsLp.topMargin = ui.dp(10);
        box.addView(liveStatusTv, lsLp);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        final Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        final Button testConnectBtn = ui.createPrimaryButton("Testa e accedi");

        Runnable updateModeUi = () -> {
            boolean reg = isRegisterMode[0];
            tabLogin.setBackground(ThemePalette.roundedRect(
                    !reg ? palette.accent : palette.surfaceAlt,
                    !reg ? palette.accent : palette.border, ui.dp(1), ui.dp(16)));
            tabLogin.setTextColor(!reg ? palette.accentText : palette.textPrimary);
            tabRegister.setBackground(ThemePalette.roundedRect(
                    reg ? palette.accent : palette.surfaceAlt,
                    reg ? palette.accent : palette.border, ui.dp(1), ui.dp(16)));
            tabRegister.setTextColor(reg ? palette.accentText : palette.textPrimary);

            confirmPassWrap.setVisibility(reg ? View.VISIBLE : View.GONE);
            passEt.setHint(reg ? "Scegli una password (min. 8 caratteri)" : "••••••••");
            intro.setText(reg
                    ? "Crea un nuovo account Diamond Sync System direttamente dall'app: invierà subito profilo, impostazioni, stock e snapshot al server."
                    : "Accedi con indirizzo server, e-mail e password. Verrà eseguito subito il test di connessione.");
            testConnectBtn.setText(reg ? "Registrati e sincronizza" : "Testa e accedi");
            if (reg && !prefs.getApiKey().isEmpty()) {
                dialogSyncApiCb.setChecked(true);
            }
            liveStatusTv.setVisibility(View.GONE);
        };
        tabLogin.setOnClickListener(v -> {
            if (isRegisterMode[0]) {
                isRegisterMode[0] = false;
                updateModeUi.run();
            }
        });
        tabRegister.setOnClickListener(v -> {
            if (!isRegisterMode[0]) {
                isRegisterMode[0] = true;
                updateModeUi.run();
            }
        });

        testConnectBtn.setOnClickListener(v -> {
            boolean reg = isRegisterMode[0];
            String srv = serverEt.getText().toString().trim();
            String email = emailEt.getText().toString().trim();
            String pass = passEt.getText().toString();
            if (reg) {
                if (!DiamondSyncController.isValidEmailFormat(email)) {
                    ui.toast("Inserisci un'e-mail valida (es. mario@esempio.it).");
                    return;
                }
                if (pass.length() < 8) {
                    ui.toast("La password deve contenere almeno 8 caratteri.");
                    return;
                }
                if (!pass.equals(confirmPassEt.getText().toString())) {
                    ui.toast("Le due password non coincidono.");
                    return;
                }
            }

            testConnectBtn.setEnabled(false);
            cancelBtn.setEnabled(false);
            testConnectBtn.setText(reg ? "Registrazione..." : "Test...");
            liveStatusTv.setVisibility(View.VISIBLE);
            liveStatusTv.setTextColor(palette.accent);

            final boolean userRequestedApiSync = dialogSyncApiCb.isChecked();
            prefs.setSyncGeminiApiKeyEnabled(userRequestedApiSync);

            DiamondSyncController.ConnectCallback cb = new DiamondSyncController.ConnectCallback() {
                @Override
                public void onStatus(String message) {
                    liveStatusTv.setTextColor(palette.accent);
                    liveStatusTv.setText(message);
                }

                @Override
                public void onSuccess(String summary) {
                    dialog.dismiss();
                    if (userRequestedApiSync) {
                        prefs.setSyncGeminiApiKeyEnabled(true);
                    }
                    ui.toast(reg ? summary : "Account Diamond Sync System collegato!");
                    host.rebuildFullUi();
                    if (!reg) {
                        if (userRequestedApiSync && !prefs.getApiKey().isEmpty()) {
                            sync.pushProfileAsync();
                        }
                        sync.syncNow(false);
                    }
                }

                @Override
                public void onError(String errorMessage) {
                    testConnectBtn.setEnabled(true);
                    cancelBtn.setEnabled(true);
                    testConnectBtn.setText(reg ? "Registrati e sincronizza" : "Testa e accedi");
                    liveStatusTv.setTextColor(palette.danger);
                    liveStatusTv.setText((reg ? "Registrazione fallita: " : "Test fallito: ") + errorMessage);
                }
            };

            if (reg) {
                sync.registerAndConnect(srv, email, pass, userRequestedApiSync, cb);
            } else {
                sync.testAndConnect(srv, email, pass, false, cb);
            }
        });

        ui.addTwoButtons(btnRow, cancelBtn, testConnectBtn);
        box.addView(btnRow);
    }

    /** Crea un riquadro interno arrotondato Material 3 ({@code 20dp}) per le sotto-sezioni avanzate. */
    private LinearLayout createSubBox(int borderColor, int topMarginDp) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        boolean highlightBorder = (borderColor != palette.border);
        box.setBackground(ThemePalette.roundedRect(
                palette.surfaceAlt,
                highlightBorder ? borderColor : Color.TRANSPARENT,
                highlightBorder ? ui.dp(1) : 0,
                ui.dp(20)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(topMarginDp);
        box.setLayoutParams(lp);
        return box;
    }

    private TextView subBoxTitle(String text, int color) {
        TextView tv = new TextView(host);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(color);
        return tv;
    }

    /**
     * Costruisce la sotto-sezione espandibile "Cheats" dentro le Impostazioni avanzate
     * per attivare opzioni extra (come lo sblocco del caricamento PDF nella sezione AI).
     */
    private SearchBlock buildCheatsDropdownBlock() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout cheatsBox = createSubBox(palette.border, 12);

        LinearLayout headerRow = new LinearLayout(host);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setClickable(true);
        headerRow.setFocusable(true);

        LinearLayout badgeWrap = new LinearLayout(host);
        badgeWrap.setOrientation(LinearLayout.HORIZONTAL);
        badgeWrap.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.FrameLayout cheatBadge = ui.createIconBadge(
                R.drawable.ic_ai, palette.primaryContainer, palette.onPrimaryContainer, 30, 16, 10);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(ui.dp(30), ui.dp(30));
        cbLp.rightMargin = ui.dp(10);
        badgeWrap.addView(cheatBadge, cbLp);

        LinearLayout titleCol = new LinearLayout(host);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(subBoxTitle("Cheats", palette.textPrimary));

        final TextView subTv = new TextView(host);
        Runnable refreshCheatsSub = () -> {
            if (prefs.isCheatPdfEnabled()) {
                subTv.setText("Caricamento PDF sbloccato nella sezione AI");
                subTv.setTextColor(palette.accent);
            } else {
                subTv.setText("Sblocchi extra e funzioni nascoste");
                subTv.setTextColor(palette.textSecondary);
            }
        };
        subTv.setTextSize(12);
        refreshCheatsSub.run();
        titleCol.addView(subTv);
        badgeWrap.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        headerRow.addView(badgeWrap, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView arrowTv = createChevronBadge(cheatsExpanded);
        headerRow.addView(arrowTv);

        cheatsBox.addView(headerRow);

        final LinearLayout cheatsBody = new LinearLayout(host);
        cheatsBody.setOrientation(LinearLayout.VERTICAL);
        cheatsBody.setVisibility(cheatsExpanded ? View.VISIBLE : View.GONE);

        View sep = ui.dividerView();
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1));
        sepLp.topMargin = ui.dp(10);
        sepLp.bottomMargin = ui.dp(8);
        cheatsBody.addView(sep, sepLp);

        CheckBox cheatPdfCb = new CheckBox(host);
        cheatPdfCb.setText("Abilita caricamento PDF (sezione AI)");
        cheatPdfCb.setTextColor(palette.textPrimary);
        cheatPdfCb.setTextSize(13);
        cheatPdfCb.setTypeface(Typeface.DEFAULT_BOLD);
        cheatPdfCb.setChecked(prefs.isCheatPdfEnabled());
        cheatPdfCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        cheatPdfCb.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setCheatPdfEnabled(isChecked);
            AppLogger.i("CHEATS", "Caricamento PDF sezione AI " + (isChecked ? "ATTIVATO" : "DISATTIVATO"));
            refreshCheatsSub.run();
            ui.toast(isChecked ? "Opzione PDF sbloccata nella sezione AI" : "Opzione PDF nascosta nella sezione AI");
        });
        cheatsBody.addView(cheatPdfCb);

        cheatsBody.addView(ui.sectionSubtitle(
                "Mostra il pulsante PDF nella sezione AI (visibile automaticamente anche quando la Modalità Debug è attiva)."));

        cheatsBox.addView(cheatsBody);

        headerRow.setOnClickListener(v -> {
            cheatsExpanded = !cheatsExpanded;
            cheatsBody.setVisibility(cheatsExpanded ? View.VISIBLE : View.GONE);
            arrowTv.setText(cheatsExpanded ? "▾" : "▸");
        });

        SearchBlock block = new SearchBlock(cheatsBox, "cheats pdf sblocco nascosto ai");
        block.onExpand = () -> {
            cheatsBody.setVisibility(View.VISIBLE);
            arrowTv.setText("▾");
        };
        block.onRestoreState = () -> {
            cheatsBody.setVisibility(cheatsExpanded ? View.VISIBLE : View.GONE);
            arrowTv.setText(cheatsExpanded ? "▾" : "▸");
        };
        return block;
    }

    // ==================== 5) INFORMAZIONI, LICENZA APACHE 2.0 & INFORMATIVA PRIVACY ====================

    /** Costruisce la card Informazioni con versione, licenza Apache 2.0 e accesso dedicato all'Informativa Privacy. */
    private LinearLayout buildInfoCard() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        LinearLayout card = ui.createCard();
        card.addView(ui.createSectionHeader(
                R.drawable.ic_info,
                "Informazioni",
                "NamaStefano v" + AppUpdater.getInstalledVersionName(host)
                        + " (build " + AppUpdater.getInstalledVersionCode(host) + ")  •  Apache 2.0 & Privacy",
                palette.secondaryContainer,
                palette.onSecondaryContainer));

        LinearLayout btnRow = new LinearLayout(host);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(12);

        Button infoBtn = ui.createSecondaryButton("Info & Licenza");
        infoBtn.setOnClickListener(v -> showAppInfoDialog());

        Button privacyBtn = ui.createPrimaryButton("Informativa Privacy");
        privacyBtn.setOnClickListener(v -> showPrivacyPolicyDialog());

        ui.addTwoButtons(btnRow, infoBtn, privacyBtn);
        card.addView(btnRow, lp);
        return card;
    }

    /**
     * Dialog di cambio motore AI (mutualmente esclusivo tra Google Gemini e Anthropic Claude):
     * avvisa che la chiave precedente verrà rimossa dal Keystore e richiede l'accettazione della
     * clausola privacy specifica del nuovo provider se non ancora accettata.
     */
    private void showSwitchAiProviderDialog(String targetProvider) {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();
        boolean toClaude = PrefsManager.AI_PROVIDER_CLAUDE.equalsIgnoreCase(targetProvider);
        String targetName = toClaude ? "Anthropic Claude" : "Google Gemini";
        String currentName = prefs.getActiveAiProviderDisplayName();
        boolean needsConsent = !prefs.isPrivacyConsentAcceptedFor(targetProvider);

        LinearLayout box = ui.createDialogContainer("Passa a " + targetName);

        ScrollView scroll = new ScrollView(host);
        LinearLayout content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView warn = new TextView(host);
        warn.setText("Non è possibile impostare entrambi i motori AI contemporaneamente.\n"
                + "Passando a " + targetName + ", l'eventuale API Key di " + currentName
                + " verrà rimossa dall'Android Keystore.");
        warn.setTextColor(palette.textSecondary);
        warn.setTextSize(13);
        warn.setLineSpacing(ui.dp(2), 1f);
        content.addView(warn);

        TextView clauseHead = new TextView(host);
        clauseHead.setText(toClaude
                ? "Informativa Privacy & Costi Anthropic Claude"
                : "Informativa Privacy & Limiti Google Gemini");
        clauseHead.setTextSize(13.5f);
        clauseHead.setTypeface(Typeface.DEFAULT_BOLD);
        clauseHead.setTextColor(palette.textPrimary);
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chLp.topMargin = ui.dp(12);
        content.addView(clauseHead, chLp);

        TextView clauseBody = new TextView(host);
        clauseBody.setText(toClaude
                ? "• Le foto e i documenti analizzati vengono inviati direttamente alle API di Anthropic Claude (api.anthropic.com) tramite la tua API Key personale, senza server intermedi.\n"
                        + "• La chiave è cifrata nell'Android Keystore.\n"
                        + "• L'uso delle API Claude richiede crediti configurati su Anthropic Console: tutti i costi sono imposti esclusivamente da Anthropic e non da questa app."
                : "• Le foto e i documenti analizzati vengono inviati direttamente alle API di Google Gemini tramite la tua API Key personale, senza server intermedi.\n"
                        + "• La chiave è cifrata nell'Android Keystore.\n"
                        + "• Il servizio è gratuito fino ai limiti di quota di Google AI Studio; oltre tali limiti si applica esclusivamente il tariffario Google.");
        clauseBody.setTextColor(palette.textSecondary);
        clauseBody.setTextSize(12.5f);
        clauseBody.setLineSpacing(ui.dp(2), 1f);
        LinearLayout.LayoutParams cbBodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbBodyLp.topMargin = ui.dp(4);
        content.addView(clauseBody, cbBodyLp);

        TextView consoleLink = new TextView(host);
        consoleLink.setText(toClaude
                ? "Apri Anthropic Console (API Keys) ↗"
                : "Apri Google AI Studio (API Keys) ↗");
        consoleLink.setTextSize(12.5f);
        consoleLink.setTypeface(Typeface.DEFAULT_BOLD);
        consoleLink.setTextColor(palette.accent);
        consoleLink.setPaintFlags(consoleLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        consoleLink.setPadding(0, ui.dp(8), 0, ui.dp(4));
        consoleLink.setOnClickListener(v -> ui.openExternalHttpsLink(
                toClaude ? MainActivity.CLAUDE_CONSOLE_KEYS_URL : MainActivity.AI_STUDIO_KEYS_URL));
        content.addView(consoleLink);

        final CheckBox consentCb = new CheckBox(host);
        if (needsConsent) {
            consentCb.setText(toClaude
                    ? "Ho letto e accetto l'informativa sulla privacy di Anthropic Claude e i costi/tariffe imposti da Anthropic."
                    : "Ho letto e accetto l'informativa sulla privacy di Google Gemini e i limiti/tariffe imposti da Google.");
            consentCb.setTextColor(palette.textPrimary);
            consentCb.setTextSize(12.5f);
            consentCb.setTypeface(Typeface.DEFAULT_BOLD);
            consentCb.setChecked(false);
            consentCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.topMargin = ui.dp(10);
            content.addView(consentCb, cLp);
        }

        scroll.addView(content);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button confirmBtn = ui.createPrimaryButton("Usa " + (toClaude ? "Claude" : "Gemini"));
        confirmBtn.setOnClickListener(v -> {
            if (needsConsent && !consentCb.isChecked()) {
                ui.toast("Spunta la casella per accettare l'informativa privacy di " + targetName + ".");
                return;
            }
            if (needsConsent) {
                prefs.setPrivacyConsentAcceptedFor(targetProvider, true);
            }
            prefs.switchAiProvider(targetProvider);
            AppLogger.i("SETTINGS", "Motore AI cambiato in: " + targetName);
            dialog.dismiss();
            ui.toast("Motore AI impostato su " + targetName);
            host.renderActiveTab();
        });
        ui.addTwoButtons(btnRow, cancelBtn, confirmBtn);
        box.addView(btnRow);
    }

    /**
     * Mostra il dialog completo dell'**Informativa sulla Privacy**, con i termini dedicati a
     * Google Gemini e Anthropic Claude, la gestione/revoca del consenso attivo (con data) e
     * l'opzione di protezione schermata ({@code FLAG_SECURE}).
     */
    private void showPrivacyPolicyDialog() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        boolean isClaude = prefs.isClaudeSelected();
        String activeProviderName = prefs.getActiveAiProviderDisplayName();
        boolean activeConsent = prefs.isActiveAiPrivacyConsentAccepted();
        long activeTs = prefs.getActiveAiPrivacyConsentTimestamp();
        String consentLabel;
        if (!activeConsent) {
            consentLabel = "Revocato — nessuna richiesta verrà inviata a " + activeProviderName;
        } else if (activeTs > 0L) {
            consentLabel = "Accettato il "
                    + new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY).format(new Date(activeTs));
        } else {
            consentLabel = "Accettato";
        }

        LinearLayout box = ui.createDialogContainer("Informativa sulla Privacy");

        ScrollView scroll = new ScrollView(host);
        LinearLayout content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView intro = new TextView(host);
        intro.setText("Archiviazione locale e sicurezza:\n"
                + "• La API Key del motore AI scelto è cifrata con AES-256-GCM nell'Android Keystore.\n"
                + "• Inventario, movimenti, snapshot e preferenze restano nella cartella privata del dispositivo (non cifrata dall'app ed esclusa dai backup cloud e dai trasferimenti automatici Android).\n"
                + "• Foto e documenti vengono selezionati tramite il selettore sicuro di sistema Android senza permessi permanenti sulla galleria.\n\n"
                + "Google Gemini (se selezionato):\n"
                + "• Le immagini/documenti scelti sono inviati direttamente via HTTPS alle API Google Gemini tramite la tua API Key personale, senza server intermedi.\n"
                + "• Il servizio è gratuito entro i limiti Google AI Studio; oltre tali limiti si applica il tariffario Google.\n\n"
                + "Anthropic Claude (se selezionato):\n"
                + "• Le immagini/documenti scelti sono inviati direttamente via HTTPS alle API Anthropic (api.anthropic.com) tramite la tua API Key personale, senza server intermedi.\n"
                + "• L'uso delle API Claude richiede crediti configurati su Anthropic Console: costi e limiti sono stabiliti esclusivamente da Anthropic.");
        intro.setTextColor(palette.textSecondary);
        intro.setTextSize(12.5f);
        intro.setLineSpacing(ui.dp(2), 1f);
        content.addView(intro);

        // Link diretti alle console dei due provider
        LinearLayout linksRow = new LinearLayout(host);
        linksRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = ui.dp(10);

        TextView gemLink = new TextView(host);
        gemLink.setText("Google AI Studio ↗");
        gemLink.setTextSize(12);
        gemLink.setTypeface(Typeface.DEFAULT_BOLD);
        gemLink.setTextColor(palette.accent);
        gemLink.setPaintFlags(gemLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        gemLink.setOnClickListener(v -> ui.openExternalHttpsLink(MainActivity.AI_STUDIO_KEYS_URL));
        linksRow.addView(gemLink, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView claudeLink = new TextView(host);
        claudeLink.setText("Anthropic Console ↗");
        claudeLink.setTextSize(12);
        claudeLink.setTypeface(Typeface.DEFAULT_BOLD);
        claudeLink.setTextColor(palette.accent);
        claudeLink.setPaintFlags(claudeLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        claudeLink.setGravity(Gravity.END);
        claudeLink.setOnClickListener(v -> ui.openExternalHttpsLink(MainActivity.CLAUDE_CONSOLE_KEYS_URL));
        linksRow.addView(claudeLink, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(linksRow, lrLp);

        // Stato e gestione del consenso per il motore AI attivo
        LinearLayout consentBox = createSubBox(palette.border, 12);
        TextView cTitle = new TextView(host);
        cTitle.setText("Consenso attivo (" + activeProviderName + ")");
        cTitle.setTextSize(13);
        cTitle.setTypeface(Typeface.DEFAULT_BOLD);
        cTitle.setTextColor(palette.textPrimary);
        consentBox.addView(cTitle);

        TextView cStatus = new TextView(host);
        cStatus.setText(consentLabel);
        cStatus.setTextSize(12);
        cStatus.setTextColor(activeConsent ? Color.parseColor("#16A34A") : palette.danger);
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        csLp.topMargin = ui.dp(3);
        consentBox.addView(cStatus, csLp);

        // Toggle protezione schermata (FLAG_SECURE)
        CheckBox screenSecCb = new CheckBox(host);
        screenSecCb.setText("Proteggi schermata e app recenti");
        screenSecCb.setTextColor(palette.textPrimary);
        screenSecCb.setTextSize(12.5f);
        screenSecCb.setTypeface(Typeface.DEFAULT_BOLD);
        screenSecCb.setChecked(prefs.isScreenSecurityEnabled());
        screenSecCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        screenSecCb.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setScreenSecurityEnabled(isChecked);
            host.applyScreenSecurity();
            AppLogger.i("PRIVACY", "Protezione schermata FLAG_SECURE: " + (isChecked ? "ON" : "OFF"));
            ui.toast(isChecked ? "Anteprima app recenti e screenshot bloccati" : "Protezione schermata disattivata");
        });
        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ssLp.topMargin = ui.dp(10);
        content.addView(consentBox);
        content.addView(screenSecCb, ssLp);

        TextView ssHint = ui.sectionSubtitle("Nasconde l'anteprima nelle app recenti e impedisce gli screenshot dell'app.");
        content.addView(ssHint);

        scroll.addView(content);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(360)));

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button toggleConsentBtn = ui.createSecondaryButton(activeConsent ? "Revoca consenso" : "Accetta consenso");
        toggleConsentBtn.setTextColor(activeConsent ? palette.danger : palette.accent);
        toggleConsentBtn.setOnClickListener(v -> {
            boolean next = !prefs.isActiveAiPrivacyConsentAccepted();
            prefs.setActiveAiPrivacyConsentAccepted(next);
            AppLogger.i("PRIVACY", "Consenso " + activeProviderName + ": " + (next ? "ACCETTATO" : "REVOCATO"));
            dialog.dismiss();
            ui.toast(next
                    ? ("Consenso " + activeProviderName + " attivo.")
                    : ("Consenso revocato: nessuna richiesta verrà inviata a " + activeProviderName + "."));
        });

        Button closeBtn = ui.createPrimaryButton("Chiudi");
        closeBtn.setOnClickListener(v -> dialog.dismiss());

        ui.addTwoButtons(btnRow, toggleConsentBtn, closeBtn);
        box.addView(btnRow);
    }

    /** Crea una freccia circolare discreta per le sezioni espandibili. */
    private TextView createChevronBadge(boolean expanded) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        TextView arrow = new TextView(host);
        arrow.setText(expanded ? "▾" : "▸");
        arrow.setTextSize(16);
        arrow.setTypeface(Typeface.DEFAULT_BOLD);
        arrow.setTextColor(palette.textSecondary);
        arrow.setGravity(Gravity.CENTER);
        arrow.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(14)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28));
        lp.leftMargin = ui.dp(8);
        arrow.setLayoutParams(lp);
        return arrow;
    }

    /** Converte la chiave interna del tema in un'etichetta leggibile in italiano. */
    private String friendlyThemeName(String key, boolean isLight) {
        if (PrefsManager.THEME_AUTO.equals(key)) return "Predefinito (" + (isLight ? "Chiaro" : "Scuro") + ")";
        if (PrefsManager.THEME_DARK.equals(key)) return "Dark Mode";
        if (PrefsManager.THEME_LIGHT.equals(key)) return "Light Mode";
        if (PrefsManager.THEME_PURPLE.equals(key)) return "Purple Mode";
        if (PrefsManager.THEME_ORANGE.equals(key)) return "Orange Mode";
        if (PrefsManager.THEME_CELESTIAL.equals(key)) return "Celestial Mode";
        if (PrefsManager.THEME_DARK_CUSTOM.equals(key)) return "Dark + Colore";
        if (PrefsManager.THEME_LIGHT_CUSTOM.equals(key)) return "Light + Colore";
        return key;
    }

    /** Mostra il dialog Info con versione, autore, nota privacy Gemini e licenza Apache 2.0. */
    private void showAppInfoDialog() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Info su NamaStefano");

        String infoText = "App: NamaStefano (Diamond Stock IA)\n"
                + "Versione: v" + AppUpdater.getInstalledVersionName(host)
                + " (build " + AppUpdater.getInstalledVersionCode(host) + ")\n"
                + "Creato da: Shining.126 - Luis Stefano Pislaru\n"
                + "Licenza: Apache License 2.0\n"
                + "Motore AI attivo: " + host.getPrefs().getActiveAiProviderDisplayName() + "\n\n"
                + "Per leggere l'informativa completa sul trattamento dei dati (Google Gemini e Anthropic Claude), "
                + "gestire o revocare il consenso e attivare la protezione schermata, usa il pulsante 'Informativa Privacy'.";

        TextView msg = new TextView(host);
        msg.setText(infoText);
        msg.setTextColor(palette.textSecondary);
        msg.setTextSize(13);
        msg.setLineSpacing(ui.dp(2), 1f);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button licenseBtn = ui.createSecondaryButton("Licenza Apache 2.0");
        licenseBtn.setOnClickListener(v -> ui.showRawTextDialog(
                "Apache License 2.0", APACHE_2_0_TEXT, "ApacheLicense2"));

        Button closeBtn = ui.createPrimaryButton("Chiudi");
        closeBtn.setOnClickListener(v -> dialog.dismiss());

        ui.addTwoButtons(btnRow, licenseBtn, closeBtn);
        box.addView(btnRow);
    }

    private static final String APACHE_2_0_TEXT =
            "Apache License\n"
                    + "Version 2.0, January 2004\n"
                    + "http://www.apache.org/licenses/\n\n"
                    + "Copyright 2026 Shining.126 - Luis Stefano Pislaru\n\n"
                    + "Licensed under the Apache License, Version 2.0 (the \"License\");\n"
                    + "you may not use this file except in compliance with the License.\n"
                    + "You may obtain a copy of the License at:\n\n"
                    + "    http://www.apache.org/licenses/LICENSE-2.0\n\n"
                    + "Unless required by applicable law or agreed to in writing, software\n"
                    + "distributed under the License is distributed on an \"AS IS\" BASIS,\n"
                    + "WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.\n"
                    + "See the License for the specific language governing permissions and\n"
                    + "limitations under the License.\n\n"
                    + "Sintesi dei termini principali:\n"
                    + "• Consentiti uso commerciale, modifica, distribuzione e uso privato.\n"
                    + "• Obbligo di mantenere l'avviso di copyright, la licenza e indicare eventuali modifiche.\n"
                    + "• Include concessione di brevetto; software fornito 'così com'è' senza garanzie.";

    // ==================== PICKER & HANDLER I/O ====================

    /** Apre il picker SAF di sistema per salvare il file di log corrente con timestamp nel nome. */
    public void launchExportLogPicker() {
        String date = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "DiamondStock_" + date + ".log");
        host.startActivityForResult(intent, MainActivity.REQ_EXPORT_LOG);
    }

    /** Scrive in background tutti i log accumulati nell'URI scelto dall'utente. */
    public void handleExportLogs(Uri uri) {
        final String logs = AppLogger.readAllLogs();
        host.getExecutor().execute(() -> {
            try (OutputStream os = host.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new Exception("Impossibile scrivere il file .log");
                String content = logs.isEmpty() ? "(Log vuoto)\n" : logs;
                os.write(content.getBytes(StandardCharsets.UTF_8));
                os.flush();
                AppLogger.ok("LOG", "File di log esportato dall'utente");
                host.getMainHandler().post(() -> host.ui().toast("File di log esportato!"));
            } catch (Exception e) {
                AppLogger.e("LOG", "Errore esportazione file di log", e);
                host.getMainHandler().post(() -> host.ui().toast("Errore export log: " + e.getMessage()));
            }
        });
    }

    /** Chiede conferma prima di cancellare i file di log salvati sul telefono. */
    public void confirmClearLogs() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Svuota file di log");
        TextView msg = new TextView(host);
        msg.setText("Vuoi cancellare tutti i log salvati sul telefono?");
        msg.setTextColor(palette.textSecondary);
        msg.setTextSize(14);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button clearBtn = ui.createPrimaryButton("Svuota");
        clearBtn.setBackground(ThemePalette.roundedRect(palette.danger, 0, 0, ui.dp(10)));
        clearBtn.setTextColor(Color.WHITE);
        clearBtn.setOnClickListener(v -> {
            AppLogger.clearLogs();
            dialog.dismiss();
            ui.toast("File di log svuotato");
            host.renderActiveTab();
        });

        ui.addTwoButtons(btnRow, cancelBtn, clearBtn);
        box.addView(btnRow);
    }

    /** Chiede all'utente se esportare il database locale in formato CSV o Excel (.xlsx). */
    private void showExportFormatDialog() {
        UiKit ui = host.ui();
        List<StockItem> items = host.getDb().getAllItems();
        if (items.isEmpty()) {
            ui.toast("Il database è vuoto: nessun dato da esportare.");
            return;
        }

        LinearLayout box = ui.createDialogContainer("Esporta database");
        TextView info = new TextView(host);
        info.setText("Scegli il formato del file da salvare (" + items.size() + " articoli):");
        info.setTextColor(host.getPalette().textSecondary);
        info.setTextSize(14);
        box.addView(info);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        Button csvBtn = ui.createPrimaryButton("Esporta in CSV (.csv)");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = ui.dp(14);
        csvBtn.setOnClickListener(v -> {
            dialog.dismiss();
            launchExportPicker(false);
        });
        box.addView(csvBtn, lp1);

        Button xlsxBtn = ui.createPrimaryButton("Esporta in Excel (.xlsx)");
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = ui.dp(10);
        xlsxBtn.setOnClickListener(v -> {
            dialog.dismiss();
            launchExportPicker(true);
        });
        box.addView(xlsxBtn, lp2);

        Button cancelBtn = ui.createSecondaryButton("Annulla");
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp3.topMargin = ui.dp(10);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        box.addView(cancelBtn, lp3);
    }

    /** Avvia il picker {@code ACTION_CREATE_DOCUMENT} per salvare il database in CSV o XLSX. */
    private void launchExportPicker(boolean isXlsx) {
        String date = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        if (isXlsx) {
            intent.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            intent.putExtra(Intent.EXTRA_TITLE, "DiamondStock_" + date + ".xlsx");
            host.startActivityForResult(intent, MainActivity.REQ_EXPORT_XLSX);
        } else {
            intent.setType("text/csv");
            intent.putExtra(Intent.EXTRA_TITLE, "DiamondStock_" + date + ".csv");
            host.startActivityForResult(intent, MainActivity.REQ_EXPORT_CSV);
        }
    }

    private void launchImportPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        host.startActivityForResult(intent, MainActivity.REQ_IMPORT_FILE);
    }

    /** Chiede se includere la Gemini API Key (opzionale, disattivata di default) prima di esportare .conf. */
    private void showExportConfDialog() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Esporta configurazione (.conf)");
        TextView info = new TextView(host);
        info.setText("Per sicurezza la API Key del motore AI attivo non viene inclusa nel file .conf a meno che tu non la selezioni esplicitamente qui sotto.");
        info.setTextColor(palette.textSecondary);
        info.setTextSize(13.5f);
        info.setLineSpacing(ui.dp(2), 1f);
        box.addView(info);

        CheckBox includeKeyCb = new CheckBox(host);
        includeKeyCb.setText("Includi API Key AI attiva (salvata in chiaro nel file .conf)");
        includeKeyCb.setTextColor(palette.textPrimary);
        includeKeyCb.setTextSize(13);
        includeKeyCb.setChecked(false);
        includeKeyCb.setButtonTintList(ColorStateList.valueOf(palette.danger));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = ui.dp(12);
        box.addView(includeKeyCb, cbLp);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        Button exportBtn = ui.createPrimaryButton("Esporta .conf");
        exportBtn.setOnClickListener(v -> {
            pendingExportConfIncludeSecrets = includeKeyCb.isChecked();
            dialog.dismiss();
            launchExportConfPicker();
        });
        ui.addTwoButtons(btnRow, cancelBtn, exportBtn);
        box.addView(btnRow);
    }

    /** Prima conferma di "Cancella tutto": elenca cosa viene eliminato e cosa resta intatto. */
    private void showWipeAllFirstConfirmDialog() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Cancella tutti i dati (1/2)");
        TextView msg = new TextView(host);
        msg.setText("Questa operazione eliminerà in modo irreversibile:\n"
                + "• inventario, movimenti e tutti gli snapshot;\n"
                + "• profilo, preferenze e API Key AI (Gemini/Claude) dall'Android Keystore;\n"
                + "• foto profilo locale, cache fotocamera e file di log.\n\n"
                + "Non verranno toccati i file che hai già esportato (.zip, .xlsx, .csv, .conf, .log) nelle cartelle del dispositivo.");
        msg.setTextColor(palette.textSecondary);
        msg.setTextSize(13.5f);
        msg.setLineSpacing(ui.dp(2), 1f);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button nextBtn = ui.createPrimaryButton("Continua");
        nextBtn.setBackground(ThemePalette.roundedRect(palette.danger, 0, 0, ui.dp(10)));
        nextBtn.setTextColor(Color.WHITE);
        nextBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showWipeAllSecondConfirmDialog();
        });
        ui.addTwoButtons(btnRow, cancelBtn, nextBtn);
        box.addView(btnRow);
    }

    /** Seconda conferma finale di "Cancella tutto". */
    private void showWipeAllSecondConfirmDialog() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Conferma finale (2/2)");
        TextView msg = new TextView(host);
        msg.setText("Sei sicuro di voler cancellare definitivamente tutti i dati e riportare l'app al primo avvio?");
        msg.setTextColor(palette.textPrimary);
        msg.setTextSize(14);
        msg.setLineSpacing(ui.dp(2), 1f);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button wipeBtn = ui.createPrimaryButton("Cancella tutto");
        wipeBtn.setBackground(ThemePalette.roundedRect(palette.danger, 0, 0, ui.dp(10)));
        wipeBtn.setTextColor(Color.WHITE);
        wipeBtn.setOnClickListener(v -> {
            dialog.dismiss();
            host.performFullDataWipe();
        });
        ui.addTwoButtons(btnRow, cancelBtn, wipeBtn);
        box.addView(btnRow);
    }

    private void launchExportConfPicker() {
        String date = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, "DiamondStock_" + date + ".conf");
        host.startActivityForResult(intent, MainActivity.REQ_EXPORT_CONF);
    }

    private void launchImportConfPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        host.startActivityForResult(intent, MainActivity.REQ_IMPORT_CONF);
    }

    /** Esporta in background l'intero inventario corrente sul file scelto tramite {@link ExportHelper}. */
    public void handleExportDb(Uri uri, boolean isXlsx) {
        final List<StockItem> snapshot = host.getDb().getAllItems();
        host.getExecutor().execute(() -> {
            try (OutputStream os = host.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new Exception("Impossibile aprire il file di destinazione");
                if (isXlsx) ExportHelper.exportXlsx(os, snapshot);
                else ExportHelper.exportCsv(os, snapshot);

                AppLogger.ok("EXPORT", "Database esportato in " + (isXlsx ? "XLSX" : "CSV")
                        + " (" + snapshot.size() + " articoli)");
                host.getMainHandler().post(() -> host.ui().toast(
                        "Esportazione " + (isXlsx ? "Excel (.xlsx)" : "CSV (.csv)") + " completata!"));
            } catch (Exception e) {
                AppLogger.e("EXPORT", "Errore esportazione DB", e);
                host.getMainHandler().post(() -> host.ui().toast("Errore esportazione: " + e.getMessage()));
            }
        });
    }

    /** Legge e analizza in background un file CSV/XLSX tramite {@link ImportHelper}, poi chiede come applicarlo. */
    public void handleImportDb(Uri uri) {
        final String fileName = MediaHelper.getDisplayName(host, uri);
        host.getExecutor().execute(() -> {
            try {
                byte[] bytes = MediaHelper.readUriBytes(host, uri);
                List<StockItem> imported = ImportHelper.importFile(bytes, fileName);
                AppLogger.ok("IMPORT", "Letti " + imported.size() + " articoli da " + fileName);
                host.getMainHandler().post(() -> {
                    if (imported.isEmpty()) {
                        host.ui().toast("Nessun articolo valido trovato nel file.");
                    } else {
                        showImportConfirmDialog(fileName, imported);
                    }
                });
            } catch (Exception e) {
                AppLogger.e("IMPORT", "Errore importazione DB", e);
                host.getMainHandler().post(() -> host.ui().toast("Errore importazione: " + e.getMessage()));
            }
        });
    }

    /** Salva su file {@code .conf} in background tutte le preferenze esportate da {@link PrefsManager}. */
    public void handleExportConf(Uri uri) {
        final String confText = host.getPrefs().exportConfString(pendingExportConfIncludeSecrets);
        pendingExportConfIncludeSecrets = false;
        host.getExecutor().execute(() -> {
            try (OutputStream os = host.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new Exception("Impossibile creare il file .conf");
                os.write(confText.getBytes(StandardCharsets.UTF_8));
                os.flush();
                AppLogger.ok("CONF", "Configurazione esportata in .conf");
                host.getMainHandler().post(() -> host.ui().toast("Configurazione esportata in .conf!"));
            } catch (Exception e) {
                AppLogger.e("CONF", "Errore esportazione .conf", e);
                host.getMainHandler().post(() -> host.ui().toast("Errore esportazione .conf: " + e.getMessage()));
            }
        });
    }

    /** Importa in background un file {@code .conf} e ricarica subito UI/tema/debug in base alle nuove chiavi. */
    public void handleImportConf(Uri uri) {
        host.getExecutor().execute(() -> {
            try {
                byte[] bytes = MediaHelper.readUriBytes(host, uri);
                String confText = new String(bytes, StandardCharsets.UTF_8);
                int count = host.getPrefs().importConfString(confText);
                AppLogger.setEnabled(host.getPrefs().isLoggingEnabled());
                AppLogger.ok("CONF", "Configurazione importata (" + count + " chiavi)");
                host.getMainHandler().post(() -> {
                    host.ui().toast("Configurazione importata (" + count + " impostazioni)!");
                    host.onDebugModeChanged(host.getPrefs().isDebugMode());
                });
            } catch (Exception e) {
                AppLogger.e("CONF", "Errore importazione .conf", e);
                host.getMainHandler().post(() -> host.ui().toast("Errore importazione .conf: " + e.getMessage()));
            }
        });
    }

    /**
     * Chiede all'utente se unire gli articoli importati allo stock esistente ({@code upsertAll})
     * oppure sostituire integralmente l'inventario precedente ({@code clearAll} + {@code upsertAll}).
     */
    private void showImportConfirmDialog(String fileName, List<StockItem> importedItems) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        StockDbHelper db = host.getDb();

        LinearLayout box = ui.createDialogContainer("Importa (" + importedItems.size() + " articoli)");

        TextView info = new TextView(host);
        info.setText("File: " + fileName + "\n\nScegli come importare i dati nel database locale:");
        info.setTextColor(palette.textSecondary);
        info.setTextSize(13);
        box.addView(info);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        Button mergeBtn = ui.createPrimaryButton("Aggiorna / Aggiungi allo stock attuale");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = ui.dp(14);
        mergeBtn.setOnClickListener(v -> {
            db.upsertAll(importedItems);
            AppLogger.ok("IMPORT", "Uniti " + importedItems.size() + " articoli da " + fileName);
            dialog.dismiss();
            ui.toast("Importati " + importedItems.size() + " articoli");
            host.getSyncController().pushFullStock(false);
            host.switchToTab(MainActivity.TAB_STOCK);
        });
        box.addView(mergeBtn, lp1);

        Button replaceBtn = ui.createSecondaryButton("Sostituisci tutto lo stock");
        replaceBtn.setTextColor(palette.danger);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = ui.dp(10);
        replaceBtn.setOnClickListener(v -> {
            db.clearAll();
            db.upsertAll(importedItems);
            AppLogger.ok("IMPORT", "Stock sostituito con " + importedItems.size() + " articoli da " + fileName);
            dialog.dismiss();
            ui.toast("Stock sostituito con " + importedItems.size() + " articoli");
            host.getSyncController().pushFullStock(false);
            host.switchToTab(MainActivity.TAB_STOCK);
        });
        box.addView(replaceBtn, lp2);

        Button cancelBtn = ui.createSecondaryButton("Annulla");
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp3.topMargin = ui.dp(10);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        box.addView(cancelBtn, lp3);
    }

    // ==================== BACKUP COMPLETO (.ZIP = .CONF + .XLSX + MOVIMENTI OPZIONALI) ====================

    /** Chiede all'utente se includere anche lo storico dei Movimenti nel file .zip prima di aprire il file picker. */
    private void showExportBackupZipDialog() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        int movCount = host.getDb().getDiffEventCount();

        LinearLayout box = ui.createDialogContainer("Esporta backup (.zip)");

        TextView info = new TextView(host);
        info.setText("Il pacchetto .zip include sempre impostazioni (config.conf) e inventario (stock.xlsx).\n\n"
                + "Vuoi esportare anche i movimenti precedenti (" + movCount + " eventi)?");
        info.setTextColor(palette.textSecondary);
        info.setTextSize(13.5f);
        info.setLineSpacing(ui.dp(2), 1f);
        box.addView(info);

        CheckBox includeKeyCb = new CheckBox(host);
        includeKeyCb.setText("Includi anche la API Key AI attiva (in chiaro dentro config.conf)");
        includeKeyCb.setTextColor(palette.textPrimary);
        includeKeyCb.setTextSize(12.5f);
        includeKeyCb.setChecked(false);
        includeKeyCb.setButtonTintList(ColorStateList.valueOf(palette.danger));
        LinearLayout.LayoutParams ikLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ikLp.topMargin = ui.dp(10);
        box.addView(includeKeyCb, ikLp);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        Button withMovBtn = ui.createPrimaryButton("Sì, includi movimenti (" + movCount + ")");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = ui.dp(14);
        withMovBtn.setOnClickListener(v -> {
            pendingExportZipIncludeMovements = true;
            pendingExportZipIncludeSecrets = includeKeyCb.isChecked();
            dialog.dismiss();
            launchExportBackupZipPicker();
        });
        box.addView(withMovBtn, lp1);

        Button withoutMovBtn = ui.createSecondaryButton("No, solo impostazioni e stock");
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = ui.dp(10);
        withoutMovBtn.setOnClickListener(v -> {
            pendingExportZipIncludeMovements = false;
            pendingExportZipIncludeSecrets = includeKeyCb.isChecked();
            dialog.dismiss();
            launchExportBackupZipPicker();
        });
        box.addView(withoutMovBtn, lp2);

        Button cancelBtn = ui.createSecondaryButton("Annulla");
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp3.topMargin = ui.dp(10);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        box.addView(cancelBtn, lp3);
    }

    private void launchExportBackupZipPicker() {
        String date = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, "NamaStefano_Backup_" + date + ".zip");
        host.startActivityForResult(intent, MainActivity.REQ_EXPORT_BACKUP_ZIP);
    }

    private void launchImportBackupZipPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream"
        });
        host.startActivityForResult(intent, MainActivity.REQ_IMPORT_BACKUP_ZIP);
    }

    /** Esporta in background il pacchetto completo .zip contenente config.conf, stock.xlsx e (opzionale) movements.json. */
    public void handleExportBackupZip(Uri uri) {
        final boolean includeMovements = pendingExportZipIncludeMovements;
        final boolean includeSecrets = pendingExportZipIncludeSecrets;
        pendingExportZipIncludeSecrets = false;
        host.getExecutor().execute(() -> {
            try (OutputStream os = host.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new Exception("Impossibile scrivere il file .zip");
                BackupZipHelper.ExportResult res = BackupZipHelper.exportBackupZip(
                        os, host.getPrefs(), host.getDb(), includeMovements, includeSecrets);
                String summary = res.includedMovements
                        ? ("Backup .zip esportato (" + res.stockItemsExported + " articoli, "
                                + res.movementsExported + " movimenti + impostazioni)")
                        : ("Backup .zip esportato (" + res.stockItemsExported + " articoli + impostazioni)");
                AppLogger.ok("BACKUP_ZIP", summary);
                host.getMainHandler().post(() -> host.ui().toast(summary));
            } catch (Exception e) {
                AppLogger.e("BACKUP_ZIP", "Errore esportazione backup .zip", e);
                host.getMainHandler().post(() -> host.ui().toast("Errore export .zip: " + e.getMessage()));
            }
        });
    }

    /** Importa in background il pacchetto completo .zip (.conf + .xlsx + movements.json opzionale) e aggiorna UI e sincronizzazione. */
    public void handleImportBackupZip(Uri uri) {
        host.getExecutor().execute(() -> {
            try (InputStream is = host.getContentResolver().openInputStream(uri)) {
                if (is == null) throw new Exception("Impossibile aprire il file .zip");
                BackupZipHelper.ImportResult res = BackupZipHelper.importBackupZip(
                        is, host.getPrefs(), host.getDb());
                String msg = "Backup .zip ripristinato: "
                        + res.confKeysApplied + " impostazioni, "
                        + res.stockItemsImported + " articoli"
                        + (res.hasMovements ? (", " + res.movementsImported + " movimenti") : "");
                AppLogger.ok("BACKUP_ZIP", msg);
                host.getMainHandler().post(() -> {
                    host.ui().toast(msg);
                    host.getSyncController().pushProfileAsync();
                    if (res.hasStock) {
                        host.getSyncController().pushFullStock(false);
                    }
                    host.rebuildFullUi();
                });
            } catch (Exception e) {
                AppLogger.e("BACKUP_ZIP", "Errore importazione backup .zip", e);
                host.getMainHandler().post(() -> host.ui().toast("Errore import .zip: " + e.getMessage()));
            }
        });
    }
}
