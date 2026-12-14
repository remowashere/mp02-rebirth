-- MP02 Rebirth – Einrichtungsassistent für macOS (Fenster statt Terminal).
-- Inoffiziell, nicht von Punkt. Gleiche 8 Schritte wie installer.sh, dazu „Alles rückgängig machen“.
-- Übersetzen: siehe bauen.sh (osacompile). Alle adb-Aufrufe laufen über sh() mit Zeitgrenze.

property appTitel : "MP02 einrichten"
property pkgBasis : "de.schlenstedt.mp02"
property pauseSek : 120
property dlSeite : "https://developer.android.com/tools/releases/platform-tools"
property paketOrdner : ""
property adbPfad : ""
property fastbootPfad : ""
property notizen : {}
property aufDeutsch : true
property entsperrSeite : "https://github.com/remowashere/punkt-mp02-gen1-unlock"
property startUmgestellt : false

-- Sprache: Deutsch, wenn der Mac auf Deutsch steht (user locale beginnt mit "de"), sonst Englisch.
on tx(deutsch, englisch)
	if aufDeutsch then return deutsch
	return englisch
end tx

on run
	set aufDeutsch to (user locale of (system info)) starts with "de"
	set appTitel to my tx("MP02 einrichten", "Set up MP02")
	set paketOrdner to ""
	set adbPfad to ""
	set fastbootPfad to ""
	set notizen to {}
	set startUmgestellt to false
	try
		hauptablauf()
	on error meldung number nr
		if nr is not -128 then
			try
				activate
				display dialog my tx("Das hat leider nicht geklappt.", "Sorry, that did not work.") & linefeed & linefeed & my tx("Es ist nichts kaputt. Prüfe, ob das Kabel fest sitzt und das Telefon eingeschaltet ist, und starte den Assistenten dann einfach noch einmal. Er macht dort weiter, wo er aufgehört hat.", "Nothing is broken. Check that the cable is plugged in firmly and the phone is switched on, then simply start the assistant again. It continues where it left off.") & linefeed & linefeed & my tx("Technische Meldung (für Rückfragen):", "Technical message (for questions):") & linefeed & meldung buttons {my tx("Schließen", "Close")} default button 1 with title appTitel with icon stop
			end try
		end if
	end try
end run

on hauptablauf()
	set einrichten to my tx("Telefon einrichten", "Set up phone")
	set zurueck to my tx("Alles rückgängig machen", "Undo everything")
	activate
	set auswahl to choose from list {einrichten, zurueck} with title appTitel with prompt "MP02 Rebirth" & linefeed & linefeed & my tx("Dieser Assistent spielt die neuen Apps auf dein Punkt MP02 und stellt alles ein. Dauer: etwa 45 Minuten. Das Telefon bleibt am Kabel; du musst es nur bedienen, wenn der Assistent darum bittet.", "This assistant installs the new apps on your Punkt MP02 and sets everything up. Takes about 45 minutes. The phone stays on the cable; you only need to touch it when the assistant asks.") & linefeed & linefeed & my tx("Was möchtest du tun?", "What would you like to do?") default items {einrichten} OK button name my tx("Weiter", "Continue") cancel button name my tx("Abbrechen", "Cancel")
	if auswahl is false then error number -128
	ordnerFinden()
	if not (gibtEs(paketOrdner & "/gemeinsam.sh") and gibtEs(paketOrdner & "/apps.txt")) then error my tx("Im Ordner fehlen Dateien (gemeinsam.sh oder apps.txt). Bitte das Paket noch einmal vollständig entpacken und den Ordner beisammen lassen.", "Files are missing from the folder (gemeinsam.sh or apps.txt). Please unpack the package again completely and keep the folder together.")
	adbFinden()
	if (item 1 of auswahl) is zurueck then
		rueckgaengig()
	else
		einrichtung()
	end if
end hauptablauf

-- ───────── Einrichtung ─────────

