"""The committed sounds are what tools/sounds/soundgen.py makes. Apart from test_soundgen.py, because this one test makes every sound twice
and takes over a minute, most of what a CI part holds (#2681)."""
import unittest

import libm_nudge


class CommittedSoundsTest(unittest.TestCase):
    def test_every_committed_sound_matches_its_recipe(self):
        # With libm moved up and down, as another platform's may round: both runs have to make the committed samples.
        self.assertEqual([], libm_nudge.failed_checks("sounds/soundgen.py"))


if __name__ == "__main__":
    unittest.main()
