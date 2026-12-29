"""The tool tests run as parallel parts in .github/workflows/ci.yml (#1574): the matrix must cover every Python and shell test file
exactly once, no part may outweigh gradle/ci-budget.txt's tool-part-seconds, and the `tool-tests` aggregate must wait for as many
parts as the matrix has. The selection itself is tools/ci_tool_parts.py."""
import importlib
import itertools
import os
import re
import subprocess
import sys
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))
import ci_shards as shards  # noqa: E402
import ci_tool_parts as parts  # noqa: E402

from test_build_shards import aggregate_script, passes  # noqa: E402

WORKFLOW = (REPO / ".github/workflows/ci.yml").read_text()
# The gate-check jobs' numbers, and each one's checks in their step's `case`.
GATE_PARTS = re.compile(r"^        part: \[([\d, ]+)\]$", re.M)
GATE_CHECKS = re.compile(r"^ +(\d+)\) checks=\(([a-z_ -]+)\) ;;$", re.M)
ENTRY = re.compile(r"^\s+- \{ part: (\d+), kind: (\w+), slice: (\d+)/(\d+) \}\s*$", re.M)


def matrix() -> list[tuple[int, str, int, int]]:
    return [(int(p), k, int(i), int(n)) for p, k, i, n in ENTRY.findall(WORKFLOW)]


class ToolTestPartsTest(unittest.TestCase):
    def test_the_matrix_numbers_its_parts_from_one(self):
        self.assertEqual(list(range(1, len(matrix()) + 1)), [p for p, _, _, _ in matrix()])

    def test_each_kind_has_every_slice_from_one_to_its_count(self):
        for kind in ("python", "shell"):
            with self.subTest(kind):
                entries = [(i, n) for _, k, i, n in matrix() if k == kind]
                counts = {n for _, n in entries}
                self.assertEqual(1, len(counts), f"the {kind} parts disagree on their count: {entries}")
                self.assertEqual(list(range(1, counts.pop() + 1)), sorted(i for i, _ in entries))

    def test_the_gate_checks_are_the_last_parts_in_a_job_of_their_own_with_the_compiled_build(self):
        gates = re.search(r"^  tool-gates:\n(.*?)(?=^  \S|\Z)", WORKFLOW, re.M | re.S)
        self.assertIsNotNone(gates, "ci.yml has no tool-gates job")
        self.assertIn("needs: [setup, plan, compile]\n", gates[1])
        self.assertIn("name: compiled-ci", gates[1])
        self.assertIn("artifact: tool-main-${{ matrix.part }}", gates[1])
        self.assertIn('tools/tests/gate_checks.py "${checks[@]}"', gates[1])
        self.assertEqual(WORKFLOW.count("tools/tests/gate_checks.py"), 1)
        parts_of_gates = [int(n) for n in GATE_PARTS.search(gates[1])[1].split(", ")]
        self.assertEqual(parts_of_gates, [int(n) for n, _ in GATE_CHECKS.findall(gates[1])], "a gate-check job has no checks of its own")
        self.assertEqual(list(range(len(matrix()) + 1, len(matrix()) + 1 + len(parts_of_gates))), parts_of_gates)

    def test_the_gate_check_jobs_together_run_every_check_once(self):
        # Some jobs name the checks they run, the last runs every check but those: the union is the whole list.
        gates = re.search(r"^  tool-gates:\n(.*?)(?=^  \S|\Z)", WORKFLOW, re.M | re.S)[1]
        specs = [checks for _, checks in GATE_CHECKS.findall(gates)]
        named = [spec.split() for spec in specs if not spec.startswith("--except ")]
        left_out = [spec.removeprefix("--except ") for spec in specs if spec.startswith("--except ")]
        self.assertEqual(1, len(left_out), "one job runs the rest")
        every = re.findall(r'"(\w+)"', re.search(r"CHECKS = \(([^)]*)\)", (REPO / "tools/tests/gate_checks.py").read_text())[1])
        flat = [name for names in named for name in names]
        self.assertEqual(sorted(flat), sorted(left_out[0].split()), "the last job must leave out exactly what the others run")
        self.assertEqual(len(flat), len(set(flat)), "a check runs in two jobs")
        self.assertTrue(set(flat) <= set(every), "a job names a check gate_checks.py does not have")

    def test_the_parts_hand_their_main_sha_over_in_artifacts_the_builds_aggregate_does_not_read(self):
        # tools/ci-shard-main.sh (main's copy) counts main-sha-<n> files in one directory, so the parts use their own artifacts.
        self.assertEqual(2, WORKFLOW.count("artifact: tool-main-${{ matrix.part }}"))
        self.assertIn("pattern: tool-main-*", WORKFLOW)
        self.assertNotIn("merged-main-tool", WORKFLOW)

    def test_the_aggregate_waits_for_every_part_and_the_gate_checks(self):
        gate_jobs = len(GATE_CHECKS.findall(WORKFLOW))
        self.assertIn('ci-shard-main.sh "$RUNNER_TEMP/shard-main" "$PARTS"', WORKFLOW)
        # The matrix's parts always, and the gate-check jobs when the plan ran them (nothing Gradle reads changed: they are skipped).
        self.assertIn(f"build-needed == 'true' && '{len(matrix()) + gate_jobs}' || '{len(matrix())}'", WORKFLOW)
        self.assertIn("needs: [plan, tool-part, tool-gates, ci-stalls, tool-gates-again, ci-stalls-again, tool-gates-third]", WORKFLOW)
        self.assertIn("needs.tool-gates.result", WORKFLOW)

    def test_the_aggregate_takes_a_stalled_gate_check_jobs_later_try_and_nothing_else(self):
        script = aggregate_script("tool-tests")
        results = ("success", "failure", "cancelled", "skipped")
        stalls = ("", "tool-tests-gates 17")
        for tool_parts, gates, needed, stalled, again, twice, third in itertools.product(
                results, results, ("true", "false"), stalls, results, stalls, results):
            env = {"PARTS": tool_parts, "GATES": gates, "NEEDED": needed, "STALLED": stalled, "GATES_AGAIN": again,
                   "STALLED_AGAIN": twice, "GATES_THIRD": third}
            later = stalled != "" and again == "success" or twice != "" and third == "success"
            gates_ok = gates == "success" or gates == "skipped" and needed == "false" or later
            with self.subTest(**env):
                self.assertEqual(tool_parts == "success" and gates_ok, passes(script, env))

    def test_a_tool_tests_aggregate_that_passes_after_a_stall_names_what_stalled_how_often(self):
        script = aggregate_script("tool-tests")
        env = {"PARTS": "success", "GATES": "failure", "NEEDED": "true", "STALLED": "tool-tests-gates 17", "GATES_AGAIN": "failure",
               "STALLED_AGAIN": "tool-tests-gates 17", "GATES_THIRD": "success"}
        done = subprocess.run(["bash", "-e", "-c", script], env={**os.environ, **env}, capture_output=True, text=True, check=False)
        self.assertEqual((0, "::notice title=stalled jobs::GitHub held up the set-up of tool-tests-gates 17; "
                             "of those tool-tests-gates 17 twice\n"), (done.returncode, done.stdout), done.stderr)
        # A shard of the build stalled too and is still red: this aggregate does not judge it, so it says nothing passed.
        other = {**env, "STALLED": "build-shard 3, tool-tests-gates 17"}
        done = subprocess.run(["bash", "-e", "-c", script], env={**os.environ, **other}, capture_output=True, text=True, check=False)
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertNotIn("passed", done.stdout)

    def test_every_test_file_is_in_exactly_one_part_and_no_part_is_empty(self):
        for kind, pattern in parts.KINDS.items():
            with self.subTest(kind):
                count = next(n for _, k, _, n in matrix() if k == kind)
                found = parts.parts(kind, count)
                everything = sorted(p.name for p in parts.TESTS.glob(pattern))
                self.assertEqual(everything, sorted(name for part in found for name in part))
                self.assertTrue(all(found), f"a {kind} part is empty: fewer files than parts")

    def test_no_part_outweighs_the_budget(self):
        budget = shards.budgets()["tool-part-seconds"]
        known = parts.weights()
        for kind in parts.KINDS:
            with self.subTest(kind):
                count = next(n for _, k, _, n in matrix() if k == kind)
                loads = [sum(known.get(name, parts.DEFAULT_SECONDS) for name in part) for part in parts.parts(kind, count)]
                self.assertLessEqual(
                    max(loads), budget, f"the {kind} parts weigh {sorted(loads)} s: add a part (and its matrix entry) or rebalance (#1574)"
                )

    def test_a_weight_names_a_file_that_exists(self):
        names = {p.name for pattern in parts.KINDS.values() for p in parts.TESTS.glob(pattern)}
        self.assertEqual([], sorted(set(parts.weights()) - names), "ci-tool-test-weights.txt names a file that is gone")


