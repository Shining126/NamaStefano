package com.namastefano.app;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Suite di test automatici JVM dedicati ai requisiti di sicurezza (Sez. 17.3)
 * e alla logica core dell'applicazione.
 */
public class SecurityAndCoreUnitTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    // ==================== HELPER DI TEST PER SECRETSTORE ====================

    private static final class InMemoryStorage implements SecretStore.StorageBackend {
        final Map<String, String> map = new HashMap<>();

        @Override
        public String getString(String key) {
            return map.get(key);
        }

        @Override
        public boolean putString(String key, String value) {
            map.put(key, value);
            return true;
        }

        @Override
        public boolean remove(String key) {
            map.remove(key);
            return true;
        }

        @Override
        public boolean clearAll() {
            map.clear();
            return true;
        }
    }

    /** Backend AES-256-GCM standard Java 17 con IV casuale a 12 byte per ogni cifratura. */
    private static final class AesGcmJvmCrypto implements SecretStore.CryptoBackend {
        private final SecretKey key;
        private final SecureRandom rng = new SecureRandom();

        AesGcmJvmCrypto() throws Exception {
            KeyGenerator kg = KeyGenerator.getInstance("AES");
            kg.init(256);
            this.key = kg.generateKey();
        }

        @Override
        public String encrypt(String plaintext) throws Exception {
            byte[] iv = new byte[12];
            rng.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return "v1:" + Base64.getEncoder().encodeToString(iv) + ":"
                    + Base64.getEncoder().encodeToString(ct);
        }

        @Override
        public String decrypt(String encoded) throws Exception {
            if (!encoded.startsWith("v1:")) throw new IllegalArgumentException("bad prefix");
            String body = encoded.substring(3);
            int sep = body.indexOf(':');
            byte[] iv = Base64.getDecoder().decode(body.substring(0, sep));
            byte[] ct = Base64.getDecoder().decode(body.substring(sep + 1));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        }
    }

    private static final class FailingCrypto implements SecretStore.CryptoBackend {
        @Override
        public String encrypt(String plaintext) {
            throw new RuntimeException("Simulated Android Keystore failure");
        }

        @Override
        public String decrypt(String encoded) {
            throw new RuntimeException("Simulated Android Keystore failure");
        }
    }

    // ==================== 1. SEGRETI & KEYSTORE (SEZ. 3) ====================

    @Test
    public void secretStore_encryptsWithFreshIv_andDetectsTampering() throws Exception {
        InMemoryStorage storage = new InMemoryStorage();
        SecretStore store = new SecretStore(storage, new AesGcmJvmCrypto());

        String secret = "AIzaSyTestSecretKey_1234567890ABCDEF";
        assertTrue(store.putSecret(SecretStore.KEY_GEMINI_API_KEY, secret));
        String firstCipher = storage.getString(SecretStore.KEY_GEMINI_API_KEY);
        assertFalse("Il segreto non deve mai stare in chiaro nello storage", firstCipher.contains("AIzaSy"));
        assertEquals(secret, store.getSecret(SecretStore.KEY_GEMINI_API_KEY));

        // Una seconda scrittura deve produrre un IV e un testo cifrato differenti
        assertTrue(store.putSecret(SecretStore.KEY_GEMINI_API_KEY, secret));
        String secondCipher = storage.getString(SecretStore.KEY_GEMINI_API_KEY);
        assertNotEquals(firstCipher, secondCipher);

        // Alterazione del testo cifrato -> autenticazione GCM fallisce -> trattato come assente (fail-closed)
        String tampered = secondCipher.substring(0, secondCipher.length() - 2) + "AA";
        storage.putString(SecretStore.KEY_GEMINI_API_KEY, tampered);
        assertEquals("", store.getSecret(SecretStore.KEY_GEMINI_API_KEY));
    }

    @Test
    public void secretStore_whenKeystoreFails_neverWritesPlaintextToDisk() {
        InMemoryStorage storage = new InMemoryStorage();
        SecretStore store = new SecretStore(storage, new FailingCrypto());

        String secret = "AIzaSyShouldNeverBePlaintext123456789";
        assertFalse(store.putSecret(SecretStore.KEY_GEMINI_API_KEY, secret));
        assertTrue(store.isLastWriteMemoryOnly());
        assertNull("Nessun valore deve finire in chiaro su disco", storage.getString(SecretStore.KEY_GEMINI_API_KEY));
        assertEquals(secret, store.getSecret(SecretStore.KEY_GEMINI_API_KEY));

        store.clearAll();
        assertEquals("", store.getSecret(SecretStore.KEY_GEMINI_API_KEY));
    }

    @Test
    public void secretStore_migratesLegacyPlaintext_andWipesOldPlaceOnlyAfterVerify() throws Exception {
        InMemoryStorage encStorage = new InMemoryStorage();
        InMemoryStorage legacyStorage = new InMemoryStorage();
        legacyStorage.putString(SecretStore.KEY_GEMINI_API_KEY, "AIzaSyLegacyKey9999888877776666");
        legacyStorage.putString(SecretStore.KEY_SYNC_TOKEN, "eyJhbGciOiJIUzI1NiJ9.legacy");

        SecretStore store = new SecretStore(encStorage, new AesGcmJvmCrypto());
        store.migrateFromPlaintextStorage(legacyStorage);

        assertEquals("AIzaSyLegacyKey9999888877776666", store.getSecret(SecretStore.KEY_GEMINI_API_KEY));
        assertEquals("eyJhbGciOiJIUzI1NiJ9.legacy", store.getSecret(SecretStore.KEY_SYNC_TOKEN));
        assertNull("Il vecchio campo in chiaro deve essere rimosso", legacyStorage.getString(SecretStore.KEY_GEMINI_API_KEY));
        assertNull("Il vecchio token in chiaro deve essere rimosso", legacyStorage.getString(SecretStore.KEY_SYNC_TOKEN));
        assertFalse(encStorage.getString(SecretStore.KEY_GEMINI_API_KEY).contains("AIzaSy"));
    }

    @Test
    public void secretStore_maskForDisplay_showsAtMostLast4Chars() {
        assertEquals("(non configurata)", SecretStore.maskForDisplay(""));
        assertEquals("••••", SecretStore.maskForDisplay("abcd"));
        String masked = SecretStore.maskForDisplay("AIzaSyTestSecretKey_1234567890WXYZ");
        assertTrue(masked.endsWith("WXYZ"));
        assertFalse(masked.contains("AIza"));
        assertFalse(masked.contains("TestSecret"));
    }

    // ==================== 2. LOG & REDAZIONE SEGRETI (SEZ. 12) ====================

    @Test
    public void appLogger_redactsAllSecretsAndStripsNewlines() {
        String raw = "Errore su x-goog-api-key: AIzaSyDemoSecretKey1234567890abcdef\n"
                + "x-api-key: sk-ant-api03-DemoClaudeSecretKey9876543210abcdef\n"
                + "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.tokenpayload\r\n"
                + "email=mario.rossi@example.com password=SuperSecret123";

        String sanitized = AppLogger.sanitizeLogLine(raw);
        assertFalse("Chiave Gemini non oscurata", sanitized.contains("AIzaSy"));
        assertFalse("Chiave Claude non oscurata", sanitized.contains("sk-ant-"));
        assertFalse("Bearer token non oscurato", sanitized.contains("eyJhbGci"));
        assertFalse("Email non oscurata", sanitized.contains("mario.rossi@example.com"));
        assertFalse("Password non oscurata", sanitized.contains("SuperSecret123"));
        assertFalse("CR/LF non rimossi (log injection)", sanitized.contains("\n") || sanitized.contains("\r"));
    }

    @Test
    public void secretStore_handlesClaudeKeyAndWipesOnClearAll() throws Exception {
        assertTrue(SecretStore.ALL_SECRET_KEYS.contains(SecretStore.KEY_CLAUDE_API_KEY));
        InMemoryStorage storage = new InMemoryStorage();
        SecretStore store = new SecretStore(storage, new AesGcmJvmCrypto());

        String claudeKey = "sk-ant-api03-TestClaudeKey1234567890ABCD";
        assertTrue(store.putSecret(SecretStore.KEY_CLAUDE_API_KEY, claudeKey));
        assertFalse(storage.getString(SecretStore.KEY_CLAUDE_API_KEY).contains("sk-ant-"));
        assertEquals(claudeKey, store.getSecret(SecretStore.KEY_CLAUDE_API_KEY));

        store.clearAll();
        assertEquals("", store.getSecret(SecretStore.KEY_CLAUDE_API_KEY));
    }

    // ==================== 3. RETE, LINK ESTERNI & OTA ALLOWLIST (SEZ. 7, 10) ====================

    @Test
    public void appUpdater_allowlist_blocksHttpLookalikeHostsAndOtherRepos() {
        // Ammessi
        assertTrue(AppUpdater.isAllowedUpdateUrl(PrefsManager.DEFAULT_UPDATE_URL));
        assertTrue(AppUpdater.isAllowedUpdateUrl(
                "https://api.github.com/repos/Shining126/NamaStefano/releases/latest"));
        assertTrue(AppUpdater.isAllowedApkDownloadUrl(
                "https://github.com/Shining126/NamaStefano/releases/download/v2.1.0/NamaStefano2.1.0.apk"));
        assertTrue(AppUpdater.isAllowedApkDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-2e65be/abc/NamaStefano2.1.0.apk"));

        // Rifiutati (HTTP, host simili, altri progetti, credenziali inline, traversal)
        assertFalse(AppUpdater.isAllowedUpdateUrl(
                "http://raw.githubusercontent.com/Shining126/NamaStefano/refs/heads/main/version.json"));
        assertFalse(AppUpdater.isAllowedUpdateUrl(
                "https://github.com.evil.com/Shining126/NamaStefano/version.json"));
        assertFalse(AppUpdater.isAllowedUpdateUrl(
                "https://raw.githubusercontent.com/Attacker/OtherRepo/main/version.json"));
        assertFalse(AppUpdater.isAllowedUpdateUrl(
                "https://user:pass@raw.githubusercontent.com/Shining126/NamaStefano/main/version.json"));
        assertFalse(AppUpdater.isAllowedApkDownloadUrl(
                "https://evil.example.com/NamaStefano2.1.0.apk"));
        assertFalse(AppUpdater.isAllowedApkDownloadUrl(
                "http://github.com/Shining126/NamaStefano/releases/download/v2.1.0/NamaStefano2.1.0.apk"));
        assertFalse(AppUpdater.isAllowedApkDownloadUrl(
                "https://github.com/OtherUser/NamaStefano/releases/download/v2.1.0/NamaStefano2.1.0.apk"));
    }

    @Test
    public void appUpdater_sha256AndSemVerVerification() throws Exception {
        byte[] content = "fake-signed-apk-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b & 0xFF));

        assertTrue(AppUpdater.verifySha256(digest, hex.toString() + "  NamaStefano2.1.0.apk"));
        String wrongHex = (hex.charAt(0) == 'a' ? "b" : "a") + hex.substring(1);
        assertFalse(AppUpdater.verifySha256(digest, wrongHex));
        assertFalse(AppUpdater.verifySha256(digest, "not-a-sha256"));

        assertTrue(AppUpdater.compareSemVer("2.10.0", "2.9.0") > 0);
        assertEquals(0, AppUpdater.compareSemVer("2.1.0", "2.1.0"));
        assertTrue(AppUpdater.compareSemVer("2.0.5", "2.1.0") < 0);
    }

    @Test
    public void appUpdater_sha256SumsParsingAndUrlDerivation() {
        String apkUrl = "https://github.com/Shining126/NamaStefano/releases/download/v2.1.0/NamaStefano2.1.0.apk";
        assertEquals(
                "https://github.com/Shining126/NamaStefano/releases/download/v2.1.0/SHA256SUMS.txt",
                AppUpdater.deriveSha256SumsUrl(apkUrl));
        assertEquals("NamaStefano2.1.0.apk", AppUpdater.extractFilenameFromUrl(apkUrl));
        assertEquals("", AppUpdater.deriveSha256SumsUrl("https://evil.example.com/NamaStefano2.1.0.apk"));

        String hashA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String hashB = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        String multiLineSums = "# Release checksums\n"
                + hashA + "  other-artifact.zip\n"
                + hashB + " *./NamaStefano2.1.0.apk\n";

        assertEquals(hashB, AppUpdater.parseSha256ForAsset(multiLineSums, "NamaStefano2.1.0.apk"));
        assertEquals(hashA, AppUpdater.parseSha256ForAsset(multiLineSums, "other-artifact.zip"));
        assertEquals("", AppUpdater.parseSha256ForAsset(multiLineSums, "MissingFile.apk"));
        assertEquals("", AppUpdater.parseSha256ForAsset(hashA + "  OtherFile.apk\n", "NamaStefano2.1.0.apk"));
        assertEquals(hashB, AppUpdater.parseSha256ForAsset(hashB + "\n", "NamaStefano2.1.0.apk"));
    }

    @Test
    public void appLogger_isolatesGeminiAndClaudeDumps() {
        AppLogger.clearLogs();
        AppLogger.setLastAiDump(PrefsManager.AI_PROVIDER_GEMINI,
                "Provider: Google Gemini | Model: gemini-3.8-flash",
                "{\"key\":\"AIzaSySecretGeminiKeyValue1234567890\"}");
        AppLogger.setLastAiDump(PrefsManager.AI_PROVIDER_CLAUDE,
                "Provider: Anthropic Claude | Model: claude-sonnet-5-6",
                "{\"x-api-key\":\"sk-ant-api03-SecretClaudeKeyValue1234567890\"}");

        String gemDump = AppLogger.getLastAiDump(PrefsManager.AI_PROVIDER_GEMINI);
        String claudeDump = AppLogger.getLastAiDump(PrefsManager.AI_PROVIDER_CLAUDE);

        assertTrue(gemDump.contains("Google Gemini"));
        assertFalse(gemDump.contains("AIzaSySecretGeminiKeyValue1234567890"));
        assertTrue(claudeDump.contains("Anthropic Claude"));
        assertFalse(claudeDump.contains("sk-ant-api03-SecretClaudeKeyValue1234567890"));
    }

    @Test
    public void externalLinksAndSyncUrlValidation() {
        assertTrue(UiKit.isSafeExternalHttpsUrl("https://aistudio.google.com/api-keys"));
        assertTrue(UiKit.isSafeExternalHttpsUrl("https://console.anthropic.com/settings/keys"));
        assertFalse(UiKit.isSafeExternalHttpsUrl("http://aistudio.google.com/api-keys"));
        assertFalse(UiKit.isSafeExternalHttpsUrl("file:///etc/passwd"));
        assertFalse(UiKit.isSafeExternalHttpsUrl("javascript:alert(1)"));
        assertFalse(UiKit.isSafeExternalHttpsUrl("intent://scan/#Intent;end"));

        // Sync URL: HTTPS pubblico OK, HTTP privato LAN OK, HTTP pubblico / userinfo / file rifiutati
        DiamondSyncClient.validateServerUrl("https://sync.example.com");
        DiamondSyncClient.validateServerUrl("http://192.168.1.25:8000");
        DiamondSyncClient.validateServerUrl("http://172.16.0.5:8000");
        DiamondSyncClient.validateServerUrl("http://100.64.1.2:8000");
        DiamondSyncClient.validateServerUrl("http://localhost:8000");
        DiamondSyncClient.validateServerUrl("http://homeserver.local:8000");

        String[] badUrls = {
                "http://sync.example.com",
                "https://user:pass@sync.example.com",
                "file:///data/data/com.namastefano.app",
                "ftp://192.168.1.10"
        };
        for (String bad : badUrls) {
            try {
                DiamondSyncClient.validateServerUrl(bad);
                fail("Avrebbe dovuto rifiutare l'URL: " + bad);
            } catch (IllegalArgumentException expected) {
                // OK
            }
        }
    }

    // ==================== 4. ZIP-BOMB, PATH TRAVERSAL & STREAM LIMIT (SEZ. 8.2) ====================

    @Test
    public void backupZip_rejectsPathTraversalAndZipBomb() throws Exception {
        assertFalse(BackupZipHelper.isSafeZipEntryName("../config.conf"));
        assertFalse(BackupZipHelper.isSafeZipEntryName("dir/../../evil.conf"));
        assertFalse(BackupZipHelper.isSafeZipEntryName("/etc/passwd"));
        assertFalse(BackupZipHelper.isSafeZipEntryName("\\windows\\system32"));
        assertFalse(BackupZipHelper.isSafeZipEntryName("C:/evil.conf"));
        assertFalse(BackupZipHelper.isSafeZipEntryName("config\0.conf"));
        assertTrue(BackupZipHelper.isSafeZipEntryName("config.conf"));
        assertTrue(BackupZipHelper.isSafeZipEntryName("backup/stock.xlsx"));

        // Costruisci un archivio ZIP con percorso "../config.conf"
        ByteArrayOutputStream travZip = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(travZip)) {
            zos.putNextEntry(new ZipEntry("../config.conf"));
            zos.write("app_theme=dark\n".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        try {
            BackupZipHelper.extractValidatedZip(new ByteArrayInputStream(travZip.toByteArray()));
            fail("Doveva bloccare il path traversal nello ZIP");
        } catch (SecurityException expected) {
            // OK
        }

        // Costruisci una mini ZIP-bomb (pochi KB compressi -> >20 MB decompressi per singola entry .conf)
        ByteArrayOutputStream bombZip = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bombZip)) {
            zos.putNextEntry(new ZipEntry("config.conf"));
            byte[] zeros = new byte[64 * 1024];
            for (int i = 0; i < 350; i++) { // 22.4 MB decompressi > 20 MB MAX_ENTRY_BYTES
                zos.write(zeros);
            }
            zos.closeEntry();
        }
        try {
            BackupZipHelper.extractValidatedZip(new ByteArrayInputStream(bombZip.toByteArray()));
            fail("Doveva bloccare la ZIP-bomb senza esaurire la memoria");
        } catch (SecurityException expected) {
            // OK
        }
    }

    @Test
    public void mediaHelper_readStreamBounded_stopsAtLimit() throws Exception {
        byte[] small = new byte[512];
        assertEquals(512, MediaHelper.readStreamBounded(new ByteArrayInputStream(small), 1024).length);

        byte[] large = new byte[2048];
        try {
            MediaHelper.readStreamBounded(new ByteArrayInputStream(large), 1024);
            fail("Doveva interrompere lo stream oltre il limite");
        } catch (IllegalArgumentException expected) {
            // OK
        }
    }

    // ==================== 5. FORMULA INJECTION IN EXPORT CSV/XLSX (SEZ. 8.4) ====================

    @Test
    public void exportHelper_neutralizesFormulaInjectionInCsvAndXlsx() throws Exception {
        List<StockItem> items = Arrays.asList(
                new StockItem(1, "=CMD|' /C calc'!A0", "+ModelX", "-128GB", "@Black", 3),
                new StockItem(2, "SKU-001", "Normal;\"Phone\"", "256GB", "Blue", 5)
        );

        ByteArrayOutputStream csvOut = new ByteArrayOutputStream();
        ExportHelper.exportCsv(csvOut, items);
        String csv = new String(csvOut.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(csv.contains("'=CMD|' /C calc'!A0"));
        assertTrue(csv.contains("'+ModelX"));
        assertTrue(csv.contains("'-128GB"));
        assertTrue(csv.contains("'@Black"));
        assertTrue(csv.contains("\"Normal;\"\"Phone\"\"\""));

        ByteArrayOutputStream xlsxOut = new ByteArrayOutputStream();
        ExportHelper.exportXlsx(xlsxOut, items);
        StringBuilder xmlAll = new StringBuilder();
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                new ByteArrayInputStream(xlsxOut.toByteArray()))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                if ("xl/worksheets/sheet1.xml".equals(e.getName())) {
                    byte[] b = MediaHelper.readStreamBounded(zis, 1024 * 1024);
                    xmlAll.append(new String(b, StandardCharsets.UTF_8));
                }
                zis.closeEntry();
            }
        }
        String sheetXml = xmlAll.toString();
        assertTrue("Formula XLSX non neutralizzata", sheetXml.contains("&apos;=CMD|"));
        assertTrue("Formula + XLSX non neutralizzata", sheetXml.contains("&apos;+ModelX"));
    }

    // ==================== 6. GEMINI PRIVACY CONSENT & PARSER DIFENSIVO (SEZ. 8.6, 13) ====================

    @Test
    public void geminiClient_blocksWhenConsentNotGiven_andSanitizesOutput() throws Exception {
        try {
            GeminiClient.analyzeDocument(
                    "dummy".getBytes(StandardCharsets.UTF_8),
                    "image/jpeg",
                    "AIzaSyDummyKey12345678901234567890",
                    "Google",
                    false);
            fail("Senza consenso privacy nessuna richiesta deve partire");
        } catch (IllegalStateException expected) {
            // OK
        }

        String fakeApiResp = "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":"
                + "\"```json\\n["
                + "{\\\"codice_prodotto\\\":\\\"SKU1\\\",\\\"nome_telefono\\\":\\\"Model A\\\",\\\"memoria\\\":\\\"256GB\\\",\\\"colore\\\":\\\"Black\\\",\\\"quantita\\\":4},"
                + "{\\\"codice_prodotto\\\":\\\"SKU2\\\",\\\"nome_telefono\\\":\\\"Model B\\\",\\\"memoria\\\":\\\"128GB\\\",\\\"colore\\\":\\\"Blue\\\",\\\"quantita\\\":\\\"1-\\\"},"
                + "{\\\"codice_prodotto\\\":\\\"SKU3\\\",\\\"nome_telefono\\\":\\\"Model C\\\",\\\"memoria\\\":\\\"512GB\\\",\\\"colore\\\":\\\"White\\\",\\\"quantita\\\":999999999}"
                + "]\\n```\""
                + "}]}}]}";

        GeminiClient.AnalysisResult parsed = GeminiClient.parseItemsFromResponse(fakeApiResp);
        assertEquals(2, parsed.items.size());
        assertEquals(1, parsed.ignoredNegativeCount);
        assertEquals(Integer.valueOf(4), parsed.items.get(0).quantita);
        assertNull("Quantità fuori scala deve diventare null", parsed.items.get(1).quantita);

        assertEquals(5000L, GeminiClient.computeRetryDelayMs("5", 1));
        assertEquals(10000L, GeminiClient.computeRetryDelayMs("999", 1));
    }

    @Test
    public void claudeClient_blocksWithoutConsent_buildsMultimodalPayload_andParsesResponse() throws Exception {
        try {
            ClaudeClient.analyzeDocument(
                    "dummy".getBytes(StandardCharsets.UTF_8),
                    "image/jpeg",
                    "sk-ant-api03-DummyClaudeKey1234567890123456",
                    "Google",
                    false);
            fail("Senza consenso privacy Claude nessuna richiesta deve partire");
        } catch (IllegalStateException expected) {
            // OK
        }

        org.json.JSONObject imgReq = ClaudeClient.buildRequestBody(
                "claude-sonnet-5-6", "AAAA", "image/jpeg", "Google");
        org.json.JSONArray imgContent = imgReq.getJSONArray("messages")
                .getJSONObject(0).getJSONArray("content");
        assertEquals("image", imgContent.getJSONObject(0).getString("type"));

        org.json.JSONObject pdfReq = ClaudeClient.buildRequestBody(
                "claude-sonnet-5-6", "AAAA", "application/pdf", "Google");
        org.json.JSONArray pdfContent = pdfReq.getJSONArray("messages")
                .getJSONObject(0).getJSONArray("content");
        assertEquals("document", pdfContent.getJSONObject(0).getString("type"));

        String fakeClaudeResp = "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":"
                + "\"["
                + "{\\\"codice_prodotto\\\":\\\"C1\\\",\\\"nome_telefono\\\":\\\"Model One\\\",\\\"memoria\\\":\\\"256GB\\\",\\\"colore\\\":\\\"Black\\\",\\\"quantita\\\":7},"
                + "{\\\"codice_prodotto\\\":\\\"C2\\\",\\\"nome_telefono\\\":\\\"Model Two\\\",\\\"memoria\\\":\\\"128GB\\\",\\\"colore\\\":\\\"Blue\\\",\\\"quantita\\\":\\\"2-\\\"}"
                + "]\"}]}";
        GeminiClient.AnalysisResult parsed = ClaudeClient.parseItemsFromResponse(fakeClaudeResp);
        assertEquals(1, parsed.items.size());
        assertEquals(1, parsed.ignoredNegativeCount);
        assertEquals(Integer.valueOf(7), parsed.items.get(0).quantita);

        try {
            ClaudeClient.parseItemsFromResponse("{\"stop_reason\":\"max_tokens\",\"content\":[]}");
            fail("Doveva segnalare max_tokens");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("due foto"));
        }
    }

    // ==================== 7. CANCELLA TUTTO & CONFINI DIRECTORY (SEZ. 13) ====================

    @Test
    public void dataWipeHelper_onlyDeletesInsideOwnedDirectory() throws Exception {
        File ownedDir = tempFolder.newFolder("owned");
        File externalDir = tempFolder.newFolder("external");

        File ownedFile = new File(ownedDir, "avatar_profile.png");
        File externalFile = new File(externalDir, "user_export.zip");
        assertTrue(ownedFile.createNewFile());
        assertTrue(externalFile.createNewFile());

        // Tentativo di traversal verso externalDir deve fallire lasciando intatto il file esterno
        assertFalse(DataWipeHelper.deleteSafeFileInDir(ownedDir, "../external/user_export.zip"));
        assertTrue("Il file esterno non deve essere toccato", externalFile.exists());

        // Il file legittimo dell'app viene eliminato correttamente
        assertTrue(DataWipeHelper.deleteSafeFileInDir(ownedDir, "avatar_profile.png"));
        assertFalse(ownedFile.exists());
    }

    // ==================== 8. LOGICA CORE: STOCK DIFF HELPER ====================

    @Test
    public void stockDiffHelper_computesIncreasesDecreasesNewAndRemoved() {
        List<StockItem> existing = Arrays.asList(
                new StockItem(1, "00123", "Phone Alpha", "256 GB", "Nero", 5),
                new StockItem(2, "00456", "Phone Beta", "128GB", "Blue", 3),
                new StockItem(3, "00789", "Phone Gamma", "512GB", "White", 2)
        );
        List<StockItem> incoming = Arrays.asList(
                new StockItem(0, "123", "Phone Alpha", "256GB", "Black", 5),   // invariato (sinonimo Nero/Black + zero iniziale)
                new StockItem(0, "456", "Phone Beta", "128GB", "Blue", 1),     // diminuito -2
                new StockItem(0, "999", "Phone Delta", "256GB", "Green", 4)    // nuovo +4
        );

        StockDiffHelper.DiffResult diff = StockDiffHelper.computeDiff(existing, incoming);
        assertEquals(1, diff.unchangedCount);
        assertEquals(1, diff.decreaseCount);
        assertEquals(1, diff.newCount);
        assertEquals(1, diff.missingCount);
        assertEquals(0, diff.increaseCount);
    }
}
