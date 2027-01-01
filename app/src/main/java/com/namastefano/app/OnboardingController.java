package com.namastefano.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Controller del flusso di primo accesso (Onboarding) in stile **Google Pixel / Material 3 Expressive**.
 * <p>
 * Si articola in tre schermate/fasi:
 * <ol>
 *   <li><b>Animazione introduttiva 3D</b>: apparizione del logo, inclinazione prospettica 3D
 *       con estrusione su 2 livelli e zoom "tuffo" dentro il diamante blu zaffiro;</li>
 *   <li><b>Schermata di Benvenuto</b>: sfondo blu gradiente con forme organiche animate ({@link PixelShapesView})
 *       e pulsante pill a tutta larghezza — raggiungibile anche direttamente dal tasto Indietro di Step 0
 *       senza ripetere l'animazione 3D;</li>
 *   <li><b>Wizard a 6 step in stile Pixel Expressive</b>: barra superiore con pulsante circolare Indietro
 *       e icona centrata, grande titolo espressivo, forma centrale animata Material You e pulsanti pill
 *       a tutta larghezza (pieni e outlined) per Profilo, Brand, Tema, Privacy, Gemini API Key e DiamondSync.</li>
 * </ol>
 */
public class OnboardingController {

    // Gradiente blu zaffiro della schermata di benvenuto
    private static final int PIXEL_BLUE_TOP = Color.parseColor("#1E40AF");
    private static final int PIXEL_BLUE_MID = Color.parseColor("#2563EB");
    private static final int PIXEL_BLUE_BOTTOM = Color.parseColor("#1D4ED8");

    private final MainActivity host;
    private final Random shapeRng = new Random();
    private int brandShapeIndex = 0;
    private int stepScrollY = 0;
    private int lastRenderedStep = -1;
    private boolean wantsDataRecovery = false;
    private boolean recoveryUseServer = true;
    private boolean recoveryServerVerified = false;
    private String recoveryVerifiedUrl = "";
    private String recoveryServerVersion = "";
    private boolean recoveryCreateAccountMode = false;
    private boolean accountCreatedInStep1 = false;
    private TextView wizardRecoveryStatusTv;
    private AnimatorSet runningSplashAnim;
    private DiamondTowerIntroView runningTowerView;

    // Stato temporaneo in memoria usato esclusivamente in modalità ShowCase (zero scritture su Prefs/DB/rete)
    private boolean showcaseMode = false;
    private String showcaseFirstName = "";
    private String showcaseLastName = "";
    private String showcaseBrand = PrefsManager.DEFAULT_BRANDS[0];
    private final List<String> showcaseCustomBrands = new ArrayList<>();
    private String showcaseTheme = PrefsManager.THEME_AUTO;
    private String showcaseCustomColor = ThemePalette.CUSTOM_COLORS[0];
    private String showcaseAiProvider = PrefsManager.AI_PROVIDER_GEMINI;
    private String showcaseApiKey = "";
    private String showcaseSyncServer = "";
    private String showcaseSyncEmail = "";
    private boolean showcaseGeminiPrivacyAccepted = false;
    private boolean showcaseClaudePrivacyAccepted = false;
    private long showcaseAvatarSeed = 0L;
    private String wizardAiProvider = PrefsManager.AI_PROVIDER_GEMINI;

    public OnboardingController(MainActivity host) {
        this.host = host;
    }

    /** Restituisce {@code true} se è attualmente in corso una sessione dimostrativa ShowCase. */
    public boolean isShowcaseActive() {
        return showcaseMode;
    }

    /** Esce immediatamente dalla modalità ShowCase ripristinando la UI e la palette reali senza salvare nulla. */
    public void exitShowcase() {
        if (!showcaseMode) return;
        showcaseMode = false;
        cancelSplashAnim();
        AppLogger.i("DEBUG", "ShowCase interrotto: nessun dato salvato");
        host.rebuildFullUi();
        host.ui().toast("ShowCase chiuso (nessun dato salvato)");
    }

    /** Azzera lo stato effimero in memoria prima di avviare una nuova sessione ShowCase. */
    private void resetShowcaseState() {
        showcaseFirstName = "";
        showcaseLastName = "";
        showcaseBrand = PrefsManager.DEFAULT_BRANDS[0];
        showcaseCustomBrands.clear();
        showcaseTheme = PrefsManager.THEME_AUTO;
        showcaseCustomColor = ThemePalette.CUSTOM_COLORS[0];
        showcaseAiProvider = PrefsManager.AI_PROVIDER_GEMINI;
        showcaseApiKey = "";
        showcaseSyncServer = "";
        showcaseSyncEmail = "";
        showcaseGeminiPrivacyAccepted = false;
        showcaseClaudePrivacyAccepted = false;
        showcaseAvatarSeed = generateRandomAvatarSeed(0L);
        wantsDataRecovery = false;
        recoveryUseServer = true;
        recoveryServerVerified = false;
        recoveryVerifiedUrl = "";
        recoveryServerVersion = "";
        recoveryCreateAccountMode = false;
        accountCreatedInStep1 = false;
    }

    /** Genera un nuovo seed casuale in memoria per l'avatar ShowCase (sempre con stile diverso dal precedente). */
    private long generateRandomAvatarSeed(long prev) {
        int prevStyle = prev != 0L ? AvatarWaveDrawable.styleIndexForSeed(prev) : -1;
        Random rng = new Random(System.nanoTime() ^ (prev * 31L + 0x9E3779B97F4A7C15L));
        long seed = 0L;
        for (int tries = 0; tries < 24; tries++) {
            long cand = rng.nextLong();
            if (cand == 0L) continue;
            if (AvatarWaveDrawable.styleIndexForSeed(cand) != prevStyle) {
                seed = cand;
                break;
            }
        }
        if (seed == 0L) {
            seed = prev + 0x517CC1B727220A95L;
            if (seed == 0L) seed = 42L;
        }
        return seed;
    }

    // ==================== FASE 1: ANIMAZIONE 3D + WELCOME STILE PIXEL ====================

    /**
     * Avvia la sequenza animata introduttiva completa in 4 fasi (apparizione, tilt 3D, tuffo nel diamante,
     * comparsa della schermata Benvenuto con forme animate e pulsante "Inizia").
     */
    public void showOnboardingAnimation() {
        showcaseMode = false;
        wizardAiProvider = host.getPrefs().getAiProvider();
        showOnboardingAnimation(false);
    }

    /**
     * Avvia la modalità **ShowCase** (Debug Mode): riproduce l'intera animazione 3D di benvenuto
     * e tutti gli step del Wizard in anteprima interattiva senza salvare o modificare alcun dato reale.
     */
    public void showShowcaseAnimation() {
        showcaseMode = true;
        resetShowcaseState();
        showOnboardingAnimation(false);
    }

    /**
     * Riproduce esclusivamente l'animazione 3D di avvio (usata da {@code Wizard_INIT} in Debug Mode):
     * al termine del tuffo nel diamante blu rientra direttamente nell'app senza aprire Benvenuto o Wizard.
     */
    public void showAnimationOnly() {
        showcaseMode = false;
        showOnboardingAnimation(true);
    }

    private void showOnboardingAnimation(boolean animationOnly) {
        cancelSplashAnim();
        UiKit ui = host.ui();

        FrameLayout root = new FrameLayout(host);
        root.setBackgroundColor(Color.parseColor("#04070F"));

        // Vista 3D realistica: logo diamante 2023 -> palazzo di vetro blu a 12 piani -> ingresso + traslucenza
        DiamondTowerIntroView towerView = new DiamondTowerIntroView(host);
        runningTowerView = towerView;
        root.addView(towerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Schermata di Benvenuto stile Google Pixel (affiora attraverso la traslucenza blu finale)
        final PixelShapesView[] shapesHeroRef = new PixelShapesView[1];
        final LinearLayout[] welcomeContentRef = new LinearLayout[1];
        FrameLayout welcomeLayer = buildWelcomeLayer(shapesHeroRef, welcomeContentRef);
        welcomeLayer.setVisibility(View.INVISIBLE);
        welcomeLayer.setAlpha(0f);
        root.addView(welcomeLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { cancelSplashAnim(); }
        });

        host.setContentView(root);
        host.applySystemBarsCustom(Color.parseColor("#04070F"), Color.parseColor("#04070F"), false);
        welcomeContentRef[0].requestApplyInsets();

        towerView.post(() -> towerView.start(new DiamondTowerIntroView.Listener() {
            @Override
            public void onTranslucencyStart() {
                if (animationOnly) return;
                // Attraverso la traslucenza blu finale inizia a comparire dolcemente la schermata Benvenuto
                host.applySystemBarsCustom(PIXEL_BLUE_TOP, PIXEL_BLUE_BOTTOM, false);
                welcomeLayer.setVisibility(View.VISIBLE);
                welcomeContentRef[0].setTranslationY(ui.dp(26));
                shapesHeroRef[0].restartEntrance();

                ObjectAnimator welcomeAlpha = ObjectAnimator.ofFloat(welcomeLayer, "alpha", 0f, 1f);
                ObjectAnimator contentSlide = ObjectAnimator.ofFloat(
                        welcomeContentRef[0], "translationY", ui.dp(26), 0f);
                welcomeAlpha.setDuration(680);
                contentSlide.setDuration(720);
                welcomeAlpha.setInterpolator(new DecelerateInterpolator());
                contentSlide.setInterpolator(new DecelerateInterpolator());

                runningSplashAnim = new AnimatorSet();
                runningSplashAnim.playTogether(welcomeAlpha, contentSlide);
                runningSplashAnim.start();
            }

            @Override
            public void onFinished() {
                if (animationOnly) {
                    host.rebuildFullUi();
                }
            }
        }));
    }

    /**
     * Mostra direttamente la schermata di Benvenuto senza rieseguire l'animazione 3D del logo
     * (usata quando l'utente preme "Indietro" dal primo step del wizard).
     */
    public void showWelcomeScreenDirectly() {
        cancelSplashAnim();
        UiKit ui = host.ui();

        FrameLayout root = new FrameLayout(host);
        root.setBackground(createWelcomeGradient());

        final PixelShapesView[] shapesHeroRef = new PixelShapesView[1];
        final LinearLayout[] welcomeContentRef = new LinearLayout[1];
        FrameLayout welcomeLayer = buildWelcomeLayer(shapesHeroRef, welcomeContentRef);
        root.addView(welcomeLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        host.setContentView(root);
        host.applySystemBarsCustom(PIXEL_BLUE_TOP, PIXEL_BLUE_BOTTOM, false);
        welcomeContentRef[0].requestApplyInsets();
        shapesHeroRef[0].restartEntrance();

        // Leggera transizione di rientro da sinistra coerente con l'azione "Indietro"
        welcomeContentRef[0].setAlpha(0f);
        welcomeContentRef[0].setTranslationX(-ui.dp(24));
        welcomeContentRef[0].animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(260)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** Costruisce il gradiente blu verticale condiviso dallo splash e dalla schermata di Benvenuto. */
    private GradientDrawable createWelcomeGradient() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{PIXEL_BLUE_TOP, PIXEL_BLUE_MID, PIXEL_BLUE_BOTTOM}
        );
    }

