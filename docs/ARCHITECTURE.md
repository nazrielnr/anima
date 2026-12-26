# How Anima is built

Java 17, Android 6 and newer, no UI framework. The launcher is one activity; almost everything on it is drawn by hand on a `Canvas` and an OpenGL ES 3.0 surface, with MapLibre below for the map. That keeps it at 60 pictures a second on units with little memory, and one motion moves everything together.

- [From the car to the screen](#from-the-car-to-the-screen)
- [The screen](#the-screen)
- [Views side by side](#views-side-by-side)
- [Other apps inside the launcher](#other-apps-inside-the-launcher)
- [Settings](#settings)
- [Why targetSdk is 28](#why-targetsdk-is-28)
- [Where to change what](#where-to-change-what)

## From the car to the screen

```
profile (JSON) ─► sources ─► CarSignals ─► Fusion ─► CarState ─► all painters
                  log, settings, broadcast, nwd,
                  property, obd, network
```

A **profile** names the sources and the rules that turn messages into signals ([PROFILES.md](PROFILES.md)). Each `Source` listens to one of them and never writes to the car. `Fusion` decides whom to believe when two know the same signal: the first in the profile that is still heard. `CarState` is what the painters read; a number that nobody tells is `NaN` and is not shown. `Vehicle.now` holds what does not change while driving, such as the tank size. `Switch` holds what is switched off.

A signal without a field of its own lands in `CarState.more`; `Extra` gives it a name, a unit and limits, and `Reading` makes it a card.

## The screen

| Class | Does |
|---|---|
| `Screen` | from the display's pixels to the measure of the layout. Every size and shape goes through it, so nothing else asks for the resolution |
| `Stage` | all motion, one step per frame: edge, camera, doors, lamps, card pages |
| `CarView`, `CarScene`, `RoadScene` | the 3D picture on its own thread |
| `HudView` with `HudPainter`, `StatusPainter`, `CardPainter`, `NavPainter` | what lies above it |
| `Bar` | where each thing in the status bar stands |
| `Dock`, `Foot` | the bar at the foot, and the map and road that go on behind it, out of focus |
| `CarRoom`, `ParkRoom`, `TurnCard` | what lies over the 3D car while its condition, a parking place or a turn is looked at |
| `MapPane` | the map |
| `SidePanel` with `SettingsView`, `AppsView` | what slides in from the side. A page is a list of calls to `Sheet` |
| `Quality`, `Tuner` | how much is drawn, see [PERFORMANCE.md](PERFORMANCE.md) |
| `Flip` | mirrors the layout for cars with the wheel on the left |

`Stage`, `Panes`, `Bar`, `Quality`, `Fusion`, `Rule`, `Finder`, `EyeMath` and others contain no Android classes. They are tested on the PC, so `./gradlew testDebugUnitTest` covers most of the logic without a device.

## One car

There is only one 3D car, and whatever it is looked at for, it is that one which turns. `Stage.look` says what for: `PLAIN` as always, `CONDITION` from close by with lines to tyres, doors and engine, or `ABOVE` from over its roof. `Stage.film` says how much of the screen a camera takes beside it, with the same edge between them that map and apps have. The views over the car (`CarRoom`, `ParkRoom`) draw no car; they ask `CarCamera.project` where its parts are on the screen.

The card of the turn signal belongs to the car's part as well: `Stage.lay` gives it the shape of the camera's picture and the width that part has at first, from where the edge will rest and not from where it is on its way. While driving the car goes down by its height; a standing one keeps its size, and `Stage.makeWay` moves it aside.

## Views side by side

`Panes` keeps two things apart: what is **wanted** and what is **seen**. A touch changes only the first, at once. Each frame `step()` brings the second a little closer, in one of four ways:

| | When |
|---|---|
| slide | a view comes beside others, or leaves them |
| fade | one view takes the place of another, and an app is opened from the drawer |
| over | settings or the drawer slide over what is there |
| home | the car takes the whole screen |

The drawer and the settings are never squeezed in: they stand beside the others only where they get at least `Panes.PANEL` and each of the others `Panes.LEAST`. On a smaller screen they take the place of all of them (`Panes.covers`), and what stood there is back as soon as they are closed.

So it does not matter what is touched while something still moves: the new wish counts from wherever everything happens to be, and there is no queue of animations to get out of step. The map is one of the views. It is only covered once another view stands completely in front of it, and it runs again before the first pixel of it is seen.

`Storm` checks this. In a debug build it opens, closes, pulls and turns back at random, far faster than a hand, and looks after each round whether everything is where it belongs:

```
adb shell am start -n id.anima/.HomeActivity --ez demo true --ei storm 15 --ei seed 1
adb logcat -s AnimaStorm
```

The same seed does the same again.

## Other apps inside the launcher

Android lets only the system and adb's shell show an app on a display that an app has made. So a small helper process does it, started by the unit's own adb, by root, or by [Shizuku](https://shizuku.rikka.app):

| Android | Helper | How |
|---|---|---|
| 6, 7 | none | apps open on the full screen |
| 8 to 10 | `Butler`, as the system user where the unit allows it | virtual display with touches passed on |
| 11 and newer | `Valet`, as the shell | the same with the calls of newer versions |

`Helper` finds the way, `Door` lets the helper in and nobody else, and `GuestView` shows the pictures. Where no way is open, or an app refuses, it opens on the full screen instead. The user has to allow it once under *Settings → Apps*.

## Settings

`Settle` puts them into force and `HomeActivity.apply` tells each part what has changed. Nothing starts the screen anew. A new setting needs a key in `Prefs`, a line in `SettingsView`, and a place that reads it.

## Why targetSdk is 28

Three things that a head unit needs stop working for apps that target Android 10 or newer: switching Wi-Fi, starting activities on the launcher's own displays through the older calls, and writing films to a USB stick by its path. Anima runs on current Android versions all the same (tested on 14). It cannot be published in the Play Store with it, which does not matter for head units: they rarely have one, and launchers are installed by file.

## Where to change what

| I want to | Look at |
|---|---|
| map a sensor | [SENSORS.md](SENSORS.md), no code needed |
| add a kind of source | `Source`, `CarSignals`, and `tools/probe.py` |
| add a card | `Deck`, `CardPainter` |
| add a view like music or climate | `Room`, `Rooms` |
| show something around the car | `CarRoom`, `ParkRoom`, `Stage.look` |
| add a button action | `Act`, `HomeActivity.act` |
| add a car brand | `assets/brands.json`; a name is enough, `path` is a 24 x 24 SVG path |
| add a language | `python tools/lang.py new de`, then fill in `assets/lang/de.json` |
| draw a road sign as in my country | `Country`, `SignPainter`, `tools/countries.py` |
