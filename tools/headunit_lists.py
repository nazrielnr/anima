#!/usr/bin/env python3
"""Reads the car lists out of the CAN bus apps of head units and writes them in one shape.

    python tools/headunit_lists.py --nwd CanAllInOne.apk --fyt CANBUS.apk --topway CarChoose.apk

The APKs are only read, never run or installed. What comes out goes to mapping/headunits/, which is not committed:
the lists belong to the makers of those apps. NWD and FYT need aapt2 and dexdump from the Android SDK
(ANDROID_HOME); TopWay needs nothing but Python 3.8.

One record is one choice in a head unit: unit, canbox, brand, model, years, variant, and what the unit itself
uses to select it (code).
"""
import argparse, collections, hashlib, json, os, re, subprocess, sys, tempfile, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "mapping" / "headunits"

# Brands as the lists spell them: English, pinyin (FYT) and Chinese (TopWay).
BRANDS = {
    "toyota": "toyota toyato fengtian 丰田", "honda": "honda bentian 本田", "daihatsu": "daihatsu dafa 大发",
    "mitsubishi": "mitsubishi sanlin 三菱", "suzuki": "suzuki lingmu 铃木", "nissan": "nissan richan 日产",
    "mazda": "mazda mazd mzd mazida 马自达", "hyundai": "hyundai xiandai 现代", "kia": "kia qiya 起亚",
    "chevrolet": "chevrolet chevy xuefulan gm 雪佛兰 通用", "ford": "ford fute 福特",
    "volkswagen": "volkswagen vw dazhong 大众", "byd": "byd 比亚迪", "geely": "geely jili 吉利",
    "wuling": "wuling 五菱", "perodua": "perodua 第二国产", "proton": "proton 宝腾", "subaru": "subaru 斯巴鲁",
    "lexus": "lexus 雷克萨斯", "benz": "benz mercedes 奔驰", "bmw": "bmw 宝马", "audi": "audi 奥迪",
    "volvo": "volvo 沃尔沃", "jeep": "jeep 吉普", "isuzu": "isuzu 五十铃", "peugeot": "peugeot biaozhi 标致",
}
# The cars of the catalog, by the names the lists use for them.
MODELS = {
    "byd-atto-3-2022": ["atto 3", "atto3", "yuan plus", "元plus"], "byd-dolphin-2021": ["dolphin", "海豚"],
    "byd-seal-2022": ["seal", "海豹"], "chevrolet-trax-2013": ["trax", "tracker", "chuangku", "创酷"],
    "daihatsu-terios-2018": ["terios"], "daihatsu-xenia-2015": ["xenia"],
    "ford-focus-2011": ["focus", "fukesi", "福克斯"], "ford-ranger-2011": ["ranger"],
    "geely-ex2-2025": ["ex2", "xingyuan 25", "星愿"], "honda-brio-2018": ["brio"],
    "honda-civic-2016": ["civic", "siyu", "思域"], "honda-cr-v-2017": ["crv", "cr-v"],
    "honda-hr-v-2015": ["hrv", "hr-v", "vezel", "缤智"], "honda-jazz-2014": ["jazz", "fit", "飞度"],
    "hyundai-creta-2022": ["creta", "ix25"], "hyundai-ioniq-5-2021": ["ioniq 5", "ioniq5"],
    "kia-seltos-2019": ["seltos"], "mazda-3-2019": ["mazda3", "mazda 3", "axela", "ankesela", "昂克赛拉"],
    "mazda-cx-5-2017": ["cx-5", "cx5"], "mitsubishi-pajero-sport-2015": ["pajero", "帕杰罗"],
    "mitsubishi-triton-2015": ["triton", "l200"], "mitsubishi-xpander-2017": ["xpander"],
    "nissan-navara-2014": ["navara", "np300"], "perodua-myvi-2018": ["myvi"], "proton-saga-2016": ["saga"],
    "suzuki-ertiga-2018": ["ertiga"], "suzuki-jimny-2018": ["jimny", "jimmy", "吉姆尼"], "suzuki-swift-2017": ["swift", "yuyan", "雨燕"],
    "toyota-avanza-2015": ["avanza"], "toyota-avanza-2021": ["avanza"],
    "toyota-corolla-altis-2019": ["corolla", "altis", "卡罗拉"], "toyota-fortuner-2015": ["fortuner"],
    "toyota-hilux-2015": ["hilux"], "toyota-kijang-innova-2015": ["innova"], "toyota-rush-2018": ["rush"],
    "toyota-yaris-2013": ["yaris", "雅力士"], "volkswagen-golf-7-2012": ["golf 7", "golf7", "高尔夫7"],
    "volkswagen-polo-2009": ["polo"], "wuling-air-ev-2022": ["air ev", "airev"],
}
# FYT canbox makers whose short names the Teyes model page spells out. The others are kept as written.
FYT_CANBOX = {"RZC": "Raise", "XP": "Simple Soft", "XP1": "Simple Soft", "XBS": "Xinbas", "BNR": "Binary",
              "HW": "Hiworld", "OD": "Oudi", "OUDI": "Oudi", "OuDi": "Oudi", "Oudi": "Oudi"}


