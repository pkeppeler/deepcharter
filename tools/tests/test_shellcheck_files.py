"""tools/shellcheck.sh lints every shell script of the repo (#2763): none is left out by where it lies."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from git_env import clean_env

REPO = Path(__file__).resolve().parents[2]
SHEBANG = re.compile(rb"#!.*[/ ](ba)?sh( |$)")


def listed(root: Path) -> set[str]:
    done = subprocess.run(["bash", root / "tools/shellcheck.sh", "--list"], capture_output=True, text=True, check=True, env=clean_env(root))
    return set(done.stdout.splitlines())


def git(root: Path, *args: str) -> str:
    command = ["git", "-C", root, *args]
    return subprocess.run(command, capture_output=True, text=True, check=True, env=clean_env(root)).stdout


class ShellcheckFilesTest(unittest.TestCase):
    def test_every_tracked_shell_script_is_linted(self):
        expected = set()
        for name in git(REPO, "ls-files", "-z").split("\0"):
            path = REPO / name
            if not name or name.startswith("tooling/") or name == "gradlew" or not path.is_file():
                continue
            with path.open("rb") as file:
                first = file.readline(200).rstrip(b"\n")
            if name.endswith(".sh") or SHEBANG.match(first):
                expected.add(name)
        # Sourced libraries, a hook and a script two directories down: the kinds that were once left out.
        self.assertLess({"tools/lib/ci-gate.sh", "tools/hitch/run.sh", ".githooks/pre-push"}, expected)
        self.assertEqual(expected - listed(REPO), set(), "tools/shellcheck.sh leaves these out")

    def test_a_script_anywhere_is_listed_with_or_without_its_extension(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            files = {
                "new/deep/tracked.sh": "echo\n",
                "new/hook": "#!/usr/bin/env bash\n",
                "new/plain": "#!/bin/sh\n",
                "new/with space.sh": "echo\n",
                "new/deleted.sh": "echo\n",
                "new/untracked.sh": "echo\n",
                "new/tool.py": "#!/usr/bin/env python3\n",
                "new/notes.md": "text\n#!/bin/sh\n",
                "tooling/vendored.sh": "echo\n",
                "gradlew": "#!/bin/sh\n",
            }
            (root / "tools").mkdir()
            shutil.copy(REPO / "tools/shellcheck.sh", root / "tools/shellcheck.sh")
            for name, text in files.items():
                (root / name).parent.mkdir(parents=True, exist_ok=True)
                (root / name).write_text(text)
            git(root, "init", "-q")
            git(root, "add", "tools", "new/deep", "new/hook", "new/plain", "new/deleted.sh")
            (root / "new/deleted.sh").unlink()
            self.assertEqual(
                listed(root),
                {"tools/shellcheck.sh", "new/deep/tracked.sh", "new/hook", "new/plain", "new/untracked.sh", "new/with space.sh"},
            )


if __name__ == "__main__":
    unittest.main()
