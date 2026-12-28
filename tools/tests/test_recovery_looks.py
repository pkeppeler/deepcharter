"""Tests for tools/recovery_looks.py: each look of a Recovery unit and a warden (#930) fits its place and shows a lamp."""
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import pod_concepts as pc  # noqa: E402
import recovery_looks  # noqa: E402


def bounds(model):
    points = [point for bone, cube in model.cubes() for point in pc.corners(model, bone, cube)]
    return [(min(axis), max(axis)) for axis in zip(*points)]


class RecoveryLooksTest(unittest.TestCase):
    def test_a_unit_fits_the_bore_over_a_pod_and_shows_a_lamp_from_below(self):
        for make in recovery_looks.UNITS.values():
            model, _, glow = recovery_looks.build(make)
            across, up, _ = bounds(model)
            with self.subTest(look=model.name):
                self.assertLessEqual(max(-across[0], across[1]), recovery_looks.UNIT_HALF)
                self.assertLessEqual(up[1], recovery_looks.UNIT_HEIGHT)
                lamps = [cube for _, cube in model.cubes() if cube.material == "amber"]
                # The one under it is wider and deeper than it is tall.
                self.assertTrue(any(cube.size[1] == 1 and min(cube.size[0], cube.size[2]) >= 3 for cube in lamps))
                self.assertTrue(any(glow.pixels))

    def test_a_warden_stands_in_its_box(self):
        for make in recovery_looks.WARDENS.values():
            model, _, _ = recovery_looks.build(make)
            across, up, _ = bounds(model)
            with self.subTest(look=model.name):
                self.assertLessEqual(max(-across[0], across[1]), recovery_looks.WARDEN_HALF)
                self.assertEqual(up[0], 0)
                self.assertLessEqual(up[1], recovery_looks.WARDEN_HEIGHT)

    def test_it_writes_a_model_and_two_textures_for_each_look(self):
        with tempfile.TemporaryDirectory() as folder:
            self.assertEqual(recovery_looks.main([folder]), 0)
            models = sorted(Path(folder).glob("geckolib/models/creature/*.geo.json"))
            self.assertEqual(len(models), 6)
            self.assertEqual(len(list(Path(folder).glob("textures/entity/*.png"))), 12)
            bones = json.loads(models[0].read_text())["minecraft:geometry"][0]["bones"]
            self.assertEqual(bones[0]["name"], "body")


if __name__ == "__main__":
    unittest.main()
