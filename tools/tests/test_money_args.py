"""Every money figure a `$%s` lang line shows comes from `Money.format`, so it reads "$2,000" everywhere (#1717).

A lang value with `$%s` (or `$%<n>$s`) shows money. This gate reads every `translatable(` call in `src/main/java` and
`src/client/java` and fails one that gives such a key, at a dollar position, anything but a `Money.format(...)`
expression. Pure Python, so the CI `tool-tests` job (no JDK) runs it.

What it reads:
- a call whose key is a literal (`translatable("a.key", ...)`), a string constant of the same file (`KEY`, or
  `Owner.KEY`; a name defined twice in the file fails, naming it), such a constant plus a literal
  (`KEY + "tier.bought"`), or a ternary of any of these (each branch's key is checked): the argument at each dollar
  position must be one whole `Money.format(...)` call, nothing appended (`Money.format(a) + b` fails);
- a site whose key arrives another way (an argument list built elsewhere, as the handbook's control rows are) carries
  `// money: <key>...` on its first line or the contiguous `//` lines above it. The marker covers the first expression
  from there until its parentheses balance, and that expression must hold a `Money.format(` for each figure. A marker
  cannot see which slot a figure fills, so it is refused for a key with any placeholder that is not a dollar figure:
  there every slot is money and none can be the wrong one. Any other key needs a call the gate can read.

Every `$%s` key must be reached by a read call or a marker, so a new key, or an old one moved behind a variable, fails
until its call is readable or marked. Blind spots: a money figure in a lang line with no `$` before it (the gate finds
money by the `$`: write the `$` into the line); a variable key with no marker that also has a readable call elsewhere;
a value formatted earlier and passed through a variable (it fails: write `Money.format(` at the call); and
`src/gametest` (tests build lines with chosen figures; the fit tests take their widest real ones by hand).
"""
import json
import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCES = (Path("src/main/java"), Path("src/client/java"))
FORMATTER = "Money.format("

CALL = re.compile(r"\btranslatable\s*\(")
PLACEHOLDER = re.compile(r"%%|(\$?)%(?:(\d+)\$)?s")
CONSTANT = re.compile(r'\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*"([^"]*)"\s*;')
MARKER = re.compile(r"//\s*money:\s*(.+)$")
LITERAL = re.compile(r'^"([^"\\]*)"$')
NAME = re.compile(r"^(?:[A-Za-z_][A-Za-z0-9_]*\.)?([A-Z][A-Z0-9_]*)$")
NAME_PLUS = re.compile(r'^(?:[A-Za-z_][A-Za-z0-9_]*\.)?([A-Z][A-Z0-9_]*)\s*\+\s*"([^"\\]*)"$')


def dollar_positions(value: str) -> list[int]:
    """The argument indices (0-based) a lang value shows after a `$`."""
    positions = []
    sequential = 0
    for match in PLACEHOLDER.finditer(value):
        if match.group(0) == "%%":
            continue
        if match.group(2):
            index = int(match.group(2)) - 1
        else:
            index = sequential
            sequential += 1
        if match.group(1):
            positions.append(index)
    return positions


def placeholder_count(value: str) -> int:
    """How many argument slots a lang value has (an explicit `%<n>$s` counts once per distinct n)."""
    sequential = 0
    explicit: set[int] = set()
    for match in PLACEHOLDER.finditer(value):
        if match.group(0) == "%%":
            continue
        if match.group(2):
            explicit.add(int(match.group(2)))
        else:
            sequential += 1
    return sequential + len(explicit)


def money_keys(root: Path) -> dict[str, tuple[list[int], int]]:
    """Each lang key that shows money, with its dollar positions and its count of placeholders."""
    keys = {}
    for path in sorted((root / "src/lang/en_us").glob("*.json")):
        for key, value in json.loads(path.read_text(encoding="utf-8")).items():
            positions = dollar_positions(value)
            if positions:
                keys[key] = (positions, placeholder_count(value))
    return keys


def balanced(text: str, open_paren: int) -> int:
    """The index just past the parenthesis that closes the one at `open_paren`, skipping strings and chars."""
    depth = 0
    index = open_paren
    while index < len(text):
        char = text[index]
        if char in "\"'":
            index = skip_quoted(text, index)
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
            if depth == 0:
                return index + 1
        index += 1
    return len(text)


def skip_quoted(text: str, start: int) -> int:
    quote = text[start]
    index = start + 1
    while index < len(text) and text[index] != quote:
        index += 2 if text[index] == "\\" else 1
    return index + 1


