"""No CI job runs longer than five minutes (#1574, ADR 0115).

The limit is `timeout-minutes` on every job of every workflow; a suite that does not fit is cut into shards, and the shard counts in the
workflows must keep each shard's weight under the budget in gradle/ci-budget.txt, with no single class heavier than a shard may be. The
partition itself is mirrored from gradle/gametest.gradle.kts in ci_shards.py. The standard library only: no YAML parser, so a job is
a key at two spaces under `jobs:` and its settings are at four, which the workflow files here keep."""
import re
import sys
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))

import ci_shards as shards  # noqa: E402
JOB_KEY = re.compile(r"^  ([A-Za-z0-9_-]+):\s*$")
TIMEOUT = re.compile(r"^    timeout-minutes:\s*(\S+)\s*(#.*)?$")


def workflow_files(root: Path) -> list[Path]:
    return sorted([*root.glob(".github/workflows/*.yml"), *root.glob(".github/workflows/*.yaml")])


def job_timeouts(text: str) -> dict[str, str | None]:
    """Each job's key to its own `timeout-minutes` value (a job-level key at four spaces), or None when it has none."""
    found: dict[str, str | None] = {}
    in_jobs = False
    job = None
    for line in text.splitlines():
        if re.match(r"^jobs:\s*$", line):
            in_jobs = True
        elif re.match(r"^\S", line) and not line.startswith("#"):
            in_jobs = False
        if not in_jobs:
            continue
        key = JOB_KEY.match(line)
        if key:
            job = key[1]
            found[job] = None
        elif job and (m := TIMEOUT.match(line)):
            found[job] = m[1]
    return found


def violations(root: Path, limit: int) -> list[str]:
    found = []
    for path in workflow_files(root):
        timeouts = job_timeouts(path.read_text())
        for job, value in timeouts.items():
            where = f"{path.relative_to(root)} job {job}"
            if value is None:
                found.append(f"{where} has no `timeout-minutes: {limit}`: every CI job stops at {limit} minutes (#1574)")
            elif value != str(limit):
                found.append(f"{where} has `timeout-minutes: {value}`, not {limit}: cut the job into parallel jobs instead (#1574)")
    return found


# What every apt-get call in the client action passes through `$net`, beside its own `timeout -k`: network timeouts, and a dpkg lock
# wait, since a held lock fails apt-get at once otherwise (#1866).
APT_NET_OPTIONS = ("Acquire::http::Timeout", "Acquire::https::Timeout", "DPkg::Lock::Timeout")
APT_GET = r"(?<![\w-])apt-get(?![\w-])"
DPKG = r"(?<![\w-])dpkg(?![\w-])"
# The GL fetch after the update (#2084) runs apt-get and curl inside it, so its own `timeout -k` is what bounds them.
GL_FETCH = r"(?<![\w-])tools/ci-gl-fetch\.sh(?![\w-])"


