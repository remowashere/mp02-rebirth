package gh.remowashere.bold;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Zaehler im Menue (wie App-Badges). Android Go erlaubt keinen Zugriff auf Benachrichtigungen; deshalb meldet eine App
 * ihren Stand selbst mit dem verbreiteten Badge-Signal, das viele Launcher verstehen:
 *
 *   Intent "android.intent.action.BADGE_COUNT_UPDATE"
 *     badge_count (int), badge_count_package_name (String), badge_count_class_name (String, optional)
 *
 * Start empfaengt es, solange es laeuft (als Startbildschirm fast immer), und merkt sich den Stand.
 */
final class Zaehler extends BroadcastReceiver {
    static final String AKTION = "android.intent.action.BADGE_COUNT_UPDATE";
    static volatile Runnable beiAenderung;

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("zaehler", Context.MODE_PRIVATE); }

    static int stand(Context c, String paket) { return sp(c).getInt(paket, 0); }

    @Override public void onReceive(Context c, Intent i) {
        String p = i.getStringExtra("badge_count_package_name");
        if (p == null || p.isEmpty()) return;
        int n = Math.max(0, i.getIntExtra("badge_count", 0));
        if (sp(c).getInt(p, 0) == n) return;
        sp(c).edit().putInt(p, n).apply();
        Runnable r = beiAenderung;
        if (r != null) r.run();
    }
}
