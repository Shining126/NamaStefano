package com.namastefano.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Motore di aggiornamento OTA (Over-The-Air) dell'app.
 * <p>
 * Scarica un file JSON remoto ({@code version.json}), confronta il {@code versionCode} remoto
 * con quello installato e, su richiesta, scarica in streaming il nuovo APK direttamente dentro
 * una sessione {@link PackageInstaller} di Android.
 */
public class AppUpdater {

    /** Azione Intent usata dal {@link PackageInstaller} per restituire l'esito a {@link MainActivity}. */
    public static final String ACTION_INSTALL_RESULT = "com.namastefano.app.INSTALL_RESULT";

    /** Singola voce dello storico versioni precedenti presente nel campo {@code history} del JSON. */
    public static class HistoryEntry {
        public final String version;
        public final String notes;

        public HistoryEntry(String version, String notes) {
            this.version = version;
            this.notes = notes;
        }
    }

    /** Metadati completi della versione remota parsati da {@code version.json}. */
    public static class UpdateInfo {
        public final long versionCode;
        public final String versionName;
        public final String apkUrl;
        public final String changelog;
        public final List<HistoryEntry> history;
        public final boolean updateAvailable;

        public UpdateInfo(long versionCode, String versionName, String apkUrl,
                          String changelog, List<HistoryEntry> history, boolean updateAvailable) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.changelog = changelog;
            this.history = history != null ? history : new ArrayList<>();
            this.updateAvailable = updateAvailable;
        }
    }

    /** Callback notificata durante il download dell'APK (percentuale -1 se Content-Length ignoto). */
    public interface ProgressListener {
        void onProgress(int percent, long downloadedBytes, long totalBytes);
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
     * Interroga il file {@code version.json} remoto (gestendo redirect e link Google Drive)
     * e determina se è disponibile una versione più recente rispetto a quella installata.
     * Da eseguire su un thread di background.
     */
    public static UpdateInfo checkForUpdate(Context context, String versionJsonUrl) throws Exception {
        if (versionJsonUrl == null || versionJsonUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Inserisci prima l'URL del file version.json nelle Impostazioni.");
        }

        long startedAt = System.currentTimeMillis();
        HttpURLConnection conn = openWithRedirects(versionJsonUrl.trim(), 15000, 20000);
        try {
            int code = conn.getResponseCode();
            long elapsedMs = System.currentTimeMillis() - startedAt;
            if (code < 200 || code >= 300) {
                AppLogger.setLastUpdateDump("URL: " + versionJsonUrl + "\nHTTP: " + code + " (" + elapsedMs + " ms)", "");
                throw new Exception("Il server ha risposto con HTTP " + code);
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append("\n");
                }
            }

            String rawBody = sb.toString().trim();
            AppLogger.setLastUpdateDump(
                    "URL: " + versionJsonUrl + "\nHTTP: " + code + " | Latenza: " + elapsedMs + " ms",
                    rawBody);

            JSONObject json = new JSONObject(rawBody);
            long installedCode = getInstalledVersionCode(context);
            String installedName = getInstalledVersionName(context);

            // Supporto automatico sia per manifest version.json sia per GitHub Releases API (/releases/latest)
            if (json.has("tag_name") && json.has("assets")) {
                String tag = json.optString("tag_name", "").trim();
                String remoteName = (tag.startsWith("v") || tag.startsWith("V")) ? tag.substring(1) : tag;
                String changelog = json.optString("body", "").trim();
                String apkUrl = "";
                JSONArray assets = json.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject asset = assets.optJSONObject(i);
                        if (asset == null) continue;
                        String name = asset.optString("name", "");
                        String dl = asset.optString("browser_download_url", "").trim();
                        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".apk") && !dl.isEmpty()) {
                            apkUrl = dl;
                            break;
                        }
                    }
                }
                if (remoteName.isEmpty() || apkUrl.isEmpty()) {
                    throw new Exception("Release GitHub senza APK allegato.");
                }
                boolean available = compareSemVer(remoteName, installedName) > 0;
                long pseudoCode = available ? (installedCode + 1) : installedCode;
                AppLogger.ok("UPDATE", "Controllo GitHub Release completato (" + elapsedMs + " ms): locale=v"
                        + installedName + " remoto=v" + remoteName + " disponibile=" + available);
                return new UpdateInfo(pseudoCode, remoteName, apkUrl, changelog, new ArrayList<>(), available);
            }

            long remoteCode = json.optLong("versionCode", -1);
            String remoteName = json.optString("versionName", String.valueOf(remoteCode));
            String apkUrl = json.optString("apkUrl", "").trim();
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

            boolean available = remoteCode > installedCode;
            AppLogger.ok("UPDATE", "Controllo OTA completato (" + elapsedMs + " ms): locale="
                    + installedCode + ", remoto=" + remoteCode + " (v" + remoteName + ")");
            return new UpdateInfo(remoteCode, remoteName, apkUrl, changelog, history, available);
        } finally {
            conn.disconnect();
        }
    }

    /**
     * Scarica l'APK dall'URL indicato scrivendolo direttamente in una sessione {@link PackageInstaller}
     * (evitando file intermedi su storage esterno) e ne richiede il commit tramite {@link PendingIntent}.
     * In caso di errore abbandona la sessione per non lasciare residui nel sistema.
     */
    public static void downloadAndInstall(Context context, String apkUrl, ProgressListener listener)
            throws Exception {
        HttpURLConnection conn = openWithRedirects(apkUrl, 20000, 120000);
        PackageInstaller.Session session = null;

        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("Download APK fallito (HTTP " + code + ")");
            }

            // Evita di installare una pagina HTML di errore/anteprima (es. link Drive non pubblico)
            String contentType = conn.getContentType();
            if (contentType != null && contentType.toLowerCase().contains("text/html")) {
                throw new Exception("Il link ha restituito una pagina HTML invece dell'APK.");
            }

            long totalBytes = conn.getContentLengthLong();

            PackageInstaller installer = context.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            if (totalBytes > 0) {
                params.setSize(totalBytes);
            }

            int sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);

            try (InputStream is = conn.getInputStream();
                 OutputStream out = session.openWrite("update.apk", 0, totalBytes > 0 ? totalBytes : -1)) {
                byte[] buf = new byte[16384];
                long downloaded = 0;
                int lastPercent = -1;
                int read;
                while ((read = is.read(buf)) != -1) {
                    out.write(buf, 0, read);
                    downloaded += read;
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

    /**
     * Converte automaticamente i link di condivisione Google Drive ({@code /file/d/<ID>})
     * nel corrispondente URL di download diretto.
     */
    private static String normalizeUrl(String url) {
        if (url.contains("drive.google.com/file/d/")) {
            int start = url.indexOf("/file/d/") + 8;
            int end = url.indexOf('/', start);
            if (end == -1) end = url.indexOf('?', start);
            String fileId = (end != -1) ? url.substring(start, end) : url.substring(start);
            return "https://drive.usercontent.google.com/download?id="
                    + fileId + "&export=download&confirm=t";
        }
        return url;
    }

    /** Confronta due versioni semantiche (es. {@code 2.0.0} vs {@code 1.9.9}): >0 se {@code a > b}. */
    private static int compareSemVer(String a, String b) {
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
     * Apre una connessione HTTP gestendo manualmente fino a 6 redirect (inclusi 307/308 e cambi
     * tra HTTP e HTTPS, che {@link HttpURLConnection} non segue in automatico).
     */
    private static HttpURLConnection openWithRedirects(String urlStr, int connectMs, int readMs)
            throws Exception {
        String current = normalizeUrl(urlStr);
        for (int i = 0; i < 6; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            if (current.contains("api.github.com")) {
                conn.setRequestProperty("Accept", "application/vnd.github+json");
            }
            conn.setRequestProperty("User-Agent", "NamaStefano-Updater");
            conn.setRequestProperty("Cache-Control", "no-cache");

            int status = conn.getResponseCode();
            if (status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_MOVED_PERM
                    || status == HttpURLConnection.HTTP_SEE_OTHER
                    || status == 307
                    || status == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new Exception("Redirect senza destinazione valida.");
                }
                current = new URL(new URL(current), location).toString();
            } else {
                return conn;
            }
        }
        throw new Exception("Troppi redirect dal server.");
    }
}