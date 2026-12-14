package com.stefanneithor.app;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Motore di confronto (diff) tra l'inventario locale attuale e una nuova lista estratta da Gemini AI.
 * <p>
 * Classifica ogni differenza in aumenti, diminuzioni, nuovi articoli e articoli mancanti (candidati
 * all'eliminazione), utilizzando una strategia di matching a 3 livelli per tollerare piccole variazioni OCR.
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
     * producendo la lista delle modifiche da confermare.
     * Ogni articolo esistente può essere associato al massimo una volta ({@code matchedExistingIds}).
     */
    public static DiffResult computeDiff(List<StockItem> existingItems, List<StockItem> newItems) {
        DiffResult result = new DiffResult();
        Set<Long> matchedExistingIds = new HashSet<>();

        List<DiffEntry> increases = new ArrayList<>();
        List<DiffEntry> decreases = new ArrayList<>();
        List<DiffEntry> additions = new ArrayList<>();
        List<DiffEntry> deletions = new ArrayList<>();

        for (StockItem incoming : newItems) {
            StockItem matched = findMatchingExisting(existingItems, matchedExistingIds, incoming);
            if (matched != null) {
                matchedExistingIds.add(matched.id);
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
        for (StockItem existing : existingItems) {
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
     * Cerca l'articolo corrispondente nello stock esistente non ancora associato, usando 3 livelli di fallback:
     * <ol>
     *   <li>codice prodotto + colore + memoria compatta;</li>
     *   <li>codice prodotto + colore (se la memoria manca o differisce nel formato);</li>
     *   <li>nome modello + memoria + colore (se il codice articolo è assente o illeggibile).</li>
     * </ol>
     */
    private static StockItem findMatchingExisting(List<StockItem> existingItems,
                                                  Set<Long> alreadyMatched,
                                                  StockItem incoming) {
        String inCode = norm(incoming.codiceProdotto);
        String inColor = norm(incoming.colore);
        String inMem = normCompact(incoming.memoria);
        String inName = norm(incoming.nomeTelefono);

        // 1) Corrispondenza esatta: codice + colore + memoria
        if (!inCode.isEmpty()) {
            for (StockItem ex : existingItems) {
                if (alreadyMatched.contains(ex.id)) continue;
                if (inCode.equals(norm(ex.codiceProdotto))
                        && inColor.equals(norm(ex.colore))
                        && inMem.equals(normCompact(ex.memoria))) {
                    return ex;
                }
            }
            // 2) Fallback: codice + colore
            for (StockItem ex : existingItems) {
                if (alreadyMatched.contains(ex.id)) continue;
                if (inCode.equals(norm(ex.codiceProdotto))
                        && inColor.equals(norm(ex.colore))) {
                    return ex;
                }
            }
        }

        // 3) Fallback: modello + memoria + colore
        if (!inName.isEmpty() && !inColor.isEmpty()) {
            for (StockItem ex : existingItems) {
                if (alreadyMatched.contains(ex.id)) continue;
                if (inName.equals(norm(ex.nomeTelefono))
                        && inMem.equals(normCompact(ex.memoria))
                        && inColor.equals(norm(ex.colore))) {
                    return ex;
                }
            }
        }

        return null;
    }

    /** Normalizza testo comprimendo spazi multipli e convertendo in minuscolo. */
    private static String norm(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** Normalizza rimuovendo tutti gli spazi (utile per confronti memoria come "256 GB" vs "256GB"). */
    private static String normCompact(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }
}