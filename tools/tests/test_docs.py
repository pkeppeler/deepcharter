"""Docs gate: no docs/**/*.md file repeats a heading under the same parent, no rule under .claude/ is written twice, no
list item there says a clause twice, no markdown link points at a file that is gone, and every version the README and
docs/PLAYING.md quote matches the build.

A heading is a duplicate when the same text appears at the same level with the same chain of ancestor headings, so a repeated
sub-heading such as "Knobs" under two different sections is fine, and a section pasted twice (the corruption this guards against)
is not. Headings inside fenced code blocks do not count.
"""
import collections
import difflib
import itertools
import os
import re
import tempfile
import unittest
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def generated_docs():
    """The markdown files the merge tools generate (tools/lib/generated-paths.sh), by repo-relative path. The landing
    regenerates them after CI has run, so no check here may fail on their content (#1567)."""
    text = (ROOT / "tools" / "lib" / "generated-paths.sh").read_text(encoding="utf-8")
    listed = re.search(r"^GENERATED_PATHS=\((.*)\)$", text, re.MULTILINE)
    assert listed, "tools/lib/generated-paths.sh has no GENERATED_PATHS list"
    return {name for name in listed.group(1).split() if name.endswith(".md")}


HEADING = re.compile(r"^(#{1,6})[ \t]+(.+?)[ \t]*#*[ \t]*$")
FENCE = re.compile(r"^[ \t]{0,3}(```|~~~)")


def duplicates(text):
    """(line, first_line, heading) for each heading that repeats an earlier one under the same parent chain."""
    seen = {}
    stack = []  # (level, text) of the open ancestors
    found = []
    fence = None
    for number, line in enumerate(text.splitlines(), 1):
        fenced = FENCE.match(line)
        if fenced:
            fence = None if fence == fenced.group(1) else fence or fenced.group(1)
            continue
        match = None if fence else HEADING.match(line)
        if not match:
            continue
        level, title = len(match.group(1)), match.group(2)
        while stack and stack[-1][0] >= level:
            stack.pop()
        key = (tuple(t for _, t in stack), level, title)
        if key in seen:
            found.append((number, seen[key], title))
        else:
            seen[key] = number
        stack.append((level, title))
    return found


# The target of [text](target) and ![alt](target); a "title" after a space is not part of it.
LINK = re.compile(r"\]\(([^)\s]+)")
INLINE_CODE = re.compile(r"`[^`\n]*`")
# Never committed (XGen's assets, never committed), so absent in CI and in a fresh checkout; docs may still point at them.
IGNORED_DIRS = ("original_flash_game", "private")
EXTERNAL = re.compile(r"^(?:[a-zA-Z][a-zA-Z0-9+.-]*:|#)")


def link_targets(text):
    """(line, target) for each markdown link outside code fences and inline code."""
    found = []
    fence = None
    for number, line in enumerate(text.splitlines(), 1):
        fenced = FENCE.match(line)
        if fenced:
            fence = None if fence == fenced.group(1) else fence or fenced.group(1)
            continue
        if fence:
            continue
        for match in LINK.finditer(INLINE_CODE.sub("", line)):
            found.append((number, match.group(1)))
    return found


def dangling(path, root):
    """(line, target) for each relative link in the markdown file `path` whose file does not exist.

    Skips URLs with a scheme (http, https, mailto), pure #anchors and the IGNORED_DIRS (never committed).
    Targets resolve against the linking file; a #fragment or ?query is dropped; a leading / is the repo root.
    """
    missing = []
    for line, target in link_targets(path.read_text(encoding="utf-8")):
        if EXTERNAL.match(target):
            continue
        file_part = re.split(r"[#?]", target, maxsplit=1)[0]
        if not file_part:
            continue
        base = root if file_part.startswith("/") else path.parent
        resolved = Path(os.path.normpath(base / file_part.lstrip("/")))
        inside = resolved.relative_to(root).parts if resolved.is_relative_to(root) else ()
        if inside[:1] and inside[0] in IGNORED_DIRS:
            continue
        if not resolved.exists():
            missing.append((line, target))
    return missing


def tracked_markdown():
    """README.md, docs/**/*.md (ADRs included: none cites a moved file today) and .claude/**/*.md."""
    paths = [ROOT / "README.md"]
    paths += sorted((ROOT / "docs").rglob("*.md"))
    paths += sorted((ROOT / ".claude").rglob("*.md"))
    generated = generated_docs()
    return [p for p in paths if "worktrees" not in p.relative_to(ROOT).parts and p.relative_to(ROOT).as_posix() not in generated]


