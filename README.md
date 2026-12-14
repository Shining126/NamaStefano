# NamaStefano (Diamond Stock IA)

> Pure-Java, zero-dependency Android app (`minSdk 26`, Java 17) for smartphone warehouse inventory management powered by Google Gemini AI.

---

## English

**NamaStefano** streamlines smartphone stock management by combining a local SQLite inventory with Google Gemini AI scanning.

### Key Features
- **AI Photo & Sheet Scanning**: Pick a photo from the gallery or snap a stock sheet directly (optional PDF upload unlockable via *Advanced Settings → Cheats* or Debug Mode). Automatically extracts product codes, models, storage, colors, and quantities while ignoring negative stock rows (`-1` / `1-`).
- **Smart Diff & Snapshots**: Compares scans against local inventory (increases, decreases, new items, missing items) and saves restorable historical snapshots.
- **Inventory & Data Portability**: Live search, bulk edit/delete, native `.csv` / `.xlsx` import-export, and `.conf` configuration backup.
- **Organized Settings & User Profile**: Live settings search with keyword highlighting, **Profilo & Identità** (auto-colored initials avatar, first/last name, active & custom brands), **Impostazioni di Stile** (8 themes + 30 accent colors), **Advanced Settings** (API Key, **DiamdSync** local credentials, `.conf`, CSV/Excel, Snapshots, Debug, Logs, Cheats), and **Info & Apache 2.0 License**.
- **Pixel Expressive Onboarding & Migration**: 3D startup animation, Pixel-style setup wizard with Gemini privacy/quota notice, and automatic migration for users updating from older versions.
- **OTA Updates & Debug**: In-app updates via [`version.json`](./version.json) + GitHub Releases, live log inspector, and hidden Unit Test screen (triple-tap header title in Debug Mode).

### Build
```bash
./gradlew assembleDebug
```

---

## Italiano

**NamaStefano** è un'app Android in Java puro senza librerie esterne (`minSdk 26`, Java 17) per gestire le giacenze di smartphone in magazzino con il supporto di Google Gemini AI.

### Funzionalità principali
- **Scansione AI da Foto (e PDF opzionale)**: Scegli una foto dalla galleria o scatta direttamente il tabulato (caricamento PDF attivabile da *Impostazioni avanzate → Cheats* o in Debug Mode). Estrae codice, modello, memoria, colore e quantità scartando automaticamente le giacenze negative (`-1` / `1-`).
- **Confronto Giacenze (Diff) e Snapshot**: Confronta i nuovi fogli con lo stock locale SQLite e salva snapshot storici consultabili e ripristinabili.
- **Gestione Stock e Portabilità**: Ricerca live, modifica/eliminazione multipla, import/export nativo `.csv` e `.xlsx` e backup impostazioni `.conf`.
- **Impostazioni ordinate e Profilo utente**: Barra di ricerca live con evidenziazione parole chiave, **Profilo & Identità** (avatar circolare con colore casuale e iniziali, Nome/Cognome e Brand), **Impostazioni di Stile** (8 temi + 30 colori), **Impostazioni avanzate** (API Key, **DiamdSync**, `.conf`, CSV/Excel, Snapshot, Debug, Log, Cheats) e **Info & Licenza Apache 2.0**.
- **Wizard Pixel Expressive e Migrazione**: Animazione 3D iniziale, configurazione guidata con informativa privacy/costi Google Gemini e migrazione automatica per chi aggiorna da versioni precedenti.
- **Aggiornamenti OTA e Debug**: Aggiornamenti in-app tramite [`version.json`](./version.json) + GitHub Releases, console log e pagina Unit Test (triplo tap sul titolo in Debug Mode).

### Compilazione
```bash
./gradlew assembleDebug
```

---

## Credits & License
Created by **Shining.126 - Luis Stefano Pislaru** · Licensed under the **Apache License 2.0** (see [`LICENSE`](./LICENSE)).
