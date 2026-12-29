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
answer crew layer 2: the last of 4 is ready 24 min after the first, WARNING: over 1.5 times as long
"""
LIMITS = """# a comment
payoff_least 0.05
stated coolant 3
"""


READY = "answer pace layer 2: ready after {} min"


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
        found = self.found("balance.md", f"# B\n\nReady after {marked(READY, '55')} minutes.\n")
        self.assertEqual(1, len(found), found)
        for part in ("docs/design/balance.md:3:", "says 55", "says 60", "balance/snapshot.txt:2",
                     "tools/py tools/snapshot_figures.py write"):
            self.assertIn(part, found[0])

    def test_figures_as_the_lines_have_them_pass(self) -> None:
        text = (f"A {marked(READY, '60')}, {marked('answer pace layer 2: to {}', '70')}, {marked('upgrade drill 1: {}, solo', '$400')}, "
                f"{marked('assumption ready_tank', '30%')}, {marked('payoff_least', '5%')}, "
                f"{marked('at #12', '7')}, {marked('of balance/limits.txt', '8')}. In layers 4 and 5, tiers 1 to 3, drill 3, "
                "since 2026-12-24 (#2267, [ADR 0222](../adr/0222-x.md)).\n1. A list.\n")
        self.assertEqual([], self.found("balance.md", text))

    def test_a_line_that_gains_a_figure_keeps_each_figure_where_it_was(self) -> None:
        text = f"A {marked(READY, '60')} and {marked('answer pace layer 2: after {} to', '46')}.\n"
        self.put("balance/snapshot.txt", SNAPSHOT.replace("one player", "a crew of 2 after 52, one player"))
        self.assertEqual([], self.found("a.md", text))
        self.assertEqual([], snapshot_figures.write(self.root))

    def test_words_that_name_no_figure_or_two_print_the_line(self) -> None:
        for source in ("answer pace layer 2: ready in {} min", "answer pace layer 2: after {}", "answer pace layer 2"):
            with self.subTest(source):
                found = self.found("a.md", f"A {marked(source, '60')}.\n")
                self.assertEqual(1, len(found), found)
                self.assertIn("one player is ready after 60 min", found[0])

    def test_a_figure_of_a_warning_cannot_be_quoted(self) -> None:
        found = self.found("a.md", f"Over {marked('answer crew layer 2: over {} times', '1.5')} times.\n")
        self.assertEqual(1, len(found), found)
        self.assertIn("quotes a warning", found[0])

    def test_a_marker_in_a_table_row_holds_no_pipe(self) -> None:
        found = self.found("a.md", f"| A |\n|---|\n| {marked('answer pace layer 2 | ready after {} min', '60')} |\n")
        self.assertEqual(1, len(found), found)
        self.assertIn("splits a table", found[0])

    def test_words_are_held_at_their_end_too(self) -> None:
        self.put("balance/snapshot.txt", SNAPSHOT.replace("46 to 70", "46 into 70"))
        self.assertEqual(1, len(self.found("a.md", f"A {marked('answer pace layer 2: {} in', '46')}.\n")))

    def test_rounding_is_the_snapshots(self) -> None:
        self.assertEqual(1, len(self.found("a.md", f"Costs {marked('upgrade drill 1: {}, solo', '$400.0')}.\n")))

    def test_write_puts_the_figure_in_and_leaves_the_rest(self) -> None:
        self.put("docs/design/a.md", f"A {marked('assumption ready_tank', '20%')} and {marked('at #12', '7')}.\n")
        self.assertEqual(["docs/design/a.md"], snapshot_figures.write(self.root))
        self.assertEqual(f"A {marked('assumption ready_tank', '30%')} and {marked('at #12', '7')}.\n",
                         (self.root / "docs/design/a.md").read_text(encoding="utf-8"))
        self.assertEqual([], snapshot_figures.write(self.root))

    def test_a_marker_that_names_nothing_fails(self) -> None:
        for source in ("answer pace layer 9", "answer pace layer 2: after", "stated coolant", "at last week",
                       "of balance/gone.txt"):
            with self.subTest(source):
                self.assertEqual(1, len(self.found("a.md", f"A {marked(source, '1')}.\n")))

    def test_a_dated_figure_is_one_number(self) -> None:
        for value in ("16 and 999", "many", ""):
            with self.subTest(value):
                self.assertEqual(1, len(self.found("a.md", f"A {marked('at #12', value)}.\n")))

    def test_a_broken_or_leading_marker_fails(self) -> None:
        for text in ("A <!--fig at #12-->7.\n", f"{marked('at #12', '7')} of them.\n",
                     f"- {marked('at #12', '7')} of them.\n"):
            with self.subTest(text):
                self.assertEqual(1, len(self.found("a.md", text)))

    def test_a_marker_that_would_show_as_code_fails(self) -> None:
        for text in (f"```\nA {marked('at #12', '7')}\n```\n", f"A `{marked('at #12', '7')}` b.\n"):
            with self.subTest(text):
                self.assertEqual(1, len(self.found("a.md", text)))

    def test_a_bare_number_fails_only_in_the_page_of_todays_figures(self) -> None:
        for text in ("Ready after 60 minutes.\n", "It costs $400.\n", "Drill 3 adds 6%.\n", "| Parts | 34.8 |\n",
                     "Drill 3 to 6 minutes.\n", "Take heat 2 and 8 dives.\n", "Wait for hull 5 minutes.\n",
                     "In layers 1 to 9 minutes.\n", "In layers 5 and 9 ores.\n", "Wait for hull 5 hours.\n",
                     "Take heat 2 slabs.\n"):
            with self.subTest(text):
                self.assertEqual(1, len(self.found("balance.md", text)))
        self.put("docs/design/balance.md", "No figure.\n")
        self.assertEqual([], self.found("mechanics.md", "## New thing\n\nIt takes 60 minutes and $400.\n"))


class Tree(unittest.TestCase):
    def test_every_figure_of_the_design_docs_holds(self) -> None:
        found = snapshot_figures.check(ROOT)
        self.assertEqual([], found, "\n" + "\n".join(found))


if __name__ == "__main__":
    unittest.main()
