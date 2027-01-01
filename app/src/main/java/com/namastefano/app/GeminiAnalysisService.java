package com.namastefano.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Servizio in primo piano ({@code dataSync}) che esegue l'analisi Gemini AI anche quando
 * l'utente mette l'app in background o spegne lo schermo.
 * <ul>
 *   <li>Mostra nella tendina notifiche l'avanzamento live con barra e percentuale;</li>
 *   <li>Al termine, se l'app è in background, invia una notifica chiara e breve per aprire subito il risultato;</li>
 *   <li>Se l'app è aperta in primo piano, consegna direttamente il risultato a {@link AiTabController}.</li>
 * </ul>
 */
public class GeminiAnalysisService extends Service {

    static final String EXTRA_OPEN_AI_RESULT = "open_ai_result";
    private static final String ACTION_RUN_ANALYSIS = "com.namastefano.app.action.RUN_AI_ANALYSIS";
    private static final String ACTION_TEST_SIMULATION = "com.namastefano.app.action.TEST_AI_NOTIF";

    private static final String CHANNEL_PROGRESS = "ai_analysis_progress";
    private static final String CHANNEL_DONE = "ai_analysis_done";
    private static final int NOTIF_ID_PROGRESS = 2101;
    private static final int NOTIF_ID_DONE = 2102;
    private static final int ACCENT_BLUE = Color.parseColor("#2563EB");

    /** Callback ascoltato da {@link AiTabController} mentre l'Activity è visibile. */
    public interface Listener {
        void onProgress(int percent, String stage);
        void onOutcomeReady();
    }

    /** Parametri di un'analisi in attesa di esecuzione nel servizio. */
    static final class JobParams {
        final Uri inputUri;
        final boolean isImage;
        final String fallbackMime;
        final String sourceName;
        final String aiProvider;
        final String apiKey;
        final String brand;
        final boolean compareMode;
        final boolean privacyConsentAccepted;

        JobParams(Uri inputUri, boolean isImage, String fallbackMime, String sourceName,
                  String aiProvider, String apiKey, String brand,
                  boolean compareMode, boolean privacyConsentAccepted) {
            this.inputUri = inputUri;
            this.isImage = isImage;
            this.fallbackMime = fallbackMime;
            this.sourceName = sourceName;
            this.aiProvider = PrefsManager.AI_PROVIDER_CLAUDE.equalsIgnoreCase(aiProvider)
                    ? PrefsManager.AI_PROVIDER_CLAUDE
                    : PrefsManager.AI_PROVIDER_GEMINI;
            this.apiKey = apiKey;
            this.brand = brand;
            this.compareMode = compareMode;
            this.privacyConsentAccepted = privacyConsentAccepted;
        }
    }

    /** Risultato pronto (successo o errore) custodito finché l'Activity non lo consuma. */
    static final class PendingOutcome {
        final GeminiClient.AnalysisResult result;
        final String errorMessage;
        final boolean compareMode;
        final String sourceName;

        PendingOutcome(GeminiClient.AnalysisResult result, String errorMessage,
                       boolean compareMode, String sourceName) {
            this.result = result;
            this.errorMessage = errorMessage;
            this.compareMode = compareMode;
            this.sourceName = sourceName;
        }

        boolean isError() {
            return errorMessage != null;
        }
    }

    // Stato condiviso thread-safe tra Service e MainActivity nello stesso processo
    private static final Object LOCK = new Object();
    private static boolean running = false;
    private static boolean realAnalysisRunning = false;
    private static int currentProgress = 0;
    private static String currentStage = "";
    private static boolean currentIsImage = true;
    private static String currentAiProvider = PrefsManager.AI_PROVIDER_GEMINI;
    private static boolean appInForeground = false;
    private static JobParams queuedJob = null;
    private static PendingOutcome pendingOutcome = null;
    private static Listener activeListener = null;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService worker;
    private Runnable progressTicker;
    private long lastNotifUpdateMs = 0L;
    private String lastNotifStage = "";
    private volatile boolean cancelled = false;

    // ==================== API STATICA CHIAMATA DA UI / MAINACTIVITY ====================

