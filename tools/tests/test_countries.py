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


if __name__ == "__main__":
    unittest.main()
