package com.namastefano.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Locale;

/**
 * {@link ContentProvider} leggero e senza dipendenze AndroidX usato al posto di {@code FileProvider}
 * per esporre in modo sicuro alla fotocamera di sistema un URI {@code content://} su cui salvare
 * gli scatti temporanei dei fogli di magazzino.
 * <p>
 * I file vengono archiviati nella sottocartella di cache {@code camera_scans/}.
 */
public class LocalFileProvider extends ContentProvider {

    private static final String CAMERA_SUBDIR = "camera_scans";

    /** Costruisce l'URI {@code content://} associato a un file temporaneo nella cartella fotocamera. */
    public static Uri getUriForCameraFile(Context context, String fileName) {
        String safeName = sanitizeFileName(fileName);
        return Uri.parse("content://" + context.getPackageName() + ".fileprovider/"
                + CAMERA_SUBDIR + "/" + safeName);
    }

    /** Restituisce (creando la cartella se assente) il {@link File} fisico corrispondente in cache. */
    public static File getCameraFile(Context context, String fileName) {
        File dir = new File(context.getCacheDir(), CAMERA_SUBDIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new File(dir, sanitizeFileName(fileName));
    }

    /**
     * Elimina gli scatti temporanei obsoleti dalla cache per non accumulare spazio,
     * mantenendo opzionalmente il file indicato in {@code keepFileName}.
     */
    public static void cleanupOldCaptures(Context context, String keepFileName) {
        File dir = new File(context.getCacheDir(), CAMERA_SUBDIR);
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (keepFileName == null || !f.getName().equals(keepFileName)) {
                f.delete();
            }
        }
    }

    /** Rimuove path traversal e caratteri non sicuri lasciando solo il nome base del file. */
    private static String sanitizeFileName(String name) {
        if (name == null || name.trim().isEmpty()) return "capture.jpg";
        String base = new File(name).getName();
        return base.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    /** Converte un URI ricevuto dal provider nel corrispondente file sicuro dentro {@code camera_scans/}. */
    private File resolveFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) {
            throw new FileNotFoundException("Contesto o URI non valido.");
        }
        String last = uri.getLastPathSegment();
        if (last == null || last.trim().isEmpty()) {
            throw new FileNotFoundException("Nome file mancante nell'URI.");
        }
        File baseDir = new File(ctx.getCacheDir(), CAMERA_SUBDIR);
        if (!baseDir.exists()) {
            baseDir.mkdirs();
        }
        File candidate = getCameraFile(ctx, last);
        try {
            String baseCanonical = baseDir.getCanonicalPath() + File.separator;
            String realCanonical = candidate.getCanonicalPath();
            if (!realCanonical.startsWith(baseCanonical)) {
                throw new FileNotFoundException("Percorso file non consentito.");
            }
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException("Verifica percorso file fallita.");
        }
        return candidate;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    /**
     * Apre il descrittore del file in lettura o scrittura (creando il file vuoto se aperto in scrittura
     * dall'app fotocamera per salvare lo scatto).
     */
    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolveFile(uri);
        String m = (mode != null && !mode.isEmpty()) ? mode : "r";
        int pfdMode = ParcelFileDescriptor.parseMode(m);
        if (m.contains("w") && !file.exists()) {
            try {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                file.createNewFile();
            } catch (Exception e) {
                throw new FileNotFoundException("Impossibile creare il file temporaneo: " + e.getMessage());
            }
        }
        return ParcelFileDescriptor.open(file, pfdMode);
    }

    /** Risponde alle query sui metadati standard (nome file e dimensione) richieste dal ContentResolver. */
    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = resolveFile(uri);
        } catch (FileNotFoundException e) {
            return null;
        }

        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};

        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = file.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = file.length();
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        if (uri != null && uri.getLastPathSegment() != null) {
            String lower = uri.getLastPathSegment().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".png")) return "image/png";
            if (lower.endsWith(".webp")) return "image/webp";
        }
        return "image/jpeg";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        try {
            File file = resolveFile(uri);
            return file.delete() ? 1 : 0;
        } catch (FileNotFoundException e) {
            return 0;
        }
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}