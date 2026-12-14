package de.schlenstedt.mp02.wecker;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import de.schlenstedt.mp02.ui.Punkt;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Uhr wie das Punkt-Original (DeskClock): Wecker, Timer, Stoppuhr.
 * Wecker: Alles löschen, Neu, dann die Wecker; Punkt auf einem Wecker = Menue (Ausschalten/Anschalten, Bearbeiten, Löschen).
 * Bearbeiten: Einstellen, Wiederholungen ändern, Weckton (alle Toene aus /system/media/audio, mit Probehoeren).
 * Zeit stellen: hoch/runter oder Ziffern, Punkt = weiter. Nichts laeuft im Takt, ausser der sichtbaren Anzeige.
 * Dazu wie bei Mudita je Wecker oder als Standard: Anschwellen, Vorwecken, Schlummern (mit Hoechstzahl), Vibration;
 * und die Schlafenszeit (Zubettgehen/Aufwachen fuer Mo–Fr und Sa–So, Nicht stoeren, Einschlafen mit …).
 */
public class MainActivity extends Activity {
    static final int HAUPT = 0, WECKER = 1, MENUE = 2, STELLEN = 3, TON = 4, GROSS = 5;
    // Wochentage lang: R.array.days_long; Tonordner und ihre Namen: ORDNER / R.array.sound_folders
    static final String[] ORDNER = {"alarms", "ringtones", "notifications", "ui"};

    interface Wahl { void nimm(String eintrag); }
    interface Zahl { void nimm(int wert); }

    final Handler h = new Handler();
    Punkt.Liste liste;
    Stellen stellen;
    Gross gross;
    TextView titel, toast;
    int modus = HAUPT, selHaupt, selWecker;
    Plan.W w; // in Bearbeitung
    Wahl wahl;
    Runnable menueZurueck;
    MediaPlayer probe;
    boolean uhrZeigen; // Gross zeigt Stoppuhr (sonst laufenden Timer)
    boolean global; // Einstellungen gelten dem Standard (sonst dem Wecker w)
    Plan.W std;     // Standard in Bearbeitung
    Runnable tonZurueck;
    float k;

    final Runnable toastWeg = () -> toast.setVisibility(View.GONE);

