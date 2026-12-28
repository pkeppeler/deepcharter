"""Tests tools/great_listener.py (#929): each look stands on its floor within the lair, and nothing hides a node from a person."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import great_listener as t  # noqa: E402

BLOCK = 8
# The lair's box of open air (LatticeTest), its half width in blocks, and how far a foot is from the middle on each axis.
HALF_ARENA = 12.5
FOOT = 9 * BLOCK


class Looks(unittest.TestCase):
    def test_each_look_fits_the_lair_and_stands_on_its_floor(self):
        for name, make in t.LOOKS.items():
            with self.subTest(look=name):
                lo, hi = t.pc.rest_bounds(make())
                self.assertLessEqual(max(-lo[0], hi[0], -lo[2], hi[2]) / BLOCK, HALF_ARENA + 0.5)
                self.assertTrue(-2 * BLOCK <= lo[1] <= 0, f"its lowest point is {lo[1] / BLOCK:.1f} blocks from the floor")

    def test_nothing_stands_in_front_of_a_node(self):
        for name, make in t.LOOKS.items():
            with self.subTest(look=name):
                model = make()
                nodes = [c for _, c in model.cubes() if c.material == "light" and c.origin[1] < 4 * BLOCK]
                self.assertGreaterEqual(len(nodes), 4)
                low, high = min(c.origin[1] for c in nodes), max(c.origin[1] + c.size[1] for c in nodes)
                middle = (low + high) / 2
                for bone, cube in model.cubes():
                    if cube.material == "light":
                        continue
                    points = list(t.pc.corners(model, bone, cube))
                    out = max(max(abs(p[0]), abs(p[2])) for p in points)
                    if min(p[1] for p in points) < middle < max(p[1] for p in points):
                        self.assertLessEqual(out, FOOT + 8, f"{bone.name} is before the node at its middle")


if __name__ == "__main__":
    unittest.main()
