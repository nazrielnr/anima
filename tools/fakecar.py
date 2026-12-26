#!/usr/bin/env python3
"""A car that does not exist: writes into an emulator's log what a Raise CAN box in an NWD head unit would write there.

With it the whole way from a CAN box to the launcher can be tried without a car, and an assistant can practise docs/AI_MAPPING.md before it sits in a real one.

  python tools/fakecar.py                                        then type: door_fl=1 gear=D speed=40 turn=left
  python tools/fakecar.py --set "gear=P door_fl=1" --seconds 10  the same without a keyboard; ends by itself

Use the profile "nwd" or "chevrolet-trax", or start from "generic" and find out all of it yourself: that is the exercise. It writes lines into the
log and nothing else. Needs Python 3.8 and adb.
"""
import argparse, subprocess, sys, threading, time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from probe import Unit, say
from rules import Wrong

START = {"speed": 0., "rpm": 800., "gear": "P", "steering": 0., "turn": "", "coolant": 88., "fuel": 31., "volts": 14.2, "oil": 74., "gearbox": 70., "outside": 31.,
         "tyre_fl": 236., "tyre_fr": 236., "tyre_rl": 232., "tyre_rr": 228., "door_fl": 0., "door_fr": 0., "door_rl": 0., "door_rr": 0., "trunk": 0., "hood": 0., "key": 0.}
DOORS = (("door_fl", 7), ("door_fr", 6), ("door_rr", 5), ("door_rl", 4), ("trunk", 3))


def frame(kind, *data):
    """2E, the kind, how many bytes, the bytes, and the sum of all after 2E turned round."""
    b = [kind, len(data), *(int(x) & 0xFF for x in data)]
    return "".join(f"{x:02X}" for x in [0x2E] + b + [(sum(b) & 0xFF) ^ 0xFF])


def low(v):
    return int(v) & 0xFF, int(v) >> 8 & 0xFF


def frames(s, blink):
    """(how many times a second, or 0 for: only when it changes; the message)"""
    doors = sum(1 << bit for name, bit in DOORS if s[name])
    lit = {"left": 1 << 4, "right": 1 << 3, "both": 3 << 3}.get(s["turn"], 0) if blink else 0
    tyres = [s[f"tyre_{w}"] for w in ("fl", "fr", "rl", "rr")]
    return ((2, frame(0x7D, 0x01, lit)), (2, frame(0x7D, 0x03, *low(s["speed"] * 100), *low(s["speed"] * 60))),
            (0, frame(0x24, doors, (0x80 if s["hood"] else 0) | {"P": 4, "R": 3}.get(s["gear"], 6))), (2, frame(0x14, *low(s["rpm"])[::-1])),
            (4, frame(0x7D, 0x08, *low(-s["steering"]))), (1, frame(0x03, 0, 0, 0, 0, 0, s["outside"])), (1, frame(0x33, *(x for t in tyres for x in low(t)[::-1]))),
            (1, frame(0x4A, 0x04, s["coolant"] + 40, s["oil"], s["fuel"], *low(s["volts"] * 10)[::-1], 0, 0, 0, s["gearbox"] + 40)), (0, frame(0x01, s["key"], 1 if s["key"] else 0)))


class Car:
    def __init__(self, unit):
        self.state, self.sent, self.stopped = dict(START), {}, False
        self.shell = subprocess.Popen(unit.adb + ["shell"], stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.thread = threading.Thread(target=self.run, daemon=True)
        self.thread.start()

    def set(self, text):
        for part in text.split():
            name, eq, value = part.partition("=")
            if name not in self.state or not eq:
                raise Wrong(f'"{part}": NAME=VALUE is wanted, with one of {", ".join(self.state)}')
            try:
                self.state[name] = value if isinstance(START[name], str) else float(value)
            except ValueError:
                raise Wrong(f'"{part}": a number is wanted')

    def run(self):
        tick = 0
        while not self.stopped:
            out = []
            for i, (often, f) in enumerate(frames(self.state, tick // 3 % 2 == 0)):
                if often and tick % (8 // often) == 0 or not often and self.sent.get(i) != f:
                    self.sent[i] = f
                    out.append(f"log -p d -t Can 'DataHandler.java--distribution--1--{f}'")
            try:
                self.shell.stdin.write(("\n".join(out) + "\n").encode())
                self.shell.stdin.flush()
            except OSError:
                return
            tick += 1
            time.sleep(.125)

    def stop(self):
        self.stopped = True
        self.thread.join(1)
        self.shell.kill()


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("--adb")
    a.add_argument("--serial", "-s")
    a.add_argument("--set", default="")
    a.add_argument("--seconds", type=float)
    a = a.parse_args()
    car = None
    try:
        car = Car(Unit(a.adb, a.serial))
        car.set(a.set)
        if a.seconds:
            time.sleep(a.seconds)
            return
        say("NAME=VALUE ..., or Enter alone to end. Names: " + ", ".join(START))
        for text in iter(input, ""):
            try:
                car.set(text)
            except Wrong as e:
                say(e)
    except (EOFError, KeyboardInterrupt):
        pass
    except Wrong as e:
        sys.exit(str(e))
    finally:
        if car:
            car.stop()


if __name__ == "__main__":
    main()
