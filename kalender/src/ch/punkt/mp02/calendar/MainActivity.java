package ch.punkt.mp02.calendar;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import de.schlenstedt.mp02.ui.Eingabe;
import de.schlenstedt.mp02.ui.Punkt;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Kalender im Stil der Punkt-Originalapp: Monatsraster mit Kalenderwochen, dazu Tagesansicht mit Terminen.
 * Tasten: Pfeil hoch/runter = Tag, 2/8 = Woche, 1/3 = Monat, 0 = heute, Punkt = Tag oeffnen, * = abgleichen.
 */
public class MainActivity extends Activity {
    // Farben nicht kopieren, sondern beim Zeichnen aus Punkt lesen: der Helfer kann sie umschalten
    private static final long SYNC_AGE = 30 * 60000L;

    private Typeface font;
    private float k = 1f; // Schriftgroesse aus den Systemeinstellungen, wie in allen eigenen Apps
    private Calendar sel;
    private List<Ev> events = new ArrayList<>();
    private MonthView month;
    private DayView day;
    private View setup;
    private int mode; // 0 Monat, 1 Tag, 2 Einrichtung, 3 Aktionen zum Termin, 4 Formular, 5 Loeschen bestaetigen
    private volatile boolean syncing;
    private String status = "";
    // Bearbeiten (nur mit Androids Kalenderspeicher, siehe Agenda)
    private Punkt.Liste aktionen;
    private Ev offen;                  // Termin in Aktionen/Formular; id < 0 = neu
    private final List<View> felder = new ArrayList<>();
    private Eingabe fTitel, fDatum, fBeginn, fEnde, fOrt, fErinnerung;
    private TextView fKalender, fSpeichern, fKopf;
    private List<Agenda.Kal> kalender = new ArrayList<>();
    private int kalPos;
    private final android.os.Handler h = new android.os.Handler();
    private final Runnable neuLaden = new Runnable() { @Override public void run() { neuLaden(); } };
    private final android.database.ContentObserver beobachter = new android.database.ContentObserver(h) {
        @Override public void onChange(boolean selbst) { h.removeCallbacks(neuLaden); h.postDelayed(neuLaden, 600); }
    };
    private boolean beobachtet;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Punkt.fenster(this);
        k = Punkt.scale(this);
        font = Typeface.DEFAULT; // Systemschrift wie alle Punkt-Apps (einheitliches Bild, keine eigene Schriftdatei laden)
        sel = today();
        month = new MonthView(this);
        day = new DayView(this);
        events = Sync.load(this);
        Erinnerung.plan(this, events);
        Erinnerung.job(this);
        // Kalenderspeicher (Termine lesen/schreiben, falls vorhanden) und /sdcard/MP02/heute.txt („Guten Morgen“ im
        // Wecker); ohne die jeweilige Erlaubnis faellt nur das Betreffende weg
        List<String> fehlt = new ArrayList<>();
        List<String> wunsch = new ArrayList<>();
        if (Agenda.vorhanden(this)) { // ohne Kalenderspeicher (Punkt-Firmware) nicht danach fragen
            wunsch.add(android.Manifest.permission.READ_CALENDAR);
            wunsch.add(android.Manifest.permission.WRITE_CALENDAR);
        }
        wunsch.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        for (String r : wunsch)
            if (checkSelfPermission(r) != android.content.pm.PackageManager.PERMISSION_GRANTED) fehlt.add(r);
        if (!fehlt.isEmpty()) requestPermissions(fehlt.toArray(new String[0]), 1);
        // Extra „einrichten“ (Ersteinrichtung im Helfer): gleich die Anmeldung zeigen, auch wenn schon eingerichtet
        boolean einrichten = getIntent() != null && getIntent().getBooleanExtra("einrichten", false);
        show(Sync.bereit(this) && !einrichten ? 0 : 2);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        // Zugriff auf den Kalenderspeicher neu erhalten: von dort lesen, Erinnerungen und Auftrag neu stellen
        events = Sync.load(this);
        Erinnerung.plan(this, events);
        Erinnerung.job(this);
        beobachten(true);
        if (mode == 2 && Sync.bereit(this)) show(0); else refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this); // Farbe kann im Helfer geaendert worden sein
        if (setup != null) setup.setBackgroundColor(Punkt.BG);
        if (Agenda.aktiv(this)) { beobachten(true); neuLaden(); return; } // der Sync-Adapter haelt den Speicher aktuell
        refresh();
        long last = Sync.prefs(this).getLong("last", 0);
        if (Sync.hasLogin(this) && System.currentTimeMillis() - last > SYNC_AGE) sync(false);
    }

    @Override protected void onPause() {
        super.onPause();
        beobachten(false);
    }

    /** Aenderungen im Kalenderspeicher (Abgleich des Sync-Adapters) nur verfolgen, solange die App sichtbar ist. */
    private void beobachten(boolean an) {
        if (an == beobachtet) return;
        if (an) {
            if (!Agenda.aktiv(this)) return;
            getContentResolver().registerContentObserver(android.provider.CalendarContract.CONTENT_URI, true, beobachter);
        } else getContentResolver().unregisterContentObserver(beobachter);
        beobachtet = an;
    }

    /** Termine neu aus dem Speicher lesen; Tagesansicht behaelt ihre Auswahl. */
    private void neuLaden() {
        events = Sync.load(this);
        if (syncing) { syncing = false; status = ""; }
        if (mode == 1) day.aktualisieren();
        refresh();
    }

    static Calendar today() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c;
    }

    private void show(int m) {
        mode = m;
        if (m == 0) setContentView(month);
        else if (m == 1) { day.open(); setContentView(day); }
        else if (m == 2) setContentView(setup = buildSetup());
    }

    /** Zurueck in die Tagesansicht, Auswahl auf dem Termin, der gerade bearbeitet wurde (sonst die erste Zeile). */
    private void zurTagesansicht(long start) {
        mode = 1;
        day.open();
        if (start > 0) day.waehle(start);
        setContentView(day);
    }

    private boolean online() {
        NetworkInfo n = ((ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
        return n != null && n.isConnected();
    }

    private void sync(final boolean manual) {
        if (syncing) return;
        if (!online()) { if (manual) { status = getString(R.string.common_no_connection); refresh(); } return; }
        if (Agenda.aktiv(this)) {
            // Der Sync-Adapter gleicht ab; der Beobachter liest danach neu. Meldung verschwindet spaetestens nach 8 s.
            Agenda.abgleichen(this);
            syncing = true;
            status = getString(R.string.syncing);
            refresh();
            h.postDelayed(new Runnable() { @Override public void run() { if (syncing) { syncing = false; status = ""; refresh(); } } }, 8000);
            return;
        }
        syncing = true;
        status = getString(R.string.syncing);
        refresh();
        new Thread(new Runnable() {
            @Override public void run() {
                final String err = Sync.run(MainActivity.this);
                final List<Ev> fresh = Sync.load(MainActivity.this);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        syncing = false;
                        events = fresh;
                        status = err == null ? "" : err;
                        if (err != null && err.equals(getString(R.string.wrong_password))) show(2); else refresh();
                    }
                });
            }
        }).start();
    }

    private void refresh() {
        if (mode == 0) month.invalidate(); else if (mode == 1) day.invalidate();
    }

    /** Termine, die den Tag d beruehren. */
    List<Ev> on(Calendar d) {
        long s = d.getTimeInMillis();
        Calendar n = (Calendar) d.clone(); n.add(Calendar.DAY_OF_MONTH, 1);
        long e = n.getTimeInMillis();
        List<Ev> out = new ArrayList<>();
        for (Ev ev : events) {
            long end = Math.max(ev.end, ev.start + 1);
            if (ev.start < e && end > s) out.add(ev);
        }
        return out;
    }

    /**
     * Formular: hoch/runter/Punkt vor den Feldern abfangen (sonst verbraucht die ScrollView die Pfeile).
     * Zurueck geht normal weiter: im Feld loescht es ein Zeichen (Punkt-Tastatur), im leeren Feld schliesst es.
     */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int c = e.getKeyCode();
        if (mode == 4 && (c == KeyEvent.KEYCODE_DPAD_UP || c == KeyEvent.KEYCODE_DPAD_DOWN
                || c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) formTaste(c);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public boolean onKeyDown(int k, KeyEvent ev) {
        if (mode == 2) return super.onKeyDown(k, ev);
        if (mode == 3 || mode == 5) return listenTaste(k) || super.onKeyDown(k, ev);
        if (mode == 4) return formTaste(k) || super.onKeyDown(k, ev);
        if (k == KeyEvent.KEYCODE_STAR) { sync(true); return true; }
        if (mode == 1) {
            if (day.key(k)) return true;
            if (k == KeyEvent.KEYCODE_BACK) { show(0); return true; }
            return super.onKeyDown(k, ev);
        }
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP: sel.add(Calendar.DAY_OF_MONTH, -1); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: sel.add(Calendar.DAY_OF_MONTH, 1); break;
            case KeyEvent.KEYCODE_2: sel.add(Calendar.DAY_OF_MONTH, -7); break;
            case KeyEvent.KEYCODE_8: sel.add(Calendar.DAY_OF_MONTH, 7); break;
            case KeyEvent.KEYCODE_1: sel.add(Calendar.MONTH, -1); break;
            case KeyEvent.KEYCODE_3: sel.add(Calendar.MONTH, 1); break;
            case KeyEvent.KEYCODE_0: sel = today(); break;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: show(1); return true;
            default: return super.onKeyDown(k, ev);
        }
        month.invalidate();
        return true;
    }

    // ---------------------------------------------------------------- Monatsansicht
    final class MonthView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final SimpleDateFormat head = new SimpleDateFormat("LLLL yyyy", Locale.getDefault());
        private final String[] wd;

        MonthView(Context c) {
            super(c);
            p.setTypeface(font);
            wd = getResources().getStringArray(R.array.weekdays_short);
        }

        @Override protected void onDraw(Canvas cv) {
            cv.drawColor(Punkt.BG);
            float w = getWidth(), h = getHeight();
            float colW = (w - 30) / 7f;
            // Kopf: Monat (wie Original: 24px, links 44px eingerueckt)
            p.setTextSize(24 * k); p.setColor(Punkt.FG); p.setTextAlign(Paint.Align.LEFT);
            String title = head.format(sel.getTime());
            title = title.substring(0, 1).toUpperCase(Locale.getDefault()) + title.substring(1);
            cv.drawText(title, 44, 30, p);
            // Wochentage
            p.setTextSize(19 * k); p.setTextAlign(Paint.Align.CENTER);
            float y0 = 42;
            for (int i = 0; i < 7; i++) { p.setColor(i == 6 ? Punkt.DIM : Punkt.FG); cv.drawText(wd[i], 30 + colW * i + colW / 2, y0 + 19, p); }
            // Raster
            Calendar first = (Calendar) sel.clone();
            first.set(Calendar.DAY_OF_MONTH, 1);
            int offset = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            Calendar c = (Calendar) first.clone();
            c.add(Calendar.DAY_OF_MONTH, -offset);
            Calendar wk = Calendar.getInstance();
            wk.setFirstDayOfWeek(Calendar.MONDAY);
            wk.setMinimalDaysInFirstWeek(4);
            Calendar now = today();
            float rowH = (h - y0 - 26) / 6f;
            int month = sel.get(Calendar.MONTH);
            for (int r = 0; r < 6; r++) {
                float cy = y0 + 26 + rowH * r + rowH / 2;
                wk.setTimeInMillis(c.getTimeInMillis());
                boolean rowInMonth = false;
                Calendar probe = (Calendar) c.clone();
                for (int i = 0; i < 7; i++) { if (probe.get(Calendar.MONTH) == month) rowInMonth = true; probe.add(Calendar.DAY_OF_MONTH, 1); }
                if (!rowInMonth) break;
                p.setTextSize(17 * k); p.setColor(Punkt.DIM);
                cv.drawText(String.format(Locale.ROOT, "%02d", wk.get(Calendar.WEEK_OF_YEAR)), 15, cy + 6, p);
                for (int i = 0; i < 7; i++) {
                    float cx = 30 + colW * i + colW / 2;
                    boolean inMonth = c.get(Calendar.MONTH) == month;
                    if (inMonth) {
                        boolean isSel = same(c, sel), isToday = same(c, now);
                        p.setTextSize(19 * k);
                        if (isSel) {
                            p.setColor(Punkt.FG);
                            cv.drawCircle(cx, cy, Math.min(rowH, colW) / 2 - 1, p);
                            p.setColor(Punkt.BG);
                        } else {
                            p.setColor(i == 6 ? Punkt.DIM : Punkt.FG);
                        }
                        p.setFakeBoldText(isToday);
                        cv.drawText(String.valueOf(c.get(Calendar.DAY_OF_MONTH)), cx, cy + 7, p);
                        p.setFakeBoldText(false);
                        if (isToday && !isSel) { p.setColor(Punkt.FG); cv.drawRect(cx - 8, cy + 10, cx + 8, cy + 11.5f, p); }
                        if (!on(c).isEmpty()) {
                            p.setColor(isSel ? Punkt.BG : Punkt.FG);
                            cv.drawCircle(cx + 10, cy - 9, 2.2f, p);
                        }
                    }
                    c.add(Calendar.DAY_OF_MONTH, 1);
                }
            }
            statuszeile(cv, p, w, h);
        }
    }

    /** Status wie in den anderen Apps unten mittig (auf einem Streifen ueber dem Raster). */
    void statuszeile(Canvas cv, Paint p, float w, float h) {
        if (status.isEmpty()) return;
        p.setTextAlign(Paint.Align.LEFT);
        p.setColor(Punkt.BG); cv.drawRect(0, h - 22 * k, w, h, p);
        p.setTextSize(14 * k); p.setColor(Punkt.DIM);
        String s = Punkt.fit(p, status, w - 10);
        cv.drawText(s, Math.max(5, (w - p.measureText(s)) / 2), h - 5 * k, p);
    }

    static boolean same(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    // ---------------------------------------------------------------- Tagesansicht
    final class DayView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private List<Ev> list = new ArrayList<>();
        private int pos;
        private boolean detail;
        private final SimpleDateFormat dayFmt = new SimpleDateFormat(getString(R.string.day_pattern), Locale.getDefault());
        private final SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.getDefault());

        DayView(Context c) { super(c); p.setTypeface(font); }

        private boolean plus; // Zeile „Neuer Termin“ am Ende (nur mit beschreibbarem Kalender im Kalenderspeicher)

        void open() { list = on(sel); plus = kannAnlegen(); pos = 0; detail = false; }

        int zeilen() { return list.size() + (plus ? 1 : 0); }

        /** Nach neuem Laden: denselben Termin ausgewaehlt lassen (Detailansicht nur, wenn es ihn noch gibt). */
        void aktualisieren() {
            String uid = pos < list.size() ? list.get(pos).uid : null;
            list = on(sel); plus = kannAnlegen();
            int neu = -1;
            for (int i = 0; uid != null && i < list.size(); i++) if (uid.equals(list.get(i).uid)) { neu = i; break; }
            if (neu < 0) detail = false;
            pos = neu >= 0 ? neu : Math.max(0, Math.min(pos, zeilen() - 1));
            invalidate();
        }

        void waehle(long start) {
            for (int i = 0; i < list.size(); i++) if (list.get(i).start == start) { pos = i; return; }
        }

        boolean key(int k) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (detail) return true;
                    if (pos > 0) pos--; else { sel.add(Calendar.DAY_OF_MONTH, -1); open(); }
                    break;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (detail) return true;
                    if (pos < zeilen() - 1) pos++; else { sel.add(Calendar.DAY_OF_MONTH, 1); open(); }
                    break;
                case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                    if (plus && pos == list.size()) { formular(null); return true; }
                    if (list.isEmpty()) break;
                    if (detail && Agenda.aktiv(MainActivity.this)) { zeigeAktionen(list.get(pos)); return true; }
                    detail = !detail;
                    break;
                case KeyEvent.KEYCODE_POUND:
                    // Verbindung zum Ort des Termins, Ankunft zum Beginn
                    if (detail && !list.get(pos).location.isEmpty()) {
                        Ev t = list.get(pos);
                        try {
                            startActivity(new android.content.Intent().setClassName("de.schlenstedt.mp02.karte", "de.schlenstedt.mp02.karte.MainActivity")
                                .putExtra("ziel", t.location).putExtra("an", t.start));
                        } catch (Exception x) { status = getString(R.string.departures_not_installed); invalidate(); }
                    }
                    return true;
                case KeyEvent.KEYCODE_5:
                    // Ort des Termins auf der Karte suchen (dort Punkt auf dem Treffer = Fussweg)
                    if (detail && !list.get(pos).location.isEmpty()) {
                        try {
                            startActivity(new android.content.Intent().setClassName("de.schlenstedt.mp02.karte", "de.schlenstedt.mp02.karte.MainActivity")
                                .putExtra("suche", list.get(pos).location));
                        } catch (Exception x) { status = getString(R.string.maps_not_installed); invalidate(); }
                        return true;
                    }
                    return false;
                case KeyEvent.KEYCODE_BACK:
                    if (!detail) return false;
                    detail = false;
                    break;
                default: return false;
            }
            invalidate();
            return true;
        }

        private String when(Ev e) {
            if (e.allDay) return getString(R.string.all_day);
            Calendar s = Calendar.getInstance(); s.setTimeInMillis(e.start);
            if (!same(s, sel)) return getString(R.string.until, hm.format(e.end));
            return e.end > e.start ? hm.format(e.start) + "–" + hm.format(e.end) : hm.format(e.start);
        }

        @Override protected void onDraw(Canvas cv) {
            cv.drawColor(Punkt.BG);
            float w = getWidth();
            p.setTextAlign(Paint.Align.LEFT);
            p.setTextSize(24 * k); p.setColor(Punkt.FG);
            cv.drawText(dayFmt.format(sel.getTime()), 20, 30, p);
            inhalt(cv, w);
            statuszeile(cv, p, w, getHeight());
        }

        private void inhalt(Canvas cv, float w) {
            if (list.isEmpty()) {
                p.setTextSize(20 * k); p.setColor(Punkt.DIM);
                cv.drawText(getString(R.string.no_events), 20, 90, p);
                if (plus) { p.setTextSize(22 * k); p.setColor(Punkt.FG); cv.drawText(getString(R.string.ed_new_event), 20, 90 + 40 * k, p); }
                return;
            }
            if (detail) {
                Ev e = list.get(pos);
                float y = 70;
                p.setTextSize(22 * k); p.setColor(Punkt.FG);
                for (String line : wrap(e.title.isEmpty() ? getString(R.string.untitled) : e.title, w - 40, 3)) { cv.drawText(line, 20, y, p); y += 28 * k; }
                p.setTextSize(19 * k); p.setColor(Punkt.DIM);
                cv.drawText(when(e), 20, y + 4, p); y += 30 * k;
                if (!e.location.isEmpty()) for (String line : wrap(e.location, w - 40, 2)) { cv.drawText(line, 20, y, p); y += 24 * k; }
                if (!e.cal.isEmpty()) cv.drawText(e.cal, 20, y, p);
                if (!e.location.isEmpty() && status.isEmpty() && Punkt.hinweiseAn(getContext())) { p.setTextSize(14 * k); cv.drawText(getString(R.string.hint_event_place), 20, getHeight() - 8, p); } // Tastenhinweis
                return;
            }
            // Liste: ausgewaehlter Eintrag hell, uebrige gedimmt (Punkt-Listenstil)
            int n = zeilen();
            int first = Math.max(0, Math.min(pos - 1, n - 4));
            float y = 72;
            for (int i = first; i < n && i < first + 4; i++) {
                boolean on = i == pos;
                if (i == list.size()) { // letzte Zeile: neuer Termin an diesem Tag
                    p.setColor(on ? Punkt.FG : Punkt.DIM);
                    p.setTextSize((on ? 22 : 19) * k);
                    cv.drawText(getString(R.string.ed_new_event), 20, y, p);
                    y += 46 * k;
                    continue;
                }
                Ev e = list.get(i);
                p.setColor(on ? Punkt.FG : Punkt.DIM);
                p.setTextSize((on ? 22 : 19) * k);
                cv.drawText(ellipsize(e.title.isEmpty() ? getString(R.string.untitled) : e.title, w - 40), 20, y, p);
                p.setTextSize(16 * k);
                cv.drawText(when(e), 20, y + 20 * k, p);
                y += 46 * k;
            }
        }

        private String ellipsize(String s, float max) {
            if (p.measureText(s) <= max) return s;
            while (s.length() > 1 && p.measureText(s + "…") > max) s = s.substring(0, s.length() - 1);
            return s + "…";
        }

        private List<String> wrap(String s, float max, int lines) {
            List<String> out = new ArrayList<>();
            String rest = s.trim();
            while (!rest.isEmpty() && out.size() < lines) {
                int n = p.breakText(rest, true, max, null);
                if (n < rest.length()) { int sp = rest.lastIndexOf(' ', n); if (sp > 0) n = sp; }
                String line = rest.substring(0, n).trim();
                rest = rest.substring(n).trim();
                if (out.size() == lines - 1 && !rest.isEmpty()) line = ellipsize(line + " " + rest, max);
                out.add(line);
            }
            return out;
        }
    }

    // ---------------------------------------------------------------- Bearbeiten (Kalenderspeicher)
    private static final String BEARBEITEN = "bearbeiten", LOESCHEN = "loeschen", NEIN = "nein", JA = "ja";

    boolean kannAnlegen() { return Agenda.aktiv(this) && Agenda.darfSchreiben(this) && !Agenda.beschreibbar(this).isEmpty(); }

    private Punkt.Liste liste() {
        if (aktionen == null) aktionen = new Punkt.Liste(this);
        return aktionen;
    }

    /** Punkt im geoeffneten Termin: Bearbeiten oder Loeschen (Serien und fremde Kalender nur ansehen). */
    private void zeigeAktionen(Ev e) {
        if (e.serie) { status = getString(R.string.ed_series); day.invalidate(); h.postDelayed(this::statusWeg, 4000); return; }
        if (!e.schreibbar || !Agenda.darfSchreiben(this)) { status = getString(R.string.ed_read_only); day.invalidate(); h.postDelayed(this::statusWeg, 4000); return; }
        offen = e;
        List<Punkt.Item> it = new ArrayList<>();
        it.add(new Punkt.Item(getString(R.string.ed_edit), null, BEARBEITEN));
        it.add(new Punkt.Item(getString(R.string.ed_delete), null, LOESCHEN));
        Punkt.Liste l = liste();
        l.set(it, 0);
        mode = 3;
        setContentView(l);
        l.requestFocus();
    }

    private void statusWeg() { if (!syncing) { status = ""; refresh(); } }

    private void frageLoeschen() {
        List<Punkt.Item> it = new ArrayList<>();
        it.add(new Punkt.Item(getString(R.string.ed_no), null, NEIN));
        it.add(new Punkt.Item(getString(R.string.ed_yes_delete), offen.title, JA));
        Punkt.Liste l = liste();
        l.set(it, 0);
        mode = 5;
        setContentView(l);
        l.requestFocus();
    }

    private boolean listenTaste(int k) {
        Punkt.Liste l = liste();
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP: l.move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: l.move(1); return true;
            case KeyEvent.KEYCODE_BACK: zurTagesansicht(offen == null ? 0 : offen.start); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: {
                Object tag = l.current() == null ? null : l.current().tag;
                if (BEARBEITEN.equals(tag)) formular(offen);
                else if (LOESCHEN.equals(tag)) frageLoeschen();
                else if (NEIN.equals(tag)) zurTagesansicht(offen.start);
                else if (JA.equals(tag)) {
                    boolean ok = Agenda.loeschen(this, offen.id);
                    nachAenderung(ok ? getString(R.string.ed_deleted) : getString(R.string.ed_save_failed), 0);
                }
                return true;
            }
            default: return false;
        }
    }

    /** Formular fuer einen neuen (e == null, am gewaehlten Tag) oder vorhandenen Termin. */
    private void formular(Ev e) {
        kalender = Agenda.beschreibbar(this);
        if (kalender.isEmpty() || !Agenda.darfSchreiben(this)) { status = getString(R.string.ed_read_only); refresh(); return; }
        offen = e;
        SimpleDateFormat dFmt = new SimpleDateFormat("dd.MM.yyyy", Locale.ROOT), tFmt = new SimpleDateFormat("HH:mm", Locale.ROOT);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(Punkt.BG);
        l.setPadding(16, 4, 16, 8);
        fKopf = zeile(getString(e == null ? R.string.ed_new_header : R.string.ed_edit_header), false);
        fKopf.setTextSize(20);
        l.addView(fKopf);
        felder.clear();
        fTitel = feld(l, R.string.ed_f_title, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        fDatum = feld(l, R.string.ed_f_date, InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        fBeginn = feld(l, R.string.ed_f_start, InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
        fEnde = feld(l, R.string.ed_f_end, InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
        fOrt = feld(l, R.string.ed_f_location, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        fErinnerung = feld(l, R.string.ed_f_reminder, InputType.TYPE_CLASS_NUMBER);
        fKalender = zeile("", true);
        l.addView(fKalender); felder.add(fKalender);
        fSpeichern = zeile(getString(R.string.ed_save), true);
        l.addView(fSpeichern); felder.add(fSpeichern);
        kalPos = 0;
        if (e == null) {
            fDatum.setText(dFmt.format(sel.getTime()));
            fErinnerung.setText("15");
        } else {
            fTitel.setText(e.title);
            fDatum.setText(dFmt.format(new java.util.Date(e.start)));
            if (!e.allDay) { fBeginn.setText(tFmt.format(new java.util.Date(e.start))); fEnde.setText(tFmt.format(new java.util.Date(e.end))); }
            fOrt.setText(e.location);
            if (e.rem >= 0) fErinnerung.setText(String.valueOf(e.rem));
            for (int i = 0; i < kalender.size(); i++) if (kalender.get(i).id == e.calId) kalPos = i;
        }
        kalenderZeigen();
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setBackgroundColor(Punkt.BG);
        sv.addView(l);
        mode = 4;
        setContentView(sv);
        fokus(0);
    }

    private Eingabe feld(LinearLayout l, int hint, int typ) {
        Eingabe f = new Eingabe(this, getString(hint));
        f.setInputType(typ);
        f.setTextSize(16);
        l.addView(f, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        felder.add(f);
        return f;
    }

    /** Waehlbare Textzeile (Kalender, Speichern): markiert = hell, sonst gedimmt. */
    private TextView zeile(String text, boolean waehlbar) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTypeface(font);
        t.setTextSize(17);
        t.setTextColor(waehlbar ? Punkt.DIM : Punkt.FG);
        t.setPadding(4, 10, 4, 10);
        if (waehlbar) {
            t.setFocusable(true);
            t.setDefaultFocusHighlightEnabled(false);
            t.setOnFocusChangeListener((v, an) -> ((TextView) v).setTextColor(an ? Punkt.FG : Punkt.DIM));
        }
        return t;
    }

    private void kalenderZeigen() { fKalender.setText(getString(R.string.ed_f_calendar, kalender.get(kalPos).name)); }

    private int fokusPos() {
        for (int i = 0; i < felder.size(); i++) if (felder.get(i).hasFocus()) return i;
        return 0;
    }

    private void fokus(int i) {
        View v = felder.get(Math.max(0, Math.min(felder.size() - 1, i)));
        v.requestFocus();
        if (v instanceof Eingabe) ((Eingabe) v).setSelection(((Eingabe) v).getText().length());
    }

    private boolean formTaste(int k) {
        int i = fokusPos();
        switch (k) {
            case KeyEvent.KEYCODE_BACK: fTitel.hideKeyboard(); zurTagesansicht(offen == null ? 0 : offen.start); return true;
            case KeyEvent.KEYCODE_DPAD_UP: fokus(i - 1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: fokus(i + 1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: {
                View v = felder.get(i);
                if (v == fKalender) { kalPos = (kalPos + 1) % kalender.size(); kalenderZeigen(); }
                else if (v == fSpeichern) speichern();
                else fokus(i + 1); // Punkt in einem Feld = weiter zum naechsten
                return true;
            }
            default: return false;
        }
    }

    private void meldung(String s) { fKopf.setText(s); fKopf.setTextColor(Punkt.FG); }

    private void speichern() {
        fTitel.hideKeyboard();
        Calendar tag = datum(fDatum.getText().toString());
        if (tag == null) { meldung(getString(R.string.ed_bad_date)); fokus(1); return; }
        String b = fBeginn.getText().toString().trim(), en = fEnde.getText().toString().trim();
        Ev e = new Ev();
        if (offen != null) { e.id = offen.id; e.calId = offen.calId; }
        e.title = fTitel.getText().toString().trim();
        e.location = fOrt.getText().toString().trim();
        String r = fErinnerung.getText().toString().trim();
        try { e.rem = r.isEmpty() ? -1 : Math.max(0, Integer.parseInt(r)); } catch (NumberFormatException x) { e.rem = -1; }
        if (b.isEmpty()) {
            // ganztags; ein mehrtaegiger Termin behaelt beim Bearbeiten seine Laenge
            e.allDay = true;
            e.start = tag.getTimeInMillis();
            int tage = 1;
            if (offen != null && offen.allDay) tage = (int) Math.max(1, Math.round((offen.end - offen.start) / 86400000.0));
            Calendar ende = (Calendar) tag.clone(); ende.add(Calendar.DAY_OF_MONTH, tage);
            e.end = ende.getTimeInMillis();
        } else {
            int[] von = zeit(b), bis = en.isEmpty() ? null : zeit(en);
            if (von == null) { meldung(getString(R.string.ed_bad_time)); fokus(2); return; }
            if (!en.isEmpty() && bis == null) { meldung(getString(R.string.ed_bad_time)); fokus(3); return; }
            Calendar s = (Calendar) tag.clone(); s.set(Calendar.HOUR_OF_DAY, von[0]); s.set(Calendar.MINUTE, von[1]);
            e.start = s.getTimeInMillis();
            if (bis == null) e.end = e.start + 3600000L; // ohne Ende: eine Stunde
            else {
                Calendar t = (Calendar) tag.clone(); t.set(Calendar.HOUR_OF_DAY, bis[0]); t.set(Calendar.MINUTE, bis[1]);
                e.end = t.getTimeInMillis();
                if (e.end <= e.start) { meldung(getString(R.string.ed_end_before)); fokus(3); return; }
            }
        }
        long id = Agenda.speichern(this, e, kalender.get(kalPos).id);
        sel = (Calendar) tag.clone();
        nachAenderung(getString(id >= 0 ? R.string.ed_saved : R.string.ed_save_failed), e.start);
    }

    /** Nach Speichern/Loeschen: neu lesen, Erinnerungen stellen, gleich abgleichen, zurueck in die Tagesansicht. */
    private void nachAenderung(String meldung, long start) {
        events = Sync.load(this);
        Erinnerung.plan(this, events);
        Agenda.abgleichen(this);
        status = meldung;
        h.postDelayed(this::statusWeg, 4000);
        zurTagesansicht(start);
    }

    /** „14.12.2026“, „14.12.26“, „14.12“, „14122026“, „1412“ (ohne Jahr = dieses Jahr). */
    static Calendar datum(String s) {
        String d = s.trim();
        int tagN, mon, jahr = Calendar.getInstance().get(Calendar.YEAR);
        try {
            String[] t = d.split("[.\\-/ ]+");
            if (t.length >= 2) {
                tagN = Integer.parseInt(t[0]); mon = Integer.parseInt(t[1]);
                if (t.length >= 3 && !t[2].isEmpty()) jahr = Integer.parseInt(t[2]);
            } else if (d.length() == 8 || d.length() == 6 || d.length() == 4) {
                tagN = Integer.parseInt(d.substring(0, 2)); mon = Integer.parseInt(d.substring(2, 4));
                if (d.length() > 4) jahr = Integer.parseInt(d.substring(4));
            } else return null;
        } catch (NumberFormatException x) { return null; }
        if (jahr < 100) jahr += 2000;
        if (mon < 1 || mon > 12 || tagN < 1 || jahr < 1970 || jahr > 2200) return null;
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(jahr, mon - 1, 1);
        if (tagN > c.getActualMaximum(Calendar.DAY_OF_MONTH)) return null;
        c.set(Calendar.DAY_OF_MONTH, tagN);
        return c;
    }

    /** „14:30“, „14.30“, „1430“, „930“, „14“ -> {Stunde, Minute}; null = ungueltig. */
    static int[] zeit(String s) {
        String d = s.trim();
        int hh, mm;
        try {
            String[] t = d.split("[:.\\- ]+");
            if (t.length >= 2) { hh = Integer.parseInt(t[0]); mm = Integer.parseInt(t[1]); }
            else if (d.length() >= 3 && d.length() <= 4) { hh = Integer.parseInt(d.substring(0, d.length() - 2)); mm = Integer.parseInt(d.substring(d.length() - 2)); }
            else if (d.length() >= 1 && d.length() <= 2) { hh = Integer.parseInt(d); mm = 0; }
            else return null;
        } catch (NumberFormatException x) { return null; }
        return hh >= 0 && hh <= 23 && mm >= 0 && mm <= 59 ? new int[]{hh, mm} : null;
    }

    // ---------------------------------------------------------------- Einrichtung
    private View buildSetup() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(Punkt.BG);
        l.setPadding(20, 10, 20, 10);
        TextView t = new TextView(this);
        t.setText(status.isEmpty() ? getString(R.string.connect_icloud) : status);
        t.setTextColor(Punkt.FG); t.setTextSize(18); t.setTypeface(font);
        l.addView(t);
        final EditText user = field(getString(R.string.apple_id), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        user.setText(Sync.prefs(this).getString("user", ""));
        final EditText pass = field(getString(R.string.app_password), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        l.addView(user); l.addView(pass);
        TextView hint = new TextView(this);
        hint.setText(getString(R.string.dot_key_save));
        hint.setTextColor(Punkt.DIM); hint.setTextSize(14); hint.setTypeface(font);
        l.addView(hint);
        View.OnKeyListener save = new View.OnKeyListener() {
            @Override public boolean onKey(View v, int k, KeyEvent e) {
                if (e.getAction() != KeyEvent.ACTION_DOWN || (k != KeyEvent.KEYCODE_DPAD_CENTER && k != KeyEvent.KEYCODE_ENTER)) return false;
                if (user.getText().toString().trim().isEmpty() || pass.getText().toString().trim().isEmpty()) return false;
                Sync.prefs(MainActivity.this).edit().putString("user", user.getText().toString().trim())
                        .putString("pass", pass.getText().toString().trim()).apply();
                status = "";
                show(0);
                sync(true);
                return true;
            }
        };
        user.setOnKeyListener(save); pass.setOnKeyListener(save);
        return l;
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Punkt.FG));
        e.setDefaultFocusHighlightEnabled(false);
        e.setHint(hint); e.setInputType(type); e.setSingleLine(true);
        e.setTextColor(Punkt.FG); e.setHintTextColor(Punkt.DIM); e.setTypeface(font); e.setTextSize(16);
        e.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        e.setGravity(Gravity.CENTER_VERTICAL);
        return e;
    }
}
