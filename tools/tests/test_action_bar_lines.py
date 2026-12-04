"""The action-bar key list names every lang line the mod sends to the action bar (#1769).

The vanilla action bar shows one unwrapped line, centred, so a line wider than the GUI loses both ends, and with them the
cause or the fix. `ActionBarFitClientTest` measures every line in `src/gametest/resources/action-bar-lines.txt` with the
game's font against the narrowest GUI. This keeps that list honest, pure Python so the CI `tool-tests` job (no JDK) runs it:

- every send to the action bar in `src/main/java` and `src/client/java` (`sendOverlayMessage(`, `::sendOverlayMessage`,
  `setOverlayMessage(`, `displayClientMessage(..., true)`, `sendSystemMessage(..., true)`) names its keys: a literal `translatable("<key>"` in the
  statement, or, where the line arrives through a variable, an enum or a concatenated key, a `// action-bar: <entry>...`
  marker on the statement or the contiguous `//` lines above it, each entry an exact key or a `prefix.*` glob;
- every key or entry a send names is a line of the list, and every line of the list is named by some send;
- every key and glob matches a key in `src/lang/en_us/*.json`.

A line of the list is `<entry>  <argument> | <argument>...`; an entry `a+b+c` is one line built by appending `b` and `c` to
`a`, and it covers each of its keys.

A marker is not judged: whoever adds an indirect send lists the keys that can reach it, and a reviewer checks them.
"""
import json
import re
import tempfile
import unittest
from fnmatch import fnmatchcase
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LIST = Path("src/gametest/resources/action-bar-lines.txt")
SOURCES = (Path("src/main/java"), Path("src/client/java"))

SEND = re.compile(
    r"(::sendOverlayMessage\b)|\b(sendOverlayMessage|setOverlayMessage|displayClientMessage|sendSystemMessage)\s*\("
)
# These go to the action bar only with a trailing `true`; with `false` or one argument they go to chat.
OVERLAY_FLAG = ("displayClientMessage", "sendSystemMessage")
LITERAL_KEY = re.compile(r'translatable\(\s*"([a-z0-9_.]+)"\s*[,)]')
MARKER = re.compile(r"//\s*action-bar:\s*(.+)$")


def lang_keys(root: Path) -> set[str]:
    keys: set[str] = set()
    for path in sorted((root / "src/lang/en_us").glob("*.json")):
        keys |= set(json.loads(path.read_text(encoding="utf-8")))
    return keys


def list_entries(root: Path) -> list[str]:
    """The first field of each line of the list: a key or a `prefix.*` glob."""
    entries = []
    for line in (root / LIST).read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#"):
            entries.append(line.split()[0])
    return entries


def statement(text: str, start: int, open_paren: int) -> str:
    """The text from `start` to the parenthesis that closes the one at `open_paren`."""
    depth = 0
    for index in range(open_paren, len(text)):
        if text[index] == "(":
            depth += 1
        elif text[index] == ")":
            depth -= 1
            if depth == 0:
                return text[start:index + 1]
    return text[start:]


def marker_entries(lines: list[str], first: int, last: int) -> list[str]:
    """Entries of `// action-bar:` markers on lines first..last (0-based) or the contiguous `//` lines above."""
    found: list[str] = []
    index = first - 1
    while index >= 0 and lines[index].strip().startswith("//"):
        index -= 1
    for line in lines[index + 1:last + 1]:
        match = MARKER.search(line)
        if match:
            found += match.group(1).split()
    return found


def sends(root: Path) -> list[tuple[str, list[str]]]:
    """Each action-bar send as (`path:line`, the keys and entries it names); an empty list names nothing."""
    found = []
    for source in SOURCES:
        for path in sorted((root / source).rglob("*.java")):
            text = path.read_text(encoding="utf-8")
            lines = text.splitlines()
            for match in SEND.finditer(text):
                if match.group(1):
                    body = match.group(1)
                else:
                    body = statement(text, match.start(), match.end() - 1)
                    if match.group(2) in OVERLAY_FLAG and not re.search(r",\s*true\s*\)$", body):
                        continue
                first = text.count("\n", 0, match.start())
                last = first + body.count("\n")
                names = LITERAL_KEY.findall(body) + marker_entries(lines, first, last)
                found.append((f"{path.relative_to(root)}:{first + 1}", names))
    return found


def covers(pattern: str, name: str) -> bool:
    """Whether a key or glob covers a name; a name that is itself a glob is covered only by the same glob."""
    return pattern == name or ("*" in pattern and "*" not in name and fnmatchcase(name, pattern))


