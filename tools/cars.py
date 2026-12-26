#!/usr/bin/env python3
"""Checks the cars of the catalog and writes catalog/cars/index.json, which the launcher reads.

    python tools/cars.py              check all, write the index
    python tools/cars.py --check      check all, fail if the index is not up to date (for CI)
    python tools/cars.py add FILE.zip take in what a user has handed in ("Bagikan mobilku" in the launcher)

Needs nothing but Python 3.8 or newer.
"""
import hashlib, io, json, re, struct, sys, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CARS = ROOT / "catalog" / "cars"
BUILT_IN = ROOT / "app" / "src" / "main" / "assets" / "profiles"
BRANDS = ROOT / "app" / "src" / "main" / "assets" / "brands.json"
BODIES = ("trax", "hatchback", "sedan", "suv", "mpv", "pickup")
STATUS = ("start", "works", "proven")
LARGEST_MODEL = 12 << 20
# What must never be handed on: a chassis number, a place, an address in the network.
PRIVATE = [(r"\b[A-HJ-NPR-Z0-9]{17}\b", "looks like a chassis number"), (r"\b(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}\b", "looks like a MAC address"),
           (r'"(?:lat|lon|latitude|longitude)"', "holds a place"), (r"\b(?:10|192\.168|172\.(?:1[6-9]|2\d|3[01]))(?:\.\d{1,3}){2,3}\b", "holds a private network address")]


class Wrong(Exception):
    pass


