package com.stefanneithor.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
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
    private AnimatorSet runningSplashAnim;

    public OnboardingController(MainActivity host) {
        this.host = host;
    }

    // ==================== FASE 1: ANIMAZIONE 3D + WELCOME STILE PIXEL ====================

    /**
     * Avvia la sequenza animata introduttiva completa in 4 fasi (apparizione, tilt 3D, tuffo nel diamante,
     * comparsa della schermata Benvenuto con forme animate e pulsante "Inizia").
     */
    public void showOnboardingAnimation() {
        showOnboardingAnimation(false);
    }

    /**
     * Riproduce esclusivamente l'animazione 3D di avvio (usata da {@code Wizard_INIT} in Debug Mode):
     * al termine del tuffo nel diamante blu rientra direttamente nell'app senza aprire Benvenuto o Wizard.
     */
    public void showAnimationOnly() {
        showOnboardingAnimation(true);
    }

    private void showOnboardingAnimation(boolean animationOnly) {
        cancelSplashAnim();
        UiKit ui = host.ui();
        float density = host.getResources().getDisplayMetrics().density;

        FrameLayout root = new FrameLayout(host);
        root.setBackgroundColor(Color.BLACK);

        // Contenitore esterno che effettua lo zoom/tuffo mirato sul diamante blu destro
        FrameLayout diveCamera = new FrameLayout(host);
        int logoSize = ui.dp(240);
        FrameLayout.LayoutParams camLp = new FrameLayout.LayoutParams(logoSize, logoSize);
        camLp.gravity = Gravity.CENTER;

        // Stage 3D con cameraDistance ravvicinata per una prospettiva 3D marcata
        FrameLayout stage3D = new FrameLayout(host);
        stage3D.setCameraDistance(5200f * density);
        stage3D.setAlpha(0f);
        stage3D.setScaleX(0.76f);
        stage3D.setScaleY(0.76f);

        // Alone luminoso blu dietro al diamante destro (si accende durante la rotazione 3D)
        View blueGlow = new View(host);
        GradientDrawable glowBg = new GradientDrawable();
        glowBg.setShape(GradientDrawable.OVAL);
        glowBg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glowBg.setGradientRadius(ui.dp(90));
        glowBg.setColors(new int[]{
                Color.parseColor("#CC3B82F6"),
                Color.parseColor("#442563EB"),
                Color.TRANSPARENT
        });
        blueGlow.setBackground(glowBg);
        blueGlow.setAlpha(0f);
        FrameLayout.LayoutParams glowLp = new FrameLayout.LayoutParams(ui.dp(170), ui.dp(170));
        glowLp.gravity = Gravity.CENTER;
        glowLp.leftMargin = ui.dp(28);
        stage3D.addView(blueGlow, glowLp);

        // Livelli posteriori di estrusione per dare spessore fisico 3D durante l'inclinazione
        ImageView depthBack2 = new ImageView(host);
        depthBack2.setImageResource(R.drawable.ic_launcher_foreground);
        depthBack2.setScaleType(ImageView.ScaleType.FIT_CENTER);
        depthBack2.setColorFilter(Color.parseColor("#1E3A8A"), PorterDuff.Mode.SRC_IN);
        depthBack2.setAlpha(0f);
        stage3D.addView(depthBack2, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView depthBack1 = new ImageView(host);
        depthBack1.setImageResource(R.drawable.ic_launcher_foreground);
        depthBack1.setScaleType(ImageView.ScaleType.FIT_CENTER);
        depthBack1.setColorFilter(Color.parseColor("#1D4ED8"), PorterDuff.Mode.SRC_IN);
        depthBack1.setAlpha(0f);
        stage3D.addView(depthBack1, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Livello frontale nitido dei 4 diamanti
        ImageView logoFront = new ImageView(host);
        logoFront.setImageResource(R.drawable.ic_launcher_foreground);
        logoFront.setScaleType(ImageView.ScaleType.FIT_CENTER);
        stage3D.addView(logoFront, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        diveCamera.addView(stage3D, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(diveCamera, camLp);

        // Overlay blu gradiente che riempie lo schermo quando entriamo nel diamante blu
        View blueFill = new View(host);
        blueFill.setBackground(createWelcomeGradient());
        blueFill.setAlpha(0f);
        root.addView(blueFill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Schermata di Benvenuto stile Google Pixel (nascosta fino al termine del tuffo 3D)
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
        host.applySystemBarsCustom(Color.BLACK, Color.BLACK, false);
        welcomeContentRef[0].requestApplyInsets();

        diveCamera.post(() -> {
            // Pivot calibrato sul diamante destro blu dopo l'inclinazione 3D: nessuno scatto nello zoom
            diveCamera.setPivotX(diveCamera.getWidth() * 0.60f);
            diveCamera.setPivotY(diveCamera.getHeight() * 0.54f);
            stage3D.setPivotX(stage3D.getWidth() * 0.50f);
            stage3D.setPivotY(stage3D.getHeight() * 0.50f);

            // 1) Apparizione iniziale del logo a tutto schermo su sfondo nero
            AnimatorSet appearPhase = new AnimatorSet();
            appearPhase.playTogether(
                    ObjectAnimator.ofFloat(stage3D, "alpha", 0f, 1f),
                    ObjectAnimator.ofFloat(stage3D, "scaleX", 0.76f, 1f),
                    ObjectAnimator.ofFloat(stage3D, "scaleY", 0.76f, 1f)
            );
            appearPhase.setDuration(480);
            appearPhase.setInterpolator(new OvershootInterpolator(1.1f));

            // 2) Rotazione 3D prospettica (Y, X, Z) + estrusione strati posteriori + alone blu
            AnimatorSet tilt3DPhase = new AnimatorSet();
            tilt3DPhase.playTogether(
                    ObjectAnimator.ofFloat(stage3D, "rotationY", 0f, -38f),
                    ObjectAnimator.ofFloat(stage3D, "rotationX", 0f, 18f),
                    ObjectAnimator.ofFloat(stage3D, "rotation", 0f, 24f),
                    ObjectAnimator.ofFloat(depthBack1, "alpha", 0f, 0.55f),
                    ObjectAnimator.ofFloat(depthBack1, "translationX", 0f, ui.dp(6)),
                    ObjectAnimator.ofFloat(depthBack1, "translationY", 0f, ui.dp(3)),
                    ObjectAnimator.ofFloat(depthBack2, "alpha", 0f, 0.30f),
                    ObjectAnimator.ofFloat(depthBack2, "translationX", 0f, ui.dp(13)),
                    ObjectAnimator.ofFloat(depthBack2, "translationY", 0f, ui.dp(7)),
                    ObjectAnimator.ofFloat(blueGlow, "alpha", 0f, 0.90f),
                    ObjectAnimator.ofFloat(blueGlow, "scaleX", 0.65f, 1.35f),
                    ObjectAnimator.ofFloat(blueGlow, "scaleY", 0.65f, 1.35f)
            );
            tilt3DPhase.setStartDelay(220);
            tilt3DPhase.setDuration(860);
            tilt3DPhase.setInterpolator(new AccelerateDecelerateInterpolator());

            // 3) Avvicinamento e "tuffo" dentro il diamante blu 3D -> tutto lo schermo diventa blu
            ObjectAnimator diveScaleX = ObjectAnimator.ofFloat(diveCamera, "scaleX", 1f, 28f);
            ObjectAnimator diveScaleY = ObjectAnimator.ofFloat(diveCamera, "scaleY", 1f, 28f);
            diveScaleX.setDuration(920);
            diveScaleY.setDuration(920);
            diveScaleX.setInterpolator(new AccelerateInterpolator(2.1f));
            diveScaleY.setInterpolator(new AccelerateInterpolator(2.1f));

            ObjectAnimator diveRotY = ObjectAnimator.ofFloat(stage3D, "rotationY", -38f, -14f);
            ObjectAnimator diveRotX = ObjectAnimator.ofFloat(stage3D, "rotationX", 18f, 4f);
            ObjectAnimator diveRotZ = ObjectAnimator.ofFloat(stage3D, "rotation", 24f, 44f);
            diveRotY.setDuration(920);
            diveRotX.setDuration(920);
            diveRotZ.setDuration(920);

            ObjectAnimator blueFade = ObjectAnimator.ofFloat(blueFill, "alpha", 0f, 1f);
            blueFade.setStartDelay(300);
            blueFade.setDuration(560);
            blueFade.setInterpolator(new AccelerateDecelerateInterpolator());

            AnimatorSet divePhase = new AnimatorSet();
            divePhase.playTogether(diveScaleX, diveScaleY, diveRotY, diveRotX, diveRotZ, blueFade);

            // 4) Esito finale: in modalità solo animazione (Wizard_INIT) rientra subito nell'app,
            //    altrimenti mostra la schermata di Benvenuto che conduce al wizard di configurazione
            runningSplashAnim = new AnimatorSet();
            if (animationOnly) {
                ObjectAnimator endHold = ObjectAnimator.ofFloat(blueFill, "alpha", 1f, 1f);
                endHold.setDuration(260);
                endHold.addListener(new AnimatorListenerAdapter() {
                    private boolean canceled = false;

                    @Override
                    public void onAnimationCancel(Animator animation) {
                        canceled = true;
                    }

                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (!canceled) {
                            host.rebuildFullUi();
                        }
                    }
                });
                runningSplashAnim.playSequentially(appearPhase, tilt3DPhase, divePhase, endHold);
            } else {
                welcomeContentRef[0].setTranslationY(ui.dp(28));
                ObjectAnimator welcomeAlpha = ObjectAnimator.ofFloat(welcomeLayer, "alpha", 0f, 1f);
                ObjectAnimator contentSlide = ObjectAnimator.ofFloat(welcomeContentRef[0], "translationY", ui.dp(28), 0f);
                welcomeAlpha.setDuration(460);
                contentSlide.setDuration(520);
                contentSlide.setInterpolator(new DecelerateInterpolator());

                AnimatorSet welcomePhase = new AnimatorSet();
                welcomePhase.playTogether(welcomeAlpha, contentSlide);
                welcomePhase.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationStart(Animator animation) {
                        host.applySystemBarsCustom(PIXEL_BLUE_TOP, PIXEL_BLUE_BOTTOM, false);
                        welcomeLayer.setVisibility(View.VISIBLE);
                        shapesHeroRef[0].restartEntrance();
                    }
                });
                runningSplashAnim.playSequentially(appearPhase, tilt3DPhase, divePhase, welcomePhase);
            }
            runningSplashAnim.start();
        });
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

        PrefsManager prefs = host.getPrefs();
        TextView appPill = new TextView(host);
        appPill.setText(prefs.isDebugMode() ? "DIAMOND STOCK IA • DEBUG" : "DIAMOND STOCK IA");
        appPill.setTextSize(11);
        appPill.setTypeface(Typeface.DEFAULT_BOLD);
        appPill.setLetterSpacing(0.14f);
        appPill.setTextColor(Color.WHITE);
        appPill.setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6));
        appPill.setBackground(ThemePalette.roundedRect(
                prefs.isDebugMode() ? Color.parseColor("#66EF4444") : Color.parseColor("#33FFFFFF"),
                prefs.isDebugMode() ? Color.parseColor("#CCF87171") : Color.parseColor("#55FFFFFF"),
                ui.dp(1), ui.dp(20)));
        // Tenendo premuto "DIAMOND STOCK IA" nella schermata di Benvenuto si attiva la Modalità Debug di base,
        // sbloccando nel wizard anche lo step di configurazione del server DiamondSync (in test).
        appPill.setLongClickable(true);
        appPill.setOnLongClickListener(v -> {
            if (!prefs.isDebugMode()) {
                prefs.setDebugMode(true);
                AppLogger.i("DEBUG", "Modalità Debug attivata da pressione prolungata su Benvenuto");
                appPill.setText("DIAMOND STOCK IA • DEBUG");
                appPill.setBackground(ThemePalette.roundedRect(
                        Color.parseColor("#66EF4444"), Color.parseColor("#CCF87171"), ui.dp(1), ui.dp(20)));
                ui.toast("Modalità Debug attivata: sezione server DiamondSync sbloccata nel wizard.");
            } else {
                ui.toast("Modalità Debug già attiva (sezione server DiamondSync visibile nel wizard).");
            }
            return true;
        });
        topArea.addView(appPill);
        welcomeContent.addView(topArea);

        // Hero centrale stile Pixel: logo + grande "Benvenuto"
        LinearLayout centerHero = new LinearLayout(host);
        centerHero.setOrientation(LinearLayout.VERTICAL);
        centerHero.setGravity(Gravity.CENTER);
        centerHero.setPadding(ui.dp(32), ui.dp(16), ui.dp(32), ui.dp(16));

        ImageView heroLogo = new ImageView(host);
        heroLogo.setImageResource(R.drawable.ic_launcher_foreground);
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
        if (runningSplashAnim != null) {
            runningSplashAnim.cancel();
            runningSplashAnim = null;
        }
    }

    // ==================== FASE 2: WIZARD IN STILE PIXEL EXPRESSIVE ====================

    /** Mostra lo step indicato del wizard senza animazione laterale. */
    public void showOnboardingStep(int step) {
        showOnboardingStep(step, 0);
    }

    /**
     * Renderizza uno dei 6 passaggi del wizard in stile Google Pixel Material 3 Expressive:
     * barra superiore con freccia circolare Indietro e icona centrata, grande titolo a sinistra,
     * forma organica animata al centro e pulsanti pill a tutta larghezza in basso.
     *
     * @param step       indice dello step (0 = Profilo Nome/Cognome, 1 = Brand,
     *                   2 = Stile/Tema, 3 = Privacy Gemini, 4 = Gemini API Key,
     *                   5 = DiamondSync / Salvataggio locale).
     * @param animateDir direzione transizione orizzontale (+1 avanti, -1 indietro, 0 nessuna animazione).
     */
    private void showOnboardingStep(int step, int animateDir) {
        cancelSplashAnim();
        host.refreshPalette();
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        final boolean showSyncStep = prefs.isDebugMode();
        final int totalSteps = showSyncStep ? 6 : 5;
        if (step >= totalSteps) {
            finishOnboarding();
            return;
        }

        LinearLayout shell = new LinearLayout(host);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(palette.bg);
        host.applyInsetsWithKeyboard(shell, null, null);

        int[] stepIcons = {
                R.drawable.ic_settings,
                R.drawable.ic_stock,
                R.drawable.ic_settings,
                R.drawable.ic_ai,
                R.drawable.ic_ai,
                R.drawable.ic_stock
        };
        String[] titles = {
                "Il tuo\nprofilo",
                "Scegli il tuo\nbrand",
                "Scegli lo stile\ndell'app",
                "Privacy e\nGemini AI",
                "Collega\nGemini AI",
                "Sincronizza con\nDiamondSync"
        };
        String[] subtitles = {
                "Inserisci nome e cognome per personalizzare il tuo profilo e l'avatar con le tue iniziali.",
                "Usato come contesto nell'analisi AI dei fogli giacenza. Potrai cambiarlo quando vuoi.",
                "Prova i temi scuri, chiari o i 30 colori personalizzati con anteprima dal vivo.",
                "Prima di collegare la tua API Key, leggi come vengono trattati i dati e come funzionano i limiti gratuiti Google.",
                "Inserisci la tua API Key per analizzare foto e tabulati. Salvata solo sul telefono.",
                "Collega un server DiamondSync per sincronizzare stock e snapshot tra dispositivi, oppure salva i dati solo localmente."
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
            // Da Step 0 torna direttamente alla schermata di Benvenuto senza rieseguire l'animazione 3D
            if (step == 0) showWelcomeScreenDirectly();
            else showOnboardingStep(step - 1, -1);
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
        stepCountPill.setText((step + 1) + " / " + totalSteps);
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

        // 2) Area centrale scrollabile
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);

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
        final EditText[] syncUserRef = new EditText[1];
        final EditText[] syncPassRef = new EditText[1];
        final TextView[] syncStatusRef = new TextView[1];
        int heroShapeColor = softTonalColor(palette.accent, palette.isLight);
        int heroShapeFg = Color.WHITE;

        if (step == 0) {
            // STEP 0: Profilo utente (Nome + Cognome con anteprima live dell'avatar circolare)
            LinearLayout profileSec = buildProfileFieldsSection(firstNameRef, lastNameRef);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prLp.topMargin = ui.dp(18);
            pageBody.addView(profileSec, prLp);
        } else if (step == 1) {
            // STEP 1: Brand — grande forma geometrica Pixel pulita che cambia sagoma casualmente
            brandShapeIndex = pickNextRandomBrandShape();
            FrameLayout heroWrap = createExpressiveHero(ui.dp(146), heroShapeColor, brandShapeIndex);
            LinearLayout heroCenter = new LinearLayout(host);
            heroCenter.setGravity(Gravity.CENTER);
            heroCenter.setPadding(0, ui.dp(16), 0, ui.dp(16));
            heroCenter.addView(heroWrap);
            pageBody.addView(heroCenter, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            populatePixelBrandPills(pageBody, () -> showOnboardingStep(1, 0));
        } else if (step == 2) {
            // STEP 2: Stile / Tema + 30 colori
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

            populatePixelThemePills(pageBody, () -> showOnboardingStep(2, 0));
        } else if (step == 3) {
            // STEP 3: Consenso Privacy & utilizzo Google Gemini API Key (prima di inserire la API Key)
            LinearLayout privacyCard = buildPrivacyConsentSection(privacyCbRef);
            LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pcLp.topMargin = ui.dp(18);
            pageBody.addView(privacyCard, pcLp);
        } else if (step == 4) {
            // STEP 4: Gemini API Key (opzionale)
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

            EditText apiInput = ui.createStyledEditText("Incolla qui la tua Gemini API Key...");
            apiInput.setText(prefs.getApiKey());
            apiInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            apiInput.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
            apiInput.setBackground(ThemePalette.roundedRect(
                    palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
            pageBody.addView(apiInput, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            apiKeyRef[0] = apiInput;

            LinearLayout helperRow = new LinearLayout(host);
            helperRow.setOrientation(LinearLayout.HORIZONTAL);
            helperRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hrLp.topMargin = ui.dp(10);

            TextView apiLink = new TextView(host);
            apiLink.setText("Crea gratis su Google AI Studio ↗");
            apiLink.setTextSize(13);
            apiLink.setTypeface(Typeface.DEFAULT_BOLD);
            apiLink.setTextColor(palette.accent);
            apiLink.setPaintFlags(apiLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            apiLink.setOnClickListener(v -> {
                try {
                    host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.AI_STUDIO_KEYS_URL)));
                } catch (Exception e) {
                    ui.toast("Nessun browser trovato per aprire il link.");
                }
            });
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
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                apiInput.setSelection(apiInput.getText().length());
                toggleVis.setText(visible[0] ? "Nascondi" : "Mostra");
            });
            helperRow.addView(toggleVis);
            pageBody.addView(helperRow, hrLp);
        } else {
            // STEP 5: Connessione a server DiamondSync con test live oppure salvataggio solo locale
            FrameLayout heroWrap = createExpressiveHero(ui.dp(92), heroShapeColor);
            ImageView syncIc = new ImageView(host);
            syncIc.setImageResource(R.drawable.ic_stock);
            syncIc.setColorFilter(heroShapeFg);
            FrameLayout.LayoutParams siLp = new FrameLayout.LayoutParams(ui.dp(32), ui.dp(32));
            siLp.gravity = Gravity.CENTER;
            heroWrap.addView(syncIc, siLp);

            LinearLayout heroCenter = new LinearLayout(host);
            heroCenter.setGravity(Gravity.CENTER);
            heroCenter.setPadding(0, ui.dp(12), 0, ui.dp(14));
            heroCenter.addView(heroWrap);
            pageBody.addView(heroCenter);

            String urlHint = prefs.isDebugMode()
                    ? "http://10.0.2.2:8443 o https://..."
                    : "https://sync.esempio.it";
            EditText srvInput = ui.createStyledEditText(urlHint);
            srvInput.setText(prefs.getDiamdSyncServer());
            srvInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            srvInput.setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13));
            srvInput.setBackground(ThemePalette.roundedRect(
                    palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
            pageBody.addView(srvInput, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            syncServerRef[0] = srvInput;

            EditText usrInput = ui.createStyledEditText("Username DiamondSync");
            usrInput.setText(prefs.getDiamdSyncUsername());
            usrInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            usrInput.setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13));
            usrInput.setBackground(ThemePalette.roundedRect(
                    palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ulp.topMargin = ui.dp(10);
            pageBody.addView(usrInput, ulp);
            syncUserRef[0] = usrInput;

            EditText pwdInput = ui.createStyledEditText("Password");
            pwdInput.setText(prefs.getDiamdSyncPassword());
            pwdInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            pwdInput.setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13));
            pwdInput.setBackground(ThemePalette.roundedRect(
                    palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.topMargin = ui.dp(10);
            pageBody.addView(pwdInput, plp);
            syncPassRef[0] = pwdInput;

            LinearLayout syncHelperRow = new LinearLayout(host);
            syncHelperRow.setOrientation(LinearLayout.HORIZONTAL);
            syncHelperRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams shrLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shrLp.topMargin = ui.dp(10);

            TextView regLink = new TextView(host);
            regLink.setText("Registrati sul portale ↗");
            regLink.setTextSize(13);
            regLink.setTypeface(Typeface.DEFAULT_BOLD);
            regLink.setTextColor(palette.accent);
            regLink.setPaintFlags(regLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            regLink.setOnClickListener(v -> {
                String rawUrl = srvInput.getText().toString().trim();
                if (rawUrl.isEmpty()) {
                    ui.toast("Inserisci prima l'indirizzo del server DiamondSync.");
                    return;
                }
                while (rawUrl.endsWith("/")) {
                    rawUrl = rawUrl.substring(0, rawUrl.length() - 1);
                }
                if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) {
                    rawUrl = "https://" + rawUrl;
                }
                try {
                    host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl + "/register")));
                } catch (Exception e) {
                    ui.toast("Impossibile aprire il browser.");
                }
            });
            syncHelperRow.addView(regLink, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final boolean[] pwdVisible = {false};
            TextView togglePwd = new TextView(host);
            togglePwd.setText("Mostra");
            togglePwd.setTextSize(13);
            togglePwd.setTypeface(Typeface.DEFAULT_BOLD);
            togglePwd.setTextColor(palette.textSecondary);
            togglePwd.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
            togglePwd.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(16)));
            togglePwd.setOnClickListener(v -> {
                pwdVisible[0] = !pwdVisible[0];
                pwdInput.setInputType(pwdVisible[0]
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                pwdInput.setSelection(pwdInput.getText().length());
                togglePwd.setText(pwdVisible[0] ? "Nascondi" : "Mostra");
            });
            syncHelperRow.addView(togglePwd);
            pageBody.addView(syncHelperRow, shrLp);

            TextView liveStatusTv = new TextView(host);
            liveStatusTv.setTextSize(12);
            liveStatusTv.setLineSpacing(ui.dp(2), 1f);
            liveStatusTv.setTextColor(palette.textSecondary);
            liveStatusTv.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
            liveStatusTv.setBackground(ThemePalette.roundedRect(
                    palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(14)));
            liveStatusTv.setVisibility(View.GONE);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stLp.topMargin = ui.dp(12);
            pageBody.addView(liveStatusTv, stLp);
            syncStatusRef[0] = liveStatusTv;

            TextView localHintTv = new TextView(host);
            localHintTv.setText("Puoi collegare o cambiare server in qualsiasi momento da Impostazioni → Impostazioni avanzate → DiamdSync.");
            localHintTv.setTextSize(12);
            localHintTv.setTextColor(palette.textSecondary);
            LinearLayout.LayoutParams lhLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lhLp.topMargin = ui.dp(12);
            pageBody.addView(localHintTv, lhLp);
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
            Button nextPill = createPixelFullPill("Avanti", true);
            nextPill.setOnClickListener(v -> {
                String fn = firstNameRef[0] != null ? firstNameRef[0].getText().toString().trim() : "";
                String ln = lastNameRef[0] != null ? lastNameRef[0].getText().toString().trim() : "";
                if (fn.isEmpty() || ln.isEmpty()) {
                    ui.toast("Inserisci sia il nome che il cognome per continuare.");
                    return;
                }
                prefs.setUserFirstName(fn);
                prefs.setUserLastName(ln);
                showOnboardingStep(1, 1);
            });
            bottomStack.addView(nextPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else if (step == 3) {
            Button acceptPill = createPixelFullPill("Accetto e continua", true);
            acceptPill.setOnClickListener(v -> {
                if (privacyCbRef[0] == null || !privacyCbRef[0].isChecked()) {
                    ui.toast("Spunta la casella per confermare di aver letto l'informativa privacy e limiti Google.");
                    return;
                }
                prefs.setPrivacyConsentAccepted(true);
                showOnboardingStep(4, 1);
            });
            bottomStack.addView(acceptPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else if (step < 4) {
            Button nextPill = createPixelFullPill("Avanti", true);
            nextPill.setOnClickListener(v -> showOnboardingStep(step + 1, 1));
            bottomStack.addView(nextPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else if (step == 4) {
            Button nextApiPill = createPixelFullPill(
                    showSyncStep ? "Avanti" : "Completa configurazione", true);
            nextApiPill.setOnClickListener(v -> {
                if (apiKeyRef[0] != null) {
                    String entered = apiKeyRef[0].getText().toString().trim();
                    if (!entered.isEmpty()) {
                        prefs.setApiKey(entered);
                    }
                }
                if (showSyncStep) {
                    showOnboardingStep(5, 1);
                } else {
                    finishOnboarding();
                }
            });
            bottomStack.addView(nextApiPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            Button skipApiPill = createPixelFullPill("Configura più tardi", false);
            LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            skLp.topMargin = ui.dp(10);
            skipApiPill.setOnClickListener(v -> {
                if (showSyncStep) {
                    showOnboardingStep(5, 1);
                } else {
                    finishOnboarding();
                }
            });
            bottomStack.addView(skipApiPill, skLp);
        } else {
            Button connectPill = createPixelFullPill("Testa, connetti e completa", true);
            Button localOnlyPill = createPixelFullPill("Salva solo localmente", false);

            connectPill.setOnClickListener(v -> {
                String srv = syncServerRef[0] != null ? syncServerRef[0].getText().toString().trim() : "";
                String usr = syncUserRef[0] != null ? syncUserRef[0].getText().toString().trim() : "";
                String pwd = syncPassRef[0] != null ? syncPassRef[0].getText().toString() : "";
                TextView statusView = syncStatusRef[0];

                connectPill.setEnabled(false);
                connectPill.setAlpha(0.6f);
                localOnlyPill.setEnabled(false);
                localOnlyPill.setAlpha(0.6f);
                if (statusView != null) {
                    statusView.setVisibility(View.VISIBLE);
                    statusView.setTextColor(palette.accent);
                    statusView.setText("Test connessione al server in corso...");
                }

                host.getSyncController().testAndConnect(srv, usr, pwd, new DiamondSyncController.ConnectCallback() {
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
                        ui.toast("Server DiamondSync collegato!");
                        finishOnboarding();
                    }

                    @Override
                    public void onError(String error) {
                        connectPill.setEnabled(true);
                        connectPill.setAlpha(1f);
                        localOnlyPill.setEnabled(true);
                        localOnlyPill.setAlpha(1f);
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

            LinearLayout.LayoutParams loLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            loLp.topMargin = ui.dp(10);
            localOnlyPill.setOnClickListener(v -> {
                prefs.clearDiamdSyncSession();
                finishOnboarding();
            });
            bottomStack.addView(localOnlyPill, loLp);
        }

        shell.addView(bottomStack, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        host.setContentView(shell);
        host.applySystemBarsCustom(palette.bg, palette.bg, palette.isLight);
        shell.requestApplyInsets();

        // Transizione fluida tra uno step e l'altro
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

        boolean needProfile = prefs.getUserFirstName().isEmpty() || prefs.getUserLastName().isEmpty();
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
            LinearLayout profileSec = buildProfileFieldsSection(firstNameRef, lastNameRef);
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
                if (fn.isEmpty() || ln.isEmpty()) {
                    ui.toast("Inserisci sia il nome che il cognome per continuare.");
                    return;
                }
                prefs.setUserFirstName(fn);
                prefs.setUserLastName(ln);
            }
            if (needPrivacy) {
                if (privacyCbRef[0] == null || !privacyCbRef[0].isChecked()) {
                    ui.toast("Accetta l'informativa privacy e utilizzo Gemini AI per proseguire.");
                    return;
                }
                prefs.setPrivacyConsentAccepted(true);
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

    /** Costruisce il blocco informativo su privacy, dati inviati a Gemini e limiti/tariffe Google + checkbox consenso. */
    private LinearLayout buildPrivacyConsentSection(CheckBox[] cbOut) {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        box.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));

        TextView head1 = new TextView(host);
        head1.setText("Trattamento dei dati con Google Gemini");
        head1.setTextSize(14);
        head1.setTypeface(Typeface.DEFAULT_BOLD);
        head1.setTextColor(palette.textPrimary);
        box.addView(head1);

        TextView p1 = new TextView(host);
        p1.setText("• Le foto o i documenti che scegli nella sezione AI vengono inviati direttamente alle API di Google Gemini usando la tua API Key personale per estrarre modelli e giacenze.\n"
                + "• L'app non utilizza server intermedi di terze parti: inventario, snapshot, API Key e impostazioni restano salvati localmente sul tuo dispositivo.");
        p1.setTextSize(13);
        p1.setLineSpacing(ui.dp(2), 1f);
        p1.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams p1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p1Lp.topMargin = ui.dp(6);
        box.addView(p1, p1Lp);

        TextView head2 = new TextView(host);
        head2.setText("Limiti gratuiti e tariffe Google");
        head2.setTextSize(14);
        head2.setTypeface(Typeface.DEFAULT_BOLD);
        head2.setTextColor(palette.textPrimary);
        LinearLayout.LayoutParams h2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        h2Lp.topMargin = ui.dp(14);
        box.addView(head2, h2Lp);

        TextView p2 = new TextView(host);
        p2.setText("• L'uso delle API Google Gemini è gratuito fino ai limiti di quota stabiliti da Google su Google AI Studio.\n"
                + "• Oltre tali limiti (o se attivi la fatturazione sul tuo account Google) si applica esclusivamente il tariffario imposto da Google e non da questa applicazione.");
        p2.setTextSize(13);
        p2.setLineSpacing(ui.dp(2), 1f);
        p2.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams p2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p2Lp.topMargin = ui.dp(6);
        box.addView(p2, p2Lp);

        CheckBox consentCb = new CheckBox(host);
        consentCb.setText("Ho letto e compreso l'informativa sulla privacy, l'invio dei dati a Google Gemini tramite la mia API Key e i limiti/tariffe imposti da Google.");
        consentCb.setTextSize(13);
        consentCb.setTypeface(Typeface.DEFAULT_BOLD);
        consentCb.setTextColor(palette.textPrimary);
        consentCb.setChecked(prefs.isPrivacyConsentAccepted());
        consentCb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = ui.dp(14);
        box.addView(consentCb, cbLp);

        cbOut[0] = consentCb;
        return box;
    }

    /** Costruisce l'anteprima live dell'avatar circolare (iniziali primo nome + cognome) e i campi Nome/Cognome. */
    private LinearLayout buildProfileFieldsSection(EditText[] firstNameOut, EditText[] lastNameOut) {
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout wrap = new LinearLayout(host);
        wrap.setOrientation(LinearLayout.VERTICAL);

        int avatarBg = ThemePalette.safeParseColor(prefs.getUserAvatarColor(), "#2563EB");

        final TextView avatarPreview = new TextView(host);
        avatarPreview.setText(prefs.getUserInitials());
        avatarPreview.setTextSize(30);
        avatarPreview.setTypeface(Typeface.DEFAULT_BOLD);
        avatarPreview.setTextColor(Color.WHITE);
        avatarPreview.setGravity(Gravity.CENTER);
        avatarPreview.setBackground(ThemePalette.roundedRect(avatarBg, 0, 0, ui.dp(44)));

        LinearLayout avatarRow = new LinearLayout(host);
        avatarRow.setGravity(Gravity.CENTER);
        avatarRow.setPadding(0, ui.dp(4), 0, ui.dp(18));
        avatarRow.addView(avatarPreview, new LinearLayout.LayoutParams(ui.dp(88), ui.dp(88)));
        wrap.addView(avatarRow);

        final EditText firstEt = ui.createStyledEditText("Nome (es. Mario)");
        firstEt.setText(prefs.getUserFirstName());
        firstEt.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        firstEt.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(18)));
        wrap.addView(firstEt, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText lastEt = ui.createStyledEditText("Cognome (es. Rossi)");
        lastEt.setText(prefs.getUserLastName());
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

        List<String> allBrands = prefs.getAllBrands();
        String currentBrand = prefs.getBrand();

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
                        prefs.setBrand(brand);
                        host.updateBrandBadge(brand);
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
                        del.setOnClickListener(v -> ui.confirmRemoveCustomBrand(brand, onChanged));
                        pill.addView(del);
                    }

                    row.addView(pill, cLp);
                } else {
                    row.addView(new View(host), cLp);
                }
            }
            parent.addView(row, rLp);
        }

        Button addCustomPill = createPixelFullPill("+ Aggiungi brand personalizzato", false);
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.topMargin = ui.dp(12);
        addCustomPill.setOnClickListener(v -> ui.showAddBrandDialog(onChanged));
        parent.addView(addCustomPill, addLp);
    }

    /** Popola la griglia di pillole tema stile Pixel + eventuale selettore 30 colori circolari. */
    private void populatePixelThemePills(LinearLayout parent, Runnable onChanged) {
        PrefsManager prefs = host.getPrefs();
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        String[][] themes = {
                {PrefsManager.THEME_DARK, "Dark Mode"},
                {PrefsManager.THEME_LIGHT, "Light Mode"},
                {PrefsManager.THEME_AUTO, "Auto (Sistema)"},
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
                    prefs.setTheme(key);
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

            String currentCustomColor = prefs.getCustomColor();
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
                        prefs.setCustomColor(hex);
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
        b.setPadding(ui.dp(22), ui.dp(15), ui.dp(22), ui.dp(15));
        if (filled) {
            b.setTextColor(palette.accentText);
            b.setBackground(ThemePalette.roundedRect(palette.accent, 0, 0, ui.dp(28)));
        } else {
            b.setTextColor(palette.textPrimary);
            b.setBackground(ThemePalette.roundedRect(
                    Color.TRANSPARENT, palette.border, ui.dp(1), ui.dp(28)));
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
        cancelSplashAnim();
        host.getPrefs().setOnboardingCompleted(true);
        AppLogger.ok("ONBOARDING", "Configurazione iniziale completata");
        host.enterMainApp();
    }
}
