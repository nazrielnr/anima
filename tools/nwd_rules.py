#!/usr/bin/env python3
"""Translates the readers of NWD's CAN app into Anima's rules, by trying every decoder with made-up messages.

    python tools/nwd_rules.py CanAllInOne.apk [workers]

For each driver that the car list (mapping/headunits/nwd.json, see tools/headunit_lists.py) names, the driver's receive() is emulated with
messages built by its own protocol class. Which byte and which bit moves which value of what the app would have shown becomes a rule. The
app is neither run nor installed, see tools/dalvik.py. The result goes to mapping/headunits/nwd_rules.json, which is not committed;
tools/headunit_assets.py puts it into the launcher. About a quarter of an hour with 4 workers. Needs androguard (pip install androguard).

What comes out is what the app reads, not what was seen in a car: none of it has been tried.
"""
import collections
import json
import multiprocessing
import random
import re
import sys
import tempfile
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import rules as engine  # noqa: E402
from dalvik import Emulator, Obj, Stop, Text  # noqa: E402

FOUND = Path(__file__).resolve().parent.parent / "mapping" / "headunits"

PRE = "Lcom/nwd/can/service/impl/carcase/"
N = 20  # data bytes in a made-up message
INTERESTING = {"AirConditionState", "CarInfo", "DoorInfo", "TPMSInfo", "TripInfo", "ECUInfo", "CarRadarState"}
FLAGS = {"ac_on_mode", "ac_on_switch", "ac_auto2", "ac_dual", "ac_syncflag", "ac_on", "ac_auto", "ac_recirculate", "ac_rear_defrost", "ac_front_defrost", "ac_sync", "door_fl", "door_fr", "door_rl", "door_rr",
         "trunk", "hood", "turn_left", "turn_right", "lamps_small", "lamps_low", "lamps_high", "lamps_fog", "brake", "handbrake", "check_engine", "reverse"}
# what can be true at all; anything outside is not believed
RANGE = {"speed": (0, 300), "rpm": (0, 9000), "steering": (-800, 800), "coolant": (-40, 215), "outside": (-50, 80), "gearbox": (-40, 200),
         "oil_temp": (-40, 200), "volts": (5, 20), "fuel": (0, 150), "fuel_percent": (0, 100), "range": (0, 2000), "odometer": (0, 3_000_000),
         "tyre_fl": (0, 600), "tyre_fr": (0, 600), "tyre_rl": (0, 600), "tyre_rr": (0, 600),
         "tyre_temp_fl": (-40, 150), "tyre_temp_fr": (-40, 150), "tyre_temp_rl": (-40, 150), "tyre_temp_rr": (-40, 150),
         "ac_left": (14, 33), "ac_right": (14, 33), "ac_fan": (0, 12), "ac_mode": (0, 4), "battery": (0, 100), "oil_life": (0, 100),
         "seat_heat_left": (0, 3), "seat_heat_right": (0, 3), "seat_cool_left": (0, 3), "seat_cool_right": (0, 3),
         "intake_temp": (-40, 150), "throttle": (0, 100)}


def number(v):
    """The number in "23.5℃" or " 18 ", None for "LO", "--" and the like."""
    if isinstance(v, (int, float)):
        return float(v)
    if isinstance(v, str):
        m = re.fullmatch(r"\s*(-?\d+(?:\.\d+)?)\s*(?:℃|°C|°|C|km/h|KM/H|V|v|L|%|km|KM|rpm|RPM)?\s*", v)
        return float(m.group(1)) if m else None
    if isinstance(v, dict) and "$s" in v:
        return number(v["$s"])
    return None


def mode(a):
    """Where the air goes, as Anima counts it: face, face and feet, feet, feet and screen, screen."""
    if not any(k.startswith("mAirMode_") for k in a):
        return None
    face = bool(a.get("mAirMode_Parallel") or a.get("mAirMode_ParallelDown") or a.get("mAirMode_ParallelUp") or a.get("mAirMode_ParallelUpDown"))
    feet = bool(a.get("mAirMode_Down") or a.get("mAirMode_ParallelDown") or a.get("mAirMode_UpDown") or a.get("mAirMode_ParallelUpDown"))
    screen = bool(a.get("mAirMode_Up") or a.get("mAirMode_UpDown") or a.get("mAirMode_ParallelUp") or a.get("mAirMode_ParallelUpDown"))
    return {(True, False, False): 0, (True, True, False): 1, (False, True, False): 2, (False, True, True): 3, (False, False, True): 4}.get((face, feet, screen))


