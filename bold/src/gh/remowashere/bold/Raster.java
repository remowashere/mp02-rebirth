package gh.remowashere.bold;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import de.schlenstedt.mp02.ui.Punkt;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * App-Raster nach der Design-Vorlage (01-drawer, 02-context, 03-index): Seiten mit festen 3×2-Plaetzen, Kopf mit
 * Titel und "01 / 04", feste Leiste 7 ← · 8 Suche · 9 →. Nur die gewaehlte Kachel ist ein helles Feld.
 * Dazu die Zustaende Optionen (#), Verschieben, Index (0) und Suche (8, T9). Zeichnet in 320×240 und skaliert.
 * Tasten und Aktionen stehen in Start (ladeTaste); hier nur Zustand und Zeichnen.
 */
final class Raster extends View {
    // Farben der Vorlage; der Grund folgt dem Farbschema (Punkt-Gruen, Schwarz, Hell = Umkehr)
    static final int FG = 0xffeeeeee, SEK = 0xffaaaaaa, TER = 0xff888888, LINIE = 0xff333333, LINIE2 = 0xff444444,
        FOKUS = 0xffefefeb, AUF_FOKUS = 0xff111111, AKZENT = 0xffffb157, FLAECHE = 0xff191919;
    static final int PRO_SEITE = 6;
    static final float NAME = 18, ICON = 32; // auf dem Geraet gewaehlt (Vorlage: 14 / 32)

    static final int GITTER = 0, OPTIONEN = 1, VERSCHIEBEN = 2, INDEX = 3, SUCHE = 4;

    /** Eine Kachel: App, Name, Zaehler, Favorit. */
    static final class K {
        final Menue.Eintrag e;
        final String name;
        final int zaehler;
        final boolean fav;
        K(Menue.Eintrag e, String name, int zaehler, boolean fav) { this.e = e; this.name = name; this.zaehler = zaehler; this.fav = fav; }
    }

    int modus = GITTER;
    final List<K> plaetze = new ArrayList<>(); // feste Plaetze, null = leer
    int fokus;            // Platz im Gitter (nie auf einem leeren)
    int optFokus;         // Optionen: 0–3
    int ziel;             // Verschieben: Zielplatz (darf leer sein)
    int indexFokus;       // Index: Seite (oder die Kachel "Ausgeblendet" = seiten())
    int versteckt;        // Anzahl ausgeblendeter Apps (Index)
    String suche = "";    // Suche: getippte Ziffern
    final List<K> treffer = new ArrayList<>();
    int trefferFokus;
    String titel = "APPLICATIONS";
    String[] texte = {};  // Optionen, Index, Suche: uebersetzte Texte (setzt Start)
    private String meldung;
    private long meldungBis;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface normal = Punkt.FONT, schmal;
    private final Map<Integer, Drawable> icons = new HashMap<>();

    Raster(Context c) {
        super(c);
        Typeface s = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
        schmal = s != null ? s : normal;
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
    }

    // ---------- Gitter ----------

    void set(List<K> l) {
        plaetze.clear(); plaetze.addAll(l);
        fokus = besetzt(Math.max(0, Math.min(fokus, plaetze.size() - 1)), 1);
        invalidate();
    }

    int seite() { return (modus == VERSCHIEBEN ? ziel : fokus) / PRO_SEITE; }
    int seiten() { return Math.max(1, (plaetze.size() + PRO_SEITE - 1) / PRO_SEITE); }
    K aktuell() { return fokus >= 0 && fokus < plaetze.size() ? plaetze.get(fokus) : null; }

    /** Naechster besetzter Platz ab i in Richtung d (i selbst zaehlt); -1, wenn keiner. */
    int besetzt(int i, int d) {
        for (int j = i; j >= 0 && j < plaetze.size(); j += d) if (plaetze.get(j) != null) return j;
        if (d > 0) for (int j = i - 1; j >= 0; j--) if (plaetze.get(j) != null) return j;
        return -1;
    }

    /** ▲/▼: zeilenweise durch die besetzten Plaetze, ueber die Seiten hinweg; am Ende bleibt er stehen. */
    void bewegen(int d) {
        if (modus == VERSCHIEBEN) {
            int max = (seiten() + 1) * PRO_SEITE - 1; // eine neue Seite darf es sein
            ziel = Math.max(0, Math.min(max, ziel + d));
        } else if (modus == OPTIONEN) optFokus = Math.max(0, Math.min(3, optFokus + d));
        else if (modus == INDEX) indexFokus = Math.max(0, Math.min(seiten(), indexFokus + d));
        else if (modus == SUCHE) trefferFokus = Math.max(0, Math.min(Math.min(PRO_SEITE, treffer.size()) - 1, trefferFokus + d));
        else {
            for (int j = fokus + d; j >= 0 && j < plaetze.size(); j += d) if (plaetze.get(j) != null) { fokus = j; break; }
        }
        meldung = null;
        invalidate();
    }

    /** 7/9: Seite wechseln, am Rand umlaufend; gleicher Platz, wenn besetzt, sonst der erste besetzte der Seite. */
    void blaettern(int d) {
        if (modus == INDEX) {
            int n = seiten() + 1, s = indexFokus / 4 + d, ns = (n + 3) / 4;
            s = (s % ns + ns) % ns;
            indexFokus = Math.min(n - 1, s * 4 + indexFokus % 4);
        } else if (modus == VERSCHIEBEN) {
            int ns = seiten() + 1, s = ((ziel / PRO_SEITE + d) % ns + ns) % ns;
            ziel = s * PRO_SEITE + ziel % PRO_SEITE;
        } else {
            int ns = seiten(), s = ((seite() + d) % ns + ns) % ns;
            int i = s * PRO_SEITE + fokus % PRO_SEITE;
            if (i >= plaetze.size() || plaetze.get(i) == null) {
                i = -1;
                for (int j = s * PRO_SEITE; j < Math.min(plaetze.size(), s * PRO_SEITE + PRO_SEITE); j++) if (plaetze.get(j) != null) { i = j; break; }
            }
            if (i >= 0) fokus = i;
        }
        meldung = null;
        invalidate();
    }

    /** Kachel n (0–5) der sichtbaren Seite, oder null. */
    K kachel(int n) {
        int i = seite() * PRO_SEITE + n;
        return i < plaetze.size() ? plaetze.get(i) : null;
    }

    void melde(String s) {
        meldung = s; meldungBis = SystemClock.uptimeMillis() + 2200;
        invalidate();
        postDelayed(this::invalidate, 2250);
    }

    // ---------- Suche (T9) ----------

    static char t9(char c) {
        c = Character.toLowerCase(c);
        if (c >= '0' && c <= '9') return c;
        String g = "abc2def3ghi4jkl5mno6pqrs7tuv8wxyz9";
        int i = g.indexOf(c);
        if (i < 0) return 0;
        for (int j = i; j < g.length(); j++) if (Character.isDigit(g.charAt(j))) return g.charAt(j);
        return 0;
    }

    /** Passt die Ziffernfolge auf den Anfang des Namens oder eines seiner Woerter? */
    static boolean passt(String name, String ziffern) {
        String n = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        StringBuilder t = new StringBuilder();
        for (char c : n.toCharArray()) { char d = t9(c); t.append(d == 0 ? ' ' : d); }
        String s = t.toString();
        if (s.replace(" ", "").startsWith(ziffern)) return true;
        for (String w : s.split(" ")) if (w.startsWith(ziffern)) return true;
        return false;
    }

    void suchen(List<K> alle) {
        treffer.clear();
        if (!suche.isEmpty()) for (K k : alle) if (k != null && passt(k.name, suche)) treffer.add(k);
        trefferFokus = 0;
        invalidate();
    }

    K trefferAktuell() { return trefferFokus < treffer.size() ? treffer.get(trefferFokus) : null; }

    // ---------- Icons ----------

    /** Linien-Icon fuer bekannte Apps; 0 = keins (dann der Anfangsbuchstabe im Kreis). */
    static int icon(String paket) {
        switch (paket) {
            case "de.schlenstedt.mp02.telefon": case "com.android.dialer": return R.drawable.ic_phone;
            case "de.schlenstedt.mp02.chat": return R.drawable.ic_chat;
            case "de.schlenstedt.mp02.nachrichten": case "com.android.mms": return R.drawable.ic_sms;
            case "de.schlenstedt.mp02.kontakte": case "com.android.contacts": return R.drawable.ic_contacts;
            case "de.schlenstedt.mp02.kalender": case "ch.punkt.mp02.calendar": return R.drawable.ic_calendar;
            case "de.schlenstedt.mp02.wetter": return R.drawable.ic_weather;
            case "de.schlenstedt.mp02.karte": return R.drawable.ic_maps;
            case "de.schlenstedt.mp02.wecker": case "com.android.deskclock": return R.drawable.ic_alarm;
            case "de.schlenstedt.mp02.notizen": return R.drawable.ic_notes;
            case "com.android.simnote": return R.drawable.ic_simnote;
            case "de.schlenstedt.mp02.diktat": return R.drawable.ic_dictation;
            case "de.schlenstedt.mp02.fokus": return R.drawable.ic_focus;
            case "de.schlenstedt.mp02.hoeren": case "de.schlenstedt.mp02.listen": return R.drawable.ic_listen;
            case "de.schlenstedt.mp02.codes": return R.drawable.ic_codes;
            case "de.schlenstedt.mp02.tickets": return R.drawable.ic_tickets;
            case "de.schlenstedt.mp02.karten": return R.drawable.ic_cards;
            case "de.schlenstedt.mp02.frage": return R.drawable.ic_ask;
            case "de.schlenstedt.mp02.helfer": return R.drawable.ic_settings;
            case "com.android.settings": return R.drawable.ic_system;
            case "com.android.calculator2": return R.drawable.ic_calculator;
            case "com.android.gallery3d": return R.drawable.ic_gallery;
            case "com.android.music": return R.drawable.ic_music;
            case "at.bitfire.davdroid": return R.drawable.ic_sync;
            case "org.fdroid.fdroid": return R.drawable.ic_store;
            case "ch.punkt.mp02.appmgr": return R.drawable.ic_apps;
            case "com.iqqijni.dv12key": return R.drawable.ic_keyboard;
        }
        return 0;
    }

    static void zeichneIcon(Context ctx, Map<Integer, Drawable> cache, Canvas c, int id, float cx, float cy, float s, int farbe) {
        Drawable d = cache.get(id);
        if (d == null) { d = ctx.getDrawable(id).mutate(); cache.put(id, d); }
        d.setColorFilter(new PorterDuffColorFilter(farbe, PorterDuff.Mode.SRC_IN));
        d.setBounds(Math.round(cx - s / 2), Math.round(cy - s / 2), Math.round(cx + s / 2), Math.round(cy + s / 2));
        d.draw(c);
    }
    private void icon(Canvas c, int id, float cx, float cy, float s, int farbe) { zeichneIcon(getContext(), icons, c, id, cx, cy, s, farbe); }

    /** App-Icon, sonst Anfangsbuchstabe im Kreis in derselben Strichstaerke. */
    private void appIcon(Canvas c, K k, float cx, float cy, float s, int farbe) {
        int id = k.e == null ? 0 : icon(k.e.paket);
        if (id != 0) { icon(c, id, cx, cy, s, farbe); return; }
        float r = s * 0.42f;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(s / 12f); p.setColor(farbe);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(normal); p.setTextSize(s * 0.5f);
        String b = k.name.isEmpty() ? "?" : k.name.substring(0, 1).toUpperCase(Locale.getDefault());
        c.drawText(b, cx - p.measureText(b) / 2, cy + s * 0.18f, p);
    }

    // ---------- Zeichnen ----------

    private void text(Canvas c, String s, float x, float y, float groesse, int farbe, float sperren, int ausrichtung) {
        p.setTypeface(normal); p.setTextSize(groesse); p.setColor(farbe); p.setLetterSpacing(sperren / groesse);
        float w = p.measureText(s);
        c.drawText(s, ausrichtung == 0 ? x : ausrichtung == 1 ? x - w / 2 : x - w, y, p);
        p.setLetterSpacing(0);
    }

    private void linie(Canvas c, float y, int farbe) { p.setColor(farbe); c.drawRect(12, y, 308, y + 1, p); }

    private void kopf(Canvas c, String links, String rechts) {
        text(c, links.toUpperCase(Locale.getDefault()), 14, 21, 12, SEK, 2, 0);
        text(c, rechts.toUpperCase(Locale.getDefault()), 306, 21, 12, SEK, 0, 2);
        linie(c, 32, LINIE);
    }

    static String zwei(int n) { return n < 10 ? "0" + n : String.valueOf(n); }

    @Override protected void onDraw(Canvas c) {
        float sk = getWidth() / 320f;
        c.save();
        c.scale(sk, sk);
        c.drawColor(Punkt.BG);
        switch (modus) {
            case OPTIONEN: optionen(c); break;
            case INDEX: index(c); break;
            case SUCHE: suche(c); break;
            default: gitter(c);
        }
        c.restore();
    }

    private String t(int i, String rueck) { return i < texte.length && texte[i] != null ? texte[i] : rueck; }

    /** Fussleiste 7 ← · 8 Suche · 9 →, oder eine Meldung an ihrer Stelle. */
    private void leiste(Canvas c, String mitte) {
        linie(c, 194, LINIE2);
        String m = meldung != null && SystemClock.uptimeMillis() < meldungBis ? meldung : null;
        if (m != null) {
            p.setTypeface(normal); p.setTextSize(13);
            String s = Punkt.fit(p, m, 290);
            text(c, s, 160, 219, 13, FG, 0, 1);
            return;
        }
        text(c, "7", 15, 219, 12, 0xff777777, 0, 0);
        icon(c, R.drawable.ic_left, 42, 214, 17, FG);
        text(c, "9", 274, 219, 12, 0xff777777, 0, 0);
        icon(c, R.drawable.ic_right, 299, 214, 17, FG);
        if (mitte == null) {
            text(c, "8", 138, 219, 12, 0xff777777, 0, 0);
            icon(c, R.drawable.ic_search, 164, 215, 15, FG);
        } else text(c, mitte, 160, 219, 12, SEK, 1, 1);
    }

    private void kachel(Canvas c, K k, int nummer, float x, float y, boolean f, boolean angehoben) {
        int tk = f ? AUF_FOKUS : FG;
        if (f) { p.setColor(FOKUS); c.drawRoundRect(new RectF(x, y, x + 96, y + 72), 3, 3, p); }
        if (angehoben && !f) { // beim Verschieben: Ursprung gestrichelt umrandet
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor(TER);
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{3, 3}, 0));
            c.drawRoundRect(new RectF(x + 0.5f, y + 0.5f, x + 95.5f, y + 71.5f), 3, 3, p);
            p.setPathEffect(null); p.setStyle(Paint.Style.FILL);
        }
        if (nummer > 0) text(c, String.valueOf(nummer), x + 8, y + 16, 11, f ? 0xff666666 : TER, 0, 0);
        if (k == null) return;
        appIcon(c, k, x + 48, y + 24, ICON, angehoben && !f ? TER : tk);
        p.setTypeface(normal); p.setTextSize(NAME);
        if (p.measureText(k.name) > 88) p.setTypeface(schmal); // lange Namen: erst Condensed, dann kappen
        String nm = Punkt.fit(p, k.name, 88);
        p.setColor(angehoben && !f ? TER : tk);
        c.drawText(nm, x + 48 - p.measureText(nm) / 2, y + 63, p);
        if (k.zaehler > 0) {
            String z = k.zaehler > 99 ? "99+" : String.valueOf(k.zaehler);
            p.setTypeface(normal); p.setTextSize(11);
            float zw = p.measureText(z), bw = Math.max(16, zw + 8), bx = x + 85 - bw / 2;
            p.setColor(f ? AUF_FOKUS : AKZENT);
            c.drawRoundRect(new RectF(bx, y + 4, bx + bw, y + 20), 8, 8, p);
            p.setColor(f ? 0xffffffff : AUF_FOKUS);
            c.drawText(z, bx + (bw - zw) / 2, y + 16, p);
        } else if (k.fav) icon(c, R.drawable.ic_star, x + 85, y + 12, 12, f ? 0xff666666 : SEK);
    }

    private void gitter(Canvas c) {
        boolean ver = modus == VERSCHIEBEN;
        int seiten = ver ? seiten() + 1 : seiten();
        kopf(c, ver ? t(4, "Move application") : titel, zwei(seite() + 1) + " / " + zwei(seiten));
        int start = seite() * PRO_SEITE;
        for (int n = 0; n < PRO_SEITE; n++) {
            int i = start + n;
            K k = i < plaetze.size() ? plaetze.get(i) : null;
            float x = 12 + (n % 3) * 100, y = 39 + (n / 3) * 77;
            if (ver) {
                K quelle = plaetze.get(fokus);
                if (i == ziel) kachel(c, quelle, n + 1, x, y, true, false);
                else kachel(c, i == fokus ? (ziel < plaetze.size() ? plaetze.get(ziel) : null) : k, n + 1, x, y, false, i == fokus); // Ursprung: was dorthin wechselt
            } else if (k != null || i < plaetze.size()) kachel(c, k, k == null ? 0 : n + 1, x, y, i == fokus, false);
        }
        if (plaetze.isEmpty()) text(c, t(9, "No applications"), 160, 120, 14, SEK, 0, 1);
        leiste(c, ver ? t(5, "OK  PLACE") : null);
    }

    private void optionen(Canvas c) {
        K k = aktuell();
        text(c, t(0, "Application options").toUpperCase(Locale.getDefault()), 16, 22, 12, TER, 2, 0);
        if (k != null) {
            p.setTypeface(normal); p.setTextSize(25);
            text(c, Punkt.fit(p, k.name, 288), 16, 57, 25, FG, 0, 0);
        }
        p.setColor(0xff555555); c.drawRect(16, 70, 304, 71, p);
        String[] zeilen = {k != null && k.fav ? t(6, "Remove from favourites") : t(1, "Add to favourites"), t(2, "Move application"),
            t(3, "Hide application"), t(7, "App information")};
        for (int i = 0; i < 4; i++) {
            float y = 80 + 37 * i;
            boolean f = i == optFokus;
            if (f) { p.setColor(FG); c.drawRoundRect(new RectF(10, y, 310, y + 34), 2, 2, p); }
            text(c, String.valueOf(i + 1), 22, y + 23, 13, f ? 0xff555555 : 0xff777777, 0, 0);
            p.setTextSize(17);
            text(c, Punkt.fit(p, zeilen[i], 260), 48, y + 23, 17, f ? AUF_FOKUS : FG, 0, 0);
        }
    }

    private void index(Canvas c) {
        int n = seiten() + 1, seite = indexFokus / 4, ns = (n + 3) / 4;
        kopf(c, t(8, "Library"), t(10, "Index"));
        for (int j = 0; j < 4; j++) {
            int i = seite * 4 + j;
            if (i >= n) break;
            float x = 12 + (j % 2) * 150, y = 40 + (j / 2) * 77;
            boolean f = i == indexFokus;
            p.setColor(f ? 0xffefefed : FLAECHE);
            c.drawRoundRect(new RectF(x, y, x + 144, y + 72), 2, 2, p);
            int a = f ? AUF_FOKUS : FG, b = f ? 0xff555555 : SEK;
            String titel, unter;
            if (i < seiten()) {
                StringBuilder s = new StringBuilder();
                int anzahl = 0;
                for (int q = i * PRO_SEITE; q < Math.min(plaetze.size(), i * PRO_SEITE + PRO_SEITE); q++) {
                    K k = plaetze.get(q);
                    if (k == null) continue;
                    anzahl++;
                    if (s.length() > 0) s.append(", ");
                    s.append(k.name);
                }
                titel = s.toString();
                unter = String.format(t(11, "%d apps"), anzahl);
            } else { titel = t(12, "Hidden & system"); unter = String.format(t(11, "%d apps"), versteckt); }
            text(c, zwei(i + 1), x + 9, y + 17, 11, b, 0, 0);
            p.setTypeface(normal); p.setTextSize(15);
            text(c, Punkt.fit(p, titel, 128), x + 9, y + 40, 15, a, 0, 0);
            text(c, unter, x + 9, y + 59, 12, b, 0, 0);
        }
        linie(c, 194, LINIE2);
        String m = meldung != null && SystemClock.uptimeMillis() < meldungBis ? meldung : null;
        if (m != null) { text(c, m, 160, 219, 13, FG, 0, 1); return; }
        text(c, "7 ←", 15, 219, 12, SEK, 0, 0);
        text(c, "→ 9", 305, 219, 12, SEK, 0, 2);
        float x0 = 160 - (ns - 1) * 5;
        for (int s = 0; s < ns; s++) { p.setColor(s == seite ? FG : LINIE2); c.drawCircle(x0 + s * 10, 215, 2.7f, p); }
    }

    private void suche(Canvas c) {
        StringBuilder z = new StringBuilder();
        for (char ch : suche.toCharArray()) { if (z.length() > 0) z.append(' '); z.append(ch); }
        kopf(c, t(13, "Search"), z.length() == 0 ? "_" : z.toString());
        if (suche.isEmpty()) text(c, t(14, "Type the name with 2–9"), 160, 118, 15, SEK, 0, 1);
        else if (treffer.isEmpty()) text(c, t(15, "No match"), 160, 118, 15, SEK, 0, 1);
        for (int n = 0; n < Math.min(PRO_SEITE, treffer.size()); n++)
            kachel(c, treffer.get(n), 0, 12 + (n % 3) * 100, 39 + (n / 3) * 77, n == trefferFokus, false);
        linie(c, 194, LINIE2);
        String m = meldung != null && SystemClock.uptimeMillis() < meldungBis ? meldung : null;
        text(c, m != null ? m : t(16, "BACK  DELETE  ·  OK  OPEN"), 160, 219, 12, m != null ? FG : SEK, m != null ? 0 : 1, 1);
    }
}
