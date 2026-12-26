#!/usr/bin/env python3
"""Makes what the launcher knows about the countries of the world.

    python tools/countries.py index
        catalog/countries/index.json: names, side of the road, looks of the signs, and which files of road data (BRouter) belong to each country, with their sizes.
        Sizes of sign packs come from OUT, if they are there.
    python tools/countries.py signs CC [--osm FILE.osm] [--out DIR]
        CC-signs.zip and CC-tolls.zip: what the road signs say, exits, arrows on lanes, toll gates, kilometre posts.
        From an .osm file (made with osmium, see .github/workflows/countries.yml), or without one from the public Overpass server: be sparing with that.
    python tools/countries.py where CC
        Prints where the extract of OpenStreetMap for this country lies (Geofabrik), for the workflow.
    python tools/countries.py kilometres CC
        tools/kilometres.json: at which kilometre each exit lies, from the tables of Wikipedia; for countries where few posts are mapped.
    python tools/countries.py check
        For CI: is the index in order?

Sources: OpenStreetMap contributors (ODbL), BRouter's road data, Natural Earth (public domain). Needs nothing but Python 3.8 or newer.

The packs are zip files with one text for each degree of longitude and latitude, "106_-7" for all between 106 and 107 E, 6 and 7 S, so that only what
lies near has to be read. Lines, tab-separated, places in millionths of a degree:
    signs  J lat lon number name                           an exit
           L lat lon lat2 lon2 left|through|right          the arrows on the lanes of a road that ends at the first place, coming from the second
           S lat lon lat2 lon2 exit roads;.. places;..     what the sign for a road says that begins at the first place towards the second
    tolls  N lat lon next;next                             which exits come after this one
           K lat lon km bearing A|B                        a kilometre post; A: the numbers go up
           G lat lon name                                  a toll gate
"""
import argparse, collections, json, math, re, sys, time, urllib.parse, urllib.request, zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
INDEX = ROOT / "catalog" / "countries" / "index.json"
EXITS = ROOT / "tools" / "kilometres.json"
SIGNS = INDEX.parent / "roadsigns.json"  # the signs of each country, edited by hand: see docs/COUNTRIES.md
OUT = ROOT / "build" / "countries"
SEGMENTS = "https://brouter.de/brouter/segments4/"
BORDERS = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/master/geojson/ne_50m_admin_0_countries.geojson"
OVERPASS = __import__("os").environ.get("OVERPASS", "https://overpass-api.de/api/interpreter")
AGENT = {"User-Agent": "Anima country tool"}

LEFT = set("ID MY SG TH BN TL PG AU NZ FJ JP HK MO IN PK BD LK NP BT MV GB IE IM JE GG MT CY ZA NA BW ZW ZM MZ MW TZ KE UG LS SZ MU SC JM BB BS TT GY SR DM GD LC VC KN AG FK "
           "AI BM IO KY CK CX CC MS NR NU NF PN SH SB TK TO TC TV VG VI WS KI".split())
# How the signs on motorways look: the ground for an exit, that for the road straight ahead, and the word above an exit. Everybody else: green, green, EXIT.
GREEN, BLUE, RED = "#0b7347", "#1557b0", "#b3261e"
LOOKS = {"ID": (GREEN, BLUE, "KELUAR"), "MY": (GREEN, GREEN, "KELUAR"), "BN": (GREEN, GREEN, "KELUAR")}
for codes, look in {
    "DE AT NL LU": (BLUE, BLUE, ""), "BE": (BLUE, BLUE, ""), "GB IE IM JE GG": (BLUE, BLUE, ""), "FR MC": (BLUE, BLUE, "SORTIE"), "ES AD": (BLUE, BLUE, "SALIDA"), "PT": (BLUE, BLUE, "SAÍDA"),
    "PL": (BLUE, BLUE, "ZJAZD"), "ZA NA BW": (BLUE, BLUE, "EXIT"), "HU": (BLUE, BLUE, "KIJÁRAT"), "NO": (BLUE, BLUE, ""), "IT SM VA": (GREEN, GREEN, "USCITA"), "CH LI": (GREEN, GREEN, ""),
    "MX AR CL CO PE EC UY PY BO VE CR PA GT HN NI SV DO CU": (GREEN, GREEN, "SALIDA"), "BR AO MZ": (GREEN, GREEN, "SAÍDA"), "CN HK MO TW JP": (GREEN, GREEN, "出口"), "KR": (GREEN, GREEN, "출구"),
    "TH": (GREEN, GREEN, "ทางออก"), "VN": (GREEN, GREEN, "LỐI RA"), "TR": (GREEN, GREEN, "ÇIKIŞ"), "SE": (GREEN, GREEN, ""), "DK": (GREEN, GREEN, ""), "FI": (GREEN, GREEN, ""),
    "SA AE QA KW BH OM": (BLUE, GREEN, "EXIT مخرج"), "EG MA DZ TN JO LB IQ": (BLUE, BLUE, "SORTIE مخرج")}.items():
    for c in codes.split():
        LOOKS[c] = look


