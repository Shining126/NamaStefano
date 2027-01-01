package com.namastefano.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Activity unica (architettura Single-Activity) di **Diamond Stock IA**.
 * <p>
 * Coordina il ciclo di vita dell'app, le risorse condivise (database SQLite, preferenze,
 * thread pool {@link ExecutorService}, {@link UiKit}, palette tema), il routing dei risultati
 * di file picker/fotocamera ({@link #onActivityResult}), i callback del {@link android.content.pm.PackageInstaller}
 * ({@link #onNewIntent}) e la shell grafica principale con intestazione, contenuto del tab attivo
 * e barra di navigazione inferiore.
 */
public class MainActivity extends Activity {

    // Indici delle schede della barra di navigazione inferiore
    static final int TAB_AI = 0;
    static final int TAB_STOCK = 1;
    static final int TAB_ROADMAP = 2;
    static final int TAB_SETTINGS = 3;
    static final int TAB_DEBUG = 4;
    /** Scheda nascosta Unit Test, accessibile solo in Debug Mode con 3 tocchi sul titolo. */
    static final int TAB_UNIT_TESTS = 5;

    // Request code per Storage Access Framework (SAF) e cattura fotocamera
    static final int REQ_PICK_PDF = 1001;
    static final int REQ_EXPORT_CSV = 1002;
    static final int REQ_EXPORT_XLSX = 1003;
    static final int REQ_IMPORT_FILE = 1004;
    static final int REQ_EXPORT_CONF = 1005;
    static final int REQ_IMPORT_CONF = 1006;
    static final int REQ_PICK_IMAGE = 1007;
    static final int REQ_TAKE_PHOTO = 1008;
    static final int REQ_EXPORT_LOG = 1009;
    static final int REQ_EXPORT_BACKUP_ZIP = 1010;
    static final int REQ_IMPORT_BACKUP_ZIP = 1011;
    static final int REQ_WIZARD_IMPORT_ZIP = 1012;
    static final int REQ_POST_NOTIFICATIONS = 1013;
    static final int REQ_WIZARD_NOTIFICATIONS = 1014;
    static final int REQ_STARTUP_NOTIFICATIONS = 1015;
    static final int REQ_SETTINGS_NOTIFICATIONS = 1016;

    static final String AI_STUDIO_KEYS_URL = "https://aistudio.google.com/api-keys";
    static final String CLAUDE_CONSOLE_KEYS_URL = "https://console.anthropic.com/settings/keys";

    // Chiavi di stato salvate tra rotazioni/ricreazioni dell'Activity
    private static final String STATE_CAMERA_FILE = "pending_camera_file";
    private static final String STATE_ACTIVE_TAB = "active_tab";
    private static final String STATE_EXPORT_ZIP_MOVEMENTS = "pending_export_zip_movements";

    // Componenti infrastrutturali condivisi tra tutti i controller
    private PrefsManager prefs;
    private StockDbHelper db;
    private ThemePalette palette;
    private UiKit uiKit;

    /** Pool di 3 worker thread per I/O file, chiamate Gemini AI, download OTA e decodifica immagini. */
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Controller modulari per ogni sezione / flusso dell'applicazione
    private OnboardingController onboardingController;
    private StockTabController stockController;
    private RoadmapTabController roadmapController;
    private AiTabController aiController;
    private SettingsTabController settingsController;
    private DebugTabController debugController;
    private UnitTestTabController unitTestController;
    private SnapshotDialogHelper snapshotHelper;
    private UpdateController updateController;
    private DiamondSyncController syncController;

    private int activeTab = TAB_STOCK;
    // Contatore per il triplo tap sul titolo "Diamond Stock IA" (apre Unit Test in Debug Mode)
    private int titleTapCount = 0;
    private long lastTitleTapMs = 0L;
    private boolean startupNotifChecked = false;
    private boolean refreshSettingsOnResume = false;
    private long lastPermRequestMs = 0L;

    private LinearLayout rootLayout;
    private FrameLayout contentContainer;
    private View bottomNavDivider;
    private LinearLayout bottomNav;
    private TextView headerBrandBadge;

    /**
     * Inizializza preferenze, logger, database e controller; avvia l'onboarding al primo accesso
     * oppure entra direttamente nell'interfaccia principale. Eventuali eccezioni fatali di avvio
     * vengono intercettate per mostrare una schermata di diagnostica leggibile.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String restoredCameraFile = null;
        boolean restoredExportZipMovements = true;
        if (savedInstanceState != null) {
            restoredCameraFile = savedInstanceState.getString(STATE_CAMERA_FILE, null);
            activeTab = savedInstanceState.getInt(STATE_ACTIVE_TAB, TAB_STOCK);
            restoredExportZipMovements = savedInstanceState.getBoolean(STATE_EXPORT_ZIP_MOVEMENTS, true);
        }

        try {
            prefs = new PrefsManager(this);
            AppLogger.init(this, prefs.isLoggingEnabled());
            AppLogger.logSessionStart(this);
            applyScreenSecurity();

            if (!prefs.isDebugMode() && (activeTab == TAB_DEBUG || activeTab == TAB_UNIT_TESTS)) {
                activeTab = TAB_STOCK;
            }

            db = new StockDbHelper(this);
            refreshPalette();

            uiKit = new UiKit(this);
            onboardingController = new OnboardingController(this);
            stockController = new StockTabController(this);
            roadmapController = new RoadmapTabController(this);
            aiController = new AiTabController(this);
            aiController.setPendingCameraFileName(restoredCameraFile);
            snapshotHelper = new SnapshotDialogHelper(this);
            updateController = new UpdateController(this);
            syncController = new DiamondSyncController(this);
            settingsController = new SettingsTabController(this);
            settingsController.setPendingExportZipIncludeMovements(restoredExportZipMovements);
            debugController = new DebugTabController(this);
            unitTestController = new UnitTestTabController(this);

            if (getIntent() != null && getIntent().getBooleanExtra(GeminiAnalysisService.EXTRA_OPEN_AI_RESULT, false)) {
                activeTab = TAB_AI;
            }

            if (!prefs.isOnboardingCompleted()) {
                onboardingController.showOnboardingAnimation();
            } else if (prefs.needsProfileOrPrivacyMigration()) {
                // Migrazione trasparente da versioni precedenti: richiede solo i nuovi campi mancanti
                onboardingController.showMigrationSetupScreen();
            } else {
                enterMainApp();
            }
        } catch (Throwable t) {
            AppLogger.e("CRASH", "Errore avvio applicazione", t);
            showCrashScreen(t);
        }
    }

    /** Preserva il tab attivo e il nome del file fotocamera pendente se l'Activity viene ricreata durante lo scatto. */
    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (aiController != null) {
            outState.putString(STATE_CAMERA_FILE, aiController.getPendingCameraFileName());
        }
        if (settingsController != null) {
            outState.putBoolean(STATE_EXPORT_ZIP_MOVEMENTS,
                    settingsController.isPendingExportZipIncludeMovements());
        }
        outState.putInt(STATE_ACTIVE_TAB, activeTab);
    }

    @Override
    public void onBackPressed() {
        if (onboardingController != null && onboardingController.isShowcaseActive()) {
            onboardingController.exitShowcase();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        GeminiAnalysisService.setAppInForeground(true);
        GeminiAnalysisService.cancelDoneNotification(this);
        if (aiController != null && rootLayout != null) {
            if (GeminiAnalysisService.hasPendingOutcome() && activeTab != TAB_AI) {
                switchToTab(TAB_AI);
            }
            aiController.syncWithBackgroundService();
        }
        if (refreshSettingsOnResume) {
            refreshSettingsOnResume = false;
            if (rootLayout != null && activeTab == TAB_SETTINGS) {
                renderActiveTab();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        GeminiAnalysisService.setAppInForeground(false);
        if (aiController != null) {
            aiController.detachServiceListener();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        boolean fastAutoDeny = !granted && (System.currentTimeMillis() - lastPermRequestMs) < 350L;

        if (requestCode == REQ_POST_NOTIFICATIONS && aiController != null) {
            aiController.onNotificationPermissionResult();
        } else if (requestCode == REQ_WIZARD_NOTIFICATIONS && onboardingController != null) {
            if (granted) {
                prefs.setDontAskNotifications(false);
            }
            onboardingController.onWizardNotificationPermissionResult();
        } else if (requestCode == REQ_STARTUP_NOTIFICATIONS) {
            if (granted) {
                prefs.setDontAskNotifications(false);
                uiKit.toast("Notifiche attivate!");
            } else if (fastAutoDeny) {
                // Il sistema non ha mostrato il dialog (bloccato in precedenza): apri le impostazioni notifiche
                openAppNotificationSettings();
            }
        } else if (requestCode == REQ_SETTINGS_NOTIFICATIONS) {
            if (granted) {
                prefs.setDontAskNotifications(false);
                uiKit.toast("Notifiche attivate!");
            } else if (fastAutoDeny) {
                openAppNotificationSettings();
            }
            if (activeTab == TAB_SETTINGS && rootLayout != null) {
                renderActiveTab();
            }
        }
    }

    // ==================== SICUREZZA SCHERMATA & CANCELLA TUTTO ====================

    /** Applica o rimuove {@link WindowManager.LayoutParams#FLAG_SECURE} (anteprima app recenti e screenshot). */
    void applyScreenSecurity() {
        try {
            Window window = getWindow();
            if (window == null || prefs == null) return;
            if (prefs.isScreenSecurityEnabled()) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Esegue "Cancella tutto": elimina dati, segreti, file interni, cache e log, e riporta al primo avvio. */
    void performFullDataWipe() {
        DataWipeHelper.wipeAllAppData(this, prefs, db);
        AppLogger.init(this, prefs.isLoggingEnabled());
        applyScreenSecurity();
        activeTab = TAB_STOCK;
        titleTapCount = 0;
        startupNotifChecked = false;
        refreshPalette();
        uiKit.toast("Tutti i dati locali e i segreti sono stati eliminati.");
        onboardingController.showOnboardingAnimation();
    }

    // ==================== GESTIONE PERMESSI (NOTIFICHE) ====================

    /** Restituisce {@code true} se le notifiche sono effettivamente abilitate a livello di sistema e runtime. */
    boolean areNotificationsEnabled() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        return nm == null || nm.areNotificationsEnabled();
    }

    /** Richiede il permesso notifiche su Android 13+ oppure apre le impostazioni notifiche dell'app. */
    void requestNotificationPermission(int reqCode) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            lastPermRequestMs = System.currentTimeMillis();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, reqCode);
        } else {
            openAppNotificationSettings();
        }
    }

    /** Apre la schermata di sistema dedicata alle notifiche di NamaStefano. */
    void openAppNotificationSettings() {
        refreshSettingsOnResume = true;
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        } catch (Exception e) {
            openAppSystemPermissions();
        }
    }

    /** Apre la schermata Info app / Permessi di sistema per modificare qualsiasi autorizzazione. */
    void openAppSystemPermissions() {
        refreshSettingsOnResume = true;
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", getPackageName(), null));
            startActivity(intent);
        } catch (Exception e) {
            uiKit.toast("Impossibile aprire le impostazioni di sistema.");
        }
    }

    /**
     * All'avvio dell'app controlla se le notifiche sono attive: se sono disattivate e l'utente
     * non ha spuntato "Non chiedermelo più", mostra un pop-up semplice per attivarle.
     */
    private void maybePromptNotificationsOnStartup() {
        if (startupNotifChecked) return;
        startupNotifChecked = true;
        if (areNotificationsEnabled() || prefs.isDontAskNotifications() || GeminiAnalysisService.hasPendingOutcome()) {
            return;
        }
        mainHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || areNotificationsEnabled() || prefs.isDontAskNotifications()) {
                return;
            }
            LinearLayout box = uiKit.createDialogContainer("Attiva le notifiche");

            TextView msg = new TextView(this);
            msg.setText("Attiva le notifiche per vedere l'avanzamento dell'analisi e sapere subito quando è pronta, anche se chiudi l'app.");
            msg.setTextColor(palette.textSecondary);
            msg.setTextSize(13.5f);
            msg.setLineSpacing(uiKit.dp(2), 1f);
            box.addView(msg);

            CheckBox dontAskCb = new CheckBox(this);
            dontAskCb.setText("Non chiedermelo più");
            dontAskCb.setTextColor(palette.textPrimary);
            dontAskCb.setTextSize(13);
            dontAskCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
            LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cbLp.topMargin = uiKit.dp(12);
            box.addView(dontAskCb, cbLp);

            AlertDialog dialog = uiKit.showThemedDialog(box, true);

            LinearLayout btnRow = uiKit.createDialogButtonRow();
            Button laterBtn = uiKit.createSecondaryButton("Più tardi");
            laterBtn.setOnClickListener(v -> {
                if (dontAskCb.isChecked()) {
                    prefs.setDontAskNotifications(true);
                }
                dialog.dismiss();
            });

            Button enableBtn = uiKit.createPrimaryButton("Attiva");
            enableBtn.setOnClickListener(v -> {
                if (dontAskCb.isChecked()) {
                    prefs.setDontAskNotifications(true);
                }
                dialog.dismiss();
                requestNotificationPermission(REQ_STARTUP_NOTIFICATIONS);
            });

            uiKit.addTwoButtons(btnRow, laterBtn, enableBtn);
            box.addView(btnRow);
        }, 450L);
    }

    /** Riceve l'Intent di ritorno dal {@link android.content.pm.PackageInstaller} o dalla notifica AI (launchMode singleTop). */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (updateController != null) {
            updateController.handleInstallCallback(intent);
        }
        if (intent != null && intent.getBooleanExtra(GeminiAnalysisService.EXTRA_OPEN_AI_RESULT, false)) {
            GeminiAnalysisService.cancelDoneNotification(this);
            if (rootLayout != null) {
                if (activeTab != TAB_AI) {
                    switchToTab(TAB_AI);
                }
                if (aiController != null) {
                    aiController.syncWithBackgroundService();
                }
            }
        }
    }

    /**
     * Gestisce rotazioni schermo e ridimensionamenti tablet/split-screen senza ricreare l'Activity:
     * evita che i thread di rete in corso (es. analisi Gemini o download OTA) vengano interrotti
     * con {@code InterruptedIOException} quando si ruota il dispositivo.
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (rootLayout != null) {
            applySystemBars();
            rootLayout.requestApplyInsets();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (aiController != null) {
            aiController.cleanup();
        }
        mainHandler.removeCallbacksAndMessages(null);
        if (isFinishing()) {
            executor.shutdownNow();
        } else {
            executor.shutdown();
        }
        if (db != null) {
            db.close();
        }
    }

    /** Smista i risultati della fotocamera e dei picker di sistema (PDF, immagini, CSV/XLSX, .conf, .log) ai rispettivi controller. */
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) return;

        if (requestCode == REQ_TAKE_PHOTO) {
            aiController.onCameraPhotoCaptured();
            return;
        }

        if (data == null || data.getData() == null) return;
        Uri uri = data.getData();

        switch (requestCode) {
            case REQ_PICK_PDF:
                aiController.onPdfPicked(uri);
                break;
            case REQ_PICK_IMAGE:
                aiController.onImagePicked(uri);
                break;
            case REQ_EXPORT_CSV:
                settingsController.handleExportDb(uri, false);
                break;
            case REQ_EXPORT_XLSX:
                settingsController.handleExportDb(uri, true);
                break;
            case REQ_IMPORT_FILE:
                settingsController.handleImportDb(uri);
                break;
            case REQ_EXPORT_CONF:
                settingsController.handleExportConf(uri);
                break;
            case REQ_IMPORT_CONF:
                settingsController.handleImportConf(uri);
                break;
            case REQ_EXPORT_LOG:
                settingsController.handleExportLogs(uri);
                break;
            case REQ_EXPORT_BACKUP_ZIP:
                settingsController.handleExportBackupZip(uri);
                break;
            case REQ_IMPORT_BACKUP_ZIP:
                settingsController.handleImportBackupZip(uri);
                break;
            case REQ_WIZARD_IMPORT_ZIP:
                onboardingController.handleWizardImportBackupZip(uri);
                break;
            default:
                break;
        }
    }

    // ==================== ACCESSORI CONDIVISI ====================

    PrefsManager getPrefs() { return prefs; }
    StockDbHelper getDb() { return db; }
    ThemePalette getPalette() { return palette; }
    UiKit ui() { return uiKit; }
    ExecutorService getExecutor() { return executor; }
    Handler getMainHandler() { return mainHandler; }
    OnboardingController getOnboardingController() { return onboardingController; }
    SettingsTabController getSettingsController() { return settingsController; }
    SnapshotDialogHelper getSnapshotHelper() { return snapshotHelper; }
    UpdateController getUpdateController() { return updateController; }
    DiamondSyncController getSyncController() { return syncController; }
    boolean isTabActive(int tab) { return activeTab == tab; }

    /** Ricalcola la {@link ThemePalette} corrente in base a tema e colore personalizzato salvati. */
    void refreshPalette() {
        palette = ThemePalette.resolve(this, prefs.getTheme(), prefs.getCustomColor());
    }

    /** Applica temporaneamente una palette in memoria (usata in modalità ShowCase senza salvare preferenze). */
    void setPreviewPalette(String themeKey, String customColorHex) {
        palette = ThemePalette.resolve(this, themeKey, customColorHex);
    }

    /** Aggiorna il badge del brand attivo nell'intestazione superiore senza ricostruire l'intera UI. */
    void updateBrandBadge(String brand) {
        if (headerBrandBadge != null && brand != null) {
            headerBrandBadge.setText(brand.toUpperCase(Locale.ROOT));
        }
    }

    /**
     * Avvia la schermata principale dell'app dopo il boot o al termine dell'onboarding,
     * gestisce eventuali callback di installazione pendenti ed esegue il controllo OTA silenzioso se abilitato.
     */
    void enterMainApp() {
        rebuildFullUi();
        updateController.handleInstallCallback(getIntent());
        if (aiController != null) {
            aiController.syncWithBackgroundService();
        }
        if (prefs.isAutoCheckUpdate() && !prefs.getUpdateUrl().isEmpty()) {
            updateController.checkForAppUpdate(true);
        }
        if (prefs.isSyncFeatureEnabled() && prefs.isDiamdSyncAuthenticated()) {
            syncController.syncNow(true);
        }
        maybePromptNotificationsOnStartup();
    }

    /** Gestisce l'attivazione/disattivazione della Modalità Debug ricostruendo shell, banner e barra inferiore. */
    void onDebugModeChanged(boolean enabled) {
        if (!enabled && (activeTab == TAB_DEBUG || activeTab == TAB_UNIT_TESTS)) {
            activeTab = TAB_SETTINGS;
        }
        titleTapCount = 0;
        rebuildFullUi();
    }

    /** Passa a un altro tab pulendo l'eventuale selezione multipla in Stock e aggiornando nav bar e contenuto. */
    void switchToTab(int tabIndex) {
        if ((tabIndex == TAB_DEBUG || tabIndex == TAB_UNIT_TESTS) && !prefs.isDebugMode()) {
            tabIndex = TAB_SETTINGS;
        }
        activeTab = tabIndex;
        stockController.clearSelection();
        if (tabIndex != TAB_SETTINGS) {
            settingsController.resetScrollPosition();
        }
        refreshBottomNav();
        renderActiveTab();
    }

    // ==================== SHELL & NAVIGAZIONE ====================

    /**
     * Ricostruisce integralmente la gerarchia grafica principale (header con titolo e badge brand,
     * contenitore centrale del tab attivo, barra di navigazione inferiore e eventuale nastro DEBUG).
     * Richiamato all'ingresso in app e a ogni cambio tema o stato Debug.
     */
    void rebuildFullUi() {
        refreshPalette();
        boolean debugOn = prefs.isDebugMode();

        FrameLayout windowFrame = new FrameLayout(this);
        windowFrame.setBackgroundColor(palette.bg);

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(palette.bg);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(palette.bg);
        header.setPadding(uiKit.dp(20), uiKit.dp(16), uiKit.dp(20), uiKit.dp(10));

        TextView appTitle = new TextView(this);
        appTitle.setText("Diamond Stock IA");
        appTitle.setTextSize(22);
        appTitle.setLetterSpacing(-0.02f);
        appTitle.setTypeface(Typeface.DEFAULT_BOLD);
        appTitle.setTextColor(palette.textPrimary);
        // Tenendo premuto "Diamond Stock IA" nella sezione Stock si attiva/disattiva la Modalità Debug
        appTitle.setOnLongClickListener(v -> {
            if (activeTab != TAB_STOCK) return false;
            boolean next = !prefs.isDebugMode();
            prefs.setDebugMode(next);
            AppLogger.i("DEBUG", "Modalità Debug " + (next ? "ATTIVATA" : "DISATTIVATA")
                    + " (pressione prolungata titolo su Stock)");
            uiKit.toast(next ? "Modalità Debug attivata" : "Modalità Debug disattivata");
            onDebugModeChanged(next);
            return true;
        });
        if (debugOn) {
            // In Modalità Debug, 3 tocchi ravvicinati sul titolo aprono la pagina nascosta Unit Test
            appTitle.setOnClickListener(v -> {
                long now = System.currentTimeMillis();
                if (now - lastTitleTapMs <= 1200L) {
                    titleTapCount++;
                } else {
                    titleTapCount = 1;
                }
                lastTitleTapMs = now;
                if (titleTapCount >= 3) {
                    titleTapCount = 0;
                    AppLogger.i("DEBUG", "Apertura pagina Unit Test (triplo tap sul titolo)");
                    switchToTab(TAB_UNIT_TESTS);
                }
            });
        }
        header.addView(appTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        headerBrandBadge = new TextView(this);
        headerBrandBadge.setText(prefs.getBrand().toUpperCase(Locale.ROOT));
        headerBrandBadge.setTextSize(11);
        headerBrandBadge.setLetterSpacing(0.06f);
        headerBrandBadge.setTypeface(Typeface.DEFAULT_BOLD);
        headerBrandBadge.setTextColor(palette.onPrimaryContainer);
        headerBrandBadge.setPadding(uiKit.dp(12), uiKit.dp(6), uiKit.dp(12), uiKit.dp(6));
        headerBrandBadge.setBackground(ThemePalette.roundedRect(palette.primaryContainer, 0, 0, uiKit.dp(20)));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (debugOn) {
            // Lascia spazio al nastro rosso diagonale "DEBUG" nell'angolo in alto a destra
            badgeLp.rightMargin = uiKit.dp(34);
        }
        header.addView(headerBrandBadge, badgeLp);

        rootLayout.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentContainer = new FrameLayout(this);
        rootLayout.addView(contentContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomNavDivider = new View(this);
        bottomNavDivider.setBackgroundColor(ThemePalette.withAlpha(palette.border, 90));
        bottomNavDivider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, uiKit.dp(1)));
        rootLayout.addView(bottomNavDivider);
        bottomNav = buildBottomNavBar();
        rootLayout.addView(bottomNav, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        windowFrame.addView(rootLayout, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (debugOn) {
            DebugBannerView banner = new DebugBannerView(this);
            banner.setElevation(uiKit.dp(12));
            FrameLayout.LayoutParams bannerLp = new FrameLayout.LayoutParams(uiKit.dp(68), uiKit.dp(68));
            bannerLp.gravity = Gravity.TOP | Gravity.END;
            windowFrame.addView(banner, bannerLp);
        }

        applyInsetsWithKeyboard(windowFrame, bottomNav, bottomNavDivider);

        setContentView(windowFrame);
        applySystemBars();
        windowFrame.requestApplyInsets();
        renderActiveTab();
    }

    /** Sostituisce il contenuto centrale con la vista costruita dal controller del tab corrente. */
    void renderActiveTab() {
        if (contentContainer == null) return;
        aiController.detachProgressViews();
        contentContainer.removeAllViews();

        if (activeTab == TAB_AI) {
            contentContainer.addView(aiController.buildView());
        } else if (activeTab == TAB_STOCK) {
            contentContainer.addView(stockController.buildView());
        } else if (activeTab == TAB_ROADMAP) {
            contentContainer.addView(roadmapController.buildView());
        } else if (activeTab == TAB_DEBUG && prefs.isDebugMode() && debugController != null) {
            contentContainer.addView(debugController.buildView());
        } else if (activeTab == TAB_UNIT_TESTS && prefs.isDebugMode() && unitTestController != null) {
            contentContainer.addView(unitTestController.buildView());
        } else {
            contentContainer.addView(settingsController.buildView());
        }
    }

    /** Barra di navigazione inferiore in stile Material 3 con pill indicatore 64x32dp dietro l'icona attiva. */
    private LinearLayout buildBottomNavBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(palette.navBg);
        bar.setPadding(uiKit.dp(8), uiKit.dp(10), uiKit.dp(8), uiKit.dp(10));

        bar.addView(createNavItem(TAB_AI, "AI", R.drawable.ic_ai));
        bar.addView(createNavItem(TAB_STOCK, "Stock", R.drawable.ic_stock));
        bar.addView(createNavItem(TAB_ROADMAP, "Movimenti", R.drawable.ic_roadmap));
        bar.addView(createNavItem(TAB_SETTINGS, "Impostazioni", R.drawable.ic_settings));
        if (prefs.isDebugMode()) {
            bar.addView(createNavItem(TAB_DEBUG, "Debug", R.drawable.ic_debug));
        }
        return bar;
    }

    private View createNavItem(int tabIndex, String label, int iconRes) {
        boolean active = (activeTab == tabIndex);
        boolean isDebugTab = (tabIndex == TAB_DEBUG);
        int pillBg = isDebugTab ? palette.dangerContainer : palette.secondaryContainer;
        int activeFg = isDebugTab ? palette.onDangerContainer : palette.onSecondaryContainer;
        int activeLabelColor = isDebugTab ? palette.danger : palette.textPrimary;

        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(uiKit.dp(2), uiKit.dp(2), uiKit.dp(2), uiKit.dp(2));
        item.setClickable(true);
        item.setFocusable(true);
        item.setBackground(ThemePalette.rippleRect(Color.TRANSPARENT, palette.ripple, 0, 0, uiKit.dp(20)));

        // Pillola indicatore attiva Material Design 3 (64dp x 32dp, raggio 16dp)
        FrameLayout indicatorPill = new FrameLayout(this);
        if (active) {
            indicatorPill.setBackground(ThemePalette.roundedRect(pillBg, 0, 0, uiKit.dp(16)));
        }

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(active ? activeFg : palette.textSecondary);
        FrameLayout.LayoutParams icLp = new FrameLayout.LayoutParams(uiKit.dp(22), uiKit.dp(22));
        icLp.gravity = Gravity.CENTER;
        indicatorPill.addView(icon, icLp);
        item.addView(indicatorPill, new LinearLayout.LayoutParams(uiKit.dp(64), uiKit.dp(32)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(prefs.isDebugMode() ? 11 : 12);
        tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setTextColor(active ? activeLabelColor : palette.textSecondary);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.topMargin = uiKit.dp(4);
        item.addView(tv, tvLp);

        item.setOnClickListener(v -> {
            if (activeTab != tabIndex) {
                switchToTab(tabIndex);
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        item.setLayoutParams(lp);
        return item;
    }

    private void refreshBottomNav() {
        if (rootLayout == null || bottomNav == null) return;
        int idx = rootLayout.indexOfChild(bottomNav);
        if (idx < 0) return;
        int oldVis = bottomNav.getVisibility();
        rootLayout.removeView(bottomNav);
        bottomNav = buildBottomNavBar();
        bottomNav.setVisibility(oldVis);
        rootLayout.addView(bottomNav, idx, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ==================== SYSTEM BARS & INSETS ====================

    /**
     * Gestisce gli inset edge-to-edge (status bar, navigation bar e tastiera virtuale IME):
     * quando la tastiera è aperta nasconde la barra di navigazione inferiore per guadagnare spazio
     * e scorre automaticamente in vista il campo attualmente focalizzato.
     */
    void applyInsetsWithKeyboard(View root, View navToHide, View dividerToHide) {
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            boolean keyboardOpen;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                int navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                int imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom;
                keyboardOpen = imeBottom > 0;
                bottom = Math.max(navBottom, imeBottom);
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                keyboardOpen = bottom > uiKit.dp(120);
            }

            v.setPadding(0, top, 0, bottom);
            if (navToHide != null) {
                navToHide.setVisibility(keyboardOpen ? View.GONE : View.VISIBLE);
            }
            if (dividerToHide != null) {
                dividerToHide.setVisibility(keyboardOpen ? View.GONE : View.VISIBLE);
            }

            if (keyboardOpen) {
                v.post(() -> {
                    View focused = getCurrentFocus();
                    if (focused != null) {
                        Rect r = new Rect(0, 0, focused.getWidth(), focused.getHeight() + uiKit.dp(24));
                        focused.requestRectangleOnScreen(r, false);
                    }
                });
            }
            return insets;
        });
    }

    void applySystemBars() {
        applySystemBarsCustom(palette.bg, palette.navBg, palette.isLight);
    }

    /** Imposta colore e contrasto icone (chiaro/scuro) delle barre di sistema adattandosi all'API Android. */
    void applySystemBarsCustom(int statusColor, int navColor, boolean isLightBars) {
        try {
            Window window = getWindow();
            if (window == null) return;
            View decor = window.getDecorView();
            if (decor == null) return;

            if (Build.VERSION.SDK_INT < 35) {
                window.setStatusBarColor(statusColor);
                window.setNavigationBarColor(navColor);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController ctrl = decor.getWindowInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(isLightBars ? mask : 0, mask);
                }
            } else {
                int flags = decor.getSystemUiVisibility();
                if (isLightBars) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                } else {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Schermata di emergenza che stampa lo stack trace selezionabile se {@link #onCreate} fallisce. */
    private void showCrashScreen(Throwable t) {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#111111"));
        TextView tv = new TextView(this);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12);
        tv.setTextIsSelectable(true);
        tv.setPadding(36, 96, 36, 36);
        tv.setText("ERRORE AVVIO:\n\n" + Log.getStackTraceString(t));
        sv.addView(tv);
        setContentView(sv);
    }
}