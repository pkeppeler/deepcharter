"""Every test class gradle/log-gate-allow.txt names exists under src/gametest/java (#1561), so a rename in another PR is caught.

The run-log scan refuses an unknown class too, but only after a GameTest run. tools/gate-map.txt runs this for a change of the list.
"""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ANY = "*"


def named(text: str) -> list[str]:
    lines = [line.strip() for line in text.splitlines()]
    return [line.split()[0] for line in lines if line and not line.startswith("#") and line.split()[0] != ANY]


class LogGateAllowTest(unittest.TestCase):
    def test_comments_blanks_and_any_name_no_class(self):
        self.assertEqual(named("# A  b  c\n\n*  text  #1 a b c\nFooTest  text  a b c\n"), ["FooTest"])

    def test_every_named_class_exists(self):
        classes = {path.stem for path in (ROOT / "src/gametest/java").rglob("*.java")}
        listed = named((ROOT / "gradle/log-gate-allow.txt").read_text())
        self.assertEqual([name for name in listed if name not in classes], [], "delete or rename these lines of gradle/log-gate-allow.txt")


if __name__ == "__main__":
    unittest.main()