def problems(root: Path) -> list[str]:
    keys = lang_keys(root)
    entries = list_entries(root)
    parts = [part for entry in entries for part in entry.split("+")]
    found: list[str] = []
    named: set[str] = set()
    for where, names in sends(root):
        if not names:
            found.append(f"{where}: sends a line the gate cannot read; add `// action-bar: <key or prefix.*>...`")
        for name in names:
            named.add(name)
            if not any(covers(part, name) for part in parts):
                found.append(f"{where}: {name} is not in {LIST}; add a line for it with representative arguments")
    for entry in entries:
        for part in entry.split("+"):
            if not any(fnmatchcase(key, part) for key in keys):
                found.append(f"{LIST}: {part} matches no lang key")
        used = any(covers(name, part) or covers(part, name) for part in entry.split("+") for name in named)
        if not used:
            found.append(f"{LIST}: {entry} is sent by no action-bar call; remove it")
    if len(set(entries)) != len(entries):
        found.append(f"{LIST}: a key is listed twice")
    return found


class RepoTest(unittest.TestCase):
    def test_the_list_names_every_action_bar_line(self):
        self.assertEqual([], problems(ROOT))


class FixtureTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.write("src/lang/en_us/a.json", json.dumps({"a.one": "One", "a.refusal.x": "X", "a.refusal.y": "Y"}))

    def tearDown(self):
        self.temp.cleanup()

    def write(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def java(self, body: str) -> None:
        self.write("src/main/java/A.java", "class A {\n" + body + "\n}\n")

    def test_a_listed_literal_key_passes(self):
        self.java('void f() {\n  p.sendOverlayMessage(Component.translatable(\n    "a.one", 3));\n}')
        self.write(str(LIST), "# c\na.one  3\n")
        self.assertEqual([], problems(self.root))

    def test_an_unlisted_key_fails_naming_the_send(self):
        self.java('void f() { p.sendOverlayMessage(Component.translatable("a.one")); }')
        self.write(str(LIST), "")
        self.assertEqual(["src/main/java/A.java:2: a.one is not in " + str(LIST)
                          + "; add a line for it with representative arguments"], problems(self.root))

    def test_an_indirect_send_needs_a_marker(self):
        self.java("void f() { refusal.ifPresent(p::sendOverlayMessage); }")
        self.write(str(LIST), "")
        self.assertEqual(1, len(problems(self.root)))
        self.assertIn("cannot read", problems(self.root)[0])

    def test_a_marker_above_names_a_glob(self):
        self.java("void f() {\n  // A refusal.\n  // action-bar: a.refusal.*\n  p.sendOverlayMessage(r);\n}")
        self.write(str(LIST), "a.refusal.*\n")
        self.assertEqual([], problems(self.root))

    def test_a_marker_key_inside_a_listed_glob_passes(self):
        self.java("void f() {\n  p.sendOverlayMessage(r); // action-bar: a.refusal.x\n}")
        self.write(str(LIST), "a.refusal.*\n")
        self.assertEqual([], problems(self.root))

    def test_a_marker_past_a_code_line_does_not_count(self):
        self.java("void f() {\n  // action-bar: a.one\n  int x = 1;\n  p.sendOverlayMessage(r);\n}")
        self.write(str(LIST), "a.one\n")
        self.assertIn("cannot read", problems(self.root)[0])

    def test_a_stale_line_and_a_glob_with_no_key_fail(self):
        self.java('void f() { p.sendOverlayMessage(Component.translatable("a.one")); }')
        self.write(str(LIST), "a.one\nb.*\n")
        self.assertEqual(
            [f"{LIST}: b.* matches no lang key", f"{LIST}: b.* is sent by no action-bar call; remove it"],
            problems(self.root))

    def test_a_composite_line_covers_its_keys(self):
        self.java('void f() {\n  p.sendOverlayMessage(r); // action-bar: a.one a.refusal.x\n}')
        self.write(str(LIST), "a.one+a.refusal.x  3\n")
        self.assertEqual([], problems(self.root))

    def test_a_key_line_under_a_sent_glob_is_used(self):
        self.java('void f() {\n  p.sendOverlayMessage(r); // action-bar: a.refusal.*\n}')
        self.write(str(LIST), "a.refusal.*\na.refusal.x  3\n")
        self.assertEqual([], problems(self.root))

    def test_chat_messages_are_not_action_bar_sends(self):
        self.java('void f() { p.displayClientMessage(Component.translatable("a.one"), false); }')
        self.write(str(LIST), "")
        self.assertEqual([], problems(self.root))

    def test_send_system_message_true_is_an_action_bar_send_and_one_argument_is_chat(self):
        self.java('void f() {\n  p.sendSystemMessage(\n    Component.translatable("a.one"),\n    true);\n'
                  '  p.sendSystemMessage(Component.translatable("a.refusal.x"));\n}')
        self.write(str(LIST), "")
        self.assertEqual(["src/main/java/A.java:3: a.one is not in " + str(LIST)
                          + "; add a line for it with representative arguments"], problems(self.root))

    def test_display_client_message_true_is_an_action_bar_send(self):
        self.java('void f() { p.displayClientMessage(Component.translatable("a.one"), true); }')
        self.write(str(LIST), "")
        self.assertEqual(1, len(problems(self.root)))


if __name__ == "__main__":
    unittest.main()
