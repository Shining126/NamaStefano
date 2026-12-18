package com.namastefano.app;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Controller della scheda **Stock** (inventario locale).
 * <p>
 * Mostra statistiche riassuntive (numero articoli e pezzi totali), barra di ricerca istantanea
 * su modello/codice/colore/memoria, elenco delle card prodotto con badge quantità, barra contestuale
 * per selezione multipla (Seleziona tutti/Nessuno, Modifica singola, Elimina selezionati) e pulsante
 * flottante "+" per l'inserimento manuale di un nuovo articolo.
 */
public class StockTabController {

    private final MainActivity host;
    /** Set degli ID SQLite attualmente selezionati tramite checkbox per modifica o eliminazione. */
    private final Set<Long> selectedIds = new HashSet<>();
    /** Filtro testuale corrente preservato tra i re-render della scheda. */
    private String stockSearchQuery = "";

    public StockTabController(MainActivity host) {
        this.host = host;
    }

    /** Azzera la selezione multipla (invocato al cambio tab). */
    public void clearSelection() {
        selectedIds.clear();
    }

    /** Costruisce l'intera vista della scheda Stock compreso il FAB "+" sovrapposto in basso a destra. */
    public View buildView() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        StockDbHelper db = host.getDb();

        FrameLayout wrapper = new FrameLayout(host);

        LinearLayout mainCol = new LinearLayout(host);
        mainCol.setOrientation(LinearLayout.VERTICAL);

        List<StockItem> allItems = db.getAllItems();
        int totalPieces = 0;
        for (StockItem it : allItems) {
            totalPieces += (it.quantita != null ? it.quantita : 0);
        }

