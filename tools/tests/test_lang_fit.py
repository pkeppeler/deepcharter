"""The lang-fit list's key families cover what each screen draws (#1559).

`LangFitClientTest` measures every lang key that a family in `src/gametest/resources/lang-fit.txt` matches against the
panel that draws it. This keeps that list honest, pure Python so the CI `tool-tests` job (no JDK) runs it:

- every key a panel draws is matched by one of its globs, so a new chapter, step, Note, page, item or track is measured
  with no edit to the list. What a panel draws comes from what its screen reads: the chapter files' titles and
  directives; the Notes `Notes.java` ships (N01 to `SHIPPED`, and one per `FindKind`); the margin notes of the pages
  that carry one (each chapter's text pages, the contract's pages, and the pages `HandbookScreen` names by key), which
  the screen draws when the lang file has the key; every item model's name; every `ComponentTrack`'s name;
- every glob matches a key the panel draws, so a family cannot drift away from its screen;
- a handbook `.margin` key that no page draws, and that is no chapter's quest-map note, fails;
- every panel has a `// lang-fit: <panel>` marker in the file that draws it (`DRAW_SITES`), and no marker elsewhere;
- a `truncate-ok <panel> <key or glob>  <reason>` line names a key the panel draws, with a reason of three words or
  more that is not a stock phrase. The reason is not judged past that: read it.

- every screen class under `src/client` has a panel drawn in its file, or a `no-panel <Class>  <reason>` line.

A glob's `*` is one dot-free segment of a key, `**` any run of them, as the client test reads it.

What stays unseen, because this reads source text and not the program: a key built from parts at run time (but
HandbookScreen's `tr` takes a literal only), a key held by another file and passed in, a `Component.literal` of
English words, a row a screen outside the lists here draws from a lang key it already measured elsewhere, and a
tooltip line added by a file whose other lines are not tooltips and whose key has no tooltip-like name.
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
NOTES = Path("src/main/java/io/github/pkeppeler/deepcharter/handbook/Notes.java")
FIND_KINDS = Path("src/main/java/io/github/pkeppeler/deepcharter/ore/FindKind.java")
HANDBOOK_SCREEN = Path("src/client/java/io/github/pkeppeler/deepcharter/client/handbook/HandbookScreen.java")
CLIENT = Path("src/client/java")
# The file each panel is drawn in: its `// lang-fit:` marker sits there, at the draw site.
DRAW_SITES = {
    "contents_row": "HandbookScreen.java",
    "note_row": "HandbookScreen.java",
    "margin_note": "HandbookScreen.java",
    "quest_step": "QuestMap.java",
    "index_card": "HandbookScreen.java",
    "step_popup": "StepToast.java",
    "catalogue_name": "RecipeConsole.java",
    "upgrade_track": "UpgradeScreen.java",
    "objective_line": "ObjectiveHud.java",
    "front_matter": "HandbookScreen.java",
    "book_button": "HandbookScreen.java",
    "chapter_map": "HandbookScreen.java",
    "pencil_box": "HandbookScreen.java",
    "contract_screen": "ContractScreen.java",
    "incident_report": "IncidentReportScreen.java",
    "tooltip": ("FuelClientRegistry.java", "LooseOreTooltip.java", "OutpostClientRegistry.java",
                "UpgradeClientRegistry.java", "ScannerClientInit.java", "OreClientInit.java", "HandBreakClient.java",
                "HandbookScreen.java", "CatalogueEffects.java", "EffectsInInventoryLoadMixin.java"),
}
CONTRACT_SCREEN = CLIENT / "io/github/pkeppeler/deepcharter/client/charter/terminal/ContractScreen.java"
# A file that puts a line in a tooltip the game does not wrap.
TOOLTIP_SOURCE = re.compile(
    r"ItemTooltipCallback\.EVENT|TooltipProvider\b[^;(]*\{|setTooltipForNextFrame|appendHoverText|\bItemLore\b"
    r"|DataComponents\.LORE")
# Each such file, and whether every lang key it names whole is a tooltip line (a file that says other things too is
# covered by TOOLTIP_KEY alone). PodScreen's tooltips are wrapped by its ghostTooltip.
TOOLTIP_FILES = {
    "FuelClientRegistry.java": False, "LooseOreTooltip.java": True, "OutpostClientRegistry.java": False,
    "UpgradeClientRegistry.java": True, "ScannerClientInit.java": False, "OreClientInit.java": False,
    "HandBreakClient.java": False, "HandbookScreen.java": False, "CatalogueEffects.java": False,
    "EffectsInInventoryLoadMixin.java": False, "PodScreen.java": False, "Recording.java": False, "UnitTier.java": True,
    "PartLabel.java": True, "OreWeight.java": True, "CargoWeight.java": True,
    # A charter's name the status line cuts, no lang line.
    "ContractScreen.java": False,
}
# The files whose lines those callbacks add.
TOOLTIP_BUILDERS = ("MassTooltip.java", "OrePriceTooltip.java", "LoadTooltip.java", "PartLift.java",
                    "outpost/SpecSheet.java")
TOOLTIP_KEY = re.compile(
    r"tooltip\.deepcharter\..+|.+\.tooltip(\..+)?|effect\.deepcharter\.overburdened\..+|item\.deepcharter\.part\..+"
    r"|deepcharter\.recording\..+|deepcharter\.phonograph\.label|deepcharter\.fuel\.can\.heavy|spec\.deepcharter\..+"
    r"|deepcharter\.handbook\.quest\.item_closed(\.fix)?")
WRAPPED_TOOLTIP = re.compile(r"options\..+|deepcharter\.upgrade\.tip\..+|screen\..+")
JAVA = (Path("src/main/java"), CLIENT)
TRANSLATABLE = re.compile(r'translatable\(\s*"([a-z0-9_.]*[a-z0-9_])"')
# The lang keys a terminal screen names whole.
SCREEN_KEY = re.compile(r'"((?:[a-z_]+\.)?deepcharter\.[a-z0-9_.]*[a-z0-9_])"')
SCREEN_CLASS = re.compile(r"\bclass (\w+)(?:<[^{]*?>)?\s+extends \w*Screen\b")
NO_PANEL = "no-panel"
TRUNCATE_OK = "truncate-ok"
PENCIL_PATHS = Path("src/main/java/io/github/pkeppeler/deepcharter/handbook/PencilPaths.java")
PENCIL_PATH = re.compile(r'new PencilPath\(\s*"([a-z0-9_]+)",\s*(\d+)')
# `tr("x")` in HandbookScreen is the key deepcharter.handbook.x, as is a key it names whole.
HANDBOOK_ROW = re.compile(r'(?:\btr\(\s*|"deepcharter\.handbook\.)"?([a-z0-9_]+\.[a-z0-9_.]*[a-z0-9_])"')
# A `tr(` whose argument is no literal, so this cannot tell what it draws; the method's own declaration aside.
HIDDEN_TR = re.compile(r'\btr\((?!\s*")(?!String )')
BUTTON_KEY = re.compile(r"screen\.(?!title$).+|notes\.back|pencil\.tab")
# The handbook keys that neither front_matter nor book_button draws, as globs, with what keeps each from being cut.
HANDBOOK_ELSEWHERE = {
    "screen.title": "the screen's narrated title, never drawn",
    "chapter.label": "wraps in a heading the map or the sheets make room for",
    "chapter.deepcharter.**": "a chapter's text, which runs on to more sheets",
    "**.margin": "margin_note and chapter_map measure them",
    "controls.label": "wraps in a heading the sheets make room for",
    "contents.done": "the stamp contents_row leaves room for",
    "contents.new": "the stamp contents_row leaves room for",
    "contents.entry": "the row contents_row measures",
    "notes.entry": "the row note_row measures",
    "notes.new": "the stamp note_row leaves room for",
    "notes.label": "wraps in a heading the sheets make room for",
    "appendix.title": "wraps in a heading the sheets make room for",
    "appendix.title.part": "wraps in a heading the sheets make room for",
    "pencil.label": "wraps above the pencil rows",
    "pencil.title": "wraps above the pencil rows",
    "quest.step": "index_card keeps it clear of the page link",
    "quest.see_page": "index_card keeps it clear of the step label",
    "quest.item_closed": "a tooltip",
    "quest.item_closed.fix": "a tooltip",
}
MARKER = re.compile(r"//\s*lang-fit:\s*([a-z_]+)\s*$")
ENUM_ID = re.compile(r"^\s*[A-Z_]+\(\"([a-z_]+)\"", re.MULTILINE)
SHIPPED = re.compile(r"\bSHIPPED = (\d+);")
NAMED_MARGIN = re.compile(r'margin\(graphics, "([a-z0-9_.]+\.margin)"\)')
MAP_NOTE = re.compile(r"deepcharter\.handbook\.chapter\.[a-z0-9_]+\.[a-z0-9_]+\.margin")
STOCK_REASONS = {"on purpose", "by design", "intentional", "it is cut", "too long", "cut on purpose"}


def glob_pattern(glob: str) -> re.Pattern[str]:
    parts = re.split(r"(\*\*|\*)", glob)
    return re.compile("".join(".+" if p == "**" else "[^.]+" if p == "*" else re.escape(p) for p in parts))


def lang_lines(root: Path) -> dict[str, str]:
    lines: dict[str, str] = {}
    for path in sorted((root / LANG).glob("*.json")):
        lines |= json.loads(path.read_text(encoding="utf-8"))
    return lines


def says_nothing(reason: str) -> bool:
    return len(reason.split()) < 3 or reason.lower().rstrip(".") in STOCK_REASONS


def chapter_keys(root: Path, field: str) -> set[str]:
    """The `translate` keys of each chapter file's title (`title`) or directives (`directives`)."""
    found: set[str] = set()
    for path in sorted((root / CHAPTERS).glob("*.json")):
        chapter = json.loads(path.read_text(encoding="utf-8"))
        entries = [chapter["title"]] if field == "title" else [d["text"] for d in chapter.get("directives", [])]
        found |= {entry["translate"] for entry in entries}
    return found


