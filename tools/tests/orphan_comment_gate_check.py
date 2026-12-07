"""Tests the orphan-comment gate in gradle/orphan-comment-gate.gradle.kts (the rule is in its header): CLEAN trees pass, BAD and SHORT
trees fail naming file and line and saying to reflow to 120 columns.

Its fixture trees go through checkGametestFixtures in one Gradle run (gate_checks.py, gate_batch.py), so it needs the repo's Gradle wrapper
on JDK 25. Its name misses the test_*.py glob of the tool-tests job, which has no JDK 25; the build job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py orphan_comment
"""
import unittest

import gate_batch
from gate_batch import Case


def source(body: str) -> str:
    return f"public class CommentFixture {{\n{body}\n}}\n"


def wrapped(indent: str = "    ") -> str:
    """A `//` line of 100+ columns with no sentence end: what Spotless leaves above an orphan."""
    line = indent + "// a sentence that palantir wrapped in the middle of a long thought and left behind, so the last word went on to"
    assert 100 <= len(line) <= 120, len(line)
    return line


LONG = wrapped()
# Clean files, label: body. Each must be left alone by the gate.
CLEAN = {
    "a full comment": source("    // one line, wrapped\n    // by hand, and ends well.\n    int x = 0;"),
    "a lone TODO": source(LONG + "\n    // TODO"),
    "a lone FIXME": source(LONG + "\n    // FIXME"),
    "a lone XXX": source(LONG + "\n    // XXX"),
    "a lone HACK": source(LONG + "\n    // HACK"),
    "a lone NOTE": source(LONG + "\n    // NOTE"),
    "a numbered list item with a bracket": source(LONG + "\n    // 2)"),
    "a column of short one-word comments": source("    // north\n    // south\n    // east\n    // west"),
    "a short line above": source("    // if (x)\n    // else"),
    "just under the wrap column": source("    // " + "a" * 92 + "\n    // orphan"),
    "a marker with a colon": source(LONG + "\n    // colour-ok:"),
    "a list item dash": source(LONG + "\n    // -"),
    "a numbered list item": source(LONG + "\n    // 1."),
    "a closing brace": source(LONG + "\n    // }"),
    "after a full stop": source(LONG + ".\n    // Orphan"),
    "after a question mark": source(LONG + "?\n    // Orphan"),
    "after a colon": source(LONG + ":\n    // first"),
    "after an exclamation mark": source(LONG + "!\n    // Orphan"),
    "after a semicolon": source(LONG + ";\n    // another"),
    "another indent": source(LONG + "\n        // orphan"),
    "code above": source("    int x = 0;\n    // orphan"),
    "a blank line above": source(LONG + "\n\n    // orphan"),
    "a trailing comment above": source("    int x = 0; // a sentence left\n    // orphan"),
    "below a section rule": source("    // " + "-" * 110 + "\n    // transmissions"),
    "two words closing the comment": source(LONG + "\n    // two words"),
    # A short line of two or three words (#1872) is an orphan only mid-sentence, with a same-indent `//` line of text below it.
    "a short line that ends a sentence": source(LONG + "\n    // two words.\n    // The next sentence starts here."),
    "a short line that ends in a question mark": source(LONG + "\n    // or not?\n    // The next sentence starts here."),
    "a short line that ends in an exclamation mark": source(LONG + "\n    // or not!\n    // The next sentence starts here."),
    "a short line that ends in a semicolon": source(LONG + "\n    // or not;\n    // the next clause starts here."),
    "a TODO with no colon": source(LONG + "\n    // TODO reflow\n    // the rest of it later"),
    "a code fragment with braces": source(LONG + "\n    // {x} here\n    // is the set"),
    "a short list item": source(LONG + "\n    // - two words\n    // - another item here"),
    "a short starred list item": source(LONG + "\n    // * two words\n    // * another item here"),
    "a short numbered list item": source(LONG + "\n    // 1. two words\n    // 2. another item here"),
    "a marker comment": source(LONG + "\n    // enum-default: shared outcome\n    // because each one refuses."),
    "a TODO with words": source(LONG + "\n    // TODO: reflow\n    // the rest of it later"),
    "a URL": source(LONG + "\n    // https://example.com/a page\n    // says so too"),
    "a code fragment with an assignment": source(LONG + "\n    // x = 1\n    // is what it holds"),
    "a code fragment with a call": source(LONG + "\n    // foo(bar) here\n    // is what it calls"),
    "a code fragment with an arrow": source(LONG + "\n    // x -> y\n    // is the mapping"),
    "four words": source(LONG + "\n    // four short words here\n    // and the rest"),
    "a blank comment line below": source(LONG + "\n    // two words\n    //\n    // A new paragraph."),
    "code below": source(LONG + "\n    // two words\n    int x = 0;"),
    "another indent below": source(LONG + "\n    // two words\n        // deeper"),
    "a short line above two words": source("    // a short line\n    // two words\n    // and more"),
    "a javadoc line": source("    /** a javadoc line left\n     * orphan */\n    int x = 0;"),
    "the first line of a file": "// orphan\npublic class CommentFixture {\n}\n",
}
# label: (body, line the gate reports, the word). The class line is line 1, so the first body line is line 2.
BAD = {
    "a plain orphan": (source(LONG + "\n    // orphan"), 3, "orphan"),
    "an orphan ending in a full stop": (source(LONG + "\n    // orphan."), 3, "orphan."),
    "an orphan in brackets": (source(LONG + "\n    // (orphan)"), 3, "(orphan)"),
    "a code-like orphan": (source(LONG + "\n    // `orphan()`"), 3, "`orphan()`"),
    "after a comma": (source(wrapped().replace("left behind", "left, then") + "\n    // orphan"), 3, "orphan"),
    "after a marker line": (source(wrapped().replace("// a sentence", "// colour-ok: a sentence") + "\n    // orphan"), 3, "orphan"),
    "at a deeper indent": (source(wrapped("        ") + "\n        // orphan"), 3, "orphan"),
    "at the wrap column": (source("    // " + "a" * 93 + "\n    // orphan"), 3, "orphan"),
    "an XXX-like word": (source(LONG + "\n    // XXXX"), 3, "XXXX"),
    "a HACK-like word": (source(LONG + "\n    // HACKS"), 3, "HACKS"),
    "a NOTE-like word": (source(LONG + "\n    // NOTES"), 3, "NOTES"),
    "a list-like word": (source(LONG + "\n    // 2)x"), 3, "2)x"),
    "a non-ASCII word": (source(LONG + "\n    // caf\u00e9"), 3, "caf\u00e9"),
    "a non-ASCII initial": (source(LONG + "\n    // \u00e9clair"), 3, "\u00e9clair"),
    "a square-bracket orphan": (source(LONG + "\n    // [x]"), 3, "[x]"),
    "a brace orphan": (source(LONG + "\n    // {x}"), 3, "{x}"),
    "a later orphan": (source("    int x = 0;\n    // fine.\n" + LONG + "\n    // orphan"), 5, "orphan"),
    "a digit orphan": (source(LONG + "\n    // 2026"), 3, "2026"),
}

