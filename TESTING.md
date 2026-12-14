# MP02 Rebirth – Prüfliste am Gerät (TESTING)

Diese Liste ist die Grundlage für Gerätetests. Bitte beim Melden (Issue-Vorlage „Gerätetest“) die
**Überschrift der App und den Wortlaut des Prüfpunkts** angeben, dazu Firmware-Version und Akkustand.

Stand der Vorschau: **Start, Telefon, Kontakte, Nachrichten, Wecker (mit Schlafenszeit, Guten Morgen), Notizen
und die Klangräume in Fokus sind nur übersetzt, nie auf einem MP02 gelaufen.** Die älteren Apps (Hören,
Wetter, Kalender, Karten (Karte und Abfahrten liefen getrennt; zusammengelegt noch nicht am Gerät), Fokus-Timer, Diktat, Listen, Codes, Tickets, Anki, Frage, Helfer) liefen bereits am Gerät,
aber nicht mit allen späteren Änderungen. Reihenfolge unten = Reihenfolge des Risikos. Erst mit Punkts Apps daneben
testen (Einrichtungsassistent ohne „Standard-Apps“ bzw. `bash einrichten.sh`), Standard-Apps erst setzen, wenn Telefon
und Nachrichten bestanden haben (`STANDARD=1 bash einrichten.sh` bzw. Schritt 8 im Assistenten).

**Vorher:** Akku über 60 %, Telefon am Kabel. Rückweg jederzeit: `release/deinstallieren.sh` bzw. „Alles rückgängig
machen“ im Assistenten.

