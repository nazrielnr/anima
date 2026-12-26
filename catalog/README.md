# The catalog of cars

Cars that somebody has already mapped, for everybody else with the same one. The launcher shows them under *Settings → Car → Change*. The list comes with the app and is renewed from this folder, so a car that is merged here reaches all users without a new version.

| Status | Means |
|---|---|
| `proven` | the numbers have been compared with the car's own instruments |
| `works` | whoever handed it in drives with it |
| `start` | only what the maker says about the car: body, tank, gears. The sensors are still to be mapped. **Yours could be the one** |

Right now two cars are proven or mapped, the Chevrolet Trax and the Geely EX2. All others are starting points.

## Hand in your car

**From the launcher**: *Settings → Car → Change → My car is not here → Share my car*. It makes a zip file and opens the form for it. No account besides GitHub's is needed.

**From the computer**, after [mapping](../docs/SENSORS.md):

```
python tools/probe.py share toyota-avanza-2020 --make toyota --model Avanza --year 2020
python tools/cars.py
```

Then open a pull request with the new folder and `index.json`.

One car can be there several times with different head units, since the unit decides how signals arrive: `toyota-avanza-2020-fyt`, `toyota-avanza-2020-nwd`.

## A folder

```
cars/toyota-avanza-2020/
  car.json        what it is and who made it
  profile.json    how it is read, see docs/PROFILES.md
  model.glb       its own 3D model, if there is one, see docs/MODELS.md
```

`car.json`:

| Key | |
|---|---|
| `id` | the same as the folder: small letters, digits, `-` |
| `make` | as in `app/src/main/assets/brands.json` |
| `model`, `from`, `to` | `to` is 0 as long as it is made |
| `unit` | the head unit, its Android version and the CAN box |
| `status` | see above |
| `by` | your name or account, as you want it to be read |
| `licence` | `CC0-1.0`: a mapping is a set of facts and belongs to everybody |
| `updated` | the day |
| `model3d`, `modelLicence` | `model.glb`, and who made it under which licence. 12 MB at most |

`python tools/cars.py` checks all of it and also looks for what must not be handed on: chassis numbers, places, network addresses. Have a look yourself, too.

## Countries

`countries/index.json` lists the countries with their road data, side of the road and signs. `tools/countries.py` makes it; see [docs/COUNTRIES.md](../docs/COUNTRIES.md).
