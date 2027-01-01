package com.namastefano.app;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Client HTTP nativo (basato su {@link HttpURLConnection}) per inviare documenti PDF o immagini
 * di tabulati di magazzino all'API Messages di **Anthropic Claude** ed estrarne gli articoli
 * nello stesso formato {@link GeminiClient.AnalysisResult} condiviso con il motore Gemini.
 * <p>
 * Misure di sicurezza applicate:
 * <ul>
 *   <li>verifica obbligatoria del consenso privacy specifico per Anthropic Claude (seconda barriera);</li>
 *   <li>API Key inviata esclusivamente nell'header {@code x-api-key} con redirect bloccati
 *       ({@code setInstanceFollowRedirects(false)});</li>
 *   <li>limiti di dimensione in uscita (18 MB) e in risposta (4 MB), max 3 tentativi e supporto {@code Retry-After};</li>
 *   <li>fallback automatico su modelli Claude Sonnet/Haiku + discovery dinamica via {@code GET /v1/models}.</li>
 * </ul>
 */
public class ClaudeClient {

    private static final String MESSAGES_URL = "https://api.anthropic.com/v1/messages";
    private static final String MODELS_LIST_URL = "https://api.anthropic.com/v1/models?limit=50";
    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final String PRIMARY_MODEL = "claude-sonnet-5-6";
    private static final String FALLBACK_MODEL = "claude-haiku-5-5";
    private static final int MAX_OUTPUT_TOKENS = 16384;

    /**
     * Verifica consenso privacy Claude, API Key e dimensione payload, invia il documento
     * all'API Anthropic Messages (con redirect bloccati e fallback limitato a max 3 tentativi)
     * e converte l'output JSON in {@link GeminiClient.AnalysisResult}.
     */
    public static GeminiClient.AnalysisResult analyzeDocument(byte[] fileBytes, String mimeType,
                                                              String apiKey, String activeBrand,
                                                              boolean privacyConsentAccepted)
            throws Exception {
        if (!privacyConsentAccepted) {
            throw new IllegalStateException(
                    "Consenso privacy Anthropic Claude non attivo. Attivalo in Impostazioni → Informazioni → Informativa Privacy prima di analizzare.");
        }
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Inserisci prima la tua Claude API Key nelle Impostazioni.");
        }
        if (fileBytes == null || fileBytes.length == 0) {
            throw new IllegalArgumentException("Il file selezionato è vuoto.");
        }
        if (fileBytes.length > GeminiClient.MAX_INPUT_BYTES) {
            throw new IllegalArgumentException("File troppo grande (limite 18 MB).");
        }

        String safeKey = apiKey.trim();
        String safeMime = normalizeSupportedMime(mimeType);
        String base64Data = Base64.encodeToString(fileBytes, Base64.NO_WRAP);

        List<String> modelsToTry = new ArrayList<>();
        modelsToTry.add(PRIMARY_MODEL);
        modelsToTry.add(FALLBACK_MODEL);
        boolean fallbacksLoaded = false;

        Exception primaryError = null;
        int attemptsUsed = 0;

