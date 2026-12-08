"""The lang-fit list's key families cover what each screen draws (#1559).

`LangFitClientTest` measures every lang key that a family in `src/gametest/resources/lang-fit.txt` matches against the
panel that draws it. This keeps that list honest, pure Python so the CI `tool-tests` job (no JDK) runs it:

- every key a panel draws is matched by one of its globs, so a new chapter, step, Note, item or track is measured with
  no edit to the list: the chapter files' titles and directives, every Note (a `.text` key has its `.title`), every
  margin note but a chapter's quest-map note, every item model's name, every upgrade track's name;
- every glob matches a key the panel draws, so a family cannot drift away from its screen;
- every panel has a `// lang-fit: <panel>` marker at its draw site in `src/client/java`, and every marker names a
  panel of the list;
- a `truncate-ok <panel> <key or glob>  <reason>` line names a key the panel draws, with a reason of three words or more that is
  not a stock phrase. The reason is not judged past that: read it.

A glob's `*` is one dot-free segment of a key, `**` any run of them, as the client test reads it.
"""
import json
import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LIST = Path("src/gametest/resources/lang-fit.txt")
LANG = Path("src/lang/en_us")
CHAPTERS = Path("src/main/resources/data/deepcharter/deepcharter/handbook_chapter")
ITEMS = Path("src/main/resources/assets/deepcharter/items")
TRACKS = Path("src/main/java/io/github/pkeppeler/deepcharter/upgrade/ComponentTrack.java")
CLIENT = Path("src/client/java")
TRUNCATE_OK = "truncate-ok"
MARKER = re.compile(r"//\s*lang-fit:\s*([a-z_]+)\s*$")
TRACK = re.compile(r"^\s*[A-Z_]+\(\"([a-z_]+)\"", re.MULTILINE)
STOCK_REASONS = {"on purpose", "by design", "intentional", "it is cut", "too long", "cut on purpose"}


def glob_pattern(glob: str) -> re.Pattern[str]:
    parts = re.split(r"(\*\*|\*)", glob)
    return re.compile("".join(".+" if p == "**" else "[^.]+" if p == "*" else re.escape(p) for p in parts))


def lang_keys(root: Path) -> set[str]:
    keys: set[str] = set()
    for path in sorted((root / LANG).glob("*.json")):
        keys |= set(json.loads(path.read_text(encoding="utf-8")))
    return keys


def chapter_keys(root: Path, field: str) -> set[str]:
    """The `translate` keys of each chapter file's title (`title`) or directives (`directives`)."""
    found: set[str] = set()
    for path in sorted((root / CHAPTERS).glob("*.json")):
        chapter = json.loads(path.read_text(encoding="utf-8"))
        entries = [chapter["title"]] if field == "title" else [d["text"] for d in chapter.get("directives", [])]
        found |= {entry["translate"] for entry in entries}
    return found


def drawn(root: Path, panel: str, keys: set[str]) -> set[str] | None:
    """The keys `panel` draws, from the data its screen reads; None for a panel this test does not know."""
    if panel == "contents_row":
        return chapter_keys(root, "title")
    if panel in ("quest_step", "step_popup"):
        return chapter_keys(root, "directives")
    if panel == "note_row":
        return {k[: -len(".text")] + ".title" for k in keys if re.fullmatch(r"deepcharter\.handbook\.note\.[a-z0-9_]+\.text", k)}
    if panel == "margin_note":
        # A chapter's own note (no `.text.<n>` in it) is the quest map's, laid out beside its steps, not the column's.
        map_notes = re.compile(r"deepcharter\.handbook\.chapter\.[a-z0-9_]+\.[a-z0-9_]+\.margin")
        return {k for k in keys if k.startswith("deepcharter.handbook.") and k.endswith(".margin") and not map_notes.fullmatch(k)}
    if panel == "catalogue_name":
        names = set()
        for path in sorted((root / ITEMS).glob("*.json")):
            item = f"item.deepcharter.{path.stem}"
            names.add(item if item in keys else f"block.deepcharter.{path.stem}")
        return names
    if panel == "upgrade_track":
        return {f"deepcharter.upgrade.track.{track}" for track in TRACK.findall((root / TRACKS).read_text(encoding="utf-8"))}
    return None


def read_list(root: Path) -> tuple[dict[str, list[str]], list[tuple[str, str, str]]]:
    """The families, panel to globs, and the truncate-ok lines as (panel, key, reason)."""
    families: dict[str, list[str]] = {}
    truncates = []
    for line in (root / LIST).read_text(encoding="utf-8").splitlines():
        fields = line.split()
        if not fields or fields[0].startswith("#"):
            continue
        if fields[0] == TRUNCATE_OK:
            truncates.append((fields[1] if len(fields) > 1 else "", fields[2] if len(fields) > 2 else "", " ".join(fields[3:])))
        else:
            families.setdefault(fields[0], []).extend(fields[1:])
    return families, truncates


