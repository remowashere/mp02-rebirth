package de.schlenstedt.mp02.helfer;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.WindowManager;
import de.schlenstedt.mp02.ui.Punkt;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Ersteinrichtung am Telefon, Schritt fuer Schritt und nur mit den Tasten: jeder Schritt oeffnet die Stelle, an der es
 * das schon gibt (Androids Einstellungen, Karte, Wetter, Kalender, Kontakte, Wecker, DAVx5, AnkiDroid), statt sie
 * nachzubauen. Punkt oeffnet, Zurueck oder „Spaeter“ ueberspringt; nach der Rueckkehr kommt der naechste Schritt.
 * Fehlt eine App, entfaellt ihr Schritt. Am Ende steht /sdcard/MP02/eingerichtet.txt: dann zeigt der Startbildschirm
 * die Ersteinrichtung nicht mehr von selbst. Ueber den eigenen Eintrag im Menue jederzeit erneut aufrufbar.
 */
public class Ersteinrichtung extends Activity {
    static final String P = "de.schlenstedt.mp02.";
    static final String DAVX5 = "at.bitfire.davdroid", ANKI = "com.ichi2.anki";
    // Reihenfolge = Liste setup_titel / setup_text in res/values*/strings.xml
    static final int ZEIT = 0, WLAN = 1, ZUHAUSE = 2, WETTER = 3, KALENDER = 4, ABGLEICH = 5, KURZWAHL = 6, WECKER = 7,
        ANKIWEB = 8, TASTEN = 9, FERTIG = 10, ANZAHL = 10;

