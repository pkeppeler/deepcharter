"""A slow or hung checkout is given up and tried again, in every workflow a merge waits for (#2746, #2755): those a PR starts, since
the merge tools wait for every run of a head.

Three things do it. The checkout step sets git's low-speed limit, without which git waits on a dead or slow transfer until the job
dies. A step's time limit ends what that misses. actions/checkout then tries its own fetch again, but not the request `git checkout`
makes for the file contents of a `filter: blob:none` (or `sparse-checkout`, which implies it) clone, so such a step has a second one
that runs when it failed, after a step that kills what the first left running. The last tests show git's part against a server that
stands still or trickles. The standard library only: no YAML parser, so a step starts at `      - ` and aliases are expanded by
hand."""
import gzip
import os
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
# A healthy fetch of this repo's file contents is 14 MB in a few seconds; the slow one that ran a shard out of time was 61 kB/s
# (run 52410973460). Below this a limit does not catch it.
LEAST_BYTES = 100_000
# The runner signals only a step's first process, so a timed-out checkout can leave its git running beside the second try.
KILL = "pkill -KILL '^git' || true"
# A request to a remote where a script runs it (not where a message names it), and what limits its time.
REQUEST = re.compile(r"(?:^|\$\(|&&|\|\||\bif\b|!)\s*(?:[A-Z_]+=\S*\s+)*(?P<limit>(?:limited|timeout)\b[^|&;]*?\s)?"
                     r"git(?: -[cC] \S+)* (?:ls-remote|fetch|clone|push)\b")
# The stall drill (merging.md, #2755): under its label, the first two tries of shard 1 cannot reach GitHub in either checkout, by a
# proxy on a closed port. An empty count is git's "none".
DRILL = ("${{{{ contains(github.event.pull_request.labels.*.name, 'stall-drill') && matrix.shard == 1 "
         "&& github.job != '{third}' && '1' || '' }}}}")
DRILLED = {"ci.yml": "build-third", "client-tests.yml": "client-shard-third"}
PROXY = {"GIT_CONFIG_KEY_0": "http.proxy", "GIT_CONFIG_VALUE_0": "http://127.0.0.1:9"}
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
    if not found and int(env[LIMIT]) < LEAST_BYTES:
        found.append(f"{LIMIT} is {env[LIMIT]}, under {LEAST_BYTES} bytes a second")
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
        if key(step, "name"):
            return [f"{what} and may not have a `name`: tools/ci_stalled.py knows it by the default one"]
        name = key(step, "id")
        kill, second = (steps[number + 1:number + 3] + ["", ""])[:2]
        if not name or key(step, "continue-on-error") != "true" or key(step, "timeout-minutes") != "1":
            return [f"{what}, so it needs an `id`, `continue-on-error: true` and `timeout-minutes: 1`, and two steps after it"]
        failed = f"steps.{name}.outcome == 'failure'"
        if key(kill, "if") != failed or key(kill, "run") != KILL:
            return [f"{what}, so the next step is `run: {KILL}` with `if: {failed}`"]
        if key(second, "if") != failed or key(second, "uses") != key(step, "uses") or inputs(second) != inputs(step):
            return [f"{what}, so the step after that is the same checkout with `if: {failed}`"]
        if key(second, "timeout-minutes") != "2":
            return [f"{what}: its second try needs `timeout-minutes: 2`, or it can eat the whole job"]
        if key(second, "continue-on-error"):
            return [f"{what}: its second try may not `continue-on-error`"]
        seconds.add(number + 2)
    return []