class DocLinks(unittest.TestCase):
    def test_no_markdown_link_points_at_a_missing_file(self):
        problems = [
            f"{path.relative_to(ROOT)}:{line}: {target}" for path in tracked_markdown() for line, target in dangling(path, ROOT)
        ]
        self.assertEqual([], problems, "links to files that do not exist (a renamed or deleted file?)")

    def test_a_dangling_link_is_caught(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "docs").mkdir()
            (root / "gradle").mkdir()
            (root / "gradle" / "here.kts").write_text("")
            page = root / "docs" / "page.md"
            page.write_text(
                "[ok](../gradle/here.kts#L3) [gone](../gradle/gone.gradle) [abs](/gradle/gone.kts)\n"
                "[web](https://example.com/x) [mail](mailto:a@b.c) [top](#top) [ign](../original_flash_game/R.md)\n"
                "`[code](nope.md)`\n```\n[fenced](nope.md)\n```\n"
            )
            self.assertEqual([(1, "../gradle/gone.gradle"), (1, "/gradle/gone.kts")], dangling(page, root))


# What a doc may quote, and where the build sets it: gradle/libs.versions.toml, the Java release in build.gradle.kts,
# and the Sodium and Lithium jars in tools/package-friends-build.sh. A line with an HTML comment
# "<!-- version-ok: reason -->" may mention another version (Java 17 mods, Minecraft 1.21 worlds).
NUMBER = r"(\d+(?:\.\d+)+)"
TOML = "gradle/libs.versions.toml"
FRIENDS = "tools/package-friends-build.sh"
QUOTED_VERSIONS = (
    ("Fabric Loader", re.compile(rf"Fabric Loader {NUMBER}"), "fabricLoader", TOML),
    ("Fabric API", re.compile(r"Fabric API (\d+(?:\.\d+)+(?:\+[\w.]+)?)"), "fabricApi", TOML),
    ("Minecraft", re.compile(rf"Minecraft {NUMBER}"), "minecraft", TOML),
    ("Java", re.compile(r"\b(?:Java|JDK) (\d+)\b"), "javaRelease", "build.gradle.kts"),
    ("Sodium", re.compile(rf"Sodium {NUMBER}"), "sodium", FRIENDS),
    ("Lithium", re.compile(rf"Lithium {NUMBER}"), "lithium", FRIENDS),
)
VERSION_OK = re.compile(r"<!--\s*version-ok:\s*\S")
VERSION_DOCS = ("README.md", "docs/PLAYING.md")
CURRENT_FIXTURE = {
    "fabricLoader": "0.19.5",
    "fabricApi": "0.164.0+26.3",
    "minecraft": "26.3",
    "javaRelease": "25",
    "sodium": "0.9.2",
    "lithium": "0.26.2",
}


def build_versions(root):
    """The versions the build sets: the [versions] table of libs.versions.toml, javaRelease, sodium and lithium."""
    found = dict(re.findall(r'^(\w+)\s*=\s*"([^"]*)"', (root / "gradle/libs.versions.toml").read_text(), re.M))
    release = re.search(r"options\.release\s*=\s*(\d+)", (root / "build.gradle.kts").read_text())
    found["javaRelease"] = release.group(1) if release else ""
    script = (root / "tools/package-friends-build.sh").read_text()
    for mod in ("sodium", "lithium"):
        jar = re.search(rf"{mod}-fabric-{NUMBER}\+mc", script)
        found[mod] = jar.group(1) if jar else ""
    return found


def stale_versions(text, name, current):
    """One message for each version `text` quotes that the build does not set.

    A Fabric API quote may leave off the "+<minecraft>" suffix, so 0.164.0 matches 0.164.0+26.3. A line with
    "<!-- version-ok: reason -->" is skipped.
    """
    problems = []
    for number, line in enumerate(text.splitlines(), 1):
        if VERSION_OK.search(line):
            continue
        prose = INLINE_CODE.sub("", line)
        for label, pattern, key, where in QUOTED_VERSIONS:
            for match in pattern.finditer(prose):
                want = current[key]
                if match.group(1) not in (want, want.split("+")[0]):
                    problems.append(
                        f"{name}:{number}: stale '{match.group(0)}', the build has {label} {want} ({where});"
                        " if the line means another version on purpose, add <!-- version-ok: reason -->"
                    )
    return problems


