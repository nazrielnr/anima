# Profiles: a car as a file

A profile is a JSON file that says what a car is like and how each of its signals is heard. Anima comes with some (`app/src/main/assets/profiles`), the [catalog](../catalog/README.md) has more, and your own ones lie on the head unit in `Android/data/id.anima/files/profiles`.

You rarely write one from scratch: `tools/probe.py` does it while you [map the car](SENSORS.md). This page is the reference.

```json
{
  "format": 1,
  "id": "toyota-avanza-2020",
  "extends": "generic",
  "name": "Toyota Avanza 2020",
  "car": {"brand": "toyota", "model": "mpv", "tank": 45, "transmission": "manual", "gearCount": 5},
  "off": ["gearbox"],
  "sources": [
    {
      "id": "log-Can", "type": "log", "tag": "Can", "hex": "((?:[0-9A-Fa-f]{2}[ ,]?){5,})",
      "frame": {"head": "2E", "length": 2, "add": 4, "check": "sum-inverted", "checkFrom": 1},
      "rules": [
        {"signal": "door_fl", "when": "2E 24", "byte": 3, "bit": 7, "recall": true},
        {"signal": "speed", "when": "2E 7D * 03", "byte": 4, "size": 2, "order": "little", "scale": 0.01}
      ]
    }
  ]
}
```

`python tools/probe.py check FILE` tells whether a profile is right.

## The top level

