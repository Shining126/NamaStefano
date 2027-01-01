# Politica di Sicurezza — NamaStefano (Diamond Stock IA)

## Versioni supportate

| Versione | Stato sicurezza |
| :--- | :--- |
| `2.1.x` | Supportata attivamente |
| `< 2.1.0` | Non più supportata — aggiorna all'ultima release |

## Segnalazione di vulnerabilità

Se scopri una vulnerabilità di sicurezza, **non aprire una Issue pubblica**.
Segnalala in privato tramite **GitHub Security Advisories** del repository (`Security → Advisories → Report a vulnerability`) oppure contattando privatamente il manutentore (`Shining126`).

Indica:
- versione dell'app (`versionName` e `build`);
- passaggi per riprodurre il problema;
- eventuale impatto stimato.

---

## Modello delle minacce (Threat Model)

| Cosa proteggiamo | Da chi | Come può arrivarci | Difesa adottata | Cosa resta scoperto |
| :--- | :--- | :--- | :--- | :--- |
| **API Key AI (Google Gemini o Anthropic Claude) e segreti** | Altre app, backup cloud/cavo, log esportati, redirect di rete | Lettura file preferenze, Google Auto Backup, file `.log`, redirect HTTP | Chiave AES-256-GCM non esportabile in **Android Keystore** (`SecretStore`), mutua esclusività (una sola API Key attiva per volta), nessun ripiego silenzioso in chiaro, `allowBackup="false"` + `dataExtractionRules`, redazione automatica (`AIza...`, `sk-ant-...`, `Bearer`, `x-api-key`) in `AppLogger`, header dedicati (`x-goog-api-key` / `x-api-key`) con `setInstanceFollowRedirects(false)`, visualizzazione mascherata (max 4 cifre), export `.conf`/`.zip` senza segreti di default | Dispositivo con root/compromesso controllato da terzi; utente che sceglie esplicitamente di esportare la chiave in chiaro in un file `.conf`/`.zip` |
| **Inventario, movimenti e snapshot** | Altre app, backup cloud involontari, osservatori in app recenti | Accesso file system, backup Android, anteprima switcher/screenshot | Cartella privata app (`MODE_PRIVATE`), esclusione da cloud backup e device-to-device transfer, opzione `FLAG_SECURE` in *Impostazioni → Informazioni → Informativa Privacy*, funzione **"Cancella tutto"** con doppia conferma | La cartella privata SQLite **non è cifrata dall'app** (leggibile su telefono con root); l'app non ha blocco PIN (scelta progettuale) |
| **Aggiornamenti OTA fuori store** | MITM, link manipolati, redirect malevoli, file corrotti | Download HTTP in chiaro, sostituzione URL, file troncato/alterato | Solo `https://`, allowlist rigida degli host GitHub e del percorso `Shining126/NamaStefano` verificata a ogni redirect fino all'host finale, limite 150 MB in streaming, scaricamento automatico di `SHA256SUMS.txt` (con fallback `.apk.sha256`) e verifica integrità **SHA-256** prima del commit su `PackageInstaller`, verifica firma certificato Android | Compromissione del repository GitHub combinata con furto della chiave di firma Release |
| **App da file esterni (`.zip`, `.xlsx`, `.csv`, `.conf`, immagini)** | File preparati appositamente | ZIP-bomb, path traversal (`..`, `/`, `C:`), XXE, OOM immagini, Excel Formula Injection | Limite streaming 20 MB (`MediaHelper`), anti-ZIP-bomb (max 1.024 file, max 64 MB decompressi contati in streaming), validazione rigorosa nomi entry e `getCanonicalPath()`, `FEATURE_PROCESS_DOCDECL=false`, limite 100 MP sulle immagini, prefisso `'` anti-formula injection in export CSV/XLSX | Eventuali bug nativi nei decoder di sistema Android (es. `BitmapFactory` / `ExifInterface`) |
| **Risposte e invii ai motori AI (Gemini / Claude)** | Prompt injection nei documenti, invii senza consenso, costi imprevisti | Testo malevolo fotografato, consenso revocato, loop di retry | Consenso privacy separato per provider (Gemini / Claude) con data e revocabile, verificato sia in UI sia nello strato di rete (`GeminiAnalysisService` / `GeminiClient` / `ClaudeClient`), schema/parser difensivo + controllo valori fuori scala + conferma utente prima del salvataggio, max 3 tentativi e rispetto `Retry-After` | Trattamento dei dati sui server Google o Anthropic secondo i rispettivi termini API; allucinazioni plausibili se l'utente non controlla l'anteprima prima di salvare |
| **Strumenti di diagnostica (Modalità Debug)** | Attivazione involontaria da parte dell'utente | Tocco accidentale | Spenta di default; attivabile/disattivabile solo tramite pressione prolungata intenzionale sul titolo `Diamond Stock IA` nella scheda **Stock**; log redatti in archivio privato; Logcat disattivato in Release | Presente nella build Release su richiesta progettuale per diagnostica su dispositivo (accessibile a chi conosce la gesture) |

> **Nota onesta sui limiti:** nessuna applicazione Android può difendersi da un dispositivo con root o bootloader compromesso sotto il controllo di un attaccante. Inoltre, il database SQLite locale (`namastefano_stock.db`) risiede nella directory privata dell'app protetta dal sandboxing Android, ma non è cifrato a livello applicativo; solo i segreti (`SecretStore`) sono cifrati con AES-256-GCM nell'Android Keystore.
