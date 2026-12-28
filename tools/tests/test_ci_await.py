"""tools/ci_await.py: the client shards' waits on the compile job (#1801)."""
import contextlib
import io
import json
import socket
import sys
import unittest
import urllib.error
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import ci_await  # noqa: E402

STARTED = "2026-12-01T10:00:00Z"
STEP = "Compile main and client"
STALE = {"created_at": "2026-12-01T09:00:00Z", "expired": False}
FRESH = {"created_at": "2026-12-01T10:02:00Z", "expired": False}


def job(status="in_progress", conclusion=None, steps=(), name="client-compile", started=STARTED):
    return {"name": name, "status": status, "conclusion": conclusion, "started_at": started,
            "steps": [{"name": n, "status": s, "conclusion": c} for n, s, c in steps]}


class Run:
    """A fake run, one entry per poll: the jobs then, and for artifact waits the artifacts then. An entry that is an exception is
    raised by that poll's calls. A poll starts at each call of the kind the wait polls with; the last entry repeats."""

    def __init__(self, polls, polled_by):
        self.polls, self.polled_by, self.calls, self.index = list(polls), polled_by, [], -1

    def __call__(self, path):
        self.calls.append(path)
        polled = path.startswith(self.polled_by)
        if polled:
            self.index = min(self.index + 1, len(self.polls) - 1)
        entry = self.polls[max(self.index, 0)]
        if isinstance(entry, Exception):
            raise entry
        jobs, artifacts = entry if isinstance(entry, tuple) else (entry, [])
        if path.startswith("artifacts"):
            assert path == "artifacts?name=compiled-client&per_page=100", path
            return {"artifacts": artifacts}
        assert path == ci_await.JOBS_PATH, path
        return {"jobs": jobs, "total_count": len(jobs)}


def steps_run(polls):
    return Run(polls, "jobs")


def artifacts_run(polls):
    return Run(polls, "artifacts")


def run_main(argv, fetch):
    out = io.StringIO()
    sleeps = []
    with contextlib.redirect_stdout(out):
        code = ci_await.main(argv, fetch, sleeps.append)
    return code, out.getvalue(), sleeps


class StepTest(unittest.TestCase):
    ARGS = ["step", "client-compile", STEP, "--timeout", "100"]

    def test_waits_until_the_step_succeeds(self):
        fetch = steps_run([
            [],
            [job(steps=[(STEP, "in_progress", None)])],
            [job(steps=[(STEP, "completed", "success"), ("Compile gametest", "in_progress", None)])],
        ])
        code, out, sleeps = run_main(self.ARGS, fetch)
        self.assertEqual(0, code, out)
        self.assertEqual(2, len(sleeps), "one poll before the job is listed, one while the step runs")
        self.assertEqual(3, len(fetch.calls), "one call a poll")

    def test_the_delay_holds_the_release_after_the_step(self):
        fetch = steps_run([[job(steps=[(STEP, "completed", "success")])]])
        code, out, sleeps = run_main(self.ARGS + ["--delay", "20"], fetch)
        self.assertEqual(0, code, out)
        self.assertEqual([20], sleeps)

    def test_a_job_that_already_succeeded_passes_with_no_delay(self):
        # A re-run whose compile job finished in an earlier attempt: its artifact is up, so holding the shards back only costs time.
        code, out, sleeps = run_main(self.ARGS + ["--delay", "20"], steps_run([[job("completed", "success")]]))
        self.assertEqual(0, code, out)
        self.assertEqual([], sleeps)

    def test_a_failed_step_or_job_fails_at_once_naming_it(self):
        for jobs, cause in (
            ([job(steps=[(STEP, "completed", "failure")])], f"client-compile's step '{STEP}' finished as 'failure'"),
            ([job("completed", "cancelled")], "client-compile finished as 'cancelled'"),
        ):
            with self.subTest(cause=cause):
                code, out, sleeps = run_main(self.ARGS, steps_run([jobs]))
                self.assertEqual(1, code)
                self.assertIn("::error::", out)
                self.assertIn(cause, out)
                self.assertEqual([], sleeps)

    def test_other_jobs_and_steps_do_not_count(self):
        jobs = [job("completed", "success", name="client-changes"), job(steps=[("Compile gametest", "completed", "success")])]
        self.assertFalse(ci_await.StepWatch(steps_run([jobs]), "client-compile", STEP)())