def val(x):
    """None for what the decoders start their values with to say "nothing yet"."""
    return None if x is None or x in (-1, "-1", "", "--") else x


def on(*xs):
    return int(any(val(x) not in (None, 0) for x in xs))


def signals(record):
    """What a decoder told, in Anima's words."""
    out = {}

    def put(name, v):
        if val(v) is not None:
            out[name] = v

    for name, values in record:
        for v in values:
            if not isinstance(v, dict) or "$cls" not in v:
                continue
            bean = v["$cls"].rsplit("/", 1)[-1][:-1]
            g = v.get

            def first(*keys):
                for k in keys:
                    x = val(g(k))
                    if x is not None:
                        n = number(x)
                        if n is not None and n != -1:
                            return n
                return None

            if bean == "AirConditionState":
                put("ac_on_mode", on(g("mACMode")))
                put("ac_on_switch", on(g("mACSwitch")))
                put("ac_auto", on(g("mACAuto")))
                put("ac_auto2", on(g("mAuto")))
                put("ac_recirculate", on(g("mInsideOrOutSideRoot")))
                put("ac_rear_defrost", on(g("mBackWindowDefog")))
                put("ac_front_defrost", on(g("mFrontWindowDefog"), g("mMaxFront")))
                put("ac_syncflag", on(g("mSync")))
                put("ac_dual", on(g("mDual")))
                put("ac_fan", g("mAirSpeedLevel", 0))
                put("ac_mode", mode(v))
                put("ac_left", first("mStrLeftSideTemperature", "mLeftSideTemperature"))
                put("ac_right", first("mStrRightSideTemperature", "mRightSideTemperature"))
                put("seat_heat_left", g("mLeftSeatHeat", 0))
                put("seat_heat_right", g("mRightSeatHeat", 0))
                put("seat_cool_left", g("mLeftSeatCold", 0))
                put("seat_cool_right", g("mRightSeatCold", 0))
            elif bean == "DoorInfo":
                for s, k in (("door_fl", "mFrontLeftDoor"), ("door_fr", "mFrontRightDoor"), ("door_rl", "mBackLeftDoor"), ("door_rr", "mBackRightDoor"), ("trunk", "mTrunk"), ("hood", "mFrontCover")):
                    put(s, on(g(k)))
            elif bean == "CarInfo":
                for s, k in (("turn_left", "mLeftTurnSignal"), ("turn_right", "mRightTurnSignal"), ("lamps_low", "mDippedheadlight"), ("lamps_high", "mHighbeam"),
                             ("brake", "mBrakeLight"), ("handbrake", "mHandbrake"), ("check_engine", "mCheckEngine")):
                    put(s, on(g(k)))
                put("lamps_small", on(g("mSmallLamps"), g("mLampWidthLight")))
                put("lamps_fog", on(g("mBeforeFogLamps"), g("mAfterFogLamps")))
                put("speed", first("mInstantanSpeed"))
                put("rpm", first("mEngineSpeed"))
                put("coolant", first("mstrWaterTemp", "mCoolantTemp", "mWaterTemp"))
                put("outside", first("mstrOuttemp"))
                put("volts", first("mBatteryVoltage"))
                put("fuel", first("mOilSurplus"))
                put("range", first("mCanDriverMileage"))
            elif bean == "TripInfo":
                put("speed", first("mInstantSpeed"))
                put("rpm", first("mRotatingSpeed"))
                put("coolant", first("mCoolantTemp", "mWaterTemp"))
                put("outside", first("mOutsideTemp"))
                put("range", first("mCanDriverMileage"))
                put("gearbox", first("mTransmissionTemp"))
                put("oil_temp", first("mOilTemp"))
                put("odometer", first("mTotalMileage"))
                put("volts", first("mBatteryVoltage"))
                put("fuel", first("mFuelRemaining"))
                put("intake_temp", first("mIntakeAirTemp"))
                put("throttle", first("mThrottleOpen"))
            elif bean == "ECUInfo":
                put("speed", first("mCurrentSpeed"))
                put("volts", first("mBatteryVoltage"))
            elif bean == "TPMSInfo":
                for pos, k in (("fl", "FrontLeft"), ("fr", "FrontRight"), ("rl", "BackLeft"), ("rr", "BackRight")):
                    put("tyre_" + pos, first("m%sWheelPressure" % k))
                    put("tyre_temp_" + pos, first("m%sWheelTemp" % k))
                put("tpms_unit", g("mUnit", 0))
    return out


