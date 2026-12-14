package com.stefanneithor.app;

/**
 * Modello dati che rappresenta un singolo articolo di magazzino (un modello di smartphone
 * in uno specifico taglio di memoria e colore).
 */
public class StockItem {
    /** Identificativo univoco nella tabella SQLite (0 per articoli non ancora salvati). */
    public long id;
    /** Codice articolo / SKU / codice materiale (es. codice SAP). */
    public String codiceProdotto;
    /** Nome commerciale del dispositivo (es. "Google Pixel 11 Pro"). */
    public String nomeTelefono;
    /** Taglio di memoria di archiviazione (es. "256GB", "512GB"). */
    public String memoria;
    /** Variante cromatica del dispositivo (es. "Obsidian"). */
    public String colore;
    /** Quantità disponibile a magazzino; nullable per gestire valori illeggibili restituiti dall'AI. */
    public Integer quantita;

    /**
     * Crea una nuova istanza normalizzando le stringhe (rimozione spazi superflui e protezione da null).
     */
    public StockItem(long id, String codiceProdotto, String nomeTelefono,
                     String memoria, String colore, Integer quantita) {
        this.id = id;
        this.codiceProdotto = codiceProdotto != null ? codiceProdotto.trim() : "";
        this.nomeTelefono = nomeTelefono != null ? nomeTelefono.trim() : "";
        this.memoria = memoria != null ? memoria.trim() : "";
        this.colore = colore != null ? colore.trim() : "";
        this.quantita = quantita;
    }

    /**
     * Restituisce l'intestazione principale mostrata nelle card UI (nome modello + memoria, se presente).
     */
    public String getTitoloPrincipale() {
        if (memoria.isEmpty()) {
            return nomeTelefono;
        }
        return nomeTelefono + " " + memoria;
    }

    /**
     * Restituisce la riga secondaria mostrata nelle card UI (codice prodotto separato dal colore).
     */
    public String getSottotitolo() {
        return codiceProdotto + "  •  " + colore;
    }
}