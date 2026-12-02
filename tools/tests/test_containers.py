"""Tests tools/textures/containers.py: the committed furnace and chest screens are what it draws, and every slot well sits where
vanilla's screens draw an item, so nothing moves under the restyle (#1421)."""
import sys
import unittest
from pathlib import Path

TEXTURES = Path(__file__).resolve().parent.parent / "textures"
sys.path.insert(0, str(TEXTURES.parent))
sys.path.insert(0, str(TEXTURES))

import containers  # noqa: E402
import pngio  # noqa: E402


class ContainersTest(unittest.TestCase):
    def test_the_committed_screens_are_what_the_tool_draws(self):
        for path, canvas in containers.outputs().items():
            with self.subTest(path=path.name):
                self.assertFalse(pngio.stale(path, pngio.encode(canvas.to_rgba())),
                                 f"{path} is out of date: run tools/py tools/textures/containers.py")

    def test_each_slot_is_a_dark_cornered_well_at_vanillas_place(self):
        """Vanilla draws an item at a slot's corner plus one: the furnace's (56, 17), (56, 53) and (116, 35), the chest's rows from
        (8, 18), and the player's rows from (8, 84) in the furnace and (8, 140) in the chest sheet."""
        furnace = containers.furnace_panel()
        chest = containers.chest_panel()
        dark = containers.C["steel.1"]
        well = containers.C["steel.4"]
        expected = [(furnace, 55, 16), (furnace, 55, 52), (furnace, 111, 30)]
        for column in range(9):
            x = 7 + 18 * column
            expected += [(furnace, x, y) for y in (83, 101, 119, 141)]
            expected += [(chest, x, 17 + 18 * row) for row in range(6)]
            expected += [(chest, x, y) for y in (139, 157, 175, 197)]
        for canvas, x, y in expected:
            with self.subTest(x=x, y=y):
                self.assertEqual(dark, canvas.get(x, y))
                self.assertEqual(well, canvas.get(x + 1, y + 1))

    def test_the_panels_are_their_screens_size_and_clear_round_them(self):
        for canvas, height in ((containers.furnace_panel(), 166), (containers.chest_panel(), 222)):
            self.assertEqual(0, canvas.get(176, 0)[3])
            self.assertEqual(0, canvas.get(0, height)[3])
            self.assertEqual(255, canvas.get(175, height - 2)[3])


if __name__ == "__main__":
    unittest.main()
