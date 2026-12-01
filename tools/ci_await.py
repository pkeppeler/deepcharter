#!/usr/bin/env python3
"""Usage: tools/py tools/ci_await.py step <job> <step> --timeout S [--delay D]
       tools/py tools/ci_await.py artifact <job> <artifact> --timeout S

Waits, inside a GitHub Actions run, for another job of the same run (#1801, ADR 0128):

  step      until the job `<job>` has finished the step named `<step>` with success, or has finished whole with success. The
            client-tests.yml gate job waits here for `client-compile`'s main-and-client compile, so the client shards start while the
            gametest source set still compiles and do their setup in that time instead of after the compile job ends.
            `--delay D` waits D seconds more after the step: a shard that set up before the artifact came would idle inside
            its own five minutes (ADR 0115), so the gate holds the shards back by about the shortest gametest compile.
  artifact  until the artifact `<artifact>` exists and was made by the job's current attempt (created no earlier than the job
            started), so a shard downloads it the moment it is uploaded, not when the compile job's post steps end. A re-run's
            stale artifact from an earlier attempt is not taken.

Either fails at once, with a message naming the job, when the job finishes without it (the compile job failed or was cancelled), and
after `--timeout` seconds otherwise. Reads GITHUB_API_URL, GITHUB_REPOSITORY, GITHUB_RUN_ID and GITHUB_TOKEN (the job needs
`actions: read`). Polls every POLL_SECONDS: a few dozen REST calls per wait, far inside the token's hourly limit."""
import argparse
import functools
import json
import os
import sys
import time
import urllib.parse
import urllib.request
from collections.abc import Callable
from datetime import datetime

POLL_SECONDS = 3

Fetch = Callable[[str], dict]


class Gone(Exception):
    """The job finished, or the wait ran out, without what was awaited."""


def github_fetch(path: str) -> dict:
    url = f"{os.environ['GITHUB_API_URL']}/repos/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}/{path}"
    request = urllib.request.Request(url, headers={
        "Authorization": f"Bearer {os.environ['GITHUB_TOKEN']}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
    })
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.load(response)


def find_job(fetch: Fetch, name: str) -> dict | None:
    """The latest attempt of the run's job called `name`, or None while it is not listed yet."""
    jobs = fetch("jobs?filter=latest&per_page=100")["jobs"]
    return next((job for job in jobs if job["name"] == name), None)


def stamp(text: str) -> datetime:
    return datetime.fromisoformat(text.replace("Z", "+00:00"))


def step_done(fetch: Fetch, job_name: str, step_name: str) -> bool:
    job = find_job(fetch, job_name)
    if job is None:
        return False
    if job["status"] == "completed":
        if job["conclusion"] == "success":
            return True
        raise Gone(f"{job_name} finished as '{job['conclusion']}' before its step '{step_name}' succeeded")
    for step in job.get("steps") or []:
        if step["name"] == step_name and step["status"] == "completed":
            if step["conclusion"] == "success":
                return True
            raise Gone(f"{job_name}'s step '{step_name}' finished as '{step['conclusion']}'")
    return False


def artifact_ready(fetch: Fetch, job_name: str, artifact: str) -> bool:
    job = find_job(fetch, job_name)
    if job is None or not job.get("started_at"):
        return False
    started = stamp(job["started_at"])
    found = fetch(f"artifacts?name={urllib.parse.quote(artifact)}&per_page=100")["artifacts"]
    if any(not a.get("expired") and stamp(a["created_at"]) >= started for a in found):
        return True
    if job["status"] == "completed":
        raise Gone(f"{job_name} finished as '{job['conclusion']}' without uploading {artifact}")
    return False


def wait(ready: Callable[[], bool], timeout: float, sleep: Callable[[float], None],
         clock: Callable[[], float] = time.monotonic) -> float:
    """Polls `ready` until it is true and returns the seconds waited; raises Gone after `timeout` seconds."""
    start = clock()
    while not ready():
        waited = clock() - start
        if waited >= timeout:
            raise Gone(f"it had not come after {waited:.0f} s")
        sleep(POLL_SECONDS)
    return clock() - start


def main(argv: list[str], fetch: Fetch = github_fetch, sleep: Callable[[float], None] = time.sleep) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("kind", choices=("step", "artifact"))
    parser.add_argument("job")
    parser.add_argument("target")
    parser.add_argument("--timeout", type=float, required=True)
    parser.add_argument("--delay", type=float, default=0)
    args = parser.parse_args(argv)
    if args.kind == "step":
        what, check = f"success of {args.job}'s step '{args.target}'", step_done
    else:
        what, check = f"artifact {args.target} from {args.job}", artifact_ready
    try:
        waited = wait(functools.partial(check, fetch, args.job, args.target), args.timeout, sleep)
    except Gone as gone:
        print(f"::error::Waited for the {what}, but {gone}. Read {args.job}'s log.")
        return 1
    print(f"Waited {waited:.0f} s for the {what}.")
    if args.delay:
        print(f"Waiting {args.delay:.0f} s more before releasing the jobs that need this one.")
        sleep(args.delay)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