def get(url, data=None, tries=3):
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, data=data, headers=AGENT), timeout=900) as r:
                return r.read()
        except OSError as e:
            if n == tries - 1:
                raise
            print(f"{e}, once more", file=sys.stderr)
            wait = getattr(e, "headers", None) and e.headers.get("Retry-After", "")
            time.sleep(min(int(wait), 600) + 1 if wait and wait.isdigit() else 30 * (n + 1))


# ---- the list of countries

def tile(lon, lat):
    """The file of BRouter for the 5 degrees from there on."""
    return ("W%d" % -lon if lon < 0 else "E%d" % lon) + "_" + ("S%d" % -lat if lat < 0 else "N%d" % lat)


def clipped(ring, axis, at, keep):
    """A polygon cut at a line (Sutherland and Hodgman)."""
    out = []
    for i, p in enumerate(ring):
        q = ring[i - 1]
        inside, before = (p[axis] - at) * keep >= 0, (q[axis] - at) * keep >= 0
        if inside != before:
            t = (at - q[axis]) / (p[axis] - q[axis])
            out.append([q[0] + (p[0] - q[0]) * t, q[1] + (p[1] - q[1]) * t])
        if inside:
            out.append(p)
    return out


def tiles(rings):
    found = set()
    for ring in rings:
        xs, ys = [p[0] for p in ring], [p[1] for p in ring]
        for x in range(math.floor(min(xs) / 5) * 5, math.ceil(max(xs) / 5) * 5, 5):
            strip = clipped(clipped(ring, 0, x, 1), 0, x + 5, -1)
            if not strip:
                continue
            for y in range(math.floor(min(p[1] for p in strip) / 5) * 5, math.ceil(max(p[1] for p in strip) / 5) * 5, 5):
                if clipped(clipped(strip, 1, y, 1), 1, y + 5, -1):
                    found.add((x, y))
    return found


