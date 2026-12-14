#!/bin/bash
# MP02 Rebirth – Einrichtungsassistent (macOS/Linux). Inoffiziell, nicht von Punkt.
# Fuehrt Schritt fuer Schritt durch alles; jeder Schritt fragt vorher. Abbrechen jederzeit mit Strg+C,
# erneut starten setzt fort (fertige Apps werden einfach erneut eingespielt).
# Meldungen auf Deutsch, wenn der Rechner auf Deutsch steht, sonst Englisch (tx in gemeinsam.sh).
set -uo pipefail
cd "$(dirname "$0")"
G=$'\e[38;5;114m'; D=$'\e[2m'; A=$'\e[0m'
schritt() { echo; echo "${G}● $1${A}"; }
. ./gemeinsam.sh   # App-Liste (apps.txt), Berechtigungen, Einstellungen, Sprache (tx) – dieselben wie einrichten.sh im Repo
frage() { read -r -p "  $1 $(tx "[j/n]" "[y/n]") " x; case "$x" in j|J|y|Y) return 0 ;; *) return 1 ;; esac; }
weiter() { read -r -p "${D}  $(tx "Enter = weiter" "Enter = continue") ${A}" _; }
stopp() { echo "  ✕ $1"; exit 1; }
PAUSE=${PAUSE:-120}

clear
if [ "$MP02_SPRACHE" = de ]; then cat <<'TXT'

   MP02 Rebirth – Einrichtung

   Dauer: etwa 45 Minuten. Das Telefon bleibt am Kabel, du musst es nicht bedienen,
   ausser wenn der Assistent darum bittet. Apps kommen einzeln mit Pausen aufs
   Telefon, damit der alte Akku keine Lastspitzen sieht.

TXT
else cat <<'TXT'

   MP02 Rebirth – Setup

   Takes about 45 minutes. The phone stays on the cable; you don't need to touch it
   unless the assistant asks. Apps go onto the phone one at a time with pauses,
   so the old battery sees no load peaks.

TXT
fi
weiter

schritt "1/8  $(tx "Werkzeug pruefen" "Checking tools")"
if ! command -v adb >/dev/null; then
  if command -v brew >/dev/null && frage "$(tx "adb fehlt. Jetzt mit Homebrew installieren?" "adb is missing. Install it now with Homebrew?")"; then brew install android-platform-tools || stopp "$(tx "Installation fehlgeschlagen" "Installation failed")"
  else stopp "$(tx "adb fehlt. Mac: brew install android-platform-tools · Linux: sudo apt install adb" "adb is missing. Mac: brew install android-platform-tools · Linux: sudo apt install adb")"; fi
fi
echo "  ok"

schritt "2/8  $(tx "Telefon verbinden" "Connect the phone")"
if [ "$MP02_SPRACHE" = de ]; then cat <<'TXT'
  Am MP02:  Einstellungen › Info › 7× „Build-Nummer“ → Entwickleroptionen an
            Einstellungen › System › Entwickleroptionen › „USB-Debugging“ an
  Kabel direkt an den Rechner. Auf dem Telefon „Zulassen“ bestaetigen.
  Mac: Fragt er, ob das Zubehoer verbunden werden darf → „Erlauben“.
TXT
else cat <<'TXT'
  On the MP02:  Settings › About › tap “Build number” 7× → developer options on
                Settings › System › Developer options › “USB debugging” on
  Cable straight into the computer. Confirm “Allow” on the phone.
  Mac: if it asks whether the accessory may connect → “Allow”.
TXT
fi
tx "  Warte auf das Telefon …" "  Waiting for the phone …"
adb wait-for-device
modell=$(adb shell getprop ro.product.model | tr -d '\r')
case "$modell" in *MP02*|*mp02*) echo "  ok: $modell" ;; *) stopp "$(tx "Gefunden: '$modell' – kein MP02." "Found: '$modell' – not an MP02.")" ;; esac
adb shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'

schritt "3/8  $(tx "Akku" "Battery")"
lvl=$(adb shell dumpsys battery | awk '/level/{print $2; exit}' | tr -d '\r')
tx "  Akku: ${lvl:-?} %" "  Battery: ${lvl:-?} %"
[ "${lvl:-0}" -lt 60 ] && stopp "$(tx "Bitte erst auf mindestens 60 % laden, dann neu starten." "Please charge to at least 60 % first, then start again.")"

schritt "4/8  $(tx "System-Reparaturen (optional, fuer Fortgeschrittene)" "System repairs (optional, for advanced users)")"
if [ -f system.img ] && [ -f lk2nd.img ]; then
  tx "  system.img gefunden. Voraussetzung: entsperrter Bootloader und eine eigene Sicherung." "  system.img found. Requires an unlocked bootloader and your own backup."
  if frage "$(tx "System jetzt aufspielen? (Telefon startet dabei neu)" "Flash the system now? (the phone restarts)")"; then
    adb reboot bootloader; sleep 8
    fastboot boot lk2nd.img; sleep 12
    fastboot flash system system.img || stopp "$(tx "Aufspielen fehlgeschlagen – eigene Sicherung genauso zurueckspielen." "Flashing failed – restore your own backup the same way.")"
    fastboot reboot
    tx "  Warte auf den Neustart …" "  Waiting for the restart …"; adb wait-for-device
    adb shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
  fi
else
  tx "  Uebersprungen (kein system.img neben dem Assistenten). Siehe ANLEITUNG-SYSTEM.md." "  Skipped (no system.img next to the assistant). See ANLEITUNG-SYSTEM.md."
fi