def chapter_ids(root: Path) -> list[str]:
    """Each chapter's lang stem, `deepcharter.handbook.chapter.<namespace>.<path>`, from its file's name."""
    return [f"deepcharter.handbook.chapter.deepcharter.{path.stem}" for path in sorted((root / CHAPTERS).glob("*.json"))]


def margin_pages(root: Path, keys: set[str]) -> set[str]:
    """The margin notes the handbook's pages draw: a page's key with `.margin` after it, where the lang file has one."""
    pages = {key for stem in chapter_ids(root) for key in keys if re.fullmatch(re.escape(stem) + r"\.text\.\d+", key)}
    pages |= {key for key in keys if re.fullmatch(r"deepcharter\.handbook\.appendix\.page\.\d+", key)}
    named = set(NAMED_MARGIN.findall((root / HANDBOOK_SCREEN).read_text(encoding="utf-8")))
    return {page + ".margin" for page in pages if page + ".margin" in keys} | (named & keys)


def java_files(root: Path) -> list[Path]:
    return [path for base in JAVA for path in sorted((root / base).rglob("*.java"))]


def drawn(root: Path, panel: str, keys: set[str]) -> set[str] | None:
    """The keys `panel` draws, from the data its screen reads; None for a panel this test does not know."""
    if panel == "contents_row":
        return chapter_keys(root, "title")
    if panel in ("quest_step", "index_card", "step_popup"):
        return chapter_keys(root, "directives")
    if panel == "objective_line":
        return {key for key in keys if key.startswith("deepcharter.objective.")}
    if panel == "note_row":
        shipped = int(SHIPPED.search((root / NOTES).read_text(encoding="utf-8")).group(1))
        kinds = ENUM_ID.findall((root / FIND_KINDS).read_text(encoding="utf-8"))
        return ({f"deepcharter.handbook.note.n{n:02d}.title" for n in range(1, shipped + 1)}
                | {f"deepcharter.handbook.note.set_{kind}.title" for kind in kinds})
    if panel == "margin_note":
        return margin_pages(root, keys)
    if panel == "catalogue_name":
        names = set()
        for path in sorted((root / ITEMS).glob("*.json")):
            item = f"item.deepcharter.{path.stem}"
            names.add(item if item in keys else f"block.deepcharter.{path.stem}")
        return names
    if panel in ("front_matter", "book_button"):
        rows = set(HANDBOOK_ROW.findall((root / HANDBOOK_SCREEN).read_text(encoding="utf-8")))
        elsewhere = [glob_pattern(glob) for glob in HANDBOOK_ELSEWHERE]
        rows = {row for row in rows if not any(p.fullmatch(row) for p in elsewhere)}
        buttons = panel == "book_button"
        return {f"deepcharter.handbook.{row}" for row in rows if bool(BUTTON_KEY.fullmatch(row)) == buttons}
    if panel == "chapter_map":
        return chapter_keys(root, "title") | {stem + ".margin" for stem in chapter_ids(root) if stem + ".margin" in keys}
    if panel == "pencil_box":
        paths = PENCIL_PATH.findall((root / PENCIL_PATHS).read_text(encoding="utf-8"))
        return ({f"deepcharter.handbook.pencil.{name}.{end}" for name, _ in paths for end in ("hint", "place")}
                | {f"deepcharter.handbook.note.n{int(note):02d}.title" for _, note in paths})
    if panel == "tooltip":
        found = {key for key in keys if TOOLTIP_KEY.fullmatch(key) and not WRAPPED_TOOLTIP.fullmatch(key)}
        for path in java_files(root):
            if TOOLTIP_FILES.get(path.name) or path.as_posix().endswith(TOOLTIP_BUILDERS):
                found |= set(TRANSLATABLE.findall(path.read_text(encoding="utf-8")))
        return found
    if panel == "contract_screen":
        return (set(SCREEN_KEY.findall((root / CONTRACT_SCREEN).read_text(encoding="utf-8")))
                | {key for key in keys if key.startswith("deepcharter.charter.refusal.")})
    if panel == "incident_report":
        return {key for key in keys if key.startswith("screen.deepcharter.incident_report.")}
    if panel == "upgrade_track":
        return {f"deepcharter.upgrade.track.{track}" for track in ENUM_ID.findall((root / TRACKS).read_text(encoding="utf-8"))}
    return None


