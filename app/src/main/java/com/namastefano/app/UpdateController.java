package com.namastefano.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/**
 * Controller UI per il ciclo di aggiornamento OTA dell'app, collegato a {@link AppUpdater}.
 * <p>
 * Gestisce il controllo asincrono di {@code version.json} (manuale o silenzioso all'avvio),
 * il dialog delle novità con storico versioni espandibile, la verifica del permesso
 * "Installa app sconosciute", la finestra di avanzamento download e i callback di {@link PackageInstaller}.
 */
public class UpdateController {

    private final MainActivity host;
    private boolean isCheckingUpdate = false;
    private String lastUpdateStatus = "";

    public UpdateController(MainActivity host) {
        this.host = host;
    }

    public boolean isCheckingUpdate() {
        return isCheckingUpdate;
    }

    public String getLastUpdateStatus() {
        return lastUpdateStatus;
    }

    /**
     * Avvia in background il controllo di nuove versioni sull'URL configurato.
     *
     * @param silent se {@code true} (controllo automatico all'avvio), non mostra toast né errori
     *               quando l'app è già aggiornata o offline; apre il dialog solo se c'è un update.
     */
    public void checkForAppUpdate(boolean silent) {
        String url = host.getPrefs().getUpdateUrl();
        if (url.isEmpty()) {
            if (!silent) host.ui().toast("Inserisci prima l'URL del file version.json.");
            return;
        }
        if (isCheckingUpdate) return;

        isCheckingUpdate = true;
        if (!silent) {
            lastUpdateStatus = "Controllo versione sul server...";
            if (host.isTabActive(MainActivity.TAB_SETTINGS)) host.renderActiveTab();
        }

        host.getExecutor().execute(() -> {
            try {
                AppUpdater.UpdateInfo info = AppUpdater.checkForUpdate(host, url);
                host.getMainHandler().post(() -> {
                    isCheckingUpdate = false;
                    if (info.updateAvailable) {
                        lastUpdateStatus = "Disponibile v" + info.versionName
                                + " (build " + info.versionCode + ")";
                        if (host.isTabActive(MainActivity.TAB_SETTINGS)) host.renderActiveTab();
                        showUpdateAvailableDialog(info);
                    } else {
                        lastUpdateStatus = "L'app è già aggiornata all'ultima versione (v"
                                + AppUpdater.getInstalledVersionName(host) + ").";
                        if (!silent) {
                            if (host.isTabActive(MainActivity.TAB_SETTINGS)) host.renderActiveTab();
                            host.ui().toast("App già aggiornata!");
                        }
                    }
                });
            } catch (Exception e) {
                AppLogger.e("UPDATE", "Errore controllo aggiornamenti", e);
                host.getMainHandler().post(() -> {
                    isCheckingUpdate = false;
                    if (!silent) {
                        lastUpdateStatus = "Errore controllo: " + e.getMessage();
                        if (host.isTabActive(MainActivity.TAB_SETTINGS)) host.renderActiveTab();
                        host.ui().toast("Errore aggiornamento: " + e.getMessage());
                    }
                });
            }
        });
    }

    /**
     * Mostra il dialog di aggiornamento disponibile con confronto versioni, changelog della nuova release
     * e sezione a fisarmonica "Vedi altro" per consultare le note delle versioni precedenti.
     */
    private void showUpdateAvailableDialog(AppUpdater.UpdateInfo info) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        LinearLayout box = ui.createDialogContainer("Aggiornamento disponibile");

        TextView verTv = new TextView(host);
        verTv.setText("Installata: v" + AppUpdater.getInstalledVersionName(host)
                + " (build " + AppUpdater.getInstalledVersionCode(host) + ")\n"
                + "Nuova: v" + info.versionName
                + " (build " + info.versionCode + ")");
        verTv.setTextColor(palette.textPrimary);
        verTv.setTextSize(14);
        box.addView(verTv);

        ScrollView scroll = new ScrollView(host);
        LinearLayout contentCol = new LinearLayout(host);
        contentCol.setOrientation(LinearLayout.VERTICAL);

