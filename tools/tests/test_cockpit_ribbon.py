"""Tests the Ribbon, the cockpit HUD of #247 (docs/design/cockpit-concepts-2.md): `theme/cockpit.json` and the sprites under textures/gui/sprites/cockpit/ribbon/.

The sprites and the theme file are written by tools/cockpit_ribbon.py; `--check` fails when a committed file differs from what the generator makes. The layout tests read the
theme the way the game does (a decal is put by its anchors and an offset) and hold the Ribbon to what a seated pilot needs: every gauge sits on the band that has its face, the
scanner window sits in its bezel, and nothing leaves the screen or covers another gauge or the readout plate at the least GUI the Ribbon is drawn on (320 x 240, what vanilla's GUI
scale leaves) and at the sizes players have. The Ribbon is also held to the status budget: the scanner may be big, the status may not. The Java side of the same checks, with the
real font and every GUI scale of every common window, is CockpitHudClientTest.
"""
import json
import re
import struct
import sys
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent
ROOT = TOOLS.parent
sys.path.insert(0, str(TOOLS))

import cockpit_ribbon  # noqa: E402

ASSETS = ROOT / "src/main/resources/assets/deepcharter"
SPRITES = ASSETS / "textures/gui/sprites/cockpit/ribbon"
THEME = json.loads((ASSETS / "theme/cockpit.json").read_text(encoding="utf-8"))
STYLE = cockpit_ribbon.STYLE
SLOTS = {"part_a": "PartA", "cap": "Cap"}
# The least GUI the Ribbon is drawn on, a window's default one, and sizes the GUI scales make of 1280 x 720, 1366 x 768 (odd widths too), 1920 x 1080 and 2560 x 1440.
GUI_SIZES = [(320, 240), (321, 240), (427, 240), (480, 270), (640, 360), (683, 384), (960, 540), (1280, 720), (1920, 1080)]
GAUGES = cockpit_ribbon.GAUGES
LOOK = cockpit_ribbon.ribbon()
# A line of the plain readout that is long: "CRUST 3 DOWN  HULL 40, IT TAKES 55" is 34 characters.
WIDE_ALERT = {**cockpit_ribbon.STATES["calm"], "alerts": ["x" * 34]}


def png_size(path: Path) -> tuple[int, int]:
    return struct.unpack(">II", path.read_bytes()[16:24])


def rect(prefix: str, screen: tuple[int, int]) -> tuple[int, int, int, int]:
    """The (left, top, right, bottom) of the decal or gauge area `prefix`, put as the game puts it."""
    width, height, ax, ay = THEME[prefix + "W"], THEME[prefix + "H"], THEME[prefix + "AnchorX"], THEME[prefix + "AnchorY"]
    x, y = THEME[prefix + "X"], THEME[prefix + "Y"]
    left = x if ax == 0 else (screen[0] - width) // 2 + x if ax == 1 else screen[0] - width - x
    top = y if ay == 0 else (screen[1] - height) // 2 + y if ay == 1 else screen[1] - height - y
    return left, top, left + width, top + height


def inside(inner, outer) -> bool:
    return outer[0] <= inner[0] and outer[1] <= inner[1] and inner[2] <= outer[2] and inner[3] <= outer[3]


def overlap(a, b) -> bool:
    return a[0] < b[2] and b[0] < a[2] and a[1] < b[3] and b[1] < a[3]


def plate_rect(screen: tuple[int, int], state) -> tuple[int, int, int, int]:
    """Where the readout plate is when it shows `state`, put by its anchor."""
    width, height = cockpit_ribbon.plate_size(LOOK, state)
    ax, ay, x, y = (THEME[STYLE + "Readout" + k] for k in ("AnchorX", "AnchorY", "X", "Y"))
    left = x if ax == 0 else (screen[0] - width) // 2 + x if ax == 1 else screen[0] - width - x
    top = y if ay == 0 else (screen[1] - height) // 2 + y if ay == 1 else screen[1] - height - y
    return left, top, left + width, top + height


