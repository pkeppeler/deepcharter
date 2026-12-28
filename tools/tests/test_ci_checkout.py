"""A hung checkout is given up and tried again, in every workflow a merge waits for (#2746): those a PR starts, since the merge tools
wait for every run of a head.

Two things do it. The checkout step sets git's low-speed limit, without which git waits on a transfer that stands still until the job dies.
actions/checkout then tries its own fetch again, but not the request `git checkout` makes for the file contents of a `filter: blob:none`
(or `sparse-checkout`, which implies it) clone, so such a step has a second one that runs when it failed. The last test shows git's part
against a server that stands still. The standard library only: no YAML parser, so a step starts at `      - ` and aliases are expanded
by hand."""
import gzip
import re
import subprocess
import tempfile
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import git_env

REPO = Path(__file__).resolve().parents[2]
LIMIT, TIME = "GIT_HTTP_LOW_SPEED_LIMIT", "GIT_HTTP_LOW_SPEED_TIME"
MOST_SECONDS = 30
STEP = re.compile(r"(?m)^      - ")
CHECKOUT = re.compile(r"(?m)^\s*(?:-\s+)?(?:&[\w-]+\s+)?uses:\s*['\"]?actions/checkout@")
LAZY = re.compile(r"(?m)^\s+(?:filter|sparse-checkout):")
# `pull_request` or `pull_request_target`, as a key under `on:`, an item of its list or on its line.
PR_TRIGGER = re.compile(r"(?m)^(?:on:[^#\n]*[\s\[,]|  (?:- )?)pull_request(?:_target)?\b")


def pr_workflows(root: Path) -> list[Path]:
    found = sorted([*root.glob(".github/workflows/*.yml"), *root.glob(".github/workflows/*.yaml")])
    return [path for path in found if PR_TRIGGER.search(path.read_text())]


def expand_env(text: str) -> str:
    """Comments left out, and `env: *name` replaced by the mapping it names."""
    text = "".join(line for line in text.splitlines(keepends=True) if not line.lstrip().startswith("#"))
    anchored = dict(re.findall(r"(?m)^        env: &([\w-]+)\n((?:          .*\n)+)", text))
    text = re.sub(r"(?m)^(        env:) &[\w-]+$", r"\1", text)
    return re.sub(r"(?m)^        env: \*([\w-]+)\n", lambda found: f"        env:\n{anchored[found[1]]}", text)


def step_env(step: str) -> dict[str, str]:
    block = re.search(r"(?m)^(?: {8})?env:\n((?: {10}.*\n)*)", step)
    return dict(re.findall(r"(?m)^ +(\w+):[ \t]*([^\s#]+)", block[1])) if block else {}


def env_problems(step: str) -> list[str]:
    env = step_env(step)
    found = [f"its env has no {name} above 0" for name in (LIMIT, TIME) if not re.fullmatch(r"0*[1-9][0-9]*", env.get(name, ""))]
    if not found and int(env[TIME]) > MOST_SECONDS:
        found.append(f"{TIME} is {env[TIME]}, over {MOST_SECONDS} s")
    return found


def job_steps(text: str) -> dict[str, list[str]]:
    """Each job's steps, comments left out and `- *name`, `steps: *name` and `env: *name` replaced by what they name."""
    jobs = re.split(r"(?m)^jobs:\n", expand_env(text))[1]
    anchors: dict[str, str] = {}
    lists: dict[str, list[str]] = {}
    found = {}
    parts = re.split(r"(?m)^  ([\w-]+):[ \t]*(?:#[^\n]*)?\n", jobs)
    for job, body in zip(parts[1::2], parts[2::2]):
        alias = re.search(r"(?m)^    steps: \*([\w-]+)", body)
        if alias:
            found[job] = lists[alias[1]]
            continue
        head = re.search(r"(?m)^    steps:(?: &([\w-]+))?\n", body)
        if not head:
            found[job] = []
            continue
        steps = []
        for block in STEP.split(body[head.end():])[1:]:
            block = block.rstrip() + "\n"
            used = re.fullmatch(r"\*([\w-]+)\n", block)
            if used:
                block = anchors[used[1]]
            elif named := re.match(r"&([\w-]+)\n {8}", block):
                block = anchors[named[1]] = block[named.end():]
            steps.append(block)
        found[job] = steps
        if head[1]:
            lists[head[1]] = steps
    return found


