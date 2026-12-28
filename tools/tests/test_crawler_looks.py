"""Tests tools/crawler_looks.py (#713): each look keeps a pod's rules, seats its crew under glass, and leaves Roz's lamp alight in the wreck."""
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
                        if over and lo[1] >= pc.CAB_FLOOR + 12 and not pc.is_cutter(model, bone):
                            self.assertGreaterEqual(lo[1], y + SITTING - 3, f"{bone.name} is in the head of the rider at {x}, {z}")

    def test_the_one_lamp_that_burns_on_in_the_wreck_is_rozs(self):
        for look, (model, _) in self.built.items():
            with self.subTest(look=look):
                lenses = [bone.name for bone, cube in model.cubes() if cube.material == "lens"]
                self.assertEqual("lamps_roz", lenses[0])


if __name__ == "__main__":
    unittest.main()