def index(out):
    listing = get(SEGMENTS).decode()
    sizes = {m[1]: int(m[2]) for m in re.finditer(r'href="([EW]\d+_[NS]\d+)\.rd5".*?(\d+)\s*$', listing, re.M)}
    before = {c["id"]: c for c in json.loads(INDEX.read_text(encoding="utf-8"))["countries"]} if INDEX.exists() else {}
    countries, used = [], set()
    for f in json.loads(get(BORDERS))["features"]:
        p, g = f["properties"], f["geometry"]
        code = p["ISO_A2_EH"] if p["ISO_A2_EH"] != "-99" else p["ISO_A2"]
        if not re.fullmatch(r"[A-Z]{2}", code) or code == "AQ":
            continue
        rings = [part[0] for part in (g["coordinates"] if g["type"] == "MultiPolygon" else [g["coordinates"]])]
        names = sorted(tile(*t) for t in tiles(rings) if tile(*t) in sizes)
        used.update(names)
        # The box of the main land and all that is not on the other side of the world.
        def area(r):
            return abs(sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(r, r[1:]))) / 2
        big = max(rings, key=area)
        near = [r for r in rings if abs(r[0][0] - big[0][0]) < 40 and abs(r[0][1] - big[0][1]) < 25]
        box = [round(f(q[i] for r in near for q in r), 1) for f, i in ((min, 0), (min, 1), (max, 0), (max, 1))]
        c = {"id": code.lower(), "en": p["NAME_EN"], "name": p["NAME_ID"], "own": p.get("NAME_LOCAL") or "", "left": code in LEFT, "box": box, "at": [round(p["LABEL_Y"], 2), round(p["LABEL_X"], 2)], "tiles": names}
        if not c["own"]:
            del c["own"]
        if code in LOOKS:
            c["exit"], c["ahead"], c["word"] = LOOKS[code]
        for kind in ("signs", "tolls"):
            pack = out / f"{code.lower()}-{kind}.zip"
            if pack.exists():
                c[kind] = pack.stat().st_size
            elif kind in before.get(c["id"], {}):
                c[kind] = before[c["id"]][kind]
        countries.append(c)
    # A country's far islands come under its own letters, too: the largest one speaks for all of them.
    best = {}
    for c in countries:
        o = best.setdefault(c["id"], c)
        if o is not c:
            large, small = (c, o) if len(c["tiles"]) > len(o["tiles"]) else (o, c)
            large["tiles"] = sorted(set(large["tiles"]) | set(small["tiles"]))
            best[c["id"]] = large
    countries = sorted(best.values(), key=lambda c: c["en"])
    head = json.dumps({"format": 1, "updated": time.strftime("%Y-%m-%d"), "roads": {k: sizes[k] for k in sorted(used)}}, separators=(",", ":"))
    text = head[:-1] + ',"countries":[\n' + ",\n".join(json.dumps(c, ensure_ascii=False, separators=(",", ":")) for c in countries) + "\n]}\n"
    INDEX.parent.mkdir(parents=True, exist_ok=True)
    INDEX.write_text(text, encoding="utf-8", newline="\n")
    print(f"{len(countries)} countries, {len(used)} files of road data, {len(text) >> 10} KB")


def milestone(code):
    """Metres from one post to the next in a country."""
    d = json.loads(SIGNS.read_text(encoding="utf-8"))
    own = d["countries"].get(code, {}).get("milestones", d["default"]["milestones"])
    return {"km": 1000, "mi": 1609.344}[own]


def kilometre(code):
    """Of each road, "" for any: at which kilometre its exits lie, by their names or numbers.
    off: roads whose posts do not say what the table does, by how their names begin; start: what the posts of a road say where its table says 0."""
    c = json.loads(EXITS.read_text(encoding="utf-8"))["countries"].get(code, {})
    start, off = c.get("start", {}), tuple(c.get("off", []))
    return {road: {e: round(km + start.get(road, 0), 2) for e, km in x.items()} for road, x in c.get("roads", {}).items() if not (off and road.startswith(off))}


def counted(code):
    """Whether exits are numbered one after the other there, so that their numbers say nothing about kilometres."""
    d = json.loads(SIGNS.read_text(encoding="utf-8"))
    return {"distance": False, "counted": True}[d["countries"].get(code, {}).get("exits", d["default"]["exits"])]


def check():
    rules = json.loads(SIGNS.read_text(encoding="utf-8"))
    assert all(re.fullmatch(r"[a-z]{2}", c) for c in rules["countries"]), "a country in roadsigns.json"
    for c in rules["countries"]:
        milestone(c)
        counted(c)
    for c in json.loads(EXITS.read_text(encoding="utf-8"))["countries"]:
        assert all(isinstance(km, (int, float)) and 0 <= km < 3000 for road in kilometre(c).values() for km in road.values()), "kilometres of " + c
    d = json.loads(INDEX.read_text(encoding="utf-8"))
    for c in d["countries"]:
        assert re.fullmatch(r"[a-z]{2}", c["id"]) and c["en"] and c["name"] and len(c["box"]) == 4, c
        assert all(t in d["roads"] for t in c["tiles"]), c["id"]
    assert len({c["id"] for c in d["countries"]}) == len(d["countries"]) > 200, "a country twice"
    print("the index of countries is in order")


# ---- the signs of one country

class Way:
    __slots__ = ("tags", "nodes", "at")

    def __init__(self, tags, nodes, at):
        self.tags, self.nodes, self.at = tags, nodes, at


