"""Fails on `Block.getId` in `src/gametest`: the number can differ between two server launches (a dev run shuffles the mods'
load order), so a before-and-after check that holds one reports a change that did not happen. A text scan, so it needs no
JDK."""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import strip_comments

ROOT = Path(__file__).resolve().parents[2]
SOURCES = "src/gametest/java"
BLOCK_ID = re.compile(r"\bBlock\s*(?:\.|::)\s*getId\b|\bBLOCK_STATE_REGISTRY\b")
ADVICE = (
    "a block state's number can differ between two server launches (a dev run shuffles the mods' load order): compare the"
    " states, or their names and properties across runs. To test a packet whose data is a state's number (a levelEvent of"
    " PARTICLES_DESTROY_BLOCK), compare Block.stateById(data) with the state."
)


def problems(root):
    """`file:line` for each use of a block state's number under `root`'s `src/gametest/java`."""
    found = []
    for path in sorted((root / SOURCES).rglob("*.java")):
        code = strip_comments(path.read_text(encoding="utf-8"))
        found += [f"{path.relative_to(root)}:{code.count(chr(10), 0, m.start()) + 1}" for m in BLOCK_ID.finditer(code)]
    return found


class BlockIdTest(unittest.TestCase):
    def test_no_test_reads_a_block_states_number(self):
        self.assertTrue(list((ROOT / SOURCES).rglob("*.java")), "no test sources found")
        self.assertEqual([], problems(ROOT), ADVICE)

    def test_a_number_is_named_by_file_and_line_and_a_comment_is_not(self):
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp) / SOURCES
            folder.mkdir(parents=True)
            (folder / "Hash.java").write_text(
                "// never Block.getId\nint a = Block.getId(state);\nvar f = Block::getId;\n"
                "int b = Block.BLOCK_STATE_REGISTRY.getId(state);\n",
                encoding="utf-8",
            )
            self.assertEqual([f"{SOURCES}/Hash.java:{line}" for line in (2, 3, 4)], problems(Path(temp)))


if __name__ == "__main__":
    unittest.main()
