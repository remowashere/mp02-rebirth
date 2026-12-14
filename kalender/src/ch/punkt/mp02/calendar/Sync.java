package ch.punkt.mp02.calendar;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Xml;

import org.json.JSONArray;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Holt Termine per CalDAV direkt von iCloud und haelt einen Offline-Zwischenspeicher. */
final class Sync {
    static final String PREFS = "kalender";
    private static final long PAST = 62L * 86400000L, FUTURE = 400L * 86400000L;

    private Sync() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static boolean hasLogin(Context c) { return !prefs(c).getString("user", "").isEmpty(); }

    /** Termine vorhanden: aus Androids Kalenderspeicher (Agenda) oder ueber die eigene iCloud-Anmeldung. */
    static boolean bereit(Context c) { return Agenda.aktiv(c) || hasLogin(c); }

    // ---------- Zwischenspeicher ----------
    static List<Ev> load(Context c) {
        if (Agenda.aktiv(c)) {
            List<Ev> evs = Agenda.load(c);
            teilen(evs);
            return evs;
        }
        List<Ev> out = new ArrayList<>();
        try {
            File f = new File(c.getFilesDir(), "termine.json");
            if (!f.exists()) return out;
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) out.add(Ev.fromJson(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        Collections.sort(out);
        return out;
    }

    private static void save(Context c, List<Ev> evs) throws Exception {
        JSONArray a = new JSONArray();
        for (Ev e : evs) a.put(e.toJson());
        File tmp = new File(c.getFilesDir(), "termine.tmp");
        try (OutputStream o = new FileOutputStream(tmp)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
        if (!tmp.renameTo(new File(c.getFilesDir(), "termine.json"))) throw new Exception("Speichern fehlgeschlagen");
        Erinnerung.plan(c, evs);
        teilen(evs);
    }

    /**
     * Kurzfassung fuer andere Apps (z. B. „Guten Morgen“ im Wecker): /sdcard/MP02/heute.txt mit den Terminen
     * von heute bis uebermorgen, je Zeile „Beginn(ms) TAB Ende(ms) TAB ganztags(0/1) TAB Titel TAB Ort“.
     * Drei Tage, damit die Datei auch am naechsten Morgen ohne neuen Abgleich stimmt; der Leser waehlt den Tag selbst.
     */
    static void teilen(List<Ev> evs) {
        try {
            java.util.Calendar k = java.util.Calendar.getInstance();
            k.set(java.util.Calendar.HOUR_OF_DAY, 0); k.set(java.util.Calendar.MINUTE, 0); k.set(java.util.Calendar.SECOND, 0); k.set(java.util.Calendar.MILLISECOND, 0);
            long von = k.getTimeInMillis(), bis = von + 3 * 86400000L;
            StringBuilder b = new StringBuilder("# stand=" + System.currentTimeMillis() + "\n");
            for (Ev e : evs) {
                if (e.start >= bis || e.end <= von) continue;
                b.append(e.start).append('\t').append(e.end).append('\t').append(e.allDay ? 1 : 0).append('\t')
                    .append(rein(e.title)).append('\t').append(rein(e.location)).append('\n');
            }
            File dir = new File(android.os.Environment.getExternalStorageDirectory(), "MP02");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            File tmp = new File(dir, "heute.tmp");
            try (OutputStream o = new FileOutputStream(tmp)) { o.write(b.toString().getBytes(StandardCharsets.UTF_8)); }
            if (!tmp.renameTo(new File(dir, "heute.txt"))) tmp.delete();
        } catch (Exception ignored) { } // ohne Speicher-Berechtigung: einfach nicht teilen
    }

    private static String rein(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '); }

    // ---------- Abgleich ----------
    /** Laedt alle Kalender neu. Gibt eine Fehlermeldung oder null zurueck. */
    static String run(Context c) {
        if (Agenda.aktiv(c)) { Agenda.abgleichen(c); return null; } // der Sync-Adapter gleicht ab, die App liest danach neu
        if (!Erinnerung.uhrOk()) return c.getString(R.string.clock_not_set);
        SharedPreferences p = prefs(c);
        String auth = "Basic " + Base64.encodeToString((p.getString("user", "") + ":" + p.getString("pass", "")).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        try {
            // ab Werk iCloud; eine eigene CalDAV-Adresse kommt nur vom Rechner (Zugang, nur https)
            String base = p.getString("url", "https://caldav.icloud.com").replaceAll("/+$", "");
            String principal = href(dav("PROPFIND", base + "/", "0", auth,
                    "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:current-user-principal/></d:prop></d:propfind>"), "current-user-principal");
            if (principal == null) return c.getString(R.string.login_failed);
            String home = href(dav("PROPFIND", abs(base, principal), "0", auth,
                    "<d:propfind xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><c:calendar-home-set/></d:prop></d:propfind>"), "calendar-home-set");
            if (home == null) return c.getString(R.string.calendar_not_found);
            home = abs(base, home);
            List<String[]> cals = calendars(dav("PROPFIND", home, "1", auth,
                    "<d:propfind xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><d:displayname/><d:resourcetype/><c:supported-calendar-component-set/></d:prop></d:propfind>"));
            long now = System.currentTimeMillis(), from = now - PAST, to = now + FUTURE;
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            String range = "start=\"" + f.format(from) + "\" end=\"" + f.format(to) + "\"";
            List<Ev> all = new ArrayList<>();
            for (String[] cal : cals) {
                String xml = dav("REPORT", abs(home, cal[0]), "1", auth,
                        "<c:calendar-query xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><c:calendar-data><c:expand " + range + "/></c:calendar-data></d:prop>"
                                + "<c:filter><c:comp-filter name=\"VCALENDAR\"><c:comp-filter name=\"VEVENT\"><c:time-range " + range + "/></c:comp-filter></c:comp-filter></c:filter></c:calendar-query>");
                for (String data : texts(xml, "calendar-data")) Ics.parse(data, cal[1], from, to, all);
            }
            Collections.sort(all);
            save(c, all);
            p.edit().putLong("last", now).apply();
            return null;
        } catch (SecurityException e) {
            return c.getString(R.string.wrong_password);
        } catch (Exception e) {
            return c.getString(R.string.no_sync, e.getMessage());
        }
    }

    private static String abs(String base, String href) {
        if (href.startsWith("http")) return href;
        try { return new URL(new URL(base), href).toString(); } catch (Exception e) { return base + href; }
    }

    /** HTTP-Anfrage mit WebDAV-Methode (PROPFIND/REPORT). */
    private static String dav(String method, String url, String depth, String auth, String body) throws Exception {
        for (int hop = 0; hop < 4; hop++) {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            setMethod(h, method);
            h.setInstanceFollowRedirects(false);
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setDoOutput(true);
            h.setRequestProperty("Authorization", auth);
            h.setRequestProperty("Depth", depth);
            h.setRequestProperty("Content-Type", "application/xml; charset=utf-8");
            h.setRequestProperty("User-Agent", "MP02-Kalender/1.0");
            byte[] b = ("<?xml version=\"1.0\" encoding=\"utf-8\"?>" + body).getBytes(StandardCharsets.UTF_8);
            h.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = h.getOutputStream()) { o.write(b); }
            int code = h.getResponseCode();
            if (code == 401 || code == 403) throw new SecurityException();
            if (code >= 300 && code < 400) {
                String ziel = abs(url, h.getHeaderField("Location"));
                h.disconnect();
                // Zugangsdaten nur an iCloud ueber https weitergeben, nie an fremde oder unverschluesselte Ziele
                URL z = new URL(ziel);
                String host = z.getHost() == null ? "" : z.getHost().toLowerCase(java.util.Locale.ROOT);
                if (!"https".equals(z.getProtocol()) || !(host.equals("icloud.com") || host.endsWith(".icloud.com")))
                    throw new Exception("Weiterleitung abgelehnt");
                url = ziel;
                continue;
            }
            if (code >= 400) throw new Exception("HTTP " + code);
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toString("UTF-8");
            } finally {
                h.disconnect();
            }
        }
        throw new Exception("zu viele Weiterleitungen");
    }

    /** HttpURLConnection kennt kein PROPFIND/REPORT; Methode direkt setzen (Android 8). */
    private static void setMethod(HttpURLConnection h, String m) throws Exception {
        try {
            h.setRequestMethod(m);
        } catch (Exception e) {
            Field f = HttpURLConnection.class.getDeclaredField("method");
            f.setAccessible(true);
            f.set(h, m);
            try { // eingebettete Verbindung (HTTPS-Delegate) ebenfalls setzen
                Field d = h.getClass().getDeclaredField("delegate");
                d.setAccessible(true);
                Object inner = d.get(h);
                if (inner instanceof HttpURLConnection) f.set(inner, m);
            } catch (NoSuchFieldException ignored) { }
        }
    }

    /** Erstes href innerhalb des genannten Elements. */
    private static String href(String xml, String inside) throws Exception {
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        x.setInput(new StringReader(xml));
        boolean in = false;
        for (int t = x.getEventType(); t != XmlPullParser.END_DOCUMENT; t = x.next()) {
            if (t == XmlPullParser.START_TAG) {
                if (x.getName().equals(inside)) in = true;
                else if (in && x.getName().equals("href")) return x.nextText().trim();
            } else if (t == XmlPullParser.END_TAG && x.getName().equals(inside)) in = false;
        }
        return null;
    }

    /** Liste [href, Anzeigename] aller Kalender mit Terminen (VEVENT). */
    private static List<String[]> calendars(String xml) throws Exception {
        List<String[]> out = new ArrayList<>();
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        x.setInput(new StringReader(xml));
        String href = null, name = "";
        boolean isCal = false, hasComp = false, vevent = false;
        for (int t = x.getEventType(); t != XmlPullParser.END_DOCUMENT; t = x.next()) {
            if (t == XmlPullParser.START_TAG) {
                switch (x.getName()) {
                    case "response": href = null; name = ""; isCal = false; hasComp = false; vevent = false; break;
                    case "href": if (href == null) href = x.nextText().trim(); break;
                    case "displayname": name = x.nextText().trim(); break;
                    case "calendar": if ("urn:ietf:params:xml:ns:caldav".equals(x.getNamespace())) isCal = true; break;
                    case "comp": hasComp = true; if ("VEVENT".equals(x.getAttributeValue(null, "name"))) vevent = true; break;
                    default: break;
                }
            } else if (t == XmlPullParser.END_TAG && x.getName().equals("response")) {
                if (isCal && href != null && (vevent || !hasComp)) out.add(new String[]{href, name});
            }
        }
        return out;
    }

    private static List<String> texts(String xml, String tag) throws Exception {
        List<String> out = new ArrayList<>();
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        x.setInput(new StringReader(xml));
        for (int t = x.getEventType(); t != XmlPullParser.END_DOCUMENT; t = x.next()) {
            if (t == XmlPullParser.START_TAG && x.getName().equals(tag)) out.add(x.nextText());
        }
        return out;
    }
}
