"""Tests tools/stable_floats.py, and that generated files can be the same bytes on every platform (#2191). The generators
themselves run under tools/tests/libm_nudge.py in their own tests."""
import ast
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
# Of the sounds, only the recipes: the others cut and treat recordings that are not in the repository.
SOURCES = (
    "colony/*.py", "drifter.py", "drifter_forms/*.py", "fungus/*.py", "sounds/dsp.py", "sounds/recipes.py", "sounds/soundgen.py",
    "terminal_art.py", "terminal_concepts.py", "textures/*.py",
)
# What IEEE 754 or the arithmetic fixes to the last digit, so the nudge leaves it.
EXACT = ("ceil", "degrees", "floor", "inf", "isqrt", "pi", "radians", "sqrt")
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


def past_the_nudge(text: str) -> list[str]:
    """The powers in the Python source `text` that call libm past the nudge: every `**`, `**=` and built-in `pow` but one whose
    exponent is written as a whole number (`x ** 2`), which the arithmetic fixes for whole numbers and which was allowed for
    floats before this read the syntax. `2 ** n` fails too: nothing says that `n` is a whole number and not below zero. `pow`
    with a modulus is whole-number arithmetic. It does not see a float base raised to a large whole number, which libm may
    also round either way."""
    found = []
    for node in ast.walk(ast.parse(text)):
        if isinstance(node, ast.BinOp) and isinstance(node.op, ast.Pow):
            exponent = node.right
        elif isinstance(node, ast.AugAssign) and isinstance(node.op, ast.Pow):
            exponent = node.value
        elif isinstance(node, ast.Call) and isinstance(node.func, ast.Name) and node.func.id == "pow" and len(node.args) != 3:
            exponent = node.args[1] if len(node.args) == 2 else None
        else:
            continue
        if not (isinstance(exponent, ast.Constant) and type(exponent.value) is int):
            found.append(ast.unparse(node))
    return found


class Powers(unittest.TestCase):
    def test_stars_that_are_not_powers_and_a_pow_in_a_comment_pass(self):
        self.assertEqual([], past_the_nudge("def f(**kwargs):\n    return {**kwargs, **kwargs}, dict(**kwargs)  # not pow(2, 0.5)\n"))

    def test_a_fractional_power_fails_however_it_is_written(self):
        for source in ("x ** (1 / 3)", "x **= 0.5", "pow(x, 0.5)", "x ** 2.0", "x ** (-1)", "2 ** n", "pow(*pair)"):
            with self.subTest(source=source):
                self.assertEqual([source], past_the_nudge(source))

    def test_a_whole_number_written_as_the_exponent_passes(self):
        for source in ("x ** 2", "x **= 2", "pow(x, 2)", "pow(x, n, 7)", "math.pow(x, 0.5)"):
            with self.subTest(source=source):
                self.assertEqual([], past_the_nudge(source))


class Sources(unittest.TestCase):
    def test_the_nudge_reaches_every_math_call_of_the_generators(self):
        for pattern in SOURCES:
            for path in sorted(TOOLS.glob(pattern)):
                text = path.read_text()
                with self.subTest(path=path.name):
                    self.assertNotIn("from math import", text, "call math.name, so the nudge reaches it")
                    self.assertFalse(set(re.findall(r"\bmath\.(\w+)", text)) - set(libm_nudge.NUDGED) - set(EXACT))
                    self.assertFalse(past_the_nudge(text), "use math.pow for any power but a whole number literal")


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
