package ch.punkt.mp02.calendar;

import android.Manifest;
import android.accounts.Account;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Instances;
import android.provider.CalendarContract.Reminders;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Termine aus Androids Kalenderspeicher (CalendarContract), gefuellt von einem Sync-Adapter wie DAVx5.
 * Gibt es den Speicher mit mindestens einem Kalender, liest und schreibt die App dort; sonst bleibt es beim
 * eigenen CalDAV-Abgleich (Sync). Aenderungen gleicht der Sync-Adapter mit dem Server ab.
 */
final class Agenda {
    private static final long PAST = 62L * 86400000L, FUTURE = 400L * 86400000L;

    private Agenda() {}

    /** Ein Kalender, in den die App schreiben darf. */
    static final class Kal {
        final long id; final String name, konto, typ;
        Kal(long id, String name, String konto, String typ) { this.id = id; this.name = name; this.konto = konto; this.typ = typ; }
    }

    /**
     * Gibt es auf diesem Telefon ueberhaupt einen Kalenderspeicher? Die Punkt-Firmware hat keinen; dann fragt
     * die App gar nicht erst nach dem Kalender-Zugriff (die Erlaubnis selbst kennt Android trotzdem).
     */
    static boolean vorhanden(Context c) {
        return c.getPackageManager().resolveContentProvider(CalendarContract.AUTHORITY, 0) != null;
    }

