"""tools/ci-merge-main.sh against a server that stands still (#2750), with real git and a blobless clone, as CI's checkout is: a
transfer is given up and tried again, in its own fetch and in the merge's lazy fetch of file contents, and only a conflict is called
one. ci-merge-main.test.sh holds the rest of the script."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

import git_env
from test_ci_checkout import standing_still

SCRIPT = Path(__file__).resolve().parents[1] / "ci-merge-main.sh"
TEXT = "1\n2\n3\n4\n5\n"
MORE_THAN_THE_TRIES = set(range(1, 100))


class MergeMainOverAStallingServerTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.top = Path(tmp.name)
        self.env = {name: value for name, value in git_env.clean_env(self.top).items() if not name.lower().endswith("_proxy")}
        # 2 s in place of the script's 20, so the test is short; the sleeps between tries are stubbed out.
        self.env.update(HOME=tmp.name, GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull, GIT_TERMINAL_PROMPT="0",
                        GIT_HTTP_LOW_SPEED_TIME="2")
        (self.top / "bin").mkdir()
        (self.top / "bin/sleep").write_text("#!/bin/sh\n")
        (self.top / "bin/sleep").chmod(0o755)
        self.env["PATH"] = f"{self.top / 'bin'}{os.pathsep}{self.env['PATH']}"
        self.src, self.work = self.top / "src", self.top / "work"
        self.need("init", "-q", "-b", "main", "src", cwd=self.top)
        self.commit("both", TEXT)

    def git(self, *args: str, cwd: Path | None = None) -> subprocess.CompletedProcess[str]:
        return subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@t", *args], cwd=cwd or self.src, env=self.env,
                              capture_output=True, text=True, timeout=60)

    def need(self, *args: str, cwd: Path | None = None) -> str:
        done = self.git(*args, cwd=cwd)
        self.assertEqual(0, done.returncode, f"git {' '.join(args)}: {done.stderr}")
        return done.stdout.strip()

    def commit(self, name: str, text: str) -> None:
        (self.src / name).write_text(text)
        self.need("add", name)
        self.need("commit", "-q", "-m", name)

    def clone(self, feature: str, main: str) -> None:
        """The PR's checkout, blobless: the head changed `both` and `ours`, and main changed `both` since. `main` moves once
        more after the clone, so the script's own fetch has something to get."""
        self.commit("ours", "base\n")
        self.need("checkout", "-q", "-b", "feature")
        self.commit("both", feature)
        self.commit("ours", "changed\n")
        self.need("checkout", "-q", "main")
        self.commit("both", main)
        self.need("clone", "-q", "--bare", "src", "served.git", cwd=self.top)
        for name in ("uploadpack.allowFilter", "uploadpack.allowAnySHA1InWant"):
            self.need("config", name, "true", cwd=self.top / "served.git")
        self.server = standing_still(self, self.env, str(self.top), set())
        url = f"http://127.0.0.1:{self.server.server_address[1]}/served.git"
        self.need("clone", "-q", "--filter=blob:none", "-b", "feature", url, "work", cwd=self.top)
        self.commit("later", "main moved\n")
        self.need("push", "-q", str(self.top / "served.git"), "main")
        self.head = self.need("rev-parse", "HEAD", cwd=self.work)

    def run_script(self, stall: set[int]) -> subprocess.CompletedProcess[str]:
        """The script, with the fetch requests it makes numbered from 1 in `stall` standing still."""
        self.server.stall = {self.server.fetches + number for number in stall}
        self.asked = self.server.fetches
        return subprocess.run(["bash", str(SCRIPT), self.head], cwd=self.work, env=self.env, capture_output=True, text=True, timeout=120)

    def assert_merged(self, done: subprocess.CompletedProcess[str]) -> None:
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual("x\n2\n3\n4\ny\n", (self.work / "both").read_text())
        self.assertNotIn("Merge conflict", done.stdout)

    def test_a_fetch_that_stands_still_is_given_up_and_tried_again(self):
        self.clone("x\n2\n3\n4\n5\n", "1\n2\n3\n4\ny\n")
        done = self.run_script({1})
        self.assert_merged(done)
        self.assertIn("::warning::git fetch origin main failed (attempt 1 of 4)", done.stdout)

    def test_a_lazy_fetch_that_stands_still_in_the_merge_is_given_up_and_tried_again(self):
        self.clone("x\n2\n3\n4\n5\n", "1\n2\n3\n4\ny\n")
        done = self.run_script({2})
        self.assert_merged(done)
        self.assertIn("::warning::git merge could not fetch file contents (attempt 1 of 4)", done.stdout)

    def test_a_server_that_stays_still_is_a_network_failure_and_no_merge_conflict(self):
        self.clone("x\n2\n3\n4\n5\n", "1\n2\n3\n4\ny\n")
        done = self.run_script(MORE_THAN_THE_TRIES - {1})
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("::error::Network failure", done.stdout)
        self.assertNotIn("Merge conflict", done.stdout)
        self.assertEqual(5, self.server.fetches - self.asked, "one fetch of main, four tries of the merge's")
        self.assertEqual(self.head, self.need("rev-parse", "HEAD", cwd=self.work))
        self.assertEqual("", self.need("status", "--porcelain", cwd=self.work))

    def test_a_real_conflict_over_a_lazy_clone_is_still_called_one(self):
        self.clone("x\n2\n3\n4\n5\n", "z\n2\n3\n4\n5\n")
        done = self.run_script(set())
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("::error::Merge conflict", done.stdout)
        self.assertNotIn("Network failure", done.stdout)

    def test_the_old_copies_the_later_steps_read_are_already_there(self):
        # ci_affected.py and comment_length_gate.py show the merge base's copy of each changed file, a lazy fetch with no retry.
        self.clone("x\n2\n3\n4\n5\n", "1\n2\n3\n4\ny\n")
        self.assert_merged(self.run_script(set()))
        base = self.need("merge-base", "origin/main", self.head, cwd=self.work)
        asked = self.server.fetches
        self.assertEqual("base", self.need("show", f"{base}:ours", cwd=self.work))
        self.assertEqual(asked, self.server.fetches, "the read asked the server")


if __name__ == "__main__":
    unittest.main()
