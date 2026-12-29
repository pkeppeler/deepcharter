"""Tests tools/great_listener_body.py (#929): the committed files are what it writes, and the bones and lengths are those the code moves."""
import contextlib
import io
import math
import re
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
sys.path.insert(0, str(ROOT / "tools"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

import great_listener_body as t  # noqa: E402
import libm_nudge  # noqa: E402

MAIN = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/creature/greatlistener"
RIG = (ROOT / "src/client/java/io/github/pkeppeler/deepcharter/client/creature/GreatListenerRig.java").read_text()
POSE = (MAIN / "GreatListenerPose.java").read_text()
TUNING = (MAIN / "GreatListenerTuning.java").read_text()


def constant(source, name):
    return float(re.search(rf"\b{name} = ([\d.]+)", source).group(1))


def tuned(record, name):
    """The value that GreatListenerTuning's record has for its component."""
    names = re.search(rf"record {record}\((.*?)\)", TUNING, re.S).group(1).split(",")
    values = re.search(rf"{record} DEFAULT =\s*new {record}\((.*?)\)", TUNING, re.S).group(1).split(",")
    return float(values[[n.split()[-1] for n in names].index(name)])


class GreatListenerBodyTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.model = t.model()
        cls.bones = {bone.name: bone for bone in cls.model.bones}

    def test_the_committed_files_are_what_it_writes_on_every_platform(self):
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, t.main(["--check"]))
        self.assertEqual([], libm_nudge.failed_checks("great_listener_body.py"))

    def test_it_has_every_bone_that_the_code_moves(self):
        moved = set(re.findall(r'bones, "(\w+?)_?"|ifPresent\("(\w+?)_?"', RIG))
        named = {one for pair in moved for one in pair if one}
        self.assertLessEqual({"stem", "crown", "body", "ring", "crest", "thigh", "upper", "middle", "lower", "foot"}, named)
        for name in named:
            with self.subTest(bone=name):
                self.assertTrue(any(re.fullmatch(rf"{name}(_\d+)*", bone) for bone in self.bones), name)

    def test_its_lengths_are_the_codes(self):
        self.assertEqual(t.UP / t.BLOCK, constant((MAIN / "GreatListenerBody.java").read_text(), "UP"))
        self.assertEqual(t.HUB / t.BLOCK, constant(POSE, "HUB"))
        self.assertEqual(t.STEM / t.BLOCK, constant(RIG, "STEM"))
        self.assertEqual(t.STEMS, constant(RIG, "STEMS"))
        self.assertEqual(t.SECTION / t.BLOCK, constant(RIG, "SECTION"))
        self.assertEqual(t.CLAWS, constant(RIG, "CLAWS"))
        self.assertAlmostEqual(t.THIGH / t.BLOCK, math.hypot(constant(POSE, "THIGH_OUT"), constant(POSE, "THIGH_UP")), delta=0.1)

    def test_a_node_is_drawn_where_a_hand_has_to_reach_it(self):
        ankle = constant(POSE, "ANKLE")
        self.assertEqual(tuned("Legs", "nodeUp"), ankle - t.NODE_DOWN / t.BLOCK)
        self.assertEqual(tuned("Legs", "nodeSize"), t.NODE / t.BLOCK)

    def test_spread_the_points_of_its_claws_are_the_ring_that_a_strike_reaches(self):
        self.assertEqual(t.CLAW / t.BLOCK, constant(RIG, "CLAW"))
        # As it strikes they are as long as they are made.
        self.assertAlmostEqual(t.CLAW / t.BLOCK, math.hypot(tuned("Strike", "radius"), constant(POSE, "ANKLE")), delta=0.05)

    def test_nothing_stands_before_an_open_node(self):
        foot = [(bone, cube) for bone, cube in self.model.cubes() if bone.name in ("foot_0", "lid_up_0", "lid_low_0")]
        slid = constant(RIG, "LID") / 2
        low, high = t.UP - t.NODE_DOWN - t.NODE / 2, t.UP - t.NODE_DOWN + t.NODE / 2
        for bone, cube in foot:
            by = {"lid_up_0": slid, "lid_low_0": -slid}.get(bone.name, 0)
            bottom, top = cube.origin[1] + by, cube.origin[1] + cube.size[1] + by
            wide = max(cube.size[0], cube.size[2]) > t.NODE
            self.assertFalse(wide and top > low + 2 and bottom < high - 2, f"{bone.name} hides the node")


if __name__ == "__main__":
    unittest.main()