def key(step: str, name: str) -> str | None:
    found = re.search(rf"(?m)^(?: {{8}})?{name}:[ \t]*(.*?)[ \t]*(?:#.*)?$", step)
    return found[1] if found else None


def inputs(step: str) -> str:
    found = re.search(r"(?m)^(?: {8})?with:\n((?: {10}.*\n)*)", step)
    return found[1] if found else ""


def step_problems(steps: list[str]) -> list[str]:
    """What is wrong with the first lazy checkout of one job that is not as the rule has it."""
    seconds = set()
    for number, step in enumerate(steps):
        if number in seconds or not CHECKOUT.search(step) or not LAZY.search(step):
            continue
        what = f"the checkout in step {number + 1} fetches its files lazily"
        name = key(step, "id")
        second = steps[number + 1] if number + 1 < len(steps) else ""
        if not name or key(step, "continue-on-error") != "true":
            return [f"{what}, so it needs an `id` and `continue-on-error: true`, and a second step after it"]
        elif key(second, "if") != f"steps.{name}.outcome == 'failure'" or key(second, "uses") != key(step, "uses") or inputs(second) != inputs(step):
            return [f"{what}, so the next step is the same checkout with `if: steps.{name}.outcome == 'failure'`"]
        elif key(second, "continue-on-error"):
            return [f"{what}: its second try may not `continue-on-error`"]
        seconds.add(number + 1)
    return []


def violations(root: Path) -> list[str]:
    found = []
    for path in pr_workflows(root):
        text, where = path.read_text(), path.relative_to(root)
        jobs = job_steps(text)
        # Every job here has a runner and steps, so a layout this cannot read shows as one of the two missing.
        runners = len(re.findall(r"(?m)^\s+runs-on:", text))
        if len(jobs) != runners:
            found.append(f"{where}: read {len(jobs)} jobs for {runners} `runs-on:` lines, so a job's checkouts may be missed")
        found += [f"{where} job {job}: read no steps" for job, steps in jobs.items() if not steps]
        for job, steps in jobs.items():
            for number, step in enumerate(steps):
                if CHECKOUT.search(step):
                    problems = env_problems(step)
                    if re.search(r"(?m)^(?: {8})?with:[ \t]*[^\s#]", step):
                        problems.append("its `with:` is on one line, which hides from this test whether it fetches lazily")
                    found += [f"{where} job {job}: the checkout in step {number + 1}: {problem}" for problem in problems]
            found += [f"{where} job {job}: {problem}" for problem in step_problems(steps)]
    for path in sorted(root.glob(".github/actions/**/action.y*ml")):
        if CHECKOUT.search(path.read_text()):
            found.append(f"{path.relative_to(root)}: an action holds a checkout, which this test does not follow")
    return found


GOOD = """on:
  pull_request:
jobs:
  a:
    runs-on: x
    steps: &steps
      - &checkout
        id: checkout
        uses: actions/checkout@abc # v7
        continue-on-error: true
        env: &limit
          GIT_HTTP_LOW_SPEED_LIMIT: 1000
          GIT_HTTP_LOW_SPEED_TIME: 20
        with:
          filter: blob:none
      - &checkout-again
        if: steps.checkout.outcome == 'failure'
        uses: actions/checkout@abc # v7
        env: *limit
        with:
          filter: blob:none
      - run: true
  b:
    runs-on: x
    steps:
      - *checkout
      # why
      - *checkout-again
  c:
    runs-on: x
    steps: *steps
  d:
    runs-on: x
    steps:
      - uses: actions/checkout@abc
        env: *limit
"""