def arguments(inner: str) -> list[str]:
    """`inner` split at its top-level commas, each part stripped."""
    parts = []
    depth = 0
    start = 0
    index = 0
    while index < len(inner):
        char = inner[index]
        if char in "\"'":
            index = skip_quoted(inner, index)
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
        elif char == "," and depth == 0:
            parts.append(inner[start:index].strip())
            start = index + 1
        index += 1
    parts.append(inner[start:].strip())
    return parts


def strip_comments(text: str) -> str:
    """`text` with `//` and block comments blanked to spaces, keeping offsets and newlines."""
    out = list(text)
    index = 0
    while index < len(text):
        char = text[index]
        if char in "\"'":
            index = skip_quoted(text, index)
        elif text.startswith("//", index):
            end = text.find("\n", index)
            end = len(text) if end < 0 else end
            out[index:end] = " " * (end - index)
            index = end
        elif text.startswith("/*", index):
            end = text.find("*/", index + 2)
            end = len(text) if end < 0 else end + 2
            out[index:end] = [c if c == "\n" else " " for c in text[index:end]]
            index = end
        else:
            index += 1
    return "".join(out)


def ternary(expression: str) -> tuple[str, str] | None:
    """The two branches of a top-level `cond ? a : b`, or None."""
    depth = 0
    question = -1
    index = 0
    while index < len(expression):
        char = expression[index]
        if char in "\"'":
            index = skip_quoted(expression, index)
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
        elif depth == 0 and char == "?" and question < 0:
            question = index
        elif depth == 0 and char == ":" and question >= 0:
            return expression[question + 1:index].strip(), expression[index + 1:].strip()
        index += 1
    return None


def resolve_keys(expression: str, constants: dict[str, str]) -> list[str]:
    """The keys a key expression can name; a constant name it uses that is defined twice resolves to `!<name>`."""
    branches = ternary(expression)
    if branches:
        return resolve_keys(branches[0], constants) + resolve_keys(branches[1], constants)
    literal = LITERAL.match(expression)
    if literal:
        return [literal.group(1)]
    name = NAME.match(expression) or NAME_PLUS.match(expression)
    if name and constants.get(name.group(1)) == DUPLICATE:
        return ["!" + name.group(1)]
    if name and name.group(1) in constants:
        suffix = name.group(2) if name.re is NAME_PLUS else ""
        return [constants[name.group(1)] + suffix]
    return []


DUPLICATE = "\0duplicate"


def file_constants(code: str) -> dict[str, str]:
    """The file's string constants by name; a name defined twice maps to DUPLICATE."""
    found: dict[str, list[str]] = {}
    for match in CONSTANT.finditer(code):
        found.setdefault(match.group(1), []).append(match.group(2))
    return {name: values[0] if len(values) == 1 else DUPLICATE for name, values in found.items()}


def formatted(argument: str) -> bool:
    """Whether an argument is one whole `Money.format(...)` call."""
    open_paren = len(FORMATTER) - 1
    return argument.startswith(FORMATTER) and balanced(argument, open_paren) == len(argument)


def marked_regions(raw_lines: list[str], code: str) -> list[tuple[int, list[str], str]]:
    """Each marker as (0-based line of the expression, its keys, the expression's code)."""
    line_starts = [0]
    for line in raw_lines:
        line_starts.append(line_starts[-1] + len(line) + 1)
    regions = []
    for number, line in enumerate(raw_lines):
        match = MARKER.search(line)
        if not match:
            continue
        first = number
        if line.strip().startswith("//"):
            while first < len(raw_lines) and raw_lines[first].strip().startswith("//"):
                first += 1
        if first >= len(raw_lines):
            continue
        start = line_starts[first]
        while start < len(code) and code[start] in " \t":
            start += 1
        end = start
        depth = 0
        opened = False
        while end < len(code):
            char = code[end]
            if char in "\"'":
                end = skip_quoted(code, end)
                continue
            if char in "([{":
                depth += 1
                opened = True
            elif char in ")]}":
                depth -= 1
                if depth < 0:
                    break
            elif char == ";" and depth == 0:
                break
            end += 1
            if opened and depth == 0:
                break
        regions.append((first, match.group(1).split(), code[start:end]))
    return regions