| Key | Meaning |
|---|---|
| `format` | always `1` |
| `id` | the file's name without `.json`: letters, digits, `-`, `.`, `_` |
| `name`, `note` | what the user reads |
| `extends` | another profile to build upon; yours wins where both say something |
| `car` | [numbers of the car](#the-car) |
| `sources` | [where signals come from](#sources), the most trusted first |
| `signals` | [sensors of your own](#sensors-of-your-own) |
| `off` | signals and parts of the screen that are [switched off](#switching-off) |
| `cards` | which cards there are before the user has chosen: `["music", "car", "r:boost"]`. The words are those of `Deck.java`; `r:` with a signal is a card for that signal alone |
| `buttons` | [keys of the steering wheel](STEERING_KEYS.md) |
| `cameras` | [cameras and how they look](CAMERAS.md#in-a-profile) |
| `controls` | [messages for the air conditioning](#controls) |

With `extends`, a source with the same `id` in both is joined: your rules come first, and the parent's still hold for all other signals. `"replace": true` in the source drops the parent's.

## The car

| Key | Unit | Meaning |
|---|---|---|
| `energy` | | `fuel`, `hybrid` or `electric` |
| `transmission`, `gearCount` | | `automatic` or `manual`, and how many gears forward |
| `tank`, `tankReserve`, `tankSoon` | L | how much fits, when it warns, when it hints |
| `tyreLow`, `tyreFlat`, `tyreHigh` | kPa | when a tyre deserves a look |
| `wheelbase`, `wheelRadius` | m | for the turning wheels and the lines of the rear camera |
| `steeringRatio` | | degrees at the steering wheel for one degree at the front wheels |
| `gears`, `gearsLeast`, `rpmPerKmh` | | engine speed divided by wheel speed in each gear, the lowest value that still counts, and engine speed per km/h in a 1:1 gear. With them the current gear can be told even if the car does not; without them Anima learns it while driving |
| `model` | | `hatchback`, `sedan`, `suv`, `mpv`, `pickup`, `trax`, or the name of a `.glb`, see [MODELS.md](MODELS.md) |
| `brand` | | for the splash screen, an id from `brands.json` |
| `paint` | | `#rrggbb` |

## Sources

Every source has a `type`, an `id` (the type, if there is none) and `rules`.

**`log`**: the system log. `tag` is the name under which the app writes, `contains` a text that a line must have, `hex` a pattern whose first group are the bytes. `frame` describes the messages so that broken ones are dropped. `wake` is a broadcast that makes the unit's app write, sent only while it is silent:

```json
"wake": {"action": "com.nwd.netapp.ACTION_DEBUG_DOOR", "extras": {"ext_cmd": "business_debug"},
         "unless": {"table": "system", "key": "canapp_debug", "mask": 1}}
```

Without `hex`, rules with a `pattern` read the text itself.

**`settings`**: rules have `table` (`system`, `global` or `secure`) and `key`.

**`broadcast`**: rules have `action` and `key`, the name of the extra. If that holds bytes, `when` and `byte` read them. `"listen": ["ACTION"]` hears more actions while you search.

**`property`**: Android's car service. Rules have `property` and `area` (decimal or `0x…`), `index` for lists, `percentOf` for another property that is 100 %, and `reread` to ask again after each event. `"all": true` hears every property while you search.

**`nwd`**: the CAN service of NWD units; rules read its messages with `when` and `byte`.

**`fyt`**: the service of FYT units (`com.syu.ms`). It reads the CAN box itself and tells numbered values, so rules have no bytes but `property`, the number. `"table": "main"` for what the unit itself knows (lamps 4, reverse 12, outside temperature 40, wheel 41, told as -1 to 1 from lock to lock); otherwise it is the box's (speed 1031, engine speed 1032, hood 0, doors 1 to 5, air conditioning 11 to 65; higher ones differ from car to car). `index` picks one of several values of a number. With `when` the values are read like bytes: `{"property": 1049, "when": "0B", "byte": 1, "bit": 4}` is the left indicator. `"all": true` hears every number while you search. Anima only asks to be told; it sends no command.

**`obd`**: rules have `request`, such as `010C`, and `header` for a control unit of its own. Only services 01, 09, 21 and 22 and `ATRV` are possible: everything else could change something and is refused. The link is chosen in the settings.

**`network`**: lines over `tcp` or `udp`, either `{"speed": 47.5, "gear": "D"}` or CAN messages as `candump` writes them, `123#11223344`. For the latter, `id` in a rule is the number of the message.

### frame

| Key | Meaning |
|---|---|
| `head` | the bytes that every message begins with |
| `length`, `add` | which byte says how long the message is, and how many bytes it has beside those |
| `check`, `checkFrom` | the last byte: `sum`, `sum-inverted`, `xor` or `none`, and from which byte on it counts |

`probe.py` works this out by itself.

## Rules

| Key | Meaning |
|---|---|
| `signal` | what this is, see [below](#signals) |
| `when` | how the message begins: `2E 7D * 03`; `*` is any byte, `!00` any but this one |
| `byte`, `size`, `order` | where the number starts (0 is the first byte), how many bytes (1 to 7), `big` or `little` |
| `bit`, `mask` | only this bit, or only these |
| `signed` | `true` for two's complement, `"magnitude"` if the highest bit is the sign |
| `scale`, `offset` | value = number × scale + offset |
| `min`, `max` | outside of them it is no value |
| `skip` | numbers that mean "not known" |
| `is` | numbers that mean "on"; without it everything but 0 is on |
| `map` | what each number means: `{"4": "P", "3": "R"}` |
| `coarse` | counts only until a better rule has told the same signal |
| `recall` | the message comes only when something changes: look back in the log at the start |
| `pattern`, `group` | for lines of text |

## Signals

Units are fixed; the user chooses what is shown.

| | |
|---|---|
| Driving | `speed` km/h, `rpm`, `gear` (P R N D 1–9; `A` = forward, not known which), `gear_step`, `reverse`, `steering` ° (left is positive), `brake`, `handbrake`, `clutch`, `throttle` % |
| Doors | `door_fl`, `door_fr`, `door_rl`, `door_rr`, `trunk`, `hood` |
| Lamps | `turn_left`, `turn_right`, `lamps_small`, `lamps_low`, `lamps_high`, `lamps_fog` |
| Energy | `fuel` L, `fuel_percent`, `battery` %, `range` km, `power` kW, `charging`, `fuel_rate` L/h, `odometer` km |
| Engine | `coolant` °C, `gearbox` °C, `oil_temp` °C, `oil_pressure` kPa, `oil_life` %, `volts`, `engine_load` %, `intake_temp` °C, `manifold` kPa, `boost` kPa, `air_flow` g/s, `timing` °, `lambda`, `fuel_pressure` kPa, `fuel_trim_short` %, `fuel_trim_long` %, `fault_codes`, `check_engine`, `run_time` min |
| Tyres | `tyre_fl` `tyre_fr` `tyre_rl` `tyre_rr` kPa, `tyre_temp_fl` … °C |
| Traction battery | `battery_temp` °C, `battery_volts`, `battery_current` A, `battery_health` %, `motor_temp` °C |
| Cabin | `outside` °C, `cabin_temp` °C, `humidity` %, `pm25`, `belt_open`, `belt_passenger_open`, `ac_on`, `ac_auto`, `ac_left` °C, `ac_right` °C, `ac_fan`, `ac_mode`, `ac_recirculate`, `ac_front_defrost`, `ac_rear_defrost`, `ac_sync`, `seat_heat_left`, `seat_heat_right`, `seat_cool_left`, `seat_cool_right` |
| Around | `park_front_1` … `4`, `park_rear_1` … `4`, `park_left_1` … `4`, `park_right_1` … `4` in cm, from the left to the right or from the front to the back; `blind_left`, `blind_right` |
| Keys | `steering_key`: the number of the key that is pressed, 0 for none |

*Left* and *right* are always seen from the driver's seat looking forward, wherever the steering wheel is.

### Sensors of your own

```json
"signals": [{"id": "turbo_temp", "name": "Turbo temperature", "unit": "°C", "min": 0, "max": 950, "high": 850, "alarm": 920, "spot": "engine"}]
```

`kind` is `number` or `flag`. `low`, `high` and `alarm` colour it. `spot` puts it on the big 3D car: `engine`, `battery`, `gearbox`, `tank`, `pack`, `cabin`, `wheel_fl`, `wheel_fr`, `wheel_rl` or `wheel_rr`. From then on it works like any other: rules can feed it, it has a card, and the list of what is read shows it.

## Switching off

Not every unit sends everything, and some send nonsense. What is listed in `off` is not believed and not shown, but its rules stay in the profile, so one line brings it back:

```json
"off": ["gear", "tyre_rr", "ui:fuel"]
```

Beside signals there are parts of the screen: `ui:speed`, `ui:gear`, `ui:arrows`, `ui:lamps`, `ui:fuel`, `ui:row`, `ui:doors`, `ui:weather`, `ui:cards`, `ui:shortcuts`. The user finds the same switches in the settings.

**Do not delete rules or code of a sensor that does not work in your car.** Switch it off: that cannot break anything, and other cars need it.

## Controls

The only thing Anima can ask of a car is what the head unit's own app offers to others as a broadcast, for the air conditioning. Nothing is written to the CAN bus. It works only if the profile describes it, the user has allowed it under *Settings → Bars and dock*, and a finger presses the key:

```json
"controls": {
  "ac_on": {"broadcast": "com.example.hvac.KEY", "package": "com.example.hvac", "extras": {"key": 1}},
  "ac_left_up": {"broadcast": "com.example.hvac.KEY", "extras": {"key": "byte:12"}}
}
```

Names: `ac_on`, `ac_auto`, `ac_recirculate`, `ac_front_defrost`, `ac_rear_defrost`, `ac_sync`, `ac_mode`, `ac_mode_0` … `4`, `ac_fan_up`, `ac_fan_down`, `ac_left_up`, `ac_left_down`, `ac_right_up`, `ac_right_down`, `seat_heat_left`, `seat_heat_right`.