    TextView text(float px, int farbe) {
        TextView t = new TextView(this);
        t.setTypeface(Punkt.FONT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px * k);
        t.setTextColor(farbe);
        t.setSingleLine(true);
        return t;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        k = Punkt.scale(this);
        liste = new Punkt.Liste(this);
        stellen = new Stellen(this);
        gross = new Gross(this);
        titel = text(24, Punkt.FG);
        titel.setPadding(Punkt.FOCUS_X, (int) (10 * k), 5, (int) (10 * k));
        toast = text(16, Punkt.DIM);
        toast.setGravity(Gravity.CENTER);
        toast.setPadding(5, 4, 5, 4);
        FrameLayout root = new FrameLayout(this);
        root.addView(liste);
        root.addView(stellen);
        root.addView(gross);
        root.addView(titel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        root.addView(toast, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        setContentView(root);
        toast.setVisibility(View.GONE);
        haupt();
        oeffne(getIntent());
        // „Guten Morgen“ liest /sdcard/MP02 (Wetter, Termine); ohne die Erlaubnis zeigt es nur Gruss und Akku
        if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); oeffne(i); }

    /** Der Helfer verweist hierher („Sanft wecken“ und Schlafenszeit wohnen jetzt im Wecker). */
    void oeffne(Intent i) {
        String seite = i == null ? null : i.getStringExtra("seite");
        if ("einstellungen".equals(seite)) einstellungen(0);
        else if ("schlafenszeit".equals(seite)) schlafenszeit(0);
    }

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this);
        titel.setBackgroundColor(Punkt.BG);
        toast.setBackgroundColor(Punkt.BG);
        if (modus == HAUPT) haupt();
        else if (modus == WECKER) wecker(liste.selected());
        else if (modus == GROSS) gross.weiter();
    }

    @Override protected void onPause() { super.onPause(); stoppeProbe(); h.removeCallbacks(gross.tick); }

    void zeige(int m) {
        if (modus == TON && m != TON) stoppeProbe();
        modus = m;
        liste.setVisibility(m == STELLEN || m == GROSS ? View.GONE : View.VISIBLE);
        stellen.setVisibility(m == STELLEN ? View.VISIBLE : View.GONE);
        gross.setVisibility(m == GROSS ? View.VISIBLE : View.GONE);
        titel.setVisibility(m == MENUE && titel.getText().length() > 0 ? View.VISIBLE : View.GONE);
        (m == STELLEN ? stellen : m == GROSS ? gross : (View) liste).requestFocus();
        if (m == GROSS) gross.weiter(); else h.removeCallbacks(gross.tick);
    }

    void melde(String s) {
        toast.setText(s);
        toast.setVisibility(View.VISIBLE);
        h.removeCallbacks(toastWeg);
        h.postDelayed(toastWeg, 3000);
    }

    static String zwei(long n) { return String.format(Locale.ROOT, "%02d", n); }

    static String hms(long ms) { long s = ms / 1000; return zwei(s / 3600) + ":" + zwei(s / 60 % 60) + ":" + zwei(s % 60); }

    void menue(String t, List<String> e, int sel, Wahl wa, Runnable zurueck) {
        List<Punkt.Item> it = new ArrayList<>();
        for (String s : e) it.add(new Punkt.Item(s));
        liste.set(it, sel);
        liste.hint = "";
        titel.setText(t == null ? "" : t);
        wahl = wa; menueZurueck = zurueck;
        zeige(MENUE);
    }

    /** Menue mit zweiter Zeile (Wert) je Eintrag; wa bekommt den tag (String) des Eintrags. */
    void menueMit(String t, List<Punkt.Item> it, int sel, Wahl wa, Runnable zurueck) {
        liste.set(it, sel);
        liste.hint = "";
        titel.setText(t == null ? "" : t);
        wahl = e -> { Punkt.Item x = liste.current(); if (x != null) wa.nimm((String) x.tag); };
        menueZurueck = zurueck;
        zeige(MENUE);
    }

    void frage(String t, Runnable ja, Runnable nein) {
        final String jaText = getString(R.string.yes);
        menue(t, Arrays.asList(getString(R.string.no), jaText), 0, e -> (jaText.equals(e) ? ja : nein).run(), nein);
    }

    long timerEnde() { return Plan.sp(this).getLong("timer", 0); }

    // ---------- Hauptliste (ClockMain) ----------

    void haupt() {
        List<Punkt.Item> it = new ArrayList<>();
        long jetzt = System.currentTimeMillis(), best = Long.MAX_VALUE;
        Plan.W naechster = null;
        for (Plan.W x : Plan.laden(this)) if (x.an) { long t = Plan.naechste(x, jetzt); if (t < best) { best = t; naechster = x; } }
        it.add(new Punkt.Item(getString(R.string.alarm), naechster == null ? getString(R.string.no_alarm_on) : Plan.zeile(this, naechster), "wecker"));
        long ende = timerEnde();
        // Weltuhr wie im Original (Punkts Weltuhr mit Karte, weiter aus der Punkt-Uhr)
        it.add(new Punkt.Item(getString(R.string.world_clock), null, "welt"));
        it.add(new Punkt.Item(getString(R.string.timer), ende > jetzt ? getString(R.string.running_until, new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date(ende))) : null, "timer"));
        it.add(new Punkt.Item(getString(R.string.stopwatch), gross.laeuft() ? getString(R.string.running) : null, "uhr"));
        it.add(new Punkt.Item(getString(R.string.bedtime), Schlaf.an(this) ? getString(R.string.bedtime_on_weekdays, Schlaf.hm(Schlaf.bett(this, false)), Schlaf.hm(Schlaf.auf(this, false))) : getString(R.string.off), "schlaf"));
        it.add(new Punkt.Item(getString(R.string.settings), null, "einst"));
        liste.set(it, selHaupt);
        liste.hint = "";
        zeige(HAUPT);
    }

    // ---------- Wecker (AlarmMain) ----------

    void wecker(int sel) {
        List<Punkt.Item> it = new ArrayList<>();
        it.add(new Punkt.Item(getString(R.string.delete_all), null, "alle"));
        it.add(new Punkt.Item(getString(R.string.new_alarm), null, "neu"));
        for (Plan.W x : Plan.laden(this))
            it.add(new Punkt.Item(Plan.zeile(this, x) + (x.an ? "" : getString(R.string.suffix_off)), x.an ? getString(R.string.on_rings, Plan.bis(this, Plan.naechste(x, System.currentTimeMillis()))) : getString(R.string.off), x));
        liste.set(it, sel < 0 ? (it.size() > 2 ? 2 : 1) : sel);
        liste.hint = "";
        zeige(WECKER);
    }

    void zurWecker() {
        int sel = -1;
        List<Plan.W> l = Plan.laden(this);
        for (int i = 0; w != null && i < l.size(); i++) if (l.get(i).id == w.id) sel = i + 2;
        wecker(sel >= 0 ? sel : selWecker);
    }

    void sichern() {
        List<Plan.W> l = Plan.laden(this);
        boolean da = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id == w.id) { l.set(i, w); da = true; }
        if (!da) l.add(w);
        Plan.speichern(this, l);
        Plan.planen(this);
    }

    void weckerMenue() {
        final String bearb = getString(R.string.edit), loesch = getString(R.string.delete);
        menue(Plan.zeile(this, w), Arrays.asList(getString(w.an ? R.string.turn_off : R.string.turn_on), bearb, loesch), 0, e -> {
            if (e.equals(bearb)) bearbeiten(0);
            else if (e.equals(loesch)) frage(getString(R.string.delete_alarm_q), () -> {
                List<Plan.W> l = Plan.laden(this);
                for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id == w.id) l.remove(i);
                Plan.speichern(this, l);
                Plan.planen(this);
                w = null;
                wecker(selWecker - 1);
            }, this::weckerMenue);
            else {
                w.an = !w.an;
                sichern();
                zurWecker();
                melde(w.an ? getString(R.string.alarm_time, Plan.bis(this, Plan.naechste(w, System.currentTimeMillis()))) : getString(R.string.switched_off));
            }
        }, this::zurWecker);
    }

    void bearbeiten(int sel) {
        global = false;
        List<Punkt.Item> it = new ArrayList<>();
        it.add(new Punkt.Item(getString(R.string.set_time), String.format(Locale.ROOT, "%02d:%02d", w.h, w.m), "zeit"));
        it.add(new Punkt.Item(getString(R.string.change_repeat), Plan.tage(this, w.tage), "tage"));
        it.add(new Punkt.Item(getString(R.string.alarm_sound), w.ton.isEmpty() ? getString(R.string.as_default) : tonName(w.ton), "ton"));
        optionenZeilen(it, w);
        menueMit(Plan.zeile(this, w), it, sel, e -> {
            if (e.equals("zeit")) stellen.start(getString(R.string.set_time), new int[]{w.h, w.m}, new int[]{23, 59}, new String[]{"", ""}, 75, 1);
            else if (e.equals("tage")) wiederholung();
            else if (e.equals("ton")) { tonZurueck = () -> bearbeiten(2); toene(); }
            else { int s = liste.selected(); option(e, () -> bearbeiten(s)); }
        }, this::zurWecker);
    }

    // ---------- Anschwellen, Vorwecken, Schlummern, Vibration (je Wecker oder Standard) ----------

    static final String[] OPT = {"anschwellen", "vorwecken", "schlummer", "wiederholen", "vibration"};
    String[] optName() { return getResources().getStringArray(R.array.option_names); } // Anschwellen, Vorwecken, Schlummern, …

    static int[] werte(String o) {
        switch (o) {
            case "anschwellen": return Plan.ANSCHWELLEN;
            case "vorwecken": return Plan.VORWECKEN;
            case "schlummer": return Plan.SCHLUMMER;
            case "wiederholen": return Plan.WIEDERHOLEN;
            default: return new int[]{1, 0};
        }
    }

    String wertText(String o, int v) {
        String aus = getString(R.string.off);
        switch (o) {
            case "anschwellen": return v == 0 ? getString(R.string.swell_off) : v < 60 ? getString(R.string.over_s, v) : getString(R.string.over_min, v / 60);
            case "vorwecken": return v == 0 ? aus : getString(R.string.gong_before, v);
            case "schlummer": return v == 0 ? aus : getString(R.string.n_min, v);
            case "wiederholen": return v == 0 ? getString(R.string.unlimited) : v + "×";
            default: return v == 1 ? getString(R.string.on) : aus;
        }
    }

    static int hole(Plan.W x, String o) {
        switch (o) {
            case "anschwellen": return x.anschwellen;
            case "vorwecken": return x.vorwecken;
            case "schlummer": return x.schlummer;
            case "wiederholen": return x.wiederholen;
            default: return x.vibration;
        }
    }

    static void setze(Plan.W x, String o, int v) {
        switch (o) {
            case "anschwellen": x.anschwellen = v; break;
            case "vorwecken": x.vorwecken = v; break;
            case "schlummer": x.schlummer = v; break;
            case "wiederholen": x.wiederholen = v; break;
            default: x.vibration = v;
        }
    }

    Plan.W ziel() { return global ? std : w; }

    void zielSichern() {
        if (global) { Plan.standardSichern(this, std); Plan.planen(this); }
        else sichern();
    }

    void optionenZeilen(List<Punkt.Item> it, Plan.W x) {
        Plan.W s = global ? null : Plan.standard(this);
        for (int i = 0; i < OPT.length; i++) {
            int v = hole(x, OPT[i]);
            it.add(new Punkt.Item(optName()[i], v < 0 && s != null ? getString(R.string.as_default_value, wertText(OPT[i], hole(s, OPT[i]))) : wertText(OPT[i], v), OPT[i]));
        }
    }

    /** Auswahlliste fuer eine Option; beim einzelnen Wecker zuerst „Wie Standard“. */
    void option(String o, Runnable zurueck) {
        int i = Arrays.asList(OPT).indexOf(o);
        if (i < 0) { zurueck.run(); return; }
        final int[] v = werte(o);
        final List<Integer> wahlWerte = new ArrayList<>();
        List<Punkt.Item> it = new ArrayList<>();
        int aktuell = hole(ziel(), o), sel = 0;
        if (!global) { wahlWerte.add(-1); it.add(new Punkt.Item(getString(R.string.as_default_cap), wertText(o, hole(Plan.standard(this), o)), "w")); }
        for (int x : v) {
            if (x == aktuell) sel = it.size();
            wahlWerte.add(x);
            it.add(new Punkt.Item(wertText(o, x), null, "w"));
        }
        menueMit(optName()[i], it, sel, e -> {
            setze(ziel(), o, wahlWerte.get(liste.selected()));
            zielSichern();
            zurueck.run();
        }, zurueck);
    }

    // ---------- Einstellungen (Standard fuer alle Wecker) ----------

    void einstellungen(int sel) {
        global = true;
        std = Plan.standard(this);
        List<Punkt.Item> it = new ArrayList<>();
        it.add(new Punkt.Item(getString(R.string.alarm_sound), std.ton.isEmpty() ? getString(R.string.system_alarm_sound) : tonName(std.ton), "ton"));
        optionenZeilen(it, std);
        it.add(new Punkt.Item(getString(R.string.good_morning), Schlaf.opt(this, Schlaf.GUTEN_MORGEN) ? getString(R.string.good_morning_on) : getString(R.string.off), Schlaf.GUTEN_MORGEN));
        menueMit(getString(R.string.for_all_alarms), it, sel, e -> {
            if (e.equals("ton")) { tonZurueck = () -> einstellungen(0); toene(); }
            else if (e.equals(Schlaf.GUTEN_MORGEN)) { umschalten(e); einstellungen(liste.selected()); }
            else { int s = liste.selected(); option(e, () -> einstellungen(s)); }
        }, this::haupt);
    }

    void umschalten(String key) { Plan.sp(this).edit().putBoolean(key, !Schlaf.opt(this, key)).apply(); }

    // ---------- Schlafenszeit ----------

    void schlafenszeit(int sel) {
        SharedPreferences sp = Plan.sp(this);
        boolean an = Schlaf.an(this);
        List<Punkt.Item> it = new ArrayList<>();
        String aus = getString(R.string.off);
        it.add(new Punkt.Item(getString(R.string.bedtime), an ? getString(R.string.bedtime_on) : aus, Schlaf.AN));
        it.add(new Punkt.Item(getString(R.string.mon_fri), getString(R.string.bed_wake, Schlaf.hm(Schlaf.bett(this, false)), Schlaf.hm(Schlaf.auf(this, false))), "wt"));
        it.add(new Punkt.Item(getString(R.string.sat_sun), getString(R.string.bed_wake, Schlaf.hm(Schlaf.bett(this, true)), Schlaf.hm(Schlaf.auf(this, true))), "we"));
        it.add(new Punkt.Item(getString(R.string.reminder), Schlaf.opt(this, Schlaf.VORHER) ? getString(R.string.reminder_on) : aus, Schlaf.VORHER));
        it.add(new Punkt.Item(getString(R.string.wifi_data_off), Schlaf.opt(this, Schlaf.FUNK) ? getString(R.string.wifi_data_off_on) : aus, Schlaf.FUNK));
        it.add(new Punkt.Item(getString(R.string.screen_dark_warm), Schlaf.opt(this, Schlaf.DIMMEN) ? getString(R.string.screen_dark_warm_on) : aus, Schlaf.DIMMEN));
        int e = sp.getInt(Schlaf.EINSCHLAFEN, 0);
        String[] einschlafen = getResources().getStringArray(R.array.fall_asleep_names);
        it.add(new Punkt.Item(getString(R.string.fall_asleep_with), e == 0 ? getString(R.string.dont_offer) : getString(R.string.fall_asleep_value, einschlafen[e], sp.getInt(Schlaf.EINSCHLAFEN_MIN, 30)), Schlaf.EINSCHLAFEN));
        if (e > 0) it.add(new Punkt.Item(getString(R.string.sleep_timer), getString(R.string.n_min, sp.getInt(Schlaf.EINSCHLAFEN_MIN, 30)), Schlaf.EINSCHLAFEN_MIN));
        menueMit(getString(R.string.bedtime), it, sel, x -> {
            int s = liste.selected();
            if (x.equals("wt") || x.equals("we")) { schlafZeiten(x.equals("we"), 0); return; }
            if (x.equals(Schlaf.AN)) sp.edit().putBoolean(Schlaf.AN, !an).apply();
            else if (x.equals(Schlaf.EINSCHLAFEN)) sp.edit().putInt(Schlaf.EINSCHLAFEN, (e + 1) % einschlafen.length).apply();
            else if (x.equals(Schlaf.EINSCHLAFEN_MIN)) {
                int[] m = Schlaf.EINSCHLAFEN_MINUTEN;
                int j = Arrays.binarySearch(m, sp.getInt(Schlaf.EINSCHLAFEN_MIN, 30));
                sp.edit().putInt(Schlaf.EINSCHLAFEN_MIN, m[(j < 0 ? 0 : j + 1) % m.length]).apply();
            } else umschalten(x);
            Plan.planen(this);
            schlafenszeit(s);
            if (x.equals(Schlaf.AN) && !an) {
                boolean darf = ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).isNotificationPolicyAccessGranted();
                melde(darf ? getString(R.string.bedtime_from, Schlaf.hm(Schlaf.bett(this, Schlaf.istWochenendNacht(this))))
                    : getString(R.string.dnd_not_allowed));
            }
        }, this::haupt);
    }

    void schlafZeiten(boolean we, int sel) {
        List<Punkt.Item> it = new ArrayList<>();
        it.add(new Punkt.Item(getString(R.string.go_to_bed), Schlaf.hm(Schlaf.bett(this, we)), "bett"));
        it.add(new Punkt.Item(getString(R.string.wake_up), Schlaf.hm(Schlaf.auf(this, we)), "auf"));
        final String wk = we ? Schlaf.WECKEN_WE : Schlaf.WECKEN;
        it.add(new Punkt.Item(getString(R.string.alarm), getString(Schlaf.opt(this, wk) ? R.string.on : R.string.off), wk));
        menueMit(getString(we ? R.string.sat_sun : R.string.mon_fri), it, sel, x -> {
            if (x.equals(wk)) { umschalten(wk); Plan.planen(this); schlafZeiten(we, 2); return; }
            int v = x.equals("bett") ? Schlaf.bett(this, we) : Schlaf.auf(this, we);
            int zweck = (x.equals("bett") ? 3 : 4) + (we ? 2 : 0);
            stellen.start(getString(x.equals("bett") ? R.string.go_to_bed : R.string.wake_up), new int[]{v / 60, v % 60}, new int[]{23, 59}, new String[]{"", ""}, 75, zweck);
        }, () -> schlafenszeit(we ? 2 : 1));
    }

    static final String[] SCHLAF_KEY = {Schlaf.WT_BETT, Schlaf.WT_AUF, Schlaf.WE_BETT, Schlaf.WE_AUF};

    void wiederholung() {
        int t = w.tage, sel = t == 0 ? 0 : t == 0x7f ? 1 : t == 0x1f ? 2 : t == 0x60 ? 3 : 4;
        final List<String> optionen = Arrays.asList(getString(R.string.once), getString(R.string.every_day), getString(R.string.weekdays), getString(R.string.weekend), getString(R.string.choose_days));
        menue(getString(R.string.change_repeat), optionen, sel, e -> {
            int j = optionen.indexOf(e);
            if (j == 4) { tage(0); return; }
            w.tage = j == 0 ? 0 : j == 1 ? 0x7f : j == 2 ? 0x1f : 0x60;
            sichern();
            bearbeiten(1);
        }, () -> bearbeiten(1));
    }

    /** Tage bestimmen: Einstellen oben, darunter die Tage mit Haken (wie AlarmDefineDay). */
    void tage(int sel) {
        List<String> e = new ArrayList<>();
        e.add(getString(R.string.set_time));
        String[] tageLang = getResources().getStringArray(R.array.days_long);
        for (int i = 0; i < 7; i++) e.add(((w.tage & (1 << i)) != 0 ? "✓ " : "    ") + tageLang[i]);
        menue(getString(R.string.choose_days), e, sel, x -> {
            int i = liste.selected() - 1;
            if (i < 0) { sichern(); bearbeiten(1); return; }
            w.tage ^= 1 << i;
            tage(i + 1);
        }, () -> { sichern(); bearbeiten(1); });
    }

    String tonName(String pfad) {
        if (pfad == null || pfad.isEmpty()) return getString(R.string.standard);
        String n = new File(pfad).getName();
        int p = n.lastIndexOf('.');
        return (p > 0 ? n.substring(0, p) : n).replace('_', ' ');
    }

    void toene() {
        List<Punkt.Item> it = new ArrayList<>();
        it.add(new Punkt.Item(getString(R.string.standard), getString(global ? R.string.system_alarm_sound : R.string.as_in_settings), ""));
        int sel = 0;
        String aktuell = ziel().ton;
        String[] ordnerName = getResources().getStringArray(R.array.sound_folders);
        for (int oi = 0; oi < ORDNER.length; oi++) {
            String[] o = {ORDNER[oi], ordnerName[oi]};
            File[] f = new File("/system/media/audio/" + o[0]).listFiles();
            if (f == null) continue;
            Arrays.sort(f);
            for (File x : f) {
                if (!x.isFile()) continue;
                if (x.getPath().equals(aktuell)) sel = it.size();
                it.add(new Punkt.Item(tonName(x.getPath()), o[1], x.getPath()));
            }
        }
        liste.set(it, sel);
        liste.hint = "";
        zeige(TON);
        probe();
    }

    void probe() {
        stoppeProbe();
        Punkt.Item it = liste.current();
        if (it == null || ((String) it.tag).isEmpty()) return;
        try {
            probe = new MediaPlayer();
            probe.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            probe.setDataSource((String) it.tag);
            probe.prepare();
            probe.start();
        } catch (Exception e) { stoppeProbe(); }
    }

    void stoppeProbe() { if (probe != null) { try { probe.release(); } catch (Exception ignored) { } probe = null; } }

    /** Ergebnis von „Zeit stellen“. zweck 0 = neuer Wecker, 1 = Wecker einstellen, 2 = Timer. */
    void gestellt(int zweck, int[] v) {
        if (zweck >= 3) { // Schlafenszeit: 3/4 Mo–Fr Bett/Auf, 5/6 Sa–So
            Plan.sp(this).edit().putInt(SCHLAF_KEY[zweck - 3], v[0] * 60 + v[1]).apply();
            Plan.planen(this);
            schlafZeiten(zweck >= 5, zweck % 2 == 1 ? 0 : 1);
            return;
        }
        if (zweck == 2) {
            long ms = (v[0] * 3600L + v[1] * 60L + v[2]) * 1000;
            if (ms == 0) { haupt(); return; }
            Plan.sp(this).edit().putLong("timerDauer", ms).putLong("timer", System.currentTimeMillis() + ms).apply();
            Plan.planen(this);
            uhrZeigen = false;
            zeige(GROSS);
            return;
        }
        w.h = v[0]; w.m = v[1];
        if (zweck == 0) w.an = true;
        sichern();
        if (zweck == 0) { zurWecker(); melde(getString(R.string.alarm_time, String.format(Locale.ROOT, "%02d:%02d", w.h, w.m) + ", " + Plan.bis(this, Plan.naechste(w, System.currentTimeMillis())))); }
        else bearbeiten(0);
    }

    void stellenAbbrechen(int zweck) {
        if (zweck >= 3) schlafZeiten(zweck >= 5, zweck % 2 == 1 ? 0 : 1);
        else if (zweck == 1) bearbeiten(0); else if (zweck == 0) zurWecker(); else haupt();
    }

    // ---------- Tasten ----------

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        if (modus == STELLEN) return stellen.taste(c) || super.onKeyDown(c, e);
        if (modus == GROSS) return gross.taste(c) || super.onKeyDown(c, e);
        Punkt.Item it = liste.current();
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN:
                if (liste.move(c == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1) && modus == TON) probe();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (modus == HAUPT) return super.onKeyDown(c, e);
                if (modus == WECKER) haupt();
                else if (modus == MENUE) menueZurueck.run();
                else if (modus == TON) tonZurueck.run();
                return true;
            case KeyEvent.KEYCODE_POUND: // Abkuerzung: neuer Wecker
                if (modus == WECKER || modus == HAUPT) neu();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (it == null) return true;
                if (modus == MENUE) wahl.nimm(it.text);
                else if (modus == TON) { ziel().ton = (String) it.tag; zielSichern(); tonZurueck.run(); }
                else if (modus == HAUPT) {
                    selHaupt = liste.selected();
                    if ("wecker".equals(it.tag)) wecker(-1);
                    else if ("timer".equals(it.tag)) {
                        if (timerEnde() > System.currentTimeMillis()) { uhrZeigen = false; zeige(GROSS); }
                        else { long d = Plan.sp(this).getLong("timerDauer", 300000) / 1000; stellen.start(getString(R.string.timer), new int[]{(int) (d / 3600), (int) (d / 60 % 60), (int) (d % 60)}, new int[]{23, 59, 59}, new String[]{getString(R.string.unit_h), getString(R.string.unit_min), getString(R.string.unit_s)}, 77, 2); }
                    } else if ("schlaf".equals(it.tag)) schlafenszeit(0);
                    else if ("einst".equals(it.tag)) einstellungen(0);
                    else if ("welt".equals(it.tag)) { try { startActivity(new Intent().setClassName("com.android.deskclock", "com.android.deskclock.worldclock.WorldClockActivity")); } catch (Exception ex) { Punkt.toast(this, getString(R.string.world_clock)); } }
                    else { uhrZeigen = true; zeige(GROSS); }
                } else if (modus == WECKER) {
                    selWecker = liste.selected();
                    if ("alle".equals(it.tag)) {
                        if (Plan.laden(this).isEmpty()) return true;
                        frage(getString(R.string.delete_all_alarms_q), () -> { Plan.speichern(this, new ArrayList<Plan.W>()); Plan.planen(this); w = null; wecker(1); }, () -> wecker(selWecker));
                    } else if ("neu".equals(it.tag)) neu();
                    else { w = (Plan.W) it.tag; weckerMenue(); }
                }
                return true;
            default: return super.onKeyDown(c, e);
        }
    }

    void neu() {
        w = new Plan.W();
        w.id = Plan.neueId(this);
        w.h = 7;
        stellen.start(getString(R.string.new_alarm), new int[]{7, 0}, new int[]{23, 59}, new String[]{"", ""}, 75, 0);
    }

    // ---------- Zeit stellen (AlarmActivityMP02 / TimerActivity) ----------

    /** Zahlenfelder (Std:Min bzw. Std:Min:Sek) gross; hoch/runter oder zwei Ziffern je Feld; Punkt = weiter. */
    final class Stellen extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] wert = new int[2], max = new int[2];
        String[] namen = new String[2];
        int feld, getippt, zweck, groesse;
        String kopf = "";

        Stellen(Context c) { super(c); setFocusable(true); setDefaultFocusHighlightEnabled(false); p.setTypeface(Punkt.FONT); }

        void start(String t, int[] v, int[] m, String[] n, int px, int z) {
            kopf = t; wert = v; max = m; namen = n; groesse = px; zweck = z; feld = 0; getippt = 0;
            zeige(STELLEN);
            invalidate();
        }

        boolean taste(int c) {
            if (c >= KeyEvent.KEYCODE_0 && c <= KeyEvent.KEYCODE_9) {
                int d = c - KeyEvent.KEYCODE_0;
                wert[feld] = getippt == 0 ? Math.min(d, max[feld]) : Math.min(max[feld], wert[feld] * 10 + d);
                getippt++;
                if ((getippt >= 2 || wert[feld] * 10 > max[feld]) && feld < wert.length - 1) { feld++; getippt = 0; }
                else if (getippt >= 2) getippt = 0;
            } else if (c == KeyEvent.KEYCODE_DPAD_UP || c == KeyEvent.KEYCODE_DPAD_DOWN) {
                int n = max[feld] + 1;
                wert[feld] = (wert[feld] + (c == KeyEvent.KEYCODE_DPAD_UP ? 1 : n - 1)) % n;
                getippt = 0;
            } else if (c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER) {
                if (feld < wert.length - 1) { feld++; getippt = 0; }
                else { gestellt(zweck, wert); return true; }
            } else if (c == KeyEvent.KEYCODE_BACK) {
                if (feld > 0) { feld--; getippt = 0; }
                else { stellenAbbrechen(zweck); return true; }
            } else return false;
            invalidate();
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(Punkt.BG);
            // wie Punkts „Neuer Alarm“: nur die Zahlen, mittig, aktives Feld weiss, kein Titel, keine Linie
            float g = groesse * k;
            p.setTextSize(g);
            StringBuilder alles = new StringBuilder();
            for (int i = 0; i < wert.length; i++) alles.append(i > 0 ? ":" : "").append(zwei(wert[i]));
            while (p.measureText(alles.toString()) > getWidth() - 10 && g > 30) { g -= 3; p.setTextSize(g); }
            float x = (getWidth() - p.measureText(alles.toString())) / 2f, y = getHeight() / 2f + g * 0.35f;
            for (int i = 0; i < wert.length; i++) {
                if (i > 0) { p.setTextSize(g); p.setColor(Punkt.DIM); c.drawText(":", x, y, p); x += p.measureText(":"); }
                String s = zwei(wert[i]);
                p.setTextSize(g);
                float sw = p.measureText(s);
                p.setColor(i == feld ? Punkt.FG : Punkt.DIM);
                c.drawText(s, x, y, p);
                if (!namen[i].isEmpty()) {
                    p.setTextSize(Punkt.ROW_T * k);
                    c.drawText(namen[i], x + (sw - p.measureText(namen[i])) / 2, y - g * 0.8f, p);
                }
                x += sw;
            }
            if (Punkt.hinweiseAn(getContext())) {
                p.setTextSize(15 * k); p.setColor(Punkt.DIM);
                c.drawText(Punkt.fit(p, getString(R.string.hint_set_time), getWidth() - 10), 5, getHeight() - 5 * k, p);
            }
        }
    }

    // ---------- Laufender Timer / Stoppuhr (TimerOngoingActivity / StopwatchActivity) ----------

    /** Grosse Zeit (77 px, HH:MM:SS); zeichnet einmal je Sekunde, nur solange sichtbar. */
    final class Gross extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Runnable tick = new Runnable() {
            @Override public void run() {
                invalidate();
                if (modus != GROSS) return;
                if (!uhrZeigen && timerEnde() <= System.currentTimeMillis()) { haupt(); return; } // der Alarm uebernimmt
                if (uhrZeigen && !laeuft()) return;
                long ms = uhrZeigen ? zeit() : timerEnde() - System.currentTimeMillis();
                h.postDelayed(this, 1000 - ms % 1000 + 5);
            }
        };

        Gross(Context c) { super(c); setFocusable(true); setDefaultFocusHighlightEnabled(false); p.setTypeface(Punkt.FONT); }

        long basis() { return Plan.sp(getContext()).getLong("uhrBasis", 0); }
        long summe() { return Plan.sp(getContext()).getLong("uhrSumme", 0); }
        boolean laeuft() { long b = basis(); return b > 0 && b <= SystemClock.elapsedRealtime(); }
        long zeit() { return summe() + (laeuft() ? SystemClock.elapsedRealtime() - basis() : 0); }

        void weiter() { h.removeCallbacks(tick); h.post(tick); }

        boolean taste(int c) {
            if (c == KeyEvent.KEYCODE_BACK) { haupt(); return true; }
            if (!uhrZeigen) {
                if (c != KeyEvent.KEYCODE_DPAD_CENTER && c != KeyEvent.KEYCODE_ENTER) return false;
                final String zurueck = getString(R.string.reset);
                menue(getString(R.string.timer), Arrays.asList(zurueck, getString(R.string.cancel)), 0, e -> {
                    if (e.equals(zurueck)) { Plan.sp(MainActivity.this).edit().putLong("timer", 0).apply(); Plan.planen(MainActivity.this); haupt(); }
                    else zeige(GROSS);
                }, () -> zeige(GROSS));
                return true;
            }
            if (c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER) {
                if (laeuft()) Plan.sp(getContext()).edit().putLong("uhrSumme", zeit()).putLong("uhrBasis", 0).apply();
                else Plan.sp(getContext()).edit().putLong("uhrBasis", SystemClock.elapsedRealtime()).apply();
                weiter();
            } else if (c == KeyEvent.KEYCODE_0) {
                if (!laeuft()) Plan.sp(getContext()).edit().putLong("uhrSumme", 0).apply();
                invalidate();
            } else return false;
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(Punkt.BG);
            p.setTextSize(Punkt.ROW_T * k); p.setColor(Punkt.DIM);
            c.drawText(getString(uhrZeigen ? R.string.stopwatch : R.string.timer), Punkt.ROW_X, 36 * k, p);
            String t = hms(uhrZeigen ? zeit() : Math.max(0, timerEnde() - System.currentTimeMillis() + 999));
            float g = 77 * k;
            p.setTextSize(g);
            while (p.measureText(t) > getWidth() - 10 && g > 30) { g -= 3; p.setTextSize(g); }
            p.setColor(Punkt.FG);
            c.drawText(t, Punkt.FOCUS_X, getHeight() / 2f + g * 0.35f, p);
            p.setTextSize(Punkt.ROW_T * k); p.setColor(Punkt.DIM);
            String unten = getString(uhrZeigen ? (laeuft() ? R.string.dot_stop : R.string.dot_start_0_reset) : R.string.dot_reset);
            c.drawText(Punkt.fit(p, unten, getWidth() - Punkt.ROW_X - 5), Punkt.ROW_X, getHeight() - 12 * k, p);
        }
    }
}