on einrichtung()
	set progress total steps to 8
	set progress completed steps to 0
	set progress description to my tx("Schritt 1 von 8: Werkzeug prüfen", "Step 1 of 8: Checking tools")
	set progress additional description to ""

	-- 2 Telefon
	schritt(1, my tx("Schritt 2 von 8: Telefon verbinden", "Step 2 of 8: Connect the phone"))
	weiterDialog(my tx("Schritt 2 von 8: Telefon verbinden", "Step 2 of 8: Connect the phone") & linefeed & linefeed & my tx("Am MP02:", "On the MP02:") & linefeed & my tx("1. Einstellungen › Info: 7-mal auf „Build-Nummer“ drücken. Damit erscheinen die Entwickleroptionen.", "1. Settings › About: press “Build number” 7 times. This reveals the developer options.") & linefeed & my tx("2. Einstellungen › System › Entwickleroptionen: „USB-Debugging“ einschalten.", "2. Settings › System › Developer options: turn on “USB debugging”.") & linefeed & linefeed & my tx("Dann das Kabel direkt in den Mac stecken (kein Verteiler).", "Then plug the cable straight into the Mac (no hub).") & linefeed & linefeed & my tx("Auf dem Telefon erscheint eine Frage: „Zulassen“ bestätigen.", "A question appears on the phone: confirm “Allow”.") & linefeed & my tx("Fragt der Mac, ob das Zubehör verbunden werden darf: „Erlauben“ wählen.", "If the Mac asks whether the accessory may connect: choose “Allow”."))
	telefonAbwarten()

	-- 3 Akku
	schritt(2, my tx("Schritt 3 von 8: Akku prüfen", "Step 3 of 8: Checking the battery"))
	akkuPruefen()

	-- 4 System (optional)
	schritt(3, my tx("Schritt 4 von 8: System-Reparaturen (optional)", "Step 4 of 8: System repairs (optional)"))
	systemSchritt()

	-- 5 Apps
	appsAufspielen()

	-- 6 Berechtigungen
	set progress total steps to 8
	schritt(5, my tx("Schritt 6 von 8: Berechtigungen werden erteilt …", "Step 6 of 8: Granting permissions …"))
	berechtigungen()

	-- 7 Einstellungen
	schritt(6, my tx("Schritt 7 von 8: Einstellungen werden gesetzt …", "Step 7 of 8: Applying settings …"))
	einstellungen()

	-- 8 Standard-Apps
	schritt(7, my tx("Schritt 8 von 8: Startbildschirm, Telefon und Nachrichten", "Step 8 of 8: Home screen, phone and messages"))
	standardApps()

	-- optional: Zugänge am Mac eintippen statt auf der Zifferntastatur
	zugaenge()

	schritt(8, my tx("Fertig", "Done"))
	shq("rm -f " & quoted form of fortschrittDatei())
	set zusatz to ""
	if (count of notizen) > 0 then set zusatz to linefeed & linefeed & my tx("Hinweise:", "Notes:") & linefeed & zeilen(notizen)
	if startUmgestellt then
		set amTelefon to my tx("Jetzt am Telefon: Ersteinrichtung folgt automatisch.", "Now on the phone: first-time setup follows automatically.")
	else
		set amTelefon to my tx("Jetzt am Telefon: Menü › Ersteinrichtung öffnen.", "Now on the phone: open menu › First-time setup.")
	end if
	activate
	display dialog my tx("Fertig. Dein MP02 ist eingerichtet.", "Done. Your MP02 is set up.") & zusatz & linefeed & linefeed & amTelefon & linefeed & my tx("(Uhrzeit, WLAN, Zuhause, Kalender, Kurzwahl … – alles am Telefon mit den Tasten.)", "(Time, Wi-Fi, home, calendar, speed dial … – all on the phone with the keys.)") & linefeed & linefeed & my tx("Tipps:", "Tips:") & linefeed & my tx("• Im Helfer die „Tastenhilfe“ einschalten, solange du die Tasten lernst.", "• Turn on “Key help” in Helper while you learn the keys.") & linefeed & my tx("• Sicherheit: Wenn alles läuft, am Telefon „USB-Debugging“ wieder ausschalten.", "• Security: once everything works, turn “USB debugging” off again on the phone.") & linefeed & my tx("• Rückgängig: Diesen Assistenten erneut öffnen und „Alles rückgängig machen“ wählen.", "• Undo: open this assistant again and choose “Undo everything”.") & linefeed & linefeed & my tx("Du kannst das Kabel jetzt abziehen.", "You can unplug the cable now.") buttons {my tx("Schließen", "Close")} default button 1 with title appTitel with icon note
end einrichtung

on akkuPruefen()
	repeat
		set roh to shq("ta shell dumpsys battery | awk '/level/{print $2; exit}' | tr -d '\\r'")
		set stand to -1
		try
			set stand to roh as integer
		end try
		if stand >= 60 then exit repeat
		activate
		if stand < 0 then
			set antwort to button returned of (display dialog my tx("Der Akkustand ließ sich nicht ablesen.", "The battery level could not be read.") & linefeed & linefeed & my tx("Schau bitte selbst aufs Telefon: Es sollten mindestens 60 % sein.", "Please check the phone yourself: it should be at least 60 %.") buttons {my tx("Abbrechen", "Cancel"), my tx("Erneut prüfen", "Check again"), my tx("Es sind über 60 %", "It is above 60 %")} default button 2 cancel button 1 with title appTitel with icon caution)
			if antwort is my tx("Es sind über 60 %", "It is above 60 %") then exit repeat
		else
			display dialog my tx("Der Akku steht bei ", "The battery is at ") & stand & " %." & linefeed & linefeed & my tx("Für die Einrichtung braucht er mindestens 60 %. Lass das Telefon am Kabel laden und prüfe später noch einmal. Du kannst den Assistenten auch schließen und später neu öffnen.", "Setup needs at least 60 %. Let the phone charge on the cable and check again later. You can also close the assistant and open it again later.") buttons {my tx("Abbrechen", "Cancel"), my tx("Erneut prüfen", "Check again")} default button 2 cancel button 1 with title appTitel with icon caution
		end if
	end repeat
end akkuPruefen

