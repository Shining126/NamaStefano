package com.namastefano.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Wrapper tipizzato su {@link SharedPreferences} per salvare e leggere tutte le configurazioni
 * persistenti dell'app: tema e colore accento, brand attivo e brand personalizzati, Gemini API Key,
 * URL aggiornamenti OTA, stato dell'onboarding e flag di debug/logging.
 * <p>
 * Supporta inoltre l'esportazione e l'importazione dell'intera configurazione in file di testo {@code .conf}.
 */
public class PrefsManager {
    private static final String PREFS_NAME = "namastefano_prefs";

    // Chiavi delle SharedPreferences
    private static final String KEY_THEME = "app_theme";
    private static final String KEY_CUSTOM_COLOR = "custom_accent_color";
    private static final String KEY_BRAND = "active_brand";
    private static final String KEY_CUSTOM_BRANDS = "custom_brands_json";
    private static final String KEY_API_KEY = "gemini_api_key";
    private static final String KEY_AI_PROVIDER = "ai_provider";
    private static final String KEY_UPDATE_URL = "update_server_url";
    private static final String KEY_AUTO_UPDATE = "auto_check_update";
    private static final String KEY_ONBOARDING_DONE = "onboarding_done";
    private static final String KEY_DEBUG_MODE = "debug_mode";
    private static final String KEY_LOGGING_ENABLED = "logging_enabled";
    private static final String KEY_CHEAT_PDF = "cheat_pdf_enabled";
    private static final String KEY_USER_FIRST_NAME = "user_first_name";
    private static final String KEY_USER_LAST_NAME = "user_last_name";
    private static final String KEY_USER_EMAIL = "user_email";
    private static final String KEY_USER_AVATAR_COLOR = "user_avatar_color";
    private static final String KEY_USER_AVATAR_SEED = "user_avatar_seed";
    private static final String KEY_USER_AVATAR_HASH = "user_avatar_hash";
    private static final String KEY_USER_AVATAR_UPDATED_AT = "user_avatar_updated_at";
    private static final String KEY_PRIVACY_CONSENT = "privacy_consent_accepted";
    private static final String KEY_PRIVACY_CONSENT_AT = "privacy_consent_timestamp";
    private static final String KEY_CLAUDE_PRIVACY_CONSENT = "claude_privacy_consent_accepted";
    private static final String KEY_CLAUDE_PRIVACY_CONSENT_AT = "claude_privacy_consent_timestamp";
    private static final String KEY_SCREEN_SECURITY = "screen_security_enabled";
    private static final String KEY_DONT_ASK_NOTIFICATIONS = "dont_ask_notifications";
    private static final String KEY_DIAMDSYNC_SERVER = "diamdsync_server_url";
    private static final String KEY_DIAMDSYNC_EMAIL = "diamdsync_email";
    private static final String KEY_DIAMDSYNC_USER_LEGACY = "diamdsync_username";
    private static final String KEY_DIAMDSYNC_PASS = "diamdsync_password";
    private static final String KEY_DIAMDSYNC_TOKEN = "diamdsync_token";
    private static final String KEY_DIAMDSYNC_TOKEN_EXPIRES = "diamdsync_token_expires_at";
    private static final String KEY_DIAMDSYNC_LAST_REV = "diamdsync_last_revision";
    private static final String KEY_SYNC_GEMINI_API_KEY = "sync_gemini_api_key";

    // Provider AI supportati (mutualmente esclusivi: o Google Gemini oppure Anthropic Claude)
    public static final String AI_PROVIDER_GEMINI = "gemini";
    public static final String AI_PROVIDER_CLAUDE = "claude";

    // Identificativi dei temi supportati (risolti in colori concreti da ThemePalette)
    public static final String THEME_DARK = "dark";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_AUTO = "auto";
    public static final String THEME_PURPLE = "purple";
    public static final String THEME_ORANGE = "orange";
    public static final String THEME_CELESTIAL = "celestial";
    public static final String THEME_DARK_CUSTOM = "dark_custom";
    public static final String THEME_LIGHT_CUSTOM = "light_custom";

    /** URL predefinito del manifest JSON remoto usato per il controllo aggiornamenti OTA. */
    public static final String DEFAULT_UPDATE_URL =
            "https://raw.githubusercontent.com/Shining126/NamaStefano/refs/heads/main/version.json";

    /** Prefisso della vecchia repository OTA dismessa, migrato automaticamente al nuovo URL. */
    private static final String LEGACY_UPDATE_REPO = "shining126/stefanneithor-updates";

    /** Brand predefiniti sempre presenti e non eliminabili dall'utente. */
    public static final String[] DEFAULT_BRANDS = {"Google", "Samsung", "Motorola", "Xiaomi"};

    private static final List<String> VALID_THEMES = Arrays.asList(
            THEME_DARK, THEME_LIGHT, THEME_AUTO, THEME_PURPLE,
            THEME_ORANGE, THEME_CELESTIAL, THEME_DARK_CUSTOM, THEME_LIGHT_CUSTOM
    );

    private final SharedPreferences prefs;
    private final SecretStore secretStore;

    public PrefsManager(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.secretStore = new SecretStore(context);
        this.secretStore.migrateFromPlaintextPrefs(this.prefs);
    }

    /** Restituisce {@code true} solo nelle build di sviluppo (esclude le funzioni debug dalla Release). */
    public static boolean isDeveloperBuild() {
        return BuildConfig.DEBUG;
    }

    /** Restituisce {@code true} se l'ultimo salvataggio di un segreto è rimasto solo in memoria per errore Keystore. */
    public boolean isLastSecretWriteMemoryOnly() {
        return secretStore.isLastWriteMemoryOnly();
    }

    /** Cancella atomicamente tutte le preferenze e tutti i segreti cifrati nell'Android Keystore. */
    public void clearAllPreferencesAndSecrets() {
        secretStore.clearAll();
        prefs.edit().clear().commit();
    }

    public boolean isOnboardingCompleted() {
        return prefs.getBoolean(KEY_ONBOARDING_DONE, false);
    }

