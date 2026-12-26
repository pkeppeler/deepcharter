"""A GameTest environment is a batch of its own only while nobody else names it (#1383).

Environment ids are not registered: any test joins one by writing the same string, and nothing else fails. Pure Python over the
source text under `src/gametest/java`, so the CI `tool-tests` job (no JDK) runs it. An environment id is one that a
`@GameTest(environment = ...)` resolves to, or that has a `test_environment/<id>.json`. It fails:

- an environment id written by more than one file: as a literal, a concatenation, or a constant built from either;
- a `@GameTest` that takes its id from a constant of another class outside `test/support`, where the shared ones are kept;
- a second `@GameTest` on a `deepcharter-test:isolated_*` id, which is a batch of one test;
- a named `deepcharter-test:` environment with no JSON, and a JSON whose id no file writes;
- an `environment =` it cannot read, so that no id goes past it unseen.

It cannot see: a second class that uses a constant of `test/support`, but for an `isolated_*` one (that is how sharing is
meant; a comment on the constant or its class says why, and a reviewer judges it); ids outside `deepcharter-test:`; an
environment given to a test by anything but the `@GameTest` annotation; an id
assembled at run time outside an annotation or a `String` constant; a second name declared in one `String a = .., b = ..;`
unless an annotation uses it (then it is "cannot read"); unicode escapes.
"""
import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCES = Path("src/gametest/java")
ENVIRONMENTS = Path("src/gametest/resources/data/deepcharter-test/test_environment")
NAMESPACE = "deepcharter-test:"
ISOLATED = NAMESPACE + "isolated_"
ADVICE = "an environment is a batch of its own; give this test its own id and test_environment JSON"

