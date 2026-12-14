package ch.punkt.mp02.calendar;

import org.json.JSONObject;

/** Ein Termin (ein Vorkommnis; Wiederholungen sind bereits aufgeloest). */
final class Ev implements Comparable<Ev> {
    long start, end;
    boolean allDay;
    int rem = -1; // Erinnerung in Minuten vor Beginn, -1 = keine
    String title = "", location = "", cal = "", uid = "";
    // Nur aus Androids Kalenderspeicher (Agenda): Termin-ID, Kalender, Serie, darf geaendert werden
    long id = -1, calId = -1;
    boolean serie, schreibbar;

    JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("s", start); o.put("e", end); o.put("a", allDay);
        o.put("t", title); o.put("l", location); o.put("c", cal); o.put("u", uid); o.put("r", rem);
        return o;
    }

    static Ev fromJson(JSONObject o) {
        Ev e = new Ev();
        e.start = o.optLong("s"); e.end = o.optLong("e"); e.allDay = o.optBoolean("a");
        e.title = o.optString("t"); e.location = o.optString("l"); e.cal = o.optString("c"); e.uid = o.optString("u"); e.rem = o.optInt("r", -1);
        return e;
    }

    @Override public int compareTo(Ev o) {
        if (allDay != o.allDay) return allDay ? -1 : 1;
        return Long.compare(start, o.start);
    }
}
