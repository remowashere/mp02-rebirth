# Entsperren und System-Reparaturen (fortgeschritten)

Diese Reparaturen ändern Punkts System selbst. Wir verteilen keine Punkt-Software; die Skripte bauen die
Änderungen in **die Abbilder deines eigenen Telefons**. Voraussetzung: entsperrter Bootloader, lk2nd,
eine Sicherung von `system.img` und `vendor.img` deines Geräts.

## Voraussetzung für alles: Telefon entsperren

Auch die Apps (Stufe 1) brauchen ein entsperrtes Telefon. Punkts Firmware ist ein `user`-Build
(`ro.build.type=user`) und verweigert `adb install` mit `INSTALL_FAILED_NOT_SUPPORT`: Die Sperre sitzt in
`PackageManagerShellCommand.isAllowed()` in `services.jar`. Der Assistent probiert das gleich zu Beginn mit einer
kleinen App aus und hält mit einem Hinweis auf diese Anleitung an, wenn die Sperre noch aktiv ist.

Den ganzen Weg hat **remowashere** herausgefunden und aufgeschrieben (MIT-Lizenz) – vielen Dank:
**https://github.com/remowashere/punkt-mp02-gen1-unlock**

1. Bootloader entsperren.
2. lk2nd für das MP02: lk2nd 23.1, angepasst mit dem Skript `scripts/patch_lk2nd_dtb.py` aus remowasheres Anleitung.
   Unser `lk2nd.img` ist Byte für Byte identisch mit dem Ergebnis dieses Skripts. Prüfen:
   `shasum -a 256 lk2nd.img` (Mac) bzw. `sha256sum lk2nd.img` (Linux) muss ergeben:
   `2566be7d3c6a624f8bb9c876a01676c415141852d7626614c7967920679938f7`
3. Die Installationssperre in `services.jar` aufheben, wie in der Anleitung beschrieben.

Danach den Assistenten starten. Die folgenden Reparaturen (Stufe 2) sind weiterhin freiwillig.

## Stufe 2: Reparaturen

**Risiko:** Ein Fehler kann einen Neustart-Kreis auslösen. Rückweg: die eigene Sicherung genauso aufspielen.
Vorher Akku über 60 %, Telefon am Kabel.

| Reparatur | Wirkung | Skript |
|---|---|---|
| Touch-Modus aus | erster Tastendruck wird nicht mehr verschluckt | `overlay/system_build.sh` |
| Doze an | Tiefschlaf bei Ruhe (Punkt hatte ihn ganz abgeschaltet) | `overlay/system_build.sh` |
| Akku-Warnung 20 %, dunkelste Helligkeit | | `overlay/system_build.sh` |
| Startbildschirm ohne Dauer-Sensor | rund 100 Sensor-Weckrufe pro Sekunde weniger | `sys/dexwechsel.sh` (Launcher) |
| Sperrbildschirm-Uhr minütlich | statt jede Sekunde | `sys/dexwechsel.sh` (SystemUI) |
| Anrufliste: Namen sauber nachschlagen | offene Datenbankabfragen geschlossen | `sys/namensuche.smali` |
| SMS: Pfeile zeilenweise | lange Nachrichten durchblättern | `sys/mms_patch.sh` |
| Neue Startanimation: die Taube fliegt frei | Ton aus der Original-Animation des eigenen Telefons | `sys/taube_bauen.sh`, dann `sys/taube.sh` |
| Ruhemodus schaltet mobile Daten ab | braucht Systemrecht für den Helfer | `patch/system_apps.sh` |

Ablauf: Abbild sichern → Skript baut das geänderte Abbild → `sys/system_flash.sh <abbild>` spielt es per lk2nd auf.

Werkzeuge (nicht im Repo): `e2fsprogs` (debugfs, e2fsck), `adb`/`fastboot`, ein lk2nd-Abbild für das MP02
(`LK2ND=<pfad>`), für die Smali-Änderungen `apktool.jar` (`APKTOOL=<pfad>`). Alle Abbilder, gezogenen APKs und
Zwischenstände bleiben lokal und dürfen nicht veröffentlicht werden (sie enthalten Punkt-Software).

## Sprache · Language

Die eigenen Apps von MP02 Rebirth folgen der Sprache des Telefons: Deutsch, wenn das Telefon auf Deutsch steht,
sonst Englisch. Dafür ist kein Eingriff ins System nötig.

Punkts eigene Apps (Einstellungen, Kamera, Musik usw.) sind dagegen nur teilweise übersetzt. Die deutschen Texte
dafür kommen als Übersetzungs-Overlay ins Vendor-Abbild (`overlay/vendor_build.sh`, Texte in `overlay/de.json`).
Dieses Overlay wirkt **nur auf Telefonen, die auf Deutsch stehen** – auf englischen Telefonen bleiben Punkts
Apps englisch, das Overlay ist dort überflüssig. Der Assistent (installer.sh) spielt es nicht auf; es gehört zu
den optionalen System-Reparaturen dieser Anleitung.

*English:* the MP02 Rebirth apps follow the phone's language (German or English) without any system change.
The German translation overlay for Punkt's own apps (`overlay/vendor_build.sh`, vendor image) only matters on
phones set to German; on English phones it is not needed. The installer does not flash it.