on systemSchritt()
	if not (gibtEs(paketOrdner & "/system.img") and gibtEs(paketOrdner & "/lk2nd.img")) then return
	if fastbootPfad is "" then
		set end of notizen to my tx("• System-Reparaturen übersprungen: Das Werkzeug „fastboot“ fehlt auf diesem Mac.", "• System repairs skipped: the “fastboot” tool is missing on this Mac.")
		return
	end if
	activate
	set antwort to button returned of (display dialog my tx("Schritt 4 von 8: System-Reparaturen (optional, nur für Fortgeschrittene)", "Step 4 of 8: System repairs (optional, advanced users only)") & linefeed & linefeed & my tx("Im Ordner liegt ein System-Abbild (system.img). Es ersetzt das Grundsystem des Telefons. Für die neuen Apps ist das NICHT nötig.", "The folder contains a system image (system.img). It replaces the phone's base system. The new apps do NOT need it.") & linefeed & linefeed & my tx("Wenn du unsicher bist: überspringen.", "If you are unsure: skip.") buttons {my tx("Abbrechen", "Cancel"), my tx("Mehr dazu", "Tell me more"), my tx("Überspringen", "Skip")} default button 3 cancel button 1 with title appTitel)
	if antwort is my tx("Überspringen", "Skip") then return
	activate
	set antwort to button returned of (display dialog my tx("ACHTUNG – bitte genau lesen", "WARNING – please read carefully") & linefeed & linefeed & my tx("Das Aufspielen des Systems kann das Telefon unbrauchbar machen, wenn etwas schiefgeht.", "Flashing the system can make the phone unusable if something goes wrong.") & linefeed & linefeed & my tx("Nur fortfahren, wenn beides zutrifft:", "Only continue if both are true:") & linefeed & my tx("• Der Bootloader des Telefons ist entsperrt.", "• The phone's bootloader is unlocked.") & linefeed & my tx("• Du hast eine eigene Sicherung des alten Systems und weißt, wie du sie zurückspielst.", "• You have your own backup of the old system and know how to restore it.") & linefeed & linefeed & my tx("Das Telefon startet dabei mehrmals neu. Kabel nicht abziehen. Einzelheiten stehen in ANLEITUNG-SYSTEM.md.", "The phone restarts several times. Do not unplug the cable. Details are in ANLEITUNG-SYSTEM.md.") buttons {my tx("Abbrechen", "Cancel"), my tx("Ja, System aufspielen", "Yes, flash the system"), my tx("Überspringen", "Skip")} default button 3 cancel button 1 with title appTitel with icon caution)
	if antwort is my tx("Überspringen", "Skip") then return
	try
		set progress additional description to my tx("Telefon startet in den Bootloader …", "Phone is starting into the bootloader …")
		sh("ta reboot bootloader", 90)
		delay 8
		set progress additional description to my tx("Hilfsstarter wird geladen …", "Loading the helper bootloader …")
		sh("t 120 \"$F\" boot " & quoted form of (paketOrdner & "/lk2nd.img"), 150)
		delay 12
		set progress additional description to my tx("System wird aufgespielt – das dauert einige Minuten. Kabel nicht abziehen.", "Flashing the system – this takes a few minutes. Do not unplug the cable.")
		sh("t 1500 \"$F\" flash system " & quoted form of (paketOrdner & "/system.img"), 1530)
		sh("t 60 \"$F\" reboot", 90)
	on error meldung
		activate
		display dialog my tx("Das Aufspielen des Systems ist fehlgeschlagen.", "Flashing the system failed.") & linefeed & linefeed & my tx("Spiele jetzt deine eigene Sicherung auf dem gleichen Weg zurück (siehe ANLEITUNG-SYSTEM.md). Der Assistent hört hier auf.", "Now restore your own backup the same way (see ANLEITUNG-SYSTEM.md). The assistant stops here.") & linefeed & linefeed & my tx("Technische Meldung:", "Technical message:") & linefeed & meldung buttons {my tx("Schließen", "Close")} default button 1 with title appTitel with icon stop
		error number -128
	end try
	set progress additional description to my tx("Warte auf den Neustart …", "Waiting for the restart …")
	delay 20
	telefonAbwarten()
	set end of notizen to my tx("• Das System wurde neu aufgespielt.", "• The system was flashed.")
end systemSchritt

on appsAufspielen()
	-- Reihenfolge wie installer.sh: erst AnkiDroid (0_*), dann die Apps aus apps.txt; was im Paket fehlt, entfällt
	set roh to gem("cd " & quoted form of paketOrdner & " && for f in apps/0_*.apk; do [ -f \"$f\" ] && basename \"$f\"; done; for n in $(namen); do [ -f \"apps/$n.apk\" ] && echo \"$n.apk\"; done; true")
	set apks to {}
	repeat with z in paragraphs of roh
		if (contents of z) is not "" then set end of apks to (contents of z)
	end repeat
	set anzahl to count of apks
	if anzahl is 0 then error my tx("Im Ordner „apps“ liegen keine App-Dateien (.apk). Bitte das Paket neu entpacken.", "The “apps” folder contains no app files (.apk). Please unpack the package again.")

	set fertig to paragraphs of shq("cat " & quoted form of fortschrittDatei() & " 2>/dev/null || true")
	set schonDa to 0
	repeat with a in apks
		if fertig contains (contents of a) then set schonDa to schonDa + 1
	end repeat
	if schonDa > 0 then
		activate
		set antwort to button returned of (display dialog my tx("Beim letzten Mal wurden schon ", "Last time, ") & schonDa & my tx(" von ", " of ") & anzahl & my tx(" Apps aufgespielt.", " apps were already installed.") & linefeed & linefeed & my tx("Dort weitermachen?", "Continue from there?") buttons {my tx("Abbrechen", "Cancel"), my tx("Von vorn beginnen", "Start over"), my tx("Weitermachen", "Continue")} default button 3 cancel button 1 with title appTitel)
		if antwort is my tx("Von vorn beginnen", "Start over") then
			shq("rm -f " & quoted form of fortschrittDatei())
			set fertig to {}
		end if
	else
		weiterDialog(my tx("Schritt 5 von 8: Apps aufspielen", "Step 5 of 8: Installing apps") & linefeed & linefeed & my tx("Jetzt kommen ", "Now ") & anzahl & my tx(" Apps einzeln aufs Telefon, jeweils mit ", " apps go onto the phone one at a time, each with a ") & pauseText() & my tx(" Pause. So wird der alte Akku geschont. Das dauert insgesamt etwa ", " pause. This spares the old battery. In total it takes about ") & ((anzahl * (pauseSek + 30)) div 60) & my tx(" Minuten.", " minutes.") & linefeed & linefeed & my tx("Du musst nichts tun. Lass das Telefon am Kabel liegen und den Mac eingeschaltet.", "You don't need to do anything. Leave the phone on the cable and the Mac switched on."))
	end if

	set progress total steps to anzahl
	set progress completed steps to 0
	set progress description to my tx("Schritt 5 von 8: Apps aufspielen", "Step 5 of 8: Installing apps")
	ruheAbwarten()
	if schonDa < anzahl then sperreProbe(apks)

	set i to 1
	repeat while i <= anzahl
		set datei to item i of apks
		if fertig contains datei then
			set i to i + 1
		else
			set lbl to anzeigeName(datei)
			set progress completed steps to i - 1
			set progress description to lbl & my tx(" wird aufgespielt … Pause ", " is being installed … pause ") & pauseText()
			set progress additional description to my tx("App ", "App ") & i & my tx(" von ", " of ") & anzahl & my tx(" – wird übertragen", " – transferring")
			set vor to laufzeit()
			if vor < 0 then
				telefonAbwarten()
				ruheAbwarten()
				set vor to laufzeit()
			end if
			set ergebnis to shq("t 600 \"$A\" install -r " & quoted form of (paketOrdner & "/apps/" & datei) & " 2>&1 | tail -1")
			if ergebnis contains "INSTALL_FAILED_NOT_SUPPORT" then sperreMelden()
			if ergebnis contains "Success" then
				pausieren(pauseSek, my tx("App ", "App ") & i & my tx(" von ", " of ") & anzahl & my tx(" – Pause für den Akku", " – pause for the battery"))
				set nach to laufzeit()
				if nach < vor then
					neustartErklaeren()
				else
					shq("mkdir -p " & quoted form of fortschrittOrdner() & " && echo " & quoted form of datei & " >> " & quoted form of fortschrittDatei())
					set i to i + 1
				end if
			else
				set nach to laufzeit()
				if nach < vor then
					neustartErklaeren()
				else
					activate
					set antwort to button returned of (display dialog my tx("Die App „", "The app “") & lbl & my tx("“ ließ sich nicht aufspielen.", "” could not be installed.") & linefeed & linefeed & my tx("Meldung des Telefons:", "Message from the phone:") & linefeed & ergebnis & linefeed & linefeed & my tx("Meist hilft ein zweiter Versuch.", "A second try usually helps.") buttons {my tx("Abbrechen", "Cancel"), my tx("Überspringen", "Skip"), my tx("Nochmal versuchen", "Try again")} default button 3 cancel button 1 with title appTitel with icon caution)
					if antwort is my tx("Überspringen", "Skip") then
						set end of notizen to my tx("• Nicht aufgespielt: ", "• Not installed: ") & lbl & my tx(" (Assistent später erneut starten).", " (start the assistant again later).")
						set i to i + 1
					end if
				end if
			end if
		end if
	end repeat
	set progress completed steps to anzahl
