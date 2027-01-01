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
    private static final int DB_VERSION = 3;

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

    // Schema della tabella storico confronti / roadmap giornaliera (introdotta dalla versione DB 3)
    private static final String TABLE_DIFF_HISTORY = "diff_history";
    private static final String HCOL_ID = "id";
    private static final String HCOL_CREATED_AT = "created_at";
    private static final String HCOL_EVENT_TYPE = "event_type";
    private static final String HCOL_LABEL = "label";
    private static final String HCOL_BRAND = "brand";
    private static final String HCOL_SOURCE_FILE = "source_file";
    private static final String HCOL_INC_COUNT = "increase_count";
    private static final String HCOL_DEC_COUNT = "decrease_count";
    private static final String HCOL_NEW_COUNT = "new_count";
    private static final String HCOL_DEL_COUNT = "delete_count";
    private static final String HCOL_NET_DELTA = "net_delta";
    private static final String HCOL_CHANGES_JSON = "changes_json";

    /** Singola variazione di un modello registrata in un evento della roadmap giornaliera. */
    public static class DiffChangeItem {
        public final String changeType; // "INCREASE", "DECREASE", "NEW_ITEM", "REMOVED"
        public final String codice;
        public final String nome;
        public final String memoria;
        public final String colore;
        public final int oldQty;
        public final int newQty;
        public final int delta;

        public DiffChangeItem(String changeType, String codice, String nome, String memoria,
                              String colore, int oldQty, int newQty) {
            this.changeType = changeType != null ? changeType : "UPDATED";
            this.codice = codice != null ? codice : "";
            this.nome = nome != null ? nome : "";
            this.memoria = memoria != null ? memoria : "";
            this.colore = colore != null ? colore : "";
            this.oldQty = Math.max(0, oldQty);
            this.newQty = Math.max(0, newQty);
            this.delta = this.newQty - this.oldQty;
        }

        public String getDisplayTitle() {
            return memoria.isEmpty() ? nome : (nome + " " + memoria);
        }
    }

    /** Evento registrato nella roadmap giornaliera (confronto AI, verifica senza differenze o modifica manuale). */
    public static class DiffHistoryEvent {
        public final long id;
        public final long createdAt;
        public final String eventType; // "AI_DIFF", "AI_CHECK_UNCHANGED", "AI_INIT", "MANUAL"
        public final String label;
        public final String brand;
        public final String sourceFile;
        public final int increaseCount;
        public final int decreaseCount;
        public final int newCount;
        public final int deleteCount;
        public final int netDelta;
        public final List<DiffChangeItem> changes;

        public DiffHistoryEvent(long id, long createdAt, String eventType, String label, String brand,
                                String sourceFile, int increaseCount, int decreaseCount, int newCount,
                                int deleteCount, int netDelta, List<DiffChangeItem> changes) {
            this.id = id;
            this.createdAt = createdAt;
            this.eventType = eventType != null ? eventType : "AI_DIFF";
            this.label = label != null ? label : "Confronto";
            this.brand = brand != null ? brand : "";
            this.sourceFile = sourceFile != null ? sourceFile : "";
            this.increaseCount = increaseCount;
            this.decreaseCount = decreaseCount;
            this.newCount = newCount;
            this.deleteCount = deleteCount;
            this.netDelta = netDelta;
            this.changes = changes != null ? changes : new ArrayList<>();
        }
    }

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
        createDiffHistoryTable(db);
    }

    /**
     * Migra lo schema da versioni precedenti (v1 -> v2 snapshot, v2 -> v3 roadmap giornaliera diff_history).
     */
    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            createSnapshotsTable(db);
        }
        if (oldVersion < 3) {
            createDiffHistoryTable(db);
        }
    }

    private void createDiffHistoryTable(SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_DIFF_HISTORY + " ("
                        + HCOL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                        + HCOL_CREATED_AT + " INTEGER NOT NULL, "
                        + HCOL_EVENT_TYPE + " TEXT NOT NULL, "
                        + HCOL_LABEL + " TEXT NOT NULL, "
                        + HCOL_BRAND + " TEXT NOT NULL, "
                        + HCOL_SOURCE_FILE + " TEXT NOT NULL, "
                        + HCOL_INC_COUNT + " INTEGER NOT NULL DEFAULT 0, "
                        + HCOL_DEC_COUNT + " INTEGER NOT NULL DEFAULT 0, "
                        + HCOL_NEW_COUNT + " INTEGER NOT NULL DEFAULT 0, "
                        + HCOL_DEL_COUNT + " INTEGER NOT NULL DEFAULT 0, "
                        + HCOL_NET_DELTA + " INTEGER NOT NULL DEFAULT 0, "
                        + HCOL_CHANGES_JSON + " TEXT NOT NULL"
                        + ")"
        );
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

    // ==================== ROADMAP GIORNALIERA DIFFERENZE (DIARIO) ====================

    /** Registra un nuovo evento di confronto o movimento nello storico giornaliero (Diario). */
    public long saveDiffEvent(long createdAt, String eventType, String label, String brand,
                              String sourceFile, List<DiffChangeItem> changes) {
        int inc = 0;
        int dec = 0;
        int added = 0;
        int removed = 0;
        int netDelta = 0;
        JSONArray arr = new JSONArray();

        if (changes != null) {
            for (DiffChangeItem ch : changes) {
                if ("INCREASE".equals(ch.changeType)) inc++;
                else if ("DECREASE".equals(ch.changeType)) dec++;
                else if ("NEW_ITEM".equals(ch.changeType)) added++;
                else if ("REMOVED".equals(ch.changeType)) removed++;
                netDelta += ch.delta;
                try {
                    JSONObject o = new JSONObject();
                    o.put("type", ch.changeType);
                    o.put("codice", ch.codice);
                    o.put("nome", ch.nome);
                    o.put("memoria", ch.memoria);
                    o.put("colore", ch.colore);
                    o.put("old_qty", ch.oldQty);
                    o.put("new_qty", ch.newQty);
                    arr.put(o);
                } catch (Exception ignored) {
                }
            }
        }

        ContentValues cv = new ContentValues();
        cv.put(HCOL_CREATED_AT, createdAt > 0 ? createdAt : System.currentTimeMillis());
        cv.put(HCOL_EVENT_TYPE, eventType != null ? eventType : "AI_DIFF");
        cv.put(HCOL_LABEL, label != null ? label : "Confronto");
        cv.put(HCOL_BRAND, brand != null ? brand : "");
        cv.put(HCOL_SOURCE_FILE, sourceFile != null ? sourceFile : "");
        cv.put(HCOL_INC_COUNT, inc);
        cv.put(HCOL_DEC_COUNT, dec);
        cv.put(HCOL_NEW_COUNT, added);
        cv.put(HCOL_DEL_COUNT, removed);
        cv.put(HCOL_NET_DELTA, netDelta);
        cv.put(HCOL_CHANGES_JSON, arr.toString());
        return getWritableDatabase().insert(TABLE_DIFF_HISTORY, null, cv);
    }

    /** Restituisce tutti gli eventi della roadmap giornaliera dal più recente al più vecchio. */
    public List<DiffHistoryEvent> getAllDiffEvents() {
        List<DiffHistoryEvent> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        String orderBy = HCOL_CREATED_AT + " DESC, " + HCOL_ID + " DESC";
        try (Cursor c = db.query(TABLE_DIFF_HISTORY, null, null, null, null, null, orderBy)) {
            int iId = c.getColumnIndexOrThrow(HCOL_ID);
            int iTs = c.getColumnIndexOrThrow(HCOL_CREATED_AT);
            int iType = c.getColumnIndexOrThrow(HCOL_EVENT_TYPE);
            int iLbl = c.getColumnIndexOrThrow(HCOL_LABEL);
            int iBr = c.getColumnIndexOrThrow(HCOL_BRAND);
            int iSrc = c.getColumnIndexOrThrow(HCOL_SOURCE_FILE);
            int iInc = c.getColumnIndexOrThrow(HCOL_INC_COUNT);
            int iDec = c.getColumnIndexOrThrow(HCOL_DEC_COUNT);
            int iNew = c.getColumnIndexOrThrow(HCOL_NEW_COUNT);
            int iDel = c.getColumnIndexOrThrow(HCOL_DEL_COUNT);
            int iNet = c.getColumnIndexOrThrow(HCOL_NET_DELTA);
            int iJson = c.getColumnIndexOrThrow(HCOL_CHANGES_JSON);

            while (c.moveToNext()) {
                List<DiffChangeItem> changes = new ArrayList<>();
                try {
                    JSONArray arr = new JSONArray(c.getString(iJson));
                    for (int k = 0; k < arr.length(); k++) {
                        JSONObject o = arr.optJSONObject(k);
                        if (o == null) continue;
                        changes.add(new DiffChangeItem(
                                o.optString("type", "UPDATED"),
                                o.optString("codice", ""),
                                o.optString("nome", ""),
                                o.optString("memoria", ""),
                                o.optString("colore", ""),
                                o.optInt("old_qty", 0),
                                o.optInt("new_qty", 0)
                        ));
                    }
                } catch (Exception ignored) {
                }
                list.add(new DiffHistoryEvent(
                        c.getLong(iId),
                        c.getLong(iTs),
                        c.getString(iType),
                        c.getString(iLbl),
                        c.getString(iBr),
                        c.getString(iSrc),
                        c.getInt(iInc),
                        c.getInt(iDec),
                        c.getInt(iNew),
                        c.getInt(iDel),
                        c.getInt(iNet),
                        changes
                ));
            }
        }
        return list;
    }

    /** Elimina un singolo evento dal Diario. */
    public void deleteDiffEvent(long eventId) {
        getWritableDatabase().delete(TABLE_DIFF_HISTORY, HCOL_ID + " = ?", new String[]{String.valueOf(eventId)});
    }

    /** Svuota completamente lo storico del Diario. */
    public void clearDiffHistory() {
        getWritableDatabase().delete(TABLE_DIFF_HISTORY, null, null);
    }

    /** Elimina atomicamente tutti i dati di tutte le tabelle locali ed esegue VACUUM (usato da "Cancella tutto"). */
    public void clearAllTables() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE_STOCK, null, null);
            db.delete(TABLE_SNAPSHOTS, null, null);
            db.delete(TABLE_DIFF_HISTORY, null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        try {
            db.execSQL("VACUUM");
        } catch (Exception ignored) {
            // VACUUM è best-effort per recuperare spazio su disco dopo lo svuotamento
        }
    }

    /** Restituisce il numero totale di eventi registrati nello storico Movimenti ({@code diff_history}). */
    public int getDiffEventCount() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_DIFF_HISTORY, null)) {
            if (c.moveToFirst()) return c.getInt(0);
        }
        return 0;
    }

    /**
     * Esporta l'intero storico dei Movimenti ({@code diff_history}) in formato JSON strutturato,
     * ordinato cronologicamente dal più vecchio al più recente per preservare l'ordine al ripristino.
     */
    public String exportDiffHistoryJson() {
        JSONArray outArr = new JSONArray();
        SQLiteDatabase db = getReadableDatabase();
        String orderBy = HCOL_CREATED_AT + " ASC, " + HCOL_ID + " ASC";
        try (Cursor c = db.query(TABLE_DIFF_HISTORY, null, null, null, null, null, orderBy)) {
            int iTs = c.getColumnIndexOrThrow(HCOL_CREATED_AT);
            int iType = c.getColumnIndexOrThrow(HCOL_EVENT_TYPE);
            int iLbl = c.getColumnIndexOrThrow(HCOL_LABEL);
            int iBr = c.getColumnIndexOrThrow(HCOL_BRAND);
            int iSrc = c.getColumnIndexOrThrow(HCOL_SOURCE_FILE);
            int iInc = c.getColumnIndexOrThrow(HCOL_INC_COUNT);
            int iDec = c.getColumnIndexOrThrow(HCOL_DEC_COUNT);
            int iNew = c.getColumnIndexOrThrow(HCOL_NEW_COUNT);
            int iDel = c.getColumnIndexOrThrow(HCOL_DEL_COUNT);
            int iNet = c.getColumnIndexOrThrow(HCOL_NET_DELTA);
            int iJson = c.getColumnIndexOrThrow(HCOL_CHANGES_JSON);

            while (c.moveToNext()) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("created_at", c.getLong(iTs));
                    obj.put("event_type", c.getString(iType));
                    obj.put("label", c.getString(iLbl));
                    obj.put("brand", c.getString(iBr));
                    obj.put("source_file", c.getString(iSrc));
                    obj.put("increase_count", c.getInt(iInc));
                    obj.put("decrease_count", c.getInt(iDec));
                    obj.put("new_count", c.getInt(iNew));
                    obj.put("delete_count", c.getInt(iDel));
                    obj.put("net_delta", c.getInt(iNet));
                    String rawChanges = c.getString(iJson);
                    JSONArray changesArr;
                    try {
                        changesArr = (rawChanges != null && !rawChanges.trim().isEmpty())
                                ? new JSONArray(rawChanges)
                                : new JSONArray();
                    } catch (Exception ignored) {
                        changesArr = new JSONArray();
                    }
                    obj.put("changes", changesArr);
                    outArr.put(obj);
                } catch (Exception ignored) {
                }
            }
        }
        return outArr.toString();
    }

    /**
     * Sostituisce integralmente lo storico dei Movimenti ({@code diff_history}) a partire da un payload JSON
     * esportato da {@link #exportDiffHistoryJson()}, eseguendo il ripristino in una transazione atomica.
     *
     * @return numero di eventi movimento importati.
     */
    public int replaceAllDiffEventsFromJson(String jsonText) throws Exception {
        if (jsonText == null || jsonText.trim().isEmpty()) {
            return 0;
        }
        String trimmed = jsonText.trim();
        JSONArray arr;
        if (trimmed.startsWith("[")) {
            arr = new JSONArray(trimmed);
        } else {
            JSONObject wrapper = new JSONObject(trimmed);
            arr = wrapper.optJSONArray("movements");
            if (arr == null) arr = wrapper.optJSONArray("events");
            if (arr == null) arr = wrapper.optJSONArray("diff_history");
            if (arr == null) {
                throw new IllegalArgumentException("Formato movements.json non valido.");
            }
        }

        SQLiteDatabase db = getWritableDatabase();
        int imported = 0;
        db.beginTransaction();
        try {
            db.delete(TABLE_DIFF_HISTORY, null, null);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;

                JSONArray changesArr = obj.optJSONArray("changes");
                if (changesArr == null) {
                    String rawStr = obj.optString("changes_json", "[]");
                    try {
                        changesArr = new JSONArray(rawStr);
                    } catch (Exception ignored) {
                        changesArr = new JSONArray();
                    }
                }

                int inc = 0;
                int dec = 0;
                int added = 0;
                int removed = 0;
                int netDelta = 0;
                JSONArray cleanChanges = new JSONArray();
                for (int k = 0; k < changesArr.length(); k++) {
                    JSONObject ch = changesArr.optJSONObject(k);
                    if (ch == null) continue;
                    String chType = ch.optString("type", "UPDATED");
                    int oldQty = Math.max(0, ch.optInt("old_qty", 0));
                    int newQty = Math.max(0, ch.optInt("new_qty", 0));
                    if ("INCREASE".equals(chType)) inc++;
                    else if ("DECREASE".equals(chType)) dec++;
                    else if ("NEW_ITEM".equals(chType)) added++;
                    else if ("REMOVED".equals(chType)) removed++;
                    netDelta += (newQty - oldQty);

                    JSONObject cleanCh = new JSONObject();
                    cleanCh.put("type", chType);
                    cleanCh.put("codice", ch.optString("codice", ""));
                    cleanCh.put("nome", ch.optString("nome", ""));
                    cleanCh.put("memoria", ch.optString("memoria", ""));
                    cleanCh.put("colore", ch.optString("colore", ""));
                    cleanCh.put("old_qty", oldQty);
                    cleanCh.put("new_qty", newQty);
                    cleanChanges.put(cleanCh);
                }

                if (cleanChanges.length() == 0) {
                    inc = obj.optInt("increase_count", 0);
                    dec = obj.optInt("decrease_count", 0);
                    added = obj.optInt("new_count", 0);
                    removed = obj.optInt("delete_count", 0);
                    netDelta = obj.optInt("net_delta", 0);
                }

                long createdAt = obj.optLong("created_at", System.currentTimeMillis());
                ContentValues cv = new ContentValues();
                cv.put(HCOL_CREATED_AT, createdAt > 0 ? createdAt : System.currentTimeMillis());
                cv.put(HCOL_EVENT_TYPE, obj.optString("event_type", "AI_DIFF"));
                cv.put(HCOL_LABEL, obj.optString("label", "Confronto"));
                cv.put(HCOL_BRAND, obj.optString("brand", ""));
                cv.put(HCOL_SOURCE_FILE, obj.optString("source_file", ""));
                cv.put(HCOL_INC_COUNT, inc);
                cv.put(HCOL_DEC_COUNT, dec);
                cv.put(HCOL_NEW_COUNT, added);
                cv.put(HCOL_DEL_COUNT, removed);
                cv.put(HCOL_NET_DELTA, netDelta);
                cv.put(HCOL_CHANGES_JSON, cleanChanges.toString());

                db.insert(TABLE_DIFF_HISTORY, null, cv);
                imported++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return imported;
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