package gh.remowashere.bold;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.text.format.DateFormat;
import android.view.View;
import de.schlenstedt.mp02.ui.Punkt;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Bold: Launcher fuer die MP02 (Basis: Rebirths Start, hier als Start.java mitkopiert) mit App-Raster als einziger App-Ansicht und waehlbaren Ruhebildschirmen (Phonefaces).
 * Alles Telefonische bleibt wie in Start (Ziffern waehlen, Kurzwahl, Annehmen = Anrufliste, ▲ Status, ▼ Meldungen).
 * Daten nur aus dem, was ohnehin da ist: Akku/Netz/Anrufe/SMS aus Start, Chat-Zaehler (Badge), naechster Termin
 * aus der Android-Agenda, Wetter aus /sdcard/MP02/wetter.txt (schreibt die Wetter-App).
 * Kein Netz, kein Dauerdienst: gelesen wird in zaehlen() (Rueckkehr, Einschalten, Aenderungen) und hoechstens
 * alle 10 Minuten zur Minute; gezeichnet nur zur Minute und bei Aenderungen.
 * Vorfuehrdaten (nur fuer Bildschirmfotos, sichtbar als DEMO): adb shell am start -n gh.remowashere.bold/.Bold --ez demo true [--ei gesicht 0-4]
 */
public class Bold extends Start {
    static final String CHAT = "de.schlenstedt.mp02.chat";