ROADS = "motorway trunk primary secondary tertiary".split()
CLASSES = set(ROADS + [r + "_link" for r in ROADS])


def overpass(code):
    kinds = "|".join(ROADS)
    query = f"""[out:json][timeout:800][maxsize:1000000000];area["ISO3166-1"="{code.upper()}"]->.a;
(way(area.a)[highway][~"^destination(:ref|:forward|:backward)?$"~"."];
way(area.a)[highway~"^({kinds})(_link)?$"][~"^turn:lanes(:forward|:backward)?$"~"."];way(area.a)[highway=motorway];);out geom;
(node(area.a)[highway=motorway_junction];node(area.a)[barrier=toll_booth];node(area.a)[highway=milestone][distance];);out;"""
    d = json.loads(get(OVERPASS, urllib.parse.urlencode({"data": query}).encode()))
    if d.get("remark"):
        raise SystemExit("Overpass: " + d["remark"])
    ways = [Way(e.get("tags", {}), e["nodes"], [(g["lat"], g["lon"]) for g in e["geometry"]]) for e in d["elements"] if e["type"] == "way" and all(e.get("geometry", [None]))]
    nodes = {e["id"]: (e["lat"], e["lon"], e.get("tags", {})) for e in d["elements"] if e["type"] == "node"}
    return ways, nodes


def osm(path):
    """An .osm file: nodes come before the ways that use them."""
    at, nodes, ways = {}, {}, []
    for _, e in ET.iterparse(path):
        if e.tag == "node":
            tags = {t.get("k"): t.get("v") for t in e.iter("tag")}
            n = int(e.get("id"))
            at[n] = float(e.get("lat")), float(e.get("lon"))
            if tags.get("highway") in ("motorway_junction", "milestone") or tags.get("barrier") == "toll_booth":
                nodes[n] = (*at[n], tags)
            e.clear()
        elif e.tag == "way":
            tags = {t.get("k"): t.get("v") for t in e.iter("tag")}
            ids = [int(n.get("ref")) for n in e.iter("nd") if int(n.get("ref")) in at]
            if tags.get("highway") and len(ids) > 1:
                ways.append(Way(tags, ids, [at[n] for n in ids]))
            e.clear()
    return ways, nodes


def distance(a, b):
    x = math.radians(b[1] - a[1]) * math.cos(math.radians((a[0] + b[0]) / 2))
    return math.hypot(x, math.radians(b[0] - a[0])) * 6371000


def bearing(a, b):
    x = math.radians(b[1] - a[1]) * math.cos(math.radians((a[0] + b[0]) / 2))
    return math.degrees(math.atan2(x, math.radians(b[0] - a[0]))) % 360


def turned(a, b):
    return abs((b - a + 180) % 360 - 180)


def clean(s):
    return ";".join(p.strip() for p in re.sub(r"[\t\r\n]+", " ", s or "").split(";") if p.strip())


def m(v):
    return round(v * 1e6)


class Pack:
    def __init__(self):
        self.cells = collections.defaultdict(set)

    def add(self, kind, at, *more):
        self.cells[f"{math.floor(at[1])}_{math.floor(at[0])}"].add("\t".join([kind, str(m(at[0])), str(m(at[1])), *map(str, more)]))

    def write(self, path):
        with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
            for name in sorted(self.cells):
                e = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
                e.compress_type = zipfile.ZIP_DEFLATED
                z.writestr(e, "\n".join(sorted(self.cells[name])) + "\n")
        print(f"{path.name}: {sum(map(len, self.cells.values()))} lines in {len(self.cells)} cells, {path.stat().st_size >> 10} KB")


def ref(tags):
    return clean(tags.get("ref")) or clean(tags.get("junction:ref"))


