package de.schlenstedt.mp02.telefon;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.Toast;
import de.schlenstedt.mp02.ui.Punkt;
import java.util.Arrays;
import java.util.List;

/**
 * Waehlfeld wie bei Punkt: oben die Nummer gross, darunter der passende Kontakt, darunter die Auswahl
 * (Anrufen, Nachricht senden, Nummer speichern). Ab = in die Auswahl, Auf = zurueck zur Nummer.
 * Ziffern, * und #; 0 halten = +, * halten = Pause (,), # halten = Warten (;), 2–9 halten bei leerem Feld = Kurzwahl.
 * Zurueck = letzte Ziffer loeschen (halten = alles), leer = schliessen. Anruftaste oder Punkt auf der Nummer = anrufen;
 * Anruftaste bei leerem Feld holt die zuletzt gewaehlte Nummer.
 */
public class Waehlen extends Activity {
    // Feste Schluessel der Auswahl; angezeigt wird die Uebersetzung (tafel.namen)
    static final String ANRUFEN = "Anrufen", SMS = "Nachricht senden", SPEICHERN = "Nummer speichern",
        NEU = "Neuer Kontakt", VORHANDEN = "Zu Kontakt hinzufügen";
    static final List<String> AUSWAHL = Arrays.asList(ANRUFEN, SMS, SPEICHERN), SICHERN = Arrays.asList(NEU, VORHANDEN);
    Tafel tafel;
    final StringBuilder nr = new StringBuilder();
    boolean sichern;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setBackgroundColor(Punkt.BG);
        tafel = new Tafel(this);
        tafel.leer = getString(R.string.enter_number);
        tafel.namen.put(ANRUFEN, getString(R.string.call));
        tafel.namen.put(SMS, getString(R.string.send_message));
        tafel.namen.put(SPEICHERN, getString(R.string.save_number));
        tafel.namen.put(NEU, getString(R.string.new_contact));
        tafel.namen.put(VORHANDEN, getString(R.string.add_to_contact));
        setContentView(tafel);
        java.util.List<String> fehlt = new java.util.ArrayList<>();
        for (String r : MainActivity.RECHTE) if (checkSelfPermission(r) != android.content.pm.PackageManager.PERMISSION_GRANTED) fehlt.add(r);
        if (!fehlt.isEmpty()) requestPermissions(fehlt.toArray(new String[0]), 1);
        absicht(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); absicht(i); }

    @Override protected void onResume() { super.onResume(); Punkt.fenster(this); tafel.invalidate(); }

    void absicht(Intent i) {
        nr.setLength(0);
        sichern = false;
        if (i != null && i.getData() != null && "tel".equals(i.getData().getScheme()) && i.getData().getSchemeSpecificPart() != null)
            nr.append(i.getData().getSchemeSpecificPart().replaceAll("[^0-9+*#,;]", ""));
        int taste = i == null ? 0 : i.getIntExtra("taste", 0);
        if (taste != 0) zeichen(taste);
        neu();
    }

    /** Nummer geaendert: Kontakt suchen, Fokus zurueck auf die Nummer. */
    void neu() {
        tafel.gross = nr.toString();
        tafel.klein = MainActivity.name(this, tafel.gross);
        tafel.punkte(sichern ? SICHERN : AUSWAHL, sichern ? 0 : -1);
    }

    static char zeichen(int c, KeyEvent e) {
        if (c >= KeyEvent.KEYCODE_0 && c <= KeyEvent.KEYCODE_9) return (char) ('0' + c - KeyEvent.KEYCODE_0);
        if (c == KeyEvent.KEYCODE_STAR) return '*';
        if (c == KeyEvent.KEYCODE_POUND) return '#';
        return 0;
    }

    boolean zeichen(int c) {
        char z = zeichen(c, null);
        if (z == 0) return false;
        nr.append(z);
        return true;
    }

    void anrufen() {
        if (nr.length() == 0) return;
        MainActivity.waehlen(this, nr.toString());
        finish();
    }

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        char z = zeichen(c, e);
        if (z != 0) {
            if (e.getRepeatCount() == 0) { e.startTracking(); sichern = false; nr.append(z); neu(); }
            return true;
        }
        switch (c) {
            case KeyEvent.KEYCODE_BACK:
                if (sichern) { sichern = false; neu(); return true; }
                if (e.getRepeatCount() > 0) { if (nr.length() > 0) { nr.setLength(0); neu(); } return true; }
                if (nr.length() == 0) { finish(); return true; }
                nr.setLength(nr.length() - 1);
                neu();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: if (nr.length() > 0 || sichern) tafel.bewege(1, !sichern); return true;
            case KeyEvent.KEYCODE_DPAD_UP: tafel.bewege(-1, !sichern); return true;
            case KeyEvent.KEYCODE_CALL:
                if (nr.length() > 0) anrufen();
                else { // wie im Original: letzte gewaehlte Nummer ins Feld holen
                    try { String l = CallLog.Calls.getLastOutgoingCall(this); if (l != null) { nr.append(l); neu(); } } catch (Exception ignored) { }
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: {
                String g = tafel.gewaehlt();
                if (g == null || ANRUFEN.equals(g)) anrufen();
                else if (SMS.equals(g)) MainActivity.sms(this, nr.toString());
                else if (SPEICHERN.equals(g)) { sichern = true; neu(); }
                else if (NEU.equals(g) || VORHANDEN.equals(g)) { MainActivity.sichern(this, nr.toString(), NEU.equals(g)); sichern = false; neu(); }
                return true;
            }
        }
        return super.onKeyDown(c, e);
    }

    @Override public boolean onKeyLongPress(int c, KeyEvent e) {
        char z = zeichen(c, e);
        if (z == 0 || nr.length() == 0) return super.onKeyLongPress(c, e);
        nr.setLength(nr.length() - 1); // gehaltene Taste ersetzt ihr Zeichen
        if (z == '0') nr.append('+');
        else if (z == '*') nr.append(',');
        else if (z == '#') nr.append(';');
        else if (z >= '2' && nr.length() == 0) { kurzwahl(z - '0'); neu(); return true; }
        else nr.append(z);
        neu();
        return true;
    }

    void kurzwahl(int d) {
        String n = null;
        try { n = Settings.Global.getString(getContentResolver(), "mp02_kurz" + d); } catch (Exception ignored) { }
        if (n == null || n.isEmpty()) n = getSharedPreferences("kurzwahl", MODE_PRIVATE).getString("" + d, null);
        if (n == null || n.isEmpty()) { Punkt.toast(this, getString(R.string.no_speed_dial, d)); return; }
        nr.append(n);
        anrufen();
    }
}
