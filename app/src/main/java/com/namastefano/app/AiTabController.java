package com.namastefano.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Controller della scheda **AI** (acquisizione documenti e aggiornamento intelligente dello stock).
 * <p>
 * Coordina l'intero flusso di scansione tramite Google Gemini:
 * <ol>
 *   <li>selezione sorgente (PDF da file manager, foto da galleria o scatto diretto via fotocamera);</li>
 *   <li>ottimizzazione dell'immagine in background e invio a {@link GeminiClient} con barra di avanzamento animata;</li>
 *   <li>risoluzione interattiva di eventuali quantità illeggibili ({@code null}) tramite dialog dedicato;</li>
 *   <li>modalità <b>Confronta/Aggiorna</b> (calcolo diff con {@link StockDiffHelper}, spunta selettiva
 *       delle modifiche e doppia conferma per le eliminazioni) oppure modalità <b>Inizializza da zero</b>;</li>
 *   <li>salvataggio automatico degli snapshot prima e dopo ogni operazione per consentire il ripristino.</li>
 * </ol>
 */
public class AiTabController {

    private final MainActivity host;

    // Stato dell'input correntemente selezionato (PDF, immagine da galleria o scatto fotocamera)
    private Uri selectedInputUri = null;
    private String selectedInputName = null;
    private long selectedInputSize = 0;
    private String selectedInputMime = "application/pdf";
    private boolean selectedInputIsImage = false;
    private Bitmap selectedImageThumb = null;
    /** Nome del file temporaneo atteso al rientro dall'app fotocamera (preservato in savedInstanceState). */
    private String pendingCameraFileName = null;

    // Stato dell'analisi asincrona (sincronizzato con GeminiAnalysisService) e widget di progresso
    private boolean isAnalyzing = false;
    private String lastAiStatus = "";
    private boolean askedNotificationPermThisSession = false;
    private Boolean pendingCompareModeAfterPerm = null;

    private int aiProgressValue = 0;
    private String aiProgressStage = "";
    private ProgressBar aiProgressBar;
    private TextView aiProgressPercentTv;
    private TextView aiProgressStageTv;

    private final GeminiAnalysisService.Listener serviceListener = new GeminiAnalysisService.Listener() {
        @Override
        public void onProgress(int percent, String stage) {
            isAnalyzing = GeminiAnalysisService.isRealAnalysisRunning() || percent < 100;
            aiProgressValue = percent;
            aiProgressStage = stage;
            if (aiProgressBar != null) aiProgressBar.setProgress(percent);
            if (aiProgressPercentTv != null) aiProgressPercentTv.setText(percent + "%");
            if (aiProgressStageTv != null) aiProgressStageTv.setText(stage);
        }

        @Override
        public void onOutcomeReady() {
            consumePendingServiceOutcome();
        }
    };

    public AiTabController(MainActivity host) {
        this.host = host;
    }

    public String getPendingCameraFileName() {
        return pendingCameraFileName;
    }

    public void setPendingCameraFileName(String fileName) {
        this.pendingCameraFileName = fileName;
    }

    /** Scollega i riferimenti ai widget di progresso quando si cambia tab per evitare memory leak. */
    public void detachProgressViews() {
        aiProgressBar = null;
        aiProgressPercentTv = null;
        aiProgressStageTv = null;
    }

    /** Scollega il listener dal servizio in background quando l'Activity va in pausa/distruzione. */
    public void detachServiceListener() {
        GeminiAnalysisService.setListener(null);
    }

    /** Ricollega l'UI allo stato del servizio in background (es. al rientro da un'altra app o dalla notifica). */
    public void syncWithBackgroundService() {
        GeminiAnalysisService.setListener(serviceListener);
        if (GeminiAnalysisService.isRealAnalysisRunning()) {
            boolean needRebuild = !isAnalyzing || aiProgressBar == null;
            isAnalyzing = true;
            aiProgressValue = GeminiAnalysisService.getCurrentProgress();
            aiProgressStage = GeminiAnalysisService.getCurrentStage();
            setKeepScreenOn(true);
            if (host.isTabActive(MainActivity.TAB_AI)) {
                if (needRebuild) {
                    host.renderActiveTab();
                } else {
                    aiProgressBar.setProgress(aiProgressValue);
                    if (aiProgressPercentTv != null) aiProgressPercentTv.setText(aiProgressValue + "%");
                    if (aiProgressStageTv != null) aiProgressStageTv.setText(aiProgressStage);
                }
            }
        } else {
            setKeepScreenOn(false);
            consumePendingServiceOutcome();
        }
    }

    /** Ferma i riferimenti UI alla distruzione dell'Activity (senza uccidere il servizio in background!). */
    public void cleanup() {
        detachServiceListener();
        detachProgressViews();
        setKeepScreenOn(false);
    }

    /** Resetta l'input selezionato e rimuove eventuali scatti temporanei dalla cache fotocamera. */
    private void clearSelectedInput() {
        selectedInputUri = null;
        selectedInputName = null;
        selectedInputSize = 0;
        selectedInputMime = "application/pdf";
        selectedInputIsImage = false;
        selectedImageThumb = null;
        pendingCameraFileName = null;
        LocalFileProvider.cleanupOldCaptures(host, null);
    }

