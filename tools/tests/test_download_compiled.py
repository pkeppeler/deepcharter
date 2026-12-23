"""The download of the compile job's output (.github/actions/download-compiled) tries again while the artifact is not found (#2312):
GitHub lists an artifact a moment before every download can find it. A composite action cannot be run outside a runner, so this runs
its steps in order, with a fake download in place of actions/download-artifact and the real `run` scripts."""
import os
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
ACTION = (REPO / ".github/actions/download-compiled/action.yml").read_text()
MARKER = "build/ci-compiled-inputs"
NOT_FOUND = f"hashFiles('{MARKER}') == ''"


def value(step: str, key: str) -> str | None:
    """The one-line value of `key` in a step, at the step's own indent or under its `with` or `env`."""
    found = re.search(rf"^ *(?:- )?{key}: (.+)$", step, re.M)
    return found[1] if found else None


def steps() -> list[str]:
    body = "\n".join(line for line in ACTION.split("  steps:\n", 1)[1].splitlines() if not line.lstrip().startswith("#"))
    return [step for step in re.split(r"(?m)^(?=    - )", body) if step.strip()]


class DownloadCompiledTest(unittest.TestCase):
    def simulate(self, found_on: int | None = None, broken: bool = False) -> tuple[bool, int, str, bool]:
        """Run the action for the artifact `compiled-x`: download number `found_on` finds it, and `broken` downloads fail for another
        reason. Returns (passed, downloads, output of the run steps, whether the reuse check ran)."""
        downloads, output, reused = 0, "", False
        with tempfile.TemporaryDirectory() as workspace:
            marker = Path(workspace) / MARKER
            for step in steps():
                condition = value(step, "if")
                self.assertIn(condition, (None, NOT_FOUND), "a condition this test cannot evaluate, or one that runs after a failure")
                self.assertNotIn("continue-on-error", step)
                if condition and marker.exists():
                    continue
                if (value(step, "uses") or "").startswith("actions/download-artifact@"):
                    downloads += 1
                    if broken:
                        return False, downloads, output, reused
                    if downloads == found_on:
                        marker.parent.mkdir(exist_ok=True)
                        marker.write_text("inputs")
                elif value(step, "id") == "reuse":
                    reused = True
                else:
                    script = value(step, "run")
                    self.assertIsNotNone(script, step)
                    env = dict(os.environ)
                    if value(step, "NAME"):
                        env["NAME"] = value(step, "NAME").replace("${{ inputs.name }}", "compiled-x")
                    # `sleep` is a shell function here, so the test does not wait.
                    done = subprocess.run(["bash", "-euo", "pipefail", "-c", f"sleep() {{ echo slept $1; }}\n{script}"],
                                          cwd=workspace, env=env, capture_output=True, text=True, check=False)
                    output += done.stdout + done.stderr
                    if done.returncode:
                        return False, downloads, output, reused
        return True, downloads, output, reused

    def test_a_download_that_finds_the_artifact_at_once_is_the_only_one(self):
        self.assertEqual((True, 1, "", True), self.simulate(found_on=1))

    def test_missing_then_found_passes(self):
        self.assertEqual((True, 2, "slept 3\n", True), self.simulate(found_on=2))
        self.assertEqual((True, 3, "slept 3\nslept 3\n", True), self.simulate(found_on=3))

    def test_never_found_fails_after_three_tries_and_names_the_artifact(self):
        passed, downloads, output, reused = self.simulate()
        self.assertEqual((False, 3, False), (passed, downloads, reused))
        self.assertIn("::error::The artifact 'compiled-x' was not found", output)

    def test_any_other_failure_stops_at_the_first_download_with_its_own_message(self):
        self.assertEqual((False, 1, "", False), self.simulate(broken=True))

    def test_every_download_asks_by_pattern_with_the_same_pinned_action(self):
        # `name` fails on a missing artifact with the same outcome as any other failure; `pattern` downloads nothing and succeeds.
        downloads = [step for step in steps() if value(step, "uses")]
        self.assertEqual(3, len(downloads))
        self.assertEqual(1, len({value(step, "uses") for step in downloads}))
        self.assertRegex(value(downloads[0], "uses"), r"^actions/download-artifact@[0-9a-f]{40} # v")
        for step in downloads:
            self.assertEqual("${{ inputs.name }}", value(step, "pattern"))
            self.assertIsNone(value(step, "name"))
            self.assertEqual("${{ github.workspace }}", value(step, "path"))

    def test_every_caller_passes_a_name_that_matches_only_itself(self):
        callers = [*REPO.glob(".github/workflows/*.yml"), *REPO.glob(".github/actions/*/action.yml")]
        texts = [path.read_text() for path in callers]
        direct = [name for text in texts
                  for name in re.findall(r"uses: \./\.github/actions/download-compiled\n +with:\n +name: (.+)", text)]
        self.assertEqual(sum(text.count("uses: ./.github/actions/download-compiled") for text in texts), len(direct))
        passed_on = "${{ inputs.compiled-artifact }}"
        names = [name for name in direct if name != passed_on]
        names += [name for text in texts for name in re.findall(r"(?m)^ +compiled-artifact: (\S.*)$", text)]
        self.assertIn(passed_on, direct)
        self.assertTrue(names)
        for name in names:
            self.assertRegex(name, r"^[a-z-]+$", "a glob character would make the pattern match something else")

    def test_every_upload_carries_the_file_that_says_the_download_arrived(self):
        uploads = 0
        for path in REPO.glob(".github/workflows/*.yml"):
            text = path.read_text()
            count = text.count("uses: ./.github/actions/upload-compiled")
            uploads += count
            self.assertEqual(count, len(re.findall(r"- run: tools/ci-reuse-compiled\.sh record\n +- uses: \./\.github/actions/upload-compiled", text)), path.name)
        self.assertTrue(uploads)


if __name__ == "__main__":
    unittest.main()
