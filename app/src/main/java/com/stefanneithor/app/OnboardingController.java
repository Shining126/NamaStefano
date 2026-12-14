package com.stefanneithor.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Controller del flusso di primo accesso (Onboarding) in stile Google Pixel Setup.
 * <p>
 * Si articola in due fasi:
 * <ol>
 *   <li><b>Animazione introduttiva 3D + Benvenuto</b>: apparizione del logo, inclinazione 3D
 *       con estrusione finta su 2 livelli, zoom "tuffo" dentro il diamante blu e schermata
 *       di benvenuto con forme organiche animate ({@link PixelShapesView});</li>
 *   <li><b>Wizard a 3 step</b>: selezione Brand (step 0), Tema/Colore con anteprima live (step 1)
 *       e inserimento opzionale della Gemini API Key (step 2).</li>
 * </ol>
 */
public class OnboardingController {

    // Gradiente blu zaffiro della schermata di benvenuto
    private static final int PIXEL_BLUE_TOP = Color.parseColor("#1E40AF");
    private static final int PIXEL_BLUE_MID = Color.parseColor("#2563EB");
    private static final int PIXEL_BLUE_BOTTOM = Color.parseColor("#1D4ED8");

    private final MainActivity host;
    private AnimatorSet runningSplashAnim;

    public OnboardingController(MainActivity host) {
        this.host = host;
    }

    // ==================== FASE 1: ANIMAZIONE 3D + WELCOME STILE PIXEL ====================

