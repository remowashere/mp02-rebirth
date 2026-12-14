package de.schlenstedt.mp02.karte;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.LruCache;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import de.schlenstedt.mp02.ui.Eingabe;
import de.schlenstedt.mp02.ui.Ortung;
import de.schlenstedt.mp02.ui.Punkt;
import de.schlenstedt.mp02.ui.Zuhause;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Karte, Fusswege, Bus und Bahn, Abfahrtstafeln im Punkt-Stil (frueher zwei Apps: Karte und Abfahrten).
 * Dunkle Karte (Esri Dark Gray Canvas), eigener Standort als weisser Punkt; Fussweg als Linie (OSRM),
 * Verbindung mit Bus und Bahn (Transitous): Fusswege gepunktet, Fahrten durchgezogen mit Liniennamen, Halte als Punkte.
 * Unten steht immer die naechste Anweisung. GPS laeuft nur, solange die App im Vordergrund ist; nichts im Hintergrund.
 * Tasten Karte: Pfeile verschieben · 1/3 kleiner/groesser · 5 bzw. * zu mir · # suchen (Orte und Haltestellen) ·
 * 2 Haltestellen (Favoriten, in der Naehe) · 0 nach Hause (mit Weg: zweimal = loeschen) · 7 zu Fuss / Bus und Bahn ·
 * mit Verbindung: 4/6 frueher/spaeter, 5 Rueckfahrt, Punkt Abschnitte · mit Fussweg: Punkt Schritte.
 * Kacheln: ein Lade-Thread, neueste Anfrage zuerst, begrenzte Warteschlange; nicht mehr sichtbare Kacheln werden
 * uebersprungen, fehlgeschlagene erst nach einer Pause (1 min, dann laenger) erneut versucht.
 * Von aussen: Extra „suche“ (Text) sucht gleich; Extra „ziel“ (Text) und „an“ (ms) sucht eine Verbindung mit Ankunft
 * vor diesem Zeitpunkt (Kalender: Ort und Beginn eines Termins). Extra „zuhause“ (true, Ersteinrichtung im Helfer):
 * gleich die Suche oeffnen; 0 auf einem Treffer speichert ihn als Zuhause und kehrt zurueck.
 */
public class MainActivity extends Activity implements LocationListener {
    static final String UA = "MP02Rebirth/0.2 (+https://github.com/moschle/mp02-rebirth)";
    static final String ESRI = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/%s/MapServer/tile/%d/%d/%d";
    static final String API = "https://api.transitous.org/api/";
    static final int KARTE = 0, SUCHE = 1, TREFFER = 2, MENUE = 3, WEG = 4, FAHRTEN = 5, ABSCHNITTE = 6, TAFEL = 7, FAVORITEN = 8;
    static final int ZU_FUSS = 1, MIT_BAHN = 2, ABFAHRTEN = 3, ALS_ZUHAUSE = 4; // Eintraege im Menue eines Treffers
    static final int BLASS = 0x55ffffff;

    double lat = 51.3397, lon = 12.3731; // Start: Leipzig, danach letzter Ausschnitt
    int z = 15, modus = KARTE;
    boolean folgen = true;
    Location ich; long letzteOrtung;
    Ort ziel; // aktuelles Ziel (Fussweg oder Verbindung)
    boolean oev; // zuletzt gewaehlte Art: true = Bus und Bahn, false = zu Fuss (gilt fuer 0 = nach Hause)
    boolean zielOev; // Art des aktuellen Ziels
    final List<double[]> route = new ArrayList<>();
    final List<Schritt> schritte = new ArrayList<>();
    int schritt, selWeg;
    long letzteNeuberechnung;
    boolean ladeWeg, loeschen, gpsMeldung;
    volatile boolean zu; // Activity beendet: nichts mehr starten
    String meldung = "";
    Runnable ortungAus; // laufende Ortung abbrechen

    // Suche
    final List<Ort> treffer = new ArrayList<>();
    int selTreffer, selMenue, trefferZurueck = KARTE;
    Ort gewaehlt;
    // Bus und Bahn
    Ort von, nach;
    long ankunft; // aus dem Kalender: Beginn des Termins (sonst 0 = ab jetzt)
    final List<Trip> trips = new ArrayList<>();
    int selTrip, selAbschnitt, planNr;
    String prevCursor, nextCursor;
    boolean ladePlan, wartetFahrt, wartetNahe;
    Trip fahrt; // auf der Karte gezeigte Verbindung
    int abschnitt, halt; // Fuehrung: aktueller Abschnitt, zuletzt erreichter Halt darin
    // Haltestellen und Tafel
    final List<Ort> favs = new ArrayList<>();
    int selFav, scroll, tafelZurueck = FAVORITEN;
    boolean loeschenFav, ladeTafel;
    Ort tafelHalt;
    final List<Dep> deps = new ArrayList<>();
    long tafelStand, tafelVersuch;
    String tafelStatus = "";

