"""A price that a player reads is the price of the entry that is charged (#2315, ADR 0229).

The classes that register entries (a feature's `*Prices.java`, an enum with prices) turn the money values of a tuning record into entries of
the economy. Any other class of the game that reads one of those values shows or uses a number that is not the entry's, so it fails here:
read the entry's dollars. The money values are what those classes read, and what else a tuning record works out from them, so the list needs
no upkeep.
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import strip_comments

REPO = Path(__file__).resolve().parents[2]
SOURCES = ("src/main/java", "src/client/java")
CALL = re.compile(r"\.\s*(\w+)\s*\(")
REGISTERS = re.compile(r"\bEconomy\s*\.\s*(?:payout|ware|charge|rate|byDepth)\s*\(")
# A method of a tuning record that works out a sum: its name may be a common one (`price`), so only a call on a tuning counts.
METHOD = re.compile(r"\bpublic\s+long\s+(\w+)\s*\(")


def problems(root: Path) -> list[str]:
    files = {p: strip_comments(p.read_text(encoding="utf-8")) for source in SOURCES for p in sorted((root / source).rglob("*.java"))}
    tunings = {path: text for path, text in files.items() if path.stem.endswith("Tuning")}
    registrars = {path for path, text in files.items() if REGISTERS.search(text) or path.stem.endswith("Prices")}
    read = {name for path in registrars for name in CALL.findall(files[path])}
    money, worked_out = set(), set()
    for text in tunings.values():
        here = {name for name in read if re.search(rf"\blong\s+{name}\b", text)}
        if here:
            methods = set(METHOD.findall(text))
            money |= here - methods
            worked_out |= methods
    if not money:
        return ["no class that registers a price reads a money value of a tuning record: this check reads the wrong files"]
    reads = re.compile(
        rf"\.\s*({'|'.join(sorted(money))})\s*\(|\b\w*(?:Tuning\s*\.\s*DEFAULT|[tT]uning)\s*\.\s*({'|'.join(sorted(worked_out)) or '(?!)'})\s*\("
    )
    return [
        f"{path.relative_to(root)} reads {name}() from a tuning record: show and use the dollars of its entry, from the class that registers it"
        for path, text in files.items()
        if path not in registrars and path not in tunings
        for name in sorted({a or b for a, b in reads.findall(text)})
    ]


class TheTree(unittest.TestCase):
    def test_every_price_shown_is_the_price_charged(self):
        found = problems(REPO)
        self.assertEqual([], found, "\n".join(found))


class TheScan(unittest.TestCase):
    def check(self, screen: str) -> list[str]:
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            for source in SOURCES:
                (root / source).mkdir(parents=True)
            (root / SOURCES[0] / "BarTuning.java").write_text("record BarTuning(long beerPrice, int stools) { public long price(int round) { return beerPrice * round; } }")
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

    def test_a_sum_that_the_tuning_works_out_fails_and_a_common_name_does_not(self):
        self.assertIn("BarScreen.java reads price()", self.check("class BarScreen { long a = BarTuning.DEFAULT.price(2); }")[0])
        self.assertEqual([], self.check("class BarScreen { long a = item.price(); }"))

    def test_an_enum_that_registers_its_prices_is_where_they_are_read(self):
        reads = "enum Bar { BEER(BarTuning.DEFAULT.beerPrice()); Bar(long d) { %s } }"
        self.assertEqual([], self.check(reads % 'Economy.charge("beer2", d);'))
        self.assertEqual(1, len(self.check(reads % "")))

    def test_a_comment_does_not_count(self):
        self.assertEqual([], self.check("class BarScreen { /* BarTuning.DEFAULT.beerPrice() */ }"))


if __name__ == "__main__":
    unittest.main()