end appsAufspielen

-- Probe vor allen Apps: Punkts Firmware (ro.build.type=user) verweigert „adb install“ mit INSTALL_FAILED_NOT_SUPPORT
-- (Sperre in PackageManagerShellCommand.isAllowed(), services.jar). Die kleinste App zuerst; bei Sperre klarer Abbruch.
on sperreProbe(apks)
	set liste to ""
	repeat with a in apks
		set liste to liste & " " & quoted form of ("apps/" & (contents of a))
	end repeat
	set probe to shq("cd " & quoted form of paketOrdner & " && ls -S" & liste & " 2>/dev/null | tail -1")
	if probe is "" then return
	set progress additional description to my tx("Probe: Lässt das Telefon eigene Apps zu?", "Test: does the phone accept your own apps?")
	set ergebnis to shq("t 600 \"$A\" install -r " & quoted form of (paketOrdner & "/" & probe) & " 2>&1 | tail -3")
	if ergebnis contains "INSTALL_FAILED_NOT_SUPPORT" then sperreMelden()
end sperreProbe

on sperreMelden()
	activate
	set antwort to button returned of (display dialog my tx("Dieses MP02 lässt noch keine eigenen Apps zu.", "This MP02 does not accept your own apps yet.") & linefeed & linefeed & my tx("Punkts Firmware sperrt das Aufspielen (Meldung INSTALL_FAILED_NOT_SUPPORT). Vorher muss das Telefon entsperrt werden: Bootloader entsperren, lk2nd, und die Installationssperre in services.jar aufheben.", "Punkt's firmware blocks installing (message INSTALL_FAILED_NOT_SUPPORT). The phone must be unlocked first: unlock the bootloader, lk2nd, and remove the install gate in services.jar.") & linefeed & linefeed & my tx("Die Anleitung dafür stammt von remowashere:", "The guide for this is by remowashere:") & linefeed & entsperrSeite & linefeed & linefeed & my tx("Danach den Assistenten erneut starten. Es wurde nichts verändert.", "Then start the assistant again. Nothing was changed.") buttons {my tx("Schließen", "Close"), my tx("Anleitung öffnen", "Open guide")} default button 2 with title appTitel with icon stop)
	if antwort is my tx("Anleitung öffnen", "Open guide") then open location entsperrSeite
	error number -128
end sperreMelden

on neustartErklaeren()
	activate
	set antwort to button returned of (display dialog my tx("Das Telefon ist neu gestartet oder die Verbindung ist abgerissen.", "The phone restarted or the connection dropped.") & linefeed & linefeed & my tx("Das ist nicht schlimm. Bei einem alten Akku passiert das manchmal unter Last. Es ist nichts verloren: Die fertigen Apps bleiben auf dem Telefon.", "That's not a problem. With an old battery this sometimes happens under load. Nothing is lost: the finished apps stay on the phone.") & linefeed & linefeed & my tx("Prüfe kurz, ob das Kabel fest sitzt. Das Telefon braucht jetzt etwa 5 Minuten Ruhe.", "Briefly check that the cable is plugged in firmly. The phone now needs about 5 minutes of rest.") & linefeed & linefeed & my tx("Du kannst hier warten lassen oder den Assistenten schließen und später neu öffnen. Er macht dann an derselben Stelle weiter.", "You can wait here or close the assistant and open it again later. It then continues at the same point.") buttons {my tx("Später weitermachen", "Continue later"), my tx("5 Minuten warten und fortsetzen", "Wait 5 minutes and continue")} default button 2 with title appTitel with icon caution)
	if antwort is my tx("Später weitermachen", "Continue later") then error number -128
	set progress description to my tx("Das Telefon ruht sich aus …", "The phone is resting …")
	pausieren(300, my tx("Gleich geht es weiter", "Continuing shortly"))
	telefonAbwarten()
	ruheAbwarten()
end neustartErklaeren

on berechtigungen()
	gem("rechte_vergeben >/dev/null 2>&1; true")
	if shq("ta shell settings get secure accessibility_enabled | tr -d '\\r'") is not "1" then
		set end of notizen to my tx("• Die Tastensteuerung ließ sich nicht automatisch einschalten (Assistent später erneut starten).", "• Key control could not be turned on automatically (start the assistant again later).")
	end if
end berechtigungen