def load(path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        raise Wrong(f"{path}: {e}")


def parent(name):
    path = BUILT_IN / f"{name}.json"
    if not path.exists():
        raise Wrong(f'extends "{name}", which does not come with the launcher')
    return load(path)


def signals(profile, depth=0):
    """All signals that the profile and those it extends listen for, in their order."""
    if depth > 4:
        raise Wrong("extends goes round in circles")
    found = []
    for source in profile.get("sources", []):
        for rule in source.get("rules", []):
            if "signal" not in rule:
                raise Wrong(f"a rule of source {source.get('id', source.get('type'))} names no signal")
            found.append(rule["signal"])
    if profile.get("extends"):
        found += signals(parent(profile["extends"]), depth + 1)
    off = profile.get("off", [])
    return [s for i, s in enumerate(found) if s not in found[:i] and s not in off]


def whole_car(profile):
    base = whole_car(parent(profile["extends"])) if profile.get("extends") else {}
    return {**base, **profile.get("car", {})}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def model(path):
    data = path.read_bytes()
    if len(data) > LARGEST_MODEL:
        raise Wrong(f"{path.name} has {len(data) >> 20} MB, at most {LARGEST_MODEL >> 20} are allowed")
    if len(data) < 20 or struct.unpack("<4sII", data[:12])[:2] != (b"glTF", 2):
        raise Wrong(f"{path.name} is no glTF 2.0 file (.glb)")
    return data


def check(folder, makes):
    car = load(folder / "car.json")
    if car.get("id") != folder.name or not re.fullmatch(r"[a-z0-9]+(-[a-z0-9]+)*", folder.name):
        raise Wrong("the id must be the name of the folder: small letters, digits and -")
    for key in ("make", "model", "status", "licence", "updated"):
        if not isinstance(car.get(key), str) or not car[key]:
            raise Wrong(f"car.json lacks {key}")
    if car["make"] not in makes:
        raise Wrong(f'unknown make "{car["make"]}": add it to app/src/main/assets/brands.json, a name is enough')
    if car["status"] not in STATUS:
        raise Wrong(f"status must be one of {', '.join(STATUS)}")
    if car["licence"] != "CC0-1.0":
        raise Wrong("profiles are handed on as CC0-1.0")
    years = car.get("from", 0), car.get("to", 0)
    if not all(isinstance(y, int) for y in years) or years[0] and not 1980 <= years[0] <= 2100 or years[1] and years[1] < years[0]:
        raise Wrong("from and to are years; to is 0 as long as the car is made")
    text = (folder / "profile.json").read_text(encoding="utf-8")
    everything = text + (folder / "car.json").read_text(encoding="utf-8")
    for pattern, why in PRIVATE:
        if re.search(pattern, everything):
            raise Wrong(f"{why}: take it out")
    profile = load(folder / "profile.json")
    if profile.get("id") != car["id"] or profile.get("format") != 1:
        raise Wrong('profile.json needs the same id, and "format": 1')
    about = whole_car(profile)
    body = about.get("model", "suv")
    if body not in BODIES:
        raise Wrong(f"car.model must be one of {', '.join(BODIES)}; a model of its own goes into model.glb")
    heard = signals(profile)
    if car["status"] == "start" and heard:
        car["status"] = "works"
    if car["status"] != "start" and not heard:
        raise Wrong(f"status is {car['status']}, but no signal is mapped")
    out = {"id": car["id"], "make": car["make"], "model": car["model"], "from": years[0], "to": years[1], "unit": car.get("unit", ""), "status": car["status"], "by": car.get("by", ""),
           "updated": car["updated"], "energy": about.get("energy", "fuel"), "transmission": about.get("transmission", ""), "body": body, "signals": heard,
           "profileSha256": sha((folder / "profile.json").read_bytes())}
    if car.get("model3d"):
        if not car.get("modelLicence"):
            raise Wrong("a model needs modelLicence: who made it, and under which licence it may be handed on")
        data = model(folder / car["model3d"])
        out.update(model3d=car["model3d"], modelSha256=sha(data), size=len(data))
    known = {"car.json", "profile.json", "README.md", car.get("model3d")}
    extra = [p.name for p in folder.iterdir() if p.name not in known]
    if extra:
        raise Wrong(f"does not belong here: {', '.join(extra)}")
    return out


def add(name):
    with zipfile.ZipFile(name) as z:
        names = [n for n in z.namelist() if not n.endswith("/")]
        folders = {n.split("/")[0] for n in names}
        if len(folders) != 1 or not re.fullmatch(r"[a-z0-9-]{1,64}", next(iter(folders))):
            raise Wrong("one folder is wanted, named after the car")
        to = CARS / next(iter(folders))
        for n in names:
            if not re.fullmatch(r"[a-z0-9-]+/(car\.json|profile\.json|model\.glb)", n):
                raise Wrong(f"does not belong here: {n}")
            if z.getinfo(n).file_size > LARGEST_MODEL:
                raise Wrong(f"{n} is too large")
        to.mkdir(parents=True, exist_ok=True)
        for n in names:
            (to / n.split("/")[1]).write_bytes(z.read(n))
    print(f"taken in: {to.relative_to(ROOT)}. Look through it before you commit it.")


def main(args):
    if args[:1] == ["add"]:
        add(args[1])
    makes = {b["id"] for b in json.loads(BRANDS.read_text(encoding="utf-8"))}
    cars, wrong = [], 0
    for folder in sorted(p for p in CARS.iterdir() if p.is_dir()):
        try:
            cars.append(check(folder, makes))
        except (Wrong, OSError) as e:
            wrong += 1
            print(f"{folder.name}: {e}", file=sys.stderr)
    text = json.dumps({"format": 1, "cars": cars}, ensure_ascii=False, separators=(",", ":")).replace('{"id"', '\n{"id"') + "\n"
    index = CARS / "index.json"
    if "--check" in args:
        if not index.exists() or index.read_text(encoding="utf-8") != text:
            wrong += 1
            print("index.json is not up to date: run python tools/cars.py", file=sys.stderr)
    elif not wrong:
        index.write_text(text, encoding="utf-8", newline="\n")
    print(f"{len(cars)} cars, {wrong} wrong")
    return 1 if wrong else 0


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except Wrong as e:
        sys.exit(str(e))
