"""tools/ci_await.py: the client shards' waits on the compile job (#1801)."""
import contextlib
import io
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import ci_await  # noqa: E402

STARTED = "2026-12-01T10:00:00Z"


def job(status="in_progress", conclusion=None, steps=(), name="client-compile", started=STARTED):
    return {"name": name, "status": status, "conclusion": conclusion, "started_at": started,
            "steps": [{"name": n, "status": s, "conclusion": c} for n, s, c in steps]}


def steps_run(polls):
    """A fetch for `step` waits: each poll is the list of jobs."""
    queue = list(polls)

    def fetch(path):
        assert path.startswith("jobs?filter=latest"), path
        return {"jobs": queue.pop(0) if len(queue) > 1 else queue[0]}
    return fetch


def artifacts_run(polls):
    """A fetch for `artifact` waits: each poll is (jobs, artifacts); the artifacts call ends a poll."""
    queue = list(polls)

    def fetch(path):
        jobs, artifacts = queue[0]
        if path.startswith("artifacts"):
            assert path == "artifacts?name=compiled-client&per_page=100", path
            if len(queue) > 1:
                queue.pop(0)
            return {"artifacts": artifacts}
        return {"jobs": jobs}
    return fetch


def run_main(argv, fetch):
    out = io.StringIO()
    sleeps = []
    with contextlib.redirect_stdout(out):
        code = ci_await.main(argv, fetch, sleeps.append)
    return code, out.getvalue(), sleeps


STEP = "Compile main and client"


class StepTest(unittest.TestCase):
    def test_waits_until_the_step_succeeds(self):
        fetch = steps_run([
            [],
            [job(steps=[(STEP, "in_progress", None)])],
            [job(steps=[(STEP, "completed", "success"), ("Compile gametest", "in_progress", None)])],
        ])
        code, out, sleeps = run_main(["step", "client-compile", STEP, "--timeout", "100"], fetch)
        self.assertEqual(0, code, out)
        self.assertEqual(2, len(sleeps), "one poll before the job is listed, one while the step runs")

    def test_the_delay_holds_the_release_after_the_step(self):
        fetch = steps_run([[job(steps=[(STEP, "completed", "success")])]])
        code, out, sleeps = run_main(["step", "client-compile", STEP, "--timeout", "100", "--delay", "20"], fetch)
        self.assertEqual(0, code, out)
        self.assertEqual([20], sleeps)

    def test_a_job_that_already_succeeded_passes(self):
        code, out, _ = run_main(["step", "client-compile", STEP, "--timeout", "100"], steps_run([[job("completed", "success")]]))
        self.assertEqual(0, code, out)

    def test_a_failed_step_or_job_fails_at_once_naming_it(self):
        for jobs, cause in (
            ([job(steps=[(STEP, "completed", "failure")])], f"client-compile's step '{STEP}' finished as 'failure'"),
            ([job("completed", "cancelled")], "client-compile finished as 'cancelled'"),
        ):
            with self.subTest(cause=cause):
                code, out, sleeps = run_main(["step", "client-compile", STEP, "--timeout", "100"], steps_run([jobs]))
                self.assertEqual(1, code)
                self.assertIn("::error::", out)
                self.assertIn(cause, out)
                self.assertEqual([], sleeps)

    def test_other_jobs_and_steps_do_not_count(self):
        jobs = [job("completed", "success", name="client-changes"), job(steps=[("Compile gametest", "completed", "success")])]
        self.assertFalse(ci_await.step_done(steps_run([jobs]), "client-compile", STEP))


class ArtifactTest(unittest.TestCase):
    ARGS = ["artifact", "client-compile", "compiled-client", "--timeout", "100"]

    def test_waits_for_an_artifact_of_this_attempt(self):
        stale = {"created_at": "2026-12-01T09:00:00Z", "expired": False}
        fresh = {"created_at": "2026-12-01T10:02:00Z", "expired": False}
        fetch = artifacts_run([([job()], [stale]), ([job()], [stale, fresh])])
        code, out, sleeps = run_main(self.ARGS, fetch)
        self.assertEqual(0, code, out)
        self.assertEqual(1, len(sleeps), "an earlier attempt's artifact is not this one")

    def test_a_compile_job_that_ended_without_it_fails_at_once(self):
        fetch = artifacts_run([([job("completed", "failure")], [])])
        code, out, sleeps = run_main(self.ARGS, fetch)
        self.assertEqual(1, code)
        self.assertIn("client-compile finished as 'failure' without uploading compiled-client", out)
        self.assertEqual([], sleeps)

    def test_an_artifact_uploaded_as_the_job_finished_still_counts(self):
        fetch = artifacts_run([([job("completed", "success")], [{"created_at": "2026-12-01T10:02:00Z"}])])
        self.assertEqual(0, run_main(self.ARGS, fetch)[0])


class TimeoutTest(unittest.TestCase):
    def test_gives_up_after_the_timeout_with_a_message(self):
        ticks = iter(range(0, 1000, 3))
        with self.assertRaisesRegex(ci_await.Gone, "it had not come after 9 s"):
            ci_await.wait(lambda: False, 9, lambda _: None, clock=lambda: next(ticks))


if __name__ == "__main__":
    unittest.main()
