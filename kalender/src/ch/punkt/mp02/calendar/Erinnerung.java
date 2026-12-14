package ch.punkt.mp02.calendar;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.VibrationEffect;
import android.os.Vibrator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Terminerinnerungen und Abgleich im Hintergrund – sparsam:
 *  - Es ist immer nur EIN Wecker gestellt: auf die naechste faellige Erinnerung (aus den Erinnerungen der Termine
 *    in iCloud). Er klingelt, zeigt eine Mitteilung und stellt dann den naechsten.
 *  - Abgleich mit iCloud alle 4 Stunden, nur mit Netz, gebuendelt mit anderen Aufgaben von Android.
 */
public class Erinnerung extends BroadcastReceiver {
    static final String CH = "termine";

    /** Wecker auf den nicht exportierten Empfaenger Wecker; traegt ALLE Termine, deren Erinnerung zur selben Zeit faellig ist. */
    static PendingIntent pi(Context c, long at, List<Ev> faellig) {
        Intent i = new Intent(c, Wecker.class).setAction("erinnern");
        if (faellig != null && !faellig.isEmpty()) {
            int n = faellig.size();
            String[] t = new String[n], l = new String[n], u = new String[n];
            long[] s = new long[n];
            for (int j = 0; j < n; j++) { Ev e = faellig.get(j); t[j] = e.title; l[j] = e.location; u[j] = e.uid; s[j] = e.start; }
            i.putExtra("at", at).putExtra("t", t).putExtra("l", l).putExtra("s", s).putExtra("u", u);
        }
        return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Naechste Erinnerung stellen (nach jedem Abgleich, beim Start und nach jeder Erinnerung). */
    /** Uhr plausibel? Nach einem Stromausfall steht sie auf 2018, bis das Netz die Zeit liefert. */
    static boolean uhrOk() { return System.currentTimeMillis() > 1_700_000_000_000L; }

    static void plan(Context c, List<Ev> evs) {
        if (!uhrOk()) return;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        long now = System.currentTimeMillis(), best = Long.MAX_VALUE;
        long done = c.getSharedPreferences("erinnerung", Context.MODE_PRIVATE).getLong("bis", 0);
        for (Ev e : evs) {
            if (e.rem < 0 || e.allDay) continue;
            long at = e.start - e.rem * 60000L;
            if (at > now && at > done && at < best) best = at;
        }
        List<Ev> faellig = new ArrayList<>(); // mehrere Termine mit derselben Erinnerungszeit: alle in einem Wecker
        for (Ev e : evs) if (e.rem >= 0 && !e.allDay && e.start - e.rem * 60000L == best) faellig.add(e);
        am.cancel(pi(c, 0, null));
        if (!faellig.isEmpty()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, pi(c, best, faellig));
    }

    /** Exportiert nur fuer Systemmeldungen (Neustart, Zeitumstellung); Erinnerungen kommen allein ueber Wecker. */
    @Override public void onReceive(Context c, Intent i) {
        // "erinnern" hier kommt nicht vom eigenen Wecker (gefaelscht oder Altlast vor dem Update): nichts zeigen, nur neu planen
        neuPlanen(this, c, !"erinnern".equals(i.getAction()));
    }

    /** Ziel des Erinnerungs-Weckers; nicht exportiert, damit keine andere App Mitteilungen oder "bis" faelschen kann. */
    public static class Wecker extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (!"erinnern".equals(i.getAction())) return;
            erinnern(c, i);
            neuPlanen(this, c, false);
        }
    }

    static void erinnern(Context c, Intent i) {
        String[] t = i.getStringArrayExtra("t"), l = i.getStringArrayExtra("l"), u = i.getStringArrayExtra("u");
        long[] s = i.getLongArrayExtra("s");
        if (t != null && s != null) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm.getNotificationChannel(CH) == null)
                nm.createNotificationChannel(new NotificationChannel(CH, c.getString(R.string.channel_events), NotificationManager.IMPORTANCE_HIGH));
            SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.getDefault());
            for (int j = 0; j < t.length && j < s.length; j++) {
                String loc = l != null && j < l.length ? l[j] : null;
                String uid = u != null && j < u.length && u[j] != null ? u[j] : "";
                nm.notify((int) (s[j] / 60000) ^ uid.hashCode(), new Notification.Builder(c, CH)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle(hm.format(new Date(s[j])) + " " + t[j])
                    .setContentText(loc == null || loc.isEmpty() ? c.getString(R.string.event) : loc)
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), 0))
                    .build());
            }
            ((Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE)).vibrate(VibrationEffect.createWaveform(new long[]{0, 200, 150, 200}, -1));
        }
        c.getSharedPreferences("erinnerung", Context.MODE_PRIVATE).edit().putLong("bis", i.getLongExtra("at", 0)).apply(); // dieselbe Erinnerungszeit nicht doppelt
    }

    /** Naechste Erinnerung neu planen – im Hintergrund; nach Neustart und Zeitumstellung kurz verzoegert, damit der Start ruhig bleibt. */
    static void neuPlanen(BroadcastReceiver r, Context c, final boolean start) {
        final PendingResult pr = r.goAsync();
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                if (start) Thread.sleep(20000);
                plan(app, Sync.load(app));
                job(app);
            } catch (InterruptedException ignored) {
            } finally { pr.finish(); }
        }).start();
    }

    static final int JOB_ABGLEICH = 42, JOB_AENDERUNG = 43, JOB_SOFORT = 44;

    /**
     * Mit Androids Kalenderspeicher: gleicht der Sync-Adapter ab; die App plant nur die Erinnerungen neu,
     * sobald sich dort etwas aendert (einmaliger Auftrag, nach jedem Lauf neu gestellt).
     * Sonst: eigener Abgleich alle 4 h im Hintergrund (nur mit Anmeldung und Netz).
     */
    static void job(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (Agenda.aktiv(c)) {
            js.cancel(JOB_ABGLEICH);
            js.schedule(new JobInfo.Builder(JOB_AENDERUNG, new ComponentName(c, Abgleich.class))
                .addTriggerContentUri(new JobInfo.TriggerContentUri(android.provider.CalendarContract.CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(5000).setTriggerContentMaxDelay(60000).build());
            return;
        }
        if (!Sync.hasLogin(c)) return;
        js.schedule(new JobInfo.Builder(JOB_ABGLEICH, new ComponentName(c, Abgleich.class))
            .setPeriodic(4 * 3600000L).setPersisted(true)
            .setRequiresBatteryNotLow(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
    }

    /** Einmal abgleichen, sobald Netz da ist (nach neuen Zugangsdaten vom Rechner, s. Zugang). */
    static void sofort(Context c) {
        ((JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE)).schedule(new JobInfo.Builder(JOB_SOFORT, new ComponentName(c, Abgleich.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setOverrideDeadline(10 * 60000L).build());
    }

    public static class Abgleich extends JobService {
        @Override public boolean onStartJob(final JobParameters p) {
            if (p.getJobId() == JOB_AENDERUNG) {
                new Thread(() -> { plan(this, Sync.load(this)); jobFinished(p, false); job(this); }).start();
                return true;
            }
            // nicht gleich nach dem Start (Lastspitze) und nicht mit falscher Uhr (Zeitfenster wuerde 2018 abgefragt)
            // (ausser dem einmaligen Abgleich gleich nach neuen Zugangsdaten vom Rechner)
            if ((p.getJobId() != JOB_SOFORT && android.os.SystemClock.elapsedRealtime() < 15 * 60000L) || !uhrOk()) return false;
            new Thread(() -> { Sync.run(this); plan(this, Sync.load(this)); jobFinished(p, false); }).start();
            return true;
        }
        @Override public boolean onStopJob(JobParameters p) { return true; }
    }
}
