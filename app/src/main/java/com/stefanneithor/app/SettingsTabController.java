package com.stefanneithor.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Controller della scheda **Impostazioni**.
 * <p>
 * Organizza in 8 card verticali tutte le opzioni dell'applicazione:
 * tema/colore, brand attivo e personalizzati, Gemini API Key, export/import configurazione {@code .conf},
 * export/import inventario CSV/Excel, recupero da Snapshot, aggiornamenti OTA e sezione avanzata
 * espandibile (Modalità Debug e gestione file di log).
 * Gestisce inoltre i picker SAF e l'esecuzione asincrona su background thread delle operazioni I/O.
 */
public class SettingsTabController {

    private final MainActivity host;
    private boolean advancedExpanded = false; // Sempre chiusa di default
    private boolean cheatsExpanded = false;   // Sotto-sezione Cheats chiusa di default

    public SettingsTabController(MainActivity host) {
        this.host = host;
    }

    /** Costruisce l'intera schermata scrollabile delle Impostazioni con tutte le card configurabili. */
    public View buildView() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        StockDbHelper db = host.getDb();
        UiKit ui = host.ui();
        UpdateController updater = host.getUpdateController();
        SnapshotDialogHelper snapshots = host.getSnapshotHelper();

        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);

        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(32));

        // 1) Tema
        LinearLayout themeCard = ui.createCard();
        ui.populateThemeSelectorCard(themeCard, host::rebuildFullUi);
        col.addView(themeCard);

        // 2) Brand
        LinearLayout brandCard = ui.createCard();
        ui.populateBrandSelectorCard(brandCard, host::renderActiveTab);
        col.addView(brandCard);

        // 3) API Key Gemini
        LinearLayout apiCard = ui.createCard();
        apiCard.addView(ui.sectionTitle("Gemini API Key"));
        apiCard.addView(ui.sectionSubtitle("Salvata solo localmente sul telefono"));

        TextView apiLink = new TextView(host);
        apiLink.setText("Crea o gestisci la tua API Key su Google AI Studio ↗");
        apiLink.setTextSize(13);
        apiLink.setTypeface(Typeface.DEFAULT_BOLD);
        apiLink.setTextColor(palette.accent);
        apiLink.setPaintFlags(apiLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        apiLink.setPadding(0, ui.dp(6), 0, ui.dp(4));
        apiLink.setOnClickListener(v -> {
            try {
                host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.AI_STUDIO_KEYS_URL)));
            } catch (Exception e) {
                ui.toast("Nessun browser trovato per aprire il link.");
            }
        });
        apiCard.addView(apiLink);

        final EditText apiInput = ui.createStyledEditText("Incolla la tua API Key Gemini...");
        apiInput.setText(prefs.getApiKey());
        apiInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams inpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inpLp.topMargin = ui.dp(8);
        apiCard.addView(apiInput, inpLp);

        LinearLayout apiBtnRow = new LinearLayout(host);
        apiBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = ui.dp(10);

        final boolean[] visible = {false};
        Button toggleVisBtn = ui.createSecondaryButton("Mostra");
        toggleVisBtn.setOnClickListener(v -> {
            visible[0] = !visible[0];
            apiInput.setInputType(visible[0]
                    ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                    : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
            apiInput.setSelection(apiInput.getText().length());
            toggleVisBtn.setText(visible[0] ? "Nascondi" : "Mostra");
        });

        Button saveKeyBtn = ui.createPrimaryButton("Salva API Key");
        saveKeyBtn.setOnClickListener(v -> {
            prefs.setApiKey(apiInput.getText().toString());
            AppLogger.ok("SETTINGS", "Gemini API Key aggiornata");
            ui.toast("API Key salvata localmente");
        });

        LinearLayout.LayoutParams leftBtnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        leftBtnLp.rightMargin = ui.dp(6);
        LinearLayout.LayoutParams rightBtnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f);
        rightBtnLp.leftMargin = ui.dp(6);
        apiBtnRow.addView(toggleVisBtn, leftBtnLp);
        apiBtnRow.addView(saveKeyBtn, rightBtnLp);
        apiCard.addView(apiBtnRow, btnRowLp);
        col.addView(apiCard);

        // 4) Configurazione .conf
        LinearLayout confCard = ui.createCard();
        confCard.addView(ui.sectionTitle("Configurazione"));
        confCard.addView(ui.sectionSubtitle(
                "Esporta o importa tutte le impostazioni per trasferirle o ripristinarle su questo o un altro dispositivo."));

        LinearLayout confBtnRow = new LinearLayout(host);
        confBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams confRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        confRowLp.topMargin = ui.dp(12);

        Button importConfBtn = ui.createSecondaryButton("Importa .conf");
        importConfBtn.setOnClickListener(v -> launchImportConfPicker());

        Button exportConfBtn = ui.createPrimaryButton("Esporta .conf");
        exportConfBtn.setOnClickListener(v -> launchExportConfPicker());

        ui.addTwoButtons(confBtnRow, importConfBtn, exportConfBtn);
        confCard.addView(confBtnRow, confRowLp);
        col.addView(confCard);

        // 5) Database locale CSV / Excel
        LinearLayout dbCard = ui.createCard();
        dbCard.addView(ui.sectionTitle("Database locale (CSV / Excel)"));
        int totalRows = db.getAllItems().size();
        dbCard.addView(ui.sectionSubtitle(
                "Articoli salvati sul telefono: " + totalRows
                        + "\nEsporta o importa il database in formato .xlsx o .csv."));

        LinearLayout dbBtnRow = new LinearLayout(host);
        dbBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dbRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbRowLp.topMargin = ui.dp(12);

        Button importBtn = ui.createSecondaryButton("Importa");
        importBtn.setOnClickListener(v -> launchImportPicker());

        Button exportBtn = ui.createPrimaryButton("Esporta");
        exportBtn.setOnClickListener(v -> showExportFormatDialog());

        ui.addTwoButtons(dbBtnRow, importBtn, exportBtn);
        dbCard.addView(dbBtnRow, dbRowLp);
        col.addView(dbCard);

        // 6) Snapshot
        LinearLayout snapCard = ui.createCard();
        snapCard.addView(ui.sectionTitle("Recupero (Snapshot)"));
        int snapCount = db.getSnapshotCount();
        long snapBytes = db.getSnapshotsTotalBytes();
        String snapSizeStr = String.format(Locale.ITALY, "%.1f KB", snapBytes / 1024.0);
        snapCard.addView(ui.sectionSubtitle(
                "Snapshot salvati: " + snapCount + "  •  Spazio: " + snapSizeStr
                        + "\nOgni salvataggio da PDF o foto registra data, ora e giacenze per consultare i giorni passati o ripristinare in caso di errore."));

        LinearLayout snapBtnRow = new LinearLayout(host);
        snapBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams snapRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        snapRowLp.topMargin = ui.dp(12);

        Button viewSnapBtn = ui.createPrimaryButton("Ripristina");
        viewSnapBtn.setOnClickListener(v -> snapshots.showSnapshotListDialog());

        Button clearSnapBtn = ui.createSecondaryButton("Svuota snapshot");
        clearSnapBtn.setTextColor(snapCount > 0 ? palette.danger : palette.textSecondary);
        clearSnapBtn.setEnabled(snapCount > 0);
        clearSnapBtn.setAlpha(snapCount > 0 ? 1f : 0.5f);
        clearSnapBtn.setOnClickListener(v -> snapshots.confirmClearAllSnapshots(snapCount));

        ui.addTwoButtons(snapBtnRow, viewSnapBtn, clearSnapBtn);
        snapCard.addView(snapBtnRow, snapRowLp);
        col.addView(snapCard);

        // 7) Aggiornamenti OTA
        LinearLayout updateCard = ui.createCard();
        updateCard.addView(ui.sectionTitle("Aggiornamento app"));
        String verStr = "Versione installata: v" + AppUpdater.getInstalledVersionName(host)
                + " (build " + AppUpdater.getInstalledVersionCode(host) + ")";
        updateCard.addView(ui.sectionSubtitle(
                verStr + "\nURL del file version.json su GitHub o server:"));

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
        updateCard.addView(updateUrlInput, uLp);

        CheckBox autoCheckCb = new CheckBox(host);
        autoCheckCb.setText("Controlla automaticamente all'avvio");
        autoCheckCb.setTextColor(palette.textPrimary);
        autoCheckCb.setTextSize(13);
        autoCheckCb.setChecked(prefs.isAutoCheckUpdate());
        autoCheckCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        autoCheckCb.setOnCheckedChangeListener((buttonView, isChecked) -> prefs.setAutoCheckUpdate(isChecked));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = ui.dp(8);
        updateCard.addView(autoCheckCb, cbLp);

        LinearLayout updBtnRow = new LinearLayout(host);
        updBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams updRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        updRowLp.topMargin = ui.dp(10);

        Button saveUrlBtn = ui.createSecondaryButton("Salva URL");
        saveUrlBtn.setOnClickListener(v -> {
            String cleanUrl = updateUrlInput.getText().toString()
                    .replace("\n", "").replace("\r", "").trim();
            prefs.setUpdateUrl(cleanUrl);
            updateUrlInput.setText(prefs.getUpdateUrl());
            AppLogger.ok("SETTINGS", "URL aggiornamenti salvato");
            ui.toast("URL aggiornamenti salvato");
        });

        Button checkUpdBtn = ui.createPrimaryButton(
                updater.isCheckingUpdate() ? "Controllo..." : "Controlla aggiornamenti");
        checkUpdBtn.setEnabled(!updater.isCheckingUpdate());
        checkUpdBtn.setOnClickListener(v -> {
            String cleanUrl = updateUrlInput.getText().toString()
                    .replace("\n", "").replace("\r", "").trim();
            prefs.setUpdateUrl(cleanUrl);
            updater.checkForAppUpdate(false);
        });

        ui.addTwoButtons(updBtnRow, saveUrlBtn, checkUpdBtn);
        updateCard.addView(updBtnRow, updRowLp);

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
        col.addView(updateCard);

        // 8) Impostazioni avanzate (Menu a tendina chiuso di default)
        col.addView(buildAdvancedDropdownCard());

        scroll.addView(col);
        return scroll;
    }

    /**
     * Costruisce la card espandibile "Impostazioni avanzate" (chiusa di default) contenente
     * il toggle Modalità Debug, il toggle registrazione log su disco e i pulsanti Vedi/Esporta/Svuota log.
     */
    private LinearLayout buildAdvancedDropdownCard() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout advCard = ui.createCard();

        LinearLayout headerRow = new LinearLayout(host);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setClickable(true);
        headerRow.setFocusable(true);

        LinearLayout titleCol = new LinearLayout(host);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = ui.sectionTitle("Impostazioni avanzate");
        titleCol.addView(titleTv);

        TextView subTv = ui.sectionSubtitle(
                prefs.isDebugMode()
                        ? "Debug Mode ATTIVA  •  Log e strumenti diagnostici"
                        : "Debug Mode, dati grezzi e gestione file di log");
        if (prefs.isDebugMode()) {
            subTv.setTextColor(palette.danger);
        }
        titleCol.addView(subTv);

        headerRow.addView(titleCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView arrowTv = new TextView(host);
        arrowTv.setText(advancedExpanded ? "▾" : "▸");
        arrowTv.setTextSize(20);
        arrowTv.setTypeface(Typeface.DEFAULT_BOLD);
        arrowTv.setTextColor(palette.textSecondary);
        arrowTv.setPadding(ui.dp(10), ui.dp(4), ui.dp(4), ui.dp(4));
        headerRow.addView(arrowTv);

        advCard.addView(headerRow);

        // Contenuto a tendina (visibile solo quando espanso)
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);

        View sep = ui.dividerView();
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1));
        sepLp.topMargin = ui.dp(12);
        sepLp.bottomMargin = ui.dp(10);
        body.addView(sep, sepLp);

        // Riquadro 1: Modalità Debug
        LinearLayout debugBox = new LinearLayout(host);
        debugBox.setOrientation(LinearLayout.VERTICAL);
        debugBox.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        debugBox.setBackground(ThemePalette.roundedRect(
                palette.surfaceAlt,
                prefs.isDebugMode() ? palette.danger : palette.border,
                ui.dp(1),
                ui.dp(12)));

        TextView debugBoxTitle = new TextView(host);
        debugBoxTitle.setText("Debug");
        debugBoxTitle.setTextSize(14);
        debugBoxTitle.setTypeface(Typeface.DEFAULT_BOLD);
        debugBoxTitle.setTextColor(prefs.isDebugMode() ? palette.danger : palette.textPrimary);
        debugBox.addView(debugBoxTitle);

        CheckBox debugCb = new CheckBox(host);
        debugCb.setText("Modalità Debug (banner DEBUG + scheda Debug)");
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

        TextView debugHint = ui.sectionSubtitle(
                "Mostra il nastro rosso DEBUG in alto a destra e sblocca la scheda dedicata con JSON grezzi, log live, azioni forzate e test.");
        debugBox.addView(debugHint);
        body.addView(debugBox);

        // Riquadro 2: File di log sul telefono
        LinearLayout logBox = new LinearLayout(host);
        logBox.setOrientation(LinearLayout.VERTICAL);
        logBox.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        logBox.setBackground(ThemePalette.roundedRect(
                palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(12)));
        LinearLayout.LayoutParams logBoxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        logBoxLp.topMargin = ui.dp(12);

        TextView logBoxTitle = new TextView(host);
        logBoxTitle.setText("File di log");
        logBoxTitle.setTextSize(14);
        logBoxTitle.setTypeface(Typeface.DEFAULT_BOLD);
        logBoxTitle.setTextColor(palette.textPrimary);
        logBox.addView(logBoxTitle);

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
        TextView logInfoTv = ui.sectionSubtitle(
                "Dimensione log: " + logSize + "\nPercorso: " + AppLogger.getLogFilePath());
        logBox.addView(logInfoTv);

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

        body.addView(logBox, logBoxLp);

        // Riquadro 3: Sotto-sezione a scomparsa "Cheats" (chiusa di default)
        body.addView(buildCheatsDropdownBox());

        advCard.addView(body);

        headerRow.setOnClickListener(v -> {
            advancedExpanded = !advancedExpanded;
            body.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);
            arrowTv.setText(advancedExpanded ? "▾" : "▸");
        });

        return advCard;
    }

    /**
     * Costruisce la sotto-sezione espandibile "Cheats" dentro le Impostazioni avanzate
     * per attivare opzioni extra (come lo sblocco del caricamento PDF nella sezione AI).
     */
    private LinearLayout buildCheatsDropdownBox() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout cheatsBox = new LinearLayout(host);
        cheatsBox.setOrientation(LinearLayout.VERTICAL);
        cheatsBox.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        cheatsBox.setBackground(ThemePalette.roundedRect(
                palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(12)));
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        boxLp.topMargin = ui.dp(14);
        cheatsBox.setLayoutParams(boxLp);

        LinearLayout headerRow = new LinearLayout(host);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setClickable(true);
        headerRow.setFocusable(true);

        LinearLayout titleCol = new LinearLayout(host);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(host);
        titleTv.setText("Cheats");
        titleTv.setTextSize(14);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(palette.textPrimary);
        titleCol.addView(titleTv);

        final TextView subTv = new TextView(host);
        subTv.setText(prefs.isCheatPdfEnabled()
                ? "Caricamento PDF sbloccato nella sezione AI"
                : "Sblocchi extra e funzioni nascoste");
        subTv.setTextSize(12);
        subTv.setTextColor(prefs.isCheatPdfEnabled() ? palette.accent : palette.textSecondary);
        titleCol.addView(subTv);

        headerRow.addView(titleCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView arrowTv = new TextView(host);
        arrowTv.setText(cheatsExpanded ? "▾" : "▸");
        arrowTv.setTextSize(18);
        arrowTv.setTypeface(Typeface.DEFAULT_BOLD);
        arrowTv.setTextColor(palette.textSecondary);
        arrowTv.setPadding(ui.dp(8), ui.dp(2), ui.dp(2), ui.dp(2));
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
            subTv.setText(isChecked
                    ? "Caricamento PDF sbloccato nella sezione AI"
                    : "Sblocchi extra e funzioni nascoste");
            subTv.setTextColor(isChecked ? palette.accent : palette.textSecondary);
            ui.toast(isChecked ? "Opzione PDF sbloccata nella sezione AI" : "Opzione PDF nascosta nella sezione AI");
        });
        cheatsBody.addView(cheatPdfCb);

        TextView cheatPdfHint = ui.sectionSubtitle(
                "Mostra il pulsante PDF nella sezione AI (visibile automaticamente anche quando la Modalità Debug è attiva).");
        cheatsBody.addView(cheatPdfHint);

        cheatsBox.addView(cheatsBody);

        headerRow.setOnClickListener(v -> {
            cheatsExpanded = !cheatsExpanded;
            cheatsBody.setVisibility(cheatsExpanded ? View.VISIBLE : View.GONE);
            arrowTv.setText(cheatsExpanded ? "▾" : "▸");
        });

        return cheatsBox;
    }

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
        final String confText = host.getPrefs().exportConfString();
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
}