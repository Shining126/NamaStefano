package com.namastefano.app;

import android.app.AlertDialog;
import android.graphics.Color;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
     * Verifica solo la raggiungibilità di un server Diamond Sync System ({@code GET /api/v1/health}).
     * In caso di successo restituisce in {@link ConnectCallback#onSuccess(String)} la stringa
     * {@code "<normalizedUrl>|<version>"} per sbloccare il passaggio successivo di accesso/registrazione.
     */
    public void verifyServerHealth(String serverUrl, ConnectCallback callback) {
        String cleanServer = serverUrl != null ? serverUrl.trim() : "";
        if (cleanServer.isEmpty()) {
            if (callback != null) callback.onError("Inserisci l'indirizzo del server Diamond Sync System.");
            return;
        }
        if (isBusy) {
            if (callback != null) callback.onError("Operazione Diamond Sync System già in corso...");
            return;
        }
        isBusy = true;
        if (callback != null) callback.onStatus("Verifica raggiungibilità server in corso...");

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient client = createClient(cleanServer);
                DiamondSyncClient.ApiResult healthRes = client.health();
                if (!healthRes.isOk()) {
                    String err = "Server non valido o non pronto (HTTP " + healthRes.statusCode + "): "
                            + formatApiError(healthRes);
                    AppLogger.w("DIAMDSYNC", "Verifica server fallita: " + err);
                    host.getMainHandler().post(() -> {
                        isBusy = false;
                        if (callback != null) callback.onError(err);
                    });
                    return;
                }
                String ver = healthRes.json.optString("version", "");
                String normalized = client.getBaseUrl();
                AppLogger.ok("DIAMDSYNC", "Server Diamond Sync System verificato: " + normalized
                        + (ver.isEmpty() ? "" : " (v" + ver + ")"));
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    if (callback != null) callback.onSuccess(normalized + "|" + ver);
                });
            } catch (Exception e) {
                AppLogger.e("DIAMDSYNC", "Verifica server fallita", e);
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    String err = e.getMessage() != null ? e.getMessage() : "Server non raggiungibile";
                    if (callback != null) callback.onError(err);
                });
            }
        });
    }

    /**
     * Esegue immediatamente il test ({@code GET /api/v1/health}) e l'accesso account con e-mail
     * ({@code POST /api/v1/auth/login}). Se {@code pullAccountData} è true, scarica subito anche
     * configurazione account ({@code GET /api/v1/profile}) e inventario ({@code GET /api/v1/stock}).
     */
    public void testAndConnect(String serverUrl, String email, String password, ConnectCallback callback) {
        testAndConnect(serverUrl, email, password, false, callback);
    }

    public void testAndConnect(String serverUrl, String email, String password,
                               boolean pullAccountData, ConnectCallback callback) {
        PrefsManager prefs = host.getPrefs();
        String cleanServer = serverUrl != null ? serverUrl.trim() : "";
        String cleanEmail = email != null ? email.trim().toLowerCase(java.util.Locale.ROOT) : "";
        String safePass = password != null ? password : "";

        if (cleanServer.isEmpty() || cleanEmail.isEmpty() || safePass.isEmpty()) {
            if (callback != null) callback.onError("Compila indirizzo server, e-mail e password.");
            return;
        }
        if (!isValidEmailFormat(cleanEmail)) {
            if (callback != null) callback.onError("Inserisci un'e-mail valida (es. mario@esempio.it).");
            return;
        }
        if (isBusy) {
            if (callback != null) callback.onError("Operazione Diamond Sync System già in corso...");
            return;
        }

        boolean accountChanged = !cleanServer.equalsIgnoreCase(prefs.getDiamdSyncServer())
                || !cleanEmail.equalsIgnoreCase(prefs.getDiamdSyncEmail());

        isBusy = true;
        if (callback != null) callback.onStatus("Test connessione a Diamond Sync System...");

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient client = createClient(cleanServer);

                // Fase 1: test raggiungibilità server (/api/v1/health)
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
                                + " • Accesso account in corso...");
                    }
                });

                // Fase 2: login account con e-mail e password (/api/v1/auth/login)
                DiamondSyncClient.ApiResult loginRes = client.login(cleanEmail, safePass);
                if (!loginRes.isOk()) {
                    String err = formatApiError(loginRes);
                    AppLogger.w("DIAMDSYNC", "Login fallito (" + loginRes.statusCode + " / " + loginRes.errorCode() + "): " + err);
                    host.getMainHandler().post(() -> {
                        isBusy = false;
                        lastSyncStatusText = "Errore accesso: " + err;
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
                prefs.setDiamdSyncEmail(cleanEmail);
                prefs.setDiamdSyncPassword(safePass);
                prefs.setDiamdSyncToken(token);
                prefs.setDiamdSyncTokenExpiresAt(expiresAt);
                if (accountChanged) {
                    prefs.setDiamdSyncLastRevision(-1L);
                }

                JSONObject userObj = loginRes.json.optJSONObject("user");
                if (userObj != null) {
                    prefs.applyAccountConfigJson(userObj);
                }

                // Recupera sempre il profilo dal server (sia nel Wizard che dalle Impostazioni, così
                // non si perdono mai configurazioni, avatar o Gemini API Key già salvate sull'account)
                try {
                    String oldAvatarColor = prefs.getUserAvatarColor();
                    long oldAvatarSeed = prefs.getUserAvatarSeed();
                    DiamondSyncClient.ApiResult profRes = client.getProfile(token);
                    if (profRes.isOk()) {
                        prefs.applyAccountConfigJson(profRes.json);
                        syncAvatarWithServer(client, token, profRes.json, oldAvatarColor, oldAvatarSeed);
                        AppLogger.ok("DIAMDSYNC", "Profilo account sincronizzato dal server (API Key presente: "
                                + (!prefs.getApiKey().isEmpty()) + ")");
                    } else {
                        AppLogger.w("DIAMDSYNC", "GET /api/v1/profile HTTP " + profRes.statusCode
                                + ": " + profRes.errorMessage());
                    }
                } catch (Exception e) {
                    AppLogger.w("DIAMDSYNC", "Errore lettura profilo server: " + e.getMessage());
                }

                int restoredItems = 0;
                int restoredSnaps = 0;
                if (pullAccountData) {
                    host.getMainHandler().post(() -> {
                        if (callback != null) {
                            callback.onStatus("Recupero inventario e snapshot...");
                        }
                    });
                    try {
                        DiamondSyncClient.ApiResult stockRes = client.downloadStock(token);
                        if (stockRes.isOk()) {
                            long remoteRev = stockRes.json.optLong("revision", 0L);
                            List<StockItem> remoteItems = DiamondSyncClient.parseStockItems(
                                    stockRes.json.optJSONArray("items"));
                            host.getDb().replaceAllItems(remoteItems);
                            prefs.setDiamdSyncLastRevision(remoteRev);
                            restoredItems = remoteItems.size();
                            AppLogger.ok("DIAMDSYNC", "Stock recuperato dal server (" + restoredItems
                                    + " articoli, rev " + remoteRev + ")");
                        } else {
                            AppLogger.w("DIAMDSYNC", "GET /api/v1/stock HTTP " + stockRes.statusCode
                                    + ": " + stockRes.errorMessage());
                        }
                    } catch (Exception e) {
                        AppLogger.w("DIAMDSYNC", "Errore download stock in recupero: " + e.getMessage());
                    }
                    restoredSnaps = pullSnapshotsFromServer(client, token);
                }

                final int finalRestored = restoredItems;
                final int finalSnaps = restoredSnaps;
                final boolean hasApiKey = !prefs.getApiKey().isEmpty();
                AppLogger.ok("DIAMDSYNC", "Accesso Diamond Sync System riuscito per " + cleanEmail + " su " + client.getBaseUrl());
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    String okMsg = pullAccountData
                            ? ("Account recuperato (" + cleanEmail + ") • " + finalRestored + " articoli"
                            + (finalSnaps > 0 ? (" • " + finalSnaps + " snapshot") : "")
                            + (hasApiKey ? " • API Key OK" : ""))
                            : ("Connesso come " + cleanEmail + " su " + client.getBaseUrl());
                    lastSyncStatusText = okMsg;
                    if (callback != null) callback.onSuccess(okMsg);
                });
            } catch (Exception e) {
                AppLogger.e("DIAMDSYNC", "Errore accesso Diamond Sync System", e);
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
     * Registra un nuovo account <b>Diamond Sync System</b> direttamente dall'app ({@code POST /api/v1/auth/register}),
     * autentica subito la sessione e invia immediatamente al server tutta la configurazione app
     * (inclusa la Gemini API Key se {@code syncGeminiApiKey} è attivo), lo stock locale e gli snapshot locali.
     */
    public void registerAndConnect(String serverUrl, String email, String password,
                                   boolean syncGeminiApiKey, ConnectCallback callback) {
        PrefsManager prefs = host.getPrefs();
        String cleanServer = serverUrl != null ? serverUrl.trim() : "";
        String cleanEmail = email != null ? email.trim().toLowerCase(java.util.Locale.ROOT) : "";
        String safePass = password != null ? password : "";

        if (cleanServer.isEmpty() || cleanEmail.isEmpty() || safePass.isEmpty()) {
            if (callback != null) callback.onError("Compila indirizzo server, e-mail e password.");
            return;
        }
        if (!isValidEmailFormat(cleanEmail)) {
            if (callback != null) callback.onError("Inserisci un'e-mail valida (es. mario@esempio.it).");
            return;
        }
        if (safePass.length() < 8) {
            if (callback != null) callback.onError("La password deve contenere almeno 8 caratteri.");
            return;
        }
        if (isBusy) {
            if (callback != null) callback.onError("Operazione Diamond Sync System già in corso...");
            return;
        }

        isBusy = true;
        if (callback != null) callback.onStatus("Test connessione a Diamond Sync System...");

        host.getExecutor().execute(() -> {
            try {
                DiamondSyncClient client = createClient(cleanServer);

                // Fase 1: verifica server
                DiamondSyncClient.ApiResult healthRes = client.health();
                if (!healthRes.isOk()) {
                    String err = "Server non pronto (HTTP " + healthRes.statusCode + "): " + formatApiError(healthRes);
                    AppLogger.w("DIAMDSYNC", "Test health registrazione fallito: " + err);
                    host.getMainHandler().post(() -> {
                        isBusy = false;
                        lastSyncStatusText = err;
                        if (callback != null) callback.onError(err);
                    });
                    return;
                }

                host.getMainHandler().post(() -> {
                    if (callback != null) callback.onStatus("Registrazione nuovo account in corso...");
                });

                // Fase 2: registrazione in-app (/api/v1/auth/register)
                DiamondSyncClient.ApiResult regRes = client.register(
                        cleanEmail, safePass, prefs.getUserFirstName(), prefs.getEffectiveUserLastName());
                if (!regRes.isOk()) {
                    String err = formatApiError(regRes);
                    AppLogger.w("DIAMDSYNC", "Registrazione fallita (" + regRes.statusCode + " / "
                            + regRes.errorCode() + "): " + err);
                    host.getMainHandler().post(() -> {
                        isBusy = false;
                        lastSyncStatusText = "Errore registrazione: " + err;
                        if (callback != null) callback.onError(err);
                    });
                    return;
                }

                String token = regRes.json.optString("token", "");
                long expiresAt = regRes.json.optLong("expires_at", 0L);

                // Fallback automatico se /auth/register risponde 201 senza token: esegue subito /auth/login
                if (token.isEmpty()) {
                    DiamondSyncClient.ApiResult loginRes = client.login(cleanEmail, safePass);
                    if (!loginRes.isOk()) {
                        String err = formatApiError(loginRes);
                        throw new Exception("Account creato ma accesso fallito: " + err);
                    }
                    token = loginRes.json.optString("token", "");
                    expiresAt = loginRes.json.optLong("expires_at", 0L);
                }
                if (token.isEmpty()) {
                    throw new Exception("Risposta server non valida: token mancante dopo la registrazione.");
                }

                prefs.setDiamdSyncServer(client.getBaseUrl());
                prefs.setDiamdSyncEmail(cleanEmail);
                prefs.setDiamdSyncPassword(safePass);
                prefs.setDiamdSyncToken(token);
                prefs.setDiamdSyncTokenExpiresAt(expiresAt);
                prefs.setDiamdSyncLastRevision(-1L);
                prefs.setSyncGeminiApiKeyEnabled(syncGeminiApiKey);

                host.getMainHandler().post(() -> {
                    if (callback != null) callback.onStatus("Invio profilo, impostazioni e dati al server...");
                });

                // Fase 3: genera e carica subito l'immagine avatar PNG (256x256 senza iniziali) + profilo completo
                final String authToken = token;
                uploadCurrentAvatarPngSync(client, authToken);
                try {
                    JSONObject profileBody = prefs.exportAccountConfigJson();
                    DiamondSyncClient.ApiResult profRes = client.updateProfile(authToken, profileBody);
                    if (profRes.isOk()) {
                        AppLogger.ok("DIAMDSYNC", "Profilo e configurazione iniziali caricati su Diamond Sync System");
                    } else {
                        AppLogger.w("DIAMDSYNC", "PUT /api/v1/profile post-registrazione HTTP "
                                + profRes.statusCode + ": " + profRes.errorMessage());
                    }
                } catch (Exception e) {
                    AppLogger.w("DIAMDSYNC", "Errore upload profilo post-registrazione: " + e.getMessage());
                }

                // Fase 4: se ci sono già articoli o snapshot locali (es. registrazione da Impostazioni), inviali subito
                List<StockItem> localItems = host.getDb().getAllItems();
                if (!localItems.isEmpty()) {
                    try {
                        DiamondSyncClient.ApiResult upRes = client.replaceStock(
                                authToken, null, DiamondSyncClient.itemsToJsonArray(localItems));
                        if (upRes.isOk()) {
                            prefs.setDiamdSyncLastRevision(upRes.json.optLong("revision", 1L));
                        }
                    } catch (Exception ignored) {
                    }
                } else {
                    prefs.setDiamdSyncLastRevision(0L);
                }

                List<StockDbHelper.SnapshotEntry> localSnaps = host.getDb().getAllSnapshots();
                for (int i = localSnaps.size() - 1; i >= 0; i--) {
                    StockDbHelper.SnapshotEntry snap = localSnaps.get(i);
                    try {
                        String itemsJson = host.getDb().getSnapshotItemsJson(snap.id);
                        client.uploadSnapshot(authToken, snap.createdAt, snap.label, snap.brand, snap.sourceFile, itemsJson);
                    } catch (Exception ignored) {
                    }
                }

                final boolean syncedKey = syncGeminiApiKey && !prefs.getApiKey().isEmpty();
                AppLogger.ok("DIAMDSYNC", "Registrazione Diamond Sync System completata per " + cleanEmail);
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    String okMsg = "Account creato e sincronizzato (" + cleanEmail + ")"
                            + (syncedKey ? " • API Key salvata" : "");
                    lastSyncStatusText = okMsg;
                    if (callback != null) callback.onSuccess(okMsg);
                });
            } catch (Exception e) {
                AppLogger.e("DIAMDSYNC", "Errore registrazione Diamond Sync System", e);
                host.getMainHandler().post(() -> {
                    isBusy = false;
                    String err = e.getMessage() != null ? e.getMessage() : "Errore di registrazione";
                    lastSyncStatusText = "Errore: " + err;
                    if (callback != null) callback.onError(err);
                });
            }
        });
    }

    /**
     * Esegue il login reale su {@code POST /api/v1/auth/login} con e-mail e password.
     */
    public void authenticateAndSave(String serverUrl, String email, String password, Runnable onUiUpdate) {
        testAndConnect(serverUrl, email, password, false, new ConnectCallback() {
            @Override
            public void onStatus(String message) {
                lastSyncStatusText = message;
                if (onUiUpdate != null) onUiUpdate.run();
            }

            @Override
            public void onSuccess(String summary) {
                host.ui().toast("Accesso a Diamond Sync System riuscito!");
                if (onUiUpdate != null) onUiUpdate.run();
                syncNow(false);
            }

            @Override
            public void onError(String errorMessage) {
                host.ui().toast("Errore Diamond Sync System: " + errorMessage);
                if (onUiUpdate != null) onUiUpdate.run();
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
            AppLogger.i("DIAMDSYNC", "Sessione Diamond Sync System disconnessa");
            host.getMainHandler().post(() -> {
                lastSyncStatusText = "Disconnesso da Diamond Sync System.";
                host.ui().toast("Disconnesso da Diamond Sync System");
                if (onUiUpdate != null) onUiUpdate.run();
            });
        });
    }

    /** Verifica la raggiungibilità di {@code GET /api/v1/health} (usato nella scheda Debug). */
    public void testServerHealth() {
        String server = host.getPrefs().getDiamdSyncServer();
        if (server.isEmpty()) {
            host.ui().toast("Configura prima l'indirizzo server Diamond Sync System nelle Impostazioni avanzate.");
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
        if (!prefs.isSyncFeatureEnabled()) return;
        if (!prefs.isDiamdSyncAuthenticated()) {
            if (!silent) host.ui().toast("Accedi prima a Diamond Sync System nelle Impostazioni avanzate.");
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
                // Sincronizza prima il profilo e lo stile dal server (tema, colore accento, brand, avatar PNG/RGB, API Key)
                try {
                    String oldTheme = prefs.getTheme();
                    String oldColor = prefs.getCustomColor();
                    String oldBrand = prefs.getBrand();
                    String oldName = prefs.getUserFullName();
                    long oldAvatar = prefs.getUserAvatarSeed();
                    String oldAvatarColor = prefs.getUserAvatarColor();
                    boolean oldCheatPdf = prefs.isCheatPdfEnabled();

                    DiamondSyncClient.ApiResult profRes = callAuthenticated(DiamondSyncClient::getProfile);
                    if (profRes.isOk()) {
                        prefs.applyAccountConfigJson(profRes.json);
                        DiamondSyncClient avClient = createClient(prefs.getDiamdSyncServer());
                        boolean avatarChanged = syncAvatarWithServer(
                                avClient, prefs.getDiamdSyncToken(), profRes.json, oldAvatarColor, oldAvatar);
                        boolean uiChanged = avatarChanged
                                || !oldTheme.equals(prefs.getTheme())
                                || !oldColor.equalsIgnoreCase(prefs.getCustomColor())
                                || !oldBrand.equals(prefs.getBrand())
                                || !oldName.equals(prefs.getUserFullName())
                                || oldAvatar != prefs.getUserAvatarSeed()
                                || !oldAvatarColor.equalsIgnoreCase(prefs.getUserAvatarColor())
                                || oldCheatPdf != prefs.isCheatPdfEnabled();
                        if (uiChanged) {
                            AppLogger.ok("DIAMDSYNC", "Stile/profilo/avatar aggiornato dal server (tema="
                                    + prefs.getTheme() + ", colore=" + prefs.getCustomColor()
                                    + ", brand=" + prefs.getBrand() + ", avatarChanged=" + avatarChanged + ")");
                            host.getMainHandler().post(host::rebuildFullUi);
                        }
                    } else {
                        AppLogger.w("DIAMDSYNC", "GET /api/v1/profile in syncNow HTTP "
                                + profRes.statusCode + ": " + profRes.errorMessage());
                    }
                } catch (Exception e) {
                    AppLogger.w("DIAMDSYNC", "Sync profilo in syncNow fallito: " + e.getMessage());
                }

                // Sincronizza gli snapshot in entrambe le direzioni (scarica mancanti + carica locali non presenti)
                syncSnapshotsBidirectional();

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
                                    "Primo collegamento Diamond Sync System",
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
     * Scarica dal server gli snapshot non ancora presenti nel database SQLite locale
     * ({@code GET /api/v1/snapshots} + {@code GET /api/v1/snapshots/{uuid}}).
     */
    private int pullSnapshotsFromServer(DiamondSyncClient client, String token) {
        int downloaded = 0;
        try {
            DiamondSyncClient.ApiResult listRes = client.listSnapshots(token, 100, 0);
            if (!listRes.isOk()) {
                AppLogger.w("DIAMDSYNC", "GET /api/v1/snapshots HTTP " + listRes.statusCode
                        + ": " + listRes.errorMessage());
                return 0;
            }
            JSONArray arr = extractSnapshotsArray(listRes.json);
            if (arr == null || arr.length() == 0) return 0;

            StockDbHelper db = host.getDb();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.optJSONObject(i);
                if (s == null) continue;
                long createdAt = s.optLong("created_at", 0L);
                String label = s.optString("label", "Snapshot");
                String brand = s.optString("brand", "");
                String sourceFile = s.optString("source_file", "");
                String uuid = s.optString("uuid", s.optString("id", ""));

                if (createdAt > 0 && db.hasSnapshot(createdAt, label)) continue;

                JSONArray itemsArr = extractSnapshotItemsArray(s);
                if (itemsArr == null && !uuid.isEmpty()) {
                    try {
                        DiamondSyncClient.ApiResult detail = client.getSnapshot(token, uuid);
                        if (detail.isOk()) {
                            JSONObject detailObj = detail.json.optJSONObject("snapshot");
                            itemsArr = extractSnapshotItemsArray(detailObj != null ? detailObj : detail.json);
                        }
                    } catch (Exception ignored) {
                    }
                }
                List<StockItem> items = DiamondSyncClient.parseStockItems(itemsArr);
                long inserted = db.saveSnapshotWithTimestamp(createdAt, label, brand, sourceFile, items);
                if (inserted >= 0) downloaded++;
            }
            if (downloaded > 0) {
                AppLogger.ok("DIAMDSYNC", "Scaricati " + downloaded + " snapshot dal server");
            }
        } catch (Exception e) {
            AppLogger.w("DIAMDSYNC", "Download snapshot fallito: " + e.getMessage());
        }
        return downloaded;
    }

    /**
     * Sincronizzazione bidirezionale degli snapshot: scarica quelli mancanti dal server e carica
     * sul server eventuali snapshot locali creati offline o prima del collegamento account.
     */
    private void syncSnapshotsBidirectional() {
        try {
            DiamondSyncClient.ApiResult listRes = callAuthenticated((c, tok) -> c.listSnapshots(tok, 100, 0));
            if (!listRes.isOk()) {
                AppLogger.w("DIAMDSYNC", "Sync snapshot list HTTP " + listRes.statusCode
                        + ": " + listRes.errorMessage());
                return;
            }
            JSONArray remoteArr = extractSnapshotsArray(listRes.json);
            Set<String> remoteKeys = new HashSet<>();
            StockDbHelper db = host.getDb();
            int downloaded = 0;

            if (remoteArr != null) {
                for (int i = 0; i < remoteArr.length(); i++) {
                    JSONObject s = remoteArr.optJSONObject(i);
                    if (s == null) continue;
                    long createdAt = s.optLong("created_at", 0L);
                    String label = s.optString("label", "Snapshot");
                    String brand = s.optString("brand", "");
                    String sourceFile = s.optString("source_file", "");
                    String uuid = s.optString("uuid", s.optString("id", ""));
                    remoteKeys.add(createdAt + "|" + label);

                    if (createdAt > 0 && db.hasSnapshot(createdAt, label)) continue;

                    JSONArray itemsArr = extractSnapshotItemsArray(s);
                    if (itemsArr == null && !uuid.isEmpty()) {
                        try {
                            final String targetUuid = uuid;
                            DiamondSyncClient.ApiResult detail = callAuthenticated((c, tok) -> c.getSnapshot(tok, targetUuid));
                            if (detail.isOk()) {
                                JSONObject detailObj = detail.json.optJSONObject("snapshot");
                                itemsArr = extractSnapshotItemsArray(detailObj != null ? detailObj : detail.json);
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    List<StockItem> items = DiamondSyncClient.parseStockItems(itemsArr);
                    if (db.saveSnapshotWithTimestamp(createdAt, label, brand, sourceFile, items) >= 0) {
                        downloaded++;
                    }
                }
            }

            // Carica sul server gli snapshot locali non ancora presenti lato server (dal più vecchio al più recente)
            List<StockDbHelper.SnapshotEntry> localSnaps = db.getAllSnapshots();
            int uploaded = 0;
            for (int i = localSnaps.size() - 1; i >= 0; i--) {
                StockDbHelper.SnapshotEntry snap = localSnaps.get(i);
                String key = snap.createdAt + "|" + (snap.label != null ? snap.label : "Snapshot");
                if (remoteKeys.contains(key)) continue;

                String itemsJson = db.getSnapshotItemsJson(snap.id);
                DiamondSyncClient.ApiResult up = callAuthenticated((c, tok) ->
                        c.uploadSnapshot(tok, snap.createdAt, snap.label, snap.brand, snap.sourceFile, itemsJson));
                if (up.isOk()) {
                    uploaded++;
                } else {
                    AppLogger.w("DIAMDSYNC", "Upload snapshot locale HTTP " + up.statusCode + ": " + up.errorMessage());
                }
            }
            if (downloaded > 0 || uploaded > 0) {
                AppLogger.ok("DIAMDSYNC", "Snapshot sincronizzati: " + downloaded + " scaricati, " + uploaded + " caricati");
            }
        } catch (Exception e) {
            AppLogger.w("DIAMDSYNC", "Sync snapshot saltato: " + e.getMessage());
        }
    }

    private static JSONArray extractSnapshotsArray(JSONObject json) {
        if (json == null) return null;
        JSONArray a = json.optJSONArray("snapshots");
        if (a != null) return a;
        a = json.optJSONArray("items");
        if (a != null) return a;
        return json.optJSONArray("data");
    }

    private static JSONArray extractSnapshotItemsArray(JSONObject snapObj) {
        if (snapObj == null) return null;
        JSONArray direct = snapObj.optJSONArray("items");
        if (direct != null) return direct;
        String itemsJson = snapObj.optString("items_json", "").trim();
        if (itemsJson.startsWith("[")) {
            try {
                return new JSONArray(itemsJson);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    /**
     * Sincronizza l'intero account e tutte le impostazioni non sensibili dell'app su {@code PUT /api/v1/profile}
     * (profilo, e-mail, avatar, brand, tema, preferenze e snapshot {@code .conf} senza API Key né password).
     */
    public void pushProfileAsync() {
        PrefsManager prefs = host.getPrefs();
        if (!prefs.isSyncFeatureEnabled() || !prefs.isDiamdSyncAuthenticated()) return;

        host.getExecutor().execute(() -> {
            try {
                JSONObject body = prefs.exportAccountConfigJson();
                DiamondSyncClient.ApiResult res = callAuthenticated((c, tok) -> c.updateProfile(tok, body));
                if (res.isOk()) {
                    AppLogger.ok("DIAMDSYNC", "Account e configurazione app sincronizzati su Diamond Sync System");
                }
            } catch (Exception e) {
                AppLogger.w("DIAMDSYNC", "Sync account/configurazione saltato (offline): " + e.getMessage());
            }
        });
    }

    /**
     * Renderizza lo sfondo profilo corrente come PNG {@code 256×256} (senza iniziali), lo salva
     * localmente in {@code files/avatar_profile.png} e lo carica in background su {@code PUT /api/v1/profile/avatar}
     * seguito da {@code PUT /api/v1/profile} con i metadati RGB/hash aggiornati.
     */
    public void pushAvatarAsync() {
        PrefsManager prefs = host.getPrefs();
        long seed = prefs.getUserAvatarSeed();

        host.getExecutor().execute(() -> {
            try {
                byte[] png = AvatarWaveDrawable.renderPngBytes(seed, AvatarWaveDrawable.EXPORT_SIZE_PX);
                String hash = AvatarWaveDrawable.saveAvatarBytesToDisk(host, png);
                if (hash != null && !hash.isEmpty()) {
                    prefs.setUserAvatarHash(hash);
                    prefs.setUserAvatarUpdatedAt(System.currentTimeMillis());
                }
                if (!prefs.isSyncFeatureEnabled() || !prefs.isDiamdSyncAuthenticated()) return;

                String[] pal = AvatarWaveDrawable.paletteHexForSeed(seed);
                String colorsCsv = pal[0] + "," + pal[1] + "," + pal[2];
                DiamondSyncClient.ApiResult res = callAuthenticated((c, tok) ->
                        c.uploadAvatarPng(tok, png, seed, colorsCsv));
                if (res.isOk()) {
                    String srvHash = res.json.optString("avatar_hash", "");
                    long srvUpd = res.json.optLong("avatar_updated_at", 0L);
                    if (!srvHash.isEmpty()) prefs.setUserAvatarHash(srvHash);
                    if (srvUpd > 0L) prefs.setUserAvatarUpdatedAt(srvUpd);
                    AppLogger.ok("DIAMDSYNC", "Avatar PNG caricato sul server (" + png.length + " B)");
                } else {
                    AppLogger.w("DIAMDSYNC", "PUT /api/v1/profile/avatar HTTP " + res.statusCode
                            + ": " + res.errorMessage());
                }
                // Aggiorna anche i metadati RGB/seed/hash su /api/v1/profile
                callAuthenticated((c, tok) -> c.updateProfile(tok, prefs.exportAccountConfigJson()));
            } catch (Exception e) {
                AppLogger.w("DIAMDSYNC", "Upload avatar PNG saltato (offline): " + e.getMessage());
            }
        });
    }

    /** Versione sincrona (da chiamare solo su thread background) per caricare l'avatar PNG attuale sul server. */
    private void uploadCurrentAvatarPngSync(DiamondSyncClient client, String token) {
        try {
            PrefsManager prefs = host.getPrefs();
            long seed = prefs.getUserAvatarSeed();
            byte[] png = AvatarWaveDrawable.loadAvatarBytesFromDisk(host);
            if (png == null || png.length == 0) {
                png = AvatarWaveDrawable.renderPngBytes(seed, AvatarWaveDrawable.EXPORT_SIZE_PX);
                String localHash = AvatarWaveDrawable.saveAvatarBytesToDisk(host, png);
                if (localHash != null && !localHash.isEmpty()) {
                    prefs.setUserAvatarHash(localHash);
                    prefs.setUserAvatarUpdatedAt(System.currentTimeMillis());
                }
            }
            String[] pal = AvatarWaveDrawable.paletteHexForSeed(seed);
            String colorsCsv = pal[0] + "," + pal[1] + "," + pal[2];
            DiamondSyncClient.ApiResult res = client.uploadAvatarPng(token, png, seed, colorsCsv);
            if (res.isOk()) {
                String srvHash = res.json.optString("avatar_hash", "");
                long srvUpd = res.json.optLong("avatar_updated_at", 0L);
                if (!srvHash.isEmpty()) prefs.setUserAvatarHash(srvHash);
                if (srvUpd > 0L) prefs.setUserAvatarUpdatedAt(srvUpd);
                AppLogger.ok("DIAMDSYNC", "Avatar PNG iniziale caricato sul server (" + png.length + " B)");
            } else if (res.statusCode != 404) {
                AppLogger.w("DIAMDSYNC", "PUT /api/v1/profile/avatar HTTP " + res.statusCode
                        + ": " + res.errorMessage());
            }
        } catch (Exception e) {
            AppLogger.w("DIAMDSYNC", "Upload avatar PNG iniziale saltato: " + e.getMessage());
        }
    }

    /**
     * Sincronizza l'immagine profilo con il server (download binario PNG/JPEG/WebP se modificata sul server,
     * generazione mesh-gradient da colore RGB se il server ha cambiato solo {@code avatar_color}/{@code avatar_rgb},
     * oppure upload automatico del PNG locale se il server non ne ha ancora uno).
     *
     * @return {@code true} se l'immagine profilo locale è cambiata e va ridisegnata la UI.
     */
    private boolean syncAvatarWithServer(DiamondSyncClient client, String token,
                                         JSONObject profileJson, String oldAvatarColor, long oldAvatarSeed) {
        if (client == null || token == null || token.isEmpty()) return false;
        PrefsManager prefs = host.getPrefs();
        try {
            String remoteHash = extractStringFromNested(profileJson, "avatar_hash");
            long remoteUpdatedAt = extractLongFromNested(profileJson, "avatar_updated_at");
            String localHash = prefs.getUserAvatarHash();
            boolean hasLocalFile = AvatarWaveDrawable.getAvatarFile(host).exists();

            // Caso 1: il server ha un avatar_hash diverso dal nostro (o manca il file locale) -> scarica immagine!
            if (!remoteHash.isEmpty()) {
                if (hasLocalFile && remoteHash.equalsIgnoreCase(localHash)) {
                    return false;
                }
                DiamondSyncClient.BinaryResult imgRes = client.downloadAvatarImage(token, hasLocalFile ? localHash : "");
                if (imgRes.statusCode == 304) {
                    prefs.setUserAvatarHash(remoteHash);
                    return false;
                }
                if (imgRes.isOk()) {
                    String savedHash = AvatarWaveDrawable.saveAvatarBytesToDisk(host, imgRes.bytes);
                    if (savedHash != null) {
                        prefs.setUserAvatarHash(!imgRes.etag.isEmpty() ? imgRes.etag : remoteHash);
                        if (remoteUpdatedAt > 0L) prefs.setUserAvatarUpdatedAt(remoteUpdatedAt);
                        else if (imgRes.updatedAt > 0L) prefs.setUserAvatarUpdatedAt(imgRes.updatedAt);
                        AppLogger.ok("DIAMDSYNC", "Immagine profilo scaricata dal server ("
                                + imgRes.bytes.length + " B)");
                        return true;
                    }
                }
                return false;
            }

            // Caso 2: nessun avatar_hash in /profile -> tenta comunque GET /api/v1/profile/avatar (ETag / 304 / 404)
            DiamondSyncClient.BinaryResult probe = client.downloadAvatarImage(token, hasLocalFile ? localHash : "");
            if (probe.statusCode == 304) {
                return false;
            }
            if (probe.isOk()) {
                String savedHash = AvatarWaveDrawable.saveAvatarBytesToDisk(host, probe.bytes);
                if (savedHash != null) {
                    String newHash = !probe.etag.isEmpty() ? probe.etag : savedHash;
                    boolean changed = !newHash.equalsIgnoreCase(localHash) || !hasLocalFile;
                    prefs.setUserAvatarHash(newHash);
                    if (probe.updatedAt > 0L) prefs.setUserAvatarUpdatedAt(probe.updatedAt);
                    AppLogger.ok("DIAMDSYNC", "Immagine profilo ricevuta dal server (" + probe.bytes.length + " B)");
                    return changed;
                }
            }

            // Caso 3: server ha cambiato avatar_color / avatar_rgb senza fornire PNG -> rigenera mesh dal colore RGB!
            String newAvatarColor = prefs.getUserAvatarColor();
            if (!newAvatarColor.isEmpty() && !newAvatarColor.equalsIgnoreCase(oldAvatarColor)
                    && oldAvatarSeed == prefs.getUserAvatarSeed()) {
                try {
                    int rgbColor = Color.parseColor(newAvatarColor);
                    byte[] rgbPng = AvatarWaveDrawable.renderPngBytesFromRgb(rgbColor, AvatarWaveDrawable.EXPORT_SIZE_PX);
                    String savedHash = AvatarWaveDrawable.saveAvatarBytesToDisk(host, rgbPng);
                    if (savedHash != null) {
                        prefs.setUserAvatarHash(savedHash);
                        prefs.setUserAvatarUpdatedAt(System.currentTimeMillis());
                        AppLogger.ok("DIAMDSYNC", "Avatar rigenerato dal colore RGB server (" + newAvatarColor + ")");
                        return true;
                    }
                } catch (Exception ignored) {
                }
            }

            // Caso 4: server non ha ancora alcuna immagine avatar (404) -> carica il PNG 256x256 locale
            if (probe.statusCode == 404) {
                uploadCurrentAvatarPngSync(client, token);
            }
        } catch (Exception e) {
            AppLogger.w("DIAMDSYNC", "Sync immagine avatar saltato: " + e.getMessage());
        }
        return false;
    }

    private static String extractStringFromNested(JSONObject root, String key) {
        if (root == null) return "";
        if (root.has(key) && !root.isNull(key)) {
            String v = root.optString(key, "").trim();
            if (!v.isEmpty() && !"null".equalsIgnoreCase(v)) return v;
        }
        String[] wrappers = {"profile", "user", "data", "config"};
        for (String w : wrappers) {
            JSONObject sub = root.optJSONObject(w);
            if (sub != null && sub.has(key) && !sub.isNull(key)) {
                String v = sub.optString(key, "").trim();
                if (!v.isEmpty() && !"null".equalsIgnoreCase(v)) return v;
            }
        }
        return "";
    }

    private static long extractLongFromNested(JSONObject root, String key) {
        if (root == null) return 0L;
        long direct = root.optLong(key, 0L);
        if (direct > 0L) return direct;
        String[] wrappers = {"profile", "user", "data", "config"};
        for (String w : wrappers) {
            JSONObject sub = root.optJSONObject(w);
            if (sub != null) {
                long v = sub.optLong(key, 0L);
                if (v > 0L) return v;
            }
        }
        return 0L;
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
            String savedEmail = prefs.getDiamdSyncEmail();
            String savedPass = prefs.getDiamdSyncPassword();
            if (!savedEmail.isEmpty() && !savedPass.isEmpty()) {
                DiamondSyncClient.ApiResult reLogin = client.login(savedEmail, savedPass);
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
            if (!silent) host.ui().toast("Diamond Sync System: " + err);
            refreshSyncViews();
        });
    }

    private String formatApiError(DiamondSyncClient.ApiResult res) {
        String code = res.errorCode();
        if ("INVALID_CREDENTIALS".equals(code)) return "E-mail o password errati.";
        if ("EMAIL_ALREADY_EXISTS".equals(code) || "EMAIL_TAKEN".equals(code) || "USER_EXISTS".equals(code)) {
            return "Questa e-mail è già registrata su questo server.";
        }
        if ("REGISTRATION_DISABLED".equals(code)) {
            return "La registrazione pubblica è disabilitata su questo server. Contatta l'amministratore.";
        }
        if ("VALIDATION_ERROR".equals(code)) {
            String msg = res.errorMessage();
            return (msg != null && !msg.isEmpty())
                    ? msg
                    : "Dati non validi: verifica formato e-mail e password (min. 8 caratteri).";
        }
        if ("INVALID_JSON".equals(code)) {
            return "Formato richiesta non valido.";
        }
        if ("RATE_LIMITED".equals(code) || res.statusCode == 429) {
            return "Troppi tentativi ravvicinati: attendi 60 secondi prima di riprovare.";
        }
        if ("ACCOUNT_DISABLED".equals(code)) return res.errorMessage();
        if ("MISSING_TOKEN".equals(code) || "INVALID_TOKEN".equals(code) || "TOKEN_REVOKED".equals(code)) {
            return "Sessione scaduta: riautenticati in Impostazioni avanzate → Diamond Sync System.";
        }
        return res.errorMessage();
    }

    /** Verifica sintattica compatibile con il server: contiene '@' e un dominio con punto (es. mario@esempio.it). */
    public static boolean isValidEmailFormat(String email) {
        if (email == null) return false;
        String e = email.trim();
        if (e.isEmpty() || e.contains(" ")) return false;
        int at = e.indexOf('@');
        if (at <= 0 || at != e.lastIndexOf('@')) return false;
        String domain = e.substring(at + 1);
        int dot = domain.indexOf('.');
        return dot > 0 && dot < domain.length() - 1 && !domain.endsWith(".");
    }

    private void refreshSyncViews() {
        if (host.isTabActive(MainActivity.TAB_STOCK) || host.isTabActive(MainActivity.TAB_SETTINGS)) {
            host.renderActiveTab();
        }
    }
}
