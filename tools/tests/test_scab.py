"""Tests tools/scab.py (#931): the committed files are what it writes, the animations and the box are what the renderer asks for, and it
fits a bore in every pose."""
import json
import math
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import scab as t  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
TUNING_JAVA = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/creature/scab/ScabTuning.java"
ASSETS_JAVA = ROOT / "src/client/java/io/github/pkeppeler/deepcharter/client/creature/ScabAssets.java"
BLOCK = 16


def poses():
    return ((name, t.limpet.extent(t.posed(name, 2 * math.pi * n / t.FRAMES))) for name in t.MOVES for n in range(t.FRAMES))


class CommittedFiles(unittest.TestCase):
    def test_the_committed_files_are_what_the_script_writes(self):
        _, files = t.build()
        for path, data in files.items():
            with self.subTest(path=path.name):
                self.assertTrue(path.exists(), f"{path} is missing: run tools/py tools/scab.py")
                self.assertFalse(t.pngio.stale(path, data), f"{path} is stale: run tools/py tools/scab.py")


class WhatTheRendererAsksFor(unittest.TestCase):
    def test_the_animations_the_code_plays_turn_bones_the_model_has(self):
        asked = set(re.findall(r'"(animation\.scab\.[a-z]+)"', ASSETS_JAVA.read_text()))
        held = json.loads(t.animation_json())["animations"]
        self.assertEqual(asked, set(held))
        names = {b.name for b in t.suture().bones}
        for name, animation in held.items():
            self.assertLessEqual(set(animation["bones"]), names, f"{name} turns a bone the model lacks")

    def test_it_stays_in_the_box_the_renderer_culls_by(self):
        blocks = float(re.search(r"CULL_REACH_BLOCKS = ([0-9.]+);", ASSETS_JAVA.read_text()).group(1))
        self.assertEqual(t.CULL_REACH_PX / BLOCK, blocks, "ScabAssets.CULL_REACH_BLOCKS does not match CULL_REACH_PX")
        for name, (lo, hi) in poses():
            self.assertLessEqual(max(abs(v) for v in (*lo, *hi)), t.CULL_REACH_PX, name)

    def test_a_loop_of_its_body_stays_where_it_is_on_the_ground(self):
        draw = re.search(r"new Draw\(([^)]*)\)\);", TUNING_JAVA.read_text()).group(1).split(",")
        names = re.findall(r"(\w+)[,)]", re.search(r"record Draw\(([^{]*)\{", TUNING_JAVA.read_text()).group(1))
        speed = float(draw[names.index("speed")])
        loop = 2 * math.pi / t.LAG * t.SEGMENT_PX / BLOCK
        self.assertAlmostEqual(speed * 20, loop / t.WALK_SECONDS, delta=0.1)


class Body(unittest.TestCase):
    def test_it_stands_on_its_floor_and_fits_a_bore_in_every_pose(self):
        for name, (lo, hi) in poses():
            with self.subTest(name=name):
                self.assertTrue(-4 <= lo[1] <= 1, f"its lowest point is {lo[1]:.1f} px from the floor")
                # The narrowest bore is a Mole's, two blocks wide; it may lie along a Hauler's, four.
                self.assertLessEqual(hi[0] - lo[0], 2 * BLOCK)
                self.assertLessEqual(hi[2] - lo[2], 4 * BLOCK)

    def test_it_shows_the_cold_light_that_nothing_else_in_the_layer_has(self):
        self.assertIn("cold", {cube.material for _, cube in t.suture().cubes()})

    def test_fresh_and_cooled_crust_differ_at_a_glance(self):
        def light(state):
            image = t.pngio.decode(t.crust(state, 0))
            return sum(image.pixels[i] - image.pixels[i + 2] for i in range(0, len(image.pixels), 4)) / 256

        self.assertGreater(light("fresh"), light("cooled") + 60)


if __name__ == "__main__":
    unittest.main()