def paged(*pages):
    """A fake listing of a run: `pages` are (total_count, job names), by the page asked for. Records the pages asked for."""
    asked = []

    def fetch(path):
        number = 1 if path == ci_await.JOBS_PATH else int(path.removeprefix(f"{ci_await.JOBS_PATH}&page="))
        asked.append(number)
        total, names = pages[number - 1]
        return {"jobs": [job(name=name) for name in names], "total_count": total}

    return fetch, asked


FIRST = [f"job {n}" for n in range(1, 101)]


class PagesTest(unittest.TestCase):
    def listed(self, *pages):
        fetch, asked = paged(*pages)
        return [found["name"] for found in ci_await.list_jobs(fetch)], asked

    def test_a_run_of_one_page_costs_one_call(self):
        for names in ([], FIRST[:7], FIRST):
            with self.subTest(jobs=len(names)):
                self.assertEqual((names, [1]), self.listed((len(names), names)))

    def test_every_page_of_a_longer_run_is_read(self):
        second = [f"job {n}" for n in range(101, 201)]
        self.assertEqual((FIRST + ["job 101"], [1, 2]), self.listed((101, FIRST), (101, ["job 101"])))
        self.assertEqual((FIRST + second, [1, 2]), self.listed((200, FIRST), (200, second)))
        self.assertEqual((FIRST + second + ["job 201"], [1, 2, 3]), self.listed((201, FIRST), (201, second), (201, ["job 201"])))

    def test_a_job_added_between_two_pages_is_listed(self):
        second = [f"job {n}" for n in range(101, 201)]
        names, asked = self.listed((200, FIRST), (201, second), (201, ["late"]))
        self.assertEqual(("late", [1, 2, 3]), (names[-1], asked))
        # One that pushed the run onto a second page after the first was read comes with the next listing.
        self.assertEqual((FIRST, [1]), self.listed((100, FIRST)))

    def test_a_listing_that_shrank_ends(self):
        self.assertEqual((FIRST, [1, 2]), self.listed((101, FIRST), (100, [])))

    def test_one_job_is_looked_for_no_further_than_its_page(self):
        fetch, asked = paged((101, FIRST), (101, ["job 101"]))
        self.assertEqual("job 3", ci_await.find_job(fetch, "job 3")["name"])
        self.assertEqual([1], asked)
        self.assertEqual("job 101", ci_await.find_job(fetch, "job 101")["name"])
        self.assertEqual([1, 1, 2], asked)

    def test_a_failed_second_page_is_a_failed_poll_and_the_wait_goes_on(self):
        calls = []

        def fetch(path):
            calls.append(path)
            if path == ci_await.JOBS_PATH:
                return {"jobs": [job(name="other")] * 100, "total_count": 101}
            if len(calls) == 2:
                raise ci_await.Transient("HTTP 502")
            return {"jobs": [job("completed", "success")], "total_count": 101}

        code, out, sleeps = run_main(StepTest.ARGS, fetch)
        self.assertEqual((0, 1, 4), (code, len(sleeps), len(calls)), out)
        self.assertIn("API call failed (1 of 5 in a row): HTTP 502", out)


class ArtifactTest(unittest.TestCase):
    ARGS = ["artifact", "client-compile", "compiled-client", "--timeout", "100"]

    def test_waits_for_an_artifact_of_this_attempt(self):
        fetch = artifacts_run([([job()], [STALE]), ([job()], [STALE, FRESH])])
        code, out, sleeps = run_main(self.ARGS, fetch)
        self.assertEqual(0, code, out)
        self.assertEqual(1, len(sleeps), "an earlier attempt's artifact is not this one")

    def test_one_call_a_poll_while_nothing_has_come(self):
        # The jobs listing only on the first poll and every JOB_CHECK_EVERY after it: the token's calls are shared (module docstring).
        polls = 7
        fetch = artifacts_run([([job()], [])] * (polls - 1) + [([job()], [FRESH])])
        code, out, _ = run_main(self.ARGS, fetch)
        self.assertEqual(0, code, out)
        jobs_calls = sum(path.startswith("jobs") for path in fetch.calls)
        self.assertEqual(polls, len(fetch.calls) - jobs_calls)
        # Polls 1 and 4 check the job; poll 7 finds the artifact, its job start already known, and returns before checking.
        self.assertEqual(len(range(1, polls, ci_await.JOB_CHECK_EVERY)), jobs_calls)

    def test_a_compile_job_that_ended_without_it_fails_at_once(self):
        fetch = artifacts_run([([job("completed", "failure")], [])])
        code, out, sleeps = run_main(self.ARGS, fetch)
        self.assertEqual(1, code)
        self.assertIn("client-compile finished as 'failure' without uploading compiled-client", out)
        self.assertEqual([], sleeps)

    def test_an_artifact_uploaded_as_the_job_finished_still_counts(self):
        fetch = artifacts_run([([job("completed", "success")], [{"created_at": "2026-12-01T10:02:00Z"}])])
        self.assertEqual(0, run_main(self.ARGS, fetch)[0])

    def test_a_job_with_no_start_yet_takes_no_artifact(self):
        # A queued job has no started_at: any artifact listed then is an earlier attempt's.
        fetch = artifacts_run([([job(started=None)], [FRESH]), ([job()], [FRESH])])
        code, out, sleeps = run_main(self.ARGS, fetch)
        self.assertEqual(0, code, out)
        self.assertEqual(1, len(sleeps))