def clone(v, memo):
    if isinstance(v, Obj):
        if v.cls == "$callback" or v.cls.startswith("Landroid/"):
            return v
        c = memo.get(id(v))
        if c is None:
            c = memo[id(v)] = Obj(v.cls)
            for k, x in v.f.items():
                c.f[k] = clone(x, memo)
        return c
    if isinstance(v, list):
        c = memo.get(id(v))
        if c is None:
            c = memo[id(v)] = []
            c.extend(clone(x, memo) for x in v)
        return c
    if isinstance(v, dict):
        c = memo.get(id(v))
        if c is None:
            c = memo[id(v)] = {}
            for k, x in v.items():
                c[k] = clone(x, memo)
        return c
    return v


def s8(x):
    return ((x + 128) & 255) - 128


class Frames:
    """Builds messages the way the vendor's own protocol class does."""

    def __init__(self, emu, cls):
        self.E, self.cls = emu, cls
        self.p = Obj(cls)
        emu.reset()
        self.gen = emu.find(cls, "generateNullProtocal(IB)[B")
        self.write = emu.find(cls, "calCheckSumAndWrite([B)V")
        probe = self.null(8, 0x24)
        self.cmd_at = probe.index(0x24)
        self.len_at = next(k for k, x in enumerate(probe) if k != self.cmd_at and x in (0x08, 0x09, 0x0C))
        self.start = max(self.cmd_at, self.len_at) + 1
        self.head = probe[: min(self.cmd_at, self.len_at)]
        self.trail = 2 if "TwoCheckSum" in cls else 1
        data = len(probe) - self.start - self.trail
        self.len_shift = probe[self.len_at] - data  # length byte = data bytes + this
        self.add = len(probe) - probe[self.len_at]
        if not self.head or len(probe) < 9:
            raise Stop("no header: cannot be told apart in the log")
        self.check = self.find_check()

    def null(self, n, cmd):
        self.E.reset()
        b = self.E.run(self.gen[0], self.gen[1], [self.p, n, s8(cmd)])
        return [x & 255 for x in b]

    def make(self, cmd, data):
        n = len(data)
        total = self.start + n + self.trail
        b = [s8(x) for x in self.head] + [0] * (total - len(self.head))
        b[self.len_at] = s8(n + self.len_shift)
        b[self.cmd_at] = s8(cmd)
        for k, x in enumerate(data):
            b[self.start + k] = s8(x)
        self.E.run(self.write[0], self.write[1], [self.p, b])
        return b

    def find_check(self):
        rnd = random.Random(3)
        for name, inv, begin in (("sum-inverted", True, 1), ("sum", False, 1), ("sum-inverted", True, 0), ("sum", False, 0)):
            ok = True
            for _ in range(6):
                self.E.reset()
                b = [x & 255 for x in self.make(rnd.randrange(256), [rnd.randrange(256) for _ in range(10)])]
                s = sum(b[begin:-1])
                if inv:
                    s ^= 0xFF
                if s & 255 != b[-1]:
                    ok = False
                    break
            if ok:
                return name, begin
        return "none", 0

    def profile(self):
        f = {"head": "".join("%02X" % x for x in self.head), "length": self.len_at, "add": self.add}
        if self.check[0] != "none":
            f["check"], f["checkFrom"] = self.check
        return f


