# Reading a car through its head unit

An Android head unit knows more about the car than it shows. Doors, lamps, gear, steering angle, tyre pressure and temperatures often reach it already; they just end up in a log, a system setting or a broadcast that nobody reads. This page explains where to look, how to connect, and how to turn what you find into a sensor in Anima.

Everything here is **read only**. Neither Anima nor its tools send a CAN message or a diagnostic command that changes anything.

- [Where the signals come from](#where-the-signals-come-from)
- [Connect adb](#connect-adb) (the recommended way)
- [Map a sensor in ten minutes](#map-a-sensor-in-ten-minutes)
- [Working out a message by hand](#working-out-a-message-by-hand)
- [The permission to read the log](#the-permission-to-read-the-log)
- [What is usually there](#what-is-usually-there)
- [Cars from the head unit's own list](#cars-from-the-head-units-own-list)
- [Two cars as examples](#two-cars-as-examples)
- [When nothing is found](#when-nothing-is-found)

## Where the signals come from

| Way | Source in a profile | Typical for |
|---|---|---|
| The CAN box (a small box between the car's CAN bus and the unit) sends messages over a serial line; the unit's own app writes them to the system log | `log` | NWD, TopWay, MTCD/MTCE and other aftermarket units |
| The unit's system keeps some values in Android's settings, such as the reverse wire or the lamps | `settings` | aftermarket units |
| The unit's own app tells all other apps with broadcasts | `broadcast` | FYT, MTCD, many others |
| A service that the maker offers to other apps | `nwd`, `fyt` | NWD, FYT |
| Android's car service with its vehicle properties (VHAL) | `property` | Android Automotive, ECARX (Geely, Lynk & Co, Volvo), other factory units |
| An OBD-II adapter with an ELM327, by Bluetooth or Wi-Fi | `obd` | every car with the plug: petrol from about 2001 (EU, US), others from about 2008 |
| A small computer on the CAN bus (ESP32, Raspberry Pi) that sends lines over Wi-Fi | `network` | whoever wants everything |

One car can use several at once. The first source in the profile that is alive and knows a signal is believed; the next one steps in when it falls silent.

GPS is always there as the last resort for speed, direction and altitude, so Anima is useful even before anything is mapped.

## Connect adb

adb is the easiest way by far, because a computer hears all of these sources at the same time and can keep, compare and search what it hears.

1. **Switch on developer options** on the head unit: Settings → About → tap *Build number* seven times. Some makers hide it behind a factory code; the seller usually knows it.
2. **Switch on USB debugging**, or *ADB over network* / *Wireless debugging* if there is one. Anima shows both and a shortcut to them under *Settings → Sensors → Map with AI over ADB*.
3. **Install adb** on the computer: [Android platform-tools](https://developer.android.com/tools/releases/platform-tools).
4. **Connect.** By network, with computer and unit in the same Wi-Fi (a phone's hotspot does it):

   ```
   adb connect 192.168.1.50:5555
   ```

   Anima shows the unit's address on the same page. By cable, use the unit's USB port that works as a *device*; it is often the one meant for CarPlay, and needs a USB-A to USB-A cable.
5. **Allow the computer** when the unit asks, then check:

   ```
   python tools/probe.py doctor
   ```

It says which family of unit this is, whether Anima is installed, what it may read, and what to do next.

> [!WARNING]
> adb over the network lets anybody in the same Wi-Fi control the unit. Switch it off when you are done, unless Anima needs it to show apps beside the car, and then keep the unit out of networks you do not trust.

## Map a sensor in ten minutes

Stand still, somewhere with fresh air, ignition on, parking brake pulled. For the gear lever keep your foot on the brake. Never look at a screen while driving; let somebody else drive when a signal needs speed.

```
python tools/probe.py grant            # once: Anima may read the log
python tools/probe.py start --name "Toyota Avanza 2020"   # a new profile in mapping/
python tools/probe.py scan             # move doors, lamps and lever while it listens
```

`scan` lists logs that hold bytes, settings that changed and new broadcasts. Then take one sensor after the other:

```
python tools/probe.py guide door_fl
```

It asks you to bring the car into each state (door closed, open, closed, open), listens for four seconds each time, and searches for the bits that changed exactly as the door did. It then shows live what the best candidate says while you move the door again. Only when you answer *yes* is it written down.

There are three kinds of sensors:

| Kind | States to record | Examples |
|---|---|---|
| on or off | off, on, off, on | doors, lamps, indicators, belt, parking brake |
| a place | every place, one of them twice | gear lever |
| a number | two, better three values that lie far apart, as the dashboard shows them | speed, temperature, fuel, tyre pressure |

At the end:

```
python tools/probe.py check
python tools/probe.py push             # into the head unit, used at once
python tools/probe.py state            # what Anima itself reads now
```

The names of all signals are in [PROFILES.md](PROFILES.md#signals). Something Anima has never heard of gets a name with `new` and a card of its own.

An AI assistant can do the same with you, step by step: see [AI_MAPPING.md](AI_MAPPING.md).

### Practise without a car

`tools/fakecar.py` writes into an emulator's log what a real CAN box would write there:

```
python tools/fakecar.py
door_fl=1 gear=R turn=left speed=0
```

Run `probe.py` in a second terminal and find the signals again.

## Working out a message by hand

A message from a CAN box looks like this (Raise box, NWD unit):

```
2E 24 02 80 04 55
│  │  │  │  │  └─ checksum: the sum of 24 02 80 04, all bits turned round
│  │  │  │  └──── second byte of data: 04 = P, 03 = R, 06 = N or D
│  │  │  └─────── first byte of data: bit 7 = front left door
│  │  └────────── how many bytes of data follow
│  └───────────── what the message is about
└──────────────── every message begins with this
```

`python tools/probe.py watch` prints every message that changes and marks the new bytes with brackets. Rules of thumb:

- **One bit that flips** is a door, a lamp, a belt. Doors usually share one byte.
- **A byte that counts slowly** is a temperature. Boxes often add 40 so that it never gets negative: 0x80 = 128 = 88 °C.
- **Two bytes** are speed (× 0.01 or ÷ 16), engine speed (× 0.25 or × 1), steering angle (signed), voltage (× 0.1 or × 0.001). The order can be either way round: try both.
- **Tyres** are often in steps of 4 kPa, or 2.5 kPa, or as two bytes in kPa.
- **All zeros for a moment** are no values: some boxes restart when you shift to R. Rule them out with `"skip": 0`.
- **A message that only comes when something changes** leaves the launcher blind until then. `"recall": true` makes it look back in the log.

What a rule can say is in [PROFILES.md](PROFILES.md#rules).

## The permission to read the log

Mapping is done from a computer, as above; the launcher has no screen for it. On its own it reads what its profile names, an OBD-II adapter and the network.

The log needs a permission that only adb can give. Anima asks the unit's own adb service for it, so a unit with ADB switched on needs no computer; otherwise run once:

```
adb shell pm grant id.anima android.permission.READ_LOGS
```

From Android 13 on the system asks again at every start whether an app may read the log. With its helper running, Anima lets that one read it and nobody is asked.

## What is usually there

What a car sends and what the box passes on differ a lot. This is what we have seen or what the makers document; "–" means do not expect it.

| Signal | CAN box | Automotive (VHAL) | OBD-II |
|---|---|---|---|
| speed, engine speed | yes | yes | yes |
| doors, hood, boot | yes | often | – |
| indicators, lamps | often | often | – |
| gear lever | P/R/N/D often, some only R | yes | – |
| current gear | rarely; Anima works it out from speed and engine speed | rarely | some cars |
| steering angle | yes | sometimes | – |
| coolant temperature | often | sometimes | yes |
| fuel level | often | yes | many cars |
| battery voltage | often | – | yes |
| tyre pressure | cars with sensors in the wheels | sometimes | – |
| parking sensors | often, as steps and not as centimetres | rarely | – |
| air conditioning | often | yes, needs a permission | – |
| battery charge, power (electric) | sometimes | yes | maker's own codes |
| throttle, load, air flow, fuel trims, faults | – | – | yes |

## Cars from the head unit's own list

*Settings → Car* also lists what the CAN apps of NWD and FYT units offer: make, model, years and CAN box. Choosing one writes a profile with what has been translated of that app's own reader for it:

- **NWD**: each car has its own decoder in the app. `tools/nwd_rules.py` tries each one with made-up messages and writes down which byte and bit moves which value. Speed, doors, air conditioning, tyre pressure and whatever else that decoder reads become rules of the `log` source. Each rule is then tried against the decoder again with messages of other lengths, and what does not agree is dropped.
- **FYT**: the unit's service tells a fixed set of numbers that is the same for all cars (`fyt.json`); the Raise box of GM cars adds a few more.

**None of this has been tried in a car.** It says what the maker's app would show, mistakes included: in the Trax, the only car it could be compared with, the decoder agreed with what was measured except for the front doors (swapped) and the last fan step. If a value is wrong or missing, switch it off or [map it yourself](#map-a-sensor-in-ten-minutes); what was proven in a car counts before this.

To make the lists again from newer apps (they are read, never run or installed; needs `pip install androguard`):

```
python tools/headunit_lists.py --nwd CanAllInOne.apk --fyt CANBUS.apk --topway CarChoose.apk
python tools/nwd_rules.py CanAllInOne.apk
python tools/headunit_assets.py
```

## Two cars as examples

Both were mapped with nothing but the steps above. The profiles come with Anima and are good to learn from.

**[Chevrolet Trax with an NWD K2501](../app/src/main/assets/profiles/chevrolet-trax.json)** (Android 10, Raise CAN box, GM protocol). The unit's CAN app writes every message to the log under the name `Can` as soon as its debug switch is on; the profile describes how to ask for that (`wake`). Speed, engine speed, doors, lever, steering, indicators, coolant, gearbox oil, fuel, voltage, oil life and tyre pressure come from there, the lamps from the setting `mcu_light_state`. Lessons:

- the unit's own service had the front doors swapped: always try with the real door
- N, D and M look the same on the bus; Anima shows D once the car moves
- the setting for reverse drops out after 0.7 seconds, the bit in message 24 does not
- the parking brake and the locks are not sent at all, so they stay off

**[Geely EX2 with an ECARX unit](../app/src/main/assets/profiles/geely-ex2.json)** (Android Automotive). No log is needed: the car service has properties for gear, speed, charge, range, power, doors, lamps and tyres. Lessons:

- the lever is only reliable when the property is read again after each event (`"reread": true`)
- `dumpsys car_service` shows old values unless an app is listening; do not judge by it
- a second display makes the unit's own bars crash, so apps open full screen there

## When nothing is found

1. Is the ignition on, not only the radio? Many boxes sleep otherwise.
2. `python tools/probe.py doctor`: is the log readable, is the source alive?
3. Is the right car chosen in the unit's own factory settings? A wrong CAN protocol gives no messages or nonsense.
4. Some units only write the log while a debug switch of their CAN app is on. Look for it in that app; `wake` can switch it on for you.
5. `source property` or `source broadcast ACTION` followed by `push` lets Anima listen where a computer cannot reach.
6. An OBD-II adapter for little money gives speed, temperatures and fuel in nearly every car.
7. If the unit does not get the signal, no software can change that: switch it off with `off SIGNAL`, and the launcher hides what belongs to it.
