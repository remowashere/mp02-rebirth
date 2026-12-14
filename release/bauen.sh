#!/bin/bash
# Baut release/dist/mp02-rebirth-<version>.zip: nur eigene Apps und Skripte, nichts von Punkt.
# Welche Apps hineinkommen, steht in apps.txt (Umfang „release“); Listen und Frage (Claude) fehlen bewusst:
# sie brauchen einen eigenen Server.
# Optional (liegen nicht im Repo, werden nur beigelegt, wenn vorhanden):
#   ANKIDROID_APK=<pfad>  AnkiDroid (GPL-3, https://github.com/ankidroid/Anki-Android), Voraussetzung fuer die App „Anki“
#   LK2ND=<pfad>          lk2nd-Abbild fuer das MP02 (https://github.com/msm8916-mainline/lk2nd), nur fuer Stufe 2
set -e
cd "$(dirname "$0")/.."
M=$(pwd); LISTE="$M/apps.txt"; . release/gemeinsam.sh
V=${1:-0.1}
D=release/dist/mp02-rebirth-$V; rm -rf "$D"; mkdir -p "$D/apps"
for a in $(namen release); do
  baue "$a" "$M" >/dev/null
  cp "$(apk "$a" "$M")" "$D/apps/$a.apk"
done
if [ -n "${ANKIDROID_APK:-}" ]; then cp "$ANKIDROID_APK" "$D/apps/0_ankidroid.apk"   # AnkiDroid (GPL-3), Voraussetzung fuer Anki
else echo "Hinweis: ANKIDROID_APK nicht gesetzt – Paket ohne AnkiDroid (die App „Anki“ braucht es)."; fi
if [ -n "${TT9_APK:-}" ]; then cp "$TT9_APK" "$D/apps/0_tt9.apk"   # Traditional T9 (Apache-2.0), Tastatur
else echo "Hinweis: TT9_APK nicht gesetzt – Paket ohne TT9 (dann Punkts eigene Tastatur)."; fi
# apps.txt im Paket: nur die Apps, die drin sind (der Assistent und deinstallieren.sh lesen sie)
awk '/^[[:space:]]*#/ || NF<5 || $5=="release"' apps.txt > "$D/apps.txt"
cp release/installer.sh release/deinstallieren.sh release/gemeinsam.sh release/ANLEITUNG-SYSTEM.md ANLEITUNG.md "$D/"
cp "release/MP02 einrichten.command" "release/Zugang eingeben.command" "$D/"
if [ -n "${LK2ND:-}" ]; then cp "$LK2ND" "$D/lk2nd.img"; fi
# Selbstpruefung: jede App der Liste liegt im Paket
for a in $(namen release); do [ -s "$D/apps/$a.apk" ] || { echo "FEHLT im Paket: $a"; exit 1; }; done
cp release/LIESMICH.txt release/README.txt release/LICENSES.txt "$D/"
# adb/fastboot (Apache-2.0, siehe LICENSES.txt) beilegen, damit der Assistent ohne Homebrew auskommt
for w in adb fastboot; do if [ -x /opt/homebrew/bin/$w ]; then mkdir -p "$D/tools"; cp -L /opt/homebrew/bin/$w "$D/tools/"; fi; done
if [ -L /opt/homebrew/bin/adb ]; then N="$(dirname "$(readlink /opt/homebrew/bin/adb)")/NOTICE.txt"; if [ -f "$N" ]; then cp "$N" "$D/tools/NOTICE-platform-tools.txt"; fi; fi
# Fenster-Assistent fuer macOS; Quelltext vorher nach UTF-16 mit BOM, damit osacompile die Umlaute sicher liest
if command -v osacompile >/dev/null; then
  iconv -f UTF-8 -t UTF-16 release/Assistent.applescript > release/dist/Assistent-utf16.applescript
  osacompile -o "$D/MP02 einrichten.app" release/dist/Assistent-utf16.applescript
else echo "Hinweis: osacompile fehlt (kein Mac) – Paket ohne Fenster-Assistent."; fi
(cd release/dist && rm -f mp02-rebirth-$V.zip && zip -qr mp02-rebirth-$V.zip mp02-rebirth-$V && shasum -a 256 mp02-rebirth-$V.zip > mp02-rebirth-$V.zip.sha256)
echo "OK release/dist/mp02-rebirth-$V.zip"
# Website-Paket: aktuelles Release neben die Seite legen (site/download/mp02-rebirth.zip) und alles als ZIP zum Hochladen
mkdir -p site/download && cp release/dist/mp02-rebirth-$V.zip site/download/mp02-rebirth.zip
(rm -f release/dist/mp02-website.zip && zip -qr release/dist/mp02-website.zip site)
echo "OK release/dist/mp02-website.zip (Ordner site/ auf den Server laden)"
