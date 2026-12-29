"""The handbook stays short (#2202).

Its text is held to two budgets (#2753, ADR 0208): what a charter can hold before it breaks into layer 3, and what
comes later (revisions, Notes N12 on, the find sets from layer 3 on). The key says which. No chapter page with its margin
note is long, and each page is bound by a step or by something the player meets (`handbook/met/`), two at most for one
event, so the book gains it a little at a time. A revised text is data beside the one it replaces, `<key>.rev<N>`, and
marks what it changed with ▸.
"""
import json
import re
import unittest
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LANG = ROOT / "src/lang/en_us/handbook.json"
CHAPTERS = ROOT / "src/main/resources/data/deepcharter/deepcharter/handbook_chapter"
# What a charter can hold before layer 3, as it was when the later text got a budget of its own. It may only go down.
MOST_WORDS = 2179
MOST_LATER_WORDS = 800
FIRST_LATER_NOTE = 12
FIRST_LATER_LAYER = 3
FIND_KINDS = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/ore/FindKind.java"
FIND_KIND = re.compile(r'^    [A-Z_]+\("([a-z_]+)", (\d+),', re.MULTILINE)
REVISED = re.compile(r"(.+)\.rev(\d+)")
NOTE = re.compile(r"deepcharter\.handbook\.note\.n(\d+)\.[a-z]+")
SET_NOTE = re.compile(r"deepcharter\.handbook\.note\.set_([a-z_]+)\.[a-z]+")
MARK = "▸"
MOST_PAGE_WORDS = 60
MOST_CHAPTER_WORDS = 1360
MET = "deepcharter:handbook/met/"
JAVA = ROOT / "src"
MET_IN_CODE = re.compile(r'directive\("met/([a-z_]+)"\)')
CONTROLS_STEP = re.compile(r'step\("met/([a-z_]+)"\)')
PAGE = re.compile(r"deepcharter\.handbook\.chapter\.deepcharter\.([a-z0-9_]+)\.text\.(\d+)")


def lang() -> dict[str, str]:
    return json.loads(LANG.read_text(encoding="utf-8"))


def words(text: str) -> int:
    """The words of `text`: the mark of a changed passage is none."""
    return len([word for word in text.split() if word != MARK])


def comes_later(key: str, set_layers: dict[str, int]) -> bool:
    """Whether no charter can hold the text of `key` before it breaks into layer 3."""
    if REVISED.fullmatch(key) or key.startswith("deepcharter.handbook.revision."):
        return True
    if note := NOTE.fullmatch(key):
        return int(note[1]) >= FIRST_LATER_NOTE
    if found := SET_NOTE.fullmatch(key):
        return set_layers[found[1]] >= FIRST_LATER_LAYER
    return False


def set_layers() -> dict[str, int]:
    """The layer of each find set, by the name its Note's keys carry."""
    return {name: int(layer) for name, layer in FIND_KIND.findall(FIND_KINDS.read_text(encoding="utf-8"))}


def budgeted(later: bool) -> int:
    layers = set_layers()
    return sum(words(value) for key, value in lang().items()
               if key.startswith("deepcharter.handbook.") and comes_later(key, layers) == later)


def unmarked(text: str) -> str:
    return text.replace(MARK + " ", "")


def revision_problems(text: dict[str, str]) -> list[str]:
    """What is wrong with the revised texts: each replaces a text that is there, and marks each line it changed."""
    problems = []
    for key, value in text.items():
        if not (found := REVISED.fullmatch(key)):
            continue
        base, number = found[1], int(found[2])
        before = next((text[f"{base}.rev{n}"] for n in range(number - 1, 1, -1) if f"{base}.rev{n}" in text),
                      text.get(base))
        if number < 2 or before is None:
            problems.append(f"{key} replaces no text")
            continue
        old_lines = {unmarked(line) for line in before.split("\n")}
        new_lines = value.split("\n")
        changed = [line for line in new_lines if unmarked(line) not in old_lines]
        if not changed:
            problems.append(f"{key} changes nothing")
        problems += [f"{key} does not mark a changed line: {line}" for line in changed if MARK not in line]
        problems += [f"{key} marks a line it did not change: {line}"
                     for line in new_lines if line not in changed and MARK in line]
    return problems


def pages() -> dict[tuple[str, int], str]:
    """Each chapter page's text, as each revision prints it, with its margin note."""
    text = lang()
    printed = {}
    for key, value in text.items():
        revised = REVISED.fullmatch(key)
        if m := PAGE.fullmatch(revised[1] if revised else key):
            number = int(revised[2]) if revised else 1
            printed[(m[1], int(m[2]), number)] = value + " " + text.get(m[0] + ".margin", "")
    return printed


