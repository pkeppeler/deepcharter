"""The handbook stays short (#2202).

Its text is held to two budgets (#2753, ADR 0208): what a charter can hold before it breaks into layer 3, and what
comes later (revisions, Notes N12 on, the find sets from layer 3 on, a page bound by what only a deep layer has). The key
says which. No chapter page with its margin note is long, and each page is bound by a step or by something the player
meets (`handbook/met/`), two at most for one event, so the book gains it a little at a time. A revised text is data
beside the one it replaces, `<key>.rev<N>`, and marks what it changed with ▸.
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
# What a crew meets in layer 3 at the earliest and nothing else binds: the page it binds is later text.
MET_LATER = {"scabs"}
MARK = "▸"
MOST_PAGE_WORDS = 60
MOST_CHAPTER_WORDS = 1360
MET = "deepcharter:handbook/met/"
JAVA = ROOT / "src"
MET_IN_CODE = re.compile(r'directive\("met/([a-z_]+)"\)')
CONTROLS_MET = re.compile(r"^    [A-Z_]+\(HandbookTriggers\.MET_([A-Z_]+)\)", re.MULTILINE)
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
    if page := PAGE.fullmatch(key.removesuffix(".margin")):
        return chapters()[page[1]]["pages"][int(page[2]) - 1].removeprefix(MET) in MET_LATER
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


def newest(text: dict[str, str], key: str, revision: int) -> str:
    """The text `key` has at `revision`."""
    return next((text[f"{key}.rev{n}"] for n in range(revision, 1, -1) if f"{key}.rev{n}" in text), text.get(key, ""))


def revision_problems(text: dict[str, str]) -> list[str]:
    """What is wrong with the revised texts: each replaces a text that is there, and marks each line it changed."""
    problems = []
    for key, value in text.items():
        if not (found := REVISED.fullmatch(key)):
            continue
        base, number = found[1], int(found[2])
        before = newest(text, base, number - 1)
        if number < 2 or not before:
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


# What the screen reads through its revision: every key it names to `tr`, the pages that flow and the margin notes
# beside them. A title, a map's note, a directive, a controls sheet, a Note and an argument of another line are read
# as printed, so a `.rev<N>` of one would never show.
SCREEN = ROOT / "src/client/java/io/github/pkeppeler/deepcharter/client/handbook/HandbookScreen.java"
TR_KEY = re.compile(r'\btr\(\s*"([a-z0-9_.]*[a-z0-9_])"')
ONLY_AN_ARGUMENT = {"deepcharter.handbook.appendix.title"}
FLOWING = re.compile(r"deepcharter\.handbook\.(chapter\.deepcharter\.[a-z0-9_]+\.text\.\d+|appendix\.page\.\d+)(\.margin)?"
                     r"|deepcharter\.handbook\.(slip|letter|appendix)\.margin")
CHAPTER_PASSAGE = re.compile(r"deepcharter\.handbook\.chapter\.deepcharter\.([a-z0-9_]+)\.text\.\d+(\.margin)?")


def unread_revisions(text: dict[str, str], screen: str) -> list[str]:
    """The revised texts of keys the screen does not read at its revision."""
    named = {"deepcharter.handbook." + key for key in TR_KEY.findall(screen)} - ONLY_AN_ARGUMENT
    return [key for key in text
            if (found := REVISED.fullmatch(key)) and found[1] not in named and not FLOWING.fullmatch(found[1])]


def notice_problems(text: dict[str, str], numbers: dict[str, int]) -> list[str]:
    """What the cover line of each revision leaves out: it names every page its revision changed."""
    problems = []
    for key in text:
        if not (found := REVISED.fullmatch(key)):
            continue
        base, revision = found[1], found[2]
        line = text.get(f"deepcharter.handbook.revision.{revision}.notice", "")
        if chapter := CHAPTER_PASSAGE.fullmatch(base):
            name = f"Chapter {numbers[chapter[1]]}"
        elif base.startswith("deepcharter.handbook.appendix.page."):
            name = "Appendix A"
        else:
            problems.append(f"{key}: teach notice_problems what the cover line calls this page")
            continue
        if not re.search(rf"\b{name}\b", line):
            problems.append(f"{key}: the cover line of Rev. {revision} does not name {name}: {line!r}")
    return problems


def chapter_numbers() -> dict[str, int]:
    ordered = sorted(chapters().items(), key=lambda entry: entry[1]["order"])
    return {name: number for number, (name, _) in enumerate(ordered, 1)}


def pages() -> dict[tuple[str, int, int], str]:
    """Each chapter page's text with its margin note, as each revision that changed either prints it."""
    text = lang()
    revisions = sorted({1} | {int(found[2]) for key in text if (found := REVISED.fullmatch(key))})
    return {(m[1], int(m[2]), revision): newest(text, key, revision) + " " + newest(text, key + ".margin", revision)
            for key in text if (m := PAGE.fullmatch(key)) for revision in revisions}