        for (int mIdx = 0; mIdx < modelsToTry.size() && attemptsUsed < GeminiClient.MAX_TOTAL_ATTEMPTS; mIdx++) {
            String model = modelsToTry.get(mIdx);
            attemptsUsed++;
            long startedAt = System.currentTimeMillis();
            HttpURLConnection conn = null;
            try {
                byte[] payloadBytes = buildRequestBody(model, base64Data, safeMime, activeBrand)
                        .toString().getBytes(StandardCharsets.UTF_8);

                conn = (HttpURLConnection) new URL(MESSAGES_URL).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(25_000);
                conn.setReadTimeout(180_000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setRequestProperty("x-api-key", safeKey);
                conn.setRequestProperty("anthropic-version", ANTHROPIC_VERSION);
                conn.setRequestProperty("Connection", "close");
                conn.setFixedLengthStreamingMode(payloadBytes.length);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payloadBytes);
                }

                int code = conn.getResponseCode();
                long elapsedMs = System.currentTimeMillis() - startedAt;

                if (code >= 300 && code < 400) {
                    AppLogger.w("CLAUDE", "Redirect HTTP " + code + " bloccato per sicurezza su " + model);
                    throw new Exception("Richiesta bloccata: reindirizzamento non consentito verso un altro host.");
                }

                InputStream stream = (code >= 200 && code < 300)
                        ? conn.getInputStream()
                        : conn.getErrorStream();
                String responseBody = GeminiClient.readAllBounded(stream, GeminiClient.MAX_RESPONSE_BYTES);

                String meta = "Provider: Anthropic Claude | Model: " + model
                        + "\nHTTP: " + code
                        + " | Latenza: " + elapsedMs + " ms"
                        + "\nMIME: " + safeMime
                        + " | File: " + (fileBytes.length / 1024) + " KB";
                AppLogger.setLastAiDump(PrefsManager.AI_PROVIDER_CLAUDE, meta, responseBody);

                if (code >= 200 && code < 300) {
                    GeminiClient.AnalysisResult parsed = parseItemsFromResponse(responseBody);
                    AppLogger.ok("CLAUDE", "Analisi completata (" + model + ") in " + elapsedMs + " ms: "
                            + parsed.items.size() + " validi, " + parsed.ignoredNegativeCount + " ignorati (<0)");
                    return parsed;
                }

                String apiErr = extractApiError(responseBody);
                AppLogger.w("CLAUDE", "HTTP " + code + " su " + model + " (" + elapsedMs + " ms)");

                boolean transientOverload = (code == 529 || code == 503 || code == 500 || code == 502 || code == 504);
                boolean modelNotFound = (code == 404);

                if (transientOverload || modelNotFound) {
                    if (primaryError == null) {
                        if (transientOverload) {
                            primaryError = new Exception(
                                    "I server Anthropic Claude sono momentaneamente sovraccarichi (HTTP " + code + "). Riprova tra qualche secondo.");
                        } else {
                            primaryError = new Exception("Modello Claude non disponibile (" + model + ", HTTP 404).");
                        }
                    }
                    if (attemptsUsed < GeminiClient.MAX_TOTAL_ATTEMPTS && mIdx + 1 >= modelsToTry.size() && !fallbacksLoaded) {
                        fallbacksLoaded = true;
                        appendDiscoveredFallbacks(modelsToTry, safeKey);
                    }
                    if (attemptsUsed < GeminiClient.MAX_TOTAL_ATTEMPTS && mIdx + 1 < modelsToTry.size()) {
                        long waitMs = GeminiClient.computeRetryDelayMs(conn.getHeaderField("Retry-After"), attemptsUsed);
                        AppLogger.i("CLAUDE", "Passo al modello di fallback: " + modelsToTry.get(mIdx + 1)
                                + " (attesa " + waitMs + " ms)");
                        sleepQuietly(waitMs);
                        continue;
                    }
                    throw primaryError;
                }

                AppLogger.e("CLAUDE", "HTTP " + code + " (" + elapsedMs + " ms)", null);
                if (code == 429) {
                    throw new Exception("Limite richieste o credito Anthropic Claude momentaneamente raggiunto (HTTP 429). Verifica il saldo su Anthropic Console.");
                }
                if (code == 401 || code == 403) {
                    throw new Exception("Chiave Anthropic Claude non valida o non autorizzata (HTTP " + code + "). Controllala nelle Impostazioni.");
                }
                if (code == 400 && apiErr.toLowerCase(Locale.ROOT).contains("credit")) {
                    throw new Exception("Credito API Anthropic insufficiente: ricarica il tuo account su Anthropic Console.");
                }
                throw new Exception("Errore Claude API (HTTP " + code + "): " + apiErr);
            } catch (UnknownHostException | ConnectException e) {
                long elapsedMs = System.currentTimeMillis() - startedAt;
                AppLogger.w("CLAUDE", "Errore rete/DNS su " + model + " (" + elapsedMs + " ms)");
                Exception netErr = new Exception(
                        "Impossibile raggiungere i server Anthropic Claude (errore DNS o connessione Internet assente). Controlla Wi-Fi o dati mobili e riprova.");
                if (mIdx == 0 && attemptsUsed < GeminiClient.MAX_TOTAL_ATTEMPTS) {
                    sleepQuietly(1500L);
                    continue;
                }
                throw netErr;
            } catch (SocketTimeoutException | SocketException e) {
                long elapsedMs = System.currentTimeMillis() - startedAt;
                AppLogger.w("CLAUDE", "Connessione interrotta/timeout su " + model + " dopo " + elapsedMs + " ms");
                if (primaryError == null) {
                    primaryError = new Exception(
                            "Connessione verso Anthropic Claude interrotta o troppo lenta. Riprova tra qualche secondo (oppure dividi il foglio in due foto).");
                }
                if (attemptsUsed < GeminiClient.MAX_TOTAL_ATTEMPTS && mIdx + 1 >= modelsToTry.size() && !fallbacksLoaded) {
                    fallbacksLoaded = true;
                    appendDiscoveredFallbacks(modelsToTry, safeKey);
                }
                if (attemptsUsed < GeminiClient.MAX_TOTAL_ATTEMPTS && mIdx + 1 < modelsToTry.size()) {
                    AppLogger.i("CLAUDE", "Passo al fallback dopo timeout/abort: " + modelsToTry.get(mIdx + 1));
                    continue;
                }
                throw primaryError;
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        throw (primaryError != null ? primaryError : new Exception("Analisi Claude non riuscita. Riprova tra poco."));
    }

