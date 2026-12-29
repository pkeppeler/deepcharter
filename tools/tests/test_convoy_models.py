"""tools/convoy_models.py (#2550): the committed drowned pod is what it makes, on any platform, and its crew sit whole and at rest."""
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import convoy_models  # noqa: E402
import libm_nudge  # noqa: E402
import pod_concepts as pc  # noqa: E402


class ConvoyModelsTest(unittest.TestCase):
    def test_the_committed_files_are_what_the_source_makes(self):
        self.assertEqual(0, convoy_models.main(["--check"]))

    def test_a_platform_that_rounds_the_last_digit_either_way_makes_them_too(self):
        self.assertEqual([], libm_nudge.failed_checks("convoy_models.py"))

    def test_two_crew_sit_behind_the_glass_and_no_drill_hides_them(self):
        model = convoy_models.drowned()
        faces = [cube for _, cube in model.cubes() if cube.material == "crew_face"]
        self.assertEqual(len(pc.PROSPECTOR_SEATS), len(faces))
        self.assertEqual([], [bone.name for bone in model.bones if pc.is_cutter(model, bone) and bone.cubes])
        for cube in faces:
            self.assertGreaterEqual(cube.origin[1], pc.PROSPECTOR_SILL, "a face is over the sill")
            self.assertLessEqual(cube.origin[1] + cube.size[1], pc.PROSPECTOR_DECK, "and under the deck")

    def test_one_lamp_burns_on_hals_mole(self):
        hull = json.loads((convoy_models.MODELS / "mole_0117_hull.json").read_text())
        lit = [box for box in hull["elements"] if "light_emission" in box]
        self.assertEqual(1, len(lit))
        # Mole0117Block.LAMP is this box's front, from the block's middle, in blocks.
        low, high = lit[0]["from"], lit[0]["to"]
        self.assertAlmostEqual(-0.25, (low[0] + high[0]) / 32 - 0.5, 2)
        self.assertAlmostEqual(0.156, (low[1] + high[1]) / 32 - 0.5, 2)
        self.assertAlmostEqual(0.369, low[2] / 16 - 0.5, 2)

    def test_a_box_past_a_block_models_reach_is_refused(self):
        with self.assertRaises(SystemExit):
            convoy_models.element(pc.Cube((0, 0, 0), (40, 1, 1), "paint"), (0, 0, 0), 512, False)


if __name__ == "__main__":
    unittest.main()
