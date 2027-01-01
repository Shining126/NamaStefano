package com.namastefano.app;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Procedura centralizzata e sicura per **"Cancella tutto"** (cancellazione integrale dei dati locali).
 * <p>
 * Elimina in ordine:
 * <ol>
 *   <li>tutte le tabelle del database SQLite ({@code stock}, {@code snapshots}, {@code diff_history});</li>
 *   <li>tutte le preferenze e tutti i segreti cifrati nell'Android Keystore ({@link SecretStore});</li>
 *   <li>lo sfondo profilo locale ({@code files/avatar_profile.png});</li>
 *   <li>tutti gli scatti temporanei in {@code cache/camera_scans/};</li>
 *   <li>tutti i file di log locali dell'applicazione.</li>
 * </ol>
 * Cancella esclusivamente i file creati dall'app verificando il percorso canonico e rifiutando
 * eventuali collegamenti simbolici (symlink). I file già esportati dall'utente (.zip, .xlsx, .csv,
 * .conf, .log) fuori dalle directory private dell'app non vengono toccati.
 */
public final class DataWipeHelper {

    private DataWipeHelper() {
    }

    /** Esegue la cancellazione completa di preferenze, segreti, database, file interni e cache dell'app. */
    public static void wipeAllAppData(Context context, PrefsManager prefs, StockDbHelper db) {
        if (db != null) {
            db.clearAllTables();
        }
        if (prefs != null) {
            prefs.clearAllPreferencesAndSecrets();
        }
        if (context != null) {
            Context appCtx = context.getApplicationContext();
            // 1) Rimuovi eventuale immagine avatar salvata in files/
            File filesDir = appCtx.getFilesDir();
            deleteSafeFileInDir(filesDir, "avatar_profile.png");

            // 2) Rimuovi cache fotocamera (solo file normali dentro cache/camera_scans/)
            File cameraDir = new File(appCtx.getCacheDir(), "camera_scans");
            deleteSafeDirectoryContents(cameraDir);

            // 3) Rimuovi tutti i log locali (sia interni sia eventuali residui legacy su external files)
            AppLogger.clearLogs();
            File legacyExtLogs = appCtx.getExternalFilesDir("logs");
            deleteSafeDirectoryContents(legacyExtLogs);
        }
    }

    /**
     * Elimina un singolo file solo se risiede realmente dentro {@code expectedParentDir}
     * (confronto su percorso canonico con separatore finale) e non è un symlink.
     */
    static boolean deleteSafeFileInDir(File expectedParentDir, String fileName) {
        if (expectedParentDir == null || fileName == null || fileName.isEmpty()) return false;
        File candidate = new File(expectedParentDir, fileName);
        if (!candidate.exists()) return false;
        if (isSymbolicLinkSafe(candidate)) return false;
        try {
            String base = expectedParentDir.getCanonicalPath() + File.separator;
            String real = candidate.getCanonicalPath();
            if (!real.startsWith(base)) {
                return false;
            }
            return candidate.delete();
        } catch (IOException e) {
            return false;
        }
    }

    /** Elimina tutti i file regolari dentro una sottocartella dedicata dell'app senza seguire symlink. */
    static void deleteSafeDirectoryContents(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return;
        if (isSymbolicLinkSafe(dir)) return;
        String base;
        try {
            base = dir.getCanonicalPath() + File.separator;
        } catch (IOException e) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (isSymbolicLinkSafe(child)) continue;
            try {
                String real = child.getCanonicalPath();
                if (!real.startsWith(base)) continue;
                if (child.isFile()) {
                    child.delete();
                }
            } catch (IOException ignored) {
            }
        }
    }

    private static boolean isSymbolicLinkSafe(File file) {
        try {
            return Files.isSymbolicLink(file.toPath());
        } catch (Throwable t) {
            return false;
        }
    }
}
