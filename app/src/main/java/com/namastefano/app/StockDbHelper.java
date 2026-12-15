package com.namastefano.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Gestore del database SQLite locale dell'applicazione ({@code namastefano_stock.db}).
 * <p>
 * Mantiene due tabelle principali:
 * <ul>
 *   <li>{@code stock}: stato corrente dell'inventario dei telefoni;</li>
 *   <li>{@code snapshots}: storico delle istantanee salvate in JSON per consultazione e ripristino.</li>
 * </ul>
 */
public class StockDbHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "namastefano_stock.db";
    private static final int DB_VERSION = 2;

    // Schema della tabella principale dell'inventario
    private static final String TABLE_STOCK = "stock";
    private static final String COL_ID = "id";
    private static final String COL_CODE = "codice_prodotto";
    private static final String COL_NAME = "nome_telefono";
    private static final String COL_MEMORY = "memoria";
    private static final String COL_COLOR = "colore";
    private static final String COL_QTY = "quantita";

    // Schema della tabella degli snapshot storici (introdotta dalla versione DB 2)
    private static final String TABLE_SNAPSHOTS = "snapshots";
    private static final String SCOL_ID = "id";
    private static final String SCOL_CREATED_AT = "created_at";
    private static final String SCOL_LABEL = "label";
    private static final String SCOL_BRAND = "brand";
    private static final String SCOL_SOURCE_FILE = "source_file";
    private static final String SCOL_ITEMS_JSON = "items_json";
    private static final String SCOL_ITEM_COUNT = "item_count";
    private static final String SCOL_TOTAL_PIECES = "total_pieces";

    /**
     * Metadati riassuntivi di uno snapshot salvato (senza caricare in memoria l'intero JSON degli articoli).
     */
    public static class SnapshotEntry {
        public final long id;
        public final long createdAt;
        public final String label;
        public final String brand;
        public final String sourceFile;
        public final int itemCount;
        public final int totalPieces;
        public final long sizeBytes;

        public SnapshotEntry(long id, long createdAt, String label, String brand,
                             String sourceFile, int itemCount, int totalPieces, long sizeBytes) {
            this.id = id;
            this.createdAt = createdAt;
            this.label = label;
            this.brand = brand;
            this.sourceFile = sourceFile;
            this.itemCount = itemCount;
            this.totalPieces = totalPieces;
            this.sizeBytes = sizeBytes;
        }
    }

    public StockDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    /**
     * Crea lo schema iniziale del database alla prima installazione.
     */
    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE " + TABLE_STOCK + " ("
                        + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                        + COL_CODE + " TEXT NOT NULL, "
                        + COL_NAME + " TEXT NOT NULL, "
                        + COL_MEMORY + " TEXT NOT NULL, "
                        + COL_COLOR + " TEXT NOT NULL, "
                        + COL_QTY + " INTEGER NOT NULL DEFAULT 0"
                        + ")"
        );
        createSnapshotsTable(db);
    }

    /**
     * Migra lo schema da versioni precedenti (v1 -> v2 aggiunge la tabella degli snapshot).
     */
    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            createSnapshotsTable(db);
        }
    }

    private void createSnapshotsTable(SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_SNAPSHOTS + " ("
                        + SCOL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                        + SCOL_CREATED_AT + " INTEGER NOT NULL, "
                        + SCOL_LABEL + " TEXT NOT NULL, "
                        + SCOL_BRAND + " TEXT NOT NULL, "
                        + SCOL_SOURCE_FILE + " TEXT NOT NULL, "
                        + SCOL_ITEMS_JSON + " TEXT NOT NULL, "
                        + SCOL_ITEM_COUNT + " INTEGER NOT NULL DEFAULT 0, "
                        + SCOL_TOTAL_PIECES + " INTEGER NOT NULL DEFAULT 0"
                        + ")"
        );
    }

    // ==================== STOCK ====================

    /**
     * Restituisce tutti gli articoli in stock ordinati alfabeticamente per nome, memoria e colore.
     */
    public List<StockItem> getAllItems() {
        List<StockItem> items = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        String orderBy = COL_NAME + " COLLATE NOCASE ASC, "
                + COL_MEMORY + " COLLATE NOCASE ASC, "
                + COL_COLOR + " COLLATE NOCASE ASC";

        try (Cursor c = db.query(TABLE_STOCK, null, null, null, null, null, orderBy)) {
            int idxId = c.getColumnIndexOrThrow(COL_ID);
            int idxCode = c.getColumnIndexOrThrow(COL_CODE);
            int idxName = c.getColumnIndexOrThrow(COL_NAME);
            int idxMem = c.getColumnIndexOrThrow(COL_MEMORY);
            int idxCol = c.getColumnIndexOrThrow(COL_COLOR);
            int idxQty = c.getColumnIndexOrThrow(COL_QTY);

            while (c.moveToNext()) {
                items.add(new StockItem(
                        c.getLong(idxId),
                        c.getString(idxCode),
                        c.getString(idxName),
                        c.getString(idxMem),
                        c.getString(idxCol),
                        c.getInt(idxQty)
                ));
            }
        }
        return items;
    }

    /** Inserisce un nuovo articolo nella tabella stock e restituisce l'ID assegnato. */
    public long insertItem(StockItem item) {
        SQLiteDatabase db = getWritableDatabase();
        return db.insert(TABLE_STOCK, null, toContentValues(item));
    }

    /** Aggiorna tutti i campi di un articolo esistente identificato dal suo {@code id}. */
    public int updateItem(StockItem item) {
        SQLiteDatabase db = getWritableDatabase();
        return db.update(TABLE_STOCK, toContentValues(item), COL_ID + " = ?",
                new String[]{String.valueOf(item.id)});
    }

    /**
     * Inserisce o aggiorna in blocco una lista di articoli all'interno di un'unica transazione:
     * se esiste già un articolo con stesso codice, colore e memoria (case-insensitive) viene aggiornato,
     * altrimenti viene inserito come nuovo record.
     */
    public void upsertAll(List<StockItem> items) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (StockItem item : items) {
                long existingId = findExistingId(db, item.codiceProdotto, item.colore, item.memoria);
                ContentValues cv = toContentValues(item);
                if (existingId != -1) {
                    db.update(TABLE_STOCK, cv, COL_ID + " = ?",
                            new String[]{String.valueOf(existingId)});
                } else {
                    db.insert(TABLE_STOCK, null, cv);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Elimina in una singola transazione tutti gli articoli i cui ID sono contenuti nel set. */
    public void deleteByIds(Set<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Long id : ids) {
                db.delete(TABLE_STOCK, COL_ID + " = ?", new String[]{String.valueOf(id)});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Svuota completamente la tabella dello stock corrente (senza toccare gli snapshot). */
    public void clearAll() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete(TABLE_STOCK, null, null);
    }

    /**
     * Sostituisce atomicamente l'intero contenuto della tabella {@code stock} in un'unica transazione
     * (usato durante il download completo dal server DiamondSync).
     */
    public void replaceAllItems(List<StockItem> items) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE_STOCK, null, null);
            if (items != null) {
                for (StockItem item : items) {
                    db.insert(TABLE_STOCK, null, toContentValues(item));
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Restituisce gli articoli corrispondenti al set di ID SQLite fornito (usato prima di eliminarli per inviare il diff sync). */
    public List<StockItem> getItemsByIds(Set<Long> ids) {
        List<StockItem> result = new ArrayList<>();
        if (ids == null || ids.isEmpty()) return result;
        for (StockItem item : getAllItems()) {
            if (ids.contains(item.id)) {
                result.add(item);
            }
        }
        return result;
    }

    /**
     * Applica atomicamente le modifiche confermate dal confronto AI (nuovi inserimenti,
     * aggiornamenti quantità ed eliminazioni di articoli non più presenti).
     */
    public void applyDiff(List<StockItem> toInsert, List<StockItem> toUpdate, Set<Long> toDeleteIds) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (toInsert != null) {
                for (StockItem item : toInsert) {
                    db.insert(TABLE_STOCK, null, toContentValues(item));
                }
            }
            if (toUpdate != null) {
                for (StockItem item : toUpdate) {
                    db.update(TABLE_STOCK, toContentValues(item), COL_ID + " = ?",
                            new String[]{String.valueOf(item.id)});
                }
            }
            if (toDeleteIds != null) {
                for (Long id : toDeleteIds) {
                    db.delete(TABLE_STOCK, COL_ID + " = ?", new String[]{String.valueOf(id)});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ==================== SNAPSHOT (RECUPERO E STORICO) ====================

    /**
     * Serializza la lista di articoli in JSON e la salva come nuovo snapshot datato.
     * Calcola automaticamente il numero di modelli e il totale dei pezzi.
     */
    public long saveSnapshot(String label, String brand, String sourceFile, List<StockItem> items) {
        return saveSnapshotWithTimestamp(System.currentTimeMillis(), label, brand, sourceFile, items);
    }

    /**
     * Salva uno snapshot con timestamp esplicito (usato sia in locale per allineamento con il server
     * sia durante il download da Diamond Sync System). Evita duplicati con stesso {@code created_at} e {@code label}.
     */
    public long saveSnapshotWithTimestamp(long createdAt, String label, String brand,
                                          String sourceFile, List<StockItem> items) {
        String safeLabel = label != null ? label : "Snapshot";
        long safeTs = createdAt > 0 ? createdAt : System.currentTimeMillis();
        if (hasSnapshot(safeTs, safeLabel)) {
            return -1L;
        }
        JSONArray arr = new JSONArray();
        int totalPieces = 0;

        if (items != null) {
            for (StockItem item : items) {
                try {
                    int qty = item.quantita != null ? item.quantita : 0;
                    totalPieces += qty;
                    JSONObject obj = new JSONObject();
                    obj.put("codice_prodotto", item.codiceProdotto);
                    obj.put("nome_telefono", item.nomeTelefono);
                    obj.put("memoria", item.memoria);
                    obj.put("colore", item.colore);
                    obj.put("quantita", qty);
                    arr.put(obj);
                } catch (Exception ignored) {
                }
            }
        }

        ContentValues cv = new ContentValues();
        cv.put(SCOL_CREATED_AT, safeTs);
        cv.put(SCOL_LABEL, safeLabel);
        cv.put(SCOL_BRAND, brand != null ? brand : "");
        cv.put(SCOL_SOURCE_FILE, sourceFile != null ? sourceFile : "");
        cv.put(SCOL_ITEMS_JSON, arr.toString());
        cv.put(SCOL_ITEM_COUNT, items != null ? items.size() : 0);
        cv.put(SCOL_TOTAL_PIECES, totalPieces);

        return getWritableDatabase().insert(TABLE_SNAPSHOTS, null, cv);
    }

    /** Verifica se esiste già uno snapshot locale con lo stesso timestamp e la stessa etichetta. */
    public boolean hasSnapshot(long createdAt, String label) {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT 1 FROM " + TABLE_SNAPSHOTS + " WHERE " + SCOL_CREATED_AT + " = ? AND " + SCOL_LABEL + " = ? LIMIT 1",
                new String[]{String.valueOf(createdAt), label != null ? label : ""})) {
            return c.moveToFirst();
        }
    }

    /** Restituisce il payload JSON grezzo {@code items_json} di uno snapshot (usato per upload su Diamond Sync System). */
    public String getSnapshotItemsJson(long snapshotId) {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query(TABLE_SNAPSHOTS, new String[]{SCOL_ITEMS_JSON},
                SCOL_ID + " = ?", new String[]{String.valueOf(snapshotId)}, null, null, null)) {
            if (c.moveToFirst()) {
                String json = c.getString(0);
                return json != null ? json : "[]";
            }
        } catch (Exception ignored) {
        }
        return "[]";
    }

    /**
     * Recupera l'elenco dei metadati di tutti gli snapshot dal più recente al più vecchio,
     * includendo la dimensione stimata del payload JSON tramite {@code LENGTH(items_json)}.
     */
    public List<SnapshotEntry> getAllSnapshots() {
        List<SnapshotEntry> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        String sql = "SELECT " + SCOL_ID + ", " + SCOL_CREATED_AT + ", " + SCOL_LABEL + ", "
                + SCOL_BRAND + ", " + SCOL_SOURCE_FILE + ", " + SCOL_ITEM_COUNT + ", "
                + SCOL_TOTAL_PIECES + ", LENGTH(" + SCOL_ITEMS_JSON + ") "
                + "FROM " + TABLE_SNAPSHOTS + " "
                + "ORDER BY " + SCOL_CREATED_AT + " DESC, " + SCOL_ID + " DESC";

        try (Cursor c = db.rawQuery(sql, null)) {
            while (c.moveToNext()) {
                list.add(new SnapshotEntry(
                        c.getLong(0),
                        c.getLong(1),
                        c.getString(2),
                        c.getString(3),
                        c.getString(4),
                        c.getInt(5),
                        c.getInt(6),
                        c.getLong(7)
                ));
            }
        }
        return list;
    }

    /** Restituisce il numero totale di snapshot archiviati. */
    public int getSnapshotCount() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_SNAPSHOTS, null)) {
            if (c.moveToFirst()) return c.getInt(0);
        }
        return 0;
    }

    /** Restituisce lo spazio complessivo (in byte) occupato dai JSON degli snapshot. */
    public long getSnapshotsTotalBytes() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT COALESCE(SUM(LENGTH(" + SCOL_ITEMS_JSON + ")), 0) FROM " + TABLE_SNAPSHOTS, null)) {
            if (c.moveToFirst()) return c.getLong(0);
        }
        return 0;
    }

    /** Deserializza e restituisce la lista completa di {@link StockItem} contenuta in uno snapshot. */
    public List<StockItem> getSnapshotItems(long snapshotId) {
        List<StockItem> items = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query(TABLE_SNAPSHOTS, new String[]{SCOL_ITEMS_JSON},
                SCOL_ID + " = ?", new String[]{String.valueOf(snapshotId)}, null, null, null)) {
            if (c.moveToFirst()) {
                String json = c.getString(0);
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    items.add(new StockItem(
                            0,
                            obj.optString("codice_prodotto", ""),
                            obj.optString("nome_telefono", ""),
                            obj.optString("memoria", ""),
                            obj.optString("colore", ""),
                            obj.optInt("quantita", 0)
                    ));
                }
            }
        } catch (Exception ignored) {
        }
        return items;
    }

    /**
     * Ripristina lo stock corrente sostituendolo integralmente con gli articoli di uno snapshot
     * all'interno di una transazione atomica.
     *
     * @return numero di articoli ripristinati.
     */
    public int restoreSnapshot(long snapshotId) {
        List<StockItem> items = getSnapshotItems(snapshotId);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE_STOCK, null, null);
            for (StockItem item : items) {
                db.insert(TABLE_STOCK, null, toContentValues(item));
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return items.size();
    }

    /** Elimina un singolo snapshot identificato dal suo ID. */
    public void deleteSnapshot(long snapshotId) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete(TABLE_SNAPSHOTS, SCOL_ID + " = ?", new String[]{String.valueOf(snapshotId)});
    }

    /** Elimina tutti gli snapshot ed esegue {@code VACUUM} per compattare fisicamente il file DB. */
    public void clearAllSnapshots() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete(TABLE_SNAPSHOTS, null, null);
        try {
            db.execSQL("VACUUM");
        } catch (Exception ignored) {
        }
    }

    // ==================== HELPER PRIVATI ====================

    /**
     * Cerca un articolo già presente con corrispondenza case-insensitive su codice, colore e memoria.
     * Restituisce l'ID trovato oppure -1 se non presente.
     */
    private long findExistingId(SQLiteDatabase db, String code, String color, String memory) {
        String sel = "LOWER(" + COL_CODE + ") = LOWER(?) AND LOWER(" + COL_COLOR
                + ") = LOWER(?) AND LOWER(" + COL_MEMORY + ") = LOWER(?)";
        try (Cursor c = db.query(TABLE_STOCK, new String[]{COL_ID}, sel,
                new String[]{code, color, memory}, null, null, null)) {
            if (c.moveToFirst()) {
                return c.getLong(0);
            }
        }
        return -1;
    }

    /** Converte un {@link StockItem} in {@link ContentValues} pronti per insert/update SQLite. */
    private ContentValues toContentValues(StockItem item) {
        ContentValues cv = new ContentValues();
        cv.put(COL_CODE, item.codiceProdotto);
        cv.put(COL_NAME, item.nomeTelefono);
        cv.put(COL_MEMORY, item.memoria);
        cv.put(COL_COLOR, item.colore);
        cv.put(COL_QTY, item.quantita != null ? item.quantita : 0);
        return cv;
    }
}