class DocVersions(unittest.TestCase):
    def test_the_versions_the_docs_quote_are_the_builds(self):
        current = build_versions(ROOT)
        problems = []
        for name in VERSION_DOCS:
            problems += stale_versions((ROOT / name).read_text(encoding="utf-8"), name, current)
        self.assertEqual([], problems, "a doc quotes a version the build no longer uses")

    def test_a_line_marked_version_ok_may_name_another_version(self):
        text = "Java 17 mods and Minecraft 1.21 worlds. <!-- version-ok: players' old mods -->\n"
        self.assertEqual([], stale_versions(text, "d.md", CURRENT_FIXTURE))
        self.assertEqual(2, len(stale_versions(text.split(" <!--")[0], "d.md", CURRENT_FIXTURE)))

    def test_a_stale_version_fails_and_names_the_right_one(self):
        text = "Fabric Loader 0.19.4, Fabric API 0.162.0, Minecraft 26.2, Java 21, Sodium 0.9.1, Lithium 0.2.\n"
        hint = "; if the line means another version on purpose, add <!-- version-ok: reason -->"
        self.assertEqual(
            [
                f"d.md:1: stale 'Fabric Loader 0.19.4', the build has Fabric Loader 0.19.5 ({TOML}){hint}",
                f"d.md:1: stale 'Fabric API 0.162.0', the build has Fabric API 0.164.0+26.3 ({TOML}){hint}",
                f"d.md:1: stale 'Minecraft 26.2', the build has Minecraft 26.3 ({TOML}){hint}",
                f"d.md:1: stale 'Java 21', the build has Java 25 (build.gradle.kts){hint}",
                f"d.md:1: stale 'Sodium 0.9.1', the build has Sodium 0.9.2 ({FRIENDS}){hint}",
                f"d.md:1: stale 'Lithium 0.2', the build has Lithium 0.26.2 ({FRIENDS}){hint}",
            ],
            stale_versions(text, "d.md", CURRENT_FIXTURE),
        )

    def test_a_fabric_api_quote_with_the_wrong_suffix_is_stale(self):
        hint = "; if the line means another version on purpose, add <!-- version-ok: reason -->"
        self.assertEqual(
            [f"d.md:1: stale 'Fabric API 0.164.0+wrong', the build has Fabric API 0.164.0+26.3 ({TOML}){hint}"],
            stale_versions("Fabric API 0.164.0+wrong\n", "d.md", CURRENT_FIXTURE),
        )

    def test_current_versions_pass(self):
        text = (
            "Fabric Loader 0.19.5, Fabric API 0.164.0 or Fabric API 0.164.0+26.3, Minecraft 26.3, JDK 25,"
            " Sodium 0.9.2, Lithium 0.26.2.\nMinecraft Java Edition\n"
        )
        self.assertEqual([], stale_versions(text, "d.md", CURRENT_FIXTURE))

    def test_the_build_files_still_say_where_the_versions_are(self):
        current = build_versions(ROOT)
        for key in CURRENT_FIXTURE:
            self.assertTrue(current.get(key), f"{key} not found in the build files; the docs gate cannot read it")


# A list item under .claude/ is a rule, and two copies of a rule drift apart (#2632). The ratio is difflib's over words, so
# wrapping, punctuation and case do not count; over characters the real tree takes minutes. One word changed in an item of
# four words or more gives 0.75 or more. The closest pair of different rules on main gave 0.67 (the two `diff-stills`
# compare lines, in SKILL.md and evidence.md of the conventions skill) on 2026-12-27.
SAME_RULE_RATIO = 0.7
SHORTEST_RULE = 60
# On a line of the item itself. Both items of a pair need it, so that a third copy still fails.
SAME_RULE_OK = re.compile(r"<!--\s*same-rule-ok:\s*(?!-->)\S")
LIST_ITEM = re.compile(r"^[ \t]*(?:[-*+]|\d+[.)])[ \t]+(.*)")
ITEM_FENCE = re.compile(r"^[ \t]*((?:[-*+]|\d+[.)])[ \t]+)?(`{3,}|~{3,})(.*)")


