package com.stefanneithor.app;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Parser nativo (senza librerie esterne) per importare l'inventario da file {@code .csv} o {@code .xlsx}.
 * <p>
 * Per i file {@code .xlsx} (archivi ZIP OOXML) legge direttamente {@code xl/sharedStrings.xml}
 * e il primo foglio di lavoro tramite {@link ZipInputStream} e {@link XmlPullParser}.
 * Le colonne attese sono nell'ordine: Codice Prodotto, Nome Telefono, Memoria, Colore, Quantità.
 */
public class ImportHelper {

    /**
     * Rileva automaticamente il formato del file tramite magic bytes/estensione e ne estrae gli articoli.
     * Rifiuta esplicitamente il vecchio formato binario {@code .xls} (OLE2).
     */
    public static List<StockItem> importFile(byte[] fileBytes, String fileName) throws Exception {
        if (fileBytes == null || fileBytes.length == 0) {
            throw new IllegalArgumentException("Il file selezionato è vuoto.");
        }

        // Rileva la firma binaria OLE2 (D0 CF 11 E0) tipica dei vecchi file Excel 97-2003 (.xls)
        if (fileBytes.length >= 4
                && (fileBytes[0] & 0xFF) == 0xD0
                && (fileBytes[1] & 0xFF) == 0xCF
                && (fileBytes[2] & 0xFF) == 0x11
                && (fileBytes[3] & 0xFF) == 0xE0) {
            throw new IllegalArgumentException(
                    "Il vecchio formato binario .xls (Excel 97-2003) non è supportato. "
                            + "Salvalo come .xlsx o .csv.");
        }

        // Firma ZIP ("PK" = 0x50 0x4B) usata dai file Excel moderni .xlsx
        boolean isZip = fileBytes.length >= 2
                && fileBytes[0] == 0x50
                && fileBytes[1] == 0x4B;
        String lowerName = fileName != null ? fileName.toLowerCase(Locale.ROOT) : "";

        if (isZip || lowerName.endsWith(".xlsx")) {
            return parseXlsx(fileBytes);
        }
        return parseCsv(fileBytes);
    }

    // ==================== IMPORTAZIONE CSV ====================

    /** Decodifica un CSV UTF-8 (rimuovendo eventuale BOM) rilevando il separatore tra ';' e ','. */
    private static List<StockItem> parseCsv(byte[] data) {
        String text = new String(data, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }

        char delimiter = detectDelimiter(text);
        List<List<String>> rows = parseCsvRows(text, delimiter);
        return rowsToStockItems(rows);
    }