    /**
     * Costruisce la vista della scheda AI: avviso se manca la API Key, box anteprima file/foto,
     * pulsanti PDF/Foto/Scatta, azioni "Aggiorna giacenza" o "Inizializza da zero" e riquadro avanzamento live.
     */
    public View buildView() {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();
        boolean pdfAllowed = prefs.isPdfUploadEnabled();

        // Sincronizza subito con l'eventuale analisi reale ancora in corso nel servizio
        if (GeminiAnalysisService.isRealAnalysisRunning()) {
            isAnalyzing = true;
            aiProgressValue = GeminiAnalysisService.getCurrentProgress();
            aiProgressStage = GeminiAnalysisService.getCurrentStage();
        }

        // Se l'opzione PDF è stata disattivata, pulisce un eventuale PDF rimasto selezionato
        if (!pdfAllowed && selectedInputUri != null && !selectedInputIsImage) {
            clearSelectedInput();
        }

        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);

        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24));

        String providerName = prefs.getActiveAiProviderDisplayName();
        if (prefs.getActiveAiApiKey().isEmpty()) {
            LinearLayout warnCard = ui.createCard();
            warnCard.setBackground(ThemePalette.roundedRect(
                    palette.dangerContainer, 0, 0, ui.dp(24)));
            TextView warnTitle = ui.sectionTitle("API Key " + providerName + " mancante");
            warnTitle.setTextColor(palette.onDangerContainer);
            warnCard.addView(warnTitle);
            TextView warnSub = ui.sectionSubtitle(pdfAllowed
                    ? "Prima di analizzare un PDF o una foto, inserisci la tua API Key " + providerName + " nella sezione Impostazioni."
                    : "Prima di analizzare una foto, inserisci la tua API Key " + providerName + " nella sezione Impostazioni.");
            warnSub.setTextColor(palette.onDangerContainer);
            warnCard.addView(warnSub);

            Button goSettings = ui.createPrimaryButton("Vai a Impostazioni");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ui.dp(12);
            goSettings.setOnClickListener(v -> host.switchToTab(MainActivity.TAB_SETTINGS));
            warnCard.addView(goSettings, lp);
            col.addView(warnCard);
        }

        int currentDbCount = host.getDb().getAllItems().size();
        boolean isStockEmpty = (currentDbCount == 0);

        LinearLayout scanCard = ui.createCard();
        scanCard.addView(ui.createSectionHeader(
                R.drawable.ic_ai,
                isStockEmpty
                        ? (pdfAllowed ? "Inizializza giacenza (Foto o PDF)" : "Inizializza giacenza")
                        : "Confronta giacenza",
                "Brand: " + prefs.getBrand()
                        + "  •  In stock: " + currentDbCount
                        + (pdfAllowed
                        ? "\nScatta una foto del foglio, sceglila dalla galleria o carica un PDF."
                        : "\nScatta una foto del foglio o sceglila dalla galleria."),
                palette.primaryContainer,
                palette.onPrimaryContainer));

        LinearLayout fileBox = new LinearLayout(host);
        fileBox.setOrientation(LinearLayout.VERTICAL);
        fileBox.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        fileBox.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(20)));
        LinearLayout.LayoutParams fbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fbLp.topMargin = ui.dp(14);

        TextView fileTv = new TextView(host);
        fileTv.setTextSize(14);
        if (selectedInputUri != null) {
            fileTv.setTextColor(palette.textPrimary);
            fileTv.setTypeface(Typeface.DEFAULT_BOLD);
            String tipo = selectedInputIsImage ? "Foto selezionata" : "PDF selezionato";
            String sizeStr = selectedInputSize > 0
                    ? String.format(Locale.ITALY, " (%.1f KB)", selectedInputSize / 1024.0)
                    : "";
            fileTv.setText(tipo + ":\n" + selectedInputName + sizeStr);
        } else {
            fileTv.setTextColor(palette.textSecondary);
            fileTv.setText(pdfAllowed ? "Nessun PDF o foto selezionata." : "Nessuna foto selezionata.");
        }
        fileBox.addView(fileTv);

        if (selectedInputIsImage && selectedImageThumb != null && !selectedImageThumb.isRecycled()) {
            ImageView previewIv = new ImageView(host);
            previewIv.setImageBitmap(selectedImageThumb);
            previewIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            previewIv.setBackground(ThemePalette.roundedRect(palette.surface, 0, 0, ui.dp(16)));
            previewIv.setClipToOutline(true);
            LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(170));
            pvLp.topMargin = ui.dp(10);
            fileBox.addView(previewIv, pvLp);
        }
        scanCard.addView(fileBox, fbLp);

        LinearLayout sourceRow = new LinearLayout(host);
        sourceRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = ui.dp(12);

        Button cameraBtn = ui.createSecondaryButton("Scatta");
        cameraBtn.setEnabled(!isAnalyzing);
        cameraBtn.setOnClickListener(v -> launchCameraCapture());

        Button pickImgBtn = ui.createSecondaryButton("Galleria");
        pickImgBtn.setEnabled(!isAnalyzing);
        pickImgBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            host.startActivityForResult(intent, MainActivity.REQ_PICK_IMAGE);
        });

        // Ordine: Scatta prima, Galleria dopo (PDF opzionale in fondo solo con Cheats/Debug)
        if (pdfAllowed) {
            Button pickPdfBtn = ui.createSecondaryButton("PDF");
            pickPdfBtn.setEnabled(!isAnalyzing);
            pickPdfBtn.setOnClickListener(v -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/pdf");
                host.startActivityForResult(intent, MainActivity.REQ_PICK_PDF);
            });

            LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b1Lp.rightMargin = ui.dp(4);
            LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b2Lp.leftMargin = ui.dp(4);
            b2Lp.rightMargin = ui.dp(4);
            LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b3Lp.leftMargin = ui.dp(4);

            sourceRow.addView(cameraBtn, b1Lp);
            sourceRow.addView(pickImgBtn, b2Lp);
            sourceRow.addView(pickPdfBtn, b3Lp);
        } else {
            ui.addTwoButtons(sourceRow, cameraBtn, pickImgBtn);
        }
        scanCard.addView(sourceRow, srLp);

        boolean canRun = (!isAnalyzing && selectedInputUri != null);

        if (isStockEmpty) {
            Button initBtn = ui.createPrimaryButton(
                    isAnalyzing ? "Analisi in corso..." : ("Inizializza giacenza con " + providerName));
            initBtn.setEnabled(canRun);
            initBtn.setAlpha(canRun ? 1f : 0.5f);
            LinearLayout.LayoutParams anLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            anLp.topMargin = ui.dp(10);
            initBtn.setOnClickListener(v -> startDocumentAnalysis(false));
            scanCard.addView(initBtn, anLp);
        } else {
            // Quando lo stock esiste già, esegue sempre il confronto diretto senza pulsante "Inizializza da zero"
            Button updateStockBtn = ui.createPrimaryButton(
                    isAnalyzing ? "Analisi in corso..." : "Confronta e aggiorna giacenza");
            updateStockBtn.setEnabled(canRun);
            updateStockBtn.setAlpha(canRun ? 1f : 0.5f);
            LinearLayout.LayoutParams upLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            upLp.topMargin = ui.dp(10);
            updateStockBtn.setOnClickListener(v -> startDocumentAnalysis(true));
            scanCard.addView(updateStockBtn, upLp);
        }

        if (isAnalyzing) {
            LinearLayout loadBox = new LinearLayout(host);
            loadBox.setOrientation(LinearLayout.VERTICAL);
            loadBox.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
            loadBox.setBackground(ThemePalette.roundedRect(
                    palette.primaryContainer, 0, 0, ui.dp(20)));
            LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lbLp.topMargin = ui.dp(14);

            LinearLayout headerRow = new LinearLayout(host);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);

            ProgressBar spinner = new ProgressBar(host);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(palette.accent));
            headerRow.addView(spinner, new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)));

            aiProgressStageTv = new TextView(host);
            aiProgressStageTv.setText(aiProgressStage.isEmpty() ? "Avvio analisi..." : aiProgressStage);
            aiProgressStageTv.setTextColor(palette.textPrimary);
            aiProgressStageTv.setTextSize(13);
            aiProgressStageTv.setTypeface(Typeface.DEFAULT_BOLD);
            aiProgressStageTv.setPadding(ui.dp(10), 0, ui.dp(8), 0);
            headerRow.addView(aiProgressStageTv, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            aiProgressPercentTv = new TextView(host);
            aiProgressPercentTv.setText(aiProgressValue + "%");
            aiProgressPercentTv.setTextColor(palette.accent);
            aiProgressPercentTv.setTextSize(13);
            aiProgressPercentTv.setTypeface(Typeface.DEFAULT_BOLD);
            headerRow.addView(aiProgressPercentTv);

            loadBox.addView(headerRow);

            aiProgressBar = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
            aiProgressBar.setIndeterminate(false);
            aiProgressBar.setMax(100);
            aiProgressBar.setProgress(aiProgressValue);
            aiProgressBar.setProgressTintList(ColorStateList.valueOf(palette.accent));
            aiProgressBar.setProgressBackgroundTintList(ColorStateList.valueOf(palette.border));
            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(10));
            pbLp.topMargin = ui.dp(10);
            loadBox.addView(aiProgressBar, pbLp);

            TextView bgHintTv = new TextView(host);
            bgHintTv.setText("Puoi anche chiudere l'app: ti avvisiamo noi appena è pronto.");
            bgHintTv.setTextColor(palette.textSecondary);
            bgHintTv.setTextSize(12);
            LinearLayout.LayoutParams bhLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bhLp.topMargin = ui.dp(8);
            loadBox.addView(bgHintTv, bhLp);

            scanCard.addView(loadBox, lbLp);
        }

        if (!lastAiStatus.isEmpty()) {
            TextView statusTv = new TextView(host);
            statusTv.setText(lastAiStatus);
            statusTv.setTextSize(13);
            statusTv.setTextColor(palette.textSecondary);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stLp.topMargin = ui.dp(12);
            scanCard.addView(statusTv, stLp);
        }

        col.addView(scanCard);
        scroll.addView(col);
        return scroll;
    }

    // ==================== SELEZIONE INPUT (PDF / FOTO / CAMERA) ====================

    /** Registra il PDF selezionato tramite SAF e aggiorna la card di anteprima. */
    public void onPdfPicked(Uri uri) {
        selectedInputUri = uri;
        selectedInputIsImage = false;
        selectedInputMime = "application/pdf";
        selectedImageThumb = null;
        MediaHelper.FileMeta meta = MediaHelper.readFileMetadata(host, uri, "documento.pdf");
        selectedInputName = meta.name;
        selectedInputSize = meta.size;
        lastAiStatus = "";
        host.renderActiveTab();
    }

    /** Registra un'immagine scelta dalla galleria e avvia il caricamento asincrono della miniatura. */
    public void onImagePicked(Uri uri) {
        selectedInputUri = uri;
        selectedInputIsImage = true;
        String detected = host.getContentResolver().getType(uri);
        selectedInputMime = (detected != null && detected.startsWith("image/")) ? detected : "image/jpeg";
        selectedImageThumb = null;
        MediaHelper.FileMeta meta = MediaHelper.readFileMetadata(host, uri, "immagine.jpg");
        selectedInputName = meta.name;
        selectedInputSize = meta.size;
        lastAiStatus = "";
        loadSelectedImagePreviewAsync(uri);
        host.renderActiveTab();
    }

    /** Verifica il file temporaneo scritto dalla fotocamera tramite {@link LocalFileProvider} e lo imposta come input. */
    public void onCameraPhotoCaptured() {
        if (pendingCameraFileName == null) return;
        File photoFile = LocalFileProvider.getCameraFile(host, pendingCameraFileName);
        if (!photoFile.exists() || photoFile.length() == 0) {
            host.ui().toast("Foto non acquisita, riprova.");
            return;
        }
        selectedInputUri = LocalFileProvider.getUriForCameraFile(host, pendingCameraFileName);
        selectedInputName = pendingCameraFileName;
        selectedInputSize = photoFile.length();
        selectedInputMime = "image/jpeg";
        selectedInputIsImage = true;
        selectedImageThumb = null;
        lastAiStatus = "";
        loadSelectedImagePreviewAsync(selectedInputUri);
        if (host.isTabActive(MainActivity.TAB_AI)) {
            host.renderActiveTab();
        }
    }

    /** Prepara un URI temporaneo sicuro tramite {@link LocalFileProvider} e avvia l'app Fotocamera di sistema. */
    private void launchCameraCapture() {
        try {
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String fileName = "Foto_" + ts + ".jpg";
            LocalFileProvider.cleanupOldCaptures(host, null);
            File target = LocalFileProvider.getCameraFile(host, fileName);
            if (target.exists()) target.delete();

            Uri photoUri = LocalFileProvider.getUriForCameraFile(host, fileName);
            pendingCameraFileName = fileName;

            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
            intent.setClipData(ClipData.newRawUri("photo", photoUri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            host.startActivityForResult(intent, MainActivity.REQ_TAKE_PHOTO);
        } catch (Exception e) {
            AppLogger.e("CAMERA", "Errore avvio fotocamera", e);
            host.ui().toast("Impossibile avviare la fotocamera: " + e.getMessage());
        }
    }

    /** Decodifica in background una miniatura orientata (max 640px) per l'anteprima nella card AI. */
    private void loadSelectedImagePreviewAsync(Uri uri) {
        host.getExecutor().execute(() -> {
            Bitmap thumb = MediaHelper.decodeOrientedBitmap(host, uri, 640);
            host.getMainHandler().post(() -> {
                if (uri.equals(selectedInputUri)) {
                    selectedImageThumb = thumb;
                    if (host.isTabActive(MainActivity.TAB_AI)) {
                        host.renderActiveTab();
                    }
                } else if (thumb != null) {
                    thumb.recycle();
                }
            });
        });
    }

    // ==================== PROGRESS & SERVIZIO GEMINI IN BACKGROUND ====================

    /** Riprende l'avvio dell'analisi subito dopo la risposta dell'utente al permesso notifiche (Android 13+). */
    public void onNotificationPermissionResult() {
        if (pendingCompareModeAfterPerm != null) {
            boolean mode = pendingCompareModeAfterPerm;
            pendingCompareModeAfterPerm = null;
            launchBackgroundAnalysis(mode);
        }
    }

    /**
     * Avvia l'analisi Gemini tramite {@link GeminiAnalysisService} (foreground service con barra
     * di avanzamento in notifica e avviso al termine se l'utente esce dall'app).
     *
     * @param compareMode {@code true} per confrontare col DB attuale (diff); {@code false} per inizializzare.
     */
    private void startDocumentAnalysis(boolean compareMode) {
        UiKit ui = host.ui();
        if (GeminiAnalysisService.isRunning() || isAnalyzing) {
            return;
        }
        if (selectedInputUri == null) {
            ui.toast("Seleziona prima una foto.");
            return;
        }
        String providerName = host.getPrefs().getActiveAiProviderDisplayName();
        if (!host.getPrefs().isActiveAiPrivacyConsentAccepted()) {
            ui.toast("Accetta prima l'informativa privacy per " + providerName + " in Impostazioni → Informazioni → Informativa Privacy.");
            return;
        }
        String apiKey = host.getPrefs().getActiveAiApiKey();
        if (apiKey.isEmpty()) {
            ui.toast("Inserisci la API Key " + providerName + " nelle Impostazioni.");
            return;
        }

        // Su Android 13+ chiedi il permesso notifiche una sola volta in modo semplice e non bloccante
        if (Build.VERSION.SDK_INT >= 33
                && !askedNotificationPermThisSession
                && host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            askedNotificationPermThisSession = true;
            pendingCompareModeAfterPerm = compareMode;
            host.requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    MainActivity.REQ_POST_NOTIFICATIONS);
            return;
        }

        launchBackgroundAnalysis(compareMode);
    }

    private void launchBackgroundAnalysis(boolean compareMode) {
        UiKit ui = host.ui();
        if (selectedInputUri == null || GeminiAnalysisService.isRunning()) {
            return;
        }
        String providerName = host.getPrefs().getActiveAiProviderDisplayName();
        if (!host.getPrefs().isActiveAiPrivacyConsentAccepted()) {
            ui.toast("Accetta prima l'informativa privacy per " + providerName + " in Impostazioni → Informazioni → Informativa Privacy.");
            return;
        }
        String apiKey = host.getPrefs().getActiveAiApiKey();
        if (apiKey.isEmpty()) {
            ui.toast("Inserisci la API Key " + providerName + " nelle Impostazioni.");
            return;
        }

        final Uri uri = selectedInputUri;
        final boolean isImg = selectedInputIsImage;
        final String fallbackMime = selectedInputMime;
        final String srcName = selectedInputName != null ? selectedInputName : "";
        final String brand = host.getPrefs().getBrand();
        final String aiProvider = host.getPrefs().getAiProvider();

        GeminiAnalysisService.setListener(serviceListener);
        boolean started = GeminiAnalysisService.startAnalysis(
                host, uri, isImg, fallbackMime, srcName, aiProvider, apiKey, brand, compareMode,
                host.getPrefs().isActiveAiPrivacyConsentAccepted());
        if (!started) {
            ui.toast("Impossibile avviare l'analisi. Riprova.");
            return;
        }

        isAnalyzing = true;
        aiProgressValue = GeminiAnalysisService.getCurrentProgress();
        aiProgressStage = GeminiAnalysisService.getCurrentStage();
        lastAiStatus = "";
        setKeepScreenOn(true);
        host.renderActiveTab();
    }

    /** Consuma un eventuale risultato completato dal servizio in background e apre subito il riepilogo. */
    public void consumePendingServiceOutcome() {
        if (host.isFinishing() || host.isDestroyed()) {
            return;
        }
        GeminiAnalysisService.PendingOutcome outcome = GeminiAnalysisService.consumePendingOutcome();
        if (outcome == null) {
            if (isAnalyzing && !GeminiAnalysisService.isRealAnalysisRunning()) {
                isAnalyzing = false;
                setKeepScreenOn(false);
                if (host.isTabActive(MainActivity.TAB_AI)) {
                    host.renderActiveTab();
                }
            }
            return;
        }

        GeminiAnalysisService.cancelDoneNotification(host);
        setKeepScreenOn(false);
        isAnalyzing = false;
        aiProgressValue = 100;
        aiProgressStage = "Completato!";

        if (selectedInputName == null && outcome.sourceName != null && !outcome.sourceName.isEmpty()) {
            selectedInputName = outcome.sourceName;
        }

        UiKit ui = host.ui();
        if (outcome.isError()) {
            lastAiStatus = "Errore: " + outcome.errorMessage;
            if (host.isTabActive(MainActivity.TAB_AI)) {
                host.renderActiveTab();
            }
            ui.toast("Errore analisi: " + outcome.errorMessage);
            return;
        }

        GeminiClient.AnalysisResult res = outcome.result;
        if (res == null || res.items == null || res.items.isEmpty()) {
            String negNote = (res != null && res.ignoredNegativeCount > 0)
                    ? " (" + res.ignoredNegativeCount + " ignorat"
                    + (res.ignoredNegativeCount == 1 ? "o" : "i") + " perché < 0)"
                    : "";
            lastAiStatus = "Nessun articolo valido trovato" + negNote + ".";
            if (host.isTabActive(MainActivity.TAB_AI)) {
                host.renderActiveTab();
            }
            ui.toast("Nessun articolo valido trovato" + negNote + ".");
            return;
        }

        String negNote = res.ignoredNegativeCount > 0
                ? " (" + res.ignoredNegativeCount + " ignorat"
                + (res.ignoredNegativeCount == 1 ? "o" : "i") + " perché < 0)"
                : "";
        lastAiStatus = "Estratti " + res.items.size() + " articoli" + negNote + ".";
        AppLogger.i("AI", "Estratti " + res.items.size() + " articoli" + negNote);
        if (host.isTabActive(MainActivity.TAB_AI)) {
            host.renderActiveTab();
        }
        handleAiExtractedList(res.items, outcome.compareMode);
    }

    /** Mantiene lo schermo attivo solo durante l'analisi AI per evitare che Android 15+ tagli il socket TCP. */
    private void setKeepScreenOn(boolean keepOn) {
        if (host.getWindow() == null) return;
        if (keepOn) {
            host.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            host.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    // ==================== RISOLUZIONE NULL, DIFF & CONFERMA ====================

    /**
     * Controlla se l'AI ha restituito articoli con quantità {@code null} (illeggibile): in tal caso
     * apre il dialog di compilazione manuale prima di proseguire verso il diff o la lista di conferma.
     */
    private void handleAiExtractedList(List<StockItem> items, boolean compareMode) {
        List<StockItem> nullItems = new ArrayList<>();
        for (StockItem item : items) {
            if (item.quantita == null) {
                nullItems.add(item);
            }
        }

        if (!nullItems.isEmpty()) {
            showFillNullStockDialog(items, nullItems, compareMode);
        } else {
            proceedAfterNullResolution(items, compareMode);
        }
    }

    /**
     * Smista la lista completa (senza quantità null) al flusso corretto:
     * in modalità confronto calcola il diff (salvando subito uno snapshot se lo stock è identico),
     * altrimenti apre il dialog di conferma per inizializzare o sovrascrivere l'inventario.
     */
    private void proceedAfterNullResolution(List<StockItem> items, boolean compareMode) {
        UiKit ui = host.ui();
        StockDbHelper db = host.getDb();

        if (items.isEmpty()) {
            clearSelectedInput();
            ui.toast("Tutti gli articoli sono stati ignorati.");
            host.renderActiveTab();
            return;
        }
        List<StockItem> existing = db.getAllItems();
        if (compareMode && !existing.isEmpty()) {
            StockDiffHelper.DiffResult diff = StockDiffHelper.computeDiff(existing, items);
            if (!diff.hasChanges()) {
                long snapTime = System.currentTimeMillis();
                String brand = host.getPrefs().getBrand();
                String src = selectedInputName != null ? selectedInputName : "";
                String lbl = "Verifica AI (nessuna modifica)";
                db.saveSnapshotWithTimestamp(snapTime, lbl, brand, src, existing);
                db.saveDiffEvent(snapTime, "AI_CHECK_UNCHANGED", "Verifica AI", brand, src, new ArrayList<>());
                host.getSyncController().pushSnapshotAsync(snapTime, lbl, brand, src, existing);
                clearSelectedInput();
                ui.toast("Nessuna differenza: stock già identico (snapshot salvato).");
                lastAiStatus = "Confronto completato: " + diff.unchangedCount
                        + " articoli invariati. Snapshot del giorno salvato.";
                host.renderActiveTab();
                return;
            }
            showStockDiffConfirmDialog(diff);
        } else {
            boolean overwriteExisting = !existing.isEmpty();
            showAiConfirmListDialog(items, overwriteExisting);
        }
    }

    /**
     * Dialog bloccante che permette all'utente di inserire manualmente le quantità che Gemini non
     * è riuscito a leggere (oppure digitare {@code -1} per escludere l'articolo).
     */
    private void showFillNullStockDialog(List<StockItem> allItems,
                                         List<StockItem> nullItems,
                                         boolean compareMode) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Stock mancante (" + nullItems.size() + ")");

        TextView subtitle = new TextView(host);
        subtitle.setText("Alcuni articoli hanno quantità illeggibile (null). Inserisci lo stock per ciascuno oppure scrivi -1 per ignorare l'articolo:");
        subtitle.setTextColor(palette.textSecondary);
        subtitle.setTextSize(13);
        box.addView(subtitle);

        ScrollView scroll = new ScrollView(host);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(320));
        scLp.topMargin = ui.dp(12);

        LinearLayout listCol = new LinearLayout(host);
        listCol.setOrientation(LinearLayout.VERTICAL);

        final Map<StockItem, EditText> inputMap = new HashMap<>();

        for (StockItem item : nullItems) {
            LinearLayout rowCard = new LinearLayout(host);
            rowCard.setOrientation(LinearLayout.HORIZONTAL);
            rowCard.setGravity(Gravity.CENTER_VERTICAL);
            rowCard.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
            rowCard.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(10)));
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rcLp.bottomMargin = ui.dp(8);

            LinearLayout infoCol = new LinearLayout(host);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            TextView titleTv = new TextView(host);
            titleTv.setText(item.getTitoloPrincipale());
            titleTv.setTextColor(palette.textPrimary);
            titleTv.setTextSize(14);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            infoCol.addView(titleTv);

            TextView subTv = new TextView(host);
            subTv.setText(item.getSottotitolo());
            subTv.setTextColor(palette.textSecondary);
            subTv.setTextSize(12);
            infoCol.addView(subTv);

            rowCard.addView(infoCol, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            EditText qtyInput = ui.createStyledEditText("Qtà");
            qtyInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
            qtyInput.setGravity(Gravity.CENTER);
            rowCard.addView(qtyInput, new LinearLayout.LayoutParams(ui.dp(72), ViewGroup.LayoutParams.WRAP_CONTENT));

            inputMap.put(item, qtyInput);
            listCol.addView(rowCard, rcLp);
        }

        scroll.addView(listCol);
        box.addView(scroll, scLp);

        AlertDialog dialog = ui.showThemedDialog(box, false);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> {
            dialog.dismiss();
            ui.toast("Operazione annullata");
        });

        Button nextBtn = ui.createPrimaryButton("Avanti");
        nextBtn.setOnClickListener(v -> {
            List<StockItem> toIgnore = new ArrayList<>();
            for (StockItem item : nullItems) {
                EditText et = inputMap.get(item);
                String raw = et != null ? et.getText().toString().trim() : "";
                if (raw.isEmpty()) {
                    ui.toast("Inserisci la quantità (o -1 per ignorare) per " + item.getTitoloPrincipale());
                    return;
                }
                try {
                    int val = Integer.parseInt(raw);
                    if (val < 0) toIgnore.add(item);
                    else item.quantita = val;
                } catch (NumberFormatException e) {
                    ui.toast("Valore numerico non valido");
                    return;
                }
            }
            allItems.removeAll(toIgnore);
            dialog.dismiss();
            proceedAfterNullResolution(allItems, compareMode);
        });

        ui.addTwoButtons(btnRow, cancelBtn, nextBtn);
        box.addView(btnRow);
    }

    /**
     * Mostra il riepilogo interattivo delle differenze (aumenti in verde, cali in ambra, nuovi in accento,
     * articoli mancanti in rosso) con checkbox individuali per scegliere quali modifiche applicare.
     */
    private void showStockDiffConfirmDialog(StockDiffHelper.DiffResult diff) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Confronto giacenze");

        String summary = String.format(Locale.ITALY,
                "↑ %d aumenti   •   ↓ %d cali   •   + %d nuovi\n✕ %d non nel foglio   •   = %d invariati",
                diff.increaseCount, diff.decreaseCount, diff.newCount,
                diff.missingCount, diff.unchangedCount);
        TextView summaryTv = new TextView(host);
        summaryTv.setText(summary);
        summaryTv.setTextColor(palette.textSecondary);
        summaryTv.setTextSize(12);
        summaryTv.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(summaryTv);

        TextView hintTv = new TextView(host);
        hintTv.setText("Spunta le modifiche da confermare e applicare allo stock:");
        hintTv.setTextColor(palette.textSecondary);
        hintTv.setTextSize(12);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = ui.dp(4);
        box.addView(hintTv, hLp);

        ScrollView scroll = new ScrollView(host);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(340));
        scLp.topMargin = ui.dp(10);

        LinearLayout listCol = new LinearLayout(host);
        listCol.setOrientation(LinearLayout.VERTICAL);

        int colorGreen = Color.parseColor("#16A34A");
        int colorAmber = Color.parseColor("#D97706");

        for (StockDiffHelper.DiffEntry entry : diff.entries) {
            StockItem ref = (entry.newItem != null) ? entry.newItem : entry.existingItem;

            int badgeBg;
            int badgeFg;
            String badgeText;
            String detailLine;

            if (entry.type == StockDiffHelper.ChangeType.INCREASE) {
                int oldQ = entry.existingItem.quantita != null ? entry.existingItem.quantita : 0;
                int newQ = entry.newItem.quantita != null ? entry.newItem.quantita : 0;
                badgeBg = colorGreen;
                badgeFg = Color.WHITE;
                badgeText = oldQ + " → " + newQ + " (+" + (newQ - oldQ) + ")";
                detailLine = ref.getSottotitolo();
            } else if (entry.type == StockDiffHelper.ChangeType.DECREASE) {
                int oldQ = entry.existingItem.quantita != null ? entry.existingItem.quantita : 0;
                int newQ = entry.newItem.quantita != null ? entry.newItem.quantita : 0;
                badgeBg = colorAmber;
                badgeFg = Color.WHITE;
                badgeText = oldQ + " → " + newQ + " (-" + (oldQ - newQ) + ")";
                detailLine = ref.getSottotitolo();
            } else if (entry.type == StockDiffHelper.ChangeType.NEW_ITEM) {
                int newQ = entry.newItem.quantita != null ? entry.newItem.quantita : 0;
                badgeBg = palette.accent;
                badgeFg = palette.accentText;
                badgeText = "NUOVO: " + newQ;
                detailLine = ref.getSottotitolo();
            } else {
                int oldQ = entry.existingItem.quantita != null ? entry.existingItem.quantita : 0;
                badgeBg = palette.danger;
                badgeFg = Color.WHITE;
                badgeText = "ELIMINA";
                detailLine = ref.getSottotitolo() + "  •  Non nel foglio (era " + oldQ + ")";
            }

            LinearLayout rowCard = new LinearLayout(host);
            rowCard.setOrientation(LinearLayout.HORIZONTAL);
            rowCard.setGravity(Gravity.CENTER_VERTICAL);
            rowCard.setPadding(ui.dp(8), ui.dp(9), ui.dp(10), ui.dp(9));
            int borderCol = (entry.type == StockDiffHelper.ChangeType.MISSING_DELETE)
                    ? palette.danger : palette.border;
            rowCard.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, borderCol, ui.dp(1), ui.dp(10)));
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rcLp.bottomMargin = ui.dp(8);

            CheckBox cb = new CheckBox(host);
            cb.setChecked(entry.selected);
            cb.setButtonTintList(ColorStateList.valueOf(
                    entry.type == StockDiffHelper.ChangeType.MISSING_DELETE ? palette.danger : palette.accent));
            cb.setOnCheckedChangeListener((btn, checked) -> entry.selected = checked);
            rowCard.addView(cb);

            LinearLayout infoCol = new LinearLayout(host);
            infoCol.setOrientation(LinearLayout.VERTICAL);
            infoCol.setPadding(ui.dp(4), 0, ui.dp(8), 0);

            TextView titleTv = new TextView(host);
            titleTv.setText(ref.getTitoloPrincipale());
            titleTv.setTextColor(palette.textPrimary);
            titleTv.setTextSize(13);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            infoCol.addView(titleTv);

            TextView subTv = new TextView(host);
            subTv.setText(detailLine);
            subTv.setTextColor(palette.textSecondary);
            subTv.setTextSize(11);
            infoCol.addView(subTv);

            rowCard.addView(infoCol, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView badge = new TextView(host);
            badge.setText(badgeText);
            badge.setTextSize(11);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setTextColor(badgeFg);
            badge.setGravity(Gravity.CENTER);
            badge.setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4));
            badge.setBackground(ThemePalette.roundedRect(badgeBg, 0, 0, ui.dp(8)));
            rowCard.addView(badge);

            rowCard.setOnClickListener(v -> cb.setChecked(!cb.isChecked()));
            listCol.addView(rowCard, rcLp);
        }

        scroll.addView(listCol);
        box.addView(scroll, scLp);

        AlertDialog dialog = ui.showThemedDialog(box, false);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> {
            dialog.dismiss();
            ui.toast("Aggiornamento annullato");
        });

        Button applyBtn = ui.createPrimaryButton("Applica selezionati");
        applyBtn.setOnClickListener(v -> {
            List<StockItem> toInsert = new ArrayList<>();
            List<StockItem> toUpdate = new ArrayList<>();
            List<StockItem> toDeleteItems = new ArrayList<>();

            for (StockDiffHelper.DiffEntry entry : diff.entries) {
                if (!entry.selected) continue;
                if (entry.type == StockDiffHelper.ChangeType.NEW_ITEM) {
                    toInsert.add(entry.newItem);
                } else if (entry.type == StockDiffHelper.ChangeType.INCREASE
                        || entry.type == StockDiffHelper.ChangeType.DECREASE) {
                    toUpdate.add(new StockItem(
                            entry.existingItem.id,
                            entry.existingItem.codiceProdotto,
                            entry.existingItem.nomeTelefono,
                            entry.existingItem.memoria,
                            entry.existingItem.colore,
                            entry.newItem.quantita));
                } else if (entry.type == StockDiffHelper.ChangeType.MISSING_DELETE) {
                    toDeleteItems.add(entry.existingItem);
                }
            }

            if (toInsert.isEmpty() && toUpdate.isEmpty() && toDeleteItems.isEmpty()) {
                ui.toast("Nessuna modifica selezionata.");
                return;
            }

            dialog.dismiss();

            if (!toDeleteItems.isEmpty()) {
                showConfirmDiffDeletionsDialog(toInsert, toUpdate, toDeleteItems);
            } else {
                commitDiffChanges(toInsert, toUpdate, new HashSet<>());
            }
        });

        ui.addTwoButtons(btnRow, cancelBtn, applyBtn);
        box.addView(btnRow);
    }

    /**
     * Secondo passaggio di sicurezza quando l'utente ha selezionato articoli da eliminare:
     * consente di confermare tutto, applicare solo inserimenti/aggiornamenti senza eliminare o annullare.
     */
    private void showConfirmDiffDeletionsDialog(List<StockItem> toInsert,
                                                List<StockItem> toUpdate,
                                                List<StockItem> toDeleteItems) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Conferma cancellazione (" + toDeleteItems.size() + ")");

        StringBuilder sb = new StringBuilder();
        sb.append("I seguenti articoli non compaiono nel nuovo foglio e verranno eliminati dallo stock:\n\n");
        for (StockItem it : toDeleteItems) {
            sb.append("• ").append(it.getTitoloPrincipale())
                    .append(" (").append(it.colore).append(" - ")
                    .append(it.codiceProdotto).append(")\n");
        }

        ScrollView sc = new ScrollView(host);
        TextView msg = new TextView(host);
        msg.setText(sb.toString().trim());
        msg.setTextColor(palette.textSecondary);
        msg.setTextSize(13);
        sc.addView(msg);
        int scHeight = toDeleteItems.size() > 6 ? ui.dp(220) : ViewGroup.LayoutParams.WRAP_CONTENT;
        box.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scHeight));

        AlertDialog dialog = ui.showThemedDialog(box, false);

        Button confirmDelBtn = ui.createPrimaryButton("Conferma tutto (incluse eliminazioni)");
        confirmDelBtn.setBackground(ThemePalette.roundedRect(palette.danger, 0, 0, ui.dp(10)));
        confirmDelBtn.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = ui.dp(14);
        confirmDelBtn.setOnClickListener(v -> {
            Set<Long> deleteIds = new HashSet<>();
            for (StockItem it : toDeleteItems) deleteIds.add(it.id);
            dialog.dismiss();
            commitDiffChanges(toInsert, toUpdate, deleteIds);
        });
        box.addView(confirmDelBtn, lp1);

        if (!toInsert.isEmpty() || !toUpdate.isEmpty()) {
            Button keepBtn = ui.createSecondaryButton("Applica modifiche SENZA eliminare");
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.topMargin = ui.dp(8);
            keepBtn.setOnClickListener(v -> {
                dialog.dismiss();
                commitDiffChanges(toInsert, toUpdate, new HashSet<>());
            });
            box.addView(keepBtn, lp2);
        }

        Button cancelBtn = ui.createSecondaryButton("Annulla");
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp3.topMargin = ui.dp(8);
        cancelBtn.setOnClickListener(v -> {
            dialog.dismiss();
            ui.toast("Operazione annullata");
        });
        box.addView(cancelBtn, lp3);
    }

    /**
     * Applica il diff al database SQLite, salva un backup preventivo se è il primo snapshot in assoluto,
     * registra lo snapshot post-aggiornamento e reindirizza alla scheda Stock.
     */
    private void commitDiffChanges(List<StockItem> toInsert,
                                   List<StockItem> toUpdate,
                                   Set<Long> toDeleteIds) {
        StockDbHelper db = host.getDb();
        String brand = host.getPrefs().getBrand();

        if (db.getSnapshotCount() == 0) {
            List<StockItem> before = db.getAllItems();
            if (!before.isEmpty()) {
                long preTime = System.currentTimeMillis();
                db.saveSnapshotWithTimestamp(preTime, "Backup pre-aggiornamento", brand, "", before);
                host.getSyncController().pushSnapshotAsync(preTime, "Backup pre-aggiornamento", brand, "", before);
            }
        }

        // Mappa le quantità precedenti prima dell'applyDiff per registrare il delta esatto nel Diario
        Map<Long, Integer> oldQtyById = new HashMap<>();
        for (StockItem ex : db.getAllItems()) {
            oldQtyById.put(ex.id, ex.quantita != null ? ex.quantita : 0);
        }

        List<StockItem> deletedItems = db.getItemsByIds(toDeleteIds);
        db.applyDiff(toInsert, toUpdate, toDeleteIds);

        String label = selectedInputIsImage ? "Confronto Foto" : "Confronto PDF";
        String sourceFile = selectedInputName != null ? selectedInputName : "";
        List<StockItem> postAll = db.getAllItems();
        long snapTime = System.currentTimeMillis();
        db.saveSnapshotWithTimestamp(snapTime, label, brand, sourceFile, postAll);

        List<StockDbHelper.DiffChangeItem> diaryChanges = new ArrayList<>();
        if (toUpdate != null) {
            for (StockItem upd : toUpdate) {
                int oldQ = oldQtyById.containsKey(upd.id) ? oldQtyById.get(upd.id) : 0;
                int newQ = upd.quantita != null ? upd.quantita : 0;
                if (newQ != oldQ) {
                    diaryChanges.add(new StockDbHelper.DiffChangeItem(
                            newQ > oldQ ? "INCREASE" : "DECREASE",
                            upd.codiceProdotto, upd.nomeTelefono, upd.memoria, upd.colore,
                            oldQ, newQ));
                }
            }
        }
        if (toInsert != null) {
            for (StockItem ins : toInsert) {
                int newQ = ins.quantita != null ? ins.quantita : 0;
                diaryChanges.add(new StockDbHelper.DiffChangeItem(
                        "NEW_ITEM",
                        ins.codiceProdotto, ins.nomeTelefono, ins.memoria, ins.colore,
                        0, newQ));
            }
        }
        if (deletedItems != null) {
            for (StockItem del : deletedItems) {
                int oldQ = del.quantita != null ? del.quantita : 0;
                diaryChanges.add(new StockDbHelper.DiffChangeItem(
                        "REMOVED",
                        del.codiceProdotto, del.nomeTelefono, del.memoria, del.colore,
                        oldQ, 0));
            }
        }
        db.saveDiffEvent(snapTime, "AI_DIFF", label, brand, sourceFile, diaryChanges);

        // Sincronizza diff incrementale + snapshot sul server DiamondSync se autenticato
        List<StockItem> upsertItems = new ArrayList<>();
        if (toInsert != null) upsertItems.addAll(toInsert);
        if (toUpdate != null) upsertItems.addAll(toUpdate);
        host.getSyncController().pushIncrementalDiff(upsertItems, deletedItems);
        host.getSyncController().pushSnapshotAsync(snapTime, label, brand, sourceFile, postAll);

        clearSelectedInput();
        lastAiStatus = "";

        host.ui().toast(String.format(Locale.ITALY,
                "Stock aggiornato (%d mod., %d nuovi, %d elim.) • Snapshot salvato",
                toUpdate.size(), toInsert.size(), toDeleteIds.size()));
        host.switchToTab(MainActivity.TAB_STOCK);
    }

    /**
     * Mostra l'elenco completo degli articoli estratti dall'AI per la conferma finale in modalità
     * "Inizializza giacenza" (o sovrascrittura totale dello stock con salvataggio automatico di snapshot).
     */
    private void showAiConfirmListDialog(List<StockItem> items, boolean overwriteExisting) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        StockDbHelper db = host.getDb();

        LinearLayout box = ui.createDialogContainer(
                (overwriteExisting ? "Inizializza da zero (" : "Elementi rilevati (")
                        + items.size() + ")");

        TextView subtitle = new TextView(host);
        subtitle.setText(overwriteExisting
                ? "Attenzione: confermando, lo stock attuale verrà sostituito con questi articoli:"
                : "Controlla tutti gli articoli estratti prima di salvarli nel database locale:");
        subtitle.setTextColor(overwriteExisting ? palette.danger : palette.textSecondary);
        subtitle.setTextSize(13);
        box.addView(subtitle);

        ScrollView scroll = new ScrollView(host);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(340));
        scLp.topMargin = ui.dp(12);

        LinearLayout listCol = new LinearLayout(host);
        listCol.setOrientation(LinearLayout.VERTICAL);

        for (StockItem item : items) {
            LinearLayout rowCard = new LinearLayout(host);
            rowCard.setOrientation(LinearLayout.HORIZONTAL);
            rowCard.setGravity(Gravity.CENTER_VERTICAL);
            rowCard.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
            rowCard.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(10)));
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rcLp.bottomMargin = ui.dp(8);

            LinearLayout infoCol = new LinearLayout(host);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            TextView titleTv = new TextView(host);
            titleTv.setText(item.getTitoloPrincipale());
            titleTv.setTextColor(palette.textPrimary);
            titleTv.setTextSize(14);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            infoCol.addView(titleTv);

            TextView subTv = new TextView(host);
            subTv.setText(item.getSottotitolo());
            subTv.setTextColor(palette.textSecondary);
            subTv.setTextSize(12);
            infoCol.addView(subTv);

            rowCard.addView(infoCol, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView qtyBadge = new TextView(host);
            qtyBadge.setText(String.valueOf(item.quantita != null ? item.quantita : 0));
            qtyBadge.setTextSize(15);
            qtyBadge.setTypeface(Typeface.DEFAULT_BOLD);
            qtyBadge.setTextColor(palette.accentText);
            qtyBadge.setGravity(Gravity.CENTER);
            qtyBadge.setMinWidth(ui.dp(38));
            qtyBadge.setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5));
            qtyBadge.setBackground(ThemePalette.roundedRect(palette.accent, 0, 0, ui.dp(10)));
            rowCard.addView(qtyBadge);

            listCol.addView(rowCard, rcLp);
        }

        scroll.addView(listCol);
        box.addView(scroll, scLp);

        AlertDialog dialog = ui.showThemedDialog(box, false);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> {
            dialog.dismiss();
            ui.toast("Operazione annullata");
        });

        Button confirmAllBtn = ui.createPrimaryButton("Conferma tutti");
        confirmAllBtn.setOnClickListener(v -> {
            String brand = host.getPrefs().getBrand();
            if (overwriteExisting) {
                if (db.getSnapshotCount() == 0) {
                    List<StockItem> before = db.getAllItems();
                    if (!before.isEmpty()) {
                        long preTime = System.currentTimeMillis();
                        db.saveSnapshotWithTimestamp(preTime, "Backup pre-inizializzazione", brand, "", before);
                        host.getSyncController().pushSnapshotAsync(preTime, "Backup pre-inizializzazione", brand, "", before);
                    }
                }
                db.clearAll();
            }
            db.upsertAll(items);

            String label = selectedInputIsImage ? "Inizializzazione Foto" : "Inizializzazione PDF";
            String sourceFile = selectedInputName != null ? selectedInputName : "";
            List<StockItem> postAll = db.getAllItems();
            long snapTime = System.currentTimeMillis();
            db.saveSnapshotWithTimestamp(snapTime, label, brand, sourceFile, postAll);

            List<StockDbHelper.DiffChangeItem> initChanges = new ArrayList<>();
            for (StockItem it : items) {
                int q = it.quantita != null ? it.quantita : 0;
                initChanges.add(new StockDbHelper.DiffChangeItem(
                        "NEW_ITEM", it.codiceProdotto, it.nomeTelefono, it.memoria, it.colore, 0, q));
            }
            db.saveDiffEvent(snapTime, "AI_INIT", label, brand, sourceFile, initChanges);

            host.getSyncController().pushFullStock(false);
            host.getSyncController().pushSnapshotAsync(snapTime, label, brand, sourceFile, postAll);

            clearSelectedInput();
            lastAiStatus = "";

            dialog.dismiss();
            ui.toast("Salvati " + items.size() + " articoli • Snapshot creato");
            host.switchToTab(MainActivity.TAB_STOCK);
        });

        ui.addTwoButtons(btnRow, cancelBtn, confirmAllBtn);
        box.addView(btnRow);
    }
}