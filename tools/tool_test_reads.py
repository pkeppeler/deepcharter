#!/usr/bin/env python3
"""Usage: tools/py tools/tool_test_reads.py <changed path>...   (prints which tool tests may be skipped for that change, and why the
rest run; tools/tool_tests.py asks `skippable`)

Which Python tool tests a change cannot reach, judged from what each test reads. A test is skipped only when every changed path is
prose (docs/** or a *.md file) and nothing its code holds could reach one of those paths. Its code is the test file, the repo
modules it imports and the .py files under tools/ it names, followed as far as they go, plus the .json and .txt files under tools/
it names. It runs when that code:

  - holds a string (docstrings apart) with a changed path's top directory, file name or suffix ("docs", "README.md", ".md"),
    in the code it hands to `python -c` too;
  - lists files with a pattern that can match a changed path: glob, iglob or rglob with any pattern not ending in another suffix,
    iterdir, listdir, scandir, walk, copytree;
  - starts any command but ffmpeg, ffprobe, `git init/add/commit/config`, and this Python on a tool named by a literal or on code
    held in the file; or names a shell script, or puts a .py name together;
  - runs code or walks a tree in a way not looked into (exec, eval, runpy, tarfile, a computed import), or imports a module that
    is neither Python's own nor under tools/;
  - or cannot be parsed.

Not seen: a path put together from pieces none of which holds the directory, name or suffix ("do" + "cs"), a path read from a
file this did not scan (outside tools/, or named by a computed name), what `python -c` code does beyond the paths it spells, a
test that only asks whether a file exists by such a path, and a way of reading files that none of the lists above knows. CI runs
every test, so such a miss is a red merge batch and not a hidden fault. A change of anything but prose runs every test: a
generator's inputs are too many to tell."""
import ast
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
# A test runs when its code starts a command that is not one of these: ffmpeg or ffprobe, this Python running a tool named by a
# literal (or code held in the file), and git doing one of the things below. None of them reads the tree on its own.
MEDIA = {"ffmpeg", "ffprobe"}
GIT_WRITES = {"init", "add", "commit", "config"}
RUNNERS = {"run", "Popen", "call", "check_call", "check_output"}
# Every other way to start a program, by module.
OTHER_RUNNERS = re.compile(r"subprocess\.(getoutput|getstatusoutput)|os\.(system|popen|posix_spawnp?|exec\w+|spawn\w+)|asyncio\.create_subprocess_\w+")
SHELL_SCRIPT = re.compile(r"[\w./-]*\w\.sh")
# Calls that run code or list a tree in a way this does not look into, and modules that do.
OPAQUE_CALLS = {"exec", "eval", "__import__", "import_module", "spec_from_file_location", "run_path", "run_module", "discover"}
OPAQUE_MODULES = {"runpy", "tarfile", "filecmp"}
LISTING_CALLS = {"iterdir", "listdir", "scandir", "walk", "fwalk", "copytree", "make_archive"}
GLOB_CALLS = {"glob", "iglob", "rglob"}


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


def _dotted(node: ast.expr, imported: dict[str, str]) -> str:
    """The module path of a name or attribute, through the file's imports: "subprocess.run" for `run` or `sp.run`."""
    if isinstance(node, ast.Name):
        return imported.get(node.id, node.id)
    if isinstance(node, ast.Attribute):
        return f"{_dotted(node.value, imported)}.{node.attr}"
    return ""


def _words(node: ast.expr | None, bound: dict[str, list[ast.expr | None]], seen: frozenset[str] = frozenset()) -> list[list[ast.expr]]:
    """The command lines an argv expression can be, each as its parts from the front; empty when its head cannot be told."""
    if isinstance(node, ast.BinOp) and isinstance(node.op, ast.Add):
        return _words(node.left, bound, seen)
    if isinstance(node, (ast.List, ast.Tuple)) and node.elts:
        first, rest = node.elts[0], node.elts[1:]
        if isinstance(first, ast.Starred):
            return [head + rest for head in _words(first.value, bound, seen)]
        if isinstance(first, ast.Name):
            values = bound.get(first.id, [])
            if values and all(isinstance(v, ast.Constant) for v in values):
                return [[v, *rest] for v in values if v is not None]
        return [[first, *rest]]
    if isinstance(node, ast.Name) and node.id not in seen:
        values = bound.get(node.id, [])
        lines = [_words(v, bound, seen | {node.id}) for v in values]
        return [line for found in lines for line in found] if lines and all(lines) else []
    return []


def _parts(node: ast.expr | None, bound: dict[str, list[ast.expr | None]], seen: frozenset[str] = frozenset()) -> list[str]:
    """The literal strings an expression is built from, through the names bound in the file."""
    if node is None:
        return []
    found = []
    for child in ast.walk(node):
        if isinstance(child, ast.Constant) and isinstance(child.value, str):
            found.append(child.value)
        elif isinstance(child, ast.Name) and child.id not in seen:
            for value in bound.get(child.id, []):
                found += _parts(value, bound, seen | {child.id})
    return found


