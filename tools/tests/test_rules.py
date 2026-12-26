"""The same examples as RuleTest and FindTest of the launcher: what the tools say about a car and what the launcher reads has to be one and the same."""
import json, random, sys, unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))
import rules  # noqa: E402
from rules import Finder, Framing, Rule, Wrong, guess, hexed, unhex  # noqa: E402

NAMES = rules.known()


def rule(**o):
    return Rule({k.rstrip("_"): v for k, v in o.items()}, NAMES)


def message(rnd, door, kmh, gear):
    """A box that says a door bit, the speed, the gear and a counter, with a head, a length and a checksum."""
    b = [0x2E, 0x21, 5, 0x80 | door << 3, kmh * 10 >> 8, kmh * 10 & 255, gear, rnd.randrange(256)]
    return bytes(b + [sum(b[1:]) & 255 ^ 255])


class Rules(unittest.TestCase):
    def test_numbers(self):
        self.assertEqual(0x1234, rule(signal="rpm", byte=1, size=2).read(bytes([9, 0x12, 0x34])))
        self.assertEqual(0x3412, rule(signal="rpm", byte=1, size=2, order="little").read(bytes([9, 0x12, 0x34])))
        self.assertEqual(-2, rule(signal="outside", signed=True).read(b"\xfe"))
        self.assertEqual(-5, rule(signal="steering", size=2, signed="magnitude").read(bytes([0x80, 5])))
        self.assertAlmostEqual(12.6, rule(signal="volts", scale=.1).read(bytes([126])), 3)
        self.assertEqual(50, rule(signal="coolant", offset=-40).read(bytes([90])))
        self.assertEqual(5, rule(signal="gear_step", mask="0x70").read(b"\x5f"))
        self.assertIsNone(rule(signal="fuel", max=60).read(bytes([61])))
        self.assertIsNone(rule(signal="fuel", skip=[0, 255]).read(b"\xff"))
        self.assertIsNone(rule(signal="fuel", byte=4).read(b"\x01\x02"), "too short")

    def test_which(self):
        r = rule(signal="fuel", when="2E * 04 !00", byte=3)
        self.assertEqual(7, r.read(bytes([0x2E, 1, 4, 7])))
        for other in ([0x2E, 1, 4, 0], [0x2E, 1, 5, 7], [0x2E, 1]):
            self.assertIsNone(r.read(bytes(other)))

    def test_lever(self):
        r = rule(signal="gear", map={"0": "P", "1": "R", "0x2": "N", "3": "D"})
        self.assertEqual(["P", "N", "D", "?"], [r.read(bytes([x])) for x in (0, 2, 3, 9)])
        self.assertEqual("R", rule(signal="gear").of("R"))

    def test_text(self):
        self.assertEqual(1, rule(signal="brake").of("on"))
        self.assertEqual(0, rule(signal="brake").of("false"))
        self.assertEqual(1, rule(signal="turn_left", is_=[1, 17]).of("17"))
        self.assertAlmostEqual(36, rule(signal="speed", scale=3.6).of("10.0"), 3)
        self.assertIsNone(rule(signal="speed").of("fast"))

    def test_only_questions_that_read(self):
        """Whatever a profile says, nothing is ever written to a car."""
        for good in ("010C", "01 0D", "22F190", "2101", "0902", "ATRV"):
            rule(signal="rpm", request=good)
        for bad in ("04", "0401", "2E1234", "2F010203", "31010203", "1003", "2701", "1101", "14FFFFFF", "3E00", "ATSP0", "ATWM", "STN", "3B01"):
            with self.subTest(bad), self.assertRaisesRegex(Wrong, "only reads"):
                rule(signal="rpm", request=bad)

    def test_mistakes(self):
        for bad in ({"signal": "warp"}, {"signal": "rpm", "when": "2G"}, {"signal": "rpm", "size": 9}, {"signal": "gear", "map": {"1": "X"}}, {"signal": "rpm", "pattern": "("},
                    {"signal": "rpm", "header": "xyz"}, {}):
            with self.subTest(bad), self.assertRaises(Wrong):
                Rule(bad, NAMES)


