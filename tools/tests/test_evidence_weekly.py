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
        # A lone scenario fits at the measured speed only. On a slow runner its first job may cut it: that is "not run", it gets one more
        # job, and a second cut reads as out of time (test_only_a_second_cut_is_out_of_time).
        lone = budget["client-overhead-seconds"] + budget["evidence-alone-seconds"]
        self.assertLessEqual(lone, budget["client-deadline-seconds"])

    def test_every_weight_names_a_scenario(self):
        self.assertEqual([], sorted(set(weekly.weights()) - set(weekly.scenarios())), f"{weekly.WEIGHTS} times scenarios that are gone")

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

    def run(self, limit, deadline, final, on_outcome):
        type(self).launches.append(list(self.names))
        return super().run(limit, deadline, final, on_outcome)


def says(*lines: str) -> str:
    return "".join(f"echo '[main/INFO] (EvidenceScenario) {line}'; " for line in lines)


def passes(name: str) -> str:
    return says(f"EVIDENCE START {name}", f"EVIDENCE PASS {name}")


def fails(name: str, detail: str = "boom") -> str:
    return says(f"EVIDENCE START {name}", f"EVIDENCE FAIL {name} {detail}")


def first_client(script: str):
    """`script` for the client that starts at a; a restarted one passes all it was given."""
    return lambda names: script if names[0] == "a" else "".join(map(passes, names))


