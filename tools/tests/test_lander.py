import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
sys.path.insert(0, str(ROOT / "tools/colony"))

import lander  # noqa: E402

OWN = ("deepcharter:lander_hull", "deepcharter:lander_strut", "deepcharter:lander_canopy", "deepcharter:salvage_crate")
# The ground it cuts and throws up: the surface's own blocks, which break as the plain does.
EARTH = ("deepcharter:basalt_outcrop", "deepcharter:regolith_packed", "minecraft:air")


def around(cell):
    x, y, z = cell
    return [(x + a, y + b, z + c) for a in (-1, 0, 1) for b in (-1, 0, 1) for c in (-1, 0, 1) if (a, b, c) != (0, 0, 0)]


class LanderTest(unittest.TestCase):
    def setUp(self):
        self.pieces = [lander.lander(), lander.mast()]

    def test_the_hull_has_no_hole_but_its_hatch_and_its_tear(self):
        """Air let in from outside, through faces only, does not reach the axis once the hatch and the tear are shut."""
        blocks = lander.lander().blocks
        solid = {cell for cell, (name, _) in blocks.items() if name == OWN[0]}
        solid |= {(x, y, w) for x in range(-12, 26) for y in range(-6, 30) for w in (-3, -4) if lander._hatch(x, y, w) == "way"}
        # The tear is shut too, right through: it is ripped open on purpose.
        solid |= {(x, y, w) for x in range(-12, 26) for y in range(-6, 30) for w in range(-6, 0) if lander._torn(x, y, w)}
        axis = (*lander._lean(0, 7), 0)
        self.assertNotIn(axis, solid)
        seen, queue = {axis}, [axis]
        while queue:
            x, y, z = queue.pop()
            self.assertLess(abs(z), 6, "the bay is open to the outside")
            for cell in ((x + 1, y, z), (x - 1, y, z), (x, y + 1, z), (x, y - 1, z), (x, y, z + 1), (x, y, z - 1)):
                if cell not in seen and cell not in solid:
                    seen.add(cell)
                    queue.append(cell)

    def test_it_is_made_of_nothing_a_player_cannot_break(self):
        for piece in self.pieces:
            self.assertEqual(piece.displays, [], piece.name)
            self.assertLessEqual({name for name, _ in piece.blocks.values()}, {*OWN, *EARTH}, piece.name)

    def test_every_part_is_joined_to_one_that_stands_on_the_ground(self):
        for piece in self.pieces:
            wreck = {cell for cell, (name, _) in piece.blocks.items() if name in OWN}
            cut = {cell for cell, (name, _) in piece.blocks.items() if name == "minecraft:air"}
            earth = {cell for cell, (name, _) in piece.blocks.items() if name in EARTH[:2]}
            held = [c for c in wreck if (c[0], c[1] - 1, c[2]) in earth or (c[1] == 1 and (c[0], 0, c[2]) not in wreck | cut)]
            seen = set(held)
            while held:
                for cell in around(held.pop()):
                    if cell in wreck and cell not in seen:
                        seen.add(cell)
                        held.append(cell)
            self.assertEqual(wreck - seen, set(), f"{piece.name} has blocks in the air")

    def test_the_two_do_not_share_a_block_and_the_outline_holds_both(self):
        first, second = (set(piece.blocks) for piece in self.pieces)
        self.assertEqual(first & second, set())
        corners = [(x, z) for x, _, z in lander.layout([], self.pieces)["outline"]]
        for x, _, z in first | second:
            for (ax, az), (bx, bz) in zip(corners, corners[1:] + corners[:1]):
                self.assertGreaterEqual((bx - ax) * (z - az) - (bz - az) * (x - ax), 0, (x, z))


if __name__ == "__main__":
    unittest.main()
