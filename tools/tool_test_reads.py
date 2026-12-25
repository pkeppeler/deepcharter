#!/usr/bin/env python3
"""Usage: tools/py tools/tool_test_reads.py <changed path>...   (prints which tool tests may be skipped for that change, and why the
rest run; tools/tool_tests.py asks `skippable`)

Which Python tool tests a change cannot reach, judged from what each test reads. A test is skipped only when every changed path is
prose (docs/** or a *.md file) and nothing its code holds could reach one of those paths. Its code is the test file, the repo
modules it imports and the .py files under tools/ it names, followed as far as they go, plus the .json and .txt files under tools/
it names. It runs when that code:

  - holds a string (docstrings apart) with a changed path's top directory, file name or suffix ("docs", "README.md", ".md");
  - lists files with a pattern that can match a changed path: glob or rglob with any pattern not ending in another suffix,
    iterdir, listdir, scandir, walk, copytree;
  - hands the work to something this cannot read: git listing or searching a tree, a shell or a shell script, shell=True, exec,
    eval, an import by a computed name;
  - or cannot be parsed.

Not seen: a path put together from pieces none of which holds the directory, name or suffix ("do" + "cs"), a path read from a
file this did not scan (outside tools/, or named by a computed name), and a test that only asks whether a file exists by such a
path. A change of anything but prose runs every test: a generator's inputs are too many to tell."""
import ast
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
# A command line this cannot follow: a shell, or git listing or searching a tree.
SHELLS = {"bash", "sh", "zsh", "find"}
GIT_LISTINGS = {"ls-files", "ls-tree", "grep", "archive", "diff", "log", "status", "show"}
# These mean nothing but git's listing, however the command is put together.
ALWAYS_OPAQUE = {"ls-files", "ls-tree"}
SHELL_SCRIPT = re.compile(r"[\w./-]*\w\.sh")
# Calls that run code or list a directory with no pattern.
OPAQUE_CALLS = {"exec", "eval", "__import__", "import_module", "spec_from_file_location", "system", "popen"}
LISTING_CALLS = {"iterdir", "listdir", "scandir", "walk", "copytree", "make_archive"}
GLOB_CALLS = {"glob", "rglob"}


def is_prose(path: str) -> bool:
    return path.startswith("docs/") or path.endswith(".md")


class Code:
    """What one test's code holds: the strings, the glob patterns and the first thing found that cannot be followed."""

    def __init__(self) -> None:
        self.strings: list[tuple[str, str]] = []  # (text, file it is in)
        self.globs: list[tuple[str, str]] = []  # (pattern, file)
        self.files: set[Path] = set()
        self.opaque: str | None = None


def _docstrings(nodes: list[ast.AST]) -> set[int]:
    return {id(node.value) for node in nodes if isinstance(node, ast.Expr) and isinstance(node.value, ast.Constant)}


def _name(call: ast.Call) -> str:
    func = call.func
    return func.attr if isinstance(func, ast.Attribute) else func.id if isinstance(func, ast.Name) else ""


def _command(node: ast.AST) -> str | None:
    """The command of an argv literal or a git() call that this cannot follow, else None."""
    if isinstance(node, (ast.List, ast.Tuple)):
        words = [e.value for e in node.elts if isinstance(e, ast.Constant) and isinstance(e.value, str)]
        first = node.elts[0] if node.elts else None
        if isinstance(first, ast.Constant) and first.value in SHELLS:
            return str(first.value)
        if "git" in words and (listing := GIT_LISTINGS.intersection(words)):
            return f"git {min(listing)}"
    elif isinstance(node, ast.Call) and _name(node).lstrip("_") == "git":
        for arg in node.args:
            if isinstance(arg, ast.Constant) and arg.value in GIT_LISTINGS:
                return f"git {arg.value}"
    return None


def _below(node: ast.expr | None, assigned: dict[str, list[ast.expr | None]], seen: frozenset[str] = frozenset()) -> bool:
    """True when a directory expression is below one named by a literal (`x / "name"`, or anything under that), so that listing it
    reaches a changed path only if some string names its directory."""
    if isinstance(node, ast.BinOp) and isinstance(node.op, ast.Div):
        right = node.right
        named = isinstance(right, ast.Constant) and isinstance(right.value, str) and right.value not in (".", "..", "")
        return named or _below(node.left, assigned, seen)
    if isinstance(node, ast.Name) and node.id not in seen:
        values = assigned.get(node.id, [])
        return bool(values) and all(_below(v, assigned, seen | {node.id}) for v in values)
    return False