def signs(ways, nodes):
    pack = Pack()
    for n, (lat, lon, t) in nodes.items():
        if t.get("highway") == "motorway_junction" and (ref(t) or t.get("name")):
            pack.add("J", (lat, lon), ref(t), clean(t.get("name")))
    for w in ways:
        t = w.tags
        back = t.get("oneway") == "-1"
        one = back or t.get("oneway") == "yes" or t["highway"].startswith("motorway") or t["highway"].endswith("_link") and t.get("oneway") != "no"
        for side, tail in ((0, ":forward"), (1, ":backward")):
            mine = one and (side == 1) == back  # what is written without a direction holds for the one that is driven
            line = w.at[::-1] if side else w.at
            to = t.get("destination" + tail) or (t.get("destination") if mine else None)
            if to:
                roads = t.get("destination:ref" + tail) or (t.get("destination:ref") if mine else "")
                pack.add("S", line[0], m(line[1][0]), m(line[1][1]), clean(t.get("junction:ref")), clean(roads), clean(to))
            lanes = t.get("turn:lanes" + tail) or (t.get("turn:lanes") if mine else None)
            if lanes and t["highway"] in CLASSES and re.fullmatch(r"[a-z_;|]+", lanes) and re.search("left|right|reverse", lanes):
                pack.add("L", line[-1], m(line[-2][0]), m(line[-2][1]), lanes)
    return pack


class Piece:
    __slots__ = ("a", "b", "at", "along", "name", "posts")

    def __init__(self, a, b, at, name):
        self.a, self.b, self.at, self.along, self.name, self.posts = a, b, at, [0], name, []
        for p, q in zip(at, at[1:]):
            self.along.append(self.along[-1] + distance(p, q))


FITS = 1.05  # kilometres by which numbers and road may differ: both ends are rounded


def number(t):
    """What a mapped post says, in kilometres if it says so, or None."""
    d = t.get("distance", "")  # many are mapped without their number
    return (float(d.replace("km", "")), "km" in d) if re.fullmatch(r"\d+(\.\d+)?( ?km)?", d) else None


def beside(pieces, nodes):
    """Most posts are mapped where they stand, beside the road: each is given to the motorways it stands at."""
    side, grid = 20, collections.defaultdict(list)
    for n, (lat, lon, t) in nodes.items():
        if t.get("highway") == "milestone" and number(t):
            grid[round(lat * 500), round(lon * 500)].append((n, (lat, lon)))
    on = {p.a for p in pieces} | {p.b for p in pieces}
    for p in pieces:
        best = {}
        for i in range(1, len(p.at)):
            a, b = p.at[i - 1], p.at[i]
            for y in range(round(min(a[0], b[0]) * 500) - 1, round(max(a[0], b[0]) * 500) + 2):
                for x in range(round(min(a[1], b[1]) * 500) - 1, round(max(a[1], b[1]) * 500) + 2):
                    for n, o in grid.get((y, x), ()):
                        if n in on:
                            continue
                        long = p.along[i] - p.along[i - 1]
                        t = math.radians(turned(bearing(a, b), bearing(a, o))) if o != a else 0
                        along = min(max(distance(a, o) * math.cos(t), 0), long)
                        s = along / long if long else 0
                        off = distance(o, (a[0] + (b[0] - a[0]) * s, a[1] + (b[1] - a[1]) * s))
                        if off <= side and off < best.get(n, (1e9,))[0]:
                            best[n] = off, p.along[i - 1] + along
        p.posts = sorted((along, n) for n, (_, along) in best.items())


# What stands behind the name of an exit in some languages.
KIND = re.compile(r"(スマート|ハイウェイオアシス)?(IC|ＩＣ|SIC|JCT|ＪＣＴ|インターチェンジ|ジャンクション|出入口|出口|入口)$")


def plain(name):
    name = re.sub(r"<.*?>|[(（].*?[)）]|\s", "", name)
    return KIND.sub("", re.split(r"(?<=.)[/／・]", name)[0])


def kilometres(marks):
    """Whether numbers that fit the length of the road are kilometres. Two mapped posts prove it. Exits that are merely counted, 1, 2, 3, fit too where they
    lie a kilometre apart: so numbers have to be left out between them, and the road has to be long enough."""
    if sum(real for _, _, real in marks) >= 2:
        return True
    return abs(marks[-1][1] - marks[0][1]) >= 5 and any(abs(b[1] - a[1]) >= 2 for a, b in zip(marks, marks[1:]))


