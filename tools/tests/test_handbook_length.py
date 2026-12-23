"""The handbook's chapter text stays short (#2202).

The chapters' running text is their `...chapter.<ns>.<chapter>.text.<n>` lines. All of it together is at most half of
what it was before the overhaul, no one page is long, and each page is bound by a step of its chapter or by something the player
meets (`handbook/met/`), two at most for one event, so the book gains it a little at a time.
"""
import json
import re
import unittest
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LANG = ROOT / "src/lang/en_us/handbook.json"
CHAPTERS = ROOT / "src/main/resources/data/deepcharter/deepcharter/handbook_chapter"
# Half of the 2,720 words the issue counted.
MOST_WORDS = 1360
MOST_PAGE_WORDS = 60
MET = "deepcharter:handbook/met/"
PAGE = re.compile(r"deepcharter\.handbook\.chapter\.deepcharter\.([a-z0-9_]+)\.text\.(\d+)")


def pages() -> dict[tuple[str, int], str]:
    lang = json.loads(LANG.read_text(encoding="utf-8"))
    return {(m[1], int(m[2])): text for key, text in lang.items() if (m := PAGE.fullmatch(key))}


class HandbookLengthTest(unittest.TestCase):
    def test_the_chapters_text_is_at_most_half_of_what_it_was(self) -> None:
        self.assertLessEqual(sum(len(text.split()) for text in pages().values()), MOST_WORDS)

    def test_no_page_is_long(self) -> None:
        long = {page: len(text.split()) for page, text in pages().items() if len(text.split()) > MOST_PAGE_WORDS}
        self.assertEqual(long, {})

    def test_each_page_is_bound_by_a_step_of_its_chapter(self) -> None:
        for path in sorted(CHAPTERS.glob("*.json")):
            chapter = json.loads(path.read_text(encoding="utf-8"))
            steps = {step["id"] for step in chapter["directives"]}
            numbers = sorted(number for name, number in pages() if name == path.stem)
            self.assertEqual(numbers, list(range(1, len(chapter["pages"]) + 1)), path.stem)
            bound_by = {after for after in chapter["pages"] if not after.startswith(MET)}
            self.assertLessEqual(bound_by, steps, path.stem)

    def test_one_event_hands_over_at_most_two_pages(self) -> None:
        events = Counter()
        for path in CHAPTERS.glob("*.json"):
            events.update(json.loads(path.read_text(encoding="utf-8"))["pages"])
        self.assertEqual({event: count for event, count in events.items() if count > 2}, {})


if __name__ == "__main__":
    unittest.main()
