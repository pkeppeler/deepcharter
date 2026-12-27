"""The client action's "Client heap peak" step: a GC log with no line it looks for is a result, a log it cannot read is not (#2680).

It runs the step's own script, under the flags GitHub gives `shell: bash`. With no full collection in the log, the step once
failed every job that had passed its tests.
"""
import os
import re
import subprocess
import tempfile
import textwrap
import unittest
from pathlib import Path

ACTION = Path(__file__).resolve().parents[2] / ".github/actions/client-gametest/action.yml"
YOUNG = "[1s] GC(0) Pause Young (Normal) (G1 Evacuation Pause) 512M->100M(1024M) 9ms\n"
FULL = "[2s] GC(1) Pause Full (System.gc()) 300M->80M(1024M) 90ms\n"


def step_script() -> str:
    found = re.search(r"\n    - name: Client heap peak\n(?:      [^\n]*\n)*?      run: \|\n((?:        [^\n]*\n)+)", ACTION.read_text(encoding="utf-8"))
    assert found, f"{ACTION} has no 'Client heap peak' step with a run block"
    return textwrap.dedent(found[1])


class ClientHeapStepTest(unittest.TestCase):
    def run_step(self, log: str, grep: str | None = None) -> subprocess.CompletedProcess[str]:
        with tempfile.TemporaryDirectory() as scratch:
            build = Path(scratch, "build")
            build.mkdir()
            build.joinpath("client-gc.log").write_text(log)
            env = os.environ | {"GITHUB_STEP_SUMMARY": str(Path(scratch, "summary"))}
            if grep is not None:
                stub = Path(scratch, "grep")
                stub.write_text(grep)
                stub.chmod(0o755)
                env["PATH"] = f"{scratch}{os.pathsep}{env['PATH']}"
            command = ["bash", "--noprofile", "--norc", "-e", "-o", "pipefail", "-c", step_script()]
            return subprocess.run(command, cwd=scratch, env=env, capture_output=True, text=True)

    def assert_says(self, log: str, said: str):
        done = self.run_step(log)
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn(said, done.stdout)

    def test_a_log_with_no_full_collection_passes(self):
        self.assert_says(YOUNG, "peak before a collection 512 MB, no full collection logged")

    def test_a_log_with_a_full_collection_reports_the_live_set(self):
        self.assert_says(YOUNG + FULL, "largest live set after a full collection 80 MB, 1 full collections")

    def test_an_empty_log_passes(self):
        self.assert_says("", "peak before a collection 0 MB, no full collection logged")

    def test_a_log_that_cannot_be_read_fails(self):
        # A stub, not a mode of 000: root reads that.
        done = self.run_step(YOUNG, grep="#!/bin/sh\nexit 2\n")
        self.assertNotEqual(done.returncode, 0, done.stdout)


if __name__ == "__main__":
    unittest.main()