class Tree:
    """The files under tools/, listed once, and each file's part, which the tests share."""

    def __init__(self, tools: Path) -> None:
        self.tools = tools
        found = [p for p in tools.rglob("*") if "__pycache__" not in p.parts]
        self.directories = [tools, *sorted(p for p in found if p.is_dir())]
        self.named: dict[str, list[Path]] = {}
        for path in sorted(p for p in found if p.is_file()):
            self.named.setdefault(path.name, []).append(path)
        self.read: dict[Path, tuple[Code, list[Path]]] = {}

    def module_files(self, name: str) -> list[Path]:
        """Every file under tools/ that an import of `name` could mean: the tools put their own directories on sys.path."""
        *package, last = name.split(".")
        found = [*self.named.get(f"{last}.py", []), *(p for p in self.named.get("__init__.py", []) if p.parent.name == last)]
        return [p for p in found if not package or package[-1] in p.parts]

    def named_files(self, holder: Path, text: str) -> list[Path]:
        """The files a string names: a path from the holder's directory, tools/ or the repo, or a file name anywhere under tools/."""
        if not re.fullmatch(r"[\w./-]*[\w-]", text):
            return []
        found = [p for p in (holder.parent / text, self.tools / text, self.tools.parent / text) if p.is_file()]
        if not found and Path(text).suffix:
            found = self.named.get(Path(text).name, [])
        # A script with no suffix (tools/diff-stills, a hook) is code too.
        return [p for p in found if p.suffix in (".py", ".json", ".txt") or (not p.suffix and p.read_bytes()[:2] == b"#!")]


def _bindings(nodes: list[ast.AST]) -> dict[str, list[ast.expr | None]]:
    """Every value each name is bound to in a file; None for a binding that is not a plain assignment (a parameter, a loop)."""
    bound: dict[str, list[ast.expr | None]] = {}
    plain: set[int] = set()
    for node in nodes:
        if isinstance(node, ast.Assign):
            for target in node.targets:
                if isinstance(target, ast.Name):
                    plain.add(id(target))
                    bound.setdefault(target.id, []).append(node.value)
    for node in nodes:
        if isinstance(node, ast.arg):
            bound.setdefault(node.arg, []).append(None)
        elif isinstance(node, ast.Name) and isinstance(node.ctx, ast.Store) and id(node) not in plain:
            bound.setdefault(node.id, []).append(None)
    return bound


def _read(path: Path, files: Tree) -> tuple[Code, list[Path]]:
    """What one file holds, and the files it leads to."""
    tools = files.tools
    code, further = Code(), []
    where = path.relative_to(tools.parent).as_posix()
    source = path.read_bytes()
    script = not path.suffix and source[:2] == b"#!"
    if script and b"python" not in source.split(b"\n", 1)[0]:
        code.opaque = f"{where} is a script this cannot follow"
        return code, further
    if path.suffix != ".py" and not script:
        code.strings.append((path.read_text(errors="replace"), where))
        return code, further
    try:
        tree = ast.parse(path.read_text())
    except (SyntaxError, UnicodeDecodeError, ValueError) as error:
        code.opaque = f"{where} cannot be parsed ({error.__class__.__name__})"
        return code, further
    nodes = list(ast.walk(tree))
    skipped = _docstrings(nodes)
    assigned = _bindings(nodes)
    for node in nodes:
        imports = []
        if isinstance(node, ast.Import):
            imports = [alias.name for alias in node.names]
        elif isinstance(node, ast.ImportFrom):
            imports = [node.module or "", *(f"{node.module}.{alias.name}" if node.module else alias.name for alias in node.names)]
        elif isinstance(node, ast.Constant) and isinstance(node.value, str) and id(node) not in skipped:
            code.strings.append((node.value, where))
            further += files.named_files(path, node.value)
            if SHELL_SCRIPT.fullmatch(node.value):
                code.opaque = code.opaque or f"{where} names the shell script {node.value}, which this cannot follow"
            elif node.value in ALWAYS_OPAQUE:
                code.opaque = code.opaque or f"{where} runs git {node.value}, which this cannot follow"
        if command := _command(node):
            code.opaque = code.opaque or f"{where} runs {command}, which this cannot follow"
        if isinstance(node, ast.Call):
            name = _name(node)
            # What is listed: the object of a method, or the first argument of os.listdir, shutil.copytree and the like.
            func = node.func
            target = func.value if isinstance(func, ast.Attribute) and not (isinstance(func.value, ast.Name)
                     and func.value.id in ("os", "shutil")) else node.args[0] if node.args else None
            if name in OPAQUE_CALLS or any(k.arg == "shell" for k in node.keywords):
                code.opaque = code.opaque or f"{where} calls {name or 'with shell='}, which this cannot follow"
            elif name in LISTING_CALLS and not _below(target, assigned):
                code.opaque = code.opaque or f"{where} lists a directory with {name}"
            elif name in GLOB_CALLS and not _below(target, assigned):
                pattern = node.args[-1] if node.args else None
                if isinstance(pattern, ast.Constant) and isinstance(pattern.value, str):
                    code.globs.append((pattern.value, where))
                else:
                    code.opaque = code.opaque or f"{where} globs a pattern that is not a literal"
        for module in imports:
            if module:
                further += files.module_files(module)
    return code, further


