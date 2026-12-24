"""`tools/playlog.py` reads the kinds of line and the keys that the game writes, both ways (#2350, ADR 0231).

Each kind is a record of `Line.java` whose components are its keys. `PlayLogTest` holds the writer to the records.
"""
import re
import sys
import unittest
from pathlib import Path

from java_scan import strip_comments

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import playlog  # noqa: E402

LINE_JAVA = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/playlog/Line.java"
TYPES = {"int": int, "long": int, "Integer": int, "double": playlog.NUMBER, "Double": playlog.NUMBER, "boolean": bool,
         "String": str, "List": list, "Map": dict}
RECORD = re.compile(r"\brecord (\w+)\(([^{}]*?)\)\s*implements Line\b")


def components(declaration: str) -> list[str]:
    """The components, split at the commas outside type arguments."""
    found, depth, last = [], 0, 0
    for at, char in enumerate(declaration):
        depth += {"<": 1, ">": -1}.get(char, 0)
        if char == "," and depth == 0:
            found.append(declaration[last:at])
            last = at + 1
    return [part.strip() for part in [*found, declaration[last:]]]


def kinds(java: str) -> tuple[dict, dict]:
    """The keys every line of a kind has, and those it may leave out."""
    required: dict[str, dict] = {}
    optional: dict[str, dict] = {}
    for name, declaration in RECORD.findall(strip_comments(java)):
        kind = name.lower()
        required[kind], optional[kind] = {}, {}
        for part in components(declaration):
            declared, component = part.rsplit(None, 1)
            key = re.sub(r"(?<!^)(?=[A-Z])", "_", component).lower()
            maybe = re.fullmatch(r"Optional<(.*)>", declared)
            (optional if maybe else required)[kind][key] = TYPES[(maybe[1] if maybe else declared).split("<")[0]]
    return required, optional


class TheTool(unittest.TestCase):
    def test_it_reads_every_kind_and_key_that_is_written_and_no_other(self):
        required, optional = kinds(LINE_JAVA.read_text(encoding="utf-8"))
        self.assertEqual(required, {kind: keys | playlog.ADDED.get(kind, {}) for kind, keys in playlog.FIELDS.items()})
        self.assertEqual({kind: keys for kind, keys in optional.items() if keys}, playlog.OPTIONAL)


    def test_it_reads_every_key_of_a_part_of_a_payment(self):
        found = re.search(r"\brecord Item\(([^{}]*?)\)", strip_comments(LINE_JAVA.read_text(encoding="utf-8")))
        written = {name: TYPES[declared] for declared, name in (part.rsplit(None, 1) for part in components(found[1]))}
        read = {name: int if kind is int else kind for name, kind in playlog.PART.items()}
        self.assertEqual(written, read)


class TheScan(unittest.TestCase):
    JAVA = """
        /** record Not(int a) implements Line */
        record Item(int a) {}
        record Dive(int player, List<Integer> crew, Map<String, Double> hullLost,
                Optional<String> ended) implements Line {}
    """

    def test_a_record_is_a_kind_and_its_components_are_its_keys(self):
        self.assertEqual(({"dive": {"player": int, "crew": list, "hull_lost": dict}}, {"dive": {"ended": str}}),
                         kinds(self.JAVA))


if __name__ == "__main__":
    unittest.main()
