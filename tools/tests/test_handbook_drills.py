"""The handbook's Staying Safe chapter tells a player where both drills are sold (#2680).

Nothing else in CI reads that page, and the `hand-drill-ui` evidence scenario, which CI only compiles, finds it by these words.
"""
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CHAPTER = "deepcharter.handbook.chapter.deepcharter.staying_safe.text."


class HandbookDrillsTest(unittest.TestCase):
    def test_one_page_names_both_drills(self):
        lang = json.loads((ROOT / "src/lang/en_us/handbook.json").read_text(encoding="utf-8"))
        items = json.loads((ROOT / "src/lang/en_us/repair.json").read_text(encoding="utf-8"))
        words = " ".join(items[f"item.deepcharter.{drill}"] for drill in ("hand_drill", "rock_drill")).lower().split()
        pages: list[str] = []
        while (text := lang.get(f"{CHAPTER}{len(pages) + 1}")) is not None:
            pages.append(text.lower())
        self.assertTrue(any(all(word in page for word in words) for page in pages), f"no page of staying_safe has all of {words}")


if __name__ == "__main__":
    unittest.main()
