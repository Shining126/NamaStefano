package com.namastefano.app;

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
 * Misure di sicurezza applicate:
 * <ul>
 *   <li>riconoscimento del formato dai magic bytes reali (non solo dall'estensione);</li>
 *   <li>limite massimo di input ({@value #MAX_INPUT_BYTES} byte), numero massimo di voci ZIP
 *       ({@value #MAX_ZIP_ENTRIES}) e byte totali decompressi ({@value #MAX_TOTAL_UNCOMPRESSED_BYTES})
 *       contro ZIP-bomb in {@code .xlsx};</li>
 *   <li>rifiuto di percorsi ZIP non sicuri ({@code ..}, percorsi assoluti, backslash);</li>
 *   <li>disattivazione esplicita dell'elaborazione DOCTYPE/entità esterne su {@link XmlPullParser}.</li>
 * </ul>
 */
public class ImportHelper {

    static final int MAX_INPUT_BYTES = 20 * 1024 * 1024;               // 20 MB max input grezzo
    static final int MAX_ZIP_ENTRIES = 1024;
    static final long MAX_TOTAL_UNCOMPRESSED_BYTES = 64L * 1024 * 1024; // 64 MB max XML decompressi
    static final long MAX_ENTRY_BYTES = 20L * 1024 * 1024;              // 20 MB max per singolo XML

    /**
     * Rileva automaticamente il formato del file tramite magic bytes/estensione e ne estrae gli articoli.
     * Rifiuta esplicitamente il vecchio formato binario {@code .xls} (OLE2) e file oltre 20 MB.
     */
    public static List<StockItem> importFile(byte[] fileBytes, String fileName) throws Exception {
        if (fileBytes == null || fileBytes.length == 0) {
            throw new IllegalArgumentException("Il file selezionato è vuoto.");
        }
        if (fileBytes.length > MAX_INPUT_BYTES) {
            throw new IllegalArgumentException("File troppo grande (limite massimo 20 MB).");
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
            if (!isZip) {
                throw new IllegalArgumentException("Il file .xlsx selezionato non è un archivio ZIP valido.");
            }
            return parseXlsx(fileBytes);
        }
        return parseCsv(fileBytes);
    }

    // ==================== IMPORTAZIONE CSV ====================

    private static List<StockItem> parseCsv(byte[] data) {
        String text = new String(data, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }

        char delimiter = detectDelimiter(text);
        List<List<String>> rows = parseCsvRows(text, delimiter);
        return rowsToStockItems(rows);
    }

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

    private static List<StockItem> parseXlsx(byte[] data) throws Exception {
        byte[] sharedStringsXml = null;
        byte[] sheetXml = null;

        int entryCount = 0;
        long[] totalDecompressed = {0L};

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw new SecurityException("File .xlsx rifiutato: troppe voci interne (limite 1024).");
                }
                String name = entry.getName();
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                if (!BackupZipHelper.isSafeZipEntryName(name)) {
                    throw new SecurityException("File .xlsx rifiutato: percorso interno non sicuro.");
                }

                if ("xl/sharedStrings.xml".equals(name)) {
                    sharedStringsXml = readCurrentEntryBounded(zis, totalDecompressed);
                } else if ("xl/worksheets/sheet1.xml".equals(name)) {
                    sheetXml = readCurrentEntryBounded(zis, totalDecompressed);
                } else if (sheetXml == null
                        && name.startsWith("xl/worksheets/sheet")
                        && name.endsWith(".xml")) {
                    sheetXml = readCurrentEntryBounded(zis, totalDecompressed);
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

    private static byte[] readCurrentEntryBounded(InputStream is, long[] totalDecompressed) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        long entryBytes = 0L;
        int n;
        while ((n = is.read(buf)) != -1) {
            entryBytes += n;
            totalDecompressed[0] += n;
            if (entryBytes > MAX_ENTRY_BYTES || totalDecompressed[0] > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                throw new SecurityException(
                        "File .xlsx rifiutato: dimensione decompressa oltre il limite di sicurezza (64 MB).");
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /** Crea un {@link XmlPullParser} configurato senza elaborazione DOCTYPE/entità esterne (anti-XXE). */
    private static XmlPullParser createSafeXmlParser(byte[] xmlBytes) throws Exception {
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        } catch (Exception ignored) {
            // Alcune implementazioni Android disabilitano già DOCDECL di default e rifiutano il toggle
        }
        parser.setInput(new ByteArrayInputStream(xmlBytes), "UTF-8");
        return parser;
    }

    private static List<String> parseSharedStrings(byte[] xmlBytes) throws Exception {
        List<String> strings = new ArrayList<>();
        XmlPullParser parser = createSafeXmlParser(xmlBytes);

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

    private static List<List<String>> parseWorksheet(byte[] xmlBytes, List<String> sharedStrings)
            throws Exception {
        List<List<String>> rows = new ArrayList<>();
        XmlPullParser parser = createSafeXmlParser(xmlBytes);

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
                            // Indice sharedString non numerico: mantieni testo grezzo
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
            if (qty < 0) continue;

            items.add(new StockItem(0, codice, nome, memoria, colore, qty));
        }
        return items;
    }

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
