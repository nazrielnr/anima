"""The packs of a country, made from a small piece of OpenStreetMap."""
import sys, tempfile, unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools"))
import countries  # noqa: E402

ROAD = """<osm><node id="1" lat="50" lon="8.5"><tag k="highway" v="motorway_junction"/><tag k="ref" v="10"/><tag k="name" v="A"/></node>
<node id="2" lat="50.03" lon="8.5"><tag k="highway" v="milestone"/></node>
<node id="3" lat="50.063" lon="8.5"><tag k="highway" v="motorway_junction"/><tag k="ref" v="17"/><tag k="name" v="B"/></node>
<node id="4" lat="50.061" lon="8.5"><tag k="barrier" v="toll_booth"/></node>
<node id="5" lat="50.08" lon="8.5"/>
<way id="9"><nd ref="1"/><nd ref="2"/><nd ref="3"/><nd ref="5"/><tag k="highway" v="motorway"/></way></osm>"""


class Packs(unittest.TestCase):
    def test_a_post_without_its_number(self):
        with tempfile.TemporaryDirectory() as d:
            f = Path(d) / "x.osm"
            f.write_text(ROAD, encoding="utf-8")
            ways, nodes = countries.osm(f)
        lines = [line.split("\t") for cell in countries.tolls(ways, nodes).cells.values() for line in cell]
        self.assertTrue({11, 12, 13, 14, 15, 16} <= {int(x[3]) for x in lines if x[0] == "K"})
        self.assertEqual(["B"], [x[3] for x in lines if x[0] == "G"])

    def test_exits_that_are_only_counted(self):
        self.assertFalse(countries.kilometres([(0, 1, False), (1.6, 2, False)]))
        self.assertFalse(countries.kilometres([(n * 1.02, n, False) for n in range(9)]))
        self.assertTrue(countries.kilometres([(0, 10, False), (7, 17, False)]))
        self.assertTrue(countries.kilometres([(0, 3, True), (1.6, 4, False), (2, 5, True)]))

    def test_posts_beside_the_road_and_exits_from_a_table(self):
        road = countries.Way({"highway": "motorway", "name": "X"}, [1, 2, 3], [(50, 8.5), (50.063, 8.5), (50.08, 8.5)])
        exits = {1: (50, 8.5, {"highway": "motorway_junction", "ref": "1", "name": "A IC"}), 2: (50.063, 8.5, {"highway": "motorway_junction", "ref": "2", "name": "B IC"})}
        posts = {8: (50.009, 8.5001, {"highway": "milestone", "distance": "31"}), 9: (50.054, 8.5001, {"highway": "milestone", "distance": "36"})}

        def found(nodes, **more):
            return {int(line.split("\t")[3]) for cell in countries.tolls([road], nodes, 1000, True, **more).cells.values() for line in cell if line[0] == "K"}
        self.assertEqual(set(), found(exits))
        self.assertTrue({31, 32, 33, 34, 35, 36} <= found({**exits, **posts}))
        self.assertTrue({31, 32, 33, 34, 35, 36} <= found(exits, exits_at={"X": {"A": 30, "B": 37}}))
        self.assertEqual(set(), found(exits, exits_at={"X": {"A": 30, "B": 90}}))  # the road is not that long

    def test_only_what_lies_in_the_country(self):
        pack = countries.Pack()
        pack.add("G", (1.35, 103.8), "Singapore")
        pack.add("G", (3.1, 101.7), "Kuala Lumpur")
        self.assertEqual(["103_1"], list(countries.inside("sg", pack).cells))


if __name__ == "__main__":
    unittest.main()
