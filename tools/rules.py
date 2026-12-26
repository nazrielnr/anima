"""Profiles, their rules, and the search for new ones: the same as Framing, Rule and Finder of the launcher, for tools on a computer.

Nothing here talks to a car or a head unit. Needs nothing but Python 3.8 or newer.
"""
import json, math, re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAVA = ROOT / "app" / "src" / "main" / "java" / "id" / "anima"
BUILT_IN = ROOT / "app" / "src" / "main" / "assets" / "profiles"
SOURCES = ("log", "settings", "broadcast", "nwd", "fyt", "property", "obd", "network")
# Lines in which a program writes bytes: at least five pairs of hexadecimal digits.
BYTES = r"((?:[0-9A-Fa-f]{2}[ ,]?){5,})"


class Wrong(Exception):
    """What is written in a profile cannot be used; the text says why."""


# ---- the names of the signals, read out of the launcher itself so that there is only one list

def known():
    """All signals that the launcher knows: {name: (kind, unit)}; kind is flag, place or number."""
    out = {}
    for name, unit, kind in re.findall(r'[A-Z_]+\("(\w+)", "([^"]*)", \'(.)\'\)', (JAVA / "Signal.java").read_text(encoding="utf-8")):
        out[name] = ({"f": "flag", "g": "place", "n": "number"}[kind], unit)
    text = (JAVA / "Extra.java").read_text(encoding="utf-8")
    for name, unit in re.findall(r'\badd\("(\w+)", "[^"]*", Reading\.\w+, "([^"]*)"', text):
        out[name] = ("number", unit)
    for name in re.findall(r'\{"(seat_\w+)", "', text):
        out[name] = ("number", "")
    for name in re.findall(r'\bflag\("(\w+)"', text):
        out[name] = ("flag", "")
    for side in ("front", "rear", "left", "right"):
        for i in range(1, 5):
            out[f"park_{side}_{i}"] = ("number", "cm")
    return out


def lever(text):
    """The place of the gear lever as the launcher calls it, or None."""
    t = str(text).strip()
    if not t:
        return None
    c = t[0].upper()
    return {"S": "D", "M": "D"}.get(c, c) if c in "PRNDSMA?" or c in "123456789" else None


# ---- messages of bytes

def unhex(text):
    """'2E 7D,01' or '2e7d01' as bytes, or None."""
    digits = re.sub(r"[ ,:\-]", "", text)
    try:
        return bytes.fromhex(digits) if digits else None
    except ValueError:
        return None


def hexed(b):
    return " ".join(f"{x:02X}" for x in b)


class Framing:
    """How a message is put together, see "frame" in docs/PROFILES.md."""

    def __init__(self, o=None):
        o = o or {}
        self.head = unhex(o.get("head", "")) or b""
        self.length, self.add = o.get("length", -1), o.get("add", 0)
        self.check, self.start = o.get("check", "none"), o.get("checkFrom", 1)
        if self.check not in ("none", "sum", "sum-inverted", "xor"):
            raise Wrong(f'frame: unknown check "{self.check}"')

    def whole(self, b):
        """The message without its checksum, or None if it is broken."""
        if not b or len(b) <= len(self.head) or not b.startswith(self.head):
            return None
        n = len(b)
        if self.length >= 0:
            if n <= self.length or not b[self.length]:
                return None
            n = b[self.length] + self.add
            if len(b) < n:
                return None
        if self.check == "none":
            return b[:n]
        if n < 2:
            return None
        s = 0
        for x in b[self.start:n - 1]:
            s = s ^ x if self.check == "xor" else s + x
        if self.check == "sum-inverted":
            s ^= 0xFF
        return b[:n - 1] if s & 0xFF == b[n - 1] else None


