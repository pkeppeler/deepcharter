"""A lang line that names the Director is on the allow-list (#1560).

The Company speaks to the whole charter and its crew; the Director is named only where the role acts (#860). Every value of
`src/lang/en_us/*.json` with the word Director (any case, plural and possessive too) has a line in
`tools/director-lines.txt`: `<key>  <reason>`, the reason three words or more. A line whose key is gone, or no longer names
the Director, fails as stale. The reason is not judged past its length: read it. Pure Python, so the CI `tool-tests` job
(no JDK) runs it.
"""
import json
import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LIST = Path("tools/director-lines.txt")
LANG = Path("src/lang/en_us")
DIRECTOR = re.compile(r"\bdirectors?\b", re.IGNORECASE)
# A colour code would otherwise join its letter to the word that follows it.
FORMAT_CODE = re.compile("§.")


def naming_lines(root: Path) -> dict[str, str]:
    """Each lang key whose text names the Director, with that text."""
    found = {}
    for path in sorted((root / LANG).glob("*.json")):
        for key, value in json.loads(path.read_text(encoding="utf-8")).items():
            if DIRECTOR.search(FORMAT_CODE.sub(" ", value)):
                found[key] = value
    return found


def problems(root: Path) -> list[str]:
    naming = naming_lines(root)
    listed: set[str] = set()
    found: list[str] = []
    for line in (root / LIST).read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        key, *reason = line.split()
        if key in listed:
            found.append(f"{LIST}: {key} is listed twice")
        listed.add(key)
        if len(reason) < 3:
            found.append(f"{LIST}: {key} needs a reason of three words or more: where does the role act?")
        if key not in naming:
            found.append(f"{LIST}: {key} is stale, no lang line of that key names the Director; remove it")
    for key, text in naming.items():
        if key not in listed:
            found.append(
                f"{key} names the Director: {text!r}. Speak to the whole charter (\"your charter\", \"the crew\"). Only "
                f"where the role itself acts, add `{key}  <why the role acts here>` to {LIST}"
            )
    return found


class RepoTest(unittest.TestCase):
    def test_every_line_that_names_the_director_is_allowed(self):
        found = problems(ROOT)
        self.assertFalse(found, "\n" + "\n".join(found))


class FixtureTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def check(self, lang: dict[str, str], allowed: str = "") -> list[str]:
        for name, text in ((LANG / "a.json", json.dumps(lang)), (LIST, allowed)):
            path = self.root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
        return problems(self.root)

    def test_a_new_line_fails_in_any_case_plural_or_possessive(self):
        for text in ("Ask the Director", "DIRECTORS ONLY", "the director's desk", "The Directors' vote", "§eDirector"):
            with self.subTest(text=text):
                [problem] = self.check({"a.key": text})
                self.assertIn("a.key", problem)
                self.assertIn(repr(text), problem)
                self.assertIn(str(LIST), problem)
                self.assertIn("your charter", problem)

    def test_another_word_is_not_the_director(self):
        self.assertEqual([], self.check({"a.key": "Open the directory, follow directions"}))

    def test_a_key_that_names_it_but_whose_text_does_not_passes(self):
        self.assertEqual([], self.check({"a.status.director": "Your charter"}))

    def test_an_allowed_line_passes(self):
        self.assertEqual([], self.check({"a.key": "Director"}, "# why\n\na.key  only they can\n"))

    def test_a_reason_of_fewer_than_three_words_fails(self):
        for allowed in ("a.key", "a.key  intentional", "a.key  by design"):
            with self.subTest(allowed=allowed):
                [problem] = self.check({"a.key": "Director"}, allowed)
                self.assertIn("three words", problem)

    def test_an_entry_whose_key_is_gone_is_stale(self):
        [problem] = self.check({}, "a.key  only they can")
        self.assertIn("stale", problem)

    def test_an_entry_whose_text_no_longer_names_the_director_is_stale(self):
        [problem] = self.check({"a.key": "The crew"}, "a.key  only they can")
        self.assertIn("stale", problem)

    def test_a_key_listed_twice_fails(self):
        [problem] = self.check({"a.key": "Director"}, "a.key  only they can\na.key  only they can\n")
        self.assertIn("twice", problem)


if __name__ == "__main__":
    unittest.main()
