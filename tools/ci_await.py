#!/usr/bin/env python3
"""Usage: tools/py tools/ci_await.py step <job> <step> --timeout S [--delay D]
       tools/py tools/ci_await.py artifact <job> <artifact> --timeout S

Waits, inside a GitHub Actions run, for another job of the same run (#1801, ADR 0128):

  step      until the job `<job>` has finished the step named `<step>` with success, or has finished whole with success. The
            client-tests.yml gate job waits here for `client-compile`'s main-and-client compile, so the client shards start while the
            gametest source set still compiles and do their setup in that time instead of after the compile job ends.
            `--delay D` waits D seconds more after the step: a shard that set up before the artifact came would idle inside
            its own five minutes (ADR 0115), so the gate holds the shards back by about the shortest gametest compile. A job that
            has already finished (a re-run) has its artifact up, so there is nothing to hold back and no delay.
  artifact  until the artifact `<artifact>` exists and was made by the job's current attempt (created no earlier than the job
            started), so a shard downloads it the moment it is uploaded, not when the compile job's post steps end. A re-run's
            stale artifact from an earlier attempt is not taken.

Either fails at once, with a message naming the job, when the job finishes without it (the compile job failed or was cancelled), and
after `--timeout` seconds otherwise. A failed API call (a 403 or 429 rate limit, a 5xx, a network error or timeout) counts as a poll
that saw nothing, up to MAX_API_FAILURES in a row; then the wait fails, naming the job and the last error. A 401 or 404 fails at once.

Reads GITHUB_API_URL, GITHUB_REPOSITORY, GITHUB_RUN_ID and GITHUB_TOKEN (the job needs `actions: read`). The token allows 1,000
REST calls an hour per repository, shared by every run. A poll every POLL_SECONDS makes one call (a jobs listing makes one more
for each further page of PER_PAGE it has to read to reach the job): the gate's jobs listing (about 12
over its 60 s wait), and a shard's artifacts listing, plus the jobs listing once to learn the job's start and every JOB_CHECK_EVERY
polls to see whether it failed (about 10 calls over a first-wave shard's wait of up to 40 s, 2 for a shard that starts after the
upload). That is about 45 calls for a 3-shard PR run and about 185 for a full run of 85 shards."""
import argparse
import json
import os
import socket
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections.abc import Callable, Iterator
from datetime import datetime

POLL_SECONDS = 5
JOB_CHECK_EVERY = 3
MAX_API_FAILURES = 5
PER_PAGE = 100
JOBS_PATH = f"jobs?filter=latest&per_page={PER_PAGE}"

Fetch = Callable[[str], dict]


class Gone(Exception):
    """The job finished, or the wait ran out, without what was awaited, or the API refused for good."""


class Transient(Exception):
    """One API call failed in a way the next poll may not: a rate limit, a 5xx, a network error or timeout."""


def github_fetch(path: str, urlopen: Callable = urllib.request.urlopen) -> dict:
    url = f"{os.environ['GITHUB_API_URL']}/repos/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}/{path}"
    request = urllib.request.Request(url, headers={
        "Authorization": f"Bearer {os.environ['GITHUB_TOKEN']}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
    })
    try:
        with urlopen(request, timeout=20) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        error.close()
        if error.code in (403, 429) or error.code >= 500:
            raise Transient(f"HTTP {error.code} from {path}") from error
        raise Gone(f"the API answered HTTP {error.code} for {path} (the job needs `actions: read`)") from error
    except (urllib.error.URLError, socket.timeout, TimeoutError, ConnectionError) as error:
        raise Transient(f"{type(error).__name__} for {path}: {error}") from error


def job_pages(fetch: Fetch) -> Iterator[list[dict]]:
    """The run's jobs, a page a call, further pages only while `total_count` says there are more (#2746). A job added between two
    calls is counted by the later one; one that the change moved off both pages is listed again on the next poll."""
    number = 1
    while True:
        page = fetch(JOBS_PATH if number == 1 else f"{JOBS_PATH}&page={number}")
        yield page["jobs"]
        if not page["jobs"] or number * PER_PAGE >= page.get("total_count", 0):
            return
        number += 1


def list_jobs(fetch: Fetch) -> list[dict]:
    return [job for jobs in job_pages(fetch) for job in jobs]


