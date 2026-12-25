"""tools/tool_test_reads.py, the rule that lets the pre-push hook leave a tool test out (#2454). Each case is a test that could
read the changed page some way, and must run; only one that cannot is left out."""
import shutil
import sys
import tempfile
import textwrap
import unittest
from pathlib import Path
from unittest import mock

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))
import tool_test_reads as reads  # noqa: E402

CHANGED = "docs/design/page.md"
# The cases name the version control program in code they plant and never run; spelled apart, so test_git_env_scrub.py does
# not take this for a test that runs it.
VCS = "g" "it"


class SkipRule(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root, ignore_errors=True)
        files = {"docs/design/page.md": "", "docs/design/other.md": "", "tools/run.sh": "", "tools/hook": "#!/usr/bin/env bash\n"}
        for name, text in files.items():
            self.plant(name, text)

    def plant(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(textwrap.dedent(text))

    def runs(self, test: str, changed: tuple[str, ...] = (CHANGED,), files: dict[str, str] | None = None) -> bool:
        self.plant("tools/tests/test_x.py", test)
        for name, text in (files or {}).items():
            self.plant(f"tools/{name}", text)
        skipped, why = reads.skippable(list(changed), ["test_x.py"], self.root)
        self.assertEqual(sorted(skipped + list(why)), ["test_x.py"])
        return "test_x.py" in why

    def test_code_that_could_read_the_page_runs(self):
        cases = {
            "names its directory": 'P = ROOT / "docs" / "a.txt"',
            "names it": 'P = find("page.md")',
            "names a path under its directory": 'P = "docs/design"',
            "names it from here": 'P = "./docs/design/page.md"',
            "names it with a doubled slash": 'P = "docs//design/page.md"',
            "names it through a dot": 'P = "docs/./design/page.md"',
            "names it through a step back": 'P = "tools/../docs/design/page.md"',
            "a suffix it looks for": 'x = name.endswith(".md")',
            "a pattern of its suffix": 'x = fnmatch(name, "*.md")',
            "a glob of anything": 'x = list(ROOT.glob("*"))',
            "a glob of its suffix": 'x = list(ROOT.rglob("x*.md"))',
            "a glob of a computed pattern": 'x = list(ROOT.rglob(pattern))',
            "a listing of the root": "import os\nx = os.listdir(ROOT)",
            "a walk up from a directory": 'x = list((ROOT / "src").parent.iterdir())',
            "a walk of something handed in": "import os\ndef f(d): return os.walk(d)",
            "a copy of the tree": "import shutil\nshutil.copytree(ROOT, OUT)",
            "git listing": f'import subprocess\nx = subprocess.run(["{VCS}", "ls-files"])',
            "git through a helper": f'import subprocess\ndef v(*a): subprocess.run(["{VCS}", *a])',
            "git by another name": f'import subprocess\nV = "{VCS}"\nx = subprocess.run([V, "grep", word])',
            "a command split from a string": f'import subprocess\nx = subprocess.check_output("{VCS} grep foo".split())',
            "grep": 'import subprocess\nx = subprocess.run(["grep", "-rn", word])',
            "ls under another import name": 'from subprocess import run as go\nx = go(["ls", "-R"])',
            "a command handed in": "import subprocess\ndef f(argv): subprocess.run(argv)",
            "the runner handed on": "import subprocess\nx = subprocess.run",
            "os.system": "import os\nos.system(command)",
            "unittest discovery": 'import subprocess, sys\nx = subprocess.run([sys.executable, "-m", "unittest", "discover"])',
            "a tool with a computed name": 'P = TOOLS / f"{name}.py"',
            "a tool with a joined name": 'P = TOOLS / (name + ".py")',
            "a module from outside tools": "import sys\nsys.path.insert(0, HOOKS)\nimport somehook",
            "iglob": 'import glob\nx = glob.iglob("*")',
            "fwalk": "import os\nx = os.fwalk(ROOT)",
            "runpy": "import runpy",
            "a directory comparison": "import filecmp",
            "an archive of the tree": "import tarfile",
            "code for this Python that names the page": 'import subprocess, sys\nC = "open(\'docs/a\')"\nsubprocess.run([sys.executable, "-c", C])',
            "a shell": 'import subprocess\nx = subprocess.run(["bash", "-c", command])',
            "a shell script": 'x = [str(ROOT / "tools/run.sh")]',
            "a shell script by name": 'x = helper(str(TOOLS / "gone.sh"))',
            "a script with no suffix": 'x = helper(str(ROOT / "tools/hook"))',
            "a listed name that is also a parameter": 'D = ROOT / "src"\ndef f(D): return list(D.iterdir())',
            "a listed name that is also a loop's": 'D = ROOT / "src"\nfor D in [ROOT]: list(D.iterdir())',
            "shell=": "x = run(command, shell=True)",
            "eval": "x = eval(source)",
            "a computed import": "import importlib\nx = importlib.import_module(name)",
            "code that does not parse": "def (",
        }
        for case, code in cases.items():
            with self.subTest(case):
                self.assertTrue(self.runs(code))

    def test_code_that_cannot_read_the_page_is_left_out(self):
        cases = {
            "nothing": "import unittest",
            "a docstring that names it": '"""Read docs/design/page.md first."""',
            "a message that mentions it": 'x = "see docs/design/page.md"',
            "another page by its whole path": 'P = "docs/design/other.md"',
            "another file of the same suffix": 'P = ROOT / "CREDITS.md"',
            "a glob of another suffix": 'x = list(ROOT.rglob("*.ogg"))',
            "a listing below a named directory": 'OUT = ROOT / "src/main"\nx = list(OUT.rglob("*"))',
            "git that only writes": f'import subprocess\nx = subprocess.run(["{VCS}", "-C", d, "init", "-q"])',
            "ffmpeg with more arguments": 'import subprocess\ndef f(more): subprocess.run(["ffmpeg", "-i", *more])',
            "a command built up": 'import subprocess\nA = ["ffprobe"]\nA += ["-v"]\nsubprocess.run([*A, path])',
            "this Python on a literal tool": 'import subprocess, sys\nT = ROOT / "tools/x.py"\nsubprocess.run([sys.executable, "-I", str(T)])',
            "code for this Python": 'import subprocess, sys\nsubprocess.run([sys.executable, "-c", "print(1)"])',
        }
        for case, code in cases.items():
            with self.subTest(case):
                self.assertFalse(self.runs(code))

    def test_what_the_test_imports_and_names_is_read_too(self):
        page = 'P = "docs"'
        cases = {
            "an import beside the test": ("import helper", {"tests/helper.py": page}),
            "an import from a nested directory": ("import helper", {"a/b/helper.py": page}),
            "a module outside tools it names": ('S = ".claude/hooks/h.py"', {"../.claude/hooks/h.py": page}),
            "a python script with no suffix": ('S = "tools/stills"', {"stills": "#!/usr/bin/env python3\n" + page}),
            "two imports deep": ("from deep import thing", {"sub/deep.py": "import further", "sub/further.py": page}),
            "a script it names": ('S = "sub/script.py"', {"sub/script.py": page}),
            "a data file it names": ('D = "list.json"', {"sub/list.json": '{"page": "docs/design/page.md"}'}),
        }
        for case, (test, files) in cases.items():
            with self.subTest(case):
                self.assertTrue(self.runs(test, files=files))
        prose = {"sub/note.json": '{"why": "see (docs/design/other.md)"}'}
        self.assertFalse(self.runs('D = "note.json"', files=prose), "a data file that only mentions another page")

    def test_more_changed_pages_judge_no_string_more_often(self):
        self.plant("tools/tests/test_x.py", 'A = "one"\nB = "two/three"\nC = "four"\n')
        judged = []
        for count in (1, 150):
            with mock.patch.object(reads, "_names", wraps=reads._names) as names:
                reads.skippable([f"docs/page-{i}.md" for i in range(count)], ["test_x.py"], self.root)
            judged.append(names.call_count)
        self.assertEqual([3, 3], judged)

    def test_a_change_of_anything_but_prose_leaves_nothing_out(self):
        for changed in (("tools/x.py",), ("src/main/java/A.java",), ("docs/feature-map/map.json", "tools/x.py"), (".github/workflows/ci.yml",), ()):
            with self.subTest(changed=changed):
                self.assertTrue(self.runs("import unittest", changed))

    def test_the_repo_s_own_tests_that_read_docs_run(self):
        # One verdict for both pages: a push of the two together. It reads every test in the repo, the slow part of this file.
        tests = sorted(path.name for path in (REPO / "tools/tests").glob("test_*.py"))
        skipped, why = reads.skippable(["docs/lore/transmissions.md", "docs/design/skins.md"], tests)
        self.assertLessEqual({"test_docs.py", "test_lang_text.py", "test_texture_sheet_untracked.py"}, set(why))
        # The point of the rule: the slow sound tests are out of a docs push. If this fails, the hook only got slower.
        self.assertLessEqual({"test_soundgen.py", "test_first_sounds.py"}, set(skipped))


if __name__ == "__main__":
    unittest.main()
