#!/usr/bin/env python3
"""Puts the car lists of the head units and what has been translated of their readers into the launcher.

    python tools/headunit_assets.py

Reads mapping/headunits/{nwd,fyt}.json (tools/headunit_lists.py) and mapping/headunits/nwd_rules.json (tools/nwd_rules.py)
and writes app/src/main/assets/units/{nwd,fyt}.json. Needs nothing but Python 3.8.

One row of "cars" is one choice: make, model, years, variant, canbox, reader, key, shape, signals. "reader" is the
place in "readers" (-1: the head unit's profile as it is), "shape" an entry of "shapes" or "", "signals" how many signals are read.
"""
import collections
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FOUND = ROOT / "mapping" / "headunits"
ASSETS = ROOT / "app" / "src" / "main" / "assets"

# FYT names many cars in pinyin, or by the maker's own short word, at the start of a name.
PINYIN = {
    "toyota": "toyota fengtian camry corolla", "honda": "honda bentian accord crv", "nissan": "nissan richan tianlai qijun xiaoke",
    "ford": "ford foed fute focus mengdiou mustang territory", "hyundai": "hyundai xiandai sonata", "kia": "kia qiya qiyak",
    "chevrolet": "chevrolet xuefulan mairuibao silverado", "gmc": "gmc", "cadillac": "cadillac ats xts srx", "buick": "buick bieke",
    "mitsubishi": "mitsubishi sanling pajero xpander", "mazda": "mazda mazd", "volkswagen": "volkswagen dazhong mqb",
    "renault": "renault megane clio", "peugeot": "peugeot psa psaall", "fiat": "fiat feiyate", "dodge": "dodge doge ram",
    "chrysler": "chrysler", "opel": "opel", "landrover": "landrover lr", "jaguar": "jaguar", "porsche": "porsche", "maserati": "maserati",
    "ferrari": "ferrari", "bentley": "binli", "skoda": "skoda", "seat": "seat", "dacia": "dacia", "lada": "lada", "tata": "tata",
    "mahindra": "mahindra", "vinfast": "vinfast", "infiniti": "infiniti infinit infinite yinfeiniDi yingfeinidi", "genesis": "genesis",
    "alfaromeo": "alfa", "jeep": "jeep ziyouguang ziyouxia", "haval": "haval havalh havallow", "gwm": "changcheng changchengh wy",
    "changan": "changan", "chery": "qirui", "dongfeng": "dongfeng fengshen fengshenax fengguang dongnandx",
    "gac": "chuanqigs chuanqig chuanqiga", "jac": "jianghuai", "jmc": "jiangling jiangxi", "baic": "beiqi beiqibj", "foton": "futon",
    "roewe": "rongwei", "mg": "mingjue", "maxus": "shangqidatong datong", "besturn": "benteng", "hongqi": "hongqi", "geely": "jilie dihao boyue yuanjingx",
    "zhonghua": "zhonghua", "zotye": "zhongtait zhongtaisr", "venucia": "qichen qichent", "haima": "haimam", "baojun": "baojun",
    "ssangyong": "shuanglong", "isuzu": "isuzu", "byd": "byd",
}
# Names of chips and canbox makers that stand before the make.
PREFIXES = {"xp1", "xp", "elynx", "all", "rzc", "rzc1", "yl", "lz", "hzd", "wc", "wc1", "wc2", "bnr", "od", "luz", "hcx", "cyt", "xfy", "sp", "old", "new", "guochan", "turkey",
            "6606", "aiy", "ay", "cg", "hy", "ajcd600", "ajcd650", "allcom", "bg", "hz", "pa", "zh", "xbs", "dj"}
NAMES = {
    "byd": "BYD", "gmc": "GMC", "bmw": "BMW", "mg": "MG", "gwm": "GWM", "gac": "GAC", "jac": "JAC", "jmc": "JMC", "baic": "BAIC",
    "landrover": "Land Rover", "alfaromeo": "Alfa Romeo", "wuling": "Wuling", "benz": "Mercedes-Benz", "changan": "Changan",
    "lainnya": "Lainnya", "vinfast": "VinFast", "ssangyong": "SsangYong",
}
ALIASES = {"wuling": "wuling", "trumpche": "gac", "trumpchephev": "gac", "citroen": "citroen", "benz": "benz", "mercedesbenz": "benz"}
VARIANTS = {"all": "", "low": "tipe bawah", "middle low": "menengah bawah", "middle": "menengah", "middle high": "menengah atas", "high": "tipe atas",
            "top": "tipe teratas", "auto ac": "AC otomatis", "manual ac": "AC manual"}