def tolls(ways, nodes, unit=1000, only_posts=False, exits_at={}):
    """Nobody maps every post. But in many countries the number of an exit is the kilometre at which it lies: then the road between two exits is as long as
    their numbers differ, and only where that is so the posts between them are put up. Real ones that are mapped count just the same.
    unit: metres from one post to the next, a mile where exits are numbered in miles.
    only_posts: the numbers of exits do not count.
    exits_at: what kilometre() knows."""
    pack = Pack()
    motorway = [w for w in ways if w.tags["highway"] == "motorway"]
    count = collections.Counter(n for w in motorway for n in w.nodes)
    pieces, starts_at = [], collections.defaultdict(list)
    for w in motorway:
        ids, at = (w.nodes[::-1], w.at[::-1]) if w.tags.get("oneway") == "-1" else (w.nodes, w.at)
        first = 0
        for i in range(1, len(ids)):
            if i == len(ids) - 1 or count[ids[i]] > 1 or ids[i] in nodes:
                p = Piece(ids[first], ids[i], at[first:i + 1], clean(w.tags.get("name")))
                pieces.append(p)
                starts_at[p.a].append(p)
                first = i

    beside(pieces, nodes)

    def scaled(n):
        km, said = number(n[2])
        return km * (1000 / unit if said else 1)

    def known(p, t):
        for road, exit in ((p.name, plain(t.get("name", ""))), ("", ref(t))):
            km = exits_at.get(road, {}).get(exit)
            if km is not None:
                return km

    def ahead(p):
        come, best, found = bearing(p.at[-2], p.at[-1]), 40, None
        for q in starts_at[p.b]:
            t = turned(come, bearing(q.at[0], q.at[1]))
            if t < best:
                best, found = t, q
        return found

    def exit_name(t):
        return re.sub(r"^(Simpang Susun|Exit|Gerbang Tol) ", "", clean(t.get("name")).split(";")[0])

    ends, used, posts = {p.b for p in pieces}, set(), []
    for start in sorted(pieces, key=lambda p: p.a in ends):
        way, p = [], start
        while p is not None and id(p) not in used:
            used.add(id(p))
            way.append(p)
            p = ahead(p)
        here, marks, at = [], [], 0
        for p in way:
            n = nodes.get(p.a)
            if n:
                t = n[2]
                if t.get("highway") == "motorway_junction":
                    here.append((n, exit_name(t)))
                    if known(p, t) is not None:
                        marks.append((at / unit, known(p, t) * 1000 / unit, True))
                    elif not only_posts and re.fullmatch(r"\d+", ref(t)):
                        marks.append((at / unit, int(ref(t)), False))
                elif t.get("highway") == "milestone" and number(t):
                    marks.append((at / unit, scaled(n), True))
            marks += [((at + along) / unit, scaled(nodes[n]), True) for along, n in p.posts]
            at += p.along[-1]
        for i, (n, name) in enumerate(here):
            names = []
            for _, other in here[i + 1:]:
                if len(names) == 2:
                    break
                if other and other != name and other not in names and len(other) <= 18 and not re.search(r"(?i)rest|tip|km ?\d", other):
                    names.append(other)
            if names:
                pack.add("N", n, ";".join(names))
        i = 0
        while i < len(marks) - 1:
            up = (marks[i + 1][1] > marks[i][1]) - (marks[i + 1][1] < marks[i][1])
            low, high, k = -1e9, 1e9, i
            for n in range(i, len(marks) if up else i):
                c = marks[n][1] - up * marks[n][0]
                l, h = max(low, c - FITS / 2), min(high, c + FITS / 2)
                if l > h:
                    break
                low, high, k = l, h, n
            if k == i or marks[k][0] - marks[i][0] < 1.5:
                i += 1
                continue
            if not kilometres(marks[i:k + 1]):
                i = k
                continue
            c, a0, a1, g = (low + high) / 2, marks[i][0] - 2, marks[k][0] + 2, 0
            for p in way:
                for q in range(1, len(p.at)):
                    s0, s1 = (g + p.along[q - 1]) / unit, (g + p.along[q]) / unit
                    if s1 < a0 or s0 > a1 or s1 == s0:
                        continue
                    k0, k1 = c + up * s0, c + up * s1
                    for km in range(math.ceil(min(k0, k1)), math.floor(max(k0, k1)) + 1):
                        t = (km - k0) / (k1 - k0)
                        if km < 0 or t >= 1:
                            continue
                        u, v = p.at[q - 1], p.at[q]
                        posts.append((a1 - a0, (u[0] + (v[0] - u[0]) * t, u[1] + (v[1] - u[1]) * t), km, round(bearing(u, v)), "A" if up > 0 else "B"))
                g += p.along[-1]
            i = k
    # One road above another has the same numbers: those of the longer count stay.
    kept = collections.defaultdict(list)
    for long, at, km, way, side in sorted(posts, key=lambda p: -p[0]):
        if all(distance(at, o) >= 1500 for o in kept[km, side]):
            kept[km, side].append(at)
            pack.add("K", at, km, way, side)
    exits = collections.defaultdict(list)
    for lat, lon, t in nodes.values():
        name = exit_name(t).split("/")[0].strip()
        if t.get("highway") == "motorway_junction" and name and not re.search(r"(?i)simpang|stasiun|rest|tip |km ?\d|interchange", name):
            for y in range(-1, 2):
                for x in range(-1, 2):
                    exits[round(lat * 50) + y, round(lon * 50) + x].append((lat, lon, name))
    for lat, lon, t in nodes.values():
        if t.get("barrier") != "toll_booth":
            continue
        near = {}
        for e in exits[round(lat * 50), round(lon * 50)]:
            near[e[2]] = min(near.get(e[2], 1e9), distance((lat, lon), e))
        best = sorted(near.items(), key=lambda e: e[1])[:2]
        pack.add("G", (lat, lon), best[0][0] if best and best[0][1] < 1000 and (len(best) == 1 or best[0][1] <= best[1][1] / 2) else "")
    return pack


