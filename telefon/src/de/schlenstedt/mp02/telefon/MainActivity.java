package de.schlenstedt.mp02.telefon;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.telecom.TelecomManager;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.Toast;
import de.schlenstedt.mp02.ui.Apps;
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
 * Anrufliste wie bei Punkt: oben „Alle löschen“ und „Verpasste Anrufe“, darunter die Anrufe (gleiche Nummer hintereinander
 * zusammengefasst). Punkt = Auswahl (Anrufen, Nachricht senden, Speichern/Kontakt anzeigen, Löschen, darunter die einzelnen
 * Anrufe mit Dauer). Anruftaste = sofort anrufen, Ziffern = Waehlfeld.
 * Besser als das Original: Namen ueber PhoneLookup (+49… = 0…), eine Abfrage je Nummer, im Hintergrund, Cursor geschlossen.
 */
public class MainActivity extends Activity {
    static final String[] RECHTE = {Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG, Manifest.permission.READ_CONTACTS, Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.ANSWER_PHONE_CALLS};
    // Feste Schluessel (Tags) der Menuezeilen; angezeigt wird text(…) aus den Ressourcen
    static final String ALLE_LOESCHEN = "Alle löschen", VERPASSTE = "Verpasste Anrufe", ALLE = "Alle Anrufe",
        STANDARD = "Als Telefon-App festlegen", ANRUFEN = "Anrufen", SMS = "Nachricht senden", SPEICHERN = "Nummer speichern",
        ANZEIGEN = "Kontakt anzeigen", LOESCHEN = "Löschen", NEIN = "Nicht löschen", NEU = "Neuer Kontakt",
        VORHANDEN = "Zu Kontakt hinzufügen";

    static final class Eintrag {
        String nummer, name;
        Uri kontakt;
        int typ;
        final List<long[]> anrufe = new ArrayList<>(); // id, typ, datum, dauer
    }

