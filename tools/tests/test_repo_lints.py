"""A shell test that reads the repo's own files says whether the pre-push hook runs it (#2447, tools/repo-lints.sh).

A source change can turn such a test red, and CI skips drafts, so it would first fail in a merge batch. "Reads the repo's own
files" is judged from the test's text: it names a path under the repo root outside tools/, or runs find, grep -r or a
`for` glob over the root or tools/, or changes into the root. A path that only names the tool under test (a script in tools/, a hook, .python-version) does not count. Not seen:
a relative path after a `cd` it cannot tie to the root, `git ls-files` or `git grep`, a root held in a variable set any other way than the ones below, and
a check done by a tool the test calls with the root as its argument.
"""
import re
import subprocess
import unittest
from pathlib import Path

import git_env

ROOT = Path(__file__).resolve().parents[2]
TESTS = ROOT / "tools" / "tests"

# NAME=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd) and its two-level, derived and git forms.
FROM_SCRIPT = re.compile(r'^\s*(\w+)=\$\(cd "\$\(dirname "\$\{?(?:BASH_SOURCE\[0\]|0)\}?"\)/(\.\.(?:/\.\.)?)" && pwd')
FROM_OTHER = re.compile(r'^\s*(\w+)=\$\(cd "\$\{?(\w+)\}?/\.\." && pwd')
FROM_GIT = re.compile(r"^\s*(\w+)=\$\(git rev-parse --show-toplevel")
TOOL_UNDER_TEST = re.compile(r"\.python-version|\.githooks/pre-push|\.claude/hooks/[\w.-]+\.sh")


def reads_repo(text: str) -> bool:
    roots: set[str] = set()
    tools: set[str] = set()
    for line in text.splitlines():
        if line.lstrip().startswith("#"):
            continue
        if match := FROM_SCRIPT.match(line):
            (roots if match[2] == "../.." else tools).add(match[1])
        elif (match := FROM_OTHER.match(line)) and match[2] in tools:
            roots.add(match[1])
        elif match := FROM_GIT.match(line):
            roots.add(match[1])
        if uses_path(line, roots, tools):
            return True
    return False


def uses_path(line: str, roots: set[str], tools: set[str]) -> bool:
    # What a test reads after `cd`ing to the root is a relative path, so the cd itself counts. Deriving another root does not.
    for name in roots:
        if re.search(rf'\bcd "?\$\{{?{name}\}}?"?(?=\s|[;&|)]|$)', line):
            return True
    for name in roots | tools:
        for found in re.finditer(rf'\$\{{?{name}\b\}}?"?(/[^\s"\';|&)]*(?:"/[^\s"\';|&)]*)?)?', line):
            path = (found[1] or "").replace('"', "").lstrip("/")
            searched = re.search(r"\bfind\b|\bgrep -\w*r\w*\b|^\s*for \w+ in\b", line[: found.start()])
            if searched and (searched[0].strip().startswith(("find", "grep")) or "*" in path):
                return True
            if name in tools:
                if not path.startswith("../"):
                    continue
                path = path[3:]
            if path and path.split("/")[0] != "tools" and not TOOL_UNDER_TEST.fullmatch(path):
                return True
    return False


def marked() -> dict[str, str]:
    """Test file name to the text of its marker, from the one reader of the markers."""
    lister = [str(ROOT / "tools" / "repo-lints.sh"), "--list"]
    out = subprocess.run(lister, capture_output=True, text=True, check=True, env=git_env.clean_env(ROOT)).stdout
    return {Path(name).name: how for name, how in (line.split("\t", 1) for line in out.splitlines())}


class RepoLintMarkers(unittest.TestCase):
    def test_every_shell_test_that_reads_the_repo_is_marked(self):
        markers = marked()
        unmarked = [p.name for p in sorted(TESTS.glob("*.test.sh")) if p.name not in markers and reads_repo(p.read_text())]
        self.assertEqual(
            [],
            unmarked,
            "these shell tests read the repo's own files: add '# repo-lint' to each one's header comment so the pre-push hook runs "
            "it, or '# repo-lint: not-run <reason>' (tools/repo-lints.sh lists the forms)",
        )

    def test_every_marker_is_well_formed(self):
        for name, how in marked().items():
            with self.subTest(name):
                self.assertRegex(how, r"^$|^needs [\w-]+( [\w-]+)*$|^not-run (\S+ +){2,}\S+")

    def test_the_hook_has_something_to_run(self):
        self.assertTrue([how for how in marked().values() if not how.startswith("not-run")])

    def test_what_counts_as_reading_the_repo(self):
        head = 'root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)\ntools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)\n'
        reads = [
            'hits=$(scan "$root/src")',
            'ci="$root/.github/workflows/ci.yml"',
            'find "$root/tools" -name "*.sh"',
            'for hook in "$root"/.githooks/*; do :; done',
            'grep -rn x "${tools}"',
            'ids=$(cd "$root" && list_ids)',
            'real=$(cd "$tools/.." && pwd)\ncd "$real"',
            'for f in "$tools"/*.sh; do :; done',
            'cat "$tools/../docs/a.md"',
            'docs=$(cd "$tools/.." && pwd)\ncat "$docs/README.md"',
        ]
        for line in reads:
            with self.subTest(line):
                self.assertTrue(reads_repo(head + line))
        ignores = [
            'bash "$root/tools/ci-gl-fetch.sh"',
            'cp "$root/.python-version" "$work/"',
            'cp "$root/.githooks/pre-push" "$work/.githooks/pre-push"',
            'hook="$root/.claude/hooks/no-pattern-kill.sh"',
            'source "$tools/lib/adr.sh"',
            'cp "$tools"/lib/*.sh "$work/"',
            '# find "$root/src"',
            'repo=$work/repo\ncat "$repo/docs/a.md"',
            'repo=$work/repo\ncd "$repo"',
            'cd "$root/tools"',
        ]
        for line in ignores:
            with self.subTest(line):
                self.assertFalse(reads_repo(head + line))


if __name__ == "__main__":
    unittest.main()
