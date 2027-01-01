package com.namastefano.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Archivio segreti dedicato basato su **Android Keystore (AES-256-GCM)** senza dipendenze esterne.
 * <p>
 * Proprietà di sicurezza:
 * <ul>
 *   <li>Chiave AES-256 non esportabile custodita nel Keystore di sistema;</li>
 *   <li>IV casuale nuovo ad ogni scrittura generato dal cifrario GCM ({@code v1:base64(iv):base64(ct)});</li>
 *   <li>Autenticazione GCM: qualsiasi alterazione del testo cifrato fa fallire la decifratura
 *       e restituisce stringa vuota (fail-closed);</li>
 *   <li>Nessun ripiego silenzioso in chiaro su disco: se il Keystore non è disponibile il segreto
 *       resta solo in memoria per la sessione corrente e viene segnalato al chiamante;</li>
 *   <li>Elenco unico e centralizzato di tutte le chiavi segrete dell'app, usato sia per la
 *       migrazione dai vecchi valori in chiaro sia per "Cancella tutto".</li>
 * </ul>
 */
public class SecretStore {

    public static final String KEY_GEMINI_API_KEY = "gemini_api_key";
    public static final String KEY_CLAUDE_API_KEY = "claude_api_key";
    public static final String KEY_SYNC_PASSWORD = "diamdsync_password";
    public static final String KEY_SYNC_TOKEN = "diamdsync_token";

    /** Elenco unico di tutte le chiavi segrete gestite dall'applicazione. */
    public static final List<String> ALL_SECRET_KEYS = Collections.unmodifiableList(Arrays.asList(
            KEY_GEMINI_API_KEY,
            KEY_CLAUDE_API_KEY,
            KEY_SYNC_PASSWORD,
            KEY_SYNC_TOKEN
    ));

    private static final String ENCRYPTED_PREFS_NAME = "namastefano_secrets_enc";
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "namastefano_secret_aes_gcm_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String FORMAT_PREFIX = "v1:";
    private static final int GCM_TAG_BITS = 128;

    /** Confine crittografico sostituibile nei test JVM senza dipendere da Android Keystore. */
    interface CryptoBackend {
        String encrypt(String plaintext) throws Exception;
        String decrypt(String encoded) throws Exception;
    }

    /** Confine di persistenza chiave/valore sostituibile nei test JVM. */
    interface StorageBackend {
        String getString(String key);
        boolean putString(String key, String value);
        boolean remove(String key);
        boolean clearAll();
    }

    private final StorageBackend storage;
    private final CryptoBackend crypto;
    private final Map<String, String> memoryOnlySecrets = new ConcurrentHashMap<>();
    private volatile boolean lastWriteUsedMemoryFallback = false;

    public SecretStore(Context context) {
        SharedPreferences encPrefs = context.getApplicationContext()
                .getSharedPreferences(ENCRYPTED_PREFS_NAME, Context.MODE_PRIVATE);
        this.storage = new SharedPrefsStorage(encPrefs);
        this.crypto = new AndroidKeystoreCrypto();
    }

    /** Costruttore package-private dedicato ai test di unità JVM. */
    SecretStore(StorageBackend storage, CryptoBackend crypto) {
        this.storage = storage;
        this.crypto = crypto;
    }

    /** Restituisce {@code true} se l'ultimo salvataggio non è potuto finire nel Keystore ed è rimasto solo in RAM. */
    public boolean isLastWriteMemoryOnly() {
        return lastWriteUsedMemoryFallback;
    }

    /**
     * Salva un segreto cifrandolo con AES-256-GCM.
     *
     * @return {@code true} se salvato cifrato su disco (o rimosso se vuoto),
     *         {@code false} se il Keystore ha fallito (in tal caso il valore resta solo in memoria
     *         e NON viene mai scritto in chiaro su disco).
     */
    public boolean putSecret(String key, String value) {
        if (key == null || key.isEmpty()) return false;
        String clean = value != null ? value.trim() : "";
        if (clean.isEmpty()) {
            memoryOnlySecrets.remove(key);
            lastWriteUsedMemoryFallback = false;
            return storage.remove(key);
        }
        try {
            String encrypted = crypto.encrypt(clean);
            boolean ok = storage.putString(key, encrypted);
            if (!ok) {
                memoryOnlySecrets.put(key, clean);
                lastWriteUsedMemoryFallback = true;
                return false;
            }
            memoryOnlySecrets.remove(key);
            lastWriteUsedMemoryFallback = false;
            return true;
        } catch (Throwable t) {
            // Mai scrivere in chiaro su disco in silenzio: tieni solo in RAM per la sessione corrente
            memoryOnlySecrets.put(key, clean);
            lastWriteUsedMemoryFallback = true;
            AppLogger.w("SECRETS", "Archivio sicuro non disponibile per " + key + ": tenuto solo in memoria");
            return false;
        }
    }