class CheckoutRuleTest(unittest.TestCase):
    def test_every_checkout_of_the_workflows_a_merge_waits_for_is_given_up_and_tried_again(self):
        names = {path.name for path in pr_workflows(REPO)}
        self.assertLessEqual({"ci.yml", "client-tests.yml"}, names, "the scan is wrong")
        self.assertEqual([], violations(REPO))

    def test_the_scan_reads_every_checkout_of_the_real_workflows(self):
        for name in ("ci.yml", "client-tests.yml"):
            steps = job_steps((REPO / ".github/workflows" / name).read_text())
            checkouts = [step for job in steps.values() for step in job if CHECKOUT.search(step)]
            self.assertGreater(len(checkouts), 8, name)
            self.assertFalse([step for step in checkouts if not LAZY.search(step)], f"{name}: an alias was not expanded")

    def scan(self, text: str, actions: dict[str, str] | None = None) -> list[str]:
        with tempfile.TemporaryDirectory() as tmp:
            for name, content in {".github/workflows/fixture.yml": text, **(actions or {})}.items():
                path = Path(tmp) / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(content)
            return violations(Path(tmp))

    def test_a_checkout_inside_an_action_fails_however_deep_it_lies(self):
        for name in (".github/actions/a/action.yml", ".github/actions/a/b/action.yaml"):
            with self.subTest(name):
                found = self.scan(GOOD, {name: "runs:\n  steps:\n    - uses: actions/checkout@abc\n"})
                self.assertEqual([f"{name}: an action holds a checkout, which this test does not follow"], found)

    def test_the_rule_passes_the_pair_its_aliases_and_a_checkout_that_fetches_everything(self):
        self.assertEqual([], self.scan(GOOD))

    BARE = "jobs:\n  a:\n    runs-on: x\n    steps:\n      - uses: actions/checkout@abc\n        with:\n          filter: blob:none\n"

    def test_every_way_to_start_on_a_pull_request_is_scanned(self):
        for trigger in ("on:\n  pull_request:\n", "on:\n  pull_request_target:\n", "on: pull_request\n",
                        "on: [push, pull_request]\n", "on:\n  - push\n  - pull_request\n"):
            with self.subTest(trigger):
                self.assertTrue(self.scan(trigger + self.BARE))
        self.assertEqual([], self.scan("on:\n  push:\n" + self.BARE))

    def test_a_layout_it_cannot_read_fails_rather_than_passes(self):
        head = "on: pull_request\n"
        four = self.BARE.replace("\n      ", "\n    ").replace("\n        ", "\n      ")
        commented = self.BARE.replace("  a:\n", "  a: # why\n")
        for label, text, message in (
            ("steps indented by 4", head + four, "read no steps"),
            ("inputs on one line", head + self.BARE.replace("with:\n          filter: blob:none", "with: { filter: blob:none }"),
             "on one line"),
            ("a comment on the job's line", head + commented, "the checkout in step 1"),
            ("jobs indented by 4", head + self.BARE.replace("\n  ", "\n    "), "for 1 `runs-on:` lines"),
        ):
            with self.subTest(label):
                found = self.scan(text)
                self.assertTrue(any(message in problem for problem in found), found)

    def test_a_step_or_a_workflow_without_it_fails(self):
        for label, old, new, message, count in (
            ("a bare lazy checkout", "      - uses: actions/checkout@abc\n",
             "      - uses: actions/checkout@abc\n        with:\n          sparse-checkout: tools\n", "job d: the checkout in step 1", 1),
            ("no second step", "      - *checkout\n      # why\n      - *checkout-again\n", "      - *checkout\n", "job b", 1),
            ("first may not go on", "        continue-on-error: true\n", "", "needs an `id`", 3),
            ("another condition", "if: steps.checkout.outcome == 'failure'", "if: failure()", "the next step is the same", 3),
            ("other inputs", "        with:\n          filter: blob:none\n      - run: true", "      - run: true", "the next step is the same", 3),
            ("no limit", "          GIT_HTTP_LOW_SPEED_LIMIT: 1000\n", "", "no GIT_HTTP_LOW_SPEED_LIMIT", 7),
            ("too long", "TIME: 20", "TIME: 90", "over 30 s", 7),
            ("a checkout with none", "      - uses: actions/checkout@abc\n        env: *limit\n", "      - uses: actions/checkout@abc\n", "job d", 2),
        ):
            with self.subTest(label):
                self.assertIn(old, GOOD)
                found = self.scan(GOOD.replace(old, new, 1))
                self.assertEqual(count, len(found), found)
                self.assertIn(message, found[0])


