package de.schlenstedt.mp02.wecker;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.VibrationEffect;
import android.os.Vibrator;
import java.util.Calendar;

/**
 * Schlafenszeit (wie der Schlaf-Fokus des iPhones): Zubettgehen und Aufwachen je fuer Mo–Fr und Sa–So.
 * Massgeblich ist der Tag des Aufwachens: die Nacht von Freitag auf Samstag gehoert zu Sa–So, die von Sonntag auf Montag zu Mo–Fr.
 *  - 30 Minuten vorher (wahlweise): leise Erinnerung „Bald Schlafenszeit“.
 *  - Zur Schlafenszeit: Nicht stoeren (Vorrang: Favoriten und wer zweimal in 15 Min. anruft; Wecker gehen immer durch),
 *    wahlweise ueber den Helfer WLAN/Daten aus (dessen Ruhemodus) und Bildschirm dunkel und warm;
 *    wahlweise „Einschlafen mit …“ (Klangraum aus Fokus oder Hoerbuch mit Schlaf-Timer).
 *  - Zur Aufwachzeit: der Wecker klingelt (eigener Wecker mit den Standard-Einstellungen), Nicht stoeren endet.
 * Alles ueber den Systemwecker (setExactAndAllowWhileIdle): kein Dienst laeuft, das Telefon schlaeft dazwischen.
 */
public class Schlaf extends BroadcastReceiver {
    // Einstellungen (SharedPreferences "wecker")
    static final String AN = "sz_an", WT_BETT = "sz_wt_bett", WT_AUF = "sz_wt_auf", WE_BETT = "sz_we_bett", WE_AUF = "sz_we_auf",
        WECKEN = "sz_wecken", WECKEN_WE = "sz_wecken_we", VORHER = "sz_vorher", FUNK = "sz_funk", DIMMEN = "sz_dimmen", EINSCHLAFEN = "sz_einschlafen",
        EINSCHLAFEN_MIN = "sz_einschlafen_min", AKTIV = "sz_aktiv", DND_VORHER = "sz_dnd_vorher", GUTEN_MORGEN = "guten_morgen";
    // Namen der Einschlaf-Arten (nichts, Klangraum, Hoerbuch): R.array.fall_asleep_names
    static final int[] EINSCHLAFEN_MINUTEN = {15, 30, 45, 60};
    static final long VORLAUF = 30 * 60000L;
    static final String HELFER = "de.schlenstedt.mp02.helfer", HELFER_EMPF = "de.schlenstedt.mp02.helfer.Schlafenszeit";

    static SharedPreferences sp(Context c) { return Plan.sp(c); }
    static boolean an(Context c) { return sp(c).getBoolean(AN, false); }
    static boolean opt(Context c, String k) { return sp(c).getBoolean(k, !k.equals(FUNK)); } // Funk aus ist ab Werk aus, alles andere an
    /** Wecker zur Aufwachzeit, getrennt fuer Mo–Fr und Sa–So; massgeblich ist der Tag des Aufwachens. */
    static boolean wecken(Context c, long auf) {
        Calendar k = Calendar.getInstance(); k.setTimeInMillis(auf);
        int t = k.get(Calendar.DAY_OF_WEEK);
        return opt(c, t == Calendar.SATURDAY || t == Calendar.SUNDAY ? WECKEN_WE : WECKEN);
    }
    static int bett(Context c, boolean wochenende) { return sp(c).getInt(wochenende ? WE_BETT : WT_BETT, wochenende ? 23 * 60 + 30 : 22 * 60 + 30); }
    static int auf(Context c, boolean wochenende) { return sp(c).getInt(wochenende ? WE_AUF : WT_AUF, wochenende ? 8 * 60 : 6 * 60 + 30); }

    static String hm(int min) { return String.format(java.util.Locale.ROOT, "%02d:%02d", min / 60, min % 60); }