# FYT often names only the car, not its make.
MODEL_MAKES = {
    "cadillac": "escalade cts ct5 ct6 xt5 srx ats xts sls", "fiat": "ducato faitducato faitdoblo doblo fiorino bravo faitaegea feiyatefeixiang feiyatezhiyue", "porsche": "cayenne macan panamera",
    "landrover": "freelander", "changan": "cs35 cs55 cs75 cs95", "toyota": "bz4x lc100 huangguan frontlander prado prodo camry camery reiz crown highland highlander rav4 sienna previa landcruise landcruiser landcruser cruiser lc200 luxun kaluola corolla levin yaris vios fortuner hilux sequoia tundra alpha alphard vellfire avalon prius harrier izoa chr 4runner innova rush raize",
    "honda": "crosstour fengfan crv civic siyu accord accod aodesai yage jade vezel hrv jazz fit city freed elysion pilot spirior greiz urv avancier acura odyssey brio brv wrv mobilio",
    "nissan": "tianlai qijun xiaoke cedric teana qashqai xtrail livina kicks navara sylphy murano mrano patrol terra almera magnite",
    "besturn": "bisum3 bisut3 bisut5 bisu", "geely": "bingyue bingyuepro binrui borui haoyue jiaji jiliec7 jiligc7 jiliyuanjing", "wuling": "hongguang hongguangmini",
    "jetour": "jietu", "bentley": "bent", "leapmotor": "leapmotor", "ikco": "ikco", "ford": "mengdiou mondeo focus foucs fiesta ranger everest kuga escape edge ecosport explorer escort expedition falcon territory mustang",
    "jeep": "grdcherokee grandcherokee cherokee wrangler compass zhinanzhe renegade gladiator",
    "dodge": "journey caliber durango", "hyundai": "veloster tucson santafe elantra creta stargazer palisade", "renault": "keleiao koleos duster kwid kadjar kangoo kelejia keleijia captur dokker fluence megane clio",
    "mazda": "bt50 cx3 cx4 cx5 cx7 cx8 cx9 atenza axela",
    "chevrolet": "cruze aveo orlando trax silverado equinox camaro trailblazer cavalier monza traverse suburban captiva colorado spin malibu lovarv",
    "buick": "junwei junyue kayan kayan2 laccrose excelle lacrosse envision gl6 gl8 encore enclave verano weilang yinglang", "opel": "astra astrah astraj astrak zafira corsa corsad corsae mokka insignia meriva merivab combo vectra tigra",
    "gmc": "yukon", "kia": "sportage sorento seltos carnival rio", "subaru": "forester outback xv",
    "mitsubishi": "galant pajero outlander oulande xpander xforce triton eclipsecross lancer",
    "suzuki": "baleno fronx grandvitara ignis jimmy jimny ertiga swift wagonr victoris taisor", "daihatsu": "xenia terios sigra ayla rocky gran",
    "volkswagen": "golf passat tiguan polo jetta magotan bora caddy lavida sagitar santana", "citroen": "citroen ds5 ds5ls ds6",
}
# The makes of China whose name stands glued to the car's.
BEGINS = {"changan": "changan", "chuanqi": "gac", "trumpchi": "gac", "changcheng": "gwm", "dongfeng": "dongfeng", "dongnan": "soueast", "fengshen": "dongfeng",
          "fengguang": "dongfeng", "fengxing": "dongfeng", "changfeng": "changfeng", "zhongtai": "zotye", "haval": "haval", "rongwei": "roewe", "mingjue": "mg",
          "jianghuai": "jac", "jiangling": "jmc", "beiqi": "baic", "baojun": "baojun", "dihao": "geely", "boyue": "geely", "yuanjing": "geely", "qirui": "chery",
          "benteng": "besturn", "zhonghua": "zhonghua", "gaoerfu": "volkswagen", "wuling": "wuling", "guanzhi": "qoros", "hanteng": "hanteng", "haima": "haima"}
