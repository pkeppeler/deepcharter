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

    def test_the_lean_moves_every_block_to_a_place_of_its_own(self):
        upright = [(u, v, w) for u in range(-9, 10) for v in range(-3, 24) for w in range(-2, 3)]
        self.assertEqual(len({lander._lean(*cell) for cell in upright}), len(upright))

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
