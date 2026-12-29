"""tools/ci_stalled.py: which jobs get a second try (#2670, #2697, ADR 0303). The client logs here are cut from real ones: shard 58 of
run 52107058225 (stalled), shard 12 of run 52098491514's second attempt (stalled) and shard 28 of its first (a failed test). The server
log is job 161380085069, `build-shard 14` of run 52187413220 (stalled), in fixtures/ci-stalled; the failed test's line put into it is
from job 161095109964."""
import contextlib
import io
import os
import re
import sys
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest import mock

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))
import ci_await  # noqa: E402
import ci_shards  # noqa: E402
import ci_stalled  # noqa: E402

ACTION = (REPO / ".github/actions/client-gametest/action.yml").read_text()
WORKFLOW = (REPO / ".github/workflows/client-tests.yml").read_text()
CI = (REPO / ".github/workflows/ci.yml").read_text()
SERVER_LOG = (REPO / "tools/tests/fixtures/ci-stalled/build-shard-14.log").read_text(encoding="utf-8")
SERVER_TEST_FAILED = ("2026-12-27T23:35:02.6426757Z [23:35:02] [Server thread/ERROR] (Minecraft) deepcharter-test:move_parts_test_a_prospectors_parts_"
                      "move_up_to_abadger_where_atier_four_works_in_full failed at 11266023, 4, 2833383! moving the parts should work, was refused")
LIMIT = 90
# The step's script, which the runner echoes into the log before it runs it.
ECHO = '2026-12-27T12:37:48.7524821Z \x1b[36;1mecho "Setup before this step took ${setup_seconds} s; the run has"\x1b[0m'
CRASH = "2026-12-27T12:39:50.2685707Z [12:39:50] [Render thread/ERROR] (FabricLoader) Minecraft has crashed!"
# The first sign of the failed test in shard 28's log; the game crashed 47 ms later there, and need not have.
TEST_FAILED = "2026-12-27T12:39:49.2212135Z [12:39:49] [Test thread/ERROR] (fabric-client-gametest-api-v1) Client gametests failed with an exception"
END = "2026-12-27T12:40:10.2000000Z Cleaning up orphan processes"
TASK_FAILED = "2026-12-27T12:39:51.7804277Z > Task :runClientGameTest FAILED"


def log(set_up=143, extra=(), last="12:39:54", ended=True, after=(END,)):
    lines = [
        "\ufeff2026-12-27T12:35:22.0000000Z Current runner version",
        ECHO,
        f"2026-12-27T12:37:48.7775534Z Setup before this step took {set_up} s; the run has {270 - set_up} s of its 270-second job deadline left.",
        "2026-12-27T12:37:52.0000000Z > Task :runClientGameTest",
        "2026-12-27T12:38:18.7542618Z [12:38:18] [Test thread/INFO] (ClientTestLog) CLIENT-GAMETEST START PlainReadoutClearsChatClientTest",
        f"2026-12-27T{last}.0943411Z [{last}] [Server thread/INFO] (Minecraft) System chat: Set the weather to clear",
        *extra,
    ]
    if ended:
        lines += [f"2026-12-27T12:39:55.5362079Z ##[error]Client GameTests out of time: {set_up} s of setup before the step left {270 - set_up} s",
                  "2026-12-27T12:40:07.9608095Z ##[error]Process completed with exit code 1."]
    return "\n".join([*lines, *after])


def job(number=58, conclusion="failure", seconds=289, steps=(("Set up job", "success"),), status="completed"):
    return {"name": f"client-gametest-shard {number}", "id": 1000 + number, "status": status, "conclusion": conclusion,
            "started_at": "2026-12-27T12:35:00Z", "completed_at": f"2026-12-27T12:{35 + seconds // 60}:{seconds % 60:02}Z",
            "steps": [{"name": name, "conclusion": result} for name, result in steps]}


