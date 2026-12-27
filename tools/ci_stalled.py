#!/usr/bin/env python3
"""Usage: tools/py tools/ci_stalled.py <shard-count>

Decides which client shards of this run get a second try (#2670, ADR 0303). Runs in client-tests.yml's client-gametest-stalls job, only
when a shard did not succeed. `judge` is the whole rule. It looks for a real failure first: any line of FAILED, which no green log has.
What is left is a stall only when the log is whole and shows that GitHub held up the set-up:

  the tests began     the client action ended the run at its deadline, its set-up took client-stalled-setup-seconds or more
                      (gradle/ci-budget.txt), and the game still wrote to its log in the last QUIET_SECONDS.
  no test began       the job failed in "Set up job", could not download an action, or lasted that many seconds without reaching the tests.

Everything else stays red at once: a failed test, a crash, a hang, a shard too heavy after a usual set-up, a set-up step that failed
fast, and a job whose log cannot be read or has no end.

Appends to GITHUB_OUTPUT `again=[12,58]`, the matrix of the second try, and `stalled=12, 58` for the aggregate's message. Both are empty,
so there is no second try, when any failed shard is not stalled (the run is red whatever the others do) or more than client-again-shards
of them are. Exits 1, with the same effect, when the run's jobs cannot be read.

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

sys.path.insert(0, str(Path(__file__).resolve().parent))

import ci_await  # noqa: E402
import ci_shards  # noqa: E402

SHARD = re.compile(r"client-gametest-shard (\d+)")
TRIES = 6
QUIET_SECONDS = 60

# What the client action's run step prints (.github/actions/client-gametest; test_ci_stalled.py holds the two together). The log also
# echoes the step's script, where a `$` stands in place of the numbers.
SET_UP = re.compile(r"Z Setup before this step took (\d+) s;")
OUT_OF_TIME = re.compile(r"Z ##\[error\]Client GameTests out of time: \d+ s of setup")
TESTS_BEGAN = re.compile(r"Z > Task :runClientGameTest\b|\(ClientTestLog\) CLIENT-GAMETEST START ")
GAME_LINE = re.compile(r"Z \[\d\d:\d\d:\d\d\] \[")
# The runner's last words in every job's log, a cancelled one's too: without them the log is cut short.
END = re.compile(r"Z Cleaning up orphan processes")
# Fabric's runner reports a failed test first; the crash and Gradle's lines follow seconds later, or never when the shutdown hangs.
FAILED = re.compile(
    r"/(?:ERROR|FATAL)\] \(fabric-client-gametest-api-v1\)|Encountered an unexpected exception|Exception stopping the server"
    r"|Minecraft has crashed!|---- Minecraft Crash Report ----|CLIENT-GAMETEST TIMEOUT |:runClientGameTest FAILED|Z BUILD FAILED"
    r"|fatal error has been detected by the Java Runtime|OutOfMemoryError"
)
NO_DOWNLOAD = re.compile(r"Failed to download (?:action|archive)")


def judge(job: dict, log: str, limit: float) -> tuple[bool, str]:
    """Whether this failed job of the run was stalled, and why or why not."""
    lines = log.splitlines()
    failed = next((line for line in lines if FAILED.search(line)), None)
    if failed:
        return False, f"a test failed or the game crashed: {failed.split('Z ', 1)[-1].strip()[:160]}"
    set_up = SET_UP.search(log)
    if set_up is None:
        return judge_unbegun(job, log, limit)
    if not END.search(log):
        return False, "its log is cut short"
    seconds = int(set_up[1])
    ended = next((line for line in lines if OUT_OF_TIME.search(line)), None)
    if ended is None:
        return False, "it did not end at the client action's deadline"
    if seconds < limit:
        return False, f"it ran out of time after a usual set-up of {seconds} s (stalled is {limit:.0f} s or more): too heavy, or a slow runner"
    # The game's last line before the deadline, or the step's start when it wrote none.
    alive = [line for line in lines[: lines.index(ended)] if GAME_LINE.search(line) or SET_UP.search(line)]
    quiet = (written(ended) - written(alive[-1])).total_seconds()
    if quiet >= QUIET_SECONDS:
        return False, f"the game wrote nothing for {quiet:.0f} s before the time ran out: a hang"
    return True, f"its set-up took {seconds} s, and it ran out of time with no test failed"


def judge_unbegun(job: dict, log: str, limit: float) -> tuple[bool, str]:
    """A job whose run step never began."""
    if not log.strip():
        return False, "its log is empty, so nothing shows what happened"
    if TESTS_BEGAN.search(log):
        return False, "its tests ran, but the log does not say how long the set-up took"
    if any(step["name"] == "Set up job" and step["conclusion"] != "success" for step in job.get("steps") or []):
        return True, "GitHub could not set up its job"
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


def finished_shards(fetch: ci_await.Fetch, count: int) -> dict[int, dict]:
    """The run's shard jobs by number: all `count` of them, each finished. The listing can lag behind the jobs."""
    found = {int(m[1]): job for job in ci_await.list_jobs(fetch) if (m := SHARD.fullmatch(job["name"]))}
    if sorted(found) != list(range(1, count + 1)):
        raise ci_await.Transient(f"the run lists {len(found)} client shards, not 1 to {count}")
    running = [number for number, job in found.items() if job["status"] != "completed"]
    if running:
        raise ci_await.Transient(f"the run lists client shards {running} as unfinished")
    return found


def main(argv: list[str], fetch: ci_await.Fetch = ci_await.github_fetch, log_of: Callable[[int], str] = fetch_log,
         sleep: Callable[[float], None] = time.sleep) -> int:
    if len(argv) != 1 or not argv[0].isdigit():
        print(__doc__.splitlines()[0], file=sys.stderr)
        return 2
    budget = ci_shards.budgets()
    limit, most = budget["client-stalled-setup-seconds"], int(budget["client-again-shards"])
    try:
        shards = patiently(lambda: finished_shards(fetch, int(argv[0])), sleep)
    except ci_await.Gone as gone:
        print(f"::error::Could not read the client shards of this run, so none gets a second try: {gone}")
        return 1
    stalled, real = [], []
    for number, job in sorted(shards.items()):
        if job["conclusion"] == "success":
            continue
        try:
            verdict, why = judge(job, patiently(lambda: log_of(job["id"]), sleep), limit)
        except ci_await.Gone as gone:
            verdict, why = False, f"its log could not be read: {gone}"
        (stalled if verdict else real).append(number)
        print(f"client-gametest-shard {number}: {'STALLED' if verdict else 'RED'}, {why}")
    again = [] if real or len(stalled) > most else stalled
    if again:
        print(f"::notice title=stalled client shards::{listed(again)} ran out of time in the set-up and get one more try")
    elif real:
        print(f"No second try: {listed(real)} did not stall, so the run is red.")
    elif stalled:
        print(f"No second try: {len(stalled)} shards stalled, more than the {most} a run repeats. Re-run the whole run when GitHub is well.")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
        output.write(f"again={json.dumps(again) if again else ''}\nstalled={listed(again)}\n")
    return 0


def listed(numbers: list[int]) -> str:
    return ", ".join(map(str, numbers))


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
