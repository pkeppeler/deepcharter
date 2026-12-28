"""Every CI job runs merge-main from one pinned commit of main, and the pin does not lag the main this tree is built on
(#1284; ADR 0298 says what is compared and why)."""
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
    # --depth on a complete clone would make it shallow; FETCH_HEAD is left alone, since a running merge tool reads it.
    need(root, "fetch", "--no-tags", "--no-write-fetch-head", *(["--depth=1"] if is_shallow(root) else []), "origin", commit)


def is_shallow(root: Path) -> bool:
    return need(root, "rev-parse", "--is-shallow-repository").strip() == "true"


def code(root: Path, commit: str, path: str) -> tuple[str, list[str]] | None:
    """The file's mode and its lines at the commit, or None when it has no such file. After line 1, which may be a shebang,
    whole-line comments and blank lines are left out."""
    entry = need(root, "ls-tree", commit, "--", path)
    if not entry:
        return None
    lines = need(root, "show", f"{commit}:{path}").splitlines()
    kept = [line for line in lines[1:] if line.strip() and not line.lstrip().startswith("#")]
    return entry.split()[0], lines[:1] + kept


def built_on(root: Path, main: str) -> str:
    """The commit of main that HEAD is built on, or main itself where a shallow checkout has no merge base."""
    done = git(root, "merge-base", "HEAD", main)
    if done.returncode == 0:
        return done.stdout.strip()
    if is_shallow(root):
        return main
    raise CannotRun(f"HEAD and {main} have no merge base: {done.stderr.strip()}")


def differing(root: Path, pin: str, other: str) -> list[str]:
    """The files the action runs that differ between the two commits."""
    paths = set()
    for commit in (pin, other):
        paths.update(need(root, "ls-tree", "-r", "--name-only", commit, "--", ACTION_DIR).splitlines())
        for name in ("action.yml", "action.yaml"):
            found = code(root, commit, f"{ACTION_DIR}/{name}")
            paths.update(LOADED.findall("\n".join(found[1] if found else [])))
    return sorted(path for path in paths if code(root, pin, path) != code(root, other, path))


def lagging(root: Path, pin: str, main: str = "origin/main") -> list[str]:
    """The files the action runs that differ between the pinned commit and the main HEAD is built on."""
    have(root, pin)
    return differing(root, pin, built_on(root, main))


def is_ancestor(root: Path, commit: str, of: str) -> bool:
    done = git(root, "merge-base", "--is-ancestor", commit, of)
    if done.returncode > 1:
        raise CannotRun(f"`git merge-base --is-ancestor {commit} {of}` failed: {done.stderr.strip()}")
    return done.returncode == 0


def off_main(root: Path, pin: str, main: str = "origin/main") -> bool:
    """Whether the pin is not a commit of main. A shallow checkout cannot tell, and reads as on main."""
    have(root, pin)
    return not is_shallow(root) and not is_ancestor(root, pin, main)


def repin_advice(root: Path, pin: str, main: str = "origin/main") -> str:
    """How to fix a bad pin: merge main when the pin is only newer than the branch, else repin."""
    base = built_on(root, main)
    if not is_ancestor(root, pin, base) and is_ancestor(root, pin, main) and not differing(root, pin, main):
        return "The pin is a newer commit of main than this branch is built on: run `git fetch origin main`, then merge origin/main."
    found = git(root, "grep", "-qF", pin, base, "--", ".github")
    if found.returncode > 1:
        raise CannotRun(f"`git grep` for the pin failed: {found.stderr.strip()}")
    repin = "in every `uses:` of merge-main under .github/workflows, put the sha of `git rev-parse origin/main` and today's date in `# main@<date>`."
    if found.returncode:
        return f"This branch set the pin, so merging main will not help. Run `git fetch origin main`, then here {repin}"
    return (
        "Run `git fetch origin main`, then this again. If it still fails and origin/main already names another pin, "
        f"merge origin/main. Otherwise repin in a PR of its own: {repin}"
    )