class JudgeTest(unittest.TestCase):
    def judged(self, want, why, text, **kwargs):
        verdict, reason = ci_stalled.judge(ci_stalled.CLIENT, job(**kwargs), text, LIMIT)
        self.assertEqual(want, verdict, reason)
        self.assertIn(why, reason)

    def test_a_long_set_up_that_ran_out_of_time_is_stalled(self):
        self.judged(True, "set-up took 143 s", log(143))
        self.judged(True, "set-up took 90 s", log(90))

    def test_a_shard_too_heavy_after_a_usual_set_up_is_red(self):
        self.judged(False, "after a usual set-up of 49 s", log(49))
        self.judged(False, "after a usual set-up of 89 s", log(89))

    def test_a_failed_test_or_a_crash_is_red_however_long_the_set_up(self):
        for line in (TEST_FAILED, CRASH, TASK_FAILED,
                     "2026-12-27T12:39:51.0Z [12:39:51] [Server thread/ERROR] (Minecraft) Encountered an unexpected exception",
                     "2026-12-27T12:39:51.0Z [12:39:51] [Server thread/ERROR] (Minecraft) Exception stopping the server",
                     "2026-12-27T12:39:51.0Z [12:39:51] [Test thread/FATAL] (fabric-client-gametest-api-v1) anything", "2026-12-27T12:39:51.0Z ---- Minecraft Crash Report ----",
                     "2026-12-27T12:39:51.0Z # A fatal error has been detected by the Java Runtime Environment:",
                     "2026-12-27T12:39:51.0Z [12:39:51] [Watchdog/ERROR] (ClientTestWatchdog) CLIENT-GAMETEST TIMEOUT XClientTest ran longer than 180 s",
                     "2026-12-27T12:39:51.0Z java.lang.OutOfMemoryError: Java heap space", "2026-12-27T12:39:57.0Z BUILD FAILED in 56s"):
            with self.subTest(line):
                self.judged(False, "a test failed or the game crashed", log(143, [line]))
                self.judged(False, "a test failed or the game crashed", log(143, [line], ended=False))

    def test_a_hang_is_red(self):
        self.judged(False, "a hang", log(49 + 94, last="12:38:55"))
        self.judged(False, "after a usual set-up", log(49, last="12:38:55"))

    def test_a_line_written_after_the_deadline_does_not_hide_a_hang(self):
        late = "2026-12-27T12:40:01.0000000Z [12:40:01] [Render thread/INFO] (Minecraft) Stopping!"
        self.judged(False, "a hang", log(143, last="12:38:55", after=(late, END)))

    def test_a_game_that_never_wrote_a_line_is_a_hang(self):
        silent = [line for line in log().splitlines() if not ci_stalled.CLIENT.alive.search(line)]
        self.judged(False, "wrote nothing for 127 s", "\n".join(silent))

    def test_a_log_cut_short_is_red(self):
        self.judged(False, "cut short", log(143, after=()))
        self.judged(False, "cut short", "2026-12-27T12:35:31.0Z Getting action download info", seconds=294)

    def test_another_end_than_the_deadline_is_red(self):
        self.judged(False, "did not run out of time", log(143, ended=False))

    def test_a_job_that_never_began_its_tests(self):
        early = "2026-12-27T12:35:31.0Z Getting action download info\n" + END
        self.judged(True, "could not set up its job", early, seconds=20, steps=(("Set up job", "failure"),))
        self.judged(True, "300 s without reaching its tests", early, seconds=300, conclusion="cancelled")
        self.judged(True, "could not be downloaded", early + "\n2026-12-27T12:35:51.0Z ##[error]Failed to download archive 'https://x' after 3 attempts.", seconds=60)
        # Our own downloads say so when they give up (tools/ci-gradle-actions.sh, the merge-main step).
        self.judged(True, "could not be downloaded", early + "\n2026-12-27T12:35:51.0Z ##[error]Network failure: could not fetch gradle/actions", seconds=60)
        self.judged(False, "failed after 40 s", early + '\n2026-12-27T12:35:31.0Z \x1b[36;1m  echo "::error::Network failure: x"\x1b[0m', seconds=40)
        # A set-up step that failed fast (a merge conflict, a broken cache) fails again.
        self.judged(False, "failed after 40 s", early, seconds=40)

    CHECKOUT_STEP = "Run actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1"

    def test_a_job_whose_second_checkout_failed_is_stalled_however_fast(self):
        early = "2026-12-27T12:35:45.0Z ##[error]fatal: could not fetch 8a12 from promisor remote\n" + END
        both = (("Set up job", "success"), (self.CHECKOUT_STEP, "success"), (self.CHECKOUT_STEP, "failure"))
        self.judged(True, "a checkout failed twice", early, seconds=50, steps=both)
        # The first try has `continue-on-error`, so the run's listing shows it as a success: a failed one is the second.
        self.judged(False, "failed after 50 s", early, seconds=50, steps=(("Set up job", "success"), (self.CHECKOUT_STEP, "success"),
                                                                         (self.CHECKOUT_STEP, "skipped")))
        self.judged(False, "a test failed or the game crashed", early + "\n" + CRASH, seconds=50, steps=both)

    def test_every_network_failure_of_our_own_fetches_is_a_stall_and_a_wrong_pin_is_none(self):
        printed = []
        for path in ("tools/ci-gradle-actions.sh", "tools/ci-merge-main.sh", ".github/workflows/ci.yml", ".github/workflows/client-tests.yml"):
            printed += re.findall(r'echo "::error::([^"]*)"', (REPO / path).read_text())
        network = [message for message in printed if "etwork failure" in message]
        self.assertGreaterEqual(len(network), 5, "the scan is wrong")
        for message in network:
            with self.subTest(message):
                self.assertRegex(f"2026-12-27T12:35:31.0Z ##[error]{message}", ci_stalled.NO_DOWNLOAD)
        fetching = [message for message in printed if re.search(r"could not (fetch|read tools)|fetch \S+ .*failed", message)]
        self.assertEqual([], [message for message in fetching if message not in network], "a fetch that gave up does not say it is the network")
        pin = next(message for message in printed if message.startswith("MERGE_MAIN_PIN"))
        self.assertNotRegex(f"2026-12-27T12:35:31.0Z ##[error]{pin}", ci_stalled.NO_DOWNLOAD)

    def test_a_log_that_shows_nothing_or_contradicts_itself_is_red(self):
        self.judged(False, "its log is empty", " \n", seconds=300)
        self.judged(False, "does not say how long", "\n".join(line for line in log().splitlines() if "Z Setup" not in line), seconds=300)

    def test_the_rule_reads_what_the_client_action_prints(self):
        echoed = re.search(r'echo "(Setup before this step took .*)"', ACTION)[1]
        line = "2026-12-27T12:37:48.7Z " + re.sub(r"\$\{\w+\}", "7", echoed)
        self.assertRegex(line, ci_stalled.CLIENT.began)
        stopped = re.search(r'stop_gradle "(Client GameTests out of time: .*)"', ACTION)[1]
        self.assertIn('echo "::error::$1"', ACTION)
        self.assertRegex("2026-12-27T12:37:48.7Z ##[error]" + re.sub(r"\$\{\w+\}", "7", stopped), ci_stalled.CLIENT.out_of_time)
        self.assertIsNone(ci_stalled.CLIENT.began.search(ECHO), "the echoed script is no measurement")
        java = REPO / "src/gametest/java/io/github/pkeppeler/deepcharter/test"
        self.assertIn('"CLIENT-GAMETEST START {}"', (java / "ClientTestLog.java").read_text())
        self.assertIn('"CLIENT-GAMETEST TIMEOUT "', (java / "support/ClientTestWatchdog.java").read_text())