    /** Avvia l'analisi AI (Gemini o Claude) nel servizio in primo piano (ignora doppi avvii e verifica consenso privacy). */
    public static boolean startAnalysis(Context context, Uri inputUri, boolean isImage,
                                        String fallbackMime, String sourceName,
                                        String aiProvider, String apiKey, String brand,
                                        boolean compareMode, boolean privacyConsentAccepted) {
        if (!privacyConsentAccepted) {
            return false;
        }
        String safeProvider = PrefsManager.AI_PROVIDER_CLAUDE.equalsIgnoreCase(aiProvider)
                ? PrefsManager.AI_PROVIDER_CLAUDE
                : PrefsManager.AI_PROVIDER_GEMINI;
        synchronized (LOCK) {
            if (running) return false;
            running = true;
            realAnalysisRunning = true;
            currentIsImage = isImage;
            currentAiProvider = safeProvider;
            currentProgress = 6;
            currentStage = stageForProgress(6, isImage);
            pendingOutcome = null;
            queuedJob = new JobParams(inputUri, isImage, fallbackMime, sourceName,
                    safeProvider, apiKey, brand, compareMode, privacyConsentAccepted);
        }

        Context appCtx = context.getApplicationContext();
        ensureChannels(appCtx);
        cancelDoneNotification(appCtx);

        Intent intent = new Intent(appCtx, GeminiAnalysisService.class);
        intent.setAction(ACTION_RUN_ANALYSIS);
        if (inputUri != null) {
            intent.setData(inputUri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        try {
            appCtx.startForegroundService(intent);
            return true;
        } catch (Throwable t) {
            AppLogger.e("AI", "Impossibile avviare il servizio in background", t);
            synchronized (LOCK) {
                running = false;
                realAnalysisRunning = false;
                queuedJob = null;
            }
            return false;
        }
    }

    /**
     * Avvia una breve simulazione di notifica (solo per test in Debug Mode) che mostra
     * l'avanzamento da 0% a 100% e al termine invia la notifica di completamento.
     */
    public static boolean startNotificationTest(Context context) {
        synchronized (LOCK) {
            if (running) return false;
            running = true;
            realAnalysisRunning = false;
            currentIsImage = true;
            currentProgress = 10;
            currentStage = stageForProgress(10, true);
            queuedJob = null;
        }
        Context appCtx = context.getApplicationContext();
        ensureChannels(appCtx);
        cancelDoneNotification(appCtx);

        Intent intent = new Intent(appCtx, GeminiAnalysisService.class);
        intent.setAction(ACTION_TEST_SIMULATION);
        try {
            appCtx.startForegroundService(intent);
            return true;
        } catch (Throwable t) {
            AppLogger.e("DEBUG", "Errore avvio test notifica", t);
            synchronized (LOCK) {
                running = false;
            }
            return false;
        }
    }

    public static void setAppInForeground(boolean inForeground) {
        synchronized (LOCK) {
            appInForeground = inForeground;
        }
    }

    public static void setListener(Listener listener) {
        synchronized (LOCK) {
            activeListener = listener;
        }
    }

    public static boolean isRunning() {
        synchronized (LOCK) {
            return running;
        }
    }

    /** Restituisce {@code true} solo durante un'analisi Gemini reale (esclude i test notifica Debug). */
    public static boolean isRealAnalysisRunning() {
        synchronized (LOCK) {
            return running && realAnalysisRunning;
        }
    }

    public static int getCurrentProgress() {
        synchronized (LOCK) {
            return currentProgress;
        }
    }

    public static String getCurrentStage() {
        synchronized (LOCK) {
            return currentStage;
        }
    }

    public static boolean hasPendingOutcome() {
        synchronized (LOCK) {
            return pendingOutcome != null;
        }
    }

    public static PendingOutcome consumePendingOutcome() {
        synchronized (LOCK) {
            PendingOutcome out = pendingOutcome;
            pendingOutcome = null;
            return out;
        }
    }

    public static void cancelDoneNotification(Context context) {
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(NOTIF_ID_DONE);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Crea i canali notifica Android 8+ in modo idempotente. */
    public static void ensureChannels(Context context) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        NotificationChannel prog = new NotificationChannel(
                CHANNEL_PROGRESS,
                "Analisi in corso",
                NotificationManager.IMPORTANCE_LOW);
        prog.setDescription("Mostra l'avanzamento mentre Gemini legge il foglio.");
        prog.setShowBadge(false);
        prog.enableVibration(false);
        prog.setSound(null, null);
        nm.createNotificationChannel(prog);

        NotificationChannel done = new NotificationChannel(
                CHANNEL_DONE,
                "Risultato analisi",
                NotificationManager.IMPORTANCE_HIGH);
        done.setDescription("Ti avvisa appena l'analisi della giacenza è pronta.");
        done.setShowBadge(true);
        nm.createNotificationChannel(done);
    }

    /** Etichette brevissime e comprensibili da chiunque. */
    static String stageForProgress(int pct, boolean isImage) {
        if (pct < 20) return isImage ? "Preparazione foto..." : "Lettura file...";
        if (pct < 45) {
            return PrefsManager.AI_PROVIDER_CLAUDE.equals(currentAiProvider)
                    ? "Invio a Claude..."
                    : "Invio a Gemini...";
        }
        if (pct < 72) return "Lettura prodotti...";
        if (pct < 90) return "Controllo quantità...";
        return "Quasi pronto...";
    }

    // ==================== CICLO DI VITA DEL SERVICE ====================

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannels(this);
        worker = Executors.newSingleThreadExecutor();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        cancelled = false;
        String action = (intent != null && intent.getAction() != null) ? intent.getAction() : "";

        // Promozione immediata a ForegroundService (obbligatoria entro 5s su Android 12–17)
        int initPct;
        String initStage;
        synchronized (LOCK) {
            initPct = Math.max(5, currentProgress);
            initStage = currentStage.isEmpty() ? "Avvio analisi..." : currentStage;
        }
        promoteToForeground(buildProgressNotification(initPct, initStage));

        if (ACTION_TEST_SIMULATION.equals(action)) {
            runSimulatedProgressTest();
            return START_NOT_STICKY;
        }

        final JobParams job;
        synchronized (LOCK) {
            job = queuedJob;
            queuedJob = null;
        }

        if (job == null) {
            finishAndStopCleanly();
            return START_NOT_STICKY;
        }

        startProgressTicker(job.isImage);
        executeAnalysisJob(job);
        return START_NOT_STICKY;
    }

    /** Richiesto su Android 15+ se il sistema termina un foreground service dataSync per timeout. */
    @Override
    public void onTimeout(int startId, int fgsType) {
        AppLogger.w("AI", "Timeout sistema sul servizio di analisi in background");
        cancelled = true;
        finishWithOutcome(
                new PendingOutcome(null, "Analisi interrotta dal sistema. Riprova.", true, ""),
                "Analisi non riuscita",
                "Tocca per riprovare.",
                false);
    }

    @Override
    public void onDestroy() {
        cancelled = true;
        stopProgressTicker();
        if (worker != null) {
            worker.shutdownNow();
            worker = null;
        }
        synchronized (LOCK) {
            if (running) {
                running = false;
                realAnalysisRunning = false;
            }
        }
        super.onDestroy();
    }

    // ==================== ESECUZIONE ANALISI & AVANZAMENTO ====================

    private void executeAnalysisJob(JobParams job) {
        AppLogger.i("AI", "Avvio analisi in background (" + (job.isImage ? "foto" : "pdf")
                + ") - provider=" + job.aiProvider + " - brand=" + job.brand);

        worker.execute(() -> {
            try {
                byte[] payloadBytes;
                String mime;
                if (job.isImage) {
                    MediaHelper.PreparedPayload prepared =
                            MediaHelper.prepareImageForAi(getApplicationContext(), job.inputUri, job.fallbackMime);
                    payloadBytes = prepared.bytes;
                    mime = prepared.mimeType;
                } else {
                    payloadBytes = MediaHelper.readUriBytes(getApplicationContext(), job.inputUri);
                    mime = "application/pdf";
                }

                if (cancelled) return;

                updateProgress(26, stageForProgress(26, job.isImage), true);

                GeminiClient.AnalysisResult res = PrefsManager.AI_PROVIDER_CLAUDE.equals(job.aiProvider)
                        ? ClaudeClient.analyzeDocument(payloadBytes, mime, job.apiKey, job.brand,
                                job.privacyConsentAccepted)
                        : GeminiClient.analyzeDocument(payloadBytes, mime, job.apiKey, job.brand,
                                job.privacyConsentAccepted);

                if (cancelled) return;

                // Calcola un riepilogo brevissimo e chiaro per l'eventuale notifica in background
                String[] summary = buildFriendlyCompletionSummary(res, job.compareMode);
                PendingOutcome outcome = new PendingOutcome(res, null, job.compareMode, job.sourceName);
                finishWithOutcome(outcome, summary[0], summary[1], false);
            } catch (Exception e) {
                if (cancelled) return;
                AppLogger.e("AI", "Errore analisi documento", e);
                String msg = (e.getMessage() != null && !e.getMessage().trim().isEmpty())
                        ? e.getMessage().trim()
                        : "Errore imprevisto durante l'analisi.";
                PendingOutcome outcome = new PendingOutcome(null, msg, job.compareMode, job.sourceName);
                finishWithOutcome(outcome, "Analisi non riuscita", "Tocca per riprovare.", false);
            }
        });
    }

    /** Costruisce titolo e testo semplicissimi per la notifica finale. */
    private String[] buildFriendlyCompletionSummary(GeminiClient.AnalysisResult res, boolean compareMode) {
        if (res == null || res.items == null || res.items.isEmpty()) {
            return new String[]{"Nessun articolo trovato", "Tocca per riprovare."};
        }

        boolean hasNullQty = false;
        for (StockItem it : res.items) {
            if (it.quantita == null) {
                hasNullQty = true;
                break;
            }
        }

        if (compareMode && !hasNullQty) {
            StockDbHelper localDb = null;
            try {
                localDb = new StockDbHelper(getApplicationContext());
                List<StockItem> existing = localDb.getAllItems();
                if (!existing.isEmpty()) {
                    StockDiffHelper.DiffResult diff = StockDiffHelper.computeDiff(existing, res.items);
                    if (!diff.hasChanges()) {
                        return new String[]{"Tutto aggiornato", "Nessuna differenza trovata."};
                    }
                    int count = diff.entries.size();
                    String body = (count == 1)
                            ? "Trovata 1 differenza. Tocca per vedere."
                            : ("Trovate " + count + " differenze. Tocca per vedere.");
                    return new String[]{"Controllo pronto", body};
                }
            } catch (Throwable ignored) {
            } finally {
                if (localDb != null) {
                    try {
                        localDb.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        int n = res.items.size();
        String body = (n == 1)
                ? "Trovato 1 articolo. Tocca per aprire."
                : ("Trovati " + n + " articoli. Tocca per aprire.");
        return new String[]{"Giacenza pronta", body};
    }

    private void runSimulatedProgressTest() {
        worker.execute(() -> {
            try {
                int[] steps = {15, 35, 58, 80, 96};
                for (int pct : steps) {
                    if (cancelled) return;
                    updateProgress(pct, stageForProgress(pct, true), true);
                    Thread.sleep(750L);
                }
                if (cancelled) return;
                finishWithOutcome(null,
                        "Controllo pronto",
                        "Trovate 3 differenze. Tocca per vedere.",
                        true);
            } catch (InterruptedException ignored) {
                finishAndStopCleanly();
            }
        });
    }

    private void startProgressTicker(boolean isImage) {
        stopProgressTicker();
        lastNotifUpdateMs = System.currentTimeMillis();
        lastNotifStage = stageForProgress(6, isImage);

        progressTicker = new Runnable() {
            @Override
            public void run() {
                if (cancelled || !isRunning()) return;
                int nextPct;
                String nextStage;
                synchronized (LOCK) {
                    int step;
                    if (currentProgress < 35) step = 4;
                    else if (currentProgress < 68) step = 2;
                    else if (currentProgress < 88) step = 1;
                    else if (currentProgress < 95) step = (Math.random() < 0.35) ? 1 : 0;
                    else step = 0;

                    currentProgress = Math.min(95, currentProgress + step);
                    currentStage = stageForProgress(currentProgress, isImage);
                    nextPct = currentProgress;
                    nextStage = currentStage;
                }
                dispatchProgress(nextPct, nextStage, false);
                mainHandler.postDelayed(this, 450L);
            }
        };
        mainHandler.postDelayed(progressTicker, 380L);
    }

    private void stopProgressTicker() {
        if (progressTicker != null) {
            mainHandler.removeCallbacks(progressTicker);
            progressTicker = null;
        }
    }

    private void updateProgress(int pct, String stage, boolean forceNotif) {
        synchronized (LOCK) {
            currentProgress = Math.max(currentProgress, Math.min(100, pct));
            currentStage = stage;
            pct = currentProgress;
        }
        final int finalPct = pct;
        mainHandler.post(() -> dispatchProgress(finalPct, stage, forceNotif));
    }

    private void dispatchProgress(int pct, String stage, boolean forceNotif) {
        Listener l;
        boolean notifyUi;
        synchronized (LOCK) {
            l = activeListener;
            notifyUi = realAnalysisRunning;
        }
        if (l != null && notifyUi) {
            l.onProgress(pct, stage);
        }

        // Aggiorna la notifica di avanzamento ~1 volta al secondo (o al cambio fase) per evitare throttling Android
        long now = System.currentTimeMillis();
        boolean stageChanged = !stage.equals(lastNotifStage);
        if (forceNotif || stageChanged || (now - lastNotifUpdateMs) >= 900L) {
            lastNotifUpdateMs = now;
            lastNotifStage = stage;
            notifySafely(NOTIF_ID_PROGRESS, buildProgressNotification(pct, stage));
        }
    }

    private void finishWithOutcome(PendingOutcome outcome, String doneTitle, String doneBody, boolean forceDoneNotif) {
        mainHandler.post(() -> {
            stopProgressTicker();
            Listener l;
            boolean inFg;
            boolean wasReal;
            synchronized (LOCK) {
                wasReal = realAnalysisRunning;
                currentProgress = 100;
                currentStage = "Completato!";
                running = false;
                realAnalysisRunning = false;
                if (outcome != null) {
                    pendingOutcome = outcome;
                }
                l = activeListener;
                inFg = appInForeground;
            }

            if (l != null && wasReal) {
                l.onProgress(100, "Completato!");
            }

            // Rimuove la barra di avanzamento dalla tendina notifiche
            removeForegroundNotification();

            if (forceDoneNotif || !inFg || l == null) {
                // Utente fuori dall'app (o test esplicito): invia la notifica di completamento!
                notifySafely(NOTIF_ID_DONE, buildDoneNotification(doneTitle, doneBody));
            }

            if (l != null && wasReal && outcome != null) {
                mainHandler.postDelayed(() -> {
                    Listener currentL;
                    synchronized (LOCK) {
                        currentL = activeListener;
                    }
                    if (currentL != null) {
                        currentL.onOutcomeReady();
                    }
                }, 200L);
            }

            stopSelf();
        });
    }

    private void finishAndStopCleanly() {
        stopProgressTicker();
        synchronized (LOCK) {
            running = false;
            realAnalysisRunning = false;
        }
        removeForegroundNotification();
        stopSelf();
    }

    // ==================== COSTRUZIONE NOTIFICHE ====================

    private void promoteToForeground(Notification notification) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID_PROGRESS, notification);
            }
        } catch (Throwable t) {
            AppLogger.e("AI", "Errore avvio notifica foreground", t);
        }
    }

    private void removeForegroundNotification() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Throwable ignored) {
        }
    }

    private Notification buildProgressNotification(int percent, String stage) {
        Notification.Builder b = new Notification.Builder(this, CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_ai)
                .setColor(ACCENT_BLUE)
                .setContentTitle("Analisi giacenza")
                .setContentText(stage)
                .setSubText(percent + "%")
                .setProgress(100, percent, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(createOpenAiPendingIntent(101))
                .setCategory(Notification.CATEGORY_PROGRESS);
        if (Build.VERSION.SDK_INT >= 31) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }

    private Notification buildDoneNotification(String title, String body) {
        return new Notification.Builder(this, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_ai)
                .setColor(ACCENT_BLUE)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(createOpenAiPendingIntent(102))
                .setCategory(Notification.CATEGORY_STATUS)
                .build();
    }

    private PendingIntent createOpenAiPendingIntent(int reqCode) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setAction(Intent.ACTION_MAIN);
        openIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        openIntent.putExtra(EXTRA_OPEN_AI_RESULT, true);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, reqCode, openIntent, flags);
    }

    private void notifySafely(int id, Notification notification) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(id, notification);
            }
        } catch (SecurityException ignored) {
            // Utente ha negato POST_NOTIFICATIONS su Android 13+: l'analisi continua comunque senza crash
        } catch (Throwable t) {
            AppLogger.w("AI", "Impossibile aggiornare la notifica: " + t.getMessage());
        }
    }
}
