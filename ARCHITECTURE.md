# Architettura — NamaStefano (Diamond Stock IA)

## 1. Panoramica

**NamaStefano** (`com.namastefano.app`) è un'applicazione Android nativa in **Java 17 puro a zero dipendenze runtime** (`minSdk 26`, `compileSdk`/`targetSdk 36`, Single-Activity `MainActivity`), progettata per gestire inventari di dispositivi, analizzare fogli giacenze tramite **Google Gemini** oppure **Anthropic Claude** (selezione mutualmente esclusiva), tracciare le differenze giornaliere e aggiornarsi via OTA firmati da GitHub Releases.

---

## 2. Mappa dei moduli (`app/src/main/java/com/namastefano/app/`)

- **Shell & Tema**: `MainActivity`, `ThemePalette`, `UiKit`, `AvatarWaveDrawable`, `DiamondTowerIntroView`, `PixelShapesView`
- **Sicurezza, Segreti & Cancellazione**: `SecretStore` (Android Keystore AES-256-GCM), `DataWipeHelper` ("Cancella tutto"), `AppLogger` (log privati + redazione segreti/PII)
- **Persistenza locale**: `PrefsManager` (preferenze, provider AI esclusivo + consensi separati + ponte `SecretStore`), `StockDbHelper` (SQLite: `stock`, `snapshots`, `diff_history`), `StockItem`, `StockDiffHelper`
- **Rete & Servizi**: `GeminiClient`, `ClaudeClient`, `GeminiAnalysisService` (Foreground Service `dataSync`), `AppUpdater`, `DiamondSyncClient` / `DiamondSyncController` (modulo sync disattivato a livello UI in attesa della nuova architettura)
- **I/O File & Media**: `MediaHelper`, `BackupZipHelper`, `ImportHelper`, `ExportHelper`, `LocalFileProvider`
- **Schermate (Controller UI)**: `OnboardingController`, `AiTabController`, `StockTabController`, `RoadmapTabController`, `SettingsTabController`, `SnapshotDialogHelper`, `UpdateController`
- **Diagnostica (Modalità Debug, attivabile tenendo premuto `Diamond Stock IA` in Stock)**: `DebugTabController`, `UnitTestTabController`, `DebugBannerView`

---

## 3. Tabella dei punti unici (Single Source of Truth)

| Fatto / Regola | Punto unico nel codice |
| :--- | :--- |
| Numero versione e build | [app/build.gradle.kts](app/build.gradle.kts) (`versionCode`, `versionName`) + [version.json](version.json) (aggiornato alla pubblicazione) |
| Custodia e cifratura segreti | [SecretStore.java](app/src/main/java/com/namastefano/app/SecretStore.java) (`ALL_SECRET_KEYS`, AES-256-GCM su Android Keystore) |
| Provider AI esclusivo, consensi privacy e flag sicurezza | [PrefsManager.java](app/src/main/java/com/namastefano/app/PrefsManager.java) |
| Prompt di estrazione e parser difensivo AI | [GeminiClient.java](app/src/main/java/com/namastefano/app/GeminiClient.java) (`buildExtractionPrompt`, `parseItemsJsonArrayText`), condivisi con [ClaudeClient.java](app/src/main/java/com/namastefano/app/ClaudeClient.java) |
| Cancellazione totale dei dati | [DataWipeHelper.java](app/src/main/java/com/namastefano/app/DataWipeHelper.java) (`wipeAllAppData`) |
| Logging, redazione segreti e anti log-injection | [AppLogger.java](app/src/main/java/com/namastefano/app/AppLogger.java) (`redactSecrets`, `sanitizeLogLine`) |
| Allowlist OTA, redirect e verifica SHA-256 | [AppUpdater.java](app/src/main/java/com/namastefano/app/AppUpdater.java) (`isAllowedUpdateUrl`, `isAllowedApkDownloadUrl`, `verifySha256`) |
| Apertura link esterni HTTPS | [UiKit.java](app/src/main/java/com/namastefano/app/UiKit.java) (`openExternalHttpsLink`, `isSafeExternalHttpsUrl`) |
| Appunti con flag sensibile Android 13+ | [UiKit.java](app/src/main/java/com/namastefano/app/UiKit.java) (`copyToClipboard(..., sensitive)`) |
| Palette colori, spaziature e stile Material You | [ThemePalette.java](app/src/main/java/com/namastefano/app/ThemePalette.java) + [UiKit.java](app/src/main/java/com/namastefano/app/UiKit.java) |
| Neutralizzazione formula injection CSV/XLSX | [ExportHelper.java](app/src/main/java/com/namastefano/app/ExportHelper.java) (`sanitizeFormulaCell`) |
| Difesa ZIP-bomb e path traversal | [BackupZipHelper.java](app/src/main/java/com/namastefano/app/BackupZipHelper.java) (`isSafeZipEntryName`, `extractValidatedZip`) + [ImportHelper.java](app/src/main/java/com/namastefano/app/ImportHelper.java) |

