#!/bin/bash
# Gemeinsames fuer alle Skripte (im Repo und im Release-Paket): App-Liste lesen, Berechtigungen, Einstellungen,
# Standard-Apps. Eine Stelle, damit einrichten.sh und der Einrichtungsassistent nie auseinanderlaufen.
# Einbinden:  . "<Ordner>/gemeinsam.sh"   – vorher LISTE auf apps.txt setzen (sonst: neben diesem Skript bzw. eine Ebene hoeher).
# Laeuft mit dem bash 3.2 von macOS (keine Felder mit Namen, kein mapfile).

P=de.schlenstedt.mp02

# Sprache der Meldungen: Deutsch, wenn der Rechner auf Deutsch steht (Mac: AppleLocale, sonst $LANG), sonst Englisch.
# Von aussen festlegbar: MP02_SPRACHE=de oder MP02_SPRACHE=en
if [ -z "${MP02_SPRACHE:-}" ]; then
  _loc=""
  command -v defaults >/dev/null 2>&1 && _loc=$(defaults read -g AppleLocale 2>/dev/null)
  [ -z "$_loc" ] && _loc="${LC_ALL:-${LC_MESSAGES:-${LANG:-}}}"
  case "$_loc" in de*|DE*) MP02_SPRACHE=de ;; *) MP02_SPRACHE=en ;; esac
fi
# tx "deutsch" "english": gibt den Text in der Sprache des Rechners aus
tx() { if [ "$MP02_SPRACHE" = de ]; then printf '%s\n' "$1"; else printf '%s\n' "$2"; fi; }
_hier="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [ -z "${LISTE:-}" ]; then
  if [ -f "$_hier/apps.txt" ]; then LISTE="$_hier/apps.txt"; else LISTE="$_hier/../apps.txt"; fi
fi
[ -f "$LISTE" ] || { tx "apps.txt fehlt ($LISTE)" "apps.txt missing ($LISTE)"; exit 1; }

# Punkts Apps, die unsere ersetzen (ausblenden beim Einrichten, einschalten beim Entfernen)
PUNKT_APPS="com.android.launcher3 com.android.dialer com.android.mms com.android.contacts com.android.deskclock com.android.simnote ch.punkt.mp02.calendar"

# Fruehere eigene Apps, die in einer anderen aufgegangen sind (Abfahrten -> Karten): beim Aufspielen entfernen
ALTE_APPS="$P.abfahrten"
alte_entfernen() { local a; for a in $ALTE_APPS; do adb uninstall "$a" </dev/null >/dev/null 2>&1; done; }

# Ordnernamen aller Apps; mit Argument nur die dieses Umfangs (release | privat)
namen() { awk -v u="${1:-}" '!/^[[:space:]]*#/ && NF>=5 && (u=="" || $5==u) {print $1}' "$LISTE"; }
# feld <Ordner> <Spalte 2..5>: Paket, Bau, APK, Umfang
feld() { awk -v a="$1" -v n="$2" '!/^[[:space:]]*#/ && NF>=5 && $1==a {print $n; exit}' "$LISTE"; }
paket() { feld "$1" 2; }
# apk <Ordner> <Repo-Wurzel>: Pfad der gebauten APK
apk() { echo "$2/$1/build/$(feld "$1" 4)"; }
# baue <Ordner> <Repo-Wurzel>
baue() { local b; b=$(feld "$1" 3); if [ "$b" = "-" ]; then (cd "$2/$1" && bash build.sh); else (cd "$2/$1" && bash build.sh "$b"); fi; }