    /**
     * Avvia la sequenza animata introduttiva in 4 fasi (apparizione, tilt 3D, tuffo nel diamante,
     * comparsa della schermata Benvenuto con forme animate e pulsante "Avanti").
     */
    public void showOnboardingAnimation() {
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
        GradientDrawable blueGrad = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{PIXEL_BLUE_TOP, PIXEL_BLUE_MID, PIXEL_BLUE_BOTTOM}
        );
        blueFill.setBackground(blueGrad);
        blueFill.setAlpha(0f);
        root.addView(blueFill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Schermata di Benvenuto stile Google Pixel (forme animate + Benvenuto + Avanti)
        FrameLayout welcomeLayer = new FrameLayout(host);
        welcomeLayer.setVisibility(View.INVISIBLE);
        welcomeLayer.setAlpha(0f);

        PixelShapesView shapesHero = PixelShapesView.createWelcomeHero(host);
        welcomeLayer.addView(shapesHero, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout welcomeContent = new LinearLayout(host);
        welcomeContent.setOrientation(LinearLayout.VERTICAL);
        applyEdgePaddingForWelcome(welcomeContent);

        // Spazio superiore + badge compatto dell'app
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
        welcomeSub.setText("Configuriamo brand, tema e intelligenza\nartificiale in pochi istanti");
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

        // Barra inferiore stile Pixel Setup: pulsante pill "Avanti" in basso
        LinearLayout bottomBar = new LinearLayout(host);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setPadding(ui.dp(24), ui.dp(12), ui.dp(24), ui.dp(26));

        Button nextBtn = new Button(host);
        nextBtn.setText("Avanti");
        nextBtn.setAllCaps(false);
        nextBtn.setTextSize(16);
        nextBtn.setTypeface(Typeface.DEFAULT_BOLD);
        nextBtn.setTextColor(PIXEL_BLUE_TOP);
        nextBtn.setElevation(ui.dp(4));
        nextBtn.setPadding(ui.dp(48), ui.dp(15), ui.dp(48), ui.dp(15));
        nextBtn.setBackground(ThemePalette.roundedRect(Color.WHITE, 0, 0, ui.dp(30)));
        nextBtn.setOnClickListener(v -> showOnboardingStep(0, 1));
        bottomBar.addView(nextBtn);

        welcomeContent.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        welcomeLayer.addView(welcomeContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(welcomeLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { cancelSplashAnim(); }
        });

        host.setContentView(root);
        host.applySystemBarsCustom(Color.BLACK, Color.BLACK, false);
        welcomeContent.requestApplyInsets();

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

            // 4) Ingresso schermata Benvenuto stile Pixel con forme animate
            welcomeContent.setTranslationY(ui.dp(28));
            ObjectAnimator welcomeAlpha = ObjectAnimator.ofFloat(welcomeLayer, "alpha", 0f, 1f);
            ObjectAnimator contentSlide = ObjectAnimator.ofFloat(welcomeContent, "translationY", ui.dp(28), 0f);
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
                    shapesHero.restartEntrance();
                }
            });

            runningSplashAnim = new AnimatorSet();
            runningSplashAnim.playSequentially(appearPhase, tilt3DPhase, divePhase, welcomePhase);
            runningSplashAnim.start();
        });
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

    // ==================== FASE 2: WIZARD IN STILE PIXEL SETUP ====================

    /** Mostra lo step indicato del wizard senza animazione laterale. */
    public void showOnboardingStep(int step) {
        showOnboardingStep(step, 0);
    }

    /**
     * Renderizza uno dei 3 passaggi del wizard (0 = Brand, 1 = Tema, 2 = Gemini API Key).
     *
     * @param step       indice dello step (0..2).
     * @param animateDir direzione transizione orizzontale (+1 avanti, -1 indietro, 0 nessuna animazione).
     */
    private void showOnboardingStep(int step, int animateDir) {
        cancelSplashAnim();
        host.refreshPalette();
        ThemePalette palette = host.getPalette();
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        LinearLayout shell = new LinearLayout(host);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(palette.bg);
        host.applyInsetsWithKeyboard(shell, null, null);

        // Barra progresso a 3 pillole stile Pixel
        LinearLayout progressRow = new LinearLayout(host);
        progressRow.setOrientation(LinearLayout.HORIZONTAL);
        progressRow.setPadding(ui.dp(22), ui.dp(16), ui.dp(22), ui.dp(8));

        for (int i = 0; i < 3; i++) {
            View pill = new View(host);
            boolean active = (i == step);
            boolean completed = (i < step);
            int pillColor = (active || completed) ? palette.accent : palette.border;
            pill.setBackground(ThemePalette.roundedRect(pillColor, 0, 0, ui.dp(4)));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    0, ui.dp(5), active ? 1.8f : 1f);
            if (i < 2) pLp.rightMargin = ui.dp(6);
            progressRow.addView(pill, pLp);
        }
        shell.addView(progressRow);

        // Contenitore principale scrollabile (animato in entrata tra gli step)
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);

        LinearLayout pageBody = new LinearLayout(host);
        pageBody.setOrientation(LinearLayout.VERTICAL);
        pageBody.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(24));

        // Intestazione espressiva stile Pixel: forma Material You animata + titolo grande
        int[] stepIcons = {
                R.drawable.ic_stock,
                R.drawable.ic_settings,
                R.drawable.ic_ai
        };
        String[] titles = {
                "Scegli il tuo brand",
                "Scegli lo stile",
                "Collega Gemini AI"
        };
        String[] subtitles = {
                "Seleziona uno dei 4 brand principali oppure aggiungine uno tuo. Potrai cambiarlo quando vuoi.",
                "Prova i temi chiari, scuri o i 30 colori personalizzati con anteprima dal vivo.",
                "Inserisci la tua API Key per scansionare PDF e foto. Se preferisci puoi saltare e farlo più tardi."
        };

        FrameLayout badgeContainer = new FrameLayout(host);
        int softAccentBg = Color.argb(
                palette.isLight ? 42 : 56,
                Color.red(palette.accent),
                Color.green(palette.accent),
                Color.blue(palette.accent));
        PixelShapesView animatedBadge = PixelShapesView.createStepBadge(host, softAccentBg);
        badgeContainer.addView(animatedBadge, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView stepIconIv = new ImageView(host);
        stepIconIv.setImageResource(stepIcons[step]);
        stepIconIv.setColorFilter(palette.accent);
        FrameLayout.LayoutParams icLp = new FrameLayout.LayoutParams(ui.dp(26), ui.dp(26));
        icLp.gravity = Gravity.CENTER;
        badgeContainer.addView(stepIconIv, icLp);

        pageBody.addView(badgeContainer, new LinearLayout.LayoutParams(ui.dp(60), ui.dp(60)));

        TextView titleTv = new TextView(host);
        titleTv.setText(titles[step]);
        titleTv.setTextSize(28);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(palette.textPrimary);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = ui.dp(14);
        pageBody.addView(titleTv, tLp);

        TextView subTv = new TextView(host);
        subTv.setText(subtitles[step]);
        subTv.setTextSize(14);
        subTv.setLineSpacing(ui.dp(2), 1f);
        subTv.setTextColor(palette.textSecondary);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = ui.dp(6);
        sLp.bottomMargin = ui.dp(18);
        pageBody.addView(subTv, sLp);

        final EditText[] apiKeyRef = new EditText[1];

        if (step == 0) {
            LinearLayout card = ui.createCard();
            ui.populateBrandSelectorCard(card, () -> showOnboardingStep(0, 0));
            pageBody.addView(card);
        } else if (step == 1) {
            LinearLayout card = ui.createCard();
            ui.populateThemeSelectorCard(card, () -> showOnboardingStep(1, 0));
            pageBody.addView(card);
        } else {
            LinearLayout card = ui.createCard();
            card.addView(ui.sectionTitle("Gemini API Key (opzionale)"));
            card.addView(ui.sectionSubtitle("Salvata esclusivamente in locale sul tuo telefono"));

            TextView apiLink = new TextView(host);
            apiLink.setText("Crea gratis la tua API Key su Google AI Studio ↗");
            apiLink.setTextSize(13);
            apiLink.setTypeface(Typeface.DEFAULT_BOLD);
            apiLink.setTextColor(palette.accent);
            apiLink.setPaintFlags(apiLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            apiLink.setPadding(0, ui.dp(10), 0, ui.dp(6));
            apiLink.setOnClickListener(v -> {
                try {
                    host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.AI_STUDIO_KEYS_URL)));
                } catch (Exception e) {
                    ui.toast("Nessun browser trovato per aprire il link.");
                }
            });
            card.addView(apiLink);

            EditText apiInput = ui.createStyledEditText("Incolla la tua API Key Gemini...");
            apiInput.setText(prefs.getApiKey());
            apiInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            LinearLayout.LayoutParams inpLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            inpLp.topMargin = ui.dp(8);
            card.addView(apiInput, inpLp);
            apiKeyRef[0] = apiInput;

            final boolean[] visible = {false};
            Button toggleVisBtn = ui.createSecondaryButton("Mostra chiave");
            LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tvLp.topMargin = ui.dp(10);
            toggleVisBtn.setOnClickListener(v -> {
                visible[0] = !visible[0];
                apiInput.setInputType(visible[0]
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                apiInput.setSelection(apiInput.getText().length());
                toggleVisBtn.setText(visible[0] ? "Nascondi chiave" : "Mostra chiave");
            });
            card.addView(toggleVisBtn, tvLp);
            pageBody.addView(card);
        }

        scroll.addView(pageBody);
        shell.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Barra inferiore stile Google Pixel Setup (Indietro a sinistra, Pill primario a destra)
        LinearLayout footer = new LinearLayout(host);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setBackgroundColor(palette.bg);
        footer.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(18));

        TextView backLink = new TextView(host);
        backLink.setText("Indietro");
        backLink.setTextSize(14);
        backLink.setTypeface(Typeface.DEFAULT_BOLD);
        backLink.setTextColor(palette.textSecondary);
        backLink.setPadding(ui.dp(12), ui.dp(12), ui.dp(16), ui.dp(12));
        backLink.setOnClickListener(v -> {
            if (step == 0) showOnboardingAnimation();
            else showOnboardingStep(step - 1, -1);
        });
        footer.addView(backLink);

        View spacer = new View(host);
        footer.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        if (step < 2) {
            Button nextPill = createPixelPillPrimary("Avanti");
            nextPill.setOnClickListener(v -> showOnboardingStep(step + 1, 1));
            footer.addView(nextPill);
        } else {
            TextView skipLink = new TextView(host);
            skipLink.setText("Salta");
            skipLink.setTextSize(14);
            skipLink.setTypeface(Typeface.DEFAULT_BOLD);
            skipLink.setTextColor(palette.accent);
            skipLink.setPadding(ui.dp(12), ui.dp(12), ui.dp(16), ui.dp(12));
            skipLink.setOnClickListener(v -> finishOnboarding());
            footer.addView(skipLink);

            Button finishPill = createPixelPillPrimary("Completa");
            finishPill.setOnClickListener(v -> {
                if (apiKeyRef[0] != null) {
                    String entered = apiKeyRef[0].getText().toString().trim();
                    if (!entered.isEmpty()) {
                        prefs.setApiKey(entered);
                    }
                }
                finishOnboarding();
            });
            footer.addView(finishPill);
        }

        shell.addView(footer, new LinearLayout.LayoutParams(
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
                    .setDuration(280)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    /** Crea il pulsante a pillola arrotondata usato nella barra inferiore del wizard. */
    private Button createPixelPillPrimary(String text) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        Button b = new Button(host);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(palette.accentText);
        b.setPadding(ui.dp(26), ui.dp(12), ui.dp(26), ui.dp(12));
        b.setBackground(ThemePalette.roundedRect(palette.accent, 0, 0, ui.dp(24)));
        return b;
    }

    /** Segna l'onboarding come completato nelle preferenze e apre la schermata principale dell'app. */
    private void finishOnboarding() {
        cancelSplashAnim();
        host.getPrefs().setOnboardingCompleted(true);
        AppLogger.ok("ONBOARDING", "Configurazione iniziale completata");
        host.enterMainApp();
    }
}