def problems(root: Path) -> list[str]:
    keys = money_keys(root)
    found: list[str] = []
    reached: set[str] = set()
    for source in SOURCES:
        for path in sorted((root / source).rglob("*.java")):
            raw = path.read_text(encoding="utf-8")
            code = strip_comments(raw)
            raw_lines = raw.splitlines()
            constants = file_constants(code)
            relative = path.relative_to(root)
            for match in CALL.finditer(code):
                open_paren = match.end() - 1
                args = arguments(code[open_paren + 1:balanced(code, open_paren) - 1])
                where = f"{relative}:{code.count(chr(10), 0, match.start()) + 1}"
                for key in resolve_keys(args[0], constants):
                    if key.startswith("!"):
                        found.append(
                            f"{where}: the key constant {key[1:]} is defined twice in this file, so the gate cannot "
                            "tell which key the call names; give one of them another name")
                        continue
                    if key not in keys:
                        continue
                    reached.add(key)
                    for position in keys[key][0]:
                        given = args[position + 1] if position + 1 < len(args) else None
                        if given is None:
                            found.append(
                                f"{where}: {key} shows money in argument {position + 1}, which the call omits")
                        elif not formatted(given):
                            found.append(
                                f"{where}: {key} shows `{given}` after a $; pass {FORMATTER}...) so it reads $2,000")
            for line, names, region in marked_regions(raw_lines, code):
                where = f"{relative}:{line + 1}"
                for name in names:
                    if name not in keys:
                        found.append(f"{where}: `// money: {name}` names no lang key with $%s")
                        continue
                    reached.add(name)
                    positions, slots = keys[name]
                    if slots > len(positions):
                        found.append(
                            f"{where}: {name} has a placeholder that is not money, so a marker cannot check which "
                            "slot the figure fills; pass it through a call with a literal or constant key")
                    elif region.count(FORMATTER) < len(positions):
                        found.append(
                            f"{where}: {name} shows {len(positions)} money figure(s) but the marked expression has "
                            f"{region.count(FORMATTER)} {FORMATTER}...)")
    for key in sorted(set(keys) - reached):
        found.append(
            f"{key}: shows money but no call the gate can read passes it; use a literal or constant key, "
            "or mark the call `// money: <key>`")
    return found


class RepoTest(unittest.TestCase):
    def test_every_money_figure_goes_through_the_formatter(self):
        self.assertEqual([], problems(ROOT))


class PositionsTest(unittest.TestCase):
    def test_sequential_and_explicit_dollar_positions(self):
        self.assertEqual([1], dollar_positions("Sold %s ore for $%s"))
        self.assertEqual([0, 2], dollar_positions("$%s and %s for $%s"))
        self.assertEqual([1], dollar_positions("%1$s paid $%2$s"))
        self.assertEqual([], dollar_positions("100%% of %s"))
        self.assertEqual([0], dollar_positions("$%s%s"))
        self.assertEqual(2, placeholder_count("%1$s paid $%2$s, %1$s"))
        self.assertEqual(3, placeholder_count("$%s and %s for $%s"))


class FixtureTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        lang = {"a.sold": "Sold %s for $%s", "a.plain": "Count %s", "a.unit.dollars": "$%s"}
        self.write("src/lang/en_us/a.json", json.dumps(lang))

    def tearDown(self):
        self.temp.cleanup()

    def write(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def java(self, body: str) -> None:
        self.write("src/main/java/A.java", "class A {\n" + body + "\n}\n")

    def unreached(self) -> str:
        return ("a.unit.dollars: shows money but no call the gate can read passes it; use a literal or constant key, "
                "or mark the call `// money: <key>`")

    def test_formatted_money_passes(self):
        self.java('void f() {\n  t(Component.translatable("a.sold", n, Money.format(total)));\n'
                  '  t(Component.translatable("a.unit.dollars", Money.format(x)));\n}')
        self.assertEqual([], problems(self.root))

    def test_a_raw_number_fails_naming_the_call(self):
        self.java('void f() {\n  t(Component.translatable(\n    "a.sold", n, total));\n'
                  '  t(Component.translatable("a.unit.dollars", Money.format(x)));\n}')
        self.assertEqual(
            ["src/main/java/A.java:3: a.sold shows `total` after a $; pass Money.format(...) so it reads $2,000"],
            problems(self.root))

    def test_a_constant_key_and_a_constant_plus_literal_are_read(self):
        self.java('static final String KEY = "a.sold";\nstatic final String P = "a.unit.";\n'
                  'void f() {\n  t(Component.translatable(KEY, n, price));\n'
                  '  t(Component.translatable(P + "dollars", Money.format(x)));\n}')
        self.assertEqual(
            ["src/main/java/A.java:5: a.sold shows `price` after a $; pass Money.format(...) so it reads $2,000"],
            problems(self.root))

    def test_a_key_with_no_readable_call_fails(self):
        self.java('void f() {\n  t(Component.translatable("a.sold", n, Money.format(t)));\n'
                  '  t(Component.translatable(key, x));\n}')
        self.assertEqual([self.unreached()], problems(self.root))

    def test_a_marker_reaches_a_key_and_needs_the_formatter(self):
        self.java('void f() {\n  t(Component.translatable("a.sold", n, Money.format(t)));\n'
                  '  // money: a.unit.dollars\n  rows.add(rating("x",\n    "dollars", Money.format(p)));\n}')
        self.assertEqual([], problems(self.root))
        self.java('void f() {\n  t(Component.translatable("a.sold", n, Money.format(t)));\n'
                  '  rows.add(rating("x", "dollars", p)); // money: a.unit.dollars\n}')
        self.assertEqual(
            ["src/main/java/A.java:4: a.unit.dollars shows 1 money figure(s) but the marked expression has 0 "
             "Money.format(...)"],
            problems(self.root))

    def test_a_marker_covers_only_its_expression(self):
        self.java('void f() {\n  t(Component.translatable("a.sold", n, Money.format(t)));\n'
                  '  // money: a.unit.dollars\n  rows.add(rating("x", "dollars", p));\n'
                  '  rows.add(Money.format(q));\n}')
        self.assertEqual(1, len(problems(self.root)))

    def test_a_marker_naming_a_plain_key_fails(self):
        self.java('void f() {\n  t(Component.translatable("a.sold", n, Money.format(t)));\n'
                  '  t(Component.translatable("a.unit.dollars", Money.format(x)));\n'
                  '  t(Component.translatable(k, c)); // money: a.plain\n}')
        self.assertEqual(["src/main/java/A.java:5: `// money: a.plain` names no lang key with $%s"],
                         problems(self.root))

    def test_a_formatted_figure_in_the_wrong_slot_fails(self):
        self.java('void f() {\n  t(Component.translatable("a.sold", Money.format(total), n));\n'
                  '  t(Component.translatable("a.unit.dollars", Money.format(x)));\n}')
        self.assertEqual(
            ["src/main/java/A.java:3: a.sold shows `n` after a $; pass Money.format(...) so it reads $2,000"],
            problems(self.root))

    def test_a_formatted_figure_with_more_appended_fails(self):
        self.java('void f() {\n  t(Component.translatable("a.sold", n, Money.format(a) + raw));\n'
                  '  t(Component.translatable("a.unit.dollars", Money.format(x).trim()));\n}')
        self.assertEqual(
            ["src/main/java/A.java:3: a.sold shows `Money.format(a) + raw` after a $; pass Money.format(...) so it "
             "reads $2,000",
             "src/main/java/A.java:4: a.unit.dollars shows `Money.format(x).trim()` after a $; pass Money.format(...) "
             "so it reads $2,000"],
            problems(self.root))

    def test_each_branch_of_a_ternary_key_is_checked(self):
        self.java('void f() {\n  t(Component.translatable(\n    d ? "a.sold" : "a.unit.dollars", n, total));\n}')
        self.assertEqual(
            ["src/main/java/A.java:3: a.sold shows `total` after a $; pass Money.format(...) so it reads $2,000",
             "src/main/java/A.java:3: a.unit.dollars shows `n` after a $; pass Money.format(...) so it reads $2,000"],
            problems(self.root))

    def test_a_key_constant_defined_twice_is_named(self):
        self.java('static final String KEY = "a.sold";\nclass B { static final String KEY = "a.plain"; }\n'
                  'void f() {\n  t(Component.translatable(KEY, n, Money.format(t)));\n'
                  '  t(Component.translatable("a.unit.dollars", Money.format(x)));\n}')
        self.assertEqual(
            ["src/main/java/A.java:5: the key constant KEY is defined twice in this file, so the gate cannot tell "
             "which key the call names; give one of them another name",
             "a.sold: shows money but no call the gate can read passes it; use a literal or constant key, or mark "
             "the call `// money: <key>`"],
            problems(self.root))

    def test_a_marker_is_refused_for_a_key_with_a_slot_that_is_not_money(self):
        self.java('void f() {\n  t(Component.translatable("a.unit.dollars", Money.format(x)));\n'
                  '  // money: a.sold\n  t(Component.translatable(key, Money.format(total), n));\n}')
        self.assertEqual(
            ["src/main/java/A.java:5: a.sold has a placeholder that is not money, so a marker cannot check which slot "
             "the figure fills; pass it through a call with a literal or constant key"],
            problems(self.root))

    def test_a_key_in_a_comment_or_a_plain_key_is_not_read(self):
        self.java('void f() {\n  // Component.translatable("a.sold", n, total)\n'
                  '  t(Component.translatable("a.plain", n));\n'
                  '  t(Component.translatable("a.sold", n, Money.format(t)));\n'
                  '  t(Component.translatable("a.unit.dollars", Money.format(x)));\n}')
        self.assertEqual([], problems(self.root))


if __name__ == "__main__":
    unittest.main()
