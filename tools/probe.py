#!/usr/bin/env python3
"""Finds out over adb how a head unit tells what the car does, and writes it down as a profile for Anima.

It only listens. Nothing is ever sent to the car: no CAN message, no diagnostic command. What it does on the head unit is said before it happens.

  python tools/probe.py doctor                 what kind of unit this is, what can be heard, what is missing
  python tools/probe.py grant                  let Anima read the system log (pm grant ... READ_LOGS)
  python tools/probe.py start [PROFILE] --name "Make Model Year"  a new profile in mapping/, on top of one that comes with Anima
  python tools/probe.py scan                   which logs, settings and broadcasts change while something is moved in the car
  python tools/probe.py source log TAG         also: source broadcast ACTION..., source property (all of the car service)
  python tools/probe.py watch                  live: every byte and value that changes, and the signals that are mapped already
  python tools/probe.py guide SIGNAL           all of the next five in one go, for someone at this computer

  python tools/probe.py record SIGNAL STATE    listen 4 seconds in one state: on/off, P/R/N/D/1..9, or the number on the dashboard
  python tools/probe.py undo SIGNAL            forget the last state
  python tools/probe.py find SIGNAL            what fits all states, the likeliest first
  python tools/probe.py try SIGNAL N           what candidate N says while the user moves it again
  python tools/probe.py keep SIGNAL N          write it into the profile

  python tools/probe.py new ID NAME            a sensor that Anima does not know yet: --kind flag|number --unit U --min --max --high --alarm
  python tools/probe.py off SIGNAL...          switch off what this unit does not send or tells wrongly (on: again)
  python tools/probe.py keys                   which keys of the steering wheel arrive, and how
  python tools/probe.py button KEY ACTION      give one of them something to do, such as: button key:87 next
  python tools/probe.py check [FILE]           is the profile right?
  python tools/probe.py push                   put it into the head unit and use it
  python tools/probe.py state                  what Anima itself reads now, and from where
  python tools/probe.py pull                   fetch the profile that counts in Anima, with all that was changed there
  python tools/probe.py share ID               make it an entry of catalog/cars, to hand it on

Everything it writes lies in mapping/, which git ignores. Needs Python 3.8 and adb. See docs/SENSORS.md and docs/AI_MAPPING.md.
"""
import argparse, json, os, re, shutil, subprocess, sys, threading, time
from datetime import date
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import rules
from rules import Wrong, hexed, unhex

APP = "id.anima"
WORK = rules.ROOT / "mapping"
PROFILE, STEPS, FOUND = WORK / "profile.json", WORK / "steps.json", WORK / "found.json"
LINE = re.compile(r"^[VDIWEF]/(.*?)\s*\(\s*\d+\): (.*)$")
ANY = re.compile(r"(?<![0-9A-Za-z])" + rules.BYTES + r"(?![0-9A-Za-z])")
RAW = "AnimaRaw"
FAMILIES = (("nwd", "NWD", "com.nwd."), ("fyt", "FYT", "com.syu."), ("mtcd", "MTCD/MTCE", "com.microntek."), ("mtcd", "MTCD/MTCE", "android.microntek."),
            ("topway", "TopWay", "com.tw."), ("ecarx", "ECARX", "com.ecarx."), ("ecarx", "ECARX", "ecarx."))
STARTS = {"nwd": "nwd", "fyt": "fyt", "ecarx": "geely-ex2", "automotive": "automotive"}
ACTIONS = ("next", "previous", "music", "volume_up", "volume_down", "mute", "voice", "home", "back", "map", "go_home", "go_work", "player", "climate", "condition", "parking", "dashcam", "apps", "settings", "night")
NO_VALUE = object()


def say(*text):
    print(*text, flush=True)


# ---- the head unit

class Unit:
    def __init__(self, adb, serial):
        self.adb = [self.find(adb)] + (["-s", serial] if serial else [])

    @staticmethod
    def find(given):
        exe = "adb.exe" if os.name == "nt" else "adb"
        places = [given, shutil.which("adb")]
        places += [Path(os.environ[v]) / "platform-tools" / exe for v in ("ANDROID_HOME", "ANDROID_SDK_ROOT") if os.environ.get(v)]
        places += [Path(os.environ.get("LOCALAPPDATA", "")) / "Android/Sdk/platform-tools" / exe, Path.home() / "Library/Android/sdk/platform-tools" / exe, Path.home() / "Android/Sdk/platform-tools" / exe]
        for p in places:
            if p and Path(p).is_file():
                return str(p)
        raise Wrong("adb was not found. Install Android's platform-tools, or say where it is: --adb PATH")

    def run(self, *args, seconds=20):
        try:
            p = subprocess.run(self.adb + list(args), capture_output=True, timeout=seconds, encoding="utf-8", errors="replace")
        except subprocess.TimeoutExpired:
            raise Wrong("adb does not answer: " + " ".join(args)[:80])
        if p.returncode and re.search(r"no devices|device .*not found|offline|unauthorized|more than one", p.stderr):
            raise Wrong(p.stderr.strip() + "\nSee docs/SENSORS.md, \"Connect adb\".")
        self.failed = p.returncode != 0
        return (p.stdout + (p.stderr if p.returncode else "")).replace("\r", "").strip()

    def shell(self, command, seconds=20):
        return self.run("shell", command, seconds=seconds)

    def open(self, *args):
        return subprocess.Popen(self.adb + list(args), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL, encoding="utf-8", errors="replace")

    def anima(self, method, arg=None):
        """Asks the launcher itself (Bench.java); only adb's shell may."""
        said = self.shell(f"content call --uri content://{APP}.door --method {method}" + (f" --arg {arg}" if arg else ""))
        m = re.search(r"json=(\{.*\})\}\]", said, re.S)
        if not m:
            raise Wrong("Anima does not answer. Is it installed, and new enough? " + said[-200:])
        out = json.loads(m.group(1))
        if out.get("error"):
            raise Wrong("Anima: " + out["error"])
        return out

    def there(self):
        return bool(self.shell(f"pm path {APP}"))