def find_job(fetch: Fetch, name: str) -> dict | None:
    """The latest attempt of the run's job called `name`, or None while it is not listed yet. Reads no page past the job's."""
    return next((job for jobs in job_pages(fetch) for job in jobs if job["name"] == name), None)


def stamp(text: str) -> datetime:
    return datetime.fromisoformat(text.replace("Z", "+00:00"))


class StepWatch:
    """Polls until `job_name` has finished `step_name` with success; `finished` says the whole job had."""

    def __init__(self, fetch: Fetch, job_name: str, step_name: str):
        self.fetch, self.job_name, self.step_name = fetch, job_name, step_name
        self.finished = False

    def __call__(self) -> bool:
        job = find_job(self.fetch, self.job_name)
        if job is None:
            return False
        if job["status"] == "completed":
            if job["conclusion"] == "success":
                self.finished = True
                return True
            raise Gone(f"{self.job_name} finished as '{job['conclusion']}' before its step '{self.step_name}' succeeded")
        for step in job.get("steps") or []:
            if step["name"] == self.step_name and step["status"] == "completed":
                if step["conclusion"] == "success":
                    return True
                raise Gone(f"{self.job_name}'s step '{self.step_name}' finished as '{step['conclusion']}'")
        return False


class ArtifactWatch:
    """Polls until `job_name`'s current attempt has uploaded `artifact`: one artifacts call a poll, the jobs listing only to learn the
    job's start once and, while nothing has come, every JOB_CHECK_EVERY polls to see whether the job ended without it."""

    def __init__(self, fetch: Fetch, job_name: str, artifact: str):
        self.fetch, self.job_name, self.artifact = fetch, job_name, artifact
        self.started: datetime | None = None
        self.polls = 0

    def job(self) -> dict | None:
        job = find_job(self.fetch, self.job_name)
        if job is not None and job.get("started_at"):
            self.started = stamp(job["started_at"])
        return job

    def __call__(self) -> bool:
        self.polls += 1
        found = self.fetch(f"artifacts?name={urllib.parse.quote(self.artifact)}&per_page=100")["artifacts"]
        live = [stamp(a["created_at"]) for a in found if not a.get("expired")]
        job = None
        if live and self.started is None:
            job = self.job()
        if self.started is not None and any(created >= self.started for created in live):
            return True
        if job is None and self.polls % JOB_CHECK_EVERY == 1:
            job = self.job()
        if job is not None and job["status"] == "completed":
            raise Gone(f"{self.job_name} finished as '{job['conclusion']}' without uploading {self.artifact}")
        return False


def wait(ready: Callable[[], bool], timeout: float, sleep: Callable[[float], None],
         clock: Callable[[], float] = time.monotonic) -> float:
    """Polls `ready` until it is true and returns the seconds waited; raises Gone after `timeout` seconds, or after
    MAX_API_FAILURES failed polls in a row."""
    start = clock()
    failures = 0
    while True:
        try:
            if ready():
                return clock() - start
            failures = 0
        except Transient as error:
            failures += 1
            print(f"API call failed ({failures} of {MAX_API_FAILURES} in a row): {error}", flush=True)
            if failures >= MAX_API_FAILURES:
                raise Gone(f"the API failed {failures} polls in a row, the last with {error}") from error
        waited = clock() - start
        if waited >= timeout:
            raise Gone(f"it had not come after {waited:.0f} s")
        sleep(POLL_SECONDS)


def main(argv: list[str], fetch: Fetch = github_fetch, sleep: Callable[[float], None] = time.sleep) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("kind", choices=("step", "artifact"))
    parser.add_argument("job")
    parser.add_argument("target")
    parser.add_argument("--timeout", type=float, required=True)
    parser.add_argument("--delay", type=float, default=0)
    args = parser.parse_args(argv)
    if args.kind == "step":
        what, watch = f"success of {args.job}'s step '{args.target}'", StepWatch(fetch, args.job, args.target)
    else:
        what, watch = f"artifact {args.target} from {args.job}", ArtifactWatch(fetch, args.job, args.target)
    try:
        waited = wait(watch, args.timeout, sleep)
    except Gone as gone:
        print(f"::error::Waited for the {what}, but {gone}. Read {args.job}'s log.")
        return 1
    print(f"Waited {waited:.0f} s for the {what}.")
    if args.delay and not (isinstance(watch, StepWatch) and watch.finished):
        print(f"Waiting {args.delay:.0f} s more before releasing the jobs that need this one.")
        sleep(args.delay)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
