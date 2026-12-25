"""The weekly evidence run (tools/evidence_weekly.py, #2394): every scenario is in it or excepted with a reason, a failure hides no
other scenario, what did not run is never counted as passed, and the report issue follows the results."""
import json
import re
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))

import ci_shards  # noqa: E402
import evidence_weekly as weekly  # noqa: E402

SCENARIO = """
public class {cls} extends EvidenceScenario {{
    @Override
    protected String name() {{
        return "{name}";
    }}
}}
"""


def tree(tmp: str, scenarios: dict[str, str], skip: str = "", weights: str = "") -> Path:
    root = Path(tmp)
    (root / "src/gametest/java/test").mkdir(parents=True)
    for cls, name in scenarios.items():
        (root / f"src/gametest/java/test/{cls}.java").write_text(SCENARIO.format(cls=cls, name=name))
    (root / "tools").mkdir()
    (root / weekly.SKIP).write_text(skip)
    (root / weekly.WEIGHTS).write_text(weights)
    (root / "gradle").mkdir()
    (root / "gradle/ci-budget.txt").write_text("evidence-shard-seconds 110\nevidence-alone-seconds 150\n")
    return root


class EveryScenarioIsInTest(unittest.TestCase):
    def test_the_list_is_record_evidences(self):
        said = subprocess.run(["bash", "tools/record-evidence.sh", "no-such-scenario"], cwd=REPO, capture_output=True, text=True).stderr
        self.assertEqual(said.split("known: ")[1].split(), sorted(weekly.scenarios()))

    def test_every_exception_names_a_scenario_and_says_why(self):
        for name, reason in weekly.skipped().items():
            self.assertIn(name, weekly.scenarios(), f"{weekly.SKIP} lists '{name}', which no scenario declares")
            self.assertGreaterEqual(len(reason.split()), 3, f"{weekly.SKIP} gives '{name}' no reason")

    def test_the_plan_holds_every_other_scenario_once_within_the_budget(self):
        parts = weekly.plan()
        self.assertEqual(sorted(set(weekly.scenarios()) - set(weekly.skipped())), sorted(n for p in parts for n in p))
        budgets = ci_shards.budgets()
        for part in parts:
            most = budgets["evidence-alone-seconds" if len(part) == 1 else "evidence-shard-seconds"]
            self.assertLessEqual(sum(weekly.weights().get(n, weekly.DEFAULT_WEIGHT) for n in part), most)

    def test_a_job_of_the_budget_fits_a_slow_runner(self):
        budget = ci_shards.budgets()
        total = budget["client-overhead-seconds"] + budget["evidence-shard-seconds"]
        self.assertLessEqual(total * budget["slow-runner-factor"], budget["worst-job-seconds"])

    def test_a_new_scenario_is_in_without_anyone_adding_it(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = tree(tmp, {"AScenario": "a", "NewScenario": "new-one"}, weights="a 100\n")
            self.assertEqual([["a"], ["new-one"]], weekly.plan(root))

    def test_a_scenario_over_a_shard_has_a_job_to_itself(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = tree(tmp, {"AScenario": "a", "BScenario": "b"}, weights="a 150\nb 5\n")
            self.assertEqual([["a"], ["b"]], weekly.plan(root))

    def test_a_scenario_heavier_than_a_job_must_be_excepted(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = tree(tmp, {"AScenario": "a"}, weights="a 151\n")
            with self.assertRaisesRegex(SystemExit, "cannot fit"):
                weekly.plan(root)
            (root / weekly.SKIP).write_text("a  takes too long\n")
            self.assertEqual([], weekly.plan(root))

    def test_a_scenario_whose_name_cannot_be_read_fails_the_scan(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = tree(tmp, {"AScenario": "a"})
            (root / "src/gametest/java/test/BScenario.java").write_text("class BScenario extends EvidenceScenario { String name() { return NAME; } }")
            with self.assertRaisesRegex(SystemExit, "returns no literal"):
                weekly.scenarios(root)


class Scripted(weekly.Launch):
    """A launch whose client is a shell script: it prints what `script` says for the names it was given."""

    script = staticmethod(lambda names: "")
    launches: list[list[str]] = []

    def command(self):
        return ["sh", "-c", type(self).script(self.names)]

    def run(self, limits, deadline, on_outcome):
        type(self).launches.append(list(self.names))
        return super().run(limits, deadline, on_outcome)


def says(*lines: str) -> str:
    return "".join(f"echo '[main/INFO] (EvidenceScenario) {line}'; " for line in lines)


def passes(name: str) -> str:
    return says(f"EVIDENCE START {name}", f"EVIDENCE PASS {name}")


class OneFailureHidesNoOtherTest(unittest.TestCase):
    def play(self, script, names=("a", "b", "c"), deadline=None, known=None):
        launch = type("Play", (Scripted,), {"script": staticmethod(script), "launches": []})
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "results-1.json"
            results = weekly.run(list(names), {n: n.upper() for n in names}, known or {}, deadline or time.time() + 3600, out, Path(tmp) / "logs", launch)
            self.assertEqual(results, json.loads(out.read_text()))
        return results, launch.launches

    def test_all_pass_in_one_client(self):
        results, launches = self.play(lambda names: "".join(map(passes, names)))
        self.assertEqual({"pass"}, {r["status"] for r in results.values()})
        self.assertEqual([["a", "b", "c"]], launches)

    def test_the_scenarios_after_a_failure_run_in_a_new_client(self):
        def script(names):
            out = ""
            for name in names:
                if name == "a":
                    return out + says("EVIDENCE START a", "EVIDENCE FAIL a java.lang.AssertionError: no drill") + "exit 1"
                out += passes(name)
            return out

        results, launches = self.play(script)
        self.assertEqual("fail", results["a"]["status"])
        self.assertEqual("java.lang.AssertionError: no drill", results["a"]["line"])
        self.assertEqual(["pass", "pass"], [results[n]["status"] for n in "bc"])
        self.assertEqual([["a", "b", "c"], ["b", "c"]], launches)

    def test_a_failure_after_others_is_marked_to_run_alone(self):
        def script(names):
            out = ""
            for name in names:
                if name == "b":
                    return out + says("EVIDENCE START b", "EVIDENCE FAIL b boom") + "exit 1"
                out += passes(name)
            return out

        results, launches = self.play(script)
        self.assertTrue(results["b"]["after_others"])
        self.assertEqual([["a", "b", "c"], ["c"]], launches)
        self.assertEqual(["b", "d"], weekly.leftovers(["a", "b", "c", "d"], results))

    def test_a_scenario_that_outlasts_a_job_of_its_own_has_failed(self):
        with mock.patch.object(weekly, "LAUNCH_SECONDS", 0):
            results, _ = self.play(lambda _names: says("EVIDENCE START a") + "sleep 60", names=("a",), deadline=time.time() + 3)
        self.assertEqual("fail", results["a"]["status"])
        self.assertIn("all of a job of its own", results["a"]["line"])

    def test_a_crash_with_no_fail_line_takes_the_first_error_of_the_log(self):
        def script(names):
            if names[0] == "a":
                return says("EVIDENCE START a") + "echo 'java.lang.IllegalStateException: render thread died'; exit 3"
            return "".join(map(passes, names))

        results, _ = self.play(script)
        self.assertEqual("java.lang.IllegalStateException: render thread died", results["a"]["line"])
        self.assertEqual("pass", results["c"]["status"])

    def test_a_hang_is_ended_and_the_rest_run(self):
        def script(names):
            if names[0] == "a":
                return says("EVIDENCE START a") + "sleep 60"
            return "".join(map(passes, names))

        with mock.patch.multiple(weekly, LIMIT_FLOOR=1, LIMIT_FACTOR=0):
            results, _ = self.play(script)
        self.assertIn("still running after 1 s", results["a"]["line"])
        self.assertEqual(["pass", "pass"], [results[n]["status"] for n in "bc"])

    def test_what_the_deadline_cuts_off_is_not_run(self):
        def script(_names):
            return passes("a") + says("EVIDENCE START b") + "sleep 60"

        with mock.patch.object(weekly, "LAUNCH_SECONDS", 0):
            results, _ = self.play(script, deadline=time.time() + 4, known={"a": 1, "b": 1, "c": 1})
        self.assertEqual(["pass", "not-run", "not-run"], [results[n]["status"] for n in "abc"])

    def test_a_build_that_fails_leaves_every_scenario_not_run_and_is_not_repeated(self):
        results, launches = self.play(lambda _names: "echo '* What went wrong:'; echo 'Compilation failed'; exit 1")
        self.assertEqual({"not-run"}, {r["status"] for r in results.values()})
        self.assertEqual("What went wrong: Compilation failed", results["a"]["line"])
        self.assertEqual(1, len(launches))


class ReportTest(unittest.TestCase):
    def test_a_run_alone_replaces_the_first_unless_it_did_not_run_a_failure(self):
        with tempfile.TemporaryDirectory() as tmp:
            files = {
                "results-1.json": {"a": {"status": "fail"}, "b": {"status": "fail"}, "c": {"status": "not-run"}},
                "results-again-a.json": {"a": {"status": "pass"}},
                "results-again-b.json": {"b": {"status": "not-run"}},
                "results-again-c.json": {"c": {"status": "pass"}},
            }
            for name, results in files.items():
                (Path(tmp) / name).write_text(json.dumps(results))
            self.assertEqual({"a": "pass", "b": "fail", "c": "pass"}, {n: r["status"] for n, r in weekly.merged(Path(tmp)).items()})

    def text(self, results):
        return weekly.summary(["a", "b"], results, "https://example.test/run/1")

    def test_a_missing_result_is_not_a_pass(self):
        text, all_passed = self.text({"a": {"status": "pass", "line": ""}})
        self.assertFalse(all_passed)
        self.assertIn("1 of 2 scenarios passed, 0 failed, 1 did not run.", text)
        self.assertIn("b: no result from its job", text)

    def test_error_text_is_cut_and_cannot_leave_its_code_block(self):
        text, _ = self.text({"a": {"status": "fail", "line": "``` @someone \x1b[31m" + "x" * 1000}, "b": {"status": "pass"}})
        self.assertEqual(2, text.count("```"))
        row = next(line for line in text.splitlines() if line.startswith("a: "))
        self.assertLessEqual(len(row), weekly.LINE_LIMIT + 3)
        self.assertNotIn("\x1b", text)

    def test_many_failures_stay_within_an_issue(self):
        names = [f"scenario-{i}" for i in range(2000)]
        text, _ = weekly.summary(names, {n: {"status": "fail", "line": "x" * 300} for n in names}, "u")
        self.assertLess(len(text), 65_536)
        self.assertRegex(text, r"and \d+ more")

    def calls(self, issues, all_passed):
        made = []

        def api(args, body=None):
            if body is None:
                return json.dumps(issues)
            made.append((args, body))
            return "{}"

        weekly.report("TEXT", all_passed, "o/r", api)
        return made

    def open_issue(self, **other):
        return {"number": 7, "title": weekly.TITLE, "user": {"login": weekly.AUTHOR}} | other

    def test_a_failure_opens_one_issue_and_the_next_updates_it(self):
        self.assertEqual([(["repos/o/r/issues"], {"title": weekly.TITLE, "body": "TEXT"})], self.calls([], False))
        self.assertEqual([(["-X", "PATCH", "repos/o/r/issues/7"], {"body": "TEXT"})], self.calls([self.open_issue()], False))

    def test_a_clean_run_says_so_and_closes_it(self):
        made = self.calls([self.open_issue()], True)
        self.assertEqual(["repos/o/r/issues/7/comments"], made[0][0])
        self.assertIn("A clean run", made[0][1]["body"])
        self.assertEqual({"state": "closed"}, made[1][1])
        self.assertEqual([], self.calls([], True))

    def test_another_authors_issue_of_the_same_title_is_left_alone(self):
        made = self.calls([self.open_issue(user={"login": "someone"})], True)
        self.assertEqual([], made)


class WorkflowTest(unittest.TestCase):
    def test_the_plan_fits_a_job_matrix(self):
        self.assertLessEqual(len(weekly.plan()), 256, "GitHub runs no matrix over 256 jobs: cut the run into two matrices")

    def test_the_java_side_reads_what_the_tool_sets_and_writes_what_it_reads(self):
        java = REPO / "src/gametest/java/io/github/pkeppeler/deepcharter/test"
        self.assertIn('"DEEPCHARTER_CLIENT_WAIT_SECONDS"', (java / "support/ClientWait.java").read_text())
        scenario = (java / "evidence/EvidenceScenario.java").read_text()
        for mark in ("START", "PASS", "FAIL"):
            self.assertIn(f"EVIDENCE {mark} {{}}", scenario)

    def test_only_the_report_job_may_write_and_only_issues(self):
        text = (REPO / ".github/workflows/evidence-weekly.yml").read_text()
        parts = re.split(r"\n  (\w+):\n", text.split("\njobs:")[1])
        self.assertEqual(["report"], [job for job, body in zip(parts[1::2], parts[2::2]) if ": write" in body])
        self.assertIn("      contents: read\n      issues: write\n", text)
        self.assertNotIn("secrets.", text)


if __name__ == "__main__":
    unittest.main()