def family(unit):
    packages = unit.shell("pm list packages -s").replace("package:", "").split()
    for key, name, prefix in FAMILIES:
        if any(p.startswith(prefix) for p in packages):
            return key, name
    if "android.hardware.type.automotive" in unit.shell("pm list features"):
        return "automotive", "Android Automotive"
    return "android", "Android"


# ---- what lies in mapping/

def read(path, other):
    return rules.load(path) if path.exists() else other


def write(path, o):
    WORK.mkdir(exist_ok=True)
    half = path.with_suffix(".new")
    half.write_text(json.dumps(o, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    half.replace(path)


def profile():
    if not PROFILE.exists():
        raise Wrong('There is no profile yet: python tools/probe.py start --name "Make Model Year"')
    return rules.load(PROFILE)


def signal_of(name, p):
    names = rules.names_of(rules.merged(p))
    if name not in names:
        near = [n for n in names if name.split("_")[0] in n]
        raise Wrong(f'"{name}" is not a signal' + (f", but these are: {', '.join(near[:12])}" if near else "") + '. For a sensor of its own: python tools/probe.py new ID "NAME"')
    return names[name]


def state_of(kind, text):
    """What the user says the car is in: a number for the search, and its name."""
    t = text.strip()
    if kind == "flag":
        if t.lower() in ("on", "open", "yes", "1", "true", "buka", "nyala"):
            return 1, "on"
        if t.lower() in ("off", "closed", "no", "0", "false", "tutup", "mati"):
            return 0, "off"
        raise Wrong(f'"{text}": this one is on or off')
    if kind == "place":
        to = rules.lever(t)
        if to is None or to in "A?":
            raise Wrong(f'"{text}": this one is P, R, N, D or a number of a gear')
        return "PRND123456789".index(to), to
    try:
        return float(t.replace(",", ".")), t
    except ValueError:
        raise Wrong(f'"{text}": this one is a number, as the dashboard shows it')


# ---- hearing

class Ears:
    """All that can be heard of the car at once: the system log, the unit's own settings, and what Anima passes on of its other sources."""

    def __init__(self, unit, p, hear, past=False, settings=True, raw=True):
        self.unit, self.hear, self.stopped, self.lock = unit, hear, False, threading.Lock()
        self.sources = rules.sources(p) if p else []
        self.logs = [s for s in self.sources if s.type == "log"]
        self.count, self.values, self.jobs = {}, {}, []
        self.raw = raw and unit.there()
        if self.raw:
            try:
                unit.anima("raw", "on")
            except Wrong:
                self.raw = False
        if past:  # what is only sent when something changes has been said before we came
            for text in unit.run("logcat", "-d", "-v", "brief", seconds=60).splitlines():
                self.line(text, True)
        self.start(self.log, unit.open("logcat", "-v", "brief", "-T", "1"))
        if settings:
            loop = "while true; do for t in system global secure; do settings list $t | while IFS= read -r l; do echo \"$t/$l\"; done; done; echo =; sleep 0.4; done"
            self.start(self.settings, unit.open("shell", loop))

    def start(self, what, process):
        thread = threading.Thread(target=what, args=(process,), daemon=True)
        self.jobs.append((process, thread))
        thread.start()

    def stop(self):
        self.stopped = True
        for process, _ in self.jobs:
            process.kill()
        if self.raw:
            try:
                self.unit.anima("raw", "off")
            except Wrong:
                pass

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.stop()

    def tell(self, *what):
        with self.lock:
            if not self.stopped:
                self.hear(*what)

    def log(self, process):
        for text in process.stdout:
            self.line(text.rstrip("\r\n"), False)

    def line(self, text, past):
        m = LINE.match(text)
        if not m:
            return
        tag, said = m.group(1), m.group(2)
        if tag == RAW:
            return self.passed(said, past)
        ours = [s for s in self.logs if re.sub(r":[VDIWEF]$", "", s.json.get("tag", "")) in ("", tag) and s.json.get("contains", "") in said]
        for s in ours:
            found = s.hex.search(said)
            b = unhex(found.group(1)) if found else None
            whole = s.framing.whole(b) if b else None
            if whole:
                self.count[s.id] = self.count.get(s.id, 0) + 1
                self.tell("bytes", s.id, -1, whole, past)
        if ours or tag in ("Anima", "adbd"):
            return
        found = ANY.search(said)
        b = unhex(found.group(1)) if found else None
        if b:
            self.count["log-" + tag] = self.count.get("log-" + tag, 0) + 1
            self.tell("bytes", "log:" + tag, -1, b, past)

    def passed(self, said, past):
        """One line of Bench.java: what Anima has heard from a source that a computer cannot reach."""
        try:
            o = json.loads(said)
        except ValueError:
            return
        if "key" in o:
            return self.tell("key", o["key"], o.get("n"), None, past)
        source = o.pop("s", "?")
        kind = o.pop("t", "?")
        self.count[source] = self.count.get(source, 0) + 1
        if "b" in o:
            mine = next((s for s in self.sources if s.id == source), None)
            b = unhex(o["b"])
            whole = mine.framing.whole(b) if mine and b else b
            if whole:
                self.tell("bytes", source, o.get("i", -1), whole, past)
        elif "v" in o and "n" not in o:
            text = o.pop("v")
            self.tell("text", source if kind != "settings" else "settings", o, text, past)

    def settings(self, process):
        rounds = 0
        for text in process.stdout:
            text = text.rstrip("\r\n")
            if text == "=":
                rounds += 1
                continue
            table, _, rest = text.partition("/")
            key, eq, value = rest.partition("=")
            if not eq or len(value) > 12 or not key:
                continue
            before = self.values.get((table, key), NO_VALUE)
            self.values[table, key] = value
            self.tell("text", "settings", {"table": table, "key": key}, value, before is NO_VALUE or before == value)


def wait(seconds, ears=None, p=None):
    """Waits; a unit whose log has to be woken up is asked once, if it stays silent."""
    end, asked = time.time() + seconds, False
    while time.time() < end:
        time.sleep(min(.2, max(0, end - time.time())))
        if ears and not asked and seconds - (end - time.time()) > 3:
            asked = True
            for s in ears.logs:
                if s.json.get("wake") and not ears.count.get(s.id):
                    wake(ears.unit, s.json["wake"])


def wake(unit, o):
    """Asks the unit's own app to write what it hears, as the profile says it can be asked."""
    unless = o.get("unless")
    if unless:
        value = unit.shell(f"settings get {unless.get('table', 'system')} {unless['key']}")
        try:
            if int(value, 0) & unless.get("mask", -1):
                return
        except ValueError:
            pass
    extras = " ".join(f"--es {k} '{v}'" for k, v in o.get("extras", {}).items())
    say(f"  (the log is silent: asking the unit's app to write, am broadcast -a {o['action']})")
    unit.shell(f"am broadcast -a {o['action']} {extras}")


def broadcasts(unit):
    """All broadcasts that Android remembers: {action: extras}."""
    out, action = {}, None
    for text in unit.shell("dumpsys activity broadcasts history", seconds=40).splitlines():
        m = re.search(r"\bact=(\S+)", text)
        if m:
            action = m.group(1)
            out.setdefault(action, "")
        elif action and "extras:" in text.lower():
            out[action] = text.split(":", 1)[1].strip()[:160]
    return out


# ---- the commands

def doctor(unit, a):
    prop = lambda name: unit.shell("getprop " + name)
    kind, name = family(unit)
    say(f"Head unit   {prop('ro.product.manufacturer')} {prop('ro.product.model')}, Android {prop('ro.build.version.release')} (SDK {prop('ro.build.version.sdk')})")
    say(f"Processor   {prop('ro.board.platform') or prop('ro.hardware')}, {prop('ro.product.cpu.abilist') or prop('ro.product.cpu.abi')}")
    say("Screen      " + ", ".join(x.strip() for x in (unit.shell("wm size") + "\n" + unit.shell("wm density")).splitlines()))
    say(f"Family      {name}; a good start is: python tools/probe.py start {STARTS.get(kind, 'generic')} --name \"Make Model Year\"")
    if not unit.there():
        say("Anima       is not installed. Install it first: adb install -r anima.apk")
        return
    o = unit.anima("state")
    say(f"Anima       profile \"{o['profile']}\", " + ("open" if o["open"] else "not open: adb shell am start -n id.anima/.HomeActivity"))
    say("Log         " + ("may be read" if o["read_logs"] else "may not be read yet: python tools/probe.py grant"))
    say("Car service " + ("is here: python tools/probe.py source property" if o["car_service"] else "is not here (only Android Automotive and some makers have it)"))
    for s in o.get("sources", []):
        say(f"Source      {s['id']} ({s['type']}) {s['state']}" + (f": {s['about']}" if s.get("about") else ""))
    say(f"Signals     {len(o.get('signals', {}))} are read now: python tools/probe.py state")


def grant(unit, a):
    say(f"adb shell pm grant {APP} android.permission.READ_LOGS")
    said = unit.shell(f"pm grant {APP} android.permission.READ_LOGS")
    if said:
        raise Wrong(said + "\nSome units need Developer options > \"USB debugging (Security settings)\" for this.")
    say("Anima may read the log now. It takes effect when Anima starts the next time.")


def start(unit, a):
    if PROFILE.exists() and not a.force:
        raise Wrong(f"{PROFILE} exists already. Go on with it, or start anew with --force (the old one is kept in mapping/old)")
    for path in (PROFILE, STEPS, FOUND):
        if path.exists():
            (WORK / "old").mkdir(exist_ok=True)
            path.replace(WORK / "old" / path.name)
    base = a.profile or STARTS.get(family(unit)[0], "generic")
    rules.parent(base)
    write(PROFILE, {"format": 1, "id": a.id, "extends": base, "name": a.name, "car": {}, "sources": []})
    say(f'{PROFILE} is made, on top of "{base}". Now: python tools/probe.py scan')


def scan(unit, a):
    p, tags, changed = read(PROFILE, None), {}, {}
    before = broadcasts(unit)

    def hear(kind, source, where, what, past):
        if kind == "bytes":
            t = tags.setdefault(source, {"n": 0, "kinds": {}})
            t["n"] += 1
            t["kinds"][hexed(what[:2])] = what
        elif kind == "text" and not past:
            changed.setdefault((source, " ".join(str(v) for v in where.values())), []).append(what)

    say(f"Listening for {a.seconds} seconds. Open and close a door now, switch the lamps on and off, move the lever...")
    with Ears(unit, p, hear) as ears:
        wait(a.seconds, ears, p)
    say("\nLogs with bytes in them:")
    for source, t in sorted(tags.items(), key=lambda x: -x[1]["n"]):
        say(f"  {source:28} {t['n']:5} messages, {len(t['kinds'])} kinds, such as {hexed(next(iter(t['kinds'].values()))[:14])}")
        if source.startswith("log:"):
            say(f"  {'':28} to use it: python tools/probe.py source log \"{source[4:]}\"")
    if not tags:
        say("  none")
    say("Values that changed:")
    for (source, name), all_ in changed.items():
        say(f"  {source} {name}: {' -> '.join(all_[:8])}")
    if not changed:
        say("  none")
    new = {k: v for k, v in broadcasts(unit).items() if k not in before and not k.startswith("android.")}
    say("Broadcasts that came now for the first time:")
    for action, extras in new.items():
        say(f"  {action}  {extras}")
    say("  to use some: python tools/probe.py source broadcast ACTION..." if new else "  none")


def source(unit, a):
    p = profile()
    if a.type == "log":
        if not a.what:
            raise Wrong("Which tag? python tools/probe.py source log TAG")
        o = {"id": "log-" + re.sub(r"[^A-Za-z0-9._-]", "_", a.what[0]), "type": "log", "tag": a.what[0], "hex": rules.BYTES, "rules": []}
        heard = []
        with Ears(unit, None, lambda kind, source, where, what, past: heard.append(what) if source == "log:" + a.what[0] else None, past=True, settings=False, raw=False) as ears:
            wait(a.seconds, ears)
        frame = rules.guess(heard)
        if frame:
            o["frame"] = frame
        say(f"{len(heard)} messages; " + (f"they are put together like this: {json.dumps(frame)}" if frame else "how they are put together could not be told, so every one is believed"))
    elif a.type == "broadcast":
        if not a.what:
            raise Wrong("Which messages? python tools/probe.py source broadcast ACTION...")
        o = {"id": "broadcast", "type": "broadcast", "listen": a.what, "rules": []}
    else:
        o = {"id": "vehicle", "type": "property", "all": True, "rules": []}
    mine = next((s for s in p["sources"] if rules.named(s) == o["id"]), None)
    if mine:
        o["rules"] = mine.get("rules", [])
        mine.update(o)
    else:
        p["sources"].append(o)
    rules.sources(p)
    write(PROFILE, p)
    say(f'"{o["id"]}" is one of the sources now.' + ("" if a.type == "log" else " Anima has to listen to it, so: python tools/probe.py push"))


class Shown:
    """Prints what changes, byte by byte, and what the profile's rules make of it."""

    def __init__(self, p, quiet=False):
        self.last, self.now, self.quiet, self.began = {}, {}, quiet, time.time()
        self.by = {}
        for s in rules.sources(p) if p else []:
            for r in s.rules:
                self.by.setdefault(s.id if s.type != "settings" else "settings", []).append(r)

    def hear(self, kind, source, where, what, past):
        at = f"{time.time() - self.began:7.2f}"
        if kind == "key":
            return say(f"{at}  key {source}" + (f" ({where})" if where else ""))
        if kind == "bytes":
            key = source, where, hexed(what[:4]) if what[:2] in (b"\x2e\x7d", b"\x2e\x4a") else hexed(what[:2])
            before = self.last.get(key)
            self.last[key] = what
            if before != what and not self.quiet and not past:
                shown = " ".join(f"[{x:02X}]" if before and (i >= len(before) or before[i] != x) else f"{x:02X}" for i, x in enumerate(what))
                say(f"{at}  {source} " + (f"{where:03X}# " if where >= 0 else "") + shown)
            for r in self.by.get(source, []):
                if r.id in (-1, where) and "byte" in r.json or r.json.get("when"):
                    self.set(r, r.read(what), at)
        else:
            key = source, json.dumps(where, sort_keys=True)
            before = self.last.get(key, NO_VALUE)
            self.last[key] = what
            if before not in (NO_VALUE, what) and not self.quiet:
                say(f"{at}  {source} {' '.join(str(v) for v in where.values())} = {what}  (was {before})")
            for r in self.by.get(source, []):
                if all(str(r.json.get(k, "system" if k == "table" else None)) == str(v) for k, v in where.items()):
                    self.set(r, r.of(what), at)

    def set(self, r, v, at):
        if v is None or self.now.get(r.signal, NO_VALUE) == v:
            return
        self.now[r.signal] = v
        say(f"{at}    {r.signal} = {v}")


def watch(unit, a):
    p = read(PROFILE, None)
    shown = Shown(p, a.quiet)
    keep = []

    def hear(kind, source, where, what, past):
        shown.hear(kind, source, where, what, past)
        if a.save and kind == "bytes":
            keep.append(f"{time.time() - shown.began:.3f} {source} " + (f"{where:03X}#" if where >= 0 else "") + hexed(what))

    say(f"Watching for {a.seconds} seconds; [..] marks what is new. Ctrl+C ends it.")
    try:
        with Ears(unit, p, hear) as ears:
            wait(a.seconds, ears, p)
    except KeyboardInterrupt:
        pass
    if a.save:
        WORK.mkdir(exist_ok=True)
        (WORK / a.save).write_text("\n".join(keep) + "\n", encoding="utf-8")
        say(f"{len(keep)} messages are in {WORK / a.save}")


def listen(unit, p, seconds):
    """One state of the car: all that is heard in it, and before it the last word of those who only speak when something changes."""
    old, values, bytes_, texts = {}, {}, [], []

    def hear(kind, source, where, what, past):
        if kind == "bytes":
            if past:
                key = source, where, what[:4]
                old.pop(key, None)  # so that the last one stands last
                old[key] = [source, where, hexed(what)]
            else:
                bytes_.append([source, where, hexed(what)])
        elif kind == "text":
            key = source, json.dumps(where, sort_keys=True)
            if past:
                values[key] = [source, where, what]
            else:
                texts.append([source, where, what])

    with Ears(unit, p, hear, past=True) as ears:
        wait(seconds, ears, p)
    return {"before": list(old.values()), "bytes": bytes_[-4000:], "texts": list(values.values()) + texts}


def record(unit, a):
    p = profile()
    kind, _ = signal_of(a.signal, p)
    value, name = state_of(kind, a.state)
    say(f"Listening for {a.seconds} seconds with {a.signal} = {name}...")
    heard = listen(unit, p, a.seconds)
    all_ = read(STEPS, {})
    mine = all_.setdefault(a.signal, {"kind": kind, "steps": []})
    mine["steps"].append({"value": value, "name": name, **heard})
    write(STEPS, all_)
    say(f"State {len(mine['steps'])} is kept: {len(heard['bytes'])} messages, {len(heard['texts'])} values. States so far: {', '.join(s['name'] for s in mine['steps'])}")
    if not heard["bytes"] and len(heard["texts"]) < 2:
        say("Nothing was heard. Is the ignition on? See: python tools/probe.py doctor, and scan")
    say(advice(kind, mine["steps"]))


def advice(kind, steps):
    names = [s["name"] for s in steps]
    if kind == "flag" and (len(names) < 4 or len(set(names)) < 2):
        return f'Next: the other way round ("{"off" if names[-1] == "on" else "on"}"), until there are at least off, on, off, on.'
    if kind == "place" and len(set(names)) < 3:
        return "Next: another place of the lever; best are all of them, and one of them twice."
    if kind == "number" and len(set(names)) < 3:
        return "Next: another number that is far from these; three are better than two."
    return "Enough to search: find"


def undo(unit, a):
    all_ = read(STEPS, {})
    if a.all:
        all_.pop(a.signal, None)
    elif all_.get(a.signal, {}).get("steps"):
        all_[a.signal]["steps"].pop()
    write(STEPS, all_)
    say(f"States left: {', '.join(s['name'] for s in all_.get(a.signal, {}).get('steps', [])) or 'none'}")


def find(unit, a):
    mine = read(STEPS, {}).get(a.signal)
    if not mine or len(mine["steps"]) < 2:
        raise Wrong(f"At least two states are needed: python tools/probe.py record {a.signal} ...")
    found = search(profile(), a.signal, mine["kind"], mine["steps"])
    if not found:
        say("Nothing changed exactly as the states did. Add states (record), look at watch while it is moved, or this unit does not get this signal: off " + a.signal)
        return
    say(f"{len(found)} possible, the likeliest first:")
    for i, f in enumerate(found):
        say(f"  {i + 1:2}. {f['score']:5}  {f['source']}: {f['says']}")
    say(f"Now let the user move it while this runs: python tools/probe.py try {a.signal} 1")


def search(p, signal, kind, steps):
    f = rules.Finder(signal, kind, steps, [s.id for s in rules.sources(p) if s.json.get("frame")])
    all_ = read(FOUND, {})
    all_[signal] = [{**o, **({"frame": f.frames[o["source"]]} if o["source"] in f.frames else {})} for o in f.find()]
    write(FOUND, all_)
    return all_[signal]


def candidate(a, p):
    if a.rule:
        o = json.loads(a.rule)
        o.setdefault("signal", a.signal)
        return a.source or "settings", o, None
    all_ = read(FOUND, {}).get(a.signal, [])
    if not 1 <= a.number <= len(all_):
        raise Wrong(f"There is no number {a.number}: python tools/probe.py find {a.signal}")
    f = all_[a.number - 1]
    return f["source"], f["rule"], f.get("frame")


def attempt(unit, a):
    p = profile()
    source, o, frame = candidate(a, p)
    framing = rules.Framing(frame)
    rule = rules.Rule(o, rules.names_of(rules.merged(p)))
    unit_ = signal_of(a.signal, p)[1]
    seen, was, began = [], [], time.time()

    def hear(kind, from_, where, what, past):
        if from_ != source or kind == "key":
            return
        if kind == "bytes":
            what = framing.whole(what)
            v = rule.read(what) if what and rule.id in (-1, where) else None
        else:
            v = rule.of(what) if all(str(o.get(k)) == str(v) for k, v in where.items()) else None
        if v is None or (seen or was) and (seen or was)[-1] == v:
            return
        if past:  # what it said last holds until it says something else
            was[:] = [v]
            return
        seen.append(v)
        if rule.kind != "number" or len(seen) < 60:
            say(f"{time.time() - began:7.2f}  {a.signal} = {name_of(rule.kind, v)} {unit_}")

    say(f"{source}: {json.dumps(o)}\nTrying it for {a.seconds} seconds: move it now, several times and slowly.")
    with Ears(unit, p, hear, past=True) as ears:
        say(f"   as it is  {a.signal} = {name_of(rule.kind, was[0])} {unit_}" if was else "   nothing has been said about it yet")
        wait(a.seconds, ears, p)
    if not seen:
        say("Nothing changed in that time.")
    else:
        numbers = [v for v in seen if isinstance(v, (int, float))]
        say(f"{len(seen)} changes" + (f", from {min(numbers)} to {max(numbers)}" if rule.kind == "number" and numbers else ": " + " -> ".join(name_of(rule.kind, v) for v in seen[-14:])))
    say(f"Only the user can say whether that was right. If it was: python tools/probe.py keep {a.signal} {a.number}; if not: try {a.signal} {a.number + 1}")


def name_of(kind, v):
    return ("on" if v else "off") if kind == "flag" else str(v)


def keep(unit, a):
    p = profile()
    source, o, frame = candidate(a, p)
    put(p, source, o, frame)
    say(f"{a.signal} is in the profile now. To see it in the launcher: python tools/probe.py push")


def put(p, source, o, frame=None):
    if source.startswith("log:"):
        tag = source[4:]
        source = "log-" + re.sub(r"[^A-Za-z0-9._-]", "_", tag)
        if not any(rules.named(s) == source for s in p["sources"]):
            p["sources"].append({"id": source, "type": "log", "tag": tag, "hex": rules.BYTES, **({"frame": frame} if frame else {}), "rules": []})
    whole = rules.merged(p)
    mine = next((s for s in p["sources"] if rules.named(s) == source), None)
    if mine and frame:
        mine.setdefault("frame", frame)
    known = next((s for s in whole["sources"] if rules.named(s) == source or source == "settings" and s["type"] == "settings"), None)
    source = rules.named(known) if known else source
    mine = next((s for s in p["sources"] if rules.named(s) == source), None)
    if not mine:
        mine = {"id": source, "type": known["type"] if known else source, "rules": []}
        p["sources"].append(mine)
    mine["rules"] = [r for r in mine.get("rules", []) if r.get("signal") != o["signal"]] + [o]
    if o["signal"] in p.get("off", []):
        p["off"].remove(o["signal"])
    rules.sources(p)
    write(PROFILE, p)


def new(unit, a):
    p = profile()
    if a.id in rules.known():
        raise Wrong(f'Anima knows "{a.id}" already: record {a.id} ...')
    o = {"id": a.id, "name": a.name, "kind": a.kind}
    for k in ("unit", "min", "max", "low", "high", "alarm", "decimals", "spot"):
        if getattr(a, k) is not None:
            o[k] = getattr(a, k)
    p["signals"] = [s for s in p.get("signals", []) if s["id"] != a.id] + [o]
    rules.names_of(p)
    write(PROFILE, p)
    say(f"{a.id} can be mapped now, and gets a card of its own in the launcher: python tools/probe.py record {a.id} ...")


def switch(unit, a, on):
    p = profile()
    for s in a.signal:
        if not s.startswith("ui:"):
            signal_of(s, p)
    before = [s for s in p.get("off", []) if s not in a.signal]
    p["off"] = before if on else before + a.signal
    write(PROFILE, p)
    say(f"Switched off are now: {', '.join(p['off']) or 'none'}. What is mapped for them stays in the profile.")


def keys(unit, a):
    say(f"Press each key of the steering wheel once, two seconds apart. Listening for {a.seconds} seconds.")
    before, heard, began = broadcasts(unit), [], time.time()

    def hear(kind, source, where, what, past):
        if past:
            return
        if kind == "key":
            say(f"{time.time() - began:7.2f}  {source}" + (f"  {where}" if where else ""))
            heard.append(source)
        elif kind == "text" or kind == "bytes" and what[:2] in (b"\x2e\x01", b"\x2e\x02", b"\x2e\x20"):
            say(f"{time.time() - began:7.2f}  {source} {hexed(what) if kind == 'bytes' else ' '.join(map(str, where.values())) + ' = ' + what}")

    unit.shell(f"am start -n {APP}/.HomeActivity")
    with Ears(unit, read(PROFILE, None), hear) as ears:
        def events(process):
            for text in process.stdout:
                m = re.search(r"EV_KEY\s+(\S+)\s+DOWN", text)
                if m:
                    say(f"{time.time() - began:7.2f}  Android's input: {m.group(1)}")
        ears.start(events, unit.open("shell", "getevent -lq"))
        wait(a.seconds, ears)
    for action, extras in broadcasts(unit).items():
        if action not in before and not action.startswith("android."):
            say(f"  a broadcast: {action}  {extras}")
    say("What begins with key:, cast: or signal: can be used as it is: python tools/probe.py button KEY ACTION" if heard else
        "Anima itself heard no key. A broadcast with the key's number in it goes into \"buttons\" by hand, see docs/STEERING_KEYS.md.")


def button(unit, a):
    p = profile()
    if a.action not in ACTIONS and not a.action.startswith("app:"):
        raise Wrong(f"ACTION is one of {', '.join(ACTIONS)}, or app:PACKAGE")
    p["buttons"] = [b for b in p.get("buttons", []) if b.get("key") != a.key] + [{"key": a.key, "do": a.action}]
    write(PROFILE, p)
    say(f"{a.key} does {a.action}. A + behind the key means that it is held: {a.key.rstrip('+')}+")


def check(unit, a):
    path = Path(a.file) if a.file else PROFILE
    p = rules.load(path)
    all_ = rules.sources(p)
    told = sorted({r.signal for s in all_ for r in s.rules} - set(p.get("off", [])))
    say(f"{path} is right: {len(all_)} sources, {len(told)} signals: {', '.join(told)}")


def push(unit, a):
    p = profile()
    rules.sources(p)
    if not re.fullmatch(r"[A-Za-z0-9.-][A-Za-z0-9._-]{0,63}", p["id"]):
        raise Wrong('"id" may only hold letters, digits and - . _')
    to = f"/sdcard/Android/data/{APP}/files/profiles/{p['id']}.json"
    unit.shell(f"mkdir -p {to.rsplit('/', 1)[0]}")
    said = unit.run("push", str(PROFILE), to)
    if unit.failed:
        raise Wrong(said)
    say(f"Copied to {to}")
    say(f"Anima uses \"{unit.anima('profile', p['id'])['profile']}\" now. What it reads: python tools/probe.py state")


def state(unit, a):
    o = unit.anima("state")
    if a.json:
        return say(json.dumps(o, indent=2))
    if o.get("demo"):
        say("Anima plays its demo now: what it shows does not come from the car. push ends that.")
    if not o["open"]:
        raise Wrong("Anima is not open: adb shell am start -n id.anima/.HomeActivity")
    say(f"Profile {o['profile']}")
    for s in o["sources"]:
        say(f"  {s['id']} ({s['type']}): {s['state']}" + (f", {s['about']}" if s.get("about") else ""))
    for name, v in o["signals"].items():
        say(f"  {name:20} {v['value']!s:>8}   from {v['from']}")
    if not o["signals"]:
        say("  nothing is read yet")


def pull(unit, a):
    p = unit.anima("give")
    WORK.mkdir(exist_ok=True)
    to = WORK / "from-anima.json"
    write(to, p)
    say(f"{to}: the whole of what counts in Anima now, with what was mapped there")


def share(unit, a):
    p = profile()
    rules.sources(p)
    folder = rules.ROOT / "catalog" / "cars" / a.id
    if not re.fullmatch(r"[a-z0-9]+(-[a-z0-9]+)*", a.id):
        raise Wrong("ID is made of small letters, digits and -, such as toyota-avanza-2020")
    p = {**p, "id": a.id, "name": f"{a.make.title()} {a.model} {a.year}"}
    for s in p["sources"]:  # only for the search
        s.pop("listen", None)
        s.pop("all", None)
    p["sources"] = [s for s in p["sources"] if s.get("rules")]
    p["car"]["brand"] = a.make
    folder.mkdir(parents=True, exist_ok=True)
    kind = family(unit)[1]
    car = {"id": a.id, "make": a.make, "model": a.model, "from": a.year, "to": 0, "unit": f"{kind}, Android {unit.shell('getprop ro.build.version.release')}", "status": "works", "by": a.by, "licence": "CC0-1.0", "updated": date.today().isoformat()}
    for name, o in (("profile.json", p), ("car.json", car)):
        (folder / name).write_text(json.dumps(o, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    say(f"{folder} is written. Look through it, then: python tools/cars.py")


def guide(unit, a):
    p = profile()
    kind, unit_ = signal_of(a.signal, p)
    everything, want = [], {"flag": ["off", "on", "off", "on"], "place": ["P", "R", "N", "D", "P"], "number": []}[kind]
    if kind == "place" and rules.merged(p).get("car", {}).get("transmission") == "manual":
        want = ["N", "1", "2", "3", "R", "N"]
    say(f"{a.signal}: bring the car into each state, then press Enter. Stand still, foot on the brake.")
    i = 0
    while True:
        if kind == "number":
            text = input(f"  What does the dashboard say now{' in ' + unit_ if unit_ else ''}? (Enter alone: that is all) ").strip()
            if not text:
                break
        else:
            if i >= len(want):
                break
            text = want[i]
            if input(f"  Now {text}. Enter when it is so (s: this car does not have it) ").strip().lower() == "s":
                i += 1
                continue
        try:
            value, name = state_of(kind, text)
        except Wrong as e:
            say(e)
            continue
        i += 1
        heard = listen(unit, p, a.seconds)
        everything.append({"value": value, "name": name, **heard})
        say(f"  kept: {len(heard['bytes'])} messages, {len(heard['texts'])} values")
    found = search(p, a.signal, kind, everything)
    if not found:
        return say("Nothing changed exactly as the states did.")
    for n, f in enumerate(found):
        say(f"\n{n + 1} of {len(found)}: {f['source']}: {f['says']}")
        a.number, a.rule, a.source = n + 1, None, None
        attempt(unit, a)
        answer = input("Was that right? y: keep it, n: the next one, q: stop ").strip().lower()
        if answer == "y":
            return keep(unit, a)
        if answer == "q":
            return


def main():
    for s in (sys.stdout, sys.stderr):
        s.reconfigure(encoding="utf-8", errors="replace")
    top = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    top.add_argument("--adb", help="where adb is, if it is not found")
    top.add_argument("--serial", "-s", help="which head unit, if there are several (adb devices)")
    sub = top.add_subparsers(dest="command", required=True, metavar="COMMAND")

    def command(name, what, *args, seconds=None):
        c = sub.add_parser(name)
        for names, more in args:
            c.add_argument(*names.split(), **more)
        if seconds:
            c.add_argument("--seconds", type=float, default=seconds)
        c.set_defaults(what=what)

    one = ("signal", {})
    pick = [("number", {"type": int, "nargs": "?", "default": 1}), ("--rule", {"help": "a rule of your own, as JSON"}), ("--source", {"help": "the source of that rule"})]
    command("doctor", doctor)
    command("grant", grant)
    command("start", start, ("profile", {"nargs": "?"}), ("--id", {"default": "my-car"}), ("--name", {"required": True, "help": "make, model and year: what the user reads under Settings, Car"}), ("--force", {"action": "store_true"}))
    command("scan", scan, seconds=15)
    command("source", source, ("type", {"choices": ("log", "broadcast", "property")}), ("what", {"nargs": "*"}), seconds=6)
    command("watch", watch, ("--quiet", {"action": "store_true", "help": "only the signals that are mapped"}), ("--save", {"help": "keep the messages in this file in mapping/"}), seconds=60)
    command("guide", guide, one, seconds=4)
    command("record", record, one, ("state", {}), seconds=4)
    command("undo", undo, one, ("--all", {"action": "store_true"}))
    command("find", find, one)
    command("try", attempt, one, *pick, seconds=15)
    command("keep", keep, one, *pick)
    command("new", new, ("id", {}), ("name", {}), ("--kind", {"choices": ("number", "flag"), "default": "number"}), ("--unit", {}), ("--spot", {}), ("--decimals", {"type": int}),
            *[("--" + k, {"type": float}) for k in ("min", "max", "low", "high", "alarm")])
    command("off", lambda u, a: switch(u, a, False), ("signal", {"nargs": "+"}))
    command("on", lambda u, a: switch(u, a, True), ("signal", {"nargs": "+"}))
    command("keys", keys, seconds=20)
    command("button", button, ("key", {}), ("action", {}))
    command("check", check, ("file", {"nargs": "?"}))
    command("push", push)
    command("state", state, ("--json", {"action": "store_true"}))
    command("pull", pull)
    command("share", share, ("id", {}), ("--make", {"required": True}), ("--model", {"required": True}), ("--year", {"type": int, "required": True}), ("--by", {"default": ""}))
    a = top.parse_args()
    try:
        offline = a.command in ("undo", "find", "keep", "new", "off", "on", "button", "check")
        a.what(None if offline else Unit(a.adb, a.serial), a)
    except Wrong as e:
        sys.exit(str(e))


if __name__ == "__main__":
    main()