@dataclass(eq=False)  # an item equals only itself
class Item:
    indent: int
    line: int
    ancestors: tuple["Item", ...]  # the items it is nested under, outermost first
    own: list[str] = field(default_factory=list)  # its first line and wrapped lines
    whole: list[str] = field(default_factory=list)  # own, plus everything nested under it


def outside_fences(text):
    """([(number, line)] outside code fences, the line number of a fence that is never closed, or None).

    As in CommonMark, a fence is closed by its own mark, at least as long, with nothing after it, and a line of
    backticks with another backtick further on is inline code. A fence may open after a list marker, and a line with
    one closes none.
    """
    lines = []
    mark, opened = "", None
    for number, line in enumerate(text.splitlines(), 1):
        fenced = ITEM_FENCE.match(line)
        marker, ticks, rest = fenced.groups() if fenced else (None, "", "")
        if opened:
            if not marker and ticks.startswith(mark) and not rest.strip():
                opened = None
        elif ticks and not (ticks.startswith("`") and "`" in rest):
            mark, opened = ticks, number
        else:
            lines.append((number, line))
    return lines, opened


def left_open(files):
    """The "name:line" of each code fence in `files`, {name: markdown}, that is never closed and so hides what follows."""
    return [f"{name}:{opened}" for name, text in files.items() if (opened := outside_fences(text)[1])]


def list_items(text):
    """Each list item outside code blocks, with its wrapped lines and nested text."""
    found = []
    open_items = []
    blank = False
    for number, line in outside_fences(text)[0]:
        if not line.strip():
            blank = True
            continue
        indent = len(line) - len(line.lstrip())
        marker = LIST_ITEM.match(line)
        after_blank, blank = blank, False
        # An unindented line straight after an item, with no blank between, still belongs to it (a lazy continuation).
        if marker or after_blank or line.startswith(("#", "|", ">")):
            while open_items and indent <= open_items[-1].indent:
                open_items.pop()
        if marker and (open_items or indent < 4):  # indented four or more outside a list is a code block
            item = Item(indent, number, tuple(open_items))
            open_items.append(item)
            found.append(item)
        if open_items:
            body = marker.group(1) if marker else line.strip()
            open_items[-1].own.append(body)
            for item in open_items:
                item.whole.append(body)
    return found


def plain(lines):
    """The text as a reader sees it: no link targets, bold or comments, and one space between words."""
    text = re.sub(r"<!--.*?-->", "", " ".join(lines))
    text = re.sub(r"\]\([^)]*\)", "]", text).replace("**", "").replace("__", "")
    return " ".join(text.split())


def rules_written_twice(files):
    """((name, line, text), (name, line, text)) for each near-identical pair of list items in `files`, {name: markdown}.

    An item is compared as a whole and by its own lines, so that a copy of an item that has nested items is found too.
    """
    forms = []  # (words, text, name, item, exempt)
    for name, source in files.items():
        for item in list_items(source):
            exempt = bool(SAME_RULE_OK.search(" ".join(item.own)))
            for text in {plain(item.whole), plain(item.own)}:
                if len(text) >= SHORTEST_RULE:
                    forms.append((re.findall(r"\w+", text.lower()), text, name, item, exempt))
    # Shortest first: ratio is at most 2 * shorter / (both), so once one longer item is too long, all the rest are.
    forms.sort(key=lambda form: (len(form[0]), form[2], form[3].line, form[1]))
    found = {}
    matcher = difflib.SequenceMatcher(None, autojunk=False)
    for index, (words, text, name, item, exempt) in enumerate(forms):
        matcher.set_seq2(words)
        for other_words, other_text, other_name, other, other_exempt in itertools.islice(forms, index + 1, None):
            if 2 * len(words) <= SAME_RULE_RATIO * (len(words) + len(other_words)):
                break
            if item is other or item in other.ancestors or other in item.ancestors or (exempt and other_exempt):
                continue
            matcher.set_seq1(other_words)
            if matcher.quick_ratio() > SAME_RULE_RATIO and matcher.ratio() > SAME_RULE_RATIO:
                first, second = sorted([(name, item.line, text), (other_name, other.line, other_text)])
                found.setdefault((first[:2], second[:2]), (first, second))
    return [found[key] for key in sorted(found)]


def same_rule_message(pairs):
    return "\n".join(
        f"{a}:{i} and {b}:{j} say nearly the same thing; keep one, reword the one that "
        f"means something else, or end both with <!-- same-rule-ok: reason -->\n"
        f"    {a}:{i}: {first[:100]}\n    {b}:{j}: {second[:100]}"
        for (a, i, first), (b, j, second) in pairs
    )