def guess(messages):
    """How messages that nobody has described are put together, as "frame" in a profile, or None if it cannot be told."""
    all_ = list({bytes(b) for b in messages if len(b) > 3})
    if len(all_) < 6:
        return None
    most_of = lambda n: n >= .97 * len(all_)
    head = b""
    for i in range(2):
        first = max({b[i] for b in all_}, key=lambda x: sum(b[i] == x for b in all_))
        if len(head) < i or not most_of(sum(b[i] == first for b in all_)):
            break
        head += bytes([first])
    if not head:
        return None
    all_ = [b for b in all_ if b.startswith(head)]
    frame = {"head": hexed(head)}
    if len({len(b) for b in all_}) > 1:
        for i in range(len(head), 5):
            adds = [len(b) - b[i] if len(b) > i else None for b in all_]
            usual = max(set(adds), key=adds.count)
            if usual is not None and usual >= 0 and most_of(adds.count(usual)):
                frame.update(length=i, add=usual)
                break
    for check in ("sum-inverted", "sum", "xor"):
        for start in (1, 0, 2):
            f = Framing({**frame, "check": check, "checkFrom": start})
            if most_of(sum(f.whole(b) is not None for b in all_)):
                return {**frame, "check": check, "checkFrom": start}
    return frame if "length" in frame else None


def whole_number(v, name):
    if isinstance(v, bool):
        return int(v)
    if isinstance(v, (int, float)):
        return int(v)
    try:
        return int(str(v).strip(), 0)
    except ValueError:
        raise Wrong(f'{name}: not a whole number: "{v}"')


class Rule:
    """How one signal is read out of what a source tells."""

    def __init__(self, o, names):
        self.json = o
        if "signal" not in o:
            raise Wrong("a rule names no signal")
        self.signal = name = o["signal"]
        if name not in names:
            raise Wrong(f'unknown signal "{name}": describe it in "signals"')
        self.kind = names[name][0]
        self.when = []
        for part in o.get("when", "").split():
            m = re.fullmatch(r"(\*)|(!?)([0-9A-Fa-f]{1,2})", part)
            if not m:
                raise Wrong(f'{name}: when: cannot read "{part}"')
            self.when.append(None if m.group(1) else (int(m.group(3), 16), not m.group(2)))
        num = lambda key, other: whole_number(o.get(key, other), f"{name}: {key}")
        self.at, self.size, self.id = num("byte", 0), num("size", 1), num("id", -1)
        if self.at < 0 or not 1 <= self.size <= 7:
            raise Wrong(f"{name}: byte or size out of range")
        self.order = o.get("order", "big")
        if self.order not in ("big", "little"):
            raise Wrong(f"{name}: order is big or little")
        self.sign = str(o.get("signed", "false")).lower()
        if self.sign not in ("false", "true", "magnitude"):
            raise Wrong(f"{name}: signed is true, false or magnitude")
        bit = num("bit", -1)
        self.mask = 1 << bit if bit >= 0 else num("mask", -1)
        self.shift = 0 if self.mask in (-1, 0) else (self.mask & -self.mask).bit_length() - 1
        self.scale, self.offset = float(o.get("scale", 1)), float(o.get("offset", 0))
        self.min, self.max = float(o.get("min", -math.inf)), float(o.get("max", math.inf))
        listed = lambda key: None if key not in o else [whole_number(v, f"{name}: {key}") if isinstance(v, (str, bool)) else v for v in (o[key] if isinstance(o[key], list) else [o[key]])]
        self.skip, self.on = listed("skip"), listed("is")
        self.map = None
        if "map" in o:
            self.map = {}
            for k, v in o["map"].items():
                to = v if isinstance(v, (int, float)) else lever(v) if self.kind == "place" else None
                if to is None:
                    raise Wrong(f'{name}: map: cannot read "{v}"')
                self.map[whole_number(k, f"{name}: map")] = to
        if "request" in o:
            q = str(o["request"]).replace(" ", "").upper()
            if q != "ATRV" and not re.fullmatch(r"(01|09|21|22)([0-9A-F]{2}){1,3}", q):
                raise Wrong(f'{name}: request "{q}" is not one that only reads')
        if "header" in o and not re.fullmatch(r"[0-9A-Fa-f]{3,8}", str(o["header"])):
            raise Wrong(f"{name}: header must be hexadecimal")
        if "pattern" in o:
            try:
                re.compile(o["pattern"])
            except re.error as e:
                raise Wrong(f"{name}: pattern: {e}")

    def fits(self, b):
        if len(self.when) > len(b) or self.at + self.size > len(b):
            return False
        return all(w is None or (b[i] == w[0]) == w[1] for i, w in enumerate(self.when))

    def read(self, b):
        """What a message says about the signal, or None."""
        if not self.fits(b):
            return None
        part = b[self.at:self.at + self.size]
        v = int.from_bytes(part, self.order, signed=self.sign == "true")
        if self.sign == "magnitude":
            top = 1 << 8 * self.size - 1
            v = -(v & top - 1) if v & top else v
        return self.of(v)

    def of(self, raw):
        """What a number, or a text that holds one, says about the signal, or None."""
        if isinstance(raw, str):
            t = raw.strip()
            if self.kind == "place" and self.map is None:
                return lever(t)
            low = t.lower()
            if low in ("true", "on"):
                raw = 1
            elif low in ("false", "off"):
                raw = 0
            else:
                try:
                    raw = int(t, 16) if low.startswith("0x") else float(t)
                except ValueError:
                    return None
        if self.mask != -1:
            raw = (int(raw) & self.mask) >> self.shift
        if self.skip and raw in self.skip:
            return None
        if self.map is not None:
            return self.map.get(int(raw), "?" if self.kind == "place" else None)
        if self.on is not None:
            return 1 if raw in self.on else 0
        if self.kind == "flag":
            return 1 if raw else 0
        v = raw * self.scale + self.offset
        return round(v, 4) if self.min <= v <= self.max else None