# Alle Berechtigungen und Sonderrechte. Darf beliebig oft laufen.
rechte_vergeben() {
  local pkg perm p
  # 1. Alles, was die Apps selbst im Manifest anfordern (Laufzeit- und Entwickler-Berechtigungen wie WRITE_SECURE_SETTINGS,
  #    DUMP; alles andere lehnt pm grant ab – das ist in Ordnung und bleibt still).
  for pkg in $(adb shell pm list packages "$P" </dev/null | tr -d '\r' | sed 's/package://'); do
    for perm in $(adb shell dumpsys package "$pkg" </dev/null | tr -d '\r' | awk '/requested permissions:/{f=1;next} /install permissions:|runtime permissions:|User 0:/{f=0} f{print $1}' | tr -d ':'); do
      adb shell pm grant "$pkg" "$perm" </dev/null >/dev/null 2>&1
    done
  done
  # 2. Nicht stoeren: Helfer (Ruhemodus), Start (Lautlos ganz still), Wecker (Schlafenszeit)
  for p in helfer start wecker; do adb shell cmd notification allow_dnd "$P.$p" </dev/null >/dev/null 2>&1; done
  # 3. Helfer: Helligkeit/Bildschirmzeit schreiben, Tastendienst (Annehmen-Taste, Ohr-Erkennung)
  adb shell appops set "$P.helfer" WRITE_SETTINGS allow </dev/null >/dev/null 2>&1
  adb shell settings put secure enabled_accessibility_services "$P.helfer/.Tasten" </dev/null
  adb shell settings put secure accessibility_enabled 1 </dev/null
  # 4. Gemeinsame Ordner: Klangraeume (Fokus), MP02 (Wetter/Termine/Ort fuer „Guten Morgen“ und die Karten-Apps), Notizen
  adb shell mkdir -p /sdcard/Klangraeume /sdcard/MP02 /sdcard/Notizen </dev/null >/dev/null 2>&1
}

# Akku und Bedienung. Darf beliebig oft laufen.
einstellungen_setzen() {
  s() { adb shell settings put "$@" </dev/null; }
  s system vibrate_when_ringing 1            # Lautlos = Vibration, Klingeln vibriert mit
  s global low_power_trigger_level 20        # Stromsparen ab 20 %
  s system accelerometer_rotation 0
  s secure location_providers_allowed +gps   # GPS an: nur Karten und Wetter fragen ihn ab, und nur auf Knopfdruck
  s system screen_off_timeout 30000
  # Tastatur: TT9 (aus dem Paket), sonst Punkts eigene; # wechselt deutsch / 123 / abc (Mehrfachdruck)
  local ime=io.github.sspanak.tt9/.ime.TraditionalT9
  adb shell pm list packages io.github.sspanak.tt9 </dev/null | grep -q tt9 || { ime=com.iqqijni.dv12key/.keyboard_service.view.HDKeyboardService; adb shell pm enable com.iqqijni.dv12key </dev/null >/dev/null 2>&1; }
  adb shell ime enable $ime </dev/null >/dev/null 2>&1; adb shell ime set $ime </dev/null >/dev/null 2>&1
  s system status_bar_show_battery_percent 1
  s global animator_duration_scale 0.4       # Menues gleiten schneller
  s global window_animation_scale 0.5
  s global transition_animation_scale 0.5
  # Qualcomm-Sicherheitsoberflaeche (ohne Fingerabdruck unnoetig) versucht jede Sekunde eine Verbindung
  adb shell pm disable-user --user 0 com.qualcomm.qti.services.secureui </dev/null >/dev/null 2>&1
}

# Anleitung zum Entsperren (Bootloader, lk2nd, Installationssperre in services.jar) – von remowashere, MIT
ENTSPERREN_URL="https://github.com/remowashere/punkt-mp02-gen1-unlock"

# Punkts Firmware (ro.build.type=user) verweigert „adb install“ mit INSTALL_FAILED_NOT_SUPPORT – eine Sperre in
# PackageManagerShellCommand.isAllowed() (services.jar). Probe mit einer kleinen App, bevor alle anderen folgen.
# sperre_pruefen <apk>: 0 = Installieren geht, 1 = gesperrt (Meldung ausgegeben), 2 = anderer Fehler (Ausgabe in SPERRE_AUSGABE)
sperre_pruefen() {
  SPERRE_AUSGABE=$(adb install -r "$1" </dev/null 2>&1)
  case "$SPERRE_AUSGABE" in
    *INSTALL_FAILED_NOT_SUPPORT*)
      tx "Dieses MP02 laesst noch keine eigenen Apps zu (INSTALL_FAILED_NOT_SUPPORT)." \
         "This MP02 does not accept your own apps yet (INSTALL_FAILED_NOT_SUPPORT)."
      tx "Punkts Firmware sperrt „adb install“. Zuerst entsperren: Bootloader, lk2nd und die Installationssperre in services.jar." \
         "Punkt's firmware blocks “adb install”. Unlock first: bootloader, lk2nd and the install gate in services.jar."
      tx "Anleitung (von remowashere): $ENTSPERREN_URL" "Guide (by remowashere): $ENTSPERREN_URL"
      return 1 ;;
    *Success*) return 0 ;;
    *) return 2 ;;
  esac
}