def chapters() -> dict[str, dict]:
    return {path.stem: json.loads(path.read_text(encoding="utf-8")) for path in sorted(CHAPTERS.glob("*.json"))}


class HandbookLengthTest(unittest.TestCase):
    def test_what_a_charter_can_hold_before_layer_three_is_within_its_budget(self) -> None:
        self.assertLessEqual(budgeted(later=False), MOST_WORDS)

    def test_the_text_that_comes_later_is_within_its_own_budget(self) -> None:
        self.assertLessEqual(budgeted(later=True), MOST_LATER_WORDS)

    def test_the_key_says_which_budget_a_text_is_in(self) -> None:
        layers = set_layers()
        later = ["deepcharter.handbook.appendix.page.2.rev2", "deepcharter.handbook.revision.notice",
                 "deepcharter.handbook.note.n12.text", "deepcharter.handbook.note.n29.title",
                 "deepcharter.handbook.note.set_fossils.text"]
        early = ["deepcharter.handbook.appendix.page.2", "deepcharter.handbook.note.n11.text",
                 "deepcharter.handbook.note.set_claim_tools.text", "deepcharter.handbook.note.set_colony_relics.title"]
        self.assertEqual([key for key in later if not comes_later(key, layers)], [])
        self.assertEqual([key for key in early if comes_later(key, layers)], [])

    def test_every_find_set_has_a_layer(self) -> None:
        kinds = {found[1] for key in lang() if (found := SET_NOTE.fullmatch(key))}
        self.assertEqual(kinds - set(set_layers()), set())

    def test_every_revised_text_marks_what_it_changed(self) -> None:
        self.assertEqual(revision_problems(lang()), [])

    def test_a_revised_text_that_marks_wrongly_fails(self) -> None:
        base = {"a": "one\ntwo"}
        self.assertEqual(revision_problems(base | {"a.rev2": "one\n▸ new"}), [])
        self.assertEqual(len(revision_problems(base | {"a.rev2": "one\nnew"})), 1)
        self.assertEqual(len(revision_problems(base | {"a.rev2": "▸ one\n▸ new"})), 1)
        self.assertEqual(len(revision_problems(base | {"a.rev2": "one\ntwo"})), 1)
        self.assertEqual(len(revision_problems(base | {"b.rev2": "▸ new"})), 1)
        later = base | {"a.rev2": "one\n▸ new", "a.rev3": "one\nnew\n▸ newer"}
        self.assertEqual(revision_problems(later), [])

    def test_the_chapters_text_is_within_its_own_budget(self) -> None:
        words = sum(len(value.split()) for key, value in lang().items() if PAGE.fullmatch(key))
        self.assertLessEqual(words, MOST_CHAPTER_WORDS)

    def test_no_page_is_long(self) -> None:
        long = {page: words(text) for page, text in pages().items() if words(text) > MOST_PAGE_WORDS}
        self.assertEqual(long, {})

    def test_each_page_is_bound_by_a_step_or_by_something_met(self) -> None:
        steps = {step["id"] for chapter in chapters().values() for step in chapter["directives"]}
        for name, chapter in chapters().items():
            numbers = sorted(number for page, number, revision in pages() if page == name and revision == 1)
            self.assertEqual(numbers, list(range(1, len(chapter["pages"]) + 1)), name)
            self.assertLessEqual({after for after in chapter["pages"] if not after.startswith(MET)}, steps, name)

    def test_one_event_hands_over_at_most_two_pages(self) -> None:
        events = Counter(after for chapter in chapters().values() for after in chapter["pages"])
        self.assertEqual({event: count for event, count in events.items() if count > 2}, {})

    def test_everything_a_player_can_meet_binds_a_page_or_a_controls_sheet(self) -> None:
        sources = {path.name: path.read_text(encoding="utf-8")
                   for pattern in ("HandbookTriggers.java", "HandbookControls.java")
                   for path in JAVA.rglob(pattern)}
        met = set(MET_IN_CODE.findall(sources["HandbookTriggers.java"]))
        bound = {after.removeprefix(MET) for chapter in chapters().values() for after in chapter["pages"]
                 if after.startswith(MET)}
        bound |= set(CONTROLS_STEP.findall(sources["HandbookControls.java"]))
        self.assertTrue(met)
        self.assertEqual(met - bound, set())


if __name__ == "__main__":
    unittest.main()