        if (info.changelog != null && !info.changelog.trim().isEmpty()) {
            LinearLayout newVerBox = new LinearLayout(host);
            newVerBox.setOrientation(LinearLayout.VERTICAL);
            newVerBox.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
            newVerBox.setBackground(ThemePalette.roundedRect(
                    palette.surfaceAlt, palette.accent, ui.dp(1), ui.dp(10)));
            LinearLayout.LayoutParams nvLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nvLp.topMargin = ui.dp(10);

            TextView nvTitle = new TextView(host);
            nvTitle.setText("Novità versione v" + info.versionName);
            nvTitle.setTextSize(13);
            nvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            nvTitle.setTextColor(palette.accent);
            newVerBox.addView(nvTitle);

            TextView nvBody = new TextView(host);
            nvBody.setText(info.changelog.trim());
            nvBody.setTextColor(palette.textPrimary);
            nvBody.setTextSize(13);
            LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nbLp.topMargin = ui.dp(4);
            newVerBox.addView(nvBody, nbLp);

            contentCol.addView(newVerBox, nvLp);
        }

        if (info.history != null && !info.history.isEmpty()) {
            final LinearLayout historyListBox = new LinearLayout(host);
            historyListBox.setOrientation(LinearLayout.VERTICAL);
            historyListBox.setVisibility(View.GONE);
            LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlLp.topMargin = ui.dp(6);

            for (AppUpdater.HistoryEntry entry : info.history) {
                LinearLayout itemCard = new LinearLayout(host);
                itemCard.setOrientation(LinearLayout.VERTICAL);
                itemCard.setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9));
                itemCard.setBackground(ThemePalette.roundedRect(
                        palette.surfaceAlt, palette.border, ui.dp(1), ui.dp(10)));
                LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                icLp.topMargin = ui.dp(6);

                LinearLayout headerRow = new LinearLayout(host);
                headerRow.setOrientation(LinearLayout.HORIZONTAL);
                headerRow.setGravity(Gravity.CENTER_VERTICAL);

                TextView vLabel = new TextView(host);
                vLabel.setText("Versione " + entry.version);
                vLabel.setTextSize(13);
                vLabel.setTypeface(Typeface.DEFAULT_BOLD);
                vLabel.setTextColor(palette.textPrimary);
                headerRow.addView(vLabel, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView arrowTv = new TextView(host);
                arrowTv.setText("▸");
                arrowTv.setTextSize(14);
                arrowTv.setTextColor(palette.textSecondary);
                headerRow.addView(arrowTv);

                TextView notesTv = new TextView(host);
                notesTv.setText(entry.notes);
                notesTv.setTextSize(12);
                notesTv.setTextColor(palette.textSecondary);
                notesTv.setVisibility(View.GONE);
                LinearLayout.LayoutParams ntLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ntLp.topMargin = ui.dp(6);

                itemCard.addView(headerRow);
                itemCard.addView(notesTv, ntLp);

                itemCard.setOnClickListener(v -> {
                    boolean open = notesTv.getVisibility() == View.VISIBLE;
                    notesTv.setVisibility(open ? View.GONE : View.VISIBLE);
                    arrowTv.setText(open ? "▸" : "▾");
                });

                historyListBox.addView(itemCard, icLp);
            }

            TextView seeMoreToggle = new TextView(host);
            seeMoreToggle.setText("Vedi altro (versioni precedenti) ▾");
            seeMoreToggle.setTextSize(13);
            seeMoreToggle.setTypeface(Typeface.DEFAULT_BOLD);
            seeMoreToggle.setTextColor(palette.accent);
            seeMoreToggle.setPadding(ui.dp(4), ui.dp(12), ui.dp(4), ui.dp(4));
            seeMoreToggle.setOnClickListener(v -> {
                boolean shown = historyListBox.getVisibility() == View.VISIBLE;
                historyListBox.setVisibility(shown ? View.GONE : View.VISIBLE);
                seeMoreToggle.setText(shown
                        ? "Vedi altro (versioni precedenti) ▾"
                        : "Nascondi versioni precedenti ▴");
            });