# Countries that Geofabrik has without naming their letters.
WITHIN = {"SA": "gcc-states", "HK": "hong-kong", "MO": "macau"}


def wikipedia(lang, **more):
    d = {"format": "json", "formatversion": 2, "action": "query", "redirects": 1, "prop": "revisions", "rvprop": "content", "rvslots": "main", **more}
    pages, was = {}, collections.defaultdict(set)  # was: under which names a page was asked for
    while True:
        r = json.loads(get(f"https://{lang}.wikipedia.org/w/api.php", urllib.parse.urlencode(d).encode()))
        for p in r.get("query", {}).get("pages", []):
            if p.get("revisions"):
                pages[p["title"]] = p["revisions"][0]["slots"]["main"]["content"]
        for x in r.get("query", {}).get("redirects", []):
            was[x["to"]].add(x["from"])
        if "continue" not in r:
            return pages, was
        d.update(r["continue"])
        time.sleep(5)


def japan(names):
    roads = {}
    for i in range(0, len(names), 15):
        time.sleep(3)
        pages, was = wikipedia("ja", titles="|".join(names[i:i + 15]))
        for title, text in pages.items():
            exits, far = {}, -1
            for table in re.findall(r"\{\|.*?\n\|\}", text, re.S):
                if "起点" not in table and "から" not in table:
                    continue
                here = {}
                for row in re.split(r"\n\|-", table):
                    name = re.search(r"\[\[(?:[^\]|]*\|)?([^\]|]*(?:IC|JCT|出入口|出口|入口))(?:<[^>]*>)?\]\]", row)
                    km = re.search(r"\n[|!](?:[^|\n\[]*\|)?\s*(\d+\.\d+)\s*(?=\n|\||$|<|\{)", row[name.end():]) if name else None
                    if km and plain(name[1]):
                        here.setdefault(plain(name[1]), float(km[1]))
                if here and min(here.values()) >= far:  # a table that goes on where the last one ended, not one of a branch, which counts anew
                    exits, far = {**here, **exits}, max(here.values())
            if exits:
                roads.update({name: exits for name in was[title] | {title} & set(names)})
    return roads


