"""What a re-run or a hand start of a workflow must not do (#2394): leave an artifact upload that a second attempt cannot replace,
so that its report reads the first attempt's, or write to the repository from a branch as though it were main.

The standard library only: a job is a key at two spaces under `jobs:`, a step an item of its `steps:`, as the files here keep."""
import re
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
WRITES = re.compile(r"^\s+(issues|contents|pull-requests):\s*write\b", re.M)
STARTS = re.compile(r"^  (schedule|workflow_dispatch):", re.M)
MAIN = "refs/heads/main"
# Scheduled or hand-started workflows that may write from any ref, each with why.
ANY_REF = {
    "record-evidence.yml": "it publishes one PR's media to pr-media, from a label on that PR or a dispatch that names it",
}


def jobs(text: str) -> dict[str, str]:
    parts = re.split(r"^  ([\w-]+):\n", text.partition("\njobs:\n")[2], flags=re.M)
    return dict(zip(parts[1::2], parts[2::2]))


def unguarded_writes(name: str, text: str) -> list[str]:
    if name in ANY_REF or not STARTS.search(text):
        return []
    head = text.partition("\njobs:\n")[0]
    return [
        f"{name} job {job} may write, on a schedule or a hand start, with no {MAIN} condition"
        for job, body in jobs(text).items()
        if (WRITES.search(body) or (WRITES.search(head) and "permissions:" not in body))
        and MAIN not in "\n".join(line for line in body.splitlines() if not line.lstrip().startswith("#"))
    ]


def stale_uploads(name: str, text: str) -> list[str]:
    steps = re.split(r"^ *- (?=[\w-]+:)", text, flags=re.M)
    return [
        f"{name}: an upload-artifact step has no `overwrite: true`, so a re-run's upload is refused"
        for step in steps
        if re.search(r"^\s*uses: actions/upload-artifact@", step, re.M) and not re.search(r"^\s+overwrite: true$", step, re.M)
    ]


def files() -> list[Path]:
    return sorted([*REPO.glob(".github/workflows/*.yml"), *REPO.glob(".github/actions/*/action.yml")])


class RealTreeTest(unittest.TestCase):
    def test_a_write_on_a_schedule_or_hand_start_is_mains_only(self):
        self.assertEqual([], [p for f in files() for p in unguarded_writes(f.name, f.read_text())])

    def test_every_upload_can_be_replaced(self):
        self.assertEqual([], [p for f in files() for p in stale_uploads(str(f.relative_to(REPO)), f.read_text())])

    def test_every_exemption_names_a_workflow_that_writes(self):
        for name, reason in ANY_REF.items():
            self.assertRegex((REPO / ".github/workflows" / name).read_text(), WRITES)
            self.assertGreaterEqual(len(reason.split()), 3)


class ScanTest(unittest.TestCase):
    HEAD = "on:\n  workflow_dispatch:\n"

    def test_a_write_with_no_condition_fails(self):
        text = self.HEAD + "jobs:\n  a:\n    permissions:\n      issues: write\n    steps:\n      # only refs/heads/main\n      - run: x\n"
        self.assertEqual(1, len(unguarded_writes("w.yml", text)))
        self.assertEqual([], unguarded_writes("w.yml", text.replace("run: x", "run: '[[ $GITHUB_REF == refs/heads/main ]]'")))
        self.assertEqual([], unguarded_writes("w.yml", text.replace("workflow_dispatch", "push")))

    def test_a_workflow_wide_write_reaches_a_job_with_no_permissions_of_its_own(self):
        text = self.HEAD + "permissions:\n  contents: write\njobs:\n  a:\n    steps:\n      - run: x\n"
        self.assertEqual(1, len(unguarded_writes("w.yml", text)))

    def test_an_upload_without_overwrite_fails(self):
        step = "    steps:\n      - if: always()\n        uses: actions/upload-artifact@abc\n        with:\n          name: n\n"
        self.assertEqual(1, len(stale_uploads("w.yml", step + "      - run: x\n        env:\n          overwrite: true\n")))
        self.assertEqual([], stale_uploads("w.yml", step + "          overwrite: true\n"))


if __name__ == "__main__":
    unittest.main()