# A sentence, a clause or a bracketed aside.
CLAUSE_END = re.compile(r"[.;:](?:\s+|$)|[()]")


def said_twice(files):
    """(name, line, clause) for each clause of SHORTEST_RULE characters or more that one list item of `files` holds twice.

    Capitals do not count. Each different code span counts as a short number of its own: an item may honestly name a long
    command twice, and the same words about two different commands are two clauses.
    """
    found = []
    for name, source in files.items():
        for item in list_items(source):
            spans = {}
            prose = INLINE_CODE.sub(lambda span: f"`{spans.setdefault(span.group(), len(spans))}`", plain(item.own)).lower()
            clauses = collections.Counter(clause.strip() for clause in CLAUSE_END.split(prose))
            found += [(name, item.line, clause) for clause, n in clauses.items() if n > 1 and len(clause) >= SHORTEST_RULE]
    return found


def claude_markdown():
    files = {
        path.relative_to(ROOT).as_posix(): path.read_text(encoding="utf-8")
        for path in tracked_markdown()
        if path.is_relative_to(ROOT / ".claude")
    }
    assert len(files) > 5, "the .claude markdown files were not found"
    return files


RULE = "A terminal action that spends does everything that can throw or refuse before the spend."
CHANGED = RULE.replace("throw", "fail")


class RulesWrittenOnce(unittest.TestCase):
    def places(self, **files):
        return [(a[:2], b[:2]) for a, b in rules_written_twice(files)]

    def test_no_rule_under_claude_is_written_twice(self):
        pairs = rules_written_twice(claude_markdown())
        self.assertFalse(pairs, "\n" + same_rule_message(pairs))

    def test_no_list_item_under_claude_says_a_clause_twice(self):
        found = said_twice(claude_markdown())
        self.assertEqual([], found, "one list item says the same clause twice; say it once")

    def test_a_clause_repeated_inside_one_item_is_caught_whatever_its_capitals(self):
        clause = "only for an assertion that is meant to run after a `wait` on a constant"
        item = f"# A\n- {clause.capitalize()}. Mark it `x` ({clause}), and no more.\n"
        self.assertEqual([("a", 2, clause.replace("wait", "0"))], said_twice({"a": item}))

    def test_a_long_code_span_named_twice_is_not_a_repeat(self):
        command = "`tools/gametest.sh --reverse 'a_very_long_filter_of_one_test_class*' --and-more`"
        self.assertEqual([], said_twice({"a": f"- Run ({command}), then ({command}) again.\n"}))

    def test_the_same_words_about_two_different_code_spans_are_not_a_repeat(self):
        words = "fails a line that names a thing the list beside it does not hold"
        self.assertEqual([], said_twice({"a": f"- `a_gate.py` {words}; `b_gate.py` {words}.\n"}))

    def test_a_clause_in_two_items_or_a_short_one_twice_is_not_a_repeat(self):
        self.assertEqual([], said_twice({"a": f"- {RULE}\n- {RULE}\n- Load it. Load it.\n"}))

    def test_no_code_fence_under_claude_is_left_open(self):
        self.assertEqual([], left_open(claude_markdown()), "a code fence is never closed: no rule after it is compared")

    def test_one_word_changed_is_caught_in_one_file_and_across_two(self):
        self.assertEqual([(("a", 1), ("a", 3))], self.places(a=f"- {RULE}\n- Short.\n- {CHANGED}\n"))
        self.assertEqual([(("a", 1), ("b", 3))], self.places(a=f"- {RULE}\n", b=f"# B\n\n1. {CHANGED}\n"))

    def test_the_message_names_both_places_and_both_texts(self):
        message = same_rule_message(rules_written_twice({"a.md": f"- {RULE}\n", "b.md": f"- {CHANGED}\n"}))
        for part in ("a.md:1", "b.md:1", "can throw or refuse", "can fail or refuse"):
            self.assertIn(part, message)

    def test_wrapping_bold_and_link_targets_hide_nothing(self):
        one = "- **Never gate** cleanup on an entity query, as [the rules](m2-rules.md) say of loaded chunks.\n"
        two = "- Never gate cleanup on an\n  entity query, as [the rules](../x/other.md#y) say\nof loaded chunks.\n"
        self.assertEqual([(("a", 1), ("a", 2))], self.places(a=one + two))

    def test_nested_text_counts_and_a_parent_is_not_compared_with_its_child(self):
        nested = f"- What the hangar terminal owes a crew when its sale cannot go through, by case:\n  - {RULE}\n"
        self.assertEqual([], self.places(a=nested))
        self.assertEqual([(("a", 2), ("b", 1))], self.places(a=nested, b=f"- {CHANGED}\n"))

    def test_a_copy_of_an_item_that_has_nested_items_is_caught(self):
        parent = f"- {RULE}\n  - The exception is a refund, which the hangar pays after the tug has been returned to it.\n"
        self.assertEqual([(("a", 1), ("b", 1))], self.places(a=parent, b=f"- {CHANGED}\n"))

    def test_short_items_code_blocks_and_a_shared_form_pass(self):
        short = "- Load `x` when writing code.\n"
        fenced = f"```\n- {RULE}\n```\n  ~~~\n- {RULE}\n  ~~~\n\n    - {RULE}\n"
        form = (
            "- Load `designing-mechanics` when a hazard, gap or friction could be turned into gameplay.\n"
            "- Load `player-experience` when reviewing the player-visible changes of a gameplay pull request.\n"
        )
        self.assertEqual([], self.places(a=short + short + f"- {RULE}\n\n" + fenced, b=form))

    def test_a_fence_closes_only_on_its_own_mark_with_nothing_after_it(self):
        pair = f"- {RULE}\n- {CHANGED}\n"
        for before in ("````\n```\n````\n", "```code``` is inline.\n"):
            self.assertEqual(1, len(self.places(a=before + pair)), before)
        for inside in (f"```\n```java\n{pair}```\n", f"~~~\n```\n{pair}~~~\n"):
            self.assertEqual([], self.places(a=inside), inside)
        fenced_item = "- ```\n  code\n  ```\n"
        self.assertEqual(1, len(self.places(a=fenced_item + pair)))
        self.assertEqual([], self.places(a=f"```\n- ```\n{pair}```\n"))

    def test_an_unclosed_fence_is_named_with_the_line_that_opened_it(self):
        self.assertEqual(["a:2"], left_open({"a": f"# A\n```\n- {RULE}\n", "b": "```\nx\n```\n"}))
        self.assertEqual([], left_open({"a": "- ```\n  code\n  ```\n", "b": "```\n1. ```\n```\n"}))

    def test_an_exemption_needs_a_reason_on_both_items(self):
        marked = f"- {RULE} <!-- same-rule-ok: each prompt is read alone -->\n"
        self.assertEqual([], self.places(a=marked, b=marked))
        self.assertEqual(1, len(self.places(a=marked, b=f"- {RULE}\n")))
        self.assertEqual(1, len(self.places(a=f"- {RULE} <!-- same-rule-ok: -->\n", b=marked)))


