"""Tests tools/textures/entities.py: the committed armour stand is what it draws, and it covers exactly the faces of vanilla's
ArmorStandModel boxes, so every face the game draws has art and nothing else is on the sheet (#1837, ADR 0134)."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "textures"))

import entities  # noqa: E402
import pngio  # noqa: E402

# ArmorStandModel's boxes in 26.3 as (u, v, width, height, depth), measured from the client jar's armorstand.png and pinned here
# apart from entities.py's own copy: a Minecraft update must measure them again.
VANILLA_BOXES = {(0, 0, 2, 7, 2), (8, 0, 2, 11, 2), (16, 0, 2, 7, 2), (24, 0, 2, 12, 2), (32, 16, 2, 12, 2),
                 (40, 16, 2, 11, 2), (48, 16, 2, 7, 2), (0, 26, 12, 3, 3), (0, 32, 12, 1, 12), (0, 48, 8, 2, 2)}


class EntitiesTest(unittest.TestCase):
    def test_the_committed_textures_are_what_the_tool_draws(self):
        for path, canvas in entities.outputs().items():
            with self.subTest(path=path.name):
                self.assertFalse(pngio.stale(path, pngio.encode(canvas.to_rgba())),
                                 f"{path} is out of date: run tools/py tools/textures/entities.py")

    def test_the_stand_keeps_vanillas_boxes(self):
        self.assertEqual(VANILLA_BOXES, {*entities.POLES.values(), entities.SHOULDERS, entities.BASE, entities.HIPS})

    def test_the_stand_is_opaque_on_its_faces_and_clear_elsewhere(self):
        stand = entities.armor_stand()
        self.assertEqual((entities.SHEET, entities.SHEET), (stand.width, stand.height))
        drawn = {(x, y) for box in VANILLA_BOXES for fx, fy, w, h in entities.faces(*box).values()
                 for x in range(fx, fx + w) for y in range(fy, fy + h)}
        for y in range(stand.height):
            for x in range(stand.width):
                with self.subTest(x=x, y=y):
                    self.assertEqual((x, y) in drawn, stand.get(x, y)[3] == 255)


if __name__ == "__main__":
    unittest.main()