# Eigener Startbildschirm, Telefon und Nachrichten als Standard – nur was installiert ist.
# Startbildschirm: eingeschaltet lassen, als Standard setzen, pruefen (einmal wiederholen), dann die Home-Taste druecken,
# damit keine Auswahl „Welche App?“ stehen bleibt.
startseite_setzen() {
  local n
  adb shell pm enable "$P.start" </dev/null >/dev/null 2>&1
  for n in 1 2; do
    adb shell cmd package set-home-activity --user 0 "$P.start/.Start" </dev/null >/dev/null 2>&1 \
      || adb shell cmd package set-home-activity "$P.start/.Start" </dev/null >/dev/null 2>&1
    adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME </dev/null 2>/dev/null \
      | tr -d '\r' | grep -q "$P.start/" && break
    sleep 2
  done
  adb shell input keyevent KEYCODE_HOME </dev/null >/dev/null 2>&1
}

standard_setzen() {
  local da; da=$(adb shell pm list packages "$P" </dev/null | tr -d '\r')
  case "$da" in *"$P.start"*) startseite_setzen ;; esac
  case "$da" in *"$P.telefon"*) adb shell cmd telecom set-default-dialer "$P.telefon" </dev/null >/dev/null 2>&1 ;; esac
  case "$da" in *"$P.nachrichten"*)
    adb shell settings put secure sms_default_application "$P.nachrichten" </dev/null
    # Als Standard-SMS-App muss sie in die SMS-Datenbank schreiben duerfen (sonst gehen empfangene SMS verloren)
    adb shell appops set "$P.nachrichten" WRITE_SMS allow </dev/null >/dev/null 2>&1 ;;
  esac
}

# Punkts ersetzte Apps ausblenden – jeweils nur, wenn unser Ersatz wirklich installiert ist (sonst stuende man ohne da).
punkt_ausblenden() {
  local da paar o e; da=$(adb shell pm list packages "$P" </dev/null | tr -d '\r')
  for paar in com.android.launcher3:start com.android.dialer:telefon com.android.mms:nachrichten com.android.contacts:kontakte \
              com.android.deskclock:wecker com.android.simnote:notizen ch.punkt.mp02.calendar:kalender; do
    o=${paar%%:*}; e=${paar##*:}
    case "$da" in *"package:$P.$e"*) adb shell pm disable-user --user 0 "$o" </dev/null >/dev/null 2>&1 && tx "  ausgeblendet: $o" "  hidden: $o" ;;
      *) tx "  bleibt: $o (unser $e ist nicht installiert)" "  kept: $o (our $e is not installed)" ;; esac
  done
}

punkt_einschalten() {
  local o
  for o in $PUNKT_APPS com.qualcomm.qti.services.secureui; do adb shell pm enable "$o" </dev/null >/dev/null 2>&1; done
}

# Zugaenge vom Rechner (Schritt „Zugaenge eingeben“): Apple-ID und App-Passwort fuer den Kalender, optional eine eigene
# CalDAV-Adresse (nur https). Geht per Broadcast an den Empfaenger Zugang der Kalender-App, den nur die adb-Shell
# erreicht (Berechtigung DUMP). Die Werte stehen nur im Speicher: nichts wird auf dem Rechner oder dem Telefon in eine
# Datei geschrieben oder protokolliert. Der Befehl geht ueber die Standardeingabe an die Telefon-Shell (nicht als
# adb-Argument) und jeder Wert ist in einfache Anfuehrungszeichen gesetzt, damit kein Zeichen als Befehl wirkt.
sq() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"; }
zugang_senden() {
  local c
  c="am broadcast -n $P.kalender/ch.punkt.mp02.calendar.Zugang --es user $(sq "$1") --es pass $(sq "$2")"
  [ -n "${3:-}" ] && c="$c --es url $(sq "$3")"
  printf '%s\n' "$c" | adb shell sh 2>/dev/null | tr -d '\r' | grep -q 'result=1'
}