TOKEN = re.compile(r'"""(?:\\.|[^\\])*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'|//[^\n]*|/\*.*?\*/', re.DOTALL)
PART = re.compile(r'\s*(?:"((?:\\.|[^"\\\n])*)"|([A-Za-z_$][\w$]*(?:\s*\.\s*[A-Za-z_$][\w$]*)*)|[+()])\s*')
CONSTANT = re.compile(r"\bString\s+(\w+)\s*=(?!=)")
ANNOTATION = re.compile(r"@(?:[\w.]+\.)?GameTest\s*\(")
ARGUMENT = re.compile(r"\benvironment\s*=")
STATIC_IMPORT = re.compile(r"\bimport\s+static\s+(?:\w+\.)*(\w+)\.(\w+)\s*;")


def without_comments(source: str) -> str:
    """The source with comments blanked, newlines and literals kept."""
    return TOKEN.sub(lambda m: re.sub(r"[^\n]", " ", m[0]) if m[0].startswith("/") else m[0], source)


def end_of_expression(code: str, start: int) -> int:
    """The index of the first `,`, `;` or closing parenthesis at or after `start` outside its own parentheses and literals."""
    depth = 0
    index = start
    while index < len(code):
        literal = TOKEN.match(code, index)
        if literal:
            index = literal.end()
            continue
        if code[index] == "(":
            depth += 1
        elif code[index] == ")":
            if depth == 0:
                break
            depth -= 1
        elif code[index] in ",;" and depth == 0:
            break
        index += 1
    return index


def arguments_of(code: str, start: int) -> str:
    """The text of an argument list from just after its `(` to the matching `)`."""
    end = end_of_expression(code, start)
    while end < len(code) and code[end] != ")":
        end = end_of_expression(code, end + 1)
    return code[start:end]


class Source:
    def __init__(self, path: Path, name: str, text: str):
        self.path = path
        self.name = name
        self.code = without_comments(text)
        self.constants: dict[str, list[str]] = {}
        for match in CONSTANT.finditer(self.code):
            value = self.code[match.end():end_of_expression(self.code, match.end())].strip()
            self.constants.setdefault(match[1], []).append(value)
        self.imported = {member: owner for owner, member in STATIC_IMPORT.findall(self.code)}

    def literals(self) -> set[str]:
        return {m[0][1:-1] for m in TOKEN.finditer(self.code) if m[0].startswith('"')}


class Unreadable(Exception):
    pass


class Tree:
    def __init__(self, root: Path):
        self.files = [Source(path, path.relative_to(root).as_posix(), path.read_text(encoding="utf-8"))
                      for path in sorted((root / SOURCES).rglob("*.java"))]
        self.classes: dict[str, list[Source]] = {}
        for source in self.files:
            self.classes.setdefault(source.path.stem, []).append(source)

    def value(self, text: str, source: Source, seen: frozenset = frozenset()) -> tuple[str, list[tuple[Source, str]]]:
        """What a string expression of `source` folds to, and the constants of other files it takes, each with its value."""
        folded, taken, position = "", [], 0
        while position < len(text):
            part = PART.match(text, position)
            if part is None:
                raise Unreadable
            position = part.end()
            if part[1] is not None:
                folded += part[1]
            elif part[2] is not None:
                value, more = self.constant(re.sub(r"\s", "", part[2]), source, seen)
                folded += value
                taken += more
        return folded, taken

    def constant(self, name: str, source: Source, seen: frozenset) -> tuple[str, list[tuple[Source, str]]]:
        owner, _, member = name.rpartition(".")
        if not owner and member not in source.constants:
            owner = source.imported.get(member, "")
        holder = source
        if owner and owner != source.path.stem:
            holders = self.classes.get(owner.rsplit(".", 1)[-1], [])
            if len(holders) != 1:
                raise Unreadable
            holder = holders[0]
        definitions = set(holder.constants.get(member, []))
        if len(definitions) != 1 or (holder.name, member) in seen:
            raise Unreadable
        value, taken = self.value(definitions.pop(), holder, seen | {(holder.name, member)})
        if holder is not source:
            taken.append((holder, value))
        return value, taken


def problems(root: Path) -> list[str]:
    tree = Tree(root)
    found: list[str] = []
    jsons = {NAMESPACE + path.relative_to(root / ENVIRONMENTS).with_suffix("").as_posix()
             for path in (root / ENVIRONMENTS).rglob("*.json")}
    named: dict[str, list[str]] = {}  # the id a test runs in, to the file of each of those tests
    writers: dict[str, set[str]] = {}
    for source in tree.files:
        for literal in source.literals():
            writers.setdefault(literal, set()).add(source.name)
        written = [text for texts in source.constants.values() for text in texts]
        for annotation in ANNOTATION.finditer(source.code):
            arguments = arguments_of(source.code, annotation.end())
            argument = ARGUMENT.search(arguments)
            if argument is None:
                continue
            text = arguments[argument.end():end_of_expression(arguments, argument.end())].strip()
            where = f"{source.name}:{source.code.count(chr(10), 0, annotation.start()) + 1}"
            try:
                environment, taken = tree.value(text, source)
            except Unreadable:
                found.append(f"{where}: cannot read `environment = {text}`; use a literal, or a "
                             "top-level `static final String` of this file or of a named class")
                continue
            written.append(text)
            named.setdefault(environment, []).append(source.name)
            for holder, value in taken:
                if value == environment and environment.startswith(NAMESPACE) and "/test/support/" not in holder.name:
                    found.append(f"{where}: takes {environment} from {holder.name}; {ADVICE}, or keep the shared "
                                 "constant in test/support with why")
        for text in written:
            # A lone name is a reference to the constant, which its own file already writes.
            part = PART.fullmatch(text)
            if part and part[2]:
                continue
            try:
                value, _ = tree.value(text, source)
            except Unreadable:
                continue
            writers.setdefault(value, set()).add(source.name)
    environments = jsons | {environment for environment in named if environment.startswith(NAMESPACE)}
    for environment in sorted(environments):
        files = sorted(writers.get(environment, set()))
        json_path = f"{ENVIRONMENTS.as_posix()}/{environment.removeprefix(NAMESPACE)}.json"
        if len(files) > 1:
            found.append(f"{environment} is written in {', '.join(files)}: {ADVICE}, or use its constant in test/support")
        tests = named.get(environment, [])
        if environment.startswith(ISOLATED) and len(tests) > 1:
            found.append(f"{environment} is a batch of one test, but {len(tests)} are in it ({', '.join(tests)}); "
                         "add a constant of its own")
        if environment not in jsons:
            found.append(f"{environment} ({', '.join(sorted(set(named[environment])))}) has no {json_path}")
        elif not files:
            found.append(f"{json_path}: no source file names {environment}; remove it")
    return found


class RepoTest(unittest.TestCase):
    def test_every_environment_has_one_writer_and_a_json(self):
        self.assertEqual([], problems(ROOT))


class FixtureTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def java(self, name: str, body: str) -> str:
        path = SOURCES / "x/test" / f"{name}.java"
        (self.root / path).parent.mkdir(parents=True, exist_ok=True)
        (self.root / path).write_text(f"class {path.stem} {{\n{body}\n}}\n", encoding="utf-8")
        return path.as_posix()

    def json(self, *names: str) -> None:
        (self.root / ENVIRONMENTS).mkdir(parents=True, exist_ok=True)
        for name in names:
            (self.root / ENVIRONMENTS / f"{name}.json").write_text("{}", encoding="utf-8")

    def shared(self, first: str, second: str) -> None:
        self.json("one")
        files = [self.java("ATest", first), self.java("BTest", second)]
        self.assertEqual([f"deepcharter-test:one is written in {', '.join(files)}: {ADVICE}, "
                          "or use its constant in test/support"], problems(self.root))

    def test_an_id_written_in_two_files_fails(self):
        test = '@GameTest(environment = "deepcharter-test:one")\nvoid t() {}'
        self.shared(test, test)

    def test_a_constant_and_a_wrapped_annotation_are_seen(self):
        self.shared('static final String ONE = "deepcharter-test:one";\n'
                    '@GameTest(environment = ONE, maxTicks = 5)\nvoid t() {}',
                    'static final String P = "deepcharter-test:";\n'
                    '@GameTest(\n  maxTicks = (2),\n  environment =\n    P + "one")\nvoid t() {}')

    def test_a_concatenation_is_seen(self):
        self.shared('@GameTest(environment = "deepcharter-test:one")\nvoid t() {}',
                    'static final String P = "deepcharter-test:";\n@GameTest(environment = P + "one")\nvoid t() {}')

    def test_a_second_writer_outside_an_annotation_is_seen(self):
        self.shared('@GameTest(environment = "deepcharter-test:one")\nvoid t() {}',
                    'static final String ONE = "deepcharter-test:" + "one";')

    def test_a_literal_in_a_method_body_is_a_second_writer(self):
        self.shared('@GameTest(environment = "deepcharter-test:one")\nvoid t() {}',
                    'void t() { List.of("deepcharter-test:one"); }')

    def test_a_second_test_in_an_isolated_batch_fails(self):
        self.json("isolated_one")
        self.java("support/Isolated", 'static final String ONE = "deepcharter-test:isolated_one";')
        first = self.java("ATest", "@GameTest(environment = Isolated.ONE)\nvoid t() {}")
        self.assertEqual([], problems(self.root))
        second = self.java("BTest", "@GameTest(environment = Isolated.ONE)\nvoid t() {}")
        self.assertEqual([f"deepcharter-test:isolated_one is a batch of one test, but 2 are in it ({first}, {second}); "
                          "add a constant of its own"], problems(self.root))

    def test_another_tests_constant_fails_and_a_support_constant_passes(self):
        self.json("one", "two")
        holder = self.java("ATest", 'static final String ONE = "deepcharter-test:one";\n'
                           '@GameTest(environment = ONE)\nvoid t() {}')
        self.java("support/Shared", 'static final String TWO = "deepcharter-test:two";')
        self.java("BTest", "@GameTest(environment = ATest.ONE)\nvoid t() {}\n"
                  "@GameTest(environment = Shared.TWO)\nvoid u() {}")
        self.java("CTest", "@GameTest(environment = Shared.TWO)\nvoid t() {}")
        found = problems(self.root)
        self.assertEqual(1, len(found), found)
        self.assertIn(f"takes deepcharter-test:one from {holder}", found[0])

    def test_a_static_import_of_another_tests_constant_fails(self):
        self.json("one")
        self.java("ATest", 'static final String ONE = "deepcharter-test:one";')
        self.java("BTest", "import static x.test.ATest.ONE;\n@GameTest(environment = ONE)\nvoid t() {}")
        self.assertIn("takes deepcharter-test:one from", problems(self.root)[0])

    def test_a_named_id_with_no_json_fails(self):
        file = self.java("ATest", '@GameTest(environment = "deepcharter-test:one")\nvoid t() {}')
        self.assertEqual([f"deepcharter-test:one ({file}) has no {ENVIRONMENTS.as_posix()}/one.json"],
                         problems(self.root))

    def test_a_json_nothing_names_fails(self):
        self.json("one")
        self.java("ATest", '// "deepcharter-test:one"\n/* "deepcharter-test:one" */')
        self.assertEqual([f"{ENVIRONMENTS.as_posix()}/one.json: no source file names deepcharter-test:one; remove it"],
                         problems(self.root))

    def test_one_file_may_reuse_its_id_and_other_ids_may_be_shared(self):
        self.json("one")
        self.java("ATest", 'static final String ONE = "deepcharter-test:one";\n'
                  'static final String FLOOR = "deepcharter-test:floor";\n'
                  '@GameTest(environment = ONE)\nvoid t() {}\n'
                  '@GameTest(environment = "deepcharter-test:one", structure = FLOOR)\nvoid u() {}')
        self.java("BTest", 'static final String FLOOR = "deepcharter-test:floor";\n@GameTest(structure = FLOOR)\nvoid t() {}')
        self.assertEqual([], problems(self.root))

    def test_an_environment_it_cannot_read_fails(self):
        self.java("ATest", "@GameTest(environment = INHERITED)\nvoid t() {}")
        found = problems(self.root)
        self.assertEqual(1, len(found), found)
        self.assertIn("cannot read `environment = INHERITED`", found[0])


if __name__ == "__main__":
    unittest.main()