    final Gesichter.Stand stand = new Gesichter.Stand();
    Gesichter gesichter;
    SharedPreferences heim;
    boolean demo;
    long zuletztGelesen;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        heim = getSharedPreferences("heim", MODE_PRIVATE);
        gesichter = new Gesichter(this);
        vorfuehren(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); vorfuehren(i); }

    void vorfuehren(Intent i) {
        if (i == null) return;
        demo = i.getBooleanExtra("demo", false); // nur solange so gestartet: jedes Home beendet die Vorfuehrung
        if (i.hasExtra("gesicht")) heim.edit().putInt("gesicht", Math.max(0, Math.min(Gesichter.ANZAHL - 1, i.getIntExtra("gesicht", 0)))).commit();
        if (uhr != null) uhr.invalidate();
    }

    @Override boolean rasterImmer() { return true; }

    int gesicht() {
        if (!heim.contains("gesichter5") ) { // Umstieg von sechs auf fuenf Gesichter (Modular entfernt)
            int alt = heim.getInt("gesicht", 4);
            heim.edit().putInt("gesicht", alt == 4 ? Gesichter.SIGNATURE : alt == 5 ? Gesichter.ADAPTIVE : alt == 3 ? Gesichter.SIGNATURE : alt).putBoolean("gesichter5", true).commit();
        }
        return Math.max(0, Math.min(Gesichter.ANZAHL - 1, heim.getInt("gesicht", Gesichter.SIGNATURE)));
    }

    @Override boolean ruheZeichnen(Canvas c, View v) {
        Gesichter.Stand s = demo ? Gesichter.Stand.vorfuehrung(this) : erfassen();
        gesichter.zeichnen(c, v.getWidth(), v.getHeight(), gesicht(), s, demo);
        if (!demo && System.currentTimeMillis() - zuletztGelesen > 10 * 60000L) zaehlen(); // Termin-Countdown frisch halten
        return true;
    }

    /** Aktueller Stand aus Start und den nebenbei gelesenen Daten. */
    Gesichter.Stand erfassen() {
        Gesichter.Stand s = stand;
        s.jetzt = System.currentTimeMillis();
        s.h24 = DateFormat.is24HourFormat(this);
        s.akku = akku >= 0 ? akku : ((android.os.BatteryManager) getSystemService(BATTERY_SERVICE)).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
        s.laedt = laedt;
        s.balken = flugmodus() ? 0 : Math.max(0, signal);
        s.flug = flugmodus();
        s.netz = netzName();
        s.netzProblem = netzHinweis();
        s.anrufe = verpassteAnrufe;
        s.sms = ungeleseneSms;
        s.chat = Zaehler.stand(this, CHAT);
        s.chatDa = start(CHAT) != null;
        s.still = ((android.media.AudioManager) getSystemService(AUDIO_SERVICE)).getRingerMode() != android.media.AudioManager.RINGER_MODE_NORMAL;
        return s;
    }

    String netzName() {
        if (flugmodus()) return "";
        try {
            NetworkInfo w = ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
            if (w != null && w.isConnected() && w.getType() == ConnectivityManager.TYPE_WIFI) return "WI-FI";
        } catch (Exception ignored) { }
        try {
            switch (tm.getNetworkType()) {
                case TelephonyManager.NETWORK_TYPE_LTE: return "4G";
                case TelephonyManager.NETWORK_TYPE_HSPAP: case TelephonyManager.NETWORK_TYPE_HSPA: case TelephonyManager.NETWORK_TYPE_HSDPA:
                case TelephonyManager.NETWORK_TYPE_HSUPA: case TelephonyManager.NETWORK_TYPE_UMTS: return "3G";
                case TelephonyManager.NETWORK_TYPE_EDGE: case TelephonyManager.NETWORK_TYPE_GPRS: case TelephonyManager.NETWORK_TYPE_GSM: return "2G";
            }
        } catch (Exception ignored) { }
        return "";
    }

    /** Im Hintergrund (aus zaehlen()): Termin, Wetter, naechster Wecker. */
    @Override void nebenbeiZaehlen(Context c) {
        zuletztGelesen = System.currentTimeMillis();
        termin(c);
        wetter();
        try {
            android.app.AlarmManager.AlarmClockInfo a = ((android.app.AlarmManager) c.getSystemService(ALARM_SERVICE)).getNextAlarmClock();
            stand.wecker = a == null ? 0 : a.getTriggerTime();
        } catch (Exception e) { stand.wecker = 0; }
    }

    /** Naechster Termin der sichtbaren Kalender in den naechsten 36 Stunden (laufende zaehlen mit). */
    void termin(Context c) {
        stand.terminTitel = null;
        if (c.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) { stand.agendaErlaubt = false; return; }
        stand.agendaErlaubt = true;
        long jetzt = System.currentTimeMillis();
        Uri.Builder u = CalendarContract.Instances.CONTENT_URI.buildUpon();
        android.content.ContentUris.appendId(u, jetzt - 12 * 3600000L);
        android.content.ContentUris.appendId(u, jetzt + 36 * 3600000L);
        String[] sp = {CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY};
        String wo = CalendarContract.Instances.VISIBLE + "=1 AND " + CalendarContract.Instances.END + ">" + jetzt;
        try (Cursor k = c.getContentResolver().query(u.build(), sp, wo, null, CalendarContract.Instances.BEGIN + " ASC")) {
            if (k == null) return;
            String ganzTitel = null; long ganzBeginn = 0;
            while (k.moveToNext()) {
                boolean ganz = k.getInt(3) == 1;
                if (ganz) { if (ganzTitel == null) { ganzTitel = k.getString(0); ganzBeginn = k.getLong(1); } continue; }
                stand.terminTitel = k.getString(0) == null ? "" : k.getString(0);
                stand.terminBeginn = k.getLong(1); stand.terminEnde = k.getLong(2); stand.terminGanz = false;
                return;
            }
            if (ganzTitel != null) { stand.terminTitel = ganzTitel; stand.terminBeginn = ganzBeginn; stand.terminGanz = true; }
        } catch (Exception ignored) { }
    }

    /** Wetter aus /sdcard/MP02/wetter.txt: "jetzt=3°, bedeckt", "jetzt.code=3", "zeit=ms". Aelter als 3 Stunden: keins. */
    void wetter() {
        stand.grad = null;
        File f = new File(new File(Environment.getExternalStorageDirectory(), "MP02"), "wetter.txt");
        if (!f.canRead()) return;
        long zeit = 0; String jetzt = null; int code = -1;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            for (String z; (z = r.readLine()) != null; ) {
                if (z.startsWith("zeit=")) zeit = Long.parseLong(z.substring(5).trim());
                else if (z.startsWith("jetzt=")) jetzt = z.substring(6);
                else if (z.startsWith("jetzt.code=")) code = Integer.parseInt(z.substring(11).trim());
            }
        } catch (Exception e) { return; }
        if (jetzt == null || System.currentTimeMillis() - zeit > 3 * 3600000L) return;
        int k = jetzt.indexOf(',');
        stand.grad = (k > 0 ? jetzt.substring(0, k) : jetzt).trim();
        stand.wetterCode = code;
    }

    // ---------- Statusmenue: Ruhebildschirm waehlen ----------

    @Override void statusExtra(List<Punkt.Item> it) {
        String[] n = getResources().getStringArray(R.array.face_names);
        int g = gesicht();
        it.add(new Punkt.Item(getString(R.string.face_is, n[g]), getString(R.string.face_next, n[(g + 1) % n.length]), "gesicht"));
    }

    @Override boolean statusSchalten(String k) {
        if (!"gesicht".equals(k)) return false;
        heim.edit().putInt("gesicht", (gesicht() + 1) % Gesichter.ANZAHL).commit();
        uhr.invalidate();
        return true;
    }
}
