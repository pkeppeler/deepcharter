"""tools/tool_tests.py, the pre-push hook's parallel runner of the Python tool tests (#2454): planted failures, a hang, a killed
worker and a stopped run each go red and name what did it, and two runs share the machine's slots."""
import fcntl
import os
import shutil
import signal
import subprocess
import sys
import tempfile
import textwrap
import time
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent

PASS = """
    import unittest
    class T(unittest.TestCase):
        def test_ok(self):
            pass
"""
# A test that starts a child, says it has, and never ends.
HANG = """
    import subprocess, time, unittest
    class T(unittest.TestCase):
        def test_hangs(self):
            child = subprocess.Popen(["sleep", "60"])
            with open({pid!r}, "w") as out:
                out.write(str(child.pid))
            time.sleep(60)
"""


def alive(pid: int) -> bool:
    """False once the process is gone, or dead and not yet reaped."""
    state = subprocess.run(["ps", "-o", "stat=", "-p", str(pid)], capture_output=True, text=True).stdout.strip()
    return bool(state) and not state.startswith("Z")


class ToolTestsRunner(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp, ignore_errors=True)
        self.tools = self.tmp / "tools"
        (self.tools / "tests").mkdir(parents=True)
        for name in ("tool_tests.py", "tool_test_reads.py", "ci_tool_parts.py"):
            shutil.copy(TOOLS / name, self.tools / name)
        (self.tools / "tests/ci-tool-test-weights.txt").write_text("")
        self.env = {**os.environ, "DEEPCHARTER_TOOL_TEST_SLOT_DIR": str(self.tmp / "slots"), "DEEPCHARTER_TOOL_TEST_JOBS": "2"}
        self.env.pop("DEEPCHARTER_TOOL_TEST_SECONDS", None)

    def plant(self, name: str, code: str) -> None:
        (self.tools / "tests" / f"{name}.py").write_text(textwrap.dedent(code))

    def command(self, *args: str) -> list[str]:
        return [sys.executable, "-I", str(self.tools / "tool_tests.py"), *args]

    def run_tests(self, *args: str, **env: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(self.command(*args), env={**self.env, **env}, capture_output=True, text=True, timeout=60)

    def wait_for(self, path: Path) -> str:
        deadline = time.monotonic() + 30
        while not (path.is_file() and path.read_text()):
            self.assertLess(time.monotonic(), deadline, f"{path.name} never appeared")
            time.sleep(0.05)
        return path.read_text()

    def test_every_file_passing_is_a_pass(self):
        for name in ("test_a", "test_b", "test_c"):
            self.plant(name, PASS)
        done = self.run_tests()
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("3 files in 2 parts", done.stdout)
        self.assertIn("3 files have no weight in ci-tool-test-weights.txt: each runs, counted as 2 s", done.stdout)

    def test_a_failure_in_each_part_names_its_test_and_file(self):
        for name in ("test_a", "test_b"):
            self.plant(name, f"""
                import unittest
                class T(unittest.TestCase):
                    def test_planted(self):
                        for i in range(200):
                            print("line of {name}", flush=True)
                        self.fail("planted in {name}")
            """)
        done = self.run_tests()
        self.assertEqual(1, done.returncode)
        self.assertIn("FAIL tools/tests/test_a.py: test_a.T.test_planted", done.stdout)
        self.assertIn("FAIL tools/tests/test_b.py: test_b.T.test_planted", done.stdout)
        # Each worker's output is one block: the lines of one are not between the lines of the other.
        owners = [line.split()[-1] for line in done.stdout.splitlines() if line.startswith("line of ")]
        self.assertEqual(400, len(owners))
        self.assertEqual(1, sum(a != b for a, b in zip(owners, owners[1:])))

    def test_a_failed_subtest_names_its_file(self):
        self.plant("test_a", """
            import unittest
            class T(unittest.TestCase):
                def test_each(self):
                    with self.subTest(how=1):
                        self.fail("planted")
        """)
        done = self.run_tests()
        self.assertEqual(1, done.returncode)
        self.assertIn("FAIL tools/tests/test_a.py: test_a.T.test_each (how=1)", done.stdout)

    def test_a_file_that_does_not_parse_is_named_and_the_others_run(self):
        self.plant("test_a", "def (\n")
        self.plant("test_b", PASS.replace("pass\n", "self.fail('ran')\n"))
        done = self.run_tests(DEEPCHARTER_TOOL_TEST_JOBS="1")
        self.assertEqual(1, done.returncode)
        self.assertIn("FAIL tools/tests/test_a.py: cannot be imported: SyntaxError", done.stdout)
        self.assertIn("FAIL tools/tests/test_b.py: test_b.T.test_ok", done.stdout)

    def test_slots_held_elsewhere_past_the_wait_fail_the_run(self):
        self.plant("test_a", PASS)
        (self.tmp / "slots").mkdir()
        with open(self.tmp / "slots/slot-0", "w") as held:
            fcntl.flock(held, fcntl.LOCK_EX)
            done = self.run_tests(DEEPCHARTER_TOOL_TEST_JOBS="1", DEEPCHARTER_TOOL_TEST_SLOT_WAIT="1")
        self.assertEqual(1, done.returncode)
        self.assertIn("waiting for a free test slot", done.stdout)
        self.assertIn("no test slot free for 1 s", done.stdout)
        self.assertIn("not run: tools/tests/test_a.py", done.stdout)

    def test_a_slot_lock_that_cannot_be_opened_fails_and_names_it(self):
        self.plant("test_a", PASS)
        (self.tmp / "slots/slot-0").mkdir(parents=True)
        done = self.run_tests()
        self.assertEqual(1, done.returncode)
        self.assertIn(f"cannot open the slot lock {self.tmp / 'slots/slot-0'}", done.stderr)

    def test_a_change_that_would_leave_out_every_test_runs_them_all(self):
        self.plant("test_a", PASS)
        changed = self.tmp / "changed"
        changed.write_text("docs/a.md\n")
        done = self.run_tests("--changed", str(changed))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ok part 1/1: 1 tests of 1 files", done.stdout)

    def test_a_failed_import_and_a_failed_set_up_name_their_file(self):
        self.plant("test_a", "import no_such_module\n")
        self.plant("test_b", """
            import unittest
            class T(unittest.TestCase):
                @classmethod
                def setUpClass(cls):
                    raise RuntimeError("planted")
                def test_ok(self):
                    pass
        """)
        done = self.run_tests()
        self.assertEqual(1, done.returncode)
        self.assertIn("FAIL tools/tests/test_a.py:", done.stdout)
        self.assertIn("FAIL tools/tests/test_b.py: setUpClass (test_b.T)", done.stdout)

    def test_a_file_with_no_test_fails(self):
        self.plant("test_a", PASS)
        self.plant("test_b", "import unittest\n")
        done = self.run_tests()
        self.assertEqual(1, done.returncode)
        self.assertIn("FAIL tools/tests/test_b.py: no test in it", done.stdout)

    def test_no_test_file_at_all_fails(self):
        done = self.run_tests()
        self.assertEqual(1, done.returncode)
        self.assertIn("nothing was checked", done.stdout)

    def test_a_worker_that_is_killed_or_leaves_early_fails_and_says_where_it_was(self):
        for how, said in (("os.kill(os.getpid(), 9)", "was killed by signal 9"), ("os._exit(0)", "exited 0")):
            with self.subTest(how):
                self.plant("test_a", f"""
                    import os, unittest
                    class T(unittest.TestCase):
                        def test_goes(self):
                            {how}
                """)
                done = self.run_tests()
                self.assertEqual(1, done.returncode)
                self.assertIn(f"the worker {said} before it finished; it was on test_a.T.test_goes (tools/tests/test_a.py)", done.stdout)

    def test_a_hung_test_is_stopped_with_what_it_started(self):
        self.plant("test_a", HANG.format(pid=str(self.tmp / "pid")))
        done = self.run_tests(DEEPCHARTER_TOOL_TEST_SECONDS="5")
        self.assertEqual(1, done.returncode)
        self.assertIn("still running after 5 s, stopped; it was on test_a.T.test_hangs (tools/tests/test_a.py)", done.stdout)
        self.assertFalse(alive(int(self.wait_for(self.tmp / "pid"))))

    def test_each_stop_signal_ends_every_worker_and_keeps_the_status(self):
        for name in ("test_a", "test_b"):
            self.plant(name, HANG.format(pid=str(self.tmp / f"{name}.pid")))
        for how in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP, signal.SIGQUIT):
            with self.subTest(how.name):
                for stale in self.tmp.glob("*.pid"):
                    stale.unlink()
                runner = subprocess.Popen(self.command(), env=self.env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                self.addCleanup(runner.kill)
                children = [int(self.wait_for(self.tmp / f"{name}.pid")) for name in ("test_a", "test_b")]
                runner.send_signal(how)
                self.assertEqual(128 + how, runner.wait(timeout=30))
                time.sleep(0.2)
                self.assertEqual([False, False], [alive(pid) for pid in children])

    def test_two_runs_together_stay_within_the_slots(self):
        seen = self.tmp / "seen"
        for name in ("test_a", "test_b", "test_c", "test_d"):
            self.plant(name, f"""
                import time, unittest
                def mark(text):
                    with open({str(seen)!r}, "a") as out:
                        out.write(text + "\\n")
                class T(unittest.TestCase):
                    def test_one(self):
                        mark("in")
                        time.sleep(0.4)
                        mark("out")
            """)
        both = [subprocess.Popen(self.command(), env=self.env, stdout=subprocess.DEVNULL) for _ in range(2)]
        self.assertEqual([0, 0], [run.wait(timeout=60) for run in both])
        active = most = 0
        for line in seen.read_text().split():
            active += 1 if line == "in" else -1
            most = max(most, active)
        self.assertLessEqual(most, 2)
        self.assertEqual(16, len(seen.read_text().split()))

    def test_a_change_of_prose_leaves_out_only_what_cannot_read_it(self):
        self.plant("test_reads", """
            import unittest
            PAGE = "docs/a.md"
            class T(unittest.TestCase):
                def test_ran(self):
                    self.fail("planted: the change reaches this one")
        """)
        self.plant("test_apart", """
            import unittest
            class T(unittest.TestCase):
                def test_ran(self):
                    self.fail("planted: left out")
        """)
        changed = self.tmp / "changed"
        changed.write_text("docs/a.md\n")
        done = self.run_tests("--changed", str(changed))
        self.assertEqual(1, done.returncode)
        self.assertIn("left out 1 files", done.stdout)
        self.assertIn("FAIL tools/tests/test_reads.py", done.stdout)
        self.assertNotIn("FAIL tools/tests/test_apart.py", done.stdout)
        for paths in ("docs/a.md\ntools/x.py\n", ""):
            with self.subTest(paths=paths):
                changed.write_text(paths)
                self.assertIn("FAIL tools/tests/test_apart.py", self.run_tests("--changed", str(changed)).stdout)


if __name__ == "__main__":
    unittest.main()
