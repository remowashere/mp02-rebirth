package de.schlenstedt.mp02.helfer;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.WindowManager;
import de.schlenstedt.mp02.ui.Punkt;
import java.util.ArrayList;
import java.util.List;

/**
 * Einstellungen des Helfers im Stil des Punkt-Menues. Punkt schaltet die markierte Zeile um.
 * Oben das Haeufige (Bildschirm, Ruhe), dann zwei Unterseiten „Telefonieren“ und „Weitere“; Zurueck fuehrt hoch.
 * Gespeichert wird sofort; der Dienst liest die Werte bei jedem Ereignis neu.
 */
public class Einstellungen extends Activity {
    static final String RUHE_FAV = "ruhe_nur_favoriten", VORWECKER = "vorwecker", OHR = "ohr", LADEN = "ladehinweis", HELL_AUTO = "hell_auto", LAUT_PFEILE = "laut_pfeile";

    static SharedPreferences p(Context c) { return c.getSharedPreferences("einst", Context.MODE_PRIVATE); }
    static boolean get(Context c, String k) { return p(c).getBoolean(k, !k.equals(RUHE_FAV) && !k.equals(HELL_AUTO) && !k.equals(Annehmen.HEBEN) && !k.equals(LAUT_PFEILE) && !k.equals(Sensorruhe.KEY)); } // Sensorruhe ab Werk aus: der Startbildschirm ist jetzt selbst repariert

