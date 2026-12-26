# What others have made

Anima itself is under the [Apache License 2.0](LICENSE), mappings in the [catalog](catalog/README.md) are CC0. All of the following keeps its own licence. The texts come with the app: *Settings → About → Licences and data sources*, from [licences.txt](app/src/main/assets/licences.txt).

## Libraries

| | Licence |
|---|---|
| [MapLibre Native for Android](https://github.com/maplibre/maplibre-native) 11.13.5 | BSD 2-Clause |
| [MapLibre Gestures](https://github.com/maplibre/maplibre-gestures-android) | BSD 2-Clause, parts Apache 2.0 |
| [MapLibre Java](https://github.com/maplibre/maplibre-java) (geojson, turf) | MIT |
| [BRouter](https://github.com/abrensch/brouter) 1.7.11, as `app/libs/brouter-core-1.7.11.jar` | MIT |
| [Shizuku API](https://github.com/RikkaApps/Shizuku-API) 13.1.5 | MIT |
| [desugar_jdk_libs](https://github.com/google/desugar_jdk_libs) 2.1.5, parts of OpenJDK for Android 6 | GPL 2.0 with the Classpath Exception, which allows its use in programs under other licences |
| [OkHttp](https://github.com/square/okhttp), [Okio](https://github.com/square/okio), [Gson](https://github.com/google/gson), [Timber](https://github.com/JakeWharton/timber), ListenableFuture of Guava | Apache 2.0 |
| Kotlin standard library, kotlinx.coroutines, AndroidX | Apache 2.0 |

The last two rows come along with MapLibre.

## Files in this repository

| File | From | Licence |
|---|---|---|
| `app/src/main/assets/fonts/Geist-*.ttf` | [Geist](https://github.com/vercel/geist-font) | SIL Open Font License 1.1 |
| `app/src/main/assets/nav/lookups.dat`, `mobil.brf` | BRouter; the profile has been changed | MIT |
| `app/src/main/assets/nav/id-*.zip` | made from OpenStreetMap by `tools/countries.py` | ODbL 1.0, © OpenStreetMap contributors |
| `catalog/countries/index.json` | BRouter's road data, borders from [Natural Earth](https://www.naturalearthdata.com) | public domain |
| `app/src/main/assets/brands.json` | [Simple Icons](https://simpleicons.org); those it lacks from [car-brand-logos](https://github.com/vehiclespecs/brand-logos) (© 2026 vehiclespecs.io) and [Cardog Icons](https://www.npmjs.com/package/@cardog-icons/core), traced into one colour | CC0 1.0 (Simple Icons), MIT (the other two) for the drawings |
| `app/src/main/assets/voice/*.wav` | made with Supertonic 3 by Supertone | the model is under the BigScience Open RAIL-M licence |
| `app/src/main/assets/cars/*.bin` | made for this project; the five without a name of a maker by `tools/model` | Apache 2.0 |

## Cars and readers of head units

`app/src/main/assets/units/*.json` lists the cars that the CAN apps of two head unit makers offer, NWD (`com.nwd.can.setting`) and FYT (`com.syu.canbus`), with rules for the messages they read. `tools/headunit_lists.py` takes the lists out of the apps and `tools/nwd_rules.py` works the rules out by trying NWD's decoders with made-up messages; no code of the apps is in this repository, and the apps are neither run nor installed. The lists and what the apps know remain their makers'; this project's licence does not cover them.

## Services that the app asks

| Service | For | Terms |
|---|---|---|
| [OpenFreeMap](https://openfreemap.org) | the map | free, © OpenMapTiles, data © OpenStreetMap contributors |
| [Photon](https://photon.komoot.io) | searching places | fair use |
| [BRouter](https://brouter.de) | routes and offline roads | fair use |
| [Open-Meteo](https://open-meteo.com) | weather | CC BY 4.0, free for non-commercial use |

If you publish a version of your own with many users, run your own servers or ask theirs. Selling something with it needs a contract with Open-Meteo.

## Names and signs

Names, logos and shapes of cars belong to their makers. They are here only so that somebody can say which car they drive. Anima is not connected with any of them. If you hold the rights to something and want it gone, open an issue.