def checkouts(path: Path) -> list[str]:
    """Every checkout step of a workflow, aliases expanded."""
    return [step for steps in job_steps(path.read_text()).values() for step in steps if CHECKOUT.search(step)]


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
        timeout-minutes: 1
        env: &limit
          GIT_HTTP_LOW_SPEED_LIMIT: 200000
          GIT_HTTP_LOW_SPEED_TIME: 15
        with:
          filter: blob:none
      - &kill
        if: steps.checkout.outcome == 'failure'
        run: pkill -KILL '^git' || true
      - &checkout-again
        if: steps.checkout.outcome == 'failure'
        uses: actions/checkout@abc # v7
        timeout-minutes: 2
        env: *limit
        with:
          filter: blob:none
      - run: true
  b:
    runs-on: x
    steps:
      - *checkout
      # why
      - *kill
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

    def test_every_git_request_a_pull_request_workflow_makes_itself_has_a_time_limit(self):
        found = 0
        for path in pr_workflows(REPO):
            for line in path.read_text().splitlines():
                if not line.lstrip().startswith("#") and re.search(r"\bgit (ls-remote|fetch|clone|show)\b", line):
                    found += 1
                    self.assertRegex(line, r"\btimeout\b", f"{path.name}: {line.strip()}")
        self.assertGreater(found, 2, "the scan is wrong")

    def test_every_git_request_of_a_script_the_workflows_run_has_a_time_limit(self):
        files = [*REPO.glob(".github/workflows/*.y*ml"), *REPO.glob(".github/actions/**/action.y*ml")]
        called = {name for path in files for line in path.read_text().splitlines() if not line.lstrip().startswith("#")
                  for name in re.findall(r"\btools/[\w-]+\.sh\b", line)}
        self.assertLessEqual({"tools/pr-media.sh", "tools/record-merge-ref.sh", "tools/ci-gradle-actions.sh"}, called, "the scan is wrong")
        found = {}
        for name in sorted(called):
            for line in (REPO / name).read_text().splitlines():
                if not line.lstrip().startswith("#") and (request := REQUEST.search(line)):
                    found[name] = found.get(name, 0) + 1
                    self.assertTrue(request["limit"], f"{name}: {line.strip()}")
        self.assertEqual(3, found.get("tools/pr-media.sh"), found)
        self.assertIsNone(REQUEST.search('echo "git fetch failed"'))
        self.assertFalse(REQUEST.search("  if push_err=$(git push -q x); then")["limit"])

    def test_the_scan_reads_every_checkout_of_the_real_workflows(self):
        for name in ("ci.yml", "client-tests.yml"):
            steps = checkouts(REPO / ".github/workflows" / name)
            self.assertGreater(len(steps), 8, name)
            self.assertFalse([step for step in steps if not LAZY.search(step)], f"{name}: an alias was not expanded")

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
            ("no second step", "      - *kill\n      - *checkout-again\n", "      - *kill\n", "job b", 1),
            ("no kill between", "      - *kill\n      - *checkout-again\n", "      - *checkout-again\n", "job b", 1),
            ("no limit on the second", "        timeout-minutes: 2\n", "", "`timeout-minutes: 2`", 3),
            ("a checkout by another name", "      - &checkout\n        id: checkout\n", "      - &checkout\n        name: Fetch\n        id: checkout\n",
             "may not have a `name`", 3),
            ("no time limit", "        timeout-minutes: 1\n", "", "`timeout-minutes: 1`", 3),
            ("a limit a slow transfer passes", "LIMIT: 200000", "LIMIT: 1000", "under 100000 bytes a second", 7),
            ("first may not go on", "        continue-on-error: true\n", "", "needs an `id`", 3),
            ("another condition", "if: steps.checkout.outcome == 'failure'", "if: failure()", "the next step is `run:", 3),
            ("other inputs", "        with:\n          filter: blob:none\n      - run: true", "      - run: true", "the step after that is the same", 3),
            ("no limit", "          GIT_HTTP_LOW_SPEED_LIMIT: 200000\n", "", "no GIT_HTTP_LOW_SPEED_LIMIT", 7),
            ("too long", "TIME: 15", "TIME: 90", "over 30 s", 7),
            ("a checkout with none", "      - uses: actions/checkout@abc\n        env: *limit\n", "      - uses: actions/checkout@abc\n", "job d", 2),
        ):
            with self.subTest(label):
                self.assertIn(old, GOOD)
                found = self.scan(GOOD.replace(old, new, 1))
                self.assertEqual(count, len(found), found)
                self.assertIn(message, found[0])