    /** Conta ';' e ',' sulla prima riga utile fuori dalle virgolette per scegliere il delimitatore. */
    private static char detectDelimiter(String text) {
        int semi = 0;
        int comma = 0;
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (!inQuotes) {
                if (c == '\n' || c == '\r') {
                    if (semi > 0 || comma > 0) break;
                } else if (c == ';') {
                    semi++;
                } else if (c == ',') {
                    comma++;
                }
            }
        }
        return semi >= comma ? ';' : ',';
    }

    /** Parser CSV RFC-4180 che gestisce campi tra virgolette, virgolette doppie ("") e newline CRLF/LF. */
    private static List<List<String>> parseCsvRows(String text, char delimiter) {
        List<List<String>> rows = new ArrayList<>();
        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;

        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == delimiter) {
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                } else if (c == '\r' || c == '\n') {
                    if (c == '\r' && i + 1 < len && text.charAt(i + 1) == '\n') {
                        i++;
                    }
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                    if (!isRowEmpty(currentRow)) {
                        rows.add(currentRow);
                    }
                    currentRow = new ArrayList<>();
                } else {
                    field.append(c);
                }
            }
        }

        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString().trim());
            if (!isRowEmpty(currentRow)) {
                rows.add(currentRow);
            }
        }
        return rows;
    }

    // ==================== IMPORTAZIONE XLSX ====================

    /** Estrae dallo ZIP OOXML la tabella delle stringhe condivise e l'XML del foglio principale. */
    private static List<StockItem> parseXlsx(byte[] data) throws Exception {
        byte[] sharedStringsXml = null;
        byte[] sheetXml = null;

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if ("xl/sharedStrings.xml".equals(name)) {
                    sharedStringsXml = readCurrentEntry(zis);
                } else if ("xl/worksheets/sheet1.xml".equals(name)) {
                    sheetXml = readCurrentEntry(zis);
                } else if (sheetXml == null
                        && name.startsWith("xl/worksheets/sheet")
                        && name.endsWith(".xml")) {
                    sheetXml = readCurrentEntry(zis);
                }
                zis.closeEntry();
            }
        }

        if (sheetXml == null) {
            throw new IllegalArgumentException("Foglio Excel non trovato all'interno del file .xlsx.");
        }

        List<String> sharedStrings = sharedStringsXml != null
                ? parseSharedStrings(sharedStringsXml)
                : new ArrayList<>();

        List<List<String>> rows = parseWorksheet(sheetXml, sharedStrings);
        return rowsToStockItems(rows);
    }

    private static byte[] readCurrentEntry(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /** Legge {@code xl/sharedStrings.xml} concatenando tutti i nodi {@code <t>} di ciascun elemento {@code <si>}. */
    private static List<String> parseSharedStrings(byte[] xmlBytes) throws Exception {
        List<String> strings = new ArrayList<>();
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        parser.setInput(new ByteArrayInputStream(xmlBytes), "UTF-8");

        boolean inSi = false;
        StringBuilder current = new StringBuilder();

        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                String tag = stripPrefix(parser.getName());
                if ("si".equals(tag)) {
                    inSi = true;
                    current.setLength(0);
                } else if (inSi && "t".equals(tag)) {
                    current.append(parser.nextText());
                }
            } else if (event == XmlPullParser.END_TAG) {
                String tag = stripPrefix(parser.getName());
                if ("si".equals(tag)) {
                    strings.add(current.toString());
                    inSi = false;
                }
            }
            event = parser.next();
        }
        return strings;
    }

    /**
     * Analizza {@code sheet1.xml} ricostruendo ogni riga in base al riferimento colonna ({@code r="A1"}),
     * risolvendo gli indici delle stringhe condivise ({@code t="s"}) e riempiendo eventuali celle vuote intermedie.
     */
    private static List<List<String>> parseWorksheet(byte[] xmlBytes, List<String> sharedStrings)
            throws Exception {
        List<List<String>> rows = new ArrayList<>();
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        parser.setInput(new ByteArrayInputStream(xmlBytes), "UTF-8");

        List<String> currentRow = null;
        int nextColIdx = 0;
        int currentColIdx = 0;
        String cellType = "";
        boolean inCell = false;
        StringBuilder cellVal = new StringBuilder();

        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                String tag = stripPrefix(parser.getName());
                if ("row".equals(tag)) {
                    currentRow = new ArrayList<>();
                    nextColIdx = 0;
                } else if ("c".equals(tag) && currentRow != null) {
                    String ref = parser.getAttributeValue(null, "r");
                    cellType = parser.getAttributeValue(null, "t");
                    if (cellType == null) cellType = "";

                    int parsedCol = colIndexFromRef(ref);
                    currentColIdx = (parsedCol >= 0) ? parsedCol : nextColIdx;
                    nextColIdx = currentColIdx + 1;

                    cellVal.setLength(0);
                    inCell = true;
                } else if (inCell && ("v".equals(tag) || "t".equals(tag))) {
                    cellVal.append(parser.nextText());
                }
            } else if (event == XmlPullParser.END_TAG) {
                String tag = stripPrefix(parser.getName());
                if ("c".equals(tag) && inCell && currentRow != null) {
                    String raw = cellVal.toString();
                    String resolved = raw;
                    if ("s".equals(cellType)) {
                        try {
                            int idx = Integer.parseInt(raw.trim());
                            if (idx >= 0 && idx < sharedStrings.size()) {
                                resolved = sharedStrings.get(idx);
                            }
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    while (currentRow.size() <= currentColIdx) {
                        currentRow.add("");
                    }
                    currentRow.set(currentColIdx, resolved.trim());
                    inCell = false;
                } else if ("row".equals(tag) && currentRow != null) {
                    if (!isRowEmpty(currentRow)) {
                        rows.add(currentRow);
                    }
                    currentRow = null;
                }
            }
            event = parser.next();
        }
        return rows;
    }

    // ==================== CONVERSIONE RIGHE -> STOCKITEM ====================

    /**
     * Converte la matrice testuale in {@link StockItem}, saltando automaticamente la riga di intestazione
     * se riconosciuta ed escludendo righe vuote o con quantità negativa.
     */
    private static List<StockItem> rowsToStockItems(List<List<String>> rows) {
        List<StockItem> items = new ArrayList<>();
        if (rows.isEmpty()) return items;

        int startIdx = isHeaderRow(rows.get(0)) ? 1 : 0;
        for (int i = startIdx; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            String codice = getCell(row, 0);
            String nome = getCell(row, 1);
            String memoria = getCell(row, 2);
            String colore = getCell(row, 3);
            int qty = parseQuantity(getCell(row, 4));

            if (codice.isEmpty() && nome.isEmpty()) continue;
            // Ignora i prodotti con giacenza negativa (es. -1 o 1-)
            if (qty < 0) continue;

            items.add(new StockItem(0, codice, nome, memoria, colore, qty));
        }
        return items;
    }

    /** Euristica per riconoscere se la prima riga contiene intestazioni di colonna. */
    private static boolean isHeaderRow(List<String> row) {
        String c0 = getCell(row, 0).toLowerCase(Locale.ROOT);
        String c1 = getCell(row, 1).toLowerCase(Locale.ROOT);
        String c4 = getCell(row, 4).toLowerCase(Locale.ROOT);
        return c0.contains("codice") || c0.contains("materiale")
                || c1.contains("nome") || c1.contains("telefono") || c1.contains("modello")
                || c4.contains("quantit");
    }

    private static String getCell(List<String> row, int idx) {
        if (idx < 0 || idx >= row.size()) return "";
        String v = row.get(idx);
        return v != null ? v.trim() : "";
    }

    /** Converte una cella quantità in intero supportando virgola decimale e segno meno finale SAP ("1-"). */
    private static int parseQuantity(String raw) {
        if (raw == null || raw.trim().isEmpty()) return 0;
        try {
            String clean = raw.trim().replace(",", ".");
            if (clean.endsWith("-") && clean.length() > 1) {
                clean = "-" + clean.substring(0, clean.length() - 1).trim();
            }
            return (int) Math.round(Double.parseDouble(clean));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean isRowEmpty(List<String> row) {
        for (String cell : row) {
            if (cell != null && !cell.trim().isEmpty()) return false;
        }
        return true;
    }

    /** Converte un riferimento di colonna Excel (es. "A1" -> 0, "E2" -> 4, "AA1" -> 26) in indice 0-based. */
    private static int colIndexFromRef(String ref) {
        if (ref == null || ref.isEmpty()) return -1;
        int col = 0;
        boolean foundLetter = false;
        for (int i = 0; i < ref.length(); i++) {
            char ch = ref.charAt(i);
            if (ch >= 'A' && ch <= 'Z') {
                col = col * 26 + (ch - 'A' + 1);
                foundLetter = true;
            } else if (ch >= 'a' && ch <= 'z') {
                col = col * 26 + (ch - 'a' + 1);
                foundLetter = true;
            } else {
                break;
            }
        }
        return foundLetter ? (col - 1) : -1;
    }

    private static String stripPrefix(String name) {
        if (name == null) return "";
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }
}