    static final int LISTE = 0, OPTIONEN = 1, FRAGE = 2, SICHERN = 3;
    Punkt.Liste liste;
    int modus, selListe = -1, laeuft;
    boolean nurVerpasst, frageAlle;
    Eintrag offen;
    List<Eintrag> eintraege = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setBackgroundColor(Punkt.BG);
        liste = new Punkt.Liste(this);
        setContentView(liste);
        List<String> fehlt = new ArrayList<>();
        for (String r : RECHTE) if (checkSelfPermission(r) != PackageManager.PERMISSION_GRANTED) fehlt.add(r);
        if (!fehlt.isEmpty()) requestPermissions(fehlt.toArray(new String[0]), 1);
        nurVerpasst = getIntent() != null && "verpasst".equals(getIntent().getStringExtra("filter"));
        if (zumGespraech(getIntent())) finish(); // nur als Sprungbrett geoeffnet: die Anrufliste nicht darunter liegen lassen
    }

    /** Anruftaste (CALL_BUTTON) waehrend eines Gespraechs: zurueck zum Gespraechsbildschirm statt in die Anrufliste. */
    boolean zumGespraech(Intent i) {
        if (i == null || !Intent.ACTION_CALL_BUTTON.equals(i.getAction()) || Dienst.anrufe.isEmpty()) return false;
        startActivity(new Intent(this, Anruf.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return true;
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { laden(); }

    @Override protected void onResume() {
        super.onResume();
        Punkt.fenster(this);
        laden();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        modus = LISTE; selListe = -1; offen = null;
        if (i != null && i.hasExtra("filter")) nurVerpasst = "verpasst".equals(i.getStringExtra("filter"));
        zumGespraech(i);
    }

    // ---------- gemeinsame Helfer (auch fuer Waehlfeld und Gespraech) ----------

    static void waehlen(Context c, String n) {
        if (n == null || n.trim().isEmpty()) return;
        try {
            ((TelecomManager) c.getSystemService(Context.TELECOM_SERVICE)).placeCall(Uri.fromParts("tel", n.trim(), null), new Bundle());
        } catch (Exception e) { Punkt.toast(c, c.getString(R.string.calling_not_allowed)); }
    }

    static void sms(Context c, String n) {
        if (!Apps.starte(c, new Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", n == null ? "" : n, null)), Apps.NACHRICHTEN))
            Punkt.toast(c, c.getString(R.string.no_messages_app));
    }

    static void sichern(Context c, String n, boolean neu) {
        Intent i = neu ? new Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
            : new Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE);
        if (!Apps.starte(c, i.putExtra(ContactsContract.Intents.Insert.PHONE, n), Apps.KONTAKTE))
            Punkt.toast(c, c.getString(R.string.no_contacts_app));
    }

    /** Kontakt zur Nummer: {Name, Lookup-Uri} oder null. PhoneLookup vergleicht Nummern tolerant (+49 170… = 0170…). */
    static String[] kontakt(Context c, String n) {
        if (n == null || n.length() < 3 || c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null;
        Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n));
        try (Cursor k = c.getContentResolver().query(u, new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME,
                ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.LOOKUP_KEY}, null, null, null)) {
            if (k != null && k.moveToFirst())
                return new String[]{k.getString(0), ContactsContract.Contacts.getLookupUri(k.getLong(1), k.getString(2)).toString()};
        } catch (Exception ignored) { }
        return null;
    }

    static String name(Context c, String n) { String[] k = kontakt(c, n); return k == null ? null : k[0]; }

    String art(int t) {
        switch (t) {
            case CallLog.Calls.INCOMING_TYPE: return getString(R.string.type_incoming);
            case CallLog.Calls.OUTGOING_TYPE: return getString(R.string.type_outgoing);
            case CallLog.Calls.MISSED_TYPE: return getString(R.string.type_missed);
            case CallLog.Calls.VOICEMAIL_TYPE: return getString(R.string.type_voicemail);
            case CallLog.Calls.REJECTED_TYPE: return getString(R.string.type_rejected);
            case CallLog.Calls.BLOCKED_TYPE: return getString(R.string.type_blocked);
            default: return getString(R.string.type_call);
        }
    }

    /** Anzeigetext zu einem festen Schluessel (Tag) der Menuezeilen. */
    String text(String tag) {
        switch (tag) {
            case ALLE_LOESCHEN: return getString(R.string.delete_all);
            case VERPASSTE: return getString(R.string.missed_calls);
            case ALLE: return getString(R.string.all_calls);
            case STANDARD: return getString(R.string.standard);
            case ANRUFEN: return getString(R.string.call);
            case SMS: return getString(R.string.send_message);
            case SPEICHERN: return getString(R.string.save_number);
            case ANZEIGEN: return getString(R.string.show_contact);
            case LOESCHEN: return getString(R.string.delete);
            case NEIN: return getString(R.string.dont_delete);
            case NEU: return getString(R.string.new_contact);
            case VORHANDEN: return getString(R.string.add_to_contact);
            default: return tag;
        }
    }

    String wann(long t) {
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        b.setTimeInMillis(t);
        String zeit = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t));
        if (a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)) return getString(R.string.today_at, zeit);
        a.add(Calendar.DAY_OF_YEAR, -1);
        if (a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)) return getString(R.string.yesterday_at, zeit);
        return new SimpleDateFormat(getString(R.string.date_time_pattern), Locale.getDefault()).format(new Date(t));
    }

    static String dauer(long s) { return s >= 3600 ? String.format(Locale.GERMAN, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.GERMAN, "%d:%02d", s / 60, s % 60); }

    // ---------- Laden ----------

    void laden() {
        if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) { zeige(LISTE); return; }
        final int ich = ++laeuft;
        final boolean schreiben = checkSelfPermission(Manifest.permission.WRITE_CALL_LOG) == PackageManager.PERMISSION_GRANTED;
        final boolean verpasst = nurVerpasst;
        new Thread(() -> {
            List<Eintrag> l = new ArrayList<>();
            Map<String, String[]> kontakte = new HashMap<>();
            Uri u = CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter("limit", "300").build();
            try (Cursor c = getContentResolver().query(u, new String[]{CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.TYPE,
                    CallLog.Calls.DATE, CallLog.Calls.DURATION}, verpasst ? CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE : null,
                    null, CallLog.Calls.DATE + " DESC")) {
                Eintrag e = null;
                while (c != null && c.moveToNext()) {
                    String n = c.getString(1) == null ? "" : c.getString(1);
                    int typ = c.getInt(2);
                    // wie im Original: gleiche Nummer hintereinander = ein Eintrag; verpasste nicht mit angenommenen mischen
                    if (e == null || !e.nummer.equals(n) || (e.typ == CallLog.Calls.MISSED_TYPE) != (typ == CallLog.Calls.MISSED_TYPE)) {
                        e = new Eintrag();
                        e.nummer = n; e.typ = typ;
                        if (!kontakte.containsKey(n)) kontakte.put(n, kontakt(this, n));
                        String[] k = kontakte.get(n);
                        if (k != null) { e.name = k[0]; e.kontakt = Uri.parse(k[1]); }
                        l.add(e);
                    }
                    e.anrufe.add(new long[]{c.getLong(0), typ, c.getLong(3), c.getLong(4)});
                }
                if (schreiben) { // verpasste Anrufe gelten als gesehen
                    ContentValues v = new ContentValues();
                    v.put(CallLog.Calls.NEW, 0);
                    v.put(CallLog.Calls.IS_READ, 1);
                    getContentResolver().update(CallLog.Calls.CONTENT_URI, v, CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.NEW + "=1", null);
                }
            } catch (Exception ignored) { }
            runOnUiThread(() -> { if (ich == laeuft) { eintraege = l; if (modus == LISTE) zeige(LISTE); else if (offen != null) frisch(); } });
        }).start();
        try { ((TelecomManager) getSystemService(TELECOM_SERVICE)).cancelMissedCallsNotification(); } catch (Exception ignored) { }
    }

    /** Nach dem Neuladen den geoeffneten Eintrag wiederfinden. */
    void frisch() {
        if (offen.anrufe.isEmpty()) return;
        for (Eintrag e : eintraege) if (e.nummer.equals(offen.nummer) && !e.anrufe.isEmpty() && e.anrufe.get(0)[0] == offen.anrufe.get(0)[0]) { offen = e; return; }
    }

    // ---------- Anzeige ----------

    int trennerListe = -1;

    void zeige(int m) {
        if (modus == LISTE && m != LISTE) selListe = liste.selected();
        modus = m;
        List<Punkt.Item> it = new ArrayList<>();
        int sel = 0;
        if (m == LISTE) {
            if (!Standard.istStandard(this)) it.add(new Punkt.Item(text(STANDARD), getString(R.string.only_once), STANDARD));
            it.add(new Punkt.Item(text(ALLE_LOESCHEN), null, ALLE_LOESCHEN));
            it.add(new Punkt.Item(text(nurVerpasst ? ALLE : VERPASSTE), null, VERPASSTE));
            int kopf = it.size();
            trennerListe = kopf;
            for (Eintrag e : eintraege) {
                String wer = e.name != null ? e.name : e.nummer.isEmpty() ? getString(R.string.unknown) : e.nummer;
                boolean verpasst = e.typ == CallLog.Calls.MISSED_TYPE;
                it.add(new Punkt.Item((verpasst ? "! " : "") + wer + (e.anrufe.size() > 1 ? " (" + e.anrufe.size() + ")" : ""),
                    art(e.typ) + ", " + wann(e.anrufe.get(0)[2]), e));
            }
            if (eintraege.isEmpty()) it.add(new Punkt.Item(getString(nurVerpasst ? R.string.no_missed_calls : R.string.call_log_empty), null, null));
            sel = selListe >= 0 ? selListe : kopf; // wie im Original: Fokus auf dem neuesten Anruf, das Menue liegt darueber
            liste.hint = getString(R.string.hint_log);
        } else if (m == OPTIONEN) {
            boolean nr = !offen.nummer.isEmpty();
            if (nr) { it.add(new Punkt.Item(text(ANRUFEN), offen.nummer, ANRUFEN)); it.add(new Punkt.Item(text(SMS), null, SMS)); }
            if (offen.kontakt != null) it.add(new Punkt.Item(text(ANZEIGEN), offen.name, ANZEIGEN));
            else if (nr) it.add(new Punkt.Item(text(SPEICHERN), null, SPEICHERN));
            it.add(new Punkt.Item(text(LOESCHEN), null, LOESCHEN));
            for (long[] a : offen.anrufe) // die einzelnen Anrufe (im Original eigener Bildschirm „Anrufzeiten“)
                it.add(new Punkt.Item(wann(a[2]), art((int) a[1]) + (a[3] > 0 ? ", " + dauer(a[3]) : ""), null));
            liste.hint = "";
        } else if (m == FRAGE) {
            it.add(new Punkt.Item(text(NEIN), null, NEIN));
            it.add(new Punkt.Item(getString(frageAlle ? (nurVerpasst ? R.string.delete_missed : R.string.delete_all_calls) : R.string.delete_entry), null, LOESCHEN));
        } else if (m == SICHERN) {
            it.add(new Punkt.Item(text(NEU), null, NEU));
            it.add(new Punkt.Item(text(VORHANDEN), null, VORHANDEN));
        }
        liste.set(it, sel);
        if (m == LISTE) liste.trenner = trennerListe;
    }

    void loeschen() {
        try {
            if (frageAlle) getContentResolver().delete(CallLog.Calls.CONTENT_URI, nurVerpasst ? CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE : null, null);
            else {
                StringBuilder s = new StringBuilder();
                for (long[] a : offen.anrufe) s.append(s.length() > 0 ? "," : "").append(a[0]);
                getContentResolver().delete(CallLog.Calls.CONTENT_URI, CallLog.Calls._ID + " IN (" + s + ")", null);
                Punkt.toast(this, getString(R.string.deleted_from_log));
            }
        } catch (Exception x) { Punkt.toast(this, getString(R.string.delete_not_allowed)); }
        offen = null;
        selListe = -1;
        modus = LISTE;
        laden();
    }

    // ---------- Tasten ----------

    @Override public boolean onKeyDown(int c, KeyEvent e) {
        Punkt.Item i = liste.current();
        Object tag = i == null ? null : i.tag;
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP: liste.move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: liste.move(1); return true;
            case KeyEvent.KEYCODE_BACK:
                if (modus == LISTE) return super.onKeyDown(c, e);
                zeige(modus == SICHERN || (modus == FRAGE && !frageAlle) ? OPTIONEN : LISTE);
                return true;
            case KeyEvent.KEYCODE_CALL: {
                String n = tag instanceof Eintrag ? ((Eintrag) tag).nummer : modus != LISTE && offen != null ? offen.nummer : null;
                if (n != null && !n.isEmpty()) waehlen(this, n);
                else if (modus == LISTE) startActivity(new Intent(this, Waehlen.class));
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                punkt(tag);
                return true;
        }
        if (modus == LISTE && ((c >= KeyEvent.KEYCODE_0 && c <= KeyEvent.KEYCODE_9) || c == KeyEvent.KEYCODE_STAR || c == KeyEvent.KEYCODE_POUND)) {
            startActivity(new Intent(this, Waehlen.class).putExtra("taste", c)); // Ziffer beginnt das Waehlen
            return true;
        }
        return super.onKeyDown(c, e);
    }

    void punkt(Object tag) {
        if (tag instanceof Eintrag) { offen = (Eintrag) tag; zeige(OPTIONEN); return; }
        if (STANDARD.equals(tag)) startActivity(new Intent(this, Standard.class));
        else if (ALLE_LOESCHEN.equals(tag)) { if (!eintraege.isEmpty()) { frageAlle = true; zeige(FRAGE); } }
        else if (VERPASSTE.equals(tag)) { nurVerpasst = !nurVerpasst; selListe = -1; eintraege = new ArrayList<>(); zeige(LISTE); laden(); }
        else if (ANRUFEN.equals(tag)) waehlen(this, offen.nummer);
        else if (SMS.equals(tag)) sms(this, offen.nummer);
        else if (SPEICHERN.equals(tag)) zeige(SICHERN);
        else if (NEU.equals(tag) || VORHANDEN.equals(tag)) { sichern(this, offen.nummer, NEU.equals(tag)); zeige(OPTIONEN); }
        else if (ANZEIGEN.equals(tag)) {
            if (!Apps.starte(this, new Intent(Intent.ACTION_VIEW, offen.kontakt), Apps.KONTAKTE)) Punkt.toast(this, getString(R.string.no_contacts_app));
        }
        else if (LOESCHEN.equals(tag)) { if (modus == FRAGE) loeschen(); else { frageAlle = false; zeige(FRAGE); } }
        else if (NEIN.equals(tag)) zeige(frageAlle ? LISTE : OPTIONEN);
    }
}
