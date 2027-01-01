package com.namastefano.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Motore di aggiornamento OTA (Over-The-Air) con sicurezza rafforzata:
 * <ul>
 *   <li>accetta esclusivamente {@code https://} verso l'elenco di host GitHub ufficiali
 *       e il percorso del progetto {@code Shining126/NamaStefano};</li>
 *   <li>verifica schema e host ammessi <b>prima</b> di aprire la connessione e <b>a ogni redirect</b>
 *       fino all'host finale;</li>
 *   <li>applica limiti massimi di lettura durante lo streaming ({@code 1 MB} per il manifest,
 *       {@code 150 MB} per l'APK);</li>
 *   <li>verifica l'impronta <b>SHA-256</b> dell'APK scaricato prima del commit su {@link PackageInstaller};</li>
 *   <li>confronta sempre il numero di build ({@code versionCode}), mai il testo alfabetico.</li>
 * </ul>
 */
public class AppUpdater {

    /** Azione Intent usata dal {@link PackageInstaller} per restituire l'esito a {@link MainActivity}. */
    public static final String ACTION_INSTALL_RESULT = "com.namastefano.app.INSTALL_RESULT";

    static final int MAX_MANIFEST_BYTES = 1 * 1024 * 1024;       // 1 MB max per version.json / .sha256
    static final long MAX_APK_BYTES = 150L * 1024 * 1024;        // 150 MB max per APK scaricato
    private static final int MAX_REDIRECTS = 6;

    private static final String ALLOWED_REPO_SEGMENT = "/shining126/namastefano/";
    private static final String ALLOWED_API_REPO_SEGMENT = "/repos/shining126/namastefano/";

    /** Host consentiti per scaricare il manifest di aggiornamento (version.json / Releases API). */
    private static final Set<String> ALLOWED_MANIFEST_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "raw.githubusercontent.com",
            "github.com",
            "api.github.com"
    )));

    /** Host consentiti per il download dell'APK e dei relativi redirect CDN di GitHub Releases. */
    private static final Set<String> ALLOWED_APK_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com"
    )));

    /** Singola voce dello storico versioni precedenti presente nel campo {@code history} del JSON. */
    public static class HistoryEntry {
        public final String version;
        public final String notes;

        public HistoryEntry(String version, String notes) {
            this.version = version;
            this.notes = notes;
        }
    }

    /** Metadati completi della versione remota parsati da {@code version.json} o GitHub Releases API. */
    public static class UpdateInfo {
        public final long versionCode;
        public final String versionName;
        public final String apkUrl;
        public final String apkSha256;
        public final String changelog;
        public final List<HistoryEntry> history;
        public final boolean updateAvailable;

        public UpdateInfo(long versionCode, String versionName, String apkUrl,
                          String apkSha256, String changelog,
                          List<HistoryEntry> history, boolean updateAvailable) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.apkSha256 = apkSha256 != null ? apkSha256.trim().toLowerCase(Locale.ROOT) : "";
            this.changelog = changelog;
            this.history = history != null ? history : new ArrayList<>();
            this.updateAvailable = updateAvailable;
        }
    }

    /** Callback notificata durante il download dell'APK (percentuale -1 se Content-Length ignoto). */
    public interface ProgressListener {
        void onProgress(int percent, long downloadedBytes, long totalBytes);
    }

    // ==================== VALIDAZIONE ALLOWLIST URL & SHA-256 ====================

    /**
     * Verifica che l'URL del manifest OTA sia esclusivamente {@code https://}, senza credenziali inline,
     * su uno degli host GitHub ufficiali e dentro il percorso del repository {@code Shining126/NamaStefano}.
     */
    public static boolean isAllowedUpdateUrl(String rawUrl) {
        return validateAllowedUrl(rawUrl, false);
    }

    /**
     * Verifica che l'URL di scaricamento dell'APK (o un suo hop di redirect) sia esclusivamente
     * {@code https://}, senza credenziali inline e su host GitHub autorizzati.
     */
    public static boolean isAllowedApkDownloadUrl(String rawUrl) {
        return validateAllowedUrl(rawUrl, true);
    }

    private static boolean validateAllowedUrl(String rawUrl, boolean isApkDownload) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return false;
        URI uri;
        try {
            uri = new URI(rawUrl.trim());
        } catch (Exception e) {
            return false;
        }
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"https".equals(scheme)) return false;
        if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isEmpty()) return false;

        String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
        if (host.isEmpty()) return false;

        String path = uri.getPath() != null ? uri.getPath().toLowerCase(Locale.ROOT) : "";
        if (path.contains("..")) return false;

        if (isApkDownload) {
            if (!ALLOWED_APK_HOSTS.contains(host)) return false;
            if ("github.com".equals(host)) {
                return path.startsWith(ALLOWED_REPO_SEGMENT);
            }
            // CDN GitHub Releases (objects/release-assets/github-releases.githubusercontent.com)
            return !path.isEmpty();
        } else {
            if (!ALLOWED_MANIFEST_HOSTS.contains(host)) return false;
            if ("api.github.com".equals(host)) {
                return path.startsWith(ALLOWED_API_REPO_SEGMENT);
            }
            return path.startsWith(ALLOWED_REPO_SEGMENT);
        }
    }

    /** Estrae l'impronta SHA-256 (64 caratteri hex) da una stringa o dal contenuto di un file {@code .sha256}. */
    static String parseSha256Hex(String rawText) {
        return parseSha256ForAsset(rawText, null);
    }

    /**
     * Estrae l'impronta SHA-256 (64 caratteri hex) da un file {@code SHA256SUMS.txt} multi-riga
     * o da un file {@code .apk.sha256} singolo, verificando la corrispondenza del nome file quando presente.
     */
    static String parseSha256ForAsset(String rawText, String expectedFilename) {
        if (rawText == null) return "";
        String normExpected = normalizeAssetName(expectedFilename);
        String[] lines = rawText.split("\\r?\\n");
        int validCount = 0;
        String singleHash = "";
        boolean singleHadName = false;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            int ws = -1;
            for (int i = 0; i < line.length(); i++) {
                if (Character.isWhitespace(line.charAt(i))) {
                    ws = i;
                    break;
                }
            }
            String token = (ws > 0 ? line.substring(0, ws) : line).trim().toLowerCase(Locale.ROOT);
            if (!token.matches("^[0-9a-f]{64}$")) continue;

            String lineFile = (ws > 0) ? normalizeAssetName(line.substring(ws).trim()) : "";
            validCount++;
            singleHash = token;
            singleHadName = !lineFile.isEmpty();

            if (!normExpected.isEmpty() && !lineFile.isEmpty() && lineFile.equalsIgnoreCase(normExpected)) {
                return token;
            }
        }

        if (validCount == 1 && (normExpected.isEmpty() || !singleHadName)) {
            return singleHash;
        }
        return "";
    }

    private static String normalizeAssetName(String rawName) {
        if (rawName == null) return "";
        String s = rawName.trim();
        while (s.startsWith("*")) {
            s = s.substring(1).trim();
        }
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (slash >= 0 && slash + 1 < s.length()) {
            s = s.substring(slash + 1);
        }
        return s.trim();
    }

    /** Estrae il nome del file APK dal percorso URL (es. {@code NamaStefano2.1.0.apk}). */
    static String extractFilenameFromUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return "";
        try {
            URI uri = new URI(rawUrl.trim());
            return normalizeAssetName(uri.getPath());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Deriva l'URL di {@code SHA256SUMS.txt} nella stessa cartella release dell'APK
     * (es. {@code .../releases/download/v2.1.0/SHA256SUMS.txt}).
     */
    static String deriveSha256SumsUrl(String apkUrl) {
        if (apkUrl == null || apkUrl.trim().isEmpty()) return "";
        try {
            URI uri = new URI(apkUrl.trim());
            String path = uri.getPath();
            if (path == null) return "";
            int lastSlash = path.lastIndexOf('/');
            if (lastSlash < 0) return "";
            String sumsPath = path.substring(0, lastSlash + 1) + "SHA256SUMS.txt";
            URI sumsUri = new URI(uri.getScheme(), uri.getAuthority(), sumsPath, null, null);
            String candidate = sumsUri.toString();
            return isAllowedApkDownloadUrl(candidate) ? candidate : "";
        } catch (Exception e) {
            return "";
        }
    }

    /** Confronta in tempo costante l'impronta SHA-256 calcolata con quella esadecimale attesa. */
    static boolean verifySha256(byte[] actualDigest, String expectedHex) {
        if (actualDigest == null || actualDigest.length != 32) return false;
        String norm = parseSha256Hex(expectedHex);
        if (norm.isEmpty()) return false;
        byte[] expectedBytes = new byte[32];
        for (int i = 0; i < 32; i++) {
            int hi = Character.digit(norm.charAt(i * 2), 16);
            int lo = Character.digit(norm.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return false;
            expectedBytes[i] = (byte) ((hi << 4) | lo);
        }
        return MessageDigest.isEqual(actualDigest, expectedBytes);
    }

    /** Restituisce il {@code versionCode} dell'APK attualmente installato. */
    public static long getInstalledVersionCode(Context context) {
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Exception e) {
            return 1;
        }
    }

    /** Restituisce il {@code versionName} leggibile dell'APK attualmente installato. */
    public static String getInstalledVersionName(Context context) {
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "1.0";
        } catch (Exception e) {
            return "1.0";
        }
    }

    /**
     * Interroga il manifest remoto verificando allowlist HTTPS e dimensione risposta,
     * poi determina se è disponibile una versione più recente.
     */
    public static UpdateInfo checkForUpdate(Context context, String versionJsonUrl) throws Exception {
        if (versionJsonUrl == null || versionJsonUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Inserisci prima l'URL del file version.json nelle Impostazioni.");
        }
        String cleanUrl = versionJsonUrl.trim();
        if (!isAllowedUpdateUrl(cleanUrl)) {
            throw new SecurityException(
                    "URL aggiornamento non autorizzato: sono consentiti solo link HTTPS del repository ufficiale GitHub.");
        }

        long startedAt = System.currentTimeMillis();
        HttpURLConnection conn = openWithValidatedRedirects(cleanUrl, false, 15_000, 20_000);
        try {
            int code = conn.getResponseCode();
            long elapsedMs = System.currentTimeMillis() - startedAt;
            if (code < 200 || code >= 300) {
                AppLogger.setLastUpdateDump("HTTP: " + code + " (" + elapsedMs + " ms)", "");
                throw new Exception("Il server ha risposto con HTTP " + code);
            }

            String rawBody = readStreamUtf8Bounded(conn.getInputStream(), MAX_MANIFEST_BYTES).trim();
            AppLogger.setLastUpdateDump(
                    "HTTP: " + code + " | Latenza: " + elapsedMs + " ms",
                    rawBody);

            JSONObject json = new JSONObject(rawBody);
            long installedCode = getInstalledVersionCode(context);
            String installedName = getInstalledVersionName(context);

            // Supporto per GitHub Releases API (/releases/latest)
            if (json.has("tag_name") && json.has("assets")) {
                String tag = json.optString("tag_name", "").trim();
                String remoteName = (tag.startsWith("v") || tag.startsWith("V")) ? tag.substring(1) : tag;
                String changelog = json.optString("body", "").trim();
                String apkUrl = "";
                String apkName = "";
                String shaSumsAssetUrl = "";
                String shaSidecarAssetUrl = "";
                JSONArray assets = json.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject asset = assets.optJSONObject(i);
                        if (asset == null) continue;
                        String name = asset.optString("name", "").trim();
                        String dl = asset.optString("browser_download_url", "").trim();
                        String lower = name.toLowerCase(Locale.ROOT);
                        if (lower.endsWith(".apk") && !dl.isEmpty()) {
                            apkUrl = dl;
                            apkName = name;
                        } else if ("sha256sums.txt".equals(lower) && !dl.isEmpty()) {
                            shaSumsAssetUrl = dl;
                        } else if (lower.endsWith(".apk.sha256") && !dl.isEmpty()) {
                            shaSidecarAssetUrl = dl;
                        }
                    }
                }
                if (remoteName.isEmpty() || apkUrl.isEmpty()) {
                    throw new Exception("Release GitHub senza APK allegato.");
                }
                if (!isAllowedApkDownloadUrl(apkUrl)) {
                    throw new SecurityException("Link APK nella release fuori dall'elenco host consentiti.");
                }
                String sha256 = fetchOptionalSha256(shaSumsAssetUrl, apkName, "SHA256SUMS.txt");
                if (sha256.isEmpty()) {
                    sha256 = fetchOptionalSha256(shaSidecarAssetUrl, apkName, ".apk.sha256");
                }
                boolean available = compareSemVer(remoteName, installedName) > 0;
                long pseudoCode = available ? (installedCode + 1) : installedCode;
                AppLogger.ok("UPDATE", "Controllo GitHub Release completato (" + elapsedMs + " ms): locale=v"
                        + installedName + " remoto=v" + remoteName + " disponibile=" + available);
                return new UpdateInfo(pseudoCode, remoteName, apkUrl, sha256, changelog, new ArrayList<>(), available);
            }

            long remoteCode = json.optLong("versionCode", -1);
            String remoteName = json.optString("versionName", String.valueOf(remoteCode));
            String apkUrl = json.optString("apkUrl", "").trim();
            String apkSha256 = parseSha256Hex(json.optString("apkSha256", ""));
            String changelog = json.optString("changelog", "");

            List<HistoryEntry> history = new ArrayList<>();
            JSONArray histArr = json.optJSONArray("history");
            if (histArr != null) {
                for (int i = 0; i < histArr.length(); i++) {
                    JSONObject item = histArr.optJSONObject(i);
                    if (item != null) {
                        String ver = item.optString("version", "").trim();
                        String notes = item.optString("notes", "").trim();
                        if (!ver.isEmpty() && !notes.isEmpty()) {
                            history.add(new HistoryEntry(ver, notes));
                        }
                    }
                }
            }

            if (remoteCode <= 0 || apkUrl.isEmpty()) {
                throw new Exception("JSON non valido: servono almeno i campi 'versionCode' e 'apkUrl'.");
            }
            if (!isAllowedApkDownloadUrl(apkUrl)) {
                throw new SecurityException("Link APK non autorizzato: consentiti solo download HTTPS ufficiali GitHub.");
            }

            // Se version.json non contiene apkSha256, scarica automaticamente SHA256SUMS.txt
            // dalla stessa GitHub Release (con fallback al file sidecar .apk.sha256)
            if (apkSha256.isEmpty() && apkUrl.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                String expectedFile = extractFilenameFromUrl(apkUrl);
                apkSha256 = fetchOptionalSha256(deriveSha256SumsUrl(apkUrl), expectedFile, "SHA256SUMS.txt");
                if (apkSha256.isEmpty()) {
                    apkSha256 = fetchOptionalSha256(apkUrl + ".sha256", expectedFile, ".apk.sha256");
                }
            }

            boolean available = remoteCode > installedCode;
            AppLogger.ok("UPDATE", "Controllo OTA completato (" + elapsedMs + " ms): locale="
                    + installedCode + ", remoto=" + remoteCode + " (v" + remoteName + ")"
                    + (apkSha256.isEmpty() ? "" : " | SHA-256 pronta"));
            return new UpdateInfo(remoteCode, remoteName, apkUrl, apkSha256, changelog, history, available);
        } finally {
            conn.disconnect();
        }
    }

    /** Scarica {@code SHA256SUMS.txt} o {@code .apk.sha256} dalla stessa release GitHub validata. */
    private static String fetchOptionalSha256(String shaUrl, String expectedFilename, String sourceLabel) {
        if (shaUrl == null || shaUrl.trim().isEmpty() || !isAllowedApkDownloadUrl(shaUrl)) {
            return "";
        }
        HttpURLConnection conn = null;
        try {
            conn = openWithValidatedRedirects(shaUrl, true, 10_000, 10_000);
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                String body = readStreamUtf8Bounded(conn.getInputStream(), 65536);
                String hash = parseSha256ForAsset(body, expectedFilename);
                if (!hash.isEmpty()) {
                    AppLogger.ok("UPDATE", "Impronta SHA-256 caricata da " + sourceLabel + " per " + expectedFilename);
                }
                return hash;
            }
        } catch (Exception ignored) {
            // Il file checksum potrebbe non esistere su release molto vecchie
        } finally {
            if (conn != null) conn.disconnect();
        }
        return "";
    }

    /**
     * Scarica l'APK verificando allowlist a ogni redirect, limite di dimensione (150 MB)
     * e impronta SHA-256 prima del commit nella sessione {@link PackageInstaller}.
     */
    public static void downloadAndInstall(Context context, String apkUrl, String expectedSha256,
                                          ProgressListener listener)
            throws Exception {
        if (!isAllowedApkDownloadUrl(apkUrl)) {
            throw new SecurityException("Download bloccato: URL APK fuori dagli host consentiti.");
        }

        HttpURLConnection conn = openWithValidatedRedirects(apkUrl, true, 20_000, 120_000);
        PackageInstaller.Session session = null;

        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("Download APK fallito (HTTP " + code + ")");
            }

            String contentType = conn.getContentType();
            if (contentType != null && contentType.toLowerCase(Locale.ROOT).contains("text/html")) {
                throw new Exception("Il link ha restituito una pagina HTML invece dell'APK.");
            }

            long totalBytes = conn.getContentLengthLong();
            if (totalBytes > MAX_APK_BYTES) {
                throw new Exception("APK oltre il limite massimo consentito (150 MB).");
            }

            PackageInstaller installer = context.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            if (totalBytes > 0) {
                params.setSize(totalBytes);
            }

            int sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);

            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");

            try (InputStream is = conn.getInputStream();
                 OutputStream out = session.openWrite("update.apk", 0, totalBytes > 0 ? totalBytes : -1)) {
                byte[] buf = new byte[16384];
                long downloaded = 0;
                int lastPercent = -1;
                int read;
                while ((read = is.read(buf)) != -1) {
                    downloaded += read;
                    if (downloaded > MAX_APK_BYTES) {
                        throw new SecurityException("Download interrotto: dimensione oltre il limite massimo (150 MB).");
                    }
                    sha256.update(buf, 0, read);
                    out.write(buf, 0, read);
                    if (listener != null) {
                        int percent = totalBytes > 0 ? (int) ((downloaded * 100L) / totalBytes) : -1;
                        if (percent != lastPercent || totalBytes <= 0) {
                            lastPercent = percent;
                            listener.onProgress(percent, downloaded, totalBytes);
                        }
                    }
                }
                session.fsync(out);
            }

            // Verifica integrità SHA-256 prima di chiedere l'installazione al sistema
            String normExpected = parseSha256Hex(expectedSha256);
            if (!normExpected.isEmpty()) {
                byte[] computed = sha256.digest();
                if (!verifySha256(computed, normExpected)) {
                    throw new SecurityException(
                            "Verifica SHA-256 fallita: il file scaricato non corrisponde all'impronta attesa. Installazione annullata.");
                }
                AppLogger.ok("UPDATE", "Verifica SHA-256 APK superata");
            } else {
                AppLogger.w("UPDATE", "Impronta SHA-256 non presente nel manifest: verifica firma delegata al sistema Android");
            }

            // Android 12+ (SDK 31) richiede FLAG_MUTABLE affinché PackageInstaller possa aggiungere EXTRA_STATUS e EXTRA_INTENT
            Intent callbackIntent = new Intent(context, MainActivity.class);
            callbackIntent.setAction(ACTION_INSTALL_RESULT);

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pi = PendingIntent.getActivity(context, sessionId, callbackIntent, flags);
            session.commit(pi.getIntentSender());
            session.close();
            session = null;
            AppLogger.ok("UPDATE", "APK scaricato e sessione PackageInstaller avviata");
        } catch (Exception e) {
            if (session != null) {
                try {
                    session.abandon();
                } catch (Exception ignored) {
                }
                try {
                    session.close();
                } catch (Exception ignored) {
                }
            }
            throw e;
        } finally {
            conn.disconnect();
        }
    }

    /** Confronta due versioni semantiche (es. {@code 2.1.0} vs {@code 2.0.5}): >0 se {@code a > b}. */
    static int compareSemVer(String a, String b) {
        String[] pa = a.split("[^0-9]+");
        String[] pb = b.split("[^0-9]+");
        int max = Math.max(pa.length, pb.length);
        for (int i = 0; i < max; i++) {
            int va = (i < pa.length && !pa[i].isEmpty()) ? Integer.parseInt(pa[i]) : 0;
            int vb = (i < pb.length && !pb[i].isEmpty()) ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    /**
     * Apre una connessione HTTPS seguendo manualmente fino a {@value #MAX_REDIRECTS} redirect
     * e verificando l'allowlist HTTPS su ogni singolo hop fino all'host finale.
     */
    private static HttpURLConnection openWithValidatedRedirects(String urlStr, boolean isApkDownload,
                                                                int connectMs, int readMs)
            throws Exception {
        String current = urlStr.trim();
        for (int i = 0; i < MAX_REDIRECTS; i++) {
            if (!validateAllowedUrl(current, isApkDownload)) {
                throw new SecurityException("Connessione bloccata: host o schema non consentito durante il trasferimento.");
            }
            URL parsedUrl = new URL(current);
            HttpURLConnection conn = (HttpURLConnection) parsedUrl.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            if ("api.github.com".equalsIgnoreCase(parsedUrl.getHost())) {
                conn.setRequestProperty("Accept", "application/vnd.github+json");
            }
            conn.setRequestProperty("User-Agent", "NamaStefano-Updater");
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("Connection", "close");

            int status = conn.getResponseCode();
            if (status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_MOVED_PERM
                    || status == HttpURLConnection.HTTP_SEE_OTHER
                    || status == 307
                    || status == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.trim().isEmpty()) {
                    throw new Exception("Redirect senza destinazione valida.");
                }
                current = new URL(parsedUrl, location.trim()).toString();
            } else {
                return conn;
            }
        }
        throw new Exception("Troppi redirect dal server.");
    }

    private static String readStreamUtf8Bounded(InputStream is, int maxBytes) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        try (InputStream in = is) {
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new Exception("Risposta remota oltre il limite consentito.");
                }
                baos.write(buf, 0, n);
            }
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }
}
