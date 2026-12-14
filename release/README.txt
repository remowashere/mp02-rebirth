MP02 Rebirth – Setup
====================

What is this?
New apps and settings for the Punkt MP02. Unofficial, not made by Punkt.
The assistant installs everything onto the phone step by step and asks
before every important change. Takes about 45 minutes.
The apps follow the phone's language (English or German); the assistant
speaks German if your Mac is set to German, otherwise English.

Requirement: an unlocked phone
Punkt's stock firmware does not accept your own apps (message
INSTALL_FAILED_NOT_SUPPORT). First unlock the bootloader, boot lk2nd and
patch out the install gate in services.jar. Guide by remowashere:
https://github.com/remowashere/punkt-mp02-gen1-unlock
The assistant checks this at the start and stops if the gate is still active.

How to (Mac)
1. Unpack this folder completely and keep it together.
2. Charge the phone (at least 60 %) and have the cable ready.
3. Double-click “MP02 einrichten” (the program, not the .command file).
4. Follow the windows. You can cancel at any time; starting again
   continues where you left off.
5. Afterwards the first-time setup starts on the phone by itself (time,
   Wi-Fi, home, weather, calendar, speed dial, alarms …), keys only.
   Again any time: menu › First-time setup.

If macOS refuses to open the program
macOS does not know the developer and blocks the first start.
- Right-click (or ctrl-click) “MP02 einrichten” › “Open” › “Open”.
- If there is no “Open”: System Settings › Privacy & Security,
  choose “Open Anyway” at the very bottom.
This is only needed the first time.

If the assistant cannot find the “apps” folder
It then asks for the folder. Simply choose this unpacked folder.

Undo everything
Open “MP02 einrichten” again and choose “Undo everything”
in the first window.

Linux (or if the program does not start at all)
Run “MP02 einrichten.command” or installer.sh in the Terminal.
Undo: deinstallieren.sh
Language of the messages: set MP02_SPRACHE=en or MP02_SPRACHE=de to override.

More
ANLEITUNG.md        – how to use the phone (German)
ANLEITUNG-SYSTEM.md – optional system repairs (advanced users only)
LICENSES.txt        – licences of the bundled third-party programs
