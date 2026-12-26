# Anima

**A launcher for Android head units, for any car.** Your own car in 3D, maps with turn-by-turn directions, music, apps side by side, and what the car's sensors say, on one screen that fits every size.

[Bahasa Indonesia](README.id.md) · [Map your car](docs/SENSORS.md) · [All documentation](#documentation)

![The home screen at night](docs/images/home.webp)

| Driving | The car's condition |
|---|---|
| ![Driving with the map beside the 3D road](docs/images/drive.webp) | ![Tyre pressure, temperatures and fuel around the 3D car](docs/images/car.webp) |
| **Parking and 360** | **Settings beside the map** |
| ![Rear camera, view from above and distances](docs/images/parking.webp) | ![Choosing the car, its model and colour](docs/images/settings.webp) |

## What it does

- **Your car in 3D.** Six models come along, or bring your own `.glb`. Doors, lamps, wheels and steering move with the real ones.
- **Reads the car.** CAN box, Android Automotive, OBD-II, broadcasts of the head unit, or a small computer on the CAN bus. It only reads: Anima never writes to the CAN bus.
- **Navigation** without an account, also offline: roads of 236 countries with their lanes, flyovers and underpasses, and a voice. Signs and toll gates come as packs for each country; Indonesia is built in.
- **Up to five views side by side**: map, music, climate and other apps, also on Android 12 and newer.
- **Cards, dock, steering wheel buttons, units, theme, opening logo**, all to your liking. Automatic or manual gearbox, wheel on the left or right.
- **Runs on slow units.** Graphics from *Saver* to *High*, chosen automatically. Android 6 and newer, ARM and x86, 32 and 64 bit, wide, square and upright displays.
- **Reversing on the same 3D car.** It turns until it is seen from above, with the distances and the 360 picture around it and the rear camera beside it. With the turn signal the side camera comes above the car, on the driver's side. And a dashcam.

## Install

1. Download the APK from [Releases](../../releases/latest). `universal` runs on every unit; the smaller ones are for `arm64-v8a` (most units since 2019), `armeabi-v7a`, `x86_64` and `x86`.
2. Copy it to a USB stick and open it in the unit's file manager, or install it from a computer: `adb install -r anima-universal.apk`
3. Open Anima. It asks for your car, the side of the wheel and the country.
4. If you like it, make it the home screen under *Settings → Apps*. Should it ever fail to open three times in a row, the unit's own launcher comes back by itself.
5. New versions come from the same releases: *Settings → About* says when there is one, shows what changed and installs it.

To look around without a car, switch on *Demo mode* under *Settings → Car*.

### Turn on ADB debugging

**Do this first if you want sensors or apps side by side.** ADB is the simplest way to hear everything that the head unit knows about the car, and newer Android versions show other apps inside a launcher only through it.

1. On the head unit: *Settings → About → tap **Build number** seven times*. Some makers ask for a code; the seller knows it.
2. *Developer options → **USB debugging***, and *Wireless debugging* or *ADB over network* if it is there.
3. On a computer in the same Wi-Fi, with [platform-tools](https://developer.android.com/tools/releases/platform-tools):
   ```
   adb connect 192.168.1.50:5555
   adb shell pm grant id.anima android.permission.READ_LOGS
   ```
   with your unit's address. The second line lets Anima read the CAN box in the system log.

Anima leads you there, too: *Settings → Sensors → Map with AI over ADB*. Mapping needs a computer; the launcher has no screen for it.

> Leave network debugging on only in a network that is yours. Whoever is in it could reach the unit.

## Map your car

Look first whether somebody has done it: *Settings → Car → Change*. There are also the cars that NWD and FYT head units list in their own CAN app, read as that app reads them and [not tried in a car](docs/SENSORS.md#cars-from-the-head-units-own-list). If not, it takes an evening:

```
python tools/probe.py doctor        # is everything connected?
python tools/probe.py scan          # who speaks when a door opens?
python tools/probe.py record door_fl off
python tools/probe.py record door_fl on
python tools/probe.py find door_fl
```

[docs/SENSORS.md](docs/SENSORS.md) explains every step. **With an AI assistant** such as Claude Code, open this folder and say *"map my car"*. It follows [docs/AI_MAPPING.md](docs/AI_MAPPING.md): it asks you to open a door or shift a gear, shows what it found, and keeps nothing before you say yes.

What does not exist in your car is switched off, not deleted. What Anima has no place for yet becomes a card of its own.

## Documentation

| | |
|---|---|
| [SENSORS](docs/SENSORS.md) | reading logs, sensors and the CAN bus |
| [AI_MAPPING](docs/AI_MAPPING.md) | the same together with an AI |
| [PROFILES](docs/PROFILES.md) | the file that describes a car |
| [MODELS](docs/MODELS.md) | your own 3D model |
| [CAMERAS](docs/CAMERAS.md) | cameras, 360, parking sensors |
| [STEERING_KEYS](docs/STEERING_KEYS.md) | buttons on the steering wheel |
| [COUNTRIES](docs/COUNTRIES.md) | offline roads and signs |
| [DASHCAM](docs/DASHCAM.md) | films and incidents |
| [PERFORMANCE](docs/PERFORMANCE.md) | slow units |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | how the code is built |
| [RELEASING](docs/RELEASING.md) | signing and releases |
| [Catalog](catalog/README.md) | handing in your car |

## Build

JDK 17 or newer and the Android SDK (platform 36):

```
git clone https://github.com/nazrielnr/anima.git
cd anima
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-universal-debug.apk
adb shell am start -n id.anima/.HomeActivity --ez demo true
```

On Windows, `gradlew.bat`. Tests: `./gradlew testDebugUnitTest lintDebug`.

## What has been tried, and what has not

Anima grew out of launchers for a Chevrolet Trax (NWD unit, Android 10) and a Geely EX2 (factory unit), whose sensors were compared with the instruments. The universal version has been tried on an emulator with Android 14 in many sizes, with a played car. Reports from real units are very welcome, above all about cameras, steering wheel buttons and Android 6 to 9.

## Safety

Set up and map only while standing. Speed, distances and warnings in Anima are a convenience; the car's own instruments and your eyes count.

## Privacy

No account, no advertising, no statistics. Searching a place asks [Photon](https://photon.komoot.io), the weather [Open-Meteo](https://open-meteo.com), the map [OpenFreeMap](https://openfreemap.org), road data [BRouter](https://brouter.de). They get what the question needs, such as the place on the map. Everything else stays on the unit.

## Contributing

Mapped cars, translations, models and code: [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

[Apache License 2.0](LICENSE). Mappings in the catalog are [CC0](https://creativecommons.org/publicdomain/zero/1.0/). Map data © OpenStreetMap contributors (ODbL). Everything that others have made is listed in [THIRD_PARTY.md](THIRD_PARTY.md). Names and logos of car makers belong to their owners; Anima is not connected with any of them.
