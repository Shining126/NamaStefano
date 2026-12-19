package com.namastefano.app;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Controller della scheda **Movimenti** (timeline verticale essenziale giorno per giorno).
 * <p>
 * Layout arioso e leggero ispirato allo schizzo dell'utente:
 * <ul>
 *   <li>in alto una sola barra di ricerca pill (identica a quella delle Impostazioni);</li>
 *   <li>sotto un'unica lista cronologica con linea verticale continua, pallino + data
 *       direttamente sullo sfondo aperto (es. {@code 18 DICEMBRE}) e card individuali leggere
 *       per ciascun modello variato con i relativi delta ({@code -1 +1}, {@code +10}, {@code -20}),
 *       senza distinzioni tra modifiche manuali o da confronto AI.</li>
 * </ul>
 */
public class RoadmapTabController {

    private final MainActivity host;
    private String searchQuery = "";
    private LinearLayout timelineHost;

    public RoadmapTabController(MainActivity host) {
        this.host = host;
    }

    /** Aggregazione di tutti i movimenti dello stesso modello nello stesso giorno (somma i delta positivi e negativi separatamente). */
    private static class DayModelGroup {
        final String displayTitle;
        final String colore;
        final String codice;
        int totalPos = 0;
        int totalNeg = 0;
        final List<String> detailLines = new ArrayList<>();

        DayModelGroup(String displayTitle, String colore, String codice) {
            this.displayTitle = displayTitle;
            this.colore = colore;
            this.codice = codice;
        }
    }