def malaysia(names):
    pages, _ = wikipedia("en", generator="embeddedin", geititle="Template:MAL-junction list legend", geilimit=50, geinamespace=0)
    found = collections.defaultdict(set)
    for text in pages.values():
        for km, exit in re.findall(r"\{\{MYSint\|[^\n]*?\|km=\s*(\d+(?:\.\d+)?)\s*\|exit=\s*(\w+)", text) + re.findall(r"\n\|[^\n|]*\|\s*(\d+\.\d+)\s*\n!\s*style=\"background[^|\n]*\|\s*(\d\w*)\s*\n", text):
            found[exit].add(float(km))
    return {"": {e: min(k) for e, k in found.items() if max(k) - min(k) < 1}}  # not where two roads count differently


def exits(code, ways):
    """Asks Wikipedia for all motorways of the country."""
    long = collections.Counter()
    for w in ways:
        if w.tags["highway"] == "motorway":
            long[clean(w.tags.get("name"))] += sum(map(distance, w.at, w.at[1:]))
    names = sorted(n for n, metres in long.items() if n and metres > 15000)  # both sides together
    roads = {"jp": japan, "my": malaysia}[code](names)
    d = json.loads(EXITS.read_text(encoding="utf-8")) if EXITS.exists() else {"format": 1, "countries": {}}
    by_hand = {k: v for k, v in d["countries"].get(code, {}).items() if k in ("off", "start")}
    d["countries"][code] = {**by_hand, "source": "Wikipedia, CC BY-SA 4.0", "updated": time.strftime("%Y-%m-%d"), "roads": {r: dict(sorted(e.items(), key=lambda x: x[1])) for r, e in sorted(roads.items())}}
    text = json.dumps(d, ensure_ascii=False, indent=1)
    text = re.sub(r'(?<=[\d.]),\n\s+(?=")', ", ", text)
    EXITS.write_text(text + "\n", encoding="utf-8", newline="\n")
    print(f"{len(roads)} roads, {sum(map(len, roads.values()))} exits")


# Those that share an extract with others: only what lies in their own box is theirs.
SHARED = set("MY SG BN QA AE OM BH KW SA HT DO PS IL SN GM".split())


def inside(code, pack):
    if code.upper() not in SHARED:
        return pack
    west, south, east, north = next(c["box"] for c in json.loads(INDEX.read_text(encoding="utf-8"))["countries"] if c["id"] == code.lower())
    for name in list(pack.cells):
        lines = {x for x in pack.cells[name] for p in [x.split("\t")] if west - .1 <= int(p[2]) / 1e6 <= east + .1 and south - .1 <= int(p[1]) / 1e6 <= north + .1}
        if lines:
            pack.cells[name] = lines
        else:
            del pack.cells[name]
    return pack


def where(code):
    """The smallest extract that has all of the country."""
    all = [f["properties"] for f in json.loads(get("https://download.geofabrik.de/index-v1-nogeom.json"))["features"]]
    own = WITHIN.get(code.upper())
    fits = [p for p in all if (p["id"] == own if own else code.upper() in p.get("iso3166-1:alpha2", [])) and "pbf" in p["urls"]]
    if not fits:
        sys.exit(f"no extract for {code}")
    return min(fits, key=lambda p: len(p.get("iso3166-1:alpha2", [])))["urls"]["pbf"]


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("what", choices=["index", "signs", "kilometres", "where", "check"])
    a.add_argument("code", nargs="?")
    a.add_argument("--osm")
    a.add_argument("--out", type=Path, default=OUT)
    a = a.parse_args()
    if a.what == "check":
        return check()
    if a.what == "where":
        return print(where(a.code))
    a.out.mkdir(parents=True, exist_ok=True)
    if a.what == "index":
        return index(a.out)
    ways, nodes = osm(a.osm) if a.osm else overpass(a.code)
    ways = [w for w in ways if w.tags.get("highway") and len(w.at) > 1]
    if a.what == "kilometres":
        return exits(a.code.lower(), ways)
    print(f"{len(ways)} roads, {len(nodes)} places")
    code = a.code.lower()
    inside(code, signs(ways, nodes)).write(a.out / f"{a.code.lower()}-signs.zip")
    inside(code, tolls(ways, nodes, milestone(code), counted(code), kilometre(code))).write(a.out / f"{a.code.lower()}-tolls.zip")


if __name__ == "__main__":
    main()