def has(text, word):
    """Whether a word stands in a text; Latin words only between non-letters."""
    if word.isascii():
        return re.search(rf"(?<![a-z]){re.escape(word)}(?![a-z])", text) is not None
    return word in text


def spread(text):
    """A name both as written and split at capitals, so that "AllTrax" gives "trax" and "XianDai" stays "xiandai"."""
    plain = (text or "").replace("_", " ")
    return (plain + " | " + re.sub(r"(?<=[a-z])(?=[A-Z])", " ", plain)).lower().replace("wu ling", "wuling")


def brand_of(text):
    low = spread(text)
    for brand, words in BRANDS.items():
        if any(has(low, w) for w in words.split()):
            return brand
    return None


def tool(name):
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        sdk = str(Path.home() / ("AppData/Local/Android/Sdk" if os.name == "nt" else "Android/Sdk"))
    for folder in sorted(Path(sdk, "build-tools").glob("*"), reverse=True):
        for path in (folder / (name + ".exe"), folder / name):
            if path.is_file():
                return str(path)
    sys.exit(f"{name} not found: set ANDROID_HOME to the Android SDK")


def output(*args):
    return subprocess.run(args, capture_output=True, check=True).stdout.decode("utf-8", "replace")


# NWD: res/xml/config_factory_carbands_info.xml holds brand > model > years > version > canbox and its class.

def nwd(apk):
    aapt2 = tool("aapt2")
    words, key = {}, None
    for line in output(aapt2, "dump", "resources", apk).splitlines():
        m = re.match(r"^\s*resource (0x[0-9a-f]+) string/", line)
        if m:
            key = m.group(1)
            words[key] = {}
        elif re.match(r"^\s*(resource|type) ", line):
            key = None
        elif key:
            m = re.match(r'^\s*\(([^)]*)\) "(.*)"\s*$', line)
            if m:
                words[key][m.group(1)] = m.group(2)

    def say(value):
        if value.startswith("@0x"):
            found = words.get(value[1:], {})
            return found.get("en") or found.get("") or value
        return "" if value == '\\"\\"' or value == '""' else value

    cars, stack = [], []
    for line in output(aapt2, "dump", "xmltree", "--file", "res/xml/config_factory_carbands_info.xml", apk).splitlines():
        element = re.match(r"^(\s*)E: (\S+)", line)
        if element:
            depth = len(element.group(1))
            while stack and stack[-1][0] >= depth:
                stack.pop()
            stack.append((depth, element.group(2), {}))
            if element.group(2) == "canprotocal":
                cars.append([{tag: attributes for _, tag, attributes in stack}])
            continue
        attribute = re.match(r"^\s*A: (?:.*?:)?([A-Za-z0-9_]+)(?:\(0x[0-9a-f]+\))?=(.*)$", line)
        if attribute and stack:
            quoted = re.match(r'^"(.*)" \(Raw: ".*"\)$', attribute.group(2))
            stack[-1][2][attribute.group(1)] = quoted.group(1) if quoted else attribute.group(2)

    records = []
    for (chain,) in cars:
        a = {k: say(v) for part in chain.values() for k, v in part.items()}
        years = "-".join(y for y in (a.get("caryearFrom"), a.get("caryearTo")) if y)
        records.append({
            "unit": "nwd", "canbox": a.get("providerName"), "brand": a.get("bandName"), "model": a.get("cartypeName"),
            "years": years, "variant": a.get("carversionDesc", ""),
            "code": {"car": a.get("carversionKey"), "protocol": a.get("providerKey", "").replace("canprovider_", ""),
                     "driver": a.get("canManagerClassName", "").replace("com.nwd.can.service.impl.carcase.", ""),
                     "cmd": a.get("carTypeCmd")},
        })
    return records


# FYT: constants CAR_<protocol>_<canbox>_<car> of FinalCanbus; low 16 bits = protocol, the rest = variant.