# Lines of `build-style` and `tool-tests-gates 17` in run 52200993276, whose set-up a planted sleep held up for 200 s. Both still ended in
# time there, so the end is the one GitHub writes when they do not, as in SERVER_LOG.
HELD_UP = {
    "build-style": """2026-12-28T01:18:29.1624116Z ##[group]Run sleep 200
2026-12-28T01:21:52.3885321Z ##[group]Run gradle/actions/setup-gradle@8da46b539cd8fe6ab27ca75128919a18d757604c
2026-12-28T01:21:57.4655347Z ##[group]Run tools/ci-gradle-resolve.sh checkstyleGametest spotlessCheck -x compileJava -x compileClientJava
2026-12-28T01:22:16.7086037Z > Task :processClientResources NO-SOURCE
2026-12-28T01:22:38.3048281Z > Task :spotlessCheck
2026-12-28T01:22:47.2047272Z > Task :checkstyleGametest
""",
    "tool-tests-gates 20": """2026-12-28T01:18:30.7049278Z ##[group]Run sleep 200
2026-12-28T01:22:00.1445460Z ##[group]Run gradle/actions/setup-gradle@8da46b539cd8fe6ab27ca75128919a18d757604c
2026-12-28T01:22:05.8744795Z ##[group]Run case $PART in
2026-12-28T01:22:21.5437167Z > Task :help
2026-12-28T01:22:21.6496050Z BUILD SUCCESSFUL in 15s
2026-12-28T01:22:23.7163171Z gate_checks: 39 fixture trees from 1 checks, one Gradle run
""",
}


