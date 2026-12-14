package gh.remowashere.bold;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Inhalt und Ordnung des Hauptmenues, auf dem Telefon einstellbar (Punkt lang auf einem Eintrag).
 *
 * Drei Ansichten zum Ausprobieren:
 *  FAVORITEN  drei feste Favoriten oben (Tasten 1–3), darunter die uebrigen in eigener Reihenfolge
 *  NUMMERN    alle in eigener Reihenfolge, die ersten neun mit Ziffer
 *  GEBRAUCH   nach Haeufigkeit (die oberen drei mit Ziffer); Haeufigkeit verblasst mit der Zeit
 *  LADE       eigene Darstellung (Raster.java): Seiten mit 3×2 Apps, erst die Favoriten, dann alle uebrigen alphabetisch
 *
 * Grundlage ist die feste Liste Start.APPS (eigene App vor Punkts). Dazu kommen eigene Rebirth-Apps, die dort fehlen
 * (z. B. Chat), und Apps, die man ausdruecklich hinzufuegt. Alle uebrigen Apps stehen unter "Mehr Apps".
 */
final class Menue {
    static final int FAVORITEN = 0, NUMMERN = 1, GEBRAUCH = 2, LADE = 3, ANSICHTEN = 4;
    static final String EIGENE = "de.schlenstedt.mp02.";
    /** Halbwertszeit der Haeufigkeit: 14 Tage. */
    static final double HALB_MS = 14 * 24 * 3600 * 1000.0;

    static final class Eintrag {
        final String paket, name;
        final Intent intent;
        int ziffer; // 0 = keine
        Eintrag(String paket, String name, Intent intent) { this.paket = paket; this.name = name; this.intent = intent; }
    }

    final Context c;
    final SharedPreferences sp;

    Menue(Context c) { this.c = c; sp = c.getSharedPreferences("menue", Context.MODE_PRIVATE); }

    int ansicht() { return Math.max(0, Math.min(ANSICHTEN - 1, sp.getInt("ansicht", FAVORITEN))); }
    void ansicht(int a) { sp.edit().putInt("ansicht", a).apply(); }

    List<String> liste(String k) {
        String s = sp.getString(k, "");
        List<String> l = new ArrayList<>();
        for (String x : s.split("\n")) if (!x.isEmpty()) l.add(x);
        return l;
    }
    void liste(String k, List<String> l) { sp.edit().putString(k, String.join("\n", l)).commit(); } // sofort: Android Go beendet den Startbildschirm gern

    /** Favoriten auf festen Plaetzen 1–3 ("" = frei). */
    String[] favoriten() {
        String[] f = {"", "", ""};
        List<String> l = new ArrayList<>(Arrays.asList(sp.getString("favoriten", "").split("\n", -1)));
        for (int i = 0; i < 3 && i < l.size(); i++) f[i] = l.get(i);
        return f;
    }
    /** aktuell: die Favoriten, wie sie gerade angezeigt werden (auch die vorgeschlagenen, solange nichts gewaehlt ist). */
    void favorit(int platz, String paket, String[] aktuell) {
        String[] f = sp.getBoolean("favoriten_gesetzt", false) ? favoriten() : aktuell.clone();
        for (int i = 0; i < 3; i++) if (f[i].equals(paket)) f[i] = "";
        f[platz] = paket;
        sp.edit().putString("favoriten", String.join("\n", f)).putBoolean("favoriten_gesetzt", true).commit(); // sofort: Android Go beendet den Startbildschirm gern
    }

    // ---------- Haeufigkeit (nur auf dem Telefon) ----------

    double wert(String p, long jetzt) {
        float w = sp.getFloat("w_" + p, 0);
        long t = sp.getLong("t_" + p, jetzt);
        return w * Math.pow(0.5, (jetzt - t) / HALB_MS);
    }
    void geoeffnet(String p) {
        long jetzt = System.currentTimeMillis();
        sp.edit().putFloat("w_" + p, (float) (wert(p, jetzt) + 1)).putLong("t_" + p, jetzt).apply();
    }

    // ---------- Aufbau ----------

