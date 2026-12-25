"""What a re-run or a hand start of a workflow must not do (#2394): leave an artifact upload that a second attempt cannot replace,
so that its report reads the first attempt's, or write to the repository from a branch as though it were main.

The standard library only: a job is a key at two spaces under `jobs:`, a step an item of its `steps:`, as the files here keep.
The limit of the check: it asks that a job that may write holds a test for main, not that every write is behind it. An `if:` on one
step, or one widened with `||`, passes, and a workflow that names no permissions takes the repository's default, which is not seen."""
import re
import tempfile
import unittest
from pathlib import Path
from unittest import mock

REPO = Path(__file__).resolve().parents[2]
# A token scope set to write, in a block or in the inline map, or every scope at once.
WRITES = re.compile(r"""^\s+[\w-]+:\s*["']?write["']?\s*(#.*)?$|^\s*permissions:\s*(["']?write-all\b|\{[^}]*:\s*["']?write\b)""", re.M)
_EVENT = r"(schedule|workflow_dispatch)\b"
# `on:` as a block or inline map, a block or inline list, or one word.
STARTS = re.compile(rf"""^  (- )?{_EVENT}|^["']?on["']?:\s*(\[[^\]]*\b|\{{.*\b)?{_EVENT}""", re.M)
MAIN = "refs/heads/main"
# The two ways to ask for main: an `if:`, or the shell test a report step makes.
GUARD = re.compile(r"""^\s+if:.*\bgithub\.ref == 'refs/heads/main'|\[\[ \$GITHUB_REF == refs/heads/main \]\]""", re.M)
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
        and not GUARD.search("\n".join(line for line in body.splitlines() if not line.lstrip().startswith("#")))
    ]


def stale_uploads(name: str, text: str) -> list[str]:
    steps = re.split(r"^ *- (?=[\w-]+:)", text, flags=re.M)
    return [
        f"{name}: an upload-artifact step has no `overwrite: true`, so a re-run's upload is refused"
        for step in steps
        if re.search(r"^\s*uses: actions/upload-artifact@", step, re.M) and not re.search(r"^\s+overwrite: true$", step, re.M)
    ]


def files() -> list[Path]:
    return sorted([*REPO.glob(".github/workflows/*.y*ml"), *REPO.glob(".github/actions/*/action.y*ml")])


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

    JOB = "jobs:\n  a:\n    permissions:\n      issues: write\n    steps:\n      # only refs/heads/main\n      - run: x\n"

    def test_a_write_with_no_condition_fails(self):
        text = self.HEAD + self.JOB
        self.assertEqual(1, len(unguarded_writes("w.yml", text)))
        self.assertEqual([], unguarded_writes("w.yml", text.replace("workflow_dispatch", "push")))

    def test_only_an_equals_test_for_main_is_a_condition(self):
        text = self.HEAD + self.JOB
        for passing in ("run: '[[ $GITHUB_REF == refs/heads/main ]]'", "run: x\n        if: github.ref == 'refs/heads/main'"):
            self.assertEqual([], unguarded_writes("w.yml", text.replace("run: x", passing)), passing)
        for failing in ("run: '[[ $GITHUB_REF != refs/heads/main ]]'", "run: x\n        if: github.ref != 'refs/heads/main'", "run: echo refs/heads/main"):
            self.assertEqual(1, len(unguarded_writes("w.yml", text.replace("run: x", failing))), failing)

    def test_every_form_of_a_write_is_seen(self):
        for permissions in (
            "    permissions: write-all\n",
            '    permissions: "write-all"\n',
            '    permissions: {contents: read, issues: "write"}\n',
            "    permissions:\n      actions: 'write'\n",
            "    permissions: {contents: read, issues: write}\n",
            "    permissions:\n      actions: write\n",
            "    permissions:\n      pages: write # deploys\n",
            "    permissions:\n      id-token: write\n",
        ):
            text = self.HEAD + "jobs:\n  a:\n" + permissions + "    steps:\n      - run: x\n"
            self.assertEqual(1, len(unguarded_writes("w.yml", text)), permissions)
        self.assertEqual([], unguarded_writes("w.yml", self.HEAD + "jobs:\n  a:\n    permissions: {contents: read}\n"))

    def test_every_form_of_a_hand_or_scheduled_start_is_seen(self):
        for head in (
            "on: workflow_dispatch\n",
            "on: [push, workflow_dispatch]\n",
            "on:\n  - push\n  - schedule\n",
            "on:\n  schedule:\n    - cron: x\n",
            '"on": [schedule]\n',
            "on: {push: {}, workflow_dispatch: {}}\n",
            "on: {schedule: [{cron: x}]}\n",
        ):
            self.assertEqual(1, len(unguarded_writes("w.yml", head + self.JOB)), head)

    def test_a_yaml_file_is_scanned(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / ".github/workflows/w.yaml"
            path.parent.mkdir(parents=True)
            path.write_text(self.HEAD + self.JOB)
            with mock.patch(f"{__name__}.REPO", Path(tmp)):
                self.assertEqual([path], files())

    def test_a_workflow_wide_write_reaches_a_job_with_no_permissions_of_its_own(self):
        text = self.HEAD + "permissions:\n  contents: write\njobs:\n  a:\n    steps:\n      - run: x\n"
        self.assertEqual(1, len(unguarded_writes("w.yml", text)))

    def test_an_upload_without_overwrite_fails(self):
        step = "    steps:\n      - if: always()\n        uses: actions/upload-artifact@abc\n        with:\n          name: n\n"
        self.assertEqual(1, len(stale_uploads("w.yml", step + "      - run: x\n        env:\n          overwrite: true\n")))
        self.assertEqual([], stale_uploads("w.yml", step + "          overwrite: true\n"))


if __name__ == "__main__":
    unittest.main()
