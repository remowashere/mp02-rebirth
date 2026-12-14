package de.schlenstedt.mp02.fokus;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import de.schlenstedt.mp02.ui.Punkt;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fokus: Atmen, Meditation, Pomodoro und Klangraeume. Liste wie im Punkt-Menue.
 * Klangraeume: Punkt spielt/stoppt, 4/6 Schlaf-Timer (aus/15/30/45/60 min), 0 stoppt, Zurueck = Liste (Klang laeuft weiter).
 * Liste: hoch/runter, Punkt starten; 4/6 aendert Atemtempo bzw. eigene Zeit.
 * Laufend: Punkt = Pause/weiter (Atmen: beenden), 0 = beenden, Zurueck = Liste (laeuft weiter).
 */
public class MainActivity extends Activity {
    static final int ATMEN = 0, MED10 = 1, MED20 = 2, POMO = 3, EIGEN = 4, KLANG = 5;
    float k;
    int custom = 15, rate = 6;
    boolean list = true, beenden; // beenden: erste 0 gedrueckt, zweite 0 beendet
    boolean klang; // Liste zeigt die Klangraeume
    int klangMin = 30, selHaupt;
    SharedPreferences einst;
    Punkt.Liste liste;
    Screen view;
    final Handler h = new Handler();
    final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!list) view.invalidate();
            boolean breathing = !list && Ende.st(MainActivity.this).getInt("kind", 0) == 2 && Ende.st(MainActivity.this).getBoolean("on", false);
            h.postDelayed(this, breathing ? 80 : 1000); // fluessiger Kreis nur beim Atmen und nur bei offenem Bildschirm
        }
    };
    final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { view.invalidate(); if (list) fill(liste.selected()); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Punkt.fenster(this);
        k = Punkt.scale(this);
        einst = getSharedPreferences("einst", MODE_PRIVATE);
        custom = einst.getInt("custom", 15);
        rate = einst.getInt("rate", 6);
        klangMin = einst.getInt("klangMin", 30);
        liste = new Punkt.Liste(this);
        view = new Screen(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(liste);
        root.addView(view);
        setContentView(root);
        fill(0);
        show(!running());
        aufruf(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); aufruf(i); }

    /**
     * Von aussen: „klangraum“ (+ „minuten“) aus der Schlafenszeit des Weckers startet den zuletzt gehoerten Klangraum
     * (sonst den ersten) mit Schlaf-Timer; „klangraeume“ (aus der Mitteilung) oeffnet nur die Liste.
     */
    void aufruf(Intent i) {
        if (i == null) return;
        if (i.getBooleanExtra("klangraum", false)) {
            i.removeExtra("klangraum"); // nicht noch einmal beim Drehen/Neuaufbau
            int min = i.getIntExtra("minuten", klangMin);
            List<java.io.File> l = Klang.liste();
            if (l.isEmpty()) { zuKlang(); liste.status(getString(R.string.no_sounds_in_folder)); return; }
            String letzter = einst.getString("klangLetzter", ""), pfad = l.get(0).getPath();
            for (java.io.File f : l) if (f.getPath().equals(letzter)) pfad = letzter;
            Klang.start(this, pfad, min);
            zuKlang();
            liste.status(Klang.name(new java.io.File(pfad)) + (min > 0 ? " · " + getString(R.string.off_after_min, min) : ""));
        } else if (i.getBooleanExtra("klangraeume", false)) zuKlang();
    }

    void zuKlang() {
        // Klaenge liegen in /sdcard/Klangraeume: Erlaubnis einmal erfragen (sonst bliebe die Liste ohne Erklaerung leer)
        if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
        if (!list) show(true);
        if (!klang) selHaupt = liste.selected();
        klang = true;
        fill(0);
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] r) { if (list && klang) fill(liste.selected()); }

    String timerText() { return klangMin == 0 ? getString(R.string.no_timer) : getString(R.string.off_after_min, klangMin); }

    boolean running() { SharedPreferences s = Ende.st(this); return s.getBoolean("on", false) || s.getLong("left", 0) > 0; }

    void fill(int select) {
        List<Punkt.Item> it = new ArrayList<>();
        if (klang) {
            String l = Klang.laeuft;
            if (l != null) {
                long rest = Klang.ende > 0 ? Math.max(1, (Klang.ende - System.currentTimeMillis() + 59999) / 60000) : 0;
                it.add(new Punkt.Item(getString(R.string.stop), Klang.name(new java.io.File(l)) + " · " + (rest > 0 ? getString(R.string.min_left, rest) : getString(R.string.no_timer)), "stopp"));
            }
            for (java.io.File f : Klang.liste())
                it.add(new Punkt.Item(Klang.name(f), (f.getPath().equals(l) ? getString(R.string.playing_prefix) : "") + timerText() + " · 4/6", f.getPath()));
            if (it.isEmpty()) it.add(new Punkt.Item(getString(R.string.no_sounds), getString(R.string.no_sounds_sub), null));
            liste.set(it, select);
            liste.hint = getString(R.string.hint_sounds);
            return;
        }
        it.add(new Punkt.Item(getString(R.string.breathe), getString(R.string.breaths_per_min, rate), null));
        it.add(new Punkt.Item(getString(R.string.meditation_n, 10)));
        it.add(new Punkt.Item(getString(R.string.meditation_n, 20)));
        it.add(new Punkt.Item(getString(R.string.pomodoro), null, null));
        it.add(new Punkt.Item(getString(R.string.own_time), getString(R.string.own_time_sub, custom), null));
        it.add(new Punkt.Item(getString(R.string.soundscapes), Klang.laeuft != null ? getString(R.string.playing_name, Klang.name(new java.io.File(Klang.laeuft))) : null, null));
        liste.set(it, select);
        liste.hint = "";
    }

    void show(boolean showList) {
        list = showList;
        liste.setVisibility(list ? View.VISIBLE : View.GONE);
        view.setVisibility(list ? View.GONE : View.VISIBLE);
        beenden = false;
        if (list) { fill(liste.selected()); if (running()) liste.status(getString(R.string.still_running)); }
        view.invalidate();
    }

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this);
        view.invalidate(); liste.invalidate();
        registerReceiver(rx, new IntentFilter("de.schlenstedt.mp02.fokus.TICK"));
        h.post(tick);
    }

    @Override protected void onPause() { super.onPause(); unregisterReceiver(rx); h.removeCallbacks(tick); }

    void stopAll() { Atem.stop(this); Ende.stop(this); }

    void begin() {
        if (liste.selected() == KLANG) { zuKlang(); return; }
        stopAll();
        switch (liste.selected()) {
            case ATMEN: Atem.start(this, rate); break;
            case MED10: Ende.start(this, 0, 0, 10 * 60000L, getString(R.string.meditation)); Ende.signal(this, 0); break;
            case MED20: Ende.start(this, 0, 0, 20 * 60000L, getString(R.string.meditation)); Ende.signal(this, 0); break;
            case POMO: Ende.start(this, 1, 0, 25 * 60000L, getString(R.string.work_n, 1)); break;
            default: Ende.start(this, 0, 0, custom * 60000L, getString(R.string.n_minutes, custom)); Ende.signal(this, 0); break;
        }
        show(false);
    }

    void tempo(int d) {
        rate = Math.max(3, Math.min(12, rate + d));
        einst.edit().putInt("rate", rate).apply();
    }

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        SharedPreferences s = Ende.st(this);
        if (list && klang) {
            Punkt.Item it = liste.current();
            switch (c) {
                case KeyEvent.KEYCODE_DPAD_UP: liste.move(-1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: liste.move(1); return true;
                case KeyEvent.KEYCODE_4: case KeyEvent.KEYCODE_6: {
                    int[] t = Klang.TIMER;
                    int j = 0;
                    for (int x = 0; x < t.length; x++) if (t[x] == klangMin) j = x;
                    klangMin = t[(j + (c == KeyEvent.KEYCODE_6 ? 1 : t.length - 1)) % t.length];
                    einst.edit().putInt("klangMin", klangMin).apply();
                    Klang.timer(this, klangMin);
                    fill(liste.selected());
                    liste.status(timerText());
                    return true;
                }
                case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_5:
                    if (it == null || it.tag == null) return true;
                    if ("stopp".equals(it.tag) || it.tag.equals(Klang.laeuft)) { Klang.stop(this); liste.status(getString(R.string.fading_out)); }
                    else { Klang.start(this, (String) it.tag, klangMin); liste.status(it.text + " · " + timerText()); liste.postDelayed(() -> fill(liste.selected()), 600); }
                    return true;
                case KeyEvent.KEYCODE_0: Klang.stop(this); liste.status(getString(R.string.fading_out)); return true;
                case KeyEvent.KEYCODE_BACK: klang = false; fill(selHaupt); return true;
                default: return super.onKeyDown(c, e);
            }
        }
        if (list) {
            int sel = liste.selected();
            switch (c) {
                case KeyEvent.KEYCODE_DPAD_UP: liste.move(-1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: liste.move(1); return true;
                case KeyEvent.KEYCODE_4: case KeyEvent.KEYCODE_6: {
                    int d = c == KeyEvent.KEYCODE_6 ? 1 : -1;
                    if (sel == EIGEN) custom = Math.max(1, Math.min(180, custom + d * (custom > 10 || (custom == 10 && d > 0) ? 5 : 1)));
                    else if (sel == ATMEN) tempo(d);
                    einst.edit().putInt("custom", custom).apply();
                    fill(sel);
                    return true;
                }
                case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: begin(); return true;
                case KeyEvent.KEYCODE_BACK:
                    if (running()) { show(false); return true; }
                    return super.onKeyDown(c, e);
                default: return super.onKeyDown(c, e);
            }
        }
        boolean breath = s.getInt("kind", 0) == 2;
        if (c != KeyEvent.KEYCODE_0) beenden = false;
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_5:
                if (breath) { stopAll(); show(true); }
                else if (s.getBoolean("on", false)) Ende.pause(this);
                else if (s.getLong("left", 0) > 0) Ende.resume(this);
                else show(true);
                break;
            case KeyEvent.KEYCODE_4: if (breath) { tempo(-1); Atem.start(this, rate); } break;
            case KeyEvent.KEYCODE_6: if (breath) { tempo(1); Atem.start(this, rate); } break;
            case KeyEvent.KEYCODE_0: // beenden wie ueberall: 0 zweimal
                if (!beenden && running()) { beenden = true; break; }
                stopAll(); show(true); break;
            case KeyEvent.KEYCODE_BACK: show(true); break;
            default: return super.onKeyDown(c, e);
        }
        view.invalidate();
        return true;
    }

    /** Laufende Ansicht: grosse Ziffern wie auf dem Punkt-Sperrbildschirm, darunter eine duenne Fortschrittslinie. */
    final class Screen extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Screen(Context c) { super(c); setDefaultFocusHighlightEnabled(false); p.setTypeface(Punkt.FONT); }

        void text(Canvas c, String s, float x, float y, float size, int col) {
            p.setTextSize(size * k); p.setColor(col); p.setStyle(Paint.Style.FILL);
            c.drawText(s, x, y, p);
        }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(Punkt.BG);
            SharedPreferences s = Ende.st(getContext());
            if (s.getInt("kind", 0) == 2) { breath(c, s); return; }
            boolean on = s.getBoolean("on", false);
            long left = on ? Math.max(0, s.getLong("end", 0) - System.currentTimeMillis()) : s.getLong("left", 0);
            long total = Math.max(1, s.getLong("total", 1));
            long sec = (left + 999) / 1000;
            text(c, s.getString("label", ""), Punkt.ROW_X, 52 * k, Punkt.ROW_T, Punkt.DIM);
            text(c, String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60), Punkt.FOCUS_X + 3, 128 * k, 72, Punkt.FG);
            float w = getWidth() - 2 * Punkt.ROW_X;
            p.setColor(Punkt.FAINT); c.drawRect(Punkt.ROW_X, 146 * k, Punkt.ROW_X + w, 147 * k, p);
            p.setColor(Punkt.FG); c.drawRect(Punkt.ROW_X, 146 * k, Punkt.ROW_X + w * (total - left) / total, 147 * k, p);
            String state = getString(beenden ? R.string.again_0_end : on ? R.string.running : left > 0 ? R.string.pause : R.string.finished);
            text(c, state, Punkt.ROW_X, 186 * k, Punkt.ROW_T, Punkt.DIM);
        }

        void breath(Canvas c, SharedPreferences s) {
            int r = s.getInt("rate", 6);
            long all = Atem.cycle(r), t = (System.currentTimeMillis() - s.getLong("since", 0)) % all;
            long in = (long) (all * Atem.IN);
            float f = t < in ? (float) t / in : 1f - (float) (t - in) / (all - in);
            f = (float) (0.5 - 0.5 * Math.cos(Math.PI * f));
            float cx = getWidth() / 2f, cy = getHeight() / 2f + 8 * k;
            float rad = 10 + f * (getHeight() / 2f - 30 * k);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(Punkt.FG);
            c.drawCircle(cx, cy, rad, p);
            text(c, getString(t < in ? R.string.breathe_in : R.string.breathe_out), Punkt.ROW_X, 28 * k, Punkt.ROW_T, Punkt.DIM);
            String min = beenden ? getString(R.string.again_0_end) : (System.currentTimeMillis() - s.getLong("since", 0)) / 60000 + " min";
            p.setTextSize(Punkt.ROW_T * k);
            text(c, min, getWidth() - Punkt.ROW_X - p.measureText(min), 28 * k, Punkt.ROW_T, Punkt.DIM);
        }
    }
}