    /** Alle startbaren Apps (Paket -> Name), ohne Start selbst und ohne Punkts alten Launcher. */
    Map<String, String> startbar() {
        PackageManager pm = c.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, String> m = new HashMap<>();
        for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
            String p = r.activityInfo.packageName;
            if (p.equals(c.getPackageName()) || p.equals("com.android.launcher3")) continue;
            m.put(p, String.valueOf(r.loadLabel(pm)));
        }
        return m;
    }

    /**
     * Die Eintraege des Menues in Anzeige-Reihenfolge, mit Ziffern. basis: Eintraege aus Start.APPS (bereits
     * aufgeloest), bekannt: alle Pakete aus Start.APPS (auch die ersetzten).
     */
    List<Eintrag> eintraege(List<Eintrag> basis, Set<String> bekannt) { return anordnen(reihe(basis, bekannt)); }

    /** Die eigene Reihenfolge (ohne Ausgeblendete), noch ohne Ansicht und Ziffern. */
    List<Eintrag> reihe(List<Eintrag> basis, Set<String> bekannt) {
        Map<String, String> alle = startbar();
        Set<String> weg = new HashSet<>(liste("versteckt"));
        LinkedHashMap<String, Eintrag> m = new LinkedHashMap<>();
        for (Eintrag e : basis) m.put(e.paket, e);
        List<String> extra = new ArrayList<>();
        for (String p : alle.keySet()) if (!bekannt.contains(p) && p.startsWith(EIGENE)) extra.add(p);
        extra.addAll(liste("hinzu"));
        final Collator col = Collator.getInstance();
        Collections.sort(extra, (a, b) -> col.compare(String.valueOf(alle.get(a)), String.valueOf(alle.get(b))));
        PackageManager pm = c.getPackageManager();
        for (String p : extra) {
            if (m.containsKey(p) || !alle.containsKey(p)) continue;
            Intent in = pm.getLaunchIntentForPackage(p);
            if (in != null) m.put(p, new Eintrag(p, alle.get(p), in));
        }
        // eigene Reihenfolge: gespeicherte zuerst, neue hinten
        List<Eintrag> reihe = new ArrayList<>();
        for (String p : liste("reihe")) { Eintrag e = m.remove(p); if (e != null) reihe.add(e); }
        reihe.addAll(m.values());
        reihe.removeIf(e -> weg.contains(e.paket));
        for (Eintrag e : reihe) e.ziffer = 0;
        return reihe;
    }

    /** Ordnet nach der gewaehlten Ansicht und vergibt die Ziffern. */
    List<Eintrag> anordnen(List<Eintrag> reihe) {
        List<Eintrag> out = new ArrayList<>();
        int a = ansicht();
        if (a == GEBRAUCH) {
            final long jetzt = System.currentTimeMillis();
            final List<Eintrag> ord = new ArrayList<>(reihe);
            out.addAll(reihe);
            Collections.sort(out, (x, y) -> {
                int v = Double.compare(wert(y.paket, jetzt), wert(x.paket, jetzt));
                return v != 0 ? v : Integer.compare(ord.indexOf(x), ord.indexOf(y));
            });
            for (int i = 0; i < 3 && i < out.size(); i++) out.get(i).ziffer = i + 1;
        } else if (a == NUMMERN) {
            out.addAll(reihe);
            for (int i = 0; i < 9 && i < out.size(); i++) out.get(i).ziffer = i + 1;
        } else { // FAVORITEN und LADE
            String[] f = favoritenJetzt(reihe);
            for (int i = 0; i < 3; i++) {
                for (Eintrag e : reihe) if (e.paket.equals(f[i])) { e.ziffer = i + 1; out.add(e); break; }
            }
            for (Eintrag e : reihe) if (e.ziffer == 0) out.add(e);
        }
        return out;
    }

    /** Die Favoriten, wie sie gelten: gewaehlte, sonst (noch nichts gewaehlt) die ersten drei der Reihenfolge. */
    String[] favoritenJetzt(List<Eintrag> reihe) {
        if (sp.getBoolean("favoriten_gesetzt", false)) return favoriten();
        String[] f = {"", "", ""};
        for (int i = 0; i < 3 && i < reihe.size(); i++) f[i] = reihe.get(i).paket;
        return f;
    }

    /** Favoriten des Rasters (Stern; Reihenfolge = Reihenfolge der Kacheln auf "Modular"). */
    List<String> rasterFav(List<Eintrag> reihe) {
        if (sp.contains("raster_fav")) return liste("raster_fav");
        List<String> l = new ArrayList<>();
        for (String f : favoritenJetzt(reihe)) if (!f.isEmpty()) l.add(f);
        return l;
    }
    void rasterFavSetzen(List<String> l) { liste("raster_fav", l); }

    /**
     * Raster mit festen Plaetzen (je Seite sechs, "" = leer): Apps ruecken nie von selbst. Ausgeblendete oder
     * entfernte Apps hinterlassen eine Luecke; neue Apps fuellen die erste Luecke ab Seite 2, sonst hinten an.
     * Ganz leere Seiten fallen weg. Beim ersten Mal: erst die Favoriten, dann alle nach Name.
     */
    List<String> plaetze(List<Eintrag> reihe) {
        Set<String> da = new HashSet<>();
        for (Eintrag e : reihe) da.add(e.paket);
        boolean neu = !sp.contains("raster_plaetze");
        List<String> s = neu ? new ArrayList<>() : new ArrayList<>(Arrays.asList(sp.getString("raster_plaetze", "").split("\n", -1)));
        if (s.size() == 1 && s.get(0).isEmpty()) s.clear();
        List<String> vorher = new ArrayList<>(s);
        for (int i = 0; i < s.size(); i++) if (!da.contains(s.get(i))) s.set(i, "");
        List<String> rein = new ArrayList<>();
        if (neu) for (String f : rasterFav(reihe)) if (da.contains(f)) rein.add(f);
        List<String> fav = new ArrayList<>(rein);
        for (Eintrag e : ladeListe(reihe, fav.toArray(new String[0]))) rein.add(e.paket);
        for (String p : rein) {
            if (s.contains(p)) continue;
            int frei = -1;
            for (int i = neu ? 0 : 6; i < s.size(); i++) if (s.get(i).isEmpty()) { frei = i; break; }
            if (frei >= 0) s.set(frei, p); else s.add(p);
        }
        // ganz leere Seiten und leere Plaetze am Ende weg
        for (int seite = (s.size() - 1) / 6; seite >= 0; seite--) {
            boolean leer = true;
            for (int i = seite * 6; i < Math.min(s.size(), seite * 6 + 6); i++) if (!s.get(i).isEmpty()) leer = false;
            if (leer && s.size() > 0) for (int i = Math.min(s.size(), seite * 6 + 6) - 1; i >= seite * 6; i--) s.remove(i);
        }
        while (!s.isEmpty() && s.get(s.size() - 1).isEmpty()) s.remove(s.size() - 1);
        if (!s.equals(vorher) || neu) plaetzeSetzen(s);
        return s;
    }
    void plaetzeSetzen(List<String> s) { sp.edit().putString("raster_plaetze", String.join("\n", s)).commit(); }

    /** Liste der Lade: alle aus der Reihenfolge ausser den Favoriten, nach Name (ohne Gross/klein). */
    List<Eintrag> ladeListe(List<Eintrag> reihe, String[] fav) {
        Set<String> f = new HashSet<>(Arrays.asList(fav));
        List<Eintrag> l = new ArrayList<>();
        for (Eintrag e : reihe) if (!f.contains(e.paket)) l.add(e);
        final Collator col = Collator.getInstance();
        col.setStrength(Collator.SECONDARY);
        Collections.sort(l, (a, b) -> col.compare(a.name, b.name));
        return l;
    }

    /** Apps fuer "Mehr Apps": startbar, aber nicht im Menue (versteckte eingeschlossen), nach Name. */
    List<Eintrag> mehr(List<Eintrag> imMenue) {
        Map<String, String> alle = startbar();
        Set<String> drin = new HashSet<>();
        for (Eintrag e : imMenue) drin.add(e.paket);
        PackageManager pm = c.getPackageManager();
        List<Eintrag> l = new ArrayList<>();
        for (Map.Entry<String, String> x : alle.entrySet()) {
            if (drin.contains(x.getKey())) continue;
            Intent in = pm.getLaunchIntentForPackage(x.getKey());
            if (in != null) l.add(new Eintrag(x.getKey(), x.getValue(), in));
        }
        final Collator col = Collator.getInstance();
        Collections.sort(l, (a, b) -> col.compare(a.name, b.name));
        return l;
    }

    // ---------- Aendern ----------

    /** Verschiebt p in der eigenen Reihenfolge um d (die aktuelle Reihenfolge des Menues zaehlt). */
    void schieben(List<Eintrag> jetzt, String p, int d) {
        List<String> r = new ArrayList<>();
        for (Eintrag e : jetzt) r.add(e.paket);
        int i = r.indexOf(p), j = i + d;
        if (i < 0 || j < 0 || j >= r.size()) return;
        Collections.swap(r, i, j);
        liste("reihe", r);
    }

    void verstecken(String p) {
        List<String> l = liste("versteckt");
        if (!l.contains(p)) l.add(p);
        liste("versteckt", l);
        String[] f = favoriten();
        for (int i = 0; i < 3; i++) if (f[i].equals(p)) f[i] = "";
        sp.edit().putString("favoriten", String.join("\n", f)).apply();
        if (sp.contains("raster_fav")) { List<String> r = liste("raster_fav"); r.remove(p); liste("raster_fav", r); }
    }

    /** Aus "Mehr Apps" ins Menue (zeigt auch Versteckte wieder). */
    void hinzufuegen(String p) {
        List<String> w = liste("versteckt");
        w.remove(p);
        liste("versteckt", w);
        List<String> h = liste("hinzu");
        if (!h.contains(p)) h.add(p);
        liste("hinzu", h);
    }
}