    /**
     * Legge e decifra un segreto dall'archivio sicuro (o dalla cache in memoria se il Keystore non era disponibile).
     * Se la decifratura fallisce (dato alterato o chiave invalidata), restituisce stringa vuota.
     */
    public String getSecret(String key) {
        if (key == null || key.isEmpty()) return "";
        String mem = memoryOnlySecrets.get(key);
        if (mem != null) {
            return mem;
        }
        String encoded = storage.getString(key);
        if (encoded == null || encoded.isEmpty()) {
            return "";
        }
        try {
            String plain = crypto.decrypt(encoded);
            return plain != null ? plain.trim() : "";
        } catch (Throwable t) {
            AppLogger.w("SECRETS", "Decifratura fallita per " + key + ": trattato come assente");
            return "";
        }
    }

    /** Elimina un singolo segreto sia da disco cifrato sia dalla memoria. */
    public void removeSecret(String key) {
        if (key == null || key.isEmpty()) return;
        memoryOnlySecrets.remove(key);
        storage.remove(key);
    }

    /** Cancella tutti i segreti noti sia dall'archivio cifrato sia dalla memoria volatile. */
    public void clearAll() {
        memoryOnlySecrets.clear();
        lastWriteUsedMemoryFallback = false;
        for (String key : ALL_SECRET_KEYS) {
            storage.remove(key);
        }
        storage.clearAll();
    }

    /**
     * Migra in modo sicuro eventuali segreti salvati in chiaro nelle vecchie SharedPreferences:
     * legge il vecchio valore, lo scrive cifrato, **verifica** la lettura cifrata e solo dopo
     * rimuove il vecchio campo in chiaro.
     */
    public void migrateFromPlaintextPrefs(SharedPreferences legacyPrefs) {
        if (legacyPrefs == null) return;
        migrateFromPlaintextStorage(new SharedPrefsStorage(legacyPrefs));
    }

    /** Overload package-private per testare la migrazione su JVM. */
    void migrateFromPlaintextStorage(StorageBackend legacyStorage) {
        if (legacyStorage == null) return;
        for (String key : ALL_SECRET_KEYS) {
            String oldVal = legacyStorage.getString(key);
            if (oldVal == null) continue;
            String trimmed = oldVal.trim();
            if (trimmed.isEmpty()) {
                legacyStorage.remove(key);
                continue;
            }
            // Se esiste già un valore cifrato valido, rimuovi semplicemente la copia legacy in chiaro
            String alreadyEncrypted = getSecret(key);
            if (!alreadyEncrypted.isEmpty()) {
                legacyStorage.remove(key);
                continue;
            }
            boolean written = putSecret(key, trimmed);
            if (written && trimmed.equals(getSecret(key))) {
                legacyStorage.remove(key);
            }
        }
    }

    /**
     * Maschera un segreto per la visualizzazione a schermo o in diagnostica, mostrando al massimo
     * gli ultimi 4 caratteri (mai il prefisso né il segreto completo).
     */
    public static String maskForDisplay(String secret) {
        if (secret == null || secret.trim().isEmpty()) {
            return "(non configurata)";
        }
        String clean = secret.trim();
        if (clean.length() <= 4) {
            return "••••";
        }
        return "••••••••" + clean.substring(clean.length() - 4);
    }

    // ==================== IMPLEMENTAZIONE ANDROID KEYSTORE ====================

    private static final class SharedPrefsStorage implements StorageBackend {
        private final SharedPreferences prefs;

        SharedPrefsStorage(SharedPreferences prefs) {
            this.prefs = prefs;
        }

        @Override
        public String getString(String key) {
            return prefs.contains(key) ? prefs.getString(key, null) : null;
        }

        @Override
        public boolean putString(String key, String value) {
            return prefs.edit().putString(key, value).commit();
        }

        @Override
        public boolean remove(String key) {
            return prefs.edit().remove(key).commit();
        }

        @Override
        public boolean clearAll() {
            return prefs.edit().clear().commit();
        }
    }

    private static final class AndroidKeystoreCrypto implements CryptoBackend {

        private synchronized SecretKey getOrCreateKey() throws Exception {
            KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) {
                KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
                if (entry instanceof KeyStore.SecretKeyEntry) {
                    return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
                }
            }
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build();
            kg.init(spec);
            return kg.generateKey();
        }

        @Override
        public String encrypt(String plaintext) throws Exception {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return FORMAT_PREFIX
                    + Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":"
                    + Base64.encodeToString(ct, Base64.NO_WRAP);
        }

        @Override
        public String decrypt(String encoded) throws Exception {
            if (encoded == null || !encoded.startsWith(FORMAT_PREFIX)) {
                throw new IllegalArgumentException("Formato segreto non riconosciuto");
            }
            String payload = encoded.substring(FORMAT_PREFIX.length());
            int sep = payload.indexOf(':');
            if (sep <= 0 || sep >= payload.length() - 1) {
                throw new IllegalArgumentException("Payload cifrato incompleto");
            }
            byte[] iv = Base64.decode(payload.substring(0, sep), Base64.NO_WRAP);
            byte[] ct = Base64.decode(payload.substring(sep + 1), Base64.NO_WRAP);
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plain = cipher.doFinal(ct);
            return new String(plain, StandardCharsets.UTF_8);
        }
    }
}
