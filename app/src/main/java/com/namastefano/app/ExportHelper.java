package com.namastefano.app;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Esportatore nativo dell'inventario in formato {@code .csv} (compatibile con Excel italiano)
 * e {@code .xlsx} (archivio OOXML generato direttamente via {@link ZipOutputStream} senza librerie esterne).
 */
public class ExportHelper {

    /**
     * Esporta gli articoli in formato CSV separato da punto e virgola ({@code ;}) con BOM UTF-8,
     * in modo che Microsoft Excel in lingua italiana apra correttamente colonne e caratteri accentati.
     */
    public static void exportCsv(OutputStream out, List<StockItem> items) throws IOException {
        // BOM UTF-8 per apertura corretta con caratteri speciali in Excel italiano
        out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});

        StringBuilder sb = new StringBuilder();
        sb.append("Codice Prodotto;Nome Telefono;Memoria;Colore;Quantita\r\n");

        for (StockItem item : items) {
            sb.append(csvCell(item.codiceProdotto)).append(';')
                    .append(csvCell(item.nomeTelefono)).append(';')
                    .append(csvCell(item.memoria)).append(';')
                    .append(csvCell(item.colore)).append(';')
                    .append(item.quantita != null ? item.quantita : 0)
                    .append("\r\n");
        }

        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /**
     * Genera un file Excel {@code .xlsx} minimale e conforme allo standard OOXML,
     * completo di foglio "Stock", intestazione formattata (testo bianco grassetto su sfondo blu)
     * e larghezze colonna preimpostate.
     */
    public static void exportXlsx(OutputStream out, List<StockItem> items) throws IOException {
        ZipOutputStream zos = new ZipOutputStream(out, StandardCharsets.UTF_8);

        // 1) Manifest dei Content Types OOXML
        writeEntry(zos, "[Content_Types].xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                        + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                        + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                        + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                        + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                        + "</Types>");

        // 2) Relazione root -> workbook
        writeEntry(zos, "_rels/.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                        + "</Relationships>");

        // 3) Definizione workbook e foglio "Stock"
        writeEntry(zos, "xl/workbook.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                        + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                        + "<sheets><sheet name=\"Stock\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                        + "</workbook>");

        // 4) Relazioni interne del workbook (foglio + stili)
        writeEntry(zos, "xl/_rels/workbook.xml.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                        + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                        + "</Relationships>");

        // 5) Foglio stili: xf 0 = normale, xf 1 = intestazione grassetto bianca su sfondo blu #1F4E78
        writeEntry(zos, "xl/styles.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                        + "<fonts count=\"2\">"
                        + "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
                        + "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>"
                        + "</fonts>"
                        + "<fills count=\"3\">"
                        + "<fill><patternFill patternType=\"none\"/></fill>"
                        + "<fill><patternFill patternType=\"gray125\"/></fill>"
                        + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF1F4E78\"/><bgColor indexed=\"64\"/></patternFill></fill>"
                        + "</fills>"
                        + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                        + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                        + "<cellXfs count=\"2\">"
                        + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                        + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/>"
                        + "</cellXfs>"
                        + "</styleSheet>");

        // 6) Contenuto del foglio: larghezza colonne + intestazione + righe articoli
        StringBuilder sheet = new StringBuilder();
        sheet.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                .append("<cols>")
                .append("<col min=\"1\" max=\"1\" width=\"24\" customWidth=\"1\"/>")
                .append("<col min=\"2\" max=\"2\" width=\"28\" customWidth=\"1\"/>")
                .append("<col min=\"3\" max=\"3\" width=\"12\" customWidth=\"1\"/>")
                .append("<col min=\"4\" max=\"4\" width=\"16\" customWidth=\"1\"/>")
                .append("<col min=\"5\" max=\"5\" width=\"12\" customWidth=\"1\"/>")
                .append("</cols>")
                .append("<sheetData>");

        // Intestazione (riga 1, stile bold blu)
        sheet.append("<row r=\"1\">")
                .append(xlsxStrCell("A1", "Codice Prodotto", true))
                .append(xlsxStrCell("B1", "Nome Telefono", true))
                .append(xlsxStrCell("C1", "Memoria", true))
                .append(xlsxStrCell("D1", "Colore", true))
                .append(xlsxStrCell("E1", "Quantita", true))
                .append("</row>");

        int rowNum = 2;
        for (StockItem item : items) {
            int qty = item.quantita != null ? item.quantita : 0;
            sheet.append("<row r=\"").append(rowNum).append("\">")
                    .append(xlsxStrCell("A" + rowNum, item.codiceProdotto, false))
                    .append(xlsxStrCell("B" + rowNum, item.nomeTelefono, false))
                    .append(xlsxStrCell("C" + rowNum, item.memoria, false))
                    .append(xlsxStrCell("D" + rowNum, item.colore, false))
                    .append("<c r=\"E").append(rowNum).append("\"><v>").append(qty).append("</v></c>")
                    .append("</row>");
            rowNum++;
        }

        sheet.append("</sheetData></worksheet>");
        writeEntry(zos, "xl/worksheets/sheet1.xml", sheet.toString());

        zos.finish();
        zos.flush();
    }

    /** Scrive un singolo file XML all'interno dell'archivio ZIP {@code .xlsx}. */
    private static void writeEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    /** Costruisce una cella stringa OOXML di tipo {@code inlineStr} (proteggendo da formula injection). */
    private static String xlsxStrCell(String ref, String value, boolean header) {
        String style = header ? " s=\"1\"" : "";
        String safe = header ? (value != null ? value : "") : sanitizeFormulaCell(value);
        return "<c r=\"" + ref + "\"" + style + " t=\"inlineStr\"><is><t>"
                + escapeXml(safe) + "</t></is></c>";
    }

    /** Neutralizza eventuale Excel/CSV Formula Injection preponendo un apostrofo alle celle di testo libero. */
    static String sanitizeFormulaCell(String s) {
        if (s == null || s.isEmpty()) return "";
        char first = s.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + s;
        }
        return s;
    }

    /** Effettua l'escape delle 5 entità XML riservate per evitare file corrotti. */
    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    /** Racchiude tra virgolette una cella CSV se contiene separatori, virgolette o newline (con difesa anti-formula). */
    static String csvCell(String s) {
        String safe = sanitizeFormulaCell(s);
        if (safe.contains(";") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }
}