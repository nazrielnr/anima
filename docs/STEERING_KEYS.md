# Steering wheel buttons

Buttons on the steering wheel, and any other hardware key, can do what you want in Anima: next song, volume, go home, open the parking view, start an app.

## In the launcher

*Settings → Steering wheel buttons → Add a button*, press it, choose what it does. Press and hold it for the second function: a key can have both. What you do not map goes on doing what it did before.

| Actions | |
|---|---|
| Music | next, previous, play and pause, music panel |
| Volume | up, down, mute |
| Places | map, route home, route to work |
| Views | the car on the full screen, climate, car condition, parking and 360, dashcam, all apps, settings |
| Others | back, voice assistant, day and night, any installed app |

**While another app is in front** Android gives keys to that app. To have yours everywhere, switch on *In all apps*, which uses Android's accessibility service. Anima's service hears keys only; it asks for no access to what is on the screen (`res/xml/keys.xml`).

## How a key reaches the head unit

| Way | How to recognise it | What to do |
|---|---|---|
| Android key event | the launcher hears it at once | nothing |
| A broadcast of the unit's own | the launcher does not hear it, the unit's music app reacts | [name the broadcast](#a-broadcast) in the profile |
| Only as a message of the CAN box | nothing reacts, but the raw messages change | [map it](#a-can-message) as the signal `steering_key` |
| Resistance wires (KEY1, KEY2) | the unit's settings have a page where keys are learned | learn it there first; after that it is a key event |

`python tools/probe.py keys` listens to all of them while you press, and says which way each key came.

## A broadcast

Those of MTCD (`com.microntek.irkeydown`) and NWD (`com.nwd.action.ACTION_OS_KEY_VALUE`) are known. For another one, tell the profile its name and in which extra the number of the key stands:

```json
"buttons": [
  {"broadcast": "com.example.unit.KEY", "extra": "code"},
  {"key": "cast:com.example.unit.KEY:21", "do": "next"},
  {"key": "cast:com.example.unit.KEY:22", "do": "previous"}
]
```

To find the name, press the key and look at what was sent last:

```
adb shell dumpsys activity broadcasts history | grep -i -A3 key
```

## A CAN message

Map the byte that changes as the signal `steering_key`, like any [other sensor](SENSORS.md#map-a-sensor-in-ten-minutes). It has to be 0 while nothing is pressed:

```json
{"signal": "steering_key", "when": "2E 20", "byte": 3}
```

After that *Add a button* hears it, and in a profile the key is called `signal:` with its number.

## In a profile

`buttons` holds what comes with the car. The user's own choice counts more.

| Key | Meaning |
|---|---|
| `key` | `key:87` a key event of Android ([list](https://developer.android.com/reference/android/view/KeyEvent)); `key:0/183` one that Android does not know, with its scan code; `cast:ACTION:VALUE` a broadcast; `signal:5` a value of `steering_key`. With `+` at the end: held |
| `do` | `next`, `previous`, `music`, `volume_up`, `volume_down`, `mute`, `voice`, `home`, `back`, `map`, `go_home`, `go_work`, `player`, `climate`, `condition`, `parking`, `dashcam`, `apps`, `settings`, `night`, or `app:` with a package name |

```json
"buttons": [
  {"key": "key:87", "do": "next"},
  {"key": "key:87+", "do": "go_home"},
  {"key": "signal:5", "do": "voice"}
]
```

Keys that broadcasts or signals bring cannot be held: they have no end that could be heard.
