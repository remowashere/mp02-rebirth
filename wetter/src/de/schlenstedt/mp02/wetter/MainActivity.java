package de.schlenstedt.mp02.wetter;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.WindowManager;
import de.schlenstedt.mp02.ui.Punkt;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Wetter im Stil des Punkt-Menues. Daten: Open-Meteo (frei, ohne Konto).
 * Erste Ansicht wie der Punkt-Sperrbildschirm: grosse Temperatur, darunter eine schlichte 24-Stunden-Kurve
 * (weisse Linie = Temperatur, graue Balken = Regenwahrscheinlichkeit). Runter = 7 Tage als Liste, hoch = zurueck.
 * 1/3 = Ort wechseln, 0 = Wetter hier (einmalige Ortung), * = neu laden.
 * Orte stehen in den Einstellungen der App (Voreinstellung Leipzig); neue per Datei Download/orte.txt („Name“ je Zeile).
 * Abgerufen wird nur beim Oeffnen und hoechstens alle 30 Minuten; im Hintergrund laeuft nichts.
 */
public class MainActivity extends Activity {
    /** Wettercodes (WMO 0–99) als Text: res/values/strings.xml und values-de, Liste wmo; in onCreate geladen. */
    static String[] WMO = new String[100];

    SharedPreferences prefs;
    Punkt.Liste liste;
    Bild bild;
    // Daten fuer die Uebersicht (aus der letzten Antwort)
    double jetzt = Double.NaN, gefuehlt, wind, tMin, tMax;
    int code = -1;
    String auf = "", unter = "";
    double[] stT = new double[0]; int[] stP = new int[0]; String[] stH = new String[0];
    final List<String[]> orte = new ArrayList<>(); // {Name, lat, lon}
    int ort;
    volatile boolean busy;
    boolean nochmal; // waehrend eines Abrufs anderen Ort gewaehlt: danach diesen laden
    Runnable ortungAus;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        WMO = getResources().getStringArray(R.array.wmo);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Punkt.fenster(this);
        prefs = getSharedPreferences("wetter", MODE_PRIVATE);
        liste = new Punkt.Liste(this);
        bild = new Bild(this);
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(liste);
        root.addView(bild);
        setContentView(root);
        liste.setVisibility(android.view.View.GONE);
        bild.setFocusable(true);
        bild.requestFocus();
        readOrte();
        ort = Math.min(prefs.getInt("ort", 0), orte.size() - 1);
    }

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this);
        importOrte();
        show();
        if (stale()) load();
    }

    // Ortung (GPS bis 90 s) nicht weiterlaufen lassen, wenn die App verlassen wird
    @Override protected void onPause() { super.onPause(); if (ortungAus != null) { ortungAus.run(); ortungAus = null; meldung(""); } }
    @Override protected void onDestroy() { if (ortungAus != null) { ortungAus.run(); ortungAus = null; } super.onDestroy(); }

    /** Zwischenspeicher je Ortsname, damit neue Orte die Reihenfolge nicht durcheinanderbringen. */
    String key() { return orte.get(ort)[0]; }
    boolean stale() { return System.currentTimeMillis() - prefs.getLong("zeit" + key(), 0) > 30 * 60000L; }

    void saveOrte() {
        JSONArray s = new JSONArray();
        for (String[] o : orte) if (!o[0].equals(HIER)) s.put(new JSONArray().put(o[0]).put(o[1]).put(o[2]));
        prefs.edit().putString("orte", s.toString()).apply();
    }

    /** Neue Orte aus Download/orte.txt (ein Name je Zeile) uebernehmen; die Datei wird danach geloescht. */
    void importOrte() {
        final java.io.File f = new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "orte.txt");
        if (!f.canRead()) return;
        new Thread(() -> {
            final List<String[]> neu = new ArrayList<>();
            try {
                List<String> names = java.nio.file.Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8);
                for (String n : names) if (!n.trim().isEmpty()) { String[] o = findOrt(n.trim()); if (o != null) neu.add(o); }
                if (!f.delete()) f.deleteOnExit();
            } catch (Exception ignored) { }
            runOnUiThread(() -> {
                outer:
                for (String[] n : neu) { for (String[] o : orte) if (o[0].equals(n[0])) continue outer; orte.add(n); }
                saveOrte();
                show();
            });
        }).start();
    }

    // ---------- Standort ----------

    static final String HIER = "Hier";

    /** Wetter am aktuellen Ort: letzte bekannte Position (bis 30 min alt) kostet keinen Strom, sonst eine einzige Ortung. */
    void hier() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // Speicher dazu: wetter.txt fuer „Guten Morgen“ und die mit Karte/Abfahrten geteilte Position
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            return;
        }
        // frische Position (auch von Karte oder Abfahrten gerade erst bestimmt) kostet keinen Strom; fuers Wetter reichen 5 km
        android.location.Location best = de.schlenstedt.mp02.ui.Ortung.frisch(this, 30 * 60000L, 5000f);
        if (best != null) { located(best); return; }
        // Einmalige Ortung: WLAN und Funkzellen, dazu GPS, falls vorhanden und eingeschaltet
        if (ortungAus != null) return; // laeuft schon
        meldung(getString(R.string.locating));
        ortungAus = de.schlenstedt.mp02.ui.Ortung.finden(this, (l, err) -> {
            ortungAus = null;
            if (isDestroyed()) return;
            if (l != null) located(l); else meldung(err);
        });
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] r) {
        if (r.length > 0 && r[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) hier();
    }

    void located(android.location.Location l) {
        for (int i = orte.size() - 1; i >= 0; i--) if (orte.get(i)[0].equals(HIER)) orte.remove(i);
        orte.add(new String[]{HIER, String.format(Locale.ROOT, "%.3f", l.getLatitude()), String.format(Locale.ROOT, "%.3f", l.getLongitude())});
        ort = orte.size() - 1;
        prefs.edit().putLong("zeit" + HIER, 0).apply();
        show();
        load();
    }

    void readOrte() {
        orte.clear();
        try {
            JSONArray a = new JSONArray(prefs.getString("orte", "[[\"Leipzig\",51.34,12.37],[\"Zürich\",47.37,8.54]]"));
            for (int i = 0; i < a.length(); i++) { JSONArray o = a.getJSONArray(i); orte.add(new String[]{o.getString(0), o.getString(1), o.getString(2)}); }
        } catch (Exception e) { orte.add(new String[]{"Leipzig", "51.34", "12.37"}); }
    }

    static String get(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    void load() {
        if (busy) { nochmal = true; return; }
        busy = true;
        nochmal = false;
        meldung(getString(R.string.loading));
        final String[] p = orte.get(ort);
        final String o = p[0];
        new Thread(() -> {
            String msg = "";
            try {
                String js = get("https://api.open-meteo.com/v1/forecast?latitude=" + p[1] + "&longitude=" + p[2]
                    + "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,precipitation"
                    + "&hourly=temperature_2m,precipitation_probability,weather_code"
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset"
                    + "&forecast_days=7&forecast_hours=25&timezone=Europe%2FBerlin");
                prefs.edit().putString("daten" + o, js).putLong("zeit" + o, System.currentTimeMillis()).apply();
                teilen(name(p), js);
            } catch (Exception e) { msg = getString(R.string.no_connection_old_data); }
            final String m = msg;
            runOnUiThread(() -> {
                busy = false;
                if (isDestroyed()) return;
                meldung(m); // leer: "Lädt …" verschwindet
                show();
                if (nochmal) { nochmal = false; if (stale()) load(); }
            });
        }).start();
    }

    /**
     * Kurzfassung fuer andere Apps (z. B. „Guten Morgen“ im Wecker): /sdcard/MP02/wetter.txt, je Zeile „Schluessel=Wert“:
     * zeit (ms), ort, jetzt („3°, bedeckt“), jetzt.code (WMO), tag.JJJJ-MM-TT=Text|min|max|Regen-%. Wird nur beim Laden geschrieben.
     */
    static void teilen(String ort, String js) {
        try {
            JSONObject o = new JSONObject(js);
            StringBuilder b = new StringBuilder();
            b.append("zeit=").append(System.currentTimeMillis()).append('\n').append("ort=").append(ort).append('\n');
            JSONObject cur = o.optJSONObject("current");
            if (cur != null) b.append("jetzt=").append(deg(cur.getDouble("temperature_2m"))).append(", ").append(wx(cur.getInt("weather_code"))).append('\n');
            if (cur != null) b.append("jetzt.code=").append(cur.getInt("weather_code")).append('\n'); // WMO-Code, z. B. fuer ein Wetter-Icon
            JSONObject d = o.getJSONObject("daily");
            JSONArray t = d.getJSONArray("time");
            for (int i = 0; i < t.length(); i++)
                b.append("tag.").append(t.getString(i)).append('=').append(wx(d.getJSONArray("weather_code").optInt(i, -1))).append('|')
                    .append(deg(d.getJSONArray("temperature_2m_min").getDouble(i))).append('|')
                    .append(deg(d.getJSONArray("temperature_2m_max").getDouble(i))).append('|')
                    .append(d.getJSONArray("precipitation_probability_max").optInt(i)).append('\n');
            java.io.File dir = new java.io.File(android.os.Environment.getExternalStorageDirectory(), "MP02");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            java.io.File tmp = new java.io.File(dir, "wetter.tmp");
            try (java.io.OutputStream out = new java.io.FileOutputStream(tmp)) { out.write(b.toString().getBytes("UTF-8")); }
            if (!tmp.renameTo(new java.io.File(dir, "wetter.txt"))) tmp.delete();
        } catch (Exception ignored) { } // ohne Speicher-Berechtigung: einfach nicht teilen
    }

    static String wx(int code) { return code >= 0 && code < WMO.length && WMO[code] != null && !WMO[code].isEmpty() ? WMO[code] : "–"; }

    /** Anzeigename eines Ortes: der feste Schluessel HIER wird uebersetzt. */
    String name(String[] o) { return HIER.equals(o[0]) ? getString(R.string.here) : o[0]; }
    static String deg(double t) { return Math.round(t) + "°"; }

    /** Meldung (immer sichtbar) fuer Uebersicht und Liste; Tastenhinweise stehen in liste.hint. */
    void meldung(String s) { liste.status(s); bild.invalidate(); }

    /** Alter der Daten, z. B. "Stand 14:05" oder "veraltet, Stand 09:10"; leer ohne Daten. */
    String stand() {
        long t = prefs.getLong("zeit" + key(), 0);
        if (t == 0) return "";
        String s = getString(R.string.as_of, new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t)));
        return System.currentTimeMillis() - t > 180 * 60000L ? getString(R.string.outdated, s) : s;
    }

    void show() {
        List<Punkt.Item> it = new ArrayList<>();
        String js = prefs.getString("daten" + key(), null);
        jetzt = Double.NaN;
        try {
            if (js == null) throw new Exception();
            JSONObject o = new JSONObject(js);
            JSONObject cur = o.getJSONObject("current");
            jetzt = cur.getDouble("temperature_2m");
            gefuehlt = cur.getDouble("apparent_temperature");
            wind = cur.getDouble("wind_speed_10m");
            code = cur.getInt("weather_code");
            // Stundenwerte fuer die Kurve
            JSONObject h = o.getJSONObject("hourly");
            JSONArray ht = h.getJSONArray("time"), hT = h.getJSONArray("temperature_2m"), hP = h.getJSONArray("precipitation_probability");
            int n = ht.length();
            stT = new double[n]; stP = new int[n]; stH = new String[n];
            for (int i = 0; i < n; i++) { stT[i] = hT.getDouble(i); stP[i] = hP.optInt(i); stH[i] = ht.getString(i).substring(11, 13); }
            JSONObject d = o.getJSONObject("daily");
            JSONArray dt = d.getJSONArray("time");
            tMin = d.getJSONArray("temperature_2m_min").getDouble(0);
            tMax = d.getJSONArray("temperature_2m_max").getDouble(0);
            auf = d.getJSONArray("sunrise").getString(0).substring(11);
            unter = d.getJSONArray("sunset").getString(0).substring(11);
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT), out = new SimpleDateFormat("EEEE", Locale.getDefault());
            for (int i = 0; i < dt.length(); i++) {
                String name = i == 0 ? getString(R.string.today) : i == 1 ? getString(R.string.tomorrow) : out.format(in.parse(dt.getString(i)));
                String sub = wx(d.getJSONArray("weather_code").getInt(i)) + " · " + getString(R.string.rain_percent, d.getJSONArray("precipitation_probability_max").optInt(i));
                if (i == 0) sub = getString(R.string.wind_kmh, Math.round(wind)) + " · ↑" + d.getJSONArray("sunrise").getString(0).substring(11) + " ↓" + d.getJSONArray("sunset").getString(0).substring(11);
                it.add(new Punkt.Item(name + " " + deg(d.getJSONArray("temperature_2m_min").getDouble(i)) + "/" + deg(d.getJSONArray("temperature_2m_max").getDouble(i)), sub, null));
            }
            liste.hint = getString(orte.size() > 1 ? R.string.hint_days_places : R.string.hint_days); // Tastenhinweis
        } catch (Exception e) {
            it.add(new Punkt.Item(name(orte.get(ort)), getString(R.string.no_data_yet_load), null));
        }
        liste.set(it, liste.selected());
        liste.invalidate();
        bild.invalidate();
    }

    /**
     * Uebersicht im Stil des Punkt-Sperrbildschirms: Ort und Tag klein oben, Temperatur gross, rechts daneben
     * Wetter und gefuehlt; darunter die 24-Stunden-Kurve. Nur Weiss und Grau, keine Farben, keine Symbole.
     */
    final class Bild extends android.view.View {
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.Path linie = new android.graphics.Path();
        final float k;

        Bild(android.content.Context c) { super(c); k = Punkt.scale(c); setDefaultFocusHighlightEnabled(false); p.setTypeface(Punkt.FONT); }

        @Override protected void onDraw(android.graphics.Canvas c) {
            c.drawColor(Punkt.BG);
            float w = getWidth(), h = getHeight();
            p.setStyle(android.graphics.Paint.Style.FILL);
            // Kopf: Ort und Tag
            p.setTextSize(16 * k); p.setColor(Punkt.DIM);
            String st = stand(); // Alter der Daten steht immer im Kopf
            String kopf = name(orte.get(ort)) + " · " + new SimpleDateFormat(getString(R.string.head_date_pattern), Locale.getDefault()).format(new Date()) + (st.isEmpty() ? "" : " · " + st);
            c.drawText(Punkt.fit(p, kopf, w - 10), Punkt.FOCUS_X + 2, 20 * k, p);
            if (Double.isNaN(jetzt)) {
                p.setTextSize(Punkt.ROW_T * k);
                c.drawText(getString(busy ? R.string.loading : R.string.no_data_yet_load_cap), Punkt.FOCUS_X + 2, h / 2, p);
                fuss(c, w, h);
                return;
            }
            // Grosse Temperatur wie die Uhr auf dem Sperrbildschirm
            p.setColor(Punkt.FG); p.setTextSize(64 * k);
            String t = Math.round(jetzt) + "°";
            c.drawText(t, Punkt.FOCUS_X, 82 * k, p);
            float rx = Punkt.FOCUS_X + p.measureText(t) + 12 * k;
            p.setTextSize(17 * k); p.setColor(Punkt.FG);
            c.drawText(Punkt.fit(p, wx(code), w - rx - 4), rx, 46 * k, p);
            p.setColor(Punkt.DIM);
            c.drawText(Punkt.fit(p, deg(tMin) + " / " + deg(tMax), w - rx - 4), rx, 68 * k, p);
            // Gefuehlt nur, wenn es merklich abweicht – sonst ist es nur Rauschen
            if (Math.abs(gefuehlt - jetzt) >= 3) c.drawText(Punkt.fit(p, getString(R.string.feels_like, deg(gefuehlt)), w - rx - 4), rx, 88 * k, p);
            kurve(c, w, 104 * k, h - 26 * k);
            fuss(c, w, h);
        }

        /** 24 Stunden: Regenbalken grau von unten, Temperatur als duenne weisse Linie, Stunden klein darunter. */
        void kurve(android.graphics.Canvas c, float w, float top, float bottom) {
            int n = Math.min(stT.length, 25);
            if (n < 2) return;
            float x0 = Punkt.FOCUS_X + 22 * k, x1 = w - 8 * k, lab = 14 * k;
            float gTop = top + 12 * k, gBot = bottom - lab;
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            int iLo = 0, iHi = 0;
            for (int i = 0; i < n; i++) { if (stT[i] < lo) { lo = stT[i]; iLo = i; } if (stT[i] > hi) { hi = stT[i]; iHi = i; } }
            if (hi - lo < 4) { double m = (hi + lo) / 2; lo = m - 2; hi = m + 2; } // flache Tage nicht aufblasen
            float dx = (x1 - x0) / (n - 1);
            // Regen: Balken je Stunde, Hoehe = Wahrscheinlichkeit
            p.setColor(Punkt.FAINT);
            for (int i = 0; i < n; i++) {
                if (stP[i] <= 5) continue;
                float bh = (gBot - gTop) * stP[i] / 100f, x = x0 + i * dx;
                c.drawRect(x - dx * 0.35f, gBot - bh, x + dx * 0.35f, gBot, p);
            }
            // Grundlinie
            p.setColor(Punkt.FAINT);
            c.drawRect(x0 - dx * 0.5f, gBot, x1 + dx * 0.5f, gBot + 1, p);
            // Temperaturlinie
            linie.reset();
            for (int i = 0; i < n; i++) {
                float x = x0 + i * dx, y = (float) (gBot - (stT[i] - lo) / (hi - lo) * (gBot - gTop));
                if (i == 0) linie.moveTo(x, y); else linie.lineTo(x, y);
            }
            p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(2 * k); p.setColor(Punkt.FG);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            c.drawPath(linie, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            // Hoechst- und Tiefstwert an der Linie
            p.setTextSize(13 * k); p.setColor(Punkt.FG);
            float yHi = (float) (gBot - (stT[iHi] - lo) / (hi - lo) * (gBot - gTop));
            float yLo = (float) (gBot - (stT[iLo] - lo) / (hi - lo) * (gBot - gTop));
            String sHi = deg(stT[iHi]), sLo = deg(stT[iLo]);
            c.drawText(sHi, Math.min(x1 - p.measureText(sHi), Math.max(x0, x0 + iHi * dx - p.measureText(sHi) / 2)), Math.max(top + 10 * k, yHi - 5 * k), p);
            if (iLo != iHi) c.drawText(sLo, Math.min(x1 - p.measureText(sLo), Math.max(x0, x0 + iLo * dx - p.measureText(sLo) / 2)), Math.min(gBot - 3 * k, yLo + 15 * k), p);
            // Stunden: alle 6 h, "jetzt" am Anfang
            p.setColor(Punkt.DIM); p.setTextSize(12 * k);
            for (int i = 0; i < n; i += 6) {
                String s = i == 0 ? getString(R.string.now) : stH[i];
                c.drawText(s, Math.max(Punkt.FOCUS_X, x0 + i * dx - p.measureText(s) / 2), bottom, p);
            }
            p.setStrokeWidth(0);
        }

        void fuss(android.graphics.Canvas c, float w, float h) {
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setTextSize(15 * k); p.setColor(Punkt.DIM);
            String s = liste.zeile(this); // frische Meldung, sonst Tastenhinweis (nur mit Tastenhilfe)
            if (s == null) return;
            s = Punkt.fit(p, s, w - 10);
            c.drawText(s, Math.max(5, (w - p.measureText(s)) / 2), h - 5 * k, p);
        }
    }

    /** Ort per Name suchen (Open-Meteo-Ortssuche), laeuft im Hintergrund. */
    static String[] findOrt(String name) throws Exception {
        JSONObject r = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=" + Locale.getDefault().getLanguage() + "&name=" + URLEncoder.encode(name, "UTF-8")));
        JSONArray a = r.optJSONArray("results");
        if (a == null || a.length() == 0) return null;
        JSONObject g = a.getJSONObject(0);
        return new String[]{g.getString("name"), String.valueOf(g.getDouble("latitude")), String.valueOf(g.getDouble("longitude"))};
    }

    void zeigeTage(boolean tage) {
        liste.setVisibility(tage ? android.view.View.VISIBLE : android.view.View.GONE);
        bild.setVisibility(tage ? android.view.View.GONE : android.view.View.VISIBLE);
        (tage ? liste : bild).requestFocus();
        if (tage) liste.set(new ArrayList<Punkt.Item>(), 0);
        show();
        if (tage && !stand().isEmpty() && !busy) liste.status(stand());
    }

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        boolean tage = liste.getVisibility() == android.view.View.VISIBLE;
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (tage && liste.selected() == 0) zeigeTage(false); else if (tage) liste.move(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (!tage) zeigeTage(true); else liste.move(1);
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (tage) { zeigeTage(false); return true; }
                return super.onKeyDown(c, e);
            case KeyEvent.KEYCODE_STAR: load(); return true;
            case KeyEvent.KEYCODE_0: hier(); return true;
            case KeyEvent.KEYCODE_1: case KeyEvent.KEYCODE_3:
                if (orte.size() < 2) return true;
                ort = (ort + (c == KeyEvent.KEYCODE_3 ? 1 : orte.size() - 1)) % orte.size();
                prefs.edit().putInt("ort", ort).apply();
                show();
                if (stale()) load();
                return true;
            default: return super.onKeyDown(c, e);
        }
    }
}
