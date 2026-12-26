#!/usr/bin/env python3
"""The sentences of the launcher and their translations.

    python tools/lang.py check          Is every translation complete, and does it fit the code? (CI does this)
    python tools/lang.py todo en        Prints what lang/en.json lacks, ready to be filled in
    python tools/lang.py new de         Begins another language with all sentences

The launcher is written in Indonesian. app/src/main/assets/lang/<code>.json says for each sentence what it is called in that language; the keys are the
Indonesian ones. What a file lacks stays Indonesian on the screen. No packages are needed, only Python 3.8 or later.
"""
import argparse, json, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CODE = ROOT / "app/src/main/java/id/anima"
LANG = ROOT / "app/src/main/assets/lang"
PROFILES = ROOT / "app/src/main/assets/profiles"
LITERAL = re.compile(r'"((?:[^"\\]|\\.)*)"')
#: Tables whose words reach Lang.t by a variable: in these files every literal that reads like words counts.
TABLES = """AppsView CameraPage CarRoom CardFace CardPainter Cars ClimateRoom CountryPage DashcamService Extra EyeFeed Eyes HudPainter Media Park ParkRoom
Reading SensorPage SettingsView Settle Shelf Shortcut Switch Words""".split()
#: Names, and words that are the same everywhere or that nobody reads.
IGNORE = {
    w.replace("_", " ") for w in """ViewConstructor AnimaDashcam ClickableViewAccessibility StaticFieldLeak MissingPermission Anima Bluetooth Radio Dashcam Spotify Chevrolet_Trax Wi-Fi Port
    English Indonesia Apache_License_2.0 Celsius Fahrenheit adb_connect_ python_tools/probe.py_doctor pm_grant_ _&&_echo_ok not_this_one Jl._ Gg._ Google YT_Music
    ^Jalan_ ^Gang_ d_MMM SetTextI18n Android_""".split()}


def bare(s):
    """The code without its comments; strings stay."""
    out, i = [], 0
    while i < len(s):
        c = s[i]
        if c == '"':
            m = LITERAL.match(s, i)
            out.append(m[0])
            i = m.end()
        elif c == "'":
            j = s.index("'", i + 3 if s[i + 1] == "\\" else i + 1)
            out.append(s[i:j + 1])
            i = j + 1
        elif s.startswith("//", i):
            i = s.find("\n", i)
        elif s.startswith("/*", i):
            i = s.index("*/", i) + 2
        else:
            out.append(c)
            i += 1
    return "".join(out)


def first(s, i):
    """The literals in the first argument of a call that begins at i, and where they stand."""
    depth = 0
    while True:
        c = s[i]
        if c == '"':
            m = LITERAL.match(s, i)
            yield m
            i = m.end()
            continue
        if c == "'":
            i = s.index("'", i + 3 if s[i + 1] == "\\" else i + 1) + 1
            continue
        if c in "([{":
            depth += 1
        elif c in ")]}":
            if depth == 0:
                return
            depth -= 1
        elif c == "," and depth == 0:
            return
        i += 1


#: Short ones that do not look like a sentence.
ALSO = {"BBM"}


def words(t):
    """Whether it reads like something that is meant for people."""
    return t in ALSO or bool(re.match(r"^[A-ZÀ-Þ][a-zà-þ]", t) or re.search(r"[a-z] [a-z]", t)) and not re.search(r"[;{}=<>]|\w\.\w+\.\w|uniform|precision", t)


def sentences():
    """Every sentence with the files that say it."""
    all = {}
    for f in sorted(CODE.glob("*.java")):
        s, seen = bare(f.read_text(encoding="utf-8")), set()
        for m in re.finditer(r"\bLang\.([tf])\(", s):
            for k in first(s, m.end()):
                seen.add(k.start())
                before = s[max(0, k.start() - 9):k.start()]
                if k[1] and not re.search(r"equals\($|==\s*$", before) and re.search(r"[A-Za-z]{2}", k[1]):
                    all.setdefault(k[1], set()).add(f.stem)
        if f.stem in TABLES:
            for k in LITERAL.finditer(s):
                line = s[s.rfind("\n", 0, k.start()) + 1:s.find("\n", k.end())]
                if k.start() not in seen and words(k[1]) and k[1] not in IGNORE and not re.search(r"Log\.|Exception\(|@Suppress|equals\(\"" + re.escape(k[1]), line):
                    all.setdefault(k[1], set()).add(f.stem)
    for f in sorted(PROFILES.glob("*.json")):  # a name that is a make's stays as it is
        o = json.loads(f.read_text(encoding="utf-8"))
        for t in [o.get("note"), o.get("name") if f.stem in ("generic", "nwd", "fyt") else None] + [x.get("name") for x in o.get("signals", [])]:
            if t and words(t):
                all.setdefault(t, set()).add(f.name)
    return {json.loads('"' + k.replace("\\'", "'") + '"'): v for k, v in all.items()}


def holes(t):
    return re.findall(r"%(?:\d+\$)?[-.\d]*[a-zA-Z%]", t)


def check():
    all, wrong = sentences(), 0
    for f in sorted(LANG.glob("*.json")):
        d = json.loads(f.read_text(encoding="utf-8"))
        for k in sorted(set(all) - set(d)):
            print(f"{f.name} lacks: {json.dumps(k, ensure_ascii=False)}   ({', '.join(sorted(all[k]))})")
            wrong += f.name == "en.json"  # the others may be on their way
        for k in sorted(set(d) - set(all)):
            print(f"{f.name} has what nobody says any more: {json.dumps(k, ensure_ascii=False)}")
            wrong += 1
        for k, v in d.items():
            if sorted(holes(k)) != sorted(holes(v)):
                print(f"{f.name}: {json.dumps(k, ensure_ascii=False)} and its translation have different places to fill in")
                wrong += 1
    if wrong:
        sys.exit(f"{wrong} to put right. A word that is no sentence for the user belongs in IGNORE of tools/lang.py.")
    print(f"{len(all)} sentences, and every translation fits")


def write(code, d):
    LANG.mkdir(parents=True, exist_ok=True)
    (LANG / f"{code}.json").write_text(json.dumps(d, ensure_ascii=False, indent=0) + "\n", encoding="utf-8", newline="\n")


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("what", choices=["check", "todo", "new"])
    a.add_argument("code", nargs="?", help="de, fr, pt-BR …")
    o = a.parse_args()
    if o.what == "check":
        return check()
    if not o.code or not re.fullmatch(r"[a-z]{2}(-[A-Z]{2})?", o.code):
        a.error("say which language, for example: de")
    f = LANG / f"{o.code}.json"
    if o.what == "new":
        if f.exists():
            sys.exit(f"{f} is there already; see: todo {o.code}")
        write(o.code, {k: k for k in sentences()})
        return print(f"{f}: now translate what stands on the right of each colon")
    d = json.loads(f.read_text(encoding="utf-8")) if f.exists() else {}
    print(json.dumps({k: "" for k in sentences() if k not in d}, ensure_ascii=False, indent=0))


if __name__ == "__main__":
    main()
