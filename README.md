# NamaStefano (Diamond Stock IA)

> Pure-Java, zero-dependency Android app for smartphone warehouse inventory management powered by Google Gemini AI.

---

## English

**NamaStefano** is a lightweight Android application (`minSdk 26`, Java 17) designed to track smartphone warehouse stock quickly and accurately.

### What it does
- **AI Document & Photo Scanning**: Upload a PDF, pick an image from the gallery, or take a photo of a stock sheet (including SAP printouts). Google Gemini extracts product codes, phone models, storage sizes, colors, and quantities automatically, ignoring negative stock rows (`-1` / `1-`).
- **Smart Stock Diff & Snapshots**: Compares new scans against the local SQLite inventory (highlighting increases, decreases, new items, and missing items for confirmation) and automatically saves historical snapshots that can be inspected or restored anytime.
- **Inventory Management**: Search in real time by model, code, memory, or color; add, edit, or bulk-delete items.
- **CSV / Excel & `.conf` Portability**: Native `.csv` and `.xlsx` import/export without third-party libraries, plus `.conf` settings backup/restore.
- **Themes, Brands & OTA Updates**: 8 themes (including Dark/Light with 30 custom accent colors), custom brands, built-in Debug/Log inspector, and Over-The-Air APK updates via [`version.json`](./version.json) and GitHub Releases.

### Build
```bash
./gradlew assembleDebug
```

---

## Italiano

**NamaStefano** è un'app Android leggera in Java puro senza librerie esterne (`minSdk 26`, Java 17) pensata per gestire le giacenze di smartphone in magazzino in modo rapido e preciso.

### Cosa fa l'app
- **Scansione AI da PDF o Foto**: Carica un PDF, scegli una foto dalla galleria o scatta direttamente il tabulato di magazzino (anche stampe SAP). Google Gemini estrae automaticamente codice prodotto, modello, taglio di memoria, colore e quantità, scartando in automatico le giacenze negative (`-1` / `1-`).
- **Confronto Giacenze (Diff) e Snapshot**: Confronta il nuovo foglio con lo stock locale SQLite (mostrando aumenti, cali, nuovi arrivi e articoli mancanti da confermare) e salva automaticamente snapshot storici consultabili e ripristinabili in qualsiasi momento.
- **Gestione Stock Locale**: Ricerca istantanea per modello, codice, memoria o colore; aggiunta, modifica ed eliminazione multipla degli articoli.
- **Import / Export CSV, Excel e `.conf`**: Esportazione e importazione nativa in `.csv` e `.xlsx` (senza librerie esterne) e backup delle impostazioni in file `.conf`.
- **Temi, Brand e Aggiornamenti OTA**: 8 temi (inclusi Dark/Light con 30 colori personalizzati), brand personalizzabili, modalità Debug con log su file e aggiornamenti automatici OTA tramite [`version.json`](./version.json) e GitHub Releases.

### Compilazione
```bash
./gradlew assembleDebug
```

---

## OTA Updates Structure

The app checks updates from:
`https://raw.githubusercontent.com/Shining126/NamaStefano/refs/heads/main/version.json`

To publish a new release:
1. Update `versionCode` and `versionName` in `app/build.gradle.kts` and build the APK.
2. Create a GitHub Release tagged `v<versionName>` and attach `app-debug.apk`.
3. Update `version.json` on the `main` branch (`versionCode`, `versionName`, `apkUrl`, `changelog`, `history`).
