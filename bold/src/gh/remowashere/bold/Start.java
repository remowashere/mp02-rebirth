package gh.remowashere.bold;

import android.app.Activity;
import android.app.AlarmManager;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.telephony.PhoneStateListener;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import de.schlenstedt.mp02.ui.Punkt;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Basis von Bold: Kopie von Rebirths Start (start/), erweitert um App-Raster und Erweiterungspunkte; Bold.java baut darauf auf.
 * Startbildschirm nach dem Vorbild des Punkt-Launchers (com.android.launcher3 / SimLauncher), gleich aufgebaut:
 *  Ruhe     grosse Uhr (77 px, x 5), rechts Wochentag und Datum (x 225), darunter ab y 134 bis zu drei
 *           Zeilen in 24 px: Benachrichtigungen, Netzproblem, Akku (nur wenn laedt oder knapp).
 *  Punkt    Hauptmenue (Punkt.Liste wie LvListView), hoch = Statusmenue (StatusMenu), runter = Benachrichtigungen.
 *  Tasten   Ziffern, * und # waehlen, lang 0 = "+", lang 1 = Mailbox, lang 2-9 = Kurzwahl (shortcut_N aus Punkts
 *           Einstellungen), Annehmen = Anrufliste, Zurueck im Gespraech = zurueck zum Anruf.
 * Besser als das Original: kein Beschleunigungssensor (das Original lief dauernd mit ~100 Hz fuer
 * Umdrehen-zum-Stummschalten), keine Dauer-Dienste; gezeichnet wird nur zur vollen Minute (TIME_TICK)
 * und bei echten Aenderungen, und nur bei eingeschaltetem Bildschirm. Eigene Apps vor Punkts Apps.
 */
public class Start extends Activity {
    static final int RUHE = 0, MENUE = 1, STATUS = 2, MELDUNGEN = 3, BEARBEITEN = 4, MEHR = 5, LADE = 6;
    static final String TELEFON = "de.schlenstedt.mp02.telefon", NACHRICHTEN = "de.schlenstedt.mp02.nachrichten",
        KONTAKTE = "de.schlenstedt.mp02.kontakte", WECKER = "de.schlenstedt.mp02.wecker",
        NOTIZEN = "de.schlenstedt.mp02.notizen", HELFER = "de.schlenstedt.mp02.helfer", SETTINGS = "com.android.settings";

    /** Menue: Name und Paket(e); das erste installierte und eingeschaltete gewinnt (eigene App vor Punkts).
     *  Angezeigt wird der Name aus R.array.app_names (gleiche Reihenfolge); der deutsche Name hier ist nur Rueckfall. */
    static final String[][] APPS = {
        {"Telefon", TELEFON, "com.android.dialer"},
        {"Nachrichten", NACHRICHTEN, "com.android.mms"},
        {"Kontakte", KONTAKTE, "com.android.contacts"},
        {"Wecker", WECKER, "com.android.deskclock"},
        {"Notizen", NOTIZEN, "com.android.simnote"},
        {"Kalender", "de.schlenstedt.mp02.kalender", "ch.punkt.mp02.calendar"},
        {"Karten", "de.schlenstedt.mp02.karte"},
        {"Wetter", "de.schlenstedt.mp02.wetter"},
        {"Hören", "de.schlenstedt.mp02.hoeren"},
        {"Listen", "de.schlenstedt.mp02.listen"},
        {"Diktat", "de.schlenstedt.mp02.diktat"},
        {"Fokus", "de.schlenstedt.mp02.fokus"},
        {"Anki", "de.schlenstedt.mp02.karten"},
        {"Tickets", "de.schlenstedt.mp02.tickets"},
        {"Codes", "de.schlenstedt.mp02.codes"},
        {"Claude", "de.schlenstedt.mp02.frage"},
        {"Einstellungen", HELFER, SETTINGS}
    };

    int ansicht = RUHE;
    Uhr uhr; Kopf kopf; Punkt.Liste liste;
    SharedPreferences prefs;
    TelephonyManager tm;
    final Handler h = new Handler();
    int akku = -1, signal = -1, dienst = -1, menueSel;
    boolean laedt, voll, usb, aus, lang;
    int verpassteAnrufe, ungeleseneSms;
    String meldung; long meldungSeit;

    // ---------- Ereignisse (nur solange sichtbar registriert) ----------

