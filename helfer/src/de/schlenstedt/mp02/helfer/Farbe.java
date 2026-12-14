package de.schlenstedt.mp02.helfer;

import android.app.WallpaperManager;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import de.schlenstedt.mp02.ui.Punkt;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Farbschema fuer das ganze Telefon: Punkt-Gruen (wie ab Werk), Schwarz, oder Hell (Androids Farbumkehr).
 * Punkts Start- und Sperrbildschirm zeigen das Hintergrundbild; fuer Schwarz wird es durch ein schwarzes ersetzt,
 * das Original vorher gesichert und beim Zurueckstellen wieder eingesetzt. Unsere Apps lesen mp02_farbe.
 */
final class Farbe {
    // Namen der drei Modi: res/values*/strings.xml, Liste farbe_namen
    private static final String INV = "accessibility_display_inversion_enabled";

    static int modus(Context c) {
        ContentResolver r = c.getContentResolver();
        if (Settings.Secure.getInt(r, INV, 0) == 1) return 2;
        return Settings.Global.getInt(r, Punkt.FARBE, 0) == 1 ? 1 : 0;
    }

    /** Ein Thread fuer alle Hintergrundbild-Wechsel: schnelles Umschalten laeuft der Reihe nach, nie gleichzeitig. */
    private static final ExecutorService BILD = Executors.newSingleThreadExecutor();

    /** false, wenn die Berechtigung WRITE_SECURE_SETTINGS fehlt (frisch installiert, pm clear): dann bleibt alles, wie es ist. */
    static boolean setze(final Context c, final int m) {
        ContentResolver r = c.getContentResolver();
        int alt = Settings.Global.getInt(r, Punkt.FARBE, 0);
        try {
            Settings.Global.putInt(r, Punkt.FARBE, m == 0 ? 0 : 1);
            Settings.Secure.putInt(r, INV, m == 2 ? 1 : 0);
        } catch (SecurityException e) {
            try { Settings.Global.putInt(r, Punkt.FARBE, alt); } catch (Exception ignored) { }
            Punkt.farben(c);
            return false;
        }
        Punkt.farben(c);
        final Context a = c.getApplicationContext();
        BILD.execute(() -> hintergrund(a)); // liest den Modus erst beim Ausfuehren: es gilt immer der letzte Stand
        return true;
    }

    private static void hintergrund(Context c) {
        try {
            boolean schwarz = modus(c) != 0;
            WallpaperManager w = WallpaperManager.getInstance(c);
            File orig = new File(c.getFilesDir(), "hintergrund_punkt.png");
            if (schwarz) {
                if (!orig.exists()) {
                    Drawable d = w.getDrawable();
                    if (d instanceof BitmapDrawable) {
                        // erst vollstaendig in eine Zwischendatei, dann umbenennen: nie eine halb geschriebene Sicherung
                        File tmp = new File(c.getFilesDir(), "hintergrund_punkt.tmp");
                        try (FileOutputStream o = new FileOutputStream(tmp)) { ((BitmapDrawable) d).getBitmap().compress(Bitmap.CompressFormat.PNG, 100, o); }
                        if (!tmp.renameTo(orig)) tmp.delete();
                    }
                }
                Bitmap b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
                b.eraseColor(0xff000000);
                w.setBitmap(b);
            } else if (orig.exists()) {
                Bitmap b = BitmapFactory.decodeFile(orig.getPath());
                if (b != null) w.setBitmap(b); // unlesbar: Bild lieber stehen lassen als Punkts Hintergrund loeschen
            } else w.clear(); // keine Sicherung (Hintergrund kam von anderswo schwarz): Punkts eigenes Bild aus dem System

        } catch (Exception ignored) { }
    }
}
