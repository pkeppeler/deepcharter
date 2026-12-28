"""Tests tools/listener.py (#928): the committed files are what it writes, the animations and the box the renderer asks
for are the model's, and the cut lands when the server's does."""
import json
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import listener as t  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
TUNING_JAVA = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/creature/listener/ListenerTuning.java"
ASSETS_JAVA = ROOT / "src/client/java/io/github/pkeppeler/deepcharter/client/creature/ListenerAssets.java"


class CommittedFiles(unittest.TestCase):
    def test_the_committed_files_are_what_the_script_writes(self):
        _, files = t.build()
        for path, data in files.items():
            with self.subTest(path=path.name):
                self.assertTrue(path.exists(), f"{path} is missing: run tools/py tools/listener.py")
                self.assertFalse(t.pngio.stale(path, data), f"{path} is stale: run tools/py tools/listener.py")


class WhatTheRendererAsksFor(unittest.TestCase):
    def test_the_animations_the_code_plays_turn_bones_the_model_has(self):
        asked = set(re.findall(r'"(animation\.listener\.[a-z]+)"', ASSETS_JAVA.read_text()))
        self.assertTrue(asked)
        model, files = t.build()
        held = json.loads(files[t.ANIMATION_FILE])["animations"]
        self.assertEqual(asked, set(held))
        names = {b.name for b in model.bones}
        for name, animation in held.items():
            self.assertLessEqual(set(animation["bones"]), names, f"{name} turns a bone the model lacks")

    def test_it_stays_in_the_box_the_renderer_culls_by(self):
        blocks = float(re.search(r"CULL_REACH_BLOCKS = ([0-9.]+);", ASSETS_JAVA.read_text()).group(1))
        self.assertEqual(t.CULL_REACH_PX / 16, blocks, "ListenerAssets.CULL_REACH_BLOCKS does not match CULL_REACH_PX")
        model, _ = t.build()
        # An arm may swing to any side from where it joins the body, at its whole length, on a body lifted off the ground.
        for side in ("l", "r"):
            arm = [b for b in model.bones if b.name in (f"arm_{side}", f"claw_{side}")]
            self.assertEqual(2, len(arm))
            joint = next(b.pivot for b in arm if b.name == f"arm_{side}")
            tip = max(cube.origin[1] + cube.size[1] for b in arm for cube in b.cubes)
            length = tip - joint[1]
            self.assertGreater(length, 15)
            self.assertLessEqual(joint[1] + t.LIFT + length, t.CULL_REACH_PX)
            self.assertLessEqual(max(abs(joint[0]), abs(joint[2])) + length, t.CULL_REACH_PX)

    def test_the_cut_lands_when_the_servers_does(self):
        body = re.search(r"new Body\(([^;]*)\);", TUNING_JAVA.read_text()).group(1).replace("\n", " ")
        numbers = [float(n.strip().rstrip("f")) for n in body.split(",")]
        wake, raise_ticks, cut_ticks = numbers[1], numbers[4], numbers[5]
        moves = t.animations(t.build()[0])
        self.assertEqual(wake / 20, moves["animation.listener.wake"][0])
        self.assertEqual(cut_ticks / 20, moves["animation.listener.cut"][0])
        arm = moves["animation.listener.cut"][2]["arm_l"]["rotation"]
        lowest = max(arm, key=lambda at: arm[at][0])
        self.assertAlmostEqual(raise_ticks / 20, float(lowest), delta=0.1)


class Rules(unittest.TestCase):
    def test_a_glowmask_with_nothing_lit_fails(self):
        model, _ = t.build()
        _, glow = t.paint(model)
        with self.assertRaises(ValueError):
            t.check(model, t.pc.Canvas(model.texture))
        t.check(model, glow)


if __name__ == "__main__":
    unittest.main()