if __name__ == "__main__":
    unittest.main()


class GateCheckJobsFitTheBudgetTest(unittest.TestCase):
    """Each gate-check job is one Gradle run over every case of its checks, so its time is the cases it holds, priced in gradle/ci-budget.txt."""

    GATES = re.search(r"^  tool-gates:\n(.*?)(?=^  \S|\Z)", WORKFLOW, re.M | re.S)[1]
    EVERY = re.findall(r'"(\w+)"', re.search(r"CHECKS = \(([^)]*)\)", (REPO / "tools/tests/gate_checks.py").read_text())[1])

    def jobs(self) -> dict[int, list[str]]:
        found: dict[int, list[str]] = {}
        for part, spec in GATE_CHECKS.findall(self.GATES):
            names = spec.split()
            if names[0] == "--except":
                names = [check for check in self.EVERY if check not in names[1:]]
            found[int(part)] = names
        return found

    def cost(self, checks: list[str]) -> float:
        budget = shards.budgets()
        sys.path.insert(0, str(REPO / "tools/tests"))
        fixtures = real_trees = 0
        for check in checks:
            for case in importlib.import_module(f"{check}_gate_check").CASES.values():
                if isinstance(case.files, Path):
                    real_trees += 1
                else:
                    fixtures += 1
        # Cases on the real tree share one scan of it.
        scans = 1 if real_trees else 0
        return budget["gate-setup-seconds"] + scans * budget["gate-real-tree-scan-seconds"] + fixtures * budget["gate-fixture-case-seconds"]

    def test_the_real_tree_is_scanned_once_per_run(self):
        # The cost model above holds only while the fixture runner scans a tree once however many shards it is cut into.
        kts = (REPO / "gradle/gametest.gradle.kts").read_text()
        self.assertIn("trees.getOrPut(javaRoot.canonicalPath)", kts)
        # One map per fixture run, never kept in the object: a Gradle daemon keeps it between builds, and a tree edited since would be served stale.
        self.assertIn("val trees = mutableMapOf<String, GametestScan.ScannedTree>()", kts)
        self.assertNotIn("private val scannedTrees", kts)

    def test_no_gate_check_job_outweighs_the_worst_job_on_a_slow_runner(self):
        budget = shards.budgets()
        for part, checks in self.jobs().items():
            with self.subTest(part=part):
                slow = self.cost(checks) * budget["slow-runner-factor"]
                self.assertLessEqual(slow, budget["worst-job-seconds"], f"gate-check job {part} ({' '.join(checks)}) is priced at {slow:.0f} s on a slow runner")

