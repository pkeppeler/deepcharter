"""Tests tools/hush.py (#920): the committed textures are what it writes, on any machine, and each tiles."""
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "sounds"))

import hush  # noqa: E402
import libm_nudge  # noqa: E402
import pngio  # noqa: E402
import recipes  # noqa: E402


ROOT = Path(__file__).resolve().parents[2]
JAVA = "src/main/java/io/github/pkeppeler/deepcharter/creature/hush"


class HushTextureTest(unittest.TestCase):
    def test_the_committed_files_are_what_it_writes_whichever_way_a_platform_rounds_libm(self):
        self.assertEqual([], libm_nudge.failed_checks("hush.py"))

    def test_a_skin_joins_itself_at_its_edges(self):
        """A seam is no sharper than the steps inside the skin."""
        for name in hush.LOOKS:
            image = pngio.decode((hush.OUT / f"hush_{name}.png").read_bytes(), name)

            def step(a, b):
                total = 0
                for y in range(image.height):
                    at, to = (4 * (y * image.width + x) for x in (a, b))
                    total += sum(abs(image.pixels[at + c] - image.pixels[to + c]) for c in range(3))
                return total / image.height

            inside = sum(step(x, x + 1) for x in range(0, image.width - 1, 8)) / len(range(0, image.width - 1, 8))
            self.assertLess(step(image.width - 1, 0), 2 * inside + 6, name)

    def test_the_game_knows_how_long_each_sound_lasts(self):
        """HushSound's ticks keep a sound to itself until it is over, so each is at least its file's length."""
        source = (ROOT / JAVA / "HushSound.java").read_text()
        ticks = dict(re.findall(r"^    (\w+)\((\d+)\)[,;]", source, re.M))
        self.assertEqual(6, len(ticks))
        for name, said in ticks.items():
            lasts = 20 * len(recipes.render(f"creature/hush_{name.lower()}").left) / recipes.RATE
            self.assertLessEqual(lasts, int(said), name)
            self.assertLess(int(said), lasts + 3, f"{name} is kept quiet for longer than it lasts")

    def test_a_blow_is_over_before_the_same_persons_next(self):
        strand = 20 * len(recipes.render("creature/hush_strand").left) / recipes.RATE
        pitch = float(re.search(r"float BLOW_PITCH = ([\d.]+)f;", (ROOT / JAVA / "Hush.java").read_text())[1])
        tuning = (ROOT / JAVA / "HushTuning.java").read_text()
        names = re.findall(r"int (\w+)", re.search(r"record Growth\(([^)]*)\)", tuning)[1])
        values = re.search(r"new Growth\(([^)]*)\)", tuning)[1].split(",")
        self.assertLessEqual(strand / pitch, int(dict(zip(names, values, strict=True))["cutTicks"]))


if __name__ == "__main__":
    unittest.main()
