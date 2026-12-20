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
 * Ogni archivio {@code .zip} contiene:
 * <ul>
 *   <li>{@code config.conf}: tutte le impostazioni e il profilo dell'applicazione;</li>
 *   <li>{@code stock.xlsx}: l'intero inventario locale in formato Excel OOXML;</li>
 *   <li>{@code movements.json} (opzionale): lo storico completo della scheda Movimenti ({@code diff_history}).</li>
 * </ul>
 * Utilizzato sia dal widget Backup nelle Impostazioni sia dal flusso di recupero dati nel Wizard iniziale.
 */
public class BackupZipHelper {

    public static final String ENTRY_CONFIG = "config.conf";
    public static final String ENTRY_STOCK = "stock.xlsx";
    public static final String ENTRY_MOVEMENTS = "movements.json";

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

    /**
     * Genera un archivio {@code .zip} contenente {@code config.conf} e {@code stock.xlsx}
     * (senza movimenti) e restituisce il numero di articoli inclusi.
     */
    public static int exportBackupZip(OutputStream out, PrefsManager prefs, StockDbHelper db) throws IOException {
        return exportBackupZip(out, prefs, db, false).stockItemsExported;
    }

    /**
     * Genera un archivio {@code .zip} contenente {@code config.conf}, {@code stock.xlsx}
     * e, se richiesto, {@code movements.json} con lo storico della scheda Movimenti.
     */
    public static ExportResult exportBackupZip(OutputStream out, PrefsManager prefs, StockDbHelper db,
                                               boolean includeMovements) throws IOException {
        List<StockItem> items = db.getAllItems();
        byte[] confBytes = prefs.exportConfString().getBytes(StandardCharsets.UTF_8);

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

    /**
     * Legge un archivio {@code .zip} di backup, ripristina le impostazioni da qualsiasi file {@code .conf}
     * presente, sostituisce l'inventario locale con gli articoli estratti dal file {@code .xlsx} (o {@code .csv})
     * e, se presente {@code movements.json}, ripristina anche lo storico della scheda Movimenti.
     */
    public static ImportResult importBackupZip(InputStream in, PrefsManager prefs, StockDbHelper db) throws Exception {
        byte[] confBytes = null;
        byte[] stockBytes = null;
        byte[] movementsBytes = null;
        String stockName = ENTRY_STOCK;

        try (ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String rawName = entry.getName();
                if (entry.isDirectory() || rawName == null || rawName.contains("..")
                        || rawName.startsWith("__MACOSX/")) {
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
                    confBytes = readAllEntryBytes(zis);
                } else if ((lower.endsWith(".xlsx") || lower.endsWith(".csv")) && stockBytes == null) {
                    stockBytes = readAllEntryBytes(zis);
                    stockName = rawName;
                } else if ((baseName.equals(ENTRY_MOVEMENTS)
                        || baseName.equals("movimenti.json")
                        || baseName.equals("diff_history.json")) && movementsBytes == null) {
                    movementsBytes = readAllEntryBytes(zis);
                }
                zis.closeEntry();
            }
        }

        if (confBytes == null && stockBytes == null && movementsBytes == null) {
            throw new IllegalArgumentException(
                    "Il file .zip non contiene un backup valido (attesi config.conf, stock.xlsx e/o movements.json).");
        }

        int confApplied = 0;
        boolean hasConf = false;
        if (confBytes != null && confBytes.length > 0) {
            String confText = new String(confBytes, StandardCharsets.UTF_8);
            confApplied = prefs.importConfString(confText);
            hasConf = true;
        }

        int stockImported = 0;
        boolean hasStock = false;
        if (stockBytes != null && stockBytes.length > 0) {
            List<StockItem> parsed = ImportHelper.importFile(stockBytes, stockName);
            db.replaceAllItems(parsed);
            stockImported = parsed.size();
            hasStock = true;
        }

        int movementsImported = 0;
        boolean hasMovements = false;
        if (movementsBytes != null && movementsBytes.length > 0) {
            String movJson = new String(movementsBytes, StandardCharsets.UTF_8);
            movementsImported = db.replaceAllDiffEventsFromJson(movJson);
            hasMovements = true;
        }

        return new ImportResult(hasConf, hasStock, hasMovements, confApplied, stockImported, movementsImported);
    }

    private static byte[] readAllEntryBytes(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int read;
        while ((read = is.read(buf)) != -1) {
            baos.write(buf, 0, read);
        }
        return baos.toByteArray();
    }
}
