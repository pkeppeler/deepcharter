"""Every prefix in HelperBounds.LEAKS (#1889) names a server GameTest class, so a class that is fixed or renamed cannot stay exempt.

A server GameTest cannot check this: CI runs the suite in shards (-PgametestShard), and a shard registers only its own classes in
Registries.TEST_INSTANCE, so most exempt classes are missing from any one run. This reads the source instead: the list in
HelperBounds.java and the classes under src/gametest/java with a Fabric @GameTest method. A class's test ids start with its simple name
in snake case, made by the rule tools/gametest.sh uses to suggest a filter (an underscore before each capital that follows a lowercase
letter or a digit, then lowercase)."""
import re
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
TESTS = REPO / "src/gametest/java"
BOUNDS = TESTS / "io/github/pkeppeler/deepcharter/test/support/HelperBounds.java"
FABRIC_GAMETEST = "import net.fabricmc.fabric.api.gametest.v1.GameTest;"


def snake(name: str) -> str:
    return re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", name).lower()


def leaks() -> list[str]:
    source = BOUNDS.read_text(encoding="utf-8")
    found = re.search(r"LEAKS\s*=\s*Set\.of\((.*?)\);", source, re.S)
    if found is None:
        raise AssertionError(f"no LEAKS = Set.of(...) in {BOUNDS.relative_to(REPO)}")
    return re.findall(r'"([^"]*)"', found.group(1))


def server_test_prefixes() -> set[str]:
    return {
        snake(path.stem) + "_"
        for path in TESTS.rglob("*.java")
        if FABRIC_GAMETEST in path.read_text(encoding="utf-8")
    }


class HelperBoundsLeaksTest(unittest.TestCase):
    def test_the_rule_gives_the_ids_the_runner_registers(self):
        # Ids seen in a run's log: deepcharter-test:handbook_chapters_six_to_nine_test_... and move_parts_test_a_full_set_moves_from_amole_...
        self.assertEqual(snake("HandbookChaptersSixToNineTest"), "handbook_chapters_six_to_nine_test")
        self.assertEqual(snake("aFullSetMovesFromAMoleToAProspector"), "a_full_set_moves_from_amole_to_aprospector")

    def test_the_list_is_read(self):
        self.assertTrue(leaks(), "HelperBounds.LEAKS read as empty: the parse broke, or #1895 is done and this test can go")

    def test_every_exempt_prefix_names_a_server_test_class(self):
        prefixes = server_test_prefixes()
        stale = sorted(prefix for prefix in leaks() if prefix not in prefixes)
        self.assertEqual(stale, [], f"HelperBounds.LEAKS prefixes that name no server GameTest class, drop them: {stale}")


if __name__ == "__main__":
    unittest.main()