# Short orphans of two or three words (#1872), label: (body, line the gate reports, the words).
SHORT = {
    "a two-word orphan": (source(LONG + "\n    // two words\n    // and the sentence ends here."), 3, "two words"),
    "a three-word orphan": (source(LONG + "\n    // three short words\n    // and the sentence ends here."), 3, "three short words"),
    "a word with a colon": (source(LONG + "\n    // afresh: a\n    // long line of it."), 3, "afresh: a"),
    "a code-quoted word": (source(LONG + "\n    // the `foo`\n    // field it reads."), 3, "the `foo`"),
    "a hyphenated word with no colon": (source(LONG + "\n    // non-air blocks\n    // and the rest of it."), 3, "non-air blocks"),
    "an inline Javadoc tag": (source(LONG + "\n    // the {@link Foo}\n    // it names."), 3, "the {@link Foo}"),
    "a plural in brackets": (source(LONG + "\n    // the item(s)\n    // it holds."), 3, "the item(s)"),
    "a short orphan after a comma": (source(wrapped().replace("left behind", "left, then") + "\n    // two words\n    // end."), 3, "two words"),
}

CASES = {
    **{label: Case({"CommentFixture.java": body}, None, gate="orphan_comment") for label, (body, _, _) in SHORT.items()},
    **{label: Case({"CommentFixture.java": body}, None, gate="orphan_comment") for label, (body, _, _) in BAD.items()},
    **{f"clean/{label}": Case({"CommentFixture.java": body}, None, gate="orphan_comment") for label, body in CLEAN.items()},
}


def outcome(label: str) -> gate_batch.Result:
    return gate_batch.result(f"{__name__}/{label}")


class OrphanCommentGateTest(unittest.TestCase):
    def test_each_clean_form_passes(self):
        for label in CLEAN:
            with self.subTest(label):
                result = outcome(f"clean/{label}")
                self.assertTrue(result.ok, result.message)

    def test_an_orphan_fails_and_says_to_reflow(self):
        for label, (_, line, word) in BAD.items():
            with self.subTest(label):
                result = outcome(label)
                self.assertFalse(result.ok, f"the gate should fail the build for {label}")
                self.assertIn(f"CommentFixture.java:{line} one-word comment line '{word}' continues the comment above", result.message)
                self.assertIn("Reflow the comment to 120 columns", result.message)

    def test_a_short_orphan_fails_and_says_to_reflow(self):
        for label, (_, line, words) in SHORT.items():
            with self.subTest(label):
                result = outcome(label)
                self.assertFalse(result.ok, f"the gate should fail the build for {label}")
                self.assertIn(f"CommentFixture.java:{line} short comment line '{words}' continues the comment above", result.message)
                self.assertIn("Reflow the comment to 120 columns", result.message)