class OneFailureHidesNoOtherTest(unittest.TestCase):
    def play(self, script, names=("a", "b", "c"), deadline=float("inf"), limit=float("inf"), final=False):
        launch = type("Play", (Scripted,), {"script": staticmethod(script), "launches": []})
        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(weekly, "Launch", launch):
            out = Path(tmp) / "results-1.json"
            results = weekly.run(list(names), {n: n.upper() for n in names}, out, Path(tmp) / "logs", deadline, limit, final)
            self.assertEqual(results, json.loads(out.read_text()))
        return results, launch.launches

    def test_all_pass_in_one_client(self):
        results, launches = self.play(lambda names: "".join(map(passes, names)))
        self.assertEqual({"pass"}, {r["status"] for r in results.values()})
        self.assertEqual([["a", "b", "c"]], launches)

    def test_the_scenarios_after_a_failure_run_in_a_new_client(self):
        results, launches = self.play(first_client(fails("a", "java.lang.AssertionError: no drill") + "exit 1"))
        self.assertEqual("fail", results["a"]["status"])
        self.assertEqual("java.lang.AssertionError: no drill", results["a"]["line"])
        self.assertEqual(["pass", "pass"], [results[n]["status"] for n in "bc"])
        self.assertEqual([["a", "b", "c"], ["b", "c"]], launches)

    def test_a_failure_after_others_is_marked_to_run_alone(self):
        results, launches = self.play(first_client(passes("a") + fails("b") + "exit 1"))
        self.assertTrue(results["b"]["after_others"])
        self.assertEqual([["a", "b", "c"], ["c"]], launches)
        self.assertEqual(["b", "d"], weekly.leftovers(["a", "b", "c", "d"], results))

    def test_a_failure_first_in_a_restarted_client_is_marked_too(self):
        def script(names):
            return fails(names[0]) + "exit 1"

        results, _ = self.play(script, names=("a", "b"))
        self.assertNotIn("after_others", results["a"])
        self.assertTrue(results["b"]["after_others"])

    def test_a_check_fabric_makes_after_the_pass_fails_that_scenario(self):
        check = "echo 'java.lang.AssertionError: Client gametest A did not finish on the title screen. Screen X'; exit 1"
        results, launches = self.play(first_client(passes("a") + check))
        self.assertEqual("fail", results["a"]["status"])
        self.assertIn("did not finish on the title screen", results["a"]["line"])
        self.assertNotIn("after_others", results["a"])
        self.assertEqual(["pass", "pass"], [results[n]["status"] for n in "bc"])
        self.assertEqual([["a", "b", "c"], ["b", "c"]], launches)

    def test_a_client_stuck_after_a_failure_is_ended_and_the_rest_run(self):
        with mock.patch.object(weekly, "EXIT_GRACE", 1):
            results, launches = self.play(first_client(fails("a") + "sleep 60"))
        self.assertEqual(["fail", "pass", "pass"], [results[n]["status"] for n in "abc"])
        self.assertEqual(2, len(launches))

    def test_only_a_second_cut_is_out_of_time(self):
        def script(_names):
            return says("EVIDENCE START a") + "sleep 60"

        with mock.patch.object(weekly, "LAUNCH_SECONDS", 0):
            first, _ = self.play(script, names=("a",), deadline=time.time() + 3)
            second, _ = self.play(script, names=("a",), deadline=time.time() + 3, final=True)
        self.assertEqual("not-run", first["a"]["status"])
        self.assertEqual(["a"], weekly.leftovers(["a"], first))
        self.assertEqual("timeout", second["a"]["status"])
        self.assertEqual([], weekly.leftovers(["a"], second))

    def test_no_graphics_backend_ends_the_job_at_once(self):
        results, launches = self.play(lambda _names: "echo 'Failed to create backend'; sleep 60")
        self.assertEqual({weekly.NO_BACKEND_LINE}, {r["line"] for r in results.values()})
        self.assertEqual({"not-run"}, {r["status"] for r in results.values()})
        self.assertEqual(1, len(launches))

    def test_a_crash_with_no_fail_line_takes_the_first_error_of_the_log(self):
        crash = "echo 'java.lang.IllegalStateException: render thread died'; exit 3"
        results, _ = self.play(first_client(says("EVIDENCE START a") + crash))
        self.assertEqual("java.lang.IllegalStateException: render thread died", results["a"]["line"])
        self.assertEqual("pass", results["c"]["status"])

    def test_gradles_cause_beats_an_earlier_line_that_says_error(self):
        log = ["warning: LegacyException is deprecated", "* What went wrong:", "Execution failed for task ':compileGametestJava'."]
        self.assertEqual("What went wrong: Execution failed for task ':compileGametestJava'.", weekly.first_error(log))

    def test_the_clients_own_error_beats_gradle_saying_its_task_failed(self):
        heading = ["* What went wrong:", "Execution failed for task ':runClientGameTest'."]
        self.assertEqual("java.lang.IllegalStateException: died", weekly.first_error(["java.lang.IllegalStateException: died", *heading]))
        self.assertEqual("What went wrong: Execution failed for task ':runClientGameTest'.", weekly.first_error(heading))

    def test_an_error_a_passing_scenario_logged_is_not_the_cause_of_a_later_one(self):
        lines = ["java.lang.IllegalStateException: lived through", "EVIDENCE PASS a", "java.lang.IllegalStateException: died"]
        self.assertEqual("java.lang.IllegalStateException: died", weekly.first_error(lines))
        self.assertEqual("", weekly.first_error(lines[:2]))

    def test_a_hang_in_a_hand_run_is_ended_and_the_rest_run(self):
        results, _ = self.play(first_client(says("EVIDENCE START a") + "sleep 60"), limit=1)
        self.assertIn("still running after 1 s", results["a"]["line"])
        self.assertEqual(["pass", "pass"], [results[n]["status"] for n in "bc"])

    def test_what_the_deadline_cuts_off_is_not_run(self):
        def script(_names):
            return passes("a") + says("EVIDENCE START b") + "sleep 60"

        with mock.patch.object(weekly, "LAUNCH_SECONDS", 0):
            results, _ = self.play(script, deadline=time.time() + 4)
        self.assertEqual(["pass", "not-run", "not-run"], [results[n]["status"] for n in "abc"])

    def test_a_bad_exit_after_only_passes_is_listed_and_fails_no_scenario(self):
        script = "".join(map(passes, "abc")) + "echo 'java.lang.IllegalStateException: no shutdown'; exit 2"
        results, _ = self.play(lambda _names: script)
        self.assertEqual({"pass"}, {r["status"] for r in results.values()})
        text, all_passed = weekly.summary(list("abc"), results, "u")
        self.assertFalse(all_passed)
        self.assertIn("3 of 3 scenarios passed, 0 failed", text)
        self.assertIn("## A client that ended badly", text)
        self.assertIn("after a, b, c: exit status 2: IllegalStateException: no shutdown", text.replace("java.lang.", ""))

    def test_a_bad_exit_that_a_failure_explains_is_not_listed_again(self):
        results, _ = self.play(first_client(passes("a") + fails("b") + "exit 1"))
        self.assertEqual([], [n for n, r in results.items() if "bad_exit" in r])

    def test_a_build_that_fails_leaves_every_scenario_not_run_and_is_not_repeated(self):
        results, launches = self.play(lambda _names: "echo '* What went wrong:'; echo 'Compilation failed'; exit 1")
        self.assertEqual({"not-run"}, {r["status"] for r in results.values()})
        self.assertEqual("What went wrong: Compilation failed", results["a"]["line"])
        self.assertEqual(1, len(launches))


