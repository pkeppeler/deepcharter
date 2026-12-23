"""No payout and no charge is left out of the progression model quietly (#2294, ADR 0222).

`balance/money-sites.txt` lists every class of `src/main` that calls `Charters.sell`, `deposit`, `spend`, `spendOnDebt` or `borrow`, how
often, and whether the model counts it or why not. This finds the calls in the source and compares. The reasons are not judged: read them.
"""
import re
import tempfile
import unittest
from collections import Counter
from pathlib import Path

from java_scan import strip_comments

REPO = Path(__file__).resolve().parents[2]
LIST = "balance/money-sites.txt"
VERBS = "sell|deposit|spendOnDebt|spend|borrow"
# A call or a method reference on the class, or on the saved data behind it, however the line is wrapped.
CALL = re.compile(rf"\b(?:Charters|CharterData\s*\.\s*get\s*\([^()]*(?:\([^()]*\)[^()]*)*\))\s*(?:\.\s*({VERBS})\s*\(|::\s*({VERBS})\b)")
# A static import would hide a call from CALL.
STATIC = re.compile(rf"\bimport\s+static\s+[\w.]*\.Charters\s*\.\s*(?:{VERBS}|\*)\s*;")
LINE = re.compile(rf"(\w+) ({VERBS}) (\d+) (?:modelled|left out): (\S+ \S+ \S+.*)")
# The class the calls go to.
OWNER = "Charters"


def sites(root: Path) -> tuple[Counter, list[str]]:
    """How many calls each (class, verb) of `src/main` makes, and the files that import a verb statically."""
    found: Counter = Counter()
    hidden = []
    for path in sorted((root / "src/main/java").rglob("*.java")):
        if path.stem == OWNER:
            continue
        text = strip_comments(path.read_text(encoding="utf-8"))
        for match in CALL.finditer(text):
            found[(path.stem, match[1] or match[2])] += 1
        if STATIC.search(text):
            hidden.append(path.stem)
    return found, hidden


def problems(root: Path) -> list[str]:
    found, hidden = sites(root)
    wrong = [f"{name} imports a Charters call statically, which hides it from this check: call it as Charters.<verb>(...)" for name in hidden]
    listed: dict[tuple[str, str], int] = {}
    for line in (root / LIST).read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        match = LINE.fullmatch(line)
        if match is None:
            wrong.append(f"not a line of the list (a reason is three words or more): {line}")
        elif (match[1], match[2]) in listed:
            wrong.append(f"{match[1]} {match[2]} is listed twice")
        else:
            listed[(match[1], match[2])] = int(match[3])
    for (name, verb), count in sorted(found.items()):
        if listed.get((name, verb)) != count:
            wrong.append(
                f"{name} calls Charters.{verb} {count} time(s) and {LIST} says {listed.get((name, verb), 0)}: put it in the progression"
                f" model (test/support/balance) or say why not, then write '{name} {verb} {count} modelled: <how>' or '... left out: <why>'"
            )
    wrong += [f"{name} {verb} is listed and makes no such call: delete its line" for name, verb in sorted(listed.keys() - found.keys())]
    return wrong


class TheTree(unittest.TestCase):
    def test_every_payout_and_charge_is_in_the_model_or_says_why_not(self):
        self.assertEqual([], problems(REPO), "\n".join(problems(REPO)))


class TheScan(unittest.TestCase):
    def check(self, java: str, listed: str) -> list[str]:
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root / "src/main/java/x").mkdir(parents=True)
            (root / "balance").mkdir()
            (root / "src/main/java/x/Shop.java").write_text(java)
            (root / LIST).write_text(listed)
            return problems(root)

    ONE = "class Shop { void buy() { Charters.spend(server, id, 5); } }"

    def test_a_listed_call_passes(self):
        self.assertEqual([], self.check(self.ONE, "# a comment\nShop spend 1 modelled: every part it sells\n"))

    def test_a_new_payout_fails_until_it_is_listed(self):
        wrong = self.check("class Shop { void pay() { Charters.deposit(server, id, 250); } }", "")
        self.assertEqual(1, len(wrong))
        self.assertIn("Shop calls Charters.deposit 1 time(s) and balance/money-sites.txt says 0", wrong[0])

    def test_a_second_call_in_a_listed_class_fails(self):
        wrong = self.check(self.ONE.replace("}", "Charters.spend(server, id, 9); }", 1), "Shop spend 1 modelled: every part it sells\n")
        self.assertIn("2 time(s)", wrong[0])

    def test_a_wrapped_call_a_reference_and_the_saved_data_count(self):
        for call in (
            "Charters\n    .borrow(server, id, 5)",
            "run(Charters::borrow)",
            "CharterData.get(context.server()).borrow(id, 5)",
        ):
            with self.subTest(call):
                self.assertIn("Shop calls Charters.borrow", self.check(f"class Shop {{ void x() {{ {call}; }} }}", "")[0])

    def test_a_comment_and_another_class_do_not_count(self):
        self.assertEqual([], self.check("class Shop { /* Charters.sell(a) */ void x() { pump.sell(1); } // Charters.sell(b)\n }", ""))

    def test_a_static_import_fails(self):
        self.assertIn("statically", self.check("import static io.x.Charters.spend;\nclass Shop {}", "")[0])

    def test_a_stale_line_a_twin_and_a_line_with_no_reason_fail(self):
        good = "Shop spend 1 modelled: every part it sells\n"
        self.assertIn("makes no such call", self.check(self.ONE, good + "Bank borrow 1 left out: nobody borrows there\n")[0])
        self.assertIn("listed twice", self.check(self.ONE, good + good)[0])
        self.assertIn("not a line", self.check(self.ONE, good + "Bank borrow 1 left out: because\n")[0])


if __name__ == "__main__":
    unittest.main()