    static boolean darfLesen(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean darfSchreiben(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    /** true, wenn es den Kalenderspeicher gibt, die App ihn lesen darf und mindestens ein Kalender darin ist. */
    static boolean aktiv(Context c) {
        if (!darfLesen(c)) return false;
        try (Cursor k = c.getContentResolver().query(Calendars.CONTENT_URI, new String[]{Calendars._ID},
                Calendars.VISIBLE + "=1", null, null)) {
            return k != null && k.getCount() > 0;
        } catch (Exception e) {
            return false; // kein Kalenderspeicher auf diesem Telefon
        }
    }

    /** Sichtbare Kalender, in die man Termine eintragen darf (mindestens „Mitwirkender“). */
    static List<Kal> beschreibbar(Context c) {
        List<Kal> out = new ArrayList<>();
        if (!darfLesen(c)) return out;
        try (Cursor k = c.getContentResolver().query(Calendars.CONTENT_URI,
                new String[]{Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE},
                Calendars.VISIBLE + "=1 AND " + Calendars.CALENDAR_ACCESS_LEVEL + ">=" + Calendars.CAL_ACCESS_CONTRIBUTOR,
                null, Calendars._ID)) {
            while (k != null && k.moveToNext()) out.add(new Kal(k.getLong(0), k.getString(1), k.getString(2), k.getString(3)));
        } catch (Exception ignored) { }
        return out;
    }

    /** Alle Vorkommnisse von 62 Tagen zurueck bis 400 Tage voraus, Wiederholungen aufgeloest. */
    static List<Ev> load(Context c) {
        List<Ev> out = new ArrayList<>();
        if (!darfLesen(c)) return out;
        long now = System.currentTimeMillis();
        Uri.Builder u = Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(u, now - PAST);
        ContentUris.appendId(u, now + FUTURE);
        String[] proj = {Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.TITLE,
            Instances.EVENT_LOCATION, Instances.CALENDAR_DISPLAY_NAME, Instances.CALENDAR_ID, Instances.RRULE,
            Instances.ORIGINAL_ID, Instances.CALENDAR_ACCESS_LEVEL, Instances.HAS_ALARM};
        Set<Long> mitAlarm = new HashSet<>();
        try (Cursor k = c.getContentResolver().query(u.build(), proj, Instances.VISIBLE + "=1", null, Instances.BEGIN)) {
            while (k != null && k.moveToNext()) {
                Ev e = new Ev();
                e.id = k.getLong(0);
                e.allDay = k.getInt(3) != 0;
                e.start = e.allDay ? lokalerTag(k.getLong(1)) : k.getLong(1);
                e.end = e.allDay ? lokalerTag(k.getLong(2)) : k.getLong(2);
                e.title = str(k.getString(4));
                e.location = str(k.getString(5));
                e.cal = str(k.getString(6));
                e.calId = k.getLong(7);
                e.serie = k.getString(8) != null || !k.isNull(9);
                e.schreibbar = k.getInt(10) >= Calendars.CAL_ACCESS_CONTRIBUTOR;
                e.uid = e.id + "@" + e.start;
                if (k.getInt(11) != 0) mitAlarm.add(e.id);
                out.add(e);
            }
        } catch (Exception ignored) { }
        if (!mitAlarm.isEmpty()) {
            Map<Long, Integer> min = erinnerungen(c);
            for (Ev e : out) { Integer m = min.get(e.id); if (m != null) e.rem = m; }
        }
        Collections.sort(out);
        return out;
    }

    /** Frueheste Erinnerung je Termin (Minuten vor Beginn). */
    private static Map<Long, Integer> erinnerungen(Context c) {
        Map<Long, Integer> m = new HashMap<>();
        try (Cursor k = c.getContentResolver().query(Reminders.CONTENT_URI, new String[]{Reminders.EVENT_ID, Reminders.MINUTES},
                null, null, null)) {
            while (k != null && k.moveToNext()) {
                long id = k.getLong(0); int min = k.getInt(1);
                if (min < 0) continue; // -1 = Standard des Kalenders, ohne Wert
                Integer alt = m.get(id);
                if (alt == null || min > alt) m.put(id, min); // die frueheste Erinnerung = die meisten Minuten
            }
        } catch (Exception ignored) { }
        return m;
    }

    /**
     * Termin anlegen (e.id < 0) oder aendern. Ganztags: Androids Speicher erwartet Mitternacht UTC; die App
     * rechnet sonst mit Mitternacht Ortszeit. Gibt die Termin-ID zurueck oder -1.
     */
    static long speichern(Context c, Ev e, long calId) {
        ContentResolver r = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(Events.TITLE, e.title);
        v.put(Events.EVENT_LOCATION, e.location);
        v.put(Events.ALL_DAY, e.allDay ? 1 : 0);
        if (e.allDay) {
            v.put(Events.DTSTART, utcTag(e.start));
            v.put(Events.DTEND, utcTag(e.end));
            v.put(Events.EVENT_TIMEZONE, "UTC");
        } else {
            v.put(Events.DTSTART, e.start);
            v.put(Events.DTEND, e.end);
            v.put(Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
        }
        v.put(Events.HAS_ALARM, e.rem >= 0 ? 1 : 0);
        long id = e.id;
        try {
            if (id < 0) {
                v.put(Events.CALENDAR_ID, calId);
                Uri neu = r.insert(Events.CONTENT_URI, v);
                if (neu == null) return -1;
                id = ContentUris.parseId(neu);
            } else {
                if (calId >= 0 && calId != e.calId) v.put(Events.CALENDAR_ID, calId);
                if (r.update(ContentUris.withAppendedId(Events.CONTENT_URI, id), v, null, null) < 1) return -1;
                r.delete(Reminders.CONTENT_URI, Reminders.EVENT_ID + "=?", new String[]{"" + id});
            }
            if (e.rem >= 0) {
                ContentValues rv = new ContentValues();
                rv.put(Reminders.EVENT_ID, id);
                rv.put(Reminders.MINUTES, e.rem);
                rv.put(Reminders.METHOD, Reminders.METHOD_ALERT);
                r.insert(Reminders.CONTENT_URI, rv);
            }
            return id;
        } catch (Exception x) {
            return -1;
        }
    }

    static boolean loeschen(Context c, long id) {
        try { return c.getContentResolver().delete(ContentUris.withAppendedId(Events.CONTENT_URI, id), null, null) > 0; }
        catch (Exception e) { return false; }
    }

    /** Den Sync-Adapter (z. B. DAVx5) jetzt abgleichen lassen. */
    static void abgleichen(Context c) {
        Set<String> schon = new HashSet<>();
        try (Cursor k = c.getContentResolver().query(Calendars.CONTENT_URI, new String[]{Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE},
                Calendars.SYNC_EVENTS + "=1", null, null)) {
            while (k != null && k.moveToNext()) {
                String n = k.getString(0), t = k.getString(1);
                if (n == null || t == null || CalendarContract.ACCOUNT_TYPE_LOCAL.equals(t) || !schon.add(t + "\n" + n)) continue;
                Bundle b = new Bundle();
                b.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true);
                b.putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true);
                ContentResolver.requestSync(new Account(n, t), CalendarContract.AUTHORITY, b);
            }
        } catch (Exception ignored) { }
    }

    /** Mitternacht UTC eines Tages -> Mitternacht Ortszeit desselben Datums. */
    static long lokalerTag(long utc) {
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.setTimeInMillis(utc);
        Calendar l = Calendar.getInstance();
        l.clear();
        l.set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH));
        return l.getTimeInMillis();
    }

    /** Mitternacht Ortszeit -> Mitternacht UTC desselben Datums. */
    static long utcTag(long lokal) {
        Calendar l = Calendar.getInstance();
        l.setTimeInMillis(lokal);
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.clear();
        u.set(l.get(Calendar.YEAR), l.get(Calendar.MONTH), l.get(Calendar.DAY_OF_MONTH));
        return u.getTimeInMillis();
    }

    private static String str(String s) { return s == null ? "" : s; }
}