def fyt(apk):
    dexdump, found, cls, name = tool("dexdump"), {}, None, None
    with tempfile.TemporaryDirectory() as folder:
        zipfile.ZipFile(apk).extract("classes.dex", folder)
        for line in output(dexdump, str(Path(folder, "classes.dex"))).splitlines():
            m = re.match(r"\s+(Class descriptor|name|value)\s+: '?(.*?)'?$", line)
            if not m:
                continue
            if m.group(1) == "Class descriptor":
                cls = m.group(2)
            elif m.group(1) == "name":
                name = m.group(2)
            elif cls.endswith("/FinalCanbus;") and name.startswith("CAR_") and re.fullmatch(r"-?\d+", m.group(2)):
                found[name] = int(m.group(2))

    records = []
    for name, value in found.items():
        parts = name.split("_")[1:]
        if parts and parts[0].isdigit():
            parts = parts[1:]
        if len(parts) < 2:
            continue  # A protocol group's own number, not a car.
        maker, rest = parts[0], "_".join(parts[1:])
        records.append({
            "unit": "fyt", "canbox": FYT_CANBOX.get(maker, maker), "brand": brand_of(rest), "model": rest,
            "years": "", "variant": "",
            "code": {"name": name, "value": value, "protocol": value & 0xFFFF, "variant": value >> 16},
        })
    return records


# TopWay: assets/json.txt is a tree: screen > canbox > brand > model > trim; a child's remark is the parent's path.

def topway(apk):
    z = zipfile.ZipFile(apk)

    def rows(member):
        return json.loads(z.read(member).decode("utf-8-sig"))["RECORDS"]

    english = {r["name"]: r["language"] for r in rows("assets/translate.json") if r.get("type") == "en-US"}
    tree = rows("assets/json.txt")
    children = collections.defaultdict(list)
    for row in tree:
        children[row["remark"]].append(row)

    def below(row):
        path = row["configId"] if row["superId"] == "root" else row["remark"] + "_" + row["configId"]
        return [c for c in children.get(path, []) if c["type"] == "0"]

    def say(row):
        return english.get(row["name"], row["name"]).strip()

    records = {}
    for screen in (r for r in tree if r["superId"] == "root"):
        for box in below(screen):
            for brand in below(box):
                for model in below(brand):
                    for trim in below(model) or [None]:
                        path = [box, brand, model] + ([trim] if trim else [])
                        code = [r["configId"] for r in path]
                        record = records.setdefault(tuple(code), {
                            "unit": "topway", "canbox": say(box),
                            "brand": brand_of(brand["name"]) or say(brand), "model": say(model), "years": "",
                            "variant": say(trim) if trim else "",
                            "code": {"path": code, "config": trim.get("configJson") if trim else None,
                                     "name": model["name"], "screens": []},
                        })
                        record["code"]["screens"].append(screen["configId"])
    return list(records.values())


def match(records):
    """Which records stand for a car of the catalog."""
    found = {}
    for car, names in MODELS.items():
        make = car.split("-")[0]
        hits = []
        for r in records:
            brand = brand_of(r["brand"]) if r["brand"] else None
            if brand and brand != make:
                continue
            text = spread(f'{r["model"]} {r["variant"]} {r["code"].get("name") or ""}')
            if any(has(text, n) for n in names if brand or len(n) >= 5):
                hits.append(r)
        found[car] = hits
    return found


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    for unit in ("nwd", "fyt", "topway"):
        ap.add_argument(f"--{unit}", metavar="APK")
    ap.add_argument("--out", type=Path, default=OUT)
    args = ap.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)

    every = []
    for unit, read in (("nwd", nwd), ("fyt", fyt), ("topway", topway)):
        apk = getattr(args, unit)
        if not apk:
            continue
        records = read(apk)
        every += records
        source = {"file": Path(apk).name, "sha256": hashlib.sha256(Path(apk).read_bytes()).hexdigest()}
        (args.out / f"{unit}.json").write_text(
            json.dumps({"source": source, "cars": records}, ensure_ascii=False, indent=1), encoding="utf-8")
        boxes = collections.Counter(r["canbox"] for r in records)
        print(f"{unit}: {len(records)} choices, {len(boxes)} canbox makers, most: "
              + ", ".join(f"{k} {v}" for k, v in boxes.most_common(5)))

    found = match(every)
    (args.out / "catalog-match.json").write_text(json.dumps(found, ensure_ascii=False, indent=1), encoding="utf-8")
    print("\ncar of the catalog: choices per unit")
    for car, hits in found.items():
        per = collections.Counter(r["unit"] for r in hits)
        print(f"  {car:32} " + "  ".join(f"{u} {per[u]:4}" for u in ("nwd", "fyt", "topway")))


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