class Decoder:
    def __init__(self, emu, driver, frames):
        self.E, self.frames = emu, frames
        self.cls = PRE + driver.replace(".", "/") + ";"
        self.receive = emu.find(self.cls, "receive([B)V")
        if not self.receive:
            raise Stop("no receive")
        self.runs = 0

    def setup(self, key):
        E = self.E
        E.reset()
        man = E.new(self.cls)
        init = E.find(self.cls, "<init>()V")
        if init:
            try:
                E.run(init[0], init[1], [man])
            except Stop:
                pass
        self.callback = Obj("$callback")
        for c in E.supers(self.cls):
            if c not in E.classes:
                break
            for f in E.classes[c].get_fields():
                t, name = f.get_descriptor(), f.get_name()
                if "static" in f.get_access_flags_string():
                    continue
                if t.endswith("ICanProtocalCallback;") or t.endswith("Callback;") or re.search(r"/manager/I\w+Manager;$", t):
                    man.f[name] = self.callback
        man.f["mCanProtocalInstance"] = self.frames.p
        man.f["mCarVersionKey"] = Text(key)
        man.f["mContext"] = Obj("Landroid/content/Context;")
        # one run to learn which classes start up, then keep their fresh state to copy for every message
        self.man = man
        try:
            E.run(self.receive[0], self.receive[1], [clone(man, {}), self.frames.make(0x24, [0] * N)])
        except Stop:
            pass
        ready = list(E.ready)
        E.reset()
        for c in ready:
            E.initialise(c)
        self.base_statics, self.base_ready = E.statics, E.ready
        self.base_record = list(E.record)

    def run(self, frame):
        """(what was told in Anima's words, a fingerprint of what happened)"""
        E = self.E
        memo = {}
        E.statics = {k: clone(v, memo) for k, v in self.base_statics.items()}
        E.ready = set(self.base_ready)
        E.steps = 0
        E.record = []
        E.invokes = 0
        self.runs += 1
        try:
            E.run(self.receive[0], self.receive[1], [clone(self.man, memo), frame])
        except (Stop, IndexError, TypeError, ValueError, AttributeError, KeyError, OverflowError, RecursionError, ZeroDivisionError):
            pass
        out = signals(E.record)
        return out, (E.invokes, tuple(sorted({n for n, _ in E.record})), E.steps)

    def message(self, cmd, data):
        return self.run(self.frames.make(cmd, data))


def patterns():
    return [[0] * N, [255] * N, [0x55] * N, [(i * 37 + 11) & 255 for i in range(N)], [1] * N, [0x10] * N]


def message_types(d):
    """Which commands the decoder knows, and whether their first data byte says which of several messages it is."""
    seen = {}
    for cmd in range(256):
        seen[cmd] = [d.message(cmd, p) for p in patterns()[:4]]
    usual = collections.Counter(tuple(f for _, f in v) for v in seen.values()).most_common(1)[0][0]
    types = []
    for cmd, v in seen.items():
        if tuple(f for _, f in v) == usual and not any(o for o, _ in v):
            continue
        prints = {}
        for first in range(256):
            prints[first] = [d.message(cmd, [first] + [fill] * (N - 1)) for fill in (0, 255)]
        common = collections.Counter(tuple(f[:2] for _, f in v) for v in prints.values()).most_common(1)[0]
        special = [k for k, v in prints.items() if tuple(f[:2] for _, f in v) != common[0] and any(o for o, _ in v)]
        if common[1] >= 200 and 0 < len(special) <= 40:
            types += [(cmd, k) for k in special]
        elif any(o for o, _ in v) or any(o for x in prints.values() for o, _ in x):
            types.append((cmd, None))
    return types


