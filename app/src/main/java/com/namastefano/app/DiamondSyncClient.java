package com.namastefano.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Client HTTP nativo Java puro ({@link HttpURLConnection} + {@link org.json.JSONObject})
 * per il modulo di sincronizzazione remota (attualmente nascosto a livello grafico).
 * <p>
 * Sicurezza applicata:
 * <ul>
 *   <li>verifica certificati TLS di sistema sempre attiva (nessun {@code TrustManager} permissivo);</li>
 *   <li>redirect disabilitati ({@code setInstanceFollowRedirects(false)}) per non esporre il token Bearer;</li>
 *   <li>parsing rigoroso dell'URL tramite {@link URI} (rifiuta credenziali nell'URL e schemi non HTTP/HTTPS;
 *       consente {@code http://} solo verso host LAN privati / loopback / VPN private);</li>
 *   <li>limiti massimi in lettura su JSON (8 MB) e immagini avatar (2 MB).</li>
 * </ul>
 */
public class DiamondSyncClient {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final int MAX_JSON_RESPONSE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_AVATAR_RESPONSE_BYTES = 2 * 1024 * 1024;

    private final String baseUrl;

    public DiamondSyncClient(String rawBaseUrl, boolean unusedLegacyDebugFlag) {
        String u = rawBaseUrl == null ? "" : rawBaseUrl.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        this.baseUrl = u;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * Valida l'URL del server tramite {@link URI}: accetta solo {@code https} (o {@code http}
     * esclusivamente verso indirizzi di rete locale/privata) e rifiuta credenziali inline ({@code user:pass@host}).
     */
    public static void validateServerUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Inserisci prima l'indirizzo del server.");
        }
        URI uri;
        try {
            uri = new URI(rawUrl.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Indirizzo server non valido.");
        }
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new IllegalArgumentException("Indirizzo server non valido: usa https:// (o http:// solo in rete locale).");
        }
        if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isEmpty()) {
            throw new IllegalArgumentException("Indirizzo server non consentito: non includere utente o password nell'URL.");
        }
        String host = uri.getHost();
        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("Host del server mancante nell'URL.");
        }
        if ("http".equals(scheme) && !isPrivateLanHost(host)) {
            throw new IllegalArgumentException("HTTPS obbligatorio per server pubblici: usa un indirizzo https://.");
        }
    }

    /** Restituisce {@code true} solo per loopback, LAN RFC1918, link-local, CGNAT/VPN 100.64/10, IPv6 ULA e {@code .local}. */
    static boolean isPrivateLanHost(String host) {
        if (host == null || host.trim().isEmpty()) return false;
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length() - 1);
        }
        if ("localhost".equals(h) || h.endsWith(".local")) {
            return true;
        }
        // Verifica numerica IPv4 / IPv6 senza risolvere DNS esterni
        if (h.matches("^[0-9.]+$") || h.contains(":")) {
            try {
                InetAddress addr = InetAddress.getByName(h);
                if (addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress()) {
                    return true;
                }
                byte[] b = addr.getAddress();
                if (b.length == 4) {
                    int o0 = b[0] & 0xFF;
                    int o1 = b[1] & 0xFF;
                    // 100.64.0.0/10 (VPN private es. Tailscale / CGNAT)
                    if (o0 == 100 && o1 >= 64 && o1 <= 127) {
                        return true;
                    }
                } else if (b.length == 16) {
                    // IPv6 Unique Local Address fc00::/7
                    if ((b[0] & 0xFE) == 0xFC) {
                        return true;
                    }
                }
            } catch (Exception ignored) {
                return false;
            }
        }
        return false;
    }

    /** Risultato tipizzato di una chiamata API sync (HTTP status + payload JSON). */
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

    public ApiResult uploadAvatarPng(String token, byte[] pngBytes, long seed, String colorsCsv) throws Exception {
        validateServerUrl(baseUrl);
        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + "/api/v1/profile/avatar");
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("PUT");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "image/png");
            conn.setRequestProperty("Connection", "close");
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
            if (code >= 300 && code < 400) {
                throw new Exception("Reindirizzamento non consentito su endpoint autenticato.");
            }
            InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String raw = readStreamUtf8Bounded(stream, MAX_JSON_RESPONSE_BYTES);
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

    public BinaryResult downloadAvatarImage(String token, String ifNoneMatchHash) throws Exception {
        validateServerUrl(baseUrl);
        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + "/api/v1/profile/avatar");
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "image/png, image/jpeg, image/webp, image/*");
            conn.setRequestProperty("Connection", "close");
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
            byte[] data = readStreamBytesBounded(conn.getInputStream(), MAX_AVATAR_RESPONSE_BYTES);
            return new BinaryResult(code, data, etag, contentType, updatedAt);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ==================== HELPER SERIALIZZAZIONE STOCK ====================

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

    // ==================== MOTORE HTTP SICURO ====================

    private ApiResult request(String method, String path, String bearerToken,
                              JSONObject body, String methodOverride) throws Exception {
        validateServerUrl(baseUrl);

        long startedAt = System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod(method);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Connection", "close");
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
            if (code >= 300 && code < 400) {
                throw new Exception("Reindirizzamento non consentito su endpoint API.");
            }
            InputStream stream = (code >= 200 && code < 300)
                    ? conn.getInputStream()
                    : conn.getErrorStream();
            String raw = readStreamUtf8Bounded(stream, MAX_JSON_RESPONSE_BYTES);

            String dumpBody = path.contains("/auth/") ? "(risposta auth nascosta per sicurezza)" : raw;
            String meta = (methodOverride != null ? methodOverride : method) + " " + path
                    + "\nHTTP: " + code + " | Latenza: " + elapsedMs + " ms";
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

    private static byte[] readStreamBytesBounded(InputStream is, int maxBytes) throws Exception {
        if (is == null) return new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = is) {
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new Exception("Risposta del server oltre il limite di sicurezza.");
                }
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    private static String readStreamUtf8Bounded(InputStream is, int maxBytes) throws Exception {
        byte[] bytes = readStreamBytesBounded(is, maxBytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
