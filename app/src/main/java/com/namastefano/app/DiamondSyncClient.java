package com.namastefano.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Client HTTP nativo Java puro ({@link HttpURLConnection} + {@link org.json.JSONObject})
 * conforme al contratto REST di **Diamond Sync System**.
 * <p>
 * Sicurezza HTTPS: impone {@code https://} per host pubblici; consente {@code http://} o certificati
 * locali solo su indirizzi LAN privati ({@code 10.0.2.2}, {@code localhost}, {@code 192.168.x.x}, {@code 10.x.x.x}).
 */
public class DiamondSyncClient {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;

    private final String baseUrl;
    private final boolean allowInsecureDebug;

    public DiamondSyncClient(String rawBaseUrl, boolean allowInsecureDebug) {
        String u = rawBaseUrl == null ? "" : rawBaseUrl.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        this.baseUrl = u;
        this.allowInsecureDebug = allowInsecureDebug;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /** Risultato tipizzato di una chiamata API DiamondSync (HTTP status + payload JSON). */
    public static class ApiResult {
        public final int statusCode;
        public final JSONObject json;

        public ApiResult(int code, JSONObject json) {
            this.statusCode = code;
            this.json = json != null ? json : new JSONObject();
        }

        public boolean isOk() {
            return statusCode >= 200 && statusCode < 300;
        }

        public String errorCode() {
            JSONObject e = json.optJSONObject("error");
            return e != null ? e.optString("code", "UNKNOWN") : "";
        }

        public String errorMessage() {
            JSONObject e = json.optJSONObject("error");
            return e != null ? e.optString("message", "Errore HTTP " + statusCode) : ("Errore HTTP " + statusCode);
        }

        public long conflictCurrentRevision() {
            JSONObject e = json.optJSONObject("error");
            return e != null ? e.optLong("current_revision", -1L) : -1L;
        }
    }

    /** Risultato binario per il download dell'immagine profilo ({@code GET /api/v1/profile/avatar}). */
    public static class BinaryResult {
        public final int statusCode;
        public final byte[] bytes;
        public final String etag;
        public final String contentType;
        public final long updatedAt;

        public BinaryResult(int statusCode, byte[] bytes, String etag, String contentType, long updatedAt) {
            this.statusCode = statusCode;
            this.bytes = bytes;
            this.etag = etag != null ? etag.replace("\"", "").trim() : "";
            this.contentType = contentType != null ? contentType : "";
            this.updatedAt = updatedAt;
        }

        public boolean isOk() {
            return statusCode >= 200 && statusCode < 300 && bytes != null && bytes.length > 0;
        }
    }

    // ==================== ENDPOINT PUBBLICI & AUTH ====================

    public ApiResult health() throws Exception {
        return request("GET", "/api/v1/health", null, null, null);
    }

    public ApiResult login(String email, String password) throws Exception {
        JSONObject b = new JSONObject()
                .put("email", safe(email))
                .put("password", password != null ? password : "");
        return request("POST", "/api/v1/auth/login", null, b, null);
    }

    /** Registra un nuovo account direttamente dall'app tramite {@code POST /api/v1/auth/register}. */
    public ApiResult register(String email, String password, String firstName, String lastName) throws Exception {
        JSONObject b = new JSONObject()
                .put("email", safe(email))
                .put("password", password != null ? password : "")
                .put("first_name", safe(firstName))
                .put("last_name", safe(lastName));
        return request("POST", "/api/v1/auth/register", null, b, null);
    }

    public ApiResult refreshToken(String token) throws Exception {
        return request("POST", "/api/v1/auth/refresh", token, new JSONObject(), null);
    }

    public ApiResult logout(String token) throws Exception {
        return request("POST", "/api/v1/auth/logout", token, new JSONObject(), null);
    }

    // ==================== SYNC & INVENTARIO ====================

    public ApiResult getSyncStatus(String token) throws Exception {
        return request("GET", "/api/v1/sync/status", token, null, null);
    }

    public ApiResult downloadStock(String token) throws Exception {
        return request("GET", "/api/v1/stock", token, null, null);
    }

    public ApiResult replaceStock(String token, Long baseRev, JSONArray items) throws Exception {
        JSONObject b = new JSONObject().put("items", items != null ? items : new JSONArray());
        if (baseRev != null && baseRev >= 0) {
            b.put("base_revision", baseRev.longValue());
        }
        return request("PUT", "/api/v1/stock", token, b, null);
    }

    /**
     * Invia modifiche incrementali usando {@code POST} + header {@code X-HTTP-Method-Override: PATCH}
     * per evitare {@code ProtocolException} su versioni di {@link HttpURLConnection} Android.
     */
    public ApiResult applyStockDiff(String token, long baseRev, JSONArray upsert, JSONArray delete)
            throws Exception {
        JSONObject b = new JSONObject()
                .put("base_revision", baseRev)
                .put("upsert", upsert != null ? upsert : new JSONArray())
                .put("delete", delete != null ? delete : new JSONArray());
        return request("POST", "/api/v1/stock/diff", token, b, "PATCH");
    }

    // ==================== SNAPSHOTS ====================

    public ApiResult listSnapshots(String token, int limit, int offset) throws Exception {
        return request("GET", "/api/v1/snapshots?limit=" + limit + "&offset=" + offset, token, null, null);
    }

    public ApiResult uploadSnapshot(String token, long createdAt, String label, String brand,
                                    String sourceFile, String itemsJson) throws Exception {
        JSONObject b = new JSONObject()
                .put("created_at", createdAt)
                .put("label", safe(label))
                .put("brand", safe(brand))
                .put("source_file", safe(sourceFile))
                .put("items_json", itemsJson != null ? itemsJson : "[]");
        return request("POST", "/api/v1/snapshots", token, b, null);
    }

    public ApiResult getSnapshot(String token, String uuid) throws Exception {
        return request("GET", "/api/v1/snapshots/" + uuid, token, null, null);
    }

    public ApiResult deleteSnapshot(String token, String uuid) throws Exception {
        return request("DELETE", "/api/v1/snapshots/" + uuid, token, null, null);
    }

    // ==================== PROFILO & PREFERENZE ====================

    public ApiResult getProfile(String token) throws Exception {
        return request("GET", "/api/v1/profile", token, null, null);
    }

    public ApiResult updateProfile(String token, JSONObject profileBody) throws Exception {
        return request("PUT", "/api/v1/profile", token, profileBody, null);
    }

    /**
     * Carica lo sfondo profilo in formato binario PNG ({@code 256×256}, senza iniziali)
     * su {@code PUT /api/v1/profile/avatar}.
     */
    public ApiResult uploadAvatarPng(String token, byte[] pngBytes, long seed, String colorsCsv) throws Exception {
        if (baseUrl.isEmpty()) {
            throw new IllegalArgumentException("Inserisci prima l'indirizzo del server Diamond Sync System.");
        }
        String lowerUrl = baseUrl.toLowerCase(Locale.ROOT);
        boolean isPrivateLan = isPrivateLanHost(lowerUrl);
        if (!allowInsecureDebug && !isPrivateLan && !lowerUrl.startsWith("https://")) {
            throw new IllegalArgumentException("HTTPS obbligatorio per server pubblici: usa un indirizzo https://.");
        }

        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + "/api/v1/profile/avatar");
            conn = (HttpURLConnection) url.openConnection();
            if ((allowInsecureDebug || isPrivateLan) && conn instanceof HttpsURLConnection) {
                applyDebugTrustAll((HttpsURLConnection) conn);
            }
            conn.setRequestMethod("PUT");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "image/png");
            if (token != null && !token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            conn.setRequestProperty("X-Avatar-Seed", String.valueOf(seed));
            if (colorsCsv != null && !colorsCsv.isEmpty()) {
                conn.setRequestProperty("X-Avatar-Colors", colorsCsv);
            }
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(pngBytes.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(pngBytes);
            }

            int code = conn.getResponseCode();
            InputStream stream = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
            String raw = readStreamUtf8(stream);
            JSONObject json;
            try {
                json = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
            } catch (Exception e) {
                json = new JSONObject();
            }
            return new ApiResult(code, json);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Scarica l'immagine profilo (PNG/JPEG/WebP, senza iniziali) da {@code GET /api/v1/profile/avatar}.
     * Invia {@code If-None-Match} se {@code ifNoneMatchHash} è presente per ricevere {@code 304 Not Modified}
     * a 0 byte quando l'avatar non è cambiato.
     */
    public BinaryResult downloadAvatarImage(String token, String ifNoneMatchHash) throws Exception {
        if (baseUrl.isEmpty()) {
            throw new IllegalArgumentException("Inserisci prima l'indirizzo del server Diamond Sync System.");
        }
        String lowerUrl = baseUrl.toLowerCase(Locale.ROOT);
        boolean isPrivateLan = isPrivateLanHost(lowerUrl);
        if (!allowInsecureDebug && !isPrivateLan && !lowerUrl.startsWith("https://")) {
            throw new IllegalArgumentException("HTTPS obbligatorio per server pubblici: usa un indirizzo https://.");
        }

        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + "/api/v1/profile/avatar");
            conn = (HttpURLConnection) url.openConnection();
            if ((allowInsecureDebug || isPrivateLan) && conn instanceof HttpsURLConnection) {
                applyDebugTrustAll((HttpsURLConnection) conn);
            }
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "image/png, image/jpeg, image/webp, image/*");
            if (token != null && !token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (ifNoneMatchHash != null && !ifNoneMatchHash.trim().isEmpty()) {
                conn.setRequestProperty("If-None-Match", "\"" + ifNoneMatchHash.trim() + "\"");
            }

            int code = conn.getResponseCode();
            String etag = conn.getHeaderField("ETag");
            String contentType = conn.getContentType();
            long updatedAt = 0L;
            String updHeader = conn.getHeaderField("X-Avatar-Updated-At");
            if (updHeader != null) {
                try {
                    updatedAt = Long.parseLong(updHeader.trim());
                } catch (NumberFormatException ignored) {
                }
            }
            if (code == 304 || code < 200 || code >= 300) {
                return new BinaryResult(code, null, etag, contentType, updatedAt);
            }
            byte[] data = readStreamBytes(conn.getInputStream());
            return new BinaryResult(code, data, etag, contentType, updatedAt);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ==================== HELPER SERIALIZZAZIONE STOCK ====================

    /** Serializza gli articoli nei 5 campi attesi dal server (senza {@code id} locale e con quantità >= 0). */
    public static JSONArray itemsToJsonArray(List<StockItem> items) {
        JSONArray arr = new JSONArray();
        if (items == null) return arr;
        for (StockItem it : items) {
            try {
                int qty = it.quantita != null ? Math.max(0, it.quantita) : 0;
                JSONObject o = new JSONObject();
                o.put("codice_prodotto", safe(it.codiceProdotto));
                o.put("nome_telefono", safe(it.nomeTelefono));
                o.put("memoria", safe(it.memoria));
                o.put("colore", safe(it.colore));
                o.put("quantita", qty);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        return arr;
    }

    /** Serializza le sole chiavi logiche richieste per l'array {@code delete} di {@code /api/v1/stock/diff}. */
    public static JSONArray deleteKeysToJsonArray(List<StockItem> items) {
        JSONArray arr = new JSONArray();
        if (items == null) return arr;
        for (StockItem it : items) {
            try {
                JSONObject o = new JSONObject();
                o.put("codice_prodotto", safe(it.codiceProdotto));
                o.put("memoria", safe(it.memoria));
                o.put("colore", safe(it.colore));
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        return arr;
    }

    /** Converte l'array JSON {@code items} ricevuto dal server in una lista di {@link StockItem}. */
    public static List<StockItem> parseStockItems(JSONArray arr) {
        List<StockItem> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            int qty = Math.max(0, o.optInt("quantita", 0));
            list.add(new StockItem(
                    0,
                    o.optString("codice_prodotto", ""),
                    o.optString("nome_telefono", ""),
                    o.optString("memoria", ""),
                    o.optString("colore", ""),
                    qty
            ));
        }
        return list;
    }

    // ==================== MOTORE HTTP & CONTROLLO HTTPS ====================

    private ApiResult request(String method, String path, String bearerToken,
                              JSONObject body, String methodOverride) throws Exception {
        if (baseUrl.isEmpty()) {
            throw new IllegalArgumentException("Inserisci prima l'indirizzo del server Diamond Sync System.");
        }

        String lowerUrl = baseUrl.toLowerCase(Locale.ROOT);
        if (!lowerUrl.startsWith("https://") && !lowerUrl.startsWith("http://")) {
            throw new IllegalArgumentException("Indirizzo server non valido: deve iniziare con https:// o http://.");
        }
        boolean isPrivateLan = isPrivateLanHost(lowerUrl);
        if (!allowInsecureDebug && !isPrivateLan && !lowerUrl.startsWith("https://")) {
            throw new IllegalArgumentException(
                    "HTTPS obbligatorio per server pubblici: usa un indirizzo https://.");
        }

        long startedAt = System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + path);
            conn = (HttpURLConnection) url.openConnection();

            if ((allowInsecureDebug || isPrivateLan) && conn instanceof HttpsURLConnection) {
                applyDebugTrustAll((HttpsURLConnection) conn);
            }

            conn.setRequestMethod(method);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/json");
            if (bearerToken != null && !bearerToken.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
            }
            if (methodOverride != null) {
                conn.setRequestProperty("X-HTTP-Method-Override", methodOverride);
            }
            if (body != null) {
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setFixedLengthStreamingMode(payload.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                }
            }

            int code = conn.getResponseCode();
            long elapsedMs = System.currentTimeMillis() - startedAt;
            InputStream stream = (code >= 200 && code < 400)
                    ? conn.getInputStream()
                    : conn.getErrorStream();
            String raw = readStreamUtf8(stream);

            // Salva dump diagnostico (mascherando il token in caso di login/refresh)
            String dumpBody = path.contains("/auth/") ? "(risposta auth nascosta per sicurezza)" : raw;
            String meta = (methodOverride != null ? methodOverride : method) + " " + baseUrl + path
                    + "\nHTTP: " + code + " | Latenza: " + elapsedMs + " ms"
                    + " | HTTPS strict: " + (!allowInsecureDebug);
            AppLogger.setLastSyncDump(meta, dumpBody);

            JSONObject json;
            try {
                json = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
            } catch (Exception parseErr) {
                json = new JSONObject();
            }
            return new ApiResult(code, json);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Disattiva la verifica TLS/hostname esclusivamente sulla connessione indicata
     * (utilizzato solo quando la Modalità Debug è attiva per server LAN con certificati autofirmati).
     */
    private static void applyDebugTrustAll(HttpsURLConnection httpsConn) throws Exception {
        TrustManager[] trustAll = new TrustManager[]{
                new X509TrustManager() {
                    @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                    @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
                    @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                }
        };
        SSLContext sc = SSLContext.getInstance("TLS");
        sc.init(null, trustAll, new SecureRandom());
        httpsConn.setSSLSocketFactory(sc.getSocketFactory());
        httpsConn.setHostnameVerifier((hostname, session) -> true);
    }

    private static byte[] readStreamBytes(InputStream is) throws Exception {
        if (is == null) return new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = is) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    private static String readStreamUtf8(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static boolean isPrivateLanHost(String lowerUrl) {
        try {
            String host = new URL(lowerUrl).getHost().toLowerCase(Locale.ROOT);
            return "localhost".equals(host)
                    || "127.0.0.1".equals(host)
                    || "10.0.2.2".equals(host)
                    || host.startsWith("192.168.")
                    || host.startsWith("10.");
        } catch (Exception e) {
            return false;
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