-- Zugänge eingeben (optional): Apple-ID und App-Passwort für den Kalender, optional eine eigene CalDAV-Adresse.
-- Das Passwort wird verdeckt eingegeben, nur im Speicher gehalten und per adb an den Empfänger Zugang der Kalender-App
-- geschickt (nur die adb-Shell darf ihn aufrufen). Nichts davon wird auf dem Mac oder dem Telefon in eine Datei
-- geschrieben oder protokolliert. Jeder Wert ist mit quoted form geschützt (keine Befehle durch Sonderzeichen).
on zugaenge()
	if shq("ta shell pm list packages " & pkgBasis & ".kalender | tr -d '\\r'") does not contain ("package:" & pkgBasis & ".kalender") then return
	activate
	try
		set antwort to button returned of (display dialog my tx("Zugänge eingeben (optional)", "Enter accounts (optional)") & linefeed & linefeed & my tx("Kalender: Apple-ID und App-spezifisches Passwort hier am Mac eintippen, statt auf den Tasten des Telefons. Das Passwort legst du unter appleid.apple.com › Anmelden und Sicherheit › App-spezifische Passwörter an.", "Calendar: type your Apple ID and app-specific password here on the Mac instead of on the phone's keys. Create the password at appleid.apple.com › Sign-In and Security › App-Specific Passwords.") & linefeed & linefeed & my tx("Gespeichert wird nur in der Kalender-App auf dem Telefon.", "It is stored only in the calendar app on the phone.") buttons {my tx("Überspringen", "Skip"), my tx("Eingeben", "Enter")} default button 2 with title appTitel)
	on error
		return
	end try
	if antwort is not my tx("Eingeben", "Enter") then return
	try
		set nutzer to text returned of (display dialog my tx("Apple-ID (E-Mail-Adresse):", "Apple ID (email address):") default answer "" with title appTitel)
		set kennwort to text returned of (display dialog my tx("App-spezifisches Passwort:", "App-specific password:") default answer "" with hidden answer with title appTitel)
		set adresse to text returned of (display dialog my tx("CalDAV-Adresse (leer lassen für iCloud):", "CalDAV address (leave empty for iCloud):") default answer "" with title appTitel)
	on error
		return
	end try
	if nutzer is "" or kennwort is "" then return
	set befehl to "am broadcast -n " & pkgBasis & ".kalender/ch.punkt.mp02.calendar.Zugang --es user " & quoted form of nutzer & " --es pass " & quoted form of kennwort
	if adresse is not "" then set befehl to befehl & " --es url " & quoted form of adresse
	-- über die Standardeingabe an die Telefon-Shell, nicht als adb-Argument
	set ergebnis to shq("printf '%s\\n' " & quoted form of befehl & " | \"$A\" shell sh 2>/dev/null | tr -d '\\r'")
	set befehl to ""
	set kennwort to ""
	if ergebnis contains "result=1" then
		set end of notizen to my tx("• Kalender-Zugang ist auf dem Telefon; der Kalender gleicht ab, sobald Netz da ist.", "• Calendar account is on the phone; the calendar syncs as soon as there is a network.")
	else
		set end of notizen to my tx("• Kalender-Zugang kam nicht an. Am Telefon: Kalender öffnen und dort anmelden.", "• Calendar account did not arrive. On the phone: open Calendar and sign in there.")
	end if
end zugaenge

on einstellungen()
	gem("einstellungen_setzen >/dev/null 2>&1; true")
end einstellungen

on standardApps()
	activate
	set antwort to button returned of (display dialog my tx("Schritt 8 von 8: Neue Startseite", "Step 8 of 8: New home screen") & linefeed & linefeed & my tx("Sollen Startbildschirm, Telefon und Nachrichten von MP02 Rebirth ab jetzt die Standard-Apps sein?", "Should the MP02 Rebirth home screen, phone and messages be the default apps from now on?") & linefeed & linefeed & my tx("Bei „Nein“ bleiben Punkts Apps der Standard; die neuen Apps sind trotzdem installiert.", "With “No”, Punkt's apps stay the default; the new apps are installed anyway.") buttons {my tx("Abbrechen", "Cancel"), my tx("Nein, so lassen", "No, leave as is"), my tx("Ja, umstellen", "Yes, switch")} default button 3 cancel button 1 with title appTitel)
	if antwort is not my tx("Ja, umstellen", "Yes, switch") then
		set end of notizen to my tx("• Startbildschirm, Telefon und Nachrichten wurden nicht umgestellt.", "• Home screen, phone and messages were not switched.")
		return
	end if
	-- setzt auch die Home-Taste ab, damit keine Auswahl „Welche App?“ stehen bleibt
	gem("standard_setzen >/dev/null 2>&1; true")
	set startUmgestellt to true
	activate
	set antwort to button returned of (display dialog my tx("Sollen Punkts alte Apps ausgeblendet werden?", "Should Punkt's old apps be hidden?") & linefeed & linefeed & my tx("Betroffen: Startbildschirm, Telefon, SMS, Kontakte, Uhr, Notizen, Kalender – jeweils nur, wenn der neue Ersatz auf dem Telefon ist. Sie werden nicht gelöscht, nur versteckt. Mit „Alles rückgängig machen“ kommen sie zurück.", "Affected: home screen, phone, SMS, contacts, clock, notes, calendar – each only if its new replacement is on the phone. They are not deleted, only hidden. “Undo everything” brings them back.") buttons {my tx("Abbrechen", "Cancel"), my tx("Nein, sichtbar lassen", "No, keep visible"), my tx("Ja, ausblenden", "Yes, hide")} default button 3 cancel button 1 with title appTitel)
	if antwort is my tx("Ja, ausblenden", "Yes, hide") then
		-- blendet jede alte App nur aus, wenn unser Ersatz wirklich installiert ist
		set fehlend to gem("punkt_ausblenden 2>/dev/null | sed -n 's/.*(unser \\(.*\\) ist nicht installiert).*/\\1/p' | tr '\\n' ' '; true")
		if fehlend is not "" then set end of notizen to my tx("• Punkts alte App bleibt sichtbar, weil der neue Ersatz fehlt: ", "• Punkt's old app stays visible because the new replacement is missing: ") & fehlend
	else
		set end of notizen to my tx("• Punkts alte Apps sind weiter sichtbar.", "• Punkt's old apps are still visible.")
	end if
