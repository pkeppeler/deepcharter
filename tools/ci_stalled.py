#!/usr/bin/env python3
"""Usage: tools/py tools/ci_stalled.py client|ci <shard-count> [<second-tries>]

Decides which jobs of this run get another try (#2670, #2697, #2755, ADR 0303): the client shards (client-tests.yml's
client-gametest-stalls jobs), or the server shards and the other jobs of ci.yml that take the compile job's output (its ci-stalls
jobs). It runs only when one of them did not succeed. Without <second-tries> it judges the first tries. With them, the `stalled` output
of that first call, it judges the second tries of those jobs, for a third. A second try has the first one's name, so it is the listed
job of that name that was not skipped and has the highest id, and there must be two: else the listing lags. `judge` is the whole rule, for each `Kind` of job. It looks for a real failure first: any line of the kind's
`failed`, which no green log has. What is left is a stall only when the log is whole and shows that GitHub held up the set-up:

  the work began      the job ran out of time (the client action's deadline, or GitHub's cancellation at the job's limit), its set-up took
                      stalled-setup-seconds or more (gradle/ci-budget.txt), and it still wrote to its log in the kind's last `quiet` seconds.
  it never began      the job failed in "Set up job", both tries of a checkout failed, an action or a download of our own could not be
                      fetched, or it lasted that many seconds without reaching its work.

Everything else stays red at once: a failed test, a crash, a hang, a job too heavy after a usual set-up, a set-up step that failed
fast, and a job whose log cannot be read or has no end.

Appends to GITHUB_OUTPUT one line per job name, the next try's matrix (`build-shard=[12,14]`) or `true` for a job without a number,
and `stalled=build-shard 12, build-shard 14` for the aggregate's message. All are empty, so there is no further try, when any failed job
is not stalled (the run is red whatever the others do) or more than the suite's limit of them are. Exits 1, with the same effect, when
the run's jobs cannot be read.

Reads the same environment as tools/ci_await.py; the job needs `actions: read`."""
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from collections.abc import Callable
from datetime import datetime
from pathlib import Path
from typing import NamedTuple

sys.path.insert(0, str(Path(__file__).resolve().parent))

import ci_await  # noqa: E402
import ci_shards  # noqa: E402

TRIES = 6
JOB_LIMIT_SECONDS = ci_shards.budgets()["job-limit-minutes"] * 60

GAME_LINE = r"Z \[\d\d:\d\d:\d\d\] \["
# The runner's last words in every job's log, a cancelled one's too: without them the log is cut short.
END = re.compile(r"Z Cleaning up orphan processes")
CRASHED = (
    r"Encountered an unexpected exception|Exception stopping the server|Minecraft has crashed!|---- Minecraft Crash Report ----"
    r"|Z > Task :\S+ FAILED|Z BUILD FAILED|fatal error has been detected by the Java Runtime|OutOfMemoryError"
)


class Kind(NamedTuple):
    """What the log of one kind of job says; test_ci_stalled.py holds the patterns to the workflows and actions that print it."""

    began: re.Pattern  # the step that does the work starts; a group holds the set-up's seconds when the job measured them itself
    ran: re.Pattern  # the work is under way, whatever `began` says
    alive: re.Pattern  # a line that only running work writes
    quiet: int  # seconds without one that make a hang
    out_of_time: re.Pattern
    at_job_limit: bool  # `out_of_time` is GitHub's cancellation, which means the limit only once the job has lasted that long
    failed: re.Pattern


