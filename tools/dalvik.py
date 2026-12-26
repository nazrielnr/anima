"""A small emulator of Android's bytecode, for tools/nwd_rules.py: turns the methods of a decoder into Python functions.

The app itself is neither run nor installed. Every call that would leave the app (Android, Java, logging) is answered by a harmless stand-in
here, so what is emulated can only compute. Needs androguard (pip install androguard).
"""
import math
import re
import struct

from loguru import logger

logger.remove()  # androguard says a lot
from androguard.core.dex import DEX  # noqa: E402


class Stop(Exception):
    """The emulated code threw, looped for too long or did something this emulator cannot."""


class Obj:
    __slots__ = ("cls", "f")

    def __init__(self, cls):
        self.cls = cls
        self.f = {}


class Text(str):
    """A string that notes what it is compared with, to see whether the car version matters."""
    seen = None


def F(x):
    if x.__class__ is float:
        return x
    if x is None:
        return 0.0
    return struct.unpack("<f", struct.pack("<I", x & 0xFFFFFFFF))[0]


def D(x):
    if x.__class__ is float:
        return x
    if x is None:
        return 0.0
    return struct.unpack("<d", struct.pack("<Q", x & 0xFFFFFFFFFFFFFFFF))[0]


def s32(x):
    return ((x + 0x80000000) & 0xFFFFFFFF) - 0x80000000


def s64(x):
    return ((x + 0x8000000000000000) & 0xFFFFFFFFFFFFFFFF) - 0x8000000000000000


def s8(x):
    return ((x + 128) & 255) - 128


def idiv(a, b):
    if b == 0:
        raise Stop("division by zero")
    q = abs(a) // abs(b)
    return s64(q if (a < 0) == (b < 0) else -q)


def irem(a, b):
    return a - b * idiv(a, b)


def fdiv(a, b):
    if b == 0:
        return float("nan") if a == 0 or a != a else math.copysign(float("inf"), a) * math.copysign(1, b)
    return a / b


def f2i(x, bits=32):
    if x != x:
        return 0
    top = (1 << (bits - 1)) - 1
    return top if x >= top else -top - 1 if x <= -top - 1 else int(x)


def cmp(a, b, nan):
    if a != a or b != b:
        return nan
    return (a > b) - (a < b)


def zero(x):
    return x is None or (x.__class__ in (int, float, bool) and x == 0)


def default(t):
    return 0.0 if t in ("F", "D") else 0 if t in ("Z", "B", "S", "C", "I", "J") else None


def params_of(desc):
    desc = getattr(desc, "spaced", desc)
    return desc[desc.index("(") + 1:desc.index(")")].split()


STUBBED = ("Landroid/", "Ljava/", "Ljavax/", "Ldalvik/", "Lorg/", "Lcom/google/", "Lkotlin/", "Lcom/android/utils/",
           "Lcom/nwd/can/sdk/util/ALog;", "Lcom/nwd/can/sdk/util/LogView;", "Lcom/nwd/can/sdk/util/CanMonitorLogger;")