def _safe(line: list[ast.expr], bound: dict[str, list[ast.expr | None]]) -> bool:
    head, rest = line[0], line[1:]
    if isinstance(head, ast.Constant) and head.value in MEDIA:
        return True
    if isinstance(head, ast.Constant) and head.value == "git":
        while len(rest) > 1 and isinstance(rest[0], ast.Constant) and rest[0].value in ("-C", "-c"):
            rest = rest[2:]
        return bool(rest) and isinstance(rest[0], ast.Constant) and rest[0].value in GIT_WRITES
    if ast.unparse(head) == "sys.executable":
        while rest and isinstance(rest[0], ast.Constant) and rest[0].value in ("-I", "-B"):
            rest = rest[1:]
        if len(rest) > 1 and isinstance(rest[0], ast.Constant) and rest[0].value == "-c":
            return bool(_parts(rest[1], bound))
        return bool(rest) and any(part.endswith(".py") for part in _parts(rest[0], bound))
    return False


def _code_strings(line: list[ast.expr], bound: dict[str, list[ast.expr | None]]) -> list[str]:
    """The strings inside the code a command hands to this Python with -c: its paths are read too."""
    found = []
    for flag, code in zip(line, line[1:]):
        if isinstance(flag, ast.Constant) and flag.value == "-c" and ast.unparse(line[0]) == "sys.executable":
            for part in _parts(code, bound):
                try:
                    tree = ast.parse(part)
                except (SyntaxError, ValueError):
                    continue
                found += [n.value for n in ast.walk(tree) if isinstance(n, ast.Constant) and isinstance(n.value, str)]
    return found


def _scopes(nodes: list[ast.AST]) -> dict[int, dict[str, list[ast.expr | None]]]:
    """For each node in a function, what its names are bound to there; under 0, for the rest of the file. `x += [...]` adds to
    the end of a command line and leaves its head as it was, so it is no new binding."""
    added = {id(node.target) for node in nodes if isinstance(node, ast.AugAssign)}
    functions = [node for node in nodes if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef))]
    inside = {id(child) for function in functions for child in ast.walk(function)}
    skipped = inside | added
    scopes = {0: _bindings([node for node in nodes if id(node) not in skipped])}
    for function in functions:  # outer before inner, as ast.walk lists them, so the inner one has the last word
        own = list(ast.walk(function))
        local = scopes.get(id(function), scopes[0]) | _bindings([node for node in own if id(node) not in added])
        scopes.update((id(node), local) for node in own)
    return scopes


def _computed_script(node: ast.AST) -> bool:
    """A .py path put together at run time: f"{name}.py", name + ".py", path.with_suffix(".py")."""
    def py(part: ast.AST) -> bool:
        return isinstance(part, ast.Constant) and isinstance(part.value, str) and part.value.endswith(".py") and " " not in part.value

    if isinstance(node, ast.JoinedStr):
        spaced = any(isinstance(v, ast.Constant) and re.search(r"\s", str(v.value)) for v in node.values)
        return not spaced and py(node.values[-1]) and any(isinstance(v, ast.FormattedValue) for v in node.values)
    if isinstance(node, ast.BinOp) and isinstance(node.op, ast.Add):
        return py(node.right) and not isinstance(node.left, ast.Constant)
    return isinstance(node, ast.Call) and _name(node) == "with_suffix" and any(map(py, node.args))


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
    # argv names: `args += [...]` adds to the end and leaves the head as it was.
    scopes = _scopes(nodes)
    imported = {alias.asname or alias.name: alias.name for node in nodes if isinstance(node, ast.Import) for alias in node.names}
    imported |= {alias.asname or alias.name: f"{node.module}.{alias.name}"
                 for node in nodes if isinstance(node, ast.ImportFrom) for alias in node.names}
    called = {id(node.func) for node in nodes if isinstance(node, ast.Call)}
    runners = {f"subprocess.{name}" for name in RUNNERS}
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
        if _computed_script(node):
            code.opaque = code.opaque or f"{where} puts a script's name together"
        if isinstance(node, (ast.Name, ast.Attribute)) and id(node) not in called and _dotted(node, imported) in runners:
            code.opaque = code.opaque or f"{where} hands on {_dotted(node, imported)}, which this cannot follow"
        for root_name in ([a.name for a in node.names] if isinstance(node, ast.Import)
                          else [node.module] if isinstance(node, ast.ImportFrom) and node.module and not node.level else []):
            top = root_name.split(".")[0]
            if top in OPAQUE_MODULES or (top not in sys.stdlib_module_names and not files.module_files(root_name)):
                code.opaque = code.opaque or f"{where} imports {root_name}, which this cannot follow"
        if isinstance(node, ast.Call):
            dotted = _dotted(node.func, imported)
            if OTHER_RUNNERS.fullmatch(dotted):
                code.opaque = code.opaque or f"{where} calls {dotted}, which this cannot follow"
            elif dotted in runners:
                argv = node.args[0] if node.args else next((k.value for k in node.keywords if k.arg == "args"), None)
                heads = scopes.get(id(node), scopes[0])
                lines = _words(argv, heads)
                if not lines or not all(_safe(line, heads) for line in lines):
                    code.opaque = code.opaque or f"{where} runs `{ast.unparse(argv)[:60] if argv else 'a command'}`, which this cannot follow"
                for line in lines:
                    for text in _code_strings(line, heads):
                        code.strings.append((text, where))
                        further += files.named_files(path, text)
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