def server_job(name="build-shard 14", conclusion="cancelled", started="23:30:06", completed="23:35:21", number=14):
    return {"name": name, "id": 1000 + number, "status": "completed", "conclusion": conclusion, "started_at": f"2026-12-27T{started}Z",
            "completed_at": f"2026-12-27T{completed}Z", "steps": [{"name": "Set up job", "conclusion": "success"}]}


def without(pattern):
    """The real log less the lines that match."""
    return "\n".join(line for line in SERVER_LOG.splitlines() if not re.search(pattern, line))


def with_line(line):
    """The real log with one more line, right before the cancellation."""
    return SERVER_LOG.replace("2026-12-27T23:35:19.2800053Z ##[error]", f"{line}\n2026-12-27T23:35:19.2800053Z ##[error]")


# How GitHub ends the log of a job that it cancels.
CANCELLED = "2026-12-28T01:23:32.0000000Z ##[error]The operation was canceled.\n2026-12-28T01:23:32.5000000Z Cleaning up orphan processes\n"


class JudgeCiJobTest(unittest.TestCase):
    """The jobs of ci.yml, which GitHub cancels at their limit: the real log, and what one change of it makes of the verdict."""

    def judged(self, want, why, text=SERVER_LOG, kind=ci_stalled.GRADLE, **kwargs):
        verdict, reason = ci_stalled.judge(kind, server_job(**kwargs), text, LIMIT)
        self.assertEqual(want, verdict, reason)
        self.assertIn(why, reason)

    def test_the_real_shard_is_stalled(self):
        self.judged(True, "set-up took 202 s, and it ran out of time")

    def test_a_failed_test_a_crash_or_a_failed_check_is_red(self):
        for line in (SERVER_TEST_FAILED, "2026-12-27T23:35:03.0Z [23:35:03] [Server thread/ERROR] (Minecraft) Encountered an unexpected exception",
                     "2026-12-27T23:35:03.0Z ---- Minecraft Crash Report ----", "2026-12-27T23:35:03.0Z > Task :runGameTest FAILED",
                     "2026-12-27T23:35:03.0Z > Task :checkstyleGametest FAILED", "2026-12-27T23:35:03.0Z BUILD FAILED in 2m 3s",
                     "2026-12-27T23:35:03.0Z FAIL: test_every_case (server_shard_gate_check.ServerShardTest.test_every_case)"):
            with self.subTest(line):
                self.judged(False, "a test failed or the game crashed", with_line(line))

    def test_errors_a_green_run_logs_too_are_no_failure(self):
        self.assertIn("/ERROR] (Minecraft) Failed to load properties", SERVER_LOG)
        self.assertIn("(Minecraft) Failed to deliver packet", SERVER_LOG)

    def test_a_shard_too_heavy_after_a_usual_set_up_is_red(self):
        # The same end, of a job that began 180 s later in its set-up and ran on to the limit.
        late = SERVER_LOG.replace("T23:35:1", "T23:38:1")
        self.judged(False, "after a usual set-up of 22 s", late, started="23:33:06", completed="23:38:21")

    def test_a_hang_is_red_and_the_silent_gate_checks_get_longer(self):
        silent = without(r"T23:3(4|5):\d\d\.\d+Z \[")
        # 81, 141 and 201 s. A green shard was silent for 55.5 s, and tool-tests-gates 18 for 133.
        self.judged(True, "ran out of time", silent)
        longer, longest = (silent.replace("T23:35:19", f"T23:{minute}:19") for minute in (36, 37))
        self.judged(False, "wrote nothing for 141 s before the time ran out: a hang", longer)
        self.judged(True, "ran out of time", longer, kind=ci_stalled.GATES)
        self.judged(False, "a hang", longest, kind=ci_stalled.GATES)

    def test_a_job_cancelled_before_its_limit_is_red(self):
        self.judged(False, "cancelled after 253 s, before its time limit", started="23:31:06")

    def test_a_step_that_was_cancelled_earlier_does_not_stand_for_the_jobs_end(self):
        # A checkout ended by its own time limit writes the same line a minute in; the job's end is the last one.
        first = "2026-12-27T23:31:10.0000000Z ##[error]The operation was canceled."
        began = "2026-12-27T23:33:04.1279589Z"
        self.assertIn(began, SERVER_LOG)
        self.judged(True, "set-up took 202 s, and it ran out of time", SERVER_LOG.replace(began, f"{first}\n{began}", 1))

    def test_a_log_cut_short_or_without_the_cancellation_is_red(self):
        self.judged(False, "cut short", without("Cleaning up orphan"))
        self.judged(False, "did not run out of time", without("The operation was canceled"))
        self.judged(False, "its log is empty", "")

    def test_a_job_cancelled_inside_its_set_up_is_stalled(self):
        set_up = SERVER_LOG[: SERVER_LOG.index("2026-12-27T23:33:04.1279589Z")] + SERVER_LOG[SERVER_LOG.index("2026-12-27T23:35:19.2800053Z"):]
        self.judged(True, "315 s without reaching its tests", set_up)
        self.judged(False, "failed after 40 s, which is no stall", set_up, conclusion="failure", completed="23:30:46")
        self.judged(False, "does not say how long", without("Z ##\\[group\\]Run args="))

    def test_the_rule_knows_the_step_that_does_the_work_in_every_job_that_takes_the_compile_output(self):
        blocks = dict(re.findall(r"^  ([\w-]+):\n(.*?)(?=^  \S|\Z)", CI.split("\njobs:\n", 1)[1], re.M | re.S))
        covered = {key: block for key, block in blocks.items() if "uses: ./.github/actions/download-compiled" in block}
        names = [re.search(r"^    name: ([\w-]+)", block, re.M)[1] for block in covered.values()]
        suite = ci_stalled.SUITES["ci"]
        self.assertEqual(sorted(suite.kinds), sorted(names), "a job that takes the compile output has no second try, or one that does not has")
        for key, block in covered.items():
            with self.subTest(key):
                # Everything up to setup-gradle is set-up; the next step is the work, and its log group starts with its script's first line.
                step = re.split(r"^      - ", block.split("uses: ./.ci-actions/gradle/setup-gradle\n", 1)[1], flags=re.M)[1]
                script = re.search(r"^(?: {8})?run: (?:\|\n\s+)?(.*)$", step, re.M)[1]
                self.assertRegex(f"2026-12-27T23:33:27.5Z ##[group]Run {script}", ci_stalled.GRADLE.began)
                before = block.split("uses: ./.ci-actions/gradle/setup-gradle\n", 1)[0]
                self.assertNotRegex(before, r"run: tools/ci-gradle-resolve")
        parts = re.search(r"^        part: \[([\d, ]+)\]$", blocks["tool-gates"], re.M)[1].split(", ")
        self.assertEqual({"build-checks", "compile-checks-gametest", "build-style", "build-health", *(f"tool-tests-gates {part}" for part in parts)}, set(suite.single))

    def test_a_checks_job_and_a_gate_check_are_judged_by_what_their_own_logs_say(self):
        kinds = ci_stalled.SUITES["ci"].kinds
        for name, lines in HELD_UP.items():
            kind = kinds[ci_stalled.split(name)[0]]
            failed = {"build-style": "2026-12-28T01:23:30.0Z > Task :checkstyleGametest FAILED\n",
                      "tool-tests-gates 20": "2026-12-28T01:23:30.0Z FAIL: test_cases (client_filter_gate_check.ClientFilterTest.test_cases)\n"}[name]
            for text, started, want, why in (
                    (lines + CANCELLED, "01:18:18", True, "ran out of time with no test failed"),
                    (lines + failed + CANCELLED, "01:18:18", False, "a test failed"),
                    (lines + CANCELLED.replace("01:23:3", "01:26:3"), "01:21:20", False, "after a usual set-up"),
                    (lines + CANCELLED.replace("01:23:3", "01:25:3"), "01:18:18", False, "a hang")):
                with self.subTest(name, why=why):
                    held_up = {**server_job(name), "started_at": f"2026-12-28T{started}Z", "completed_at": "2026-12-28T01:26:33Z"}
                    verdict, reason = ci_stalled.judge(kind, held_up, text, LIMIT)
                    self.assertEqual(want, verdict, reason)
                    self.assertIn(why, reason)

    def test_the_checked_gametest_compile_may_be_silent_for_longer(self):
        # 120 s of silence before the cancellation: over the usual limit, under this job's.
        text = """2026-12-28T01:21:00.0000000Z ##[group]Run tools/ci-gradle-resolve.sh gametestClasses -x compileJava -x compileClientJava
2026-12-28T01:21:32.0000000Z > Task :classes UP-TO-DATE
""" + CANCELLED
        held_up = {**server_job("compile-checks-gametest"), "started_at": "2026-12-28T01:18:18Z", "completed_at": "2026-12-28T01:23:33Z"}
        kinds = ci_stalled.SUITES["ci"].kinds
        verdict, reason = ci_stalled.judge(kinds["compile-checks-gametest"], held_up, text, LIMIT)
        self.assertTrue(verdict, reason)
        verdict, reason = ci_stalled.judge(kinds["build-checks"], held_up, text, LIMIT)
        self.assertFalse(verdict, reason)
        self.assertIn("a hang", reason)

    def test_the_limit_is_the_jobs_own(self):
        self.assertEqual({str(int(ci_stalled.JOB_LIMIT_SECONDS / 60))}, set(re.findall(r"(?m)^    timeout-minutes: (\d+)", CI)))


