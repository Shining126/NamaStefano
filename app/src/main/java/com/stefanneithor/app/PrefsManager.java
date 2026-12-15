package com.stefanneithor.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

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
    private static final String PREFS_NAME = "stefanneithor_prefs";

    // Chiavi delle SharedPreferences
    private static final String KEY_THEME = "app_theme";
    private static final String KEY_CUSTOM_COLOR = "custom_accent_color";
    private static final String KEY_BRAND = "active_brand";
    private static final String KEY_CUSTOM_BRANDS = "custom_brands_json";
    private static final String KEY_API_KEY = "gemini_api_key";
    private static final String KEY_UPDATE_URL = "update_server_url";
    private static final String KEY_AUTO_UPDATE = "auto_check_update";
    private static final String KEY_ONBOARDING_DONE = "onboarding_done";
    private static final String KEY_DEBUG_MODE = "debug_mode";
    private static final String KEY_LOGGING_ENABLED = "logging_enabled";
    private static final String KEY_CHEAT_PDF = "cheat_pdf_enabled";
    private static final String KEY_CHEAT_SYNC = "cheat_sync_enabled";
    private static final String KEY_USER_FIRST_NAME = "user_first_name";
    private static final String KEY_USER_LAST_NAME = "user_last_name";
    private static final String KEY_USER_AVATAR_COLOR = "user_avatar_color";
    private static final String KEY_PRIVACY_CONSENT = "privacy_consent_accepted";
    private static final String KEY_DIAMDSYNC_SERVER = "diamdsync_server_url";
    private static final String KEY_DIAMDSYNC_USER = "diamdsync_username";
    private static final String KEY_DIAMDSYNC_PASS = "diamdsync_password";
    private static final String KEY_DIAMDSYNC_TOKEN = "diamdsync_token";
    private static final String KEY_DIAMDSYNC_TOKEN_EXPIRES = "diamdsync_token_expires_at";
    private static final String KEY_DIAMDSYNC_LAST_REV = "diamdsync_last_revision";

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

    public PrefsManager(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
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

    /** Restituisce {@code true} se il cheat per sbloccare la configurazione server DiamondSync è attivo. */
    public boolean isCheatSyncEnabled() {
        return prefs.getBoolean(KEY_CHEAT_SYNC, false);
    }

    /** Attiva o disattiva il cheat che mostra la configurazione server DiamondSync nelle Impostazioni avanzate. */
    public void setCheatSyncEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_CHEAT_SYNC, enabled).apply();
    }

    /**
     * Indica se la funzione server DiamondSync (ancora in test) è visibile e attiva:
     * disattivata di default, sbloccabile dalla sezione Cheats oppure attivando la Modalità Debug.
     */
    public boolean isSyncFeatureEnabled() {
        return isDebugMode() || isCheatSyncEnabled();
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

    public void setUserLastName(String lastName) {
        prefs.edit().putString(KEY_USER_LAST_NAME, lastName != null ? lastName.trim() : "").apply();
    }

    /** Restituisce il nome completo dell'utente oppure un segnaposto se non ancora configurato. */
    public String getUserFullName() {
        String f = getUserFirstName();
        String l = getUserLastName();
        if (f.isEmpty() && l.isEmpty()) return "Profilo non configurato";
        if (f.isEmpty()) return l;
        if (l.isEmpty()) return f;
        return f + " " + l;
    }

    /**
     * Calcola le iniziali per l'avatar circolare usando SOLO la prima parola del nome
     * (ignorando eventuali secondi nomi) e la prima parola del cognome.
     */
    public String getUserInitials() {
        return computeInitials(getUserFirstName(), getUserLastName());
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

    public boolean isPrivacyConsentAccepted() {
        return prefs.getBoolean(KEY_PRIVACY_CONSENT, false);
    }

    public void setPrivacyConsentAccepted(boolean accepted) {
        prefs.edit().putBoolean(KEY_PRIVACY_CONSENT, accepted).apply();
    }

    /**
     * Indica se un utente che ha già completato un vecchio onboarding deve compilare
     * le nuove informazioni introdotte dalla v1.9.8 (consenso privacy Gemini, nome e cognome).
     */
    public boolean needsProfileOrPrivacyMigration() {
        return !isPrivacyConsentAccepted()
                || getUserFirstName().isEmpty()
                || getUserLastName().isEmpty();
    }

    // ==================== DIAMDSYNC (SALVATAGGIO LOCALE CREDENZIALI) ====================

    public String getDiamdSyncServer() {
        return prefs.getString(KEY_DIAMDSYNC_SERVER, "").trim();
    }

    public void setDiamdSyncServer(String url) {
        prefs.edit().putString(KEY_DIAMDSYNC_SERVER, url != null ? url.trim() : "").apply();
    }

    public String getDiamdSyncUsername() {
        return prefs.getString(KEY_DIAMDSYNC_USER, "").trim();
    }

    public void setDiamdSyncUsername(String username) {
        prefs.edit().putString(KEY_DIAMDSYNC_USER, username != null ? username.trim() : "").apply();
    }

    public String getDiamdSyncPassword() {
        return prefs.getString(KEY_DIAMDSYNC_PASS, "");
    }

    public void setDiamdSyncPassword(String password) {
        prefs.edit().putString(KEY_DIAMDSYNC_PASS, password != null ? password : "").apply();
    }

    public boolean hasDiamdSyncSaved() {
        return !getDiamdSyncServer().isEmpty() && !getDiamdSyncUsername().isEmpty();
    }

    public String getDiamdSyncToken() {
        return prefs.getString(KEY_DIAMDSYNC_TOKEN, "").trim();
    }

    public void setDiamdSyncToken(String token) {
        prefs.edit().putString(KEY_DIAMDSYNC_TOKEN, token != null ? token.trim() : "").apply();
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

    /** Restituisce {@code true} se è configurato un server DiamondSync con sessione Bearer attiva. */
    public boolean isDiamdSyncAuthenticated() {
        return !getDiamdSyncServer().isEmpty() && !getDiamdSyncToken().isEmpty();
    }

    /** Azzera il token Bearer, la scadenza e la revisione locale (usato su logout o cambio account). */
    public void clearDiamdSyncSession() {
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
        return prefs.getString(KEY_API_KEY, "").trim();
    }

    public void setApiKey(String apiKey) {
        prefs.edit().putString(KEY_API_KEY, apiKey != null ? apiKey.trim() : "").apply();
    }

    /**
     * Restituisce l'URL del manifest OTA salvato, oppure quello predefinito se vuoto.
     * Migra automaticamente eventuali vecchi URL salvati dalla repository precedente {@code StefanNeithor-updates}.
     */
    public String getUpdateUrl() {
        String saved = prefs.getString(KEY_UPDATE_URL, "").trim();
        if (saved.isEmpty()) {
            return DEFAULT_UPDATE_URL;
        }
        if (isLegacyUpdateUrl(saved)) {
            prefs.edit().putString(KEY_UPDATE_URL, DEFAULT_UPDATE_URL).apply();
            return DEFAULT_UPDATE_URL;
        }
        return saved;
    }

    /** Salva l'URL del manifest OTA, convertendo al nuovo URL se corrisponde alla vecchia repository. */
    public void setUpdateUrl(String url) {
        String clean = url != null ? url.trim() : "";
        if (isLegacyUpdateUrl(clean)) {
            clean = DEFAULT_UPDATE_URL;
        }
        prefs.edit().putString(KEY_UPDATE_URL, clean).apply();
    }

    private boolean isLegacyUpdateUrl(String url) {
        return url != null && url.toLowerCase(Locale.ROOT).contains(LEGACY_UPDATE_REPO);
    }

    public boolean isAutoCheckUpdate() {
        return prefs.getBoolean(KEY_AUTO_UPDATE, true);
    }

    public void setAutoCheckUpdate(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply();
    }

    /**
     * Genera un riepilogo testuale di tutte le preferenze per il pannello Debug,
     * mascherando parzialmente la Gemini API Key per sicurezza.
     */
    public String dumpRawPreferences() {
        String key = getApiKey();
        String maskedKey = key.isEmpty()
                ? "(vuota)"
                : (key.length() > 10
                ? key.substring(0, 6) + "..." + key.substring(key.length() - 4) + " (" + key.length() + " char)"
                : "*** (" + key.length() + " char)");

        StringBuilder sb = new StringBuilder();
        sb.append("onboarding_done = ").append(isOnboardingCompleted()).append("\n");
        sb.append("privacy_consent_accepted = ").append(isPrivacyConsentAccepted()).append("\n");
        sb.append("user_first_name = ").append(getUserFirstName()).append("\n");
        sb.append("user_last_name = ").append(getUserLastName()).append("\n");
        sb.append("user_avatar_color = ").append(getUserAvatarColor()).append("\n");
        sb.append("debug_mode = ").append(isDebugMode()).append("\n");
        sb.append("logging_enabled = ").append(isLoggingEnabled()).append("\n");
        sb.append("cheat_pdf_enabled = ").append(isCheatPdfEnabled()).append("\n");
        sb.append("cheat_sync_enabled = ").append(isCheatSyncEnabled()).append("\n");
        sb.append("app_theme = ").append(getTheme()).append("\n");
        sb.append("custom_accent_color = ").append(getCustomColor()).append("\n");
        sb.append("active_brand = ").append(getBrand()).append("\n");
        sb.append("custom_brands_json = ").append(prefs.getString(KEY_CUSTOM_BRANDS, "[]")).append("\n");
        sb.append("gemini_api_key = ").append(maskedKey).append("\n");
        sb.append("diamdsync_server_url = ").append(getDiamdSyncServer()).append("\n");
        sb.append("diamdsync_username = ").append(getDiamdSyncUsername()).append("\n");
        sb.append("diamdsync_password = ").append(getDiamdSyncPassword().isEmpty() ? "(vuota)" : "***").append("\n");
        sb.append("diamdsync_token = ").append(getDiamdSyncToken().isEmpty() ? "(vuoto)" : "(presente)").append("\n");
        sb.append("diamdsync_last_revision = ").append(getDiamdSyncLastRevision()).append("\n");
        sb.append("update_server_url = ").append(getUpdateUrl()).append("\n");
        sb.append("auto_check_update = ").append(isAutoCheckUpdate()).append("\n");
        return sb.toString();
    }

    // ==================== EXPORT / IMPORT CONFIGURAZIONE (.conf) ====================

    /**
     * Serializza tutte le impostazioni correnti in formato chiave=valore (.conf)
     * pronto per il backup o il trasferimento su un altro dispositivo.
     */
    public String exportConfString() {
        StringBuilder sb = new StringBuilder();
        sb.append("# Diamond Stock IA - Configurazione esportata (.conf)\n");
        sb.append("# Attenzione: questo file contiene la tua Gemini API Key, conservalo in luogo sicuro.\n\n");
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
        sb.append("gemini_api_key=").append(getApiKey()).append("\n");
        sb.append("update_server_url=").append(getUpdateUrl()).append("\n");
        sb.append("auto_check_update=").append(isAutoCheckUpdate()).append("\n");
        sb.append("debug_mode=").append(isDebugMode()).append("\n");
        sb.append("logging_enabled=").append(isLoggingEnabled()).append("\n");
        sb.append("cheat_pdf_enabled=").append(isCheatPdfEnabled()).append("\n");
        sb.append("cheat_sync_enabled=").append(isCheatSyncEnabled()).append("\n");
        sb.append("user_first_name=").append(getUserFirstName()).append("\n");
        sb.append("user_last_name=").append(getUserLastName()).append("\n");
        sb.append("privacy_consent_accepted=").append(isPrivacyConsentAccepted()).append("\n");
        sb.append("diamdsync_server_url=").append(getDiamdSyncServer()).append("\n");
        sb.append("diamdsync_username=").append(getDiamdSyncUsername()).append("\n");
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
                case "gemini_api_key":
                    setApiKey(val);
                    applied++;
                    break;
                case "update_server_url":
                    setUpdateUrl(val);
                    applied++;
                    break;
                case "auto_check_update":
                    setAutoCheckUpdate("true".equalsIgnoreCase(val) || "1".equals(val));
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
                case "cheat_sync_enabled":
                    setCheatSyncEnabled("true".equalsIgnoreCase(val) || "1".equals(val));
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
                case "privacy_consent_accepted":
                    setPrivacyConsentAccepted("true".equalsIgnoreCase(val) || "1".equals(val));
                    applied++;
                    break;
                case "diamdsync_server_url":
                    setDiamdSyncServer(val);
                    applied++;
                    break;
                case "diamdsync_username":
                    setDiamdSyncUsername(val);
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