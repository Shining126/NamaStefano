package com.stefanneithor.app;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Gestisce la catena di dialog dedicata allo storico degli snapshot di magazzino:
 * elenco cronologico degli snapshot, ispezione degli articoli contenuti, ripristino dello stock
 * a una data precedente ed eliminazione singola o massiva.
 */
public class SnapshotDialogHelper {

    private final MainActivity host;

    public SnapshotDialogHelper(MainActivity host) {
        this.host = host;
    }

    /** Mostra l'elenco di tutti gli snapshot salvati ordinati dal più recente, con conteggio modelli e pezzi. */
    public void showSnapshotListDialog() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        List<StockDbHelper.SnapshotEntry> snapshots = host.getDb().getAllSnapshots();

        LinearLayout box = ui.createDialogContainer("Snapshot salvati (" + snapshots.size() + ")");

        if (snapshots.isEmpty()) {
            TextView empty = new TextView(host);
            empty.setText("Nessuno snapshot salvato.\nVengono creati automaticamente ogni volta che inizializzi o aggiorni lo stock da PDF o foto.");
            empty.setTextColor(palette.textSecondary);
            empty.setTextSize(13);
            box.addView(empty);

            AlertDialog dialog = ui.showThemedDialog(box, true);
            Button closeBtn = ui.createPrimaryButton("Chiudi");
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.topMargin = ui.dp(14);
            closeBtn.setOnClickListener(v -> dialog.dismiss());
            box.addView(closeBtn, cLp);
            return;
        }

        TextView hint = new TextView(host);
        hint.setText("Tocca un giorno per vedere lo stock completo o ripristinarlo:");
        hint.setTextColor(palette.textSecondary);
        hint.setTextSize(12);
        box.addView(hint);

