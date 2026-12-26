#!/usr/bin/env python3
"""Starts Anima on whatever adb is connected to and tries it hard.

    python tools/smoke.py app-universal-debug.apk [--rounds 12] [--seed 1] [--size 1024x600@160 ...] [--out build/smoke]

For each size: starts the launcher with the played car, takes a picture at home, while driving, in reverse gear and with the settings open, then lets Storm open,
close and pull at random (see docs/ARCHITECTURE.md). It ends badly if the app breaks down or Storm never comes to its end; what Storm finds out of place is
printed, and with --strict it counts as well. Sets the size of the screen back at the end. Needs a debug build.
"""
import argparse, re, subprocess, sys, time
from pathlib import Path

APP, HOME = "id.anima", "am start -n id.anima/.HomeActivity"
SIZES = ["1024x600@160", "1920x720@200", "1080x1920@240"]
VIEWS = {"home": "--es gear p --es drive no", "drive": "--es gear d --es drive yes --es kmh 52 --es lamps low,small,left", "reverse": "--es gear r --es drive no --es kmh 3 --es lamps low", "settings": "--es gear p --es kmh 0 --es settings car"}


def adb(*a, raw=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=240)
    return r.stdout if raw else (r.stdout + r.stderr).decode("utf-8", "replace")


def log():
    return adb("logcat", "-d", "-s", "AnimaStorm:V", "AndroidRuntime:E", "Anima:V")


def broken(text):
    """What the app says when it breaks down, or nothing."""
    at = text.find("FATAL EXCEPTION")
    return text[at:at + 3000] if at >= 0 and APP in text[at:at + 400] else ""


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("apk", nargs="?")
    a.add_argument("--rounds", type=int, default=12)
    a.add_argument("--seed", type=int, default=1)
    a.add_argument("--size", action="append")
    a.add_argument("--wait", type=float, default=8, help="seconds that the first start may take")
    a.add_argument("--out", type=Path, default=Path("build/smoke"))
    a.add_argument("--strict", action="store_true")
    a = a.parse_args()
    a.out.mkdir(parents=True, exist_ok=True)
    if a.apk:
        said = adb("install", "-r", "-g", a.apk)
        if "Success" not in said:
            sys.exit(said)
    bad = 0
    for size in a.size or SIZES:
        pixels, _, dots = size.partition("@")
        adb("shell", f"wm size {pixels}; wm density {dots or 160}; am force-stop {APP}; logcat -c")
        adb("shell", f"{HOME} --ez demo true --ez still true")
        time.sleep(a.wait)
        for name, extras in VIEWS.items():
            adb("shell", f"{HOME} {extras}")
            time.sleep(2.5)
            (a.out / f"{pixels}-{name}.png").write_bytes(adb("exec-out", "screencap", "-p", raw=True))
        text = log()
        if not broken(text):
            adb("shell", f"{HOME} --ei storm {a.rounds} --ei seed {a.seed}")
            until = time.time() + 60 + 30 * a.rounds  # without a graphics chip everything takes its time
            while time.time() < until and "over:" not in text and not broken(text):
                time.sleep(2)
                text = log()
        found = re.findall(r"round \d+: .*", text)
        end = re.search(r"over: .*", text)
        if broken(text):
            print(f"{size}: BROKEN\n{broken(text)}")
        else:
            print(f"{size}: {end[0] if end else 'Storm has not come to its end'}")
        for f in found:
            print("  " + f)
        bad += bool(broken(text)) or not end or a.strict and bool(found)
    adb("shell", "wm size reset; wm density reset")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
