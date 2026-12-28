"""Tests tools/scab_looks.py (#931): each look stands on its floor, is as big as a Scab may be, and shows the Sleeper's cold light."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import scab_looks as t  # noqa: E402

BLOCK = 16


class Looks(unittest.TestCase):
    def test_each_stands_on_its_floor_and_fits_a_bore(self):
        for look in t.LOOKS:
            for pose in t.POSES:
                with self.subTest(look=look, pose=pose):
                    lo, hi = t.limpet.extent(t.make(look, pose))
                    self.assertTrue(-4 <= lo[1] <= 0.5, f"its lowest point is {lo[1]:.1f} px from the floor")
                    # The narrowest bore is a Mole's, two blocks wide; the longest look may lie along a Hauler's, four.
                    self.assertLessEqual(hi[0] - lo[0], 2 * BLOCK)
                    self.assertLessEqual(hi[2] - lo[2], 4 * BLOCK)

    def test_each_shows_the_cold_light_that_nothing_else_in_the_layer_has(self):
        for look in t.LOOKS:
            for pose in t.POSES:
                with self.subTest(look=look, pose=pose):
                    self.assertIn("cold", {cube.material for _, cube in t.make(look, pose).cubes()})

    def test_fresh_and_cooled_crust_differ_at_a_glance(self):
        def light(state):
            image = t.limpet.pngio.decode(t.crust(state, 0))
            return sum(image.pixels[i] - image.pixels[i + 2] for i in range(0, len(image.pixels), 4)) / 256

        self.assertGreater(light("fresh"), light("cooled") + 60)


if __name__ == "__main__":
    unittest.main()