class StandingStill(BaseHTTPRequestHandler):
    """git's smart HTTP server (git http-backend). It answers the `fetch` requests numbered in `server.stall` with its headers and then
    nothing, or, with `server.rate` above 0, with the whole answer at that many bytes a second."""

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
                if self.server.rate:
                    self.trickle(body)
                    return
                self.send_response(200)
                self.send_header("Content-Type", "application/x-git-upload-pack-result")
                self.end_headers()
                self.server.release.wait(60)
                return
        self.backend(body)

    def trickle(self, body: bytes) -> None:
        answer = self.answer(body)
        step = max(1, self.server.rate // 10)
        try:
            for start in range(0, len(answer), step):
                self.wfile.write(answer[start:start + step])
                self.wfile.flush()
                if self.server.release.wait(0.1):
                    return
        except (BrokenPipeError, ConnectionResetError):
            pass  # git gave up

    def answer(self, body: bytes) -> bytes:
        """git http-backend's answer, its status and headers sent."""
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
        return answer

    def backend(self, body: bytes) -> None:
        self.wfile.write(self.answer(body))


class DrillTest(unittest.TestCase):
    def test_only_the_two_workflows_with_tries_hold_the_drill_and_it_is_this_one(self):
        for path in pr_workflows(REPO):
            with self.subTest(path.name):
                third = DRILLED.get(path.name)
                for step in checkouts(path):
                    count = re.search(r"(?m)^ +GIT_CONFIG_COUNT:[ \t]*(.*)$", step)
                    if third:
                        self.assertEqual(DRILL.format(third=third), count and count[1])
                        self.assertEqual(PROXY, {name: step_env(step).get(name) for name in PROXY})
                    else:
                        self.assertNotIn("GIT_CONFIG_", step)
                drilled = [line for line in path.read_text().splitlines() if "stall-drill" in line and not line.lstrip().startswith("#")]
                self.assertEqual(1 if third else 0, len(drilled), "one line holds the drill, beside the checkouts' limit")

    def test_the_third_try_it_leaves_alone_is_a_job_that_runs_the_shards_steps(self):
        for name, third in DRILLED.items():
            with self.subTest(name):
                jobs = job_steps((REPO / ".github/workflows" / name).read_text())
                first = "build" if name == "ci.yml" else "client-shard"
                self.assertEqual(jobs[first], jobs[third])

    def test_it_holds_for_shard_1s_first_two_tries_under_the_label_and_for_nothing_else(self):
        for name, third in DRILLED.items():
            expression = DRILL.format(third=third)[3:-2].strip()
            python = (expression.replace("contains(github.event.pull_request.labels.*.name, 'stall-drill')", "label")
                      .replace("matrix.shard", "shard").replace("github.job", "job").replace("&&", "and").replace("||", "or"))
            first = "build" if name == "ci.yml" else "client-shard"
            for label in (True, False):
                for shard in (None, 1, 2, 11):
                    for job in (first, f"{first}-again", third, "tool-part"):
                        with self.subTest(name, label=label, shard=shard, job=job):
                            got = eval(python, {}, {"label": label, "shard": shard, "job": job})
                            self.assertEqual("1" if label and shard == 1 and job != third else "", got)

    def test_git_reaches_nothing_with_the_drill_on_and_is_as_always_with_it_off(self):
        with tempfile.TemporaryDirectory() as tmp:
            env = {**git_env.clean_env(Path(tmp)), "HOME": tmp, "GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": os.devnull, **PROXY}
            off = subprocess.run(["git", "config", "--get", "http.proxy"], cwd=tmp, env={**env, "GIT_CONFIG_COUNT": ""},
                                 capture_output=True, text=True, timeout=20)
            self.assertEqual((1, ""), (off.returncode, off.stdout), off.stderr)
            # The proxy refuses before any name is resolved, so no network is needed.
            on = subprocess.run(["git", "ls-remote", "http://github.invalid/r"], cwd=tmp, env={**env, "GIT_CONFIG_COUNT": "1"},
                                capture_output=True, text=True, timeout=20)
            self.assertNotEqual(0, on.returncode)
            self.assertIn("127.0.0.1", on.stderr)


def standing_still(test: unittest.TestCase, env: dict[str, str], root: str, stall: set[int], rate: int = 0) -> ThreadingHTTPServer:
    """A running StandingStill server over the repos in `root`, stopped when the test ends."""
    server = ThreadingHTTPServer(("127.0.0.1", 0), StandingStill)
    server.daemon_threads, server.env, server.root = True, env, root
    server.fetches, server.stall, server.rate, server.release = 0, stall, rate, threading.Event()
    threading.Thread(target=server.serve_forever, daemon=True).start()
    test.addCleanup(server.server_close)
    test.addCleanup(server.shutdown)
    test.addCleanup(server.release.set)
    return server


class GitGivesUpTest(unittest.TestCase):
    SECONDS = 2  # in place of the workflow's, so the test is short
    TRICKLE = 5000  # bytes a second: above the 1000 that once was the limit, far below a healthy transfer

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.top = Path(tmp.name)
        self.env = {name: value for name, value in git_env.clean_env(self.top).items() if not name.lower().endswith("_proxy")}
        self.env.update(HOME=tmp.name, GIT_CONFIG_NOSYSTEM="1", GIT_TERMINAL_PROMPT="0")
        self.need("init", "-q", "-b", "main", "src")
        self.contents = os.urandom(300_000)  # does not compress: a minute at the trickle's rate
        (self.top / "src/file").write_bytes(self.contents)
        self.need("add", "file", cwd=self.top / "src")
        self.need("-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "c", cwd=self.top / "src")
        self.need("clone", "-q", "--bare", "src", "served.git")
        self.need("config", "uploadpack.allowFilter", "true", cwd=self.top / "served.git")
        self.need("config", "uploadpack.allowAnySHA1InWant", "true", cwd=self.top / "served.git")
        steps = job_steps((REPO / ".github/workflows/ci.yml").read_text())["plan"]
        self.workflow = step_env(next(step for step in steps if CHECKOUT.search(step)))
        self.limits = {LIMIT: self.workflow[LIMIT], TIME: str(self.SECONDS)}

    def git(self, *args: str, cwd: Path | None = None, **more: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(["git", *args], cwd=cwd or self.top, env={**self.env, **more}, capture_output=True, text=True, timeout=40)

    def need(self, *args: str, cwd: Path | None = None) -> None:
        done = self.git(*args, cwd=cwd)
        self.assertEqual(0, done.returncode, f"git {' '.join(args)}: {done.stderr}")

    def clone(self, rate: int) -> ThreadingHTTPServer:
        """A blobless clone in `work`, from a server whose second fetch, the one `git checkout` makes, stands still or trickles."""
        server = standing_still(self, self.env, str(self.top), {2}, rate)
        url = f"http://127.0.0.1:{server.server_address[1]}/served.git"
        self.need("clone", "-q", "--filter=blob:none", "--no-checkout", url, "work")
        self.assertEqual(1, server.fetches, "the clone asked once")
        return server

    def check_gives_up_and_the_next_try_gets_the_files(self, rate: int) -> None:
        server = self.clone(rate)
        started = time.monotonic()
        first = self.git("checkout", "-q", "--force", "main", cwd=self.top / "work", **self.limits)
        self.assertNotEqual(0, first.returncode, "git did not give up")
        self.assertRegex(first.stderr, r"(?i)too slow|timed out|less than \d+ bytes/sec")
        self.assertEqual(2, server.fetches)
        self.assertLess(time.monotonic() - started, self.SECONDS + 15)
        # With the workflow's own time: a loaded machine can be slow for longer than the short one.
        again = self.git("checkout", "-q", "--force", "main", cwd=self.top / "work", **{**self.limits, TIME: self.workflow[TIME]})
        self.assertEqual(0, again.returncode, again.stderr)
        self.assertEqual(self.contents, (self.top / "work/file").read_bytes())

    def test_a_checkout_whose_transfer_stands_still_fails(self):
        self.check_gives_up_and_the_next_try_gets_the_files(0)

    def test_a_checkout_whose_transfer_trickles_fails(self):
        self.check_gives_up_and_the_next_try_gets_the_files(self.TRICKLE)

    def test_a_checkout_that_was_killed_leaves_a_clone_the_next_one_can_use(self):
        # What the step's time limit and the kill step leave: actions/checkout removes a leftover index.lock and checks out again.
        server = self.clone(self.TRICKLE)
        with self.assertRaises(subprocess.TimeoutExpired):
            subprocess.run(["git", "checkout", "-q", "--force", "main"], cwd=self.top / "work", env=self.env, capture_output=True, timeout=2)
        server.release.set()
        (self.top / "work/.git/index.lock").unlink(missing_ok=True)
        self.need("checkout", "-q", "--force", "main", cwd=self.top / "work")
        self.assertEqual(self.contents, (self.top / "work/file").read_bytes())


if __name__ == "__main__":
    unittest.main()