    public View buildView() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);

        LinearLayout container = new LinearLayout(host);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(28));

        // 1) Barra di ricerca standalone Material 3 Pill (coerente con Stock e Impostazioni)
        LinearLayout searchWrap = new LinearLayout(host);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setPadding(ui.dp(16), ui.dp(4), ui.dp(10), ui.dp(4));
        searchWrap.setBackground(ThemePalette.roundedRect(palette.surfaceAlt, 0, 0, ui.dp(28)));

        ImageView searchIc = new ImageView(host);
        searchIc.setImageResource(R.drawable.ic_search);
        searchIc.setColorFilter(palette.textSecondary);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20));
        siLp.rightMargin = ui.dp(10);
        searchWrap.addView(searchIc, siLp);

        EditText searchEt = new EditText(host);
        searchEt.setHint("Cerca nei movimenti...");
        searchEt.setHintTextColor(palette.textSecondary);
        searchEt.setTextColor(palette.textPrimary);
        searchEt.setTextSize(14);
        searchEt.setSingleLine(true);
        searchEt.setBackgroundColor(Color.TRANSPARENT);
        searchEt.setPadding(0, ui.dp(10), 0, ui.dp(10));
        searchEt.setText(searchQuery);
        searchEt.setSelection(searchQuery.length());

        TextView clearBtn = new TextView(host);
        clearBtn.setText("✕");
        clearBtn.setTextSize(15);
        clearBtn.setTextColor(palette.textSecondary);
        clearBtn.setPadding(ui.dp(10), ui.dp(6), ui.dp(8), ui.dp(6));
        clearBtn.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
        clearBtn.setOnClickListener(v -> searchEt.setText(""));

        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                searchQuery = s != null ? s.toString().trim() : "";
                clearBtn.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                renderTimeline();
            }
        });
        searchWrap.addView(searchEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchWrap.addView(clearBtn);
        container.addView(searchWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2) Lista unica verticale con linea timeline a sinistra
        timelineHost = new LinearLayout(host);
        timelineHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams thLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        thLp.topMargin = ui.dp(16);
        container.addView(timelineHost, thLp);

        renderTimeline();

        scroll.addView(container);
        return scroll;
    }

    private void renderTimeline() {
        if (timelineHost == null) return;
        timelineHost.removeAllViews();

        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        List<StockDbHelper.DiffHistoryEvent> allEvents = host.getDb().getAllDiffEvents();

        SimpleDateFormat dayKeyFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.ITALY);
        SimpleDateFormat dayMonthFmt = new SimpleDateFormat("d MMMM", Locale.ITALY);
        SimpleDateFormat fullDateFmt = new SimpleDateFormat("dd/MM/yyyy", Locale.ITALY);
        SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.ITALY);

        String todayKey = dayKeyFmt.format(new Date());
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, -1);
        String yesterdayKey = dayKeyFmt.format(cal.getTime());

        String q = searchQuery.toLowerCase(Locale.ROOT);

        // Raggruppa per giorno, poi per modello (così più variazioni dello stesso modello appaiono come "-1 +1")
        Map<String, Long> dayTimestamps = new LinkedHashMap<>();
        Map<String, Map<String, DayModelGroup>> dayModels = new LinkedHashMap<>();
        Map<String, Boolean> dayHasUnchangedOnly = new LinkedHashMap<>();

        for (StockDbHelper.DiffHistoryEvent ev : allEvents) {
            String dKey = dayKeyFmt.format(new Date(ev.createdAt));
            String daySearchText = (dayMonthFmt.format(new Date(ev.createdAt)) + " "
                    + fullDateFmt.format(new Date(ev.createdAt))).toLowerCase(Locale.ROOT);
            boolean dateMatches = !q.isEmpty() && daySearchText.contains(q);

            if (ev.changes.isEmpty()) {
                if (q.isEmpty() || dateMatches || "nessuna differenza".contains(q)) {
                    if (!dayTimestamps.containsKey(dKey)) dayTimestamps.put(dKey, ev.createdAt);
                    if (!dayModels.containsKey(dKey)) dayModels.put(dKey, new LinkedHashMap<>());
                    dayHasUnchangedOnly.put(dKey, true);
                }
                continue;
            }

            for (StockDbHelper.DiffChangeItem ch : ev.changes) {
                if (ch.delta == 0) continue;
                if (!q.isEmpty() && !dateMatches && !matchesItem(ch, q)) continue;

                if (!dayTimestamps.containsKey(dKey)) dayTimestamps.put(dKey, ev.createdAt);
                Map<String, DayModelGroup> modelsMap = dayModels.get(dKey);
                if (modelsMap == null) {
                    modelsMap = new LinkedHashMap<>();
                    dayModels.put(dKey, modelsMap);
                }

                String mKey = StockDiffHelper.normCode(ch.codice) + "|"
                        + StockDiffHelper.normName(ch.nome) + "|"
                        + StockDiffHelper.normMem(ch.memoria) + "|"
                        + StockDiffHelper.normColor(ch.colore);

                DayModelGroup grp = modelsMap.get(mKey);
                if (grp == null) {
                    grp = new DayModelGroup(ch.getDisplayTitle(), ch.colore, ch.codice);
                    modelsMap.put(mKey, grp);
                }
                if (ch.delta > 0) {
                    grp.totalPos += ch.delta;
                } else if (ch.delta < 0) {
                    grp.totalNeg += ch.delta;
                }
                String sign = ch.delta > 0 ? ("+" + ch.delta) : String.valueOf(ch.delta);
                grp.detailLines.add(timeFmt.format(new Date(ev.createdAt))
                        + "  •  " + ch.oldQty + " → " + ch.newQty + " (" + sign + ")");
            }
        }

        if (dayTimestamps.isEmpty()) {
            LinearLayout emptyBox = ui.createCard();
            emptyBox.addView(ui.createSectionHeader(
                    R.drawable.ic_roadmap,
                    allEvents.isEmpty() ? "Nessun movimento registrato" : "Nessun risultato",
                    allEvents.isEmpty()
                            ? "Qui compariranno giorno per giorno tutte le variazioni di giacenza."
                            : "Nessun modello o data corrisponde a \"" + searchQuery + "\".",
                    palette.secondaryContainer,
                    palette.onSecondaryContainer));
            timelineHost.addView(emptyBox);
            return;
        }

        int totalDays = dayTimestamps.size();
        int dayIdx = 0;

        for (Map.Entry<String, Long> dEntry : dayTimestamps.entrySet()) {
            String dKey = dEntry.getKey();
            long ts = dEntry.getValue();
            boolean isFirstDay = (dayIdx == 0);
            boolean isLastDay = (dayIdx == totalDays - 1);
            boolean isToday = todayKey.equals(dKey);
            boolean isYesterday = yesterdayKey.equals(dKey);

            String dateUpper = dayMonthFmt.format(new Date(ts)).toUpperCase(Locale.ITALY);
            String headingText;
            if (isToday) headingText = "OGGI  •  " + dateUpper;
            else if (isYesterday) headingText = "IERI  •  " + dateUpper;
            else headingText = dateUpper;

            // 1) Intestazione data: pallino sulla linea verticale + testo data pulito sullo sfondo
            timelineHost.addView(buildDateHeaderRow(headingText, isFirstDay, isToday));

            // 2) Elenco di card individuali leggere (una per modello) lungo la linea verticale
            Map<String, DayModelGroup> modelsMap = dayModels.get(dKey);
            List<DayModelGroup> groups = modelsMap != null ? new ArrayList<>(modelsMap.values()) : new ArrayList<>();

            if (groups.isEmpty() && Boolean.TRUE.equals(dayHasUnchangedOnly.get(dKey))) {
                timelineHost.addView(buildTimelineItemRow(buildNoDiffCard(), isLastDay));
            } else {
                for (int gIdx = 0; gIdx < groups.size(); gIdx++) {
                    boolean hideBottomLine = isLastDay && (gIdx == groups.size() - 1);
                    timelineHost.addView(buildTimelineItemRow(buildModelCard(groups.get(gIdx)), hideBottomLine));
                }
            }

            dayIdx++;
        }

        Button clearAllBtn = ui.createOutlinedButton("Svuota movimenti");
        clearAllBtn.setTextColor(palette.danger);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clLp.topMargin = ui.dp(12);
        clearAllBtn.setOnClickListener(v -> showConfirmClearDialog());
        timelineHost.addView(clearAllBtn, clLp);
    }

    /** Riga intestazione giorno: pallino sulla linea verticale a sinistra + data in maiuscolo a destra. */
    private View buildDateHeaderRow(String label, boolean isFirstDay, boolean isToday) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);

        int railColor = ThemePalette.withAlpha(palette.textSecondary, 95);
        LinearLayout railCol = new LinearLayout(host);
        railCol.setOrientation(LinearLayout.VERTICAL);
        railCol.setGravity(Gravity.CENTER_HORIZONTAL);

        View topSeg = new View(host);
        topSeg.setBackgroundColor(isFirstDay ? Color.TRANSPARENT : railColor);
        railCol.addView(topSeg, new LinearLayout.LayoutParams(ui.dp(2), ui.dp(10)));

        int dotSize = isToday ? ui.dp(12) : ui.dp(10);
        View dot = new View(host);
        dot.setBackground(ThemePalette.roundedRect(
                isToday ? palette.accent : palette.textPrimary, 0, 0, dotSize / 2));
        railCol.addView(dot, new LinearLayout.LayoutParams(dotSize, dotSize));

        View botSeg = new View(host);
        botSeg.setBackgroundColor(railColor);
        railCol.addView(botSeg, new LinearLayout.LayoutParams(ui.dp(2), ui.dp(10)));

        LinearLayout.LayoutParams railLp = new LinearLayout.LayoutParams(
                ui.dp(22), ViewGroup.LayoutParams.WRAP_CONTENT);
        railLp.rightMargin = ui.dp(10);
        row.addView(railCol, railLp);

        TextView dateTv = new TextView(host);
        dateTv.setText(label);
        dateTv.setTextSize(13);
        dateTv.setLetterSpacing(0.06f);
        dateTv.setTypeface(Typeface.DEFAULT_BOLD);
        dateTv.setTextColor(isToday ? palette.accent : palette.textPrimary);
        row.addView(dateTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        return row;
    }

    /** Riga con segmento verticale continuo a sinistra + card singola pulita a destra. */
    private View buildTimelineItemRow(View cardView, boolean isVeryLast) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);

        int railColor = ThemePalette.withAlpha(palette.textSecondary, 95);
        LinearLayout railCol = new LinearLayout(host);
        railCol.setOrientation(LinearLayout.VERTICAL);
        railCol.setGravity(Gravity.CENTER_HORIZONTAL);

        View line = new View(host);
        line.setBackgroundColor(isVeryLast ? Color.TRANSPARENT : railColor);
        railCol.addView(line, new LinearLayout.LayoutParams(ui.dp(2), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams railLp = new LinearLayout.LayoutParams(
                ui.dp(22), ViewGroup.LayoutParams.MATCH_PARENT);
        railLp.rightMargin = ui.dp(10);
        row.addView(railCol, railLp);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.topMargin = ui.dp(4);
        cLp.bottomMargin = ui.dp(8);
        row.addView(cardView, cLp);

        return row;
    }

    /** Singola card luminosa per un modello movimentato, con pillole compatte dei delta (es. -1 +1, +10, -20). */
    private View buildModelCard(DayModelGroup grp) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        card.setBackground(ThemePalette.rippleRect(
                palette.surface, palette.ripple, palette.border, ui.dp(1), ui.dp(18)));
        card.setClickable(true);
        card.setFocusable(true);

        LinearLayout leftCol = new LinearLayout(host);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(0, 0, ui.dp(10), 0);

        TextView titleTv = new TextView(host);
        titleTv.setText(grp.displayTitle);
        titleTv.setTextSize(14);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(palette.textPrimary);
        leftCol.addView(titleTv);

        StringBuilder sub = new StringBuilder();
        if (!grp.colore.isEmpty()) sub.append(grp.colore);
        if (!grp.codice.isEmpty()) {
            if (sub.length() > 0) sub.append("  •  ");
            sub.append(grp.codice);
        }
        if (sub.length() > 0) {
            TextView subTv = new TextView(host);
            subTv.setText(sub.toString());
            subTv.setTextSize(11.5f);
            subTv.setTextColor(palette.textSecondary);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = ui.dp(2);
            leftCol.addView(subTv, sLp);
        }
        card.addView(leftCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Pillole delta aggregate a destra: uscite/vendite (-X) in VERDE, entrate/carichi (+Y) in ROSSO
        LinearLayout deltasRow = new LinearLayout(host);
        deltasRow.setOrientation(LinearLayout.HORIZONTAL);
        deltasRow.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);

        if (grp.totalNeg < 0) {
            deltasRow.addView(createDeltaPill(String.valueOf(grp.totalNeg), Color.parseColor("#16A34A")));
        }
        if (grp.totalPos > 0) {
            TextView posPill = createDeltaPill("+" + grp.totalPos, Color.parseColor("#DC2626"));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (deltasRow.getChildCount() > 0) pLp.leftMargin = ui.dp(6);
            deltasRow.addView(posPill, pLp);
        }
        card.addView(deltasRow);

        card.setOnClickListener(v -> showModelDetailDialog(grp));
        return card;
    }

    private TextView createDeltaPill(String text, int bgColor) {
        UiKit ui = host.ui();
        TextView pill = new TextView(host);
        pill.setText(text);
        pill.setTextSize(13);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setTextColor(Color.WHITE);
        pill.setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5));
        pill.setBackground(ThemePalette.roundedRect(bgColor, 0, 0, ui.dp(12)));
        return pill;
    }

    private View buildNoDiffCard() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11));
        card.setBackground(ThemePalette.roundedRect(palette.surface, palette.border, ui.dp(1), ui.dp(18)));

        TextView tv = new TextView(host);
        tv.setText("Nessuna differenza rilevata");
        tv.setTextSize(13);
        tv.setTextColor(palette.textSecondary);
        card.addView(tv);
        return card;
    }

    private void showModelDetailDialog(DayModelGroup grp) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        LinearLayout box = ui.createDialogContainer(grp.displayTitle);

        StringBuilder sb = new StringBuilder();
        if (!grp.colore.isEmpty() || !grp.codice.isEmpty()) {
            sb.append(grp.colore);
            if (!grp.colore.isEmpty() && !grp.codice.isEmpty()) sb.append(" • ");
            sb.append(grp.codice).append("\n\n");
        }
        int net = grp.totalPos + grp.totalNeg;
        String netStr = net > 0 ? ("+" + net) : String.valueOf(net);
        sb.append("Variazione netta del giorno: ").append(netStr).append("\n\n");
        for (int i = grp.detailLines.size() - 1; i >= 0; i--) {
            sb.append("• ").append(grp.detailLines.get(i)).append("\n");
        }

        TextView bodyTv = new TextView(host);
        bodyTv.setText(sb.toString().trim());
        bodyTv.setTextSize(13.5f);
        bodyTv.setLineSpacing(ui.dp(3), 1f);
        bodyTv.setTextColor(palette.textSecondary);
        box.addView(bodyTv);

        AlertDialog dialog = ui.showThemedDialog(box, true);
        Button okBtn = ui.createPrimaryButton("Chiudi");
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        okLp.topMargin = ui.dp(14);
        okBtn.setOnClickListener(v -> dialog.dismiss());
        box.addView(okBtn, okLp);
    }

    private boolean matchesItem(StockDbHelper.DiffChangeItem ch, String q) {
        return ch.nome.toLowerCase(Locale.ROOT).contains(q)
                || ch.codice.toLowerCase(Locale.ROOT).contains(q)
                || ch.colore.toLowerCase(Locale.ROOT).contains(q)
                || ch.memoria.toLowerCase(Locale.ROOT).contains(q);
    }

    private void showConfirmClearDialog() {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();
        LinearLayout box = ui.createDialogContainer("Svuota movimenti");

        TextView msg = new TextView(host);
        msg.setText("Vuoi eliminare definitivamente tutta la cronologia dei movimenti? Lo stock attuale e gli snapshot non verranno toccati.");
        msg.setTextColor(palette.textSecondary);
        msg.setTextSize(13.5f);
        box.addView(msg);

        AlertDialog dialog = ui.showThemedDialog(box, true);
        LinearLayout row = ui.createDialogButtonRow();
        Button cancelBtn = ui.createSecondaryButton("Annulla");
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        Button confirmBtn = ui.createPrimaryButton("Svuota");
        confirmBtn.setBackground(ThemePalette.roundedRect(palette.danger, 0, 0, ui.dp(18)));
        confirmBtn.setTextColor(Color.WHITE);
        confirmBtn.setOnClickListener(v -> {
            host.getDb().clearDiffHistory();
            dialog.dismiss();
            ui.toast("Movimenti svuotati");
            renderTimeline();
        });
        ui.addTwoButtons(row, cancelBtn, confirmBtn);
        box.addView(row);
    }
}