def markers(root: Path) -> dict[str, list[str]]:
    """Each `// lang-fit:` marker's panel, to the `path:line`s that carry it."""
    found: dict[str, list[str]] = {}
    for path in sorted((root / CLIENT).rglob("*.java")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            match = MARKER.search(line)
            if match:
                found.setdefault(match.group(1), []).append(f"{path.relative_to(root)}:{number}")
    return found


def problems(root: Path) -> list[str]:
    keys = lang_keys(root)
    families, truncates = read_list(root)
    found: list[str] = []
    for panel, globs in families.items():
        shown = drawn(root, panel, keys)
        if shown is None:
            found.append(f"{LIST}: {panel} is no panel this test knows; teach `drawn` what its screen draws")
            continue
        patterns = [glob_pattern(glob) for glob in globs]
        for key in sorted(shown):
            if not any(p.fullmatch(key) for p in patterns):
                found.append(f"{LIST}: {panel} draws {key}, which none of its globs match; widen a glob or add one")
        for glob, pattern in zip(globs, patterns):
            if not any(pattern.fullmatch(key) for key in shown):
                found.append(f"{LIST}: {panel} {glob} matches no key the panel draws; remove it")
    marked = markers(root)
    for panel in families:
        if panel not in marked:
            found.append(f"{LIST}: {panel} has no `// lang-fit: {panel}` marker at its draw site in {CLIENT}")
    for panel, where in sorted(marked.items()):
        if panel not in families:
            found.append(f"{where[0]}: `// lang-fit: {panel}` names no panel of {LIST}")
    for panel, key, reason in truncates:
        shown = drawn(root, panel, keys) if panel in families else None
        if shown is None or not any(glob_pattern(key).fullmatch(k) for k in shown):
            found.append(f"{LIST}: {TRUNCATE_OK} {panel} {key}: the panel draws no such key")
        if len(reason.split()) < 3 or reason.lower().rstrip(".") in STOCK_REASONS:
            found.append(f"{LIST}: {TRUNCATE_OK} {panel} {key}: say where the player reads it whole, in three words or more")
    return found


class RepoTest(unittest.TestCase):
    def test_the_families_cover_what_the_screens_draw(self):
        self.assertEqual([], problems(ROOT))


class FixtureTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.write(str(LANG / "a.json"), json.dumps({
            "deepcharter.upgrade.track.drill": "DRILL", "deepcharter.upgrade.track.hull": "HULL",
            "item.deepcharter.bolt": "Bolt", "block.deepcharter.ore": "Ore"}))
        self.write(str(TRACKS), 'enum ComponentTrack {\n    DRILL("drill", 6),\n    HULL("hull", 6);\n}\n')
        self.write(str(ITEMS / "bolt.json"), "{}")
        self.write(str(ITEMS / "ore.json"), "{}")
        self.write(str(CLIENT / "A.java"), "class A {\n    // lang-fit: upgrade_track\n    // lang-fit: catalogue_name\n}\n")

    def tearDown(self):
        self.temp.cleanup()

    def write(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def test_families_that_cover_their_screens_pass(self):
        self.write(str(LIST), "# c\nupgrade_track  deepcharter.upgrade.track.*\ncatalogue_name item.deepcharter.* block.deepcharter.*\n")
        self.assertEqual([], problems(self.root))

    def test_a_key_the_screen_draws_outside_every_glob_fails(self):
        self.write(str(LIST), "upgrade_track  deepcharter.upgrade.track.drill\ncatalogue_name item.deepcharter.* block.deepcharter.*\n")
        self.assertEqual([f"{LIST}: upgrade_track draws deepcharter.upgrade.track.hull, which none of its globs match;"
                          " widen a glob or add one"], problems(self.root))

    def test_a_star_is_one_segment(self):
        self.write(str(LIST), "upgrade_track  deepcharter.*\ncatalogue_name item.deepcharter.* block.deepcharter.*\n")
        self.assertIn("none of its globs match", problems(self.root)[0])

    def test_a_glob_off_the_screen_fails(self):
        self.write(str(LIST), "upgrade_track  deepcharter.upgrade.track.* deepcharter.old.*\n"
                              "catalogue_name item.deepcharter.* block.deepcharter.*\n")
        self.assertEqual([f"{LIST}: upgrade_track deepcharter.old.* matches no key the panel draws; remove it"],
                         problems(self.root))

    def test_a_panel_without_a_marker_and_a_stray_marker_fail(self):
        self.write(str(CLIENT / "A.java"), "class A {\n    // lang-fit: upgrade_track\n    // lang-fit: old_panel\n}\n")
        self.write(str(LIST), "upgrade_track  deepcharter.upgrade.track.*\ncatalogue_name item.deepcharter.* block.deepcharter.*\n")
        self.assertEqual([f"{LIST}: catalogue_name has no `// lang-fit: catalogue_name` marker at its draw site in {CLIENT}",
                          f"{CLIENT / 'A.java'}:3: `// lang-fit: old_panel` names no panel of {LIST}"], problems(self.root))

    def test_a_truncate_ok_needs_a_drawn_key_and_a_reason(self):
        self.write(str(LIST), "upgrade_track  deepcharter.upgrade.track.*\ncatalogue_name item.deepcharter.* block.deepcharter.*\n"
                              "truncate-ok upgrade_track deepcharter.upgrade.track.drill  the tooltip shows it whole\n"
                              "truncate-ok upgrade_track deepcharter.upgrade.track.hull  intentional\n"
                              "truncate-ok upgrade_track deepcharter.upgrade.track.gone  the tooltip shows it whole\n"
                              "truncate-ok upgrade_track deepcharter.upgrade.track.*  the tooltip shows it whole\n")
        self.assertEqual([
            f"{LIST}: truncate-ok upgrade_track deepcharter.upgrade.track.hull: say where the player reads it whole, in three words or more",
            f"{LIST}: truncate-ok upgrade_track deepcharter.upgrade.track.gone: the panel draws no such key"], problems(self.root))

    def test_an_unknown_panel_fails(self):
        self.write(str(LIST), "upgrade_track  deepcharter.upgrade.track.*\ncatalogue_name item.deepcharter.* block.deepcharter.*\n"
                              "tooltip  item.deepcharter.*\n")
        self.assertIn(f"{LIST}: tooltip is no panel this test knows", problems(self.root)[0])


if __name__ == "__main__":
    unittest.main()