schritt "5/8  $(tx "Apps aufspielen (je ${PAUSE} s Pause)" "Installing apps (${PAUSE} s pause each)")"
up() { adb shell cat /proc/uptime 2>/dev/null | cut -d. -f1; }
while [ "$(up)" -lt 300 ] 2>/dev/null; do tx "  Telefon kommt nach dem Start zur Ruhe …" "  Phone is settling down after starting …"; sleep 30; done
# Reihenfolge: AnkiDroid (Voraussetzung fuer Anki), dann die Apps wie in apps.txt; was im Paket fehlt, wird uebersprungen
dateien=""
for f in apps/0_*.apk; do [ -f "$f" ] && dateien="$dateien $f"; done
for a in $(namen); do [ -f "apps/$a.apk" ] && dateien="$dateien apps/$a.apk"; done
alte_entfernen
# Probe: Laesst das Telefon eigene Apps zu? Die kleinste App zuerst (Punkts Firmware sperrt „adb install“).
probe=$(ls -S $dateien 2>/dev/null | tail -1)
if [ -n "$probe" ]; then
  tx "  Probe: $(basename "$probe" .apk) …" "  Test install: $(basename "$probe" .apk) …"
  sperre_pruefen "$probe"
  case $? in
    1) echo; stopp "$(tx "Abbruch: erst das Telefon entsperren (Anleitung oben), dann den Assistenten erneut starten." "Stopped: unlock the phone first (guide above), then start the assistant again.")" ;;
    2) echo "$SPERRE_AUSGABE" | tail -1 | sed 's/^/  /' ;;
  esac
fi
for f in $dateien; do
  n=$(basename "$f" .apk); vor=$(up)
  printf "  %-12s " "$n"; aus=$(adb install -r "$f" 2>&1 </dev/null); echo "$aus" | tail -1
  case "$aus" in *INSTALL_FAILED_NOT_SUPPORT*) stopp "$(tx "Installationssperre aktiv. Anleitung: $ENTSPERREN_URL" "Install gate active. Guide: $ENTSPERREN_URL")" ;; esac
  sleep "$PAUSE"
  nach=$(up); { [ -z "$nach" ] || [ "$nach" -lt "$vor" ]; } && stopp "$(tx "Telefon ist neu gestartet. 5 Minuten warten und den Assistenten erneut starten." "The phone restarted. Wait 5 minutes and start the assistant again.")"
done

schritt "6/8  $(tx "Berechtigungen" "Permissions")"
rechte_vergeben
echo "  ok"

schritt "7/8  $(tx "Einstellungen" "Settings")"
einstellungen_setzen
echo "  ok"

schritt "8/8  $(tx "Neue Startseite, Telefon und Nachrichten als Standard" "New home screen, phone and messages as default")"
if frage "$(tx "Startbildschirm, Telefon und Nachrichten von MP02 Rebirth verwenden?" "Use the MP02 Rebirth home screen, phone and messages?")"; then
  standard_setzen
  if frage "$(tx "Punkts alte Apps (Startbildschirm, Telefon, SMS, Kontakte, Uhr, Notizen, Kalender) ausblenden? Rueckgaengig mit deinstallieren.sh" "Hide Punkt's old apps (home screen, phone, SMS, contacts, clock, notes, calendar)? Undo with deinstallieren.sh")"; then
    punkt_ausblenden
  fi
fi

schritt "$(tx "Zugaenge eingeben (optional)" "Enter accounts (optional)")"
# Apple-ID und App-Passwort hier am Rechner tippen statt auf der Zifferntastatur. Das Passwort bleibt unsichtbar,
# nichts wird gespeichert ausser in der Kalender-App auf dem Telefon (siehe zugang_senden in gemeinsam.sh).
if adb shell pm list packages "$P.kalender" </dev/null | tr -d '\r' | grep -q "package:$P.kalender\$" \
   && frage "$(tx "Kalender-Zugang (iCloud) jetzt hier eingeben?" "Enter the calendar account (iCloud) here now?")"; then
  tx "  App-Passwort anlegen: appleid.apple.com › Anmelden und Sicherheit › App-spezifische Passwoerter" \
     "  Create an app password: appleid.apple.com › Sign-In and Security › App-Specific Passwords"
  read -r -p "  Apple-ID: " zu
  read -r -s -p "  $(tx "App-Passwort (unsichtbar)" "App password (hidden)"): " zp; echo
  read -r -p "  $(tx "CalDAV-Adresse (Enter = iCloud)" "CalDAV address (Enter = iCloud)"): " zurl
  if [ -n "$zu" ] && [ -n "$zp" ]; then
    if zugang_senden "$zu" "$zp" "$zurl"; then tx "  ok: Kalender gleicht jetzt ab" "  ok: calendar is syncing now"
    else tx "  ✕ nicht angekommen – spaeter am Telefon: Kalender › Anmeldung" "  ✕ did not arrive – later on the phone: Calendar › sign-in"; fi
  else tx "  uebersprungen" "  skipped"; fi
  unset zu zp zurl
fi

echo; echo "${G}  $(tx "Fertig." "Done.")${A}"
if [ "$MP02_SPRACHE" = de ]; then cat <<'TXT'
  Jetzt am Telefon: Die Ersteinrichtung folgt automatisch (Uhrzeit, WLAN, Zuhause,
  Kalender, Kurzwahl …). Spaeter jederzeit: Menue › Ersteinrichtung.
  Tipp: Helfer › Tastenhilfe einschalten, solange du die Tasten lernst.
  Sicherheit: Wenn alles laeuft, USB-Debugging wieder ausschalten.
  Rueckgaengig: deinstallieren.sh
TXT
else cat <<'TXT'
  Now on the phone: first-time setup follows automatically (time, Wi-Fi, home,
  calendar, speed dial …). Later any time: menu › First-time setup.
  Tip: turn on Helper › Key help while you learn the keys.
  Security: once everything works, turn USB debugging off again.
  Undo: deinstallieren.sh
TXT
fi