class DocHeadings(unittest.TestCase):
    def test_no_doc_repeats_a_heading_under_the_same_parent(self):
        problems = []
        generated = generated_docs()
        for path in sorted((ROOT / "docs").rglob("*.md")):
            if path.relative_to(ROOT).as_posix() in generated:
                continue
            for line, first, title in duplicates(path.read_text(encoding="utf-8")):
                problems.append(f"{path.relative_to(ROOT)}: '{title}' at line {line} repeats line {first}")
        self.assertEqual([], problems, "duplicate headings (a section pasted twice?)")

    def test_the_generated_roadmap_is_not_judged(self):
        self.assertIn("docs/ROADMAP.md", generated_docs())
        self.assertNotIn(ROOT / "docs" / "ROADMAP.md", tracked_markdown())

    def test_a_repeated_section_is_caught(self):
        text = "# T\n\n## A\n\n### Knobs\n\n## B\n\n### Knobs\n\n## A\n\n### Knobs\n"
        self.assertEqual([(11, 3, "A"), (13, 5, "Knobs")], duplicates(text))

    def test_the_same_subheading_under_different_parents_is_not_a_duplicate(self):
        self.assertEqual([], duplicates("# T\n## A\n### Knobs\n## B\n### Knobs\n"))

    def test_headings_in_code_fences_do_not_count(self):
        self.assertEqual([], duplicates("# T\n## A\n```\n## A\n```\n"))


if __name__ == "__main__":
    unittest.main()
