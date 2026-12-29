"""The figures of docs/design are those of balance/ (#2622): tools/snapshot_figures.py, red on a fixture and green on the tree."""
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import snapshot_figures  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]

SNAPSHOT = """# a comment
answer pace layer 2: one player is ready after 60 min, a crew of 4 after 46 to 70
upgrade drill 1: $400, solo 6 min
assumption ready_tank: 0.3
"""
LIMITS = """# a comment
payoff_least 0.05
stated coolant 3
"""


def marked(source: str, value: str) -> str:
    return f"<!--fig {source}-->{value}<!--/fig-->"


class Fixture(unittest.TestCase):
    def setUp(self) -> None:
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        for name, text in (("balance/snapshot.txt", SNAPSHOT), ("balance/limits.txt", LIMITS)):
            self.put(name, text)

    def put(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def found(self, name: str, text: str) -> list[str]:
        self.put(f"docs/design/{name}", text)
        return snapshot_figures.check(self.root)

    def test_a_stale_figure_names_the_place_both_values_and_the_command(self) -> None:
        found = self.found("balance.md", f"# B\n\nReady after {marked('answer pace layer 2 #1', '55')} minutes.\n")
        self.assertEqual(1, len(found), found)
        for part in ("docs/design/balance.md:3:", "55", "says 60", "balance/snapshot.txt:2",
                     "tools/py tools/snapshot_figures.py write"):
            self.assertIn(part, found[0])

    def test_figures_as_the_lines_have_them_pass(self) -> None:
        text = (f"A {marked('answer pace layer 2 #1', '60')}, {marked('upgrade drill 1 #1', '$400')}, "
                f"{marked('assumption ready_tank #1', '30%')}, {marked('payoff_least #1', '5%')}, "
                f"{marked('at #12', '7')}, {marked('of balance/limits.txt', '8')}. In layers 4 and 5, drill 3, "
                "since 2026-12-24 (#2267, [ADR 0222](../adr/0222-x.md)).\n1. A list.\n")
        self.assertEqual([], self.found("balance.md", text))

    def test_rounding_is_the_snapshots(self) -> None:
        self.assertEqual(1, len(self.found("a.md", f"Costs {marked('upgrade drill 1 #1', '$400.0')}.\n")))

    def test_write_puts_the_figure_in_and_leaves_the_rest(self) -> None:
        self.put("docs/design/a.md", f"A {marked('assumption ready_tank #1', '20%')} and {marked('at #12', '7')}.\n")
        self.assertEqual(["docs/design/a.md"], snapshot_figures.write(self.root))
        self.assertEqual(f"A {marked('assumption ready_tank #1', '30%')} and {marked('at #12', '7')}.\n",
                         (self.root / "docs/design/a.md").read_text(encoding="utf-8"))
        self.assertEqual([], snapshot_figures.write(self.root))

    def test_a_marker_that_names_nothing_fails(self) -> None:
        for source in ("answer pace layer 9 #1", "answer pace layer 2 #9", "answer pace layer 2", "stated coolant #1",
                       "at last week", "of balance/gone.txt"):
            with self.subTest(source):
                self.assertEqual(1, len(self.found("a.md", f"A {marked(source, '1')}.\n")))

    def test_a_broken_or_leading_marker_fails(self) -> None:
        for text in ("A <!--fig at #12-->7.\n", f"{marked('at #12', '7')} of them.\n",
                     f"- {marked('at #12', '7')} of them.\n"):
            with self.subTest(text):
                self.assertEqual(1, len(self.found("a.md", text)))

    def test_a_bare_number_fails_only_in_the_page_of_todays_figures(self) -> None:
        for text in ("Ready after 60 minutes.\n", "It costs $400.\n", "Drill 3 adds 6%.\n", "| Parts | 34.8 |\n"):
            with self.subTest(text):
                self.assertEqual(1, len(self.found("balance.md", text)))
        self.put("docs/design/balance.md", "No figure.\n")
        self.assertEqual([], self.found("mechanics.md", "## New thing (#3000)\n\nIt takes 60 minutes and $400.\n"))

    def test_a_table_of_money_in_the_log_needs_a_heading_that_dates_it(self) -> None:
        table = "| Part | Price |\n|---|---|\n| Drill | $400 |\n| Hull | $500 |\n"
        self.assertEqual(1, len(self.found("mechanics.md", f"## Prices\n\n{table}")))
        self.assertEqual([], self.found("mechanics.md", f"## Prices (#12)\n\n### Today\n\n{table}"))


class Tree(unittest.TestCase):
    def test_every_figure_of_the_design_docs_holds(self) -> None:
        found = snapshot_figures.check(ROOT)
        self.assertEqual([], found, "\n" + "\n".join(found))


if __name__ == "__main__":
    unittest.main()
