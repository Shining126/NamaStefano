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
import java.util.regex.Pattern;

/**
 * Sistema di logging centralizzato dell'applicazione.
 * <p>
 * Scrive su un file di testo persistente nella directory interna privata dell'app
 * ({@code files/logs/diamond_stock.log}) con rotazione automatica a 512 KB, filtro automatico di
 * redazione segreti/PII e sanitizzazione anti log-injection (rimozione di CR/LF nei messaggi).
 * Su Logcat emette messaggi solo nelle build di sviluppo ({@link BuildConfig#DEBUG}).
 */
public class AppLogger {

    private static final String LOG_TAG = "DiamondStockIA";
    private static final String LOG_DIR_NAME = "logs";
    private static final String LOG_FILE_NAME = "diamond_stock.log";
    private static final String OLD_LOG_FILE_NAME = "diamond_stock_prev.log";
    private static final long MAX_LOG_BYTES = 512 * 1024; // 512 KB max per file prima della rotazione

    // Pattern di redazione per i segreti e i dati personali di tutti i servizi usati dall'app
    private static final Pattern PAT_GEMINI_KEY = Pattern.compile("AIza[0-9A-Za-z_\\-]{16,}");
    private static final Pattern PAT_CLAUDE_KEY = Pattern.compile("sk-ant-[0-9A-Za-z_\\-]{16,}");
    private static final Pattern PAT_BEARER = Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._\\-+/=]{8,}");
    private static final Pattern PAT_KV_SECRET = Pattern.compile(
            "(?i)(x-goog-api-key|x-api-key|gemini_api_key|claude_api_key|api[_-]?key|password|diamdsync_token|access_token|refresh_token|authorization|secret)(\\s*[:=]\\s*\"?)([^\"\\s,;}\\]]+)(\"?)");
    private static final Pattern PAT_QUERY_KEY = Pattern.compile("(?i)([?&](?:key|token|api_key|password)=)([^&\\s]+)");
    private static final Pattern PAT_EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}");

    private static final Object LOCK = new Object();
    private static volatile boolean enabled = true;
    private static volatile File logFile = null;
    private static volatile boolean crashHandlerInstalled = false;

    // Buffer in memoria per l'ispettore dati grezzi nella scheda Debug
    private static String lastGeminiDump = "Nessuna chiamata Google Gemini effettuata in questa sessione.";
    private static String lastClaudeDump = "Nessuna chiamata Anthropic Claude effettuata in questa sessione.";
    private static String lastAiDump = "Nessuna chiamata AI (Gemini o Claude) effettuata in questa sessione.";
    private static String lastUpdateDump = "Nessun controllo OTA effettuato in questa sessione.";
    private static String lastSyncDump = "Nessuna chiamata sincronizzazione effettuata in questa sessione.";

    /**
     * Inizializza la directory di log esclusivamente nella memoria interna privata dell'app
     * ({@code getFilesDir()/logs}) e registra una sola volta l'intercettore globale dei crash.
     */
    public static void init(Context context, boolean loggingEnabled) {
        synchronized (LOCK) {
            enabled = loggingEnabled;
            if (context == null) return;

            File dir = new File(context.getApplicationContext().getFilesDir(), LOG_DIR_NAME);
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

    /**
     * Oscura tutti i formati di segreti e indirizzi e-mail conosciuti preservando eventuali newline
     * (usato per dump multi-riga e stack trace).
     */
    public static String redactSecrets(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String out = PAT_GEMINI_KEY.matcher(raw).replaceAll("[REDACTED_API_KEY]");
        out = PAT_CLAUDE_KEY.matcher(out).replaceAll("[REDACTED_CLAUDE_KEY]");
        out = PAT_BEARER.matcher(out).replaceAll("Bearer [REDACTED]");
        out = PAT_KV_SECRET.matcher(out).replaceAll("$1$2[REDACTED]$4");
        out = PAT_QUERY_KEY.matcher(out).replaceAll("$1[REDACTED]");
        out = PAT_EMAIL.matcher(out).replaceAll("[REDACTED_EMAIL]");
        return out;
    }

    /**
     * Sanitizza un messaggio di singola riga di log: oscura i segreti e sostituisce CR/LF/NUL
     * con spazi per impedire log injection / spoofing di righe.
     */
    public static String sanitizeLogLine(String raw) {
        String redacted = redactSecrets(raw);
        return redacted
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replace('\0', ' ')
                .trim();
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

    /** Salva in memoria metadati e corpo redatto dell'ultima risposta HTTP AI per provider (Gemini o Claude). */
    public static void setLastAiDump(String provider, String meta, String rawBody) {
        synchronized (LOCK) {
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            StringBuilder sb = new StringBuilder();
            sb.append("Timestamp: ").append(ts).append("\n");
            if (meta != null && !meta.isEmpty()) sb.append(redactSecrets(meta)).append("\n");
            if (rawBody != null && !rawBody.isEmpty()) {
                sb.append("\n--- RISPOSTA GREZZA (REDATTA) ---\n").append(redactSecrets(rawBody));
            }
            String formatted = sb.toString();
            lastAiDump = formatted;
            if (PrefsManager.AI_PROVIDER_CLAUDE.equalsIgnoreCase(provider)) {
                lastClaudeDump = formatted;
            } else {
                lastGeminiDump = formatted;
            }
        }
    }

    /** Restituisce l'ultimo dump HTTP redatto per il motore AI richiesto ({@code gemini} o {@code claude}). */
    public static String getLastAiDump(String provider) {
        synchronized (LOCK) {
            if (PrefsManager.AI_PROVIDER_CLAUDE.equalsIgnoreCase(provider)) {
                return lastClaudeDump;
            }
            return lastGeminiDump;
        }
    }

    /** Restituisce l'ultimo dump HTTP AI indipendentemente dal provider usato. */
    public static String getLastAiDump() {
        synchronized (LOCK) {
            return lastAiDump;
        }
    }

    /** Compatibilità: delega a {@link #setLastAiDump(String, String, String)} per Gemini. */
    public static void setLastGeminiDump(String meta, String rawBody) {
        setLastAiDump(PrefsManager.AI_PROVIDER_GEMINI, meta, rawBody);
    }

    public static String getLastGeminiDump() {
        return getLastAiDump(PrefsManager.AI_PROVIDER_GEMINI);
    }

    /** Salva in memoria metadati e JSON redatto dell'ultimo controllo aggiornamenti OTA. */
    public static void setLastUpdateDump(String meta, String rawBody) {
        synchronized (LOCK) {
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            StringBuilder sb = new StringBuilder();
            sb.append("Timestamp: ").append(ts).append("\n");
            if (meta != null && !meta.isEmpty()) sb.append(redactSecrets(meta)).append("\n");
            if (rawBody != null && !rawBody.isEmpty()) {
                sb.append("\n--- JSON GREZZO (REDATTO) ---\n").append(redactSecrets(rawBody));
            }
            lastUpdateDump = sb.toString();
        }
    }

    public static String getLastUpdateDump() {
        synchronized (LOCK) {
            return lastUpdateDump;
        }
    }

    /** Salva in memoria metadati e risposta redatta dell'ultima chiamata sync. */
    public static void setLastSyncDump(String meta, String rawBody) {
        synchronized (LOCK) {
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            StringBuilder sb = new StringBuilder();
            sb.append("Timestamp: ").append(ts).append("\n");
            if (meta != null && !meta.isEmpty()) sb.append(redactSecrets(meta)).append("\n");
            if (rawBody != null && !rawBody.isEmpty()) {
                sb.append("\n--- RISPOSTA GREZZA (REDATTA) ---\n").append(redactSecrets(rawBody));
            }
            lastSyncDump = sb.toString();
        }
    }

    public static String getLastSyncDump() {
        synchronized (LOCK) {
            return lastSyncDump;
        }
    }

    /** Registra nel log l'intestazione di avvio sessione con versione app e dettagli piattaforma. */
    public static void logSessionStart(Context context) {
        String ver = AppUpdater.getInstalledVersionName(context)
                + " (build " + AppUpdater.getInstalledVersionCode(context) + ")";
        String platform = "Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")";
        i("APP", "Avvio app v" + ver + " — " + platform);
    }

    /**
     * Scrive un evento redatto e sanitizzato sul file privato di log (e su Logcat solo in build Debug).
     */
    private static void write(String level, String tag, String message, Throwable t) {
        String safeTag = (tag != null && !tag.isEmpty()) ? sanitizeLogLine(tag) : "APP";
        String safeMsg = sanitizeLogLine(message);

        if (BuildConfig.DEBUG) {
            if ("ERROR".equals(level)) {
                Log.e(LOG_TAG + "/" + safeTag, safeMsg, t);
            } else if ("WARN".equals(level)) {
                Log.w(LOG_TAG + "/" + safeTag, safeMsg);
            } else {
                Log.i(LOG_TAG + "/" + safeTag, safeMsg);
            }
        }

        if (!enabled || logFile == null) return;

        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        StringBuilder entry = new StringBuilder();
        entry.append("[").append(ts).append("] [").append(level).append("] [")
                .append(safeTag).append("] ").append(safeMsg).append("\n");

        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            entry.append(redactSecrets(sw.toString())).append("\n");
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
                // Un errore di I/O sul file di log non deve mai bloccare o far crashare l'app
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

    /** Cancella sia il file di log attivo sia quello ruotato precedente e azzera i dump in memoria. */
    public static void clearLogs() {
        synchronized (LOCK) {
            lastGeminiDump = "Nessuna chiamata Google Gemini effettuata in questa sessione.";
            lastClaudeDump = "Nessuna chiamata Anthropic Claude effettuata in questa sessione.";
            lastAiDump = "Nessuna chiamata AI (Gemini o Claude) effettuata in questa sessione.";
            lastUpdateDump = "Nessun controllo OTA effettuato in questa sessione.";
            lastSyncDump = "Nessuna chiamata sincronizzazione effettuata in questa sessione.";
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
                // La pulizia del file di log è best-effort
            }
        }
    }
}
