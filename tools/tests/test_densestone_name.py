"""The block players dig is Densestone (#1607): no en_us lang line may call it Company Rock again.

The block id and code names stay `company_rock` (the issue's decision: renaming the id needs a data fixer, ADR 0059), so the
check reads lang values only, never keys.
"""
import json
import re
import unittest
from pathlib import Path

LANG = Path(__file__).resolve().parents[2] / "src/lang/en_us"
OLD_NAME = re.compile(r"company\s+rock", re.IGNORECASE)


class DensestoneNameTest(unittest.TestCase):
    def test_no_lang_value_names_company_rock(self):
        hits = [
            f"{fragment.name}: {key}"
            for fragment in sorted(LANG.glob("*.json"))
            for key, value in json.loads(fragment.read_text(encoding="utf-8")).items()
            if OLD_NAME.search(value)
        ]
        self.assertEqual([], hits, "these lang lines still say Company Rock; the block is Densestone (#1607)")

    def test_the_block_reads_densestone(self):
        ore = json.loads((LANG / "ore.json").read_text(encoding="utf-8"))
        self.assertEqual("Densestone", ore["block.deepcharter.company_rock"])


if __name__ == "__main__":
    unittest.main()