# The client action ends its own run (.github/actions/client-gametest). The log also echoes that step's script, where a `$` stands in
# place of the numbers. Fabric's runner reports a failed test first; the crash and Gradle's lines follow seconds later, or never when the
# shutdown hangs.
CLIENT = Kind(
    began=re.compile(r"Z Setup before this step took (\d+) s;"),
    ran=re.compile(r"Z > Task :runClientGameTest\b|\(ClientTestLog\) CLIENT-GAMETEST START "),
    alive=re.compile(GAME_LINE),
    quiet=60,
    out_of_time=re.compile(r"Z ##\[error\]Client GameTests out of time: \d+ s of setup"),
    at_job_limit=False,
    failed=re.compile(rf"/(?:ERROR|FATAL)\] \(fabric-client-gametest-api-v1\)|CLIENT-GAMETEST TIMEOUT |{CRASHED}"),
)
# A job of ci.yml has no deadline of its own: GitHub cancels it at its limit, and the log says no more than that. A failed server test is
# one line of its own, minutes before Gradle's.
# The silence it allows, and the gate checks' below, is over a third longer than the longest of a green job in 36 full attempts of 12-27
# and 12-28. Here that is 55.5 s (build-shard 10, run 52125236475, whose tests made chunks); build-style had 49.
GRADLE = Kind(
    began=re.compile(r"Z ##\[group\]Run (?:tools/ci-gradle-resolve\.sh |args=\(|case \$PART in)"),
    ran=re.compile(r"Z > Task :(?!help\b)\S"),
    alive=re.compile(rf"{GAME_LINE}|Z > Task :|Z gate_checks: "),
    quiet=90,
    out_of_time=re.compile(r"Z ##\[error\]The operation was canceled\."),
    at_job_limit=True,
    failed=re.compile(rf"/ERROR\] \(Minecraft\) \S+ failed at -?\d+, |Z (?:FAIL|ERROR): |{CRASHED}"),
)
# gate_checks.py is one Gradle run whose output it keeps to itself: 133 s without a line in a green run (tool-tests-gates 18, run
# 52183937995), and never under 79 in that part.
GATES = GRADLE._replace(quiet=180)
# Error Prone on the gametest set, with the scan beside it, writes one line in the middle: the task's header. By the rule's own
# measure that is 59 s of silence on a mid-speed runner (14 s to "Configure project", run 52204342638), about 84 on one that
# takes 20. Nothing promises when the header comes: without it, 89 s and about 126, and a third over that is 168 (#2698).
CHECKED_GAMETEST = GRADLE._replace(quiet=180)


class Suite(NamedTuple):
    kinds: dict[str, Kind]  # by job name, without the number
    single: tuple[str, ...]  # the jobs besides the numbered shards, which are the first name of `kinds`
    most: str  # the line of gradle/ci-budget.txt with the most jobs of one run that get a second try


SUITES = {
    "client": Suite({"client-gametest-shard": CLIENT}, (), "client-again-shards"),
    "ci": Suite(
        {"build-shard": GRADLE, "build-checks": GRADLE, "compile-checks-gametest": CHECKED_GAMETEST, "build-style": GRADLE,
         "build-health": GRADLE, "tool-tests-gates": GATES},
        ("build-checks", "compile-checks-gametest", "build-style", "build-health", "tool-tests-gates 19", "tool-tests-gates 20", "tool-tests-gates 21"),
        "ci-again-jobs",
    ),
}
# The runner's words for an action it could not download, and ours for a download of our own (merge-main, ci-gradle-actions.sh).
NO_DOWNLOAD = re.compile(r"Failed to download (?:action|archive)|Z ##\[error\]Network failure")


