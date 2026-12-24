"""Tests tools/lang_repeat_gate.py (#2374) on temporary git repos: only a test that repeats words src/lang no longer has fails."""
import contextlib
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import lang_repeat_gate as gate  # noqa: E402
from git_env import clean_env  # noqa: E402

LANG = "src/lang/en_us/pod.json"
TEST = "src/gametest/java/io/x/test/TipTest.java"
KEY = "deepcharter.pod.tip"
OLD = "Stow the load in your pod to walk freely"
NEW = "Put the load in your pod to walk at full speed"


def java(body: str) -> str:
    return f"class TipTest {{\n    void t() {{\n        {body}\n    }}\n}}\n"


class LangRepeatGateTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.repo = Path(tmp.name)
        self.env = clean_env(self.repo)
        self.git("init", "-q", "-b", "main")
        self.git("config", "user.email", "t@example.invalid")
        self.git("config", "user.name", "t")

    def git(self, *args):
        return subprocess.run(["git", *args], cwd=self.repo, env=self.env, check=True, capture_output=True, text=True).stdout

    def write(self, files: dict[str, str]):
        for name, text in files.items():
            path = self.repo / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)

    def commit(self, files: dict[str, str]):
        self.write(files)
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "change")

    def run_gate(self, old: str | dict, new: str | dict, body: str, *args: str) -> tuple[int, str]:
        """The gate on a branch that changes the lang file from `old` to `new` and whose test holds `body`."""
        old = {KEY: old} if isinstance(old, str) else old
        new = {KEY: new} if isinstance(new, str) else new
        self.commit({LANG: json.dumps(old), TEST: java(body)})
        self.git("checkout", "-q", "-b", "topic")
        self.commit({LANG: json.dumps(new)})
        return self.call("--base", "main", *args)

    def call(self, *args: str) -> tuple[int, str]:
        out = io.StringIO()
        before = Path.cwd()
        saved = dict(os.environ)
        os.chdir(self.repo)
        os.environ.clear()
        os.environ.update(self.env)
        try:
            with contextlib.redirect_stderr(out):
                return gate.main(list(args)), out.getvalue()
        finally:
            os.chdir(before)
            os.environ.clear()
            os.environ.update(saved)

    def test_a_repeated_old_line_fails_and_names_the_file_line_key_and_fix(self):
        code, output = self.run_gate(OLD, NEW, f'expect("{OLD}");', "--head", "HEAD")
        self.assertEqual(1, code, output)
        self.assertIn(f"{TEST}:3: ", output)
        self.assertIn(f'read the line with Component.translatable("{KEY}") or write its new words', output)

    def test_a_test_that_reads_the_key_passes(self):
        self.assertEqual((0, ""), self.run_gate(OLD, NEW, f'expect(Component.translatable("{KEY}").getString());'))

    def test_a_test_that_repeats_the_new_words_passes(self):
        self.assertEqual((0, ""), self.run_gate(OLD, NEW, f'expect("{NEW}");'))

    def test_a_line_wrapped_over_two_literals_is_one_and_is_named_at_its_first_line(self):
        code, output = self.run_gate(OLD, NEW, 'expect("Tip: Stow the load in "\n                // the rest\n                + "your pod to walk freely");')
        self.assertEqual(1, code, output)
        self.assertIn(f"{TEST}:3: ", output)

    def test_the_line_named_is_the_one_where_the_words_start(self):
        code, output = self.run_gate(OLD, NEW, f'expect("A first sentence. "\n                + "{OLD}");')
        self.assertEqual(1, code, output)
        self.assertIn(f"{TEST}:4: ", output)

    def test_every_cheap_way_of_joining_is_read_as_one(self):
        for body in (
            'f("Stow the load in your pod " + ("to walk freely"));',
            'f(("Stow the load in your pod ") + "to walk freely");',
            'f(("Stow the load " + "in your pod ") + "to walk freely");',
            'f("Stow the load in your pod ".concat("to walk freely"));',
            'f("Stow the load in your pod".concat(" to " + "walk freely"));',
            "f(\"Stow the load in your pod\" + ' ' + \"to walk freely\");",
        ):
            with self.subTest(body):
                found = gate.repeats([(TEST, java(body))], {KEY: [OLD]})
                self.assertEqual([KEY], [r.key for r in found])
                self.assertNotIn(None, found[0].raws)

    def test_a_format_string_that_writes_a_percent_twice_is_read(self):
        code, output = self.run_gate("You walk 50%% slower than usual", "Half speed", 'f("You walk 50%% slower than usual".formatted());')
        self.assertEqual(1, code, output)

    def test_a_missing_merge_base_says_what_to_run(self):
        self.commit({LANG: json.dumps({KEY: OLD}), TEST: java("")})
        self.git("checkout", "-q", "--orphan", "other")
        self.git("commit", "-q", "-m", "unrelated")
        with self.assertRaises(SystemExit) as raised:
            self.call("--base", "main", "--head", "HEAD")
        self.assertIn("run `git fetch origin main`", str(raised.exception))

    def test_literals_that_are_not_joined_are_not_read_as_one(self):
        self.assertEqual([["a"], ["b"]], [[p.text for p in run] for run in gate.literals('f(g("a") + "b");')])
        self.assertEqual([["a"], ["b"]], [[p.text for p in run] for run in gate.literals('x.concat("a").and("b");')])
        self.assertEqual((0, ""), self.run_gate(OLD, NEW, 'expect("Stow the load in ", "your pod to walk freely");'))
        self.assertEqual(
            [["a", "b"], ["c"], ["d"]],
            [[p.text for p in run] for run in gate.literals('f("a" + "b", "c" + x + "d");')],
        )

    def test_the_words_are_split_at_the_placeholders(self):
        code, output = self.run_gate(
            "Mass %1$s aboard, walking %2$s%% slower than usual", "Load %1$s, %2$s%% slower",
            'expect("Mass " + mass + " aboard, walking " + percent + "% slower than usual");',
        )
        self.assertEqual(1, code, output)
        self.assertIn('repeats "% slower than usual"', output)

    def test_a_part_under_fifteen_letters_is_not_looked_for(self):
        self.assertEqual((0, ""), self.run_gate("Stow the load %s", "Carry it %s", 'expect("Stow the load ");'))

    def test_a_part_another_value_still_has_is_not_looked_for(self):
        other = {"deepcharter.pod.other": f"{OLD}."}
        self.assertEqual((0, ""), self.run_gate({KEY: OLD, **other}, {KEY: NEW, **other}, f'expect("{OLD}");'))

    def test_a_removed_key_fails_the_test_that_repeats_it(self):
        code, output = self.run_gate(OLD, {}, f'expect("{OLD}");')
        self.assertEqual(1, code, output)

    def test_a_key_moved_to_another_fragment_did_not_change(self):
        self.commit({LANG: json.dumps({KEY: OLD}), TEST: java(f'expect("{OLD}");')})
        self.git("checkout", "-q", "-b", "topic")
        self.commit({LANG: "{}", "src/lang/en_us/ore.json": json.dumps({KEY: OLD})})
        self.assertEqual((0, ""), self.call("--base", "main", "--head", "HEAD"))

    def test_escapes_and_text_blocks_are_read_as_they_run(self):
        value = 'The clerk says "no pay" \u2014 come back tomorrow'
        for body in (r'expect("The clerk says \"no pay\" \u2014 come back tomorrow");', f'expect("""\n                {value}""");'):
            with self.subTest(body):
                self.assertEqual([KEY], [r.key for r in gate.repeats([(TEST, java(body))], {KEY: [value]})])

    def test_a_comment_or_a_quote_character_is_no_literal(self):
        for body in (f'// "{OLD}"', f'/* "{OLD}" */', f"char q = '\"'; // {OLD}"):
            with self.subTest(body):
                self.assertEqual([], gate.repeats([(TEST, java(body))], {KEY: [OLD]}))

    def test_without_a_head_the_working_tree_is_read(self):
        self.commit({LANG: json.dumps({KEY: OLD}), TEST: java("")})
        self.write({LANG: json.dumps({KEY: NEW}), "src/gametest/java/io/x/test/NewTest.java": java(f'expect("{OLD}");')})
        code, output = self.call("--base", "main")
        self.assertEqual(1, code, output)
        self.assertIn("NewTest.java:3: ", output)
        self.assertEqual((0, ""), self.call("--base", "main", "--head", "HEAD"), "with a head, commits only")

    def test_main_moving_on_is_not_the_branchs_change(self):
        self.commit({LANG: json.dumps({KEY: NEW}), TEST: java(f'expect("{OLD}");')})
        self.git("checkout", "-q", "-b", "topic")
        self.commit({"docs/a.md": "x"})
        self.git("checkout", "-q", "main")
        self.commit({LANG: json.dumps({KEY: OLD})})
        self.git("checkout", "-q", "topic")
        self.assertEqual((0, ""), self.call("--base", "main", "--head", "HEAD"))


if __name__ == "__main__":
    unittest.main()
