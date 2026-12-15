package gh.remowashere.bold;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import de.schlenstedt.mp02.ui.Punkt;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Die Ruhebildschirme ("Phonefaces") nach den Vorlagen 04–11: Swiss, Instrument, Daily, Signature, Adaptive, The Gate.
 * Gezeichnet in 320×240 und auf die echte Breite skaliert; Grundlinien wie in den SVGs. Fehlende Daten werden
 * weggelassen, nie erfunden. Der Grund folgt dem Farbschema (Punkt-Gruen / Schwarz / Hell = Umkehr).
 */
final class Gesichter {
    static final int SWISS = 0, INSTRUMENT = 1, DAILY = 2, SIGNATURE = 3, ADAPTIVE = 4, GATE = 5, ANZAHL = 6; // Modular (07) bewusst weggelassen: Kacheln ohne Bedienung verwirren
    static final int FG = 0xffeeeeee, HELL = 0xfff3f3f3, SEK = 0xffaaaaaa, SEK2 = 0xffbbbbbb, TER = 0xff888888, TER2 = 0xff999999,
        LINIE = 0xff333333, LINIE2 = 0xff444444, AKZENT = 0xffffb157;
    /** Termin gilt als "gleich" (Adaptive), wenn er in so vielen Minuten beginnt oder laeuft. */
    static final long BALD = 60 * 60000L;

    /** Alles, was ein Gesicht zeigen kann; -1 / null = unbekannt. */
    static final class Stand {
        long jetzt;
        boolean h24 = true, laedt, flug, still, chatDa, agendaErlaubt;
        int akku = -1, balken, anrufe, sms, chat;
        String netz = "", netzProblem;
        String grad; int wetterCode = -1;
        String terminTitel; long terminBeginn, terminEnde; boolean terminGanz;
        long wecker; // naechster Wecker (0 = keiner)

        int nachrichten() { return Math.max(0, chat) + Math.max(0, sms); }

        /** Nur fuer Bildschirmfotos (DEMO steht dann oben): feste Beispielwerte wie in den Vorlagen. */
        static Stand vorfuehrung(Context c) {
            Stand s = new Stand();
            Calendar k = Calendar.getInstance();
            k.set(2026, Calendar.DECEMBER, 14, 18, 24, 0);
            s.jetzt = k.getTimeInMillis();
            s.h24 = true; s.akku = 76; s.balken = 3; s.netz = "4G"; s.chat = 3; s.sms = 1; s.chatDa = true; s.agendaErlaubt = true;
            s.grad = "4°"; s.wetterCode = 3;
            s.terminTitel = "Dinner with Alex"; s.terminBeginn = s.jetzt + 36 * 60000L; s.terminEnde = s.terminBeginn + 7200000L;
            return s;
        }
    }

    final Context ctx;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Typeface normal = Punkt.FONT, leicht, fett, mono;
    final Map<Integer, Drawable> icons = new HashMap<>();

    Gesichter(Context c) {
        ctx = c;
        leicht = Typeface.create("sans-serif-light", Typeface.NORMAL);
        fett = Typeface.create(Punkt.FONT, Typeface.BOLD);
        mono = Typeface.MONOSPACE;
    }

    // ---------- Hilfen ----------

    String s(int id, Object... a) { return a.length == 0 ? ctx.getString(id) : ctx.getString(id, a); }

    /** Text mit Grundlinie y; Ausrichtung 0 links, 1 Mitte, 2 rechts; sperren in px wie letter-spacing im SVG. */
    float text(Canvas c, String t, float x, float y, float groesse, int farbe, Typeface tf, float sperren, int aus) {
        p.setTypeface(tf); p.setTextSize(groesse); p.setColor(farbe); p.setLetterSpacing(sperren / groesse);
        float w = p.measureText(t);
        // die Sperrung haengt auch hinter dem letzten Zeichen: fuer Mitte/rechts abziehen
        float wSicht = sperren != 0 ? w - sperren : w;
        c.drawText(t, aus == 0 ? x : aus == 1 ? x - wSicht / 2 : x - wSicht, y, p);
        p.setLetterSpacing(0);
        return w;
    }

    float breite(String t, float groesse, Typeface tf, float sperren) {
        p.setTypeface(tf); p.setTextSize(groesse); p.setLetterSpacing(sperren / groesse);
        float w = p.measureText(t) - sperren;
        p.setLetterSpacing(0);
        return w;
    }