# ---- profiles

def load(path):
    try:
        return json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        raise Wrong(f"{path}: {e}")


def parent(name):
    path = BUILT_IN / f"{name}.json"
    if not path.exists():
        raise Wrong(f'extends "{name}", which does not come with the launcher')
    return load(path)


def named(source):
    return source.get("id", source.get("type"))


def merged(profile, depth=0):
    """The profile together with those that it extends, as the launcher puts them together."""
    if not profile.get("extends"):
        return profile
    if depth > 4:
        raise Wrong("extends goes round in circles")
    base = merged(parent(profile["extends"]), depth + 1)
    out = {**base, **{k: v for k, v in profile.items() if k not in ("extends", "sources", "car", "signals")}}
    out["car"] = {**base.get("car", {}), **profile.get("car", {})}
    out["signals"] = base.get("signals", []) + profile.get("signals", [])
    theirs, all_, done = base.get("sources", []), [], []
    for s in profile.get("sources", []):
        other = next((o for o in theirs if named(o) == named(s)), None)
        done.append(named(s))
        if other and not s.get("replace"):
            told = [(r.get("signal"), r.get("when", "")) for r in s.get("rules", [])]
            s = {**other, **s, "rules": s.get("rules", []) + [r for r in other.get("rules", []) if (r.get("signal"), r.get("when", "")) not in told]}
        all_.append(s)
    out["sources"] = all_ + [s for s in theirs if named(s) not in done]
    return out


def names_of(profile):
    """The signals of the launcher and those that the profile brings along."""
    names = known()
    for s in profile.get("signals", []):
        if not re.fullmatch(r"[A-Za-z0-9._-]{1,40}", str(s.get("id", ""))):
            raise Wrong(f'signals: "{s.get("id")}" is not a name')
        kind = s.get("kind", "number")
        if kind not in ("number", "flag"):
            raise Wrong(f'signals: {s["id"]}: kind is number or flag')
        names[s["id"]] = (kind, s.get("unit", ""))
    return names


class Source:
    def __init__(self, o, names):
        self.json, self.type, self.id = o, o.get("type"), named(o)
        if self.type not in SOURCES:
            raise Wrong(f'unknown kind of source "{self.type}": one of {", ".join(SOURCES)}')
        self.framing = Framing(o.get("frame"))
        self.rules = []
        for i, r in enumerate(o.get("rules", [])):
            try:
                self.rules.append(Rule(r, names))
            except Wrong as e:
                raise Wrong(f'source "{self.id}", rule {i + 1}: {e}')
        self.hex = re.compile(o.get("hex") or BYTES) if self.type == "log" else None