class Frames(unittest.TestCase):
    def test_framing(self):
        self.assertEqual(3, len(Framing().whole(b"\x01\x02\x03")))
        xor = Framing({"head": "AA55", "length": 2, "add": 4, "check": "xor", "checkFrom": 2})
        good = bytes([0xAA, 0x55, 2, 7, 9, 2 ^ 7 ^ 9])
        self.assertEqual(good[:5], xor.whole(good))
        for bad in (good[:3] + b"\x08" + good[4:], b"\xaa", None):
            self.assertIsNone(xor.whole(bad))

    def test_hexadecimal(self):
        self.assertEqual(b"\x2e\xff\x00", unhex("2E ff:00"))
        self.assertIsNone(unhex("2E f"))
        self.assertIsNone(unhex("speed"))
        self.assertEqual("2E FF", hexed(b"\x2e\xff"))

    def test_guess(self):
        rnd, all_ = random.Random(5), []
        for i in range(40):
            b = [0x2E, 0x20 + i % 3, 3 + i % 3] + [rnd.randrange(256) for _ in range(3 + i % 3)]
            all_.append(bytes(b + [sum(b[1:]) & 255 ^ 255]))
        o = guess(all_)
        self.assertEqual(("2E", "sum-inverted"), (o["head"], o["check"]))
        for b in all_:
            self.assertEqual(b[:-1], Framing(o).whole(b))


class Search(unittest.TestCase):
    def find(self, signal, steps):
        """steps: (value, name, door, km/h, gear) one after the other."""
        rnd = random.Random(5)
        said = [{"value": v, "name": name, "bytes": [["log", -1, hexed(message(rnd, *state))] for _ in range(25)]} for v, name, *state in steps]
        return Finder(signal, NAMES[signal][0], said).find()

    def best(self, found, *state):
        return Rule(found[0]["rule"], NAMES).read(message(random.Random(9), *state))

    def test_flag(self):
        found = self.find("door_fl", [(i % 2, "open" if i % 2 else "closed", i % 2, 0, 1) for i in range(4)])
        self.assertEqual([1, 0], [self.best(found, door, 40, 3) for door in (1, 0)])

    def test_lever(self):
        places = "PRND"
        found = self.find("gear", [(p, p, 0, 0, 1 << i) for i, p in enumerate(places)] * 2)
        self.assertEqual(list(places), [self.best(found, 1, 0, 1 << i) for i in range(4)])

    def test_number(self):
        found = self.find("speed", [(kmh, str(kmh), 0, kmh, 4) for kmh in (0, 20, 45, 80)])
        self.assertAlmostEqual(63, self.best(found, 0, 63, 4), delta=1)

    def test_noise_is_not_offered(self):
        self.assertEqual([], self.find("door_fl", [(i % 2, str(i % 2), 0, 0, 1) for i in range(4)]))


class Profiles(unittest.TestCase):
    def test_those_that_come_along(self):
        """Every profile in the launcher and in the catalog can be read, with those that it extends."""
        all_ = sorted(rules.BUILT_IN.glob("*.json")) + sorted((ROOT / "catalog" / "cars").glob("*/profile.json"))
        self.assertGreater(len(all_), 5)
        for path in all_:
            with self.subTest(path.relative_to(ROOT).as_posix()):
                rules.sources(json.loads(path.read_text(encoding="utf-8")))

    def test_ones_own_rules_come_first(self):
        base = rules.merged(rules.parent("chevrolet-trax"))
        source = next(s for s in base["sources"] if s.get("rules"))
        mine = {**source["rules"][0], "byte": 6}
        whole = rules.merged({"extends": "chevrolet-trax", "sources": [{"type": source["type"], "id": rules.named(source), "rules": [mine]}]})
        told = next(s for s in whole["sources"] if rules.named(s) == rules.named(source))["rules"]
        same = [r for r in source["rules"] if (r["signal"], r.get("when", "")) == (mine["signal"], mine.get("when", ""))]
        self.assertEqual(mine, told[0])
        self.assertEqual(len(source["rules"]) - len(same) + 1, len(told), "what it replaces is gone, the others are still there")

    def test_what_does_not_exist(self):
        for bad in ({"extends": "no-such-car"}, {"off": ["warp"]}, {"sources": [{"type": "telepathy"}]}, {"signals": [{"id": "a b"}]}):
            with self.subTest(bad), self.assertRaises(Wrong):
                rules.sources(bad)


if __name__ == "__main__":
    unittest.main()
