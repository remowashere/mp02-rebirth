package de.schlenstedt.mp02.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.PathInterpolator;
import java.util.ArrayList;
import java.util.List;

/**
 * Gemeinsame Gestaltung aller eigenen Apps, abgenommen vom Punkt-Startbildschirm (SimLauncher):
 * Hintergrund #000e00, ausgewaehlte Zeile 40 px weiss bei x = 5, uebrige Zeilen 24 px in #81ffffff bei x = 30,
 * Zeilenhoehe 56 / 32 px, die ausgewaehlte Zeile steht immer 84 px unter dem oberen Rand, Wechsel mit 300 ms.
 */
public final class Punkt {
    // Farben: Punkt-Gruen (#000e00) oder echtes Schwarz, im Helfer waehlbar (Settings.Global mp02_farbe).
    // Nicht final: werden beim Start der App aus der Einstellung gelesen.
    public static int BG = 0xff000e00, FG = 0xffffffff, DIM = 0x81ffffff, FAINT = 0x40ffffff;
    public static final String FARBE = "mp02_farbe";
    static {
        try {
            Context c = (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            if (c != null) farben(c);
        } catch (Throwable ignored) { }
    }

    public static void farben(Context c) {
        int f = 0;
        try { f = android.provider.Settings.Global.getInt(c.getContentResolver(), FARBE, 0); } catch (Exception ignored) { }
        BG = f == 1 ? 0xff000000 : 0xff000e00;
    }
    public static final int HEAD = 84, FOCUS_H = 56, FOCUS_T = 40, FOCUS_X = 5, ROW_H = 32, ROW_T = 24, ROW_X = 30;
    public static final Typeface FONT = Typeface.DEFAULT;

    private Punkt() { }

    /**
     * Uebersetzter Text fuer die gemeinsamen Klassen (common hat keine eigenen Ressourcen): jede App fuehrt dieselben
     * Schluessel common_* in res/values/strings.xml und res/values-de/strings.xml. Gesucht wird im Ressourcenpaket der App (ueber die id von app_name,
     * damit es auch mit umbenanntem Paketnamen, z. B. Kalender test, stimmt); fehlt der Schluessel, gilt fallback.
     */
    public static String text(Context c, String name, String fallback, Object... args) {
        try {
            android.content.res.Resources r = c.getResources();
            int label = c.getApplicationInfo().labelRes;
            String pkg = label != 0 ? r.getResourcePackageName(label) : c.getPackageName();
            int id = r.getIdentifier(name, "string", pkg);
            if (id != 0) return args.length == 0 ? r.getString(id) : r.getString(id, args);
        } catch (Exception ignored) { }
        return args.length == 0 ? fallback : String.format(java.util.Locale.getDefault(), fallback, args);
    }

    /** Schriftgroessen-Faktor aus den Systemeinstellungen, gekappt damit das Layout haelt. */
    public static float scale(Context c) {
        return Math.max(0.85f, Math.min(1.25f, c.getResources().getConfiguration().fontScale));
    }

    /** Tastenhilfe zum Kennenlernen: im Helfer ein-/ausschaltbar, ab Werk aus. Gilt fuer alle eigenen Apps. */
    public static final String HINWEISE = "mp02_tastenhilfe";

    public static boolean hinweiseAn(Context c) {
        try { return android.provider.Settings.Global.getInt(c.getContentResolver(), HINWEISE, 0) == 1; }
        catch (Exception e) { return false; }
    }

    /** Hintergrund des Fensters auf die aktuelle Farbe setzen (nach farben(), z. B. in onResume). */
    public static void fenster(android.app.Activity a) {
        farben(a);
        a.getWindow().getDecorView().setBackgroundColor(BG);
        a.getWindow().getDecorView().invalidate();
    }

    public static String fit(Paint p, String s, float w) {
        if (s == null) return "";
        if (p.measureText(s) <= w) return s;
        int n = p.breakText(s, true, Math.max(0, w - p.measureText("..")), null);
        return s.substring(0, n) + "..";
    }

    /** Eintrag: Text, optional eine zweite Zeile, die nur bei der ausgewaehlten Zeile erscheint. */
    public static final class Item {
        public final String text, sub;
        public final Object tag;
        /** optional: kurzer Wert rechts in der Zeile (z. B. Zaehler), null = keiner */
        public String rechts;
        public Item(String text, String sub, Object tag) { this.text = text; this.sub = sub; this.tag = tag; }
        public Item(String text) { this(text, null, null); }
    }

    /** Liste im Stil des Punkt-Menues. Zeichnet nur bei Aenderungen. */
    public static class Liste extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<Item> items = new ArrayList<>();
        private int sel;
        private float shift; // Animation: 1 = kommt von unten, -1 = von oben, 0 = Ruhe
        private ValueAnimator anim;
        private final float k;
        // Zwei Arten Text fuer die kleine Zeile am unteren Rand:
        //  hint   = Tastenhinweis, nur mit eingeschalteter Tastenhilfe sichtbar (laufende Vorgaenge "…" immer)
        //  status = Meldung (Bestaetigung, Ergebnis, Fehler, Stand), immer sichtbar – mit status(String) setzen
        public String hint = "";
        private String meldung = "";
        private long meldungSeit;
        // Ruhiger Bildschirm: ein Hinweis steht nur kurz da und verschwindet dann. Nur laufende Vorgaenge ("…") bleiben.
        private String gezeigt;
        private long seit;
        public static final long HINWEIS_MS = 4000;
        private final Runnable weg = this::invalidate;
        private View andere; // eigene Ansicht einer App, die die Hinweiszeile selbst zeichnet
        private final Runnable wegAndere = () -> { if (andere != null) andere.invalidate(); };
        private final boolean tastenhilfe;

        /** Meldung, die immer erscheint (auch ohne Tastenhilfe), fuer 4 s; endet sie auf "…", bis sie ersetzt wird. */
        public void status(String s) {
            meldung = s == null ? "" : s;
            meldungSeit = android.os.SystemClock.uptimeMillis();
            removeCallbacks(weg);
            if (!meldung.isEmpty()) postDelayed(weg, HINWEIS_MS + 20);
            invalidate();
        }
        public String status() { return meldung; }

        public Liste(Context c) {
            super(c);
            k = scale(c);
            farben(c);
            tastenhilfe = hinweiseAn(c);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            p.setTypeface(FONT);
        }

        /** Wie bei Punkt: duenne Linie zwischen den Menuepunkten oben und dem Inhalt (Index des ersten Inhalts, -1 = keine).
         *  Nach set() setzen; set() loescht sie. */
        public int trenner = -1;

        public void set(List<Item> list, int select) {
            trenner = -1;
            items.clear();
            items.addAll(list);
            sel = Math.max(0, Math.min(select, items.size() - 1));
            invalidate();
        }

        public int selected() { return sel; }
        public List<Item> items() { return new ArrayList<>(items); }
        public Item current() { return sel < items.size() ? items.get(sel) : null; }
        public int size() { return items.size(); }

        /** Auswahl um d verschieben; true, wenn sich etwas geaendert hat. */
        public boolean move(int d) {
            if (items.isEmpty()) return false;
            int n = Math.max(0, Math.min(items.size() - 1, sel + d));
            if (n == sel) { hinweisZeigen(); return false; } // am Ende der Liste: Tastenhinweis noch einmal zeigen
            sel = n;
            laufNeu();
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(d > 0 ? 1f : -1f, 0f);
            anim.setDuration(300);
            anim.setInterpolator(new PathInterpolator(0f, 0f, 0.2f, 1f)); // wie LinearOutSlowIn im Original
            anim.addUpdateListener(a -> { shift = (float) a.getAnimatedValue(); invalidate(); });
            anim.start();
            return true;
        }

        /** true, solange der Tastenhinweis sichtbar sein soll (neu, laeuft noch, oder jemand hat ihn gerade gesetzt). */
        public boolean zeigeHinweis(View v, String h) {
            if (h == null || h.isEmpty()) { gezeigt = null; return false; }
            // Tastenhilfe aus (Voreinstellung): Tastenhinweise bleiben weg, nur laufende Vorgaenge ("…") erscheinen
            if (!tastenhilfe && !h.endsWith("…")) return false;
            long jetzt = android.os.SystemClock.uptimeMillis();
            if (!h.equals(gezeigt)) { gezeigt = h; seit = jetzt; v.removeCallbacks(weg); v.postDelayed(weg, HINWEIS_MS + 20); if (v != this) v.postDelayed(v::invalidate, HINWEIS_MS + 20); }
            return h.endsWith("…") || jetzt - seit < HINWEIS_MS;
        }

        /** Text fuer die Hinweiszeile jetzt: zuerst eine frische Meldung, sonst der Tastenhinweis; null = keine Zeile. */
        public String zeile(View v) {
            if (!meldung.isEmpty()) {
                long jetzt = android.os.SystemClock.uptimeMillis();
                if (meldung.endsWith("…")) return meldung;
                if (jetzt - meldungSeit < HINWEIS_MS) {
                    if (v != this) { andere = v; v.removeCallbacks(wegAndere); v.postDelayed(wegAndere, HINWEIS_MS + 20 - (jetzt - meldungSeit)); }
                    return meldung;
                }
            }
            return zeigeHinweis(v, hint) ? hint : null;
        }

        /** Hinweis erneut kurz einblenden (z. B. bei Tastendruck, der nichts bewirkt). */
        public void hinweisZeigen() { if (tastenhilfe) { gezeigt = null; invalidate(); } }

        // ---------- Unterzeile der ausgewaehlten Zeile: bis zu zwei Zeilen, der Rest laeuft langsam durch ----------
        private String laufText; // Text, fuer den das Lauflicht gerade gilt
        private float laufX;
        private int laufRunden;
        private long laufSeit;
        private static final float LAUF_PX_S = 28f, LAUF_LUECKE = 40f;
        private static final long LAUF_PAUSE = 1500, LAUF_TAKT = 50;
        private final Runnable lauf = this::invalidate;

        private void laufNeu() { laufText = null; laufX = 0; laufRunden = 0; removeCallbacks(lauf); }

        /** Bildschirm an und Liste sichtbar? Sonst steht das Lauflicht (spart Akku). */
        private boolean wach() {
            if (getWindowVisibility() != VISIBLE || !isShown()) return false;
            try { return ((android.os.PowerManager) getContext().getSystemService(Context.POWER_SERVICE)).isInteractive(); }
            catch (Exception e) { return false; }
        }

        /** Teilt s in hoechstens zwei Zeilen der Breite b; die zweite enthaelt den ganzen Rest (evtl. zu breit). */
        private static String[] zeilen(Paint p, String s, float b) {
            if (p.measureText(s) <= b) return new String[]{s};
            int n = Math.max(1, p.breakText(s, true, b, null));
            int sp = s.lastIndexOf(' ', n);
            if (sp > n / 3 && n < s.length()) n = sp; // am Wortende umbrechen
            return new String[]{s.substring(0, n).trim(), s.substring(n).trim()};
        }

        private int subZeilen(float w) {
            Item cur = current();
            if (cur == null || cur.sub == null || cur.sub.isEmpty()) return 0;
            Paint q = new Paint(p);
            q.setTextSize(ROW_T * 0.8f * k);
            return zeilen(q, cur.sub, w - ROW_X - 6).length;
        }

        private void unterzeile(Canvas c, String sub, float w, float y) {
            p.setTextSize(ROW_T * 0.8f * k); p.setColor(DIM);
            float b = w - ROW_X - 6;
            String[] z = zeilen(p, sub, b);
            c.drawText(z[0], ROW_X, y + 24 * k, p);
            if (z.length < 2) return;
            float y2 = y + 46 * k, tw = p.measureText(z[1]);
            if (tw <= b) { c.drawText(z[1], ROW_X, y2, p); return; }
            // zu lang auch fuer zwei Zeilen: zweite Zeile laeuft langsam nach links, zweimal, dann Ruhe am Anfang
            if (!sub.equals(laufText)) { laufText = sub; laufX = 0; laufRunden = 0; laufSeit = android.os.SystemClock.uptimeMillis() + LAUF_PAUSE; }
            long jetzt = android.os.SystemClock.uptimeMillis();
            boolean laeuft = laufRunden < 2 && wach();
            if (laeuft && jetzt > laufSeit) {
                laufX += LAUF_PX_S * k * Math.min(200, jetzt - laufSeit) / 1000f;
                laufSeit = jetzt;
                if (laufX >= tw + LAUF_LUECKE * k) { laufX = 0; laufRunden++; laufSeit = jetzt + LAUF_PAUSE; }
            }
            c.save();
            c.clipRect(ROW_X, y2 - 24 * k, ROW_X + b, y2 + 8 * k);
            c.drawText(z[1], ROW_X - laufX, y2, p);
            if (laufX > 0) c.drawText(z[1], ROW_X - laufX + tw + LAUF_LUECKE * k, y2, p);
            c.restore();
            removeCallbacks(lauf);
            if (laufRunden < 2 && laeuft) postDelayed(lauf, jetzt < laufSeit ? laufSeit - jetzt : LAUF_TAKT);
        }

        /** Zeichnet it.rechts rechtsbuendig; gibt die belegte Breite zurueck (0 ohne Wert). */
        private float rechts(Canvas c, Item it, float w, float y, float groesse, int farbe) {
            if (it.rechts == null || it.rechts.isEmpty()) return 0;
            p.setTextSize(groesse); p.setColor(farbe);
            float b = p.measureText(it.rechts);
            c.drawText(it.rechts, w - 8 * k - b, y, p);
            return b + 14 * k;
        }

        @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); if (v == VISIBLE) invalidate(); else removeCallbacks(lauf); }
        @Override protected void onDetachedFromWindow() { removeCallbacks(lauf); super.onDetachedFromWindow(); }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(BG);
            float w = getWidth();
            float top = HEAD * k + shift * ROW_H * k;
            String zeile = zeile(this);
            boolean hasHint = zeile != null;
            c.save();
            // Mit Hinweiszeile enden die Listenzeilen sauber darueber (keine Ueberlappung am unteren Rand)
            if (hasHint) c.clipRect(0, 0, w, getHeight() - 22 * k);
            for (int i = 0; i < items.size(); i++) {
                Item it = items.get(i);
                float y;
                if (i == sel) {
                    y = top + FOCUS_H * k * 0.74f;
                    p.setTextSize(FOCUS_T * k); p.setColor(FG);
                    float rb = rechts(c, it, w, y, FOCUS_T * 0.8f * k, FG);
                    c.drawText(fit(p, it.text, w - FOCUS_X - 6 - rb), FOCUS_X, y, p);
                    if (it.sub != null && !it.sub.isEmpty()) unterzeile(c, it.sub, w, y);
                    continue;
                }
                float subExtra = subZeilen(w) * 22 * k;
                if (i < sel) y = top - (sel - i) * ROW_H * k + ROW_H * k * 0.72f;
                else y = top + FOCUS_H * k + subExtra + (i - sel - 1) * ROW_H * k + ROW_H * k * 0.78f;
                if (y < -ROW_H || y > getHeight() + ROW_H) continue;
                if (y + 7 * k > getHeight() - (hasHint ? 22 * k : 0)) continue; // halb abgeschnittene Zeile am unteren Rand weglassen
                float rb = rechts(c, it, w, y, ROW_T * k, DIM);
                p.setTextSize(ROW_T * k); p.setColor(DIM);
                c.drawText(fit(p, it.text, w - ROW_X - 6 - rb), ROW_X, y, p);
            }
            if (trenner > 0 && trenner <= items.size()) {
                int t = trenner - 1; // Linie unter diesem Eintrag
                float subExtra = subZeilen(w) * 22 * k, unten;
                if (t == sel) unten = top + FOCUS_H * k + subExtra;
                else if (t < sel) unten = top - (sel - t - 1) * ROW_H * k;
                else unten = top + FOCUS_H * k + subExtra + (t - sel) * ROW_H * k;
                p.setColor(FAINT);
                c.drawRect(ROW_X, unten, w - ROW_X, unten + Math.max(1, k), p);
            }
            c.restore();
            if (hasHint) {
                p.setTextSize(14 * k); p.setColor(DIM);
                float hw = p.measureText(zeile);
                c.drawText(fit(p, zeile, w - 10), Math.max(5, (w - hw) / 2), getHeight() - 5 * k, p);
            }
        }
    }

    /** Kurze Meldung im Punkt-Look (statt Androids grauer Blase): volle Breite unten, Punkt-Farben. */
    public static void toast(Context c, CharSequence text) {
        try {
            float k = scale(c);
            android.widget.TextView v = new android.widget.TextView(c);
            v.setText(text); v.setTextColor(FG); v.setBackgroundColor(BG); v.setTypeface(FONT);
            v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ROW_T * k);
            v.setPadding((int) (ROW_X * k), (int) (8 * k), (int) (6 * k), (int) (10 * k));
            android.widget.Toast t = new android.widget.Toast(c.getApplicationContext());
            t.setView(v); t.setDuration(android.widget.Toast.LENGTH_SHORT);
            t.setGravity(android.view.Gravity.BOTTOM | android.view.Gravity.FILL_HORIZONTAL, 0, 0);
            t.show();
        } catch (Exception ignored) { }
    }
}
