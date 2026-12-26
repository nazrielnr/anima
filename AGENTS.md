# For AI assistants

Anima is an Android launcher for car head units: Java 17, no UI framework, custom drawing, OpenGL ES 3 and MapLibre.

- "Map my car", "read my sensors", "this sensor belongs there": follow [docs/AI_MAPPING.md](docs/AI_MAPPING.md) exactly. It keeps the user in the loop.
- "The signs in my country are different": change `catalog/countries/roadsigns.json`, not the code ([docs/COUNTRIES.md](docs/COUNTRIES.md)).
- Profiles are described in [docs/PROFILES.md](docs/PROFILES.md), sources of signals in [docs/SENSORS.md](docs/SENSORS.md).

## Rules

- Nothing is ever written to the CAN bus or a control unit.
- What does not work in one car is switched off (`off` in its profile, `Switch` in the code), never deleted.
- Classes whose comment says "No Android classes" stay that way: they are tested on the PC.
- Every sentence the user reads is Indonesian in the code and goes through `Lang.t` or `Lang.f`.
- `tools/rules.py` does the same as `Framing`, `Rule` and `Finder`. Change both or neither.
- Settings take effect without starting the screen anew (`HomeActivity.apply`).

## Build and try

`./gradlew assembleDebug`, then `adb install -r app/build/outputs/apk/debug/app-universal-debug.apk` and
`adb shell am start -n id.anima/.HomeActivity --ez demo true`. Look at the result on a screen before calling it done.