    final BroadcastReceiver takt = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (a == null) return;
            switch (a) {
                case Intent.ACTION_SCREEN_OFF: aus = true; if (ansicht != RUHE) zeige(RUHE); return;
                case Intent.ACTION_SCREEN_ON: aus = false; zaehlen(); break;
                case Intent.ACTION_TIME_TICK: case Intent.ACTION_TIME_CHANGED: case Intent.ACTION_TIMEZONE_CHANGED:
                    neuZeichnen(); return;
                case Intent.ACTION_BATTERY_CHANGED: {
                    int l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                    int p = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                    boolean v = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_FULL;
                    if (l == akku && (p != 0) == laedt && v == voll && (p == BatteryManager.BATTERY_PLUGGED_USB) == usb) return; // nur Spannung o. ae.
                    akku = l; laedt = p != 0; voll = v; usb = p == BatteryManager.BATTERY_PLUGGED_USB;
                    break;
                }
            }
            if (ansicht == STATUS) status(false); else neuZeichnen();
        }
    };

    final Runnable nachzaehlen = new Runnable() {
        @Override public void run() { zaehlen(); }
    };
    final ContentObserver beobachter = new ContentObserver(h) {
        @Override public void onChange(boolean selbst) { h.removeCallbacks(nachzaehlen); h.postDelayed(nachzaehlen, 800); }
    };
    final Runnable menueZaehler = () -> { if (ansicht == MENUE) { menueSel = liste.selected(); menue(); } else if (ansicht == LADE) ladeAufbauen(); };
    final Runnable statusNeu = new Runnable() { @Override public void run() { if (ansicht == STATUS) status(false); } };

    final PhoneStateListener funk = new PhoneStateListener() {
        @Override public void onServiceStateChanged(ServiceState s) {
            int d = s == null ? -1 : s.getState();
            if (d == dienst) return;
            dienst = d;
            if (ansicht == STATUS) status(false); else neuZeichnen();
        }
        @Override public void onSignalStrengthsChanged(SignalStrength s) {
            int l = s == null ? -1 : s.getLevel();
            if (l == signal) return;
            signal = l;
            if (ansicht == STATUS) status(false);
        }
    };

    /** Dienststatus immer (selten), Signalstaerke nur im Statusmenue. */
    void funkHoeren(boolean an) {
        int was = !an ? PhoneStateListener.LISTEN_NONE
            : PhoneStateListener.LISTEN_SERVICE_STATE | (ansicht == STATUS ? PhoneStateListener.LISTEN_SIGNAL_STRENGTHS : 0);
        try { tm.listen(funk, was); } catch (Exception ignored) { }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        menu = new Menue(this);
        registerReceiver(zaehlerEmpfang, new IntentFilter(Zaehler.AKTION));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Punkt.fenster(this);
        prefs = getSharedPreferences("start", MODE_PRIVATE);
        tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
        uhr = new Uhr(this);
        liste = new Punkt.Liste(this);
        kopf = new Kopf(this);
        lade = new Raster(this);
        root = new FrameLayout(this);
        root.addView(uhr);
        root.addView(liste);
        root.addView(kopf);
        root.addView(lade);
        setContentView(root);
        zeige(RUHE);
        // Ohne diese Rechte blieben Zaehler (verpasste Anrufe, neue SMS) und Kurzwahl still leer. Die Einrichtung vergibt sie;
        // falls nicht, genau einmal fragen (nicht bei jedem Start – der Startbildschirm darf nie in einer Abfrage haengen).
        if (!prefs.getBoolean("rechteGefragt", false)) {
            List<String> fehlt = new ArrayList<>();
            for (String r : new String[]{android.Manifest.permission.READ_CALL_LOG, android.Manifest.permission.READ_SMS,
                    android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.CALL_PHONE, android.Manifest.permission.READ_PHONE_STATE})
                if (checkSelfPermission(r) != PackageManager.PERMISSION_GRANTED) fehlt.add(r);
            prefs.edit().putBoolean("rechteGefragt", true).apply();
            if (!fehlt.isEmpty()) try { requestPermissions(fehlt.toArray(new String[0]), 1); fragt = true; } catch (Exception ignored) { }
        }
        if (!fragt) ersteinrichtung(); // sonst nach der Abfrage (nie zwei Fenster uebereinander)
    }

    boolean fragt;

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { zaehlen(); ersteinrichtung(); }

    /**
     * Ersteinrichtung am Telefon (App Helfer): genau einmal von selbst zeigen, solange /sdcard/MP02/eingerichtet.txt fehlt.
     * Die Datei schreibt die Ersteinrichtung am Ende; spaeter jederzeit ueber den eigenen Eintrag im Menue erreichbar.
     */
    void ersteinrichtung() {
        if (prefs.getBoolean("einrichtungGezeigt", false)) return;
        prefs.edit().putBoolean("einrichtungGezeigt", true).apply();
        try {
            if (new java.io.File(new java.io.File(android.os.Environment.getExternalStorageDirectory(), "MP02"), "eingerichtet.txt").exists()) return;
        } catch (Exception ignored) { }
        try {
            startActivity(new Intent().setClassName("de.schlenstedt.mp02.helfer", "de.schlenstedt.mp02.helfer.Ersteinrichtung")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { } // Helfer fehlt: Startbildschirm laeuft wie immer
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(zaehlerEmpfang); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this);
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        for (String a : new String[]{Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_BATTERY_CHANGED,
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_AIRPLANE_MODE_CHANGED,
                AudioManager.RINGER_MODE_CHANGED_ACTION, WifiManager.WIFI_STATE_CHANGED_ACTION,
                BluetoothAdapter.ACTION_STATE_CHANGED, "android.net.wifi.WIFI_AP_STATE_CHANGED"})
            f.addAction(a);
        registerReceiver(takt, f);
        try { getContentResolver().registerContentObserver(CallLog.Calls.CONTENT_URI, true, beobachter); } catch (Exception ignored) { }
        try { getContentResolver().registerContentObserver(Uri.parse("content://sms"), true, beobachter); } catch (Exception ignored) { }
        aus = !((PowerManager) getSystemService(POWER_SERVICE)).isInteractive();
        dienst = -1;
        funkHoeren(true);
        zaehlen();
        Zaehler.beiAenderung = () -> h.post(menueZaehler);
        if (ansicht == LADE) ladeAufbauen(); else if (ansicht == MENUE) menue(); else if (ansicht == STATUS) status(false); else if (ansicht == MELDUNGEN) meldungen();
        uhr.invalidate();
    }

    @Override protected void onPause() {
        super.onPause();
        unregisterReceiver(takt);
        getContentResolver().unregisterContentObserver(beobachter);
        funkHoeren(false);
        Zaehler.beiAenderung = null;
        h.removeCallbacksAndMessages(null);
    }

    /** Home-Taste: zurueck zur Uhr, Menue beim naechsten Mal wieder oben (wie das Original). */
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); menueSel = 0; zeige(RUHE); }

    void zeige(int a) {
        if (a == MENUE && imRaster()) a = LADE;
        ansicht = a;
        uhr.setVisibility(a == RUHE ? View.VISIBLE : View.GONE);
        liste.setVisibility(a == RUHE || a == LADE ? View.GONE : View.VISIBLE);
        lade.setVisibility(a == LADE ? View.VISIBLE : View.GONE);
        if (a == LADE) { if (!rasterBehalten) { lade.fokus = 0; lade.modus = Raster.GITTER; } rasterBehalten = false; ladeAufbauen(); lade.requestFocus(); }
        kopf.setVisibility(a == MELDUNGEN ? View.VISIBLE : View.GONE);
        liste.hint = "";
        liste.status("");
        if (a == MENUE) menue();
        else if (a == STATUS) status(true);
        else if (a == MELDUNGEN) meldungen();
        if (!isFinishing()) funkHoeren(true);
        (a == RUHE ? uhr : liste).requestFocus();
    }

    void neuZeichnen() {
        if (aus) return;
        if (ansicht == RUHE) uhr.invalidate(); else if (ansicht == MELDUNGEN) kopf.invalidate();
    }

    /** Kurze Rueckmeldung (wie die Toasts des Originals), im Ruhebildschirm als oberste Zeile. */
    void hinweis(String s) {
        if (ansicht == RUHE) {
            meldung = s; meldungSeit = SystemClock.uptimeMillis();
            uhr.invalidate();
            h.postDelayed(new Runnable() { @Override public void run() { uhr.invalidate(); } }, 3100);
        } else liste.status(s); // immer sichtbar, auch ohne Tastenhilfe
    }

    // ---------- Hauptmenue ----------

    String paket(String[] app) {
        PackageManager pm = getPackageManager();
        for (int i = 1; i < app.length; i++) {
            try { if (pm.getApplicationInfo(app[i], 0).enabled && pm.getLaunchIntentForPackage(app[i]) != null) return app[i]; }
            catch (PackageManager.NameNotFoundException ignored) { }
        }
        return null;
    }

    Menue menu;
    Raster lade;
    FrameLayout root;
    final Zaehler zaehlerEmpfang = new Zaehler();
    List<Menue.Eintrag> imMenue = new ArrayList<>();
    List<Menue.Eintrag> basis = new ArrayList<>();
    Set<String> bekannt = new HashSet<>();
    Menue.Eintrag bearbeitet; // Eintrag, auf dem Punkt lang gedrueckt wurde (null = "Mehr Apps")

    /** Feste Liste (eigene App vor Punkts) plus eigene Rebirth-Apps; Reihenfolge, Favoriten und Ausgeblendetes
     *  stellt man auf dem Telefon ein (Punkt lang). Uebrige Apps stehen unter "Mehr Apps". */
    void menue() {
        basisLaden();
        imMenue = menu.eintraege(basis, bekannt);
        List<Punkt.Item> it = new ArrayList<>();
        for (Menue.Eintrag e : imMenue) {
            Punkt.Item x = new Punkt.Item((e.ziffer > 0 ? e.ziffer + "  " : "") + e.name, null, e);
            int z = zaehler(e.paket);
            if (z > 0) x.rechts = z > 99 ? "99+" : String.valueOf(z);
            it.add(x);
        }
        it.add(new Punkt.Item(getString(R.string.more_apps), null, "mehr"));
        liste.set(it, menueSel);
    }

    void basisLaden() {
        List<Menue.Eintrag> basis = new ArrayList<>();
        Set<String> bekannt = new HashSet<>();
        bekannt.add(getPackageName());
        String[] namen = getResources().getStringArray(R.array.app_names);
        for (int j = 0; j < APPS.length; j++) {
            String[] a = APPS[j];
            for (int i = 1; i < a.length; i++) bekannt.add(a[i]); // ersetzte Punkt-Apps nicht doppelt zeigen
            String p = paket(a);
            if (p != null) basis.add(new Menue.Eintrag(p, j < namen.length ? namen[j] : a[0], getPackageManager().getLaunchIntentForPackage(p)));
        }
        this.basis = basis; this.bekannt = bekannt;
    }

    String[] ansichtNamen() {
        return new String[]{getString(R.string.layout_favourites), getString(R.string.layout_numbered),
            getString(R.string.layout_usage), getString(R.string.layout_drawer)};
    }

    // ---------- Erweiterungspunkte (Bold.java ueberschreibt sie) ----------

    /** Immer das App-Raster statt der Listen-Ansichten. */
    boolean rasterImmer() { return false; }
    boolean imRaster() { return rasterImmer() || menu.ansicht() == Menue.LADE; }
    /** Eigener Ruhebildschirm; false = der von Start. */
    boolean ruheZeichnen(Canvas c, View v) { return false; }
    /** Zusaetzliche Zeilen im Statusmenue und ihr Schalten (true = erledigt). */
    void statusExtra(List<Punkt.Item> it) { }
    boolean statusSchalten(String k) { return false; }
    /** Im Hintergrund-Thread von zaehlen(): weitere Daten fuer den Ruhebildschirm. */
    void nebenbeiZaehlen(Context c) { }

    // ---------- App-Raster (Ansicht LADE) ----------

    boolean rasterBehalten; // beim naechsten zeige(LADE) den Fokus behalten
    List<String> rasterFav = new ArrayList<>();
    final List<Raster.K> rasterAlle = new ArrayList<>();

    void ladeAufbauen() {
        basisLaden();
        List<Menue.Eintrag> reihe = menu.reihe(basis, bekannt);
        imMenue = reihe;
        rasterFav = menu.rasterFav(reihe);
        java.util.Map<String, Menue.Eintrag> m = new java.util.HashMap<>();
        for (Menue.Eintrag e : reihe) m.put(e.paket, e);
        List<Raster.K> l = new ArrayList<>();
        rasterAlle.clear();
        for (String p : menu.plaetze(reihe)) {
            Menue.Eintrag e = m.get(p);
            Raster.K k = e == null ? null : new Raster.K(e, e.name, zaehler(e.paket), rasterFav.contains(e.paket));
            l.add(k);
            if (k != null) rasterAlle.add(k);
        }
        lade.titel = getString(R.string.grid_title);
        lade.versteckt = menu.mehr(reihe).size();
        lade.texte = new String[]{getString(R.string.opt_title), getString(R.string.opt_fav_add), getString(R.string.opt_move),
            getString(R.string.opt_hide), getString(R.string.move_title), getString(R.string.move_place), getString(R.string.opt_fav_remove),
            getString(R.string.opt_info), getString(R.string.index_title), getString(R.string.grid_empty), getString(R.string.index_right),
            getString(R.string.index_apps), getString(R.string.index_hidden), getString(R.string.search_title), getString(R.string.search_hint),
            getString(R.string.search_none), getString(R.string.search_keys)};
        lade.set(l);
        if (lade.modus == Raster.SUCHE) lade.suchen(rasterAlle);
    }

    /** Fokus auf die App p legen (nach Umsortieren). */
    void rasterZu(String p) {
        for (int i = 0; i < lade.plaetze.size(); i++) { Raster.K k = lade.plaetze.get(i); if (k != null && k.e.paket.equals(p)) { lade.fokus = i; break; } }
        lade.invalidate();
    }

    /** Favorit an/aus (* oder Optionen 1). */
    void rasterFavorit(Raster.K k) {
        if (k == null) return;
        List<String> f = new ArrayList<>(rasterFav);
        boolean war = f.remove(k.e.paket);
        if (!war) f.add(k.e.paket);
        menu.rasterFavSetzen(f);
        ladeAufbauen();
        rasterZu(k.e.paket);
        lade.melde(getString(war ? R.string.grid_unfav : R.string.grid_fav, k.name));
    }

    /** Verschieben bestaetigen: Platz tauschen (nie ueberschreiben). */
    void rasterAblegen() {
        List<String> s = new ArrayList<>();
        for (Raster.K k : lade.plaetze) s.add(k == null ? "" : k.e.paket);
        int von = lade.fokus, nach = lade.ziel;
        while (s.size() <= nach) s.add("");
        String a = s.get(von);
        s.set(von, s.get(nach));
        s.set(nach, a);
        menu.plaetzeSetzen(s);
        lade.modus = Raster.GITTER;
        ladeAufbauen();
        rasterZu(a);
        Raster.K k = lade.aktuell();
        if (k != null) lade.melde(getString(R.string.moved, k.name, Raster.zwei(lade.seite() + 1), lade.fokus % Raster.PRO_SEITE + 1));
    }

    void rasterVerstecken(Raster.K k) {
        menu.verstecken(k.e.paket);
        int alt = lade.fokus;
        lade.modus = Raster.GITTER;
        ladeAufbauen();
        int i = lade.besetzt(Math.min(alt, lade.plaetze.size() - 1), 1);
        if (i >= 0) lade.fokus = i;
        lade.melde(getString(R.string.drawer_hidden, k.name));
    }

    void appInfo(Raster.K k) {
        oeffne(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", k.e.paket, null)));
    }

    void ladeOeffnen(Raster.K k) {
        if (k == null) return;
        oeffneEintrag(k.e);
    }

    /**
     * Tasten der App-Lade. Einmal-Aktionen (oeffnen, Ziffern) wirken beim Loslassen und nur ohne Wiederholung,
     * damit ein gehaltener Knopf nichts doppelt startet; nur ▲/▼ wiederholen.
     */
    boolean ladeTaste(int c, KeyEvent e, int art) { // art: 0 = runter, 1 = lang, 2 = hoch
        boolean ok = punkt(c);
        char z = ziffer(c);
        if (art == 0) {
            if (e.getRepeatCount() == 0) lang = false;
            switch (c) {
                case KeyEvent.KEYCODE_DPAD_UP: lade.bewegen(-1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: lade.bewegen(1); return true;
                case KeyEvent.KEYCODE_BACK:
                    if (e.getRepeatCount() > 0) return true;
                    switch (lade.modus) {
                        case Raster.SUCHE:
                            if (!lade.suche.isEmpty()) { lade.suche = lade.suche.substring(0, lade.suche.length() - 1); lade.suchen(rasterAlle); return true; }
                            lade.modus = Raster.GITTER; lade.invalidate(); return true;
                        case Raster.OPTIONEN: case Raster.VERSCHIEBEN: case Raster.INDEX:
                            lade.modus = Raster.GITTER; lade.invalidate(); return true;
                    }
                    zeige(RUHE); return true;
            }
            if (e.getRepeatCount() == 0) e.startTracking();
            return true;
        }
        if (art == 1) { lang = true; return true; }
        boolean kurz = e.isTracking() && !e.isCanceled() && !lang;
        if (!kurz) return true;
        switch (lade.modus) {
            case Raster.OPTIONEN: {
                int wahl = ok ? lade.optFokus : z >= '1' && z <= '4' ? z - '1' : -1;
                Raster.K k = lade.aktuell();
                if (wahl < 0 || k == null) return true;
                if (wahl == 0) { lade.modus = Raster.GITTER; rasterFavorit(k); }
                else if (wahl == 1) { lade.modus = Raster.VERSCHIEBEN; lade.ziel = lade.fokus; lade.invalidate(); }
                else if (wahl == 2) rasterVerstecken(k);
                else { lade.modus = Raster.GITTER; lade.invalidate(); appInfo(k); }
                return true;
            }
            case Raster.VERSCHIEBEN:
                if (ok) rasterAblegen();
                else if (z == '7') lade.blaettern(-1);
                else if (z == '9') lade.blaettern(1);
                else if (z >= '1' && z <= '6') { lade.ziel = lade.seite() * Raster.PRO_SEITE + (z - '1'); lade.invalidate(); }
                return true;
            case Raster.INDEX:
                if (z == '7') lade.blaettern(-1);
                else if (z == '9') lade.blaettern(1);
                else if (ok || (z >= '1' && z <= '6')) {
                    int i = ok ? lade.indexFokus : (lade.indexFokus / 4) * 4 + (z - '1');
                    if (z >= '5') return true; // vier Kacheln je Indexseite
                    if (i < lade.seiten()) { lade.modus = Raster.GITTER; lade.fokus = Math.max(0, lade.besetzt(i * Raster.PRO_SEITE, 1)); lade.invalidate(); }
                    else if (i == lade.seiten()) { lade.modus = Raster.GITTER; menueSel = 0; ansicht = MEHR; lade.setVisibility(View.GONE); liste.setVisibility(View.VISIBLE); mehrApps(); }
                }
                return true;
            case Raster.SUCHE:
                if (ok) { Raster.K k = lade.trefferAktuell(); if (k != null) { lade.modus = Raster.GITTER; ladeOeffnen(k); } }
                else if (z >= '2' && z <= '9') { lade.suche += z; lade.suchen(rasterAlle); }
                return true;
        }
        if (ok) ladeOeffnen(lade.aktuell());
        else if (z >= '1' && z <= '6') { Raster.K k = lade.kachel(z - '1'); if (k != null) ladeOeffnen(k); }
        else if (z == '7') lade.blaettern(-1);
        else if (z == '9') lade.blaettern(1);
        else if (z == '8') { lade.modus = Raster.SUCHE; lade.suche = ""; lade.suchen(rasterAlle); }
        else if (z == '0') { lade.modus = Raster.INDEX; lade.indexFokus = lade.seite(); lade.invalidate(); }
        else if (c == KeyEvent.KEYCODE_STAR) rasterFavorit(lade.aktuell());
        else if (c == KeyEvent.KEYCODE_POUND && lade.aktuell() != null) { lade.modus = Raster.OPTIONEN; lade.optFokus = 0; lade.invalidate(); }
        return true;
    }

    /** Zaehler fuer das Menue: Telefon = verpasste Anrufe, Nachrichten = ungelesene SMS, sonst offene Benachrichtigungen. */
    int zaehler(String p) {
        if (p.equals(TELEFON) || p.equals("com.android.dialer")) return verpassteAnrufe;
        if (p.equals(NACHRICHTEN) || p.equals("com.android.mms")) return ungeleseneSms;
        return Zaehler.stand(this, p);
    }

    void oeffneEintrag(Menue.Eintrag e) {
        menu.geoeffnet(e.paket);
        oeffne(e.intent);
    }

    /** Punkt lang auf einem Menue-Eintrag: was man damit tun kann. */
    void bearbeiten(Menue.Eintrag e) {
        bearbeitet = e;
        ansicht = BEARBEITEN;
        int a = menu.ansicht();
        List<Punkt.Item> it = new ArrayList<>();
        if (e != null) {
            if (a == Menue.FAVORITEN) for (int i = 1; i <= 3; i++)
                it.add(new Punkt.Item(getString(R.string.as_favourite, i), null, "fav" + i));
            if (a != Menue.GEBRAUCH) {
                it.add(new Punkt.Item(getString(R.string.move_up), null, "hoch"));
                it.add(new Punkt.Item(getString(R.string.move_down), null, "runter"));
            }
            it.add(new Punkt.Item(getString(R.string.hide), null, "weg"));
        }
        String[] n = ansichtNamen();
        it.add(new Punkt.Item(getString(R.string.layout, n[a]), getString(R.string.layout_next, n[(a + 1) % Menue.ANSICHTEN]), "ansicht"));
        liste.hint = "";
        liste.set(it, 0);
    }

    void bearbeitenWahl(String t) {
        Menue.Eintrag e = bearbeitet;
        String p = e == null ? null : e.paket;
        switch (t) {
            case "fav1": case "fav2": case "fav3": {
                String[] jetzt = {"", "", ""};
                for (Menue.Eintrag x : imMenue) if (x.ziffer >= 1 && x.ziffer <= 3) jetzt[x.ziffer - 1] = x.paket;
                menu.favorit(t.charAt(3) - '1', p, jetzt);
                break;
            }
            case "hoch": case "runter": {
                menu.schieben(reihe(), p, t.equals("hoch") ? -1 : 1);
                break;
            }
            case "weg": menu.verstecken(p); hinweisNachher = getString(R.string.hidden); break;
            case "ansicht":
                menu.ansicht((menu.ansicht() + 1) % Menue.ANSICHTEN); menueSel = 0;
                if (menu.ansicht() == Menue.LADE) { zeige(LADE); lade.melde(getString(R.string.layout, ansichtNamen()[Menue.LADE])); return; }
                if (ansicht == BEARBEITEN && lade.getVisibility() == View.GONE) { zeige(MENUE); return; }
                break;
        }
        ansicht = MENUE;
        menue();
        if (p != null && !t.equals("weg") && !t.equals("ansicht"))
            for (int i = 0; i < imMenue.size(); i++) if (imMenue.get(i).paket.equals(p)) { menueSel = i; liste.set(liste.items(), i); }
        if (hinweisNachher != null) { liste.status(hinweisNachher); hinweisNachher = null; }
    }
    String hinweisNachher;

    /** Die eigene Reihenfolge, wie sie gerade gilt (unabhaengig von der Ansicht). */
    List<Menue.Eintrag> reihe() { return menu.reihe(basis, bekannt); }

    void mehrApps() {
        ansicht = MEHR;
        List<Punkt.Item> it = new ArrayList<>();
        for (Menue.Eintrag e : menu.mehr(imMenue)) it.add(new Punkt.Item(e.name, null, e));
        if (!rasterImmer()) {
            int a = menu.ansicht();
            String[] n = ansichtNamen();
            it.add(new Punkt.Item(getString(R.string.layout, n[a]), getString(R.string.layout_next, n[(a + 1) % Menue.ANSICHTEN]), "ansicht"));
        }
        liste.hint = getString(R.string.more_apps_hint);
        liste.set(it, 0);
    }

    // ---------- Statusmenue (StatusMenu des Originals) ----------

    /** Reihenfolge wie im Original: [USB] [Tethering] Netzwerk, Batterie, Lautlos, Flugzeugmodus, Bluetooth; neu: Wi-Fi, Helfer. */
    void status(boolean anfang) {
        final String AN = getString(R.string.turn_on), AUS = getString(R.string.turn_off);
        List<Punkt.Item> it = new ArrayList<>();
        if (usb) it.add(new Punkt.Item(getString(R.string.usb_connection), getString(usbSync() ? R.string.sync_mode : R.string.charge_only), "usb"));
        if (tetheringErlaubt()) {
            boolean t = hotspot();
            it.add(new Punkt.Item(getString(t ? R.string.tethering_on : R.string.tethering_off), t ? AUS : AN, "tether"));
        }
        it.add(new Punkt.Item(getString(R.string.network_percent, flugmodus() ? 0 : Math.max(0, signal) * 25), netzTipp(), "netz"));
        int a = akku >= 0 ? akku : ((BatteryManager) getSystemService(BATTERY_SERVICE)).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        it.add(new Punkt.Item(getString(R.string.battery_is, a), getString(voll ? R.string.full : laedt ? R.string.charging : R.string.not_charging), "akku"));
        boolean still = ((AudioManager) getSystemService(AUDIO_SERVICE)).getRingerMode() != AudioManager.RINGER_MODE_NORMAL;
        it.add(new Punkt.Item(getString(still ? R.string.silent_on : R.string.silent_off), still ? AUS : AN, "lautlos"));
        boolean flug = flugmodus();
        it.add(new Punkt.Item(getString(flug ? R.string.airplane_on : R.string.airplane_off), flug ? AUS : AN, "flug"));
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt != null) {
            boolean b = bt.isEnabled();
            it.add(new Punkt.Item(getString(b ? R.string.bluetooth_on : R.string.bluetooth_off), b ? AUS : AN, "bt"));
        }
        WifiManager wm = wifi();
        if (wm != null) {
            boolean w = wm.isWifiEnabled();
            it.add(new Punkt.Item(getString(w ? R.string.wifi_on : R.string.wifi_off), w ? AUS : AN, "wlan"));
        }
        statusExtra(it);
        if (start(HELFER) != null) it.add(new Punkt.Item(getString(R.string.helper), null, "helfer"));
        Punkt.Item jetzt = liste.current();
        Object vorher = anfang || jetzt == null ? "akku" : jetzt.tag; // Original: Fokus startet auf der Batterie
        int sel = 0;
        for (int i = 0; i < it.size(); i++) if (it.get(i).tag.equals(vorher)) sel = i;
        liste.set(it, sel);
    }

    void schalte(String k) {
        if (statusSchalten(k)) { status(false); return; }
        String m = null;
        try {
            switch (k) {
                case "lautlos": m = lautlos(); break;
                case "flug": flugUmschalten(); break;
                case "bt": {
                    BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
                    if (bt == null) break;
                    boolean an = bt.isEnabled();
                    if (an ? bt.disable() : bt.enable()) m = getString(an ? R.string.bluetooth_off : R.string.bluetooth_on);
                    else einstellung(k);
                    break;
                }
                case "wlan": {
                    WifiManager wm = wifi();
                    boolean an = wm.isWifiEnabled();
                    if (wm.setWifiEnabled(!an)) m = getString(an ? R.string.wifi_off : R.string.wifi_on);
                    else einstellung(k);
                    break;
                }
                case "tether": {
                    boolean an = hotspot();
                    if (hotspotSetzen(!an)) m = getString(an ? R.string.tethering_off : R.string.tethering_on);
                    else einstellung(k); // braucht Systemrechte: dann Punkts Tethering-Einstellungen
                    break;
                }
                case "akku": return;
                default: einstellung(k); return; // netz, usb, helfer
            }
        } catch (Exception e) { einstellung(k); return; }
        if (ansicht == RUHE) { if (m != null) hinweis(m); }
        else { status(false); h.postDelayed(statusNeu, 700); } // WLAN/Bluetooth brauchen einen Moment
    }

    /** Lange Punkt-Taste im Statusmenue (Original: Bluetooth, Tethering) bzw. Rueckfall, wenn Schalten nicht erlaubt ist. */
    boolean einstellung(String k) {
        switch (k) {
            case "netz": return oeffne(komp("com.android.phone", "com.android.phone.MobileNetworkSettings"), new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            case "akku": return oeffne(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY));
            case "lautlos": return oeffne(new Intent(Settings.ACTION_SOUND_SETTINGS));
            case "flug": return oeffne(new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            case "bt": return oeffne(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            case "wlan": return oeffne(new Intent(Settings.ACTION_WIFI_SETTINGS));
            case "tether": return oeffne(komp(SETTINGS, "com.android.settings.Settings$TetheringSettingsActivity"),
                komp(SETTINGS, "com.android.settings.TetherSettings"), new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            case "usb": return oeffne(komp(SETTINGS, "com.android.settings.OptionUsbDiffActivity").putExtra("other", usbSync() ? "Sync mode" : "Charging"));
            case "helfer": return oeffne(start(HELFER));
        }
        return false;
    }

    /** Wie das Original: an -> aus; aus -> vibrieren oder still je nach "Beim Klingeln vibrieren". */
    String lautlos() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) {
            am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
            return getString(R.string.silent_off);
        }
        boolean vib = Settings.System.getInt(getContentResolver(), "vibrate_when_ringing", 0) == 1;
        try { am.setRingerMode(vib ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_SILENT); }
        catch (SecurityException e) { am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE); } // ohne Bitte-nicht-stoeren-Zugriff
        return getString(R.string.silent_on);
    }

    boolean flugmodus() { return Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1; }

    /** Versteckte Schnittstelle (nur mit Systemrechten); sonst die Einstellungsseite. */
    void flugUmschalten() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            ConnectivityManager.class.getMethod("setAirplaneMode", boolean.class).invoke(cm, !flugmodus());
        } catch (Throwable t) { einstellung("flug"); }
    }

    WifiManager wifi() { return (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE); }

    boolean hotspot() {
        try { return (Boolean) WifiManager.class.getMethod("isWifiApEnabled").invoke(wifi()); }
        catch (Throwable t) { return false; }
    }

    boolean hotspotSetzen(boolean an) {
        try {
            Object r = WifiManager.class.getMethod("setWifiApEnabled", WifiConfiguration.class, boolean.class).invoke(wifi(), null, an);
            return Boolean.TRUE.equals(r);
        } catch (Throwable t) { return false; }
    }

    /** Punkt blendet Tethering per Systemeinstellung aus (persist.vendor.oem.function.tethering). */
    boolean tetheringErlaubt() {
        String v = sysProp("persist.vendor.oem.function.tethering");
        return v == null || v.isEmpty() || v.equals("enabled");
    }

    static String sysProp(String k) {
        try { return (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, k); }
        catch (Throwable t) { return null; }
    }

    boolean usbSync() { return Settings.System.getInt(getContentResolver(), "plugged_int_usb", 0) != 0; }

    String netzTipp() {
        String op = null;
        try { op = tm.getNetworkOperatorName(); } catch (Exception ignored) { }
        if (flugmodus() || op == null || op.isEmpty()) return getString(R.string.not_available);
        String t = netzTyp();
        return t == null || t.equals(op) ? op : op + " " + t;
    }

    String netzTyp() {
        try {
            NetworkInfo ni = ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) return null;
            if (ni.getType() == ConnectivityManager.TYPE_WIFI) return "Wi-Fi";
            if (ni.getType() != ConnectivityManager.TYPE_MOBILE) return null;
            switch (ni.getSubtype()) {
                case TelephonyManager.NETWORK_TYPE_GPRS: case TelephonyManager.NETWORK_TYPE_EDGE: case TelephonyManager.NETWORK_TYPE_CDMA:
                case TelephonyManager.NETWORK_TYPE_1xRTT: case TelephonyManager.NETWORK_TYPE_IDEN: return "2G";
                case TelephonyManager.NETWORK_TYPE_LTE: return "4G";
                case TelephonyManager.NETWORK_TYPE_UNKNOWN: return null;
                default: return "3G";
            }
        } catch (Exception e) { return null; }
    }

    // ---------- Benachrichtigungen (NotificationList des Originals) ----------

    List<Punkt.Item> eintraege() {
        List<Punkt.Item> it = new ArrayList<>();
        if (verpassteAnrufe > 0) it.add(new Punkt.Item(anrufeText(), null, "anrufe"));
        if (ungeleseneSms > 0) it.add(new Punkt.Item(smsText(), null, "sms"));
        AlarmManager.AlarmClockInfo w = null;
        try { w = ((AlarmManager) getSystemService(ALARM_SERVICE)).getNextAlarmClock(); } catch (Exception ignored) { }
        if (w != null) {
            Date d = new Date(w.getTriggerTime());
            String z = DateFormat.is24HourFormat(this) ? new SimpleDateFormat("HH:mm", Locale.getDefault()).format(d)
                : new SimpleDateFormat("h:mm a", Locale.getDefault()).format(d);
            it.add(new Punkt.Item(getString(R.string.alarm_at, z), tagVon(w.getTriggerTime()), "wecker"));
        }
        return it;
    }

    String anrufeText() { return getResources().getQuantityString(R.plurals.missed_calls, verpassteAnrufe, verpassteAnrufe); }
    String smsText() { return getResources().getQuantityString(R.plurals.new_messages, ungeleseneSms, ungeleseneSms); }

    String tagVon(long t) {
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        b.setTimeInMillis(t);
        int d = b.get(Calendar.DAY_OF_YEAR) - a.get(Calendar.DAY_OF_YEAR) + 365 * (b.get(Calendar.YEAR) - a.get(Calendar.YEAR));
        if (d == 0) return getString(R.string.today);
        if (d == 1) return getString(R.string.tomorrow);
        return new SimpleDateFormat(getString(R.string.long_date_pattern), Locale.getDefault()).format(new Date(t));
    }

    void meldungen() {
        List<Punkt.Item> it = eintraege();
        if (it.isEmpty()) { if (ansicht == MELDUNGEN) zeige(RUHE); return; }
        liste.set(it, ansicht == MELDUNGEN && liste.size() == it.size() ? liste.selected() : 0);
        kopf.invalidate();
    }

    void oeffneMeldung(String k) {
        switch (k) {
            case "anrufe": anrufliste(); break;
            case "sms": oeffne(start(NACHRICHTEN), komp("com.android.mms", "com.android.mms.ui.ConversationListMain"), start("com.android.mms")); break;
            case "wecker": oeffne(start(WECKER), komp("com.android.deskclock", "com.android.deskclock.AlarmMain"), new Intent(AlarmClock.ACTION_SHOW_ALARMS)); break;
        }
    }

    /**
     * Nur beim Zurueckkehren, beim Einschalten und wenn sich Anrufliste/SMS aendern; kein Dauerdienst.
     * Zaehlt im Hintergrund (zwei Abfragen an andere Prozesse), damit die Rueckkehr zur Uhr nicht stockt.
     */
    void zaehlen() {
        final Context c = getApplicationContext();
        new Thread(() -> {
            final int a = anzahl(c, CallLog.Calls.CONTENT_URI, CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.NEW + "=1");
            final int n = anzahl(c, Uri.parse("content://sms/inbox"), "read=0");
            nebenbeiZaehlen(c);
            runOnUiThread(() -> {
                if (a == verpassteAnrufe && n == ungeleseneSms) return;
                verpassteAnrufe = a; ungeleseneSms = n;
                if (ansicht == MELDUNGEN) meldungen();
                if (ansicht == MENUE) { menueSel = liste.selected(); menue(); } else if (ansicht == LADE) ladeAufbauen();
                neuZeichnen();
            });
        }).start();
    }

    static int anzahl(Context ctx, Uri u, String wo) {
        try (Cursor c = ctx.getContentResolver().query(u, new String[]{"_id"}, wo, null, null)) { return c == null ? 0 : c.getCount(); }
        catch (Exception e) { return 0; }
    }

    // ---------- Starten, Waehlen ----------

    static Intent komp(String p, String c) { return new Intent(Intent.ACTION_MAIN).setClassName(p, c); }

    Intent start(String p) {
        try { return getPackageManager().getApplicationInfo(p, 0).enabled ? getPackageManager().getLaunchIntentForPackage(p) : null; }
        catch (Exception e) { return null; }
    }

    /** Dieselbe Absicht, aber an die eigene App gerichtet, falls sie sie annimmt; sonst null. */
    Intent eigen(Intent i, String p) {
        Intent j = new Intent(i).setPackage(p);
        try { return getPackageManager().resolveActivity(j, 0) != null ? j : null; } catch (Exception e) { return null; }
    }

    /** Erste Absicht, die klappt; fehlende (null) werden uebersprungen. */
    boolean oeffne(Intent... kandidaten) {
        for (Intent i : kandidaten) {
            if (i == null) continue;
            try { startActivity(new Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; }
            catch (Exception ignored) { }
        }
        hinweis(getString(R.string.app_not_installed));
        return false;
    }

    void waehle(String nummer) {
        Intent d = new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", nummer, null)).putExtra("fromActivity", "Launcher3");
        oeffne(eigen(d, TELEFON), d);
    }

    void anrufen(Uri u) {
        Intent c = new Intent(Intent.ACTION_CALL, u);
        try { startActivity(new Intent(eigen(c, TELEFON) != null ? eigen(c, TELEFON) : c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { if ("tel".equals(u.getScheme())) waehle(u.getSchemeSpecificPart()); }
    }

    void anrufliste() {
        Intent v = new Intent(Intent.ACTION_VIEW).setType(CallLog.Calls.CONTENT_TYPE);
        oeffne(eigen(v, TELEFON), komp("com.android.dialer", "com.android.dialer.app.calllog.CallLogActivity"), v);
    }

    boolean imAnruf() {
        try { return tm.getCallState() != TelephonyManager.CALL_STATE_IDLE; } catch (Exception e) { return false; }
    }

    /** Zurueck zum Gespraech: unsere Telefon-App zeigt bei CALL_BUTTON waehrend eines Anrufs den Gespraechsbildschirm. */
    void zumAnruf() {
        Intent c = new Intent("android.intent.action.CALL_BUTTON");
        oeffne(eigen(c, TELEFON), c);
    }

    /** Wie das Original: Broadcast an Punkts Einstellungen; ohne Empfaenger direkt die Mailbox anrufen. */
    void mailbox() {
        Intent b = new Intent("launcher.intent.action.CALL_VOICEMAIL").setPackage(SETTINGS);
        try { if (!getPackageManager().queryBroadcastReceivers(b, 0).isEmpty()) { sendBroadcast(b); return; } }
        catch (Exception ignored) { }
        anrufen(Uri.parse("voicemail:"));
    }

    void neueNachricht(String nummer) {
        Intent s = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + (nummer == null ? "" : Uri.encode(nummer))));
        oeffne(eigen(s, NACHRICHTEN), s);
    }

    void neuerKontakt() {
        Intent n = new Intent(Intent.ACTION_INSERT).setType(ContactsContract.RawContacts.CONTENT_TYPE);
        oeffne(eigen(n, KONTAKTE), n);
    }

    /**
     * Kurzwahl lang 2-9: Punkts Einstellung shortcut_N ("Typ/..."): 0 anrufen, 1 SMS, 2 neue SMS, 3 neue Notiz,
     * 4 neuer Kontakt, 5 Mailbox, 6 App, 7 Bluetooth, 8 WLAN, 9 Tethering. Ohne Eintrag: Kurzwahl der eigenen Kontakte-App
     * (Settings.Global mp02_kurzN, dieselbe wie im Waehlfeld).
     */
    void kurzwahl(int n) {
        if (n == 1) { mailbox(); return; }
        String s = null;
        try { s = Settings.System.getString(getContentResolver(), "shortcut_" + n); } catch (Exception ignored) { }
        if (s == null || s.isEmpty()) {
            // Kurzwahl aus der eigenen Kontakte-App (Kontakt › Nummer › „Kurzwahl festlegen“ schreibt Settings.Global mp02_kurzN)
            String nr = null;
            try { nr = Settings.Global.getString(getContentResolver(), "mp02_kurz" + n); } catch (Exception ignored) { }
            if (nr == null || nr.isEmpty()) nr = prefs.getString("kurz" + n, "");
            if (nr.isEmpty()) waehle(String.valueOf(n)); else anrufen(Uri.fromParts("tel", nr, null));
            return;
        }
        switch (s.charAt(0)) {
            case '0': { String nr = kontaktNummer(s); if (nr.isEmpty()) waehle(String.valueOf(n)); else anrufen(Uri.fromParts("tel", nr, null)); break; }
            case '1': neueNachricht(kontaktNummer(s)); break;
            case '2': neueNachricht(null); break;
            case '3': oeffne(new Intent("saveNote"), start(NOTIZEN)); break;
            case '4': neuerKontakt(); break;
            case '5': mailbox(); break;
            case '6': { String[] t = s.split("/"); if (t.length >= 3) oeffne(komp(t[1], t[2])); break; }
            case '7': schalte("bt"); break;
            case '8': schalte("wlan"); break;
            case '9': schalte("tether"); break;
            default: waehle(String.valueOf(n));
        }
    }

    /** Wie im Original: die Zahl hinter dem letzten "/" ist die raw_contact_id. */
    String kontaktNummer(String s) {
        try {
            long id = Long.parseLong(s.substring(s.lastIndexOf('/') + 1).trim());
            try (Cursor c = getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                    ContactsContract.Data.RAW_CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + "=?",
                    new String[]{String.valueOf(id), ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE}, null)) {
                if (c != null && c.moveToFirst()) return c.getString(0) == null ? "" : c.getString(0);
            }
        } catch (Exception ignored) { }
        return "";
    }

    // ---------- Tasten ----------

    static char ziffer(int c) {
        if (c >= KeyEvent.KEYCODE_0 && c <= KeyEvent.KEYCODE_9) return (char) ('0' + c - KeyEvent.KEYCODE_0);
        if (c == KeyEvent.KEYCODE_STAR) return '*';
        if (c == KeyEvent.KEYCODE_POUND) return '#';
        return 0;
    }

    static boolean punkt(int c) { return c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER; }

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        if (c == KeyEvent.KEYCODE_HOME) return true;
        if (ansicht == LADE) return ladeTaste(c, e, 0);
        if (e.getRepeatCount() == 0) lang = false;
        if (ansicht != RUHE) return listenTaste(c, e);
        if (punkt(c)) { if (e.getRepeatCount() == 0) zeige(MENUE); return true; }
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP: zeige(STATUS); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: if (!eintraege().isEmpty()) zeige(MELDUNGEN); return true;
            case KeyEvent.KEYCODE_CALL: case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_F1: case KeyEvent.KEYCODE_F3:
                if (e.getRepeatCount() == 0) e.startTracking();
                return true;
        }
        if (ziffer(c) != 0) { if (e.getRepeatCount() == 0) e.startTracking(); return true; } // kurz oder lang: onKeyUp/onKeyLongPress
        return super.onKeyDown(c, e);
    }

    boolean listenTaste(int c, KeyEvent e) {
        if (punkt(c)) {
            if (e.getRepeatCount() > 0) return true;
            // Status: kurz = schalten, lang = Einstellungen; Menue und Mehr Apps: kurz = oeffnen, lang = bearbeiten
            if (ansicht == STATUS || ansicht == MENUE || ansicht == MEHR) { e.startTracking(); return true; }
            Punkt.Item it = liste.current();
            if (it == null) return true;
            if (ansicht == BEARBEITEN) bearbeitenWahl((String) it.tag);
            else oeffneMeldung((String) it.tag);
            return true;
        }
        if (ansicht == MENUE) {
            char z = ziffer(c);
            if (z >= '1' && z <= '9') {
                for (int i = 0; i < imMenue.size(); i++)
                    if (imMenue.get(i).ziffer == z - '0') { menueSel = i; oeffneEintrag(imMenue.get(i)); return true; }
                liste.hinweisZeigen();
                return true;
            }
        }
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (ansicht == MELDUNGEN && liste.selected() == 0) { zeige(RUHE); return true; } // wie das Original
                liste.move(-1); bewegt(); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: liste.move(1); bewegt(); return true;
            case KeyEvent.KEYCODE_BACK:
                if ((ansicht == MEHR || ansicht == BEARBEITEN) && imRaster()) { rasterBehalten = true; zeige(LADE); return true; }
                if (ansicht == BEARBEITEN || ansicht == MEHR) { ansicht = MENUE; menue(); return true; }
                zeige(RUHE); return true;
        }
        return true;
    }

    void bewegt() {
        if (ansicht == MENUE) menueSel = liste.selected();
        if (ansicht == MELDUNGEN) kopf.invalidate();
    }

    @Override public boolean onKeyLongPress(int c, KeyEvent e) {
        if (ansicht == LADE) return ladeTaste(c, e, 1);
        if (ansicht == STATUS && punkt(c)) {
            lang = true;
            Punkt.Item it = liste.current();
            if (it != null) einstellung((String) it.tag);
            return true;
        }
        if ((ansicht == MENUE || ansicht == MEHR) && punkt(c)) {
            lang = true;
            Punkt.Item it = liste.current();
            if (it == null) return true;
            if (ansicht == MEHR) {
                if (!(it.tag instanceof Menue.Eintrag)) return true;
                Menue.Eintrag neu = (Menue.Eintrag) it.tag;
                menu.hinzufuegen(neu.paket);
                if (imRaster()) { zeige(LADE); lade.melde(getString(R.string.added, neu.name)); return true; }
                ansicht = MENUE; menue();
                liste.status(getString(R.string.added, neu.name));
            } else {
                menueSel = liste.selected();
                bearbeiten(it.tag instanceof Menue.Eintrag ? (Menue.Eintrag) it.tag : null);
            }
            return true;
        }
        if (ansicht != RUHE) return false;
        lang = true;
        switch (c) {
            case KeyEvent.KEYCODE_POUND: hinweis(lautlos()); return true; // neu: lang # schaltet lautlos (Original: nichts)
            case KeyEvent.KEYCODE_STAR: case KeyEvent.KEYCODE_CALL: case KeyEvent.KEYCODE_BACK: return true;
            case KeyEvent.KEYCODE_F3: neuerKontakt(); return true;
            case KeyEvent.KEYCODE_F1: { // Original: Pigeon (Signal); sonst neue SMS
                Intent p = start("org.thoughtcrime.securesms");
                if (p != null) oeffne(p); else neueNachricht(null);
                return true;
            }
        }
        char z = ziffer(c);
        if (z == '0') { waehle("+"); return true; }
        if (z >= '1' && z <= '9') { kurzwahl(z - '0'); return true; }
        return super.onKeyLongPress(c, e);
    }

    @Override public boolean onKeyUp(int c, KeyEvent e) {
        if (ansicht == LADE) return ladeTaste(c, e, 2);
        boolean kurz = e.isTracking() && !e.isCanceled() && !lang;
        if (ansicht == STATUS && punkt(c)) {
            Punkt.Item it = liste.current();
            if (kurz && it != null) schalte((String) it.tag);
            return true;
        }
        if ((ansicht == MENUE || ansicht == MEHR) && punkt(c)) {
            Punkt.Item it = liste.current();
            if (!kurz || it == null) return true;
            if (it.tag instanceof Menue.Eintrag) {
                if (ansicht == MENUE) menueSel = liste.selected();
                oeffneEintrag((Menue.Eintrag) it.tag);
            } else if ("mehr".equals(it.tag)) { menueSel = liste.selected(); mehrApps(); }
            else if ("ansicht".equals(it.tag)) {
                menu.ansicht((menu.ansicht() + 1) % Menue.ANSICHTEN); menueSel = 0;
                String n = ansichtNamen()[menu.ansicht()];
                zeige(MENUE);
                if (ansicht == LADE) lade.melde(getString(R.string.layout, n)); else liste.status(getString(R.string.layout, n));
            }
            return true;
        }
        if (ansicht != RUHE || !kurz) return super.onKeyUp(c, e);
        switch (c) {
            case KeyEvent.KEYCODE_CALL: if (imAnruf()) zumAnruf(); else anrufliste(); return true;
            case KeyEvent.KEYCODE_BACK: if (imAnruf()) zumAnruf(); return true;
            case KeyEvent.KEYCODE_F1: oeffne(start(NACHRICHTEN), komp("com.android.mms", "com.android.mms.ui.ConversationListMain")); return true;
            case KeyEvent.KEYCODE_F3: oeffne(start(KONTAKTE), komp("com.android.contacts", "com.android.contacts.activities.SimcomPeopleActivity"), start("com.android.contacts")); return true;
        }
        char z = ziffer(c);
        if (z != 0) { waehle(String.valueOf(z)); return true; }
        return super.onKeyUp(c, e);
    }

    // ---------- Ruhebildschirm (idle_screen.xml) ----------

    String wochentag(Date d) {
        String w = new SimpleDateFormat("EEE", Locale.getDefault()).format(d);
        return w.endsWith(".") ? w.substring(0, w.length() - 1) : w;
    }

    String datum(Date d) { return new SimpleDateFormat(getString(R.string.idle_date_pattern), Locale.getDefault()).format(d); }

    String zeit(Date d) { return new SimpleDateFormat(DateFormat.is24HourFormat(this) ? "H:mm" : "h:mm", Locale.getDefault()).format(d); }

    final class Uhr extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float k;

        Uhr(Context c) { super(c); k = Punkt.scale(c); setFocusable(true); setDefaultFocusHighlightEnabled(false); p.setTypeface(Punkt.FONT); }

        @Override protected void onDraw(Canvas c) {
            if (ruheZeichnen(c, this)) return;
            c.drawColor(Punkt.BG);
            Date jetzt = new Date();
            p.setColor(Punkt.FG);
            p.setTextSize(77 * k);
            // Uhr noch nicht gestellt (nach dem Start ohne Netz steht sie auf 1970/2018): Striche statt 00:00
            boolean gestellt = jetzt.getTime() > 1704067200000L;
            String t = gestellt ? zeit(jetzt) : "--:--";
            c.drawText(t, 5 * k, 120 * k, p);
            float rechts = 5 * k + p.measureText(t);
            if (!DateFormat.is24HourFormat(getContext())) {
                p.setTextSize(16 * k);
                c.drawText(Calendar.getInstance().get(Calendar.AM_PM) == Calendar.AM ? "AM" : "PM", rechts + 2 * k, 120 * k, p);
                rechts += 2 * k + p.measureText("PM");
            }
            p.setTextSize(24 * k);
            float dx = Math.max(225 * k, rechts + 12 * k);
            if (gestellt) { c.drawText(wochentag(jetzt), dx, 87 * k, p); c.drawText(datum(jetzt), dx, 119 * k, p); }
            p.setTextSize(Punkt.ROW_T * k); p.setColor(Punkt.DIM);
            float y = 162 * k;
            for (String s : zeilen()) {
                if (y > getHeight() - 4 * k) break;
                c.drawText(Punkt.fit(p, s, getWidth() - Punkt.ROW_X - 4), Punkt.ROW_X, y, p);
                y += Punkt.ROW_H * k;
            }
        }

        /** Wie das Original: Benachrichtigungen, Netzproblem, Akku nur wenn er laedt oder knapp ist. */
        List<String> zeilen() {
            List<String> z = new ArrayList<>();
            if (meldung != null && SystemClock.uptimeMillis() - meldungSeit < 3000) z.add(meldung);
            if (verpassteAnrufe > 0 && ungeleseneSms > 0) // neu: bei nur einer Art steht sie direkt da
                z.add(getString(R.string.n_notifications, verpassteAnrufe + ungeleseneSms));
            else if (verpassteAnrufe > 0) z.add(anrufeText());
            else if (ungeleseneSms > 0) z.add(smsText());
            String n = netzHinweis();
            if (n != null) z.add(n);
            if (voll || (laedt && akku == 100)) z.add(getString(R.string.fully_charged));
            else if (laedt && akku >= 0) z.add(getString(R.string.charging_percent, akku));
            else if (akku >= 0 && akku <= 5) z.add(getString(R.string.very_low_battery, akku));
            else if (akku >= 0 && akku <= 10) z.add(getString(R.string.low_battery, akku));
            if (z.size() < 3 && ((AudioManager) getSystemService(AUDIO_SERVICE)).getRingerMode() != AudioManager.RINGER_MODE_NORMAL)
                z.add(getString(R.string.silent_on)); // neu: es gibt keine Statusleiste
            return z;
        }
    }

    String netzHinweis() {
        if (flugmodus()) return getString(R.string.airplane_mode);
        int sim;
        try { sim = tm.getSimState(); } catch (Exception e) { return null; }
        if (sim == TelephonyManager.SIM_STATE_ABSENT) return getString(R.string.no_sim);
        if (sim != TelephonyManager.SIM_STATE_READY) return null;
        int d = dienst;
        if (d < 0) try { ServiceState s = tm.getServiceState(); if (s != null) d = s.getState(); } catch (Exception ignored) { }
        if (d < 0 || d == ServiceState.STATE_IN_SERVICE) return null;
        return getString(d == ServiceState.STATE_OUT_OF_SERVICE ? R.string.no_service : R.string.no_signal);
    }

    /** Kleine Uhr ueber der Benachrichtigungsliste (im Original die Kopfzeile, in die die grosse Uhr schrumpft). */
    final class Kopf extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float k;

        Kopf(Context c) { super(c); k = Punkt.scale(c); p.setTypeface(Punkt.FONT); }

        @Override protected void onDraw(Canvas c) {
            float y = (Punkt.HEAD - (liste.selected() + 1) * Punkt.ROW_H + Punkt.ROW_H * 0.72f) * k;
            if (y < 20 * k) return;
            Date d = new Date();
            p.setTextSize(Punkt.ROW_T * k); p.setColor(Punkt.DIM);
            c.drawText(Punkt.fit(p, zeit(d) + "   " + wochentag(d) + " " + datum(d), getWidth() - Punkt.ROW_X - 4), Punkt.ROW_X, y, p);
        }
    }
}