def contiguous(mask):
    low = mask & -mask
    return mask and ((mask // low) & (mask // low + 1)) == 0


def relevant(table, mask):
    """The bits that ever change the value."""
    out = mask
    for bit in range(8):
        for r, v in table.items():
            w = table.get(r ^ 1 << bit)
            if v is not None and w is not None and v != w:
                out |= 1 << bit
                break
    return out


def fit_flag(table, mask):
    """table: raw byte -> 0/1. The smallest way to say which bytes mean on."""
    for m in (relevant(table, mask), 255):
        shift = (m & -m).bit_length() - 1
        groups = {}
        good = True
        for r, v in table.items():
            x = (r & m) >> shift
            if groups.setdefault(x, v) != v:
                good = False
                break
        if not good:
            continue
        on = sorted(x for x, v in groups.items() if v)
        if not on or len(on) == len(groups):
            return None
        single = bin(m).count("1") == 1
        if single:
            return {"bit": shift} if on == [1] else {"bit": shift, "is": 0}
        out = {} if m == 255 else {"mask": m}
        if on == sorted(x for x in groups if x):
            return out
        if len(on) > 8:
            return None
        out["is"] = on[0] if len(on) == 1 else on
        return out
    return None


def clean(x):
    x = round(x, 5)
    return int(x) if x == int(x) else x


def linear(points):
    """points: {raw: value}. The slope and offset that explain the most of them."""
    keys = sorted(points)
    steps = collections.Counter()
    for a, b in zip(keys, keys[1:]):
        if b - a == 1 and points[b] != points[a]:
            steps[round(points[b] - points[a], 4)] += 1
    if not steps:
        return None
    best = None
    for slope, _ in steps.most_common(3):
        offsets = collections.Counter(round(v - slope * r, 3) for r, v in points.items())
        offset = offsets.most_common(1)[0][0]
        whole = all(v == int(v) for v in points.values())
        near = 1.01 if whole and abs(slope) < 1 else max(0.051, min(abs(slope) * 0.45, 0.6))
        ok = [r for r, v in points.items() if abs(v - (slope * r + offset)) <= near]
        if best is None or len(ok) > len(best[2]):
            best = (slope, offset, ok)
    return best


def fit_number(signal, table, mask):
    """table: raw byte -> value or None."""
    low, high = RANGE.get(signal, (-1e9, 1e9))
    mask = relevant(table, mask)
    for m in ([mask] if contiguous(mask) else []) + [255]:
        shift = (m & -m).bit_length() - 1
        groups = {}
        good = True
        for r, v in table.items():
            x = (r & m) >> shift
            if x in groups and groups[x] != v:
                good = False
                break
            groups[x] = v
        if not good:
            continue
        size = len(groups)
        best = None
        codings = [(None, lambda x: x)]
        if m == 255:
            codings += [(True, lambda x: x - 256 if x > 127 else x), ("magnitude", lambda x: -(x & 127) if x > 127 else x)]
        for signed, code in codings:
            points = {code(x): float(v) for x, v in groups.items() if v is not None}
            fit = linear(points) if len(points) >= 2 else None
            if fit and (best is None or len(fit[2]) > len(best[1][2])):
                best = (signed, fit, code, points)
        if best:
            signed, (slope, offset, ok), code, points = best
            inside = [r for r in ok if low <= slope * r + offset <= high]
            if len(inside) >= 3 and len(ok) >= 0.55 * len(points):
                rule = {} if m == 255 else {"mask": m}
                if signed:
                    rule["signed"] = signed
                if clean(slope) != 1:
                    rule["scale"] = clean(slope)
                if clean(offset) != 0:
                    rule["offset"] = clean(offset)
                wrong = sorted(code(x) for x in groups if code(x) not in set(inside))
                values = [slope * r + offset for r in inside]
                lo, hi = min(values), max(values)
                outside = [r for r in wrong if not lo - 1e-6 <= slope * r + offset <= hi + 1e-6]
                skip = [r for r in wrong if r not in outside and abs(slope * r + offset + 1) > 1e-6]
                if len(skip) > 24:
                    continue
                if outside:
                    if any(slope * r + offset > hi for r in outside):
                        rule["max"] = clean(hi)
                    if any(slope * r + offset < lo for r in outside) and lo > (low if low > -1e9 else lo - 1):
                        rule["min"] = clean(lo)
                    elif any(slope * r + offset < lo for r in outside):
                        rule["min"] = clean(lo)
                if skip:
                    rule["skip"] = skip[0] if len(skip) == 1 else skip
                return rule
        values = {x: v for x, v in groups.items() if v is not None}
        distinct = set(values.values())
        if 2 <= len(distinct) <= 9 and len(values) <= 64 and all(float(v).is_integer() and low <= v <= high for v in distinct):
            rule = {} if m == 255 else {"mask": m}
            rule["map"] = {str(x): int(v) for x, v in sorted(values.items())}
            return rule
    return None


def sweep(d, cmd, base, at, signal):
    out = {}
    for r in range(256):
        data = list(base)
        data[at] = r
        out[r] = d.message(cmd, data)[0].get(signal)
    return out


def fit_two(d, cmd, base, i, signal):
    """Two bytes next to each other as one number, high or low byte first."""
    low, high = RANGE.get(signal, (-1e9, 1e9))
    rnd = random.Random(7)
    for order in ("big", "little"):
        hi, lo = (i, i + 1) if order == "big" else (i + 1, i)
        zeroed = list(base)
        zeroed[hi] = zeroed[lo] = 0
        for signed in (False, True):
            points = {}
            trials = [(h, l) for h in (0, 1, 2, 3, 5, 9, 16, 40, 90, 127, 128, 200, 254, 255) for l in (0, 1, 2, 3, 50, 100, 128, 200, 255)]
            trials += [(rnd.randrange(256), rnd.randrange(256)) for _ in range(40)]
            trials += [(0, l) for l in range(0, 256, 3)]
            for h, l in trials:
                data = list(zeroed)
                data[hi], data[lo] = h, l
                v = d.message(cmd, data)[0].get(signal)
                raw = h * 256 + l
                if signed and raw > 32767:
                    raw -= 65536
                if v is not None:
                    points[raw] = float(v)
            if len(points) < 20:
                continue
            pairs = collections.Counter()
            keys = sorted(points)
            for a, b in zip(keys, keys[1:]):
                if 0 < b - a <= 3:
                    pairs[round((points[b] - points[a]) / (b - a), 5)] += 1
            for slope, _ in pairs.most_common(3):
                if slope == 0:
                    continue
                offset = collections.Counter(round(v - slope * r, 2) for r, v in points.items()).most_common(1)[0][0]
                ok = [r for r, v in points.items() if abs(v - (slope * r + offset)) <= max(1.01, abs(slope))]
                inside = [r for r in ok if low <= slope * r + offset <= high]
                if len(ok) >= 0.8 * len(points) and len(inside) >= 8:
                    rule = {"size": 2}
                    if order == "little":
                        rule["order"] = "little"
                    if signed:
                        rule["signed"] = True
                    if clean(slope) != 1:
                        rule["scale"] = clean(slope)
                    if clean(offset) != 0:
                        rule["offset"] = clean(offset)
                    if signal in RANGE:
                        if any(slope * r + offset > high for r in points):
                            rule["max"] = clean(high)
                        if low < 0 and any(slope * r + offset < low for r in points):
                            rule["min"] = clean(low)
                    bad = [r for r in points if r not in set(ok) and r in (65535, 32767, -1)]
                    if bad:
                        rule["skip"] = bad[0]
                    return rule
    return None


def analyse(d, cmd, first):
    """Rules for one message type."""
    bases = [[0] * N, [255] * N, [(i * 37 + 11) & 255 for i in range(N)], [1] * N]
    fixed = 0 if first is None else 1
    if first is not None:
        for b in bases:
            b[0] = first
    deps = collections.defaultdict(lambda: collections.defaultdict(int))  # signal -> byte -> mask
    seen_at = collections.defaultdict(list)
    for b_index, base in enumerate(bases):
        ref = d.message(cmd, base)[0]
        for i in range(fixed, N):
            for bit in range(8):
                data = list(base)
                data[i] ^= 1 << bit
                out = d.message(cmd, data)[0]
                for s, v in out.items():
                    if s in ref and ref[s] != v:
                        deps[s][i] |= 1 << bit
                        seen_at[s].append(b_index)
    rules = {}
    unit = None
    for signal, bytes_ in deps.items():
        if signal == "tpms_unit":
            continue
        if signal.startswith("tyre_") and len(bytes_) > 1:
            # which unit the pressure is told in is said elsewhere; hold that byte still
            bytes_ = {k: v for k, v in bytes_.items() if k not in deps.get("tpms_unit", {})} or bytes_
        bests = collections.Counter(seen_at[signal]).most_common()
        order = [bases[k] for k, _ in bests]
        rule = None
        at = sorted(bytes_)
        for base in order[:2]:
            if len(at) == 1:
                i = at[0]
                table = sweep(d, cmd, base, i, signal)
                if signal in FLAGS:
                    rule = fit_flag({r: v for r, v in table.items() if v is not None}, bytes_[i])
                else:
                    rule = fit_number(signal, table, bytes_[i])
                if rule is not None:
                    rule = dict(rule, byte=i)
            elif len(at) >= 2 and signal not in FLAGS:
                pairs = [i for i in at if i + 1 in bytes_]
                for i in pairs[:2]:
                    rule = fit_two(d, cmd, base, i, signal)
                    if rule is not None:
                        rule["byte"] = i
                        break
                if rule is None:  # a half degree or an eighth fan step elsewhere: the main byte alone still tells it
                    main = max(at, key=lambda i: bin(bytes_[i]).count("1"))
                    if signal in ("ac_fan", "ac_mode", "seat_heat_left", "seat_heat_right"):
                        zero = list(base)
                        for k in at:
                            if k != main:
                                zero[k] = 0
                        rule = fit_number(signal, sweep(d, cmd, zero, main, signal), bytes_[main])
                        if rule is not None:
                            rule["byte"] = main
            elif len(at) >= 2:
                # a flag that several bytes move: take the single bit that switches it on its own
                for i in at:
                    zero = list(base)
                    candidate = fit_flag({r: v for r, v in sweep(d, cmd, zero, i, signal).items() if v is not None}, bytes_[i])
                    if candidate is not None and "bit" in candidate and "is" not in candidate:
                        rule = dict(candidate, byte=i)
                        break
            if rule is not None:
                break
        if rule is not None:
            rule["byte"] += d.frames.start
            rules[signal] = rule
    for name, choices in (("ac_on", ("ac_on_mode", "ac_on_switch")), ("ac_auto", ("ac_auto", "ac_auto2")), ("ac_sync", ("ac_syncflag", "ac_dual"))):
        found = [rules.pop(c, None) for c in choices]
        rule = next((r for r in found if r), None)
        if rule is not None:
            if rule is found[1] and name == "ac_sync" and "bit" in rule:  # "dual" is the opposite of "in step"
                rule.pop("is", None) if "is" in rule else rule.update({"is": 0})
            rules[name] = rule
    for s, r in rules.items():
        if s.startswith("tyre_") and not s.startswith("tyre_temp") and "map" not in r:
            # the decoders tell bar, psi or kPa; which one shows in how big one step is
            step = abs(r.get("scale", 1)) * (1 if r.get("size", 1) == 1 else 4)
            factor = 100 if step < 0.08 else 6.89476 if step < 1 else 1
            if factor != 1:
                r["scale"] = clean(round(r.get("scale", 1) * factor, 2))
                if "offset" in r:
                    r["offset"] = clean(round(r["offset"] * factor, 1))
                r.pop("max", None)
                r.pop("min", None)
                if not r.get("offset"):
                    r.pop("offset", None)
            r["max"] = 599
    return rules, unit


# signals that a decoder may tell under more than one name
CALLED = {"ac_on": ("ac_on_mode", "ac_on_switch"), "ac_auto": ("ac_auto", "ac_auto2"), "ac_sync": ("ac_syncflag", "ac_dual")}


def agrees(signal, said):
    """
    Whether what the rule said and what the decoder said, message for message, are the same nearly always. Two things that one rule cannot
    say are let pass: the fan's highest step, which stands in a bit of another byte, and the front screen's maximum beside its defroster.
    """
    if signal == "ac_fan":
        said = [(a, a if b == 8 or b - a in (8, 16) else b) for a, b in said]
    if signal == "ac_front_defrost":
        lit = [b for a, b in said if a]
        return len(lit) >= 2 and sum(lit) >= .95 * len(lit) and sum(a == b for a, b in said) >= .6 * len(said)
    factor = 1.0
    if signal.startswith("tyre_") and not signal.startswith("tyre_temp"):  # the decoder tells bar or psi, the rule kPa
        ratios = sorted(a / b for a, b in said if b)
        factor = ratios[len(ratios) // 2] if ratios else 1.0
    near = (lambda b: .6) if signal == "odometer" else (lambda b: max(.6, .011 * abs(b)))
    return len(said) >= 4 and sum(abs(a - b * factor) <= near(b * factor) for a, b in said) >= .93 * len(said)


def verify(d, found, tries=60):
    """
    Keeps only the rules that say what the decoder says, also for messages of other lengths and contents than those they were made with.
    This drops, for one, a number that the decoder takes from the length of the message.
    """
    names = engine.known()
    by_type = collections.defaultdict(list)
    for o in found:
        by_type[o["when"]].append(o)
    kept, rnd = [], random.Random(5)
    for when, own in by_type.items():
        parts, start = when.split(), d.frames.start
        cmd = int(parts[d.frames.cmd_at], 16)
        first = int(parts[start], 16) if len(parts) > start else None
        rules = [engine.Rule(o, names) for o in own]
        both = [collections.defaultdict(list) for _ in own]  # by what it is called in the decoder: (what the rule says, what the decoder says)
        for _ in range(tries):
            data = [rnd.randrange(256) if rnd.random() < .7 else rnd.choice((0, 1, 5, 20)) for _ in range(rnd.choice((8, 10, 14, 17, N)))]
            if first is not None:
                data[0] = first
            frame = d.frames.make(cmd, data)
            told, whole = d.run(frame)[0], bytes(x & 255 for x in frame)
            for i, rule in enumerate(rules):
                mine = rule.read(whole)
                if mine is None:
                    continue
                for name in CALLED.get(rule.signal, (rule.signal,)):
                    theirs = told.get(name)
                    if theirs is not None:
                        # "dual" is the opposite of "in step"; pressures are compared within the unit that the message names
                        group = (name, told.get("tpms_unit") if rule.signal.startswith("tyre_") else None)
                        both[i][group].append((float(mine), float(1 - theirs if name == "ac_dual" else theirs)))
        for o, named in zip(own, both):
            if any(agrees(o["signal"], said) for said in named.values()):
                kept.append(o)
    return kept


def decode(emu, frames, driver, key):
    d = Decoder(emu, driver, frames)
    d.setup(key)
    found = []
    for cmd, first in message_types(d):
        rules, unit = analyse(d, cmd, first)
        if not rules:
            continue
        head = list(frames.head)
        pattern = ["%02X" % x for x in head] + ["*"] * (frames.start - len(head))
        pattern[frames.cmd_at] = "%02X" % cmd
        if first is not None:
            pattern.append("%02X" % first)
        while pattern[-1] == "*":
            pattern.pop()
        for signal, rule in rules.items():
            found.append(dict({"signal": signal, "when": " ".join(pattern)}, **rule))
    return verify(d, found), d.runs


def pairs(emu, cars):
    """{"driver|protocol": what is needed to translate it} for all that the car list names."""
    named = collections.defaultdict(set)
    for car in cars:
        named[(car["code"]["driver"], car["code"]["protocol"])].add(car["code"]["car"])
    factory = "Lcom/nwd/can/service/abs/AbsCanFactory;"
    out = {}
    for (driver, protocol), keys in sorted(named.items()):
        cls = PRE + driver.replace(".", "/") + ";"
        if cls not in emu.classes:
            continue
        try:
            emu.reset()
            found = emu.find(cls, "getCanProducer()Lcom/nwd/can/sdk/data/define/CanProducer;")
            emu.run(found[0], found[1], [Obj(cls)])
            which = emu.statics.get(("Lcom/nwd/can/sdk/data/define/CanProducer;", "mProtocalProducer"))
            methods = emu.methods_of(factory)
            made = emu.run(factory, methods[next(m for m in methods if m.startswith("generateCanProtocal("))], [Obj(factory), which])
        except (Stop, TypeError, AttributeError):
            continue
        if isinstance(made, Obj):
            out[driver + "|" + protocol] = {"protocol": made.cls, "keys": sorted(keys)}
    return out


def truth(key, seen):
    """How a car's key answers all that the driver asked about its own one: keys that answer alike are read alike."""
    answers = {"equals": lambda o: key == o, "equalsIgnoreCase": lambda o: key.lower() == o.lower(), "contains": lambda o: o in key,
               "startsWith": key.startswith, "endsWith": key.endswith, "in": lambda o: key in o}
    return tuple(answers[op](other) for op, other in sorted(seen, key=str) if other is not None and op in answers)


EMU = None


def start(dexes):
    global EMU
    sys.setrecursionlimit(4000)
    EMU = Emulator(dexes)


def one(task):
    pick, info = task
    out = {}
    try:
        frames = Frames(EMU, info["protocol"])
        out["frame"] = frames.profile()
        driver = pick.split("|")[0]
        Text.seen = set()
        rules = decode(EMU, frames, driver, info["keys"][0])[0]
        seen = set(Text.seen)
        groups = collections.defaultdict(list)
        for key in info["keys"]:
            groups[truth(key, seen)].append(key)
        first = truth(info["keys"][0], seen)
        variants = [{"keys": groups.pop(first), "rules": rules}]
        for n, keys in enumerate(sorted(groups.values(), key=lambda keys: (-len(keys), keys))):
            if n < 5:
                variants.append({"keys": keys, "rules": decode(EMU, frames, driver, keys[0])[0]})
            else:
                variants[0]["keys"] += keys
        out["variants"] = variants
    except Exception as e:  # noted, and that driver is left out
        out["error"] = f"{type(e).__name__}: {e}"[:300]
    return pick, out


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    workers = int(sys.argv[2]) if len(sys.argv) > 2 else 4
    cars = json.loads((FOUND / "nwd.json").read_text(encoding="utf-8"))["cars"]
    with tempfile.TemporaryDirectory() as folder, zipfile.ZipFile(sys.argv[1]) as apk:
        dexes = []
        for name in sorted(n for n in apk.namelist() if re.fullmatch(r"classes\d*\.dex", n)):
            dexes.append(apk.extract(name, folder))
        todo = pairs(Emulator(dexes), cars)
        out = {}
        with multiprocessing.Pool(workers, initializer=start, initargs=(dexes,)) as pool:
            for n, (pick, found) in enumerate(pool.imap_unordered(one, sorted(todo.items())), 1):
                out[pick] = found
                if n % 25 == 0 or n == len(todo):
                    print(f"{n} / {len(todo)}", flush=True)
    (FOUND / "nwd_rules.json").write_text(json.dumps(out, sort_keys=True) + "\n", encoding="utf-8", newline="\n")
    print(sum("error" not in v for v in out.values()), "drivers translated,", sum("error" in v for v in out.values()), "not")


if __name__ == "__main__":
    main()