    /** Costruisce il layer della schermata di Benvenuto (forme animate + hero + pulsante pill a tutta larghezza). */
    private FrameLayout buildWelcomeLayer(PixelShapesView[] shapesHeroOut, LinearLayout[] contentOut) {
        UiKit ui = host.ui();

        FrameLayout welcomeLayer = new FrameLayout(host);

        PixelShapesView shapesHero = PixelShapesView.createWelcomeHero(host);
        shapesHeroOut[0] = shapesHero;
        welcomeLayer.addView(shapesHero, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout welcomeContent = new LinearLayout(host);
        welcomeContent.setOrientation(LinearLayout.VERTICAL);
        applyEdgePaddingForWelcome(welcomeContent);
        contentOut[0] = welcomeContent;

        // Badge compatto in alto
        LinearLayout topArea = new LinearLayout(host);
        topArea.setOrientation(LinearLayout.VERTICAL);
        topArea.setGravity(Gravity.CENTER_HORIZONTAL);
        topArea.setPadding(ui.dp(28), ui.dp(28), ui.dp(28), 0);

        TextView appPill = new TextView(host);
        appPill.setText("DIAMOND STOCK IA");
        appPill.setTextSize(11);
        appPill.setTypeface(Typeface.DEFAULT_BOLD);
        appPill.setLetterSpacing(0.14f);
        appPill.setTextColor(Color.WHITE);
        appPill.setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6));
        appPill.setBackground(ThemePalette.roundedRect(
                Color.parseColor("#33FFFFFF"), Color.parseColor("#55FFFFFF"), ui.dp(1), ui.dp(20)));
        topArea.addView(appPill);
        welcomeContent.addView(topArea);

        // Hero centrale stile Pixel: logo + grande "Benvenuto"
        LinearLayout centerHero = new LinearLayout(host);
        centerHero.setOrientation(LinearLayout.VERTICAL);
        centerHero.setGravity(Gravity.CENTER);
        centerHero.setPadding(ui.dp(32), ui.dp(16), ui.dp(32), ui.dp(16));

        ImageView heroLogo = new ImageView(host);
        heroLogo.setImageResource(R.drawable.ic_logo_diamond);
        heroLogo.setBackground(ThemePalette.roundedRect(Color.WHITE, 0, 0, ui.dp(28)));
        heroLogo.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        heroLogo.setElevation(ui.dp(8));
        centerHero.addView(heroLogo, new LinearLayout.LayoutParams(ui.dp(88), ui.dp(88)));

        TextView welcomeTitle = new TextView(host);
        welcomeTitle.setText("Benvenuto");
        welcomeTitle.setTextSize(40);
        welcomeTitle.setTypeface(Typeface.DEFAULT_BOLD);
        welcomeTitle.setTextColor(Color.WHITE);
        welcomeTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams wtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wtLp.topMargin = ui.dp(24);
        centerHero.addView(welcomeTitle, wtLp);

        TextView welcomeSub = new TextView(host);
        welcomeSub.setText("Configuriamo brand, stile e intelligenza\nartificiale in pochi istanti");
        welcomeSub.setTextSize(15);
        welcomeSub.setLineSpacing(ui.dp(3), 1f);
        welcomeSub.setTextColor(Color.parseColor("#DBEAFE"));
        welcomeSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams wsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wsLp.topMargin = ui.dp(10);
        centerHero.addView(welcomeSub, wsLp);

        welcomeContent.addView(centerHero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Pulsante pill a tutta larghezza in basso (stile Material 3 Expressive)
        LinearLayout bottomBar = new LinearLayout(host);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setPadding(ui.dp(24), ui.dp(12), ui.dp(24), ui.dp(24));

        Button startBtn = new Button(host);
        startBtn.setText("Inizia");
        startBtn.setAllCaps(false);
        startBtn.setTextSize(15);
        startBtn.setTypeface(Typeface.DEFAULT_BOLD);
        startBtn.setTextColor(PIXEL_BLUE_TOP);
        startBtn.setElevation(ui.dp(4));
        startBtn.setPadding(ui.dp(24), ui.dp(15), ui.dp(24), ui.dp(15));
        startBtn.setBackground(ThemePalette.roundedRect(Color.WHITE, 0, 0, ui.dp(28)));
        startBtn.setOnClickListener(v -> showOnboardingStep(0, 1));
        bottomBar.addView(startBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        welcomeContent.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        welcomeLayer.addView(welcomeContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return welcomeLayer;
    }

    /** Applica il padding verticale pari agli inset di status bar e navigation bar sulla schermata welcome. */
    private void applyEdgePaddingForWelcome(View target) {
        target.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(0, top, 0, bottom);
            return insets;
        });
    }

    /** Interrompe in sicurezza l'animazione splash se l'utente avanza o la vista viene scollegata. */
    private void cancelSplashAnim() {
        if (runningTowerView != null) {
            runningTowerView.cancel();
            runningTowerView = null;
        }
        if (runningSplashAnim != null) {
            runningSplashAnim.cancel();
            runningSplashAnim = null;
        }
    }

    // ==================== FASE 2: WIZARD IN STILE PIXEL EXPRESSIVE ====================

    /** Mostra lo step indicato del wizard senza animazione laterale (modalità normale). */
    public void showOnboardingStep(int step) {
        showcaseMode = false;
        showOnboardingStep(step, 0);
    }

    /** Chiamato da {@link MainActivity} dopo la risposta dell'utente al permesso notifiche nello step 5. */
    public void onWizardNotificationPermissionResult() {
        showOnboardingStep(6, 1);
    }

    /**
     * Renderizza un passaggio del wizard in stile Google Pixel Material 3 Expressive.
     *
     * @param step       0 = Scelta recupero dati, 1 = Recupero da File (.zip) o Diamond Sync System,
     *                   2 = Profilo, 3 = Brand, 4 = Stile/Tema, 5 = Notifiche, 6 = Privacy Gemini, 7 = Gemini API Key.
     * @param animateDir direzione transizione orizzontale (+1 avanti, -1 indietro, 0 nessuna animazione).
     */
    private void showOnboardingStep(int step, int animateDir) {
        cancelSplashAnim();
        if (showcaseMode) {
            host.setPreviewPalette(showcaseTheme, showcaseCustomColor);
        } else {
            host.refreshPalette();
        }
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();
        final boolean syncEnabled = prefs.isSyncFeatureEnabled();

        if (!syncEnabled) {
            recoveryUseServer = false;
            recoveryCreateAccountMode = false;
        }
        if (step == 0 && animateDir >= 0) {
            wantsDataRecovery = false;
            recoveryServerVerified = false;
            recoveryVerifiedUrl = "";
            recoveryServerVersion = "";
            recoveryCreateAccountMode = false;
            accountCreatedInStep1 = false;
        }
        if (step > 7) {
            finishOnboarding(!showcaseMode && syncEnabled && prefs.isDiamdSyncAuthenticated());
            return;
        }

        final int totalVisualSteps = (step == 1 && !recoveryCreateAccountMode) ? 2 : 7;
        final int visualStepNum = (step == 0) ? 1 : (step == 1 ? 2 : step);

        LinearLayout shell = new LinearLayout(host);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(palette.bg);
        host.applyInsetsWithKeyboard(shell, null, null);

        int[] stepIcons = {
                R.drawable.ic_stock,
                R.drawable.ic_stock,
                R.drawable.ic_person,
                R.drawable.ic_stock,
                R.drawable.ic_palette,
                R.drawable.ic_notifications,
                R.drawable.ic_ai,
                R.drawable.ic_ai
        };
        final String activeWizardProvider = showcaseMode ? showcaseAiProvider : wizardAiProvider;
        final boolean isClaudeWizard = PrefsManager.AI_PROVIDER_CLAUDE.equals(activeWizardProvider);
        final String wizardProviderName = isClaudeWizard ? "Anthropic Claude" : "Google Gemini";

        String[] titles = {
                "Vuoi recuperare\ni tuoi dati?",
                "Recupera\ni tuoi dati",
                "Il tuo\nprofilo",
                "Scegli il tuo\nbrand",
                "Scegli lo stile\ndell'app",
                "Attiva le\nnotifiche",
                "Motore AI\ne Privacy",
                "Collega\n" + wizardProviderName
        };
        String[] subtitles = {
                syncEnabled
                        ? "Se hai già usato NamaStefano puoi ripristinare subito account, configurazione, API Key e inventario, oppure iniziare da zero."
                        : "Se hai già usato NamaStefano puoi ripristinare subito configurazione, API Key, inventario e movimenti da un file di backup (.zip), oppure iniziare da zero.",
                syncEnabled
                        ? "Scegli se accedere al tuo account Diamond Sync System oppure importare un file di backup unico (.zip)."
                        : "Importa un file di backup unico (.zip) esportato in precedenza da NamaStefano.",
                "Inserisci il tuo nome per personalizzare il profilo e l'avatar. Il cognome è opzionale: se vuoto verrà usato il tuo brand in maiuscolo.",
                "Usato come contesto nell'analisi AI dei fogli giacenza. Potrai cambiarlo quando vuoi.",
                "Prova i temi scuri, chiari o i 30 colori personalizzati con anteprima dal vivo.",
                "Ti avvisiamo appena l'analisi della giacenza è pronta, anche se chiudi l'app o spegni lo schermo.",
                "Scegli il motore AI (puoi configurarne solo uno alla volta) e accetta la relativa informativa privacy.",
                "Inserisci la tua API Key " + wizardProviderName + " per analizzare foto e tabulati (opzionale)."
        };

        // 1) Barra superiore stile Pixel: pulsante circolare "←" a sinistra, icona step centrata, contatore a destra
        FrameLayout topBar = new FrameLayout(host);
        topBar.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(6));

