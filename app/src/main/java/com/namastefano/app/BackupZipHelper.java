package com.namastefano.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Gestore nativo dei pacchetti di backup completo {@code .zip} (senza librerie esterne).
 * <p>
 * Misure di sicurezza in lettura:
 * <ul>
 *   <li>rifiuta nomi entry con path traversal ({@code ..}), slash/backslash iniziali, lettere di disco o NUL;</li>
 *   <li>limita il numero massimo di entry ({@value #MAX_ZIP_ENTRIES}) e i byte totali decompressi
 *       contati durante la decompressione ({@value #MAX_TOTAL_UNCOMPRESSED_BYTES} byte) contro ZIP-bomb;</li>
 *   <li>per default l'esportazione non include la Gemini API Key in chiaro salvo scelta esplicita dell'utente.</li>
 * </ul>
 */
public class BackupZipHelper {

    public static final String ENTRY_CONFIG = "config.conf";
    public static final String ENTRY_STOCK = "stock.xlsx";
    public static final String ENTRY_MOVEMENTS = "movements.json";

    static final int MAX_ZIP_ENTRIES = 1024;
    static final long MAX_TOTAL_UNCOMPRESSED_BYTES = 64L * 1024 * 1024; // 64 MB max totali decompressi
    static final long MAX_ENTRY_BYTES = 20L * 1024 * 1024;              // 20 MB max per singolo file

    /** Risultato dell'esportazione di un pacchetto {@code .zip}. */
    public static class ExportResult {
        public final int stockItemsExported;
        public final boolean includedMovements;
        public final int movementsExported;

        public ExportResult(int stockItemsExported, boolean includedMovements, int movementsExported) {
            this.stockItemsExported = stockItemsExported;
            this.includedMovements = includedMovements;
            this.movementsExported = movementsExported;
        }
    }

    /** Risultato dell'importazione di un pacchetto {@code .zip}. */
    public static class ImportResult {
        public final boolean hasConf;
        public final boolean hasStock;
        public final boolean hasMovements;
        public final int confKeysApplied;
        public final int stockItemsImported;
        public final int movementsImported;

        public ImportResult(boolean hasConf, boolean hasStock, boolean hasMovements,
                            int confKeysApplied, int stockItemsImported, int movementsImported) {
            this.hasConf = hasConf;
            this.hasStock = hasStock;
            this.hasMovements = hasMovements;
            this.confKeysApplied = confKeysApplied;
            this.stockItemsImported = stockItemsImported;
            this.movementsImported = movementsImported;
        }
    }

    /** Valida il nome di una voce ZIP bloccando path traversal, percorsi assoluti, backslash, drive letter e NUL. */
    static boolean isSafeZipEntryName(String rawName) {
        if (rawName == null || rawName.isEmpty()) return false;
        if (rawName.indexOf('\0') >= 0) return false;
        if (rawName.startsWith("/") || rawName.startsWith("\\")) return false;
        if (rawName.contains("\\")) return false;
        if (rawName.length() >= 2 && Character.isLetter(rawName.charAt(0)) && rawName.charAt(1) == ':') {
            return false;
        }
        String[] segments = rawName.split("/");
        for (String seg : segments) {
            if ("..".equals(seg)) return false;
        }
        return true;
    }

    /** Genera un archivio {@code .zip} senza movimenti e senza segreti. */
    public static int exportBackupZip(OutputStream out, PrefsManager prefs, StockDbHelper db) throws IOException {
        return exportBackupZip(out, prefs, db, false, false).stockItemsExported;
    }

    /** Genera un archivio {@code .zip} con opzione movimenti e senza segreti. */
    public static ExportResult exportBackupZip(OutputStream out, PrefsManager prefs, StockDbHelper db,
                                               boolean includeMovements) throws IOException {
        return exportBackupZip(out, prefs, db, includeMovements, false);
    }

    /**
     * Genera un archivio {@code .zip} contenente {@code config.conf}, {@code stock.xlsx}
     * e, se richiesto, {@code movements.json} e/o la Gemini API Key in {@code config.conf}.
     */
    public static ExportResult exportBackupZip(OutputStream out, PrefsManager prefs, StockDbHelper db,
                                               boolean includeMovements, boolean includeSecrets) throws IOException {
        List<StockItem> items = db.getAllItems();
        byte[] confBytes = prefs.exportConfString(includeSecrets).getBytes(StandardCharsets.UTF_8);

        ByteArrayOutputStream xlsxBaos = new ByteArrayOutputStream();
        ExportHelper.exportXlsx(xlsxBaos, items);
        byte[] xlsxBytes = xlsxBaos.toByteArray();

        byte[] movementsBytes = null;
        int movementsCount = 0;
        if (includeMovements) {
            movementsCount = db.getDiffEventCount();
            movementsBytes = db.exportDiffHistoryJson().getBytes(StandardCharsets.UTF_8);
        }

        ZipOutputStream zos = new ZipOutputStream(out, StandardCharsets.UTF_8);
        try {
            ZipEntry confEntry = new ZipEntry(ENTRY_CONFIG);
            zos.putNextEntry(confEntry);
            zos.write(confBytes);
            zos.closeEntry();

            ZipEntry stockEntry = new ZipEntry(ENTRY_STOCK);
            zos.putNextEntry(stockEntry);
            zos.write(xlsxBytes);
            zos.closeEntry();

            if (includeMovements && movementsBytes != null) {
                ZipEntry movEntry = new ZipEntry(ENTRY_MOVEMENTS);
                zos.putNextEntry(movEntry);
                zos.write(movementsBytes);
                zos.closeEntry();
            }

            zos.finish();
            zos.flush();
        } finally {
            zos.close();
        }
        return new ExportResult(items.size(), includeMovements, movementsCount);
    }

    /** Contenitore estratto in modo sicuro da uno stream ZIP (testabile in isolamento su JVM). */
    static final class ExtractedBackup {
        final byte[] confBytes;
        final byte[] stockBytes;
        final String stockName;
        final byte[] movementsBytes;

        ExtractedBackup(byte[] confBytes, byte[] stockBytes, String stockName, byte[] movementsBytes) {
            this.confBytes = confBytes;
            this.stockBytes = stockBytes;
            this.stockName = stockName;
            this.movementsBytes = movementsBytes;
        }
    }

    /**
     * Estrae in modo difensivo le voci attese dallo stream ZIP verificando nomi percorso,
     * numero massimo di file e dimensione decompressa totale contata durante lo streaming.
     */
    static ExtractedBackup extractValidatedZip(InputStream in) throws Exception {
        byte[] confBytes = null;
        byte[] stockBytes = null;
        byte[] movementsBytes = null;
        String stockName = ENTRY_STOCK;

        int entryCount = 0;
        long[] totalDecompressed = {0L};

        try (ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw new SecurityException("Archivio .zip rifiutato: troppi file contenuti (limite 1024).");
                }

                String rawName = entry.getName();
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                if (!isSafeZipEntryName(rawName)) {
                    throw new SecurityException("Archivio .zip rifiutato: percorso non sicuro (" + rawName + ").");
                }
                if (rawName.startsWith("__MACOSX/")) {
                    zis.closeEntry();
                    continue;
                }

                String lower = rawName.toLowerCase(Locale.ROOT);
                String baseName = lower;
                int slash = baseName.lastIndexOf('/');
                if (slash >= 0) {
                    baseName = baseName.substring(slash + 1);
                }

                if (lower.endsWith(".conf") && confBytes == null) {
                    confBytes = readEntryBounded(zis, totalDecompressed);
                } else if ((lower.endsWith(".xlsx") || lower.endsWith(".csv")) && stockBytes == null) {
                    stockBytes = readEntryBounded(zis, totalDecompressed);
                    stockName = rawName;
                } else if ((baseName.equals(ENTRY_MOVEMENTS)
                        || baseName.equals("movimenti.json")
                        || baseName.equals("diff_history.json")) && movementsBytes == null) {
                    movementsBytes = readEntryBounded(zis, totalDecompressed);
                } else {
                    // Conta comunque i byte se si scarta la voce? Non serve decomprimere voci sconosciute
                    zis.closeEntry();
                    continue;
                }
                zis.closeEntry();
            }
        }

        if (confBytes == null && stockBytes == null && movementsBytes == null) {
            throw new IllegalArgumentException(
                    "Il file .zip non contiene un backup valido (attesi config.conf, stock.xlsx e/o movements.json).");
        }
        return new ExtractedBackup(confBytes, stockBytes, stockName, movementsBytes);
    }

    /**
     * Legge un archivio {@code .zip} di backup validandolo contro ZIP-bomb e path traversal,
     * poi ripristina impostazioni, stock e movimenti.
     */
    public static ImportResult importBackupZip(InputStream in, PrefsManager prefs, StockDbHelper db) throws Exception {
        ExtractedBackup extracted = extractValidatedZip(in);

        int confApplied = 0;
        boolean hasConf = false;
        if (extracted.confBytes != null && extracted.confBytes.length > 0) {
            String confText = new String(extracted.confBytes, StandardCharsets.UTF_8);
            confApplied = prefs.importConfString(confText);
            hasConf = true;
        }

        int stockImported = 0;
        boolean hasStock = false;
        if (extracted.stockBytes != null && extracted.stockBytes.length > 0) {
            List<StockItem> parsed = ImportHelper.importFile(extracted.stockBytes, extracted.stockName);
            db.replaceAllItems(parsed);
            stockImported = parsed.size();
            hasStock = true;
        }

        int movementsImported = 0;
        boolean hasMovements = false;
        if (extracted.movementsBytes != null && extracted.movementsBytes.length > 0) {
            String movJson = new String(extracted.movementsBytes, StandardCharsets.UTF_8);
            movementsImported = db.replaceAllDiffEventsFromJson(movJson);
            hasMovements = true;
        }

        return new ImportResult(hasConf, hasStock, hasMovements, confApplied, stockImported, movementsImported);
    }

    private static byte[] readEntryBounded(InputStream is, long[] totalDecompressed) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long entryBytes = 0L;
        int read;
        while ((read = is.read(buf)) != -1) {
            entryBytes += read;
            totalDecompressed[0] += read;
            if (entryBytes > MAX_ENTRY_BYTES || totalDecompressed[0] > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                throw new SecurityException(
                        "Archivio .zip rifiutato: dimensione decompressa oltre il limite di sicurezza (64 MB).");
            }
            baos.write(buf, 0, read);
        }
        return baos.toByteArray();
    }
}