    Punkt.Liste liste;
    int schritt = ZEIT;
    boolean gefragt; // Speicher-Erlaubnis hoechstens einmal erfragen
    int offen = -1; // Schritt, dessen Bildschirm gerade offen ist: bei der Rueckkehr geht es mit dem naechsten weiter

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Punkt.fenster(this);
        liste = new Punkt.Liste(this);
        setContentView(liste);
        if (b != null) { schritt = b.getInt("schritt", ZEIT); offen = b.getInt("offen", -1); }
        schritt = naechster(schritt);
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("schritt", schritt);
        b.putInt("offen", offen);
    }

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this);
        if (offen >= 0) { schritt = naechster(offen + 1); offen = -1; }
        fill(0);
    }

    /** Erster Schritt ab s, den es auf diesem Telefon gibt (fehlende Apps werden uebersprungen). */
    int naechster(int s) {
        while (s < FERTIG && ziel(s) == null && s != TASTEN) s++;
        return Math.min(s, FERTIG);
    }

    /** Was der Schritt oeffnet; null, wenn die App dafuer fehlt. */
    Intent ziel(int s) {
        switch (s) {
            case ZEIT: return new Intent().setClassName("com.android.settings", "com.android.settings.Settings$DatetimeDashboardActivity"); // Punkts Seite mit Weltkarte
            case WLAN: return new Intent(Settings.ACTION_WIFI_SETTINGS);
            case ZUHAUSE: { Intent i = app(P + "karte"); return i == null ? null : i.putExtra("zuhause", true); }
            case WETTER: return app(P + "wetter");
            case KALENDER: { Intent i = app(P + "kalender"); return i == null ? null : i.putExtra("einrichten", true); }
            case ABGLEICH: return app(DAVX5);
            case KURZWAHL: { Intent i = app(P + "kontakte"); return i == null ? null : i.putExtra("seite", "kurzwahl"); }
            case WECKER: return app(P + "wecker");
            case ANKIWEB: {
                if (app(ANKI) == null) return null;
                // Anmeldung bei AnkiWeb direkt; laesst AnkiDroid das nicht zu, oeffnet oeffnen() die App selbst
                return new Intent().setComponent(new ComponentName(ANKI, "com.ichi2.anki.MyAccount"));
            }
            default: return null;
        }
    }

    /**
     * Startbildschirm einer App, aber ohne „neue Aufgabe“: so landet sie mit ihren Extras frisch ueber diesem Schritt,
     * und Zurueck fuehrt hierher (eine schon offene App wuerde die Extras sonst nie sehen).
     */
    Intent app(String pkg) {
        try {
            Intent l = getPackageManager().getLaunchIntentForPackage(pkg);
            if (l == null || l.getComponent() == null) return null;
            if (!getPackageManager().getApplicationInfo(pkg, 0).enabled) return null;
            return new Intent(Intent.ACTION_MAIN).setComponent(l.getComponent());
        } catch (Exception e) { return null; }
    }

    void fill(int sel) {
        List<Punkt.Item> it = new ArrayList<>();
        String aus = getString(R.string.off);
        if (schritt == FERTIG) {
            boolean ok = merken();
            it.add(new Punkt.Item(getString(R.string.setup_done), getString(ok ? R.string.setup_done_sub : R.string.setup_done_not_saved), "fertig"));
        } else if (schritt == TASTEN) {
            String nr = getString(R.string.setup_step, ANZAHL, ANZAHL) + " · ";
            it.add(new Punkt.Item(getString(R.string.key_help), nr + (Punkt.hinweiseAn(this) ? getString(R.string.on) : aus), "hilfe"));
            it.add(new Punkt.Item(getString(R.string.colors), nr + getResources().getStringArray(R.array.farbe_namen)[Farbe.modus(this)], "farbe"));
            it.add(new Punkt.Item(getString(R.string.setup_next), null, "weiter"));
        } else {
            it.add(new Punkt.Item(getResources().getStringArray(R.array.setup_titel)[schritt],
                getString(R.string.setup_step, schritt + 1, ANZAHL) + " · " + getResources().getStringArray(R.array.setup_text)[schritt], "los"));
            it.add(new Punkt.Item(getString(R.string.setup_later), null, "weiter"));
        }
        liste.set(it, Math.max(0, Math.min(sel, it.size() - 1)));
        liste.hint = schritt == FERTIG ? "" : getString(R.string.setup_hint); // Tastenhinweis (nur mit Tastenhilfe)
        liste.invalidate();
    }

    void weiter() {
        schritt = naechster(schritt + 1);
        fill(0);
    }

    void oeffnen() {
        Intent i = ziel(schritt);
        if (i == null) { weiter(); return; }
        try {
            startActivity(i);
            offen = schritt;
        } catch (Exception e) {
            Intent l = schritt == ANKIWEB ? app(ANKI) : null; // AnkiDroid ohne erreichbare Anmeldung: die App selbst
            try {
                if (l == null) throw e;
                startActivity(l);
                offen = schritt;
            } catch (Exception e2) { liste.status(getString(R.string.setup_cannot_open)); }
        }
    }

    /** /sdcard/MP02/eingerichtet.txt schreiben; ohne Speicher-Erlaubnis erst fragen (dann erneut, s. unten). */
    boolean merken() {
        if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            if (!gefragt) { gefragt = true; requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1); }
            return false;
        }
        try {
            File dir = new File(Environment.getExternalStorageDirectory(), "MP02");
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            try (FileOutputStream o = new FileOutputStream(new File(dir, "eingerichtet.txt"))) {
                o.write((new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).format(new java.util.Date()) + "\n").getBytes("UTF-8"));
            }
            return true;
        } catch (Exception e) { return false; }
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { if (schritt == FERTIG) fill(0); }

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP: liste.move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: liste.move(1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: {
                Punkt.Item it = liste.current();
                if (it == null) return true;
                String k = (String) it.tag;
                if (k.equals("fertig")) { finish(); return true; }
                if (k.equals("weiter")) { weiter(); return true; }
                if (k.equals("los")) { oeffnen(); return true; }
                if (k.equals("hilfe")) {
                    try { Settings.Global.putInt(getContentResolver(), Punkt.HINWEISE, Punkt.hinweiseAn(this) ? 0 : 1); }
                    catch (SecurityException se) { liste.status(getString(R.string.no_permission)); }
                } else if (k.equals("farbe")) {
                    if (Farbe.setze(this, (Farbe.modus(this) + 1) % 3)) Punkt.fenster(this);
                    else liste.status(getString(R.string.no_permission));
                }
                fill(liste.selected());
                return true;
            }
            case KeyEvent.KEYCODE_BACK:
                if (schritt == FERTIG) return super.onKeyDown(c, e);
                weiter(); // Zurueck = spaeter
                return true;
            default: return super.onKeyDown(c, e);
        }
    }
}
