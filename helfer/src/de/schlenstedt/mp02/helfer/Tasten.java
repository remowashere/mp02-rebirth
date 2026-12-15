package de.schlenstedt.mp02.helfer;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Systemweite Helfer ohne eigene Rechenarbeit: Android ruft den Dienst nur bei Tastendruck, Fensterwechsel
 * und Akku-Aenderungen auf. Der Dienst sieht jetzt immer alle Tasten, fasst aber nur die Nachrichten-Taste
 * (F1 -> Chat, systemweit, kurz wie lang) und im Anruf die Annehmen-/Lautstaerketasten an; alle anderen Tasten
 * reicht er unveraendert an die Vordergrund-App durch.
 * Telefonieren: Bildschirm aus am Ohr, an beim Herunternehmen (Bewegungssensor, nur waehrend des Gespraechs).
 * Laden: bei 80 % einmal kurz vibrieren und Hinweis zeigen, damit der Akku geschont wird.
 */
public class Tasten extends AccessibilityService {
    private static final long HOLD_MS = 500;
    private static final int LIMIT = 80;
    private long downAt;
    private boolean done, told;

    private final BroadcastReceiver akku = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            boolean plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (!plugged) { if (told) nm.cancel(2); told = false; return; }
            if (!Einstellungen.get(c, Einstellungen.LADEN)) return;
            if (level >= LIMIT && !told) {
                told = true;
                if (nm.getNotificationChannel("laden") == null)
                    nm.createNotificationChannel(new NotificationChannel("laden", c.getString(R.string.channel_charging), NotificationManager.IMPORTANCE_DEFAULT));
                nm.notify(2, new Notification.Builder(c, "laden")
                    .setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle(c.getString(R.string.charged_percent, LIMIT))
                    .setContentText(c.getString(R.string.unplug_now))
                    .setAutoCancel(true).build());
                Ruhe.buzz(c, new long[]{0, 120, 120, 120});
            }
        }
    };

    private final BroadcastReceiver an = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { Hell.auto(c); if (Warm.modus(c) == 2) Warm.auto(c); Sensorruhe.apply(c); filtern(); } // Sensorruhe auch hier: nach Neuinstallation fehlte beim ersten Start noch die Berechtigung; filtern(): Schloss-Zustand nach dem Aufwachen neu bewerten
    };

    private Ohr ohr;
    private Annehmen heben;
    private volatile boolean ringing, offhook;
    /**
     * Ist unsere eigene Telefon-App die Standard-App, bedient sie Annehmen-Taste (kurz/lang) und hoch/runter im Gespraech
     * selbst – dann faengt der Helfer diese Tasten nicht ab (sonst kaeme die Auswahl im Gespraech nie an die Pfeiltasten,
     * und der Lautsprecher wuerde an Telecom vorbei geschaltet). Wird nur beim Wechsel des Anrufzustands geprueft.
     */
    private volatile boolean eigenesTelefon;
    private boolean eigenesTelefon() {
        try {
            android.telecom.TelecomManager t = (android.telecom.TelecomManager) getSystemService(TELECOM_SERVICE);
            return t != null && "de.schlenstedt.mp02.telefon".equals(t.getDefaultDialerPackage());
        } catch (Exception e) { return false; }
    }
    private boolean callHeld; // Annehmen-Taste bis zum Loslassen beim Helfer lassen (sonst schaltet Punkts lange Taste den Lautsprecher wieder um)
    private android.app.KeyguardManager keyguard;
    private boolean gesperrt() { return keyguard != null && keyguard.isKeyguardLocked(); } // Schloss aktiv: Tasten dem Keyguard lassen
    private final android.telephony.PhoneStateListener anruf = new android.telephony.PhoneStateListener() {
        @Override public void onCallStateChanged(int state, String nr) {
            ringing = state == android.telephony.TelephonyManager.CALL_STATE_RINGING;
            offhook = state == android.telephony.TelephonyManager.CALL_STATE_OFFHOOK;
            if (ringing || offhook) eigenesTelefon = eigenesTelefon();
            if (ringing) heben.klingelt(); else heben.aus();
            if (state == android.telephony.TelephonyManager.CALL_STATE_OFFHOOK && Einstellungen.get(Tasten.this, Einstellungen.OHR)) ohr.start(); else ohr.stop();
            filtern();
        }
    };

    @Override protected void onServiceConnected() {
        Uhrzeit.start(this);
        registerReceiver(akku, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        registerReceiver(an, new IntentFilter(Intent.ACTION_SCREEN_ON));
        ohr = new Ohr(this);
        heben = new Annehmen(this);
        Vorwecker.plan(this);
        Sensorruhe.apply(this);
        keyguard = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        try { ((android.telephony.TelephonyManager) getSystemService(TELEPHONY_SERVICE)).listen(anruf, android.telephony.PhoneStateListener.LISTEN_CALL_STATE); } catch (Exception ignored) { }
        filtern();
    }

    /**
     * Der Helfer filtert Tasten, solange das Telefon entsperrt ist (um F1 -> Chat abzufangen) oder waehrend eines
     * Anrufs (Annehmen-Taste). Am gesperrten Schloss filtert er NICHT: so bekommt der Keyguard jeden Druck selbst
     * (kein verschlucktes erstes Zeichen bei der PIN) und die Nachrichten-Taste startet Chat nicht hinter dem Schloss.
     */
    private boolean filtert = true;
    private void filtern() {
        boolean soll = ringing || offhook || callHeld || !gesperrt(); // entsperrt: F1 abfangen; gesperrt (ohne Anruf): Tasten dem Keyguard lassen
        if (soll == filtert) return;
        android.accessibilityservice.AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        if (soll) info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        else info.flags &= ~android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        setServiceInfo(info);
        filtert = soll;
    }

    @Override public void onDestroy() {
        try { unregisterReceiver(akku); } catch (Exception ignored) { }
        try { unregisterReceiver(an); } catch (Exception ignored) { }
        try { ((android.telephony.TelephonyManager) getSystemService(TELEPHONY_SERVICE)).listen(anruf, android.telephony.PhoneStateListener.LISTEN_NONE); } catch (Exception ignored) { }
        if (ohr != null) ohr.stop();
        if (heben != null) heben.aus(); // Bewegungssensor nicht weiterlaufen lassen
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) filtern();
    }

    @Override public void onInterrupt() { }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        if (ohr != null && ohr.atEar()) { ohr.off(); return true; } // Wange am Ohr: Taste schlucken, Bildschirm gleich wieder aus
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_F1) { // Nachrichten-Taste systemweit -> Chat (kurz wie lang gleich)
            if (gesperrt()) return false; // am Schloss nichts tun: Taste dem Keyguard lassen, Chat nicht hinter das Schloss starten
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) oeffneChat();
            return true; // alle F1-Aktionen (Wiederholung, Loslassen) schlucken
        }
        if (eigenesTelefon && !callHeld) return false; // eigene Telefon-App: Tasten gehoeren ihr
        if (k == KeyEvent.KEYCODE_CALL && (ringing || callHeld)) return annehmTaste(e); // Annehmen-Taste: kurz = annehmen, lang = laut annehmen
        if (offhook && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) && Einstellungen.get(this, Einstellungen.LAUT_PFEILE)) {
            // Im Gespraech: hoch/runter = Gespraechslautstaerke direkt (Punkt: erst zweimal hoch)
            if (e.getAction() == KeyEvent.ACTION_DOWN)
                ((AudioManager) getSystemService(AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_VOICE_CALL,
                    k == KeyEvent.KEYCODE_DPAD_UP ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
            return true;
        }
        return false;
    }

    /** Nachrichten-Taste (F1): die Chat-App in den Vordergrund holen. Vom Dienst aus braucht es NEW_TASK. */
    private void oeffneChat() {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN)
                .setClassName("de.schlenstedt.mp02.chat", "de.schlenstedt.mp02.chat.MainActivity")
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (Exception ignored) { }
    }

    /** Beim Klingeln gehoert die Annehmen-Taste dem Helfer: lang = annehmen mit Lautsprecher, kurz (beim Loslassen) = normal annehmen. */
    private boolean annehmTaste(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) { downAt = e.getEventTime(); done = false; callHeld = true; return true; }
            if (!done && e.getEventTime() - downAt >= HOLD_MS) { done = true; heben.aus(); heben.annehmen(true); }
            return true;
        }
        callHeld = false;
        if (!done && ringing) { done = true; heben.aus(); heben.annehmen(false); }
        return true;
    }
}
