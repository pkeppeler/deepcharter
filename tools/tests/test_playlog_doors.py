"""The play log is written where a thing happens, so nothing else may do the thing or say it (#2350, ADR 0231).

A charter's account and debt change only inside `CharterData.move`, which writes the money line; only `CharterData` says
money moved, and only `PodCargo` says a hold did.

A new `Charter` made with another balance, or a method of `Charter` that calls `withAccount`, is not looked for here:
`balance/money-moves.txt` lists both, and `EconomyTest` fails on a line that is new.
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import strip_comments

REPO = Path(__file__).resolve().parents[2]
BOOKS = re.compile(r"(?:\.|::)\s*with(?:Account|Debt)\b")
MOVE = re.compile(r"\bmove\s*\(")
# What says that something happened, and the one class that may say it.
SPEAKERS = {"accountMoved": "CharterData", "holdMoved": "PodCargo"}


def moves(text: str) -> list[tuple[int, int]]:
    """The spans of the argument lists of the calls of `move`."""
    spans = []
    for call in MOVE.finditer(text):
        depth = 0
        for at in range(call.end() - 1, len(text)):
            depth += {"(": 1, ")": -1}.get(text[at], 0)
            if depth == 0:
                spans.append((call.end(), at))
                break
    return spans


def problems(root: Path) -> list[str]:
    wrong = []
    for path in sorted((root / "src/main/java").rglob("*.java")):
        text = strip_comments(path.read_text(encoding="utf-8"))
        if path.stem != "Charter":
            allowed = moves(text) if path.stem == "CharterData" else []
            if any(not any(low <= found.start() < high for low, high in allowed) for found in BOOKS.finditer(text)):
                wrong.append(f"{path.stem} changes an account or a debt outside CharterData.move, which writes the play log: "
                             "pay or charge through a verb of CharterData")
        for name, owner in SPEAKERS.items():
            if path.stem not in (owner, "PlayLog") and re.search(rf"\b{name}\b", text):
                wrong.append(f"{path.stem} calls PlayLog.{name}, which only {owner} may, where the thing happens")
    return wrong


class TheTree(unittest.TestCase):
    def test_money_and_holds_are_said_only_where_they_move(self):
        wrong = problems(REPO)
        self.assertEqual([], wrong, "\n".join(wrong))


class TheScan(unittest.TestCase):
    def check(self, name: str, java: str) -> list[str]:
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root / "src/main/java").mkdir(parents=True)
            (root / f"src/main/java/{name}.java").write_text(java)
            return problems(root)

    def test_a_change_inside_move_passes(self):
        self.assertEqual([], self.check("CharterData", "void pay() { move(id, p, found -> found.withAccount(f(1))); }"))

    def test_a_change_beside_move_fails(self):
        for java in ("void x() { change(id, c -> c.withAccount(5)); }", "void x() { replace(found.withDebt(0)); }"):
            with self.subTest(java):
                self.assertIn("outside CharterData.move", self.check("CharterData", java)[0])

    def test_a_change_in_another_class_fails(self):
        self.assertIn("Shop changes", self.check("Shop", "void x() { move(c -> c.withAccount(5)); }")[0])

    def test_another_class_saying_that_money_moved_fails(self):
        self.assertIn("only CharterData", self.check("Shop", "void x() { PlayLog.accountMoved(p, 1, 1, 1, 1); }")[0])
        self.assertEqual([], self.check("PodCargo", "void x() { PlayLog.holdMoved(pod, why, change); }"))


if __name__ == "__main__":
    unittest.main()
