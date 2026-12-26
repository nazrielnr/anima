"""How the sentences are found in the code."""
import sys, unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import lang  # noqa: E402


class Sentences(unittest.TestCase):
    def test_comments_are_not_code(self):
        self.assertEqual('a("// no comment");  b', lang.bare('a("// no comment"); /* "one" */ b'))
        self.assertNotIn("gone", lang.bare("x = 'a'; // gone\ny = '\\''; /* gone */"))

    def test_first_argument_only(self):
        s = 'Lang.f(on ? "Nyala %d" : "Mati", other("bukan"))'
        self.assertEqual(["Nyala %d", "Mati"], [m[1] for m in lang.first(s, len("Lang.f("))])

    def test_what_reads_like_a_sentence(self):
        for yes in ("Rem tangan masih aktif", "Bensin", "pilih mobil"):
            self.assertTrue(lang.words(yes), yes)
        for no in ("uniform vec2 at;", "id.anima.MAP", "kmh", "a = b"):
            self.assertFalse(lang.words(no), no)

    def test_places_to_fill_in(self):
        self.assertEqual(["%s", "%.1f", "%%"], lang.holes("%s sampai %.1f%%"))


if __name__ == "__main__":
    unittest.main()
