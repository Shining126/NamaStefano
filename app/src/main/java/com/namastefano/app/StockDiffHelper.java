package com.namastefano.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Motore di confronto (diff) multi-pass tra l'inventario locale attuale e una nuova lista estratta da Gemini AI.
 * <p>
 * Risolve i falsi positivi sui confronti adottando:
 * <ol>
 *   <li>normalizzazione avanzata di codice articolo (senza zeri iniziali superflui), taglio memoria
 *       ({@code 256 GB / 256GB / 256}, {@code 1024GB -> 1TB}) e varianti cromatiche (sinonimi IT/EN e N/D);</li>
 *   <li>consolidamento preventivo di eventuali righe duplicate presenti nello stesso tabulato;</li>
 *   <li>matching globale a 6 passate ordinate per priorità (tutte le corrispondenze esatte vengono
 *       risolte prima di applicare qualsiasi fallback tollerante all'OCR, evitando scambi tra modelli).</li>
 * </ol>
 */
public class StockDiffHelper {

    /** Tipologia di variazione rilevata rispetto al database locale. */
    public enum ChangeType {
        INCREASE,
        DECREASE,
        NEW_ITEM,
        MISSING_DELETE
    }

    /** Singola voce di differenza mostrata nel dialog di conferma (selezionabile tramite checkbox). */
    public static class DiffEntry {
        public final ChangeType type;
        public final StockItem existingItem;
        public final StockItem newItem;
        public boolean selected;

        public DiffEntry(ChangeType type, StockItem existingItem, StockItem newItem, boolean selected) {
            this.type = type;
            this.existingItem = existingItem;
            this.newItem = newItem;
            this.selected = selected;
        }
    }

    /** Risultato aggregato del confronto: elenco ordinato delle modifiche e contatori riepilogativi. */
    public static class DiffResult {
        public final List<DiffEntry> entries = new ArrayList<>();
        public int unchangedCount = 0;
        public int increaseCount = 0;
        public int decreaseCount = 0;
        public int newCount = 0;
        public int missingCount = 0;

        public boolean hasChanges() {
            return !entries.isEmpty();
        }
    }

    /**
     * Confronta {@code existingItems} (database locale) con {@code newItems} (nuovo tabulato)
     * producendo la lista delle modifiche reali da confermare.
     */
    public static DiffResult computeDiff(List<StockItem> existingItems, List<StockItem> newItems) {
        DiffResult result = new DiffResult();
        List<StockItem> safeExisting = existingItems != null ? existingItems : new ArrayList<>();
        List<StockItem> consolidatedIncoming = consolidateIncomingDuplicates(newItems);

        int nIn = consolidatedIncoming.size();
        StockItem[] matchedForIncoming = new StockItem[nIn];
        Set<Long> matchedExistingIds = new HashSet<>();

        // Pre-calcola le chiavi normalizzate per evitare ricalcoli ripetuti
        String[] inCode = new String[nIn];
        String[] inMem = new String[nIn];
        String[] inColor = new String[nIn];
        String[] inName = new String[nIn];
        for (int i = 0; i < nIn; i++) {
            StockItem it = consolidatedIncoming.get(i);
            inCode[i] = normCode(it.codiceProdotto);
            inMem[i] = normMem(it.memoria);
            inColor[i] = normColor(it.colore);
            inName[i] = normName(it.nomeTelefono);
        }

        int nEx = safeExisting.size();
        String[] exCode = new String[nEx];
        String[] exMem = new String[nEx];
        String[] exColor = new String[nEx];
        String[] exName = new String[nEx];
        for (int j = 0; j < nEx; j++) {
            StockItem ex = safeExisting.get(j);
            exCode[j] = normCode(ex.codiceProdotto);
            exMem[j] = normMem(ex.memoria);
            exColor[j] = normColor(ex.colore);
            exName[j] = normName(ex.nomeTelefono);
        }

        // PASSATA 1: Corrispondenza esatta codice + memoria + colore
        for (int i = 0; i < nIn; i++) {
            if (inCode[i].isEmpty()) continue;
            for (int j = 0; j < nEx; j++) {
                StockItem ex = safeExisting.get(j);
                if (matchedExistingIds.contains(ex.id)) continue;
                if (inCode[i].equals(exCode[j])
                        && inMem[i].equals(exMem[j])
                        && inColor[i].equals(exColor[j])) {
                    matchedForIncoming[i] = ex;
                    matchedExistingIds.add(ex.id);
                    break;
                }
            }
        }

        // PASSATA 2: Codice esatto + memoria esatta (tollera lievi variazioni OCR sul nome colore)
        for (int i = 0; i < nIn; i++) {
            if (matchedForIncoming[i] != null || inCode[i].isEmpty()) continue;
            for (int j = 0; j < nEx; j++) {
                StockItem ex = safeExisting.get(j);
                if (matchedExistingIds.contains(ex.id)) continue;
                if (inCode[i].equals(exCode[j])
                        && inMem[i].equals(exMem[j])
                        && colorsCompatible(inColor[i], exColor[j])) {
                    matchedForIncoming[i] = ex;
                    matchedExistingIds.add(ex.id);
                    break;
                }
            }
        }

        // PASSATA 3: Codice esatto + colore compatibile (tollera memoria omessa o letta diversamente)
        for (int i = 0; i < nIn; i++) {
            if (matchedForIncoming[i] != null || inCode[i].isEmpty()) continue;
            for (int j = 0; j < nEx; j++) {
                StockItem ex = safeExisting.get(j);
                if (matchedExistingIds.contains(ex.id)) continue;
                if (inCode[i].equals(exCode[j]) && colorsCompatible(inColor[i], exColor[j])) {
                    matchedForIncoming[i] = ex;
                    matchedExistingIds.add(ex.id);
                    break;
                }
            }
        }

        // PASSATA 4: Codice articolo univoco (nei sistemi SAB/ERP lo SKU identifica esattamente variante+colore)
        Map<String, Integer> remInCodeCount = new HashMap<>();
        Map<String, Integer> remExCodeCount = new HashMap<>();
        for (int i = 0; i < nIn; i++) {
            if (matchedForIncoming[i] == null && !inCode[i].isEmpty()) {
                remInCodeCount.put(inCode[i], remInCodeCount.getOrDefault(inCode[i], 0) + 1);
            }
        }
        for (int j = 0; j < nEx; j++) {
            StockItem ex = safeExisting.get(j);
            if (!matchedExistingIds.contains(ex.id) && !exCode[j].isEmpty()) {
                remExCodeCount.put(exCode[j], remExCodeCount.getOrDefault(exCode[j], 0) + 1);
            }
        }
        for (int i = 0; i < nIn; i++) {
            if (matchedForIncoming[i] != null || inCode[i].isEmpty()) continue;
            if (remInCodeCount.getOrDefault(inCode[i], 0) == 1
                    && remExCodeCount.getOrDefault(inCode[i], 0) == 1) {
                for (int j = 0; j < nEx; j++) {
                    StockItem ex = safeExisting.get(j);
                    if (!matchedExistingIds.contains(ex.id) && inCode[i].equals(exCode[j])) {
                        matchedForIncoming[i] = ex;
                        matchedExistingIds.add(ex.id);
                        break;
                    }
                }
            }
        }

        // PASSATA 5: Nome modello + memoria + colore esatti (se codice articolo assente o distorto da OCR)
        for (int i = 0; i < nIn; i++) {
            if (matchedForIncoming[i] != null || inName[i].isEmpty()) continue;
            for (int j = 0; j < nEx; j++) {
                StockItem ex = safeExisting.get(j);
                if (matchedExistingIds.contains(ex.id)) continue;
                if (inName[i].equals(exName[j])
                        && inMem[i].equals(exMem[j])
                        && inColor[i].equals(exColor[j])) {
                    matchedForIncoming[i] = ex;
                    matchedExistingIds.add(ex.id);
                    break;
                }
            }
        }

        // PASSATA 6: Nome modello + memoria + colore compatibile (es. "black" vs "obsidian black"), solo se univoco
        for (int i = 0; i < nIn; i++) {
            if (matchedForIncoming[i] != null || inName[i].isEmpty()) continue;
            int candidateIdx = -1;
            int candidateMatches = 0;
            for (int j = 0; j < nEx; j++) {
                StockItem ex = safeExisting.get(j);
                if (matchedExistingIds.contains(ex.id)) continue;
                if (inName[i].equals(exName[j])
                        && inMem[i].equals(exMem[j])
                        && colorsCompatible(inColor[i], exColor[j])) {
                    candidateIdx = j;
                    candidateMatches++;
                }
            }
            if (candidateMatches == 1 && candidateIdx >= 0) {
                StockItem ex = safeExisting.get(candidateIdx);
                matchedForIncoming[i] = ex;
                matchedExistingIds.add(ex.id);
            }
        }

        // Classifica le differenze reali dopo il completamento di tutte le passate
        List<DiffEntry> increases = new ArrayList<>();
        List<DiffEntry> decreases = new ArrayList<>();
        List<DiffEntry> additions = new ArrayList<>();
        List<DiffEntry> deletions = new ArrayList<>();

        for (int i = 0; i < nIn; i++) {
            StockItem incoming = consolidatedIncoming.get(i);
            StockItem matched = matchedForIncoming[i];
            if (matched != null) {
                int oldQty = matched.quantita != null ? matched.quantita : 0;
                int newQty = incoming.quantita != null ? incoming.quantita : 0;

                if (newQty > oldQty) {
                    increases.add(new DiffEntry(ChangeType.INCREASE, matched, incoming, true));
                    result.increaseCount++;
                } else if (newQty < oldQty) {
                    decreases.add(new DiffEntry(ChangeType.DECREASE, matched, incoming, true));
                    result.decreaseCount++;
                } else {
                    result.unchangedCount++;
                }
            } else {
                additions.add(new DiffEntry(ChangeType.NEW_ITEM, null, incoming, true));
                result.newCount++;
            }
        }

        // Articoli presenti nel DB locale ma non più richiamati nel nuovo foglio
        for (StockItem existing : safeExisting) {
            if (!matchedExistingIds.contains(existing.id)) {
                deletions.add(new DiffEntry(ChangeType.MISSING_DELETE, existing, null, true));
                result.missingCount++;
            }
        }

        // Ordine di visualizzazione: aumenti, diminuzioni, nuovi, mancanti da confermare
        result.entries.addAll(increases);
        result.entries.addAll(decreases);
        result.entries.addAll(additions);
        result.entries.addAll(deletions);
        return result;
    }

    /**
     * Accorpa eventuali righe duplicate restituite dall'AI per lo stesso SKU/variante nello stesso tabulato
     * sommando le quantità, evitando falsi "nuovi articoli" o confronti parziali.
     */
    private static List<StockItem> consolidateIncomingDuplicates(List<StockItem> rawIncoming) {
        List<StockItem> out = new ArrayList<>();
        if (rawIncoming == null || rawIncoming.isEmpty()) return out;

        Map<String, StockItem> byKey = new LinkedHashMap<>();
        for (StockItem item : rawIncoming) {
            if (item == null) continue;
            String code = normCode(item.codiceProdotto);
            String mem = normMem(item.memoria);
            String col = normColor(item.colore);
            String name = normName(item.nomeTelefono);

            String key = !code.isEmpty()
                    ? ("C|" + code + "|" + mem + "|" + col)
                    : ("N|" + name + "|" + mem + "|" + col);

            StockItem existing = byKey.get(key);
            if (existing == null) {
                byKey.put(key, new StockItem(
                        item.id,
                        item.codiceProdotto,
                        item.nomeTelefono,
                        item.memoria,
                        item.colore,
                        item.quantita != null ? item.quantita : 0));
            } else {
                int sum = (existing.quantita != null ? existing.quantita : 0)
                        + (item.quantita != null ? item.quantita : 0);
                existing.quantita = sum;
            }
        }
        out.addAll(byKey.values());
        return out;
    }

    /** Verifica se due varianti cromatiche normalizzate sono compatibili (uguali, una vuota o una contenuta nell'altra). */
    private static boolean colorsCompatible(String c1, String c2) {
        if (c1.equals(c2)) return true;
        if (c1.isEmpty() || c2.isEmpty()) return true;
        return c1.contains(c2) || c2.contains(c1);
    }

    /** Normalizza codice prodotto/SKU eliminando spazi, trattini e zeri iniziali superflui. */
    static String normCode(String s) {
        if (s == null) return "";
        String clean = s.trim().replaceAll("[\\s\\-_./]+", "").toLowerCase(Locale.ROOT);
        if (clean.matches("^0+[1-9][0-9]*$")) {
            clean = clean.replaceFirst("^0+", "");
        }
        return clean;
    }

    /** Normalizza tagli di memoria (es. "256 GB" -> "256gb", "256" -> "256gb", "1024GB" -> "1tb"). */
    static String normMem(String s) {
        if (s == null) return "";
        String clean = s.trim().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        if (clean.equals("1024gb") || clean.equals("1000gb") || clean.equals("1t")) return "1tb";
        if (clean.equals("2048gb") || clean.equals("2t")) return "2tb";
        if (clean.matches("^(32|64|128|256|512)$")) {
            return clean + "gb";
        }
        return clean;
    }

    /** Normalizza colore uniformando valori vuoti/N/D e sinonimi comuni italiano-inglese. */
    static String normColor(String s) {
        if (s == null) return "";
        String clean = s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        if (clean.isEmpty() || clean.equals("n/d") || clean.equals("nd") || clean.equals("-") || clean.equals("n.d.")) {
            return "";
        }
        clean = clean.replace("grey", "gray");
        clean = clean.replace("nero", "black");
        clean = clean.replace("bianco", "white");
        clean = clean.replace("grigio", "gray");
        clean = clean.replace("azzurro", "blue");
        clean = clean.replace("blu", "blue");
        clean = clean.replace("verde", "green");
        clean = clean.replace("rosso", "red");
        clean = clean.replace("giallo", "yellow");
        clean = clean.replace("viola", "purple");
        clean = clean.replace("rosa", "pink");
        clean = clean.replace("argento", "silver");
        clean = clean.replace("oro", "gold");
        clean = clean.replace("bronzo", "bronze");
        clean = clean.replace("titanio", "titanium");
        return clean;
    }

    /** Normalizza nome commerciale comprimendo spazi multipli e caratteri di separazione. */
    static String normName(String s) {
        if (s == null) return "";
        return s.trim().replaceAll("[\\s\\-_]+", " ").toLowerCase(Locale.ROOT);
    }
}
