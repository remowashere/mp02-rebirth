package de.schlenstedt.mp02.kontakte;

import android.Manifest;
import android.app.Activity;
import android.content.ContentProviderOperation;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;
import android.provider.ContactsContract.Contacts;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.RawContacts;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import de.schlenstedt.mp02.ui.Apps;
import de.schlenstedt.mp02.ui.Eingabe;
import de.schlenstedt.mp02.ui.Punkt;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Kontakte wie bei Punkt: oben das Menue (Neuer Kontakt, Suchen, Meine Nummer, Kurzwahl), darunter die Kontakte,
 * Favoriten zuerst; der Fokus steht auf dem ersten Kontakt. Punkt = oeffnen; im Kontakt oben Loeschen, Favorit, Bearbeiten,
 * darunter Nummern und E-Mail. Punkt auf einer Nummer = Auswahl (Anrufen, Nachricht senden, Kurzwahl festlegen).
 * Anruftaste = anrufen, # = Nachricht. Ziffern = Suche ueber die Tastenbuchstaben (T9), auch in Nummern.
 * Besser als das Original: echte T9-Suche ueber alle Namensteile (das Original sprang nur zum Anfangsbuchstaben der Taste),
 * Kurzwahl 2–9, lange Mails und Nummern gekuerzt statt abgeschnitten, Nummer aus dem Telefon zu vorhandenem Kontakt.
 */
public class MainActivity extends Activity {
    static final class Kontakt {
        long id;
        String name, t9;
        boolean fav;
        final List<String> nummern = new ArrayList<>();
    }

