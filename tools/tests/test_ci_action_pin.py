"""Every CI job runs merge-main from one pinned commit, and the pin does not lag main (#1284, ADR 0298).

The pinned copy of the action and of what it runs must equal origin/main's, whole-line comments and blank lines aside. The
comparison is with main, not with this tree, so a branch that changes the action passes on the old pin: CI tests it with main's
reviewed copy. Once that lands, this fails everywhere until the pin is moved."""
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

import git_env

REPO = Path(__file__).resolve().parents[2]
ACTION_DIR = ".github/actions/merge-main"
USE = re.compile(r"uses:\s*(\S*/merge-main@\S+)(.*)")
PINNED_USE = re.compile(r"pkeppeler/deepcharter/\.github/actions/merge-main@([0-9a-f]{40})")
DATE_COMMENT = re.compile(r"\s*# main@\d{4}-\d{2}-\d{2}\s*")
# A file the action runs from the rest of the repo at its own ref.
LOADED = re.compile(r"\$GITHUB_ACTION_PATH/\.\./\.\./\.\./([\w./-]+)")


class CannotRun(Exception):
    pass


def uses(root: Path) -> list[tuple[str, str, str]]:
    """(file, reference, rest of line) for every `uses:` of a merge-main action in the workflows and actions."""
    found = []
    for path in sorted([*root.glob(".github/workflows/*.y*ml"), *root.glob(".github/actions/*/action.y*ml")]):
        for line in path.read_text().splitlines():
            if not line.lstrip().startswith("#") and (match := USE.search(line)):
                found.append((str(path.relative_to(root)), match[1], match[2]))
    return found


def pin_of(root: Path) -> tuple[str | None, list[str]]:
    """The one pinned sha, and what is wrong with the form of the uses."""
    found = uses(root)
    wrong = [
        f"{file}: `{ref}{rest}` is not `pkeppeler/deepcharter/{ACTION_DIR}@<40-hex sha> # main@YYYY-MM-DD`"
        for file, ref, rest in found
        if not (PINNED_USE.fullmatch(ref) and DATE_COMMENT.fullmatch(rest))
    ]
    shas = sorted({match[1] for _, ref, _ in found if (match := PINNED_USE.fullmatch(ref))})
    if len(shas) > 1:
        wrong.append(f"the uses name more than one commit: {', '.join(shas)}")
    if not found:
        wrong.append("no job uses merge-main: the scan is wrong")
    return (shas[0] if len(shas) == 1 else None), wrong