    Punkt.Liste liste;
    static final int HAUPT = 0, TELEFON = 1, WEITERE = 2, KUERZEL = 3, TASTEN = 4, AUSWAHL = 5, ANZEIGE = 6, TOENE = 7, WECKER = 8;
    int seite = HAUPT, merk, bereich, merkBereich;
    // Auswahlliste wie bei Punkt: Werte untereinander, der aktuelle ist gewaehlt; Punkt uebernimmt, Zurueck verwirft
    String wahlKey; String[] wahlWerte; int wahlVon, wahlMerk;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Punkt.fenster(this);
        liste = new Punkt.Liste(this);
        setContentView(liste);
    }

    @Override protected void onResume() { super.onResume(); Punkt.fenster(this); fill(liste.selected()); }

    void fill(int sel) {
        List<Punkt.Item> it = new ArrayList<>();
        String[] wm = getResources().getStringArray(R.array.warm_modi), ws = getResources().getStringArray(R.array.warm_staerken);
        String aus = getString(R.string.off);
        if (seite == HAUPT) {
            // Aufbau wie Punkts Einstellungen; eigene Bereiche dazwischen, Punkts Seiten oeffnen direkt
            it.add(new Punkt.Item(getString(R.string.og_network), null, "og:Settings$NetworkDashboardActivity"));
            it.add(new Punkt.Item(getString(R.string.og_datetime), null, "og:Settings$DatetimeDashboardActivity"));
            it.add(new Punkt.Item(getString(R.string.og_preferences), null, "s4"));
            it.add(new Punkt.Item(getString(R.string.sounds), null, "s5"));
            it.add(new Punkt.Item(getString(R.string.quiet_mode), Ruhe.on(this) ? getString(R.string.on) : aus, "ruhe"));
            it.add(new Punkt.Item(getString(R.string.alarms), null, "s6"));
            it.add(new Punkt.Item(getString(R.string.og_apps), null, "og:Settings$ApplicationsDashboardActivity"));
            it.add(new Punkt.Item(getString(R.string.calls), null, "s1"));
            it.add(new Punkt.Item(getString(R.string.og_voicemail), null, "og:MpVoicemailSettingsActivity"));
            it.add(new Punkt.Item(getString(R.string.og_security), null, "og:Settings$SecurityDashboardActivity"));
            it.add(new Punkt.Item(getString(R.string.more), null, "s2"));
            it.add(new Punkt.Item(getString(R.string.og_developer), null, "og:Settings$DevelopmentSettingsActivity"));
            it.add(new Punkt.Item(getString(R.string.og_about), null, "og:Settings$AboutDashboardActivity"));
            it.add(new Punkt.Item(getString(R.string.og_reset), null, "og:Settings$MpResetDashboardActivity"));
        } else if (seite == ANZEIGE) {
            it.add(new Punkt.Item(getString(R.string.brightness), getString(R.string.brightness_of_5, hell()), "hell"));
            it.add(new Punkt.Item(getString(R.string.brightness_by_time), get(this, HELL_AUTO) ? getString(R.string.on) : aus, HELL_AUTO));
            it.add(new Punkt.Item(getString(R.string.screen_off_after), getString(R.string.seconds, zeit() / 1000), "zeit"));
            it.add(new Punkt.Item(getString(R.string.colors), getResources().getStringArray(R.array.farbe_namen)[Farbe.modus(this)], "farbe"));
            it.add(new Punkt.Item(getString(R.string.warm_light), wm[Warm.modus(this)], Warm.MODUS));
            if (Warm.modus(this) != 0) it.add(new Punkt.Item(getString(R.string.warmth), ws[Warm.staerke(this)], Warm.STAERKE));
            it.add(new Punkt.Item(getString(R.string.language), getResources().getStringArray(R.array.sprachen)[Sprache.aktuell()], "sprache"));
            it.add(new Punkt.Item(getString(R.string.og_more), null, "og:Settings$PreferencesDashboardActivity"));
        } else if (seite == TOENE) {
            it.add(new Punkt.Item(getString(R.string.silent_in_status_menu), getString(sys("vibrate_when_ringing", 0) == 1 ? R.string.with_vibration : R.string.fully_silent), "lautlos"));
            it.add(new Punkt.Item(getString(R.string.menu_sounds), sys("sound_effects_enabled", 1) == 1 ? getString(R.string.on) : aus, "menuton"));
            it.add(new Punkt.Item(getString(R.string.lock_sounds), sys("lockscreen_sounds_enabled", 1) == 1 ? getString(R.string.on) : aus, "sperrton"));
            it.add(new Punkt.Item(getString(R.string.og_more), null, "og:Settings$SoundSettingsActivity"));
        } else if (seite == WECKER) {
            it.add(new Punkt.Item(getString(R.string.gentle_wake), null, "wecker_einst"));
            it.add(new Punkt.Item(getString(R.string.bedtime), null, "wecker_schlaf"));
            android.app.AlarmManager.AlarmClockInfo next = ((android.app.AlarmManager) getSystemService(ALARM_SERVICE)).getNextAlarmClock();
            boolean punktUhr = next != null && next.getShowIntent() != null && "com.android.deskclock".equals(next.getShowIntent().getCreatorPackage());
            if (punktUhr && next.getTriggerTime() - System.currentTimeMillis() < 24 * 3600000L)
                it.add(new Punkt.Item(getString(R.string.skip_next_alarm), new java.text.SimpleDateFormat("EEEE, HH:mm", java.util.Locale.getDefault()).format(new java.util.Date(next.getTriggerTime())), "wecker"));
        } else if (seite == KUERZEL) {
            String[] bereiche = Kuerzel.bereiche(this);
            for (int i = 0; i < bereiche.length; i++) it.add(new Punkt.Item(bereiche[i], null, "b" + i));
        } else if (seite == AUSWAHL) {
            for (int i = 0; i < wahlWerte.length; i++) it.add(new Punkt.Item(wahlWerte[i], null, "w" + i));
        } else if (seite == TASTEN) {
            for (String[] t : Kuerzel.tasten(this, bereich)) it.add(new Punkt.Item(t[0], t[1], "info"));
        } else if (seite == TELEFON) {
            it.add(new Punkt.Item(getString(R.string.ring_in_quiet_mode), getString(get(this, RUHE_FAV) ? R.string.only_favorites_repeaters : R.string.all_calls_sms), RUHE_FAV));
            it.add(new Punkt.Item(getString(R.string.lift_to_answer), get(this, Annehmen.HEBEN) ? getString(R.string.lift_to_answer_on) : aus, Annehmen.HEBEN));
            it.add(new Punkt.Item(getString(R.string.updown_in_call), getString(get(this, LAUT_PFEILE) ? R.string.volume : R.string.like_punkt), LAUT_PFEILE));
            it.add(new Punkt.Item(getString(R.string.screen_at_ear), get(this, OHR) ? getString(R.string.screen_at_ear_on) : aus, OHR));
            it.add(new Punkt.Item(getString(R.string.og_more), null, "og:Settings$CallsDashboardActivity"));
        } else {
            it.add(new Punkt.Item(getString(R.string.charge_hint), get(this, LADEN) ? getString(R.string.on) : aus, LADEN));
            it.add(new Punkt.Item(getString(R.string.sensor_home), getString(get(this, Sensorruhe.KEY) ? R.string.sensor_locked : R.string.sensor_normal), Sensorruhe.KEY));
            it.add(new Punkt.Item(getString(R.string.key_help), Punkt.hinweiseAn(this) ? getString(R.string.on) : aus, "hilfe"));
            it.add(new Punkt.Item(getString(R.string.backup_sms), null, "sms"));
        }
        liste.set(it, Math.max(0, Math.min(sel, it.size() - 1)));
        liste.hint = seite == KUERZEL ? getString(R.string.hint_dot_opens) : seite == TELEFON ? getString(R.string.hint_answer_long) : ""; // nur Tastenhinweise
        liste.invalidate();
    }

    /** Stufe 1 ist dunkler als Punkt erlaubt (braucht das Framework-Overlay, sonst greift Punkts Minimum). */
    static final int[] HELL = Hell.STUFE;

    int hell() { return Hell.stufe(this); }

    /** Von Hand gewaehlte Stufe gilt bei „Nach Tageszeit“ als Tagesstufe. */
    void hell(int d) {
        int s = Math.max(1, Math.min(HELL.length, hell() + d));
        Hell.setze(this, s);
        if (!get(this, HELL_AUTO) || Hell.istTag()) p(this).edit().putInt("hell_tag", s).apply();
        if (hell() != s) liste.status(getString(R.string.no_brightness_permission));
    }

    /** Bildschirmzeit direkt setzen (Punkts eigene Einstellung zeigt bei manchen Werten falsch „Nie“). Kurz spart Akku. */
    static final int[] ZEIT = {15000, 30000, 60000, 120000};

    int zeit() { return sys(android.provider.Settings.System.SCREEN_OFF_TIMEOUT, 30000); }

    void zeit(int d) {
        int i = 0;
        for (int j = 0; j < ZEIT.length; j++) if (ZEIT[j] <= zeit()) i = j;
        putSys(android.provider.Settings.System.SCREEN_OFF_TIMEOUT, ZEIT[(i + d) % ZEIT.length]);
    }

    int sys(String k, int def) { return android.provider.Settings.System.getInt(getContentResolver(), k, def); }

    void putSys(String k, int v) {
        try { android.provider.Settings.System.putInt(getContentResolver(), k, v); } catch (Exception ex) { liste.status(getString(R.string.no_permission)); }
    }

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        Punkt.Item cur = liste.current();
        if ((c == KeyEvent.KEYCODE_DPAD_LEFT || c == KeyEvent.KEYCODE_DPAD_RIGHT) && cur != null && "hell".equals(cur.tag)) {
            hell(c == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            fill(liste.selected());
            return true;
        }
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP: liste.move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: liste.move(1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: {
                Punkt.Item it = liste.current();
                if (it == null) return true;
                String k = (String) it.tag;
                if (k.equals("info")) return true;
                if (seite == AUSWAHL && k.startsWith("w")) { waehle(Integer.parseInt(k.substring(1))); seite = wahlVon; fill(wahlMerk); return true; }
                if (wahl(k)) return true;
                if (k.startsWith("og:")) { try { startActivity(new android.content.Intent().setClassName("com.android.settings", "com.android.settings." + k.substring(3))); } catch (Exception ignored) { liste.status(getString(R.string.setup_cannot_open)); } return true; }
                if (k.equals("sys")) { try { startActivity(new android.content.Intent(android.provider.Settings.ACTION_SETTINGS)); } catch (Exception ignored) { } return true; }
                if (k.equals("s3")) { merk = liste.selected(); seite = KUERZEL; fill(0); return true; }
                if (k.startsWith("b") && seite == KUERZEL) { merkBereich = liste.selected(); bereich = Integer.parseInt(k.substring(1)); seite = TASTEN; fill(0); liste.status(Kuerzel.bereiche(this)[bereich]); return true; }
                if (k.matches("s[12456]")) { merk = liste.selected(); seite = new int[]{0, TELEFON, WEITERE, 0, ANZEIGE, TOENE, WECKER}[k.charAt(1) - '0']; fill(0); return true; }
                if (k.equals("sms")) {
                    liste.status(getString(R.string.saving));
                    new Thread(() -> {
                        int n = SmsSichern.run(this);
                        runOnUiThread(() -> liste.status(n < 0 ? getString(R.string.backup_failed) : getString(R.string.sms_saved, n)));
                    }).start();
                    return true;
                }
                if (k.equals("wecker")) {
                    // Punkt-Uhr: naechsten Wecker einmal ueberspringen; Wiederholung bleibt bestehen
                    try {
                        startActivity(new android.content.Intent(android.provider.AlarmClock.ACTION_DISMISS_ALARM)
                            .putExtra(android.provider.AlarmClock.EXTRA_ALARM_SEARCH_MODE, android.provider.AlarmClock.ALARM_SEARCH_MODE_NEXT)
                            .setPackage("com.android.deskclock"));
                        Ruhe.buzz(this, new long[]{0, 60, 90, 60});
                    } catch (Exception ex) { liste.status(getString(R.string.clock_unreachable)); }
                    liste.postDelayed(() -> fill(liste.selected()), 800);
                    return true;
                }
                if (k.equals("wecker_einst") || k.equals("wecker_schlaf")) {
                    // „Sanft wecken“ (Vorwecken) und Schlafenszeit wohnen im Wecker: dorthin springen
                    try {
                        startActivity(new android.content.Intent().setComponent(new android.content.ComponentName("de.schlenstedt.mp02.wecker", "de.schlenstedt.mp02.wecker.MainActivity"))
                            .putExtra("seite", k.equals("wecker_einst") ? "einstellungen" : "schlafenszeit").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception ex) { liste.status(getString(R.string.alarms_not_installed)); }
                    return true;
                }
                if (k.equals("zeit")) zeit(1);
                else if (k.equals("sperrton")) putSys("lockscreen_sounds_enabled", sys("lockscreen_sounds_enabled", 1) == 1 ? 0 : 1);
                else if (k.equals("lautlos")) putSys("vibrate_when_ringing", sys("vibrate_when_ringing", 0) == 1 ? 0 : 1);
                else if (k.equals("farbe")) {
                    if (Farbe.setze(this, (Farbe.modus(this) + 1) % 3)) { Punkt.fenster(this); liste.invalidate(); }
                    else liste.status(getString(R.string.no_permission));
                }
                else if (k.equals("hilfe")) { try { android.provider.Settings.Global.putInt(getContentResolver(), Punkt.HINWEISE, Punkt.hinweiseAn(this) ? 0 : 1); } catch (SecurityException se) { liste.status(getString(R.string.no_permission)); } }
                else if (k.equals("menuton")) putSys("sound_effects_enabled", sys("sound_effects_enabled", 1) == 1 ? 0 : 1);
                else if (k.equals("sperrton")) putSys("lockscreen_sounds_enabled", sys("lockscreen_sounds_enabled", 1) == 1 ? 0 : 1);
                else if (k.equals("hell")) hell(hell() == HELL.length ? -(HELL.length - 1) : 1); // Punkt: reihum
                else if (k.equals("ruhe")) Ruhe.toggle(this);
                else if (k.equals(Warm.MODUS) || k.equals(Warm.STAERKE)) {
                    p(this).edit().putInt(k, ((k.equals(Warm.MODUS) ? Warm.modus(this) : Warm.staerke(this)) + 1) % 3).apply();
                    Warm.auto(this);
                }
                else {
                    p(this).edit().putBoolean(k, !get(this, k)).apply();
                    if (k.equals(VORWECKER)) Vorwecker.plan(this);
                    if (k.equals(Sensorruhe.KEY)) Sensorruhe.apply(this);
                    if (k.equals(RUHE_FAV) && Ruhe.on(this)) Ruhe.filter(this, true); // sofort wirksam
                    if (k.equals(HELL_AUTO)) { if (get(this, HELL_AUTO)) { p(this).edit().putInt("hell_tag", hell()).apply(); Hell.auto(this); } }
                }
                fill(liste.selected());
                return true;
            }
            case KeyEvent.KEYCODE_BACK:
                if (seite == AUSWAHL) { seite = wahlVon; fill(wahlMerk); return true; }
                if (seite == TASTEN) { seite = KUERZEL; fill(merkBereich); return true; }
                if (seite != HAUPT) { seite = HAUPT; fill(merk); return true; }
                return super.onKeyDown(c, e);
            default: return super.onKeyDown(c, e);
        }
    }

    /** Mehrstufige Werte oeffnen eine Auswahlliste statt reihum zu schalten. */
    boolean wahl(String k) {
        String[] w; int jetzt;
        switch (k) {
            case "hell": w = new String[HELL.length]; for (int i = 0; i < w.length; i++) w[i] = getString(R.string.brightness_of_5, i + 1); jetzt = hell() - 1; break;
            case "sprache": w = getResources().getStringArray(R.array.sprachen); jetzt = Sprache.aktuell(); break;
            case "farbe": w = getResources().getStringArray(R.array.farbe_namen); jetzt = Farbe.modus(this); break;
            case "zeit": w = new String[ZEIT.length]; jetzt = 0;
                for (int i = 0; i < w.length; i++) { w[i] = getString(R.string.seconds, ZEIT[i] / 1000); if (ZEIT[i] <= zeit()) jetzt = i; } break;
            default:
                if (k.equals(Warm.MODUS)) { w = getResources().getStringArray(R.array.warm_modi); jetzt = Warm.modus(this); }
                else if (k.equals(Warm.STAERKE)) { w = getResources().getStringArray(R.array.warm_staerken); jetzt = Warm.staerke(this); }
                else return false;
        }
        wahlKey = k; wahlWerte = w; wahlVon = seite; wahlMerk = liste.selected(); seite = AUSWAHL;
        fill(Math.max(0, Math.min(jetzt, w.length - 1)));
        return true;
    }

    void waehle(int i) {
        String k = wahlKey;
        if (k.equals("sprache")) { if (!Sprache.setze(i)) liste.status(getString(R.string.no_permission)); }
        else if (k.equals("hell")) hell(i + 1 - hell());
        else if (k.equals("farbe")) { if (Farbe.setze(this, i)) Punkt.fenster(this); else liste.status(getString(R.string.no_permission)); }
        else if (k.equals("zeit")) putSys(android.provider.Settings.System.SCREEN_OFF_TIMEOUT, ZEIT[i]);
        else { p(this).edit().putInt(k, i).apply(); Warm.auto(this); }
    }
}