        TextView backCircle = new TextView(host);
        backCircle.setText("←");
        backCircle.setTextSize(19);
        backCircle.setTypeface(Typeface.DEFAULT_BOLD);
        backCircle.setTextColor(palette.textPrimary);
        backCircle.setGravity(Gravity.CENTER);
        backCircle.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(22)));
        backCircle.setOnClickListener(v -> {
            if (step == 0) {
                showWelcomeScreenDirectly();
            } else if (step == 1 && recoveryUseServer && recoveryServerVerified) {
                recoveryServerVerified = false;
                showOnboardingStep(1, -1);
            } else if (step == 2) {
                showOnboardingStep(0, -1);
            } else if (step == 3 && accountCreatedInStep1) {
                showOnboardingStep(1, -1);
            } else {
                showOnboardingStep(step - 1, -1);
            }
        });
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(ui.dp(42), ui.dp(42));
        backLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        topBar.addView(backCircle, backLp);

        ImageView topIcon = new ImageView(host);
        topIcon.setImageResource(stepIcons[step]);
        topIcon.setColorFilter(softTonalColor(palette.accent, palette.isLight));
        FrameLayout.LayoutParams topIconLp = new FrameLayout.LayoutParams(ui.dp(28), ui.dp(28));
        topIconLp.gravity = Gravity.CENTER;
        topBar.addView(topIcon, topIconLp);

        TextView stepCountPill = new TextView(host);
        stepCountPill.setText(visualStepNum + " / " + totalVisualSteps);
        stepCountPill.setTextSize(12);
        stepCountPill.setTypeface(Typeface.DEFAULT_BOLD);
        stepCountPill.setTextColor(palette.textSecondary);
        stepCountPill.setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5));
        stepCountPill.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(14)));
        FrameLayout.LayoutParams scLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        topBar.addView(stepCountPill, scLp);

        shell.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2) Area centrale scrollabile (preserva lo scroll sui refresh live dello stesso step, es. cambio colore)
        if (step != lastRenderedStep) {
            stepScrollY = 0;
            lastRenderedStep = step;
        }
        final ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> stepScrollY = scrollY);

        LinearLayout pageBody = new LinearLayout(host);
        pageBody.setOrientation(LinearLayout.VERTICAL);
        pageBody.setPadding(ui.dp(24), ui.dp(10), ui.dp(24), ui.dp(16));

        TextView titleTv = new TextView(host);
        titleTv.setText(titles[step]);
        titleTv.setTextSize(32);
        titleTv.setLineSpacing(ui.dp(2), 1f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(palette.textPrimary);
        pageBody.addView(titleTv);

        TextView subTv = new TextView(host);
        subTv.setText(subtitles[step]);
        subTv.setTextSize(14);
        subTv.setLineSpacing(ui.dp(2), 1f);
        subTv.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = ui.dp(8);
        pageBody.addView(subTv, subLp);

        final CheckBox[] privacyCbRef = new CheckBox[1];
        final EditText[] firstNameRef = new EditText[1];
        final EditText[] lastNameRef = new EditText[1];
        final EditText[] apiKeyRef = new EditText[1];
        final EditText[] syncServerRef = new EditText[1];
        final EditText[] syncEmailRef = new EditText[1];
        final EditText[] syncPassRef = new EditText[1];
        final EditText[] syncPassConfirmRef = new EditText[1];
        final CheckBox[] regSyncApiCbRef = new CheckBox[1];
        final TextView[] syncStatusRef = new TextView[1];
        wizardRecoveryStatusTv = null;
        int heroShapeColor = softTonalColor(palette.accent, palette.isLight);
        int heroShapeFg = Color.WHITE;

        if (step == 0) {
            // STEP 0 (subito dopo Benvenuto): Passaggio dati — recupera vecchi dati o inizia da zero
            FrameLayout heroWrap = createExpressiveHero(ui.dp(150), heroShapeColor);
            ImageView transferIc = new ImageView(host);
            transferIc.setImageResource(R.drawable.ic_stock);
            transferIc.setColorFilter(heroShapeFg);
            FrameLayout.LayoutParams trLp = new FrameLayout.LayoutParams(ui.dp(46), ui.dp(46));
            trLp.gravity = Gravity.CENTER;
            heroWrap.addView(transferIc, trLp);

            LinearLayout heroCenter = new LinearLayout(host);
            heroCenter.setGravity(Gravity.CENTER);
            heroCenter.setPadding(0, ui.dp(24), 0, ui.dp(24));
            heroCenter.addView(heroWrap);
            pageBody.addView(heroCenter, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else if (step == 1) {
            // STEP 1: Recupero dati — solo file backup (.zip) quando la sincronizzazione remota è disattivata
            if (syncEnabled) {
                LinearLayout modeRow = new LinearLayout(host);
                modeRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mrLp.topMargin = ui.dp(16);

                TextView tabServer = ui.createChipButton("Diamond Sync System", recoveryUseServer);
                tabServer.setOnClickListener(v -> {
                    if (!recoveryUseServer) {
                        recoveryUseServer = true;
                        showOnboardingStep(1, 0);
                    }
                });
                LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tsLp.rightMargin = ui.dp(5);
                modeRow.addView(tabServer, tsLp);

                TextView tabFile = ui.createChipButton("Da file (.zip)", !recoveryUseServer);
                tabFile.setOnClickListener(v -> {
                    if (recoveryUseServer) {
                        recoveryUseServer = false;
                        showOnboardingStep(1, 0);
                    }
                });
                LinearLayout.LayoutParams tfLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tfLp.leftMargin = ui.dp(5);
                modeRow.addView(tabFile, tfLp);
                pageBody.addView(modeRow, mrLp);
            }

            if (syncEnabled && recoveryUseServer) {
                if (!recoveryServerVerified) {
                    // FASE A: chiedi SOLO l'indirizzo del server e verificalo prima di chiedere le credenziali
                    LinearLayout infoCard = ui.createTonalCard();
                    LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    icLp.topMargin = ui.dp(16);
                    infoCard.addView(ui.sectionTitle("1. Indirizzo del server"));
                    infoCard.addView(ui.sectionSubtitle(
                            "Inserisci prima l'indirizzo del tuo server Diamond Sync System: verificheremo che sia valido prima di accedere o creare il tuo account."));
                    pageBody.addView(infoCard, icLp);

                    EditText srvInput = ui.createStyledEditText("https://sync.esempio.it");
                    srvInput.setText(!recoveryVerifiedUrl.isEmpty()
                            ? recoveryVerifiedUrl
                            : (showcaseMode ? showcaseSyncServer : prefs.getDiamdSyncServer()));
                    srvInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
                    srvInput.setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13));
                    srvInput.setBackground(ThemePalette.roundedRect(
                            palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    slp.topMargin = ui.dp(14);
                    pageBody.addView(srvInput, slp);
                    syncServerRef[0] = srvInput;
                } else {
                    // FASE B: server verificato ✓ -> scegli Accedi oppure Crea account direttamente qui
                    LinearLayout verifiedRow = new LinearLayout(host);
                    verifiedRow.setOrientation(LinearLayout.HORIZONTAL);
                    verifiedRow.setGravity(Gravity.CENTER_VERTICAL);
                    verifiedRow.setPadding(ui.dp(14), ui.dp(10), ui.dp(12), ui.dp(10));
                    verifiedRow.setBackground(ThemePalette.roundedRect(
                            palette.surfaceAlt, Color.parseColor("#22C55E"), ui.dp(1), ui.dp(16)));
                    LinearLayout.LayoutParams vrLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    vrLp.topMargin = ui.dp(14);

                    TextView verTv = new TextView(host);
                    verTv.setText("✓ Server verificato"
                            + (recoveryServerVersion.isEmpty() ? "" : (" (v" + recoveryServerVersion + ")"))
                            + "\n" + recoveryVerifiedUrl);
                    verTv.setTextSize(12.5f);
                    verTv.setTypeface(Typeface.DEFAULT_BOLD);
                    verTv.setTextColor(palette.textPrimary);
                    verifiedRow.addView(verTv, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView changeSrvBtn = new TextView(host);
                    changeSrvBtn.setText("Cambia");
                    changeSrvBtn.setTextSize(12);
                    changeSrvBtn.setTypeface(Typeface.DEFAULT_BOLD);
                    changeSrvBtn.setTextColor(palette.accent);
                    changeSrvBtn.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6));
                    changeSrvBtn.setOnClickListener(v -> {
                        recoveryServerVerified = false;
                        showOnboardingStep(1, 0);
                    });
                    verifiedRow.addView(changeSrvBtn);
                    pageBody.addView(verifiedRow, vrLp);

                    // Switch Accedi / Crea account sul server verificato
                    LinearLayout authModeRow = new LinearLayout(host);
                    authModeRow.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams amrLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    amrLp.topMargin = ui.dp(12);

                    TextView tabLoginMode = ui.createChipButton("Accedi", !recoveryCreateAccountMode);
                    tabLoginMode.setOnClickListener(v -> {
                        if (recoveryCreateAccountMode) {
                            recoveryCreateAccountMode = false;
                            showOnboardingStep(1, 0);
                        }
                    });
                    LinearLayout.LayoutParams tlmLp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    tlmLp.rightMargin = ui.dp(5);
                    authModeRow.addView(tabLoginMode, tlmLp);

                    TextView tabCreateMode = ui.createChipButton("Crea account", recoveryCreateAccountMode);
                    tabCreateMode.setOnClickListener(v -> {
                        if (!recoveryCreateAccountMode) {
                            recoveryCreateAccountMode = true;
                            showOnboardingStep(1, 0);
                        }
                    });
                    LinearLayout.LayoutParams tcmLp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    tcmLp.leftMargin = ui.dp(5);
                    authModeRow.addView(tabCreateMode, tcmLp);
                    pageBody.addView(authModeRow, amrLp);

                    if (recoveryCreateAccountMode) {
                        LinearLayout nameRow = new LinearLayout(host);
                        nameRow.setOrientation(LinearLayout.HORIZONTAL);
                        nameRow.setBaselineAligned(false);
                        LinearLayout.LayoutParams nrLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        nrLp.topMargin = ui.dp(12);

                        EditText fnEt = ui.createStyledEditText("Nome (es. Mario)");
                        fnEt.setText(showcaseMode ? showcaseFirstName : prefs.getUserFirstName());
                        fnEt.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
                        fnEt.setBackground(ThemePalette.roundedRect(
                                palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
                        LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        fnLp.rightMargin = ui.dp(5);
                        nameRow.addView(fnEt, fnLp);
                        firstNameRef[0] = fnEt;

                        EditText lnEt = ui.createStyledEditText("Cognome (opzionale)");
                        lnEt.setText(showcaseMode ? showcaseLastName : prefs.getUserLastName());
                        lnEt.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
                        lnEt.setBackground(ThemePalette.roundedRect(
                                palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
                        LinearLayout.LayoutParams lnLp = new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        lnLp.leftMargin = ui.dp(5);
                        nameRow.addView(lnEt, lnLp);
                        lastNameRef[0] = lnEt;
                        pageBody.addView(nameRow, nrLp);
                    }

                    EditText emailInput = ui.createStyledEditText("E-mail account (es. mario@esempio.it)");
                    emailInput.setText(showcaseMode ? showcaseSyncEmail : prefs.getDiamdSyncEmail());
                    emailInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
                    emailInput.setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13));
                    emailInput.setBackground(ThemePalette.roundedRect(
                            palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
                    LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    elp.topMargin = ui.dp(10);
                    pageBody.addView(emailInput, elp);
                    syncEmailRef[0] = emailInput;

                    EditText pwdInput = ui.createStyledEditText(
                            recoveryCreateAccountMode ? "Scegli una password (min. 8 caratteri)" : "Password");
                    pwdInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                    pwdInput.setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13));
                    pwdInput.setBackground(ThemePalette.roundedRect(
                            palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    plp.topMargin = ui.dp(10);
                    pageBody.addView(pwdInput, plp);
                    syncPassRef[0] = pwdInput;

                    final EditText confirmPwdInput;
                    if (recoveryCreateAccountMode) {
                        confirmPwdInput = ui.createStyledEditText("Conferma password");
                        confirmPwdInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                        confirmPwdInput.setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13));
                        confirmPwdInput.setBackground(ThemePalette.roundedRect(
                                palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
                        LinearLayout.LayoutParams cplp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        cplp.topMargin = ui.dp(10);
                        pageBody.addView(confirmPwdInput, cplp);
                        syncPassConfirmRef[0] = confirmPwdInput;
                    } else {
                        confirmPwdInput = null;
                    }

                    LinearLayout syncHelperRow = new LinearLayout(host);
                    syncHelperRow.setOrientation(LinearLayout.HORIZONTAL);
                    syncHelperRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                    LinearLayout.LayoutParams shrLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    shrLp.topMargin = ui.dp(8);

                    final boolean[] pwdVisible = {false};
                    TextView togglePwd = new TextView(host);
                    togglePwd.setText("Mostra password");
                    togglePwd.setTextSize(12.5f);
                    togglePwd.setTypeface(Typeface.DEFAULT_BOLD);
                    togglePwd.setTextColor(palette.textSecondary);
                    togglePwd.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
                    togglePwd.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(16)));
                    togglePwd.setOnClickListener(v -> {
                        pwdVisible[0] = !pwdVisible[0];
                        int t = pwdVisible[0]
                                ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
                                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                        pwdInput.setInputType(t);
                        if (confirmPwdInput != null) confirmPwdInput.setInputType(t);
                        pwdInput.setSelection(pwdInput.getText().length());
                        togglePwd.setText(pwdVisible[0] ? "Nascondi password" : "Mostra password");
                    });
                    syncHelperRow.addView(togglePwd);
                    pageBody.addView(syncHelperRow, shrLp);
                }
            } else {
                LinearLayout zipCard = ui.createTonalCard();
                LinearLayout.LayoutParams zcLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                zcLp.topMargin = ui.dp(18);
                zipCard.addView(ui.sectionTitle("Pacchetto backup (.zip)"));
                zipCard.addView(ui.sectionSubtitle(
                        "Seleziona un file .zip esportato da NamaStefano: ripristina in un solo passaggio impostazioni (.conf), inventario (.xlsx) e, se inclusi, i movimenti precedenti."));
                pageBody.addView(zipCard, zcLp);
            }

            TextView liveStatusTv = new TextView(host);
            liveStatusTv.setTextSize(12.5f);
            liveStatusTv.setLineSpacing(ui.dp(2), 1f);
            liveStatusTv.setTextColor(palette.textSecondary);
            liveStatusTv.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
            liveStatusTv.setBackground(ThemePalette.roundedRect(
                    palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(16)));
            liveStatusTv.setVisibility(View.GONE);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stLp.topMargin = ui.dp(14);
            pageBody.addView(liveStatusTv, stLp);
            syncStatusRef[0] = liveStatusTv;
            wizardRecoveryStatusTv = liveStatusTv;
        } else if (step == 2) {
            // STEP 2: Profilo utente (Nome + Cognome con rotazione iniziale casuale degli stili avatar)
            boolean animateAvatarRoll = (animateDir >= 0);
            if (animateAvatarRoll) {
                if (showcaseMode) {
                    showcaseAvatarSeed = generateRandomAvatarSeed(showcaseAvatarSeed);
                } else {
                    prefs.regenerateUserAvatarSeed();
                }
            }
            LinearLayout profileSec = buildProfileFieldsSection(firstNameRef, lastNameRef, animateAvatarRoll);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prLp.topMargin = ui.dp(18);
            pageBody.addView(profileSec, prLp);
        } else if (step == 3) {
            // STEP 3: Brand — grande forma geometrica Pixel pulita che cambia sagoma casualmente
            brandShapeIndex = pickNextRandomBrandShape();
            FrameLayout heroWrap = createExpressiveHero(ui.dp(146), heroShapeColor, brandShapeIndex);
            LinearLayout heroCenter = new LinearLayout(host);
            heroCenter.setGravity(Gravity.CENTER);
            heroCenter.setPadding(0, ui.dp(16), 0, ui.dp(16));
            heroCenter.addView(heroWrap);
            pageBody.addView(heroCenter, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            populatePixelBrandPills(pageBody, () -> showOnboardingStep(3, 0));
        } else if (step == 4) {
            // STEP 4: Stile / Tema + 30 colori
            FrameLayout heroWrap = createExpressiveHero(ui.dp(88), heroShapeColor);
            ImageView themeIc = new ImageView(host);
            themeIc.setImageResource(R.drawable.ic_settings);
            themeIc.setColorFilter(heroShapeFg);
            FrameLayout.LayoutParams tiLp = new FrameLayout.LayoutParams(ui.dp(30), ui.dp(30));
            tiLp.gravity = Gravity.CENTER;
            heroWrap.addView(themeIc, tiLp);

            LinearLayout heroCenter = new LinearLayout(host);
            heroCenter.setGravity(Gravity.CENTER);
            heroCenter.setPadding(0, ui.dp(12), 0, ui.dp(12));
            heroCenter.addView(heroWrap);
            pageBody.addView(heroCenter);

            populatePixelThemePills(pageBody, () -> showOnboardingStep(4, 0));
        } else if (step == 5) {
            // STEP 5: Richiesta permesso Notifiche (per avanzamento live e avviso al termine in background)
            FrameLayout heroWrap = createExpressiveHero(ui.dp(150), heroShapeColor);
            ImageView notifIc = new ImageView(host);
            notifIc.setImageResource(R.drawable.ic_notifications);
            notifIc.setColorFilter(heroShapeFg);
            FrameLayout.LayoutParams niLp = new FrameLayout.LayoutParams(ui.dp(46), ui.dp(46));
            niLp.gravity = Gravity.CENTER;
            heroWrap.addView(notifIc, niLp);

            LinearLayout heroCenter = new LinearLayout(host);
            heroCenter.setGravity(Gravity.CENTER);
            heroCenter.setPadding(0, ui.dp(24), 0, ui.dp(24));
            heroCenter.addView(heroWrap);
            pageBody.addView(heroCenter, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else if (step == 6) {
            // STEP 6: Scelta esclusiva Motore AI (Google Gemini o Anthropic Claude) + Clausola Privacy dedicata
            LinearLayout providerRow = new LinearLayout(host);
            providerRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams prRowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prRowLp.topMargin = ui.dp(14);

            TextView geminiChip = ui.createChipButton("Google Gemini", !isClaudeWizard);
            geminiChip.setOnClickListener(v -> {
                if (isClaudeWizard) {
                    if (showcaseMode) showcaseAiProvider = PrefsManager.AI_PROVIDER_GEMINI;
                    else wizardAiProvider = PrefsManager.AI_PROVIDER_GEMINI;
                    showOnboardingStep(6, 0);
                }
            });
            LinearLayout.LayoutParams gcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            gcLp.rightMargin = ui.dp(8);
            providerRow.addView(geminiChip, gcLp);

            TextView claudeChip = ui.createChipButton("Anthropic Claude", isClaudeWizard);
            claudeChip.setOnClickListener(v -> {
                if (!isClaudeWizard) {
                    if (showcaseMode) showcaseAiProvider = PrefsManager.AI_PROVIDER_CLAUDE;
                    else wizardAiProvider = PrefsManager.AI_PROVIDER_CLAUDE;
                    showOnboardingStep(6, 0);
                }
            });
            providerRow.addView(claudeChip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            pageBody.addView(providerRow, prRowLp);

            LinearLayout privacyCard = buildPrivacyConsentSection(privacyCbRef, activeWizardProvider);
            LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pcLp.topMargin = ui.dp(14);
            pageBody.addView(privacyCard, pcLp);
        } else if (step == 7) {
            // STEP 7: API Key del solo motore AI scelto (opzionale)
            FrameLayout heroWrap = createExpressiveHero(ui.dp(136), heroShapeColor);
            ImageView aiIc = new ImageView(host);
            aiIc.setImageResource(R.drawable.ic_ai);
            aiIc.setColorFilter(heroShapeFg);
            FrameLayout.LayoutParams aiLp = new FrameLayout.LayoutParams(ui.dp(44), ui.dp(44));
            aiLp.gravity = Gravity.CENTER;
            heroWrap.addView(aiIc, aiLp);

            LinearLayout heroCenter = new LinearLayout(host);
            heroCenter.setGravity(Gravity.CENTER);
            heroCenter.setPadding(0, ui.dp(16), 0, ui.dp(16));
            heroCenter.addView(heroWrap);
            pageBody.addView(heroCenter, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            EditText apiInput = ui.createStyledEditText(isClaudeWizard
                    ? "Incolla qui la tua Claude API Key (sk-ant-...)..."
                    : "Incolla qui la tua Gemini API Key...");
            apiInput.setText(showcaseMode ? showcaseApiKey : "");
            apiInput.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            apiInput.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
            apiInput.setBackground(ThemePalette.roundedRect(
                    palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
            pageBody.addView(apiInput, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            apiKeyRef[0] = apiInput;

            String existingKey = isClaudeWizard ? prefs.getClaudeApiKey() : prefs.getApiKey();
            if (!showcaseMode && !existingKey.isEmpty()) {
                TextView savedHint = new TextView(host);
                savedHint.setText("Chiave " + wizardProviderName + " già salvata nell'archivio sicuro: "
                        + SecretStore.maskForDisplay(existingKey)
                        + " (lascia vuoto per mantenerla)");
                savedHint.setTextSize(12);
                savedHint.setTextColor(palette.textSecondary);
                LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                shLp.topMargin = ui.dp(6);
                pageBody.addView(savedHint, shLp);
            }

            LinearLayout helperRow = new LinearLayout(host);
            helperRow.setOrientation(LinearLayout.HORIZONTAL);
            helperRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hrLp.topMargin = ui.dp(10);

            TextView apiLink = new TextView(host);
            apiLink.setText(isClaudeWizard
                    ? "Apri Anthropic Console (API Keys) ↗"
                    : "Crea gratis su Google AI Studio ↗");
            apiLink.setTextSize(13);
            apiLink.setTypeface(Typeface.DEFAULT_BOLD);
            apiLink.setTextColor(palette.accent);
            apiLink.setPaintFlags(apiLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            final String consoleUrl = isClaudeWizard
                    ? MainActivity.CLAUDE_CONSOLE_KEYS_URL
                    : MainActivity.AI_STUDIO_KEYS_URL;
            apiLink.setOnClickListener(v -> ui.openExternalHttpsLink(consoleUrl));
            helperRow.addView(apiLink, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final boolean[] visible = {false};
            TextView toggleVis = new TextView(host);
            toggleVis.setText("Mostra");
            toggleVis.setTextSize(13);
            toggleVis.setTypeface(Typeface.DEFAULT_BOLD);
            toggleVis.setTextColor(palette.textSecondary);
            toggleVis.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
            toggleVis.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(16)));
            toggleVis.setOnClickListener(v -> {
                visible[0] = !visible[0];
                apiInput.setInputType(visible[0]
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
                apiInput.setSelection(apiInput.getText().length());
                toggleVis.setText(visible[0] ? "Nascondi" : "Mostra");
            });
            helperRow.addView(toggleVis);
            pageBody.addView(helperRow, hrLp);

            if (syncEnabled && (showcaseMode ? accountCreatedInStep1 : prefs.isDiamdSyncAuthenticated())) {
                CheckBox syncKeyStep6Cb = new CheckBox(host);
                syncKeyStep6Cb.setText("Salva anche la Gemini API Key sull'account Diamond Sync System");
                syncKeyStep6Cb.setTextSize(13);
                syncKeyStep6Cb.setTypeface(Typeface.DEFAULT_BOLD);
                syncKeyStep6Cb.setTextColor(palette.textPrimary);
                syncKeyStep6Cb.setChecked(true);
                syncKeyStep6Cb.setButtonTintList(ColorStateList.valueOf(palette.accent));
                LinearLayout.LayoutParams sk6Lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sk6Lp.topMargin = ui.dp(14);
                pageBody.addView(syncKeyStep6Cb, sk6Lp);
                regSyncApiCbRef[0] = syncKeyStep6Cb;
            }
        }

        scroll.addView(pageBody);
        shell.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 3) Pila inferiore di pulsanti pill a tutta larghezza (stile configurazione Pixel)
        LinearLayout bottomStack = new LinearLayout(host);
        bottomStack.setOrientation(LinearLayout.VERTICAL);
        bottomStack.setBackgroundColor(palette.bg);
        bottomStack.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), ui.dp(20));

        if (step == 0) {
            Button yesRecoverPill = createPixelFullPill("Sì, recupera dati", true);
            yesRecoverPill.setOnClickListener(v -> {
                wantsDataRecovery = true;
                showOnboardingStep(1, 1);
            });
            bottomStack.addView(yesRecoverPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            Button startFreshPill = createPixelFullPill("No, inizia da zero", false);
            LinearLayout.LayoutParams sfLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sfLp.topMargin = ui.dp(10);
            startFreshPill.setOnClickListener(v -> {
                wantsDataRecovery = false;
                showOnboardingStep(2, 1);
            });
            bottomStack.addView(startFreshPill, sfLp);
        } else if (step == 1) {
            Button skipRecPill = createPixelFullPill("Inizia da zero invece", false);

            if (syncEnabled && recoveryUseServer) {
                if (!recoveryServerVerified) {
                    Button verifyBtn = createPixelFullPill("Verifica server", true);
                    verifyBtn.setOnClickListener(v -> {
                        String srv = syncServerRef[0] != null ? syncServerRef[0].getText().toString().trim() : "";
                        if (showcaseMode) {
                            showcaseSyncServer = srv;
                            recoveryVerifiedUrl = srv.isEmpty() ? "https://sync.showcase.example" : srv;
                            recoveryServerVersion = "ShowCase";
                            recoveryServerVerified = true;
                            showOnboardingStep(1, 0);
                            return;
                        }
                        TextView statusView = syncStatusRef[0];
                        verifyBtn.setEnabled(false);
                        verifyBtn.setAlpha(0.6f);
                        skipRecPill.setEnabled(false);
                        skipRecPill.setAlpha(0.6f);
                        if (statusView != null) {
                            statusView.setVisibility(View.VISIBLE);
                            statusView.setTextColor(palette.accent);
                            statusView.setText("Verifica server Diamond Sync System in corso...");
                        }
                        host.getSyncController().verifyServerHealth(srv, new DiamondSyncController.ConnectCallback() {
                            @Override
                            public void onStatus(String message) {
                                if (statusView != null) {
                                    statusView.setVisibility(View.VISIBLE);
                                    statusView.setTextColor(palette.accent);
                                    statusView.setText(message);
                                }
                            }

                            @Override
                            public void onSuccess(String message) {
                                int sep = message.indexOf('|');
                                recoveryVerifiedUrl = sep >= 0 ? message.substring(0, sep) : message;
                                recoveryServerVersion = sep >= 0 ? message.substring(sep + 1) : "";
                                recoveryServerVerified = true;
                                showOnboardingStep(1, 0);
                            }

                            @Override
                            public void onError(String error) {
                                verifyBtn.setEnabled(true);
                                verifyBtn.setAlpha(1f);
                                skipRecPill.setEnabled(true);
                                skipRecPill.setAlpha(1f);
                                if (statusView != null) {
                                    statusView.setVisibility(View.VISIBLE);
                                    statusView.setTextColor(Color.parseColor("#EF4444"));
                                    statusView.setText("✗ " + error);
                                }
                            }
                        });
                    });
                    bottomStack.addView(verifyBtn, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                } else if (!recoveryCreateAccountMode) {
                    Button connectPill = createPixelFullPill("Accedi e recupera dati", true);
                    connectPill.setOnClickListener(v -> {
                        String email = syncEmailRef[0] != null ? syncEmailRef[0].getText().toString().trim() : "";
                        String pwd = syncPassRef[0] != null ? syncPassRef[0].getText().toString() : "";
                        if (showcaseMode) {
                            showcaseSyncEmail = email;
                            finishOnboarding(false);
                            return;
                        }
                        TextView statusView = syncStatusRef[0];

                        connectPill.setEnabled(false);
                        connectPill.setAlpha(0.6f);
                        skipRecPill.setEnabled(false);
                        skipRecPill.setAlpha(0.6f);
                        if (statusView != null) {
                            statusView.setVisibility(View.VISIBLE);
                            statusView.setTextColor(palette.accent);
                            statusView.setText("Accesso a Diamond Sync System in corso...");
                        }

                        host.getSyncController().testAndConnect(recoveryVerifiedUrl, email, pwd, true,
                                new DiamondSyncController.ConnectCallback() {
                                    @Override
                                    public void onStatus(String message) {
                                        if (statusView != null) {
                                            statusView.setVisibility(View.VISIBLE);
                                            statusView.setTextColor(palette.accent);
                                            statusView.setText(message);
                                        }
                                    }

                                    @Override
                                    public void onSuccess(String message) {
                                        if (statusView != null) {
                                            statusView.setVisibility(View.VISIBLE);
                                            statusView.setTextColor(Color.parseColor("#22C55E"));
                                            statusView.setText("✓ " + message);
                                        }
                                        prefs.setPrivacyConsentAccepted(true);
                                        host.refreshPalette();
                                        ui.toast(message);
                                        finishOnboarding(false);
                                    }

                                    @Override
                                    public void onError(String error) {
                                        connectPill.setEnabled(true);
                                        connectPill.setAlpha(1f);
                                        skipRecPill.setEnabled(true);
                                        skipRecPill.setAlpha(1f);
                                        if (statusView != null) {
                                            statusView.setVisibility(View.VISIBLE);
                                            statusView.setTextColor(Color.parseColor("#EF4444"));
                                            statusView.setText("✗ " + error);
                                        }
                                    }
                                });
                    });
                    bottomStack.addView(connectPill, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                } else {
                    // Crea account direttamente sul server verificato -> salta Profilo (step 2) e salta Step 7!
                    Button createAccPill = createPixelFullPill("Crea account e continua", true);
                    createAccPill.setOnClickListener(v -> {
                        String fn = firstNameRef[0] != null ? firstNameRef[0].getText().toString().trim() : "";
                        String ln = lastNameRef[0] != null ? lastNameRef[0].getText().toString().trim() : "";
                        String email = syncEmailRef[0] != null ? syncEmailRef[0].getText().toString().trim() : "";
                        String pwd = syncPassRef[0] != null ? syncPassRef[0].getText().toString() : "";
                        String pwdConfirm = syncPassConfirmRef[0] != null ? syncPassConfirmRef[0].getText().toString() : "";
                        TextView statusView = syncStatusRef[0];

                        if (fn.isEmpty()) {
                            ui.toast("Inserisci almeno il nome.");
                            return;
                        }
                        if (!DiamondSyncController.isValidEmailFormat(email)) {
                            ui.toast("Inserisci un'e-mail valida (es. mario@esempio.it).");
                            return;
                        }
                        if (pwd.length() < 8) {
                            ui.toast("La password deve contenere almeno 8 caratteri.");
                            return;
                        }
                        if (!pwd.equals(pwdConfirm)) {
                            ui.toast("Le due password non coincidono.");
                            return;
                        }

                        if (showcaseMode) {
                            showcaseFirstName = fn;
                            showcaseLastName = ln;
                            showcaseSyncEmail = email;
                            showcaseAvatarSeed = generateRandomAvatarSeed(showcaseAvatarSeed);
                            accountCreatedInStep1 = true;
                            ui.toast("ShowCase: account simulato (nessun dato salvato)");
                            showOnboardingStep(3, 1);
                            return;
                        }

                        prefs.setUserFirstName(fn);
                        prefs.setUserLastName(ln);
                        prefs.regenerateUserAvatarSeed();

                        createAccPill.setEnabled(false);
                        createAccPill.setAlpha(0.6f);
                        skipRecPill.setEnabled(false);
                        skipRecPill.setAlpha(0.6f);
                        if (statusView != null) {
                            statusView.setVisibility(View.VISIBLE);
                            statusView.setTextColor(palette.accent);
                            statusView.setText("Creazione account su Diamond Sync System...");
                        }

                        host.getSyncController().registerAndConnect(recoveryVerifiedUrl, email, pwd, false,
                                new DiamondSyncController.ConnectCallback() {
                                    @Override
                                    public void onStatus(String message) {
                                        if (statusView != null) {
                                            statusView.setVisibility(View.VISIBLE);
                                            statusView.setTextColor(palette.accent);
                                            statusView.setText(message);
                                        }
                                    }

                                    @Override
                                    public void onSuccess(String message) {
                                        accountCreatedInStep1 = true;
                                        ui.toast("Account creato! Completa brand, stile e API Key.");
                                        showOnboardingStep(3, 1);
                                    }

                                    @Override
                                    public void onError(String error) {
                                        createAccPill.setEnabled(true);
                                        createAccPill.setAlpha(1f);
                                        skipRecPill.setEnabled(true);
                                        skipRecPill.setAlpha(1f);
                                        if (statusView != null) {
                                            statusView.setVisibility(View.VISIBLE);
                                            statusView.setTextColor(Color.parseColor("#EF4444"));
                                            statusView.setText("✗ " + error);
                                        }
                                    }
                                });
                    });
                    bottomStack.addView(createAccPill, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
            } else {
                Button pickZipPill = createPixelFullPill("Seleziona file backup (.zip)", true);
                pickZipPill.setOnClickListener(v -> {
                    if (showcaseMode) {
                        finishOnboarding(false);
                        return;
                    }
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                            "application/zip",
                            "application/x-zip-compressed",
                            "application/octet-stream"
                    });
                    host.startActivityForResult(intent, MainActivity.REQ_WIZARD_IMPORT_ZIP);
                });
                bottomStack.addView(pickZipPill, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            skLp.topMargin = ui.dp(10);
            skipRecPill.setOnClickListener(v -> {
                wantsDataRecovery = false;
                showOnboardingStep(2, 1);
            });
            bottomStack.addView(skipRecPill, skLp);
        } else if (step == 2) {
            Button nextPill = createPixelFullPill("Avanti", true);
            nextPill.setOnClickListener(v -> {
                String fn = firstNameRef[0] != null ? firstNameRef[0].getText().toString().trim() : "";
                String ln = lastNameRef[0] != null ? lastNameRef[0].getText().toString().trim() : "";
                if (fn.isEmpty()) {
                    ui.toast("Inserisci il nome per continuare.");
                    return;
                }
                if (showcaseMode) {
                    showcaseFirstName = fn;
                    showcaseLastName = ln;
                } else {
                    prefs.setUserFirstName(fn);
                    prefs.setUserLastName(ln);
                }
                showOnboardingStep(3, 1);
            });
            bottomStack.addView(nextPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else if (step == 5) {
            boolean alreadyEnabled = !showcaseMode && host.areNotificationsEnabled();
            Button allowNotifPill = createPixelFullPill(
                    alreadyEnabled ? "Notifiche attive ✓ — Avanti" : "Attiva notifiche", true);
            allowNotifPill.setOnClickListener(v -> {
                if (showcaseMode || host.areNotificationsEnabled()) {
                    showOnboardingStep(6, 1);
                } else {
                    host.requestNotificationPermission(MainActivity.REQ_WIZARD_NOTIFICATIONS);
                }
            });
            bottomStack.addView(allowNotifPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (!alreadyEnabled) {
                Button skipNotifPill = createPixelFullPill("Non ora", false);
                LinearLayout.LayoutParams snLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                snLp.topMargin = ui.dp(10);
                skipNotifPill.setOnClickListener(v -> showOnboardingStep(6, 1));
                bottomStack.addView(skipNotifPill, snLp);
            }
        } else if (step == 6) {
            Button acceptPill = createPixelFullPill("Accetto e continua", true);
            acceptPill.setOnClickListener(v -> {
                if (privacyCbRef[0] == null || !privacyCbRef[0].isChecked()) {
                    ui.toast("Spunta la casella per accettare l'informativa privacy di " + wizardProviderName + ".");
                    return;
                }
                if (showcaseMode) {
                    if (isClaudeWizard) showcaseClaudePrivacyAccepted = true;
                    else showcaseGeminiPrivacyAccepted = true;
                } else {
                    if (!activeWizardProvider.equals(prefs.getAiProvider())) {
                        prefs.switchAiProvider(activeWizardProvider);
                    }
                    prefs.setPrivacyConsentAcceptedFor(activeWizardProvider, true);
                }
                showOnboardingStep(7, 1);
            });
            bottomStack.addView(acceptPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else if (step == 7) {
            final boolean alreadyAuthed = !showcaseMode && prefs.isDiamdSyncAuthenticated();
            Button finishPill = createPixelFullPill("Completa configurazione", true);
            finishPill.setOnClickListener(v -> {
                if (!showcaseMode) {
                    if (!activeWizardProvider.equals(prefs.getAiProvider())) {
                        prefs.switchAiProvider(activeWizardProvider);
                    }
                    if (apiKeyRef[0] != null) {
                        String entered = apiKeyRef[0].getText().toString().trim();
                        if (!entered.isEmpty()) {
                            boolean savedEncrypted = prefs.setActiveAiApiKeySecure(entered);
                            if (!savedEncrypted) {
                                ui.toast("Archivio sicuro non disponibile: API Key tenuta solo in memoria per questa sessione.");
                            }
                        }
                    }
                    if (alreadyAuthed && regSyncApiCbRef[0] != null) {
                        prefs.setSyncGeminiApiKeyEnabled(regSyncApiCbRef[0].isChecked());
                    }
                }
                finishOnboarding(alreadyAuthed);
            });
            bottomStack.addView(finishPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            Button skipApiPill = createPixelFullPill("Configura più tardi", false);
            LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            skLp.topMargin = ui.dp(10);
            skipApiPill.setOnClickListener(v -> finishOnboarding(alreadyAuthed));
            bottomStack.addView(skipApiPill, skLp);
        } else {
            Button nextPill = createPixelFullPill("Avanti", true);
            nextPill.setOnClickListener(v -> showOnboardingStep(step + 1, 1));
            bottomStack.addView(nextPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        shell.addView(bottomStack, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        host.setContentView(shell);
        host.applySystemBarsCustom(palette.bg, palette.bg, palette.isLight);
        shell.requestApplyInsets();

        // Transizione fluida tra uno step e l'altro, oppure ripristino scroll sui refresh live dello stesso step
        if (animateDir != 0) {
            float offset = ui.dp(28) * animateDir;
            pageBody.setAlpha(0f);
            pageBody.setTranslationX(offset);
            pageBody.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(260)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } else if (stepScrollY > 0) {
            final int targetY = stepScrollY;
            scroll.getViewTreeObserver().addOnGlobalLayoutListener(
                    new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            scroll.scrollTo(0, targetY);
                        }
                    });
        }
    }

    // ==================== SCHERMATA MIGRAZIONE (UTENTI DA VERSIONI PRECEDENTI) ====================

    /**
     * Mostra una schermata guidata compatta agli utenti che aggiornano da una versione precedente
     * (con onboarding già completato) per raccogliere esclusivamente le nuove informazioni mancanti:
     * Nome, Cognome e consenso Privacy/Gemini API, preservando intatti stock e impostazioni esistenti.
     */
    public void showMigrationSetupScreen() {
        cancelSplashAnim();
        host.refreshPalette();
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        boolean needProfile = prefs.getUserFirstName().isEmpty();
        boolean needPrivacy = !prefs.isPrivacyConsentAccepted();

        LinearLayout shell = new LinearLayout(host);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(palette.bg);
        host.applyInsetsWithKeyboard(shell, null, null);

        // Barra superiore con icona centrata e badge aggiornamento
        FrameLayout topBar = new FrameLayout(host);
        topBar.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(6));

        ImageView topIcon = new ImageView(host);
        topIcon.setImageResource(R.drawable.ic_settings);
        topIcon.setColorFilter(softTonalColor(palette.accent, palette.isLight));
        FrameLayout.LayoutParams topIconLp = new FrameLayout.LayoutParams(ui.dp(28), ui.dp(28));
        topIconLp.gravity = Gravity.CENTER;
        topBar.addView(topIcon, topIconLp);

        TextView badge = new TextView(host);
        badge.setText("Aggiornamento");
        badge.setTextSize(11);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(palette.accentText);
        badge.setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5));
        badge.setBackground(ThemePalette.roundedRect(palette.accent, 0, 0, ui.dp(14)));
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        topBar.addView(badge, bLp);

        shell.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);

        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(24), ui.dp(10), ui.dp(24), ui.dp(18));

        TextView titleTv = new TextView(host);
        titleTv.setText("Completa le novità\ndella versione");
        titleTv.setTextSize(30);
        titleTv.setLineSpacing(ui.dp(2), 1f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(palette.textPrimary);
        body.addView(titleTv);

        TextView subTv = new TextView(host);
        subTv.setText("Il tuo stock, i tuoi snapshot e le impostazioni sono già salvi. Completa solo questi nuovi campi per continuare:");
        subTv.setTextSize(14);
        subTv.setLineSpacing(ui.dp(2), 1f);
        subTv.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = ui.dp(8);
        body.addView(subTv, sLp);

        final EditText[] firstNameRef = new EditText[1];
        final EditText[] lastNameRef = new EditText[1];
        final CheckBox[] privacyCbRef = new CheckBox[1];

        if (needProfile) {
            prefs.regenerateUserAvatarSeed();
            LinearLayout profileSec = buildProfileFieldsSection(firstNameRef, lastNameRef, true);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pLp.topMargin = ui.dp(18);
            body.addView(profileSec, pLp);
        }

        if (needPrivacy) {
            LinearLayout privacySec = buildPrivacyConsentSection(privacyCbRef);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prLp.topMargin = ui.dp(18);
            body.addView(privacySec, prLp);
        }

        scroll.addView(body);
        shell.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottomStack = new LinearLayout(host);
        bottomStack.setOrientation(LinearLayout.VERTICAL);
        bottomStack.setBackgroundColor(palette.bg);
        bottomStack.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), ui.dp(20));

        Button saveContinuePill = createPixelFullPill("Salva e continua", true);
        saveContinuePill.setOnClickListener(v -> {
            if (needProfile) {
                String fn = firstNameRef[0] != null ? firstNameRef[0].getText().toString().trim() : "";
                String ln = lastNameRef[0] != null ? lastNameRef[0].getText().toString().trim() : "";
                if (fn.isEmpty()) {
                    ui.toast("Inserisci il nome per continuare.");
                    return;
                }
                prefs.setUserFirstName(fn);
                prefs.setUserLastName(ln);
            }
            if (needPrivacy) {
                if (privacyCbRef[0] == null || !privacyCbRef[0].isChecked()) {
                    ui.toast("Accetta l'informativa privacy del motore AI per proseguire.");
                    return;
                }
                prefs.setActiveAiPrivacyConsentAccepted(true);
            }
            AppLogger.ok("MIGRATION", "Migrazione profilo e consenso privacy completata");
            host.enterMainApp();
        });
        bottomStack.addView(saveContinuePill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        shell.addView(bottomStack, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        host.setContentView(shell);
        host.applySystemBarsCustom(palette.bg, palette.bg, palette.isLight);
        shell.requestApplyInsets();
    }

    // ==================== SEZIONI RIUTILIZZABILI (PRIVACY & PROFILO) ====================

    private LinearLayout buildPrivacyConsentSection(CheckBox[] cbOut) {
        return buildPrivacyConsentSection(cbOut, host.getPrefs().getAiProvider());
    }

    /** Costruisce il blocco informativo privacy & tariffe specifico per Google Gemini o Anthropic Claude. */
    private LinearLayout buildPrivacyConsentSection(CheckBox[] cbOut, String provider) {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();
        boolean isClaude = PrefsManager.AI_PROVIDER_CLAUDE.equalsIgnoreCase(provider);

        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        box.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));

        TextView head1 = new TextView(host);
        head1.setText(isClaude
                ? "Trattamento dei dati con Anthropic Claude"
                : "Trattamento dei dati con Google Gemini");
        head1.setTextSize(14);
        head1.setTypeface(Typeface.DEFAULT_BOLD);
        head1.setTextColor(palette.textPrimary);
        box.addView(head1);

        TextView p1 = new TextView(host);
        p1.setText(isClaude
                ? "• Le foto o i documenti che scegli nella sezione AI vengono inviati direttamente alle API di Anthropic Claude (api.anthropic.com) usando la tua API Key personale per estrarre modelli e giacenze.\n"
                        + "• L'app non utilizza server intermedi di terze parti: la API Key è cifrata nell'Android Keystore, mentre inventario, snapshot e impostazioni restano nella cartella privata del dispositivo (non cifrata dall'app ed esclusa dai backup cloud Android)."
                : "• Le foto o i documenti che scegli nella sezione AI vengono inviati direttamente alle API di Google Gemini usando la tua API Key personale per estrarre modelli e giacenze.\n"
                        + "• L'app non utilizza server intermedi di terze parti: la API Key è cifrata nell'Android Keystore, mentre inventario, snapshot e impostazioni restano salvati nella cartella privata del dispositivo (non cifrata dall'app e non inclusa nei backup cloud Android).");
        p1.setTextSize(13);
        p1.setLineSpacing(ui.dp(2), 1f);
        p1.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams p1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p1Lp.topMargin = ui.dp(6);
        box.addView(p1, p1Lp);

        TextView head2 = new TextView(host);
        head2.setText(isClaude
                ? "Crediti API e tariffe Anthropic"
                : "Limiti gratuiti e tariffe Google");
        head2.setTextSize(14);
        head2.setTypeface(Typeface.DEFAULT_BOLD);
        head2.setTextColor(palette.textPrimary);
        LinearLayout.LayoutParams h2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        h2Lp.topMargin = ui.dp(14);
        box.addView(head2, h2Lp);

        TextView p2 = new TextView(host);
        p2.setText(isClaude
                ? "• L'uso delle API Anthropic Claude richiede un account e crediti API configurati su Anthropic Console.\n"
                        + "• Tutti i costi a consumo e i limiti d'uso sono stabiliti e fatturati esclusivamente da Anthropic e non da questa applicazione."
                : "• L'uso delle API Google Gemini è gratuito fino ai limiti di quota stabiliti da Google su Google AI Studio.\n"
                        + "• Oltre tali limiti (o se attivi la fatturazione sul tuo account Google) si applica esclusivamente il tariffario imposto da Google e non da questa applicazione.");
        p2.setTextSize(13);
        p2.setLineSpacing(ui.dp(2), 1f);
        p2.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams p2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p2Lp.topMargin = ui.dp(6);
        box.addView(p2, p2Lp);

        CheckBox consentCb = new CheckBox(host);
        consentCb.setText(isClaude
                ? "Ho letto e compreso l'informativa sulla privacy, l'invio dei dati ad Anthropic Claude tramite la mia API Key e i costi/tariffe imposti da Anthropic."
                : "Ho letto e compreso l'informativa sulla privacy, l'invio dei dati a Google Gemini tramite la mia API Key e i limiti/tariffe imposti da Google.");
        consentCb.setTextSize(13);
        consentCb.setTypeface(Typeface.DEFAULT_BOLD);
        consentCb.setTextColor(palette.textPrimary);
        consentCb.setChecked(showcaseMode
                ? (isClaude ? showcaseClaudePrivacyAccepted : showcaseGeminiPrivacyAccepted)
                : prefs.isPrivacyConsentAcceptedFor(provider));
        consentCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = ui.dp(14);
        box.addView(consentCb, cbLp);

        cbOut[0] = consentCb;
        return box;
    }

    /** Costruisce l'anteprima live dell'avatar circolare (con opzionale rotazione iniziale tra gli stili) e i campi Nome/Cognome. */
    private LinearLayout buildProfileFieldsSection(EditText[] firstNameOut, EditText[] lastNameOut, boolean playIntroRoll) {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout wrap = new LinearLayout(host);
        wrap.setOrientation(LinearLayout.VERTICAL);

        final long finalSeed = showcaseMode ? showcaseAvatarSeed : prefs.getUserAvatarSeed();
        final String initFirstName = showcaseMode ? showcaseFirstName : prefs.getUserFirstName();
        final String initLastName = showcaseMode ? showcaseLastName : prefs.getUserLastName();
        final TextView avatarPreview = new TextView(host);
        // Nel Wizard (prima della scelta del Brand) mostra solo le iniziali dei campi realmente inseriti
        avatarPreview.setText(PrefsManager.computeInitials(initFirstName, initLastName));
        avatarPreview.setTextSize(30);
        avatarPreview.setTypeface(Typeface.DEFAULT_BOLD);
        avatarPreview.setTextColor(Color.WHITE);
        avatarPreview.setShadowLayer(6f, 0f, 2f, Color.parseColor("#88000000"));
        avatarPreview.setGravity(Gravity.CENTER);
        avatarPreview.setBackground(new AvatarWaveDrawable(finalSeed));
        avatarPreview.setOnClickListener(v -> {
            long newSeed;
            if (showcaseMode) {
                showcaseAvatarSeed = generateRandomAvatarSeed(showcaseAvatarSeed);
                newSeed = showcaseAvatarSeed;
            } else {
                newSeed = prefs.regenerateUserAvatarSeed();
            }
            avatarPreview.setBackground(new AvatarWaveDrawable(newSeed));
            avatarPreview.animate().cancel();
            avatarPreview.setScaleX(0.90f);
            avatarPreview.setScaleY(0.90f);
            avatarPreview.animate().scaleX(1f).scaleY(1f).setDuration(220)
                    .setInterpolator(new OvershootInterpolator(1.3f)).start();
        });

        // Rotazione iniziale automatica tra più stili casuali prima di fermarsi sullo stile estratto
        if (playIntroRoll) {
            final long[] rollSeeds = new long[5];
            Random rollRng = new Random(System.nanoTime());
            for (int i = 0; i < rollSeeds.length - 1; i++) {
                rollSeeds[i] = rollRng.nextLong();
                if (rollSeeds[i] == 0L) rollSeeds[i] = i + 77L;
            }
            rollSeeds[rollSeeds.length - 1] = finalSeed;

            avatarPreview.setBackground(new AvatarWaveDrawable(rollSeeds[0]));
            for (int i = 1; i < rollSeeds.length; i++) {
                final int stepIdx = i;
                avatarPreview.postDelayed(() -> {
                    if (!avatarPreview.isAttachedToWindow()) return;
                    avatarPreview.setBackground(new AvatarWaveDrawable(rollSeeds[stepIdx]));
                    avatarPreview.setScaleX(0.92f);
                    avatarPreview.setScaleY(0.92f);
                    avatarPreview.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(150)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                }, i * 170L);
            }
        }

        LinearLayout avatarRow = new LinearLayout(host);
        avatarRow.setOrientation(LinearLayout.VERTICAL);
        avatarRow.setGravity(Gravity.CENTER);
        avatarRow.setPadding(0, ui.dp(4), 0, ui.dp(16));
        avatarRow.addView(avatarPreview, new LinearLayout.LayoutParams(ui.dp(92), ui.dp(92)));

        TextView avatarHint = new TextView(host);
        avatarHint.setText("Tocca l'avatar per cambiare stile casuale");
        avatarHint.setTextSize(11.5f);
        avatarHint.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ahLp.topMargin = ui.dp(6);
        avatarRow.addView(avatarHint, ahLp);
        wrap.addView(avatarRow);

        final EditText firstEt = ui.createStyledEditText("Nome (es. Mario)");
        firstEt.setText(initFirstName);
        firstEt.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        firstEt.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
        wrap.addView(firstEt, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText lastEt = ui.createStyledEditText("Cognome (opzionale — es. Rossi)");
        lastEt.setText(initLastName);
        lastEt.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        lastEt.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
        LinearLayout.LayoutParams lnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lnLp.topMargin = ui.dp(12);
        wrap.addView(lastEt, lnLp);

        TextWatcher liveInitialsWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                avatarPreview.setText(PrefsManager.computeInitials(
                        firstEt.getText().toString(), lastEt.getText().toString()));
            }
        };
        firstEt.addTextChangedListener(liveInitialsWatcher);
        lastEt.addTextChangedListener(liveInitialsWatcher);

        firstNameOut[0] = firstEt;
        lastNameOut[0] = lastEt;
        return wrap;
    }

    /** Estrae un nuovo indice di forma geometrica diverso dal precedente per variare lo step Brand. */
    private int pickNextRandomBrandShape() {
        int next = shapeRng.nextInt(PixelShapesView.SHAPE_COUNT);
        if (next == brandShapeIndex) {
            next = (next + 1 + shapeRng.nextInt(PixelShapesView.SHAPE_COUNT - 1)) % PixelShapesView.SHAPE_COUNT;
        }
        return next;
    }

    /** Crea il contenitore della grande forma organica animata in stile Pixel Expressive. */
    private FrameLayout createExpressiveHero(int sizePx, int shapeColor) {
        FrameLayout wrap = new FrameLayout(host);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        PixelShapesView shape = PixelShapesView.createStepBadge(host, shapeColor);
        wrap.addView(shape, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrap;
    }

    /** Crea il contenitore della forma animata partendo da una specifica sagoma geometrica. */
    private FrameLayout createExpressiveHero(int sizePx, int shapeColor, int startShapeIndex) {
        FrameLayout wrap = new FrameLayout(host);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        PixelShapesView shape = PixelShapesView.createStepBadge(host, shapeColor, startShapeIndex);
        wrap.addView(shape, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrap;
    }

    /** Popola la griglia di pillole brand (senza card) + pulsante outlined per aggiungere un brand custom. */
    private void populatePixelBrandPills(LinearLayout parent, Runnable onChanged) {
        PrefsManager prefs = host.getPrefs();
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        List<String> allBrands;
        String currentBrand;
        if (showcaseMode) {
            allBrands = new ArrayList<>(Arrays.asList(PrefsManager.DEFAULT_BRANDS));
            allBrands.addAll(showcaseCustomBrands);
            currentBrand = showcaseBrand;
        } else {
            allBrands = prefs.getAllBrands();
            currentBrand = prefs.getBrand();
        }

        for (int i = 0; i < allBrands.size(); i += 2) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.topMargin = ui.dp(8);

            for (int j = 0; j < 2; j++) {
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (j == 0) cLp.rightMargin = ui.dp(5);
                else cLp.leftMargin = ui.dp(5);

                if (i + j < allBrands.size()) {
                    final String brand = allBrands.get(i + j);
                    boolean selected = brand.equalsIgnoreCase(currentBrand);
                    boolean isCustom = !prefs.isDefaultBrand(brand);

                    LinearLayout pill = new LinearLayout(host);
                    pill.setOrientation(LinearLayout.HORIZONTAL);
                    pill.setGravity(Gravity.CENTER);
                    pill.setBackground(ThemePalette.roundedRect(
                            selected ? palette.accent : palette.surfaceAlt,
                            0, 0, ui.dp(26)));

                    TextView tv = new TextView(host);
                    tv.setText(selected ? ("✓  " + brand) : brand);
                    tv.setGravity(Gravity.CENTER);
                    tv.setTextSize(14);
                    tv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    tv.setTextColor(selected ? palette.accentText : palette.textPrimary);
                    tv.setPadding(ui.dp(14), ui.dp(13), isCustom ? ui.dp(4) : ui.dp(14), ui.dp(13));
                    tv.setOnClickListener(v -> {
                        if (showcaseMode) {
                            showcaseBrand = brand;
                        } else {
                            prefs.setBrand(brand);
                            host.updateBrandBadge(brand);
                        }
                        onChanged.run();
                    });
                    pill.addView(tv, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    if (isCustom) {
                        TextView del = new TextView(host);
                        del.setText("✕");
                        del.setTextSize(12);
                        del.setTypeface(Typeface.DEFAULT_BOLD);
                        del.setTextColor(selected ? palette.accentText : palette.danger);
                        del.setPadding(ui.dp(8), ui.dp(13), ui.dp(14), ui.dp(13));
                        del.setOnClickListener(v -> {
                            if (showcaseMode) {
                                showcaseCustomBrands.remove(brand);
                                if (brand.equalsIgnoreCase(showcaseBrand)) {
                                    showcaseBrand = PrefsManager.DEFAULT_BRANDS[0];
                                }
                                onChanged.run();
                            } else {
                                ui.confirmRemoveCustomBrand(brand, onChanged);
                            }
                        });
                        pill.addView(del);
                    }

                    row.addView(pill, cLp);
                } else {
                    row.addView(new View(host), cLp);
                }
            }
            parent.addView(row, rLp);
        }

        Button addCustomPill = createPixelFullPill("+ Aggiungi brand", false);
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.topMargin = ui.dp(12);
        addCustomPill.setOnClickListener(v -> {
            if (showcaseMode) {
                showShowcaseAddBrandDialog(onChanged);
            } else {
                ui.showAddBrandDialog(onChanged);
            }
        });
        parent.addView(addCustomPill, addLp);
    }

    /** Dialog in memoria per aggiungere un brand personalizzato durante ShowCase senza toccare le preferenze. */
    private void showShowcaseAddBrandDialog(Runnable onChanged) {
        UiKit ui = host.ui();
        LinearLayout box = ui.createDialogContainer("Nuovo brand (ShowCase)");

        EditText et = ui.createStyledEditText("Es. Apple, Oppo, Honor...");
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = ui.dp(8);
        box.addView(et, etLp);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button saveBtn = ui.createPrimaryButton("Aggiungi");
        saveBtn.setOnClickListener(v -> {
            String raw = et.getText().toString().trim();
            if (raw.isEmpty()) {
                ui.toast("Inserisci un nome brand valido");
                return;
            }
            boolean exists = host.getPrefs().isDefaultBrand(raw);
            for (String b : showcaseCustomBrands) {
                if (b.equalsIgnoreCase(raw)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                showcaseCustomBrands.add(raw);
            }
            showcaseBrand = raw;
            dialog.dismiss();
            onChanged.run();
        });

        ui.addTwoButtons(btnRow, cancelBtn, saveBtn);
        box.addView(btnRow);
    }

    /** Popola la griglia di pillole tema stile Pixel + eventuale selettore 30 colori circolari. */
    private void populatePixelThemePills(LinearLayout parent, Runnable onChanged) {
        PrefsManager prefs = host.getPrefs();
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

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
        String currentTheme = showcaseMode ? showcaseTheme : prefs.getTheme();

        for (int i = 0; i < themes.length; i += 2) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.topMargin = ui.dp(8);

            for (int j = 0; j < 2 && (i + j) < themes.length; j++) {
                final String key = themes[i + j][0];
                final String label = themes[i + j][1];
                boolean selected = key.equals(currentTheme);

                TextView pill = new TextView(host);
                pill.setText(selected ? ("✓ " + label) : label);
                pill.setGravity(Gravity.CENTER);
                pill.setTextSize(13);
                pill.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                pill.setTextColor(selected ? palette.accentText : palette.textPrimary);
                pill.setPadding(ui.dp(10), ui.dp(13), ui.dp(10), ui.dp(13));
                pill.setBackground(ThemePalette.roundedRect(
                        selected ? palette.accent : palette.surfaceAlt, 0, 0, ui.dp(24)));
                pill.setOnClickListener(v -> {
                    if (showcaseMode) {
                        showcaseTheme = key;
                    } else {
                        prefs.setTheme(key);
                    }
                    onChanged.run();
                });

                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (j == 0) cLp.rightMargin = ui.dp(5);
                else cLp.leftMargin = ui.dp(5);
                row.addView(pill, cLp);
            }
            parent.addView(row, rLp);
        }

        // Griglia dei 30 colori circolari se attivo un tema personalizzato
        if (PrefsManager.THEME_DARK_CUSTOM.equals(currentTheme)
                || PrefsManager.THEME_LIGHT_CUSTOM.equals(currentTheme)) {
            TextView colorLabel = new TextView(host);
            colorLabel.setText("Colore personalizzato");
            colorLabel.setTextSize(13);
            colorLabel.setTypeface(Typeface.DEFAULT_BOLD);
            colorLabel.setTextColor(palette.textSecondary);
            LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clLp.topMargin = ui.dp(16);
            clLp.bottomMargin = ui.dp(4);
            parent.addView(colorLabel, clLp);

            String currentCustomColor = showcaseMode ? showcaseCustomColor : prefs.getCustomColor();
            int colsPerRow = 6;
            for (int i = 0; i < ThemePalette.CUSTOM_COLORS.length; i += colsPerRow) {
                LinearLayout swatchRow = new LinearLayout(host);
                swatchRow.setOrientation(LinearLayout.HORIZONTAL);
                swatchRow.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                srLp.topMargin = ui.dp(8);

                for (int j = 0; j < colsPerRow && (i + j) < ThemePalette.CUSTOM_COLORS.length; j++) {
                    final String hex = ThemePalette.CUSTOM_COLORS[i + j];
                    int swatchColor = Color.parseColor(hex);
                    boolean isPicked = hex.equalsIgnoreCase(currentCustomColor);

                    FrameLayout cell = new FrameLayout(host);
                    cell.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 1f));

                    TextView dot = new TextView(host);
                    dot.setGravity(Gravity.CENTER);
                    dot.setTextSize(14);
                    dot.setTypeface(Typeface.DEFAULT_BOLD);
                    dot.setText(isPicked ? "✓" : "");
                    dot.setTextColor(ThemePalette.contrastTextFor(swatchColor));
                    dot.setBackground(ThemePalette.roundedRect(
                            swatchColor,
                            isPicked ? palette.textPrimary : Color.TRANSPARENT,
                            isPicked ? ui.dp(2) : 0,
                            ui.dp(18)));
                    dot.setOnClickListener(v -> {
                        if (showcaseMode) {
                            showcaseCustomColor = hex;
                        } else {
                            prefs.setCustomColor(hex);
                        }
                        onChanged.run();
                    });

                    FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(ui.dp(34), ui.dp(34));
                    dotLp.gravity = Gravity.CENTER;
                    cell.addView(dot, dotLp);
                    swatchRow.addView(cell);
                }
                parent.addView(swatchRow, srLp);
            }
        }
    }

    /**
     * Crea un pulsante pill a tutta larghezza stile Google Pixel Setup:
     * pieno in colore accento ({@code filled = true}) oppure outlined trasparente con bordo ({@code filled = false}).
     */
    private Button createPixelFullPill(String text, boolean filled) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        Button b = new Button(host);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        b.setPadding(ui.dp(22), ui.dp(15), ui.dp(22), ui.dp(15));
        if (filled) {
            b.setTextColor(palette.accentText);
            b.setBackground(ThemePalette.rippleRect(
                    palette.accent, ThemePalette.withAlpha(palette.accentText, 64), 0, 0, ui.dp(28)));
        } else {
            b.setTextColor(palette.textPrimary);
            b.setBackground(ThemePalette.rippleRect(
                    Color.TRANSPARENT, palette.ripple, palette.border, ui.dp(1), ui.dp(28)));
        }
        return b;
    }

    /** Ammorbidisce l'accento in un tono pastello Material You per la grande forma centrale. */
    private int softTonalColor(int accent, boolean isLightTheme) {
        float mix = isLightTheme ? 0.35f : 0.28f;
        int target = isLightTheme ? Color.WHITE : Color.parseColor("#E2E8F0");
        int r = Math.round(Color.red(accent) * (1f - mix) + Color.red(target) * mix);
        int g = Math.round(Color.green(accent) * (1f - mix) + Color.green(target) * mix);
        int b = Math.round(Color.blue(accent) * (1f - mix) + Color.blue(target) * mix);
        return Color.rgb(r, g, b);
    }

    private int dp(int value) {
        return host.ui().dp(value);
    }

    /** Segna l'onboarding come completato nelle preferenze e apre la schermata principale dell'app. */
    private void finishOnboarding() {
        finishOnboarding(true);
    }

    /**
     * Completa il Wizard ed entra nell'app.
     *
     * @param pushProfileToServer {@code false} dopo un recupero dati dal server (per evitare di sovrascriverlo subito).
     */
    private void finishOnboarding(boolean pushProfileToServer) {
        cancelSplashAnim();
        if (showcaseMode) {
            showcaseMode = false;
            AppLogger.i("DEBUG", "ShowCase completato: nessun dato salvato");
            host.rebuildFullUi();
            host.ui().toast("ShowCase completato (nessun dato salvato)");
            return;
        }
        host.getPrefs().setOnboardingCompleted(true);
        if (pushProfileToServer) {
            host.getSyncController().pushAvatarAsync();
            if (host.getPrefs().isDiamdSyncAuthenticated()) {
                host.getSyncController().pushProfileAsync();
            }
        }
        AppLogger.ok("ONBOARDING", "Configurazione iniziale completata");
        host.enterMainApp();
    }

    /**
     * Gestisce l'importazione di un pacchetto backup {@code .zip} (.conf + .xlsx + movements.json opzionale)
     * selezionato durante lo step di recupero dati nel Wizard iniziale.
     */
    public void handleWizardImportBackupZip(Uri uri) {
        if (showcaseMode) {
            finishOnboarding(false);
            return;
        }
        if (wizardRecoveryStatusTv != null) {
            wizardRecoveryStatusTv.setVisibility(View.VISIBLE);
            wizardRecoveryStatusTv.setTextColor(host.getPalette().accent);
            wizardRecoveryStatusTv.setText("Importazione pacchetto backup (.zip) in corso...");
        }
        host.getExecutor().execute(() -> {
            try (InputStream is = host.getContentResolver().openInputStream(uri)) {
                if (is == null) throw new Exception("Impossibile aprire il file .zip selezionato.");
                BackupZipHelper.ImportResult res = BackupZipHelper.importBackupZip(
                        is, host.getPrefs(), host.getDb());
                String summary = "Backup ripristinato: "
                        + (res.hasConf ? (res.confKeysApplied + " impostazioni") : "0 impostazioni")
                        + " • "
                        + (res.hasStock ? (res.stockItemsImported + " articoli") : "0 articoli")
                        + (res.hasMovements ? (" • " + res.movementsImported + " movimenti") : "");
                AppLogger.ok("ONBOARDING", summary);
                host.getMainHandler().post(() -> {
                    // Backup già completo: salta gli step successivi del Wizard ed entra direttamente nell'app
                    host.getPrefs().setPrivacyConsentAccepted(true);
                    host.refreshPalette();
                    host.ui().toast(summary);
                    finishOnboarding(false);
                });
            } catch (Exception e) {
                AppLogger.e("ONBOARDING", "Errore importazione backup .zip nel Wizard", e);
                host.getMainHandler().post(() -> {
                    String err = e.getMessage() != null ? e.getMessage() : "File .zip non valido";
                    if (wizardRecoveryStatusTv != null) {
                        wizardRecoveryStatusTv.setVisibility(View.VISIBLE);
                        wizardRecoveryStatusTv.setTextColor(Color.parseColor("#EF4444"));
                        wizardRecoveryStatusTv.setText("✗ " + err);
                    }
                    host.ui().toast("Errore backup .zip: " + err);
                });
            }
        });
    }
}