NOTHING = {"build-shard": "", "build-checks": "", "compile-checks-gametest": "", "build-style": "", "build-health": "", "tool-tests-gates": "", "stalled": ""}


class SecondTryTest(unittest.TestCase):
    def run_tool(self, jobs, logs, count=None, listings=(), suite="client", second=()):
        """The tool over a fake run: its exit status, what it printed and its two outputs. `listings` come before `jobs`."""
        pages = [*listings, jobs]

        def fetch(path):
            self.assertEqual(ci_await.JOBS_PATH, path)
            page = pages.pop(0) if len(pages) > 1 else pages[0]
            if isinstance(page, Exception):
                raise page
            return {"jobs": page, "total_count": len(page)}

        def log_of(job_id):
            found = logs[job_id - 1000]  # a second try's id is 1000 above its first's
            if isinstance(found, Exception):
                raise found
            return found

        with tempfile.TemporaryDirectory() as tmp:
            output = Path(tmp) / "output"
            output.touch()
            printed = io.StringIO()
            with mock.patch.dict(os.environ, {"GITHUB_OUTPUT": str(output)}), contextlib.redirect_stdout(printed):
                status = ci_stalled.main([suite, str(count or len(jobs)), *second], fetch, log_of, lambda _: None)
            written = dict(line.split("=", 1) for line in output.read_text().splitlines())
        return status, printed.getvalue(), written

    def test_only_the_stalled_shards_run_again(self):
        jobs = [job(1, "success"), job(2), job(3, "success"), job(4)]
        status, printed, outputs = self.run_tool(jobs, {2: log(), 4: log(103)})
        self.assertEqual((0, {"client-gametest-shard": "[2, 4]", "stalled": "client-gametest-shard 2, client-gametest-shard 4"}), (status, outputs))
        self.assertIn("::notice title=stalled jobs::client-gametest-shard 2, client-gametest-shard 4 ", printed)

    def test_one_real_failure_beside_a_stall_leaves_the_run_red_at_once(self):
        status, printed, outputs = self.run_tool([job(1), job(2)], {1: log(), 2: log(143, [CRASH])})
        self.assertEqual((0, {"client-gametest-shard": "", "stalled": ""}), (status, outputs))
        self.assertIn("client-gametest-shard 2: RED, a test failed", printed)

    def test_more_stalls_than_one_wave_run_no_second_try(self):
        most = int(ci_shards.budgets()["client-again-shards"])
        for number, want in ((most, True), (most + 1, False)):
            jobs = [job(n) for n in range(1, number + 1)]
            _, _, outputs = self.run_tool(jobs, {n: log() for n in range(1, number + 1)})
            self.assertEqual(want, outputs["client-gametest-shard"] != "")

    def test_a_log_that_cannot_be_read_is_red(self):
        status, printed, outputs = self.run_tool([job(1)], {1: ci_await.Transient("HTTP 404")})
        self.assertEqual((0, ""), (status, outputs["client-gametest-shard"]))
        self.assertIn("RED, its log could not be read", printed)

    def test_a_listing_that_lags_is_asked_again_and_a_missing_shard_fails(self):
        late = [job(1, None, status="in_progress")]
        _, _, outputs = self.run_tool([job(1)], {1: log()}, listings=(ci_await.Transient("HTTP 502"), late))
        self.assertEqual("[1]", outputs["client-gametest-shard"])
        status, printed, outputs = self.run_tool([job(1)], {1: log()}, count=2)
        self.assertEqual((1, {}), (status, outputs))
        self.assertIn("::error::Could not read the jobs", printed)

    def run_ci(self, failed, logs):
        """The tool over a run of ci.yml with two shards, whose jobs of `failed` were cancelled with the log `logs` has for them."""
        names = ["build-shard 1", "build-shard 2", *ci_stalled.SUITES["ci"].single]
        jobs = [server_job(name, "cancelled" if name in failed else "success", number=n) for n, name in enumerate(names)]
        other = {**server_job("tool-tests-part 1", "failure"), "id": 999}
        return self.run_tool([*jobs, other], {names.index(name): text for name, text in logs.items()}, count=2, suite="ci")

    def test_each_kind_of_job_of_ci_gets_its_own_second_try(self):
        stalled = ("build-shard 2", "build-style", "tool-tests-gates 20")
        status, printed, outputs = self.run_ci(stalled, dict.fromkeys(stalled, SERVER_LOG))
        self.assertEqual((0, {**NOTHING, "build-shard": "[2]", "build-style": "true", "tool-tests-gates": "[20]",
                              "stalled": "build-shard 2, build-style, tool-tests-gates 20"}), (status, outputs), printed)

    def test_a_skipped_compile_check_does_not_cost_a_stalled_shard_its_second_try(self):
        # A push with no game Java skips the compile job and, with it, compile-checks-gametest, which then has no log to read.
        names = ["build-shard 1", "build-shard 2", *ci_stalled.SUITES["ci"].single]
        results = {"build-shard 2": "cancelled", "compile-checks-gametest": "skipped"}
        jobs = [server_job(name, results.get(name, "success"), number=n) for n, name in enumerate(names)]
        logs = {names.index("build-shard 2"): SERVER_LOG, names.index("compile-checks-gametest"): ci_await.Transient("HTTP 404")}
        status, printed, outputs = self.run_tool(jobs, logs, count=2, suite="ci")
        self.assertEqual((0, {**NOTHING, "build-shard": "[2]", "stalled": "build-shard 2"}), (status, outputs), printed)

    def test_one_failed_check_beside_a_stalled_shard_leaves_the_run_red(self):
        logs = {"build-shard 1": SERVER_LOG, "build-checks": with_line("2026-12-27T23:35:03.0Z > Task :checkColourGate FAILED")}
        status, printed, outputs = self.run_ci(tuple(logs), logs)
        self.assertEqual((0, NOTHING), (status, outputs))
        self.assertIn("build-shard 1: STALLED", printed)
        self.assertIn("No second try: build-checks did not stall", printed)

    def test_a_bad_hour_at_github_gets_no_second_try(self):
        every = ["build-shard 1", "build-shard 2", *ci_stalled.SUITES["ci"].single]
        most = int(ci_shards.budgets()["ci-again-jobs"])
        for count, want in ((most, True), (most + 1, False)):
            _, _, outputs = self.run_ci(every[:count], dict.fromkeys(every[:count], SERVER_LOG))
            self.assertEqual(want, outputs["stalled"] != "")

    def second_tries(self, again_logs, extra=()):
        """A client run whose shards 2 and 4 of four stalled once and ran again, with `again_logs` for the second tries that failed.
        The listing holds both tries under one name, the first ones first and last, and every first log says stalled."""
        jobs = [job(1, "success"), job(2), job(3, "success")]
        later = [{**job(number, "failure" if number in again_logs else "success"), "id": 2000 + number} for number in (2, 4)]
        logs = {2: log(), 4: log(), **{1000 + number: text for number, text in again_logs.items()}, **dict(extra)}
        named = "client-gametest-shard 2, client-gametest-shard 4"
        return self.run_tool([*jobs, *later, job(4)], logs, count=4, second=(named,))

    def test_a_shard_stalled_twice_runs_a_third_time(self):
        status, printed, outputs = self.second_tries({4: log(103)})
        self.assertEqual((0, {"client-gametest-shard": "[4]", "stalled": "client-gametest-shard 4"}), (status, outputs), printed)
        self.assertIn("get one more try", printed)

    def test_a_second_try_that_fails_a_test_hangs_or_is_too_heavy_is_red_at_once(self):
        for text, why in ((log(143, [TEST_FAILED]), "a test failed"), (log(233, last="12:38:55"), "a hang"), (log(49), "after a usual set-up")):
            with self.subTest(why):
                status, printed, outputs = self.second_tries({4: text})
                self.assertEqual((0, {"client-gametest-shard": "", "stalled": ""}), (status, outputs))
                self.assertIn("client-gametest-shard 4: RED, ", printed)
                self.assertIn(why, printed)
                self.assertIn("No third try", printed)
        _, _, outputs = self.second_tries({2: log(143, [CRASH]), 4: log()})
        self.assertEqual("", outputs["client-gametest-shard"], "one real failure beside a second stall")

    def test_a_listing_without_the_second_try_yet_is_asked_again(self):
        first = [job(1), job(2, "success")]
        both = [job(1), job(2, "success"), {**job(1), "id": 2001}]
        skipped = [job(1), job(2, "success"), {**job(1, "skipped"), "id": 2001}]
        for early in (first, skipped):
            status, printed, outputs = self.run_tool(both, {1001: log(143, [CRASH]), 1: log()}, count=2, listings=(early,),
                                                     second=("client-gametest-shard 1",))
            self.assertEqual((0, ""), (status, outputs["client-gametest-shard"]), printed)
            self.assertIn("a test failed", printed, "judged by the second try's log, not the first one's")
        status, printed, _ = self.run_tool(first, {}, second=("client-gametest-shard 1",))
        self.assertEqual(1, status)
        self.assertIn("::error::Could not read the jobs", printed)

    def test_the_second_tries_of_ci_are_told_from_the_first_ones_and_the_skipped_ones(self):
        first = [server_job(name, "success", number=n) for n, name in enumerate(["build-shard 1", "build-shard 2", *ci_stalled.SUITES["ci"].single])]
        first[1] = server_job("build-shard 2", number=1)
        style = next(n for n, each in enumerate(first) if each["name"] == "build-style")
        first[style] = server_job("build-style", number=style)
        skipped = {**server_job("build-checks", "skipped"), "id": 2100}
        later = [{**server_job("build-shard 2", "success"), "id": 2001}, {**server_job("build-style"), "id": 2002}, skipped]
        logs = {1002: SERVER_LOG, 1: SERVER_LOG, style: SERVER_LOG}
        status, printed, outputs = self.run_tool([*first, *later], logs, count=2, suite="ci", second=("build-shard 2, build-style",))
        self.assertEqual((0, {**NOTHING, "build-style": "true", "stalled": "build-style"}), (status, outputs), printed)

    def test_a_name_that_is_no_job_of_the_run_is_refused(self):
        with contextlib.redirect_stderr(io.StringIO()):
            status, _, _ = self.run_tool([job(1)], {}, second=("client-gametest-shard 9",))
        self.assertEqual(2, status)

    def test_the_log_request_keeps_the_token_from_the_storage_host(self):
        seen = []

        def urlopen(request, timeout):
            seen.append((request, timeout))
            raise urllib.error.URLError("down")

        env = {"GITHUB_API_URL": "https://api", "GITHUB_REPOSITORY": "o/r", "GITHUB_TOKEN": "t"}
        with mock.patch.dict(os.environ, env), self.assertRaises(ci_await.Transient):
            ci_stalled.fetch_log(7, urlopen)
        self.assertEqual("https://api/repos/o/r/actions/jobs/7/logs", seen[0][0].full_url)
        self.assertNotIn("Authorization", seen[0][0].headers)
        self.assertEqual("Bearer t", seen[0][0].unredirected_hdrs["Authorization"])

    def test_every_matrix_stays_under_the_most_jobs_github_makes_of_one(self):
        # A run's job listing is read page by page (tools/ci_await.py, #2746), so what bounds a shard count is GitHub: one matrix
        # makes at most 256 jobs. Short of that, a count costs wall time (max-parallel runners at once) and each shard its set-up.
        budget = ci_shards.budgets()
        for workflow, name in ((WORKFLOW, "CLIENT_SHARDS"), (CI, "BUILD_SHARDS")):
            shards = int(re.search(rf"{name}: (\d+)", workflow)[1])
            self.assertLessEqual(shards + budget["spare-shards"], 256, name)
        self.assertLessEqual(budget["client-again-shards"], budget["client-wave-shards"])
        self.assertLessEqual(budget["ci-again-jobs"], budget["server-wave-shards"])


if __name__ == "__main__":
    unittest.main()