    /** Interroga {@code GET /v1/models} su Anthropic per trovare un modello Sonnet/Haiku attivo se gli ID statici cambiano. */
    private static void appendDiscoveredFallbacks(List<String> target, String apiKey) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(MODELS_LIST_URL).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(10_000);
            conn.setRequestProperty("x-api-key", apiKey);
            conn.setRequestProperty("anthropic-version", ANTHROPIC_VERSION);
            conn.setRequestProperty("Accept", "application/json");
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) return;

            String body = GeminiClient.readAllBounded(conn.getInputStream(), GeminiClient.MAX_RESPONSE_BYTES);
            JSONArray data = new JSONObject(body).optJSONArray("data");
            if (data == null) return;

            String pickedSonnet = null;
            String pickedHaiku = null;
            for (int i = 0; i < data.length(); i++) {
                JSONObject m = data.optJSONObject(i);
                if (m == null) continue;
                String id = m.optString("id", "").trim();
                String lower = id.toLowerCase(Locale.ROOT);
                if (id.isEmpty() || target.contains(id)) continue;
                if (pickedSonnet == null && lower.contains("sonnet")) {
                    pickedSonnet = id;
                } else if (pickedHaiku == null && lower.contains("haiku")) {
                    pickedHaiku = id;
                }
            }
            String chosen = pickedSonnet != null ? pickedSonnet : pickedHaiku;
            if (chosen != null) {
                target.add(chosen);
                AppLogger.i("CLAUDE", "Fallback dinamico scoperto da /v1/models: " + chosen);
            }
        } catch (Exception e) {
            AppLogger.w("CLAUDE", "Discovery modelli fallback saltata");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Costruisce il payload JSON per {@code POST /v1/messages} supportando sia immagini sia PDF in Base64. */
    static JSONObject buildRequestBody(String model, String base64Data, String mimeType, String brand)
            throws Exception {
        String prompt = GeminiClient.buildExtractionPrompt(brand);

        JSONObject source = new JSONObject();
        source.put("type", "base64");
        source.put("media_type", mimeType);
        source.put("data", base64Data);

        JSONObject mediaBlock = new JSONObject();
        mediaBlock.put("type", "application/pdf".equals(mimeType) ? "document" : "image");
        mediaBlock.put("source", source);

        JSONObject textBlock = new JSONObject();
        textBlock.put("type", "text");
        textBlock.put("text", prompt);

        JSONArray contentArr = new JSONArray();
        contentArr.put(mediaBlock);
        contentArr.put(textBlock);

        JSONObject userMsg = new JSONObject();
        userMsg.put("role", "user");
        userMsg.put("content", contentArr);

        JSONArray messages = new JSONArray();
        messages.put(userMsg);

        JSONObject root = new JSONObject();
        root.put("model", model);
        root.put("max_tokens", MAX_OUTPUT_TOKENS);
        root.put("temperature", 0);
        root.put("system", "Sei un motore deterministico di estrazione inventari. Rispondi esclusivamente con un array JSON valido conforme allo schema richiesto, senza markdown né testo aggiuntivo.");
        root.put("messages", messages);
        return root;
    }

    /** Estrae l'array JSON dalla risposta Messages API di Anthropic usando il parser difensivo condiviso. */
    static GeminiClient.AnalysisResult parseItemsFromResponse(String responseBody) throws Exception {
        JSONObject root = new JSONObject(responseBody);
        String stopReason = root.optString("stop_reason", "");
        if ("max_tokens".equalsIgnoreCase(stopReason)) {
            throw new Exception("Il foglio ha troppi articoli per una singola risposta: prova a dividerlo in due foto.");
        }

        JSONArray content = root.optJSONArray("content");
        if (content == null || content.length() == 0) {
            throw new Exception("Risposta vuota da Anthropic Claude.");
        }

        StringBuilder textBuilder = new StringBuilder();
        for (int i = 0; i < content.length(); i++) {
            JSONObject block = content.optJSONObject(i);
            if (block != null && "text".equals(block.optString("type", ""))) {
                textBuilder.append(block.optString("text", ""));
            }
        }
        String rawText = textBuilder.toString().trim();
        if (rawText.isEmpty()) {
            throw new Exception("Nessun dato JSON nella risposta di Anthropic Claude.");
        }
        return GeminiClient.parseItemsJsonArrayText(rawText);
    }

    private static String normalizeSupportedMime(String mimeType) {
        if (mimeType == null) return "image/jpeg";
        String m = mimeType.trim().toLowerCase(Locale.ROOT);
        if ("application/pdf".equals(m)
                || "image/jpeg".equals(m)
                || "image/png".equals(m)
                || "image/webp".equals(m)
                || "image/gif".equals(m)) {
            return m;
        }
        return "image/jpeg";
    }

    private static String extractApiError(String body) {
        try {
            JSONObject obj = new JSONObject(body);
            JSONObject err = obj.optJSONObject("error");
            if (err != null) {
                return AppLogger.sanitizeLogLine(err.optString("message", "Errore API"));
            }
        } catch (Exception ignored) {
        }
        return "Errore sconosciuto";
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
