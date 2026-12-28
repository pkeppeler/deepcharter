"""Tests tools/crawler_looks.py (#713): each look keeps a pod's rules, seats its crew under glass, and leaves Roz's lamp alight in the wreck."""
import itertools
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import crawler_looks as t  # noqa: E402

pc = t.pc
SEATS = {"shell": 4, "boiler": 3, "feet": 4}
# A seated rider in pixels: half its shoulders, and how far the top of its head is over its feet.
SHOULDER = 8
SITTING = 30
# The eye of a rider over its feet: 1.62 blocks.
EYE = 25.9


# How near two faces lie when the game cannot tell which is in front, and the least shared side that shows it, in pixels.
SAME_PLANE = 1e-3
SHOWS = 0.3


def flickers(model):
    """Each pair of faces that look the same way in one plane and can be seen there: the game draws both, and they shimmer in stripes."""
    boxes = [(bone.name, cube.origin, [o + s for o, s in zip(cube.origin, cube.size)]) for bone, cube in model.cubes()
             if not cube.rotation and not any(any(turn) for _, turn in pc._chain(model, bone)) and not pc.is_cutter(model, bone)]
    found = []
    for n, (name, *one) in enumerate(boxes):
        for other_name, *other in boxes[n + 1:]:
            for axis, side in itertools.product(range(3), (0, 1)):
                if abs(one[side][axis] - other[side][axis]) > SAME_PLANE:
                    continue
                u, v = (k for k in range(3) if k != axis)
                low = [max(one[0][k], other[0][k]) for k in (u, v)]
                room = [min(one[1][k], other[1][k]) - at for k, at in zip((u, v), low)]
                if min(room) < SHOWS:
                    continue
                for share_u, share_v in itertools.product((0.1, 0.5, 0.9), repeat=2):
                    point = [0.0] * 3
                    point[axis] = one[side][axis] + (0.05 if side else -0.05)
                    point[u], point[v] = low[0] + share_u * room[0], low[1] + share_v * room[1]
                    if not any(all(lo[k] < point[k] < hi[k] for k in range(3)) for _, lo, hi in boxes):
                        found.append((name, other_name, "xyz"[axis], one[side][axis]))
                        break
    return found


class Looks(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.built = {look: t.build(look) for look in t.LOOKS}

    def test_each_look_has_the_cutter_of_every_drill_tier_and_keeps_the_rules_with_each(self):
        for look, (model, files) in self.built.items():
            with self.subTest(look=look):
                pc.check_model(model)
                self.assertEqual(list(pc.CUTTERS), model.cutters())
                self.assertEqual(list(pc.CUTTERS), list(json.loads(files[f"pod/crawler_{look}.json"])["cutters"].values()))

    def test_each_rider_has_room_beside_the_next_and_under_the_roof(self):
        for look, (model, _) in self.built.items():
            with self.subTest(look=look):
                seats = [bone.pivot for bone in model.bones if bone.name.startswith("seat_")]
                self.assertEqual(SEATS[look], len(seats))
                for n, (x, y, z) in enumerate(seats):
                    for other in seats[n + 1:]:
                        self.assertTrue(abs(x - other[0]) >= 2 * SHOULDER or abs(z - other[2]) >= 15, f"two riders share {x}, {z}")
                    for bone, cube in model.cubes():
                        lo, size = cube.origin, cube.size
                        over = all(lo[i] < p + r and p - r < lo[i] + size[i] for i, p, r in ((0, x, 3), (2, z, 3)))
                        if over and lo[1] >= y + SITTING - 15 and not pc.is_cutter(model, bone):
                            self.assertGreaterEqual(lo[1], y + SITTING - 3, f"{bone.name} is in the head of the rider at {x}, {z}")

    def test_no_two_faces_flicker_in_one_plane(self):
        for look, (model, _) in self.built.items():
            with self.subTest(look=look):
                self.assertEqual([], flickers(model))
        self.assertTrue(flickers(pc.badger()), "the check finds the Badger's yoke, whose pins do flicker")

    def test_the_pilot_of_the_four_feet_looks_over_the_drill(self):
        model = self.built["feet"][0]
        eye = next(bone.pivot[1] for bone in model.bones if bone.name == "seat_pilot") + EYE
        for cutter in pc.CUTTERS:
            top = pc.rest_bounds(model, cutter=True, variant=cutter)[1][1]
            self.assertLess(top, eye, f"the {cutter} cutter stands to {top:.1f}, the pilot's eye is at {eye}")

    def test_the_one_lamp_that_burns_on_in_the_wreck_is_rozs(self):
        for look, (model, _) in self.built.items():
            with self.subTest(look=look):
                lenses = [bone.name for bone, cube in model.cubes() if cube.material == "lens"]
                self.assertEqual("lamps_roz", lenses[0])


if __name__ == "__main__":
    unittest.main()