def code_of(test: Path, tree: Tree) -> Code:
    """Everything a test's code holds."""
    code = Code()
    waiting = [test]
    while waiting:
        path = waiting.pop()
        if path in code.files:
            continue
        code.files.add(path)
        if path not in tree.read:
            tree.read[path] = _read(path, tree)
        part, further = tree.read[path]
        code.strings += part.strings
        code.globs += part.globs
        code.opaque = code.opaque or part.opaque
        waiting += further
    return code


def _names(word: str, path: str, root: Path) -> str | None:
    """What of `path` a string without spaces names: its top directory or file name as a segment, or its suffix as a bare
    suffix or pattern. A string that is itself another file of the repo names only that file."""
    if word != path and "/" in word and (root / word).is_file():
        return None
    segments = word.split("/")
    for token in (path.split("/")[0], Path(path).name):
        if token in segments:
            return token
    suffix = Path(path).suffix
    if suffix and (word == suffix or word.endswith("*" + suffix)):
        return suffix
    return None


def why_it_runs(code: Code, changed: list[str], root: Path) -> str | None:
    """Why this code may read one of the changed paths; None when it cannot."""
    if code.opaque:
        return code.opaque
    for path in changed:
        suffix = Path(path).suffix
        for text, where in code.strings:
            # A path here holds no space, so a sentence that mentions one (a message, a description) is not a read.
            data = where.endswith((".json", ".txt"))
            for word in re.split(r"[\s\"']+", text) if data else [text]:
                if not re.search(r"\s", word) and (hit := _names(word, path, root)):
                    return f"{where} names '{hit}'"
        for pattern, where in code.globs:
            other = Path(pattern).suffix
            if not re.fullmatch(r"\.\w+", other) or other == suffix:
                return f"{where} globs '{pattern}'"
    return None


def skippable(changed: list[str], tests: list[str], root: Path = ROOT) -> tuple[list[str], dict[str, str]]:
    """(the test files of `tests` the change cannot reach, and for each other one why it runs)."""
    tools = root / "tools"
    if not changed or not all(is_prose(path) for path in changed):
        other = next((path for path in changed if not is_prose(path)), "no changed path")
        return [], {test: f"the change is not prose alone ({other})" for test in tests}
    skipped, runs = [], {}
    tree = Tree(tools)
    for test in tests:
        reason = why_it_runs(code_of(tools / "tests" / test, tree), changed, root)
        if reason is None:
            skipped.append(test)
        else:
            runs[test] = reason
    return skipped, runs


def main(argv: list[str]) -> int:
    if not argv[1:]:
        print("usage: tools/py tools/tool_test_reads.py <changed path>...", file=sys.stderr)
        return 2
    tests = sorted(p.name for p in (ROOT / "tools/tests").glob("test_*.py"))
    skipped, runs = skippable(argv[1:], tests)
    for test in tests:
        print(f"{'skip' if test in skipped else 'run '} {test}{'' if test in skipped else ': ' + runs[test]}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