end standardApps

-- ───────── Alles rückgängig machen ─────────

on rueckgaengig()
	activate
	display dialog my tx("Alles rückgängig machen", "Undo everything") & linefeed & linefeed & my tx("Das entfernt alle Apps von MP02 Rebirth vom Telefon und stellt Punkts Ausgangszustand wieder her. Notizen, Wecker und Einstellungen der neuen Apps gehen dabei verloren.", "This removes all MP02 Rebirth apps from the phone and restores Punkt's original state. Notes, alarms and settings of the new apps are lost.") & linefeed & linefeed & my tx("WICHTIG, vorher am Telefon: Im Helfer unter „Farben“ auf „Punkt-Grün“ stellen. Nur so kommt Punkts gesichertes Hintergrundbild zurück.", "IMPORTANT, first on the phone: in Helper set “Colors” to “Punkt green”. Only then does Punkt's saved wallpaper come back.") & linefeed & linefeed & my tx("Das Telefon muss per Kabel verbunden sein, „USB-Debugging“ eingeschaltet.", "The phone must be connected by cable, with “USB debugging” turned on.") buttons {my tx("Abbrechen", "Cancel"), my tx("Farben sind umgestellt – entfernen", "Colors are switched – remove")} default button 1 cancel button 1 with title appTitel with icon caution
	set namen to {}
	repeat with z in paragraphs of gem("for n in $(namen); do paket $n; done; true")
		if (contents of z) is not "" then set end of namen to (contents of z)
	end repeat
	if (count of namen) is 0 then error my tx("Die App-Liste (apps.txt) ließ sich nicht lesen. Bitte das Paket neu entpacken.", "The app list (apps.txt) could not be read. Please unpack the package again.")
	set progress total steps to (count of namen) + 2
	set progress completed steps to 0
	set progress description to my tx("Alles rückgängig machen", "Undo everything")
	set progress additional description to my tx("Suche das Telefon …", "Looking for the phone …")
	telefonAbwarten()

	set progress additional description to my tx("Einstellungen werden zurückgesetzt …", "Resetting settings …")
	-- Erst Punkts Apps einschalten und zum Standard machen, dann unsere entfernen
	gem("punkt_einschalten >/dev/null 2>&1; true")
	set b to "cmd package set-home-activity com.android.launcher3/.Launcher; cmd telecom set-default-dialer com.android.dialer; settings put secure sms_default_application com.android.mms; settings put global mp02_farbe 0; settings put secure accessibility_display_inversion_enabled 0; settings delete secure enabled_accessibility_services; settings delete global mp02_tastenhilfe; for d in 2 3 4 5 6 7 8 9; do settings delete global mp02_kurz$d; done; settings put global animator_duration_scale 1; settings put global window_animation_scale 1; settings put global transition_animation_scale 1; settings put system vibrate_when_ringing 0; settings put global low_power_trigger_level 15; settings put global low_power 0; settings put secure night_display_activated 0; settings put global zen_mode 0"
	shq("ta shell " & quoted form of b & " >/dev/null 2>&1")
	set progress completed steps to 1

	set i to 1
	repeat with n in namen
		set progress additional description to my tx("App ", "App ") & i & my tx(" von ", " of ") & (count of namen) & my tx(" wird entfernt …", " being removed …")
		shq("ta uninstall " & quoted form of (contents of n) & " >/dev/null 2>&1")
		set progress completed steps to i + 1
		set i to i + 1
		delay 5
	end repeat
	shq("rm -f " & quoted form of fortschrittDatei())
	set progress completed steps to (count of namen) + 2
	set uebrig to shq("ta shell pm list packages " & pkgBasis & " | tr -d '\\r'")
	activate
	if uebrig contains pkgBasis then
		display dialog my tx("Nicht alles ließ sich entfernen. Prüfe das Kabel und starte „Alles rückgängig machen“ bitte noch einmal.", "Not everything could be removed. Check the cable and run “Undo everything” again.") buttons {my tx("Schließen", "Close")} default button 1 with title appTitel with icon caution
	else
		display dialog my tx("Fertig. MP02 Rebirth ist entfernt, Punkts Apps sind wieder da.", "Done. MP02 Rebirth is removed, Punkt's apps are back.") & linefeed & linefeed & my tx("AnkiDroid bleibt installiert (eigene App; bei Bedarf am Telefon von Hand entfernen).", "AnkiDroid stays installed (separate app; remove it by hand on the phone if you like).") & linefeed & my tx("Deine Dateien bleiben auf dem Telefon: Notizen, Sprachnotizen, Klangräume.", "Your files stay on the phone: notes, voice notes, soundscapes.") & linefeed & my tx("Sicherheit: Am Telefon „USB-Debugging“ wieder ausschalten.", "Security: turn “USB debugging” off again on the phone.") buttons {my tx("Schließen", "Close")} default button 1 with title appTitel with icon note
	end if
end rueckgaengig

-- ───────── Ordner und Werkzeug finden ─────────

on ordnerFinden()
	set paketOrdner to do shell script "dirname " & quoted form of (POSIX path of (path to me))
	repeat until gibtEs(paketOrdner & "/apps")
		activate
		display dialog my tx("Der Assistent findet den Ordner mit den Apps nicht.", "The assistant cannot find the folder with the apps.") & linefeed & linefeed & my tx("Das passiert, wenn macOS das Programm aus Sicherheitsgründen an einem anderen Ort startet. Zeige ihm bitte im nächsten Fenster den entpackten Ordner „mp02-rebirth“ (darin liegt der Ordner „apps“).", "This happens when macOS starts the program from another location for security reasons. In the next window, please show it the unpacked “mp02-rebirth” folder (it contains the “apps” folder).") buttons {my tx("Abbrechen", "Cancel"), my tx("Ordner zeigen", "Show folder")} default button 2 cancel button 1 with title appTitel
		set gewaehlt to POSIX path of (choose folder with prompt my tx("Bitte den entpackten Ordner „mp02-rebirth“ auswählen:", "Please choose the unpacked “mp02-rebirth” folder:"))
		if gewaehlt ends with "/" and gewaehlt is not "/" then set gewaehlt to text 1 thru -2 of gewaehlt
		if gewaehlt ends with "/apps" then set gewaehlt to text 1 thru -6 of gewaehlt
		set paketOrdner to gewaehlt
	end repeat