def screen_problems(root: Path, families: dict[str, list[str]], unpanelled: dict[str, str]) -> list[str]:
    """Each screen class has a panel drawn in its file or says why it has none."""
    found: list[str] = []
    drawn_in = {site for panel in families for site in sites(panel)}
    screens = set()
    for path in sorted((root / CLIENT).rglob("*.java")):
        for name in SCREEN_CLASS.findall(path.read_text(encoding="utf-8")):
            screens.add(name)
            if path.name not in drawn_in and name not in unpanelled:
                found.append(f"{path.relative_to(root)}: the screen {name} has no panel of {LIST}; give it one, or a"
                             f" `{NO_PANEL} {name}  <why none of its text can be cut>` line")
    for name, reason in unpanelled.items():
        if name not in screens:
            found.append(f"{LIST}: {NO_PANEL} {name} names no screen class; remove it")
        if says_nothing(reason):
            found.append(f"{LIST}: {NO_PANEL} {name}: say why none of its text can be cut, in three words or more")
    return found


def read_list(root: Path) -> tuple[dict[str, list[str]], list[tuple[str, str, str]], dict[str, str]]:
    """The families, panel to globs, the truncate-ok lines as (panel, key, reason), and the no-panel screens."""
    families: dict[str, list[str]] = {}
    truncates = []
    unpanelled: dict[str, str] = {}
    for line in (root / LIST).read_text(encoding="utf-8").splitlines():
        fields = line.split()
        if not fields or fields[0].startswith("#"):
            continue
        if fields[0] == NO_PANEL:
            unpanelled[fields[1]] = " ".join(fields[2:])
        elif fields[0] == TRUNCATE_OK:
            truncates.append((fields[1] if len(fields) > 1 else "", fields[2] if len(fields) > 2 else "", " ".join(fields[3:])))
        else:
            families.setdefault(fields[0], []).extend(fields[1:])
    return families, truncates, unpanelled


