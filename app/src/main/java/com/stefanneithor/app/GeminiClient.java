package com.stefanneithor.app;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Client HTTP nativo (basato su {@link HttpURLConnection}) per inviare documenti PDF o immagini
 * di tabulati di magazzino all'API REST di Google Gemini ed estrarne gli articoli in formato JSON strutturato.
 * <p>
 * Utilizza {@code responseMimeType: "application/json"} e un {@code responseSchema} rigido
 * per vincolare l'output del modello ai 5 campi di {@link StockItem}.
 */
public class GeminiClient {
    private static final String MODEL_ID = "gemini-3.8-flash";
    private static final String ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/" + MODEL_ID + ":generateContent";

    /**
     * Risultato dell'analisi AI: lista degli articoli validi estratti e conteggio di quelli scartati
     * automaticamente perché aventi giacenza negativa (es. righe SAP "1-" o "-1").
     */
    public static class AnalysisResult {
        public final List<StockItem> items;
        public final int ignoredNegativeCount;

        public AnalysisResult(List<StockItem> items, int ignoredNegativeCount) {
            this.items = items;
            this.ignoredNegativeCount = ignoredNegativeCount;
        }
    }

    /**
     * Codifica il file in Base64, esegue la chiamata POST verso Gemini (timeout lettura 3 minuti)
     * e converte la risposta JSON in {@link AnalysisResult}.
     * Deve essere invocato su un thread di background.
     *
     * @param fileBytes   contenuto binario del PDF o dell'immagine già ottimizzata (max 18 MB).
     * @param mimeType    MIME type del payload (es. {@code application/pdf} o {@code image/jpeg}).
     * @param apiKey      chiave API personale di Google AI Studio.
     * @param activeBrand brand attivo usato solo come suggerimento per righe troncate.
     */
    public static AnalysisResult analyzeDocument(byte[] fileBytes, String mimeType,
                                                 String apiKey, String activeBrand)
            throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Inserisci prima la tua Gemini API Key nelle Impostazioni.");
        }
        if (fileBytes == null || fileBytes.length == 0) {
            throw new IllegalArgumentException("Il file selezionato è vuoto.");
        }
        if (fileBytes.length > 18 * 1024 * 1024) {
            throw new IllegalArgumentException("File troppo grande (limite 18 MB).");
        }

        String safeMime = (mimeType == null || mimeType.trim().isEmpty())
                ? "application/pdf"
                : mimeType.trim();

        long startedAt = System.currentTimeMillis();
        String base64Data = Base64.encodeToString(fileBytes, Base64.NO_WRAP);
        JSONObject payload = buildRequestBody(base64Data, safeMime, activeBrand);

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(180000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("x-goog-api-key", apiKey.trim());

            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            long elapsedMs = System.currentTimeMillis() - startedAt;
            InputStream stream = (code >= 200 && code < 300)
                    ? conn.getInputStream()
                    : conn.getErrorStream();
            String responseBody = readAll(stream);

            // Registra i metadati e la risposta grezza per l'ispettore della scheda Debug
            String meta = "Model: " + MODEL_ID
                    + "\nHTTP: " + code
                    + " | Latenza: " + elapsedMs + " ms"
                    + "\nMIME: " + safeMime
                    + " | File: " + (fileBytes.length / 1024) + " KB"
                    + " | Brand hint: " + (activeBrand != null ? activeBrand : "");
            AppLogger.setLastGeminiDump(meta, responseBody);

            if (code < 200 || code >= 300) {
                String apiErr = extractApiError(responseBody);
                AppLogger.e("GEMINI", "HTTP " + code + " (" + elapsedMs + " ms): " + apiErr, null);
                throw new Exception("Errore Gemini API (HTTP " + code + "): " + apiErr);
            }

            AnalysisResult parsed = parseItemsFromResponse(responseBody);
            AppLogger.ok("GEMINI", "Analisi completata in " + elapsedMs + " ms: "
                    + parsed.items.size() + " validi, " + parsed.ignoredNegativeCount + " ignorati (<0)");
            return parsed;
        } catch (SocketTimeoutException e) {
            long elapsedMs = System.currentTimeMillis() - startedAt;
            AppLogger.setLastGeminiDump(
                    "Model: " + MODEL_ID + "\nTIMEOUT dopo " + elapsedMs + " ms | MIME: " + safeMime,
                    e.toString());
            AppLogger.e("GEMINI", "Timeout dopo " + elapsedMs + " ms", e);
            throw new Exception(
                    "Timeout risposta Gemini (il foglio contiene molte righe o il server è lento). Riprova oppure dividi il foglio in due foto.");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Costruisce il payload JSON completo per {@code generateContent}, includendo:
     * <ul>
     *   <li>il prompt dettagliato con le regole di estrazione per tabulati di magazzino/SAP;</li>
     *   <li>il documento allegato come {@code inlineData} in Base64;</li>
     *   <li>la {@code generationConfig} con temperatura 0 e {@code responseSchema} strutturato.</li>
     * </ul>
     */
    private static JSONObject buildRequestBody(String base64Data, String mimeType, String brand)
            throws Exception {
        String safeBrand = (brand != null && !brand.trim().isEmpty()) ? brand.trim() : "";

        String prompt =
                "Analizza questo documento o fotografia di un tabulato di magazzino ed estrai TUTTE le righe prodotto visibili in formato JSON.\n\n"
                + "REGOLA FONDAMENTALE SUL BRAND:\n"
                + "- Estrai SEMPRE tutti i prodotti presenti nella tabella di QUALSIASI marca (Samsung, Google, Xiaomi, Motorola, Apple, Honor, OPPO, Realme, ecc.).\n"
                + "- NON filtrare e NON escludere MAI righe in base al brand. "
                + (safeBrand.isEmpty()
                        ? "\n\n"
                        : "Il brand preferito dall'utente (" + safeBrand + ") serve SOLO come suggerimento nel caso il nome del produttore sia omesso in una riga troncata, ma se nel foglio compare un'altra marca riporta fedelmente quella presente nel foglio.\n\n")
                + "Restituisci ESCLUSIVAMENTE un array JSON valido (senza testo aggiuntivo e senza blocchi markdown) "
                + "in cui ogni oggetto contiene SOLO questi 5 campi:\n"
                + "- \"codice_prodotto\": stringa\n"
                + "- \"nome_telefono\": stringa\n"
                + "- \"memoria\": stringa\n"
                + "- \"colore\": stringa\n"
                + "- \"quantita\": numero intero (o null se illeggibile)\n\n"
                + "Regole di estrazione per ogni riga:\n"
                + "1. codice_prodotto: prendilo dalla colonna del codice articolo/materiale (es. \"Materiale\", \"Articolo\", \"SKU\"). "
                + "Se il codice va a capo su due righe, uniscilo senza spazi. Evita errori tra O/0 e I/L/1 controllando la coerenza della riga. Se non esiste colonna codice, usa \"\".\n"
                + "2. nome_telefono: prendilo dalla descrizione del prodotto (es. \"Testo breve materiale\") e puliscilo "
                + "(es. \"Samsung Galaxy S25 Ultra\", \"Google Pixel 11 Pro\", \"Xiaomi Redmi Note 14\", \"Motorola Edge 60\"). "
                + "Rimuovi codici interni/varianti di magazzino, capacità di memoria e colore. Se la descrizione è troncata, ricostruisci il modello incrociandolo con codice_prodotto.\n"
                + "3. memoria: estrai solo il taglio di archiviazione in formato compatto senza spazi (es. \"64GB\", \"128GB\", \"256GB\", \"512GB\", \"1TB\"). "
                + "Se è indicato RAM+ROM (es. 8/256), estrai la memoria di archiviazione (\"256GB\"). Se non presente, usa \"\".\n"
                + "4. colore: estrai il nome del colore con iniziale maiuscola (es. \"Black\", \"Titanium Gray\", \"Obsidian\", \"Blue\", \"Green\"). "
                + "Non unire mai colori diversi sulla stessa riga. Se il colore non è indicato, usa \"N/D\".\n"
                + "5. quantita: leggi SOLO il numero nella colonna \"Ut. lib.\" / \"Lib. ut.\" (la prima colonna numerica di giacenza subito a destra della descrizione del modello). "
                + "Restituiscilo come numero intero. ATTENZIONE AI NEGATIVI SAP: se il numero ha un segno meno a destra (es. \"1-\", \"2-\") o a sinistra (es. \"-1\"), "
                + "restituisci il numero intero negativo esatto (-1, -2): i prodotti con quantità negativa verranno poi ignorati automaticamente dall'app. "
                + "Ignora tutte le colonne numeriche successive (Non lib., Bloccato, Transito, Resi, gruppi merci, ecc.). "
                + "Se un valore è tagliato o illeggibile, imposta null invece di inventarlo.\n\n"
                + "Ignora le intestazioni di tabella, le righe di totale e qualsiasi colonna non richiesta (Div, Mag, ZHAW, ecc.).";

        JSONObject textPart = new JSONObject();
        textPart.put("text", prompt);

        JSONObject inlineData = new JSONObject();
        inlineData.put("mimeType", mimeType);
        inlineData.put("data", base64Data);

        JSONObject filePart = new JSONObject();
        filePart.put("inlineData", inlineData);

        JSONArray parts = new JSONArray();
        parts.put(textPart);
        parts.put(filePart);

        JSONObject content = new JSONObject();
        content.put("parts", parts);

        JSONArray contents = new JSONArray();
        contents.put(content);

        // Schema JSON strutturato imposto al modello per garantire output deterministico e parsabile
        JSONObject props = new JSONObject();
        props.put("codice_prodotto", new JSONObject().put("type", "STRING"));
        props.put("nome_telefono", new JSONObject().put("type", "STRING"));
        props.put("memoria", new JSONObject().put("type", "STRING"));
        props.put("colore", new JSONObject().put("type", "STRING"));
        props.put("quantita", new JSONObject().put("type", "INTEGER").put("nullable", true));

        JSONArray required = new JSONArray();
        required.put("codice_prodotto");
        required.put("nome_telefono");
        required.put("memoria");
        required.put("colore");
        required.put("quantita");

        JSONObject itemSchema = new JSONObject();
        itemSchema.put("type", "OBJECT");
        itemSchema.put("properties", props);
        itemSchema.put("required", required);

        JSONObject responseSchema = new JSONObject();
        responseSchema.put("type", "ARRAY");
        responseSchema.put("items", itemSchema);

        JSONObject genConfig = new JSONObject();
        genConfig.put("temperature", 0);
        genConfig.put("maxOutputTokens", 16384);
        genConfig.put("responseMimeType", "application/json");
        genConfig.put("responseSchema", responseSchema);

        JSONObject root = new JSONObject();
        root.put("contents", contents);
        root.put("generationConfig", genConfig);
        return root;
    }

    /**
     * Estrae e valida l'array JSON dalla risposta Gemini:
     * gestisce l'eventuale troncamento {@code MAX_TOKENS}, rimuove eventuali fence markdown,
     * normalizza i segni meno a destra tipici di SAP (es. "1-" -> -1) e filtra le quantità negative.
     */
    private static AnalysisResult parseItemsFromResponse(String responseBody) throws Exception {
        JSONObject root = new JSONObject(responseBody);
        JSONArray candidates = root.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) {
            throw new Exception("Risposta vuota da Gemini.");
        }

        JSONObject firstCandidate = candidates.getJSONObject(0);
        String finishReason = firstCandidate.optString("finishReason", "");
        if ("MAX_TOKENS".equalsIgnoreCase(finishReason)) {
            throw new Exception("Il foglio ha troppi articoli per una singola risposta: prova a dividerlo in due foto.");
        }

        JSONObject content = firstCandidate.optJSONObject("content");
        if (content == null) {
            throw new Exception("Risposta incompleta da Gemini (" + finishReason + ").");
        }

        JSONArray parts = content.optJSONArray("parts");
        if (parts == null || parts.length() == 0) {
            throw new Exception("Nessun dato JSON nella risposta di Gemini.");
        }

        // Rimozione difensiva di eventuali blocchi ```json ... ``` nel caso il modello li includa
        String rawJson = parts.getJSONObject(0).optString("text", "").trim();
        if (rawJson.startsWith("```")) {
            int firstNewline = rawJson.indexOf('\n');
            if (firstNewline != -1) {
                rawJson = rawJson.substring(firstNewline + 1);
            }
            if (rawJson.endsWith("```")) {
                rawJson = rawJson.substring(0, rawJson.length() - 3);
            }
            rawJson = rawJson.trim();
        }

        JSONArray array = new JSONArray(rawJson);
        List<StockItem> result = new ArrayList<>();
        int ignoredNegative = 0;

        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.getJSONObject(i);
            String codice = obj.optString("codice_prodotto", "").trim();
            String nome = obj.optString("nome_telefono", "").trim();
            String memoria = obj.optString("memoria", "").trim();
            String colore = obj.optString("colore", "").trim();

            if (codice.isEmpty() && nome.isEmpty()) continue;

            // Parsing robusto della quantità: supporta Number, String, null e formato SAP con "-" finale
            Integer qty = null;
            if (!obj.isNull("quantita")) {
                Object qVal = obj.opt("quantita");
                if (qVal instanceof Number) {
                    qty = ((Number) qVal).intValue();
                } else if (qVal instanceof String) {
                    String s = ((String) qVal).trim();
                    if (s.endsWith("-") && s.length() > 1) {
                        s = "-" + s.substring(0, s.length() - 1).trim();
                    }
                    if (!s.isEmpty()) {
                        try {
                            qty = Integer.parseInt(s);
                        } catch (NumberFormatException ignored) {
                            qty = null;
                        }
                    }
                }
            }

            // Gli articoli con giacenza negativa vengono esclusi automaticamente dallo stock
            if (qty != null && qty < 0) {
                ignoredNegative++;
                continue;
            }

            result.add(new StockItem(0, codice, nome, memoria, colore, qty));
        }

        return new AnalysisResult(result, ignoredNegative);
    }

    private static String readAll(InputStream is) throws Exception {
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

    /** Estrae il messaggio leggibile dal campo {@code error.message} restituito dalle API Google. */
    private static String extractApiError(String body) {
        try {
            JSONObject obj = new JSONObject(body);
            JSONObject err = obj.optJSONObject("error");
            if (err != null) {
                return err.optString("message", body);
            }
        } catch (Exception ignored) {
        }
        return body.isEmpty() ? "Errore sconosciuto" : body;
    }
}