def judge(kind: Kind, job: dict, log: str, limit: float) -> tuple[bool, str]:
    """Whether this failed job of the run was stalled, and why or why not."""
    lines = log.splitlines()
    failed = next((line for line in lines if kind.failed.search(line)), None)
    if failed:
        return False, f"a test failed or the game crashed: {failed.split('Z ', 1)[-1].strip()[:160]}"
    began = next((line for line in lines if kind.began.search(line)), None)
    if began is None:
        return judge_unbegun(kind, job, log, limit)
    if not END.search(log):
        return False, "its log is cut short"
    started = ci_await.stamp(job["started_at"]).replace(tzinfo=None)
    seconds = int(kind.began.search(began)[1]) if kind.began.groups else (written(began) - started).total_seconds()
    # The last such line: a checkout ended by its own time limit writes GitHub's cancellation too, long before the job's end.
    ended_at = next((number for number in reversed(range(len(lines))) if kind.out_of_time.search(lines[number])), None)
    if ended_at is None:
        return False, "it did not run out of time"
    ended = lines[ended_at]
    lasted = (written(ended) - started).total_seconds()
    if kind.at_job_limit and lasted < JOB_LIMIT_SECONDS:
        return False, f"it was cancelled after {lasted:.0f} s, before its time limit"
    if seconds < limit:
        return False, f"it ran out of time after a usual set-up of {seconds:.0f} s (stalled is {limit:.0f} s or more): too heavy, or a slow runner"
    # The work's last line before the end, or the step's start when it wrote none.
    alive = [line for line in lines[:ended_at] if line == began or kind.alive.search(line)]
    quiet = (written(ended) - written(alive[-1])).total_seconds()
    if quiet >= kind.quiet:
        return False, f"it wrote nothing for {quiet:.0f} s before the time ran out: a hang"
    return True, f"its set-up took {seconds:.0f} s, and it ran out of time with no test failed"


def judge_unbegun(kind: Kind, job: dict, log: str, limit: float) -> tuple[bool, str]:
    """A job whose run step never began."""
    if not log.strip():
        return False, "its log is empty, so nothing shows what happened"
    if kind.ran.search(log):
        return False, "its tests ran, but the log does not say how long the set-up took"
    if any(step["name"] == "Set up job" and step["conclusion"] != "success" for step in job.get("steps") or []):
        return True, "GitHub could not set up its job"
    # A first checkout has `continue-on-error`, so the listing shows a failed one as a success: a failure here is the second try's.
    if any(step["name"].startswith("Run actions/checkout@") and step["conclusion"] == "failure" for step in job.get("steps") or []):
        return True, "a checkout failed twice, so no test began"
    if not END.search(log):
        return False, "its log is cut short, so its tests may have run"
    if NO_DOWNLOAD.search(log):
        return True, "an action could not be downloaded, so no test began"
    seconds = (ci_await.stamp(job["completed_at"]) - ci_await.stamp(job["started_at"])).total_seconds()
    if seconds >= limit:
        return True, f"it spent {seconds:.0f} s without reaching its tests"
    return False, f"a set-up step failed after {seconds:.0f} s, which is no stall"


def written(line: str) -> datetime:
    """The time the runner stamped on a log line; 26 characters hold six of its fractional digits."""
    return datetime.fromisoformat(line.lstrip("\ufeff")[:26])


def fetch_log(job_id: int, urlopen: Callable = urllib.request.urlopen) -> str:
    url = f"{os.environ['GITHUB_API_URL']}/repos/{os.environ['GITHUB_REPOSITORY']}/actions/jobs/{job_id}/logs"
    request = urllib.request.Request(url, headers={"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"})
    # Unredirected: the answer sends us to a storage host, which refuses a request that carries GitHub's token.
    request.add_unredirected_header("Authorization", f"Bearer {os.environ['GITHUB_TOKEN']}")
    try:
        with urlopen(request, timeout=30) as response:
            return response.read().decode("utf-8", "replace")
    except (urllib.error.URLError, TimeoutError, ConnectionError) as error:
        raise ci_await.Transient(f"{type(error).__name__} for the log of job {job_id}: {error}") from error


def patiently(call: Callable, sleep: Callable[[float], None]):
    """`call()`, tried up to TRIES times while the API fails for the moment."""
    for attempt in range(1, TRIES + 1):
        try:
            return call()
        except ci_await.Transient as error:
            print(f"try {attempt} of {TRIES}: {error}", flush=True)
            if attempt == TRIES:
                raise ci_await.Gone(str(error)) from error
            sleep(ci_await.POLL_SECONDS)


