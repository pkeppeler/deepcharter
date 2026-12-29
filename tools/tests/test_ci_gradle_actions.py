# repo-lint
"""No job has the runner download gradle/actions (#2755): tools/ci-gradle-actions.sh fetches what we run of it, at a pinned commit,
under git's low-speed limit and with tries of its own, and the workflows use it from the workspace. Shown with real git against a
server that stands still."""
import json
import os
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

import git_env
from test_ci_checkout import job_steps, standing_still

REPO = Path(__file__).resolve().parents[2]
SCRIPT = REPO / "tools/ci-gradle-actions.sh"
FETCH = "tools/ci-gradle-actions.sh"
REMOTE = re.compile(r"uses:\s*['\"]?gradle/actions/")
LOCAL = re.compile(r"uses:\s*\./\.ci-actions/gradle/(setup-gradle|wrapper-validation)\b")
ALWAYS = set(range(1, 100))
# A word after the script's name that is not the shell ending the command.
ARGUMENT = re.compile(r"ci-gradle-actions\.sh[\"']?[ \t]+(?!\]\]|#|&&|\|\||;)\S")
# What would clean or swap the workspace under the copy: setup-gradle's post step reads it again when the job ends.
CLEANS = re.compile(r"uses:\s*actions/checkout@|MERGE_MAIN_PIN:|\bgit (?:clean|checkout|switch|reset|stash)\b")
# A step that fetches it: the script's own, or the action that runs it.
USES_ACTION = "uses: ./.github/actions/client-gametest\n"
RUN = ["setup-gradle/action.yml", "wrapper-validation/action.yml", "dist/setup-gradle/main/index.js", "dist/setup-gradle/post/index.js",
       "dist/wrapper-validation/main/index.js", "sources/vendor/cache/index.js", "sources/src/resources/init-scripts/a.gradle"]
LEFT = ["dist/setup-gradle/main/index.js.map", "dist/dependency-submission/main/index.js", "sources/src/configuration.ts"]


def files_of(root: Path) -> list[Path]:
    return sorted([*root.glob(".github/workflows/*.y*ml"), *root.glob(".github/actions/**/action.y*ml")])


def step_lists(path: Path) -> list[list[str]]:
    """Each job's steps of a workflow, or an action's steps."""
    text = path.read_text()
    if path.name.startswith("action."):
        return [re.split(r"(?m)^    - ", text)[1:]]
    return list(job_steps(text).values())


def cleaned(steps: list[str]) -> bool:
    """Whether a step after the fetch checks out, merges or cleans the workspace."""
    at = next((number for number, step in enumerate(steps) if FETCH in step or USES_ACTION in step), None)
    return at is not None and any(CLEANS.search(step) for step in steps[at:])


def unfetched(steps: list[str]) -> bool:
    """Whether a step uses the workspace copy before a step has fetched it."""
    fetched = False
    for step in steps:
        fetched = fetched or FETCH in step
        if LOCAL.search(step) and not fetched:
            return True
    return False


class NoDownloadTest(unittest.TestCase):
    def test_no_workflow_or_action_has_the_runner_download_it(self):
        named = [str(path.relative_to(REPO)) for path in files_of(REPO)
                 if any(REMOTE.search(line) and not line.lstrip().startswith("#") for line in path.read_text().splitlines())]
        self.assertEqual([], named, f"use `run: {FETCH}` and `uses: ./.ci-actions/gradle/<action>` in its place")

    def test_every_job_fetches_it_before_it_uses_it(self):
        used = 0
        for path in files_of(REPO):
            for steps in step_lists(path):
                used += sum(1 for step in steps if LOCAL.search(step))
                self.assertFalse(unfetched(steps), f"{path.relative_to(REPO)} uses .ci-actions/gradle before `{FETCH}` has run")
        self.assertGreater(used, 8, "the scan is wrong")
        self.assertTrue(unfetched(["uses: ./.ci-actions/gradle/setup-gradle\n"]))
        self.assertTrue(unfetched(["uses: ./.ci-actions/gradle/setup-gradle\n", f"run: {FETCH}\n"]))

    def test_nothing_after_the_fetch_cleans_the_workspace_and_git_status_stays_clean(self):
        for path in files_of(REPO):
            for steps in step_lists(path):
                self.assertFalse(cleaned(steps), f"{path.relative_to(REPO)} checks out, merges or cleans after `{FETCH}`")
        checkout, fetch = "uses: actions/checkout@abc\n", f"run: {FETCH}\n"
        self.assertFalse(cleaned([checkout, fetch, "run: true\n"]))
        for later in (checkout, "MERGE_MAIN_PIN: x\n", "run: git clean -fdx\n"):
            self.assertTrue(cleaned([checkout, fetch, later]), later)
            self.assertTrue(cleaned([checkout, USES_ACTION, later]), later)
        ignored = subprocess.run(["git", "check-ignore", "-q", ".ci-actions/gradle/setup-gradle/action.yml"], cwd=REPO,
                                 env=git_env.clean_env(REPO), check=False)
        self.assertEqual(0, ignored.returncode, ".ci-actions/ is not ignored")

    def test_no_workflow_or_action_passes_it_a_repository_or_a_commit(self):
        # The arguments are for the test below: from a workflow they would go round the pin.
        for path in files_of(REPO):
            for line in path.read_text().splitlines():
                if not line.lstrip().startswith("#"):
                    self.assertIsNone(ARGUMENT.search(line), f"{path.relative_to(REPO)}: {line.strip()}")
        for line in ("run: tools/ci-gradle-actions.sh https://x " + "a" * 40, "tools/ci-gradle-actions.sh \\", 'tools/ci-gradle-actions.sh "$PIN"'):
            self.assertIsNotNone(ARGUMENT.search(line), line)
        self.assertIsNone(ARGUMENT.search("[[ -f tools/ci-gradle-actions.sh ]] || exit 1"))

    def test_renovate_can_read_the_pin(self):
        managers = json.loads((REPO / "renovate.json").read_text())["customManagers"]
        manager = next(m for m in managers if m.get("depNameTemplate") == "gradle/actions")
        self.assertEqual("github-tags", manager["datasourceTemplate"])
        self.assertRegex(FETCH, manager["managerFilePatterns"][0].strip("/"))
        pattern = manager["matchStrings"][0].replace("(?<", "(?P<")
        found = re.findall(pattern, SCRIPT.read_text())
        self.assertEqual(1, len(found), found)
        self.assertRegex(found[0][0], r"^[0-9a-f]{40}$")
        self.assertRegex(found[0][1], r"^v\d+\.\d+\.\d+$")


class FetchTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.top = Path(tmp.name)
        self.env = {name: value for name, value in git_env.clean_env(self.top).items() if not name.lower().endswith("_proxy")}
        self.env.update(HOME=tmp.name, GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull, GIT_TERMINAL_PROMPT="0",
                        GIT_HTTP_LOW_SPEED_TIME="2")
        (self.top / "bin").mkdir()
        (self.top / "bin/sleep").write_text("#!/bin/sh\n")
        (self.top / "bin/sleep").chmod(0o755)
        self.env["PATH"] = f"{self.top / 'bin'}{os.pathsep}{self.env['PATH']}"
        src = self.top / "src"
        self.need(self.top, "init", "-q", "-b", "main", "src")
        for name in RUN + LEFT:
            (src / name).parent.mkdir(parents=True, exist_ok=True)
            (src / name).write_text(f"{name}\n")
        self.need(src, "add", "-A")
        self.need(src, "commit", "-q", "-m", "c")
        self.pin = self.need(src, "rev-parse", "HEAD")
        self.need(self.top, "clone", "-q", "--bare", "src", "served.git")
        for name in ("uploadpack.allowFilter", "uploadpack.allowAnySHA1InWant"):
            self.need(self.top / "served.git", "config", name, "true")
        self.server = standing_still(self, self.env, str(self.top), set())
        self.url = f"http://127.0.0.1:{self.server.server_address[1]}/served.git"
        (self.top / "work").mkdir()

    def need(self, cwd: Path, *args: str) -> str:
        done = subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@t", *args], cwd=cwd, env=self.env, capture_output=True,
                              text=True, timeout=60)
        self.assertEqual(0, done.returncode, f"git {' '.join(args)}: {done.stderr}")
        return done.stdout.strip()

    def fetch(self, pin: str, stall: set[int]) -> subprocess.CompletedProcess[str]:
        self.server.stall = stall
        return subprocess.run(["bash", str(SCRIPT), self.url, pin], cwd=self.top / "work", env=self.env, capture_output=True,
                              text=True, timeout=120)

    def assert_fetched(self, done: subprocess.CompletedProcess[str]) -> None:
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        copy = self.top / "work/.ci-actions/gradle"
        self.assertEqual({name: f"{name}\n" for name in RUN}, {name: (copy / name).read_text() for name in RUN})
        self.assertEqual([], [name for name in LEFT if (copy / name).exists()])

    def test_it_lands_the_files_we_run_and_no_others(self):
        self.assert_fetched(self.fetch(self.pin, set()))

    def test_a_fetch_that_stands_still_is_given_up_and_tried_again(self):
        # The first request is the commit and its trees, the second the file contents.
        for stall in ({1}, {2}):
            with self.subTest(stall=stall):
                self.server.fetches = 0
                done = self.fetch(self.pin, stall)
                self.assert_fetched(done)
                self.assertIn("::warning::fetching gradle/actions failed (attempt 1 of 4)", done.stdout)

    @unittest.skipUnless(shutil.which("timeout"), "no `timeout` here; the runners have it")
    def test_a_fetch_that_trickles_is_cut_and_tried_again(self):
        # git's speed limit set to pass it: only a try's own time limit ends it.
        self.server.rate = 100
        self.env.update(GIT_HTTP_LOW_SPEED_LIMIT="1", CI_FETCH_TRY_SECONDS="3")
        for stall in ({1}, {2}):
            with self.subTest(stall=stall):
                self.server.fetches = 0
                done = self.fetch(self.pin, stall)
                self.assert_fetched(done)
                self.assertIn("::warning::fetching gradle/actions failed (attempt 1 of 4)", done.stdout)

    def test_a_server_that_stays_still_is_a_network_failure(self):
        done = self.fetch(self.pin, ALWAYS)
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("::error::Network failure: could not fetch gradle/actions", done.stdout)
        self.assertEqual(4, self.server.fetches)

    def test_a_commit_that_is_not_there_fails(self):
        self.server.handle_error = lambda *_: None  # git http-backend refuses the request and says so on stderr
        done = self.fetch("0" * 40, set())
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertNotIn("is in .ci-actions", done.stdout)


if __name__ == "__main__":
    unittest.main()