            contentCol.addView(seeMoreToggle);
            contentCol.addView(historyListBox, hlLp);
        }

        scroll.addView(contentCol);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(290)));

        AlertDialog dialog = ui.showThemedDialog(box, true);

        LinearLayout btnRow = ui.createDialogButtonRow();
        Button laterBtn = ui.createSecondaryButton("Più tardi");
        laterBtn.setOnClickListener(v -> dialog.dismiss());

        Button updateBtn = ui.createPrimaryButton("Aggiorna ora");
        updateBtn.setOnClickListener(v -> {
            dialog.dismiss();
            startApkDownloadAndInstall(info);
        });

        ui.addTwoButtons(btnRow, laterBtn, updateBtn);
        box.addView(btnRow);
    }

    /**
     * Verifica su Android 8+ il permesso {@code REQUEST_INSTALL_PACKAGES} (rimandando alle impostazioni
     * di sistema se mancante) e, se concesso, mostra la progress bar e scarica/installa l'APK in background.
     */
    private void startApkDownloadAndInstall(AppUpdater.UpdateInfo info) {
        ThemePalette palette = host.getPalette();
        UiKit ui = host.ui();

        if (Build.VERSION.SDK_INT >= 26 && !host.getPackageManager().canRequestPackageInstalls()) {
            LinearLayout box = ui.createDialogContainer("Permesso installazione richiesto");
            TextView msg = new TextView(host);
            msg.setText("Per installare gli aggiornamenti dell'app, attiva 'Consenti da questa origine' nella schermata che si aprirà, poi torna qui e ripremi Aggiorna.");
            msg.setTextColor(palette.textSecondary);
            msg.setTextSize(14);
            box.addView(msg);

            AlertDialog permDialog = ui.showThemedDialog(box, true);
            LinearLayout btnRow = ui.createDialogButtonRow();
            Button cancelBtn = ui.createSecondaryButton("Annulla");
            cancelBtn.setOnClickListener(v -> permDialog.dismiss());

            Button openSettingsBtn = ui.createPrimaryButton("Apri permessi");
            openSettingsBtn.setOnClickListener(v -> {
                permDialog.dismiss();
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + host.getPackageName()));
                host.startActivity(i);
            });
            ui.addTwoButtons(btnRow, cancelBtn, openSettingsBtn);
            box.addView(btnRow);
            return;
        }

        LinearLayout box = ui.createDialogContainer("Download v" + info.versionName);
        TextView statusTv = new TextView(host);
        statusTv.setText("Connessione al server...");
        statusTv.setTextColor(palette.textSecondary);
        statusTv.setTextSize(13);
        box.addView(statusTv);

        ProgressBar pb = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        pb.setMax(100);
        pb.setProgressTintList(ColorStateList.valueOf(palette.accent));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = ui.dp(14);
        box.addView(pb, pbLp);

        AlertDialog progressDialog = ui.showThemedDialog(box, false);

        host.getExecutor().execute(() -> {
            try {
                AppUpdater.downloadAndInstall(host, info.apkUrl, info.apkSha256, (percent, downloaded, total) ->
                        host.getMainHandler().post(() -> {
                            if (percent >= 0) {
                                pb.setIndeterminate(false);
                                pb.setProgress(percent);
                                statusTv.setText(String.format(Locale.ITALY,
                                        "Scaricamento: %d%% (%.1f / %.1f MB)",
                                        percent, downloaded / (1024.0 * 1024.0), total / (1024.0 * 1024.0)));
                            } else {
                                pb.setIndeterminate(true);
                                statusTv.setText(String.format(Locale.ITALY,
                                        "Scaricamento: %.1f MB", downloaded / (1024.0 * 1024.0)));
                            }
                        }));
                host.getMainHandler().post(() -> {
                    progressDialog.dismiss();
                    ui.toast("Download completato: conferma l'installazione.");
                });
            } catch (Exception e) {
                AppLogger.e("UPDATE", "Errore download/installazione APK", e);
                host.getMainHandler().post(() -> {
                    progressDialog.dismiss();
                    ui.toast("Errore aggiornamento: " + e.getMessage());
                });
            }
        });
    }

    /**
     * Gestisce l'Intent di ritorno consegnato da {@link PackageInstaller} a {@link MainActivity#onNewIntent}:
     * in caso di {@code STATUS_PENDING_USER_ACTION} apre la schermata di conferma di sistema Android,
     * altrimenti notifica esito positivo o errore all'utente.
     */
    public void handleInstallCallback(Intent intent) {
        if (intent == null || !AppUpdater.ACTION_INSTALL_RESULT.equals(intent.getAction())) return;

        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmIntent;
            if (Build.VERSION.SDK_INT >= 33) {
                confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            } else {
                confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            }
            if (confirmIntent != null) {
                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                host.startActivity(confirmIntent);
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            host.ui().toast("Aggiornamento installato con successo!");
        } else if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            AppLogger.w("UPDATE", "Installazione fallita (" + status + "): " + msg);
            host.ui().toast("Installazione non riuscita: " + (msg != null ? msg : ("errore " + status)));
        }
    }
}