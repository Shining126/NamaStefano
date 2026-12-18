<p align="center">
  <img src="assets/app-icon.svg" alt="NamaStefano — Diamond Stock IA" width="112" height="112" />
</p>

<h1 align="center">NamaStefano — Diamond Stock IA</h1>

<p align="center">
  <a href="#architecture"><img src="https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026–36)-3DDC84?logo=android&logoColor=white" alt="Platform" /></a>
  <a href="#architecture"><img src="https://img.shields.io/badge/Language-Pure%20Java%2017-ED8B00?logo=openjdk&logoColor=white" alt="Language" /></a>
  <a href="#architecture"><img src="https://img.shields.io/badge/External%20Dependencies-Zero-2563EB" alt="Dependencies" /></a>
  <a href="./LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue.svg" alt="License" /></a>
</p>

**NamaStefano (Diamond Stock IA)** is a lightweight, zero-dependency Android application engineered in pure Java 17 for retail and warehouse inventory management across **different SAB / ERP systems and heterogeneous printout layouts (modulations)**. It combines an offline-first SQLite database, AI-assisted document extraction via Google Gemini API, a multi-pass inventory diff engine, a clean daily movements timeline (**Movimenti**), and full multi-device account synchronization through **Diamond Sync System**.

---

## Table of Contents
- [English Overview](#english)
  - [Core Capabilities](#core-capabilities)
  - [Architecture & Engineering](#architecture--engineering)
  - [Build & Release Signing](#build--release-signing)
- [Panoramica in Italiano](#italiano)
  - [Funzionalità Principali](#funzionalità-principali)
  - [Architettura e Sicurezza](#architettura-e-sicurezza)
  - [Compilazione e Firma Release](#compilazione-e-firma-release)
- [Author & License](#author--license)

---

## English

### Core Capabilities

- **AI Document & Sheet Extraction (Multi-Layout SAB / ERP Support)**
  - Capture warehouse printouts directly from the camera (**Scatta**) or pick images from the gallery (**Galleria**), with optional PDF mode available via *Advanced Settings → Cheats* or Debug Mode.
  - Once inventory is initialized, the AI workflow automatically defaults to **Compare & Update**, preventing accidental full stock resets.
  - Designed to adapt cleanly across **different SAB systems and printout modulations**, extracting product code (SKU), model description, storage capacity, color variant, and stock quantity while automatically discarding negative stock rows (`-1` / `1-`).
  - Built-in network resilience with automatic fallback across active Flash models, `180s` read timeout for dense tables, and a **background `dataSync` foreground service** with live progress bar notification (`0%–100%`) and high-priority completion alert so you can freely switch apps or lock the screen while scanning.

- **Multi-Pass Diff Engine**
  - Compares scanned inventory sheets against the local SQLite database using a **6-pass global matching algorithm** (exact matches always resolve before OCR-tolerant fallbacks) with automatic consolidation of duplicate lines and smart normalization for SKU leading zeros, storage formats, and color synonyms.
  - Accurately flags quantity increases, decreases, newly introduced models, and missing/depleted items with two-step deletion confirmation.

- **Daily Movements Timeline (*Movimenti*)**
  - Minimalist, single-list vertical timeline grouping all inventory variations **day by day** under crisp date markers (e.g., `● OGGI • 18 DICEMBRE`), with one clean card per changed model, compact color-coded delta pills (`+10`, `-20`, `-1 +1`), tap-for-detail modal, and live search bar by model, SKU, or date.

- **Snapshots & Data Portability**
  - Automatic restorable JSON snapshots before and after AI operations.
  - One-tap **Backup & Transfer (`.zip`)** packaging both `config.conf` and `stock.xlsx` together, usable both from Settings and directly during initial onboarding recovery.
  - Granular `.conf`, `.xlsx` (OOXML), and `.csv` import/export inside *Advanced Settings*.

- **Diamond Sync System (Account & Full Configuration Sync)**
  - E-mail + password authentication with **in-app registration** (`POST /api/v1/auth/register`), two-step server URL verification, Bearer JWT refresh, and offline-first conflict resolution (`HTTP 409`).
  - Synchronizes account profile, app theme/accent color, active & custom categories, preferences, inventory diffs, bidirectional snapshots, optional opt-in Gemini API Key sync, and `256×256` PNG profile avatars (without embedded initials) with `ETag`/`304` caching and RGB palette sync.

- **Material You (Material Design 3 Expressive) — Zero External Libraries**
  - Native Android 12+ dynamic wallpaper color extraction (*Predefinito*, *Light Mode*, *Dark Mode*) alongside curated themes and 30 custom accent colors.
  - Procedural 3D intro animation (`DiamondTowerIntroView`), 11 three-color mesh-gradient profile avatars, floating M3 contextual selection bar, live Settings search with keyword highlighting, and in-app OTA updater supporting both `version.json` and GitHub Releases API.

### Architecture & Engineering

| Component | Details |
| :--- | :--- |
| **Package / App ID** | `com.namastefano.app` (`NamaStefano`) |
| **Language / Runtime** | Pure Java 17 · `minSdk 26` · `compileSdk / targetSdk 36` |
| **Dependencies** | **0 external libraries** (100% Android SDK + standard Java APIs) |
| **Persistence** | Local SQLite (`namastefano_stock.db` v3: `stock`, `snapshots`, `diff_history`) + `SharedPreferences` |
| **Networking** | Native `HttpURLConnection` / `HttpsURLConnection` with strict HTTPS on public hosts |
| **CI/CD** | Automated signed Release APK builds via [`.github/workflows/release.yml`](./.github/workflows/release.yml) |

### Build & Release Signing

```bash
# Debug build
./gradlew assembleDebug

# Signed Release build (reads local keystore.properties or CI environment variables)
./gradlew assembleRelease
```

---

## Italiano

### Funzionalità Principali

- **Estrazione AI da Foto e Tabulati (Multi-Sistema SAB & Modulazioni Differenti)**
  - Acquisisci i fogli giacenza direttamente dalla fotocamera (**Scatta**) oppure scegli un'immagine dalla galleria (**Galleria**); il supporto PDF resta opzionale in *Impostazioni avanzate → Cheats* o in Modalità Debug.
  - Quando la giacenza è già presente, il flusso AI propone direttamente **Confronta e aggiorna giacenza**, evitando sovrascritture accidentali dello stock.
  - Progettata per interpretare con precisione **sistemi gestionali SAB differenti e modulazioni di stampa differenti**, estraendo codice articolo (SKU), modello, taglio di memoria, variante colore e quantità disponibile, scartando automaticamente le giacenze negative (`-1` / `1-`).
  - Gestione resiliente delle chiamate API con fallback automatico sui modelli Flash attivi, timeout esteso a `180s` per fogli molto densi ed **elaborazione in background (`ForegroundService` `dataSync`)** con barra di avanzamento live nella notifica (`0%–100%`) e avviso di completamento ad alta priorità per poter uscire liberamente dall'app durante la scansione.

- **Motore di Confronto (Diff) Multi-Pass**
  - Confronta i nuovi tabulati con l'inventario SQLite locale attraverso un **algoritmo di matching globale a 6 passate** (risolve sempre prima tutte le corrispondenze esatte prima di applicare i fallback OCR), con consolidamento automatico di eventuali righe duplicate e normalizzazione intelligente di codici, memorie e sinonimi cromatici.
  - Rileva in modo affidabile aumenti, diminuzioni, nuovi arrivi e articoli non più presenti (con doppia conferma prima dell'eliminazione).

- **Cronologia Giornaliera (*Movimenti*)**
  - Scheda dedicata con una lista verticale pulita e ariosa che raggruppa **giorno per giorno** tutte le variazioni di giacenza lungo una linea temporale continua (`● OGGI • 18 DICEMBRE`), con una card per ciascun modello variato, pillole compatte di delta (`+10`, `-20`, `-1 +1`), dettaglio al tocco e barra di ricerca live per modello, codice o data.

- **Snapshot & Portabilità Dati**
  - Salvataggio automatico di snapshot storici consultabili e ripristinabili in un tocco.
  - Widget **Backup e Trasferimento (`.zip`)** nelle Impostazioni (e ripristino rapido all'apertura del Wizard) che racchiude insieme `config.conf` e `stock.xlsx`.
  - Import/export granulari `.conf`, `.xlsx` e `.csv` ordinati dentro *Impostazioni avanzate*.

- **Diamond Sync System (Account & Sincronizzazione Completa)**
  - Accesso via E-mail e password con **registrazione interamente in-app**, verifica preventiva dell'indirizzo server, sessione Bearer JWT e gestione guidata dei conflitti multi-dispositivo (`HTTP 409`).
  - Sincronizza profilo, tema/colore dell'app, impostazioni complete, giacenze, snapshot in modalità bidirezionale, opzione separata opt-in per la Gemini API Key e immagine profilo PNG `256×256` (senza iniziali) con caching `ETag`/`304` e supporto colori RGB.

- **Design Material You (Material Design 3 Expressive) a Zero Dipendenze**
  - Estrazione nativa della palette dinamica Android 12+ (*Predefinito*, *Light Mode*, *Dark Mode*), temi curati e 30 colori accento personalizzati.
  - Animazione introduttiva 3D nativa, 11 avatar profilo mesh-gradient tricolore, barra contestuale flottante in Stock, ricerca live nelle Impostazioni con evidenziazione parole chiave e sistema di aggiornamento OTA in-app (`version.json` + GitHub Releases API).

### Architettura e Sicurezza
- **Zero librerie esterne**: avvio rapido, APK compatto (~830 KB) e pieno controllo su rete, crittografia, parsing XML/ZIP e rendering grafico.
- **Offline-first**: ogni operazione viene salvata prima localmente su SQLite (`namastefano_stock.db` v3) e sincronizzata in background solo quando l'utente collega un server **Diamond Sync System**.
- **Privacy & Controllo**: la Gemini API Key resta salvata esclusivamente sul dispositivo per default; l'eventuale invio al server è strettamente opt-in.

### Compilazione e Firma Release

```bash
# Build Debug
./gradlew assembleDebug

# Build Release firmata (usa keystore.properties locale oppure i GitHub Secrets in CI)
./gradlew assembleRelease
```

---

## Author & License

Created and maintained by **Shining.126 — Luis Stefano Pislaru**.  
Released under the **Apache License 2.0** — see [`LICENSE`](./LICENSE) for full terms.