## Zuerst (ohne das ist das Telefon kein Telefon)
### Telefon
- [ ] Als Standard setzen (Anrufliste › „Als Telefon-App festlegen“ oder Einrichtung) – erscheint danach bei Anruf **unser** Gesprächsbildschirm?
- [ ] Eingehender Anruf bei ausgeschaltetem, gesperrtem Bildschirm: Bildschirm geht an, es klingelt, Annehmen-Taste nimmt an, Zurück lehnt ab
- [ ] Ausgehend aus Wählfeld, Anrufliste (Annehmen-Taste), Kontakte, Startbildschirm-Kurzwahl – **kommt nirgends „Aktion durchführen mit …“?**
- [ ] Im Gespräch: hoch/runter Lautstärke, Punkt öffnet Auswahl, Lautsprecher, Stumm (* lang), Halten/Fortsetzen, Ziffern = Tastentöne (Mailbox-Menü)
- [ ] Annehmen-Taste lang beim Klingeln = annehmen auf Lautsprecher (mit und ohne Helfer)
- [ ] Während des Gesprächs Start-Taste, dann am Startbildschirm Zurück oder Annehmen-Taste: zurück im Gespräch (nicht in der Anrufliste)
- [ ] Zweiter Anruf während des ersten (Anklopfen): Wechseln, Auflegen des richtigen Anrufs
- [ ] Verpasster Anruf: Zähler am Startbildschirm, verschwindet nach dem Öffnen der Anrufliste
- [ ] Notruf: 112 im Wählfeld eingeben – „Anrufen“ wird angeboten. **Nicht wirklich anrufen** (Notrufe nie zum Testen auslösen).
- [ ] Helfer: Bildschirm am Ohr (Vorhang) funktioniert auch mit unserem Gesprächsbildschirm
### Nachrichten
- [ ] Als Standard setzen; SMS empfangen bei geschlossenem App-Prozess (nach Neustart): gespeichert, **ein** Ton, Zähler am Startbildschirm
- [ ] SMS senden: „Wird gesendet …“ wird zu gesendet; im Flugmodus „Nachricht nicht gesendet“ und „Erneut versuchen“
- [ ] Lange SMS (> 160 Zeichen, Umlaute) kommt als eine Nachricht an
- [ ] Schreibfeld mit TT9: Punkt sendet (oder bestätigt TT9 ein Wort?), hoch/runter zeilenweise, runter am Ende = Menü, Zurück = Entwurf (D in der Liste)
- [ ] „Empfänger bearbeiten“: Text zieht mit; Abbrechen lässt ihn als Entwurf beim alten Empfänger
- [ ] Aus Kontakte (#) und Telefon („Nachricht senden“) öffnet sich unser Schreibfeld mit der Nummer
- [ ] MMS/Gruppennachricht: es erscheint nur der Hinweis „MMS empfangen“ (bewusst)
### Start
- [ ] Als Startbildschirm setzen; Start-Taste aus jeder App führt zur Uhr; nach Neustart erscheint unserer
- [ ] Uhr springt zur vollen Minute um (auch nach 10 min Bildschirm aus und wieder an sofort richtig)
- [ ] Menü: alle 18 Einträge öffnen die richtige App; nicht installierte fehlen einfach
- [ ] Statusmenü (hoch): Lautlos, Flugmodus, Bluetooth, Wi-Fi schalten wirklich (Flugmodus/Tethering öffnen sonst die Einstellungen)
- [ ] Ziffer → Wählfeld mit dieser Ziffer; 0 lang → +; 1 lang → Mailbox; 2–9 lang → Kurzwahl aus Kontakte
- [ ] Benachrichtigungen (runter): verpasste Anrufe, neue SMS, nächster Wecker – Punkt öffnet die richtige App
- [ ] Beim ersten Start höchstens **eine** Rechte-Abfrage, danach nie wieder

## Dann
### Wecker
- [ ] **Wecker bei ausgeschaltetem Bildschirm nach > 1 h Ruhe (Doze):** klingelt pünktlich, Bildschirm geht an, auch gesperrt
- [ ] Anschwellen (30 s), Vibration, Schlummern 9 min (höchstens 3×, dann nur noch „Stopp“), 0/Zurück = sofort aus
- [ ] Start-Taste während des Klingelns = schlummert (bzw. aus, wenn Schlummern aus ist) – klingelt nicht unsichtbar weiter
- [ ] Vorwecken: leiser Gong 5 min und 2,5 min vorher; im Lautlos-Modus nur kurzes Brummen
- [ ] Neustart mit gestelltem Wecker: klingelt trotzdem; einmaliger Wecker ist danach aus
- [ ] Timer läuft bei ausgeschaltetem Bildschirm ab und klingelt; „Noch einmal“; Stoppuhr steht nach Neustart (läuft nicht von selbst weiter)
- [ ] Wecktöne: Liste aus /system/media/audio, Probehören stoppt beim Verlassen
- [ ] Schlafenszeit an: zur Bettzeit Brummen, Nicht stören an (Favorit klingelt, anderer nicht, zweiter Anruf binnen 15 min klingelt), „Einschlafen mit …“ erscheint
- [ ] Schlafenszeit + „WLAN und Daten aus“ / „Bildschirm dunkel, warm“: Helfer schaltet, morgens alles zurück wie vorher
- [ ] Aufwachzeit: Wecker klingelt, Nicht stören endet, danach „Guten Morgen“ mit Wetter (vorher Wetter öffnen) und Terminen (vorher Kalender abgleichen)
- [ ] Meldung „Nicht stören ist nicht erlaubt“ erscheint **nicht** (sonst fehlt `cmd notification allow_dnd`)
### Kontakte
- [ ] Liste lädt (über DAVx5 abgeglichene Kontakte sichtbar), Favoriten zuerst; T9-Suche „42725“ findet „Harald“
- [ ] Neuer Kontakt mit TT9: Name → runter → Nummer → Punkt speichert; erscheint in Punkts Kontakte-Datenbank (auch für Anruferkennung)
- [ ] Bearbeiten: Name ändern, weitere Nummer; Löschen fragt nach; Favorit an/aus
- [ ] Kurzwahl festlegen (Meldung ohne „(nur hier)“ = Recht vorhanden) → am Startbildschirm und im Wählfeld Taste lang
- [ ] Aus Telefon: „Nummer speichern“ › Neuer Kontakt / Zu Kontakt hinzufügen; „Kontakt anzeigen“ öffnet den richtigen
### Notizen
- [ ] Neue Notiz mit TT9 schreiben, Zurück speichert; Datei liegt in /sdcard/Notizen und ist per USB lesbar
- [ ] Lange Notiz blättern; Bearbeiten; Löschen (Rückfrage steht auf „Nein“); „Als SMS senden“ öffnet Nachrichten
- [ ] Aus Nachrichten „Als Notiz speichern“ erscheint hier

### Chat (eigener Server: server/mp02-gateway)
- [x] `Download/mp02_chat.txt` wird übernommen und gelöscht; ohne Datei Hinweis statt Liste
- [x] Liste: Dienst, Zeit, letzte Nachricht, Zähler; neue Nachricht erscheint bei offener App binnen Sekunden
- [x] Gespräch lesen (Ende-zu-Ende verschlüsselt), antworten (am Gerät über adb getippt)
- [ ] Antworten mit TT9 von Hand; Entwurf bleibt beim Verlassen nach oben
- [x] Sprachnachricht: 1 gedrückt halten, Punkt senden; kommt bei Signal (iPhone, Mac) als abspielbare Sprachnachricht an, abspielen über Punkt-Menü
- [x] Benachrichtigung bei geschlossener App (Auftrag alle 15 min)
- [ ] Foto ansehen; ältere Nachrichten oben nachladen bei langem Gespräch
- [ ] Akku über einen Tag mit Chat im Hintergrund

## Verzahnung der Apps
- [ ] Wetter „0 = hier“ → sofort danach Karte öffnen: zeigt den Ort ohne neue Suche; Abfahrten in Karten mit „Mein Standort“ ebenso (`/sdcard/MP02/ort.txt` existiert)
- [ ] Kalender: Termin mit Ort öffnen → `#` Karten: Verbindung mit Ziel und Ankunftszeit, `5` Karten sucht den Ort
- [ ] Fokus › Klangräume: Rechte-Abfrage einmal, Klang läuft bei ausgeschaltetem Bildschirm in Schleife, Timer blendet aus und stoppt, kein Akkuverbrauch danach
- [ ] Einschlafen mit Hörbuch: Hören spielt das zuletzt Gehörte, Schlaf-Timer steht
- [ ] Helfer › Tastenkürzel: neue Bereiche (Telefon, Im Gespräch, Kontakte, Nachrichten, Notizen) lesbar, nichts abgeschnitten
- [ ] Farben auf „Schwarz“ stellen: alle Apps (auch Telefon, Kontakte, Nachrichten) wechseln beim nächsten Öffnen

## Ersteinrichtung und Assistent
- [ ] Ersteinrichtung: nach dem Assistenten (Startbildschirm als Standard) öffnet sie sich einmal von selbst; ohne `/sdcard/MP02/eingerichtet.txt`, aber nach dem ersten Mal nicht erneut
- [ ] Ersteinrichtung: jeder Schritt öffnet die richtige Stelle (Datum/Uhrzeit, WLAN, Karten mit offener Suche → 0 speichert Zuhause und kehrt zurück, Wetter, Kalender-Anmeldung, DAVx5, Kontakte › Kurzwahl, Wecker, AnkiWeb-Anmeldung); Zurück = nächster Schritt; fehlende Apps werden übersprungen
- [ ] Ersteinrichtung: Tastenhilfe und Farben schalten; „Fertig“ schreibt `/sdcard/MP02/eingerichtet.txt`; Menü › Ersteinrichtung startet sie erneut
- [ ] Assistent auf unentsperrtem Telefon: Probe meldet `INSTALL_FAILED_NOT_SUPPORT`, hält mit Link zur Anleitung von remowashere an
- [ ] Assistent Schritt 8: nach „Ja, umstellen“ steht kein „Welche App?“-Fenster, der neue Startbildschirm ist da (Home-Taste wurde gedrückt)

## Skripte
- [ ] `bash einrichten.sh` auf frischem Telefon: alle Apps aus apps.txt, keine Rechte-Abfrage beim ersten Öffnen einer App
- [ ] `release/bauen.sh` → Paket enthält 17 Apps (+ AnkiDroid, falls `ANKIDROID_APK` gesetzt), apps.txt, gemeinsam.sh; `installer.sh` aus dem entpackten Paket läuft durch
- [ ] `release/deinstallieren.sh`: danach Punkts Startbildschirm, Telefon, SMS wieder da und Standard

## Weitere Prüfpunkte
- [ ] Karten (Bus und Bahn): „Mein Standort“ einmal draußen testen (wie lange braucht die erste Ortung ohne Google-Dienste?)
- [ ] Helfer-App: Ruhemodus „nur Favoriten“ testen (Anruf von Nicht-Favorit bleibt still, zweiter Anruf binnen 15 min klingelt)
- [ ] Helfer: „Warmes Licht“ einschalten – wird der Bildschirm gelblich? (sonst schaltet Punkt das Nachtlicht im Vendor-Teil ab)
- [ ] Gespräch mit digitalem USB-C-Headset: Bildschirm darf nicht schwarz werden
- [ ] Hören: Hörbuch mit mehreren Dateien bei ausgeschaltetem Bildschirm über ein Dateiende laufen lassen (Kapitelwechsel muss klappen); Schlaf-Timer 15 min testen
- [ ] Sensor Startbildschirm: nach Neustart adb shell dumpsys sensorservice → Modus RESTRICTED, Beschleunigung nicht aktiv; Ohr-Erkennung im Gespräch geht trotzdem
- [ ] Anruf: Annehmen-Taste lang → Lautsprecher? kurz → normal? Im Gespräch hoch/runter = Lautstärke? Optionsliste im Gespräch noch erreichbar? Hochheben einmal einschalten und testen
- [ ] Helfer „SMS sichern“ → Datei in Download, am Rechner öffnen
- [ ] Helfer „Nächsten Wecker auslassen“: Wecker morgen früh überspringen, übermorgen klingelt er wieder
- [ ] Tastenkürzel-Anleitung am Gerät gegenprüfen; welche Tasten hat das MP02 für Kontakte/Nachrichten/Auflegen (Punkts Code kennt lang Kontakte-Taste = neuer Kontakt, lang Nachrichten-Taste = Signal)
- [ ] DAVx5: Abgleich-Intervall auf 4 h (Kalender, Kontakte) – spart Akku; bei Bedarf in der Kalender-App * drücken
- [ ] Kalender: Termin mit Erinnerung 5 min vorher in iCloud anlegen, * drücken, Telefon weglegen – kommt die Erinnerung?
