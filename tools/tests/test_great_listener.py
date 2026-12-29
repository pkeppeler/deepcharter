"""Tests tools/great_listener.py (#929): each look stands on its floor within the lair, and nothing hides a node from a person."""
import contextlib
import io
import math
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
sys.path.insert(0, str(Path(__file__).resolve().parent))

import great_listener as t  # noqa: E402
import libm_nudge  # noqa: E402

BLOCK = 8
# The lair's box of open air (LatticeTest), its half width in blocks, and how far a foot is from the middle on each axis.
HALF_ARENA = 12.5
FOOT = 9 * BLOCK
# Where a person's eyes are over the floor, and how far off they stand to set a charge on a node.
EYE = 1.62 * BLOCK
REACH = 3 * BLOCK


def through(box, start, end):
    """The shares of the way from start to end at which the line enters and leaves the box, or None when it misses it. The box is its
    eight corners in pc.corners' order, so it may be turned."""
    enter, leave = 0.0, 1.0
    for edge in (box[4], box[2], box[1]):
        axis = [e - o for e, o in zip(edge, box[0])]
        size = sum(a * a for a in axis)
        a, b = (sum(x * (p - o) for x, p, o in zip(axis, point, box[0])) / size for point in (start, end))
        if a == b:
            if not 0 < a < 1:
                return None
            continue
        near, far = sorted((-a / (b - a), (1 - a) / (b - a)))
        enter, leave = max(enter, near), min(leave, far)
    return (enter, leave) if enter < leave else None


def covered_sides(model, node_bone, node):
    """From which of eight sides something of the model hides a node from a person, whatever height of its middle they look at."""
    middle = [o + s / 2 for o, s in zip(node.origin, node.size)]
    target = list(t.pc.corners(model, node_bone, node))
    boxes = [list(t.pc.corners(model, bone, cube)) for bone, cube in model.cubes() if cube.material != "light"]

    def hidden(eye, aim):
        # The leg goes on inside the node: only what stands before its face hides it.
        face = through(target, eye, aim)[0]
        return any(hit and hit[0] < face for hit in (through(box, eye, aim) for box in boxes))

    covered = []
    for n in range(8):
        turn = 2 * math.pi * n / 8
        eye = (middle[0] + REACH * math.sin(turn), EYE, middle[2] + REACH * math.cos(turn))
        aims = [(middle[0], middle[1] + share * node.size[1], middle[2]) for share in (-0.25, 0, 0.25)]
        if all(hidden(eye, aim) for aim in aims):
            covered.append(n)
    return covered


class Looks(unittest.TestCase):
    def test_each_look_fits_the_lair_and_stands_on_its_floor(self):
        for name, make in t.LOOKS.items():
            with self.subTest(look=name):
                lo, hi = t.pc.rest_bounds(make())
                self.assertLessEqual(max(-lo[0], hi[0], -lo[2], hi[2]) / BLOCK, HALF_ARENA + 0.5)
                self.assertTrue(-2 * BLOCK <= lo[1] <= 0, f"its lowest point is {lo[1] / BLOCK:.1f} blocks from the floor")

    def test_a_node_is_open_to_a_hand_from_every_side(self):
        for name, make in t.LOOKS.items():
            model = make()
            nodes = [(b, c) for b, c in model.cubes() if c.material == "light" and c.origin[1] < 4 * BLOCK]
            corners = {(math.copysign(1, c.origin[0]), math.copysign(1, c.origin[2])) for _, c in nodes if abs(c.origin[0]) > FOOT / 2}
            self.assertEqual(4, len(corners), f"{name} has a node at each foot")
            for bone, node in nodes:
                with self.subTest(look=name, node=node.origin):
                    self.assertEqual([], covered_sides(model, bone, node))

    def test_a_cube_before_a_node_is_seen(self):
        model = t.cluster()
        bone, node = next((b, c) for b, c in model.cubes() if c.material == "light" and c.origin[1] < 4 * BLOCK)
        x, z = node.origin[0] + node.size[0] / 2, node.origin[2] + node.size[2] / 2
        # Towards the middle of the lair, where a person comes from.
        near = [v - math.copysign(12, v) for v in (x, z)]
        model.box(near[0] - 2, 0, near[1] - 2, near[0] + 2, 40, near[1] + 2, "rock")
        self.assertEqual(1, len(covered_sides(model, bone, node)))

    def test_the_files_are_the_same_on_every_platform(self):
        with tempfile.TemporaryDirectory() as made:
            with contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(0, t.main([made]))
                self.assertEqual(0, t.main(["--check", made]))
            self.assertEqual([], libm_nudge.failed_checks("great_listener.py", (made,)))


if __name__ == "__main__":
    unittest.main()