class ApiFailureTest(unittest.TestCase):
    ARGS = ["step", "client-compile", STEP, "--timeout", "100"]

    def test_a_few_failed_calls_are_polls_that_saw_nothing(self):
        blip = ci_await.Transient("HTTP 503 from jobs")
        fetch = steps_run([blip, blip, [job(steps=[(STEP, "completed", "success")])]])
        code, out, sleeps = run_main(self.ARGS, fetch)
        self.assertEqual(0, code, out)
        self.assertEqual(2, len(sleeps))
        self.assertIn("API call failed (2 of 5 in a row): HTTP 503 from jobs", out)

    def test_too_many_in_a_row_fail_naming_the_job_and_the_error(self):
        fetch = steps_run([ci_await.Transient("HTTP 429 from jobs")] * ci_await.MAX_API_FAILURES + [[job("completed", "success")]])
        code, out, sleeps = run_main(self.ARGS, fetch)
        self.assertEqual(1, code)
        self.assertIn("::error::Waited for the success of client-compile's step", out)
        self.assertIn("the API failed 5 polls in a row, the last with HTTP 429 from jobs", out)
        self.assertEqual(ci_await.MAX_API_FAILURES - 1, len(sleeps))


class GithubFetchTest(unittest.TestCase):
    ENV = {"GITHUB_API_URL": "https://api.example", "GITHUB_REPOSITORY": "o/r", "GITHUB_RUN_ID": "7", "GITHUB_TOKEN": "t"}

    def fetch(self, urlopen):
        with mock.patch.dict("os.environ", self.ENV):
            return ci_await.github_fetch("jobs", urlopen)

    @staticmethod
    def http_error(code):
        def urlopen(request, **_kwargs):
            raise urllib.error.HTTPError(request.full_url, code, "x", {}, io.BytesIO())
        return urlopen

    def test_reads_the_runs_endpoint_with_the_token(self):
        seen = {}

        def urlopen(request, timeout):
            seen.update(url=request.full_url, auth=request.get_header("Authorization"), timeout=timeout)
            return contextlib.nullcontext(io.BytesIO(json.dumps({"jobs": []}).encode()))
        self.assertEqual({"jobs": []}, self.fetch(urlopen))
        self.assertEqual({"url": "https://api.example/repos/o/r/actions/runs/7/jobs", "auth": "Bearer t", "timeout": 20}, seen)

    def test_rate_limits_server_errors_and_network_failures_are_transient(self):
        for urlopen, message in (
            (self.http_error(403), "HTTP 403 from jobs"),
            (self.http_error(429), "HTTP 429 from jobs"),
            (self.http_error(502), "HTTP 502 from jobs"),
            (mock.Mock(side_effect=urllib.error.URLError("reset")), "URLError for jobs"),
            (mock.Mock(side_effect=socket.timeout("timed out")), "for jobs: timed out"),
        ):
            with self.subTest(message=message), self.assertRaisesRegex(ci_await.Transient, message):
                self.fetch(urlopen)

    def test_an_auth_or_missing_answer_fails_at_once(self):
        for code in (401, 404):
            with self.subTest(code=code), self.assertRaisesRegex(ci_await.Gone, f"HTTP {code} for jobs"):
                self.fetch(self.http_error(code))


class TimeoutTest(unittest.TestCase):
    def test_gives_up_after_the_timeout_with_a_message(self):
        ticks = iter(range(0, 1000, 3))
        with self.assertRaisesRegex(ci_await.Gone, "it had not come after 9 s"):
            ci_await.wait(lambda: False, 9, lambda _: None, clock=lambda: next(ticks))


if __name__ == "__main__":
    unittest.main()
