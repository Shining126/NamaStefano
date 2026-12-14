package com.stefanneithor.app;

import android.view.View;
import android.widget.FrameLayout;

/**
 * Pagina dedicata agli Unit Test interni dell'app.
 * <p>
 * Attivabile esclusivamente quando la Modalità Debug è accesa tramite triplo tocco
 * sul titolo "Diamond Stock IA" nell'intestazione superiore. Al momento funge da pagina
 * vuota predisposta per le future suite di test.
 */
public class UnitTestTabController {

    private final MainActivity host;

    public UnitTestTabController(MainActivity host) {
        this.host = host;
    }

    /** Restituisce la vista vuota tematizzata pronta per ospitare i futuri Unit Test. */
    public View buildView() {
        FrameLayout emptyPage = new FrameLayout(host);
        emptyPage.setBackgroundColor(host.getPalette().bg);
        return emptyPage;
    }
}