class Emulator:
    LIMIT = 4000  # backward jumps in one run

    def __init__(self, paths):
        self.classes = {}
        for p in paths:
            d = DEX(open(p, "rb").read())
            for c in d.get_classes():
                self.classes.setdefault(c.get_name(), c)
        self.methods = {}
        self.fields = {}
        self.compiled = {}
        self.clinits = {}
        self.statics = {}
        self.ready = set()
        self.steps = 0
        self.record = []
        self.invokes = 0

    # ---- classes
    def supers(self, name):
        while name in self.classes:
            yield name
            name = self.classes[name].get_superclassname()
        yield name

    def methods_of(self, name):
        m = self.methods.get(name)
        if m is None:
            m = self.methods[name] = {}
            if name in self.classes:
                for x in self.classes[name].get_methods():
                    m[x.get_name() + x.get_descriptor().replace(" ", "")] = x
        return m

    def find(self, cls, sig):
        for c in self.supers(cls):
            x = self.methods_of(c).get(sig)
            if x is not None and x.get_code() is not None:
                return c, x
        return None

    def reset(self):
        self.statics = {}
        self.ready = set()
        self.steps = 0
        self.record = []

    def initialise(self, cls):
        if cls in self.ready or cls not in self.classes or cls.startswith(STUBBED):
            return
        self.ready.add(cls)
        sup = self.classes[cls].get_superclassname()
        self.initialise(sup)
        for f in self.classes[cls].get_fields():
            v = f.get_init_value()
            if v is not None and "static" in f.get_access_flags_string():
                val = v.get_value()
                if f.get_descriptor() in ("Z", "B", "S", "C", "I", "J") and isinstance(val, int):
                    self.statics[(cls, f.get_name())] = val
                elif f.get_descriptor() == "Ljava/lang/String;" and isinstance(val, str):
                    self.statics[(cls, f.get_name())] = val
        if "<clinit>()V" in self.methods_of(cls):
            try:
                self.run(cls, self.methods_of(cls)["<clinit>()V"], [])
            except Stop:
                pass

    def sget(self, cls, name, t):
        for c in self.supers(cls):
            self.initialise(c)
            if (c, name) in self.statics:
                return self.statics[(c, name)]
        return default(t)

    def sput(self, cls, name, v):
        self.initialise(cls)
        self.statics[(cls, name)] = v

    def new(self, cls):
        if cls == "Ljava/lang/StringBuilder;":
            return []
        if cls in ("Ljava/util/HashMap;", "Ljava/util/LinkedHashMap;", "Ljava/util/TreeMap;", "Landroid/util/SparseArray;", "Ljava/util/concurrent/ConcurrentHashMap;"):
            return {}
        if cls == "Ljava/lang/String;":
            return Obj(cls)
        self.initialise(cls)
        return Obj(cls)

    # ---- calls
    def run(self, cls, method, args):
        key = (cls, method.get_name(), method.get_descriptor())
        f = self.compiled.get(key)
        if f is None:
            f = self.compiled[key] = self.compile(method)
        return f(self, args)

    def invoke(self, kind, cls, sig, args):
        """args: one entry per register word."""
        self.invokes += 1
        name = sig[:sig.index("(")]
        if kind in ("virtual", "interface") and args and isinstance(args[0], Obj):
            if args[0].cls == "$callback":
                self.called(name, sig, args)
                return 0 if not sig.endswith(";") else None
            found = self.find(args[0].cls, sig)
        elif cls.startswith(STUBBED):
            found = None
        else:
            if kind == "static":
                self.initialise(cls)
            found = self.find(cls, sig)
        if found and not found[0].startswith(STUBBED):
            return self.run(found[0], found[1], args)
        return self.stub(cls, name, sig, args)

    def called(self, name, sig, args):
        values, k = [], 1
        for t in params_of(sig):
            v = args[k] if k < len(args) else None
            k += 2 if t in ("J", "D") else 1
            if t == "F":
                v = F(v)
            elif t == "D":
                v = D(v)
            elif isinstance(v, Obj):
                v = dict(v.f, **{"$cls": v.cls})
            elif isinstance(v, list):
                v = list(v)
            values.append(v)
        self.record.append((name, values))

    def stub(self, cls, name, sig, args):
        plain, k = [], 0
        static = None
        types = params_of(sig)
        words = sum(2 if t in ("J", "D") else 1 for t in types)
        if len(args) == words + 1:
            self_, k = args[0], 1
        else:
            self_ = None
        for t in types:
            v = args[k]
            k += 2 if t in ("J", "D") else 1
            plain.append(F(v) if t == "F" else D(v) if t == "D" else v)
        ret = sig[sig.index(")") + 1:]
        if isinstance(self_, Obj):
            if name == "<init>" and cls == "Ljava/lang/Enum;":
                self_.f["$name"], self_.f["$ordinal"] = plain
                return None
            if name == "equals" and "$name" in self_.f:
                return int(self_ is plain[0])
            if name == "ordinal" and "$ordinal" in self_.f:
                return self_.f["$ordinal"]
            if name == "name" and "$name" in self_.f:
                return self_.f["$name"]
        try:
            if cls == "Ljava/lang/StringBuilder;" or cls == "Ljava/lang/StringBuffer;":
                if name == "<init>":
                    if plain and isinstance(plain[0], str):
                        self_.append(str(plain[0]))
                    return None
                if name == "append":
                    v = plain[0]
                    if types[0] == "C":
                        v = chr(v & 0xFFFF)
                    elif types[0] == "Z":
                        v = "true" if v else "false"
                    elif types[0] in ("F", "D"):
                        v = repr(round(v, 4))
                    elif v is None:
                        v = "null"
                    elif isinstance(v, list):
                        v = "".join(chr(x & 0xFFFF) for x in v) if types[0] == "[C" else "?"
                    self_.append(str(v) if not isinstance(v, Obj) else "?")
                    return self_
                if name == "toString":
                    return "".join(self_)
                if name == "length":
                    return len("".join(self_))
            if cls == "Ljava/lang/String;":
                if name == "<init>":
                    if plain and isinstance(plain[0], list):
                        data = plain[0]
                        if len(plain) > 2 and isinstance(plain[1], int):
                            data = data[plain[1]:plain[1] + plain[2]]
                        self_.f["$s"] = bytes(x & 255 for x in data).decode("latin-1")
                    return None
                if name == "valueOf":
                    v = plain[0]
                    return chr(v & 0xFFFF) if types[0] == "C" else str(v)
                if name == "format":
                    return ""
                s = self.text(self_)
                if name in ("equals", "contains", "startsWith", "endsWith", "equalsIgnoreCase", "indexOf", "matches"):
                    other = self.text(plain[0]) if plain else None
                    if isinstance(self_, Text) and Text.seen is not None and other is not None:
                        Text.seen.add((name, other))
                    if isinstance(plain[0] if plain else None, Text) and Text.seen is not None and s is not None:
                        Text.seen.add(("in" if name == "contains" else name, s))
                    if other is None:
                        return 0
                    if name == "equals":
                        return int(s == other)
                    if name == "equalsIgnoreCase":
                        return int(s.lower() == other.lower())
                    if name == "contains":
                        return int(other in s)
                    if name == "startsWith":
                        return int(s.startswith(other))
                    if name == "endsWith":
                        return int(s.endswith(other))
                    if name == "indexOf":
                        return s.find(other)
                    return int(re.fullmatch(other, s) is not None)
                if name == "length":
                    return len(s)
                if name == "charAt":
                    return ord(s[plain[0]])
                if name == "trim":
                    return s.strip()
                if name == "substring":
                    return s[plain[0]:] if len(plain) == 1 else s[plain[0]:plain[1]]
                if name == "split":
                    return s.split(plain[0])
                if name == "replace":
                    return s.replace(self.text(plain[0]), self.text(plain[1]))
                if name == "hashCode":
                    h = 0
                    for c in s:
                        h = s32(31 * h + ord(c))
                    if isinstance(self_, Text) and Text.seen is not None:
                        Text.seen.add(("hash", None))
                    return h
                if name == "getBytes":
                    return [s8(b) for b in s.encode("latin-1", "replace")]
                if name == "toUpperCase":
                    return s.upper()
                if name == "toLowerCase":
                    return s.lower()
                if name == "isEmpty":
                    return int(not s)
                if name == "toString":
                    return s
            if cls in ("Ljava/lang/Byte;", "Ljava/lang/Integer;", "Ljava/lang/Float;", "Ljava/lang/Short;", "Ljava/lang/Boolean;", "Ljava/lang/Long;", "Ljava/lang/Double;"):
                if name == "valueOf":
                    v = plain[0]
                    if isinstance(v, str):
                        v = float(v) if cls in ("Ljava/lang/Float;", "Ljava/lang/Double;") else int(v)
                    return ("$box", v)
                if name in ("byteValue", "intValue", "floatValue", "shortValue", "booleanValue", "longValue", "doubleValue"):
                    v = self_[1] if isinstance(self_, tuple) else 0
                    return float(v) if name in ("floatValue", "doubleValue") else int(v)
                if name == "parseInt":
                    return int(self.text(plain[0]), plain[1] if len(plain) > 1 else 10)
                if name in ("parseFloat", "parseDouble"):
                    return float(self.text(plain[0]))
                if name == "toHexString":
                    return format(plain[0] & 0xFFFFFFFF, "x")
                if name == "toString":
                    return str(plain[0] if plain else self_[1])
                if name == "<init>":
                    return None
                if name == "equals":
                    return int(self_ == plain[0])
                if name == "intBitsToFloat":
                    return F(plain[0])
            if cls in ("Ljava/util/Map;", "Ljava/util/HashMap;", "Landroid/util/SparseArray;", "Ljava/util/LinkedHashMap;") and isinstance(self_, dict):
                if name == "put":
                    self_[self.hashable(plain[0])] = plain[1]
                    return None
                if name == "get":
                    return self_.get(self.hashable(plain[0]))
                if name == "containsKey":
                    return int(self.hashable(plain[0]) in self_)
                if name == "size":
                    return len(self_)
                if name == "clear":
                    self_.clear()
                    return None
            if cls in ("Ljava/util/List;", "Ljava/util/ArrayList;") and isinstance(self_, Obj):
                items = self_.f.setdefault("$list", [])
                if name == "add":
                    items.append(plain[-1])
                    return 1
                if name == "get":
                    return items[plain[0]]
                if name == "size":
                    return len(items)
                if name == "clear":
                    items.clear()
                    return None
            if cls == "Ljava/lang/System;":
                if name == "arraycopy":
                    src, a, dst, b, n = plain
                    if a < 0 or b < 0 or n < 0 or a + n > len(src) or b + n > len(dst):
                        raise Stop("arraycopy")
                    dst[b:b + n] = src[a:a + n]
                    return None
                if name in ("currentTimeMillis", "nanoTime"):
                    self.steps += 1
                    return 1_700_000_000_000 + self.steps * 1000
            if cls == "Ljava/lang/Math;":
                if name == "abs":
                    return abs(plain[0])
                if name == "min":
                    return min(plain)
                if name == "max":
                    return max(plain)
                if name == "round":
                    v = math.floor(plain[0] + 0.5)
                    return int(v)
                if name == "floor":
                    return math.floor(plain[0]) * 1.0
                if name == "ceil":
                    return math.ceil(plain[0]) * 1.0
                if name == "pow":
                    return float(plain[0]) ** plain[1]
            if cls == "Ljava/text/DecimalFormat;":
                if name == "<init>":
                    if plain:
                        self_.f["$fmt"] = plain[0]
                    return None
                if name == "format":
                    fmt = self_.f.get("$fmt", "0.#") if isinstance(self_, Obj) else "0.#"
                    places = len(fmt.split(".")[1]) if "." in fmt else 0
                    return f"{plain[0]:.{places}f}"
            if cls == "Ljava/math/BigDecimal;":
                if name == "<init>":
                    self_.f["$v"] = float(plain[0])
                    return None
                if name == "setScale":
                    o = Obj(cls)
                    o.f["$v"] = round(self_.f["$v"], plain[0])
                    return o
                if name in ("floatValue", "doubleValue", "intValue"):
                    return self_.f["$v"] if name != "intValue" else int(self_.f["$v"])
            if name == "equals" and cls == "Landroid/text/TextUtils;":
                return int(self.text(plain[0]) == self.text(plain[1]))
            if name == "isEmpty" and cls == "Landroid/text/TextUtils;":
                return int(not self.text(plain[0]))
        except Stop:
            raise
        except Exception as e:  # the app would have thrown here
            raise Stop(f"{cls}{name}: {type(e).__name__}")
        if ret == "V":
            return None
        if ret == "Ljava/lang/String;":
            return ""
        return default(ret)

    @staticmethod
    def text(v):
        if isinstance(v, str):
            return v
        if isinstance(v, Obj):
            return v.f.get("$s")
        return None

    @staticmethod
    def hashable(v):
        if isinstance(v, (list, dict, Obj)):
            return id(v)
        return v

    # ---- compiling
    def compile(self, method):
        code = method.get_code()
        nregs, nins = code.get_registers_size(), code.get_ins_size()
        ins, at = [], 0
        for i in code.get_bc().get_instructions():
            ins.append((at, i))
            at += i.get_length() // 2
        by_at = dict(ins)
        order = [a for a, i in ins if not i.get_name().endswith("-payload") and i.get_name() != "fill-array-data-payload"]
        leaders = {0}
        for k, (a, i) in enumerate(ins):
            n = i.get_name()
            if n.startswith(("if-", "goto")):
                leaders.add(a + i.get_operands()[-1][1])
                leaders.add(a + i.get_length() // 2)
            elif n in ("packed-switch", "sparse-switch"):
                payload = by_at[a + i.get_operands()[-1][1]]
                for t in payload.get_targets():
                    leaders.add(a + t)
                leaders.add(a + i.get_length() // 2)
        starts = sorted(x for x in leaders if x in by_at)
        blocks, cur = {}, None
        for a, i in ins:
            if a in leaders:
                cur = blocks[a] = []
            cur.append((a, i))
        pool = []

        def const(v):
            pool.append(v)
            return f"K[{len(pool) - 1}]"

        def emit(start):
            out = []
            closed = False
            for a, i in blocks[start]:
                lines = self.line(a, i, by_at, const)
                out.extend(lines)
                n = i.get_name()
                if n.startswith(("goto", "return", "throw")) or n.endswith("switch"):
                    closed = True
                    break
                if n.startswith("if-"):
                    closed = True
                    break
                if n.endswith("-payload"):
                    out = ["raise Stop('ran into data')"]
                    closed = True
                    break
            if not closed:
                nxt = blocks[start][-1][0] + blocks[start][-1][1].get_length() // 2
                out.append(f"pc = {nxt}")
                out.append("continue")
            return out or ["raise Stop('empty block')"]

        src = ["def m(E, a, K):"]
        regs = [f"r{k}" for k in range(nregs)]
        if nregs - nins > 0:
            src.append("    " + " = ".join(regs[: nregs - nins]) + " = 0")
        for k in range(nins):
            src.append(f"    r{nregs - nins + k} = a[{k}] if len(a) > {k} else 0")
        src.append("    res = None")
        src.append("    pc = 0")
        src.append("    while True:")

        def tree(keys, pad):
            if len(keys) == 1:
                for ln in emit(keys[0]):
                    src.append(pad + ln)
                return
            mid = len(keys) // 2
            src.append(f"{pad}if pc < {keys[mid]}:")
            tree(keys[:mid], pad + "    ")
            src.append(f"{pad}else:")
            tree(keys[mid:], pad + "    ")

        tree(starts, "        ")
        env = dict(globals())
        exec(compile("\n".join(src), method.get_name(), "exec"), env)
        fn = env["m"]
        return lambda E, args, fn=fn, pool=pool: fn(E, args, pool)

    def line(self, a, i, by_at, const):
        n = i.get_name()
        ops = i.get_operands()
        regs = [o[1] for o in ops if int(o[0]) == 0]
        r = [f"r{x}" for x in regs]
        lit = next((o[1] for o in ops if int(o[0]) == 1), None)
        off = next((o[1] for o in ops if int(o[0]) == 3), None)
        ref = next((o[2] for o in ops if int(o[0]) >= 256), None)
        length = i.get_length() // 2

        def jump(to):
            back = "E.steps += 1\nif E.steps > E.LIMIT: raise Stop('too long')\n" if to <= a else ""
            return back + f"pc = {to}\ncontinue"

        def out(text):
            return text.split("\n")

        if n == "nop":
            return []
        if n.startswith("move-result"):
            return [f"{r[0]} = res"]
        if n == "move-exception":
            return [f"{r[0]} = None"]
        if n.startswith("move"):
            return [f"{r[0]} = {r[1]}"]
        if n.startswith("const-string"):
            return [f"{r[0]} = {const(str(i.get_operands()[1][2]) if len(ops[1]) > 2 else '')}"]
        if n == "const-class":
            return [f"{r[0]} = {const(ref)}"]
        if n.startswith("const"):
            return [f"{r[0]} = {lit}"]
        if n.startswith("return"):
            return ["return None" if n == "return-void" else f"return {r[0]}"]
        if n == "throw":
            return ["raise Stop('thrown')"]
        if n.startswith("goto"):
            return out(jump(a + off))
        if n.startswith("if-"):
            kind = n[3:]
            sign = {"eq": "==", "ne": "!=", "lt": "<", "ge": ">=", "gt": ">", "le": "<="}[kind[:2]]
            if kind.endswith("z"):
                if kind == "eqz":
                    cond = f"zero({r[0]})"
                elif kind == "nez":
                    cond = f"not zero({r[0]})"
                else:
                    cond = f"({r[0]} or 0) {sign} 0"
            elif kind in ("eq", "ne"):
                same = f"({r[0]} == {r[1]} or (zero({r[0]}) and zero({r[1]})))"
                cond = same if kind == "eq" else f"not {same}"
            else:
                cond = f"{r[0]} {sign} {r[1]}"
            yes = jump(a + off).split("\n")
            return [f"if {cond}:"] + ["    " + x for x in yes] + [f"pc = {a + length}", "continue"]
        if n in ("packed-switch", "sparse-switch"):
            payload = by_at[a + off]
            if n == "packed-switch":
                first = payload.first_key
                table = {first + k: a + t for k, t in enumerate(payload.get_targets())}
            else:
                table = {k: a + t for k, t in zip(payload.get_keys(), payload.get_targets())}
            return [f"pc = {const(table)}.get({r[0]}, {a + length})", "E.steps += 1",
                    "if E.steps > E.LIMIT: raise Stop('too long')", "continue"]
        if n == "fill-array-data":
            payload = by_at[a + off]
            w = payload.element_width
            raw = payload.get_data()
            vals = [int.from_bytes(raw[k:k + w], "little", signed=True) for k in range(0, payload.size * w, w)]
            return [f"{r[0]}[:{len(vals)}] = {const(vals)}"]
        if n == "new-instance":
            return [f"{r[0]} = E.new({ref!r})"]
        if n == "new-array":
            t = ref[1:]
            return [f"if {r[1]} > 70000 or {r[1]} < 0: raise Stop('array size')",
                    f"{r[0]} = [{default(t)!r}] * {r[1]}"]
        if n.startswith("filled-new-array"):
            return [f"res = [{', '.join(r)}]"]
        if n == "array-length":
            return [f"{r[0]} = len({r[1]}) if {r[1]} is not None else E.npe()"]
        if n.startswith("aget"):
            return [f"if {r[2]} < 0: raise Stop('index')", f"{r[0]} = {r[1]}[{r[2]}]"]
        if n.startswith("aput"):
            v = r[0]
            if n == "aput-byte":
                v = f"s8({r[0]})"
            elif n == "aput-boolean":
                v = r[0]
            return [f"if {r[2]} < 0: raise Stop('index')", f"{r[1]}[{r[2]}] = {v}"]
        if n.startswith(("iget", "iput", "sget", "sput")):
            cls, rest = ref.split("->", 1)
            name, t = rest.split(" ", 1)
            if n.startswith("sget"):
                return [f"{r[0]} = E.sget({cls!r}, {name!r}, {t!r})"]
            conv = f"F({r[0]})" if t == "F" else f"D({r[0]})" if t == "D" else r[0]
            if n.startswith("sput"):
                return [f"E.sput({cls!r}, {name!r}, {conv})"]
            if n.startswith("iget"):
                return [f"{r[0]} = {r[1]}.f.get({name!r}, {default(t)!r})"]
            return [f"{r[1]}.f[{name!r}] = {conv}"]
        if n.startswith("invoke"):
            kind = n.split("-", 1)[1].split("/")[0]
            cls, rest = ref.split("->", 1)
            sig = rest.replace(" ", "")
            typed = rest
            if kind in ("virtual", "interface", "direct", "static", "super"):
                # the descriptor keeps spaces between parameters for params_of
                return [f"res = E.invoke({kind!r}, {cls!r}, {const(Sig(sig, typed))}, [{', '.join(r)}])"]
        if n == "check-cast" or n.startswith("monitor"):
            return []
        if n == "instance-of":
            return [f"{r[0]} = 1 if isinstance({r[1]}, Obj) and {ref!r} in E.supers({r[1]}.cls) else 0"]
        return self.arith(n, r, lit)

    def npe(self):
        raise Stop("null")

    def arith(self, n, r, lit):
        two = n.endswith("/2addr")
        base = n.replace("/2addr", "")
        with_lit = "/lit" in base
        base = base.split("/")[0]
        if "-to-" in base:
            src, dst = base.split("-to-")
            v = r[1]
            if src == "float":
                v = f"F({v})"
            if src == "double":
                v = f"D({v})"
            text = {
                ("int", "byte"): f"s8({v})", ("int", "char"): f"{v} & 0xFFFF", ("int", "short"): f"((({v}) + 32768) & 0xFFFF) - 32768",
                ("int", "float"): f"float({v})", ("int", "double"): f"float({v})", ("int", "long"): v,
                ("long", "int"): f"s32({v})", ("long", "float"): f"float({v})", ("long", "double"): f"float({v})",
                ("float", "int"): f"f2i({v})", ("float", "long"): f"f2i({v}, 64)", ("float", "double"): v,
                ("double", "int"): f"f2i({v})", ("double", "long"): f"f2i({v}, 64)", ("double", "float"): v,
            }[(src, dst)]
            return [f"{r[0]} = {text}"]
        if base.startswith("neg-") or base.startswith("not-"):
            op, t = base.split("-")
            if op == "not":
                return [f"{r[0]} = ~{r[1]}"]
            return [f"{r[0]} = -F({r[1]})" if t == "float" else f"{r[0]} = -D({r[1]})" if t == "double" else f"{r[0]} = s{'64' if t == 'long' else '32'}(-{r[1]})"]
        if base.startswith("cmp"):
            t = base.split("-")[1]
            x, y = r[1], r[2]
            if t == "float":
                x, y = f"F({x})", f"F({y})"
            if t == "double":
                x, y = f"D({x})", f"D({y})"
            nan = 1 if base.startswith("cmpg") else -1
            return [f"{r[0]} = cmp({x}, {y}, {nan})"]
        if base.startswith("rsub"):
            return [f"{r[0]} = s32({lit} - {r[1]})"]
        op, t = base.split("-")
        if with_lit:
            x, y = r[1], str(lit)
        elif two:
            x, y = r[0], r[1]
        else:
            x, y = r[1], r[2]
        if t in ("float", "double"):
            conv = "F" if t == "float" else "D"
            x, y = f"{conv}({x})", f"{conv}({y})"
            text = {"add": f"{x} + {y}", "sub": f"{x} - {y}", "mul": f"{x} * {y}", "div": f"fdiv({x}, {y})", "rem": f"math.fmod({x}, {y})"}[op]
        else:
            wrap, bits = ("s64", 63) if t == "long" else ("s32", 31)
            full = "0xFFFFFFFFFFFFFFFF" if t == "long" else "0xFFFFFFFF"
            text = {
                "add": f"{wrap}({x} + {y})", "sub": f"{wrap}({x} - {y})", "mul": f"{wrap}({x} * {y})",
                "div": f"idiv({x}, {y})", "rem": f"irem({x}, {y})",
                "and": f"{x} & {y}", "or": f"{x} | {y}", "xor": f"{x} ^ {y}",
                "shl": f"{wrap}({x} << ({y} & {bits}))", "shr": f"{x} >> ({y} & {bits})",
                "ushr": f"{wrap}(({x} & {full}) >> ({y} & {bits}))",
            }[op]
        return [f"{r[0]} = {text}"]


class Sig(str):
    """'name(IJ)V' for looking up, with the parameter list kept readable."""

    def __new__(cls, plain, spaced):
        s = str.__new__(cls, plain)
        s.spaced = spaced
        return s