def unbounded_setup(action: str, deadline: int, start: int) -> list[str]:
    """What in the client action can hold a shard past its job deadline before the run step starts it (#1866): an apt-get call
    without its own `timeout -k` or the `$net` options, a dpkg call or the GL fetch without its own `timeout -k` (#1873, #2084),
    a lock wait not inside the apt-get timeouts, timeouts that with their kill grace and the install's latest start (`start`
    seconds into the job) end past the deadline, or a GL wait whose loop does not end at the deadline counted from JOB_START."""
    found = []
    code = [re.sub(r"(^|\s)#.*$", "", line) for line in action.splitlines()]
    calls = [line for line in code if re.search(f"{APT_GET}|{DPKG}|{GL_FETCH}", line)]
    if not calls:
        found.append("no apt-get call found: the scan is wrong")
    net = next((line for line in code if re.match(r'\s*net="', line)), "")
    for option in APT_NET_OPTIONS:
        if not re.search(rf"-o {re.escape(option)}=\d+", net):
            found.append(f"$net has no {option}")
    seconds = 0
    shortest = None
    for line in calls:
        # One `timeout` over a `sh -c` bounds every call in its string together, so it counts once.
        group = re.search(r'\btimeout -k (\d+) (\d+) sh -c "([^"]*)"', line)
        if group:
            seconds += int(group[1]) + int(group[2])
            shortest = int(group[2]) if shortest is None else min(shortest, int(group[2]))
            if re.search(rf"{APT_GET}(?! \$net\b)", group[3]):
                found.append(f"apt-get without $net under a shared `timeout`: {line.strip()}")
            line = line[: group.start()] + line[group.end() :]
        for call in re.split(r"&&|\|\|", line):
            if re.search(GL_FETCH, call):
                fetch = re.search(rf"\btimeout -k (\d+) (\d+) {GL_FETCH}", call)
                if fetch:
                    seconds += int(fetch[1]) + int(fetch[2])
                else:
                    found.append(f"the GL fetch without its own `timeout -k <s> <s>`: {call.strip()}")
            elif re.search(DPKG, call):
                dpkg = re.search(rf"\btimeout -k (\d+) (\d+) {DPKG}", call)
                if dpkg:
                    seconds += int(dpkg[1]) + int(dpkg[2])
                else:
                    found.append(f"dpkg without its own `timeout -k <s> <s>`: {call.strip()}")
            elif re.search(APT_GET, call):
                bound = re.search(rf"\btimeout -k (\d+) (\d+) {APT_GET} \$net\b", call)
                if bound:
                    seconds += int(bound[1]) + int(bound[2])
                    shortest = int(bound[2]) if shortest is None else min(shortest, int(bound[2]))
                else:
                    found.append(f"apt-get without its own `timeout -k <s> <s>` and $net: {call.strip()}")
    lock = re.search(r"DPkg::Lock::Timeout=(\d+)", net)
    if lock and shortest is not None and int(lock[1]) >= shortest:
        found.append(f"the dpkg lock wait ({lock[1]} s) is not inside the {shortest} s apt-get timeout")
    if start + seconds >= deadline:
        found.append(
            f"the apt-get and dpkg timeouts with their kill grace end {start} + {seconds} = {start + seconds} s into the job, not under"
            f" the {deadline} s job deadline"
        )
    wait = re.search(r"- name: Wait for the GL libraries\n(?:(?!    - ).*\n)*", action)
    loop = re.compile(
        r'until \[ -f "\$RUNNER_TEMP/apt\.status" \] \|\| \[ \$\(\( \$\(date \+%s\) - JOB_START \)\) -ge "\$gl_deadline" \]; do'
    )
    if not wait or f"gl_deadline={deadline}\n" not in wait[0] or not loop.search(wait[0]):
        found.append(f"the GL wait does not end at the {deadline} s job deadline counted from JOB_START")
    return found


class EveryJobStopsAtTheLimitTest(unittest.TestCase):
    def test_every_job_in_every_workflow_has_the_limit(self):
        self.assertTrue(workflow_files(REPO), "no workflow found: the scan glob is wrong")
        self.assertEqual([], violations(REPO, int(shards.budgets()["job-limit-minutes"])))

    def scan(self, jobs: str) -> list[str]:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / ".github/workflows/fixture.yml"
            path.parent.mkdir(parents=True)
            path.write_text("name: fixture\non: push\njobs:\n" + jobs)
            return violations(Path(tmp), 5)

    def test_a_job_without_a_limit_fails(self):
        found = self.scan("  a:\n    runs-on: ubuntu-latest\n    steps:\n      - run: true\n")
        self.assertEqual(1, len(found))
        self.assertIn("job a has no `timeout-minutes: 5`", found[0])

    def test_a_longer_limit_fails(self):
        found = self.scan("  a:\n    timeout-minutes: 6\n    runs-on: ubuntu-latest\n")
        self.assertEqual(1, len(found))
        self.assertIn("`timeout-minutes: 6`, not 5", found[0])

    def test_a_limit_on_a_step_does_not_count_for_the_job(self):
        found = self.scan("  a:\n    runs-on: ubuntu-latest\n    steps:\n      - run: true\n        timeout-minutes: 5\n")
        self.assertEqual(1, len(found))

    def test_the_limit_on_every_job_passes_and_a_comment_after_it_is_fine(self):
        jobs = "  a:\n    timeout-minutes: 5 # why\n    runs-on: x\n  b:\n    runs-on: x\n    timeout-minutes: 5\n"
        self.assertEqual([], self.scan(jobs))

    def test_a_second_job_is_judged_by_its_own_limit(self):
        found = self.scan("  a:\n    timeout-minutes: 5\n    runs-on: x\n  b:\n    runs-on: x\n")
        self.assertEqual(1, len(found))
        self.assertIn("job b", found[0])


class ShardsFitTheBudgetTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server, cls.client, cls.environments = shards.scan()
        # A line a landing wrote counts once enough runs bear it out: until then its class is the default here, so that one noisy
        # run never turns main red (tools/landing_weights.py, #2780).
        cls.client_weights = shards.settled_weights(REPO / shards.CLIENT.weights_file)
        cls.server_weights = shards.settled_weights(REPO / shards.SERVER.weights_file)
        cls.budget = shards.budgets()

    def test_the_budgets_keep_the_worst_job_under_the_worst_seconds_on_a_slow_runner(self):
        # Setup and start-up (measured, in ci-budget.txt) plus the shard's tests, all slower by the factor, under the worst-job seconds,
        # which are under the job limit.
        b = self.budget
        factor = b["slow-runner-factor"]
        self.assertLess(b["worst-job-seconds"], b["job-limit-minutes"] * 60)
        self.assertLessEqual((b["client-overhead-seconds"] + b["client-shard-seconds"]) * factor, b["worst-job-seconds"])
        self.assertLessEqual((b["server-overhead-seconds"] + 1.55 * b["server-shard-seconds"]) * factor, b["worst-job-seconds"])
        self.assertLessEqual((b["tool-part-overhead-seconds"] + b["tool-part-seconds"]) * factor, b["worst-job-seconds"])

    # What runs after the client action's run step, at the measured speed: the heap and artifact post steps and the runner's teardown.
    POST_STEP_SECONDS = 30

    def test_the_client_actions_deadline_counts_from_the_job_start_and_ends_the_run_before_the_limit_kills_it(self):
        action = (REPO / ".github/actions/client-gametest/action.yml").read_text()
        deadline = int(re.search(r"^\s+job_deadline=(\d+)$", action, re.M)[1])
        self.assertEqual(self.budget["client-deadline-seconds"], deadline)
        limit = self.budget["job-limit-minutes"] * 60
        self.assertLessEqual(deadline + self.POST_STEP_SECONDS, limit)
        # The run step reads the job's start, and what calls the action passes it from the job's first step.
        self.assertIn("setup_seconds=$(( $(date +%s) - JOB_START ))", action)
        self.assertIn("max_seconds=$((job_deadline - setup_seconds))", action)
        for workflow in ("client-tests.yml", "record-evidence.yml"):
            text = (REPO / ".github/workflows" / workflow).read_text()
            self.assertIn("job-start: ${{ env.JOB_START }}", text, workflow)
            self.assertRegex(text, r'echo "JOB_START=\$\((date \+%s|\( \$\(date \+%s\) - \$\{worker:-0\} \))\)" >> "\$GITHUB_ENV"', workflow)
        # And it does not end a shard that would still finish inside the worst-job seconds on a slow runner: the job's setup, start-up
        # and the budget's tests, all slower by the factor, fit the deadline with the margin to spare (#1695).
        slow_job = (self.budget["client-overhead-seconds"] + self.budget["client-shard-seconds"]) * self.budget["slow-runner-factor"]
        margin = self.budget["client-deadline-margin-seconds"]
        self.assertLessEqual(
            slow_job + margin,
            deadline,
            f"a full client shard on a slow runner takes {slow_job:.0f} s, not {margin:.0f} s under the {deadline} s deadline: lower"
            " client-shard-seconds and raise CLIENT_SHARDS (#1695)",
        )
        # At the measured speed (1.0x) a full shard leaves at least 30 s of the limit.
        self.assertLessEqual(self.budget["client-overhead-seconds"] + self.budget["client-shard-seconds"] + 30, limit)

    def test_nothing_before_the_run_step_outlasts_the_client_deadline(self):
        # Seven shards of batch PR #1863 waited 250 s for an apt install that never finished, and the job limit cancelled them with
        # no message (#1866): the setup steps, not only the tests, must end by the deadline.
        action = (REPO / ".github/actions/client-gametest/action.yml").read_text()
        budget = self.budget
        self.assertEqual(
            [], unbounded_setup(action, int(budget["client-deadline-seconds"]), int(budget["client-apt-start-seconds"]))
        )
        # A mirror that trickles the mesa upgrade hit the post-update bound on 6 of 273 shards (#1873) and 9 of 82 (#2084): after the
        # update the files come from the speed-floored fetch and the install downloads nothing; a failed fetch falls back to the mirror,
        # after a dpkg that finishes an unpack the bound cut. The update fetches only the lists the GL packages need, since a full one
        # ran past its bound on 2 of 82 shards (#2095). The image's index goes stale on every mesa security update, so the update comes
        # before any install, and a mirror too slow for it gives way to archive.ubuntu.com (#2157). The fixtures below are copies, so
        # this checks the action itself.
        script = action[action.index('setsid nohup bash -c \''):]
        first = re.search(rf"{APT_GET} .*", script)
        self.assertTrue(
            first and re.match(r"apt-get \$net \$slim update;", first[0]),
            f"the first apt-get call is not the slim update, so a stale image index 404s first: {first and first[0]}",
        )
        fetched = re.search(
            r'slim=\$\(tools/ci-gl-sources\.sh "\$RUNNER_TEMP/[\w-]+"\) \\\n'
            r"\s*&& sudo timeout -k \d+ \d+ apt-get \$net \$slim update; \} \\\n"
            r'\s*\|\| \{ mark "[^"]*" \\\n'
            r'\s*&& slim=\$\(tools/ci-gl-sources\.sh "\$RUNNER_TEMP/[\w-]+" http://archive\.ubuntu\.com/ubuntu/\) \\\n'
            r"\s*&& sudo timeout -k \d+ \d+ apt-get \$net \$slim update \\\n"
            r'\s*&& opts=\$\(tools/ci-gl-sources\.sh --with-image "\$RUNNER_TEMP/[\w-]+"\); \}; \} \\\n'
            r'\s*&& mark "fetch" && GL_FETCH_APT_OPTS=\$opts timeout -k \d+ \d+ tools/ci-gl-fetch\.sh \$pkgs \\\n(?:.*\\\n)*?'
            r".*apt-get \$net \$opts install -y --no-download ",
            action,
        )
        self.assertTrue(
            fetched,
            "the update does not take tools/ci-gl-sources.sh's options, has no retry from archive.ubuntu.com whose index the fetch and"
            " the install then read, or the install after it does not take the fetched files with --no-download",
        )
        retry = re.search(r"finish_unpacked \\\n\s*&& sudo timeout -k (\d+) (\d+) sh -c \"[^\n]*apt-get \$net \$opts install ", action)
        self.assertTrue(retry, "the GL install has no fallback after the post-update install")
        # The wait for a cut-off install's lock (#2815) ends at a time from the job's start, so the sum above does not hold
        # it: the dpkg and apt-get calls after it still end under the deadline at their bounds, and at their measured cost
        # the client still starts and a full shard's tests still fit.
        lock = int(re.search(r"^\s+lock_deadline=(\d+)$", action, re.M)[1])
        dpkg = re.search(rf"timeout -k (\d+) (\d+) {DPKG}", script)
        after = sum(map(int, dpkg.groups())) + sum(map(int, retry.groups()))
        deadline = budget["client-deadline-seconds"]
        self.assertLess(lock + after, deadline, f"a lock wait to {lock} s leaves no room for the {after} s of calls after it")
        rest = ("client-gl-repair-seconds", "client-start-up-seconds", "client-shard-seconds")
        self.assertLess(
            lock + sum(budget[key] for key in rest),
            deadline,
            f"a lock wait to {lock} s plus {' + '.join(rest)} passes the {deadline} s deadline: lower lock_deadline",
        )

    BOUNDED = (
        '          net="-o Acquire::http::Timeout=15 -o Acquire::https::Timeout=15 -o DPkg::Lock::Timeout=20"\n'
        "        sudo timeout -k 5 45 apt-get $net install -y \\\n"
        "          || { sudo timeout -k 5 30 apt-get $net update && sudo timeout -k 5 45 apt-get $net install -y; }\n"
        "          || { sudo timeout -k 5 20 dpkg --configure -a && sudo timeout -k 5 45 apt-get $net install -y; }\n"
        "    - name: Wait for the GL libraries\n"
        "      run: |\n"
        "        gl_deadline=270\n"
        '        until [ -f "$RUNNER_TEMP/apt.status" ] || [ $(( $(date +%s) - JOB_START )) -ge "$gl_deadline" ]; do\n'
    )

    def test_an_unbounded_gl_install_or_wait_fails(self):
        # The action's steps as they were on #1863's run.
        old = (
            "        sudo apt-get install -y $pkgs \\\n"
            "          || { sudo apt-get update && sudo apt-get install -y $pkgs; } || status=$?\n"
            "    - name: Wait for the GL libraries\n"
            "      run: |\n"
            "        for _ in $(seq 1 150); do\n"
            "    - name: Next\n"
        )
        found = unbounded_setup(old, 270, 44)
        self.assertEqual(7, len(found), found)
        self.assertIn("GL wait", found[-1])
        self.assertEqual([], unbounded_setup(self.BOUNDED, 270, 44))
        # 185 s of bounds and 5 s of kill grace on each of the five calls, after a 44 s start.
        self.assertIn("end 44 + 210 = 254 s into the job", unbounded_setup(self.BOUNDED, 254, 44)[0])
        # The GL fetch counts with its bound, and fails without one.
        fetch = "          && timeout -k 5 60 tools/ci-gl-fetch.sh $pkgs \\\n"
        self.assertIn("end 44 + 275 = 319 s", unbounded_setup(self.BOUNDED + fetch, 270, 44)[0])
        unbounded = unbounded_setup(self.BOUNDED + fetch.replace("timeout -k 5 60 ", ""), 270, 44)
        self.assertTrue(any("the GL fetch without" in f for f in unbounded), unbounded)
        # Calls that share one `timeout` count its bound once, and each still takes $net.
        shared = '        sudo timeout -k 5 30 sh -c "apt-get $net install -y a && apt-get $net install -y b"\n'
        self.assertIn("end 44 + 245 = 289 s", unbounded_setup(self.BOUNDED + shared, 270, 44)[0])
        found = unbounded_setup(self.BOUNDED + shared.replace("&& apt-get $net", "&& apt-get"), 320, 44)
        self.assertTrue(any("under a shared" in f for f in found), found)
        # A dpkg-query or apt-get-like name is not a call the scan bounds.
        self.assertEqual([], unbounded_setup(self.BOUNDED + "        dpkg-query -W libegl1\n", 270, 44))

    def test_a_weakened_bound_fails(self):
        for label, old, new, message in (
            ("no kill", "timeout -k 5 30 apt-get $net update", "timeout 30 apt-get $net update", "without its own"),
            ("in a comment", "sudo timeout -k 5 45 apt-get $net install -y \\", "sudo apt-get install -y # timeout -k 5 45 apt-get $net", "without its own"),
            ("dpkg unbounded", "sudo timeout -k 5 20 dpkg --configure -a", "sudo dpkg --configure -a", "dpkg without"),
            ("no lock wait", " -o DPkg::Lock::Timeout=20", "", "no DPkg::Lock::Timeout"),
            ("lock wait too long", "DPkg::Lock::Timeout=20", "DPkg::Lock::Timeout=30", "not inside"),
            ("no network timeout", "-o Acquire::https::Timeout=15 ", "", "no Acquire::https::Timeout"),
            ("no deadline clause", ' || [ $(( $(date +%s) - JOB_START )) -ge "$gl_deadline" ]', "", "GL wait"),
        ):
            with self.subTest(label):
                self.assertIn(old, self.BOUNDED)
                found = unbounded_setup(self.BOUNDED.replace(old, new), 270, 44)
                self.assertTrue(any(message in f for f in found), found)

    def test_the_client_overhead_is_the_measured_one(self):
        # gradle/client-overhead.txt is generated from job logs with the weights (tools/client_weights.py). The budget's overhead is at
        # least the typical shard's, and the slow-runner factor covers the slow tail: a hand-picked 80 s let shards run out of time when
        # the measured median was 85 s (#1695).
        measured = shards.parse_weights(REPO / "gradle/client-overhead.txt")
        overhead, factor = self.budget["client-overhead-seconds"], self.budget["slow-runner-factor"]
        self.assertGreaterEqual(overhead, measured["p50"], f"client-overhead-seconds is under the measured p50 of {measured['p50']} s")
        self.assertGreaterEqual(
            overhead * factor,
            measured["p90"],
            f"client-overhead-seconds at the slow-runner factor is under the measured p90 of {measured['p90']} s",
        )

    def test_an_unlisted_client_class_counts_the_same_in_the_scan_and_the_mirror(self):
        scan = re.search(r"const val DEFAULT_CLIENT_WEIGHT = (\d+)", (REPO / "gradle/gametest.gradle.kts").read_text())
        self.assertIsNotNone(scan, "GametestScan no longer declares DEFAULT_CLIENT_WEIGHT")
        self.assertEqual(int(scan[1]), shards.DEFAULT_CLIENT_WEIGHT)
        self.assertEqual(shards.weight_of("test.UnlistedClientTest", {}, shards.DEFAULT_CLIENT_WEIGHT), 60)

    def test_no_client_class_outweighs_a_client_shard(self):
        budget = self.budget["client-shard-seconds"]
        heavy = {
            c.rsplit(".", 1)[-1]: shards.weight_of(c, self.client_weights, shards.DEFAULT_CLIENT_WEIGHT)
            for c in self.client
            if shards.weight_of(c, self.client_weights, shards.DEFAULT_CLIENT_WEIGHT) > budget
        }
        self.assertEqual({}, heavy, f"split these client classes or speed them up: a shard holds at most {budget} s (#1574)")

    def test_no_server_class_outweighs_a_build_shard(self):
        budget = self.budget["server-shard-seconds"]
        heavy = {
            c.rsplit(".", 1)[-1]: shards.weight_of(c, self.server_weights, shards.DEFAULT_SERVER_WEIGHT)
            for c in self.server
            if shards.weight_of(c, self.server_weights, shards.DEFAULT_SERVER_WEIGHT) > budget
        }
        self.assertEqual({}, heavy, f"split these server classes: a build shard holds at most {budget} s (#1574)")

    def loads(self, suite: shards.Suite, count: int) -> list[int]:
        classes, weights = (self.client, self.client_weights) if suite is shards.CLIENT else (self.server, self.server_weights)
        return shards.suite_loads(suite, count, classes, self.environments, weights, self.budget[suite.budget_name])

    def test_the_shards_of_each_suite_are_under_the_budget(self):
        for suite in (shards.CLIENT, shards.SERVER):
            with self.subTest(suite.name):
                count = shards.shard_count(suite)
                loads = self.loads(suite, count)
                self.assertLessEqual(
                    max(loads),
                    self.budget[suite.budget_name],
                    f"{suite.count_name}={count} gives shard loads {sorted(loads)}: raise it (and the matrix) or rebalance the weights (#1574)",
                )

    def test_a_shard_count_is_not_larger_than_the_suite_needs(self):
        # One shard under the allowed spare (spare-shards, gradle/ci-budget.txt) must break the budget.
        spare = int(self.budget["spare-shards"])
        for suite in (shards.CLIENT, shards.SERVER):
            with self.subTest(suite.name):
                count = shards.shard_count(suite)
                self.assertGreater(
                    max(self.loads(suite, count - 1 - spare)),
                    self.budget[suite.budget_name],
                    f"{suite.count_name}={count - 1 - spare} would still fit {self.budget[suite.budget_name]} s, so {count} holds more than"
                    f" {spare} spare shards: lower {suite.count_name} in {suite.workflow}",
                )