def sources(profile):
    """All sources of a profile with their rules, checked."""
    all_ = merged(profile)
    names = names_of(all_)
    for s in all_.get("off", []):
        if s not in names and not str(s).startswith("ui:"):
            raise Wrong(f'off: unknown signal "{s}"')
    return [Source(o, names) for o in all_.get("sources", [])]


# ---- the search

NICE = (1, .5, .25, .125, .0625, .1, .01, .001, .05, .02, .2, .4, 2, 4, 5, 10, .392157, .621371, 1.609344, .05625, .015625, 6.894757, 2.5, .03125, 100)
KEPT, OFFERED = 600, 24


def plain(v):
    return str(int(v)) if v == int(v) else f"{v:.5f}".rstrip("0")


def most(values):
    """What most of them say, and in how many of a hundred. The first few may still belong to the state before."""
    if len(values) > 6:
        values = values[len(values) // 5:]
    count = {}
    for v in values:
        count[v] = count.get(v, 0) + 1
    best = max(count, key=count.get)
    return best, count[best] * 100 // len(values)


def line(x, y):
    """The line through the points: (scale, offset, how far off, points for being one that people would choose), or None."""
    n, mx, my = len(x), sum(x) / len(x), sum(y) / len(y)
    way = max(y) - min(y)
    xx = sum((a - mx) ** 2 for a in x)
    xy = sum((a - mx) * (b - my) for a, b in zip(x, y))
    if not xx or not way or not xy:
        return None
    straight, best = xy / xx, None
    tries = [(math.copysign(s, straight), True) for s in NICE if abs(s - abs(straight)) < abs(straight) * .12] + [(straight, False)]
    for s, nice in tries:
        for turn in (0, 1):
            off = my - s * mx
            if turn == 0:
                to = float(round(off))
                off = 0. if abs(to) < max(1.5, way * .02) else to
            worst = max(abs(s * a + off - b) / way for a, b in zip(x, y))
            points = (14 if nice else 0) + (8 if off in (0, -40) else 3 if turn == 0 else 0)
            if n == 2 and not nice or worst > .045:  # through two points there is always a line
                continue
            if best is None or -400 * worst + points > -400 * best[2] + best[3]:
                best = (round(s, 6), round(off, 2), worst, points)
    return best


class Finder:
    """The car is brought into one state after the other; what differs exactly as the states do is offered.

    A step is {"value": 0, "name": "closed", "bytes": [[source, id, "2E 7D ..."], ...], "texts": [[source, {named}, "1"], ...], "before": ...}.
    before: like bytes, what was heard last before the step: some messages are sent only when something changes, and still hold.
    """

    def __init__(self, signal, kind, steps, framed=()):
        """framed: the sources of which the profile says already how their messages are put together."""
        self.signal, self.kind = signal, kind
        self.values = [s["value"] for s in steps]
        self.names = [str(s["name"]) for s in steps]
        self.bytes, self.texts, self.frames = [], [], {}
        self.live = []  # what was really said in each state, and not only before it
        heard = {}
        for s in steps:
            for source, i, text in s.get("before", []) + s.get("bytes", []):
                if i < 0 and source.startswith("log") and source not in framed:
                    heard.setdefault(source, []).append(unhex(text) or b"")
        for source, all_ in heard.items():
            frame = guess(all_)
            if frame:
                self.frames[source] = frame
        framing = {source: Framing(frame) for source, frame in self.frames.items()}
        for s in steps:
            all_, said = {}, {}
            early, live = len(s.get("before", [])), set()
            self.live.append(live)
            for n, (source, i, text) in enumerate(s.get("before", []) + s.get("bytes", [])):
                b = unhex(text)
                if source in framing:
                    b = framing[source].whole(b)
                if not b:
                    continue
                kinds = [(source, i, "")] if i >= 0 else [(source, -1, hexed(b[:2]))]
                # Where the kind of a message is told by its third or its fourth byte, those with the same first two are of different kinds.
                if i < 0 and len(b) > 4:
                    kinds += [(source, -1, hexed(b[:3])), (source, -1, f"{hexed(b[:2])} * {b[3]:02X}")]
                for k in kinds:
                    if n < early:
                        all_[k] = [b]  # only the last word counts
                        continue
                    live.add(k)
                    if len(all_.setdefault(k, [])) < KEPT:
                        all_[k].append(b)
            for source, where, text in s.get("texts", []):
                said.setdefault((source, json.dumps(where, sort_keys=True)), []).append(text)
            self.bytes.append(all_)
            self.texts.append(said)

    def find(self):
        """All that fits, the likeliest first: [{"source", "rule", "says", "score"}]."""
        if len(self.values) < 2:
            return []
        out = []
        for k in self.bytes[0]:
            if all(k in step for step in self.bytes):  # it has to be there in every state, or nothing can be compared
                self.of_bytes(out, k)
        out = self.once(out)
        for k in self.texts[0]:
            if all(k in step for step in self.texts):
                self.of_text(out, k)
        out.sort(key=lambda f: -f["score"])
        return [{k: v for k, v in f.items() if k in ("source", "rule", "says", "score")} for f in out[:OFFERED]]

    def same(self, k, at):
        """Whether this byte is the same in all messages of a kind."""
        seen = {b[at] if at < len(b) else None for step in self.bytes for b in step.get(k, [])}
        return len(seen) == 1 and None not in seen

    def once(self, all_):
        """The same bits, found for all messages that begin alike and again for a part of them: those of all are right, unless nobody can know."""
        wide = {(f["source"], f["two"], f["field"]) for f in all_ if f["when"] == f["two"]}
        out, seen = [], set()
        for f in all_:
            part, two = f["when"] != f["two"], (f["source"], -1, f["two"])
            if part and (f["source"], f["two"], f["field"]) in wide and not (self.same(two, 2) and self.same(two, 3)):
                continue
            key = f["source"], f["when"], f["field"]
            if not part or key not in seen:
                seen.add(key)
                out.append(f)
        return out

    def offer(self, out, k, when, rule, field, score):
        source, i, two = k
        rule = {"signal": self.signal, **({"id": i} if i >= 0 else {}), **({"when": when} if when else {}), **rule}
        if any(k not in live for live in self.live) and i < 0:  # told only when it changes: the launcher has to look back for it
            rule["recall"] = True
        two = two[:5]
        out.append({"source": source, "rule": rule, "says": (f"CAN {i:03X}" if i >= 0 else when) + " · " + field,
                    "score": round(score - (3 if when != two else 0), 1), "two": two, "when": when, "field": field})

    def of_bytes(self, out, k):
        every = [step[k] for step in self.bytes]
        n = min(len(b) for all_ in every for b in all_)
        when = k[2]
        if len(when) > 5 and self.same(k, 2) and self.same(k, 3):
            when = hexed(every[0][0][:4])
        for at in range(len(when.split()), n):
            if self.kind == "number":
                for size, order in ((1, "big"), (2, "big"), (2, "little")):
                    if at + size <= n and (size == 1 or not self.same(k, at) and not self.same(k, at + 1)):
                        self.number(out, k, when, every, at, size, order)
            elif self.kind == "flag":
                for bit in range(8):
                    self.flag(out, k, when, every, at, bit)
            else:
                for mask in (0xFF, 0x0F, 0xF0, 0x07, 0x70):
                    self.place(out, k, when, every, at, mask)

    def alone(self, every, at, mask):
        """More, if nothing else in this byte changes from state to state."""
        rest = [most([b[at] & ~mask & 0xFF for b in all_])[0] for all_ in every]
        return 0 if any(a != b for a, b in zip(rest, rest[1:])) else 12

    def flag(self, out, k, when, every, at, bit):
        said = [most([b[at] >> bit & 1 for b in all_]) for all_ in every]
        offs = [m for m, v in zip(said, self.values) if not v]
        if not offs or len({m[0] for m in offs}) > 1 or min(m[1] for m in offs) < 97:
            return
        off, sure = offs[0][0], min(m[1] for m in offs)
        ons = [m[1] if m[0] != off else 100 - m[1] for m, v in zip(said, self.values) if v]
        if not ons or min(ons) < 25:  # a direction indicator blinks: then it is on half of the time
            return
        rule = {"byte": at, "bit": bit, **({"is": 0} if off else {})}
        self.offer(out, k, when, rule, f"byte {at}, bit {bit}" + (" (0 = on)" if off else ""), min([sure] + ons) + self.alone(every, at, 1 << bit) + 4 * len(every))

    def place(self, out, k, when, every, at, mask):
        shift = (mask & -mask).bit_length() - 1
        said = [most([(b[at] & mask) >> shift for b in all_]) for all_ in every]
        if min(m[1] for m in said) < 90:
            return
        pairs = {(m[0], v) for m, v in zip(said, self.values)}
        of = dict((m[0], name) for m, name in zip(said, self.names))
        if len({v for v, _ in pairs}) != len(pairs) or len({v for _, v in pairs}) != len(pairs) or len(of) < 2:
            return
        rule = {"byte": at, **({"mask": mask} if mask != 0xFF else {}), "map": {str(v): name for v, name in of.items()}}
        # The whole byte says no less than a part of it, and is easier to believe if the rest stands still.
        whole = 6 if mask == 0xFF else -8 if self.alone(every, at, mask) else 4
        self.offer(out, k, when, rule, f"byte {at}" + ("" if mask == 0xFF else f" & {mask:02X}") + ": " + ", ".join(f"{v} = {name}" for v, name in of.items()),
                   min(m[1] for m in said) + whole + 5 * len(of))

    def number(self, out, k, when, every, at, size, order):
        x, spread = [], 0
        for all_ in every:
            v = sorted(int.from_bytes(b[at:at + size], order) for b in (all_[len(all_) // 5:] if len(all_) > 6 else all_))
            x.append(v[len(v) // 2])
            spread = max(spread, v[len(v) * 9 // 10] - v[len(v) // 10])
        if spread > (max(x) - min(x)) * .25:  # these are different things that only begin alike
            return
        fit = line(x, self.values)
        if not fit:
            return
        rule = {"byte": at, **({"size": size} if size > 1 else {}), **({"order": "little"} if order == "little" else {}),
                **({"scale": fit[0]} if fit[0] != 1 else {}), **({"offset": fit[1]} if fit[1] else {})}
        self.offer(out, k, when, rule, f"byte {at}" + ("" if size == 1 else f"-{at + 1} {order}") + f": x {plain(fit[0])} {fit[1]:+.2f}", 110 - 400 * fit[2] + fit[3] - size)

    def of_text(self, out, k):
        """Values that have a name of their own."""
        source, where = k[0], json.loads(k[1])
        said = [step[k][-1].strip() for step in self.texts]
        name = " ".join(str(v) for v in where.values())
        rule = {"signal": self.signal, **where}
        x = []
        for s in said:
            try:
                x.append({"true": 1., "false": 0.}.get(s.lower()) if s.lower() in ("true", "false") else float(s))
            except ValueError:
                return
        if self.kind == "number":
            fit = line(x, self.values)
            if fit:
                rule.update({**({"scale": fit[0]} if fit[0] != 1 else {}), **({"offset": fit[1]} if fit[1] else {})})
                out.append({"source": source, "rule": rule, "says": f"{name}: x {plain(fit[0])} {fit[1]:+.2f}", "score": round(120 - 400 * fit[2] + fit[3], 1)})
            return
        pairs = {(int(a), v) for a, v in zip(x, self.values)}
        if len({a for a, _ in pairs}) != len(pairs) or len(pairs) < 2 or self.kind == "place" and len({v for _, v in pairs}) != len(pairs):
            return
        if self.kind == "flag":
            on = sorted(a for a, v in pairs if v)
            rule["is"] = on[0] if len(on) == 1 else on
            says = f"{rule['is']} = on"
        else:
            of = dict(zip((int(a) for a in x), self.names))
            rule["map"] = {str(a): n for a, n in of.items()}
            says = ", ".join(f"{a} = {n}" for a, n in of.items())
        out.append({"source": source, "rule": rule, "says": f"{name}: {says}", "score": 118 + 5 * len(pairs)})
