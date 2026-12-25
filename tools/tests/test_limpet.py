"""Tests tools/limpet.py (#921): the committed files are what it writes, every look it holds keeps to the same names and sizes, so that one can
take another's place with no code, and the animations the renderer asks for are in each. And tools/hull_arm.py: its texture is committed."""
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


class EveryLook(unittest.TestCase):
    """What a swap of LOOK relies on."""

    def test_the_shipped_look_is_one_of_at_least_two(self):
        self.assertIn(t.LOOK, t.LOOKS)
        self.assertGreater(len(t.LOOKS), 1)

    def test_each_writes_the_same_files_with_the_same_animations(self):
        paths = set(t.build()[1])
        asked = set(re.findall(r'"(animation\.limpet\.[a-z]+)"', ASSETS_JAVA.read_text()))
        self.assertTrue(asked)
        for look in t.LOOKS:
            with self.subTest(look=look):
                model, files = t.build(look)
                self.assertEqual(paths, set(files))
                held = json.loads(files[t.ANIMATION_FILE])["animations"]
                self.assertEqual(asked, set(held))
                names = {b.name for b in model.bones}
                self.assertLessEqual({"root", "foot", "shell"}, names)
                for name, animation in held.items():
                    self.assertLessEqual(set(animation["bones"]), names, f"{name} turns a bone the {look} lacks")

    def test_each_stays_in_the_box_the_renderer_culls_by(self):
        blocks = float(re.search(r"CULL_REACH_BLOCKS = ([0-9.]+);", ASSETS_JAVA.read_text()).group(1))
        self.assertEqual(t.CULL_REACH_PX / 16, blocks, "LimpetAssets.CULL_REACH_BLOCKS does not match CULL_REACH_PX")
        for look in t.LOOKS:
            with self.subTest(look=look):
                # An arm reaches farthest when it is stretched: from its joint by its length at rest times its stretch.
                model, _ = t.build(look)
                lo, hi = t.extent(model)
                rest = max(abs(v) for v in (lo[0], hi[0], lo[2], hi[2], hi[1]))
                self.assertLessEqual(rest, t.CULL_REACH_PX)
                for bone in model.bones:
                    if bone.name.startswith("arm_"):
                        joint = max(abs(bone.pivot[0]), abs(bone.pivot[2]))
                        long = max(max(bone.pivot[2] - c.origin[2], c.origin[1] + c.size[1] - bone.pivot[1]) for c in bone.cubes)
                        self.assertLessEqual(joint + long * t.STRETCH[look], t.CULL_REACH_PX)


class Rules(unittest.TestCase):
    def test_a_glowmask_with_nothing_lit_fails(self):
        model, _ = t.build()
        _, glow = t.paint(model)
        with self.assertRaises(ValueError):
            t.check(model, t.pc.Canvas(model.texture))
        t.check(model, glow)


if __name__ == "__main__":
    unittest.main()