SPELT = {"mazda3": "3", "navana": "Navara", "camery": "Camry", "accod": "Accord", "prodo": "Prado", "crv": "CR-V", "hrv": "HR-V", "xpander": "Xpander"}
# Words that only say which make is meant.
SAYS_MAKE = {"sanlin", "toyato", "toyota", "honda", "nissan", "ford", "gm", "mitsubishi", "suzuki", "lingmu", "hyundai", "xiandai", "kia", "qiya", "mazda",
             "mazd", "mzd", "vw", "sanling", "chevrolet", "xuefulan", "dazhong", "volkswagen", "renault", "peugeot", "psa", "psaall", "fiat", "feiyate"}
TRIMS = {"h": "tipe atas", "high": "tipe atas", "l": "tipe bawah", "low": "tipe bawah", "m": "menengah", "mh": "menengah atas", "top": "tipe teratas",
         "auto": "Auto", "hand": "Hand", "cd": "CD", "amp": "AMP", "noamp": "tanpa AMP", "noair": "tanpa AC", "sp": "SP", "tai": "TW", "shoudong": "manual",
         "zidong": "otomatis", "hy": "HY", "radio": "Radio", "screen": "layar", "na": "NA", "overseas": "Overseas", "oversea": "Overseas", "asean": "ASEAN", "oceania": "Oceania",
         "changeair": "AC diganti", "keepair": "AC asli"}


def norm(text):
    return re.sub(r"[^a-z0-9]", "", (text or "").lower())


def year(two):
    n = int(two)
    return 2000 + n if n <= 27 else 1900 + n if n >= 90 else 0


def fyt_name(text, brand):
    """(make or "", model, years, variant) out of a name such as OD_NISSAN_16Trail or GM 14 18Trax_H."""
    parts = [p for p in re.split(r"[_\s]+", text) if p]
    while len(parts) > 1 and parts[0].lower() in PREFIXES:
        parts.pop(0)
    # 10Avalon and 1213Camry are a year and a name, 4Runner and 7in are not
    words = []
    for p in parts:
        m = re.match(r"((?:\d\d)+)([A-Za-z].*)$", p)
        words += [m.group(1), m.group(2)] if m and m.group(2).lower() not in ("in", "inch") else [p]
    years, variant, rest = [], [], []
    for i, w in enumerate(words):
        if re.fullmatch(r"(?:\d\d)+", w) and len(w) <= 6 and all(year(w[k:k + 2]) for k in range(0, len(w), 2)):
            years += [year(w[k:k + 2]) for k in range(0, len(w), 2)]
        else:
            rest.append(w)
    while len(rest) > 1 and rest[-1].lower() in TRIMS:
        variant.insert(0, TRIMS[rest.pop().lower()])
    make = brand or ""
    # FYT files everything of GM under Chevrolet
    if make in ("", "chevrolet"):
        for w in rest:
            found = next((m for m in ("buick", "opel", "cadillac", "gmc") if w.lower() in MODEL_MAKES[m].split()), None)
            if found:
                make = found
                break
    if not make:
        maker = {w: m for m, text in PINYIN.items() for w in text.split()}
        cars = {w: m for m, text in MODEL_MAKES.items() for w in text.split()}
        for table in (maker, cars):
            for w in rest:
                found = table.get(w.lower()) or table.get(re.sub(r"\d+$", "", w.lower()))
                if found:
                    make = found
                    break
            if make:
                break
    if not make:
        make = next((m for w in rest for begin, m in BEGINS.items() if w.lower().startswith(begin)), "")
    while len(rest) > 1 and (rest[0].lower() in SAYS_MAKE or norm(rest[0]) == make):
        rest.pop(0)
    model = " ".join(SPELT.get(w.lower(), w) for w in rest) or text
    span = "" if not years else str(min(years)) if len(set(years)) == 1 else "%d-%d" % (min(years), max(years))
    return make, model, span, ", ".join(dict.fromkeys(variant))


def load(path):
    return json.loads(path.read_text(encoding="utf-8"))


class Makes:
    """The id and the name under which a make is listed."""

    def __init__(self):
        self.names = {b["id"]: b["name"] for b in load(ASSETS / "brands.json")}
        self.by_norm = {norm(n): i for i, n in self.names.items()}
        self.used = {}

    def of(self, text):
        n = norm(text)
        ident = ALIASES.get(n) or self.by_norm.get(n) or n or "lainnya"
        ident = self.by_norm.get(ident, ident)
        self.used.setdefault(ident, self.names.get(ident) or NAMES.get(ident) or text.strip())
        return ident