    public void setOnboardingCompleted(boolean completed) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, completed).apply();
    }

    public boolean isDebugMode() {
        return prefs.getBoolean(KEY_DEBUG_MODE, false);
    }

    public void setDebugMode(boolean enabled) {
        prefs.edit().putBoolean(KEY_DEBUG_MODE, enabled).apply();
    }

    public boolean isLoggingEnabled() {
        return prefs.getBoolean(KEY_LOGGING_ENABLED, true);
    }

    public void setLoggingEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_LOGGING_ENABLED, enabled).apply();
    }

    /** Restituisce {@code true} se la protezione schermata/app recenti ({@code FLAG_SECURE}) è attiva. */
    public boolean isScreenSecurityEnabled() {
        return prefs.getBoolean(KEY_SCREEN_SECURITY, false);
    }

    /** Attiva o disattiva la protezione contro screenshot e anteprima app recenti ({@code FLAG_SECURE}). */
    public void setScreenSecurityEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_SCREEN_SECURITY, enabled).apply();
    }

    /** Restituisce {@code true} se il cheat per sbloccare il caricamento PDF nella sezione AI è attivo. */
    public boolean isCheatPdfEnabled() {
        return prefs.getBoolean(KEY_CHEAT_PDF, false);
    }

    /** Attiva o disattiva il cheat che mostra il pulsante PDF nella sezione AI. */
    public void setCheatPdfEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_CHEAT_PDF, enabled).apply();
    }

    /**
     * Indica se il caricamento di documenti PDF nella sezione AI deve essere visibile:
     * attivo solo se la Modalità Debug è accesa oppure il relativo cheat è abilitato.
     */
    public boolean isPdfUploadEnabled() {
        return isDebugMode() || isCheatPdfEnabled();
    }

    /**
     * Sincronizzazione remota temporaneamente disattivata a livello grafico (anche in Debug Mode)
     * in attesa del nuovo sistema di sincronizzazione; il codice sottostante resta preservato.
     */
    public boolean isSyncFeatureEnabled() {
        return false;
    }

    // ==================== PROFILO UTENTE, AVATAR & PRIVACY ====================

    public String getUserFirstName() {
        return prefs.getString(KEY_USER_FIRST_NAME, "").trim();
    }

    public void setUserFirstName(String firstName) {
        prefs.edit().putString(KEY_USER_FIRST_NAME, firstName != null ? firstName.trim() : "").apply();
    }

    public String getUserLastName() {
        return prefs.getString(KEY_USER_LAST_NAME, "").trim();
    }

    /**
     * Restituisce il cognome inserito dall'utente oppure, se lasciato vuoto (opzionale) ma
     * esiste almeno il nome, il brand attivo convertito in MAIUSCOLO.
     */
    public String getEffectiveUserLastName() {
        String saved = getUserLastName();
        if (!saved.isEmpty()) return saved;
        if (getUserFirstName().isEmpty()) return "";
        String brand = getBrand();
        return brand.isEmpty() ? "" : brand.toUpperCase(Locale.ROOT);
    }

    public void setUserLastName(String lastName) {
        prefs.edit().putString(KEY_USER_LAST_NAME, lastName != null ? lastName.trim() : "").apply();
    }

    public String getUserEmail() {
        return prefs.getString(KEY_USER_EMAIL, "").trim();
    }

    public void setUserEmail(String email) {
        prefs.edit().putString(KEY_USER_EMAIL, email != null ? email.trim() : "").apply();
    }

    /** Restituisce il nome completo dell'utente (usando il brand in MAIUSCOLO come cognome se opzionale/vuoto). */
    public String getUserFullName() {
        String f = getUserFirstName();
        String rawL = getUserLastName();
        if (f.isEmpty() && rawL.isEmpty()) return "Profilo non configurato";
        String effL = getEffectiveUserLastName();
        if (f.isEmpty()) return effL;
        if (effL.isEmpty()) return f;
        return f + " " + effL;
    }

    /**
     * Calcola le iniziali per l'avatar circolare usando SOLO la prima parola del nome
     * (ignorando eventuali secondi nomi) e la prima parola del cognome effettivo (o brand in maiuscolo).
     */
    public String getUserInitials() {
        String first = getUserFirstName();
        String last = getUserLastName();
        if (first.isEmpty() && last.isEmpty()) return "?";
        return computeInitials(first, getEffectiveUserLastName());
    }

    /** Utility statica per calcolare le iniziali in anteprima live (primo nome + cognome). */
    public static String computeInitials(String firstName, String lastName) {
        String firstChar = extractFirstWordInitial(firstName);
        String lastChar = extractFirstWordInitial(lastName);
        String combined = (firstChar + lastChar).toUpperCase(Locale.ROOT);
        return combined.isEmpty() ? "?" : combined;
    }

    private static String extractFirstWordInitial(String raw) {
        if (raw == null) return "";
        String clean = raw.trim();
        if (clean.isEmpty()) return "";
        // Prende solo il primo token prima di eventuali spazi (ignora secondi nomi)
        int space = clean.indexOf(' ');
        String firstToken = (space > 0) ? clean.substring(0, space) : clean;
        return firstToken.isEmpty() ? "" : firstToken.substring(0, 1);
    }

    /** Palette di colori saturi per l'avatar circolare (ottimo contrasto con iniziali sempre bianche). */
    private static final String[] AVATAR_COLORS = {
            "#DC2626", "#E11D48", "#DB2777", "#C026D3", "#9333EA", "#7C3AED",
            "#4F46E5", "#2563EB", "#0284C7", "#0891B2", "#0D9488", "#059669",
            "#16A34A", "#D97706", "#EA580C", "#B45309", "#475569"
    };

    /**
     * Restituisce il colore esadecimale casuale assegnato all'avatar utente;
     * al primo accesso ne genera uno casuale dalla palette e lo salva in modo persistente.
     */
    public String getUserAvatarColor() {
        String saved = prefs.getString(KEY_USER_AVATAR_COLOR, "").trim();
        if (saved.matches("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")) {
            return saved;
        }
        String picked = AVATAR_COLORS[new Random().nextInt(AVATAR_COLORS.length)];
        prefs.edit().putString(KEY_USER_AVATAR_COLOR, picked).apply();
        return picked;
    }

    /**
     * Restituisce il seed casuale persistente usato da {@link AvatarWaveDrawable}
     * per generare le onde multicolore della foto profilo (indipendente dalla palette tema).
     */
    public long getUserAvatarSeed() {
        long saved = prefs.getLong(KEY_USER_AVATAR_SEED, 0L);
        if (saved != 0L) {
            return saved;
        }
        return regenerateUserAvatarSeed();
    }

    /** Genera e salva un nuovo seed casuale scegliendo sempre uno stile diverso dal precedente. */
    public long regenerateUserAvatarSeed() {
        long prev = prefs.getLong(KEY_USER_AVATAR_SEED, 0L);
        int prevStyle = prev != 0L ? AvatarWaveDrawable.styleIndexForSeed(prev) : -1;
        Random rng = new Random(System.nanoTime() ^ (prev * 31L + 0x9E3779B97F4A7C15L));
        long seed = 0L;
        for (int attempt = 0; attempt < 32; attempt++) {
            seed = rng.nextLong();
            if (seed == 0L) seed = System.nanoTime() ^ 0x5A3C91L;
            if (AvatarWaveDrawable.styleIndexForSeed(seed) != prevStyle) {
                break;
            }
        }
        prefs.edit()
                .putLong(KEY_USER_AVATAR_SEED, seed)
                .putString(KEY_USER_AVATAR_COLOR, AvatarWaveDrawable.primaryHexForSeed(seed))
                .apply();
        return seed;
    }

    public void setUserAvatarSeed(long seed) {
        if (seed != 0L) {
            prefs.edit().putLong(KEY_USER_AVATAR_SEED, seed).apply();
        }
    }

    public String getUserAvatarHash() {
        return prefs.getString(KEY_USER_AVATAR_HASH, "").trim();
    }

    public void setUserAvatarHash(String sha256Hex) {
        prefs.edit().putString(KEY_USER_AVATAR_HASH, sha256Hex != null ? sha256Hex.trim() : "").apply();
    }

    public long getUserAvatarUpdatedAt() {
        return prefs.getLong(KEY_USER_AVATAR_UPDATED_AT, 0L);
    }

    public void setUserAvatarUpdatedAt(long epochMs) {
        prefs.edit().putLong(KEY_USER_AVATAR_UPDATED_AT, Math.max(0L, epochMs)).apply();
    }

    // ==================== PROVIDER AI ESCLUSIVO (GEMINI O CLAUDE) ====================

    /** Restituisce il provider AI attivo ({@link #AI_PROVIDER_GEMINI} o {@link #AI_PROVIDER_CLAUDE}). */
    public String getAiProvider() {
        String p = prefs.getString(KEY_AI_PROVIDER, AI_PROVIDER_GEMINI);
        return AI_PROVIDER_CLAUDE.equalsIgnoreCase(p) ? AI_PROVIDER_CLAUDE : AI_PROVIDER_GEMINI;
    }

    /** Restituisce {@code true} se il motore AI selezionato è Anthropic Claude. */
    public boolean isClaudeSelected() {
        return AI_PROVIDER_CLAUDE.equals(getAiProvider());
    }

    /** Restituisce il nome leggibile del motore AI attivo. */
    public String getActiveAiProviderDisplayName() {
        return isClaudeSelected() ? "Anthropic Claude" : "Google Gemini";
    }

    /**
     * Cambia il motore AI attivo garantendo la **mutua esclusività**:
     * elimina immediatamente dal Keystore l'eventuale API Key dell'altro provider.
     */
    public void switchAiProvider(String provider) {
        boolean toClaude = AI_PROVIDER_CLAUDE.equalsIgnoreCase(provider);
        String target = toClaude ? AI_PROVIDER_CLAUDE : AI_PROVIDER_GEMINI;
        prefs.edit().putString(KEY_AI_PROVIDER, target).apply();
        if (toClaude) {
            secretStore.removeSecret(SecretStore.KEY_GEMINI_API_KEY);
            prefs.edit().remove(KEY_API_KEY).apply();
        } else {
            secretStore.removeSecret(SecretStore.KEY_CLAUDE_API_KEY);
        }
    }

    public boolean isPrivacyConsentAccepted() {
        return prefs.getBoolean(KEY_PRIVACY_CONSENT, false);
    }

    /** Restituisce il timestamp (epoch ms) in cui l'utente ha espresso il consenso privacy Gemini, oppure 0. */
    public long getPrivacyConsentTimestamp() {
        return prefs.getLong(KEY_PRIVACY_CONSENT_AT, 0L);
    }

    public void setPrivacyConsentAccepted(boolean accepted) {
        SharedPreferences.Editor ed = prefs.edit().putBoolean(KEY_PRIVACY_CONSENT, accepted);
        if (accepted) {
            ed.putLong(KEY_PRIVACY_CONSENT_AT, System.currentTimeMillis());
        } else {
            ed.remove(KEY_PRIVACY_CONSENT_AT);
        }
        ed.apply();
    }

    public boolean isClaudePrivacyConsentAccepted() {
        return prefs.getBoolean(KEY_CLAUDE_PRIVACY_CONSENT, false);
    }

    /** Restituisce il timestamp (epoch ms) in cui l'utente ha espresso il consenso privacy Claude, oppure 0. */
    public long getClaudePrivacyConsentTimestamp() {
        return prefs.getLong(KEY_CLAUDE_PRIVACY_CONSENT_AT, 0L);
    }

    public void setClaudePrivacyConsentAccepted(boolean accepted) {
        SharedPreferences.Editor ed = prefs.edit().putBoolean(KEY_CLAUDE_PRIVACY_CONSENT, accepted);
        if (accepted) {
            ed.putLong(KEY_CLAUDE_PRIVACY_CONSENT_AT, System.currentTimeMillis());
        } else {
            ed.remove(KEY_CLAUDE_PRIVACY_CONSENT_AT);
        }
        ed.apply();
    }

    public boolean isPrivacyConsentAcceptedFor(String provider) {
        return AI_PROVIDER_CLAUDE.equalsIgnoreCase(provider)
                ? isClaudePrivacyConsentAccepted()
                : isPrivacyConsentAccepted();
    }

    public long getPrivacyConsentTimestampFor(String provider) {
        return AI_PROVIDER_CLAUDE.equalsIgnoreCase(provider)
                ? getClaudePrivacyConsentTimestamp()
                : getPrivacyConsentTimestamp();
    }

    public void setPrivacyConsentAcceptedFor(String provider, boolean accepted) {
        if (AI_PROVIDER_CLAUDE.equalsIgnoreCase(provider)) {
            setClaudePrivacyConsentAccepted(accepted);
        } else {
            setPrivacyConsentAccepted(accepted);
        }
    }

    public boolean isActiveAiPrivacyConsentAccepted() {
        return isPrivacyConsentAcceptedFor(getAiProvider());
    }

    public long getActiveAiPrivacyConsentTimestamp() {
        return getPrivacyConsentTimestampFor(getAiProvider());
    }

    public void setActiveAiPrivacyConsentAccepted(boolean accepted) {
        setPrivacyConsentAcceptedFor(getAiProvider(), accepted);
    }

    /** Indica se l'utente ha spuntato "Non chiedermelo più" nel pop-up notifiche all'avvio. */
    public boolean isDontAskNotifications() {
        return prefs.getBoolean(KEY_DONT_ASK_NOTIFICATIONS, false);
    }

    public void setDontAskNotifications(boolean dontAsk) {
        prefs.edit().putBoolean(KEY_DONT_ASK_NOTIFICATIONS, dontAsk).apply();
    }

    /**
     * Indica se un utente che ha già completato un vecchio onboarding deve compilare
     * le nuove informazioni introdotte dalla v1.9.8 (consenso privacy Gemini, nome e cognome).
     */
    public boolean needsProfileOrPrivacyMigration() {
        return !isActiveAiPrivacyConsentAccepted()
                || getUserFirstName().isEmpty();
    }

    // ==================== DIAMOND SYNC SYSTEM (ACCOUNT & SINCRONIZZAZIONE) ====================

    public String getDiamdSyncServer() {
        return prefs.getString(KEY_DIAMDSYNC_SERVER, "").trim();
    }

    public void setDiamdSyncServer(String url) {
        prefs.edit().putString(KEY_DIAMDSYNC_SERVER, url != null ? url.trim() : "").apply();
    }

    /** Restituisce l'e-mail dell'account Diamond Sync System (ripiegando su email profilo o legacy). */
    public String getDiamdSyncEmail() {
        String saved = prefs.getString(KEY_DIAMDSYNC_EMAIL, "").trim();
        if (!saved.isEmpty()) return saved;
        String profileEmail = getUserEmail();
        if (!profileEmail.isEmpty()) return profileEmail;
        return prefs.getString(KEY_DIAMDSYNC_USER_LEGACY, "").trim();
    }

    public void setDiamdSyncEmail(String email) {
        String clean = email != null ? email.trim() : "";
        prefs.edit().putString(KEY_DIAMDSYNC_EMAIL, clean).apply();
        if (!clean.isEmpty()) {
            setUserEmail(clean);
        }
    }

    public String getDiamdSyncPassword() {
        return secretStore.getSecret(SecretStore.KEY_SYNC_PASSWORD);
    }

    public void setDiamdSyncPassword(String password) {
        secretStore.putSecret(SecretStore.KEY_SYNC_PASSWORD, password);
        prefs.edit().remove(KEY_DIAMDSYNC_PASS).apply();
    }

    public boolean hasDiamdSyncSaved() {
        return !getDiamdSyncServer().isEmpty() && !getDiamdSyncEmail().isEmpty();
    }

    public String getDiamdSyncToken() {
        return secretStore.getSecret(SecretStore.KEY_SYNC_TOKEN);
    }

    public void setDiamdSyncToken(String token) {
        secretStore.putSecret(SecretStore.KEY_SYNC_TOKEN, token);
        prefs.edit().remove(KEY_DIAMDSYNC_TOKEN).apply();
    }

    public long getDiamdSyncTokenExpiresAt() {
        return prefs.getLong(KEY_DIAMDSYNC_TOKEN_EXPIRES, 0L);
    }

    public void setDiamdSyncTokenExpiresAt(long expiresAtMs) {
        prefs.edit().putLong(KEY_DIAMDSYNC_TOKEN_EXPIRES, expiresAtMs).apply();
    }

    public long getDiamdSyncLastRevision() {
        return prefs.getLong(KEY_DIAMDSYNC_LAST_REV, -1L);
    }

    public void setDiamdSyncLastRevision(long revision) {
        prefs.edit().putLong(KEY_DIAMDSYNC_LAST_REV, revision).apply();
    }

    /** Restituisce {@code true} se l'utente ha scelto esplicitamente di sincronizzare anche la Gemini API Key. */
    public boolean isSyncGeminiApiKeyEnabled() {
        return prefs.getBoolean(KEY_SYNC_GEMINI_API_KEY, false);
    }

    public void setSyncGeminiApiKeyEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_SYNC_GEMINI_API_KEY, enabled).apply();
    }

    /** Restituisce {@code true} se è configurato un server Diamond Sync System con sessione Bearer attiva. */
    public boolean isDiamdSyncAuthenticated() {
        return !getDiamdSyncServer().isEmpty() && !getDiamdSyncToken().isEmpty();
    }

    /** Azzera il token Bearer, la scadenza e la revisione locale (usato su logout o cambio account). */
    public void clearDiamdSyncSession() {
        secretStore.removeSecret(SecretStore.KEY_SYNC_TOKEN);
        prefs.edit()
                .remove(KEY_DIAMDSYNC_TOKEN)
                .remove(KEY_DIAMDSYNC_TOKEN_EXPIRES)
                .putLong(KEY_DIAMDSYNC_LAST_REV, -1L)
                .apply();
    }

    public void setUserAvatarColor(String hexColor) {
        if (hexColor != null && hexColor.matches("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")) {
            prefs.edit().putString(KEY_USER_AVATAR_COLOR, hexColor).apply();
        }
    }

    public void replaceCustomBrands(List<String> brands) {
        List<String> clean = new ArrayList<>();
        if (brands != null) {
            for (String b : brands) {
                String trimmed = b != null ? b.trim() : "";
                if (!trimmed.isEmpty() && !isDefaultBrand(trimmed) && !containsIgnoreCase(clean, trimmed)) {
                    clean.add(trimmed);
                }
            }
        }
        saveCustomBrands(clean);
    }

    public String getTheme() {
        return prefs.getString(KEY_THEME, THEME_AUTO);
    }

    public void setTheme(String theme) {
        if (VALID_THEMES.contains(theme)) {
            prefs.edit().putString(KEY_THEME, theme).apply();
        }
    }

    public String getCustomColor() {
        return prefs.getString(KEY_CUSTOM_COLOR, "#2563EB");
    }

    /** Salva il colore accento personalizzato solo se rispetta il formato esadecimale #RRGGBB o #RRGGBBAA. */
    public void setCustomColor(String hexColor) {
        if (hexColor != null && hexColor.matches("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")) {
            prefs.edit().putString(KEY_CUSTOM_COLOR, hexColor).apply();
        }
    }

    public String getBrand() {
        return prefs.getString(KEY_BRAND, "Google");
    }

    public void setBrand(String brand) {
        if (brand != null && !brand.trim().isEmpty()) {
            prefs.edit().putString(KEY_BRAND, brand.trim()).apply();
        }
    }

    /** Verifica se il brand indicato fa parte dell'elenco predefinito non rimovibile. */
    public boolean isDefaultBrand(String brand) {
        if (brand == null) return false;
        for (String def : DEFAULT_BRANDS) {
            if (def.equalsIgnoreCase(brand.trim())) return true;
        }
        return false;
    }

    /** Restituisce i brand personalizzati aggiunti dall'utente (serializzati come JSON array). */
    public List<String> getCustomBrands() {
        List<String> list = new ArrayList<>();
        String raw = prefs.getString(KEY_CUSTOM_BRANDS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String b = arr.optString(i, "").trim();
                if (!b.isEmpty() && !isDefaultBrand(b) && !containsIgnoreCase(list, b)) {
                    list.add(b);
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    /** Restituisce la lista unificata: prima i brand di default, poi quelli personalizzati. */
    public List<String> getAllBrands() {
        List<String> all = new ArrayList<>(Arrays.asList(DEFAULT_BRANDS));
        for (String custom : getCustomBrands()) {
            if (!containsIgnoreCase(all, custom)) {
                all.add(custom);
            }
        }
        return all;
    }

    /**
     * Aggiunge un nuovo brand personalizzato dopo averlo sanitizzato (rimozione virgole e newline
     * per compatibilità con l'export .conf) ed evitato duplicati case-insensitive.
     *
     * @return {@code true} se aggiunto, {@code false} se vuoto o già esistente.
     */
    public boolean addCustomBrand(String brandName) {
        if (brandName == null) return false;
        String clean = brandName.trim().replace(",", "").replace("\n", "").replace("\r", "");
        if (clean.isEmpty()) return false;
        if (containsIgnoreCase(getAllBrands(), clean)) return false;

        List<String> custom = getCustomBrands();
        custom.add(clean);
        saveCustomBrands(custom);
        return true;
    }

    /**
     * Rimuove un brand personalizzato; se era quello attivo, reimposta il primo brand predefinito.
     */
    public void removeCustomBrand(String brandName) {
        if (brandName == null || isDefaultBrand(brandName)) return;
        List<String> custom = getCustomBrands();
        List<String> updated = new ArrayList<>();
        for (String b : custom) {
            if (!b.equalsIgnoreCase(brandName.trim())) {
                updated.add(b);
            }
        }
        saveCustomBrands(updated);
        if (getBrand().equalsIgnoreCase(brandName.trim())) {
            setBrand(DEFAULT_BRANDS[0]);
        }
    }

    private void saveCustomBrands(List<String> list) {
        JSONArray arr = new JSONArray();
        for (String b : list) {
            arr.put(b);
        }
        prefs.edit().putString(KEY_CUSTOM_BRANDS, arr.toString()).apply();
    }

    private boolean containsIgnoreCase(List<String> list, String target) {
        for (String item : list) {
            if (item.equalsIgnoreCase(target)) return true;
        }
        return false;
    }

    public String getApiKey() {
        return secretStore.getSecret(SecretStore.KEY_GEMINI_API_KEY);
    }

    public String getClaudeApiKey() {
        return secretStore.getSecret(SecretStore.KEY_CLAUDE_API_KEY);
    }

    /** Restituisce la API Key cifrata del solo provider AI attualmente selezionato. */
    public String getActiveAiApiKey() {
        return isClaudeSelected() ? getClaudeApiKey() : getApiKey();
    }

    public void setApiKey(String apiKey) {
        setApiKeySecure(apiKey);
    }

    /**
     * Salva la Gemini API Key nell'archivio cifrato Android Keystore.
     * Se non vuota, attiva Gemini e rimuove l'eventuale chiave Claude (mutua esclusività).
     */
    public boolean setApiKeySecure(String apiKey) {
        String clean = apiKey != null ? apiKey.trim() : "";
        boolean saved = secretStore.putSecret(SecretStore.KEY_GEMINI_API_KEY, clean);
        if (saved) {
            prefs.edit().remove(KEY_API_KEY).apply();
        }
        if (!clean.isEmpty()) {
            prefs.edit().putString(KEY_AI_PROVIDER, AI_PROVIDER_GEMINI).apply();
            secretStore.removeSecret(SecretStore.KEY_CLAUDE_API_KEY);
        }
        return saved;
    }

    /**
     * Salva la Claude API Key nell'archivio cifrato Android Keystore.
     * Se non vuota, attiva Claude e rimuove l'eventuale chiave Gemini (mutua esclusività).
     */
    public boolean setClaudeApiKeySecure(String apiKey) {
        String clean = apiKey != null ? apiKey.trim() : "";
        boolean saved = secretStore.putSecret(SecretStore.KEY_CLAUDE_API_KEY, clean);
        if (!clean.isEmpty()) {
            prefs.edit().putString(KEY_AI_PROVIDER, AI_PROVIDER_CLAUDE).apply();
            secretStore.removeSecret(SecretStore.KEY_GEMINI_API_KEY);
            prefs.edit().remove(KEY_API_KEY).apply();
        }
        return saved;
    }

    /** Salva la API Key per il provider AI attualmente selezionato garantendo la mutua esclusività. */
    public boolean setActiveAiApiKeySecure(String apiKey) {
        return isClaudeSelected() ? setClaudeApiKeySecure(apiKey) : setApiKeySecure(apiKey);
    }

    /** Rimuove dal Keystore la API Key del provider attivo. */
    public void clearActiveAiApiKey() {
        if (isClaudeSelected()) {
            secretStore.removeSecret(SecretStore.KEY_CLAUDE_API_KEY);
        } else {
            secretStore.removeSecret(SecretStore.KEY_GEMINI_API_KEY);
            prefs.edit().remove(KEY_API_KEY).apply();
        }
    }

    /**
     * Restituisce l'URL del manifest OTA salvato se rientra nell'allowlist HTTPS consentita,
     * oppure quello predefinito se vuoto, obsoleto o non autorizzato.
     */
    public String getUpdateUrl() {
        String saved = prefs.getString(KEY_UPDATE_URL, "").trim();
        if (saved.isEmpty()) {
            return DEFAULT_UPDATE_URL;
        }
        if (isLegacyUpdateUrl(saved) || !AppUpdater.isAllowedUpdateUrl(saved)) {
            prefs.edit().putString(KEY_UPDATE_URL, DEFAULT_UPDATE_URL).apply();
            return DEFAULT_UPDATE_URL;
        }
        return saved;
    }

    /**
     * Salva l'URL del manifest OTA solo se valido e compreso nell'allowlist HTTPS del progetto.
     *
     * @return {@code true} se salvato (o reimpostato al predefinito), {@code false} se rifiutato.
     */
    public boolean setUpdateUrl(String url) {
        String clean = url != null ? url.trim() : "";
        if (clean.isEmpty() || isLegacyUpdateUrl(clean)) {
            prefs.edit().putString(KEY_UPDATE_URL, DEFAULT_UPDATE_URL).apply();
            return true;
        }
        if (!AppUpdater.isAllowedUpdateUrl(clean)) {
            return false;
        }
        prefs.edit().putString(KEY_UPDATE_URL, clean).apply();
        return true;
    }

    private boolean isLegacyUpdateUrl(String url) {
        if (url == null) return false;
        try {
            java.net.URI uri = new java.net.URI(url.trim());
            String path = uri.getPath();
            return path != null && path.toLowerCase(Locale.ROOT).contains(LEGACY_UPDATE_REPO);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isAutoCheckUpdate() {
        return prefs.getBoolean(KEY_AUTO_UPDATE, true);
    }

    public void setAutoCheckUpdate(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply();
    }

    /**
     * Genera un riepilogo testuale delle preferenze non sensibili per il pannello Debug,
     * mascherando i segreti (max ultimi 4 caratteri) e omettendo dati personali in chiaro.
     */
    public String dumpRawPreferences() {
        String maskedKey = SecretStore.maskForDisplay(getActiveAiApiKey());

        StringBuilder sb = new StringBuilder();
        sb.append("onboarding_done = ").append(isOnboardingCompleted()).append("\n");
        sb.append("ai_provider = ").append(getAiProvider()).append("\n");
        sb.append("privacy_consent_gemini = ").append(isPrivacyConsentAccepted()).append("\n");
        sb.append("privacy_consent_gemini_ts = ").append(getPrivacyConsentTimestamp()).append("\n");
        sb.append("privacy_consent_claude = ").append(isClaudePrivacyConsentAccepted()).append("\n");
        sb.append("privacy_consent_claude_ts = ").append(getClaudePrivacyConsentTimestamp()).append("\n");
        sb.append("screen_security_enabled = ").append(isScreenSecurityEnabled()).append("\n");
        sb.append("profile_configured = ").append(!getUserFirstName().isEmpty()).append("\n");
        sb.append("user_avatar_color = ").append(getUserAvatarColor()).append("\n");
        sb.append("user_avatar_seed = ").append(getUserAvatarSeed()).append("\n");
        sb.append("debug_mode = ").append(isDebugMode()).append("\n");
        sb.append("logging_enabled = ").append(isLoggingEnabled()).append("\n");
        sb.append("cheat_pdf_enabled = ").append(isCheatPdfEnabled()).append("\n");
        sb.append("app_theme = ").append(getTheme()).append("\n");
        sb.append("custom_accent_color = ").append(getCustomColor()).append("\n");
        sb.append("active_brand = ").append(getBrand()).append("\n");
        sb.append("custom_brands_json = ").append(prefs.getString(KEY_CUSTOM_BRANDS, "[]")).append("\n");
        sb.append("active_ai_api_key = ").append(maskedKey).append("\n");
        sb.append("update_server_url = ").append(getUpdateUrl()).append("\n");
        sb.append("auto_check_update = ").append(isAutoCheckUpdate()).append("\n");
        return sb.toString();
    }

    /**
     * Serializza l'intero stato dell'account e delle impostazioni dell'app in JSON per il server
     * <b>Diamond Sync System</b>. La {@code gemini_api_key} viene inclusa solo se l'utente
     * ha attivato esplicitamente l'opzione {@code sync_gemini_api_key} (altrimenti viene inviata vuota).
     */
    public JSONObject exportAccountConfigJson() {
        JSONObject obj = new JSONObject();
        try {
            JSONArray brandsArr = new JSONArray();
            for (String b : getCustomBrands()) {
                brandsArr.put(b);
            }
            boolean syncApiKey = isSyncGeminiApiKeyEnabled();
            long avatarSeed = getUserAvatarSeed();
            String avatarHex = getUserAvatarColor();
            int parsedRgb;
            try {
                parsedRgb = Color.parseColor(avatarHex);
            } catch (Exception e) {
                parsedRgb = Color.parseColor("#2563EB");
            }
            JSONArray rgbArr = new JSONArray()
                    .put(Color.red(parsedRgb))
                    .put(Color.green(parsedRgb))
                    .put(Color.blue(parsedRgb));
            JSONArray palArr = new JSONArray();
            for (String h : AvatarWaveDrawable.paletteHexForSeed(avatarSeed)) {
                palArr.put(h);
            }
            obj.put("first_name", getUserFirstName());
            obj.put("last_name", getEffectiveUserLastName());
            obj.put("email", getUserEmail());
            obj.put("avatar_seed", avatarSeed);
            obj.put("avatar_color", avatarHex);
            obj.put("avatar_rgb", rgbArr);
            obj.put("avatar_palette", palArr);
            obj.put("avatar_hash", getUserAvatarHash());
            obj.put("avatar_updated_at", getUserAvatarUpdatedAt());
            obj.put("active_brand", getBrand());
            obj.put("custom_brands", brandsArr);
            obj.put("app_theme", getTheme());
            obj.put("custom_accent_color", getCustomColor());
            obj.put("auto_check_update", isAutoCheckUpdate());
            obj.put("logging_enabled", isLoggingEnabled());
            obj.put("cheat_pdf_enabled", isCheatPdfEnabled());
            obj.put("privacy_consent_accepted", isPrivacyConsentAccepted());
            obj.put("update_server_url", getUpdateUrl());
            obj.put("sync_gemini_api_key", syncApiKey);
            obj.put("gemini_api_key", syncApiKey ? getApiKey() : "");
            obj.put("conf_snapshot", exportSafeConfStringForServer());
        } catch (Exception ignored) {
        }
        return obj;
    }

    /** Legge in modo sicuro una stringa da un JSONObject ignorando valori {@code null} o la stringa letterale "null". */
    private static String optCleanString(JSONObject obj, String... keys) {
        if (obj == null || keys == null) return "";
        for (String key : keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                String v = obj.optString(key, "").trim();
                if (!v.isEmpty() && !"null".equalsIgnoreCase(v)) {
                    return v;
                }
            }
        }
        return "";
    }

    /** Applica la configurazione account ricevuta dal server <b>Diamond Sync System</b> (supporta wrapper annidati). */
    public void applyAccountConfigJson(JSONObject rawObj) {
        if (rawObj == null) return;

        // Raccoglie l'oggetto principale più eventuali sotto-oggetti annidati (profile, user, data, config, config_json)
        List<JSONObject> layers = new ArrayList<>();
        layers.add(rawObj);
        String[] wrappers = {"data", "user", "profile", "config", "settings", "config_json"};
        for (String w : wrappers) {
            if (!rawObj.has(w) || rawObj.isNull(w)) continue;
            JSONObject nested = rawObj.optJSONObject(w);
            if (nested != null) {
                layers.add(nested);
            } else {
                String str = rawObj.optString(w, "").trim();
                if (str.startsWith("{")) {
                    try {
                        layers.add(new JSONObject(str));
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        // 1) Prima applica eventuale conf_snapshot (se presente)
        for (JSONObject obj : layers) {
            String confSnapshot = optCleanString(obj, "conf_snapshot");
            if (!confSnapshot.isEmpty()) {
                try {
                    importConfString(confSnapshot);
                } catch (Exception ignored) {
                }
            }
        }

        // 2) Poi applica i campi espliciti JSON (più recenti/autorevoli) su tutti i layer
        for (JSONObject obj : layers) {
            String fn = optCleanString(obj, "first_name", "user_first_name");
            if (!fn.isEmpty()) setUserFirstName(fn);
            String ln = optCleanString(obj, "last_name", "user_last_name");
            if (!ln.isEmpty()) setUserLastName(ln);
            String em = optCleanString(obj, "email", "user_email");
            if (!em.isEmpty()) setUserEmail(em);
            long seed = obj.optLong("avatar_seed", obj.optLong("user_avatar_seed", 0L));
            if (seed != 0L) setUserAvatarSeed(seed);
            String avatarColor = optCleanString(obj, "avatar_color", "user_avatar_color");
            if (!avatarColor.isEmpty()) setUserAvatarColor(avatarColor);
            JSONArray rgbArr = obj.optJSONArray("avatar_rgb");
            if (rgbArr != null && rgbArr.length() >= 3) {
                int r = Math.max(0, Math.min(255, rgbArr.optInt(0, 37)));
                int g = Math.max(0, Math.min(255, rgbArr.optInt(1, 99)));
                int b = Math.max(0, Math.min(255, rgbArr.optInt(2, 235)));
                setUserAvatarColor(AvatarWaveDrawable.colorToHex(Color.rgb(r, g, b)));
            }

            JSONArray cbArr = obj.optJSONArray("custom_brands");
            if (cbArr != null) {
                List<String> list = new ArrayList<>();
                for (int i = 0; i < cbArr.length(); i++) {
                    String b = cbArr.optString(i, "").trim();
                    if (!b.isEmpty() && !"null".equalsIgnoreCase(b)
                            && !isDefaultBrand(b) && !containsIgnoreCase(list, b)) {
                        list.add(b);
                    }
                }
                saveCustomBrands(list);
            }
            String brand = optCleanString(obj, "active_brand", "brand");
            if (!brand.isEmpty()) {
                if (!isDefaultBrand(brand) && !containsIgnoreCase(getAllBrands(), brand)) {
                    addCustomBrand(brand);
                }
                setBrand(brand);
            }
            String theme = optCleanString(obj, "app_theme", "theme");
            if (VALID_THEMES.contains(theme)) setTheme(theme);
            String accent = optCleanString(obj, "custom_accent_color", "custom_color");
            if (!accent.isEmpty()) setCustomColor(accent);
            if (obj.has("auto_check_update") && !obj.isNull("auto_check_update")) {
                setAutoCheckUpdate(obj.optBoolean("auto_check_update", true));
            }
            if (obj.has("logging_enabled") && !obj.isNull("logging_enabled")) {
                setLoggingEnabled(obj.optBoolean("logging_enabled", true));
            }
            if (obj.has("cheat_pdf_enabled") && !obj.isNull("cheat_pdf_enabled")) {
                setCheatPdfEnabled(obj.optBoolean("cheat_pdf_enabled", false));
            }
            if (obj.has("privacy_consent_accepted") && obj.optBoolean("privacy_consent_accepted", false)) {
                setPrivacyConsentAccepted(true);
            }
            String updUrl = optCleanString(obj, "update_server_url");
            if (!updUrl.isEmpty()) setUpdateUrl(updUrl);
            if (obj.has("sync_gemini_api_key") && !obj.isNull("sync_gemini_api_key")) {
                setSyncGeminiApiKeyEnabled(obj.optBoolean("sync_gemini_api_key", false));
            }
            String remoteApiKey = optCleanString(obj, "gemini_api_key", "api_key", "geminiApiKey");
            if (!remoteApiKey.isEmpty()) {
                setApiKey(remoteApiKey);
                if (!obj.has("sync_gemini_api_key")) {
                    setSyncGeminiApiKeyEnabled(true);
                }
                AppLogger.ok("DIAMDSYNC", "Gemini API Key recuperata e salvata dal server ("
                        + SecretStore.maskForDisplay(remoteApiKey) + ")");
            }
        }
    }

    /** Versione del .conf sincronizzata sul server (include {@code gemini_api_key} solo se l'opzione dedicata è attiva). */
    public String exportSafeConfStringForServer() {
        StringBuilder sb = new StringBuilder();
        sb.append("app_theme=").append(getTheme()).append("\n");
        sb.append("custom_accent_color=").append(getCustomColor()).append("\n");
        sb.append("active_brand=").append(getBrand()).append("\n");
        List<String> customBrands = getCustomBrands();
        StringBuilder cb = new StringBuilder();
        for (int i = 0; i < customBrands.size(); i++) {
            if (i > 0) cb.append(",");
            cb.append(customBrands.get(i));
        }
        sb.append("custom_brands=").append(cb).append("\n");
        sb.append("sync_gemini_api_key=").append(isSyncGeminiApiKeyEnabled()).append("\n");
        if (isSyncGeminiApiKeyEnabled() && !getApiKey().isEmpty()) {
            sb.append("gemini_api_key=").append(getApiKey()).append("\n");
        }
        sb.append("update_server_url=").append(getUpdateUrl()).append("\n");
        sb.append("auto_check_update=").append(isAutoCheckUpdate()).append("\n");
        sb.append("logging_enabled=").append(isLoggingEnabled()).append("\n");
        sb.append("cheat_pdf_enabled=").append(isCheatPdfEnabled()).append("\n");
        sb.append("user_first_name=").append(getUserFirstName()).append("\n");
        sb.append("user_last_name=").append(getUserLastName()).append("\n");
        sb.append("user_email=").append(getUserEmail()).append("\n");
        sb.append("user_avatar_seed=").append(getUserAvatarSeed()).append("\n");
        sb.append("privacy_consent_accepted=").append(isPrivacyConsentAccepted()).append("\n");
        return sb.toString();
    }

    // ==================== EXPORT / IMPORT CONFIGURAZIONE (.conf) ====================

    /**
     * Serializza tutte le impostazioni correnti in formato chiave=valore (.conf)
     * SENZA esportare la Gemini API Key in chiaro (comportamento sicuro predefinito).
     */
    public String exportConfString() {
        return exportConfString(false);
    }

    /**
     * Serializza tutte le impostazioni correnti in formato chiave=valore (.conf).
     * La {@code gemini_api_key} viene inclusa solo su scelta esplicita dell'utente ({@code includeSecrets = true}).
     */
    public String exportConfString(boolean includeSecrets) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Diamond Stock IA - Configurazione esportata (.conf)\n");
        if (includeSecrets) {
            sb.append("# ATTENZIONE: questo file contiene la tua Gemini API Key in chiaro, conservalo in luogo sicuro.\n\n");
        } else {
            sb.append("# Nota sicurezza: la Gemini API Key non è inclusa in questo export.\n\n");
        }
        sb.append("app_theme=").append(getTheme()).append("\n");
        sb.append("custom_accent_color=").append(getCustomColor()).append("\n");
        sb.append("active_brand=").append(getBrand()).append("\n");

        List<String> customBrands = getCustomBrands();
        StringBuilder cb = new StringBuilder();
        for (int i = 0; i < customBrands.size(); i++) {
            if (i > 0) cb.append(",");
            cb.append(customBrands.get(i));
        }
        sb.append("custom_brands=").append(cb).append("\n");
        sb.append("ai_provider=").append(getAiProvider()).append("\n");
        if (includeSecrets) {
            if (isClaudeSelected() && !getClaudeApiKey().isEmpty()) {
                sb.append("claude_api_key=").append(getClaudeApiKey()).append("\n");
            } else if (!isClaudeSelected() && !getApiKey().isEmpty()) {
                sb.append("gemini_api_key=").append(getApiKey()).append("\n");
            }
        }
        sb.append("update_server_url=").append(getUpdateUrl()).append("\n");
        sb.append("auto_check_update=").append(isAutoCheckUpdate()).append("\n");
        sb.append("screen_security_enabled=").append(isScreenSecurityEnabled()).append("\n");
        sb.append("logging_enabled=").append(isLoggingEnabled()).append("\n");
        sb.append("user_first_name=").append(getUserFirstName()).append("\n");
        sb.append("user_last_name=").append(getUserLastName()).append("\n");
        sb.append("user_email=").append(getUserEmail()).append("\n");
        sb.append("user_avatar_seed=").append(getUserAvatarSeed()).append("\n");
        sb.append("privacy_consent_accepted=").append(isPrivacyConsentAccepted()).append("\n");
        if (getPrivacyConsentTimestamp() > 0L) {
            sb.append("privacy_consent_timestamp=").append(getPrivacyConsentTimestamp()).append("\n");
        }
        sb.append("claude_privacy_consent_accepted=").append(isClaudePrivacyConsentAccepted()).append("\n");
        if (getClaudePrivacyConsentTimestamp() > 0L) {
            sb.append("claude_privacy_consent_timestamp=").append(getClaudePrivacyConsentTimestamp()).append("\n");
        }
        sb.append("sync_gemini_api_key=").append(isSyncGeminiApiKeyEnabled()).append("\n");
        return sb.toString();
    }

    /**
     * Analizza un file di configurazione (.conf) in formato chiave=valore e applica tutte le chiavi valide.
     * Ignora righe vuote, commenti (# o ;) e gestisce l'eventuale BOM UTF-8 iniziale.
     *
     * @return numero di impostazioni riconosciute e applicate.
     * @throws IllegalArgumentException se il contenuto è vuoto o privo di impostazioni valide.
     */
    public int importConfString(String content) throws Exception {
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("Il file .conf è vuoto.");
        }

        // Rimuove eventuale Byte Order Mark UTF-8 aggiunto da editor Windows
        String text = content;
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }

        int applied = 0;
        // Posticipato fino a fine parsing per assicurarsi che custom_brands sia già stato caricato
        String pendingActiveBrand = null;

        String[] lines = text.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue;

            int eq = line.indexOf('=');
            if (eq <= 0) continue;

            String key = line.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String val = line.substring(eq + 1).trim();

            switch (key) {
                case "app_theme":
                    if (VALID_THEMES.contains(val)) {
                        setTheme(val);
                        applied++;
                    }
                    break;
                case "custom_accent_color":
                    if (val.matches("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")) {
                        setCustomColor(val);
                        applied++;
                    }
                    break;
                case "custom_brands":
                    List<String> importedBrands = new ArrayList<>();
                    if (!val.isEmpty()) {
                        for (String part : val.split(",")) {
                            String b = part.trim();
                            if (!b.isEmpty() && !isDefaultBrand(b) && !containsIgnoreCase(importedBrands, b)) {
                                importedBrands.add(b);
                            }
                        }
                    }
                    saveCustomBrands(importedBrands);
                    applied++;
                    break;
                case "active_brand":
                    if (!val.isEmpty()) {
                        pendingActiveBrand = val;
                        applied++;
                    }
                    break;
                case "ai_provider":
                    if (AI_PROVIDER_CLAUDE.equalsIgnoreCase(val) || AI_PROVIDER_GEMINI.equalsIgnoreCase(val)) {
                        switchAiProvider(val);
                        applied++;
                    }
                    break;
                case "gemini_api_key":
                    if (!val.isEmpty()) {
                        setApiKeySecure(val);
                        applied++;
                    }
                    break;
                case "claude_api_key":
                    if (!val.isEmpty()) {
                        setClaudeApiKeySecure(val);
                        applied++;
                    }
                    break;
                case "update_server_url":
                    if (setUpdateUrl(val)) {
                        applied++;
                    }
                    break;
                case "auto_check_update":
                    setAutoCheckUpdate("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                case "screen_security_enabled":
                    setScreenSecurityEnabled("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                case "debug_mode":
                    setDebugMode("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                case "logging_enabled":
                    setLoggingEnabled("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                case "cheat_pdf_enabled":
                    setCheatPdfEnabled("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                case "user_first_name":
                    setUserFirstName(val);
                    applied++;
                    break;
                case "user_last_name":
                    setUserLastName(val);
                    applied++;
                    break;
                case "user_email":
                    setUserEmail(val);
                    applied++;
                    break;
                case "user_avatar_seed":
                    try {
                        setUserAvatarSeed(Long.parseLong(val));
                        applied++;
                    } catch (NumberFormatException ignored) {
                    }
                    break;
                case "privacy_consent_accepted":
                    setPrivacyConsentAccepted("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                case "privacy_consent_timestamp":
                    try {
                        long ts = Long.parseLong(val);
                        if (ts > 0L && isPrivacyConsentAccepted()) {
                            prefs.edit().putLong(KEY_PRIVACY_CONSENT_AT, ts).apply();
                        }
                    } catch (NumberFormatException ignored) {
                    }
                    break;
                case "claude_privacy_consent_accepted":
                    setClaudePrivacyConsentAccepted("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                case "claude_privacy_consent_timestamp":
                    try {
                        long ts = Long.parseLong(val);
                        if (ts > 0L && isClaudePrivacyConsentAccepted()) {
                            prefs.edit().putLong(KEY_CLAUDE_PRIVACY_CONSENT_AT, ts).apply();
                        }
                    } catch (NumberFormatException ignored) {
                    }
                    break;
                case "diamdsync_server_url":
                    setDiamdSyncServer(val);
                    applied++;
                    break;
                case "diamdsync_email":
                case "diamdsync_username":
                    setDiamdSyncEmail(val);
                    applied++;
                    break;
                case "sync_gemini_api_key":
                    setSyncGeminiApiKeyEnabled("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                default:
                    break;
            }
        }

        // Applica il brand attivo solo dopo aver importato i brand personalizzati, aggiungendolo se mancante
        if (pendingActiveBrand != null) {
            if (!isDefaultBrand(pendingActiveBrand) && !containsIgnoreCase(getAllBrands(), pendingActiveBrand)) {
                addCustomBrand(pendingActiveBrand);
            }
            setBrand(pendingActiveBrand);
        }

        if (applied == 0) {
            throw new IllegalArgumentException("Nessuna impostazione valida trovata nel file .conf.");
        }
        return applied;
    }
}