        LinearLayout topTools = new LinearLayout(host);
        topTools.setOrientation(LinearLayout.VERTICAL);
        topTools.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(8));

        // Barra di ricerca Material 3 Pill (28dp) coerente con le Impostazioni
        LinearLayout searchBar = new LinearLayout(host);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(ui.dp(16), ui.dp(4), ui.dp(10), ui.dp(4));
        searchBar.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(28)));

        ImageView searchIc = new ImageView(host);
        searchIc.setImageResource(R.drawable.ic_search);
        searchIc.setColorFilter(palette.textSecondary);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20));
        siLp.rightMargin = ui.dp(10);
        searchBar.addView(searchIc, siLp);

        EditText searchInput = new EditText(host);
        searchInput.setHint("Cerca modello, codice o colore...");
        searchInput.setHintTextColor(palette.textSecondary);
        searchInput.setTextColor(palette.textPrimary);
        searchInput.setTextSize(14);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setPadding(0, ui.dp(10), ui.dp(8), ui.dp(10));
        searchInput.setText(stockSearchQuery);
        searchInput.setSelection(stockSearchQuery.length());
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView clearBtn = new TextView(host);
        clearBtn.setText("✕");
        clearBtn.setTextSize(14);
        clearBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearBtn.setTextColor(palette.textSecondary);
        clearBtn.setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6));
        clearBtn.setVisibility(stockSearchQuery.isEmpty() ? View.GONE : View.VISIBLE);
        clearBtn.setOnClickListener(v -> searchInput.setText(""));
        searchBar.addView(clearBtn);
        topTools.addView(searchBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Riga pill metriche Material You
        LinearLayout statsRow = new LinearLayout(host);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = ui.dp(10);

        TextView itemsChip = new TextView(host);
        itemsChip.setText("Articoli: " + allItems.size());
        itemsChip.setTextColor(palette.onSecondaryContainer);
        itemsChip.setTextSize(12);
        itemsChip.setTypeface(Typeface.DEFAULT_BOLD);
        itemsChip.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
        itemsChip.setBackground(ThemePalette.roundedRect(palette.secondaryContainer, 0, 0, ui.dp(16)));
        LinearLayout.LayoutParams icChipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        icChipLp.rightMargin = ui.dp(8);
        statsRow.addView(itemsChip, icChipLp);

        TextView piecesChip = new TextView(host);
        piecesChip.setText("Pezzi: " + totalPieces);
        piecesChip.setTextColor(palette.onPrimaryContainer);
        piecesChip.setTextSize(12);
        piecesChip.setTypeface(Typeface.DEFAULT_BOLD);
        piecesChip.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
        piecesChip.setBackground(ThemePalette.roundedRect(palette.primaryContainer, 0, 0, ui.dp(16)));
        statsRow.addView(piecesChip);

        statsRow.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));

        if (host.getPrefs().isSyncFeatureEnabled() && host.getPrefs().isDiamdSyncAuthenticated()) {
            Button syncBtn = ui.createCompactActionButton(
                    host.getSyncController().isBusy() ? "Sync..." : "↻ Sync",
                    palette.secondaryContainer,
                    palette.onSecondaryContainer);
            syncBtn.setEnabled(!host.getSyncController().isBusy());
            syncBtn.setOnClickListener(v -> host.getSyncController().syncNow(false));
            statsRow.addView(syncBtn);
        }
        topTools.addView(statsRow, srLp);

        mainCol.addView(topTools);

        final ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        final LinearLayout listCol = new LinearLayout(host);
        listCol.setOrientation(LinearLayout.VERTICAL);
        listCol.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(96));
        scroll.addView(listCol);

        mainCol.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Barra contestuale Material 3 flottante in basso: sovrapposta in overlay nel wrapper
        // così selezionare o deselezionare articoli NON sposta mai la lista di nemmeno 1 pixel.
        final LinearLayout actionBar = new LinearLayout(host);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        actionBar.setGravity(Gravity.CENTER_VERTICAL);
        actionBar.setElevation(ui.dp(8));
        actionBar.setBackground(ThemePalette.roundedRect(palette.primaryContainer, 0, 0, ui.dp(24)));
        actionBar.setPadding(ui.dp(16), ui.dp(12), ui.dp(12), ui.dp(12));
        actionBar.setVisibility(View.GONE);

        // Pulsante flottante Material 3 Squircle (18dp radius, primaryContainer)
        final TextView fab = new TextView(host);
        fab.setText("+");
        fab.setTextSize(28);
        fab.setTypeface(Typeface.DEFAULT_BOLD);
        fab.setTextColor(palette.onPrimaryContainer);
        fab.setGravity(Gravity.CENTER);
        fab.setElevation(ui.dp(6));
        fab.setBackground(ThemePalette.rippleRect(
                palette.primaryContainer, palette.ripple, 0, 0, ui.dp(18)));
        fab.setOnClickListener(v -> showAddOrEditItemDialog(null));

        final List<StockItem> visibleItems = new ArrayList<>();
        final Runnable[] populateListRef = new Runnable[1];

        // Aggiorna la barra contestuale flottante (senza mai modificare l'altezza della lista)
        final Runnable refreshSelectionBar = () -> {
            actionBar.removeAllViews();
            int count = selectedIds.size();
            if (count == 0) {
                actionBar.setVisibility(View.GONE);
                fab.setVisibility(View.VISIBLE);
                return;
            }
            fab.setVisibility(View.GONE);
            actionBar.setVisibility(View.VISIBLE);

            TextView selCountTv = new TextView(host);
            selCountTv.setText(count + " sel.");
            selCountTv.setTextColor(palette.onPrimaryContainer);
            selCountTv.setTextSize(13);
            selCountTv.setTypeface(Typeface.DEFAULT_BOLD);
            actionBar.addView(selCountTv, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            boolean allVisibleSelected = !visibleItems.isEmpty();
            for (StockItem it : visibleItems) {
                if (!selectedIds.contains(it.id)) {
                    allVisibleSelected = false;
                    break;
                }
            }
            final boolean shouldDeselect = allVisibleSelected;

            Button selectAllBtn = ui.createCompactActionButton(
                    shouldDeselect ? "Nessuno" : "Tutti",
                    palette.surface,
                    palette.textPrimary);
            selectAllBtn.setOnClickListener(v -> {
                int savedScrollY = scroll.getScrollY();
                if (shouldDeselect) {
                    selectedIds.clear();
                } else {
                    for (StockItem it : visibleItems) {
                        selectedIds.add(it.id);
                    }
                }
                if (populateListRef[0] != null) {
                    populateListRef[0].run();
                    scroll.post(() -> scroll.scrollTo(0, savedScrollY));
                }
            });
            LinearLayout.LayoutParams saLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            saLp.rightMargin = ui.dp(8);
            actionBar.addView(selectAllBtn, saLp);

            if (count == 1) {
                long singleId = selectedIds.iterator().next();
                Button editBtn = ui.createCompactActionButton("Modifica", palette.accent, palette.accentText);
                editBtn.setOnClickListener(v -> {
                    for (StockItem item : allItems) {
                        if (item.id == singleId) {
                            showAddOrEditItemDialog(item);
                            break;
                        }
                    }
                });
                LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                eLp.rightMargin = ui.dp(8);
                actionBar.addView(editBtn, eLp);
            }

            Button deleteBtn = ui.createCompactActionButton(
                    "Elimina (" + count + ")", palette.danger, Color.WHITE);
            deleteBtn.setOnClickListener(v -> confirmDeleteSelected());
            actionBar.addView(deleteBtn);
        };

        // Filtra gli articoli in base alla query corrente e ricostruisce le card nella ScrollView
        final Runnable populateList = () -> {
            listCol.removeAllViews();
            visibleItems.clear();
            String q = stockSearchQuery.trim().toLowerCase(Locale.ROOT);
            for (StockItem item : allItems) {
                if (q.isEmpty()
                        || item.nomeTelefono.toLowerCase(Locale.ROOT).contains(q)
                        || item.codiceProdotto.toLowerCase(Locale.ROOT).contains(q)
                        || item.colore.toLowerCase(Locale.ROOT).contains(q)
                        || item.memoria.toLowerCase(Locale.ROOT).contains(q)) {
                    visibleItems.add(item);
                }
            }

            if (visibleItems.isEmpty()) {
                TextView emptyTv = new TextView(host);
                emptyTv.setText(allItems.isEmpty()
                        ? "Nessun articolo in stock.\nUsa il pulsante '+' qui in basso, carica un PDF o una foto nella sezione AI oppure importa un CSV/Excel dalle Impostazioni."
                        : "Nessun articolo corrisponde alla ricerca.");
                emptyTv.setTextColor(palette.textSecondary);
                emptyTv.setTextSize(14);
                emptyTv.setGravity(Gravity.CENTER);
                emptyTv.setPadding(ui.dp(20), ui.dp(48), ui.dp(20), ui.dp(20));
                listCol.addView(emptyTv);
            } else {
                for (StockItem item : visibleItems) {
                    listCol.addView(createStockRowCard(item, refreshSelectionBar));
                }
            }
            refreshSelectionBar.run();
        };
        populateListRef[0] = populateList;

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                stockSearchQuery = s.toString();
                clearBtn.setVisibility(stockSearchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                populateList.run();
            }
        });

        populateList.run();
        wrapper.addView(mainCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(ui.dp(58), ui.dp(58));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.rightMargin = ui.dp(20);
        fabLp.bottomMargin = ui.dp(20);
        wrapper.addView(fab, fabLp);

        FrameLayout.LayoutParams abLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.gravity = Gravity.BOTTOM;
        abLp.leftMargin = ui.dp(16);
        abLp.rightMargin = ui.dp(16);
        abLp.bottomMargin = ui.dp(18);
        wrapper.addView(actionBar, abLp);

        return wrapper;
    }

    /** Costruisce la card Material 3 di un singolo articolo (checkbox, modello/dettagli e pill quantità). */
    private View createStockRowCard(StockItem item, Runnable onSelectionChanged) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        boolean isSelected = selectedIds.contains(item.id);

        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.dp(12), ui.dp(14), ui.dp(16), ui.dp(14));
        card.setBackground(ThemePalette.rippleRect(
                isSelected ? palette.primaryContainer : palette.surface,
                palette.ripple,
                palette.isLight && !isSelected ? palette.border : Color.TRANSPARENT,
                palette.isLight && !isSelected ? ui.dp(1) : 0,
                ui.dp(22)));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = ui.dp(10);
        card.setLayoutParams(cardLp);

        CheckBox cb = new CheckBox(host);
        cb.setChecked(isSelected);
        cb.setButtonTintList(ColorStateList.valueOf(palette.accent));
        cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) selectedIds.add(item.id);
            else selectedIds.remove(item.id);
            card.setBackground(ThemePalette.rippleRect(
                    isChecked ? palette.primaryContainer : palette.surface,
                    palette.ripple,
                    palette.isLight && !isChecked ? palette.border : Color.TRANSPARENT,
                    palette.isLight && !isChecked ? ui.dp(1) : 0,
                    ui.dp(22)));
            onSelectionChanged.run();
        });
        card.addView(cb);

        LinearLayout centerCol = new LinearLayout(host);
        centerCol.setOrientation(LinearLayout.VERTICAL);
        centerCol.setPadding(ui.dp(6), 0, ui.dp(10), 0);

        TextView titleTv = new TextView(host);
        titleTv.setText(item.getTitoloPrincipale());
        titleTv.setTextColor(palette.textPrimary);
        titleTv.setTextSize(16);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        centerCol.addView(titleTv);

        TextView subTv = new TextView(host);
        subTv.setText(item.getSottotitolo());
        subTv.setTextColor(palette.textSecondary);
        subTv.setTextSize(13);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = ui.dp(3);
        centerCol.addView(subTv, subLp);

        card.addView(centerCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        int qty = item.quantita != null ? item.quantita : 0;
        TextView qtyTv = new TextView(host);
        qtyTv.setText(String.valueOf(qty));
        qtyTv.setTextSize(17);
        qtyTv.setTypeface(Typeface.DEFAULT_BOLD);
        qtyTv.setGravity(Gravity.CENTER);
        qtyTv.setMinWidth(ui.dp(46));
        qtyTv.setPadding(ui.dp(12), ui.dp(7), ui.dp(12), ui.dp(7));
        qtyTv.setTextColor(qty > 0 ? palette.onSecondaryContainer : palette.textSecondary);
        qtyTv.setBackground(ThemePalette.roundedRect(
                qty > 0 ? palette.secondaryContainer : palette.surfaceAlt,
                0, 0, ui.dp(16)));
        card.addView(qtyTv);

        card.setOnClickListener(v -> cb.setChecked(!cb.isChecked()));
        return card;
    }

    /**
     * Apre il dialog del form manuale per creare un nuovo articolo ({@code existing == null})
     * oppure modificare un articolo esistente, validando tutti i campi obbligatori e la quantità >= 0.
     */
    private void showAddOrEditItemDialog(StockItem existing) {
        UiKit ui = host.ui();
        StockDbHelper db = host.getDb();

        boolean isEdit = (existing != null);
        LinearLayout box = ui.createDialogContainer(isEdit ? "Modifica articolo" : "Nuovo articolo");

        ScrollView scroll = new ScrollView(host);
        LinearLayout form = new LinearLayout(host);
        form.setOrientation(LinearLayout.VERTICAL);

        EditText nomeEt = ui.addLabeledField(form, "Nome telefono", "es. Google Pixel 11 Pro");
        EditText memEt = ui.addLabeledField(form, "Taglio memoria", "es. 256GB");
        EditText colEt = ui.addLabeledField(form, "Colore", "es. Obsidian");
        EditText codeEt = ui.addLabeledField(form, "Codice prodotto", "es. GGOPIXEL11PRO256");
        EditText qtyEt = ui.addLabeledField(form, "Quantità", "es. 3");
        qtyEt.setInputType(InputType.TYPE_CLASS_NUMBER);

        if (isEdit) {
            nomeEt.setText(existing.nomeTelefono);
            memEt.setText(existing.memoria);
            colEt.setText(existing.colore);
            codeEt.setText(existing.codiceProdotto);
            qtyEt.setText(String.valueOf(existing.quantita != null ? existing.quantita : 0));
        }

        scroll.addView(form);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button saveBtn = ui.createPrimaryButton(isEdit ? "Salva modifiche" : "Aggiungi");
        saveBtn.setOnClickListener(v -> {
            String nome = nomeEt.getText().toString().trim();
            String mem = memEt.getText().toString().trim();
            String colore = colEt.getText().toString().trim();
            String codice = codeEt.getText().toString().trim();
            String qtyStr = qtyEt.getText().toString().trim();

            if (nome.isEmpty() || mem.isEmpty() || colore.isEmpty() || codice.isEmpty() || qtyStr.isEmpty()) {
                ui.toast("Compila tutti i campi obbligatori");
                return;
            }

            int qty;
            try {
                qty = Integer.parseInt(qtyStr);
                if (qty < 0) {
                    ui.toast("La quantità deve essere >= 0");
                    return;
                }
            } catch (NumberFormatException e) {
                ui.toast("Inserisci un numero intero valido per la quantità");
                return;
            }

            if (isEdit) {
                int oldQty = existing.quantita != null ? existing.quantita : 0;
                StockItem updated = new StockItem(existing.id, codice, nome, mem, colore, qty);
                db.updateItem(updated);
                if (oldQty != qty) {
                    List<StockDbHelper.DiffChangeItem> ch = Collections.singletonList(
                            new StockDbHelper.DiffChangeItem(
                                    qty > oldQty ? "INCREASE" : "DECREASE",
                                    codice, nome, mem, colore, oldQty, qty));
                    db.saveDiffEvent(System.currentTimeMillis(), "MANUAL", "Modifica manuale",
                            host.getPrefs().getBrand(), "", ch);
                }
                selectedIds.clear();
                ui.toast("Articolo aggiornato");
                // Se l'utente ha cambiato codice/colore/memoria, elimina anche la vecchia chiave logica sul server
                boolean keyChanged = !existing.codiceProdotto.equalsIgnoreCase(codice)
                        || !existing.colore.equalsIgnoreCase(colore)
                        || !existing.memoria.equalsIgnoreCase(mem);
                host.getSyncController().pushIncrementalDiff(
                        Collections.singletonList(updated),
                        keyChanged ? Collections.singletonList(existing) : null);
            } else {
                StockItem created = new StockItem(0, codice, nome, mem, colore, qty);
                db.insertItem(created);
                List<StockDbHelper.DiffChangeItem> ch = Collections.singletonList(
                        new StockDbHelper.DiffChangeItem("NEW_ITEM", codice, nome, mem, colore, 0, qty));
                db.saveDiffEvent(System.currentTimeMillis(), "MANUAL", "Aggiunta manuale",
                        host.getPrefs().getBrand(), "", ch);
                ui.toast("Articolo aggiunto");
                host.getSyncController().pushIncrementalDiff(Collections.singletonList(created), null);
            }

            dialog.dismiss();
            host.renderActiveTab();
        });

        ui.addTwoButtons(btnRow, cancelBtn, saveBtn);
        box.addView(btnRow);
    }

    /** Mostra un dialog di conferma prima di eliminare definitivamente gli articoli selezionati dal DB. */
    private void confirmDeleteSelected() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        int count = selectedIds.size();

        LinearLayout box = ui.createDialogContainer("Conferma eliminazione");
        TextView msg = new TextView(host);
        msg.setText("Vuoi eliminare definitivamente " + count
                + (count == 1 ? " articolo selezionato?" : " articoli selezionati?"));
        msg.setTextColor(palette.textSecondary);
        msg.setTextSize(14);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button delBtn = ui.createPrimaryButton("Elimina");
        delBtn.setBackground(ThemePalette.roundedRect(palette.danger, 0, 0, ui.dp(10)));
        delBtn.setTextColor(Color.WHITE);
        delBtn.setOnClickListener(v -> {
            List<StockItem> deletedItems = host.getDb().getItemsByIds(selectedIds);
            host.getDb().deleteByIds(selectedIds);
            if (!deletedItems.isEmpty()) {
                List<StockDbHelper.DiffChangeItem> ch = new ArrayList<>();
                for (StockItem del : deletedItems) {
                    int oldQ = del.quantita != null ? del.quantita : 0;
                    ch.add(new StockDbHelper.DiffChangeItem(
                            "REMOVED", del.codiceProdotto, del.nomeTelefono, del.memoria, del.colore, oldQ, 0));
                }
                host.getDb().saveDiffEvent(System.currentTimeMillis(), "MANUAL", "Eliminazione manuale",
                        host.getPrefs().getBrand(), "", ch);
            }
            selectedIds.clear();
            dialog.dismiss();
            ui.toast("Articoli eliminati");
            host.getSyncController().pushIncrementalDiff(null, deletedItems);
            host.renderActiveTab();
        });

        ui.addTwoButtons(btnRow, cancelBtn, delBtn);
        box.addView(btnRow);
    }
}