def finished_jobs(fetch: ci_await.Fetch, names: list[str], tries: int = 1) -> dict[str, dict]:
    """The run's jobs of these names, all of them, each finished: the newest of each name's `tries` or more. A later try is told from
    the earlier ones by its id, and a skipped job is no try. The listing can lag behind the jobs."""
    jobs = [job for job in ci_await.list_jobs(fetch) if job["name"] in names and (tries == 1 or job["conclusion"] != "skipped")]
    found = {job["name"]: job for job in sorted(jobs, key=lambda job: job["id"])}
    missing = [name for name in names if sum(job["name"] == name for job in jobs) < tries]
    if missing:
        raise ci_await.Transient(f"the run does not list {'' if tries == 1 else f'{tries} tries of '}{listed(missing)}")
    running = [name for name in names if found[name]["status"] != "completed"]
    if running:
        raise ci_await.Transient(f"the run lists {listed(running)} as unfinished")
    return found


def split(name: str) -> tuple[str, int | None]:
    """A job's name without its number, and the number."""
    base, _, number = name.rpartition(" ")
    return (base, int(number)) if number.isdigit() else (name, None)


def main(argv: list[str], fetch: ci_await.Fetch = ci_await.github_fetch, log_of: Callable[[int], str] = fetch_log,
         sleep: Callable[[float], None] = time.sleep) -> int:
    if len(argv) not in (2, 3) or argv[0] not in SUITES or not argv[1].isdigit():
        print(__doc__.splitlines()[0], file=sys.stderr)
        return 2
    suite = SUITES[argv[0]]
    budget = ci_shards.budgets()
    limit, most = budget["stalled-setup-seconds"], int(budget[suite.most])
    shard = next(iter(suite.kinds))
    names = [*(f"{shard} {number}" for number in range(1, int(argv[1]) + 1)), *suite.single]
    tries, ordinal = (1, "second") if len(argv) == 2 else (2, "third")
    if len(argv) == 3:
        before = argv[2].split(", ")
        if not set(before) <= set(names):
            print(f"::error::{argv[2]!r} names a job this run does not have", file=sys.stderr)
            return 2
        names = before
    try:
        jobs = patiently(lambda: finished_jobs(fetch, names, tries), sleep)
    except ci_await.Gone as gone:
        print(f"::error::Could not read the jobs of this run, so none gets a {ordinal} try: {gone}")
        return 1
    stalled, real = [], []
    for name in names:
        job = jobs[name]
        # compile-checks-gametest is skipped with `compile` while the other jobs of ci.yml run. A skip is no failure: ci-stalls
        # does not run when `compile` failed or was cancelled. A skipped numbered shard still counts.
        if job["conclusion"] == "success" or (job["conclusion"] == "skipped" and name in suite.single):
            continue
        try:
            verdict, why = judge(suite.kinds[split(name)[0]], job, patiently(lambda: log_of(job["id"]), sleep), limit)
        except ci_await.Gone as gone:
            verdict, why = False, f"its log could not be read: {gone}"
        (stalled if verdict else real).append(name)
        print(f"{name}: {'STALLED' if verdict else 'RED'}, {why}")
    again = [] if real or len(stalled) > most else stalled
    if again:
        print(f"::notice title=stalled jobs::{listed(again)} ran out of time in the set-up and get one more try")
    elif real:
        print(f"No {ordinal} try: {listed(real)} did not stall, so the run is red.")
    elif stalled:
        print(f"No {ordinal} try: {len(stalled)} jobs stalled, more than the {most} a run repeats. Re-run the whole run when GitHub is well.")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
        for base in suite.kinds:
            numbers = [split(name)[1] for name in again if split(name)[0] == base]
            output.write(f"{base}={'' if not numbers else 'true' if numbers == [None] else json.dumps(numbers)}\n")
        output.write(f"stalled={listed(again)}\n")
    return 0


def listed(names: list[str]) -> str:
    return ", ".join(names)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