class NoLineIsLostTest(unittest.TestCase):
    """The reader thread appends to the log while the watch reads it."""

    def test_a_line_that_arrives_while_the_watch_settles_is_read_by_the_next_feed(self):
        lines = ["EVIDENCE START a", "EVIDENCE PASS a"]
        settled = []

        def on_outcome(name, status, _line, _seconds):
            settled.append((name, status))
            if status == "pass":
                lines.append("java.lang.AssertionError: Client gametest A did not finish on the title screen. Screen X")

        watch = weekly.Watch(float("inf"), float("inf"), False, {"a": "A"}, on_outcome)
        watch.feed(lines, 0, 0)
        watch.feed(lines, 1, 1)
        self.assertEqual([("a", "pass"), ("a", "fail")], settled)

    def test_a_line_that_arrives_between_the_last_feed_and_the_kill_is_read(self):
        with tempfile.TemporaryDirectory() as tmp:
            flag = Path(tmp) / "killing"
            script = says("EVIDENCE START a") + f"while [ ! -e '{flag}' ]; do sleep 0.1; done; " + says("EVIDENCE PASS a") + "sleep 60"
            launch = type("Play", (Scripted,), {"script": staticmethod(lambda _names: script), "launches": []})
            kill = weekly.kill_launch

            def late(marker):
                flag.touch()
                time.sleep(2)
                kill(marker)

            with mock.patch.object(weekly, "Launch", launch), mock.patch.object(weekly, "kill_launch", late), mock.patch.object(weekly, "LAUNCH_SECONDS", 0):
                results = weekly.run(["a"], {"a": "A"}, Path(tmp) / "results-1.json", Path(tmp) / "logs", time.time() + 3, final=True)
        self.assertEqual("pass", results["a"]["status"])