class Theme(unittest.TestCase):
    def test_the_mod_ships_the_ribbon_and_no_camera(self):
        self.assertEqual(1, THEME["enabled"])
        self.assertEqual(0, THEME["cameraInstalled"], "no pod has the front camera until a build sells it")

    def test_the_ribbon_is_drawn_on_the_least_gui_vanilla_leaves(self):
        self.assertEqual((320, 240), (THEME["minGuiWidth"], THEME["minGuiHeight"]))

    def test_the_generator_has_nothing_to_rewrite(self):
        self.assertEqual([], cockpit_ribbon.check(), "run `tools/py tools/cockpit_ribbon.py` to rewrite the cockpit")

    def test_the_generator_never_calls_round_which_breaks_a_tie_differently_on_two_machines(self):
        source = (TOOLS / "cockpit_ribbon.py").read_text(encoding="utf-8")
        self.assertEqual([], re.findall(r"(?<![\w.])round\(", source), "#445 failed CI on Linux for a pixel that round() put elsewhere")

    def test_there_is_one_look_and_no_sprite_of_a_style_that_was_dropped(self):
        self.assertEqual({"ribbon"}, {p.name for p in SPRITES.parent.iterdir()})
        icons = {f"icon_{name}.png" for name in ("fuel", "hull", "weight", "cart", "depth", "heat")}
        self.assertEqual({"part_a.png", "cap.png", "plate.png", "plate.png.mcmeta", "tab.png", "tab.png.mcmeta"} | icons, {p.name for p in SPRITES.iterdir()})

    def test_the_plate_and_the_title_tab_are_cut_in_nine(self):
        for name in ("plate", "tab"):
            path = SPRITES / f"{name}.png"
            scaling = json.loads(path.with_name(path.name + ".mcmeta").read_text())["gui"]["scaling"]
            with self.subTest(sprite=name):
                self.assertEqual("nine_slice", scaling["type"])
                self.assertEqual((scaling["width"], scaling["height"]), png_size(path))
                border = scaling["border"]
                self.assertLess(border["left"] + border["right"], scaling["width"], "a nine-slice needs a middle")
                self.assertLess(border["top"] + border["bottom"], scaling["height"], "a nine-slice needs a middle")

    def test_each_icon_is_as_wide_as_the_theme_says_and_as_tall_as_the_capitals(self):
        for name in cockpit_ribbon.ICONS:
            with self.subTest(icon=name):
                self.assertEqual((THEME["iconWidth"], THEME["titleTextHeight"]), png_size(SPRITES / f"icon_{name}.png"))

    def test_every_decal_has_a_sprite_of_its_size(self):
        for slot, camel in SLOTS.items():
            with self.subTest(sprite=slot):
                self.assertEqual((THEME[STYLE + camel + "W"], THEME[STYLE + camel + "H"]), png_size(SPRITES / f"{slot}.png"))

    def test_the_scanner_window_holds_tiers_one_to_three(self):
        self.assertEqual((cockpit_ribbon.SCANNER_W, cockpit_ribbon.SCANNER_H), (THEME[STYLE + "ScannerW"], THEME[STYLE + "ScannerH"]))

    def test_the_ribbon_has_every_gauge_and_its_lamps_of_whole_pixels(self):
        for gauge in GAUGES:
            self.assertGreater(THEME[STYLE + gauge.capitalize() + "W"], 0, "the pilot must be able to read every gauge")
        lamps = THEME[STYLE + "LampsW"]
        self.assertEqual(0, (lamps - (cockpit_ribbon.LAMPS - 1) * THEME["lampGap"]) % cockpit_ribbon.LAMPS, "lamps are whole pixels")
        self.assertGreaterEqual((lamps - (cockpit_ribbon.LAMPS - 1) * THEME["lampGap"]) // cockpit_ribbon.LAMPS, 3)

    def test_every_bar_is_cut_in_whole_pixel_segments(self):
        for gauge in GAUGES:
            prefix = STYLE + gauge.capitalize()
            length = THEME[prefix + "H"] if THEME[prefix + "Kind"] == cockpit_ribbon.KIND["up"] else THEME[prefix + "W"]
            with self.subTest(gauge=gauge):
                self.assertEqual(0, length % THEME[prefix + "Segments"], "a segment is a whole number of pixels, or the steps are uneven")

    def test_the_decal_centred_on_the_screen_has_the_parity_that_keeps_its_gauges_on_it(self):
        # A gauge centred with its band is (screen - gauge) // 2 + x, the band (screen - band) // 2: the two differ by a pixel on an odd screen unless both are even.
        for prefix in [STYLE + camel for camel in SLOTS.values()] + [STYLE + g.capitalize() for g in GAUGES] + [STYLE + "Lamps", STYLE + "Scanner"]:
            for axis, size in (("AnchorX", "W"), ("AnchorY", "H")):
                if THEME[prefix + axis] == 1:
                    self.assertEqual(0, THEME[prefix + size] % 2, prefix)


class Layout(unittest.TestCase):
    def places(self):
        return [STYLE + camel for camel in SLOTS.values()] + [STYLE + g.capitalize() for g in GAUGES] + [STYLE + "Lamps", STYLE + "Scanner"]

    def test_each_gauge_and_the_lamps_sit_on_the_band(self):
        for screen in GUI_SIZES:
            for piece in [g.capitalize() for g in GAUGES] + ["Lamps"]:
                with self.subTest(screen=screen, piece=piece):
                    self.assertTrue(inside(rect(STYLE + piece, screen), rect(STYLE + "PartA", screen)))

    def test_the_band_is_centred_so_the_altimeter_in_its_recess_is_at_the_middle(self):
        for screen in GUI_SIZES:
            with self.subTest(screen=screen):
                self.assertEqual((screen[0] - THEME[STYLE + "PartAW"]) // 2, rect(STYLE + "PartA", screen)[0])

    def test_the_scanner_window_sits_in_its_bezel(self):
        for screen in GUI_SIZES:
            with self.subTest(screen=screen):
                self.assertTrue(inside(rect(STYLE + "Scanner", screen), rect(STYLE + "Cap", screen)))

    def test_everything_the_ribbon_places_is_on_the_screen(self):
        for screen in GUI_SIZES:
            for prefix in self.places():
                with self.subTest(screen=screen, piece=prefix):
                    self.assertTrue(inside(rect(prefix, screen), (0, 0, screen[0], screen[1])))

    def test_no_two_gauges_or_lamps_overlap(self):
        for screen in GUI_SIZES:
            areas = {g: rect(STYLE + g.capitalize(), screen) for g in GAUGES + ("lamps",)}
            for a in areas:
                for b in areas:
                    if a < b:
                        with self.subTest(screen=screen, pair=(a, b)):
                            self.assertFalse(overlap(areas[a], areas[b]))

    def test_the_band_and_the_bezel_do_not_cover_each_other(self):
        for screen in GUI_SIZES:
            with self.subTest(screen=screen):
                self.assertFalse(overlap(rect(STYLE + "PartA", screen), rect(STYLE + "Cap", screen)))

    def test_the_readout_plate_stays_clear_of_the_band_and_the_bezel_in_every_state_and_with_a_long_warning(self):
        states = list(cockpit_ribbon.STATES.values()) + [WIDE_ALERT]
        for screen in GUI_SIZES:
            for state in states:
                plate = plate_rect(screen, state)
                with self.subTest(screen=screen, alerts=state["alerts"]):
                    self.assertTrue(inside(plate, (0, 0, screen[0], screen[1])))
                    for prefix in (STYLE + "Cap", STYLE + "PartA"):
                        self.assertFalse(overlap(plate, rect(prefix, screen)), prefix)


class Load(unittest.TestCase):
    def test_the_climb_limit_is_marked_on_a_segment_boundary_inside_the_load_bar(self):
        limit, segments = THEME[STYLE + "CargoLimit"], THEME[STYLE + "CargoSegments"]
        self.assertTrue(0 < limit < segments, "the bar shows a share of load past the limit")
        self.assertEqual(0, limit * THEME[STYLE + "CargoW"] % segments, "the mark sits in the gap between two segments")



class Titles(unittest.TestCase):
    """Each gauge's title (#1436): a tab in the game's font with the gauge's icon, centred under its bar and riding the band's lower edge."""

    def boxes(self, screen):
        return {g: cockpit_ribbon.title_box(LOOK, g, screen) for g in GAUGES}

    def test_every_gauge_has_a_title_and_the_titles_are_the_lang_files(self):
        lang = json.loads((ROOT / "src/lang/en_us/pod.json").read_text(encoding="utf-8"))
        self.assertEqual(set(GAUGES), set(cockpit_ribbon.TITLES))
        for gauge, title in cockpit_ribbon.TITLES.items():
            with self.subTest(gauge=gauge):
                self.assertEqual(lang["hud.deepcharter.cockpit." + cockpit_ribbon.TITLE_KEYS[gauge]], title)

    def test_the_fuel_tab_names_the_burning_fuel_in_a_short_name_that_fits_the_tab_the_word_fuel_has(self):
        # #1438: at the least GUI the FUEL and HULL tabs are 2 px apart, so no short name may be wider than the word FUEL, as the tool measures a title.
        lang = json.loads((ROOT / "src/lang/en_us/fuel.json").read_text(encoding="utf-8"))
        names = {key: text for key, text in lang.items() if key.startswith("deepcharter.fuel.short.")}
        self.assertEqual(
            {"pump", "mix", "minecraft.coal", "minecraft.charcoal", "deepcharter.biofuel"},
            {key.removeprefix("deepcharter.fuel.short.") for key in names},
        )
        self.assertEqual(sorted(names.values()), sorted(cockpit_ribbon.FUEL_SHORT_NAMES))
        word = cockpit_ribbon.title_width(cockpit_ribbon.TITLES["fuel"])
        for key, text in names.items():
            with self.subTest(key=key):
                self.assertLessEqual(cockpit_ribbon.title_width(text), word, "the tab holds no more than the word FUEL did")
                self.assertEqual(text, text.upper(), "the tabs are in capitals")
        widest = max(cockpit_ribbon.title_width(t) for t in [*names.values(), cockpit_ribbon.TITLES["fuel"]])
        chrome = 2 * (cockpit_ribbon.title_tab().border[0] + THEME["titleGap"])
        title_row = THEME["iconWidth"] + THEME["iconGap"] + widest
        value_row = cockpit_ribbon.digits_width(cockpit_ribbon.VALUE_TEMPLATES["fuel"])
        self.assertEqual(chrome + max(title_row, value_row), cockpit_ribbon.tab_size("fuel")[0], "the FUEL tab is sized for the widest title it shows")

    def test_each_title_is_centred_under_its_bar_and_rides_the_bands_lower_edge_clear_of_the_bar(self):
        for screen in GUI_SIZES:
            band = rect(STYLE + "PartA", screen)
            for gauge, title in self.boxes(screen).items():
                bar = rect(STYLE + gauge.capitalize(), screen)
                with self.subTest(screen=screen, gauge=gauge):
                    self.assertLessEqual(abs((title[0] + title[2]) - (bar[0] + bar[2])), 1, "centred under its bar")
                    self.assertGreater(title[1], bar[3], "clear of the bar and its lit lower edge")
                    self.assertLess(title[1], band[3], "rides the band's lower edge")
                    self.assertGreater(title[3], band[3], "hangs below the band")
                    self.assertLessEqual(title[1] + THEME["titleTextHeight"], title[3], "holds the capitals")

    def test_no_two_titles_touch_and_none_takes_the_room_under_the_altimeter_recess(self):
        for screen in GUI_SIZES:
            band = rect(STYLE + "PartA", screen)
            middle = (band[0] + band[2]) // 2
            recess = (middle - cockpit_ribbon.RECESS_W // 2, band[1], middle + cockpit_ribbon.RECESS_W // 2, screen[1])
            boxes = self.boxes(screen)
            for a in GAUGES:
                with self.subTest(screen=screen, gauge=a):
                    self.assertFalse(overlap(boxes[a], recess), "the room under the altimeter's recess is the altimeter's (#1432)")
                for b in GAUGES:
                    if a < b:
                        grown = (boxes[a][0] - 1, boxes[a][1], boxes[a][2] + 1, boxes[a][3])
                        self.assertFalse(overlap(grown, boxes[b]), (a, b))

    def test_titles_are_on_screen_and_clear_of_the_plate_and_the_scanner_window(self):
        # On a narrow GUI the bezel hangs under the band's right half, so the titles there ride the joint of the two, over steel, short of the window's black gasket.
        for screen in GUI_SIZES:
            window = rect(STYLE + "Scanner", screen)
            for gauge, title in self.boxes(screen).items():
                with self.subTest(screen=screen, gauge=gauge):
                    self.assertTrue(inside(title, (0, 0) + screen))
                    self.assertFalse(overlap(title, (window[0] - 1, window[1] - 1, window[2] + 1, window[3] + 1)), "the window and its black gasket")
                    for state in list(cockpit_ribbon.STATES.values()) + [WIDE_ALERT]:
                        self.assertFalse(overlap(title, plate_rect(screen, state)))

    def test_the_tally_is_only_the_bay_count_after_the_cart(self):
        # Each gauge shows its own value (#1625), so the tally keeps only what no gauge shows: the ore in the bay over its slots, not the LOAD gauge's weight,
        # so it carries the cart and the LOAD gauge the weight. The account's money is not on the plate (#1710, #1762).
        rows = cockpit_ribbon.plate_rows(cockpit_ribbon.STATES["calm"])
        self.assertEqual([[("0/7", THEME["cargoColor"], "cart")]], rows)
        icons = cockpit_ribbon.GAUGE_ICONS
        self.assertEqual("weight", icons["cargo"])
        self.assertNotIn("cart", icons.values())
        self.assertTrue(all(icon is None for row in cockpit_ribbon.plate_rows(cockpit_ribbon.STATES["burning"])[1:] for _, _, icon in row))


class Values(unittest.TestCase):
    """Each gauge's value (#1625): current over capacity with its unit, or a share, in the pixel digits on a row of its tab under the title."""

    def test_every_value_and_template_is_drawn_in_glyphs_the_sheet_has(self):
        for gauge, template in cockpit_ribbon.VALUE_TEMPLATES.items():
            for state in cockpit_ribbon.STATES.values():
                value = state["values"][gauge]
                with self.subTest(gauge=gauge, value=value):
                    self.assertLessEqual(cockpit_ribbon.digits_width(value), cockpit_ribbon.digits_width(template), "the tab is sized for the widest value")
        cockpit_ribbon.digits_width(cockpit_ribbon.SINK_TEMPLATE)

    def test_the_templates_are_the_clients(self):
        # CockpitHud.Meter and SINK_WIDEST hold the same templates the client sizes its tabs by; a change to one side alone would leave the model's
        # band laid out for tabs of another width.
        java = (ROOT / "src/client/java/io/github/pkeppeler/deepcharter/client/pod/CockpitHud.java").read_text(encoding="utf-8")
        meters = dict(re.findall(r'^\s+[A-Z]+\(Part\.[A-Z]+, "(\w+)",[^;\n]*"([^"]+)"\)[,;]$', java, re.M))
        keys = {key: gauge for gauge, key in cockpit_ribbon.TITLE_KEYS.items()}
        self.assertEqual(cockpit_ribbon.VALUE_TEMPLATES, {keys[title]: template for title, template in meters.items()})
        sink = re.search(r'SINK_WIDEST = "([^"]+)";', java)
        self.assertIsNotNone(sink)
        self.assertEqual(cockpit_ribbon.SINK_TEMPLATE, sink.group(1))

    def test_each_tab_holds_its_title_row_and_its_value_row(self):
        chrome = 2 * (cockpit_ribbon.title_tab().border[0] + THEME["titleGap"])
        self.assertEqual(THEME["titleGap"] + cockpit_ribbon.DIGIT_H, cockpit_ribbon.VALUE_ROW, "the value row is a title gap and the digits, as the client draws it")
        for gauge in GAUGES:
            width, height = cockpit_ribbon.tab_size(gauge)
            with self.subTest(gauge=gauge):
                self.assertGreaterEqual(width - chrome, cockpit_ribbon.digits_width(cockpit_ribbon.VALUE_TEMPLATES[gauge]))
                self.assertEqual(chrome + THEME["titleTextHeight"] + cockpit_ribbon.VALUE_ROW, height)

    def test_the_sink_tab_holds_its_value_under_its_title_and_bar(self):
        inset = cockpit_ribbon.title_tab().border[0] + THEME["titleGap"]
        _, _, width, height = cockpit_ribbon.sink_box(LOOK)
        self.assertGreaterEqual(width - 2 * inset, cockpit_ribbon.digits_width(cockpit_ribbon.SINK_TEMPLATE))
        self.assertEqual(max(THEME["titleTextHeight"], THEME["sinkBarH"]) + cockpit_ribbon.VALUE_ROW + 2 * inset, height)


# The game font's digits and capitals, the 5 x 7 of each glyph's cell, transcribed from assets/minecraft/textures/font/ascii.png in the 26.3 client jar (the
# tool-tests job has no Gradle cache to read it from).
_FONT_TEXT = """
0 .###. #...# #..## #.#.# ##..# #...# .###.
1 ..#.. .##.. ..#.. ..#.. ..#.. ..#.. #####
2 .###. #...# ....# ..##. .#... #...# #####
3 .###. #...# ....# ..##. ....# #...# .###.
4 ...## ..#.# .#..# #...# ##### ....# ....#
5 ##### #.... ####. ....# ....# #...# .###.
6 ..##. .#... #.... ####. #...# #...# .###.
7 ##### #...# ....# ...#. ..#.. ..#.. ..#..
8 .###. #...# #...# .###. #...# #...# .###.
9 .###. #...# #...# .#### ....# ...#. .##..
A .###. #...# ##### #...# #...# #...# #...#
B ####. #...# ####. #...# #...# #...# ####.
C .###. #...# #.... #.... #.... #...# .###.
D ####. #...# #...# #...# #...# #...# ####.
E ##### #.... ###.. #.... #.... #.... #####
F ##### #.... ###.. #.... #.... #.... #....
G .#### #.... #..## #...# #...# #...# .###.
H #...# #...# ##### #...# #...# #...# #...#
I ###.. .#... .#... .#... .#... .#... ###..
J ....# ....# ....# ....# ....# #...# .###.
K #...# #..#. ###.. #..#. #...# #...# #...#
L #.... #.... #.... #.... #.... #.... #####
M #...# ##.## #.#.# #...# #...# #...# #...#
N #...# ##..# #.#.# #..## #...# #...# #...#
O .###. #...# #...# #...# #...# #...# .###.
P ####. #...# ####. #.... #.... #.... #....
Q .###. #...# #...# #...# #...# #..#. .##.#
R ####. #...# ####. #...# #...# #...# #...#
S .#### #.... .###. ....# ....# #...# .###.
T ##### ..#.. ..#.. ..#.. ..#.. ..#.. ..#..
U #...# #...# #...# #...# #...# #...# .###.
V #...# #...# #...# #...# .#.#. .#.#. ..#..
W #...# #...# #...# #...# #.#.# ##.## #...#
X #...# .#.#. ..#.. .#.#. #...# #...# #...#
Y #...# .#.#. ..#.. ..#.. ..#.. ..#.. ..#..
Z ##### ....# ...#. ..#.. .#... #.... #####
"""
FONT = {line[0]: tuple(line[2:].split(" ")) for line in _FONT_TEXT.strip().splitlines()}
# Two shapes read apart at 5 x 7 when they differ in at least a quarter of the 35 pixels. The hollow shield of #1436, 6 from "Q" and 8 from "D", read as "0".
MIN_PIXELS_APART = 9


def pixels_apart(a, b) -> int:
    return sum(p != q for row_a, row_b in zip(a, b) for p, q in zip(row_a, row_b))


class IconsAreNotGlyphs(unittest.TestCase):
    """An icon is drawn inline with text in the text's colour (the tally), so it must not read as a glyph of the game's font, nor as another icon."""

    def test_no_icon_reads_as_a_digit_or_a_capital(self):
        for name, rows in cockpit_ribbon.ICONS.items():
            for glyph, glyph_rows in FONT.items():
                with self.subTest(icon=name, glyph=glyph):
                    self.assertGreaterEqual(pixels_apart(rows, glyph_rows), MIN_PIXELS_APART)

    def test_no_two_icons_read_as_each_other(self):
        for a, rows_a in cockpit_ribbon.ICONS.items():
            for b, rows_b in cockpit_ribbon.ICONS.items():
                if a < b:
                    with self.subTest(a=a, b=b):
                        self.assertGreaterEqual(pixels_apart(rows_a, rows_b), MIN_PIXELS_APART)

    def test_no_icon_is_a_comb(self):
        # Three strokes side by side read as the strokes of a letter however far the pixels are: the fire's three tongues on its bed read as "W" ("WHEAT").
        for name, rows in cockpit_ribbon.ICONS.items():
            for line in (*rows, *("".join(column) for column in zip(*rows))):
                with self.subTest(icon=name, line=line):
                    self.assertLess(len(re.findall("#+", line)), 3)

    def test_no_icon_has_a_hole_taller_than_a_pixel(self):
        # A closed outline at the font's height reads as "0", "O" or "D" at any width, and is far from every glyph by pixels: the hollow hull shield read
        # "087/100" and the thermometer's hollow tube "0HEAT". A one-pixel hole (the hull's boss) reads as a mark on a solid shape.
        for name, rows in cockpit_ribbon.ICONS.items():
            with self.subTest(icon=name):
                self.assertLessEqual(tallest_hole(rows), 1)

    def test_the_hole_check_catches_the_outlines_that_read_as_zero_and_passes_a_boss(self):
        hollow_shield = ("#####", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#..")
        hollow_tube = (".#...", "#.#..", "#.#..", "#.#..", "###..", "###..", ".#...")
        bossed_shield = ("#####", "#####", "##.##", "#####", ".###.", ".###.", "..#..")
        self.assertEqual((tallest_hole(hollow_shield), tallest_hole(hollow_tube), tallest_hole(bossed_shield)), (5, 3, 1))


def tallest_hole(rows) -> int:
    """The most rows any unlit 4-connected region spans that does not touch the cell's edge."""
    h, w = len(rows), len(rows[0])
    seen, tallest = set(), 0
    for y0 in range(h):
        for x0 in range(w):
            if rows[y0][x0] != "." or (x0, y0) in seen:
                continue
            region, stack = [], [(x0, y0)]
            seen.add((x0, y0))
            while stack:
                x, y = stack.pop()
                region.append((x, y))
                for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
                    if 0 <= nx < w and 0 <= ny < h and rows[ny][nx] == "." and (nx, ny) not in seen:
                        seen.add((nx, ny))
                        stack.append((nx, ny))
            if all(0 < x < w - 1 and 0 < y < h - 1 for x, y in region):
                tallest = max(tallest, len({y for _, y in region}))
    return tallest


class Digits(unittest.TestCase):
    """The altimeter's pixel digits (#1539): the sheet and the theme's glyph sizes agree, and the longest reading is small and fits its recess in the band."""

    SHEET = ASSETS / "textures/gui/cockpit/digits.png"

    def test_the_sheet_is_as_big_as_the_theme_says(self):
        wide, narrow = cockpit_ribbon.WIDE_GLYPHS, cockpit_ribbon.NARROW_GLYPHS
        self.assertEqual((len(wide) * THEME["digitsW"] + len(narrow) * THEME["digitsNarrowW"], THEME["digitsH"]), png_size(self.SHEET))

    def test_every_glyph_of_the_sheet_has_a_bitmap_of_its_size_with_something_lit(self):
        for glyph in cockpit_ribbon.WIDE_GLYPHS + cockpit_ribbon.NARROW_GLYPHS:
            rows = cockpit_ribbon.GLYPHS[glyph]
            width = THEME["digitsW"] if glyph in cockpit_ribbon.WIDE_GLYPHS else THEME["digitsNarrowW"]
            with self.subTest(glyph=glyph):
                self.assertEqual(THEME["digitsH"], len(rows))
                self.assertEqual({width}, {len(row) for row in rows})
                self.assertTrue(any("#" in row for row in rows))

    def test_the_glyphs_of_the_reading_are_all_in_the_sheet(self):
        lang = json.loads((ROOT / "src/lang/en_us/breach.json").read_text(encoding="utf-8"))
        for char in "-12,345" + lang["deepcharter.breach.altimeter"].replace("%s", ""):
            with self.subTest(char=char):
                self.assertTrue(char == " " or char in cockpit_ribbon.GLYPHS, "the client refuses a character with no glyph")

    def test_the_recess_holds_the_longest_reading_and_a_pixel_each_side_and_the_glyphs_sit_in_its_height(self):
        self.assertEqual(31, cockpit_ribbon.LONGEST_READING_W, "-12,345 m: 7 wide glyphs, 2 narrow ones and 8 gaps")
        self.assertEqual(40, cockpit_ribbon.RECESS_W, "kept at the feet-era width so the gauges round it do not move (#1604)")
        self.assertGreaterEqual(cockpit_ribbon.RECESS_W - cockpit_ribbon.LONGEST_READING_W, 2, "a pixel each side at least")
        self.assertEqual(cockpit_ribbon.RECESS_Y + 1, THEME[STYLE + "AltimeterY"])
        self.assertEqual(cockpit_ribbon.RECESS_Y + cockpit_ribbon.RECESS_H - 1, THEME[STYLE + "AltimeterY"] + THEME["digitsH"])

    def test_a_character_with_no_glyph_is_refused_as_the_client_does(self):
        with self.assertRaises(ValueError):
            cockpit_ribbon.digits_width("12 ft")

    def test_the_digits_are_smaller_than_the_font_they_replace(self):
        self.assertLess(THEME["digitsH"], THEME["titleTextHeight"], "the font's capitals are 7 pixels tall")


class Coverage(unittest.TestCase):
    def test_the_status_is_under_the_budget_and_smaller_than_the_scanner(self):
        screen = cockpit_ribbon.SCREEN_W * cockpit_ribbon.SCREEN_H
        status, scanner = cockpit_ribbon.coverage(LOOK)
        self.assertLessEqual(status / screen, cockpit_ribbon.STATUS_BUDGET, "the scanner may be big, the status may not")
        self.assertLess(status, scanner, "the scanner is the one big piece")


if __name__ == "__main__":
    unittest.main()
