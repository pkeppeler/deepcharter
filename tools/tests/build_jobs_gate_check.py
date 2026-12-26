"""Tests the split of `./gradlew build` over CI's jobs (#2524, ADR 0176): every task of `build` runs in one of the jobs of .github/workflows/ci.yml that
hold its Gradle calls, and in only one of them, by the task graph Gradle itself plans (a dry run of `build` and of each job's call). The compiled
classes and the jars, which more than one job needs, are the only tasks that may be in two.

It asks Gradle, so a check task that a script or a plugin adds counts without being listed anywhere. No fixture trees: CASES is empty.
Usage: tools/py tools/tests/gate_checks.py build_jobs
"""
import re
import subprocess
import unittest
from collections.abc import Mapping
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
CASES = {}

# The ci.yml jobs that run the build's tasks, by job id.
JOBS = ("build", "checks", "style", "health")
# What any job may need again: the compiled source sets and the jars.
SHARED = ("classes", "clientClasses", "gametestClasses", "testClasses", "assemble")


# The whole line of a job's Gradle call, from its indent to its end, so a commented-out, extended or doubled call does not read as one that
# runs. The call may end only in the variable a run fills in: the compile tasks a download skips, and for a shard its classes too.
CHECKS_CALL = re.compile(r"^      - run: tools/ci-gradle-resolve\.sh ([^$\n]*) \$\{\{ steps\.compiled\.outputs\.skip \}\}$", re.M)
SHARD_CALL = re.compile(r"^          tools/ci-gradle-resolve\.sh ([^$\n\"]*) \"\$\{args\[@\]\}\" \$SKIP_COMPILE$", re.M)


def gradle_calls(workflow: str) -> dict[str, list[str]]:
    """The Gradle arguments of each job of this ci.yml text. Raises when a job's call is not one that always runs and fails its job:
    not exactly one whole line, in a step with a key other than `run` and `env` (an `if`), or in a job with a `continue-on-error`."""
    calls = {}
    for key in JOBS:
        block = re.search(rf"^  {key}:\n(.*?)(?=^  \S|\Z)", workflow, re.M | re.S)
        assert block, f"ci.yml has no {key} job"
        assert "continue-on-error" not in block[1], f"the {key} job has a continue-on-error: a failing check would pass"
        pattern = SHARD_CALL if key == "build" else CHECKS_CALL
        steps = [step for step in re.split(r"^(?=      - )", block[1], flags=re.M) if pattern.search(step)]
        assert len(steps) == 1, f"the {key} job has {len(steps)} steps with a Gradle call of the form {pattern.pattern}, not one"
        found = pattern.findall(steps[0])
        assert len(found) == 1, f"a step of the {key} job has {len(found)} Gradle calls, not one"
        others = set(re.findall(r"^(?:      - |        )([\w-]+):", steps[0], re.M)) - {"run", "env"}
        assert not others, f"the {key} job's Gradle step has {', '.join(sorted(others))}: it might not run"
        calls[key] = found[0].split()
    return calls


def planned(args: list[str]) -> set[str]:
    """The tasks Gradle would run for these arguments."""
    run = subprocess.run(["./gradlew", "--dry-run", "--console=plain", *args], cwd=REPO, capture_output=True, text=True)
    assert run.returncode == 0, f"./gradlew --dry-run {' '.join(args)} failed:\n{run.stdout[-2000:]}{run.stderr[-2000:]}"
    return set(re.findall(r"^(:\S+) SKIPPED$", run.stdout, re.M))


def problems(build: set[str], shared: set[str], jobs: Mapping[str, set[str]]) -> list[str]:
    """One line per task of `build` that no job runs, and per task that two run though it is not a shared one."""
    found = []
    for task in sorted(build):
        where = [job for job, tasks in jobs.items() if task in tasks]
        if not where:
            found.append(f"{task} is in no job")
        elif len(where) > 1 and task not in shared:
            found.append(f"{task} is in {' and '.join(where)}")
    return found


class BuildJobsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.build = planned(["build"])
        cls.shared = planned(list(SHARED))
        cls.jobs = {job: planned(args) for job, args in gradle_calls((REPO / ".github/workflows/ci.yml").read_text()).items()}

    def test_every_task_of_the_build_is_in_exactly_one_job(self):
        self.assertIn(":checkstyleMain", self.build, "the dry run lists no check task: the scan is wrong")
        self.assertEqual([], problems(self.build, self.shared, self.jobs), "fix the Gradle calls of .github/workflows/ci.yml (#2524)")

    def test_a_task_in_no_job_fails(self):
        self.assertEqual([":checkstyleMain is in no job"], problems({":checkstyleMain", ":jar"}, {":jar"}, {"checks": {":jar"}, "style": {":jar"}}))

    def test_a_task_in_two_jobs_fails(self):
        both = {":checkstyleMain", ":jar"}
        self.assertEqual([":checkstyleMain is in checks and style"], problems(both, {":jar"}, {"checks": both, "style": both}))


if __name__ == "__main__":
    unittest.main()