class ReportTest(unittest.TestCase):
    def merge(self, files):
        with tempfile.TemporaryDirectory() as tmp:
            for name, results in files.items():
                (Path(tmp) / name).write_text(json.dumps(results))
            return {n: r["status"] for n, r in weekly.merged(Path(tmp)).items()}

    def test_a_run_alone_replaces_the_first_unless_only_the_first_ran(self):
        merged = self.merge(
            {
                "results-1.json": {"a": {"status": "fail"}, "b": {"status": "fail"}, "c": {"status": "not-run"}},
                "results-again-a.json": {"a": {"status": "pass"}},
                "results-again-b.json": {"b": {"status": "not-run"}},
                "results-again-c.json": {"c": {"status": "pass"}},
            }
        )
        self.assertEqual({"a": "pass", "b": "fail", "c": "pass"}, merged)

    def test_a_later_attempt_replaces_an_earlier_ones_results(self):
        merged = self.merge(
            {
                "results-1.json": {"a": {"status": "pass", "attempt": 2}},
                "results-again-a.json": {"a": {"status": "fail", "attempt": 1}},
            }
        )
        self.assertEqual({"a": "pass"}, merged)

    def test_the_issue_keeps_out_of_time_apart_from_failed(self):
        text, all_passed = self.text({"a": {"status": "timeout", "line": "still running"}, "b": {"status": "pass"}})
        self.assertFalse(all_passed)
        self.assertIn("1 of 2 scenarios passed, 0 failed, 1 ran out of time, 0 did not run.", text)
        self.assertNotIn("## Failed", text)
        self.assertIn("## Ran out of time", text)

    def test_the_second_run_takes_at_most_its_limit(self):
        names = [f"s{i}" for i in range(weekly.AGAIN_LIMIT + 1)]
        self.assertEqual(names[:-1], weekly.leftovers(names, {}))

    def test_gh_says_why_it_failed(self):
        failed = subprocess.CompletedProcess([], 1, "", "HTTP 403: no")
        with mock.patch.object(weekly.subprocess, "run", return_value=failed), mock.patch.object(sys, "stderr") as stderr:
            with self.assertRaises(subprocess.CalledProcessError):
                weekly.gh(["repos/o/r/issues"])
        self.assertIn("HTTP 403: no", "".join(c.args[0] for c in stderr.write.call_args_list))

    def text(self, results):
        return weekly.summary(["a", "b"], results, "https://example.test/run/1")

    def test_a_missing_result_is_not_a_pass(self):
        text, all_passed = self.text({"a": {"status": "pass", "line": ""}})
        self.assertFalse(all_passed)
        self.assertIn("1 of 2 scenarios passed, 0 failed, 0 ran out of time, 1 did not run.", text)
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

        with mock.patch.object(weekly, "gh", api):
            weekly.report("TEXT", all_passed, "o/r")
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

    def test_a_pull_request_of_the_same_title_is_left_alone(self):
        self.assertEqual([], self.calls([self.open_issue(pull_request={})], True))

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

    def test_a_failed_shard_job_leaves_the_run_to_the_report_job(self):
        text = (REPO / ".github/workflows/evidence-weekly.yml").read_text()
        parts = re.split(r"\n  (\w+):\n", text.split("\njobs:")[1])
        passing = [job for job, body in zip(parts[1::2], parts[2::2]) if "\n    continue-on-error: true\n" in body]
        self.assertEqual(["scenarios", "again"], passing)

    def report_exit(self, results):
        """What `report` exits with for these results of the scenarios a and b."""
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "results-1.json").write_text(json.dumps(results))
            argv = ["evidence_weekly.py", "report", "--results", tmp, "--run-url", "u", "--dry-run"]
            with mock.patch.object(weekly, "expected", return_value=["a", "b"]), mock.patch.object(sys, "argv", argv):
                with mock.patch.object(sys, "stdout"):
                    try:
                        weekly.main()
                    except SystemExit as stop:
                        return str(stop)
        return None

    def test_the_report_fails_for_what_did_not_run_and_for_nothing_else(self):
        passed, failed, slow = {"status": "pass"}, {"status": "fail"}, {"status": "timeout"}
        self.assertIsNone(self.report_exit({"a": passed, "b": passed}))
        self.assertIsNone(self.report_exit({"a": failed, "b": slow}), "the issue reports these, the run stays green")
        for name, results in (("no result", {"a": passed}), ("not run", {"a": passed, "b": {"status": "not-run"}})):
            with self.subTest(name):
                self.assertEqual("1 scenarios did not run: b", self.report_exit(results))

    def test_only_the_report_job_may_write_and_only_issues(self):
        text = (REPO / ".github/workflows/evidence-weekly.yml").read_text()
        parts = re.split(r"\n  (\w+):\n", text.split("\njobs:")[1])
        self.assertEqual(["report"], [job for job, body in zip(parts[1::2], parts[2::2]) if ": write" in body])
        self.assertIn("      contents: read\n      issues: write\n", text)
        self.assertNotIn("secrets.", text)


if __name__ == "__main__":
    unittest.main()
