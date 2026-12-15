package com.stefanneithor.app;

import android.app.AlertDialog;
import android.graphics.Color;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * Controller applicativo per la sincronizzazione multi-dispositivo con **DiamondSync Server**.
 * <p>
 * Implementa tutti i flussi previsti dalla guida di integrazione:
 * <ul>
 *   <li>Autenticazione Bearer JWT, rinnovo automatico a 24h dalla scadenza e retry singolo su 401;</li>
 *   <li>Sincronizzazione leggera all'avvio/manuale tramite {@code /api/v1/sync/status} e {@code diamdsync_last_revision};</li>
 *   <li>Push incrementale ({@code /api/v1/stock/diff}) e sostituzione atomica ({@code PUT /api/v1/stock});</li>
 *   <li>Risoluzione guidata dei conflitti {@code 409 REVISION_CONFLICT} tra più dispositivi;</li>
 *   <li>Caricamento automatico degli snapshot e sincronizzazione opzionale del profilo/tema;</li>
 *   <li>Modalità offline-first: errori di rete non bloccano mai il database SQLite locale.</li>
 * </ul>
 */
public class DiamondSyncController {

    private static final long REFRESH_THRESHOLD_MS = 86_400_000L; // 24 ore prima della scadenza

    private final MainActivity host;
    private volatile boolean isBusy = false;
    private volatile String lastSyncStatusText = "";

    private interface AuthedCall {
        DiamondSyncClient.ApiResult run(DiamondSyncClient client, String token) throws Exception;
    }

    /** Callback asincrona per il flusso "Testa e connetti" (usata dal dialog Impostazioni e dal Wizard). */
    public interface ConnectCallback {
        void onStatus(String message);
        void onSuccess(String summary);
        void onError(String errorMessage);
    }

    public DiamondSyncController(MainActivity host) {
        this.host = host;
    }

    public boolean isBusy() {
        return isBusy;
    }

    public String getLastSyncStatusText() {
        return lastSyncStatusText;
    }

    private DiamondSyncClient createClient(String serverUrl) {
        // Il controllo HTTPS viene disattivato esclusivamente quando la Modalità Debug è attiva
        return new DiamondSyncClient(serverUrl, host.getPrefs().isDebugMode());
    }

    // ==================== AUTENTICAZIONE & DISCONNESSIONE ====================

