"""A price that a player reads is the price of the entry that is charged (#2315, ADR 0229).

Each feature's `*Prices.java` turns the money values of a tuning record into entries of the economy. Any other class of the game that reads
one of those values shows or uses a number that is not the entry's, so it fails here: read the entry's `dollars()`. The list of money
values is what the `*Prices.java` files read, so it needs no upkeep.
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import strip_comments

REPO = Path(__file__).resolve().parents[2]
SOURCES = ("src/main/java", "src/client/java")
CALL = re.compile(r"\.\s*(\w+)\s*\(")


def problems(root: Path) -> list[str]:
    files = {p: strip_comments(p.read_text(encoding="utf-8")) for source in SOURCES for p in sorted((root / source).rglob("*.java"))}
    tunings = "\n".join(text for path, text in files.items() if path.stem.endswith("Tuning"))
    money = {
        name
        for path, text in files.items()
        if path.stem.endswith("Prices")
        for name in CALL.findall(text)
        if re.search(rf"\blong\s+{name}\b", tunings)
    }
    if not money:
        return ["no *Prices.java reads a money value of a tuning record: this check reads the wrong files"]
    read = re.compile(rf"\.\s*({'|'.join(sorted(money))})\s*\(")
    return [
        f"{path.relative_to(root)} reads {name}() from a tuning record: show and use the dollars() of its entry in the feature's *Prices class"
        for path, text in files.items()
        if not path.stem.endswith(("Prices", "Tuning"))
        for name in sorted(set(read.findall(text)))
    ]


class TheTree(unittest.TestCase):
    def test_every_price_shown_is_the_price_charged(self):
        self.assertEqual([], problems(REPO), "\n".join(problems(REPO)))


class TheScan(unittest.TestCase):
    def check(self, screen: str) -> list[str]:
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            for source in SOURCES:
                (root / source).mkdir(parents=True)
            (root / SOURCES[0] / "BarTuning.java").write_text("record BarTuning(long beerPrice, int stools) {}")
            (root / SOURCES[0] / "BarPrices.java").write_text(
                'class BarPrices { static final Cost BEER = Economy.charge("beer", BarTuning.DEFAULT.beerPrice(), BarTuning.DEFAULT.stools()); }'
            )
            (root / SOURCES[1] / "BarScreen.java").write_text(screen)
            return problems(root)

    def test_a_screen_that_reads_the_entry_passes(self):
        self.assertEqual([], self.check("class BarScreen { long a = BarPrices.BEER.dollars(); int b = BarTuning.DEFAULT.stools(); }"))

    def test_a_screen_that_reads_the_tuning_fails(self):
        for read in ("BarTuning.DEFAULT.beerPrice()", "tuning\n    .beerPrice()"):
            with self.subTest(read):
                self.assertIn("BarScreen.java reads beerPrice()", self.check(f"class BarScreen {{ long a = {read}; }}")[0])

    def test_a_comment_does_not_count(self):
        self.assertEqual([], self.check("class BarScreen { /* BarTuning.DEFAULT.beerPrice() */ }"))


if __name__ == "__main__":
    unittest.main()
