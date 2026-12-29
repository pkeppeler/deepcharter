"""Tests tools/stable_floats.py, and that generated files can be the same bytes on every platform (#2191). The generators
themselves run under tools/tests/libm_nudge.py in their own tests, and here if no other test does it."""
import ast
import math
import re
import subprocess
import sys
import unittest
from pathlib import Path

import git_env
import libm_nudge

TOOLS = libm_nudge.TOOLS
ROOT = TOOLS.parent
sys.path.insert(0, str(TOOLS))

import stable_floats  # noqa: E402

# The sources of the generators that write floats that come out of libm, and of every other script that takes --check.
SOURCES = (
    "cockpit_ribbon.py", "colony/*.py", "company_machine.py", "convoy_models.py", "drifter.py", "drifter_forms/*.py", "find_set_models.py", "fungus/*.py", "great_listener.py", "great_listener_body.py",
    "hush.py",
    "lampless_figure.py", "layer_concepts/*.py", "pod_concepts.py", "sounds/dsp.py", "sounds/recipes.py", "sounds/soundgen.py",
    "hull_arm.py", "limpet.py", "listener.py", "recovery_unit.py", "tally.py",
    "terminal_art.py", "terminal_concepts.py", "textures/*.py", "undertow.py", "warden.py",
)
_RECORDINGS = (
    "its build needs recordings that are not in the repository; its --check runs under the nudge inside sounds/soundgen.py --check"
)
# Scripts that take --check and are not in SOURCES, each with why.
NOT_IN_SOURCES = {
    "feature_map.py": "its outputs are never committed (ADR 0054): --check validates the map",
    "sounds/ambience.py": _RECORDINGS,
    "sounds/first_sounds.py": _RECORDINGS,
    "sounds/lambert_clock.py": _RECORDINGS,
    "sounds/okeh_laugh.py": _RECORDINGS,
}
# What IEEE 754 or the arithmetic fixes to the last digit, so the nudge leaves it.
EXACT = ("ceil", "degrees", "floor", "inf", "isfinite", "isqrt", "pi", "radians", "sqrt")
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
    """What in the Python source `text` can call libm past the nudge: a power, however it is reached, unless its exponent is
    written as a whole number (`x ** 2`) or it has a modulus, and `math` under another name, which hides its calls from the
    other checks. It does not see a float base raised to a large whole number, which libm may also round either way."""
    found = []
    ruled = set()
    for node in ast.walk(ast.parse(text)):
        if isinstance(node, ast.BinOp) and isinstance(node.op, ast.Pow):
            exponent = node.right
        elif isinstance(node, ast.AugAssign) and isinstance(node.op, ast.Pow):
            exponent = node.value
        elif isinstance(node, ast.Call) and isinstance(node.func, ast.Name) and node.func.id == "pow":
            ruled.add(node.func)
            if len(node.args) == 3:
                continue
            exponent = node.args[1] if len(node.args) == 2 else None
        else:
            # ast.walk visits a call before the name it calls, so `ruled` holds that name by now.
            if (
                (isinstance(node, ast.Name) and node.id in ("pow", "__pow__") and node not in ruled)
                or (isinstance(node, ast.Attribute) and node.attr in ("__pow__", "__rpow__", "__ipow__", "ipow"))
                or (isinstance(node, ast.Attribute) and node.attr == "pow" and ast.unparse(node) != "math.pow")
                or (isinstance(node, ast.Import) and any(a.name == "math" and a.asname for a in node.names))
                or (isinstance(node, ast.ImportFrom) and any(a.name == "pow" for a in node.names))
            ):
                found.append(ast.unparse(node))
            continue
        if not (isinstance(exponent, ast.Constant) and type(exponent.value) is int):
            found.append(ast.unparse(node))
    return found


def checking_sources() -> set[str]:
    """The scripts in SOURCES that take --check, as paths under tools/."""
    return {str(p.relative_to(TOOLS)) for pattern in SOURCES for p in TOOLS.glob(pattern) if takes_check(p.read_text())}


def run_under_the_nudge_by(text: str) -> set[str]:
    """The scripts the Python source `text` names in a call of failed_checks."""
    return {
        node.args[0].value
        for node in ast.walk(ast.parse(text))
        if isinstance(node, ast.Call) and isinstance(node.func, ast.Attribute) and node.func.attr == "failed_checks"
        and node.args and isinstance(node.args[0], ast.Constant)
    }


def takes_check(text: str) -> bool:
    """Whether the Python source `text` names the argument --check, which a docstring that mentions it does not."""
    return any(isinstance(node, ast.Constant) and node.value == "--check" for node in ast.walk(ast.parse(text)))


class Powers(unittest.TestCase):
    def test_stars_that_are_not_powers_and_a_pow_in_a_comment_pass(self):
        self.assertEqual([], past_the_nudge("def f(**kwargs):\n    return {**kwargs, **kwargs}, dict(**kwargs)  # not pow(2, 0.5)\n"))

    def test_a_fractional_power_fails_however_it_is_written(self):
        for source in ("x ** (1 / 3)", "x **= 0.5", "pow(x, 0.5)", "x ** 2.0", "x ** (-1)", "2 ** n", "pow(*pair)"):
            with self.subTest(source=source):
                self.assertEqual([source], past_the_nudge(source))

    def test_a_way_round_to_a_power_fails(self):
        for source, found in (
            ("p = pow", "pow"),
            ("operator.pow(x, y)", "operator.pow"),
            ("builtins.pow(x, y)", "builtins.pow"),
            ("map(pow, xs, ys)", "pow"),
            ("x.__pow__(y)", "x.__pow__"),
            ("float.__rpow__(x, y)", "float.__rpow__"),
            ("operator.ipow(x, y)", "operator.ipow"),
            ("import math as m", "import math as m"),
            ("from operator import pow as power", "from operator import pow as power"),
        ):
            with self.subTest(source=source):
                self.assertEqual([found], past_the_nudge(source))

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

    def test_every_script_that_takes_check_is_a_source_or_says_why_not(self):
        covered = {path for pattern in SOURCES for path in TOOLS.glob(pattern)}
        checking = {path for path in TOOLS.rglob("*.py") if TOOLS / "tests" not in path.parents and takes_check(path.read_text())}
        listed = {TOOLS / name for name in NOT_IN_SOURCES}
        self.assertEqual(
            [], sorted(str(path.relative_to(TOOLS)) for path in checking - covered - listed),
            "a script that takes --check writes files that have to be the same bytes everywhere: round them with "
            "stable_floats, give its test libm_nudge.failed_checks and add it to SOURCES, or to NOT_IN_SOURCES with why",
        )
        self.assertEqual([], sorted(str(path.relative_to(TOOLS)) for path in listed - checking), "no script of that name takes --check")
        self.assertEqual([], sorted(str(path.relative_to(TOOLS)) for path in listed & covered), "listed and covered")

    def test_a_script_that_only_mentions_check_in_its_docstring_does_not_take_it(self):
        self.assertFalse(takes_check('"""Its --check passes."""'))
        self.assertTrue(takes_check('parser.add_argument("--check")'))


class Nudged(unittest.TestCase):
    def test_every_source_that_takes_check_and_no_other_test_runs_is_run_under_the_nudge(self):
        others = [path for path in sorted(TOOLS.glob("tests/test_*.py")) if path != Path(__file__).resolve()]
        named = {script for path in others for script in run_under_the_nudge_by(path.read_text())}
        for script in sorted(checking_sources() - named):
            with self.subTest(script=script):
                self.assertEqual([], libm_nudge.failed_checks(script))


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
