package com.namastefano.app;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Sistema di logging centralizzato dell'applicazione.
 * <p>
 * Scrive contemporaneamente su Logcat e su un file di testo persistente sul dispositivo
 * ({@code logs/diamond_stock.log}) con rotazione automatica al raggiungimento di 512 KB.
 * Installa inoltre un {@link Thread.UncaughtExceptionHandler} globale per registrare eventuali crash
 * e mantiene in memoria il dump grezzo dell'ultima chiamata Gemini e dell'ultimo controllo OTA
 * per il pannello diagnostico Debug.
 */
public class AppLogger {

    private static final String LOG_TAG = "DiamondStockIA";
    private static final String LOG_DIR_NAME = "logs";
    private static final String LOG_FILE_NAME = "diamond_stock.log";
    private static final String OLD_LOG_FILE_NAME = "diamond_stock_prev.log";
    private static final long MAX_LOG_BYTES = 512 * 1024; // 512 KB max per file prima della rotazione

    private static final Object LOCK = new Object();
    private static volatile boolean enabled = true;
    private static volatile File logFile = null;
    private static volatile boolean crashHandlerInstalled = false;

    // Buffer in memoria per l'ispettore dati grezzi nella scheda Debug
    private static String lastGeminiDump = "Nessuna chiamata Gemini effettuata in questa sessione.";
    private static String lastUpdateDump = "Nessun controllo OTA effettuato in questa sessione.";
    private static String lastSyncDump = "Nessuna chiamata Diamond Sync System effettuata in questa sessione.";

