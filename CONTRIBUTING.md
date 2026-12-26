# Contributing

Everything helps: a mapped car, a translation, a 3D model, a report from a head unit that nobody here has. You may write in English or in Bahasa Indonesia.

*Boleh menulis dalam Bahasa Indonesia, baik di issue maupun pull request.*

- [Your car](#your-car)
- [A translation](#a-translation)
- [A bug](#a-bug)
- [Code](#code)

## Your car

The most useful thing of all. Map it once and everybody with the same car and head unit can choose it from the list.

1. Map it: [docs/SENSORS.md](docs/SENSORS.md), or with an AI [docs/AI_MAPPING.md](docs/AI_MAPPING.md).
2. Hand it in from the launcher under *Settings → Car → Choose your car → Share my car*, or as a pull request: [catalog/README.md](catalog/README.md).

Say honestly what you have compared with the instruments. A mapping that reads the speed and the doors right is worth more than one that claims to know everything.

Before you hand anything in, look for what is yours alone: chassis number, places you have been to, network addresses, factory codes. `python tools/cars.py` looks for them, too, but cannot know all.

## A translation

```
python tools/lang.py new de      # begins app/src/main/assets/lang/de.json with all sentences
python tools/lang.py todo de     # what is still missing
python tools/lang.py check       # does it fit the code?
```

The keys are the Indonesian sentences of the code; read `en.json` beside them if you do not speak Indonesian. `%s` and `%d` have to stay, in the same number. Sentences stand on small cards, so shorter is better. What is missing stays Indonesian on the screen and does no harm.

## A bug

Open an issue with the form. What helps most: the head unit and its Android version (*Settings → About*), a photo or film of the screen, and what you did just before. For everything with the car's signals add what `python tools/probe.py doctor` says.

## Code

You need JDK 17 or newer and the Android SDK (platform 36). An emulator is enough for nearly everything:

```
./gradlew assembleDebug testDebugUnitTest lintDebug
adb install -r app/build/outputs/apk/debug/app-universal-debug.apk
adb shell am start -n id.anima/.HomeActivity --ez demo true
```

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) tells where what is. Some rules, all of them for a reason:

- **Nothing is written to the CAN bus or to a control unit.** A pull request that does will not be merged.
- What does not work in some car is switched off there (`off` in the profile, `Switch` in the code), not removed for all.
- Classes whose comment says "No Android classes" stay that way: they are tested on the PC.
- What the user reads is Indonesian in the code, goes through `Lang.t` or `Lang.f`, and has its English sentence in `en.json`.
- `tools/rules.py` does the same as `Framing`, `Rule` and `Finder`. Change both or neither.
- Settings take effect at once, without starting the screen anew.
- Look at it on a wide, a small and an upright screen, by day and by night, with the wheel on both sides:
  ```
  adb shell wm size 1024x600 && adb shell wm density 160
  adb shell wm size 1080x1920 && adb shell wm density 240
  adb shell wm size reset && adb shell wm density reset
  ```
- When you have changed how views open, close or move, let `Storm` try it (see the architecture page).

Working with an AI assistant is fine; [AGENTS.md](AGENTS.md) tells it these rules. You answer for what it writes, so read and try it first.

One pull request for one thing, with a picture if something looks different. By handing it in you agree that it is published under the Apache License 2.0, and mappings under CC0.