end ordnerFinden

on adbFinden()
	repeat
		set adbPfad to erstesVorhandene({paketOrdner & "/tools/adb", paketOrdner & "/platform-tools/adb", "/opt/homebrew/bin/adb", "/usr/local/bin/adb", (POSIX path of (path to home folder)) & "Library/Android/sdk/platform-tools/adb"})
		if adbPfad is not "" then exit repeat
		activate
		set antwort to button returned of (display dialog my tx("Schritt 1 von 8: Werkzeug fehlt", "Step 1 of 8: Tool missing") & linefeed & linefeed & my tx("Auf diesem Mac fehlt das kleine Hilfsprogramm „adb“. Darüber spricht der Mac mit dem Telefon. Es ist kostenlos und kommt von Google (Android).", "This Mac is missing the small helper program “adb”. The Mac uses it to talk to the phone. It is free and comes from Google (Android).") & linefeed & linefeed & my tx("So geht es:", "Here is how:") & linefeed & my tx("1. „Download-Seite öffnen“ wählen.", "1. Choose “Open download page”.") & linefeed & my tx("2. Dort „SDK Platform-Tools für Mac herunterladen“ anklicken und den Bedingungen zustimmen.", "2. There, click “Download SDK Platform-Tools for Mac” and accept the terms.") & linefeed & my tx("3. Die geladene Datei doppelklicken. Es entsteht ein Ordner „platform-tools“.", "3. Double-click the downloaded file. A “platform-tools” folder appears.") & linefeed & my tx("4. Diesen Ordner in den Ordner „mp02-rebirth“ ziehen (neben dieses Programm).", "4. Drag this folder into the “mp02-rebirth” folder (next to this program).") & linefeed & my tx("5. Hier „Erneut suchen“ wählen.", "5. Choose “Search again” here.") buttons {my tx("Abbrechen", "Cancel"), my tx("Download-Seite öffnen", "Open download page"), my tx("Erneut suchen", "Search again")} default button 2 cancel button 1 with title appTitel)
		if antwort is my tx("Download-Seite öffnen", "Open download page") then open location dlSeite
	end repeat
	set nachbar to do shell script "dirname " & quoted form of adbPfad
	set fastbootPfad to erstesVorhandene({nachbar & "/fastboot", paketOrdner & "/tools/fastboot", "/opt/homebrew/bin/fastboot", "/usr/local/bin/fastboot"})
	-- Sperrvermerk von macOS an den mitgelieferten Werkzeugen entfernen, sonst verweigert macOS den Start.
	try
		do shell script "xattr -dr com.apple.quarantine " & quoted form of (paketOrdner & "/tools") & " " & quoted form of (paketOrdner & "/platform-tools") & " >/dev/null 2>&1; true"
	end try
	shq("ta start-server >/dev/null 2>&1")
end adbFinden

on erstesVorhandene(kandidaten)
	repeat with k in kandidaten
		try
			if (do shell script "test -x " & quoted form of (contents of k) & " && echo 1 || echo 0") is "1" then return (contents of k)
		end try
	end repeat
	return ""
end erstesVorhandene

-- ───────── Telefon ─────────

on telefonAbwarten()
	repeat
		set zustand to ""
		repeat 10 times
			set progress additional description to my tx("Suche das Telefon …", "Looking for the phone …")
			set zustand to shq("ta get-state 2>/dev/null | tr -d '\\r'")
			if zustand is "device" then exit repeat
			delay 2
		end repeat
		if zustand is "device" then exit repeat
		set liste to shq("ta devices 2>/dev/null")
		if liste contains "unauthorized" then
			set hinweis to my tx("Das Telefon ist angeschlossen, hat die Verbindung aber noch nicht erlaubt.", "The phone is connected but has not allowed the connection yet.") & linefeed & linefeed & my tx("Schau auf das Telefon: Dort steht die Frage „USB-Debugging zulassen?“. Bitte „Zulassen“ bestätigen (am besten mit Haken bei „Immer von diesem Computer“).", "Look at the phone: it asks “Allow USB debugging?”. Please confirm “Allow” (ideally with the tick at “Always allow from this computer”).") & linefeed & linefeed & my tx("Erscheint die Frage nicht: Kabel abziehen, neu einstecken.", "If the question does not appear: unplug the cable and plug it in again.")
		else
			set hinweis to my tx("Der Mac sieht das Telefon noch nicht.", "The Mac cannot see the phone yet.") & linefeed & linefeed & my tx("Bitte prüfen:", "Please check:") & linefeed & my tx("• Telefon ist eingeschaltet und entsperrt.", "• The phone is switched on and unlocked.") & linefeed & my tx("• Kabel steckt direkt am Mac (kein Verteiler). Manche Kabel laden nur – notfalls ein anderes probieren.", "• The cable is plugged straight into the Mac (no hub). Some cables only charge – try another one if needed.") & linefeed & my tx("• Am Telefon: Einstellungen › System › Entwickleroptionen › „USB-Debugging“ ist an.", "• On the phone: Settings › System › Developer options › “USB debugging” is on.") & linefeed & my tx("• Fragt der Mac „Zubehör erlauben?“: „Erlauben“ wählen.", "• If the Mac asks “Allow accessory?”: choose “Allow”.") & linefeed & my tx("• Auf dem Telefon „Zulassen“ bestätigen.", "• Confirm “Allow” on the phone.") & linefeed & my tx("• Nur ein Android-Gerät gleichzeitig anschließen.", "• Connect only one Android device at a time.")
		end if
		activate
		display dialog hinweis buttons {my tx("Abbrechen", "Cancel"), my tx("Erneut versuchen", "Try again")} default button 2 cancel button 1 with title appTitel with icon caution
	end repeat

	set modell to shq("ta shell getprop ro.product.model | tr -d '\\r'")
	if modell does not contain "MP02" then
		activate
		display dialog my tx("Angeschlossen ist „", "Connected is “") & modell & my tx("“ – das ist kein Punkt MP02.", "” – that is not a Punkt MP02.") & linefeed & linefeed & my tx("Dieser Assistent ist nur für das MP02 gedacht und hört hier auf. Es wurde nichts verändert.", "This assistant is only meant for the MP02 and stops here. Nothing was changed.") buttons {my tx("Schließen", "Close")} default button 1 with title appTitel with icon stop
		error number -128
	end if

	set progress additional description to my tx("Telefon gefunden: ", "Phone found: ") & modell & my tx(". Warte, bis es fertig gestartet ist …", ". Waiting until it has finished starting …")
	set versuche to 0
	repeat until shq("ta shell getprop sys.boot_completed | tr -d '\\r'") is "1"
		set versuche to versuche + 1
		if versuche > 150 then error my tx("Das Telefon ist nach 5 Minuten noch nicht fertig gestartet.", "The phone has not finished starting after 5 minutes.")
		delay 2
	end repeat
	set progress additional description to my tx("Telefon verbunden: ", "Phone connected: ") & modell