    String kappen(String t, float groesse, Typeface tf, float b) { p.setTypeface(tf); p.setTextSize(groesse); return Punkt.fit(p, t, b); }

    void linie(Canvas c, float x0, float x1, float y, int farbe) { p.setColor(farbe); c.drawRect(x0, y, x1, y + 1, p); }

    void icon(Canvas c, int id, float cx, float cy, float g, int farbe) { Raster.zeichneIcon(ctx, icons, c, id, cx, cy, g, farbe); }

    String fmt(String muster, long t) { return new SimpleDateFormat(muster, Locale.getDefault()).format(new Date(t)); }
    String gross(String t) { return t.toUpperCase(Locale.getDefault()).replace(".", ""); }

    String stunde(Stand s) { return fmt(s.h24 ? "H" : "h", s.jetzt); }
    String minute(Stand s) { return fmt("mm", s.jetzt); }
    String uhrzeit(Stand s, long t) { return fmt(s.h24 ? "H:mm" : "h:mm a", t); }
    String zeit(Stand s) { return stunde(s) + ":" + minute(s); }
    boolean gestellt(Stand s) { return s.jetzt > 1704067200000L; } // ohne Netz nach dem Start: 1970/2018

    /** "MON / 14 DEC", "MON 14 DEC", "Monday, 14 December". */
    String kurzDatum(Stand s, String trenner) { return gross(fmt("EEE", s.jetzt)) + trenner + gross(fmt("d MMM", s.jetzt)); }
    String langDatum(Stand s) { return fmt(s(R.string.face_date_long), s.jetzt); }

    /** Zustand rechts oben: "4G · 76%" (bzw. Flugmodus/Kein Netz). */
    String status(Stand s, String trenner) {
        String n = s.flug ? s(R.string.face_airplane) : s.netzProblem != null ? gross(s.netzProblem) : s.netz;
        String a = s.akku >= 0 ? s.akku + "%" + (s.laedt ? "+" : "") : "";
        if (n.isEmpty()) return a;
        return a.isEmpty() ? n : n + trenner + a;
    }

    /** Signalbalken (4 Stufen) rechtsbuendig bis x, Grundlinie y; Breite zurueck. */
    float balken(Canvas c, Stand s, float x, float y, int farbe, int aus) {
        if (s.flug || s.netzProblem != null) return 0;
        for (int i = 0; i < 3; i++) {
            p.setColor(i < Math.min(3, (s.balken * 3 + 3) / 4) ? farbe : LINIE2);
            c.drawRect(x - 15 + i * 5, y - 8, x - 15 + i * 5 + 3, y, p);
        }
        return 17;
    }

    /** Kopf rechts: "4G ▮▮▮  76%" (Netz, Balken, Akku), rechtsbuendig bei x. */
    /** Gibt den linken Rand zurueck (fuer das Stil-Zeichen). */
    float kopfRechts(Canvas c, Stand s, float x, float y, float g, int farbe) {
        String a = s.akku >= 0 ? s.akku + "%" + (s.laedt ? "+" : "") : "";
        float w = text(c, a, x, y, g, farbe, normal, 0, 2);
        float xb = x - w - (a.isEmpty() ? 0 : 8);
        if (s.flug || s.netzProblem != null)
            return xb - text(c, s.flug ? s(R.string.face_airplane) : gross(s.netzProblem), xb, y, g, farbe, normal, 0, 2);
        float links = xb - balken(c, s, xb, y - 1, farbe, 2);
        if (!s.netz.isEmpty()) links = xb - 21 - text(c, s.netz, xb - 21, y, g, farbe, normal, 0, 2);
        return links;
    }

    /** Stil (lang #): durchgestrichene Glocke links vom Status oben rechts; x = linker Rand des Status. */
    void still(Canvas c, Stand s, float x, float y, float g, int farbe) {
        if (s.still) icon(c, R.drawable.ic_silent, x - 6 - g / 2, y - g * 0.36f, g + 1, farbe);
    }