---

## 4. Elenco completo delle connessioni di rete in uscita

| Servizio | Quando parte | Destinazione | Dati inviati | Perché |
| :--- | :--- | :--- | :--- | :--- |
| **Google Gemini API** (`GeminiClient`) | Solo se Gemini è il provider attivo, su azione utente nella scheda AI **e** con consenso privacy Gemini attivo | `https://generativelanguage.googleapis.com/v1beta/models/*` | Immagine ridimensionata (o PDF in Debug), prompt operativo + hint brand, header `x-goog-api-key` | Estrazione strutturata JSON dei modelli e delle giacenze |
| **Anthropic Claude API** (`ClaudeClient`) | Solo se Claude è il provider attivo, su azione utente nella scheda AI **e** con consenso privacy Claude attivo | `https://api.anthropic.com/v1/messages` e `https://api.anthropic.com/v1/models` | Immagine ridimensionata (o PDF in Debug), prompt operativo + hint brand, header `x-api-key` | Estrazione strutturata JSON dei modelli e delle giacenze |
| **Aggiornamento OTA** (`AppUpdater`) | All'avvio (se "Controlla automaticamente" è attivo) o su tap manuale in Impostazioni | Solo `https://` su `raw.githubusercontent.com`, `github.com`, `api.github.com` (repo `Shining126/NamaStefano`) e CDN GitHub Releases (`objects`/`release-assets`/`github-releases.githubusercontent.com`) | Nessun dato utente; solo richiesta GET del manifest/APK | Verificare nuove versioni e scaricare APK firmati e verificati via SHA-256 |
| **Browser esterno** (`UiKit.openExternalHttpsLink`) | Solo su tap esplicito sui link console AI | `https://aistudio.google.com/api-keys` oppure `https://console.anthropic.com/settings/keys` | Nessun dato dell'app | Permettere all'utente di creare/gestire la propria API Key |
| **Modulo Sync legacy** (`DiamondSyncClient`) | **Disattivato** (`PrefsManager.isSyncFeatureEnabled() == false`) | Nessuna connessione attiva | Nessuno | Codice preservato offline in attesa della nuova architettura di sincronizzazione |

---

## 5. Procedure operative

- **Aggiungere un nuovo segreto**: aggiungere la costante chiave a `SecretStore.ALL_SECRET_KEYS`, aggiungere il pattern di redazione in `AppLogger.redactSecrets` e il relativo unit test in `app/src/test/`.
- **Aggiungere un nuovo file creato dall'app**: salvarlo in una sottocartella dedicata di `getFilesDir()` o `getCacheDir()` e aggiungerlo alla pulizia in `DataWipeHelper.wipeAllAppData`.
- **Rilasciare una versione**: aggiornare `versionCode`/`versionName` in `app/build.gradle.kts`, eseguire `./gradlew testDebugUnitTest assembleRelease`, preparare `.github/release-notes/vX.Y.Z.md`, committare e pushare tag `vX.Y.Z`, infine verificare `version.json`.

---

## 6. Debiti tecnici noti

1. **Riorganizzazione package `core/` vs `features/`**: tutte le classi risiedono oggi nel package piatto `com.namastefano.app`; la separazione fisica in sottopackage è rimandata a un commit di solo refactoring.
2. **File di traduzione `strings.xml`**: le stringhe UI italiane sono attualmente inline nei controller Java; l'estrazione in `res/values/strings.xml` è pianificata come refactoring dedicato.
3. **Modulo `DiamondSyncClient` / `DiamondSyncController`**: conservato intenzionalmente disabilitato in attesa della sostituzione con la nuova architettura di sincronizzazione; già messo in sicurezza (rimosso `TrustManager` permissivo, redirect disabilitati, validazione `URI`).
4. **Soglie lunghezza file**: alcuni controller UI (`SettingsTabController`, `OnboardingController`, `AiTabController`) superano le 500 righe e beneficeranno di una suddivisione per responsabilità in un commit di riordino dedicato.