def chapters() -> dict[str, dict]:
    return {path.stem: json.loads(path.read_text(encoding="utf-8")) for path in sorted(CHAPTERS.glob("*.json"))}


class HandbookLengthTest(unittest.TestCase):
    def test_what_a_charter_can_hold_before_layer_three_is_within_its_budget(self) -> None:
        self.assertLessEqual(budgeted(later=False), MOST_WORDS)

    def test_the_text_that_comes_later_is_within_its_own_budget(self) -> None:
        self.assertLessEqual(budgeted(later=True), MOST_LATER_WORDS)

    def test_the_key_says_which_budget_a_text_is_in(self) -> None:
        layers = set_layers()
        later = ["deepcharter.handbook.appendix.page.2.rev2", "deepcharter.handbook.revision.2.notice",
                 "deepcharter.handbook.note.n12.text", "deepcharter.handbook.note.n29.title",
                 "deepcharter.handbook.note.set_fossils.text",
                 "deepcharter.handbook.chapter.deepcharter.staying_safe.text.11"]
        early = ["deepcharter.handbook.chapter.deepcharter.staying_safe.text.10",
                 "deepcharter.handbook.appendix.page.2", "deepcharter.handbook.note.n11.text",
                 "deepcharter.handbook.note.set_claim_tools.text", "deepcharter.handbook.note.set_colony_relics.title"]
        self.assertEqual([key for key in later if not comes_later(key, layers)], [])
        self.assertEqual([key for key in early if comes_later(key, layers)], [])

    def test_every_find_set_has_a_layer(self) -> None:
        kinds = {found[1] for key in lang() if (found := SET_NOTE.fullmatch(key))}
        self.assertEqual(kinds - set(set_layers()), set())

    def test_every_revised_text_marks_what_it_changed(self) -> None:
        self.assertEqual(revision_problems(lang()), [])

    def test_every_revised_text_is_one_the_screen_reads_at_its_revision(self) -> None:
        self.assertEqual(unread_revisions(lang(), SCREEN.read_text(encoding="utf-8")), [])

    def test_a_revision_of_a_key_the_screen_reads_as_printed_fails(self) -> None:
        screen = 'tr("cover.stamp") tr("appendix.title") tr("revision." + n + ".notice")'
        read = ["cover.stamp", "appendix.page.2", "appendix.page.2.margin", "chapter.deepcharter.welcome.text.1",
                "chapter.deepcharter.welcome.text.1.margin", "slip.margin"]
        dead = ["appendix.title", "chapter.deepcharter.welcome.title", "chapter.deepcharter.welcome.margin",
                "directive.welcome.join_charter", "controls.flying.title", "note.n01.text"]
        keys = {f"deepcharter.handbook.{key}.rev2": "▸" for key in read + dead}
        self.assertEqual(unread_revisions(keys, screen), [f"deepcharter.handbook.{key}.rev2" for key in dead])

    def test_each_cover_line_names_every_page_its_revision_changed(self) -> None:
        self.assertEqual(notice_problems(lang(), chapter_numbers()), [])

    def test_a_cover_line_that_leaves_a_page_out_fails(self) -> None:
        numbers = {"welcome": 1}
        text = {"deepcharter.handbook.chapter.deepcharter.welcome.text.1.rev2": "▸",
                "deepcharter.handbook.appendix.page.2.rev2": "▸",
                "deepcharter.handbook.revision.2.notice": "See Chapter 1 and Appendix A"}
        self.assertEqual(notice_problems(text, numbers), [])
        for line in ["See Chapter 1", "See Appendix A", "See Chapter 10 and Appendix A"]:
            self.assertEqual(len(notice_problems(text | {"deepcharter.handbook.revision.2.notice": line}, numbers)), 1)
        self.assertEqual(len(notice_problems(text | {"deepcharter.handbook.cover.stamp.rev2": "▸"}, numbers)), 1)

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
                   for pattern in ("HandbookTriggers.java", "ControlSheet.java")
                   for path in JAVA.rglob(pattern)}
        met = set(MET_IN_CODE.findall(sources["HandbookTriggers.java"]))
        bound = {after.removeprefix(MET) for chapter in chapters().values() for after in chapter["pages"]
                 if after.startswith(MET)}
        bound |= {name.lower() for name in CONTROLS_MET.findall(sources["ControlSheet.java"])}
        self.assertTrue(met)
        self.assertEqual(met - bound, set())


if __name__ == "__main__":
    unittest.main()