def car_of(profile):
    """The "car" part of a profile together with that of what it extends."""
    built = ROOT / "app" / "src" / "main" / "assets" / "profiles" / (profile.get("extends", "-") + ".json")
    return {**(car_of(load(built)) if built.is_file() else {}), **profile.get("car", {})}


def catalog():
    """The cars of the catalog by make and model, newest first: their shape, tank and tyres are known."""
    out = collections.defaultdict(list)
    for folder in sorted((ROOT / "catalog" / "cars").iterdir()):
        if folder.is_dir():
            car, profile = load(folder / "car.json"), load(folder / "profile.json")
            out[(car["make"], norm(car["model"]))].append((car.get("from", 0), car.get("to") or 9999, car["id"], car_of(profile)))
    for v in out.values():
        v.sort(reverse=True)
    return out


def shape_of(cars, make, model, years):
    found = cars.get((make, norm(model)))
    if not found:
        return None
    given = [int(x) for x in re.findall(r"(?:19|20)\d\d", years)]
    low, high = (given[0], 9999 if not years[-4:].isdigit() else given[-1]) if given else (0, 9999)
    for first, last, ident, car in found:
        if low <= last and high >= first:
            return ident, car
    return None


def spell(rows):
    """One spelling for each car: the one that the list uses most."""
    # "4Runner 2" beside a "4Runner" is one more way of reading the 4Runner, not another car
    there = {(r[0], norm(r[1])) for r in rows}
    for r in rows:
        m = re.match(r"(.*[A-Za-z]{3}.*?)\s+([1-9])$", r[1])
        if m and (r[0], norm(m.group(1))) in there:
            r[1], r[3] = m.group(1), ", ".join(x for x in (r[3], "jenis " + m.group(2)) if x)
        if r[1].lower() == "all":
            r[1] = "Semua model"
    used = collections.defaultdict(collections.Counter)
    for r in rows:
        used[(r[0], norm(r[1]))][r[1]] += 1
    for r in rows:
        r[1] = used[(r[0], norm(r[1]))].most_common(1)[0][0]


def signals_of(sources):
    return {r["signal"] for s in sources for r in s.get("rules", [])}


def tidy(rules):
    """Leaves out what a fit has made of noise, and what says the same twice."""
    out, seen = [], set()
    for r in rules:
        if "map" in r and r["signal"] not in ("ac_mode", "ac_fan", "seat_heat_left", "seat_heat_right", "seat_cool_left", "seat_cool_right"):
            continue
        if r["signal"] in ("speed", "rpm", "coolant", "outside", "fuel", "volts", "range", "odometer", "gearbox", "oil_temp") and "bit" in r:
            continue
        # a temperature of -40 is a byte that was never set, not a temperature
        if r["signal"] in ("coolant", "outside", "gearbox", "oil_temp", "intake_temp") and r.get("offset") == -40:
            r = dict(r, min=max(r.get("min", -39), -39))
        key = (r["signal"], r["when"])
        if key not in seen:
            seen.add(key)
            out.append({k: v for k, v in r.items() if not k.startswith("_")})
    return out


def table(unit, rows, readers, shapes, common, makes):
    # choices that look alike and are read alike are one, whatever the unit calls them inside
    alike = {}
    for r in rows:
        if r[0] == "mazda" and re.match(r"(?i)mazda\s?\d", r[1]):
            r[1] = re.sub(r"(?i)^mazda\s?", "", r[1])
        alike.setdefault(tuple(r[:6]) + (r[7],), r)
    rows = sorted(alike.values(), key=lambda r: (r[0], norm(r[1]), r[2], r[3], r[4]))
    # what still looks alike but is read otherwise is told apart by a number
    seen = collections.Counter()
    for r in rows:
        seen[tuple(r[:5])] += 1
        if seen[tuple(r[:5])] > 1:
            r[3] = ", ".join(x for x in (r[3], "cara ke-%d" % seen[tuple(r[:5])]) if x)
    used = {r[0] for r in rows}
    return {"format": 1, "unit": unit, "common": sorted(common), "makes": {k: v for k, v in sorted(makes.used.items()) if k in used},
            "shapes": shapes, "readers": readers, "cars": rows}


