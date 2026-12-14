#!/bin/bash
# Kalender-Zugang (Apple-ID + App-Passwort) am Mac eintippen und ans Telefon schicken.
# Doppelklick genügt. Nichts wird gespeichert oder protokolliert, nur in der Kalender-App auf dem Telefon.
cd "$(dirname "$0")"
export PATH="$PWD/tools:/opt/homebrew/bin:$PATH"
. ./gemeinsam.sh 2>/dev/null || . ./release/gemeinsam.sh
MP02_SPRACHE=${MP02_SPRACHE:-de}
echo "Kalender-Zugang ans Telefon schicken (Telefon per USB anschließen)."
echo "App-Passwort anlegen: appleid.apple.com › Anmelden und Sicherheit › App-spezifische Passwörter"
read -r -p "Apple-ID: " zu
read -r -s -p "App-Passwort (unsichtbar): " zp; echo
read -r -p "CalDAV-Adresse (Enter = iCloud): " zurl
if [ -n "$zu" ] && [ -n "$zp" ] && zugang_senden "$zu" "$zp" "$zurl"; then echo "ok – der Kalender gleicht jetzt ab."
else echo "Nicht angekommen. Ist das Telefon verbunden und die Kalender-App installiert?"; fi
unset zu zp zurl
read -r -p "Enter zum Schließen" _