class PinTest(unittest.TestCase):
    def test_every_use_names_one_commit_with_its_date(self):
        self.assertEqual([], pin_of(REPO)[1])

    def test_the_pin_does_not_lag_main(self):
        pin, wrong = pin_of(REPO)
        self.assertIsNotNone(pin, wrong)
        try:
            found, stray = lagging(REPO, pin), off_main(REPO, pin)
            advice = repin_advice(REPO, pin) if found or stray else ""
        except CannotRun as error:
            self.fail(f"COULD NOT CHECK the merge-main pin {pin}. Run `git fetch origin main`, then this again. {error}")
        self.assertFalse(stray, f"the merge-main pin {pin} is not a commit of origin/main. {advice}")
        self.assertEqual([], found, f"the merge-main pin {pin} lags main in the files above. {advice}")

    def test_the_scan_sees_all_the_action_runs(self):
        action = (REPO / ACTION_DIR / "action.yml").read_text()
        self.assertEqual(["tools/ci-merge-main.sh"], LOADED.findall(action), "LOADED must see every script the action runs")
        script = "\n".join(
            line for line in (REPO / "tools/ci-merge-main.sh").read_text().splitlines() if not line.lstrip().startswith("#")
        )
        self.assertEqual({"tools/ci-merge-main.sh"}, set(re.findall(r"tools/[\w./-]+\.(?:sh|py)\b", script)))
        self.assertNotRegex(script, r"(?m)^\s*(source|\.)\s", "the pin check does not follow a sourced file")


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
        self.write("tools/merge.sh", "git merge\n# why\n\n")
        self.write("tools/other.sh", "echo\n")
        self.commit()
        self.assertEqual([], lagging(self.root, self.pin, "main"))

    def test_a_changed_script_and_a_new_action_file_are_lag(self):
        self.write("tools/merge.sh", "git merge --ff\n")
        self.write(f"{ACTION_DIR}/extra.sh", "echo\n")
        self.commit()
        self.assertEqual([f"{ACTION_DIR}/extra.sh", "tools/merge.sh"], lagging(self.root, self.pin, "main"))

    def test_a_changed_shebang_and_a_changed_mode_are_lag(self):
        self.write("tools/merge.sh", "#!/bin/sh\ngit merge\n")
        before = self.commit()
        self.write("tools/merge.sh", "#!/bin/bash\ngit merge\n")
        bash = self.commit()
        self.assertEqual(["tools/merge.sh"], lagging(self.root, before, "main"))
        (self.root / "tools/merge.sh").chmod(0o755)
        self.commit()
        self.assertEqual(["tools/merge.sh"], lagging(self.root, bash, "main"))

    def test_a_branch_lags_only_once_it_holds_mains_change(self):
        need(self.root, "branch", "topic")
        self.write("tools/merge.sh", "git merge --ff\n")
        self.commit()
        need(self.root, "checkout", "-q", "topic")
        self.assertEqual([], lagging(self.root, self.pin, "main"))
        need(self.root, "merge", "-q", "--ff-only", "main")
        self.assertEqual(["tools/merge.sh"], lagging(self.root, self.pin, "main"))

    def test_a_pin_that_is_not_on_main_is_named(self):
        need(self.root, "checkout", "-q", "-b", "side")
        self.write("tools/other.sh", "echo\n")
        side = self.commit()
        need(self.root, "checkout", "-q", "main")
        self.assertTrue(off_main(self.root, side, "main"))
        self.assertFalse(off_main(self.root, self.pin, "main"))

    def test_the_advice_tells_a_pin_the_branch_set_from_mains_own(self):
        self.write(".github/workflows/ci.yml", f"{self.pin}\n")
        self.commit()
        need(self.root, "checkout", "-q", "-b", "topic")
        self.assertIn("merge origin/main", repin_advice(self.root, self.pin, "main"))
        need(self.root, "checkout", "-q", "-b", "side")
        self.write("tools/other.sh", "echo\n")
        side = self.commit()
        need(self.root, "checkout", "-q", "topic")
        self.write(".github/workflows/ci.yml", f"{side}\n")
        self.commit()
        self.assertIn("merging main will not help", repin_advice(self.root, side, "main"))

    def test_a_pin_newer_than_the_branch_is_mended_by_merging_main_unless_it_is_stale_there_too(self):
        need(self.root, "branch", "topic")
        self.write("tools/merge.sh", "git merge --ff\n")
        newer = self.commit()
        need(self.root, "checkout", "-q", "topic")
        self.write(".github/workflows/ci.yml", f"{newer}\n")
        self.commit()
        self.assertIn("then merge origin/main", repin_advice(self.root, newer, "main"))
        need(self.root, "checkout", "-q", "main")
        self.write("tools/merge.sh", "git merge --squash\n")
        self.commit()
        need(self.root, "checkout", "-q", "topic")
        self.assertIn("merging main will not help", repin_advice(self.root, newer, "main"))

    def test_a_pin_the_branch_already_holds_is_not_called_newer(self):
        self.write(".github/workflows/ci.yml", f"{self.pin}\n")
        self.commit()
        self.assertNotIn("newer commit", repin_advice(self.root, self.pin, "main"))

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