    SharedPreferences prefs;
    LocationManager lm;
    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService pool = Executors.newSingleThreadExecutor(); // Suche, Wege, Verbindungen, Tafel
    final LruCache<String, Bitmap> cache = new LruCache<>(40);
    final Set<String> laedt = Collections.synchronizedSet(new HashSet<String>());
    final Map<String, long[]> fehler = new HashMap<>(); // Kachel -> {nicht vor (uptime), Pause in ms}; nur im UI-Thread
    volatile Set<String> sichtbar = new HashSet<>();
    long kachelnAb; // kurz nach dem Start keine Kacheln laden (GPS, WLAN-Suche und Kacheln nicht alle zugleich)
    final Runnable spaeter = () -> MainActivity.this.karte.invalidate();
    String kurzText = "";
    final Runnable meldungWeg = () -> { if (MainActivity.this.meldung.equals(MainActivity.this.kurzText)) MainActivity.this.meldung = ""; MainActivity.this.karte.invalidate(); };
    // Kacheln: ein Thread, neueste zuerst (LIFO), hoechstens 12 warten – aeltere fallen heraus
    final LinkedBlockingDeque<Runnable> warte = new LinkedBlockingDeque<Runnable>() {
        @Override public boolean offer(Runnable r) {
            while (size() >= 12) { Runnable alt = pollLast(); if (alt instanceof Lade) laedt.remove(((Lade) alt).k); }
            return offerFirst(r);
        }
    };
    final ThreadPoolExecutor kachelPool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, warte);
    File kacheln;

    Karte karte; Tafel tafel; Punkt.Liste liste; Eingabe eingabe; LinearLayout suchBox;

    /** Takt, nur solange die App sichtbar ist: Tafel alle 60 s neu (jeder Abruf weckt das Funkmodul), Minuten alle 15 s. */
    final Runnable tick = new Runnable() {
        @Override public void run() {
            if (zu) return;
            if (modus == TAFEL) {
                if (!ladeTafel && System.currentTimeMillis() - tafelVersuch > 60000) ladeTafel();
                tafel.invalidate();
            } else if (modus == KARTE && fahrt != null) { fuehreFahrt(); karte.invalidate(); }
            h.postDelayed(this, 15000);
        }
    };

    static final class Schritt {
        final String text; final double lat, lon, m; final boolean ende;
        Schritt(String t, double la, double lo, double m, boolean ende) { text = t; lat = la; lon = lo; this.m = m; this.ende = ende; }
    }

    /** Ort aus der Suche: Adresse/Ort (halt == null) oder Haltestelle (halt = Transitous-ID). */
    static final class Ort {
        final String name, halt; final double lat, lon;
        String sub;
        Ort(String name, double lat, double lon, String halt) { this.name = name; this.lat = lat; this.lon = lon; this.halt = halt; }
        String platz() { return halt != null ? halt : String.format(Locale.ROOT, "%.6f,%.6f", lat, lon); }
    }

    static final class Dep { String line, dir, track; long when, plan; boolean cancelled; }
    static final class Halt {
        final String name; final double lat, lon; final long zeit;
        Halt(String n, double la, double lo, long t) { name = n; lat = la; lon = lo; zeit = t; }
    }
    static final class Leg {
        String mode = "", line = "", dir = "", track = "";
        Halt von, nach;
        boolean fahrzeug; // false = Fussweg
        long start, plan, end; int mins; boolean cancelled;
        final List<Halt> halte = new ArrayList<>(); // Einstieg, Zwischenhalte, Ausstieg (nur Fahrten)
        final List<double[]> form = new ArrayList<>(); // Verlauf auf der Karte
        boolean fuss() { return !fahrzeug || halte.size() < 2; }
    }
    static final class Trip { long start, end, plan; int transfers; final List<Leg> legs = new ArrayList<>(); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Punkt.fenster(this);
        prefs = getSharedPreferences("karte", MODE_PRIVATE);
        lat = Double.longBitsToDouble(prefs.getLong("lat", Double.doubleToLongBits(lat)));
        lon = Double.longBitsToDouble(prefs.getLong("lon", Double.doubleToLongBits(lon)));
        z = Math.min(16, prefs.getInt("z", z));
        oev = prefs.getBoolean("oev", false);
        leseFavs();
        kacheln = new File(getCacheDir(), "esri");
        kacheln.mkdirs();
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);

        karte = new Karte(this);
        tafel = new Tafel(this);
        liste = new Punkt.Liste(this);
        eingabe = new Eingabe(this, getString(R.string.search_hint));
        eingabe.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        eingabe.setOnEditorActionListener((v, a, e) -> { suchen(); return true; });
        suchBox = new LinearLayout(this);
        suchBox.setOrientation(LinearLayout.VERTICAL);
        suchBox.setPadding(Punkt.ROW_X - 4, 8, 16, 0);
        suchBox.addView(eingabe, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout root = new FrameLayout(this);
        root.addView(karte);
        root.addView(liste);
        root.addView(tafel);
        root.addView(suchBox);
        setContentView(root);
        zeige(KARTE);
        Intent i = getIntent();
        // Von aussen (Kalender): „ziel“ + „an“ = Verbindung zum Ort des Termins; „suche“ = gleich nach diesem Ort suchen
        String zielText = i == null ? null : i.getStringExtra("ziel");
        String suche = i == null ? null : i.getStringExtra("suche");
        if (zielText != null && !zielText.trim().isEmpty()) {
            long an = i.getLongExtra("an", 0);
            i.removeExtra("ziel");
            kalenderZiel(zielText.trim(), an);
        } else if (suche != null && !suche.trim().isEmpty()) {
            i.removeExtra("suche");
            zeige(SUCHE);
            eingabe.setText(suche.trim());
            suchen();
        } else if (i != null && i.getBooleanExtra("zuhause", false)) {
            i.removeExtra("zuhause");
            einrichtung = true;
            zeige(SUCHE);
            liste.status(getString(R.string.setup_home_hint));
        }
    }

    boolean einrichtung; // von der Ersteinrichtung geoeffnet: Zuhause suchen und speichern

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this);
        karte.invalidate(); liste.invalidate(); tafel.invalidate();
        kachelnAb = android.os.SystemClock.uptimeMillis() + 1000;
        if (gpsMeldung) { meldung = ""; gpsMeldung = false; }
        try {
            Location l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l != null && System.currentTimeMillis() - l.getTime() < 10 * 60000L) onLocationChanged(l);
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 3, this);
            if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) { meldung = getString(R.string.gps_off_settings); gpsMeldung = true; }
        } catch (SecurityException | IllegalArgumentException e) { meldung = getString(R.string.no_gps_access); gpsMeldung = true; }
        if (ich == null) { // gerade erst von Wetter bestimmt: gleich zeigen, ohne neue Ortung
            Location g = Ortung.letzte(10 * 60000L);
            if (g != null) onLocationChanged(g);
        }
        ortung();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        lm.removeUpdates(this); // kein GPS im Hintergrund
        if (ortungAus != null) { ortungAus.run(); ortungAus = null; }
        h.removeCallbacks(spaeter);
        h.removeCallbacks(tick); // Tafel nur neu laden, solange sie sichtbar ist
        prefs.edit().putLong("lat", Double.doubleToLongBits(lat)).putLong("lon", Double.doubleToLongBits(lon)).putInt("z", z).apply();
    }

    @Override protected void onDestroy() {
        zu = true;
        if (ortungAus != null) { ortungAus.run(); ortungAus = null; }
        lm.removeUpdates(this);
        h.removeCallbacksAndMessages(null);
        pool.shutdownNow(); kachelPool.shutdownNow();
        super.onDestroy();
    }

    // ---------- Standort ----------

    /** Einmalige Ortung (WLAN, Funkzellen, GPS), falls noch keine Position da ist; endet von selbst bzw. in onPause. */
    void ortung() {
        if (zu || ich != null || ortungAus != null) return;
        ortungAus = Ortung.finden(this, (l, f) -> {
            ortungAus = null;
            if (zu) return;
            if (l != null) { if (ich == null) onLocationChanged(l); return; }
            // keine Position: immer kurz sagen, warum (sonst wirkt die Ortung einfach kaputt)
            wartetFahrt = false; wartetNahe = false;
            String m = f == null || f.isEmpty() ? getString(R.string.common_no_gps) : f;
            meldung = m; liste.status(m); karte.invalidate();
        });
    }

    @Override public void onLocationChanged(Location l) {
        if (zu || l == null) return;
        ich = l;
        letzteOrtung = System.currentTimeMillis();
        if (LocationManager.GPS_PROVIDER.equals(l.getProvider())) Ortung.merken(l); // fuer Wetter (hoechstens einmal je Minute)
        if (folgen) { lat = l.getLatitude(); lon = l.getLongitude(); }
        if (meldung.equals(getString(R.string.locating))) meldung = "";
        if (wartetFahrt && ziel != null) { wartetFahrt = false; fahrtenSuchen(); }
        if (wartetNahe) { wartetNahe = false; nahe(); }
        if (fahrt != null) fuehreFahrt();
        else if (!zielOev && !schritte.isEmpty()) fuehren();
        else if (!zielOev && ziel != null && route.isEmpty() && System.currentTimeMillis() - letzteNeuberechnung > 60000) weg(); // ohne Weg hoechstens jede Minute
        karte.invalidate();
    }
    @Override public void onStatusChanged(String p, int s, Bundle e) { }
    @Override public void onProviderEnabled(String p) { if (gpsMeldung) { meldung = ""; gpsMeldung = false; karte.invalidate(); } }
    @Override public void onProviderDisabled(String p) { meldung = getString(R.string.gps_off); gpsMeldung = true; karte.invalidate(); }

    /** Naechste Anweisung bestimmen; vom Weg abgekommen -> neu berechnen (hoechstens jede Minute). */
    void fuehren() {
        if (schritt < schritte.size() - 1) {
            Schritt s = schritte.get(schritt);
            if (abstand(ich.getLatitude(), ich.getLongitude(), s.lat, s.lon) < 20) { schritt++; brumm(); }
        }
        double min = Double.MAX_VALUE;
        for (double[] p : route) min = Math.min(min, abstand(ich.getLatitude(), ich.getLongitude(), p[0], p[1]));
        if (min > 80 && ziel != null && System.currentTimeMillis() - letzteNeuberechnung > 60000) weg();
    }

    void brumm() {
        try { ((Vibrator) getSystemService(VIBRATOR_SERVICE)).vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)); } catch (Exception ignored) { }
    }

    static double abstand(double a, double b, double c, double d) {
        float[] r = new float[1];
        Location.distanceBetween(a, b, c, d, r);
        return r[0];
    }

    /**
     * Fuehrung durch eine Verbindung: naechste Haltestelle in der Naehe (150 m) = erreicht; so wird gezaehlt,
     * wie viele Halte noch kommen. Ohne frische Position geht es nach dem Fahrplan weiter.
     */
    void fuehreFahrt() {
        if (fahrt == null || abschnitt >= fahrt.legs.size()) return;
        long jetzt = System.currentTimeMillis();
        int n = fahrt.legs.size();
        if (ich != null && jetzt - letzteOrtung < 120000) {
            double la = ich.getLatitude(), lo = ich.getLongitude();
            // schon an einem spaeteren Halt (dieser oder einer der naechsten beiden Abschnitte)?
            for (int j = Math.min(n - 1, abschnitt + 2); j >= abschnitt; j--) {
                Leg g = fahrt.legs.get(j);
                if (g.fuss()) continue;
                int ab = j == abschnitt ? halt + 1 : 1;
                for (int i = g.halte.size() - 1; i >= Math.max(1, ab); i--) {
                    Halt s = g.halte.get(i);
                    if (abstand(la, lo, s.lat, s.lon) < 150) {
                        int vorher = j == abschnitt ? g.halte.size() - 1 - halt : -1;
                        abschnitt = j; halt = i;
                        int rest = g.halte.size() - 1 - halt;
                        if (rest != vorher && rest <= 1) brumm(); // gleich aussteigen bzw. angekommen
                        if (rest == 0 && abschnitt < n - 1) { abschnitt++; halt = 0; }
                        return;
                    }
                }
            }
            Leg g = fahrt.legs.get(abschnitt);
            if (g.fuss() && abschnitt < n - 1 && abstand(la, lo, g.nach.lat, g.nach.lon) < 40) { abschnitt++; halt = 0; brumm(); }
        } else {
            Leg g = fahrt.legs.get(abschnitt);
            if (jetzt > g.end + 60000 && abschnitt < n - 1) { abschnitt++; halt = 0; }
        }
    }

    /** Text fuer das Band unten waehrend einer Verbindung. */
    String fahrtText() {
        if (fahrt == null || fahrt.legs.isEmpty()) return "";
        Leg g = fahrt.legs.get(Math.min(abschnitt, fahrt.legs.size() - 1));
        if (g.fuss()) {
            Leg n = abschnitt + 1 < fahrt.legs.size() ? fahrt.legs.get(abschnitt + 1) : null;
            String was = n == null ? getString(R.string.destination) : n.fuss() ? g.nach.name
                : getString(R.string.board_at, g.nach.name, linie(n), hm(n.start), n.dir) + gleis(n);
            if (ich == null) return was;
            return getString(R.string.in_distance, meter(abstand(ich.getLatitude(), ich.getLongitude(), g.nach.lat, g.nach.lon)), was);
        }
        int rest = g.halte.size() - 1 - Math.max(0, halt);
        if (halt <= 0) return getString(R.string.ride_board, linie(g), hm(g.start), g.dir) + gleis(g);
        if (rest <= 0) return abschnitt >= fahrt.legs.size() - 1 ? getString(R.string.arrived) : getString(R.string.get_off, g.nach.name);
        if (rest == 1) return getString(R.string.next_stop_get_off, g.nach.name);
        return getString(R.string.stops_left, rest, g.nach.name);
    }

    String gleis(Leg g) { return g.track == null || g.track.isEmpty() ? "" : ", " + getString(R.string.track, g.track); }

    // ---------- Ansichten ----------

    void zeige(int m) {
        modus = m;
        suchBox.setVisibility(m == SUCHE ? View.VISIBLE : View.GONE);
        karte.setVisibility(m == KARTE ? View.VISIBLE : View.GONE);
        tafel.setVisibility(m == TAFEL ? View.VISIBLE : View.GONE);
        liste.setVisibility(m == KARTE || m == TAFEL ? View.GONE : View.VISIBLE);
        liste.hint = ""; liste.status("");
        loeschen = false; loeschenFav = false;
        if (m == SUCHE) {
            liste.set(new ArrayList<Punkt.Item>(), 0);
            eingabe.requestFocus();
        } else {
            eingabe.hideKeyboard();
            (m == KARTE ? karte : m == TAFEL ? tafel : liste).requestFocus();
            fuelle();
        }
        karte.invalidate(); tafel.invalidate();
    }

    /** Liste der aktuellen Ansicht neu fuellen; die Items tragen ihr Objekt (bleibt gueltig, wenn Daten neu kommen). */
    void fuelle() {
        List<Punkt.Item> it = new ArrayList<>();
        int sel;
        String hint = "";
        switch (modus) {
            case TREFFER:
                for (Ort o : treffer) it.add(new Punkt.Item(o.name, o.sub, o));
                sel = selTreffer; hint = getString(R.string.hint_results);
                if (einrichtung) liste.status(getString(R.string.setup_home_pick)); // auch ohne Tastenhilfe sichtbar
                break;
            case MENUE:
                it.add(new Punkt.Item(getString(R.string.walk), null, ZU_FUSS));
                it.add(new Punkt.Item(getString(R.string.by_transit), null, MIT_BAHN));
                if (gewaehlt != null && gewaehlt.halt != null) it.add(new Punkt.Item(getString(R.string.departures_here), null, ABFAHRTEN));
                it.add(new Punkt.Item(getString(R.string.save_as_home), null, ALS_ZUHAUSE));
                sel = selMenue;
                break;
            case WEG:
                for (Schritt s : schritte) it.add(new Punkt.Item(s.text, s.m > 0 ? meter(s.m) : null, s));
                sel = selWeg;
                break;
            case FAHRTEN:
                for (Trip t : trips) it.add(new Punkt.Item(hm(t.start) + " – " + hm(t.end), tripSub(t), t));
                sel = selTrip; hint = getString(R.string.hint_trips);
                break;
            case ABSCHNITTE:
                for (Leg g : fahrt == null ? new ArrayList<Leg>() : fahrt.legs) {
                    if (g.fuss()) it.add(new Punkt.Item(getString(R.string.walk_leg, Math.max(1, g.mins), g.nach.name), hm(g.start), g));
                    else {
                        long late = g.plan > 0 ? Math.round((g.start - g.plan) / 60000.0) : 0;
                        String kopf = hm(g.start) + (late >= 1 ? " +" + late : "") + " " + linie(g) + " → " + g.dir;
                        if (g.cancelled) kopf = getString(R.string.cancelled_upper) + " · " + kopf;
                        String sub = getString(R.string.leg_detail, g.von.name + gleis(g), g.nach.name, hm(g.end), g.halte.size() - 1);
                        it.add(new Punkt.Item(kopf, sub, g));
                    }
                }
                sel = selAbschnitt;
                break;
            case FAVORITEN:
                it.add(new Punkt.Item(getString(R.string.nearby), getString(R.string.stops), null));
                for (Ort f : favs) it.add(new Punkt.Item(f.name, getString(R.string.departures), f));
                sel = selFav; hint = getString(R.string.hint_favs);
                break;
            default: return;
        }
        liste.set(it, sel);
        liste.hint = hint;
        liste.invalidate();
    }

    /** Auswahl der aktuellen Liste merken (fuer die Rueckkehr in die Liste). */
    void merkeAuswahl() {
        int s = liste.selected();
        switch (modus) {
            case TREFFER: selTreffer = s; break;
            case MENUE: selMenue = s; break;
            case WEG: selWeg = s; break;
            case FAHRTEN: selTrip = s; break;
            case ABSCHNITTE: selAbschnitt = s; break;
            case FAVORITEN: selFav = s; break;
        }
    }

    String meter(double m) {
        return m < 1000 ? Math.round(m / 10) * 10 + " m" : String.format(Locale.getDefault(), "%.1f km", m / 1000);
    }

    static String dauer(long min) { return min >= 60 ? min / 60 + " h " + min % 60 + " min" : min + " min"; }

    /** Meldung auf der Karte, die nach 3 s verschwindet. */
    void kurz(String s) {
        meldung = s; kurzText = s;
        h.removeCallbacks(meldungWeg);
        h.postDelayed(meldungWeg, 3000);
        karte.invalidate();
    }

    // ---------- Suche (Nominatim fuer Orte, Transitous fuer Haltestellen) ----------

    void suchen() {
        final String q = eingabe.getText().toString().trim();
        if (q.isEmpty() || zu) return;
        eingabe.hideKeyboard();
        liste.status(getString(R.string.searching));
        final double la = ich != null ? ich.getLatitude() : lat, lo = ich != null ? ich.getLongitude() : lon;
        final String sprache = Locale.getDefault().getLanguage();
        final String halteFormat = getString(R.string.stop_distance), nichts = getString(R.string.nothing_found), keine = getString(R.string.common_no_connection);
        pool.execute(() -> {
            final List<Ort> orte = new ArrayList<>(), halte = new ArrayList<>();
            boolean netz = false;
            try {
                String box = (lo - 0.5) + "," + (la + 0.3) + "," + (lo + 0.5) + "," + (la - 0.3);
                JSONArray a = new JSONArray(text(get("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=8&accept-language=" + sprache
                    + "&viewbox=" + box + "&q=" + URLEncoder.encode(q, "UTF-8"))));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    String[] teile = o.getString("display_name").split(", ");
                    String name = o.optString("name", "");
                    if (name.isEmpty()) name = teile[0];
                    String rest = teile.length > 1 ? teile[1] + (teile.length > 2 ? ", " + teile[2] : "") : "";
                    double pla = o.getDouble("lat"), plo = o.getDouble("lon");
                    Ort x = new Ort(name, pla, plo, null);
                    x.sub = meter(abstand(la, lo, pla, plo)) + " · " + rest;
                    orte.add(x);
                }
                netz = true;
            } catch (Exception ignored) { }
            try {
                JSONArray a = new JSONArray(text(get(API + "v1/geocode?type=STOP&language=" + sprache + "&placeBias=5&place="
                    + la + "," + lo + "&text=" + enc(q))));
                for (int i = 0; i < a.length() && halte.size() < 6; i++) {
                    JSONObject o = a.getJSONObject(i);
                    if (!o.has("id") || !o.has("lat")) continue;
                    Ort x = new Ort(o.optString("name"), o.getDouble("lat"), o.getDouble("lon"), o.getString("id"));
                    x.sub = String.format(Locale.getDefault(), halteFormat, meter(abstand(la, lo, x.lat, x.lon)));
                    halte.add(x);
                }
                netz = true;
            } catch (Exception ignored) { }
            // erst drei Haltestellen, dann die Orte, dann die uebrigen Haltestellen
            final List<Ort> r = new ArrayList<>();
            for (int i = 0; i < halte.size() && i < 3; i++) r.add(halte.get(i));
            r.addAll(orte);
            for (int i = 3; i < halte.size(); i++) r.add(halte.get(i));
            final String f = !r.isEmpty() ? "" : netz ? nichts : keine;
            h.post(() -> {
                if (zu) return;
                treffer.clear(); treffer.addAll(r); selTreffer = 0; trefferZurueck = KARTE;
                zeige(TREFFER); liste.status(f);
            });
        });
    }

    /** Haltestellen rund um den Standort (aus der Haltestellenliste: „In der Nähe“). */
    void nahe() {
        if (ich == null) { wartetNahe = true; liste.status(getString(R.string.locating)); ortung(); return; }
        liste.status(getString(R.string.searching_stops));
        final double la = ich.getLatitude(), lo = ich.getLongitude();
        final String halteFormat = getString(R.string.stop_distance), nichts = getString(R.string.nothing_nearby), keine = getString(R.string.common_no_connection);
        pool.execute(() -> {
            final List<Ort> r = new ArrayList<>();
            String f = "";
            try {
                JSONArray a = new JSONArray(text(get(API + "v1/reverse-geocode?type=STOP&place=" + la + "," + lo)));
                for (int i = 0; i < a.length() && r.size() < 8; i++) {
                    JSONObject o = a.getJSONObject(i);
                    if (!o.has("id") || !o.has("lat")) continue;
                    Ort x = new Ort(o.optString("name"), o.getDouble("lat"), o.getDouble("lon"), o.getString("id"));
                    x.sub = String.format(Locale.getDefault(), halteFormat, meter(abstand(la, lo, x.lat, x.lon)));
                    r.add(x);
                }
                if (r.isEmpty()) f = nichts;
            } catch (Exception e) { f = keine; }
            final String fehlerText = f;
            h.post(() -> {
                if (zu) return;
                if (r.isEmpty()) { liste.status(fehlerText); return; }
                treffer.clear(); treffer.addAll(r); selTreffer = 0; trefferZurueck = FAVORITEN;
                zeige(TREFFER); liste.status(fehlerText);
            });
        });
    }

    /** Menue eines Treffers: zu Fuss, Bus und Bahn, Abfahrten (nur Haltestellen), als Zuhause. */
    void menue(Ort o) {
        gewaehlt = o; selMenue = oev ? 1 : 0;
        zeige(MENUE);
        liste.status(o.name);
    }

    void menuePunkt(int was) {
        Ort o = gewaehlt;
        if (o == null) return;
        switch (was) {
            case ZU_FUSS: merkeArt(false); zuFuss(o); break;
            case MIT_BAHN: merkeArt(true); mitBahn(o, 0); break;
            case ABFAHRTEN: oeffneTafel(o, MENUE); break;
            case ALS_ZUHAUSE: zuhauseMerken(o); break;
        }
    }

    void merkeArt(boolean b) { oev = b; prefs.edit().putBoolean("oev", b).apply(); }

    // ---------- Zuhause (gemeinsam mit allen Apps: /sdcard/MP02/zuhause.txt) ----------

    void zuhauseMerken(Ort o) {
        if (o == null) return;
        if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2);
            liste.status(getString(R.string.allow_storage));
            return;
        }
        boolean ok = Zuhause.speichern(o.name, o.lat, o.lon);
        liste.status(getString(ok ? R.string.home_saved : R.string.home_not_saved));
        if (ok && einrichtung) liste.postDelayed(this::finish, 1500); // zurueck zur Ersteinrichtung
    }

    /** 0 auf der Karte (ohne Ziel): nach Hause, zu Fuss oder mit Bus und Bahn (wie zuletzt gewaehlt). */
    void nachHause() {
        Zuhause zh = Zuhause.lesen(this);
        if (zh == null) { kurz(getString(R.string.home_missing)); return; }
        Ort o = new Ort(getString(R.string.common_home), zh.lat, zh.lon, null);
        if (oev) mitBahn(o, 0); else zuFuss(o);
    }

    /** Neues Ziel: alles Alte (Weg, Verbindungen) verwerfen. */
    void setzeZiel(Ort o) {
        ziel = o; planNr++;
        fahrt = null; trips.clear(); prevCursor = nextCursor = null; selTrip = 0;
        route.clear(); schritte.clear(); wartetFahrt = false; ankunft = 0;
        lat = o.lat; lon = o.lon; folgen = false;
        h.removeCallbacks(meldungWeg); meldung = "";
    }

    void zielLoeschen() {
        ziel = null; planNr++;
        fahrt = null; trips.clear(); prevCursor = nextCursor = null;
        route.clear(); schritte.clear(); wartetFahrt = false; ankunft = 0; von = nach = null;
        meldung = "";
        karte.invalidate();
    }

    void zuFuss(Ort o) {
        setzeZiel(o);
        zielOev = false;
        zeige(KARTE);
        if (ich != null) weg(); else { meldung = getString(R.string.locating_then_route); ortung(); karte.invalidate(); }
    }

    void mitBahn(Ort o, long an) {
        setzeZiel(o);
        zielOev = true;
        ankunft = an;
        fahrtenSuchen();
    }

    /** Verbindungen vom Standort zum Ziel; ohne Position erst orten, dann weiter (onLocationChanged). */
    void fahrtenSuchen() {
        if (ziel == null) return;
        if (ich == null) {
            wartetFahrt = true;
            zeige(KARTE);
            meldung = getString(R.string.locating_then_connection); karte.invalidate();
            ortung();
            return;
        }
        von = new Ort(getString(R.string.start_point), ich.getLatitude(), ich.getLongitude(), null);
        nach = ziel;
        fahrt = null; trips.clear(); selTrip = 0; prevCursor = nextCursor = null;
        zeige(FAHRTEN);
        plan(null, -1);
    }

    /** Aus dem Kalender: Terminort in einen Zielpunkt umwandeln, dann Verbindungen mit Ankunft vor Terminbeginn. */
    void kalenderZiel(final String text, final long an) {
        meldung = getString(R.string.searching_place); karte.invalidate();
        Location l = ich != null ? ich : Ortung.letzte(60 * 60000L);
        final String bias = l != null ? "&placeBias=5&place=" + l.getLatitude() + "," + l.getLongitude() : "";
        final String sprache = Locale.getDefault().getLanguage();
        pool.execute(() -> {
            Ort o = null;
            try {
                JSONArray a = new JSONArray(text(get(API + "v1/geocode?language=" + sprache + "&text=" + enc(text) + bias)));
                if (a.length() > 0) {
                    JSONObject x = a.getJSONObject(0);
                    o = new Ort(text, x.getDouble("lat"), x.getDouble("lon"), null);
                }
            } catch (Exception ignored) { }
            final Ort r = o;
            h.post(() -> {
                if (zu) return;
                meldung = "";
                if (r == null) { zeige(SUCHE); eingabe.setText(text); suchen(); return; } // nicht eindeutig: als Suche zeigen
                mitBahn(r, an);
            });
        });
    }

    // ---------- Fussweg (OSRM auf dem Server von OpenStreetMap Deutschland) ----------

    void weg() {
        if (zu || ich == null || ziel == null || ladeWeg || zielOev) return;
        ladeWeg = true;
        letzteNeuberechnung = System.currentTimeMillis();
        meldung = getString(R.string.calculating_route); karte.invalidate();
        final double la = ich.getLatitude(), lo = ich.getLongitude(), zla = ziel.lat, zlo = ziel.lon;
        final int nr = planNr;
        final String keinWeg = getString(R.string.no_route);
        pool.execute(() -> {
            final List<double[]> r = new ArrayList<>();
            final List<Schritt> s = new ArrayList<>();
            String f = "";
            try {
                JSONObject o = new JSONObject(text(get(String.format(Locale.ROOT,
                    "https://routing.openstreetmap.de/routed-foot/route/v1/foot/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
                    lo, la, zlo, zla))));
                JSONObject rt = o.getJSONArray("routes").getJSONObject(0);
                JSONArray g = rt.getJSONObject("geometry").getJSONArray("coordinates");
                for (int i = 0; i < g.length(); i++) r.add(new double[]{g.getJSONArray(i).getDouble(1), g.getJSONArray(i).getDouble(0)});
                JSONArray st = rt.getJSONArray("legs").getJSONObject(0).getJSONArray("steps");
                for (int i = 0; i < st.length(); i++) {
                    JSONObject x = st.getJSONObject(i), m = x.getJSONObject("maneuver");
                    JSONArray p = m.getJSONArray("location");
                    String typ = m.optString("type");
                    s.add(new Schritt(anweisung(typ, m.optString("modifier"), x.optString("name")),
                        p.getDouble(1), p.getDouble(0), x.optDouble("distance", 0), "arrive".equals(typ)));
                }
                f = getString(R.string.walk_summary, meter(rt.optDouble("distance")), Math.max(1, Math.round(rt.optDouble("duration") / 60)));
            } catch (Exception e) { f = keinWeg; }
            final String ergebnis = f;
            h.post(() -> {
                ladeWeg = false;
                if (zu || nr != planNr) return; // Ziel inzwischen geaendert
                if (!r.isEmpty()) {
                    route.clear(); route.addAll(r); schritte.clear(); schritte.addAll(s); schritt = s.size() > 1 ? 1 : 0;
                    if (modus == WEG) { selWeg = liste.selected(); fuelle(); } // offene Liste passt zum neuen Weg
                }
                meldung = ergebnis;
                karte.invalidate();
            });
        });
    }

    String anweisung(String typ, String mod, String name) {
        int wohin;
        switch (mod) {
            case "left": wohin = R.string.turn_left; break;
            case "right": wohin = R.string.turn_right; break;
            case "slight left": wohin = R.string.turn_slight_left; break;
            case "slight right": wohin = R.string.turn_slight_right; break;
            case "sharp left": wohin = R.string.turn_sharp_left; break;
            case "sharp right": wohin = R.string.turn_sharp_right; break;
            case "uturn": wohin = R.string.turn_uturn; break;
            default: wohin = R.string.turn_straight;
        }
        String auf = name == null || name.isEmpty() ? "" : " – " + name;
        switch (typ) {
            case "depart": return getString(R.string.step_depart) + auf;
            case "arrive": return getString(R.string.arrived);
            case "roundabout": case "rotary": return getString(R.string.step_roundabout) + auf;
            default: return getString(wohin) + auf;
        }
    }

    // ---------- Bus und Bahn (Transitous) ----------

    static long iso(String s) {
        if (s == null || s.length() < 19) return 0;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            return f.parse(s.substring(0, 19)).getTime();
        } catch (Exception e) { return 0; }
    }

    static String hm(long t) { return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t)); }

    static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; } }

    /** Google-Polyline (Transitous: Genauigkeit 6 bzw. wie angegeben) in {Breite, Laenge}. */
    static List<double[]> polyline(String s, int genau) {
        List<double[]> r = new ArrayList<>();
        double f = Math.pow(10, genau);
        int i = 0, la = 0, lo = 0, n = s.length();
        while (i < n) {
            int[] v = new int[2];
            for (int j = 0; j < 2; j++) {
                int shift = 0, res = 0, b;
                do {
                    if (i >= n) return r;
                    b = s.charAt(i++) - 63;
                    res |= (b & 0x1f) << shift;
                    shift += 5;
                } while (b >= 0x20);
                v[j] = (res & 1) != 0 ? ~(res >> 1) : (res >> 1);
            }
            la += v[0]; lo += v[1];
            r.add(new double[]{la / f, lo / f});
        }
        return r;
    }

    static Halt halt(JSONObject o, boolean an) {
        return new Halt(o.optString("name"), o.optDouble("lat", Double.NaN), o.optDouble("lon", Double.NaN),
            iso(o.optString(an ? "arrival" : "departure")));
    }

    /** Verbindungen laden. wahl: -1 = nur Liste, 0 = erste auf der Karte zeigen, 1 = letzte auf der Karte zeigen. */
    void plan(final String cursor, final int wahl) {
        if (von == null || nach == null || zu || ladePlan) return;
        ladePlan = true;
        final int nr = planNr;
        final String vonP = von.platz(), nachP = nach.platz();
        final long an = cursor == null ? ankunft : 0;
        final String msg = getString(cursor == null ? R.string.searching_connections : R.string.loading);
        liste.status(msg); meldung = msg; karte.invalidate();
        final String sprache = Locale.getDefault().getLanguage();
        final String keine = getString(R.string.no_connection_found), dienst = getString(R.string.service_unreachable);
        pool.execute(() -> {
            final List<Trip> r = new ArrayList<>();
            String err = "", pc = null, nc = null;
            try {
                String u = API + "v5/plan?numItineraries=6&language=" + sprache + "&fromPlace=" + enc(vonP) + "&toPlace=" + enc(nachP);
                if (cursor != null) u += "&pageCursor=" + enc(cursor);
                else if (an > 0) {
                    SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
                    f.setTimeZone(TimeZone.getTimeZone("UTC"));
                    u += "&arriveBy=true&time=" + enc(f.format(new Date(an - 5 * 60000L)));
                }
                JSONObject o = new JSONObject(text(get(u)));
                pc = o.optString("previousPageCursor", null);
                nc = o.optString("nextPageCursor", null);
                JSONArray its = o.getJSONArray("itineraries");
                for (int i = 0; i < its.length(); i++) {
                    JSONObject it = its.getJSONObject(i);
                    Trip t = new Trip();
                    t.start = iso(it.optString("startTime"));
                    t.end = iso(it.optString("endTime"));
                    t.transfers = it.optInt("transfers");
                    JSONArray ls = it.getJSONArray("legs");
                    for (int j = 0; j < ls.length(); j++) {
                        JSONObject l = ls.getJSONObject(j);
                        Leg g = new Leg();
                        g.mode = l.optString("mode", "");
                        g.line = l.optString("routeShortName", "");
                        if (g.line.isEmpty()) g.line = l.optString("displayName", "");
                        g.dir = l.optString("headsign", "");
                        g.von = halt(l.getJSONObject("from"), false);
                        g.nach = halt(l.getJSONObject("to"), true);
                        g.track = l.getJSONObject("from").optString("track", "");
                        g.start = iso(l.optString("startTime"));
                        g.plan = iso(l.optString("scheduledStartTime"));
                        g.end = iso(l.optString("endTime"));
                        g.mins = (int) Math.round(l.optDouble("duration", 0) / 60.0);
                        g.cancelled = l.optBoolean("cancelled");
                        JSONArray zs = l.optJSONArray("intermediateStops");
                        boolean fahrzeug = !"WALK".equals(g.mode) && !"BIKE".equals(g.mode) && !"CAR".equals(g.mode);
                        g.fahrzeug = fahrzeug;
                        if (fahrzeug) {
                            g.halte.add(g.von);
                            if (zs != null) for (int q = 0; q < zs.length(); q++) g.halte.add(halt(zs.getJSONObject(q), true));
                            g.halte.add(g.nach);
                            for (int q = g.halte.size() - 1; q >= 0; q--) if (Double.isNaN(g.halte.get(q).lat)) g.halte.remove(q);
                        }
                        JSONObject geo = l.optJSONObject("legGeometry");
                        if (geo != null) g.form.addAll(polyline(geo.optString("points", ""), geo.optInt("precision", 6)));
                        if (g.form.size() < 2) {
                            g.form.clear();
                            if (fahrzeug) for (Halt s : g.halte) g.form.add(new double[]{s.lat, s.lon});
                            else if (!Double.isNaN(g.von.lat) && !Double.isNaN(g.nach.lat)) {
                                g.form.add(new double[]{g.von.lat, g.von.lon}); g.form.add(new double[]{g.nach.lat, g.nach.lon});
                            }
                        }
                        t.legs.add(g);
                    }
                    if (!t.legs.isEmpty()) {
                        for (Leg g : t.legs) if (!g.fuss()) { t.plan = g.plan; break; }
                        r.add(t);
                    }
                }
                if (r.isEmpty()) err = keine;
            } catch (Exception e) { err = dienst; }
            final String m = err, p = pc, n = nc;
            h.post(() -> {
                ladePlan = false;
                if (zu || nr != planNr) return; // Ziel inzwischen geaendert oder geloescht
                if (meldung.equals(msg)) meldung = "";
                if (!r.isEmpty()) {
                    trips.clear(); trips.addAll(r); prevCursor = p; nextCursor = n;
                    if (wahl >= 0) { selTrip = wahl == 0 ? 0 : trips.size() - 1; zeigeFahrt(trips.get(selTrip)); }
                    else { selTrip = 0; if (modus == FAHRTEN) fuelle(); }
                }
                liste.status(m);
                if (!m.isEmpty() && modus == KARTE) kurz(m);
                karte.invalidate();
            });
        });
    }

    /** Verbindung auf der Karte zeigen, ganzen Weg ins Bild, Fuehrung ab dem ersten Abschnitt. */
    void zeigeFahrt(Trip t) {
        fahrt = t; abschnitt = 0; halt = 0;
        route.clear(); schritte.clear();
        List<double[]> alle = new ArrayList<>();
        for (Leg g : t.legs) alle.addAll(g.form);
        passend(alle);
        zeige(KARTE);
        fuehreFahrt();
        karte.invalidate();
    }

    /** 4/6 auf der Karte: vorige/naechste Verbindung, am Ende der Liste frueher/spaeter nachladen. */
    void blaettern(int d) {
        int n = selTrip + d;
        if (n >= 0 && n < trips.size()) { selTrip = n; zeigeFahrt(trips.get(n)); }
        else if (d < 0 && prevCursor != null) plan(prevCursor, 1);
        else if (d > 0 && nextCursor != null) plan(nextCursor, 0);
    }

    /** 5: Rueckfahrt (Start und Ziel tauschen). */
    void rueckfahrt() {
        if (von == null || nach == null || ladePlan) return;
        Ort a = von; von = nach; nach = a;
        ziel = nach; planNr++;
        ankunft = 0; fahrt = null; trips.clear(); selTrip = 0; prevCursor = nextCursor = null;
        zeige(FAHRTEN);
        plan(null, -1);
    }

    /** Karte so legen, dass alle Punkte zu sehen sind. */
    void passend(List<double[]> pts) {
        if (pts.isEmpty()) return;
        double a = 90, b = -90, c = 180, d = -180;
        for (double[] p : pts) {
            if (Double.isNaN(p[0]) || Double.isNaN(p[1])) continue;
            a = Math.min(a, p[0]); b = Math.max(b, p[0]); c = Math.min(c, p[1]); d = Math.max(d, p[1]);
        }
        if (a > b) return;
        int W = karte.getWidth() > 0 ? karte.getWidth() : 320, H = karte.getHeight() > 0 ? karte.getHeight() : 240;
        int zz = 16;
        for (; zz > 4; zz--) {
            double w = 256 * Math.pow(2, zz);
            if (lonX(d, w) - lonX(c, w) < W - 40 && latY(a, w) - latY(b, w) < H - 90) break;
        }
        double w = 256 * Math.pow(2, zz);
        double x = (lonX(c, w) + lonX(d, w)) / 2, y = (latY(a, w) + latY(b, w)) / 2;
        lon = x / w * 360 - 180;
        lat = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y / w))));
        z = zz; folgen = false;
    }

    String artName(String m) {
        switch (m) {
            case "WALK": return getString(R.string.mode_walk);
            case "BUS": case "COACH": return getString(R.string.mode_bus);
            case "TRAM": return getString(R.string.mode_tram);
            case "SUBWAY": case "METRO": return getString(R.string.mode_subway);
            case "FERRY": return getString(R.string.mode_ferry);
            case "RAIL": case "REGIONAL_RAIL": case "REGIONAL_FAST_RAIL": case "HIGHSPEED_RAIL": case "LONG_DISTANCE":
            case "NIGHT_RAIL": case "SUBURBAN": return getString(R.string.mode_train);
            default: return m.isEmpty() ? "?" : m.substring(0, 1) + m.substring(1).toLowerCase(Locale.ROOT);
        }
    }

    /** Linienname kurz (fuer Kaestchen und Uebersicht): „16“, „S1“, sonst die Art. */
    String linieKurz(Leg g) { return g.line == null || g.line.isEmpty() ? artName(g.mode) : g.line; }

    /** Linienname fuer Saetze: „Tram 16“, „Bus 60“, „S1“. */
    String linie(Leg g) {
        String l = g.line == null ? "" : g.line.trim(), art = artName(g.mode);
        if (l.isEmpty()) return art;
        if (("BUS".equals(g.mode) || "TRAM".equals(g.mode)) && !l.toLowerCase(Locale.ROOT).startsWith(art.toLowerCase(Locale.ROOT))) return art + " " + l;
        return l;
    }

    String tripSub(Trip t) {
        StringBuilder sb = new StringBuilder();
        for (Leg g : t.legs) {
            if (g.fuss()) continue;
            if (sb.length() > 0) sb.append(" › ");
            sb.append(linieKurz(g));
        }
        if (sb.length() == 0) sb.append(getString(R.string.mode_walk));
        sb.append(" · ").append(dauer((t.end - t.start) / 60000));
        sb.append(" · ").append(t.transfers == 0 ? getString(R.string.direct) : getString(R.string.transfers, t.transfers));
        long late = 0;
        for (Leg g : t.legs) if (!g.fuss()) { late = g.plan > 0 ? Math.round((g.start - g.plan) / 60000.0) : 0; break; }
        if (late >= 1) sb.append(" · +").append(late);
        return sb.toString();
    }

    // ---------- Haltestellen (Favoriten) und Tafel ----------

    void leseFavs() {
        favs.clear();
        try {
            JSONArray a = new JSONArray(prefs.getString("favs", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONArray x = a.getJSONArray(i);
                favs.add(new Ort(x.getString(1), x.optDouble(2, Double.NaN), x.optDouble(3, Double.NaN), x.getString(0)));
            }
        } catch (Exception ignored) { }
    }

    void schreibeFavs() {
        JSONArray a = new JSONArray();
        for (Ort f : favs) {
            JSONArray x = new JSONArray().put(f.halt).put(f.name);
            try { x.put(f.lat).put(f.lon); } catch (Exception ignored) { } // NaN (unbekannt) wird nicht gespeichert
            a.put(x);
        }
        prefs.edit().putString("favs", a.toString()).apply();
    }

    /** Geoeffnete Tafeln kommen in die Haltestellenliste (wie frueher in Abfahrten). */
    void merkeHalt(Ort o) {
        if (o.halt == null) return;
        for (Ort x : favs) if (x.halt.equals(o.halt)) return;
        favs.add(new Ort(o.name, o.lat, o.lon, o.halt));
        schreibeFavs();
    }

    void oeffneTafel(Ort o, int zurueck) {
        if (o.halt == null) return;
        merkeHalt(o);
        tafelHalt = o; tafelZurueck = zurueck;
        deps.clear(); scroll = 0; tafelStand = 0; tafelVersuch = 0; tafelStatus = "";
        zeige(TAFEL);
        ladeTafel();
    }

    void ladeTafel() {
        if (tafelHalt == null || tafelHalt.halt == null || ladeTafel || zu) return;
        ladeTafel = true;
        tafelVersuch = System.currentTimeMillis();
        if (deps.isEmpty()) tafelStatus = getString(R.string.loading);
        tafel.invalidate();
        final String id = tafelHalt.halt, sprache = Locale.getDefault().getLanguage();
        final String alt = getString(R.string.no_connection_old_data);
        pool.execute(() -> {
            final List<Dep> r = new ArrayList<>();
            String err = "";
            try {
                JSONObject o = new JSONObject(text(get(API + "v1/stoptimes?n=40&language=" + sprache + "&stopId=" + enc(id))));
                JSONArray a = o.getJSONArray("stopTimes");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject s = a.getJSONObject(i), p = s.getJSONObject("place");
                    Dep d = new Dep();
                    d.line = s.optString("routeShortName", "");
                    if (d.line.isEmpty()) d.line = s.optString("displayName", "?");
                    d.dir = s.optString("headsign");
                    d.when = iso(p.optString("departure"));
                    d.plan = iso(p.optString("scheduledDeparture"));
                    d.cancelled = s.optBoolean("cancelled") || p.optBoolean("cancelled");
                    d.track = p.optString("track", "");
                    if (d.when > 0) r.add(d);
                }
            } catch (Exception e) { err = alt; }
            final String m = err;
            h.post(() -> {
                ladeTafel = false;
                if (zu || tafelHalt == null || !id.equals(tafelHalt.halt)) return;
                if (m.isEmpty()) { deps.clear(); deps.addAll(r); tafelStand = System.currentTimeMillis(); }
                tafelStatus = m;
                tafel.invalidate();
            });
        });
    }

    // ---------- Netz ----------

    static HttpURLConnection get(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setRequestProperty("User-Agent", UA);
        c.setConnectTimeout(8000); c.setReadTimeout(12000);
        if (c.getResponseCode() != 200) { c.disconnect(); throw new Exception("HTTP " + c.getResponseCode()); }
        return c;
    }

    static byte[] lies(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        return o.toByteArray();
    }

    static byte[] bytes(HttpURLConnection c) throws Exception {
        try (InputStream in = c.getInputStream()) { return lies(in); } finally { c.disconnect(); }
    }

    static String text(HttpURLConnection c) throws Exception { return new String(bytes(c), "UTF-8"); }

    /** Esri Dark Gray Canvas (frei, ohne Schluessel): Grundkarte und Strassennamen als zwei PNG.
     *  Beide werden so gespeichert, wie sie kommen (kein Neu-Kodieren), und einmal zu einem Bild verschmolzen. */
    Bitmap esri(int z, int x, int y, File grund, File namen) throws Exception {
        byte[] g = bytes(get(String.format(Locale.ROOT, ESRI, "World_Dark_Gray_Base", z, y, x)));
        Bitmap b = dekodiere(g);
        if (b == null) throw new Exception("Kachel kaputt");
        try {
            byte[] r = bytes(get(String.format(Locale.ROOT, ESRI, "World_Dark_Gray_Reference", z, y, x)));
            Bitmap n = BitmapFactory.decodeByteArray(r, 0, r.length);
            if (n != null) {
                new Canvas(b).drawBitmap(n, 0, 0, null); n.recycle();
                schreibe(namen, r); schreibe(grund, g); // nur vollstaendige Kacheln auf Dauer speichern
            }
        } catch (Exception ignored) { } // ohne Namen ist die Karte trotzdem brauchbar (dann nur im Speicher)
        return b;
    }

    static Bitmap dekodiere(byte[] d) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true; o.inPreferredConfig = Bitmap.Config.ARGB_8888; // direkt beschreibbar, keine Kopie
        return BitmapFactory.decodeByteArray(d, 0, d.length, o);
    }

    static Bitmap dekodiere(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true; o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    static void schreibe(File f, byte[] d) {
        File t = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(d); } catch (Exception e) { t.delete(); return; }
        if (!t.renameTo(f)) t.delete();
    }

    /** Ladeauftrag fuer eine Kachel; laeuft im Kachel-Thread. */
    final class Lade implements Runnable {
        final String k; final int z, x, y;
        Lade(String k, int z, int x, int y) { this.k = k; this.z = z; this.x = x; this.y = y; }
        @Override public void run() {
            Bitmap bm = null;
            try {
                if (zu || !sichtbar.contains(k)) return; // inzwischen weggeschoben oder anderer Zoom: nicht laden
                File g = new File(kacheln, k + "_g.png"), n = new File(kacheln, k + "_n.png");
                if (g.exists() && System.currentTimeMillis() - g.lastModified() < 30L * 86400000L) {
                    bm = dekodiere(g);
                    if (bm != null && n.exists()) {
                        Bitmap nb = BitmapFactory.decodeFile(n.getPath());
                        if (nb != null) { new Canvas(bm).drawBitmap(nb, 0, 0, null); nb.recycle(); }
                    }
                }
                if (bm == null) bm = esri(z, x, y, g, n);
            } catch (Exception ignored) { bm = null;
            } finally {
                final Bitmap fb = bm;
                if (!zu) h.post(() -> geladen(k, fb));
                else laedt.remove(k);
            }
        }
    }

    /** Im UI-Thread: Ergebnis eintragen. Nur bei Erfolg neu zeichnen; Fehler merken und erst spaeter erneut versuchen. */
    void geladen(String k, Bitmap b) {
        laedt.remove(k);
        if (b != null) {
            fehler.remove(k);
            cache.put(k, b);
            if (sichtbar.contains(k)) karte.invalidate();
        } else if (sichtbar.contains(k)) { // uebersprungene (unsichtbare) Kacheln zaehlen nicht als Fehler
            long[] f = fehler.get(k);
            long pause = f == null ? 60000 : Math.min(300000, f[1] * 2); // 1 min, 2 min, 4 min, dann 5 min
            fehler.put(k, new long[]{android.os.SystemClock.uptimeMillis() + pause, pause});
            if (fehler.size() > 200) fehler.clear();
        }
    }

    /** Kachel aus Speicher, sonst im Hintergrund aus Datei (hoechstens 30 Tage alt) oder Netz holen. */
    Bitmap kachel(final int z, final int x, final int y) {
        final String k = z + "_" + x + "_" + y;
        Bitmap b = cache.get(k);
        if (b != null || zu) return b;
        long jetzt = android.os.SystemClock.uptimeMillis();
        long[] f = fehler.get(k);
        if (f != null && jetzt < f[0]) return null; // fehlgeschlagen: Pause abwarten, nicht bei jedem Zeichnen neu
        if (jetzt < kachelnAb) { h.removeCallbacks(spaeter); h.postAtTime(spaeter, kachelnAb); return null; }
        if (!laedt.add(k)) return null;
        try { kachelPool.execute(new Lade(k, z, x, y)); } catch (Exception e) { laedt.remove(k); }
        return null;
    }

    // ---------- Tasten ----------

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        boolean punkt = c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER;
        if (modus == SUCHE) {
            if (c == KeyEvent.KEYCODE_BACK) { zeige(KARTE); return true; }
            if (punkt) { suchen(); return true; }
            return super.onKeyDown(c, e);
        }
        if (modus == TAFEL) {
            switch (c) {
                case KeyEvent.KEYCODE_DPAD_UP: scroll = Math.max(0, scroll - 1); tafel.invalidate(); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: scroll = Math.min(Math.max(0, deps.size() - 1), scroll + 1); tafel.invalidate(); return true;
                case KeyEvent.KEYCODE_STAR: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: ladeTafel(); return true;
                case KeyEvent.KEYCODE_BACK: zeige(tafelZurueck); return true;
            }
            return super.onKeyDown(c, e);
        }
        if (modus != KARTE) { // Listen
            if (c != KeyEvent.KEYCODE_0) loeschenFav = false;
            switch (c) {
                case KeyEvent.KEYCODE_DPAD_UP: liste.move(-1); merkeAuswahl(); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: liste.move(1); merkeAuswahl(); return true;
                case KeyEvent.KEYCODE_BACK: zeige(modus == MENUE ? TREFFER : modus == TREFFER ? trefferZurueck : KARTE); return true;
                case KeyEvent.KEYCODE_POUND: zeige(SUCHE); return true;
            }
            if (punkt) { zeileGewaehlt(); return true; }
            if (modus == TREFFER && c == KeyEvent.KEYCODE_0) { // Kuerzel: Treffer gleich als Zuhause speichern
                Punkt.Item it = liste.current();
                if (it != null && it.tag instanceof Ort) zuhauseMerken((Ort) it.tag);
                return true;
            }
            if (modus == FAVORITEN && c == KeyEvent.KEYCODE_0) {
                int s = liste.selected();
                if (s > 0 && s <= favs.size()) {
                    if (loeschenFav) {
                        favs.remove(s - 1); schreibeFavs(); loeschenFav = false;
                        selFav = Math.max(0, s - 1); fuelle(); liste.status(getString(R.string.removed));
                    } else { loeschenFav = true; liste.status(getString(R.string.press_0_again_remove)); }
                }
                return true;
            }
            if (modus == FAHRTEN) {
                switch (c) {
                    case KeyEvent.KEYCODE_4: if (prevCursor != null) plan(prevCursor, -1); return true;
                    case KeyEvent.KEYCODE_6: if (nextCursor != null) plan(nextCursor, -1); return true;
                    case KeyEvent.KEYCODE_5: rueckfahrt(); return true;
                    case KeyEvent.KEYCODE_STAR: plan(null, -1); return true;
                }
            }
            return super.onKeyDown(c, e);
        }
        // Karte
        double d = 80;
        boolean mitFahrt = fahrt != null;
        if (c != KeyEvent.KEYCODE_0 && loeschen) { loeschen = false; if (meldung.equals(getString(R.string.press_0_again_delete))) meldung = ""; }
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP: schiebe(0, -d); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_8: schiebe(0, d); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: schiebe(-d, 0); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: schiebe(d, 0); return true;
            case KeyEvent.KEYCODE_4: if (mitFahrt) blaettern(-1); else schiebe(-d, 0); return true;
            case KeyEvent.KEYCODE_6: if (mitFahrt) blaettern(1); else schiebe(d, 0); return true;
            case KeyEvent.KEYCODE_1: z = Math.max(4, z - 1); karte.invalidate(); return true;
            case KeyEvent.KEYCODE_3: z = Math.min(16, z + 1); karte.invalidate(); return true;
            case KeyEvent.KEYCODE_5: if (mitFahrt) rueckfahrt(); else zuMir(); return true;
            case KeyEvent.KEYCODE_STAR: zuMir(); return true;
            case KeyEvent.KEYCODE_POUND: zeige(SUCHE); return true;
            case KeyEvent.KEYCODE_2: zeige(FAVORITEN); return true;
            case KeyEvent.KEYCODE_7: // zu Fuss <-> Bus und Bahn; mit Ziel gleich neu berechnen
                merkeArt(!oev);
                if (ziel != null) { Ort o = ziel; if (oev) mitBahn(o, 0); else zuFuss(o); }
                kurz(getString(oev ? R.string.mode_now_transit : R.string.mode_now_walk));
                return true;
            case KeyEvent.KEYCODE_0: // ohne Ziel: nach Hause; mit Ziel: loeschen wie ueberall mit 0 zweimal
                if (ziel == null && route.isEmpty() && fahrt == null) { nachHause(); return true; }
                if (!loeschen) { loeschen = true; h.removeCallbacks(meldungWeg); meldung = getString(R.string.press_0_again_delete); karte.invalidate(); return true; }
                loeschen = false; zielLoeschen(); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (fahrt != null) { selAbschnitt = Math.min(abschnitt, fahrt.legs.size() - 1); zeige(ABSCHNITTE); }
                else if (!schritte.isEmpty()) { selWeg = schritt; zeige(WEG); }
                else if (!trips.isEmpty()) zeige(FAHRTEN);
                else zeige(SUCHE);
                return true;
        }
        return super.onKeyDown(c, e);
    }

    /** Punkt in einer Liste. */
    void zeileGewaehlt() {
        Punkt.Item it = liste.current();
        switch (modus) {
            case TREFFER: if (it != null && it.tag instanceof Ort) menue((Ort) it.tag); break;
            case MENUE: if (it != null && it.tag instanceof Integer) menuePunkt((Integer) it.tag); break;
            case WEG:
                if (it != null && it.tag instanceof Schritt) { Schritt s = (Schritt) it.tag; lat = s.lat; lon = s.lon; folgen = false; zeige(KARTE); }
                break;
            case FAHRTEN:
                if (it != null && it.tag instanceof Trip) { selTrip = liste.selected(); zeigeFahrt((Trip) it.tag); }
                break;
            case ABSCHNITTE:
                if (it != null && it.tag instanceof Leg) {
                    Leg g = (Leg) it.tag;
                    if (!Double.isNaN(g.von.lat)) { lat = g.von.lat; lon = g.von.lon; folgen = false; }
                    zeige(KARTE);
                }
                break;
            case FAVORITEN:
                if (liste.selected() == 0) nahe();
                else if (it != null && it.tag instanceof Ort) oeffneTafel((Ort) it.tag, FAVORITEN);
                break;
        }
    }

    void zuMir() {
        folgen = true;
        if (ich != null) { lat = ich.getLatitude(); lon = ich.getLongitude(); }
        else { meldung = getString(R.string.locating); ortung(); }
        karte.invalidate();
    }

    void schiebe(double dx, double dy) {
        folgen = false;
        double w = 256 * Math.pow(2, z);
        double x = lonX(lon, w) + dx, y = latY(lat, w) + dy;
        lon = x / w * 360 - 180;
        lat = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y / w))));
        karte.invalidate();
    }

    static double lonX(double lon, double w) { return (lon + 180) / 360 * w; }
    static double latY(double lat, double w) {
        double r = Math.toRadians(lat);
        return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * w;
    }


    // ---------- Zeichnen ----------

    /** Linie als umrandetes Kaestchen (Tafel und Karte); gibt die Breite zurueck. x = linker Rand, y = Grundlinie. */
    static float kaestchen(Canvas c, Paint p, RectF r, String line, float x, float y, float size, float k, boolean aus, boolean fuellen) {
        p.setTextSize(size * k);
        if (line.length() > 6) line = line.substring(0, 6);
        float lw = Math.max(size * 2.2f * k, p.measureText(line) + 10);
        r.set(x, y - size * 1.05f * k, x + lw, y + size * 0.35f * k);
        if (fuellen) { p.setStyle(Paint.Style.FILL); p.setColor(Punkt.BG); c.drawRoundRect(r, 4, 4, p); }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(aus ? BLASS : Punkt.FG);
        c.drawRoundRect(r, 4, 4, p);
        p.setStyle(Paint.Style.FILL);
        c.drawText(line, x + (lw - p.measureText(line)) / 2, y, p);
        return lw;
    }

    final class Karte extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), bild = new Paint(Paint.FILTER_BITMAP_FLAG);
        final Path linie = new Path();
        final RectF r = new RectF();
        final float k;
        final DashPathEffect punkte;

        Karte(Context c) {
            super(c);
            k = Punkt.scale(c);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            p.setTypeface(Punkt.FONT);
            punkte = new DashPathEffect(new float[]{0.1f, 8 * k}, 0); // mit runden Enden: Punkte
        }

        float px(double lo, double w, double ox) { return (float) (lonX(lo, w) - ox); }
        float py(double la, double w, double oy) { return (float) (latY(la, w) - oy); }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(Punkt.BG);
            int W = getWidth(), H = getHeight();
            double n = Math.pow(2, z), w = 256 * n;
            double ox = lonX(lon, w) - W / 2.0, oy = latY(lat, w) - H / 2.0;
            int x0 = (int) Math.floor(ox / 256), x1 = (int) Math.floor((ox + W) / 256);
            int y0 = (int) Math.floor(oy / 256), y1 = (int) Math.floor((oy + H) / 256);
            Set<String> jetzt = new HashSet<>();
            for (int tx = x0; tx <= x1; tx++)
                for (int ty = y0; ty <= y1; ty++)
                    if (ty >= 0 && ty < n) jetzt.add(z + "_" + (int) (((tx % n) + n) % n) + "_" + ty);
            sichtbar = jetzt; // der Lade-Thread ueberspringt alles, was nicht mehr hierin steht
            for (int tx = x0; tx <= x1; tx++)
                for (int ty = y0; ty <= y1; ty++) {
                    if (ty < 0 || ty >= n) continue;
                    int wx = (int) (((tx % n) + n) % n);
                    Bitmap b = kachel(z, wx, ty);
                    if (b != null) c.drawBitmap(b, (float) (tx * 256 - ox), (float) (ty * 256 - oy), bild);
                }
            p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(Punkt.FG);
            if (route.size() > 1) {
                linie.reset();
                for (int i = 0; i < route.size(); i++) {
                    float x = px(route.get(i)[1], w, ox), y = py(route.get(i)[0], w, oy);
                    if (i == 0) linie.moveTo(x, y); else linie.lineTo(x, y);
                }
                p.setStrokeWidth(4 * k);
                c.drawPath(linie, p);
            }
            if (fahrt != null) fahrt(c, w, ox, oy);
            if (ziel != null) {
                float x = px(ziel.lon, w, ox), y = py(ziel.lat, w, oy);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3 * k); p.setColor(Punkt.FG); p.setPathEffect(null);
                c.drawCircle(x, y, 9 * k, p);
            }
            p.setStyle(Paint.Style.FILL);
            if (ich != null) {
                float x = px(ich.getLongitude(), w, ox), y = py(ich.getLatitude(), w, oy);
                double mProPx = 156543.03 * Math.cos(Math.toRadians(ich.getLatitude())) / n;
                float rr = (float) Math.min(W, ich.getAccuracy() / mProPx);
                p.setColor(Punkt.FAINT); c.drawCircle(x, y, rr, p);
                p.setColor(Punkt.BG); c.drawCircle(x, y, 8 * k, p);
                p.setColor(Punkt.FG); c.drawCircle(x, y, 6 * k, p);
            }
            String oben = "";
            if (fahrt != null) oben = hm(fahrt.start) + " – " + hm(fahrt.end) + (ziel != null ? " · " + ziel.name : "");
            else if (ziel != null) oben = ziel.name;
            String unten = meldung;
            boolean laeuft = meldung.endsWith("…") || loeschen;
            if (!laeuft && fahrt != null) unten = fahrtText();
            else if (!laeuft && !schritte.isEmpty() && ich != null && schritt < schritte.size()) {
                Schritt s = schritte.get(schritt);
                String m = meter(abstand(ich.getLatitude(), ich.getLongitude(), s.lat, s.lon));
                unten = getString(s.ende ? R.string.destination_in : R.string.in_distance, m, s.text);
            }
            if (!oben.isEmpty()) band(c, oben, 0, 30 * k, 17, Punkt.DIM, W);
            if (unten != null && !unten.isEmpty()) band(c, unten, H - 36 * k, H, 20, Punkt.FG, W);
            else {
                p.setTextSize(10 * k); p.setColor(Punkt.DIM);
                String q = "Esri, HERE, Garmin, © OpenStreetMap";
                c.drawText(q, W - p.measureText(q) - 4, H - 4, p);
            }
        }

        /** Verbindung: Fusswege gepunktet, Fahrten durchgezogen, Halte als kleine Punkte, Liniennamen in Kaestchen. */
        void fahrt(Canvas c, double w, double ox, double oy) {
            for (Leg g : fahrt.legs) {
                if (g.form.size() < 2) continue;
                linie.reset();
                for (int i = 0; i < g.form.size(); i++) {
                    float x = px(g.form.get(i)[1], w, ox), y = py(g.form.get(i)[0], w, oy);
                    if (i == 0) linie.moveTo(x, y); else linie.lineTo(x, y);
                }
                p.setStyle(Paint.Style.STROKE); p.setColor(Punkt.FG);
                if (g.fuss()) { p.setStrokeWidth(4 * k); p.setPathEffect(punkte); }
                else { p.setStrokeWidth(4 * k); p.setPathEffect(null); }
                c.drawPath(linie, p);
            }
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
            for (Leg g : fahrt.legs) {
                if (g.fuss()) continue;
                for (Halt s : g.halte) {
                    float x = px(s.lon, w, ox), y = py(s.lat, w, oy);
                    p.setColor(Punkt.BG); c.drawCircle(x, y, 4.5f * k, p);
                    p.setColor(Punkt.FG); c.drawCircle(x, y, 2.5f * k, p);
                }
            }
            p.setTypeface(Typeface.create(Punkt.FONT, Typeface.BOLD));
            for (Leg g : fahrt.legs) {
                if (g.fuss() || g.form.isEmpty()) continue;
                double[] m = g.form.get(g.form.size() / 2);
                float x = px(m[1], w, ox), y = py(m[0], w, oy);
                String l = linieKurz(g);
                p.setTextSize(13 * k);
                float lw = Math.max(13 * 2.2f * k, p.measureText(l.length() > 6 ? l.substring(0, 6) : l) + 10);
                kaestchen(c, p, r, l, x - lw / 2, y + 5 * k, 13, k, g.cancelled, true);
            }
            p.setTypeface(Punkt.FONT);
        }

        void band(Canvas c, String s, float top, float bottom, int size, int farbe, int W) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xe6000000 | (Punkt.BG & 0xffffff)); c.drawRect(0, top, W, bottom, p);
            p.setTextSize(size * k); p.setColor(farbe);
            c.drawText(Punkt.fit(p, s, W - 2 * Punkt.FOCUS_X - 4), Punkt.FOCUS_X + 2, bottom - (bottom - top - size * k * 0.72f) / 2, p);
        }
    }

    /** Abfahrtstafel einer Haltestelle (wie frueher in Abfahrten): Linie, Richtung, Gleis, Minuten, Verspaetung. */
    final class Tafel extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF();
        final float k;
        final Typeface font = Punkt.FONT, bold = Typeface.create(Punkt.FONT, Typeface.BOLD);

        Tafel(Context c) { super(c); k = Punkt.scale(c); setFocusable(true); setDefaultFocusHighlightEnabled(false); }

        void text(Canvas c, String s, float x, float y, float size, int col, Typeface t, float maxW) {
            p.setTypeface(t); p.setTextSize(size * k); p.setColor(col); p.setStyle(Paint.Style.FILL);
            c.drawText(Punkt.fit(p, s, maxW), x, y, p);
        }

        float textW(String s, float size, Typeface t) { p.setTypeface(t); p.setTextSize(size * k); return p.measureText(s); }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(Punkt.BG);
            if (tafelHalt == null) return;
            float w = getWidth();
            text(c, tafelHalt.name, 44, 28 * k, 21, Punkt.FG, font, w - 56);
            long now = System.currentTimeMillis();
            String head = tafelStatus.isEmpty() ? (tafelStand > 0 ? getString(R.string.as_of, hm(tafelStand)) : "") : tafelStatus;
            text(c, head, 44, 46 * k, 13, Punkt.DIM, font, w - 56);
            int rowH = (int) (32 * k);
            float top = 56 * k;
            int vis = Math.max(1, (int) ((getHeight() - top) / rowH));
            List<Dep> live = new ArrayList<>();
            for (Dep d : deps) if (d.when > now - 30000) live.add(d);
            int first = Math.min(scroll, Math.max(0, live.size() - vis));
            for (int i = first; i < live.size() && i < first + vis; i++) {
                Dep d = live.get(i);
                float y = top + (i - first) * rowH + 22 * k;
                p.setTypeface(bold);
                float lw = kaestchen(c, p, r, d.line, 10, y, 15, k, d.cancelled, false);
                long min = Math.round((d.when - now) / 60000.0);
                String t = d.cancelled ? getString(R.string.cancelled) : min <= 0 ? getString(R.string.now) : min < 60 ? min + " min" : hm(d.when);
                float tw = textW(t, 17, font);
                text(c, t, w - 10 - tw, y, 17, d.cancelled ? Punkt.DIM : Punkt.FG, font, tw + 1);
                long late = d.plan > 0 ? Math.round((d.when - d.plan) / 60000.0) : 0;
                float lateW = 0;
                if (!d.cancelled && late >= 1) {
                    String l = "+" + late;
                    lateW = textW(l, 13, bold) + 6;
                    text(c, l, w - 10 - tw - lateW, y, 13, Punkt.FG, bold, lateW);
                }
                String dir = d.dir + (d.track.isEmpty() ? "" : " · " + getString(R.string.track, d.track));
                text(c, dir, 18 + lw, y, 16, d.cancelled ? BLASS : Punkt.DIM, font, w - 28 - lw - tw - lateW - 8);
            }
            if (live.isEmpty() && !ladeTafel && tafelStatus.isEmpty()) text(c, getString(R.string.no_departures), 44, 90 * k, 18, Punkt.DIM, font, w - 56);
        }
    }
}
