package ch.punkt.mp02.calendar;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Zugangsdaten vom Rechner (Assistent bzw. installer.sh, Schritt „Zugaenge eingeben“), statt sie auf der Zifferntastatur
 * zu tippen:  adb shell am broadcast -n de.schlenstedt.mp02.kalender/ch.punkt.mp02.calendar.Zugang
 *             --es user APPLE-ID --es pass APP-PASSWORT [--es url https://…]
 * Geschuetzt mit der Berechtigung DUMP (im Manifest): die hat die adb-Shell, gewoehnliche Apps bekommen sie nicht.
 * Speichert genau wie die Anmeldung in der App (private Einstellungen „kalender“) und gleicht danach ab.
 * Die Werte werden nie protokolliert und nirgends sonst abgelegt.
 */
public class Zugang extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String user = i.getStringExtra("user"), pass = i.getStringExtra("pass"), url = i.getStringExtra("url");
        user = user == null ? "" : user.trim();
        pass = pass == null ? "" : pass.trim();
        if (user.isEmpty() || pass.isEmpty()) { setResultCode(2); setResultData("leer"); return; }
        android.content.SharedPreferences.Editor e = Sync.prefs(c).edit().putString("user", user).putString("pass", pass);
        url = url == null ? "" : url.trim();
        if (url.startsWith("https://")) e.putString("url", url);
        else if (url.isEmpty()) e.remove("url");
        else { setResultCode(3); setResultData("url"); return; } // nur https
        e.commit();
        setResultCode(1);
        setResultData("ok");
        // Abgleich als Auftrag (nicht hier: der Rechner wartet auf das Ende dieses Empfangs)
        Erinnerung.sofort(c);
        Erinnerung.job(c);
    }
}