        ScrollView scroll = new ScrollView(host);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(340));
        scLp.topMargin = ui.dp(10);

        LinearLayout listCol = new LinearLayout(host);
        listCol.setOrientation(LinearLayout.VERTICAL);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy  HH:mm", Locale.ITALY);
        for (StockDbHelper.SnapshotEntry snap : snapshots) {
            LinearLayout rowCard = new LinearLayout(host);
            rowCard.setOrientation(LinearLayout.HORIZONTAL);
            rowCard.setGravity(Gravity.CENTER_VERTICAL);
            rowCard.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
            rowCard.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(10)));
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rcLp.bottomMargin = ui.dp(8);

            LinearLayout infoCol = new LinearLayout(host);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            TextView dateTv = new TextView(host);
            dateTv.setText(fmt.format(new Date(snap.createdAt)));
            dateTv.setTextColor(palette.textPrimary);
            dateTv.setTextSize(14);
            dateTv.setTypeface(Typeface.DEFAULT_BOLD);
            infoCol.addView(dateTv);

            String meta = snap.label
                    + (snap.brand != null && !snap.brand.isEmpty() ? " • " + snap.brand : "");
            if (snap.sourceFile != null && !snap.sourceFile.isEmpty()) {
                meta += "\nFile: " + snap.sourceFile;
            }
            TextView metaTv = new TextView(host);
            metaTv.setText(meta);
            metaTv.setTextColor(palette.textSecondary);
            metaTv.setTextSize(12);
            infoCol.addView(metaTv);

            rowCard.addView(infoCol, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView countBadge = new TextView(host);
            countBadge.setText(snap.itemCount + " mod.\n" + snap.totalPieces + " pz");
            countBadge.setTextSize(11);
            countBadge.setTypeface(Typeface.DEFAULT_BOLD);
            countBadge.setTextColor(palette.accentText);
            countBadge.setGravity(Gravity.CENTER);
            countBadge.setPadding(ui.dp(8), ui.dp(5), ui.dp(8), ui.dp(5));
            countBadge.setBackground(ThemePalette.roundedRect(palette.accent, 0, 0, ui.dp(8)));
            rowCard.addView(countBadge);

            rowCard.setOnClickListener(v -> {
                dialog.dismiss();
                showSnapshotDetailDialog(snap);
            });
            listCol.addView(rowCard, rcLp);
        }

        scroll.addView(listCol);
        box.addView(scroll, scLp);

        Button closeBtn = ui.createSecondaryButton("Chiudi");
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = ui.dp(12);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        box.addView(closeBtn, cLp);
    }

    /** Mostra tutti gli articoli registrati in uno specifico snapshot con azioni di ripristino o eliminazione. */
    private void showSnapshotDetailDialog(StockDbHelper.SnapshotEntry snap) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        StockDbHelper db = host.getDb();

        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY);
        String dateStr = fmt.format(new Date(snap.createdAt));

        LinearLayout box = ui.createDialogContainer("Snapshot " + dateStr);

        String details = snap.label
                + (snap.brand != null && !snap.brand.isEmpty() ? " • " + snap.brand : "")
                + "\nArticoli: " + snap.itemCount + "  •  Pezzi totali: " + snap.totalPieces;
        if (snap.sourceFile != null && !snap.sourceFile.isEmpty()) {
            details += "\nSorgente: " + snap.sourceFile;
        }
        TextView infoTv = new TextView(host);
        infoTv.setText(details);
        infoTv.setTextColor(palette.textSecondary);
        infoTv.setTextSize(12);
        box.addView(infoTv);

        List<StockItem> items = db.getSnapshotItems(snap.id);

        ScrollView scroll = new ScrollView(host);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(310));
        scLp.topMargin = ui.dp(10);

        LinearLayout listCol = new LinearLayout(host);
        listCol.setOrientation(LinearLayout.VERTICAL);

        for (StockItem item : items) {
            LinearLayout rowCard = new LinearLayout(host);
            rowCard.setOrientation(LinearLayout.HORIZONTAL);
            rowCard.setGravity(Gravity.CENTER_VERTICAL);
            rowCard.setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8));
            rowCard.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(10)));
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rcLp.bottomMargin = ui.dp(6);

            LinearLayout infoCol = new LinearLayout(host);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            TextView titleTv = new TextView(host);
            titleTv.setText(item.getTitoloPrincipale());
            titleTv.setTextColor(palette.textPrimary);
            titleTv.setTextSize(13);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            infoCol.addView(titleTv);

            TextView subTv = new TextView(host);
            subTv.setText(item.getSottotitolo());
            subTv.setTextColor(palette.textSecondary);
            subTv.setTextSize(11);
            infoCol.addView(subTv);

            rowCard.addView(infoCol, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            int qty = item.quantita != null ? item.quantita : 0;
            TextView qtyBadge = new TextView(host);
            qtyBadge.setText(String.valueOf(qty));
            qtyBadge.setTextSize(14);
            qtyBadge.setTypeface(Typeface.DEFAULT_BOLD);
            qtyBadge.setTextColor(qty > 0 ? palette.accentText : palette.textSecondary);
            qtyBadge.setGravity(Gravity.CENTER);
            qtyBadge.setMinWidth(ui.dp(34));
            qtyBadge.setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4));
            qtyBadge.setBackground(ThemePalette.roundedRect(
                    qty > 0 ? palette.accent : palette.surface,
                    qty > 0 ? 0 : palette.border,
                    qty > 0 ? 0 : ui.dp(1),
                    ui.dp(8)));
            rowCard.addView(qtyBadge);

            listCol.addView(rowCard, rcLp);
        }

        scroll.addView(listCol);
        box.addView(scroll, scLp);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        Button restoreBtn = ui.createPrimaryButton("Ripristina questo snapshot");
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = ui.dp(12);
        restoreBtn.setOnClickListener(v -> {
            dialog.dismiss();
            confirmRestoreSnapshot(snap, dateStr);
        });
        box.addView(restoreBtn, rLp);

        LinearLayout bottomRow = ui.createDialogButtonRow();
        ((LinearLayout.LayoutParams) bottomRow.getLayoutParams()).topMargin = ui.dp(8);

        Button delOneBtn = ui.createSecondaryButton("Elimina");
        delOneBtn.setTextColor(palette.danger);
        delOneBtn.setOnClickListener(v -> {
            db.deleteSnapshot(snap.id);
            dialog.dismiss();
            ui.toast("Snapshot eliminato");
            if (host.isTabActive(MainActivity.TAB_SETTINGS)) host.renderActiveTab();
            if (db.getSnapshotCount() > 0) showSnapshotListDialog();
        });

        Button backBtn = ui.createSecondaryButton("Indietro");
        backBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showSnapshotListDialog();
        });

        ui.addTwoButtons(bottomRow, delOneBtn, backBtn);
        box.addView(bottomRow);
    }

    /** Chiede conferma prima di sovrascrivere l'inventario corrente con quello dello snapshot scelto. */
    private void confirmRestoreSnapshot(StockDbHelper.SnapshotEntry snap, String dateStr) {
        UiKit ui = host.ui();
        LinearLayout box = ui.createDialogContainer("Conferma ripristino");

        TextView msg = new TextView(host);
        msg.setText("Vuoi sostituire lo stock attuale con lo snapshot del " + dateStr
                + " (" + snap.itemCount + " articoli, " + snap.totalPieces + " pezzi)?");
        msg.setTextColor(host.getPalette().textSecondary);
        msg.setTextSize(14);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button confirmBtn = ui.createPrimaryButton("Ripristina");
        confirmBtn.setOnClickListener(v -> {
            int restored = host.getDb().restoreSnapshot(snap.id);
            dialog.dismiss();
            ui.toast("Stock ripristinato (" + restored + " articoli)");
            host.getSyncController().pushFullStock(false);
            host.switchToTab(MainActivity.TAB_STOCK);
        });

        ui.addTwoButtons(btnRow, cancelBtn, confirmBtn);
        box.addView(btnRow);
    }

    /** Chiede conferma prima di svuotare l'intero archivio snapshot (senza modificare lo stock corrente). */
    public void confirmClearAllSnapshots(int count) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Svuota snapshot");
        TextView msg = new TextView(host);
        msg.setText("Vuoi eliminare tutti i " + count
                + " snapshot salvati e liberare spazio? Lo stock attuale non verrà toccato.");
        msg.setTextColor(palette.textSecondary);
        msg.setTextSize(14);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button clearBtn = ui.createPrimaryButton("Svuota tutti");
        clearBtn.setBackground(ThemePalette.roundedRect(palette.danger, 0, 0, ui.dp(10)));
        clearBtn.setTextColor(Color.WHITE);
        clearBtn.setOnClickListener(v -> {
            host.getDb().clearAllSnapshots();
            dialog.dismiss();
            ui.toast("Tutti gli snapshot sono stati rimossi");
            if (host.isTabActive(MainActivity.TAB_SETTINGS)) host.renderActiveTab();
        });

        ui.addTwoButtons(btnRow, cancelBtn, clearBtn);
        box.addView(btnRow);
    }
}