class Readers:
    def __init__(self):
        self.all, self.at = [], {}

    def place(self, sources):
        text = json.dumps(sources, sort_keys=True)
        if text not in self.at:
            self.at[text] = len(self.all)
            self.all.append(sources)
        return self.at[text]


def nwd(cars_known):
    profile = load(ASSETS / "profiles" / "nwd.json")
    box = next(s for s in profile["sources"] if s["id"] == "box")
    common = signals_of([s for s in profile["sources"] if s["id"] != "box"])
    if not (FOUND / "nwd_rules.json").exists():
        sys.exit("nothing translated yet: run tools/nwd_rules.py first")
    translated = load(FOUND / "nwd_rules.json")
    makes, readers, shapes, rows = Makes(), Readers(), {}, []
    for car in load(FOUND / "nwd.json")["cars"]:
        code = car["code"]
        o = translated.get(code["driver"] + "|" + code["protocol"], {})
        variant = next((v for v in o.get("variants", []) if code["car"] in v["keys"]), None)
        rules = tidy(variant["rules"]) if variant else []
        raise_box = code["protocol"] == "raise_2e"
        own = {"id": "box", "type": "log", "tag": box["tag"], "contains": box["contains"], "wake": box["wake"], "rules": rules}
        if "frame" in o:
            own["frame"] = o["frame"]
            own["hex"] = "--(%s[0-9A-F]+)$" % o["frame"]["head"]
        else:
            own["hex"], own["frame"] = box["hex"], box["frame"]
        # the messages that every Raise box sends stay; another maker's box may mean something else by them
        if not (raise_box and own["frame"] == box["frame"]):
            own["replace"] = True
        reader = readers.place([own]) if rules or not raise_box else -1
        told = common | signals_of([own]) | (signals_of([box]) if raise_box else set())
        make = makes.of(car["brand"])
        model = car["model"].strip()
        if "_trax_" in code["car"]:  # the app calls the Trax by its name elsewhere, Tracker
            model = "Trax"
        if norm(model).startswith(make) and re.match(r"(?i)%s[\s-]+\S" % re.escape(car["brand"].strip()), model):
            model = model[len(car["brand"].strip()):].lstrip(" -")
        years = car["years"].replace("-Now", "-").strip()
        shape = shape_of(cars_known, make, model, car["years"])
        if shape:
            shapes[shape[0]] = shape[1]
        rows.append([make, model, years, VARIANTS.get(car["variant"].lower(), car["variant"]), car["canbox"], reader, code["car"], shape[0] if shape else "", len(told)])
    return table("nwd", rows, readers.all, shapes, common, makes)


def fyt(cars_known):
    profile = load(ASSETS / "profiles" / "fyt.json")
    common = signals_of(profile["sources"])
    gm = load(ASSETS / "profiles" / "chevrolet-trax-fyt.json")["sources"]
    makes, readers, shapes, rows = Makes(), Readers(), {}, []
    for car in load(FOUND / "fyt.json")["cars"]:
        code = car["code"]
        brand, model, years, variant = fyt_name(car["model"], car["brand"])
        make = makes.of(brand or "lainnya")
        reader = readers.place(gm) if code["protocol"] == 61 else -1
        told = common | (signals_of(readers.all[reader]) if reader >= 0 else set())
        shape = shape_of(cars_known, make, model, years)
        if shape:
            shapes[shape[0]] = shape[1]
        rows.append([make, model, years, variant, car["canbox"], reader, code["name"], shape[0] if shape else "", len(told)])
    spell(rows)
    return table("fyt", rows, readers.all, shapes, common, makes)


def main():
    known = catalog()
    (ASSETS / "units").mkdir(exist_ok=True)
    for make in (nwd, fyt):
        out = make(known)
        path = ASSETS / "units" / (out["unit"] + ".json")
        path.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")
        read = sum(r[8] > len(out["common"]) for r in out["cars"])
        print(f'{out["unit"]}: {len(out["cars"])} choices, {len(out["makes"])} makes, {len(out["readers"])} readers, {read} that tell more than all cars do, '
              f'{path.stat().st_size // 1024} KB')


if __name__ == "__main__":
    main()