    // Feste Schluessel (Tags) der Menuezeilen; angezeigt wird text(…) aus den Ressourcen
    static final String NEU = "Neuer Kontakt", SUCHEN = "Suchen", MEINE = "Meine Nummer", KURZWAHL = "Kurzwahl",
        LOESCHEN = "Löschen", FAV_AN = "Zu Favoriten hinzufügen", FAV_AUS = "Aus Favoriten entfernen", BEARBEITEN = "Bearbeiten",
        ANRUFEN = "Anrufen", SMS = "Nachricht senden", KURZ = "Kurzwahl festlegen", NEIN = "Abbrechen", JA = "ja";
    static final int LISTE = 0, KONTAKT = 1, NUMMER = 2, TASTE = 3, UEBERSICHT = 4, FRAGE = 5, FORM = 6;
    int modus, selListe = -1, selKontakt = -1, zurueck;
    List<Kontakt> alle = new ArrayList<>();
    final StringBuilder such = new StringBuilder();
    Kontakt offen;
    String nummer;          // gewaehlte Nummer im Kontakt
    String hinzu;           // INSERT_OR_EDIT: diese Nummer einem vorhandenen Kontakt hinzufuegen
    Uri zeigen;             // VIEW: diesen Kontakt oeffnen
    String frage = "";
    Runnable ja;            // was die Bestaetigung in der Frage tut
    boolean vonAussen, bearbeiten;
    Punkt.Liste liste;
    TextView kopf;
    LinearLayout form;
    Eingabe name, nr;
    SharedPreferences kurz;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setBackgroundColor(Punkt.BG);
        kurz = getSharedPreferences("kurzwahl", MODE_PRIVATE);
        float k = Punkt.scale(this);
        liste = new Punkt.Liste(this);
        kopf = new TextView(this);
        kopf.setTextColor(Punkt.DIM);
        kopf.setTextSize(TypedValue.COMPLEX_UNIT_PX, Punkt.ROW_T * k);
        kopf.setPadding(Punkt.ROW_X, 4, 8, 0);
        kopf.setSingleLine(true);
        kopf.setEllipsize(TextUtils.TruncateAt.END);
        name = new Eingabe(this, getString(R.string.name));
        nr = new Eingabe(this, getString(R.string.number));
        nr.setInputType(InputType.TYPE_CLASS_PHONE);
        name.setOnEditorActionListener((v, act, ev) -> { nr.requestFocus(); return true; });
        nr.setOnEditorActionListener((v, act, ev) -> { speichern(); return true; });
        form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Punkt.ROW_X - 4, 8, 16, 0);
        form.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        form.addView(nr, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(kopf, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(form, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(liste, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
                Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE}, 1);
        Intent i = getIntent();
        String a = i.getAction();
        String p = i.getStringExtra(ContactsContract.Intents.Insert.PHONE);
        if (Intent.ACTION_INSERT.equals(a)) { vonAussen = true; neu(i.getStringExtra(ContactsContract.Intents.Insert.NAME), p); }
        else if (Intent.ACTION_INSERT_OR_EDIT.equals(a)) { vonAussen = true; hinzu = p; zeige(LISTE); }
        else if (Intent.ACTION_VIEW.equals(a) && i.getData() != null) { vonAussen = true; zeigen = i.getData(); zeige(LISTE); }
        else if ("kurzwahl".equals(i.getStringExtra("seite"))) zeige(UEBERSICHT); // Ersteinrichtung im Helfer
        else zeige(LISTE);
    }

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this);
        laden();
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { laden(); }

    void sag(String s) { Punkt.toast(this, s); }

    // ---------- Daten ----------

    void laden() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return;
        new Thread(() -> {
            List<Kontakt> l = new ArrayList<>();
            Map<Long, Kontakt> nachId = new HashMap<>();
            try (Cursor c = getContentResolver().query(Contacts.CONTENT_URI, new String[]{Contacts._ID, Contacts.DISPLAY_NAME_PRIMARY, Contacts.STARRED},
                    null, null, Contacts.STARRED + " DESC, " + Contacts.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC")) {
                while (c != null && c.moveToNext()) {
                    Kontakt x = new Kontakt();
                    x.id = c.getLong(0);
                    x.name = c.getString(1) == null ? "" : c.getString(1);
                    x.fav = c.getInt(2) != 0;
                    x.t9 = t9(x.name);
                    l.add(x);
                    nachId.put(x.id, x);
                }
            } catch (Exception ignored) { }
            try (Cursor c = getContentResolver().query(Phone.CONTENT_URI, new String[]{Phone.CONTACT_ID, Phone.NUMBER}, null, null, Phone.IS_SUPER_PRIMARY + " DESC")) {
                while (c != null && c.moveToNext()) {
                    Kontakt x = nachId.get(c.getLong(0));
                    if (x != null && c.getString(1) != null && !x.nummern.contains(c.getString(1))) x.nummern.add(c.getString(1));
                }
            } catch (Exception ignored) { }
            long gesucht = -1;
            if (zeigen != null) { // VIEW von aussen (z. B. „Kontakt anzeigen“ in der Anrufliste)
                try { Uri u = Contacts.lookupContact(getContentResolver(), zeigen); if (u != null) gesucht = ContentUris.parseId(u); } catch (Exception ignored) { }
            }
            final long g = gesucht;
            runOnUiThread(() -> {
                alle = l;
                if (zeigen != null) {
                    zeigen = null;
                    for (Kontakt x : alle) if (x.id == g) { offen = x; selKontakt = -1; zeige(KONTAKT); return; }
                    sag(getString(R.string.contact_not_found));
                }
                if (offen != null) {
                    Kontakt neu = null;
                    for (Kontakt x : alle) if (x.id == offen.id) neu = x;
                    if (neu != null) offen = neu;
                    else if (modus == KONTAKT || modus == NUMMER || modus == TASTE) { offen = null; selListe = -1; zeige(LISTE); return; } // inzwischen geloescht
                }
                if (modus == LISTE || modus == KONTAKT || modus == UEBERSICHT) zeige(modus);
            });
        }).start();
    }

    /** Name in Tastenziffern: "Jörg Müller" -> "5674 685537". */
    static String t9(String s) {
        String t = Normalizer.normalize(s.toLowerCase().replace("ß", "ss"), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String tasten = "22233344455566677778889999";
        StringBuilder b = new StringBuilder();
        for (char ch : t.toCharArray()) {
            if (ch >= 'a' && ch <= 'z') b.append(tasten.charAt(ch - 'a'));
            else if (ch >= '0' && ch <= '9') b.append(ch);
            else b.append(' ');
        }
        return b.toString();
    }

    boolean passt(Kontakt x) {
        if (such.length() == 0) return true;
        String q = such.toString();
        if (x.t9.replace(" ", "").startsWith(q)) return true;
        for (String w : x.t9.split(" +")) if (w.startsWith(q)) return true;
        for (String n : x.nummern) if (n.replaceAll("[^0-9]", "").contains(q)) return true;
        return false;
    }

    String kurzVon(String n) {
        for (int d = 2; d <= 9; d++) if (n.equals(kurz.getString("" + d, null))) return getString(R.string.speed_dial_n, d);
        return null;
    }

    /** Anzeigetext zu einem festen Schluessel (Tag) der Menuezeilen. */
    String text(String tag) {
        switch (tag) {
            case NEU: return getString(R.string.new_contact);
            case SUCHEN: return getString(R.string.search);
            case MEINE: return getString(R.string.my_number);
            case KURZWAHL: return getString(R.string.speed_dial);
            case LOESCHEN: return getString(R.string.delete);
            case FAV_AN: return getString(R.string.add_to_favorites);
            case FAV_AUS: return getString(R.string.remove_from_favorites);
            case BEARBEITEN: return getString(R.string.edit);
            case ANRUFEN: return getString(R.string.call);
            case SMS: return getString(R.string.send_message);
            case KURZ: return getString(R.string.set_speed_dial);
            case NEIN: return getString(R.string.cancel);
            default: return tag;
        }
    }

    String nameVon(String n) {
        for (Kontakt x : alle) if (x.nummern.contains(n)) return x.name;
        return n;
    }

    // ---------- Anzeige ----------

    void kopf(String s) { kopf.setText(s); kopf.setVisibility(View.VISIBLE); }

    int trennerListe = -1;

    void zeige(int m) {
        if (modus == LISTE && m != LISTE) selListe = liste.selected();
        if (modus == KONTAKT) selKontakt = liste.selected();
        modus = m;
        form.setVisibility(m == FORM ? View.VISIBLE : View.GONE);
        liste.setVisibility(m == FORM ? View.GONE : View.VISIBLE);
        kopf.setVisibility(View.GONE);
        if (m == FORM) return;
        List<Punkt.Item> it = new ArrayList<>();
        int sel = 0;
        if (m == LISTE) {
            if (hinzu != null) { kopf(getString(R.string.add_number_to)); it.add(new Punkt.Item(text(NEU), hinzu, NEU)); }
            else if (such.length() == 0) {
                it.add(new Punkt.Item(text(NEU), null, NEU));
                it.add(new Punkt.Item(text(SUCHEN), null, SUCHEN));
                it.add(new Punkt.Item(text(MEINE), meineNummer(), MEINE));
                it.add(new Punkt.Item(text(KURZWAHL), null, KURZWAHL));
            }
            if (such.length() > 0) kopf(getString(R.string.search_for, such));
            int menue = it.size();
            trennerListe = menue;
            for (Kontakt x : alle) if (passt(x))
                it.add(new Punkt.Item(x.name, (x.fav ? getString(R.string.favorite_prefix) : "") + (x.nummern.isEmpty() ? getString(R.string.no_number) : x.nummern.get(0)), x));
            if (it.size() == menue) it.add(new Punkt.Item(getString(such.length() > 0 ? R.string.nothing_found : R.string.no_contacts), null, null));
            sel = selListe >= 0 ? selListe : menue; // Fokus auf dem ersten Kontakt, das Menue liegt darueber
            liste.hint = getString(R.string.hint_list);
        } else if (m == KONTAKT) {
            kopf(offen.name);
            it.add(new Punkt.Item(text(LOESCHEN), null, LOESCHEN));
            it.add(new Punkt.Item(text(offen.fav ? FAV_AUS : FAV_AN), null, offen.fav ? FAV_AUS : FAV_AN));
            it.add(new Punkt.Item(text(BEARBEITEN), null, BEARBEITEN));
            int menue = it.size();
            trennerListe = menue;
            try (Cursor c = getContentResolver().query(Data.CONTENT_URI, new String[]{Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3},
                    Data.CONTACT_ID + "=? AND " + Data.MIMETYPE + " IN (?,?)",
                    new String[]{"" + offen.id, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE}, Data.MIMETYPE + " DESC, " + Data.IS_SUPER_PRIMARY + " DESC")) {
                while (c != null && c.moveToNext()) {
                    String wert = c.getString(1);
                    if (wert == null) continue;
                    if (Phone.CONTENT_ITEM_TYPE.equals(c.getString(0))) {
                        String kz = kurzVon(wert);
                        it.add(new Punkt.Item(wert, Phone.getTypeLabel(getResources(), c.getInt(2), c.getString(3)) + (kz == null ? "" : " · " + kz), new String[]{"tel", wert}));
                    } else it.add(new Punkt.Item(wert, getString(R.string.email), new String[]{"mail", wert}));
                }
            } catch (Exception ignored) { }
            sel = selKontakt >= 0 ? selKontakt : Math.min(menue, it.size() - 1);
            liste.hint = getString(R.string.hint_contact);
        } else if (m == NUMMER) {
            kopf(offen.name + ": " + nummer);
            it.add(new Punkt.Item(text(ANRUFEN), null, ANRUFEN));
            it.add(new Punkt.Item(text(SMS), null, SMS));
            it.add(new Punkt.Item(text(KURZ), kurzVon(nummer), KURZ));
        } else if (m == TASTE) {
            kopf(getString(R.string.speed_dial_for, nummer));
            for (int d = 2; d <= 9; d++) {
                String n = kurz.getString("" + d, null);
                it.add(new Punkt.Item(getString(R.string.key_n, d), n == null ? getString(R.string.free) : nameVon(n), d));
                if (nummer.equals(n)) sel = d - 2;
            }
            liste.hint = getString(R.string.hint_set);
        } else if (m == UEBERSICHT) {
            kopf(getString(R.string.speed_dial_header));
            for (int d = 2; d <= 9; d++) {
                String n = kurz.getString("" + d, null);
                it.add(new Punkt.Item(n == null ? getString(R.string.key_n, d) : getString(R.string.key_n_name, d, nameVon(n)), n == null ? getString(R.string.free) : n, d));
            }
            liste.hint = getString(R.string.hint_remove);
        } else if (m == FRAGE) {
            it.add(new Punkt.Item(text(NEIN), null, NEIN));
            it.add(new Punkt.Item(frage, null, JA));
        }
        liste.set(it, sel);
        if (m == LISTE) liste.trenner = trennerListe;
        liste.requestFocus();
    }

    void fragen(String text, Runnable r) { frage = text; ja = r; zurueck = modus; zeige(FRAGE); }

    String meineNummer() {
        try {
            String n = ((TelephonyManager) getSystemService(TELEPHONY_SERVICE)).getLine1Number();
            if (n != null && !n.isEmpty()) return n;
        } catch (Exception ignored) { }
        return getString(R.string.not_on_sim);
    }

    void neu(String n, String num) {
        bearbeiten = false;
        name.setText(n == null ? "" : n);
        nr.setText(num == null ? "" : num);
        nr.setHint(getString(R.string.number));
        zeige(FORM);
        kopf(text(NEU));
        (n == null || n.isEmpty() ? name : nr).requestFocus();
    }

    // ---------- Aktionen ----------

    long rawId(long kontakt) {
        try (Cursor c = getContentResolver().query(RawContacts.CONTENT_URI, new String[]{RawContacts._ID}, RawContacts.CONTACT_ID + "=?", new String[]{"" + kontakt}, null)) {
            if (c != null && c.moveToFirst()) return c.getLong(0);
        } catch (Exception ignored) { }
        return -1;
    }

    /** Konto fuer neue Kontakte: das synchronisierte Adressbuch mit den meisten Kontakten (z. B. DAVx5/iCloud),
     *  damit neue Kontakte mit dem Server abgeglichen werden. SIM-Konten zaehlen nicht. null = nur auf dem Telefon. */
    String[] konto() {
        Map<String, Integer> anzahl = new HashMap<>();
        String[] best = null; int max = 0;
        try (Cursor c = getContentResolver().query(RawContacts.CONTENT_URI, new String[]{RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME},
                RawContacts.ACCOUNT_TYPE + " IS NOT NULL AND " + RawContacts.DELETED + "=0", null, null)) {
            while (c != null && c.moveToNext()) {
                String typ = c.getString(0), name = c.getString(1);
                if (typ == null || name == null || typ.toLowerCase(Locale.ROOT).contains("sim")) continue;
                String k = typ + "\n" + name;
                Integer n = anzahl.get(k); n = n == null ? 1 : n + 1;
                anzahl.put(k, n);
                if (n > max) { max = n; best = new String[]{typ, name}; }
            }
        } catch (Exception ignored) { }
        return best;
    }

    static ContentProviderOperation telefon(ContentProviderOperation.Builder b, String n) {
        return b.withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, n).withValue(Phone.TYPE, Phone.TYPE_MOBILE).build();
    }

    void speichern() {
        String n = name.getText().toString().trim(), num = nr.getText().toString().trim();
        name.hideKeyboard();
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        if (bearbeiten) {
            long raw = rawId(offen.id);
            if (raw >= 0 && !n.isEmpty() && !n.equals(offen.name))
                ops.add(ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection(Data.RAW_CONTACT_ID + "=? AND " + Data.MIMETYPE + "=?", new String[]{"" + raw, StructuredName.CONTENT_ITEM_TYPE})
                    .withValue(StructuredName.DISPLAY_NAME, n).withValue(StructuredName.GIVEN_NAME, null)
                    .withValue(StructuredName.FAMILY_NAME, null).withValue(StructuredName.MIDDLE_NAME, null).build());
            if (raw >= 0 && !num.isEmpty()) ops.add(telefon(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.RAW_CONTACT_ID, raw), num));
        } else if (!n.isEmpty() || !num.isEmpty()) {
            String[] k = konto();
            ops.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, k == null ? null : k[0]).withValue(RawContacts.ACCOUNT_NAME, k == null ? null : k[1]).build());
            ops.add(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
                .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, n.isEmpty() ? num : n).build());
            if (!num.isEmpty()) ops.add(telefon(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0), num));
        }
        if (!ops.isEmpty()) {
            try {
                getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
                sag(getString(R.string.saved));
                setResult(RESULT_OK);
            } catch (Exception e) { sag(getString(R.string.save_failed)); }
        }
        fertig();
    }

    /** Nummer aus dem Telefon einem vorhandenen Kontakt hinzufuegen. */
    void hinzufuegen(Kontakt x) {
        long raw = rawId(x.id);
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        ops.add(telefon(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.RAW_CONTACT_ID, raw), hinzu));
        try {
            if (raw < 0) throw new IllegalStateException("kein Rohkontakt");
            getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
            sag(getString(R.string.added_to, x.name));
            setResult(RESULT_OK);
        } catch (Exception e) { sag(getString(R.string.save_failed)); }
        finish();
    }

    void fertig() {
        boolean warBearbeiten = bearbeiten;
        bearbeiten = false;
        if (vonAussen && !warBearbeiten) { finish(); return; }
        laden();
        zeige(warBearbeiten ? KONTAKT : LISTE);
    }

    void anrufen(String n) {
        try { startActivity(new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", n, null))); }
        catch (Exception e) { sag(getString(R.string.calling_not_allowed)); }
    }

    void sms(String n) {
        if (!Apps.starte(this, new Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", n, null)), Apps.NACHRICHTEN)) sag(getString(R.string.no_messages_app));
    }

    void favorit(Kontakt x) {
        ContentValues v = new ContentValues();
        v.put(Contacts.STARRED, x.fav ? 0 : 1);
        try {
            getContentResolver().update(ContentUris.withAppendedId(Contacts.CONTENT_URI, x.id), v, null, null);
            x.fav = !x.fav;
            sag(getString(x.fav ? R.string.added_to_favorites : R.string.removed_from_favorites));
        } catch (Exception e) { sag(getString(R.string.change_not_allowed)); }
        laden();
    }

    /** Kurzwahl in den eigenen Einstellungen; zusaetzlich in Settings.Global (mp02_kurzN) fuer das Telefon, falls erlaubt. */
    void kurzwahl(int d, String n) {
        if (n == null) kurz.edit().remove("" + d).apply(); else kurz.edit().putString("" + d, n).apply();
        for (int t = 2; t <= 9; t++) // eine Nummer liegt nur auf einer Taste
            if (t != d && n != null && n.equals(kurz.getString("" + t, null))) { kurz.edit().remove("" + t).apply(); global(t, null); }
        boolean ok = global(d, n);
        sag(getString(n == null ? R.string.speed_dial_removed : R.string.speed_dial_set, d) + (ok ? "" : getString(R.string.only_here)));
    }

    boolean global(int d, String n) {
        try { Settings.Global.putString(getContentResolver(), "mp02_kurz" + d, n); return true; }
        catch (SecurityException e) { return false; }
    }

    // ---------- Tasten ----------

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        if (modus == FORM) {
            if (c == KeyEvent.KEYCODE_BACK) { name.hideKeyboard(); fertig(); return true; }
            if (c == KeyEvent.KEYCODE_DPAD_DOWN && name.hasFocus()) { nr.requestFocus(); return true; }
            if (c == KeyEvent.KEYCODE_DPAD_UP && nr.hasFocus()) { name.requestFocus(); return true; }
            if ((c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER) && nr.hasFocus()) { speichern(); return true; }
            return super.onKeyDown(c, e);
        }
        Punkt.Item i = liste.current();
        Object tag = i == null ? null : i.tag;
        String[] feld = tag instanceof String[] ? (String[]) tag : null;
        Kontakt x = tag instanceof Kontakt ? (Kontakt) tag : null;
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP: liste.move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: liste.move(1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: punkt(tag); return true;
            case KeyEvent.KEYCODE_CALL: {
                String n = feld != null && "tel".equals(feld[0]) ? feld[1] : modus == NUMMER ? nummer : null;
                if (x != null) {
                    if (x.nummern.size() == 1) n = x.nummern.get(0);
                    else if (x.nummern.size() > 1) { offen = x; selKontakt = -1; zeige(KONTAKT); return true; } // erst Nummer waehlen
                }
                if (n != null) anrufen(n);
                return true;
            }
            case KeyEvent.KEYCODE_POUND: {
                String n = feld != null && "tel".equals(feld[0]) ? feld[1] : modus == NUMMER ? nummer : x != null && !x.nummern.isEmpty() ? x.nummern.get(0) : null;
                if (n != null) sms(n);
                return true;
            }
            case KeyEvent.KEYCODE_BACK:
                if (modus == LISTE && such.length() > 0) {
                    such.setLength(e.getRepeatCount() > 0 ? 0 : such.length() - 1);
                    selListe = -1;
                    zeige(LISTE);
                    return true;
                }
                if (modus == LISTE || (vonAussen && modus == KONTAKT)) return super.onKeyDown(c, e);
                zeige(modus == FRAGE ? zurueck : modus == NUMMER ? KONTAKT : modus == TASTE ? NUMMER : LISTE);
                return true;
            default: break;
        }
        if (modus == TASTE && c >= KeyEvent.KEYCODE_2 && c <= KeyEvent.KEYCODE_9) { kurzwahl(c - KeyEvent.KEYCODE_0, nummer); zeige(NUMMER); return true; }
        if (modus == LISTE && c >= KeyEvent.KEYCODE_0 && c <= KeyEvent.KEYCODE_9) {
            if ((c == KeyEvent.KEYCODE_0 || c == KeyEvent.KEYCODE_1) && such.length() == 0) return true; // ohne Buchstaben
            such.append((char) ('0' + c - KeyEvent.KEYCODE_0));
            selListe = -1;
            zeige(LISTE);
            return true;
        }
        return super.onKeyDown(c, e);
    }

    void punkt(Object tag) {
        if (tag instanceof Kontakt) {
            Kontakt x = (Kontakt) tag;
            if (hinzu != null) { hinzufuegen(x); return; }
            offen = x; selKontakt = -1; zeige(KONTAKT);
            return;
        }
        if (tag instanceof String[]) {
            String[] f = (String[]) tag;
            if ("tel".equals(f[0])) { nummer = f[1]; zeige(NUMMER); }
            else try { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", f[1], null))); } catch (Exception e) { sag(getString(R.string.no_mail_app)); }
            return;
        }
        if (tag instanceof Integer) {
            final int d = (Integer) tag;
            if (modus == TASTE) { kurzwahl(d, nummer); zeige(NUMMER); }
            else if (kurz.getString("" + d, null) != null) fragen(getString(R.string.remove_speed_dial_n, d), () -> { kurzwahl(d, null); zeige(UEBERSICHT); });
            return;
        }
        if (!(tag instanceof String)) return;
        switch ((String) tag) {
            case NEU: { String h = hinzu; hinzu = null; neu(null, h); break; }
            case SUCHEN: sag(getString(R.string.type_digits_help)); break;
            case KURZWAHL: zeige(UEBERSICHT); break;
            case LOESCHEN: {
                final Kontakt x = offen;
                fragen(getString(R.string.delete_name, x.name), () -> {
                    try { getContentResolver().delete(ContentUris.withAppendedId(Contacts.CONTENT_URI, x.id), null, null); sag(getString(R.string.name_deleted, x.name)); }
                    catch (Exception ex) { sag(getString(R.string.delete_not_allowed)); }
                    offen = null;
                    if (vonAussen) { finish(); return; }
                    laden();
                    selListe = -1;
                    zeige(LISTE);
                });
                break;
            }
            case FAV_AN: case FAV_AUS: favorit(offen); break;
            case BEARBEITEN:
                zeige(FORM);
                bearbeiten = true;
                name.setText(offen.name);
                nr.setText("");
                nr.setHint(getString(R.string.another_number));
                kopf(text(BEARBEITEN));
                name.requestFocus();
                break;
            case ANRUFEN: anrufen(nummer); break;
            case SMS: sms(nummer); break;
            case KURZ: zeige(TASTE); break;
            case NEIN: zeige(zurueck); break;
            case JA: if (ja != null) ja.run(); break;
            default: break;
        }
    }
}
