"""tools/tool_test_weights.py: the seconds a tool-test part prints for each file, and the weights file written from them (#2681)."""
import re
import sys
import tempfile
import unittest
from pathlib import Path
from subprocess import run

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))

import ci_tool_parts  # noqa: E402
import tool_test_weights  # noqa: E402

TOOL = REPO / "tools/tool_test_weights.py"


def tool(*args: str) -> tuple[int, str]:
    done = run([sys.executable, "-I", str(TOOL), *args], capture_output=True, text=True, check=False)
    return done.returncode, done.stdout + done.stderr


class ToolTestWeightsTest(unittest.TestCase):
    def test_a_file_counts_its_slowest_run_in_whole_seconds_and_never_zero(self):
        logs = ["2026-12-27T18:58:46.1Z tool-test-seconds: test_a.py 1.2\r\n2026-12-27T18:58:47.1Z tool-test-seconds: b.test.sh 0.0\n",
                "tool-test-seconds: test_a.py 3.1\ntool-test-seconds: test_gone.py 9.0\n"]
        self.assertEqual({"test_a.py": 3, "b.test.sh": 1}, tool_test_weights.measured(logs, ["test_a.py", "b.test.sh"]))

    def test_a_file_no_log_measured_is_refused_and_nothing_is_written(self):
        with tempfile.TemporaryDirectory() as tmp:
            log, out = Path(tmp) / "part.log", Path(tmp) / "weights.txt"
            log.write_text("tool-test-seconds: test_ci_budget.py 1.0\n")
            code, said = tool("write", "--out", str(out), "--run", "1 (abc)", str(log))
            self.assertNotEqual(0, code)
            self.assertIn("no log has the seconds of ", said)
            self.assertFalse(out.exists())

    def test_a_log_that_is_not_there_is_a_usage_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            log, out = Path(tmp) / "gone.log", Path(tmp) / "weights.txt"
            code, said = tool("write", "--out", str(out), "--run", "1 (abc)", str(log))
            self.assertEqual(2, code, said)
            self.assertIn(f"no log file at {log}", said)
            self.assertNotIn("Traceback", said)
            self.assertFalse(out.exists())

    def test_the_written_file_holds_every_test_file_as_the_split_reads_it(self):
        names = sorted(path.name for pattern in ci_tool_parts.KINDS.values() for path in ci_tool_parts.TESTS.glob(pattern))
        with tempfile.TemporaryDirectory() as tmp:
            log, out = Path(tmp) / "part.log", Path(tmp) / "weights.txt"
            log.write_text("".join(f"tool-test-seconds: {name} 2.6\n" for name in names))
            code, said = tool("write", "--out", str(out), "--run", "1 (abc)", str(log))
            self.assertEqual(0, code, said)
            text = out.read_text()
        self.assertIn("1 (abc)", text)
        lines = [line for line in text.splitlines() if not line.startswith("#")]
        self.assertEqual([f"{name} 3" for name in names], sorted(lines))

    def test_a_run_prints_the_seconds_of_each_module_and_fails_with_a_failing_one(self):
        code, said = tool("run", "test_exec_bits", "test_license")
        self.assertEqual(0, code, said)
        self.assertEqual(["test_exec_bits.py", "test_license.py"], [name for name, _ in tool_test_weights.LINE.findall(said)])
        code, said = tool("run", "test_that_is_not_there")
        self.assertEqual(1, code, said)

    def test_the_shell_parts_print_the_same_line(self):
        script = (REPO / "tools/ci-tool-tests.sh").read_text()
        printed = re.search(r'^ +echo "(tool-test-seconds: [^"]*)" \| tee -a "\$log"$', script, re.M)
        self.assertIsNotNone(printed)
        done = run(["bash", "-c", f't=tools/tests/x.test.sh; tenths=123; echo "{printed[1]}"'], capture_output=True, text=True, check=True)
        self.assertEqual([("x.test.sh", "12.3")], tool_test_weights.LINE.findall(done.stdout))


if __name__ == "__main__":
    unittest.main()
