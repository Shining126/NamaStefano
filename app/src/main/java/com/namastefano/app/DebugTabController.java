package com.namastefano.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Controller della scheda **Debug** (sbloccabile dalle Impostazioni avanzate).
 * <p>
 * Fornisce 4 pannelli diagnostici:
 * <ol>
 *   <li>riepilogo stato app, dispositivo, DB e dimensione log;</li>
 *   <li>ispettore dati grezzi (risposta Gemini, JSON OTA, SharedPreferences, dump SQLite);</li>
 *   <li>console live del file di log locale con apertura completa, export e pulizia;</li>
 *   <li>azioni forzate per testare OTA, onboarding, snapshot, inserimenti finti e crash handler.</li>
 * </ol>
 */
public class DebugTabController {

    private final MainActivity host;

    public DebugTabController(MainActivity host) {
        this.host = host;
    }

    /** Costruisce la schermata scrollabile completa di tutti gli strumenti di diagnostica. */
    public View buildView() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        StockDbHelper db = host.getDb();
        UiKit ui = host.ui();

        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);

        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(32));

        // 1) Stato sistema & diagnostica rapida
        LinearLayout infoCard = ui.createCard();
        infoCard.addView(ui.sectionTitle("Stato & Dispositivo"));

        int itemCount = db.getAllItems().size();
        int snapCount = db.getSnapshotCount();
        String logSize = String.format(Locale.ITALY, "%.1f KB", AppLogger.getLogSizeBytes() / 1024.0);
        String sysDump = buildSystemInfoDump(itemCount, snapCount, logSize);

        TextView sysTv = new TextView(host);
        sysTv.setText(sysDump);
        sysTv.setTypeface(Typeface.MONOSPACE);
        sysTv.setTextSize(11);
        sysTv.setTextColor(palette.textPrimary);
        sysTv.setTextIsSelectable(true);
        sysTv.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        sysTv.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(10)));
        LinearLayout.LayoutParams sysLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sysLp.topMargin = ui.dp(8);
        infoCard.addView(sysTv, sysLp);

        Button copySysBtn = ui.createSecondaryButton("Copia info sistema");
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        csLp.topMargin = ui.dp(8);
        copySysBtn.setOnClickListener(v -> ui.copyToClipboard("SystemInfo", sysDump));
        infoCard.addView(copySysBtn, csLp);
        col.addView(infoCard);

        // 2) Ispettore dati grezzi
        LinearLayout rawCard = ui.createCard();
        rawCard.addView(ui.sectionTitle("Dati grezzi (Raw Inspector)"));
        rawCard.addView(ui.sectionSubtitle(
                "Ispeziona le risposte grezze AI (Gemini / Claude), il file OTA, le preferenze e il contenuto del database SQLite."));

        LinearLayout rawRow1 = new LinearLayout(host);
        rawRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rr1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rr1Lp.topMargin = ui.dp(10);

        String activeAiProvider = prefs.getAiProvider();
        boolean isClaude = PrefsManager.AI_PROVIDER_CLAUDE.equals(activeAiProvider);
        String activeAiName = prefs.getActiveAiProviderDisplayName();
        Button rawAiBtn = ui.createPrimaryButton(isClaude ? "Claude JSON" : "Gemini JSON");
        rawAiBtn.setOnClickListener(v -> ui.showRawTextDialog(
                "Ultima chiamata " + activeAiName + " (grezzo)",
                AppLogger.getLastAiDump(activeAiProvider),
                isClaude ? "ClaudeRaw" : "GeminiRaw"));

        Button rawOtaBtn = ui.createSecondaryButton("OTA version.json");
        rawOtaBtn.setOnClickListener(v -> ui.showRawTextDialog(
                "Ultimo controllo OTA (grezzo)", AppLogger.getLastUpdateDump(), "OtaRaw"));

        ui.addTwoButtons(rawRow1, rawAiBtn, rawOtaBtn);
        rawCard.addView(rawRow1, rr1Lp);

        LinearLayout rawRow2 = new LinearLayout(host);
        rawRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rr2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rr2Lp.topMargin = ui.dp(8);

        Button rawPrefsBtn = ui.createSecondaryButton("SharedPrefs");
        rawPrefsBtn.setOnClickListener(v -> ui.showRawTextDialog(
                "Preferenze grezze", prefs.dumpRawPreferences(), "PrefsRaw"));

        Button rawDbBtn = ui.createSecondaryButton("Database SQLite");
        rawDbBtn.setOnClickListener(v -> ui.showRawTextDialog(
                "Dump SQLite (Stock + Snapshot)", buildRawDatabaseDump(), "DbRaw"));

        ui.addTwoButtons(rawRow2, rawPrefsBtn, rawDbBtn);
        rawCard.addView(rawRow2, rr2Lp);
        col.addView(rawCard);

        // 3) Console file di log sul telefono
        LinearLayout logCard = ui.createCard();
        logCard.addView(ui.sectionTitle("Log su telefono (Live)"));
        logCard.addView(ui.sectionSubtitle(
                "Stato: " + (AppLogger.isEnabled() ? "ATTIVO" : "DISATTIVATO")
                        + "  •  Dimensione: " + logSize
                        + "\nPercorso: " + AppLogger.getLogFilePath()));

        String tail = AppLogger.readLogTail(3500);
        TextView logPreview = new TextView(host);
        logPreview.setText(tail.isEmpty() ? "(Nessun log registrato)" : tail);
        logPreview.setTypeface(Typeface.MONOSPACE);
        logPreview.setTextSize(10.5f);
        logPreview.setTextColor(palette.textPrimary);
        logPreview.setTextIsSelectable(true);
        logPreview.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));

        ScrollView logPreviewScroll = new ScrollView(host);
        logPreviewScroll.setBackground(ThemePalette.roundedRect(
                palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(10)));
        logPreviewScroll.addView(logPreview);
        LinearLayout.LayoutParams lpsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(200));
        lpsLp.topMargin = ui.dp(10);
        logCard.addView(logPreviewScroll, lpsLp);

        // Porta subito lo scroll in fondo per vedere gli ultimi eventi
        logPreviewScroll.post(() -> logPreviewScroll.fullScroll(View.FOCUS_DOWN));

        LinearLayout logBtnRow1 = new LinearLayout(host);
        logBtnRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lb1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lb1Lp.topMargin = ui.dp(10);

        Button refreshLogBtn = ui.createSecondaryButton("Aggiorna");
        refreshLogBtn.setOnClickListener(v -> host.renderActiveTab());

        Button expandLogBtn = ui.createPrimaryButton("Apri log completo");
        expandLogBtn.setOnClickListener(v -> {
            String full = AppLogger.readAllLogs();
            ui.showRawTextDialog("File di log completo",
                    full.isEmpty() ? "(File di log vuoto)" : full, "DiamondStockLog");
        });

        ui.addTwoButtons(logBtnRow1, refreshLogBtn, expandLogBtn);
        logCard.addView(logBtnRow1, lb1Lp);

        LinearLayout logBtnRow2 = new LinearLayout(host);
        logBtnRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lb2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lb2Lp.topMargin = ui.dp(8);

        Button exportLogBtn = ui.createSecondaryButton("Esporta .log");
        exportLogBtn.setOnClickListener(v -> host.getSettingsController().launchExportLogPicker());

        Button clearLogBtn = ui.createSecondaryButton("Svuota log");
        clearLogBtn.setTextColor(palette.danger);
        clearLogBtn.setOnClickListener(v -> host.getSettingsController().confirmClearLogs());

        ui.addTwoButtons(logBtnRow2, exportLogBtn, clearLogBtn);
        logCard.addView(logBtnRow2, lb2Lp);
        col.addView(logCard);

        // 4) Azioni forzate (flussi applicativi, OTA, wizard, manutenzione)
        LinearLayout forceCard = ui.createCard();
        forceCard.addView(ui.sectionTitle("Azioni forzate"));
        forceCard.addView(ui.sectionSubtitle(
                "Forza l'esecuzione di flussi interni dell'app (OTA, animazione, configurazione guidata e manutenzione)."));

        addActionBtn(forceCard, "Forza controllo aggiornamenti OTA", false, v -> {
            AppLogger.i("DEBUG", "Controllo OTA forzato dalla scheda Debug");
            host.getUpdateController().checkForAppUpdate(false);
        });

        // Vecchio pulsante corretto: riproduce SOLO l'animazione 3D iniziale e rientra subito nell'app
        addActionBtn(forceCard, "Riesegui animazione 'Wizard_INIT'", false, v -> {
            AppLogger.i("DEBUG", "Riproduzione sola animazione 3D iniziale (Wizard_INIT)");
            host.getOnboardingController().showAnimationOnly();
        });

        // Unione completa di animazione 3D + schermata Benvenuto + wizard di configurazione
        addActionBtn(forceCard, "Animazione e configurazione 'WIZARD_VERIFY'", false, v -> {
            AppLogger.i("DEBUG", "Avvio flusso completo animazione e configurazione (WIZARD_VERIFY)");
            prefs.setOnboardingCompleted(false);
            host.getOnboardingController().showOnboardingAnimation();
        });

        // Apre direttamente il wizard di configurazione saltando l'animazione 3D iniziale
        addActionBtn(forceCard, "Riesegui configurazione 'WIZARD_CONFIG'", false, v -> {
            AppLogger.i("DEBUG", "Apertura diretta wizard di configurazione senza animazione (WIZARD_CONFIG)");
            host.getOnboardingController().showOnboardingStep(0);
        });

        // Modalità ShowCase: riproduce animazione 3D + Benvenuto + Wizard completo senza salvare alcun dato
        addActionBtn(forceCard, "ShowCase (Wizard senza salvare)", false, v -> {
            AppLogger.i("DEBUG", "Avvio modalità ShowCase (animazione 3D + wizard senza salvataggio dati)");
            host.getOnboardingController().showShowcaseAnimation();
        });

        addActionBtn(forceCard, "Forza salvataggio Snapshot manuale", false, v -> {
            List<StockItem> current = db.getAllItems();
            long snapTime = System.currentTimeMillis();
            db.saveSnapshotWithTimestamp(snapTime, "Snapshot manuale (Debug)", prefs.getBrand(), "debug_manual", current);
            host.getSyncController().pushSnapshotAsync(snapTime, "Snapshot manuale (Debug)", prefs.getBrand(), "debug_manual", current);
            AppLogger.ok("DEBUG", "Snapshot manuale creato (" + current.size() + " articoli)");
            ui.toast("Snapshot manuale creato (" + current.size() + " articoli)");
            host.renderActiveTab();
        });

        addActionBtn(forceCard, "Pulisci cache foto fotocamera", false, v -> {
            LocalFileProvider.cleanupOldCaptures(host, null);
            AppLogger.ok("DEBUG", "Cache foto fotocamera pulita manualmente");
            ui.toast("Cache foto fotocamera pulita");
            host.renderActiveTab();
        });

        addActionBtn(forceCard, "Disattiva Modalità Debug", true, v -> {
            prefs.setDebugMode(false);
            AppLogger.i("DEBUG", "Modalità Debug disattivata dalla scheda Debug");
            ui.toast("Modalità Debug disattivata");
            host.onDebugModeChanged(false);
        });

        col.addView(forceCard);

        // 5) Test & Simulazioni (card separata dalle azioni forzate)
        LinearLayout testCard = ui.createCard();
        testCard.addView(ui.sectionTitle("Test & Simulazioni"));
        testCard.addView(ui.sectionSubtitle(
                "Strumenti dedicati ai test: dati fittizi in database, errori simulati e verifica crash handler."));

        addActionBtn(testCard, "Test notifica avanzamento AI", false, v -> {
            if (Build.VERSION.SDK_INT >= 33
                    && host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                host.requestPermissions(
                        new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        MainActivity.REQ_POST_NOTIFICATIONS);
                ui.toast("Concedi il permesso notifiche e riprova il test.");
                return;
            }
            if (GeminiAnalysisService.startNotificationTest(host)) {
                ui.toast("Notifica di test avviata (controlla la tendina)");
            } else {
                ui.toast("Un'analisi è già in corso.");
            }
        });

        addActionBtn(testCard, "Inserisci 2 articoli finti di test", false, v -> {
            String ts = new SimpleDateFormat("HHmmss", Locale.US).format(new Date());
            db.insertItem(new StockItem(0, "DBG-" + ts + "-A", "Debug Test Phone Pro", "256GB", "Blue", 5));
            db.insertItem(new StockItem(0, "DBG-" + ts + "-B", "Debug Test Phone Lite", "128GB", "Black", 0));
            AppLogger.ok("DEBUG", "Inseriti 2 articoli di test (tag " + ts + ")");
            ui.toast("Inseriti 2 articoli di test in Stock");
            host.renderActiveTab();
        });

        addActionBtn(testCard, "Scrivi evento di errore simulato nei log", false, v -> {
            AppLogger.e("DEBUG_TEST", "Errore simulato manualmente per verifica logging",
                    new IllegalStateException("TestException generata da Debug Mode"));
            ui.toast("Errore di test scritto nel file .log");
            host.renderActiveTab();
        });

        addActionBtn(testCard, "Simula crash non gestito (test handler)", true, v -> confirmTestCrash());

        col.addView(testCard);

        scroll.addView(col);
        return scroll;
    }

    /** Helper per aggiungere rapidamente un pulsante di azione forzata alla card di test. */
    private void addActionBtn(LinearLayout parent, String label, boolean danger, View.OnClickListener listener) {
        UiKit ui = host.ui();
        Button btn = ui.createSecondaryButton(label);
        if (danger) {
            btn.setTextColor(host.getPalette().danger);
        }
        btn.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(8);
        parent.addView(btn, lp);
    }

    /** Chiede conferma prima di lanciare una {@link RuntimeException} per verificare il crash logger su file. */
    private void confirmTestCrash() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Simula crash");
        TextView msg = new TextView(host);
        msg.setText("L'app verrà chiusa forzatamente con una RuntimeException per testare il salvataggio del crash nel file di log. Continuare?");
        msg.setTextColor(palette.textSecondary);
        msg.setTextSize(14);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button crashBtn = ui.createPrimaryButton("Forza crash");
        crashBtn.setBackground(ThemePalette.roundedRect(palette.danger, 0, 0, ui.dp(10)));
        crashBtn.setTextColor(Color.WHITE);
        crashBtn.setOnClickListener(v -> {
            dialog.dismiss();
            throw new RuntimeException("Crash simulato manualmente dalla scheda Debug");
        });

        ui.addTwoButtons(btnRow, cancelBtn, crashBtn);
        box.addView(btnRow);
    }

    /** Compone il blocco testuale con versione app, hardware, Android SDK, tema, DB e stato log. */
    private String buildSystemInfoDump(int itemCount, int snapCount, String logSize) {
        PrefsManager prefs = host.getPrefs();
        return "App: v" + AppUpdater.getInstalledVersionName(host)
                + " (build " + AppUpdater.getInstalledVersionCode(host) + ")\n"
                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Android: " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")\n"
                + "Tema: " + prefs.getTheme() + " | Accento: " + prefs.getCustomColor() + "\n"
                + "Motore AI: " + prefs.getActiveAiProviderDisplayName() + "\n"
                + "Brand attivo: " + prefs.getBrand() + "\n"
                + "DB Stock: " + itemCount + " articoli | Snapshot: " + snapCount + "\n"
                + "Log: " + (AppLogger.isEnabled() ? "ON" : "OFF") + " (" + logSize + ")";
    }

    /** Serializza in JSON indentato l'intero contenuto delle tabelle {@code stock} e {@code snapshots}. */
    private String buildRawDatabaseDump() {
        StockDbHelper db = host.getDb();
        try {
            JSONObject root = new JSONObject();

            List<StockItem> items = db.getAllItems();
            JSONArray stockArr = new JSONArray();
            for (StockItem it : items) {
                JSONObject o = new JSONObject();
                o.put("id", it.id);
                o.put("codice", it.codiceProdotto);
                o.put("nome", it.nomeTelefono);
                o.put("memoria", it.memoria);
                o.put("colore", it.colore);
                o.put("quantita", it.quantita);
                stockArr.put(o);
            }
            root.put("stock_count", items.size());
            root.put("stock", stockArr);

            List<StockDbHelper.SnapshotEntry> snaps = db.getAllSnapshots();
            JSONArray snapArr = new JSONArray();
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            for (StockDbHelper.SnapshotEntry s : snaps) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("date", fmt.format(new Date(s.createdAt)));
                o.put("label", s.label);
                o.put("brand", s.brand);
                o.put("source", s.sourceFile);
                o.put("items", s.itemCount);
                o.put("pieces", s.totalPieces);
                o.put("bytes", s.sizeBytes);
                snapArr.put(o);
            }
            root.put("snapshots_count", snaps.size());
            root.put("snapshots", snapArr);

            return root.toString(2);
        } catch (Exception e) {
            return "Errore serializzazione DB: " + e.getMessage();
        }
    }
}