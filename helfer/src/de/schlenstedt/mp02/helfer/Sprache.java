package de.schlenstedt.mp02.helfer;

import android.content.res.Configuration;
import java.util.Locale;

/**
 * Systemsprache setzen (wie Androids Sprachauswahl, die auf dem MP02 schwarz auf schwarz erscheint).
 * Wichtig auch fuer Punkts Tastatur: sie schlaegt Woerter in der Systemsprache vor.
 * Braucht CHANGE_CONFIGURATION (Entwickler-Berechtigung, vergibt der Installer per pm grant).
 */
final class Sprache {
    static final String[] TAGS = {"de-DE", "en-GB"};

    static int aktuell() {
        String l = android.content.res.Resources.getSystem().getConfiguration().getLocales().get(0).getLanguage();
        return "de".equals(l) ? 0 : 1;
    }

    static boolean setze(int i) {
        try {
            Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
            Configuration c = (Configuration) am.getClass().getMethod("getConfiguration").invoke(am);
            c.setLocales(new android.os.LocaleList(Locale.forLanguageTag(TAGS[i])));
            c.getClass().getField("userSetLocale").setBoolean(c, true);
            am.getClass().getMethod("updatePersistentConfiguration", Configuration.class).invoke(am, c);
            return true;
        } catch (Throwable t) { return false; }
    }
}
