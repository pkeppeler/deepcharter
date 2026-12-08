"""A `translatable` call passes at least as many arguments as its lang line has placeholders (#2138).

#2132 sent `translatable("message.deepcharter.towing.attached")` with no argument for a line with one `%s`, so the
action bar showed "Hooked %s". The action-bar fit test (`ActionBarFitClientTest`, with `test_action_bar_lines.py`)
checks the real arguments' width, but it measures each line with arguments it chooses, so it never sees a call that
passes none. This gate reads every `translatable(` call in `src/main`, `src/client` and `src/gametest` whose key is a
string literal, and fails one that passes fewer arguments than the key's value has placeholders. Pure Python, so the
CI `tool-tests` job (no JDK) runs it.

How it counts (`java_scan.py`):
- placeholders: the highest slot, where the k-th `%s` is slot k and `%<n>$s` is slot n (`%1$s %1$s` and `%s %1$s`
  need one argument, `%3$s` alone needs three); `%%` is no slot. Any conversion letter counts, as Minecraft takes
  one, though the lang files use only `s`.
- arguments: the call's top-level commas after the key, skipping brackets, strings, text blocks, chars and type
  arguments (`Map<K, V>`, `List.<T>of`).

Blind spots:
- a key that is not one literal: built by concatenation, held in a variable or constant, or chosen by a ternary
  (`PodTowing`'s `translatable("message.deepcharter.towing." + key)`, the handbook's control rows);
- a call that passes an array: a `new X[]` or a `.toArray(...)` argument is skipped, since its length is not in the
  source; one passed through a plain variable counts as a single argument;
- a key with no lang line (a typo shows the raw key, which no gate here reads);
- a call that passes too many arguments (the game ignores the extras);
- a key whose call is split from its arguments (`Component.translatable(key, args)` in a helper, called with a literal
  key elsewhere).
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import CALL, arguments, balanced, lang_values, placeholder_count, strip_comments

ROOT = Path(__file__).resolve().parents[2]
SOURCES = (Path("src/main"), Path("src/client"), Path("src/gametest"))
LITERAL_KEY = re.compile(r'^"([^"\\]*)"$')
ARRAY = re.compile(r"^new\s+[\w.]+(?:<[^>]*>)?\s*\[|\.toArray\s*\([^()]*\)$")


def problems(root: Path) -> list[str]:
    slots = {key: placeholder_count(value) for key, value in lang_values(root).items()}
    found = []
    for source in SOURCES:
        for path in sorted((root / source).rglob("*.java")):
            code = strip_comments(path.read_text(encoding="utf-8"))
            relative = path.relative_to(root)
            for match in CALL.finditer(code):
                open_paren = match.end() - 1
                args = arguments(code[open_paren + 1:balanced(code, open_paren) - 1])
                literal = LITERAL_KEY.match(args[0])
                if not literal or literal.group(1) not in slots or any(ARRAY.search(arg) for arg in args[1:]):
                    continue
                key = literal.group(1)
                given = len(args) - 1
                if given < slots[key]:
                    line = code.count("\n", 0, match.start()) + 1
                    found.append(
                        f"{relative}:{line}: {key} needs {slots[key]} argument(s) for its placeholders but the call "
                        f"passes {given}, so the game shows a raw placeholder; pass one argument per slot, or take the "
                        "placeholder out of the lang line")
    return found


class RepoTest(unittest.TestCase):
    def test_every_literal_call_fills_its_placeholders(self):
        self.assertEqual([], problems(ROOT))


class CountTest(unittest.TestCase):
    def test_placeholders(self):
        self.assertEqual(2, placeholder_count("%s of %s"))
        self.assertEqual(0, placeholder_count("100%% sure"))
        self.assertEqual(1, placeholder_count("%1$s %1$s"))
        self.assertEqual(3, placeholder_count("%2$s %s %3$s"))
        self.assertEqual(3, placeholder_count("%3$s"))
        self.assertEqual(1, placeholder_count("%s %1$s"))
        self.assertEqual(2, placeholder_count("%s %s %1$s"))
        self.assertEqual(1, placeholder_count("%d left"))

    def test_arguments_keep_nested_commas(self):
        self.assertEqual(
            ['"k"', "f(a, b)", "\"x, y\"", "','", "Map.<String, Integer>of()", "new HashMap<K, V>()", "a < b",
             "c > d"],
            arguments('"k", f(a, b), "x, y", \',\', Map.<String, Integer>of(), new HashMap<K, V>(), a < b, c > d'))


class FixtureTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        lang = '{"a.two": "%s of %s", "a.percent": "100%% done", "a.twice": "%1$s and %1$s", "a.one": "Hooked %s"}'
        self.write("src/lang/en_us/a.json", lang)

    def tearDown(self):
        self.temp.cleanup()

    def write(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def java(self, body: str) -> None:
        self.write("src/main/java/A.java", "class A {\nvoid f() {\n" + body + "\n}\n}\n")

    def test_a_short_call_fails_naming_file_line_key_and_counts(self):
        self.java('t(Component.translatable("a.two", n));\nt(Component.translatable(\n    "a.one"));')
        self.assertEqual(
            ["src/main/java/A.java:3: a.two needs 2 argument(s) for its placeholders but the call passes 1, "
             "so the game shows a raw placeholder; pass one argument per slot, or take the placeholder out of the "
             "lang line",
             "src/main/java/A.java:4: a.one needs 1 argument(s) for its placeholders but the call passes 0, "
             "so the game shows a raw placeholder; pass one argument per slot, or take the placeholder out of the "
             "lang line"],
            problems(self.root))

    def test_a_percent_key_needs_no_argument_and_a_repeated_index_needs_one(self):
        self.java('t(Component.translatable("a.percent"));\nt(Component.translatable("a.twice", name));')
        self.assertEqual([], problems(self.root))

    def test_a_full_call_passes_with_nested_commas(self):
        self.java('t(Component.translatable("a.two", f(a, b), Map.<String, Integer>of()));\n'
                  't(Component.translatable("a.one", "x, y"));')
        self.assertEqual([], problems(self.root))

    def test_blind_spots_are_skipped(self):
        self.java('t(Component.translatable("a." + k));\nt(Component.translatable(KEY));\n'
                  't(Component.translatable("a.two", args.toArray()));\n'
                  't(Component.translatable("a.two", new Object[] {x, y}));\n'
                  't(Component.translatable("a.missing"));\n// Component.translatable("a.two")')
        self.assertEqual([], problems(self.root))

    def test_a_text_block_with_an_odd_quote_keeps_the_comments_after_it(self):
        self.java('String s = """\n  say "hi\n  """;\n// t(Component.translatable("a.one"));\nint x;')
        self.assertEqual([], problems(self.root))

    def test_a_high_explicit_slot_needs_every_argument_below_it(self):
        self.write("src/lang/en_us/a.json", '{"a.third": "%3$s left"}')
        self.java('t(Component.translatable("a.third", a, b));')
        self.assertEqual(
            ["src/main/java/A.java:3: a.third needs 3 argument(s) for its placeholders but the call passes 2, "
             "so the game shows a raw placeholder; pass one argument per slot, or take the placeholder out of the "
             "lang line"],
            problems(self.root))

    def test_gametest_sources_are_read(self):
        self.write("src/gametest/java/T.java", 'class T { Object o = Component.translatable("a.one"); }\n')
        self.assertEqual(1, len(problems(self.root)))


if __name__ == "__main__":
    unittest.main()
