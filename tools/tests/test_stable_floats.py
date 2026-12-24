"""Tests tools/stable_floats.py, and that generated files can be the same bytes on every platform (#2191). The generators
themselves run under tools/tests/libm_nudge.py in their own tests."""
import math
import re
import subprocess
import sys
import unittest

import git_env
import libm_nudge

TOOLS = libm_nudge.TOOLS
ROOT = TOOLS.parent
sys.path.insert(0, str(TOOLS))

import stable_floats  # noqa: E402

# The sources of the generators that write floats that come out of libm.
SOURCES = ("drifter.py", "drifter_forms/*.py")
# What IEEE 754 or the arithmetic fixes to the last digit, so the nudge leaves it.
EXACT = ("ceil", "degrees", "floor", "inf", "pi", "radians", "sqrt")
# A power that calls libm past the nudge: `**` with an exponent that is not a whole number literal, or the built-in pow. It
# does not see a float base raised to a large whole number, which libm may also round either way.
PAST_THE_NUDGE = re.compile(r"\*\*(?! *\d+(?![\d.]))|(?<![.\w])pow\(")
# Hand-kept files that hold such numbers: no generator writes them.
HAND_KEPT = {
    "src/gametest/resources/data/deepcharter/worldgen/noise_settings/campaign_sample.json",
    "src/main/resources/assets/deepcharter/models/block/colony_phonograph.json",
    "src/main/resources/assets/deepcharter/models/block/colony_phonograph_loaded.json",
    "src/main/resources/assets/deepcharter/models/block/company_horn.json",
    "src/main/resources/assets/deepcharter/models/block/phonograph.json",
    "src/main/resources/assets/deepcharter/models/block/phonograph_loaded.json",
    "src/main/resources/data/deepcharter/worldgen/noise_settings/campaign.json",
}
# A float written in full has about 15 places. A hand-tuned number has fewer than 10.
RAW_FLOAT = re.compile(r"\d\.\d{10}")


class Sources(unittest.TestCase):
    def test_the_nudge_reaches_every_math_call_of_the_generators(self):
        for pattern in SOURCES:
            for path in sorted(TOOLS.glob(pattern)):
                text = path.read_text()
                with self.subTest(path=path.name):
                    self.assertNotIn("from math import", text, "call math.name, so the nudge reaches it")
                    self.assertFalse(set(re.findall(r"\bmath\.(\w+)", text)) - set(libm_nudge.NUDGED) - set(EXACT))
                    self.assertFalse(PAST_THE_NUDGE.findall(text), "use math.pow for any power but a whole number literal")


class Committed(unittest.TestCase):
    def test_no_generated_json_holds_a_raw_float(self):
        listed = subprocess.run(
            ["git", "ls-files", "-z", "--", "src/*.json"], cwd=ROOT, env=git_env.clean_env(ROOT), capture_output=True, text=True, check=True
        )
        raw = {name for name in listed.stdout.split("\0") if name and RAW_FLOAT.search((ROOT / name).read_text())}
        self.assertEqual(
            sorted(HAND_KEPT), sorted(raw),
            "a file only on the right holds a raw float: if generated, write it with stable_floats.dumps, if hand-written, add it "
            "to HAND_KEPT. A file only on the left holds no such number any more: remove it from HAND_KEPT",
        )


class Stable(unittest.TestCase):
    def test_floats_are_rounded_through_containers_and_ints_stay_ints(self):
        held = stable_floats.stable({"a": [6.502369129622167, (1, 2.00000004)], "b": "x"})
        self.assertEqual({"a": [6.502369, (1, 2.0)], "b": "x"}, held)
        self.assertIs(int, type(held["a"][1][0]))

    def test_a_tiny_negative_is_written_as_zero(self):
        self.assertEqual("[0.0, 0.0]\n", stable_floats.dumps([-math.ulp(0.0), -0.0]))


if __name__ == "__main__":
    unittest.main()