def java_kloc(root: Path) -> float:
    """Thousands of lines of Java under the source sets the build's checks read (src/main, src/client, src/gametest)."""
    return sum(len(f.read_bytes().splitlines()) for d in ("main", "client", "gametest") for f in (root / "src" / d / "java").rglob("*.java")) / 1000


def checks_job_seconds(budget: dict[str, float], job: str, kloc: float) -> float:
    """A build-checks, build-style or build-health job on a slow runner: its overhead plus its tasks scaled by the Java it reads (#2020)."""
    tasks = budget[f"{job}-tasks-seconds"] * kloc / budget["build-checks-measured-kloc"]
    return (budget["build-checks-overhead-seconds"] + tasks) * budget["slow-runner-factor"]


class GradleChecksJobsFitTest(unittest.TestCase):
    """build-checks ran out of its five minutes on PR #2019 (#2020): it and the other JOBS hold the build's checks, and each must fit the
    worst-job seconds as the Java they read grows, so growth fails here before it fails a push."""

    JOBS = ("build-checks", "build-style", "build-health", "compile-checks-main", "compile-checks-gametest")

    def test_each_checks_job_fits_the_worst_job_seconds_for_the_java_in_the_tree(self):
        budget = shards.budgets()
        kloc = java_kloc(REPO)
        self.assertGreater(kloc, 100, "no Java found: the scan is wrong")
        for job in self.JOBS:
            with self.subTest(job):
                seconds = checks_job_seconds(budget, job, kloc)
                self.assertLessEqual(
                    seconds,
                    budget["worst-job-seconds"],
                    f"{job} would take {seconds:.0f} s on a slow runner with {kloc:.0f} thousand lines of Java: cut it into more jobs or"
                    " re-measure its seconds in gradle/ci-budget.txt (#2020, ADR 0115)",
                )

    def test_more_java_fails_the_budget(self):
        budget = shards.budgets()
        measured = budget["build-checks-measured-kloc"]
        self.assertLessEqual(checks_job_seconds(budget, "build-checks", measured), budget["worst-job-seconds"])
        self.assertGreater(checks_job_seconds(budget, "build-checks", 3 * measured), budget["worst-job-seconds"])

    def test_the_budgeted_jobs_are_the_workflows(self):
        workflow = (REPO / ".github/workflows/ci.yml").read_text()
        for job in self.JOBS:
            with self.subTest(job):
                self.assertIn(f"    name: {job}\n", workflow)

    def test_the_kloc_counts_lines_of_java_under_the_three_source_sets_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for rel, lines in (("src/main/java/A.java", 600), ("src/gametest/java/x/B.java", 400), ("src/main/resources/C.java", 999), ("tools/D.java", 999)):
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                (root / rel).write_text("x\n" * lines)
            self.assertEqual(1.0, java_kloc(root))


if __name__ == "__main__":
    unittest.main()
