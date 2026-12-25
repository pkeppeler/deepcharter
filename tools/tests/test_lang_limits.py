"""The plain length and wording rules on lang lines, checked without a client (#2167).

A spec sheet's blurb and a ware's line have a most number of characters that a game test holds, and a draft's push
runs no game test, so a long line first went red in a merge batch. `src/gametest/resources/lang-limits.txt` holds each
number, which the game tests read too, and this refuses a longer line at the push, naming the key, its length and the
limit. A `%s` counts as written, and `%%` as the one character it draws; the game test counts the line with its
figures filled in.

Also: no lang line holds PLACEHOLDER, and every item model has a spec sheet blurb.
"""
import json
import tempfile
import unittest
from pathlib import Path

from test_lang_fit import ITEMS, LANG, ROOT, glob_pattern

LIMITS = Path("src/gametest/resources/lang-limits.txt")
BLURB = "deepcharter.spec.item."


def lang_lines(root: Path) -> dict[str, str]:
    lines: dict[str, str] = {}
    for path in sorted((root / LANG).glob("*.json")):
        lines |= json.loads(path.read_text(encoding="utf-8"))
    return lines


def problems(root: Path) -> list[str]:
    lines = lang_lines(root)
    rules: list[tuple[str, int, list[str]]] = []
    excepted: list[tuple[str, str, str]] = []
    for line in (root / LIMITS).read_text(encoding="utf-8").splitlines():
        fields = line.split()
        if not fields or fields[0].startswith("#"):
            continue
        if fields[0] == "not":
            excepted.append((fields[1], fields[2], " ".join(fields[3:])))
        else:
            rules.append((fields[0], int(fields[1]), fields[2:]))
    found: list[str] = []
    for name, most, globs in rules:
        left_out: set[str] = set()
        for rule, glob, reason in excepted:
            if rule != name:
                continue
            matched = {key for key in lines if glob_pattern(glob).fullmatch(key)}
            left_out |= matched
            if not any(len(lines[key]) > most for key in matched):
                found.append(f"{LIMITS}: not {name} {glob} leaves out no line over {most}; remove it")
            if len(reason.split()) < 3:
                found.append(f"{LIMITS}: not {name} {glob}: say why the rule does not cover it, in three words or more")
        for glob in globs:
            keys = sorted(key for key in lines if glob_pattern(glob).fullmatch(key))
            if not keys:
                found.append(f"{LIMITS}: {name} {glob} matches no lang key")
            for key in keys:
                length = len(lines[key].replace("%%", "%"))
                if key not in left_out and length > most:
                    found.append(f"{LANG}: {key} is {length} characters, over the {most} of {name}: shorten it")
    for key, text in sorted(lines.items()):
        if "PLACEHOLDER" in text:
            found.append(f"{LANG}: {key} is a PLACEHOLDER, not real text")
    for path in sorted((root / ITEMS).glob("*.json")):
        if BLURB + path.stem not in lines:
            found.append(f"{LANG}: {BLURB}{path.stem} is missing: every item's spec sheet has a blurb")
    return found


class RepoTest(unittest.TestCase):
    def test_every_line_keeps_the_plain_rules(self):
        self.assertEqual([], problems(ROOT))


class FixtureTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.write(str(ITEMS / "bolt.json"), "{}")
        self.write(str(LIMITS), "# c\nspec_blurb 10 deepcharter.spec.item.*\n")

    def tearDown(self):
        self.temp.cleanup()

    def write(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def lang(self, lines: dict[str, str]) -> None:
        self.write(str(LANG / "a.json"), json.dumps(lines))

    def test_a_line_at_the_limit_passes_and_a_longer_one_is_named_with_its_length(self):
        self.lang({"deepcharter.spec.item.bolt": "A" * 9 + "%%"})
        self.assertEqual([], problems(self.root))
        self.lang({"deepcharter.spec.item.bolt": "A" * 11})
        self.assertEqual([f"{LANG}: deepcharter.spec.item.bolt is 11 characters, over the 10 of spec_blurb: shorten it"],
                         problems(self.root))

    def test_an_exception_needs_a_long_line_and_a_reason(self):
        self.write(str(LIMITS), "spec_blurb 10 deepcharter.spec.item.*\n"
                   "not spec_blurb deepcharter.spec.item.tip  a tip on hover\n"
                   "not spec_blurb deepcharter.spec.item.bolt  no\n")
        self.lang({"deepcharter.spec.item.bolt": "A", "deepcharter.spec.item.tip": "A" * 11})
        self.assertEqual([
            f"{LIMITS}: not spec_blurb deepcharter.spec.item.bolt leaves out no line over 10; remove it",
            f"{LIMITS}: not spec_blurb deepcharter.spec.item.bolt: say why the rule does not cover it, in three words or more"],
            problems(self.root))

    def test_a_placeholder_a_missing_blurb_and_a_glob_off_the_lang_file_fail(self):
        self.write(str(LIMITS), "spec_blurb 10 deepcharter.gone.*\n")
        self.lang({"a.b": "PLACEHOLDER"})
        self.assertEqual([
            f"{LIMITS}: spec_blurb deepcharter.gone.* matches no lang key",
            f"{LANG}: a.b is a PLACEHOLDER, not real text",
            f"{LANG}: deepcharter.spec.item.bolt is missing: every item's spec sheet has a blurb"], problems(self.root))


if __name__ == "__main__":
    unittest.main()
