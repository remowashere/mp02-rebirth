package de.schlenstedt.mp02.helfer;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.provider.Settings;

/**
 * Das MP02 vergisst beim Neustart die Uhrzeit (steht dann auf 2018, Sperrbildschirm zeigt 0:00).
 * Sobald Netz da ist und die Uhr noch falsch steht, stoesst dies die Zeitabfrage an (automatische Zeit kurz aus und an).
 * Laeuft nur bei Netzwechseln, kein Dienst, kein Wecken.
 */
final class Uhrzeit {
    static final long GUELTIG_AB = 1704067200000L; // 1.1.2024

    static void start(final Context c) {
        try {
            ((ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { anstossen(c); }
            });
        } catch (Exception ignored) { }
    }

    static void anstossen(Context c) {
        if (System.currentTimeMillis() > GUELTIG_AB) return;
        try {
            if (Settings.Global.getInt(c.getContentResolver(), Settings.Global.AUTO_TIME, 1) == 0) return; // von Hand gestellt
            Settings.Global.putInt(c.getContentResolver(), Settings.Global.AUTO_TIME, 0);
            Settings.Global.putInt(c.getContentResolver(), Settings.Global.AUTO_TIME, 1);
        } catch (Exception ignored) { }
    }
}
