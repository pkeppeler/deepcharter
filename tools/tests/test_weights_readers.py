"""Every tool test that reads the repo's own test weights is one of landing_weights.JUDGES, which a landing runs before a line it measured
counts in full (#2780). A landing changes those files with no CI run, so a test it does not know of could turn main red.

A test file that has a way to the files (a module or function in DOORS, or a file's name) is run, and fails here if it opens one of them.
The checks gate_checks.py runs need Gradle, so they cannot be judges: they read the files through gate_batch.checked_in_weights alone,
which leaves the marked lines out. Not seen: a test that starts a program which reads them, and a shell test."""
import ast
import re
import subprocess
import sys
import tempfile
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))
import landing_weights  # noqa: E402

TESTS = REPO / "tools/tests"
MODULES = {"ci_affected", "landing_weights", "server_weights", "client_weights", "test_ci_affected", "test_ci_budget"}
FUNCTIONS = {"parse_weights", "settled_weights", "provisional", "weights_file", "checked_in_weights"}
FILE_NAME = re.compile(r"(client|server)-test-weights\.txt")
SENTINEL = "opened weights files:"
# Runs one test file and prints SENTINEL and each weights file of the repo that it opened, on a line of its own.
WATCH = """
import os, sys, unittest
repo, tests, name, sentinel = sys.argv[1:]
files = {os.path.join(repo, "gradle", f"{suite}-test-weights.txt") for suite in ("client", "server")}
opened = set()
def watch(event, args):
    if event == "open" and isinstance(args[0], (str, os.PathLike)) and os.path.realpath(args[0]) in files:
        opened.add(os.path.basename(args[0]))
sys.addaudithook(watch)
sys.path[:0] = [tests, os.path.join(repo, "tools", "tests")]
suite = unittest.defaultTestLoader.discover(tests, pattern=name)
unittest.TextTestRunner(stream=open(os.devnull, "w")).run(suite)
print()
print(sentinel, *sorted(opened))
"""


def doors(source: str) -> set[str]:
    """The ways to the weights files that this code names. The file's name handed to checked_in_weights is none of its own."""
    found = set()
    tree = ast.parse(source)
    handed = {id(arg) for node in ast.walk(tree) if isinstance(node, ast.Call) and "checked_in_weights" in ast.unparse(node.func) for arg in node.args}
    for node in ast.walk(tree):
        if isinstance(node, (ast.Import, ast.ImportFrom)):
            found |= MODULES & {getattr(node, "module", None), *(alias.name for alias in node.names)}
            found |= FUNCTIONS & {alias.name for alias in node.names}
        elif isinstance(node, ast.Attribute):
            found |= FUNCTIONS & {node.attr}
        elif isinstance(node, ast.Name):
            found |= FUNCTIONS & {node.id}
        elif isinstance(node, ast.Constant) and isinstance(node.value, str) and id(node) not in handed and FILE_NAME.search(node.value):
            found.add("a weights file's name")
    return found


def unknown_readers(tests: Path) -> dict[str, str]:
    """The test files of this directory that open a weights file of the repo and are no judge, with what each opened."""

    def opened(path: Path) -> str:
        ran = subprocess.run([sys.executable, "-I", "-c", WATCH, str(REPO), str(tests), path.name, SENTINEL], capture_output=True, text=True, cwd=REPO)
        said = [line.removeprefix(SENTINEL).strip() for line in ran.stdout.splitlines() if line.startswith(SENTINEL)]
        return said[-1] if said else f"it did not run to its end: {ran.stderr}"

    known = {*landing_weights.JUDGES, Path(__file__).name}
    paths = [path for path in sorted(tests.glob("test_*.py")) if path.name not in known and doors(path.read_text())]
    with ThreadPoolExecutor(4) as pool:
        return {path.name: files for path, files in zip(paths, pool.map(opened, paths)) if files}


class WeightsReadersTest(unittest.TestCase):
    def test_every_test_that_reads_the_weights_is_a_judge(self):
        self.assertEqual({}, unknown_readers(TESTS), "add it to JUDGES in tools/landing_weights.py, and let it read ci_shards.settled_weights")

    def test_the_gate_checks_read_them_without_the_marked_lines(self):
        for path in sorted({*TESTS.glob("*gate_check.py"), *TESTS.glob("gate_*.py")}):
            allowed = {"checked_in_weights"} | ({"settled_weights"} if path.name == "gate_batch.py" else set())
            with self.subTest(path.name):
                self.assertEqual(set(), doors(path.read_text()) - allowed, "read them through gate_batch.checked_in_weights")

    def test_a_new_reader_is_named_and_one_of_its_own_tree_is_not(self):
        head = f"import sys, unittest\nfrom pathlib import Path\nREPO = Path({str(REPO)!r})\nsys.path.insert(0, str(REPO / 'tools'))\n"
        case = "class T(unittest.TestCase):\n    def test_it(self):\n        "
        bodies = {
            "test_direct.py": f"{head}{case}(REPO / 'gradle/client-test-weights.txt').read_text()\n",
            "test_plan.py": f"{head}import ci_affected\n{case}ci_affected.plan(['docs/a.md'], '1-x', set(), 16, 34)\n",
            "test_own.py": f"{head}import ci_shards, tempfile\n{case}ci_shards.parse_weights(Path(tempfile.mkstemp()[1]))\n",
            "test_none.py": f"{head}{case}pass\n",
            "test_prints.py": f"{head}import ci_shards, tempfile\n{case}print('hello', ci_shards.parse_weights(Path(tempfile.mkstemp()[1])))\n",
        }
        with tempfile.TemporaryDirectory() as directory:
            for name, body in bodies.items():
                (Path(directory) / name).write_text(body)
            both = "client-test-weights.txt server-test-weights.txt"
            self.assertEqual(unknown_readers(Path(directory)), {"test_direct.py": "client-test-weights.txt", "test_plan.py": both})


if __name__ == "__main__":
    unittest.main()
