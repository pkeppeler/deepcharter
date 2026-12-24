"""Tests tools/stable_floats.py and that generated files are the same bytes on every platform (#2191).

macOS and Linux round the last digit of the libm functions differently. Linux CI cannot run macOS's, so the generator
is run with its own moved by one unit in the last place, up and down, and has to write the same bytes.
"""
import hashlib
import json
import math
import re
import subprocess
import sys
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent
ROOT = TOOLS.parent
sys.path.insert(0, str(TOOLS))

import stable_floats  # noqa: E402

# The generators that write floats that come out of libm.
GENERATORS = ("drifter",)
SOURCES = ("drifter.py", "drifter_forms/*.py")
# What a platform may round either way.
NUDGED = ("acos", "asin", "atan", "atan2", "cos", "dist", "exp", "hypot", "log", "pow", "sin", "tan")
# What IEEE 754 or the arithmetic fixes to the last digit.
EXACT = ("ceil", "degrees", "floor", "pi", "radians", "sqrt")
# Runs in its own process: the nudge has to be in place before a generator computes its module constants.
RUN = """
import hashlib, importlib, json, math, sys
tools, name, direction, nudged = sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4:]
def moved(real):
    def call(*args):
        return math.nextafter(real(*args), direction * math.inf)
    return call
if direction:
    for function in nudged:
        setattr(math, function, moved(getattr(math, function)))
sys.path.insert(0, tools)
built = importlib.import_module(name).build()
print(json.dumps({path.name: hashlib.sha256(data).hexdigest() for path, data in built.items()}))
"""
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


def built(name, direction):
    """The hash of each file `name` builds, with libm moved up (1), down (-1) or not at all (0)."""
    run = subprocess.run(
        [sys.executable, "-c", RUN, str(TOOLS), name, str(direction), *NUDGED],
        capture_output=True, text=True, check=True,
    )
    return json.loads(run.stdout)


class SameBytesEverywhere(unittest.TestCase):
    def test_a_nudged_libm_writes_the_same_bytes(self):
        for name in GENERATORS:
            with ThreadPoolExecutor() as pool:
                plain, up, down = pool.map(lambda direction: built(name, direction), (0, 1, -1))
            for direction, moved in (("up", up), ("down", down)):
                with self.subTest(generator=name, nudged=direction):
                    self.assertEqual([], sorted(file for file in plain if plain[file] != moved[file]))

    def test_the_nudge_reaches_every_math_call_of_the_generators(self):
        for pattern in SOURCES:
            for path in sorted(TOOLS.glob(pattern)):
                text = path.read_text()
                with self.subTest(path=path.name):
                    self.assertNotIn("from math import", text, "call math.name, so the nudge reaches it")
                    self.assertFalse(set(re.findall(r"\bmath\.(\w+)", text)) - set(NUDGED) - set(EXACT))
                    # `**` calls libm's pow past the nudge.
                    self.assertFalse(re.findall(r"\*\* *\d*\.\d+", text), "use math.pow for a fractional power")


class Committed(unittest.TestCase):
    def test_no_generated_json_holds_a_raw_float(self):
        listed = subprocess.run(["git", "ls-files", "-z", "--", "src/*.json"], cwd=ROOT, capture_output=True, text=True, check=True)
        raw = {name for name in listed.stdout.split("\0") if name and RAW_FLOAT.search((ROOT / name).read_text())}
        self.assertEqual(sorted(HAND_KEPT), sorted(raw), "a generator writes its JSON with stable_floats.dumps")


class Stable(unittest.TestCase):
    def test_floats_are_rounded_through_containers_and_ints_stay_ints(self):
        held = stable_floats.stable({"a": [6.502369129622167, (1, 2.00000004)], "b": "x"})
        self.assertEqual({"a": [6.502369, (1, 2.0)], "b": "x"}, held)
        self.assertIs(int, type(held["a"][1][0]))

    def test_a_tiny_negative_is_written_as_zero(self):
        self.assertEqual("[0.0, 0.0]\n", stable_floats.dumps([-math.ulp(0.0), -0.0]))


if __name__ == "__main__":
    unittest.main()
