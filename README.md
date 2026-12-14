# Bold

**A bold home screen for the Punkt MP02.** Big type, a six-slot app grid you
drive with the number keys, and five faces for the idle screen.

![Five faces: Swiss, Instrument, Daily, Signature, Adaptive](bold/screens/faces.png)
![App grid, options, index and search](bold/screens/grid.png)

Bold is an alternative to **Start**, MP02 Rebirth's own launcher. Start stays
close to Punkt's original home screen; Bold goes its own way. Both can be
installed side by side, so you choose.

|  |  |
|---|---|
| App | **Bold** · package `gh.remowashere.bold` |
| Phone | Punkt MP02 (1st generation), Android 8.1 Go, 320×240, keys only |
| Needs | the MP02 Rebirth apps (Bold builds from this repository) |
| Online | never: Bold reads what is already on the phone |

### Built on MP02 Rebirth

This repository is a fork of [**MP02 Rebirth**](https://github.com/moschle/mp02-rebirth) by Moritz
Schlenstedt: replacement apps for the MP02 (phone, contacts, messages, alarm, calendar, chat and more)
and the tools to install them. Bold lives in [`bold/`](bold/); every other folder is Rebirth, kept in
step with upstream. For the Rebirth apps, their status and how to install them, read
[its README](https://github.com/moschle/mp02-rebirth#readme).

---

## The idle screen

The home screen shows a face. Pick one in the status menu:
**▲** → *Face: …* → **OK** moves to the next face → **Back**.

| | Face | What it is for |
|---|---|---|
| ![](bold/screens/01-face-swiss.png) | **Swiss** | Calm and typographic: time, date, one line with what is new. |
| ![](bold/screens/02-face-instrument.png) | **Instrument** | A dashboard: battery, inbox and the weather as readings, plus a status bar. |
| ![](bold/screens/03-face-daily.png) | **Daily** | Your day: the weather and the next appointment with its title. |
| ![](bold/screens/04-face-signature.png) | **Signature** (default) | Bold hours, thin minutes; what is new and the next appointment. |
| ![](bold/screens/05-face-adaptive.png) | **Adaptive** | Only the clock when nothing is going on; an inbox or "Up next" when something is. |

A face never shows an empty field: what is missing is left out (Instrument
falls back from the weather to the next alarm to the signal).
A crossed-out bell in the top right means the phone is silent
(hold **#** to toggle).

### Where the data comes from

| Shown | Source |
|---|---|
| Unread messages, missed calls | SMS and call log; Chat sends its count as `BADGE_COUNT_UPDATE` (Android Go allows no NotificationListener) |
| Next appointment | the phone's calendar, next 36 hours (`READ_CALENDAR`, e.g. DAVx⁵) |
| Weather | `/sdcard/MP02/wetter.txt`, written by the Wetter app whenever it loads; ignored after 3 hours |
| Next alarm | Android's alarm clock |
| Battery, network, signal | the phone itself |

---

## The app grid

Press **Punkt** (the centre key) on the home screen.

![App grid, options, index and search](bold/screens/grid.png)

Six apps per page, each on a fixed slot that matches the keypad:

```
 ┌───┬───┬───┐
 │ 1 │ 2 │ 3 │      1–6   open the app on that slot
 ├───┼───┼───┤      OK    open the selected app (▲▼ move)
 │ 4 │ 5 │ 6 │
 └───┴───┴───┘
   7   8   9        7 ← previous page · 8 search · 9 next page →
 *   0   #          * favourite · 0 index · # options
```

| Key | In the grid |
|---|---|
| **1–6** | open the app on that slot |
| **▲ ▼ / OK** | move the selection / open it |
| **7 / 9** | previous / next page (wraps around) |
| **8** | T9 search: type with 2–9, **Back** deletes, **OK** opens |
| **0** | index: all pages at a glance, plus *Hidden & system* |
| **\*** | favourite on / off (star on the tile) |
| **#** | options for the selected app |
| **Back** | leave search, index or options; otherwise back home |

**Options** (`#`):

1. Favourite / remove from favourites
2. Move: then **1–6** (or **7 / 9** for another page) picks the new slot, a dashed
   preview shows the swap, **OK** places it
3. Hide: the app moves to *Hidden & system*
4. App information (Android's app settings)

**Other apps.** The grid holds the Rebirth apps. Everything else (DAVx⁵,
Punkt's own apps, hidden apps) is in **0 → Hidden & system**. Hold **OK** on
an app there to add it to the grid.

**Counters.** An amber number on a tile is that app's unread count.

---

## Install

You need a Mac or PC with `adb` and the MP02 Rebirth build setup
(see [MP02 Rebirth](https://github.com/moschle/mp02-rebirth#readme) and [ANLEITUNG.md](ANLEITUNG.md)).

```sh
BUILD_TOOLS=36.0.0 JAVA_HOME=/opt/homebrew/opt/openjdk@17 bash bold/build.sh   # → bold/build/bold.apk
adb install -r bold/build/bold.apk
adb shell pm grant gh.remowashere.bold android.permission.READ_CALENDAR
```

**Make Bold your home screen.** Press Home on the phone, select *Bold* and then
*Always*. The MP02 has no left/right key to reach *Always*, so tap it from
the computer: take a screenshot, then `adb shell input tap <x> <y>`.

**Back to Start:** Settings → Apps → Bold → clear defaults, then press Home and
choose Start.

**Weather:** give Wetter storage access once
(`adb shell pm grant de.schlenstedt.mp02.wetter android.permission.WRITE_EXTERNAL_STORAGE`)
and open it; from then on it shares the weather with Bold.

### Screenshots with demo data

```sh
adb shell am start -n gh.remowashere.bold/.Bold --ez demo true --ei gesicht 0   # 0–4: Swiss … Adaptive
```

Demo data is marked "DEMO" and ends with the next press of Home.

---

## Notes

- Bold is a copy of Start's code (`Start.java`, kept close to the original with
  a few hooks) plus `Bold.java` (faces, data), `Raster.java` (grid),
  `Gesichter.java` (drawing the faces), `Menue.java` and `Zaehler.java`.
- Settings are saved with `commit()`, not `apply()`: Android Go kills the
  launcher before an `apply()` reaches the disk.
- Bold keeps its own settings; favourites and slots do not carry over from Start.
- The phone's time zone comes from the mobile network. Without a SIM it may stay
  on GMT, and times (also of appointments) are then off.
- Not yet tested: an incoming call or emergency call while Bold is home, and a reboot.
- Icons: [Lucide](https://lucide.dev), ISC licence (`bold/ICONS-LICENSE-ISC.txt`).