    /** {Erinnerung, Zubettgehen, Aufwachen} der naechsten Nacht, deren Aufwachen nach jetzt liegt. */
    static long[] nacht(Context c, long jetzt) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(jetzt);
        k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        for (int i = 0; i < 9; i++) {
            int tag = (k.get(Calendar.DAY_OF_WEEK) + 5) % 7; // 0 = Mo … 6 = So
            boolean we = tag >= 5;
            int a = auf(c, we), b = bett(c, we);
            k.set(Calendar.HOUR_OF_DAY, a / 60); k.set(Calendar.MINUTE, a % 60);
            long aufT = k.getTimeInMillis();
            if (aufT > jetzt) {
                int dauer = ((a - b) % 1440 + 1440) % 1440; // Minuten Schlaf, ueber Mitternacht hinweg
                if (dauer == 0) dauer = 1440;
                long bettT = aufT - dauer * 60000L;
                return new long[]{bettT - VORLAUF, bettT, aufT};
            }
            k.add(Calendar.DAY_OF_YEAR, 1);
        }
        return null;
    }

    /** Weckzeit fuer Plan: naechstes Aufwachen, wenn Schlafenszeit und deren Wecker an sind. */
    static long weckzeit(Context c, long jetzt) {
        if (!an(c)) return Long.MAX_VALUE;
        long[] n = nacht(c, jetzt);
        return n == null || !wecken(c, n[2]) ? Long.MAX_VALUE : n[2];
    }

    static PendingIntent pi(Context c, String was) {
        return PendingIntent.getBroadcast(c, 4, new Intent(c, Schlaf.class).setAction("schlaf").putExtra("was", was), PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Naechstes Ereignis stellen (nur eines zur Zeit). Liegt jetzt mitten in der Nacht (z. B. nach Neustart), sofort beginnen. */
    static void planen(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(pi(c, ""));
        long jetzt = System.currentTimeMillis();
        if (!an(c)) { if (sp(c).getBoolean(AKTIV, false)) ende(c, false); return; }
        long[] n = nacht(c, jetzt);
        if (n == null) return;
        boolean aktiv = sp(c).getBoolean(AKTIV, false);
        if (jetzt >= n[1] && !aktiv) { beginn(c, false); aktiv = true; } // spaeter angeschaltet oder Neustart in der Nacht
        if (jetzt < n[1] && aktiv) { ende(c, false); aktiv = false; }   // Zeiten geaendert: Nacht ist vorbei
        String was; long t;
        if (aktiv) { was = "auf"; t = n[2]; }
        else if (jetzt < n[0] && opt(c, VORHER)) { was = "vorher"; t = n[0]; }
        else { was = "bett"; t = n[1]; }
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi(c, was));
    }

    @Override public void onReceive(Context c, Intent i) {
        if (!"schlaf".equals(i.getAction())) return;
        String was = i.getStringExtra("was");
        if ("vorher".equals(was)) erinnern(c);
        else if ("bett".equals(was)) beginn(c, true);
        else if ("auf".equals(was)) {
            ende(c, true);
            // Ohne Wecker: „Guten Morgen“ liegt bereit und erscheint beim ersten Einschalten des Bildschirms (Bildschirm bleibt aus)
            if (!wecken(c, System.currentTimeMillis()) && opt(c, GUTEN_MORGEN))
                try { c.startActivity(new Intent(c, GutenMorgen.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
        }
        planen(c);
    }

    static void erinnern(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("schlaf", c.getString(R.string.bedtime), NotificationManager.IMPORTANCE_DEFAULT));
        boolean we = istWochenendNacht(c);
        Notification n = new Notification.Builder(c, "schlaf").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(c.getString(R.string.bedtime_soon)).setContentText(c.getString(R.string.bedtime_soon_text, hm(bett(c, we))))
            .setAutoCancel(true).setTimeoutAfter(VORLAUF).build();
        nm.notify(5, n);
        brumm(c, new long[]{0, 40, 300, 40});
    }

    /** Gehoert die kommende Nacht zu Sa–So (Aufwachen am Wochenende)? */
    static boolean istWochenendNacht(Context c) {
        long[] n = nacht(c, System.currentTimeMillis());
        if (n == null) return false;
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(n[2]);
        int tag = (k.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        return tag >= 5;
    }

    static void beginn(Context c, boolean anbieten) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(5);
        sp(c).edit().putBoolean(AKTIV, true).apply();
        nichtStoeren(c, true);
        helfer(c, true);
        brumm(c, new long[]{0, 60, 90, 60});
        if (anbieten && sp(c).getInt(EINSCHLAFEN, 0) > 0)
            try { c.startActivity(new Intent(c, Einschlafen.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
    }

    static void ende(Context c, boolean wecken) {
        if (!sp(c).getBoolean(AKTIV, false)) return;
        sp(c).edit().putBoolean(AKTIV, false).apply();
        nichtStoeren(c, false);
        helfer(c, false);
    }

    /** Vorrang-Modus: Favoriten (Stern) und Wiederholer duerfen anrufen; Wecker gehen unter Android 8 immer durch. */
    static void nichtStoeren(Context c, boolean an) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (!nm.isNotificationPolicyAccessGranted()) return; // per USB: cmd notification allow_dnd de.schlenstedt.mp02.wecker
        SharedPreferences s = sp(c);
        try {
            if (an) {
                if (!s.contains(DND_VORHER)) s.edit().putInt(DND_VORHER, nm.getCurrentInterruptionFilter()).apply();
                int kat = NotificationManager.Policy.PRIORITY_CATEGORY_CALLS | NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES
                    | NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS;
                int stern = NotificationManager.Policy.PRIORITY_SENDERS_STARRED;
                nm.setNotificationPolicy(new NotificationManager.Policy(kat, stern, stern));
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            } else if (s.contains(DND_VORHER)) {
                nm.setInterruptionFilter(s.getInt(DND_VORHER, NotificationManager.INTERRUPTION_FILTER_ALL));
                s.edit().remove(DND_VORHER).apply();
            }
        } catch (Exception ignored) { }
    }

    /**
     * Funk aus und Bildschirm dunkel/warm erledigt der Helfer (er hat die Rechte dafuer): ausdruecklicher Aufruf seines
     * Empfaengers, geschuetzt durch eine Signatur-Berechtigung. Fehlt der Helfer, passiert hier nichts.
     */
    static void helfer(Context c, boolean an) {
        boolean funk = opt(c, FUNK), dimmen = opt(c, DIMMEN);
        if (!funk && !dimmen && an) return;
        try {
            c.sendBroadcast(new Intent(an ? "de.schlenstedt.mp02.helfer.SCHLAF_AN" : "de.schlenstedt.mp02.helfer.SCHLAF_AUS")
                .setComponent(new ComponentName(HELFER, HELFER_EMPF)).putExtra("funk", funk).putExtra("dimmen", dimmen));
        } catch (Exception ignored) { }
    }

    static void brumm(Context c, long[] w) {
        try { ((Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE)).vibrate(VibrationEffect.createWaveform(w, -1)); } catch (Exception ignored) { }
    }
}
