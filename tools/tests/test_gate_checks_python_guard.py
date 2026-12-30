"""gate_checks.py refuses, before it runs any check, an interpreter older than 3.10 and, where a check needs it, a PATH without JDK 25."""
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

GATE_CHECKS = Path(__file__).resolve().parent / "gate_checks.py"
# Runs gate_checks.py as __main__ with sys.version_info reporting 3.9.6. "bogus" is an unknown check name, so a missing guard
# fails fast with a different message instead of starting Gradle.
RUN_AS_3_9 = (
    "import runpy, sys; sys.version_info = (3, 9, 6, 'final', 0); sys.argv = [sys.argv[1], 'bogus']; "
    "runpy.run_path(sys.argv[0], run_name='__main__')"
)


class PythonGuardTest(unittest.TestCase):
    def test_python_3_9_is_refused_with_a_version_message(self) -> None:
        result = subprocess.run(
            [sys.executable, "-I", "-c", RUN_AS_3_9, str(GATE_CHECKS)], capture_output=True, text=True, check=False
        )
        self.assertNotEqual(0, result.returncode)
        self.assertIn("the tools need 3.10 or newer", result.stderr)
        self.assertIn(sys.executable, result.stderr)


class JdkGuardTest(unittest.TestCase):
    def test_an_older_java_on_path_is_refused_with_one_message(self) -> None:
        with tempfile.TemporaryDirectory() as made:
            java = Path(made) / "java"
            java.write_text("#!/bin/sh\necho 'openjdk version \"21.0.1\"' >&2\n", encoding="utf-8")
            java.chmod(0o755)
            env = {**os.environ, "PATH": f"{made}{os.pathsep}{os.environ['PATH']}"}
            result = subprocess.run(
                [sys.executable, "-I", str(GATE_CHECKS), "pod_door"], capture_output=True, text=True, check=False, env=env
            )
        self.assertEqual(2, result.returncode, result.stderr)
        self.assertIn("needs JDK 25 first on PATH", result.stderr)
        self.assertNotIn("Ran ", result.stderr)

    def test_no_java_on_path_is_refused_with_the_same_message(self) -> None:
        with tempfile.TemporaryDirectory() as made:
            result = subprocess.run(
                [sys.executable, "-I", str(GATE_CHECKS), "pod_door"],
                capture_output=True,
                text=True,
                check=False,
                env={**os.environ, "PATH": made},
            )
        self.assertEqual(2, result.returncode, result.stderr)
        self.assertIn("needs JDK 25 first on PATH", result.stderr)


if __name__ == "__main__":
    unittest.main()
