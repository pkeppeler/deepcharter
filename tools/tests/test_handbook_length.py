"""The handbook stays short (#2202).

All of its text together is held to a budget, no chapter page with its margin note is long, and each page is bound by a
step or by something the player meets (`handbook/met/`), two at most for one event, so the book gains it a little at a
time.
"""
import json
import re
import unittest
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LANG = ROOT / "src/lang/en_us/handbook.json"
CHAPTERS = ROOT / "src/main/resources/data/deepcharter/deepcharter/handbook_chapter"
MOST_WORDS = 2400
MOST_PAGE_WORDS = 60
MOST_CHAPTER_WORDS = 1360
MET = "deepcharter:handbook/met/"
JAVA = ROOT / "src"
MET_IN_CODE = re.compile(r'directive\("met/([a-z_]+)"\)')
CONTROLS_STEP = re.compile(r'step\("met/([a-z_]+)"\)')
PAGE = re.compile(r"deepcharter\.handbook\.chapter\.deepcharter\.([a-z0-9_]+)\.text\.(\d+)")


def lang() -> dict[str, str]:
    return json.loads(LANG.read_text(encoding="utf-8"))


def pages() -> dict[tuple[str, int], str]:
    """Each chapter page's text, with its margin note."""
    text = lang()
    return {(m[1], int(m[2])): value + " " + text.get(key + ".margin", "")
            for key, value in text.items() if (m := PAGE.fullmatch(key))}


def chapters() -> dict[str, dict]:
    return {path.stem: json.loads(path.read_text(encoding="utf-8")) for path in sorted(CHAPTERS.glob("*.json"))}


class HandbookLengthTest(unittest.TestCase):
    def test_all_the_handbooks_text_is_within_its_budget(self) -> None:
        words = sum(len(value.split()) for key, value in lang().items() if key.startswith("deepcharter.handbook."))
        self.assertLessEqual(words, MOST_WORDS)

    def test_the_chapters_text_is_within_its_own_budget(self) -> None:
        words = sum(len(value.split()) for key, value in lang().items() if PAGE.fullmatch(key))
        self.assertLessEqual(words, MOST_CHAPTER_WORDS)

    def test_no_page_is_long(self) -> None:
        long = {page: len(text.split()) for page, text in pages().items() if len(text.split()) > MOST_PAGE_WORDS}
        self.assertEqual(long, {})

    def test_each_page_is_bound_by_a_step_or_by_something_met(self) -> None:
        steps = {step["id"] for chapter in chapters().values() for step in chapter["directives"]}
        for name, chapter in chapters().items():
            numbers = sorted(number for page, number in pages() if page == name)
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