end telefonAbwarten

-- Sekunden seit dem Start des Telefons; -1, wenn es nicht antwortet.
on laufzeit()
	set roh to shq("ta shell cat /proc/uptime 2>/dev/null | cut -d. -f1 | tr -d '\\r'")
	try
		return roh as integer
	end try
	return -1
end laufzeit

-- Nach einem Start braucht das Telefon 5 Minuten, bis der Akku wieder belastbar ist.
on ruheAbwarten()
	repeat
		set lz to laufzeit()
		if lz >= 300 then exit repeat
		if lz < 0 then
			telefonAbwarten()
		else
			pausieren(300 - lz, my tx("Das Telefon kommt nach dem Start zur Ruhe", "The phone is settling down after starting"))
		end if
	end repeat
end ruheAbwarten

-- ───────── Helfer ─────────

on schritt(nummer, beschreibung)
	set progress completed steps to nummer
	set progress description to beschreibung
	set progress additional description to ""
end schritt

on pausieren(dauer, wortlaut)
	set uebrig to dauer
	repeat while uebrig > 0
		set progress additional description to wortlaut & my tx(" – noch ", " – ") & zeitText(uebrig)
		delay 1
		set uebrig to uebrig - 1
	end repeat
end pausieren

on zeitText(s)
	if s >= 60 then return ((s div 60) as text) & " min " & ((s mod 60) as text) & " s"
	return (s as text) & " s"
end zeitText

on pauseText()
	if pauseSek mod 60 is 0 then
		if pauseSek is 60 then return my tx("1 Minute", "1 minute")
		return ((pauseSek div 60) as text) & my tx(" Minuten", " minutes")
	end if
	return (pauseSek as text) & my tx(" Sekunden", " seconds")
end pauseText

on anzeigeName(datei)
	if datei contains "ankidroid" then return "AnkiDroid"
	try
		return do shell script "echo " & quoted form of datei & " | sed -e 's/\\.apk$//' -e 's/^[0-9]*_//' | awk '{print toupper(substr($0,1,1)) substr($0,2)}'"
	end try
	return datei
end anzeigeName

on weiterDialog(wortlaut)
	activate
	display dialog wortlaut buttons {my tx("Abbrechen", "Cancel"), my tx("Weiter", "Continue")} default button 2 cancel button 1 with title appTitel
end weiterDialog

on zeilen(liste)
	set ausgabe to ""
	repeat with z in liste
		if ausgabe is not "" then set ausgabe to ausgabe & linefeed
		set ausgabe to ausgabe & (contents of z)
	end repeat
	return ausgabe
end zeilen

on gibtEs(pfad)
	try
		return (do shell script "test -e " & quoted form of pfad & " && echo 1 || echo 0") is "1"
	end try
	return false
end gibtEs

on fortschrittOrdner()
	return (POSIX path of (path to home folder)) & "Library/Application Support/MP02 Rebirth"
end fortschrittOrdner

on fortschrittDatei()
	return fortschrittOrdner() & "/fertig.txt"
end fortschrittDatei

-- Vorspann für jeden Shell-Aufruf:
--   $A = adb, $F = fastboot
--   t SEK BEFEHL …  führt BEFEHL aus und bricht ihn nach SEK Sekunden ab (macOS hat kein „timeout“)
--   ta …            adb mit 60 Sekunden Zeitgrenze
on vorspann()
	return "A=" & quoted form of adbPfad & "; F=" & quoted form of fastbootPfad & "; t() { s=$1; shift; \"$@\" & p=$!; ( sleep $s; kill $p ) >/dev/null 2>&1 & w=$!; wait $p; r=$?; kill $w >/dev/null 2>&1; return $r; }; ta() { t 60 \"$A\" \"$@\"; }; "
end vorspann

-- Ruft Funktionen aus gemeinsam.sh auf (dieselbe Logik wie installer.sh). „adb“ ist dort unser adb mit Zeitgrenze.
on gem(aufruf)
	set innen to vorspann() & "adb() { ta \"$@\"; }; . " & quoted form of (paketOrdner & "/gemeinsam.sh") & " && { " & aufruf & "; }"
	return shq("MP02_SPRACHE=de LISTE=" & quoted form of (paketOrdner & "/apps.txt") & " /bin/bash -c " & quoted form of innen)
end gem

-- Shell-Aufruf mit Fehler bei Misserfolg. grenze = Sekunden, nach denen AppleScript selbst aufgibt.
on sh(befehl, grenze)
	with timeout of grenze seconds
		return do shell script vorspann() & befehl
	end timeout
end sh

-- Shell-Aufruf, der nie einen Fehler wirft: bei Misserfolg kommt "" zurück.
on shq(befehl)
	try
		return sh(befehl, 900)
	end try
	return ""
end shq
