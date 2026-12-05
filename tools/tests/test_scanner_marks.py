"""#1881 review: every ore's scanner mark (theme/scanner.json, <ore>OreMarkColor) is told apart from every other's.

#1883 review: so are the finds' small-cell marks, the tier 2 glint (findGlintColor) and each kind's mark
(<kind>_findMarkColor): a find under 6 px must not read as an ore, nor one kind as another. #1893 review: nor does
the crate cave's mark, and no mark reads as the pod's green.

A cell under the theme's oreMarkBelowPixels is one flat mark of its ore's colour, so two marks closer than MIN_MARK_DISTANCE
read as the same ore. ScannerLegibilityClientTest holds the four ores of its row to the same distance in a real render; this
holds every ore, with no world. The ores are those texgen draws (tools/textures/overlays.json, the blocks ending in _ore).
"""
import itertools
import json
import math
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
THEME = ROOT / "src/main/resources/assets/deepcharter/theme/scanner.json"
OVERLAYS = ROOT / "tools/textures/overlays.json"
# RGB distance (of 441) two marks keep apart, as ScannerLegibilityClientTest.MIN_MARK_DISTANCE.
MIN_MARK_DISTANCE = 30


def rgb(value: str) -> tuple[int, int, int]:
    digits = value.lstrip("#")
    return tuple(int(digits[i:i + 2], 16) for i in range(len(digits) - 6, len(digits), 2))


class ScannerMarksTest(unittest.TestCase):
    def test_every_ore_has_a_mark_and_no_two_marks_are_alike(self):
        theme = json.loads(THEME.read_text())
        ores = [block.removesuffix("_ore") for block in json.loads(OVERLAYS.read_text())["blocks"] if block.endswith("_ore")]
        self.assertTrue(ores)
        marks = {}
        for ore in ores:
            key = f"{ore}OreMarkColor"
            self.assertIn(key, theme, f"{ore} has no scanner mark")
            marks[ore] = rgb(theme[key])
        kinds = [key.removesuffix("_findMarkColor") for key in theme if key.endswith("_findMarkColor")]
        self.assertEqual(len(kinds), 3, "one mark for each find kind")
        for kind in kinds:
            marks[f"{kind} find"] = rgb(theme[f"{kind}_findMarkColor"])
        marks["find glint"] = rgb(theme["findGlintColor"])
        marks["crate cave"] = rgb(theme["caveCrateMarkColor"])
        # The pod's own cell and its ruler mark are green; no mark may read as the pod (#1893 review).
        marks["pod"] = rgb(theme["podColor"])
        marks["pod ruler mark"] = rgb(theme["rulerPodMarkColor"])
        for a, b in itertools.combinations(sorted(marks), 2):
            if {a, b} == {"pod", "pod ruler mark"}:
                continue
            with self.subTest(pair=(a, b)):
                self.assertGreaterEqual(math.dist(marks[a], marks[b]), MIN_MARK_DISTANCE)


if __name__ == "__main__":
    unittest.main()
