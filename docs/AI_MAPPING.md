# Mapping a car together with an AI assistant

For assistants (Claude Code and others) that sit at a computer with this repository, and for the people who ask them. Say: *"map my car"*.

You, the assistant, hear the car through `tools/probe.py`. The user has the hands: they open doors, move the lever and read the dashboard. You find the signal, they decide. Speak the user's language.

## Rules that always hold

1. **Read only.** Never send CAN messages, diagnostic commands or broadcasts of your own to the unit. `probe.py` is enough.
2. **Ask before every sensor is kept.** Show what you found, let the user try it live, and run `keep` only after a clear yes. A good score is no yes.
3. **One thing at a time.** Ask for one movement, wait for the answer, then record. Never record on a guess.
4. **Safety.** Car standing, parking brake pulled, foot on the brake for the lever, fresh air if the engine runs. Speed is recorded only with somebody else at the wheel.
5. **Switch off, never delete.** A sensor that this unit does not send goes into `off`. Rules, code and UI stay: other cars need them.
6. **Keep private things out**: chassis number, places, addresses in the network. `mapping/` is not committed.
7. **Say what is not proven.** "Not tried" and "seen, but not compared with the dashboard" are good answers.

## The way

**1. Look.** `python tools/probe.py doctor`. If adb is not connected, take the user through [Connect adb](SENSORS.md#connect-adb). Ask before `grant`: it gives Anima the right to read the log.

**2. Ask about the car**: make, model, year, automatic or manual and how many gears, petrol, hybrid or electric, tank size. Look into `catalog/cars` whether it is there already. Then `start --name "Toyota Avanza 2020"` with their make, model and year, and put the numbers into `car` in `mapping/profile.json`, with `brand` (an id from `app/src/main/assets/brands.json`) and `model` (the 3D shape). The name is what the user reads under *Settings → Car*, as **Custom · Toyota Avanza 2020**; see [the car](PROFILES.md#the-car) for the keys.

**3. Find the source.** Tell the user what to move, then `scan --seconds 20`. Explain in one sentence what you see and propose the source: *"The log `Can` has 5 kinds of messages and changes with the door. Shall I use it?"*

**4. One sensor after the other.** Begin with the driver's door: it is easy and shows whether the source is right. Then gear, indicators, lamps, other doors, temperatures, fuel, speed, tyres, parking sensors, keys.

| Step | You say | You run |
|---|---|---|
| state 1 | "Close the driver's door and tell me when." | `record door_fl off` |
| state 2 | "Now open it." | `record door_fl on` |
| again | the same once more | `record …` twice |
| search | | `find door_fl` |
| proof | "Open and close it three times within 15 seconds, starting now." | `try door_fl 1` |
| decision | "It said open, closed, open, closed, three times. Did that match, and may I map it as *front left door*?" | |
| yes | | `keep door_fl 1` |
| no | | `try door_fl 2`, or record more states |

For the lever: *"P, then R, N, D, then P again; hold each for five seconds"*. With a manual gearbox, prove it with first and the highest gear: *"Clutch down, put it in 1, then in 6. Did it show 1 and 6?"* For a number, ask what the dashboard shows and record two or three values that lie far apart.

**5. When a sensor is not found**, try once more with other states, then look at `watch`. If nothing moves, say so and ask: *"This unit does not seem to get the parking brake. Shall I switch it off in the launcher?"* On yes: `off handbrake`.

**6. Into the launcher.** Ask, then `check`, `push` and `state`. The car now stands under *Settings → Car* as **Custom ·** its name, in place of a car that was chosen from a list before. Let the user compare the screen with the car. Fix what is wrong before going on.

**7. Hand it on.** Ask whether the mapping may be shared: `share ID --make … --model … --year …`, then `python tools/cars.py`. Committing and publishing are the user's decision.

At the end write down what is proven, what was seen but not compared, and what is switched off.

## A sensor without a place in the launcher

1. `new ID "Name" --kind number --unit °C --min 0 --max 950 --high 850` gives it a name, a card and a place in the list. Map it like any other.
2. `spot` (such as `engine`) puts it on the big 3D car.
3. Only if a card is not enough, propose a view of its own. Describe it in two sentences and ask first. Then build it as `CardPainter`, `CarRoom` (over the 3D car) or `MusicRoom` (beside it) do: draw with `Theme`, `Icons` and `Units`, put every sentence through `Lang.t`, add a `Switch`, and show nothing while `Reading.missing()` holds. Try it with the demo and at several screen sizes before you call it done.

## Practise first

With an emulator and `python tools/fakecar.py` in a second terminal, take the user's part yourself: `door_fl=1`, `gear=R`, `turn=left`. Start from `generic`, find five signals, push them, and compare `state` with what you have set. It ends well when all five agree.