    /** Sechs Punkte unten in der Mitte: "Punkt = Apps". */
    void appsZeichen(Canvas c, int farbe) {
        p.setColor(farbe);
        for (int r = 0; r < 2; r++) for (int k = 0; k < 3; k++) c.drawRect(151 + k * 7, 221 + r * 7, 155 + k * 7, 225 + r * 7, p);
    }

    /** Uhr ohne gestellte Zeit: Striche. */
    String uhrText(Stand s) { return gestellt(s) ? zeit(s) : "--:--"; }

    /** Termin: "19:00", "Morgen 09:00", "Ganztags". */
    String terminZeit(Stand s) {
        if (s.terminGanz) return s(R.string.face_all_day);
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        a.setTimeInMillis(s.jetzt); b.setTimeInMillis(s.terminBeginn);
        String z = uhrzeit(s, s.terminBeginn);
        if (s.terminBeginn <= s.jetzt) return s(R.string.face_now_until, uhrzeit(s, s.terminEnde));
        return a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR) ? z : s(R.string.face_tomorrow_at, z);
    }

    boolean terminBald(Stand s) { return s.terminTitel != null && !s.terminGanz && s.terminBeginn - s.jetzt <= BALD && s.terminEnde > s.jetzt; }

    String inMinuten(Stand s) {
        long m = (s.terminBeginn - s.jetzt + 59999) / 60000;
        return m <= 0 ? s(R.string.face_now) : s(R.string.face_in_min, m);
    }

    /** Zeilen mit Ungelesenem: Chat, Nachrichten, Anrufe (nur > 0). */
    List<String[]> eingang(Stand s) {
        List<String[]> l = new ArrayList<>();
        if (s.chatDa && s.chat > 0) l.add(new String[]{s(R.string.face_chat), String.valueOf(s.chat)});
        if (s.sms > 0) l.add(new String[]{s(R.string.face_messages), String.valueOf(s.sms)});
        if (s.anrufe > 0) l.add(new String[]{s(R.string.face_missed), String.valueOf(s.anrufe)});
        return l;
    }

    /** Eine Zeile Zusammenfassung: "3 ungelesene Nachrichten" oder "2 verpasste Anrufe"; null = nichts. */
    String zusammenfassung(Stand s) {
        int n = s.nachrichten();
        if (n > 0 && s.anrufe > 0) return ctx.getResources().getQuantityString(R.plurals.face_notifications, n + s.anrufe, n + s.anrufe);
        if (n > 0) return ctx.getResources().getQuantityString(R.plurals.face_unread, n, n);
        if (s.anrufe > 0) return ctx.getResources().getQuantityString(R.plurals.face_missed_calls, s.anrufe, s.anrufe);
        return null;
    }

    static String zahl(int n) { return n > 99 ? "99+" : n < 10 ? "0" + n : String.valueOf(n); }

    /** Uhr so gross wie moeglich, aber hoechstens maxB breit. */
    float passend(String t, float g, Typeface tf, float sperrenJePx, float maxB) {
        float w = breite(t, g, tf, sperrenJePx * g);
        return w > maxB ? g * maxB / w : g;
    }

    // ---------- Zeichnen ----------

    void zeichnen(Canvas c, int breite, int hoehe, int welches, Stand s, boolean demo) {
        float sk = breite / 320f;
        c.save();
        c.scale(sk, sk);
        c.drawColor(Punkt.BG);
        switch (welches) {
            case SWISS: swiss(c, s); break;
            case INSTRUMENT: instrument(c, s); break;
            case DAILY: daily(c, s); break;
            case ADAPTIVE: adaptive(c, s); break;
            case GATE: gate(c, s); break;
            default: signature(c, s);
        }
        if (demo) text(c, "DEMO", 160, 10, 8, AKZENT, mono, 1, 1);
        c.restore();
    }

    /** 08-signature: grosse fette Stunden, leichte graue Minuten, kleiner Doppelpunkt; zwei ruhige Zeilen. */
    void signature(Canvas c, Stand s) {
        text(c, kurzDatum(s, " / "), 16, 23, 11, TER2, normal, 2, 0);
        still(c, s, 304 - text(c, status(s, " · "), 304, 23, 11, TER2, normal, 0, 2), 23, 11, TER2);
        String h = gestellt(s) ? stunde(s) : "--", m = gestellt(s) ? minute(s) : "--";
        float g = 121, sp = -7f / 121;
        float hw = breite(h, g, fett, sp * g), mw = breite(m, g, leicht, sp * g);
        float gesamt = hw + 13 + mw;
        if (gesamt > 300) { g *= 300 / gesamt; hw = breite(h, g, fett, sp * g); mw = breite(m, g, leicht, sp * g); }
        float x = 10;
        text(c, h, x, 119, g, FG, fett, sp * g, 0);
        float cx = x + hw + 5 * g / 121;
        p.setColor(FG);
        float q = 5 * g / 121;
        c.drawRect(cx, 119 - 54 * g / 121, cx + q, 119 - 54 * g / 121 + q, p);
        c.drawRect(cx, 119 - 30 * g / 121, cx + q, 119 - 30 * g / 121 + q, p);
        text(c, m, cx + q + 3 * g / 121, 119, g, 0xff73736f, leicht, sp * g, 0);
        if (!s.h24 && gestellt(s)) text(c, fmt("a", s.jetzt).toUpperCase(Locale.getDefault()), 304, 40, 11, TER2, normal, 1, 2);

        linie(c, 16, 304, 139, LINIE2);
        // Zeile 1: Eingang (Nachrichten, sonst verpasste Anrufe)
        int n = s.nachrichten();
        if (n > 0 || s.anrufe > 0) {
            boolean anruf = n == 0;
            icon(c, anruf ? R.drawable.ic_phone : R.drawable.ic_chat, 26, 162, 20, FG);
            text(c, s(anruf ? R.string.face_missed : R.string.face_messages), 47, 167, 16, FG, normal, 0, 0);
            text(c, zahl(anruf ? s.anrufe : n), 304, 169, 23, AKZENT, normal, 0, 2);
        } else {
            icon(c, R.drawable.ic_chat, 26, 162, 20, TER);
            text(c, s(R.string.face_nothing_new), 47, 167, 16, TER, normal, 0, 0);
        }
        // Zeile 2: naechster Termin mit Titel (Remo, 14.12.: Titel statt "Next appointment")
        if (s.terminTitel != null) {
            linie(c, 16, 304, 184, LINIE);
            icon(c, R.drawable.ic_calendar, 25, 205, 18, SEK2);
            String zeit = terminZeit(s);
            float zw = text(c, zeit, 304, 210, 14, FG, normal, 0, 2);
            String titel = s.terminTitel.trim().isEmpty() ? s(R.string.face_next_appointment) : s.terminTitel.trim();
            text(c, kappen(titel, 14, normal, 304 - zw - 12 - 47), 47, 210, 14, SEK2, normal, 0, 0);
        }
        p.setColor(0xff777777);
        c.drawRoundRect(new RectF(144, 231, 176, 234), 1.5f, 1.5f, p);
    }

    /** 04-swiss: Balken + Netz, Akku-Symbol, grosse leichte Uhr, Datum, eine Zusammenfassung. */
    void swiss(Canvas c, Stand s) {
        if (s.flug || s.netzProblem != null) text(c, s.flug ? s(R.string.face_airplane) : gross(s.netzProblem), 14, 23, 11, FG, normal, 0, 0);
        else {
            float[][] b = {{14, 19, 5}, {19, 16, 8}, {24, 13, 11}, {29, 10, 14}};
            for (int i = 0; i < 4; i++) { p.setColor(i < s.balken ? FG : LINIE2); c.drawRect(b[i][0], b[i][1], b[i][0] + 3, b[i][1] + b[i][2], p); }
            if (!s.netz.isEmpty()) text(c, s.netz, 40, 23, 11, FG, normal, 0, 0);
        }
        if (s.akku >= 0) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor(0xffdddddd);
            c.drawRoundRect(new RectF(269.5f, 12.5f, 292.5f, 23.5f), 2, 2, p);
            p.setStyle(Paint.Style.FILL); p.setColor(s.akku <= 10 && !s.laedt ? AKZENT : FG);
            c.drawRect(272, 15, 272 + 16 * Math.max(0, Math.min(100, s.akku)) / 100f, 21, p);
            p.setColor(FG); c.drawRect(294, 16, 296, 20, p);
            still(c, s, 262 - text(c, s.akku + "%" + (s.laedt ? "+" : ""), 262, 22, 11, FG, normal, 0, 2), 22, 11, FG);
        } else still(c, s, 304, 22, 11, FG);
        String t = uhrText(s);
        float g = passend(t, 91, leicht, -6f / 91, 296);
        text(c, t, 12, 117, g, HELL, leicht, -6f / 91 * g, 0);
        if (gestellt(s)) text(c, kappen(langDatum(s), 17, normal, 286), 17, 144, 17, SEK, normal, 0, 0);
        String z = zusammenfassung(s);
        if (z != null) { // ohne Meldung bleibt die Mitte ganz leer
            linie(c, 17, 303, 166, 0xff404040);
            icon(c, s.nachrichten() > 0 ? R.drawable.ic_chat : R.drawable.ic_phone, 26, 187, 17, FG);
            text(c, kappen(z, 14, normal, 255), 45, 192, 14, FG, normal, 0, 0);
            linie(c, 17, 303, 213, LINIE);
        }
        appsZeichen(c, SEK);
    }

    /** 05-instrument: Monospace, technischer Kopf, drei Messwerte, Statuszeile. */
    void instrument(Canvas c, Stand s) {
        int hell = 0xfff1f0e9, mittel = 0xffc6c6bf, linie = 0xff535650;
        text(c, "MP02 / REBIRTH", 14, 23, 12, mittel, mono, 2, 0);
        String n = s.flug ? s(R.string.face_airplane) : s.netzProblem != null ? gross(s.netzProblem) : s.netz;
        float bw = balken(c, s, 306, 22, mittel, 2);
        float links = 306 - bw;
        if (!n.isEmpty()) links = 306 - bw - (bw > 0 ? 5 : 0) - text(c, n, 306 - bw - (bw > 0 ? 5 : 0), 23, 12, mittel, mono, 0, 2);
        still(c, s, links, 23, 12, mittel);
        linie(c, 14, 306, 34, linie);
        String t = uhrText(s);
        float g = passend(t, 79, mono, -7f / 79, 294);
        text(c, t, 12, 108, g, hell, mono, -7f / 79 * g, 0);
        if (gestellt(s)) text(c, gross(fmt("EEE d MMM yyyy", s.jetzt)), 17, 130, 12, 0xffb9bcb4, mono, 1, 0);
        // drei Felder
        linie(c, 14, 306, 144, linie); linie(c, 14, 306, 199, linie);
        p.setColor(linie); c.drawRect(110, 144, 111, 199, p); c.drawRect(210, 144, 211, 199, p);
        int grau = 0xff969991;
        text(c, s(R.string.face_battery), 22, 160, 10, grau, mono, 0, 0);
        text(c, s.akku >= 0 ? s.akku + "%" : "—", 22, 188, 27, s.akku >= 0 && s.akku <= 10 && !s.laedt ? AKZENT : hell, mono, 0, 0);
        int n2 = s.nachrichten() + s.anrufe;
        text(c, s(R.string.face_inbox), 120, 160, 10, grau, mono, 0, 0);
        text(c, zahl(n2), 120, 188, 27, n2 > 0 ? 0xffffad55 : hell, mono, 0, 0);
        // drittes Feld: Wetter; ohne Wetter der naechste Wecker; sonst das Signal
        String l3, w3;
        if (s.grad != null) { l3 = s(R.string.face_outside); w3 = s.grad + "C"; }
        else if (s.wecker > 0) { l3 = s(R.string.face_alarm); w3 = uhrzeit(s, s.wecker); }
        else { l3 = s(R.string.face_signal); w3 = s.flug || s.netzProblem != null ? "—" : s.balken * 25 + "%"; }
        text(c, l3, 220, 160, 10, grau, mono, 0, 0);
        text(c, kappen(w3, 27, mono, 82), 220, 188, 27, hell, mono, 0, 0);
        // Statuszeile: das Wichtigste, sonst "alles in Ordnung"
        String z; boolean achtung = true;
        if (s.flug) z = s(R.string.face_airplane);
        else if (s.netzProblem != null) z = gross(s.netzProblem);
        else if (s.akku >= 0 && s.akku <= 10 && !s.laedt) z = s(R.string.face_low_battery, s.akku);
        else if (s.laedt) { z = s(R.string.face_charging, Math.max(0, s.akku)); achtung = false; }
        else if (s.still) { z = gross(s(R.string.silent_on)); achtung = false; }
        else { z = s(R.string.face_all_ok); achtung = false; }
        p.setColor(0xff262924); c.drawRect(14, 211, 306, 230, p);
        p.setColor(achtung ? AKZENT : 0xffc8c9c0); c.drawCircle(25, 220.5f, 3, p);
        text(c, kappen(gross(z), 11, mono, 266), 36, 224, 11, 0xffc8c9c0, mono, 0, 0);
    }

    /** 06-daily: Uhr, Datum, Wetter rechts, "Als Naechstes", Nachrichten, APPLICATIONS. */
    void daily(Canvas c, Stand s) {
        float bw = balken(c, s, 15 + 17, 22, SEK2, 0);
        String n = s.flug ? s(R.string.face_airplane) : s.netzProblem != null ? gross(s.netzProblem) : s.netz;
        if (!s.flug && s.netzProblem == null) text(c, n, 15 + bw + 5, 23, 12, SEK2, normal, 0, 0);
        else text(c, n, 15, 23, 12, SEK2, normal, 0, 0);
        still(c, s, s.akku >= 0 ? 305 - text(c, s.akku + "%" + (s.laedt ? "+" : ""), 305, 23, 12, SEK2, normal, 0, 2) : 305, 23, 12, SEK2);
        String t = uhrText(s);
        float g = passend(t, 70, normal, -4f / 70, s.grad != null ? 220 : 290);
        text(c, t, 13, 91, g, 0xfff5f5f5, normal, -4f / 70 * g, 0);
        if (gestellt(s)) text(c, kappen(langDatum(s), 15, normal, s.grad != null ? 220 : 290), 16, 115, 15, SEK, normal, 0, 0);
        if (s.grad != null) {
            icon(c, wetterIcon(s.wetterCode), 275, 72, 34, 0xffdddddd);
            text(c, s.grad, 275, 113, 19, FG, normal, 0, 1);
        }
        linie(c, 16, 304, 130, 0xff414141);
        int n2 = s.nachrichten();
        String nachr = n2 > 0 ? ctx.getResources().getQuantityString(R.plurals.face_new_messages, n2, n2)
            : s.anrufe > 0 ? ctx.getResources().getQuantityString(R.plurals.face_missed_calls, s.anrufe, s.anrufe) : null;
        if (s.terminTitel != null) {
            text(c, s(R.string.face_up_next), 16, 149, 10, TER2, normal, 1.6f, 0);
            String zt = terminZeit(s);
            float zw = breite(zt, 14, normal, 0);
            text(c, kappen(s.terminTitel, 18, normal, 288 - zw - 10), 16, 171, 18, FG, normal, 0, 0);
            text(c, zt, 303, 170, 14, SEK2, normal, 0, 2);
            linie(c, 16, 304, 184, 0xff414141);
            text(c, nachr != null ? nachr : s(R.string.face_no_new_messages), 16, 203, 13, nachr != null ? FG : TER, normal, 0, 0);
            if (nachr != null) { p.setColor(AKZENT); c.drawCircle(298, 199, 4, p); }
        } else {
            text(c, s(R.string.face_inbox_title), 16, 149, 10, TER2, normal, 1.6f, 0);
            text(c, nachr != null ? nachr : s(R.string.face_no_new_messages), 16, 171, 18, nachr != null ? FG : TER, normal, 0, 0);
            if (nachr != null) { p.setColor(AKZENT); c.drawCircle(298, 166, 4, p); }
        }
        linie(c, 16, 304, 214, LINIE);
        text(c, s(R.string.face_applications), 160, 231, 10, SEK, normal, 2, 1);
    }

    static int wetterIcon(int code) {
        if (code < 0) return R.drawable.ic_w_cloud;
        if (code == 0) return R.drawable.ic_w_sun;
        if (code <= 2) return R.drawable.ic_w_cloud_sun;
        if (code == 3) return R.drawable.ic_w_cloud;
        if (code == 45 || code == 48) return R.drawable.ic_w_fog;
        if (code >= 51 && code <= 57) return R.drawable.ic_w_drizzle;
        if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) return R.drawable.ic_w_rain;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return R.drawable.ic_w_snow;
        if (code >= 95) return R.drawable.ic_w_storm;
        return R.drawable.ic_w_cloud;
    }

    /** 09–11 adaptive: ruhig nur die Uhr; sonst kompakte Uhr und das, was gerade zaehlt. */
    void adaptive(Canvas c, Stand s) {
        if (gestellt(s)) text(c, kurzDatum(s, " "), 16, 23, 11, SEK, normal, 1.5f, 0);
        still(c, s, kopfRechts(c, s, 304, 23, 11, SEK), 23, 11, SEK);
        boolean termin = terminBald(s);
        List<String[]> ein = eingang(s);
        String t = uhrText(s);
        if (!termin && ein.isEmpty()) {
            float g = passend(t, 100, leicht, -6f / 100, 300);
            text(c, t, 160, 145, g, 0xfff2f2f2, leicht, -6f / 100 * g, 1);
            if (gestellt(s)) text(c, langDatum(s), 160, 170, 14, TER, normal, 0, 1);
            appsZeichen(c, SEK);
            return;
        }
        float g = passend(t, 79, normal, -5f / 79, 292);
        text(c, t, 13, 101, g, FG, normal, -5f / 79 * g, 0);
        linie(c, 15, 305, 118, LINIE2);
        if (termin && ein.isEmpty()) {
            text(c, s(R.string.face_up_next) + " · " + inMinuten(s), 15, 139, 10, SEK, normal, 2, 0);
            text(c, kappen(s.terminTitel, 23, normal, 290), 15, 171, 23, FG, normal, 0, 0);
            text(c, terminZeit(s), 15, 198, 16, AKZENT, normal, 0, 0);
        } else if (termin) { // beides: eine Zeile je Art, der Termin zuerst
            text(c, s(R.string.face_up_next) + " · " + inMinuten(s), 15, 139, 10, SEK, normal, 2, 0);
            String zt = terminZeit(s);
            float zw = breite(zt, 19, normal, 0);
            text(c, kappen(s.terminTitel, 19, normal, 288 - zw - 12), 16, 166, 19, FG, normal, 0, 0);
            text(c, zt, 303, 166, 19, AKZENT, normal, 0, 2);
            linie(c, 15, 305, 178, LINIE);
            int n = 0; for (String[] e : ein) n += Integer.parseInt(e[1]);
            text(c, ein.size() == 1 ? ein.get(0)[0] : s(R.string.face_inbox_word), 16, 202, 19, FG, normal, 0, 0);
            text(c, String.valueOf(Math.min(99, n)) + (n > 99 ? "+" : ""), 303, 202, 19, AKZENT, normal, 0, 2);
        } else {
            text(c, s(R.string.face_inbox_title), 15, 139, 10, SEK, normal, 2, 0);
            // hoechstens zwei Zeilen; bei drei Arten die letzten zusammen als "+ Weitere"
            List<String[]> z = new ArrayList<>(ein);
            if (z.size() > 2) {
                int rest = Integer.parseInt(z.get(1)[1]) + Integer.parseInt(z.get(2)[1]);
                z = z.subList(0, 1);
                z = new ArrayList<>(z);
                z.add(new String[]{s(R.string.face_more), String.valueOf(rest)});
            }
            for (int i = 0; i < z.size(); i++) {
                float y = 166 + i * 36;
                if (i == 1) linie(c, 15, 305, 178, LINIE);
                text(c, z.get(i)[0], 16, y, 19, FG, normal, 0, 0);
                int n = Integer.parseInt(z.get(i)[1]);
                text(c, n > 99 ? "99+" : String.valueOf(n), 303, y, 19, AKZENT, normal, 0, 2);
            }
        }
        appsZeichen(c, SEK);
    }

    /** The Gate: ruhiger "Tresor"-Ruhebildschirm — grosse leichte Uhr, Datum, feine Linie.
     *  Bewusst minimal (kein Kopf/Status, Remos Wunsch "strak"); die Apps-Punkte unten wie bei Swiss/Adaptive. */
    void gate(Canvas c, Stand s) {
        String t = uhrText(s);
        float g = passend(t, 110, leicht, -6f / 110, 300);
        text(c, t, 160, 130, g, HELL, leicht, -6f / 110 * g, 1);
        if (gestellt(s)) text(c, langDatum(s), 160, 158, 14, TER, normal, 0, 1);
        linie(c, 120, 200, 178, LINIE2);
        appsZeichen(c, SEK);
    }
}