def git(root: Path, *args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(["git", *args], cwd=root, env=git_env.clean_env(root), capture_output=True, text=True)


def need(root: Path, *args: str) -> str:
    done = git(root, *args)
    if done.returncode:
        raise CannotRun(f"`git {' '.join(args)}` failed: {done.stderr.strip()}")
    return done.stdout


def have(root: Path, commit: str) -> None:
    """Fetches the commit when the checkout lacks it, as a shallow one may."""
    if git(root, "cat-file", "-e", f"{commit}^{{commit}}").returncode == 0:
        return
    shallow = need(root, "rev-parse", "--is-shallow-repository").strip() == "true"
    # --depth on a complete clone would make it shallow; FETCH_HEAD is left alone, since a running merge tool reads it.
    need(root, "fetch", "--no-tags", "--no-write-fetch-head", *(["--depth=1"] if shallow else []), "origin", commit)


def code(root: Path, commit: str, path: str) -> list[str] | None:
    """The file's lines at the commit without whole-line comments and blank lines, or None when it has no such file."""
    if not need(root, "ls-tree", commit, "--", path):
        return None
    lines = need(root, "show", f"{commit}:{path}").splitlines()
    return [line for line in lines if line.strip() and not line.lstrip().startswith("#")]


def lagging(root: Path, pin: str, main: str = "origin/main") -> list[str]:
    """The files the action runs that differ between the pinned commit and main."""
    have(root, pin)
    need(root, "rev-parse", "--verify", f"{main}^{{commit}}")
    paths = set()
    for commit in (pin, main):
        paths.update(need(root, "ls-tree", "-r", "--name-only", commit, "--", ACTION_DIR).splitlines())
        for name in ("action.yml", "action.yaml"):
            paths.update(LOADED.findall("\n".join(code(root, commit, f"{ACTION_DIR}/{name}") or [])))
    return sorted(path for path in paths if code(root, pin, path) != code(root, main, path))


class PinTest(unittest.TestCase):
    def test_every_use_names_one_commit_with_its_date(self):
        self.assertEqual([], pin_of(REPO)[1])

    def test_the_pin_does_not_lag_main(self):
        pin, wrong = pin_of(REPO)
        self.assertIsNotNone(pin, wrong)
        try:
            found = lagging(REPO, pin)
        except CannotRun as error:
            self.fail(f"COULD NOT CHECK the merge-main pin, which needs commit {pin} and origin/main: {error}")
        self.assertEqual(
            [],
            found,
            f"the merge-main pin {pin} lags main in the files above, so CI does not run main's copy. If this branch is behind main, "
            "merge origin/main. Otherwise repin, in a PR of its own: in every `uses:` of merge-main under .github/workflows, put the "
            "sha of `git rev-parse origin/main` and today's date in `# main@<date>`.",
        )


class ScanTest(unittest.TestCase):
    """The scan and the comparison, on a small repo."""

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.top = Path(tmp.name)
        self.root = self.top / "origin"
        self.root.mkdir()
        need(self.root, "init", "-q", "-b", "main")
        self.write(f"{ACTION_DIR}/action.yml", 'run: |\n  "$GITHUB_ACTION_PATH/../../../tools/merge.sh"\n')
        self.write("tools/merge.sh", "git merge\n")
        self.pin = self.commit()

    def write(self, path: str, text: str) -> None:
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text)

    def commit(self) -> str:
        need(self.root, "add", "-A")
        need(self.root, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "c")
        return need(self.root, "rev-parse", "HEAD").strip()

    def test_a_comment_or_an_unloaded_file_is_no_lag(self):
        self.write("tools/merge.sh", "# why\n\ngit merge\n")
        self.write("tools/other.sh", "echo\n")
        self.commit()
        self.assertEqual([], lagging(self.root, self.pin, "main"))

    def test_a_changed_script_and_a_new_action_file_are_lag(self):
        self.write("tools/merge.sh", "git merge --ff\n")
        self.write(f"{ACTION_DIR}/extra.sh", "echo\n")
        self.commit()
        self.assertEqual([f"{ACTION_DIR}/extra.sh", "tools/merge.sh"], lagging(self.root, self.pin, "main"))

    def test_a_shallow_clone_fetches_the_pinned_commit(self):
        self.write("tools/merge.sh", "git merge --ff\n")
        self.commit()
        need(self.root, "config", "uploadpack.allowAnySHA1InWant", "true")
        need(self.top, "clone", "-q", "--depth=1", self.root.as_uri(), "clone")
        self.assertEqual(["tools/merge.sh"], lagging(self.top / "clone", self.pin))

    def test_a_commit_that_cannot_be_read_says_so(self):
        with self.assertRaisesRegex(CannotRun, "git fetch"):
            lagging(self.root, "0" * 40, "main")

    def test_a_branch_ref_a_second_sha_and_a_missing_date_are_named(self):
        action = "pkeppeler/deepcharter/.github/actions/merge-main"
        first, second = "a" * 40, "b" * 40
        self.write(
            ".github/workflows/ci.yml",
            f"- uses: {action}@main\n- uses: {action}@{first} # main@2026-01-01\n- uses: {action}@{second}\n",
        )
        pin, wrong = pin_of(self.root)
        self.assertIsNone(pin)
        self.assertEqual(3, len(wrong), wrong)


if __name__ == "__main__":
    unittest.main()
