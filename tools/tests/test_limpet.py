"""Tests tools/limpet.py (#921): the committed files are what it writes, and the animations and the box the
renderer asks for are the model's. And tools/hull_arm.py: its texture is committed."""
import json
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import hull_arm  # noqa: E402
import limpet as t  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
ASSETS_JAVA = ROOT / "src/client/java/io/github/pkeppeler/deepcharter/client/creature/LimpetAssets.java"


class CommittedFiles(unittest.TestCase):
    def test_the_committed_files_are_what_the_script_writes(self):
        _, files = t.build()
        for path, data in files.items():
            with self.subTest(path=path.name):
                self.assertTrue(path.exists(), f"{path} is missing: run tools/py tools/limpet.py")
                self.assertFalse(t.pngio.stale(path, data), f"{path} is stale: run tools/py tools/limpet.py")

    def test_the_arms_texture_is_what_its_script_writes(self):
        self.assertFalse(t.pngio.stale(hull_arm.FILE, hull_arm.texture()), "run tools/py tools/hull_arm.py")


class WhatTheRendererAsksFor(unittest.TestCase):
    def test_the_animations_the_code_plays_turn_bones_the_model_has(self):
        asked = set(re.findall(r'"(animation\.limpet\.[a-z]+)"', ASSETS_JAVA.read_text()))
        self.assertTrue(asked)
        model, files = t.build()
        held = json.loads(files[t.ANIMATION_FILE])["animations"]
        self.assertEqual(asked, set(held))
        names = {b.name for b in model.bones}
        for name, animation in held.items():
            self.assertLessEqual(set(animation["bones"]), names, f"{name} turns a bone the model lacks")

    def test_it_stays_in_the_box_the_renderer_culls_by(self):
        blocks = float(re.search(r"CULL_REACH_BLOCKS = ([0-9.]+);", ASSETS_JAVA.read_text()).group(1))
        self.assertEqual(t.CULL_REACH_PX / 16, blocks, "LimpetAssets.CULL_REACH_BLOCKS does not match CULL_REACH_PX")
        # A feeler reaches farthest when it is stretched: from its joint by its length at rest times its stretch.
        model, _ = t.build()
        lo, hi = t.extent(model)
        self.assertLessEqual(max(abs(v) for v in (lo[0], hi[0], lo[2], hi[2], hi[1])), t.CULL_REACH_PX)
        for bone in model.bones:
            if bone.name.startswith("arm_"):
                joint = max(abs(bone.pivot[0]), abs(bone.pivot[2]))
                long = max(bone.pivot[2] - c.origin[2] for c in bone.cubes)
                self.assertLessEqual(joint + long * t.STRETCH, t.CULL_REACH_PX)


class Rules(unittest.TestCase):
    def test_a_glowmask_with_nothing_lit_fails(self):
        model, _ = t.build()
        _, glow = t.paint(model)
        with self.assertRaises(ValueError):
            t.check(model, t.pc.Canvas(model.texture))
        t.check(model, glow)


if __name__ == "__main__":
    unittest.main()