class StandingStill(BaseHTTPRequestHandler):
    """git's smart HTTP server (git http-backend) that answers the `fetch` requests numbered in `server.stall` with its headers and
    then nothing."""

    def log_message(self, *_args):
        pass

    def do_GET(self):
        self.backend(b"")

    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        sent = gzip.decompress(body) if self.headers.get("Content-Encoding") == "gzip" else body
        if b"command=fetch" in sent:
            self.server.fetches += 1
            if self.server.fetches in self.server.stall:
                self.send_response(200)
                self.send_header("Content-Type", "application/x-git-upload-pack-result")
                self.end_headers()
                self.server.release.wait(60)
                return
        self.backend(body)

    def backend(self, body: bytes) -> None:
        path, _, query = self.path.partition("?")
        env = {
            **self.server.env, "GIT_PROJECT_ROOT": self.server.root, "GIT_HTTP_EXPORT_ALL": "1", "REQUEST_METHOD": self.command,
            "PATH_INFO": path, "QUERY_STRING": query, "CONTENT_TYPE": self.headers.get("Content-Type", ""),
            "CONTENT_LENGTH": str(len(body)), "HTTP_CONTENT_ENCODING": self.headers.get("Content-Encoding", ""),
            "GIT_PROTOCOL": self.headers.get("Git-Protocol", ""),
        }
        done = subprocess.run(["git", "http-backend"], input=body, env=env, capture_output=True, check=True)
        head, _, answer = done.stdout.partition(b"\r\n\r\n")
        headers = dict(line.split(": ", 1) for line in head.decode().split("\r\n"))
        self.send_response(int(headers.pop("Status", "200").split()[0]))
        for name, value in headers.items():
            self.send_header(name, value)
        self.end_headers()
        self.wfile.write(answer)


def standing_still(test: unittest.TestCase, env: dict[str, str], root: str, stall: set[int]) -> ThreadingHTTPServer:
    """A running StandingStill server over the repos in `root`, stopped when the test ends."""
    server = ThreadingHTTPServer(("127.0.0.1", 0), StandingStill)
    server.daemon_threads, server.env, server.root = True, env, root
    server.fetches, server.stall, server.release = 0, stall, threading.Event()
    threading.Thread(target=server.serve_forever, daemon=True).start()
    test.addCleanup(server.server_close)
    test.addCleanup(server.shutdown)
    test.addCleanup(server.release.set)
    return server


class GitGivesUpTest(unittest.TestCase):
    SECONDS = 2  # in place of the workflow's, so the test is short

    def test_a_checkout_whose_transfer_stands_still_fails_and_the_next_try_gets_the_files(self):
        with tempfile.TemporaryDirectory() as tmp:
            top = Path(tmp)
            env = {name: value for name, value in git_env.clean_env(top).items() if not name.lower().endswith("_proxy")}
            env.update(HOME=tmp, GIT_CONFIG_NOSYSTEM="1", GIT_TERMINAL_PROMPT="0")

            def git(*args: str, cwd: Path = top, **more: str) -> subprocess.CompletedProcess[str]:
                return subprocess.run(["git", *args], cwd=cwd, env={**env, **more}, capture_output=True, text=True, timeout=40)

            def need(*args: str, cwd: Path = top) -> None:
                done = git(*args, cwd=cwd)
                self.assertEqual(0, done.returncode, f"git {' '.join(args)}: {done.stderr}")

            need("init", "-q", "-b", "main", "src")
            (top / "src/file").write_text("contents\n")
            need("add", "file", cwd=top / "src")
            need("-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "c", cwd=top / "src")
            need("clone", "-q", "--bare", "src", "served.git")
            need("config", "uploadpack.allowFilter", "true", cwd=top / "served.git")
            need("config", "uploadpack.allowAnySHA1InWant", "true", cwd=top / "served.git")

            # The second fetch is the request a blobless clone's `git checkout` makes, after the clone's own.
            server = standing_still(self, env, tmp, {2})

            steps = job_steps((REPO / ".github/workflows/ci.yml").read_text())["plan"]
            workflow = step_env(next(step for step in steps if CHECKOUT.search(step)))
            limits = {LIMIT: workflow[LIMIT], TIME: str(self.SECONDS)}
            url = f"http://127.0.0.1:{server.server_address[1]}/served.git"
            need("clone", "-q", "--filter=blob:none", "--no-checkout", url, "work")
            self.assertEqual(1, server.fetches, "the clone asked once, so the checkout's request is the one that stands still")

            started = time.monotonic()
            first = git("checkout", "-q", "--force", "main", cwd=top / "work", **limits)
            took = time.monotonic() - started
            self.assertNotEqual(0, first.returncode, "git did not give up")
            self.assertRegex(first.stderr, r"(?i)too slow|timed out|less than \d+ bytes/sec")
            self.assertEqual(2, server.fetches)
            self.assertLess(took, self.SECONDS + 10)

            # With the workflow's own time: a loaded machine can be slow for longer than the short one.
            again = git("checkout", "-q", "--force", "main", cwd=top / "work", **{**limits, TIME: workflow[TIME]})
            self.assertEqual(0, again.returncode, again.stderr)
            self.assertEqual("contents\n", (top / "work/file").read_text())


if __name__ == "__main__":
    unittest.main()