    /**
     * Esegue immediatamente il test di raggiungibilità ({@code GET /api/v1/health}) seguito
     * dall'autenticazione ({@code POST /api/v1/auth/login}). Solo se entrambi riescono salva
     * server, credenziali e token Bearer e avvia la sincronizzazione.
     */
    public void testAndConnect(String serverUrl, String username, String password, ConnectCallback callback) {
        PrefsManager prefs = host.getPrefs();
        String cleanServer = serverUrl != null ? serverUrl.trim() : "";
        String cleanUser = username != null ? username.trim() : "";
        String safePass = password != null ? password : "";

        if (cleanServer.isEmpty() || cleanUser.isEmpty() || safePass.isEmpty()) {
            if (callback != null) callback.onError("Compila indirizzo server, username e password.");
            return;
        }
        if (isBusy) {
            if (callback != null) callback.onError("Operazione DiamondSync già in corso...");
            return;
        }

        boolean accountChanged = !cleanServer.equalsIgnoreCase(prefs.getDiamdSyncServer())
                || !cleanUser.equalsIgnoreCase(prefs.getDiamdSyncUsername());

        isBusy = true;
        if (callback != null) callback.onStatus("Test connessione al server (/api/v1/health)...");

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient client = createClient(cleanServer);

                // Fase 1: test immediato raggiungibilità server (/api/v1/health)
                DiamondSyncClient.ApiResult healthRes = client.health();
                if (!healthRes.isOk()) {
                    String err = "Server non pronto (HTTP " + healthRes.statusCode + "): " + formatApiError(healthRes);
                    AppLogger.w("DIAMDSYNC", "Test health fallito: " + err);
                    host.getMainHandler().post(() -> {
                        isBusy = false;
                        lastSyncStatusText = err;
                        if (callback != null) callback.onError(err);
                    });
                    return;
                }

                String serverVer = healthRes.json.optString("version", "");
                host.getMainHandler().post(() -> {
                    if (callback != null) {
                        callback.onStatus("Server raggiungibile"
                                + (serverVer.isEmpty() ? "" : " (v" + serverVer + ")")
                                + " • Verifica credenziali...");
                    }
                });

                // Fase 2: autenticazione Bearer JWT (/api/v1/auth/login)
                DiamondSyncClient.ApiResult loginRes = client.login(cleanUser, safePass);
                if (!loginRes.isOk()) {
                    String err = formatApiError(loginRes);
                    AppLogger.w("DIAMDSYNC", "Login fallito (" + loginRes.statusCode + " / " + loginRes.errorCode() + "): " + err);
                    host.getMainHandler().post(() -> {
                        isBusy = false;
                        lastSyncStatusText = "Errore login: " + err;
                        if (callback != null) callback.onError(err);
                    });
                    return;
                }

                String token = loginRes.json.optString("token", "");
                long expiresAt = loginRes.json.optLong("expires_at", 0L);
                if (token.isEmpty()) {
                    throw new Exception("Risposta server non valida: token mancante.");
                }

                prefs.setDiamdSyncServer(client.getBaseUrl());
                prefs.setDiamdSyncUsername(cleanUser);
                prefs.setDiamdSyncPassword(safePass);
                prefs.setDiamdSyncToken(token);
                prefs.setDiamdSyncTokenExpiresAt(expiresAt);
                if (accountChanged) {
                    prefs.setDiamdSyncLastRevision(-1L);
                }

                JSONObject userObj = loginRes.json.optJSONObject("user");
                if (userObj != null) {
                    if (prefs.getUserFirstName().isEmpty()) {
                        String fn = userObj.optString("first_name", "").trim();
                        if (!fn.isEmpty()) prefs.setUserFirstName(fn);
                    }
                    if (prefs.getUserLastName().isEmpty()) {
                        String ln = userObj.optString("last_name", "").trim();
                        if (!ln.isEmpty()) prefs.setUserLastName(ln);
                    }
                }

                AppLogger.ok("DIAMDSYNC", "Test e login riusciti per " + cleanUser + " su " + client.getBaseUrl());
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    String okMsg = "Connesso come " + cleanUser + " su " + client.getBaseUrl();
                    lastSyncStatusText = okMsg;
                    if (callback != null) callback.onSuccess(okMsg);
                });
            } catch (Exception e) {
                AppLogger.e("DIAMDSYNC", "Errore test/login DiamondSync", e);
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    String err = e.getMessage() != null ? e.getMessage() : "Errore di connessione";
                    lastSyncStatusText = "Errore: " + err;
                    if (callback != null) callback.onError(err);
                });
            }
        });
    }

    /**
     * Esegue il login reale su {@code POST /api/v1/auth/login}, salva credenziali e token Bearer,
     * popola eventuale Nome/Cognome mancante e avvia la prima sincronizzazione.
     */
    public void authenticateAndSave(String serverUrl, String username, String password, Runnable onUiUpdate) {
        PrefsManager prefs = host.getPrefs();
        UiKit ui = host.ui();

        String cleanServer = serverUrl != null ? serverUrl.trim() : "";
        String cleanUser = username != null ? username.trim() : "";
        String safePass = password != null ? password : "";

        if (cleanServer.isEmpty() || cleanUser.isEmpty() || safePass.isEmpty()) {
            ui.toast("Compila indirizzo server, username e password");
            return;
        }
        if (isBusy) {
            ui.toast("Operazione DiamondSync già in corso...");
            return;
        }

        // Verifica se è cambiato server o account rispetto alla sessione precedente
        boolean accountChanged = !cleanServer.equalsIgnoreCase(prefs.getDiamdSyncServer())
                || !cleanUser.equalsIgnoreCase(prefs.getDiamdSyncUsername());

        isBusy = true;
        lastSyncStatusText = "Autenticazione su DiamondSync...";
        if (onUiUpdate != null) onUiUpdate.run();

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient client = createClient(cleanServer);
                DiamondSyncClient.ApiResult res = client.login(cleanUser, safePass);

                if (!res.isOk()) {
                    String err = formatApiError(res);
                    AppLogger.w("DIAMDSYNC", "Login fallito (" + res.statusCode + " / " + res.errorCode() + "): " + err);
                    host.getMainHandler().post(() -> {
                        isBusy = false;
                        lastSyncStatusText = "Errore login: " + err;
                        ui.toast(err);
                        if (onUiUpdate != null) onUiUpdate.run();
                    });
                    return;
                }

                String token = res.json.optString("token", "");
                long expiresAt = res.json.optLong("expires_at", 0L);
                if (token.isEmpty()) {
                    throw new Exception("Risposta server non valida: token mancante.");
                }

                prefs.setDiamdSyncServer(client.getBaseUrl());
                prefs.setDiamdSyncUsername(cleanUser);
                prefs.setDiamdSyncPassword(safePass);
                prefs.setDiamdSyncToken(token);
                prefs.setDiamdSyncTokenExpiresAt(expiresAt);
                if (accountChanged) {
                    prefs.setDiamdSyncLastRevision(-1L);
                }

                // Se nome/cognome locali sono vuoti, popolali dalla risposta del server
                JSONObject userObj = res.json.optJSONObject("user");
                if (userObj != null) {
                    if (prefs.getUserFirstName().isEmpty()) {
                        String fn = userObj.optString("first_name", "").trim();
                        if (!fn.isEmpty()) prefs.setUserFirstName(fn);
                    }
                    if (prefs.getUserLastName().isEmpty()) {
                        String ln = userObj.optString("last_name", "").trim();
                        if (!ln.isEmpty()) prefs.setUserLastName(ln);
                    }
                }

                AppLogger.ok("DIAMDSYNC", "Autenticazione riuscita per " + cleanUser + " su " + client.getBaseUrl());
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    lastSyncStatusText = "Autenticato come " + cleanUser + " • Avvio sincronizzazione...";
                    ui.toast("Autenticazione DiamondSync riuscita!");
                    if (onUiUpdate != null) onUiUpdate.run();
                    syncNow(false);
                });
            } catch (Exception e) {
                AppLogger.e("DIAMDSYNC", "Errore connessione login", e);
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    lastSyncStatusText = "Errore: " + e.getMessage();
                    ui.toast("Errore DiamondSync: " + e.getMessage());
                    if (onUiUpdate != null) onUiUpdate.run();
                });
            }
        });
    }

    /** Revoca il token lato server ({@code POST /api/v1/auth/logout}) e scollega la sessione locale. */
    public void disconnect(Runnable onUiUpdate) {
        PrefsManager prefs = host.getPrefs();
        String server = prefs.getDiamdSyncServer();
        String token = prefs.getDiamdSyncToken();

        host.getExecutor().execute(() -> {
            if (!server.isEmpty() && !token.isEmpty()) {
                try {
                    createClient(server).logout(token);
                } catch (Exception ignored) {
                }
            }
            prefs.clearDiamdSyncSession();
            AppLogger.i("DIAMDSYNC", "Sessione DiamondSync disconnessa");
            host.getMainHandler().post(() -> {
                lastSyncStatusText = "Disconnesso dal server.";
                host.ui().toast("Disconnesso da DiamondSync");
                if (onUiUpdate != null) onUiUpdate.run();
            });
        });
    }

    /** Verifica la raggiungibilità di {@code GET /api/v1/health} (usato nella scheda Debug). */
    public void testServerHealth() {
        String server = host.getPrefs().getDiamdSyncServer();
        if (server.isEmpty()) {
            host.ui().toast("Configura prima l'indirizzo server DiamdSync nelle Impostazioni avanzate.");
            return;
        }
        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient.ApiResult res = createClient(server).health();
                String msg = res.isOk()
                        ? "Server OK (v" + res.json.optString("version", "?")
                        + " • " + res.json.optString("env", res.json.optString("mode", "?")) + ")"
                        : "Health HTTP " + res.statusCode + ": " + formatApiError(res);
                AppLogger.ok("DIAMDSYNC", "Health check: " + msg);
                host.getMainHandler().post(() -> host.ui().toast(msg));
            } catch (Exception e) {
                AppLogger.e("DIAMDSYNC", "Health check fallito", e);
                host.getMainHandler().post(() -> host.ui().toast("Server non raggiungibile: " + e.getMessage()));
            }
        });
    }

    // ==================== SINCRONIZZAZIONE AVVIO & MANUALE ====================

    /** Sincronizza in background con {@code GET /api/v1/sync/status} (0 byte scaricati se già aggiornato). */
    public void syncNow(boolean silent) {
        PrefsManager prefs = host.getPrefs();
        if (!prefs.isSyncFeatureEnabled()) {
            if (!silent) host.ui().toast("Funzione server DiamondSync disattivata (abilitala in Cheats o Debug Mode).");
            return;
        }
        if (!prefs.isDiamdSyncAuthenticated()) {
            if (!silent) host.ui().toast("Accedi prima a DiamdSync nelle Impostazioni avanzate.");
            return;
        }
        if (isBusy) return;

        isBusy = true;
        if (!silent) {
            lastSyncStatusText = "Controllo stato sincronizzazione...";
            refreshSyncViews();
        }

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient.ApiResult statusRes = callAuthenticated(DiamondSyncClient::getSyncStatus);
                if (!statusRes.isOk()) {
                    handleNonOkError("sync/status", statusRes, silent);
                    return;
                }

                long serverRev = statusRes.json.optLong("revision", 0L);
                long localRev = prefs.getDiamdSyncLastRevision();
                List<StockItem> localItems = host.getDb().getAllItems();

                // Caso 4.1.4: primo collegamento assoluto (localRev == -1)
                if (localRev < 0) {
                    if (serverRev == 0) {
                        if (!localItems.isEmpty()) {
                            DiamondSyncClient.ApiResult upRes = callAuthenticated((c, tok) ->
                                    c.replaceStock(tok, null, DiamondSyncClient.itemsToJsonArray(localItems)));
                            if (!upRes.isOk()) {
                                handleNonOkError("PUT /stock iniziale", upRes, silent);
                                return;
                            }
                            long newRev = upRes.json.optLong("revision", 1L);
                            prefs.setDiamdSyncLastRevision(newRev);
                            AppLogger.ok("DIAMDSYNC", "Primo caricamento completato (" + localItems.size()
                                    + " articoli, rev " + newRev + ")");
                            finishSyncSuccess("Stock caricato sul server (rev " + newRev + ")", !silent);
                        } else {
                            prefs.setDiamdSyncLastRevision(0L);
                            finishSyncSuccess("Connesso • Stock sincronizzato (rev 0)", !silent);
                        }
                        return;
                    }

                    // Server ha già dati (serverRev > 0): scaricali per applicarli o chiedere all'utente
                    DiamondSyncClient.ApiResult dlRes = callAuthenticated(DiamondSyncClient::downloadStock);
                    if (!dlRes.isOk()) {
                        handleNonOkError("GET /stock iniziale", dlRes, silent);
                        return;
                    }
                    long remoteRev = dlRes.json.optLong("revision", serverRev);
                    List<StockItem> remoteItems = DiamondSyncClient.parseStockItems(dlRes.json.optJSONArray("items"));

                    if (localItems.isEmpty()) {
                        host.getDb().replaceAllItems(remoteItems);
                        prefs.setDiamdSyncLastRevision(remoteRev);
                        AppLogger.ok("DIAMDSYNC", "Primo download completato (" + remoteItems.size()
                                + " articoli, rev " + remoteRev + ")");
                        finishSyncSuccess("Scaricati " + remoteItems.size() + " articoli (rev " + remoteRev + ")", true);
                    } else {
                        // Sia server che telefono hanno dati: chiedi scelta esplicita all'utente
                        host.getMainHandler().post(() -> {
                            isBusy = false;
                            showSyncResolutionDialog(
                                    "Primo collegamento DiamondSync",
                                    "Sul server ci sono " + remoteItems.size() + " articoli (rev " + remoteRev
                                            + ") e sul telefono ci sono " + localItems.size()
                                            + " articoli locali. Come vuoi procedere?",
                                    remoteRev, remoteItems);
                        });
                    }
                    return;
                }

                // Caso 4.1.2: già allineato (0 byte di inventario scaricati)
                if (serverRev == localRev) {
                    AppLogger.i("DIAMDSYNC", "Già aggiornato (rev " + localRev + ")");
                    finishSyncSuccess("Già sincronizzato (rev " + localRev + ")", !silent);
                    return;
                }

                // Caso 4.1.3: il server è più recente -> scarica e sostituisci atomicamente SQLite
                if (serverRev > localRev) {
                    DiamondSyncClient.ApiResult dlRes = callAuthenticated(DiamondSyncClient::downloadStock);
                    if (!dlRes.isOk()) {
                        handleNonOkError("GET /stock", dlRes, silent);
                        return;
                    }
                    long remoteRev = dlRes.json.optLong("revision", serverRev);
                    List<StockItem> remoteItems = DiamondSyncClient.parseStockItems(dlRes.json.optJSONArray("items"));
                    host.getDb().replaceAllItems(remoteItems);
                    prefs.setDiamdSyncLastRevision(remoteRev);
                    AppLogger.ok("DIAMDSYNC", "Sync scaricato (" + remoteItems.size()
                            + " articoli, rev " + localRev + " -> " + remoteRev + ")");
                    finishSyncSuccess("Aggiornato dal server: " + remoteItems.size() + " articoli (rev " + remoteRev + ")", true);
                    return;
                }

                // Caso raro: revisione server azzerata/minore della locale -> ricarica locale
                DiamondSyncClient.ApiResult pushRes = callAuthenticated((c, tok) ->
                        c.replaceStock(tok, null, DiamondSyncClient.itemsToJsonArray(localItems)));
                if (pushRes.isOk()) {
                    long newRev = pushRes.json.optLong("revision", serverRev);
                    prefs.setDiamdSyncLastRevision(newRev);
                    finishSyncSuccess("Sincronizzato con il server (rev " + newRev + ")", !silent);
                } else {
                    handleNonOkError("PUT /stock riallineamento", pushRes, silent);
                }
            } catch (Exception e) {
                AppLogger.e("DIAMDSYNC", "Errore sync (modalità offline mantenuta)", e);
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    lastSyncStatusText = "Offline / errore: " + e.getMessage();
                    if (!silent) host.ui().toast("Sync non riuscito (dati locali salvi): " + e.getMessage());
                    refreshSyncViews();
                });
            }
        });
    }

    // ==================== PUSH INCREMENTALE, FULL REPLACE, SNAPSHOT & PROFILO ====================

    /**
     * Invia in background le modifiche incrementali (aggiunta, modifica singola, eliminazione o AI diff)
     * tramite {@code POST /api/v1/stock/diff} con {@code X-HTTP-Method-Override: PATCH}.
     */
    public void pushIncrementalDiff(List<StockItem> upsertItems, List<StockItem> deleteItems) {
        PrefsManager prefs = host.getPrefs();
        if (!prefs.isSyncFeatureEnabled() || !prefs.isDiamdSyncAuthenticated()) return;

        long baseRev = prefs.getDiamdSyncLastRevision();
        if (baseRev < 0) {
            pushFullStock(false);
            return;
        }

        JSONArray upsertArr = DiamondSyncClient.itemsToJsonArray(upsertItems);
        JSONArray deleteArr = DiamondSyncClient.deleteKeysToJsonArray(deleteItems);
        if (upsertArr.length() == 0 && deleteArr.length() == 0) return;

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient.ApiResult res = callAuthenticated((c, tok) ->
                        c.applyStockDiff(tok, baseRev, upsertArr, deleteArr));
                if (res.isOk()) {
                    long newRev = res.json.optLong("revision", baseRev + 1);
                    prefs.setDiamdSyncLastRevision(newRev);
                    lastSyncStatusText = "Sincronizzato (rev " + newRev + ")";
                    AppLogger.ok("DIAMDSYNC", "Diff inviato al server (rev " + baseRev + " -> " + newRev + ")");
                    host.getMainHandler().post(this::refreshSyncViews);
                } else if (res.statusCode == 409) {
                    handleRevisionConflict(res.conflictCurrentRevision());
                } else {
                    handleNonOkError("PATCH /stock/diff", res, true);
                }
            } catch (Exception e) {
                AppLogger.w("DIAMDSYNC", "Push diff saltato (offline): " + e.getMessage());
            }
        });
    }

    /**
     * Invia in background l'intero inventario locale tramite {@code PUT /api/v1/stock}
     * (usato dopo Inizializza da zero, Import CSV/Excel o Ripristino Snapshot).
     */
    public void pushFullStock(boolean forceOverwrite) {
        PrefsManager prefs = host.getPrefs();
        if (!prefs.isSyncFeatureEnabled() || !prefs.isDiamdSyncAuthenticated()) return;

        List<StockItem> allItems = host.getDb().getAllItems();
        JSONArray itemsArr = DiamondSyncClient.itemsToJsonArray(allItems);
        Long baseRev = (forceOverwrite || prefs.getDiamdSyncLastRevision() < 0)
                ? null
                : prefs.getDiamdSyncLastRevision();

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient.ApiResult res = callAuthenticated((c, tok) ->
                        c.replaceStock(tok, baseRev, itemsArr));
                if (res.isOk()) {
                    long newRev = res.json.optLong("revision", 0L);
                    prefs.setDiamdSyncLastRevision(newRev);
                    lastSyncStatusText = "Sincronizzato (rev " + newRev + ")";
                    AppLogger.ok("DIAMDSYNC", "Full stock inviato (" + allItems.size()
                            + " articoli, rev " + newRev + ")");
                    host.getMainHandler().post(this::refreshSyncViews);
                } else if (res.statusCode == 409) {
                    handleRevisionConflict(res.conflictCurrentRevision());
                } else {
                    handleNonOkError("PUT /stock", res, true);
                }
            } catch (Exception e) {
                AppLogger.w("DIAMDSYNC", "Push full stock saltato (offline): " + e.getMessage());
            }
        });
    }

    /** Carica in background un nuovo snapshot su {@code POST /api/v1/snapshots} quando autenticato. */
    public void pushSnapshotAsync(long createdAt, String label, String brand,
                                  String sourceFile, List<StockItem> items) {
        if (!host.getPrefs().isSyncFeatureEnabled() || !host.getPrefs().isDiamdSyncAuthenticated()) return;
        String itemsJson = DiamondSyncClient.itemsToJsonArray(items).toString();

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient.ApiResult res = callAuthenticated((c, tok) ->
                        c.uploadSnapshot(tok, createdAt, label, brand, sourceFile, itemsJson));
                if (res.isOk()) {
                    AppLogger.ok("DIAMDSYNC", "Snapshot caricato sul server (uuid="
                            + res.json.optString("uuid", "") + ")");
                } else {
                    AppLogger.w("DIAMDSYNC", "Upload snapshot HTTP " + res.statusCode + ": " + res.errorMessage());
                }
            } catch (Exception e) {
                AppLogger.w("DIAMDSYNC", "Upload snapshot saltato (offline): " + e.getMessage());
            }
        });
    }

    /**
     * Sincronizza profilo e preferenze non sensibili su {@code PUT /api/v1/profile}
     * (non invia mai {@code gemini_api_key} né password).
     */
    public void pushProfileAsync() {
        PrefsManager prefs = host.getPrefs();
        if (!prefs.isSyncFeatureEnabled() || !prefs.isDiamdSyncAuthenticated()) return;

        host.getExecutor().execute(() -> {
            try {
                JSONArray customBrands = new JSONArray();
                for (String b : prefs.getCustomBrands()) {
                    customBrands.put(b);
                }
                JSONObject body = new JSONObject()
                        .put("first_name", prefs.getUserFirstName())
                        .put("last_name", prefs.getUserLastName())
                        .put("avatar_color", prefs.getUserAvatarColor())
                        .put("active_brand", prefs.getBrand())
                        .put("custom_brands", customBrands)
                        .put("app_theme", prefs.getTheme())
                        .put("custom_accent_color", prefs.getCustomColor());

                DiamondSyncClient.ApiResult res = callAuthenticated((c, tok) -> c.updateProfile(tok, body));
                if (res.isOk()) {
                    AppLogger.ok("DIAMDSYNC", "Profilo e stile sincronizzati con il server");
                }
            } catch (Exception e) {
                AppLogger.w("DIAMDSYNC", "Sync profilo saltato (offline): " + e.getMessage());
            }
        });
    }

    // ==================== GESTIONE TOKEN, 401 RETRY & CONFLITTI 409 ====================

    /**
     * Esegue una chiamata protetta da Bearer token gestendo automaticamente:
     * <ol>
     *   <li>rinnovo preventivo via {@code POST /api/v1/auth/refresh} se mancano meno di 24 ore alla scadenza;</li>
     *   <li>un singolo tentativo di re-login silenzioso in caso di {@code 401} (escluso {@code ACCOUNT_DISABLED}).</li>
     * </ol>
     */
    private DiamondSyncClient.ApiResult callAuthenticated(AuthedCall call) throws Exception {
        PrefsManager prefs = host.getPrefs();
        DiamondSyncClient client = createClient(prefs.getDiamdSyncServer());
        String token = prefs.getDiamdSyncToken();
        long expiresAt = prefs.getDiamdSyncTokenExpiresAt();

        // Rinnovo proattivo se il token è vicino alla scadenza (entro 24h)
        if (!token.isEmpty() && expiresAt > 0 && System.currentTimeMillis() > expiresAt - REFRESH_THRESHOLD_MS) {
            try {
                DiamondSyncClient.ApiResult ref = client.refreshToken(token);
                if (ref.isOk()) {
                    String newTok = ref.json.optString("token", "");
                    long newExp = ref.json.optLong("expires_at", expiresAt);
                    if (!newTok.isEmpty()) {
                        token = newTok;
                        prefs.setDiamdSyncToken(newTok);
                        prefs.setDiamdSyncTokenExpiresAt(newExp);
                        AppLogger.ok("DIAMDSYNC", "Token Bearer rinnovato automaticamente");
                    }
                }
            } catch (Exception ignored) {
            }
        }

        DiamondSyncClient.ApiResult res = call.run(client, token);

        // Su 401 da token scaduto/revocato tenta al massimo 1 re-login silenzioso se ci sono credenziali salvate
        if (res.statusCode == 401 && !"ACCOUNT_DISABLED".equals(res.errorCode())) {
            prefs.setDiamdSyncToken("");
            String savedUser = prefs.getDiamdSyncUsername();
            String savedPass = prefs.getDiamdSyncPassword();
            if (!savedUser.isEmpty() && !savedPass.isEmpty()) {
                DiamondSyncClient.ApiResult reLogin = client.login(savedUser, savedPass);
                if (reLogin.isOk()) {
                    String freshTok = reLogin.json.optString("token", "");
                    long freshExp = reLogin.json.optLong("expires_at", 0L);
                    if (!freshTok.isEmpty()) {
                        prefs.setDiamdSyncToken(freshTok);
                        prefs.setDiamdSyncTokenExpiresAt(freshExp);
                        AppLogger.ok("DIAMDSYNC", "Re-login silenzioso riuscito dopo 401");
                        return call.run(client, freshTok);
                    }
                }
            }
        }

        if (res.statusCode == 403 && "ACCOUNT_DISABLED".equals(res.errorCode())) {
            prefs.setDiamdSyncToken("");
        }
        return res;
    }

    /** Procedura 4.4: su 409 REVISION_CONFLICT scarica lo stato aggiornato e chiede all'utente come risolvere. */
    private void handleRevisionConflict(long hintedRev) {
        try {
            DiamondSyncClient.ApiResult dl = callAuthenticated(DiamondSyncClient::downloadStock);
            if (!dl.isOk()) return;
            long remoteRev = dl.json.optLong("revision", hintedRev);
            List<StockItem> remoteItems = DiamondSyncClient.parseStockItems(dl.json.optJSONArray("items"));
            int localCount = host.getDb().getAllItems().size();

            AppLogger.w("DIAMDSYNC", "Conflitto revisione 409 rilevato (remoto rev " + remoteRev + ")");
            host.getMainHandler().post(() -> showSyncResolutionDialog(
                    "Conflitto sincronizzazione (rev " + remoteRev + ")",
                    "Un altro dispositivo ha modificato lo stock sul server (" + remoteItems.size()
                            + " articoli remoti contro " + localCount + " articoli locali). Scegli come risolvere:",
                    remoteRev, remoteItems));
        } catch (Exception e) {
            AppLogger.e("DIAMDSYNC", "Errore gestione conflitto 409", e);
        }
    }

    /** Dialog tematizzato per risolvere conflitti 409 o differenze al primo collegamento. */
    private void showSyncResolutionDialog(String title, String message,
                                          long remoteRev, List<StockItem> remoteItems) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        PrefsManager prefs = host.getPrefs();

        LinearLayout box = ui.createDialogContainer(title);

        TextView msgTv = new TextView(host);
        msgTv.setText(message);
        msgTv.setTextColor(palette.textSecondary);
        msgTv.setTextSize(13);
        box.addView(msgTv);

        AlertDialog dialog = ui.showThemedDialog(box, false);

        Button keepRemoteBtn = ui.createPrimaryButton("Usa dati del server (" + remoteItems.size() + " art.)");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = ui.dp(14);
        keepRemoteBtn.setOnClickListener(v -> {
            host.getDb().replaceAllItems(remoteItems);
            prefs.setDiamdSyncLastRevision(remoteRev);
            lastSyncStatusText = "Allineato al server (rev " + remoteRev + ")";
            dialog.dismiss();
            ui.toast("Stock aggiornato dal server (rev " + remoteRev + ")");
            refreshSyncViews();
        });
        box.addView(keepRemoteBtn, lp1);

        Button mergeBtn = ui.createSecondaryButton("Unisci (mantieni entrambi)");
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = ui.dp(8);
        mergeBtn.setOnClickListener(v -> {
            List<StockItem> localSnapshot = host.getDb().getAllItems();
            host.getDb().replaceAllItems(remoteItems);
            host.getDb().upsertAll(localSnapshot);
            prefs.setDiamdSyncLastRevision(remoteRev);
            dialog.dismiss();
            ui.toast("Stock unito: invio al server...");
            pushFullStock(false);
            refreshSyncViews();
        });
        box.addView(mergeBtn, lp2);

        Button overwriteServerBtn = ui.createSecondaryButton("Sovrascrivi server con i dati locali");
        overwriteServerBtn.setTextColor(palette.danger);
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp3.topMargin = ui.dp(8);
        overwriteServerBtn.setOnClickListener(v -> {
            prefs.setDiamdSyncLastRevision(remoteRev);
            dialog.dismiss();
            ui.toast("Invio stock locale al server...");
            pushFullStock(false);
        });
        box.addView(overwriteServerBtn, lp3);

        Button cancelBtn = ui.createSecondaryButton("Decidi più tardi");
        LinearLayout.LayoutParams lp4 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp4.topMargin = ui.dp(8);
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        box.addView(cancelBtn, lp4);
    }

    private void finishSyncSuccess(String statusMsg, boolean showToast) {
        host.getMainHandler().post(() -> {
            isBusy = false;
            lastSyncStatusText = statusMsg;
            if (showToast) host.ui().toast(statusMsg);
            refreshSyncViews();
        });
    }

    private void handleNonOkError(String op, DiamondSyncClient.ApiResult res, boolean silent) {
        String err = formatApiError(res);
        AppLogger.w("DIAMDSYNC", op + " fallito (HTTP " + res.statusCode + " / " + res.errorCode() + "): " + err);
        host.getMainHandler().post(() -> {
            isBusy = false;
            lastSyncStatusText = err;
            if (!silent) host.ui().toast("DiamondSync: " + err);
            refreshSyncViews();
        });
    }

    private String formatApiError(DiamondSyncClient.ApiResult res) {
        String code = res.errorCode();
        if ("INVALID_CREDENTIALS".equals(code)) return "Username o password errati.";
        if ("RATE_LIMITED".equals(code) || res.statusCode == 429) {
            return "Troppi tentativi ravvicinati: attendi 60 secondi prima di riprovare.";
        }
        if ("ACCOUNT_DISABLED".equals(code)) return res.errorMessage();
        if ("MISSING_TOKEN".equals(code) || "INVALID_TOKEN".equals(code) || "TOKEN_REVOKED".equals(code)) {
            return "Sessione scaduta: riautenticati in Impostazioni avanzate → DiamdSync.";
        }
        return res.errorMessage();
    }

    private void refreshSyncViews() {
        if (host.isTabActive(MainActivity.TAB_STOCK) || host.isTabActive(MainActivity.TAB_SETTINGS)) {
            host.renderActiveTab();
        }
    }
}
