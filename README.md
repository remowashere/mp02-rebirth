# MP02 Rebirth

> **This fork adds [Bold](bold/README.md)**, an alternative home screen with a six-slot app grid and five faces.
> Everything else follows [moschle/mp02-rebirth](https://github.com/moschle/mp02-rebirth).
>
> ![Bold: five faces](bold/screens/faces.png)
> ![Bold: app grid, options, index and search](bold/screens/grid.png)

Replacement apps and fixes for the **Punkt MP02** (1st generation, Android 8.1) keypad phone.
The goal: keep Punkt's design (layout, sounds, the dove), replace the buggy stock apps with lean ones,
and add a few new ones – with battery life as the first rule. All apps are in **English and German** and follow the
phone's language (see [Languages](#languages)).

> **Status: preview – testers wanted.** All apps build, but several core apps (home screen, phone, contacts,
> messages, alarm clock, notes) have **never run on a real MP02**. Please only try this if you can recover your
> phone yourself, and report what you find (see [CONTRIBUTING.md](CONTRIBUTING.md) and [TESTING.md](TESTING.md)).

## What it is

| Folder | App | Purpose |
|---|---|---|
| `start/` | Start | Home screen in Punkt's layout, without the always-on motion sensor |
| `telefon/` | Telefon | Dialer, call log, in-call screen (up/down = volume) |
| `kontakte/` | Kontakte | Contacts with T9 search, favourites, speed dial 2–9 |
| `nachrichten/` | Nachrichten | Default SMS app: drafts, templates, line-by-line editing (MMS only notified) |
| `wecker/` | Wecker | Alarms (fade-in, pre-alarm, snooze), timer, stopwatch, bedtime, "Guten Morgen" |
| `notizen/` | Notizen | Plain .txt notes in `/sdcard/Notizen` |
| `kalender/` | Kalender | CalDAV (iCloud) calendar with reminders |
| `karte/` | Karten | Maps and departures in one app: dark map, search for places and stops, walking routes, journeys by bus and train on the map (Transitous, real-time), departure boards |
| `wetter/` | Wetter | Weather via Open-Meteo |
| `hoeren/` | Hören | Audiobooks, podcasts, radio |
| `fokus/` | Fokus | Breathing, meditation, pomodoro, ambient sound loops |
| `diktat/` | Diktat | Voice memos |
| `karten/` | Anki | Flashcards through AnkiDroid's public API |
| `tickets/` | Tickets | Wallet passes (.pkpass) offline |
| `codes/` | Codes | TOTP two-factor codes, offline |
| `listen/` | Listen | Shared lists – needs your **own** server (`server/api.php`), off by default |
| `frage/` | Frage | Questions to Claude – needs your **own** server, off by default |
| `chat/` | Chat | Signal, Telegram & Co. through your **own** Matrix server and `server/mp02-gateway`, off by default |
| `helfer/` | Helfer | Brightness, quiet mode, colours, key help, ear detection during calls; **first-time setup** (own menu entry) |

`apps.txt` is the single list of apps that all scripts read. `common/` holds the shared UI and helpers.
The former separate departures app (`abfahrten/`) is now part of Karten; the setup assistant removes the old app.

### Stages

0. **Unlock first (required, also for the apps).** Punkt's stock firmware is a `user` build and refuses
   `adb install` with `INSTALL_FAILED_NOT_SUPPORT` – a gate in `PackageManagerShellCommand.isAllowed()` in
   `services.jar`. *An earlier version of this README claimed stage 1 needs no unlock; that was wrong.*
   GitHub user **remowashere** found and documented the full unlock chain (MIT):
   <https://github.com/remowashere/punkt-mp02-gen1-unlock> – unlock the bootloader, build lk2nd 23.1 for the MP02 with
   `scripts/patch_lk2nd_dtb.py`, patch the gate in `services.jar`. Our `lk2nd.img` is byte-identical to that build
   (SHA-256 `2566be7d3c6a624f8bb9c876a01676c415141852d7626614c7967920679938f7`). Thank you!
1. **Stage 1 – apps and settings.** Install the apps over USB (adb) on the unlocked phone. Reversible
   with `release/deinstallieren.sh` or "Alles rückgängig machen" in the setup assistant.
2. **Stage 2 – system fixes (advanced, risky).** Scripts in `sys/`, `overlay/` and `patch/` modify images of
   **your own phone** (German translations as overlays, touch-mode and Doze fixes, launcher/lock-screen tweaks,
   new boot animation). Needs an unlocked bootloader, lk2nd and your own backup. See
   [release/ANLEITUNG-SYSTEM.md](release/ANLEITUNG-SYSTEM.md). A mistake can cause a boot loop.

## Install (stage 1)

0. Unlock the phone and patch the install gate (see [Stages](#stages)). The installer test-installs the smallest app
   first and stops with a link to the guide if it sees `INSTALL_FAILED_NOT_SUPPORT`.
1. Build a release package (see below) or use one published on the releases page.
2. On the phone: *Settings › About › tap "Build number" 7×*, then enable *USB debugging*.
3. Battery ≥ 60 %, phone connected by cable.
4. macOS: double-click **"MP02 einrichten"**. Linux/macOS terminal: `bash installer.sh` in the unpacked package.
   The assistant installs the apps one by one with pauses (the aged MP02 batteries dislike load peaks),
   grants permissions and optionally makes the new home screen, dialer and SMS app the defaults.
5. On the phone the **first-time setup** (Helfer › Ersteinrichtung) then starts by itself, once: time zone, Wi-Fi,
   home address, weather places, iCloud calendar, DAVx5, speed dial, alarms and bedtime, AnkiWeb login, key help
   and colours – keypad only, each step skippable with Back. It opens the existing screens of each app and writes
   `/sdcard/MP02/eingerichtet.txt` at the end.

Developers can also run `bash einrichten.sh` from the repository after building the apps.

## Build

No Gradle. Each app is built with `bash <app>/build.sh` (aapt2 → javac → d8 → zipalign → apksigner).

Requirements:
- JDK 17 (`JAVA_HOME`), Android SDK with `platforms/android-27` and `build-tools/34.0.0`
  (`ANDROID_SDK`, default `./sdk`). A stub for `LambdaMetafactory` is generated automatically.
- `tickets/` additionally needs `tickets/libs/zxing-core.jar` (ZXing core 3.3.x, Apache-2.0, from Maven Central).

Signing: on the first build `common/schluessel.sh` creates a **debug keystore** in `keys/debug.jks` with a random
password in `keys/keypass` (both git-ignored). To use your own key set `MP02_KEYSTORE`, `MP02_KEYPASS` and
optionally `MP02_KEY_ALIAS` (default `mp02`). All apps must be signed with the same key, and updates only install
over apps signed with the same key.

```sh
bash start/build.sh                 # one app -> start/build/start.apk
bash release/bauen.sh 0.1           # all release apps -> release/dist/mp02-rebirth-0.1.zip
bash pruefen.sh                     # build everything, compiler warnings -> pruefung.txt
```

Optional for the package: `ANKIDROID_APK=<path>` (needed by the Anki app), `LK2ND=<path>` (stage 2 only).

### Own server (optional)

`Listen` and `Frage` talk to a server **only** if `/sdcard/MP02/server.txt` contains its URL; without that file
they stay offline. `server/api.php` is a small PHP endpoint you can host yourself (data directory via `MP02_DATA`,
access token file, optional Anthropic API key). `einrichten.sh` can push the URL and token
(`MP02_SERVER`, `MP02_TOKEN_FILE`).

`Chat` talks only to `server/mp02-gateway`, a small Go service next to your own Matrix homeserver (with bridges for
Signal, Telegram …). It is a verified session of your account, decrypts on your server and gives the phone a tiny
JSON API behind HTTPS; the phone gets only a revocable token, never your Matrix login. Without
`Download/mp02_chat.txt` (URL and token, optionally a Cloudflare Access service token) the app stays offline.
Setup: [`server/mp02-gateway/README.md`](server/mp02-gateway/README.md).

### Boot animation

The dove animation is drawn by `extern/boot/taube.py`. Its sound comes from Punkt's original animation, which is
**not** in this repository: `sys/taube_bauen.sh` pulls `/system/media/bootanimation.zip` from your own phone,
takes `part1/audio.wav`, renders the frames and writes `sys/build/bootanimation.zip`.

## Languages

Every app has its texts in `<app>/res/values/strings.xml` (English, the default) and
`<app>/res/values-de/strings.xml` (German); the phone's language decides which one is shown. The installer and the
macOS assistant follow the language of the Mac (German or English).

**Adding a language** (e.g. French, `fr`): copy `res/values/strings.xml` to `res/values-fr/strings.xml` in every app
listed in `apps.txt`, translate only the texts (keep the `name="…"` keys, placeholders like `%1$s` and the number of
items in lists), then run `python3 tools/check_strings.py` until it prints `OK`. Details in
[CONTRIBUTING.md](CONTRIBUTING.md).

## Disclaimer

MP02 Rebirth is an independent hobby project. It is **not affiliated with, endorsed by or supported by Punkt Tronics AG**.
"Punkt" and "MP02" are used only to describe the device this software runs on.
**No Punkt software is distributed here**: the repository contains only original source code. Scripts that change
system components work on files read from *your own* device, and those files must not be published.
Use at your own risk – there is no warranty (see the license).

## License

GPL-3.0-or-later, see [LICENSE](LICENSE). Bundled third-party files are listed in
[release/LICENSES.txt](release/LICENSES.txt) (Noto Sans font, Apache-2.0).