def markers(root: Path) -> dict[str, list[str]]:
    """Each `// lang-fit:` marker's panel, to the `path:line`s that carry it."""
    found: dict[str, list[str]] = {}
    for path in sorted((root / CLIENT).rglob("*.java")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            match = MARKER.search(line)
            if match:
                found.setdefault(match.group(1), []).append(f"{path.relative_to(root)}:{number}")
    return found


def sites(panel: str) -> tuple[str, ...]:
    site = DRAW_SITES.get(panel, ())
    return (site,) if isinstance(site, str) else site


def problems(root: Path) -> list[str]:
    keys = set(lang_lines(root))
    families, truncates, unpanelled = read_list(root)
    found: list[str] = screen_problems(root, families, unpanelled)
    handbook = root / HANDBOOK_SCREEN
    if handbook.exists():
        text = handbook.read_text(encoding="utf-8")
        for match in HIDDEN_TR.finditer(text):
            number = text.count("\n", 0, match.start()) + 1
            found.append(f"{HANDBOOK_SCREEN}:{number}: `tr` takes a literal, so that what it draws can be checked")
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
        for site in sites(panel):
            if not any(Path(where.split(":")[0]).name == site for where in marked.get(panel, [])):
                found.append(f"{LIST}: {panel} has no `// lang-fit: {panel}` marker at its draw site in {site}")
    for panel, where in sorted(marked.items()):
        if panel not in families:
            found.append(f"{where[0]}: `// lang-fit: {panel}` names no panel of {LIST}")
            continue
        for place in where:
            if Path(place.split(":")[0]).name not in sites(panel):
                found.append(f"{place}: `// lang-fit: {panel}` is not in {' or '.join(sites(panel))}, which draws it")
    if "tooltip" in families:
        for path in java_files(root):
            if path.name not in TOOLTIP_FILES and TOOLTIP_SOURCE.search(path.read_text(encoding="utf-8")):
                found.append(f"{path.relative_to(root)}: puts a line in a tooltip; add it to TOOLTIP_FILES and, for a"
                             " client file, DRAW_SITES")
    if "margin_note" in families:
        for key in sorted(k for k in keys if k.startswith("deepcharter.handbook.") and k.endswith(".margin")):
            if key not in margin_pages(root, keys) and not MAP_NOTE.fullmatch(key):
                found.append(f"{LANG}: {key} is a margin note no page draws; give its page a margin or remove it")
    for panel, key, reason in truncates:
        shown = drawn(root, panel, keys) if panel in families else None
        if shown is None or not any(glob_pattern(key).fullmatch(k) for k in shown):
            found.append(f"{LIST}: {TRUNCATE_OK} {panel} {key}: the panel draws no such key")
        if says_nothing(reason):
            found.append(f"{LIST}: {TRUNCATE_OK} {panel} {key}: say where the player reads it whole, in three words or more")
    return found


class RepoTest(unittest.TestCase):
    def test_the_families_cover_what_the_screens_draw(self):
        self.assertEqual([], problems(ROOT))


class FixtureTest(unittest.TestCase):
    FAMILIES = "upgrade_track  deepcharter.upgrade.track.*\ncatalogue_name item.deepcharter.* block.deepcharter.*\n"

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.lang({})
        self.write(str(TRACKS), 'enum ComponentTrack {\n    DRILL("drill", 6),\n    HULL("hull", 6);\n}\n')
        self.write(str(ITEMS / "bolt.json"), "{}")
        self.write(str(ITEMS / "ore.json"), "{}")
        self.write(str(NOTES), "class Notes {\n    private static final int SHIPPED = 2;\n}\n")
        self.write(str(FIND_KINDS), 'enum FindKind {\n    FOSSILS("fossils", 3, 2300, 5);\n}\n')
        self.write(str(CHAPTERS / "welcome.json"), json.dumps({
            "title": {"translate": "deepcharter.handbook.chapter.deepcharter.welcome.title"},
            "directives": [{"text": {"translate": "deepcharter.handbook.directive.welcome.board"}}]}))
        self.handbook()
        self.write(str(CLIENT / "upgrade/UpgradeScreen.java"), "class UpgradeScreen {\n    // lang-fit: upgrade_track\n}\n")
        self.write(str(CLIENT / "handbook/catalogue/RecipeConsole.java"), "class RecipeConsole {\n    // lang-fit: catalogue_name\n}\n")

    def tearDown(self):
        self.temp.cleanup()

    def write(self, name: str, text: str) -> None:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def handbook(self, *panels: str) -> None:
        """The handbook screen, drawing `panels` and naming the slip's margin note."""
        markers = "".join(f"    // lang-fit: {panel}\n" for panel in panels)
        self.write(str(HANDBOOK_SCREEN), "class HandbookScreen {\n" + markers
                   + '    void f() { margin(graphics, "deepcharter.handbook.slip.margin"); }\n}\n')

    def lang(self, extra: dict[str, str]) -> None:
        self.write(str(LANG / "a.json"), json.dumps({
            "deepcharter.upgrade.track.drill": "DRILL", "deepcharter.upgrade.track.hull": "HULL",
            "item.deepcharter.bolt": "Bolt", "block.deepcharter.ore": "Ore", **extra}))

    def test_families_that_cover_their_screens_pass(self):
        self.write(str(LIST), "# c\n" + self.FAMILIES)
        self.assertEqual([], problems(self.root))

    def test_a_key_the_screen_draws_outside_every_glob_fails(self):
        self.write(str(LIST), "upgrade_track  deepcharter.upgrade.track.drill\ncatalogue_name item.deepcharter.* block.deepcharter.*\n")
        self.assertEqual([f"{LIST}: upgrade_track draws deepcharter.upgrade.track.hull, which none of its globs match;"
                          " widen a glob or add one"], problems(self.root))

    def test_a_star_is_one_segment(self):
        self.write(str(LIST), "upgrade_track  deepcharter.*\ncatalogue_name item.deepcharter.* block.deepcharter.*\n")
        self.assertIn("none of its globs match", problems(self.root)[0])

    def test_a_glob_off_the_screen_fails(self):
        self.write(str(LIST), self.FAMILIES.replace("track.*", "track.* deepcharter.old.*"))
        self.assertEqual([f"{LIST}: upgrade_track deepcharter.old.* matches no key the panel draws; remove it"],
                         problems(self.root))

    def test_a_marker_outside_its_draw_file_and_a_stray_marker_fail(self):
        self.write(str(CLIENT / "upgrade/UpgradeScreen.java"), "class UpgradeScreen {\n    // lang-fit: old_panel\n}\n")
        self.write(str(CLIENT / "A.java"), "class A {\n    // lang-fit: upgrade_track\n}\n")
        self.write(str(LIST), self.FAMILIES)
        self.assertEqual([
            f"{LIST}: upgrade_track has no `// lang-fit: upgrade_track` marker at its draw site in UpgradeScreen.java",
            f"{CLIENT / 'upgrade/UpgradeScreen.java'}:2: `// lang-fit: old_panel` names no panel of {LIST}",
            f"{CLIENT / 'A.java'}:2: `// lang-fit: upgrade_track` is not in UpgradeScreen.java, which draws it"],
            problems(self.root))

    def test_a_truncate_ok_needs_a_drawn_key_and_a_reason(self):
        self.write(str(LIST), self.FAMILIES
                   + "truncate-ok upgrade_track deepcharter.upgrade.track.drill  the tooltip shows it whole\n"
                   "truncate-ok upgrade_track deepcharter.upgrade.track.hull  intentional\n"
                   "truncate-ok upgrade_track deepcharter.upgrade.track.gone  the tooltip shows it whole\n"
                   "truncate-ok upgrade_track deepcharter.upgrade.track.*  the tooltip shows it whole\n")
        self.assertEqual([
            f"{LIST}: truncate-ok upgrade_track deepcharter.upgrade.track.hull: say where the player reads it whole, in three words or more",
            f"{LIST}: truncate-ok upgrade_track deepcharter.upgrade.track.gone: the panel draws no such key"], problems(self.root))

    def test_a_new_row_on_a_handbook_page_or_a_new_button_fails(self):
        self.write(str(HANDBOOK_SCREEN), "class HandbookScreen {\n    // lang-fit: front_matter\n    // lang-fit: book_button\n"
                   '    void f() { tr("slip.note"); tr("slip.new_row"); tr("contents.entry"); }\n'
                   '    String a = "deepcharter.handbook.screen.next", b = "deepcharter.handbook.screen.more";\n'
                   '    String c = "deepcharter.handbook.screen.title";\n}\n')
        self.write(str(LIST), self.FAMILIES + "front_matter deepcharter.handbook.slip.note\n"
                   "book_button deepcharter.handbook.screen.next\n")
        self.assertEqual([
            f"{LIST}: front_matter draws deepcharter.handbook.slip.new_row, which none of its globs match; widen a glob or add one",
            f"{LIST}: book_button draws deepcharter.handbook.screen.more, which none of its globs match; widen a glob or add one"],
            problems(self.root))

    def test_a_new_chapter_and_a_new_pencil_path_fail(self):
        stem = "deepcharter.handbook.chapter.deepcharter.welcome"
        self.handbook("chapter_map", "pencil_box")
        self.lang({f"{stem}.margin": "Map note"})
        self.write(str(PENCIL_PATHS), 'class PencilPaths {\n    A = new PencilPath("old_shaft", 10, x);\n}\n')
        self.write(str(LIST), self.FAMILIES + f"chapter_map {stem}.title\n"
                   "pencil_box deepcharter.handbook.pencil.old_shaft.hint deepcharter.handbook.pencil.old_shaft.place\n")
        self.assertEqual([
            f"{LIST}: chapter_map draws {stem}.margin, which none of its globs match; widen a glob or add one",
            f"{LIST}: pencil_box draws deepcharter.handbook.note.n10.title, which none of its globs match;"
            " widen a glob or add one"], problems(self.root))

    def test_a_new_row_on_the_contract_screen_fails(self):
        self.write(str(CONTRACT_SCREEN), 'class ContractScreen {\n    // lang-fit: contract_screen\n'
                   '    String a = "screen.deepcharter.contract.found", b = "screen.deepcharter.contract.new_row";\n}\n')
        self.write(str(LIST), self.FAMILIES + "contract_screen screen.deepcharter.contract.found\n")
        self.assertEqual([f"{LIST}: contract_screen draws screen.deepcharter.contract.new_row, which none of its globs match;"
                          " widen a glob or add one"], problems(self.root))

    def test_a_new_tooltip_line_and_a_new_tooltip_source_fail(self):
        self.write(str(CLIENT / "pod/LooseOreTooltip.java"),
                   'class LooseOreTooltip {\n    // lang-fit: tooltip\n    void f() { translatable("a.new.line"); }\n}\n')
        self.write(str(CLIENT / "Extra.java"), "class Extra {\n    void f() { ItemTooltipCallback.EVENT.register(x); }\n}\n")
        self.write(str(LIST), self.FAMILIES + "tooltip tooltip.deepcharter.old\n")
        self.lang({"tooltip.deepcharter.old": "Old"})
        found = problems(self.root)
        self.assertIn(f"{LIST}: tooltip draws a.new.line, which none of its globs match; widen a glob or add one", found)
        self.assertIn(f"{CLIENT / 'Extra.java'}: puts a line in a tooltip; add it to TOOLTIP_FILES and, for a client"
                      " file, DRAW_SITES", found)

    def test_a_hidden_tr_a_new_screen_and_a_stale_no_panel_line_fail(self):
        self.handbook()
        self.write(str(HANDBOOK_SCREEN), 'class HandbookScreen {\n'
                   '    static Component tr(String key) { return null; }\n'
                   '    void f() { tr(flag ? "a.b" : "c.d"); }\n'
                   '    void g() { margin(graphics, "deepcharter.handbook.slip.margin"); }\n}\n')
        self.write(str(CLIENT / "New.java"), "public final class NewScreen extends CrtScreen {\n}\n")
        self.write(str(LIST), self.FAMILIES + "no-panel GoneScreen  it wraps every line\n")
        self.assertEqual([
            f"{CLIENT / 'New.java'}: the screen NewScreen has no panel of {LIST}; give it one, or a"
            " `no-panel NewScreen  <why none of its text can be cut>` line",
            f"{LIST}: no-panel GoneScreen names no screen class; remove it",
            f"{HANDBOOK_SCREEN}:3: `tr` takes a literal, so that what it draws can be checked"], problems(self.root))

    def test_an_unknown_panel_fails(self):
        self.write(str(LIST), self.FAMILIES + "new_panel  item.deepcharter.*\n")
        self.assertIn(f"{LIST}: new_panel is no panel this test knows", problems(self.root)[0])

    def test_contents_steps_and_notes_come_from_the_chapter_files_and_the_shipped_notes(self):
        self.handbook("contents_row", "note_row")
        self.write(str(LIST), self.FAMILIES + "contents_row deepcharter.handbook.chapter.*.*.title\n"
                   "note_row deepcharter.handbook.note.n01.title\n")
        self.assertEqual([
            f"{LIST}: note_row draws deepcharter.handbook.note.n02.title, which none of its globs match; widen a glob or add one",
            f"{LIST}: note_row draws deepcharter.handbook.note.set_fossils.title, which none of its globs match;"
            " widen a glob or add one"], problems(self.root))

    def test_margin_notes_come_from_the_pages_that_carry_them(self):
        stem = "deepcharter.handbook.chapter.deepcharter.welcome"
        self.handbook("margin_note")
        self.lang({f"{stem}.text.1": "Text", f"{stem}.text.1.margin": "Note", f"{stem}.margin": "Map note",
                   "deepcharter.handbook.slip.margin": "Slip", "deepcharter.handbook.cover.margin": "Nobody draws me"})
        self.write(str(LIST), self.FAMILIES + "margin_note deepcharter.handbook.chapter.*.*.text.*.margin\n")
        self.assertEqual([
            f"{LIST}: margin_note draws deepcharter.handbook.slip.margin, which none of its globs match; widen a glob or add one",
            f"{LANG}: deepcharter.handbook.cover.margin is a margin note no page draws; give its page a margin or remove it"],
            problems(self.root))


if __name__ == "__main__":
    unittest.main()