    /**
     * Inizializza la directory di log (preferendo lo storage esterno privato dell'app)
     * e registra una sola volta l'intercettore globale dei crash non gestiti.
     */
    public static void init(Context context, boolean loggingEnabled) {
        synchronized (LOCK) {
            enabled = loggingEnabled;
            if (context == null) return;

            File dir = context.getExternalFilesDir(LOG_DIR_NAME);
            if (dir == null) {
                dir = new File(context.getFilesDir(), LOG_DIR_NAME);
            }
            if (!dir.exists()) {
                dir.mkdirs();
            }
            logFile = new File(dir, LOG_FILE_NAME);

            if (!crashHandlerInstalled) {
                crashHandlerInstalled = true;
                final Thread.UncaughtExceptionHandler previous =
                        Thread.getDefaultUncaughtExceptionHandler();
                Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
                    e("UNCAUGHT", "Crash non gestito sul thread " + thread.getName(), throwable);
                    if (previous != null) {
                        previous.uncaughtException(thread, throwable);
                    }
                });
            }
        }
    }

    public static void setEnabled(boolean loggingEnabled) {
        enabled = loggingEnabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void ok(String tag, String message) {
        write("OK", tag, message, null);
    }

    public static void i(String tag, String message) {
        write("INFO", tag, message, null);
    }

    public static void d(String tag, String message) {
        write("DEBUG", tag, message, null);
    }

    public static void w(String tag, String message) {
        write("WARN", tag, message, null);
    }

    public static void e(String tag, String message, Throwable t) {
        write("ERROR", tag, message, t);
    }

    /** Salva in memoria metadati e corpo grezzo dell'ultima risposta HTTP di Gemini. */
    public static void setLastGeminiDump(String meta, String rawBody) {
        synchronized (LOCK) {
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            StringBuilder sb = new StringBuilder();
            sb.append("Timestamp: ").append(ts).append("\n");
            if (meta != null && !meta.isEmpty()) sb.append(meta).append("\n");
            if (rawBody != null && !rawBody.isEmpty()) {
                sb.append("\n--- RISPOSTA GREZZA ---\n").append(rawBody);
            }
            lastGeminiDump = sb.toString();
        }
    }

    public static String getLastGeminiDump() {
        synchronized (LOCK) {
            return lastGeminiDump;
        }
    }

    /** Salva in memoria metadati e JSON grezzo dell'ultimo controllo aggiornamenti OTA. */
    public static void setLastUpdateDump(String meta, String rawBody) {
        synchronized (LOCK) {
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            StringBuilder sb = new StringBuilder();
            sb.append("Timestamp: ").append(ts).append("\n");
            if (meta != null && !meta.isEmpty()) sb.append(meta).append("\n");
            if (rawBody != null && !rawBody.isEmpty()) {
                sb.append("\n--- JSON GREZZO ---\n").append(rawBody);
            }
            lastUpdateDump = sb.toString();
        }
    }

    public static String getLastUpdateDump() {
        synchronized (LOCK) {
            return lastUpdateDump;
        }
    }

    /** Salva in memoria metadati e risposta JSON grezza dell'ultima chiamata DiamondSync. */
    public static void setLastSyncDump(String meta, String rawBody) {
        synchronized (LOCK) {
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            StringBuilder sb = new StringBuilder();
            sb.append("Timestamp: ").append(ts).append("\n");
            if (meta != null && !meta.isEmpty()) sb.append(meta).append("\n");
            if (rawBody != null && !rawBody.isEmpty()) {
                sb.append("\n--- RISPOSTA GREZZA ---\n").append(rawBody);
            }
            lastSyncDump = sb.toString();
        }
    }

    public static String getLastSyncDump() {
        synchronized (LOCK) {
            return lastSyncDump;
        }
    }

    /** Registra nel log l'intestazione di avvio sessione con versione app e dettagli dispositivo. */
    public static void logSessionStart(Context context) {
        String ver = AppUpdater.getInstalledVersionName(context)
                + " (build " + AppUpdater.getInstalledVersionCode(context) + ")";
        String device = Build.MANUFACTURER + " " + Build.MODEL
                + " | Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")";
        i("APP", "Avvio app v" + ver + " — " + device);
    }

    /**
     * Metodo interno thread-safe che inoltra il messaggio su Logcat e, se il logging su file è attivo,
     * lo accoda a {@code diamond_stock.log} eseguendo la rotazione quando supera {@link #MAX_LOG_BYTES}.
     */
    private static void write(String level, String tag, String message, Throwable t) {
        String safeTag = (tag != null && !tag.isEmpty()) ? tag : "APP";
        String safeMsg = message != null ? message : "";

        if ("ERROR".equals(level)) {
            Log.e(LOG_TAG + "/" + safeTag, safeMsg, t);
        } else if ("WARN".equals(level)) {
            Log.w(LOG_TAG + "/" + safeTag, safeMsg);
        } else {
            Log.i(LOG_TAG + "/" + safeTag, safeMsg);
        }

        if (!enabled || logFile == null) return;

        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        StringBuilder entry = new StringBuilder();
        entry.append("[").append(ts).append("] [").append(level).append("] [")
                .append(safeTag).append("] ").append(safeMsg).append("\n");

        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            entry.append(sw).append("\n");
        }

        synchronized (LOCK) {
            try {
                File parent = logFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }

                // Rotazione semplice a 1 generazione: il file pieno diventa diamond_stock_prev.log
                if (logFile.exists() && logFile.length() >= MAX_LOG_BYTES) {
                    File oldFile = new File(parent, OLD_LOG_FILE_NAME);
                    if (oldFile.exists()) {
                        oldFile.delete();
                    }
                    logFile.renameTo(oldFile);
                }

                try (FileOutputStream fos = new FileOutputStream(logFile, true)) {
                    fos.write(entry.toString().getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** Legge l'intero contenuto del file di log corrente come stringa UTF-8. */
    public static String readAllLogs() {
        synchronized (LOCK) {
            if (logFile == null || !logFile.exists()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(new FileInputStream(logFile), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append("\n");
                }
            } catch (Throwable e) {
                return "Errore lettura log: " + e.getMessage();
            }
            return sb.toString();
        }
    }

    /** Restituisce gli ultimi {@code maxChars} caratteri del log per l'anteprima rapida nella UI Debug. */
    public static String readLogTail(int maxChars) {
        String all = readAllLogs();
        if (all.isEmpty()) return "";
        if (all.length() <= maxChars) return all;
        return "... [log troncato in anteprima, usa Apri log completo o Esporta .log] ...\n"
                + all.substring(all.length() - maxChars);
    }

    public static long getLogSizeBytes() {
        synchronized (LOCK) {
            if (logFile == null || !logFile.exists()) return 0;
            return logFile.length();
        }
    }

    public static String getLogFilePath() {
        return logFile != null ? logFile.getAbsolutePath() : "Non inizializzato";
    }

    /** Cancella sia il file di log attivo sia quello ruotato precedente. */
    public static void clearLogs() {
        synchronized (LOCK) {
            if (logFile == null) return;
            try {
                if (logFile.exists()) {
                    logFile.delete();
                }
                File parent = logFile.getParentFile();
                if (parent != null) {
                    File oldFile = new File(parent, OLD_LOG_FILE_NAME);
                    if (oldFile.exists()) {
                        oldFile.delete();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }
}