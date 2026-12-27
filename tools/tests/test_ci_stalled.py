"""tools/ci_stalled.py: which client shards get a second try (#2670, ADR 0303). The logs here are cut from real ones: shard 58 of run
52107058225 (stalled), shard 12 of run 52098491514's second attempt (stalled) and shard 28 of its first (a failed test)."""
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
        verdict, reason = ci_stalled.judge(job(**kwargs), text, LIMIT)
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
        silent = [line for line in log().splitlines() if not ci_stalled.GAME_LINE.search(line)]
        self.judged(False, "wrote nothing for 127 s", "\n".join(silent))

    def test_a_log_cut_short_is_red(self):
        self.judged(False, "cut short", log(143, after=()))
        self.judged(False, "cut short", "2026-12-27T12:35:31.0Z Getting action download info", seconds=294)

    def test_another_end_than_the_deadline_is_red(self):
        self.judged(False, "did not end at the client action's deadline", log(143, ended=False))

    def test_a_job_that_never_began_its_tests(self):
        early = "2026-12-27T12:35:31.0Z Getting action download info\n" + END
        self.judged(True, "could not set up its job", early, seconds=20, steps=(("Set up job", "failure"),))
        self.judged(True, "300 s without reaching its tests", early, seconds=300, conclusion="cancelled")
        self.judged(True, "could not be downloaded", early + "\n2026-12-27T12:35:51.0Z ##[error]Failed to download archive 'https://x' after 3 attempts.", seconds=60)
        # A set-up step that failed fast (a merge conflict, a broken cache) fails again.
        self.judged(False, "failed after 40 s", early, seconds=40)

    def test_a_log_that_shows_nothing_or_contradicts_itself_is_red(self):
        self.judged(False, "its log is empty", " \n", seconds=300)
        self.judged(False, "does not say how long", "\n".join(line for line in log().splitlines() if "Z Setup" not in line), seconds=300)

    def test_the_rule_reads_what_the_client_action_prints(self):
        echoed = re.search(r'echo "(Setup before this step took .*)"', ACTION)[1]
        line = "2026-12-27T12:37:48.7Z " + re.sub(r"\$\{\w+\}", "7", echoed)
        self.assertRegex(line, ci_stalled.SET_UP)
        stopped = re.search(r'stop_gradle "(Client GameTests out of time: .*)"', ACTION)[1]
        self.assertIn('echo "::error::$1"', ACTION)
        self.assertRegex("2026-12-27T12:37:48.7Z ##[error]" + re.sub(r"\$\{\w+\}", "7", stopped), ci_stalled.OUT_OF_TIME)
        self.assertIsNone(ci_stalled.SET_UP.search(ECHO), "the echoed script is no measurement")
        java = REPO / "src/gametest/java/io/github/pkeppeler/deepcharter/test"
        self.assertIn('"CLIENT-GAMETEST START {}"', (java / "ClientTestLog.java").read_text())
        self.assertIn('"CLIENT-GAMETEST TIMEOUT "', (java / "support/ClientTestWatchdog.java").read_text())


class SecondTryTest(unittest.TestCase):
    def run_tool(self, jobs, logs, count=None, listings=()):
        """The tool over a fake run: its exit status, what it printed and its two outputs. `listings` come before `jobs`."""
        pages = [*listings, jobs]

        def fetch(path):
            self.assertEqual(ci_await.JOBS_PATH, path)
            page = pages.pop(0) if len(pages) > 1 else pages[0]
            if isinstance(page, Exception):
                raise page
            return {"jobs": page, "total_count": len(page)}

        def log_of(job_id):
            found = logs[job_id - 1000]
            if isinstance(found, Exception):
                raise found
            return found

        with tempfile.TemporaryDirectory() as tmp:
            output = Path(tmp) / "output"
            output.touch()
            printed = io.StringIO()
            with mock.patch.dict(os.environ, {"GITHUB_OUTPUT": str(output)}), contextlib.redirect_stdout(printed):
                status = ci_stalled.main([str(count or len(jobs))], fetch, log_of, lambda _: None)
            written = dict(line.split("=", 1) for line in output.read_text().splitlines())
        return status, printed.getvalue(), written

    def test_only_the_stalled_shards_run_again(self):
        jobs = [job(1, "success"), job(2), job(3, "success"), job(4)]
        status, printed, outputs = self.run_tool(jobs, {2: log(), 4: log(103)})
        self.assertEqual((0, {"again": "[2, 4]", "stalled": "2, 4"}), (status, outputs))
        self.assertIn("::notice title=stalled client shards::2, 4 ", printed)

    def test_one_real_failure_beside_a_stall_leaves_the_run_red_at_once(self):
        status, printed, outputs = self.run_tool([job(1), job(2)], {1: log(), 2: log(143, [CRASH])})
        self.assertEqual((0, {"again": "", "stalled": ""}), (status, outputs))
        self.assertIn("client-gametest-shard 2: RED, a test failed", printed)

    def test_more_stalls_than_one_wave_run_no_second_try(self):
        most = int(ci_shards.budgets()["client-again-shards"])
        for number, want in ((most, True), (most + 1, False)):
            jobs = [job(n) for n in range(1, number + 1)]
            _, _, outputs = self.run_tool(jobs, {n: log() for n in range(1, number + 1)})
            self.assertEqual(want, outputs["again"] != "")

    def test_a_log_that_cannot_be_read_is_red(self):
        status, printed, outputs = self.run_tool([job(1)], {1: ci_await.Transient("HTTP 404")})
        self.assertEqual((0, ""), (status, outputs["again"]))
        self.assertIn("RED, its log could not be read", printed)

    def test_a_listing_that_lags_is_asked_again_and_a_missing_shard_fails(self):
        late = [job(1, None, status="in_progress")]
        _, _, outputs = self.run_tool([job(1)], {1: log()}, listings=(ci_await.Transient("HTTP 502"), late))
        self.assertEqual("[1]", outputs["again"])
        status, printed, outputs = self.run_tool([job(1)], {1: log()}, count=2)
        self.assertEqual((1, {}), (status, outputs))
        self.assertIn("::error::Could not read the client shards", printed)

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

    def test_a_full_run_with_every_second_try_stays_on_the_one_page_of_jobs_the_tools_read(self):
        budget = ci_shards.budgets()
        shards = int(re.search(r"CLIENT_SHARDS: (\d+)", WORKFLOW)[1])
        others = len(re.findall(r"(?m)^  [\w-]+:\n    name: ", WORKFLOW)) - 2
        self.assertEqual(5, others, "changes, compile, its gate, the stalls job and the aggregate")
        self.assertLessEqual(shards + budget["spare-shards"] + others + budget["client-again-shards"], 100)
        self.assertLessEqual(budget["client-again-shards"], budget["client-wave-shards"])


if __name__ == "__main__":
    unittest.main()
