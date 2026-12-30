#!/usr/bin/env python3
"""Writes the Ribbon, the cockpit HUD of #247 (docs/design/cockpit-concepts-2.md, the user's pick of 2026-10-11): its GUI sprites and `theme/cockpit.json`.

The Ribbon is one slim band along the top edge with a bar for each gauge, the altimeter's recess at its middle and the warning lamps at its end, the bezel of the scanner
hung from its right end, and a plate for the text readout under that. The sprites are under textures/gui/sprites/cockpit/ribbon/ in src/main/resources/assets/deepcharter/. A
resource pack restyles the Ribbon key by key, or turns it off with `enabled` 0 (ADR 0032, docs/design/skins.md).

    tools/py tools/cockpit_ribbon.py              write the sprites and the theme file
    tools/py tools/cockpit_ribbon.py --check      list the files that differ from what the generator makes (what the test runs)
    tools/py tools/cockpit_ribbon.py --preview D  write a mock of the Ribbon in each state on a 427 x 240 screen into directory D
    tools/py tools/cockpit_ribbon.py --coverage   print the share of a 427 x 240 screen the Ribbon covers, and vanilla's hotbar beside it

Standard library only. A sprite is the same bytes on every run: the only randomness is `random.Random` with a fixed seed, and every coordinate is a whole number, never
`round`, which breaks a tie to the even number on one machine and the other way on another.
"""
import argparse
import json
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pngio  # noqa: E402
from terminal_art import Img, mix, nine_slice, rgb, shade  # noqa: E402
from terminal_concepts import H, Sprite, big, mcmeta_for, screw  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/deepcharter"
SPRITES = ASSETS / "textures/gui/sprites/cockpit"
THEME = ASSETS / "theme/cockpit.json"
STYLE = "ribbon"

# The screen the preview is drawn on: an 854 x 480 window at GUI scale 2. The Ribbon needs a GUI of at least MIN_GUI_W x MIN_GUI_H, which is the least vanilla's own GUI scale
# leaves (it never picks a scale that makes the GUI smaller than 320 x 240), so a player's GUI Scale never makes the Ribbon fall back to the plain HUD.
SCREEN_W, SCREEN_H = 427, 240
MIN_GUI_W, MIN_GUI_H = 320, 240

# What the scanner needs: a tier 1 slice is 49 x 41 cells, tier 2 73 x 61, tier 3 97 x 81 and tier 4 145 x 121, so a window of 98 x 82 holds tiers 1 to 3 whole
# (tier 1 at 2 pixels a cell, the others at 1) and not tier 4.
SCANNER_W, SCANNER_H = 98, 82
TITLE_H = 12
BEZEL_RADIUS = 3
BEZEL_W, MARGIN = 112, 7
# The scanner may be big; the status may not (docs/design/cockpit-concepts-2.md): the most of a 427 x 240 screen that the status housings and the plate of a compact look take.
STATUS_BUDGET = 0.09

GAUGES = ("fuel", "hull", "depth", "heat", "cargo")
LAMPS = 5
# The cargo slot's gauge reads the pod's load (#1449): the climb limit is marked after this many of its segments, so each segment under the mark is a tenth of
# the climb limit and the three past it show how far over the pod is, to 130%.
LOAD_LIMIT_SEGMENT = 10
# Each gauge's title (#1436): its lang key under hud.deepcharter.cockpit., and the title the lang file gives it, which the game draws in its own font (the terminal
# font's 6 pixels read as "I NAD" at GUI scale 1) after the gauge's icon, on a tab centred under the bar and riding the band's lower edge.
TITLE_KEYS = {"fuel": "fuel", "hull": "hull", "cargo": "load", "depth": "depth", "heat": "heat"}
_LANG = json.loads((ROOT / "src/lang/en_us/pod.json").read_text(encoding="utf-8"))
TITLES = {gauge: _LANG["hud.deepcharter.cockpit." + key] for gauge, key in TITLE_KEYS.items()}
# The FUEL tab names the burning fuel (#1438) in place of the word, so its tab is sized for the widest title it shows: the word and each short name in the lang file.
_FUEL_LANG = json.loads((ROOT / "src/lang/en_us/fuel.json").read_text(encoding="utf-8"))
FUEL_SHORT_NAMES = [text for key, text in _FUEL_LANG.items() if key.startswith("deepcharter.fuel.short.")]
# The altimeter's recess at the band's middle. The room under it is the altimeter's (#1432 hangs the sink rate there), so no title takes it. It holds the longest reading,
# "-12,345 m", drawn in the pixel digits (#1539) and centred. It was sized for the feet reading "-12,345 ft." (37 wide and a pixel each side, made even: 40) and kept at 40
# when depth went to metres (#1604), so the gauges round it stay where they are; the metres reading (31) sits in it with room to spare.
RECESS_H, RECESS_Y = 7, 2
# The altimeter's digits (#1539): a sheet of white glyphs the game tints, drawn at the HUD's pixel scale so they never smooth-scale. WIDE_GLYPHS are DIGIT_W wide and
# come first in the sheet, then NARROW_GLYPHS, DIGIT_NARROW_W wide; a space is blank and as wide as a narrow glyph, so it takes no room in the sheet. The client reads the
# same sizes from the theme (digitsW, digitsH, digitsGap, digitsNarrowW) and the glyph order from PixelDigits.
DIGIT_W, DIGIT_H, DIGIT_GAP, DIGIT_NARROW_W = 3, 5, 1, 1
LONGEST_READING = "-12,345 m"
WIDE_GLYPHS = "0123456789-m/LHP%s"
NARROW_GLYPHS = ",."
DIGITS_SHEET = ASSETS / "textures/gui/cockpit/digits.png"
GLYPHS = {
    "0": ("###", "#.#", "#.#", "#.#", "###"),
    "1": (".#.", "##.", ".#.", ".#.", "###"),
    "2": ("###", "..#", "###", "#..", "###"),
    "3": ("###", "..#", "###", "..#", "###"),
    "4": ("#.#", "#.#", "###", "..#", "..#"),
    "5": ("###", "#..", "###", "..#", "###"),
    "6": ("###", "#..", "###", "#.#", "###"),
    "7": ("###", "..#", ".#.", ".#.", ".#."),
    "8": ("###", "#.#", "###", "#.#", "###"),
    "9": ("###", "#.#", "###", "..#", "###"),
    "-": ("...", "...", "###", "...", "..."),
    "m": ("...", "#.#", "###", "#.#", "#.#"),
    # The units of the gauges' values (#1625): litres, hull points, a share and metres a second.
    "/": ("..#", "..#", ".#.", "#..", "#.."),
    "L": ("#..", "#..", "#..", "#..", "###"),
    "H": ("#.#", "#.#", "###", "#.#", "#.#"),
    "P": ("##.", "#.#", "##.", "#..", "#.."),
    "%": ("#.#", "..#", ".#.", "#..", "#.#"),
    "s": ("...", ".##", ".#.", "..#", "##."),
    ",": (".", ".", ".", "#", "#"),
    ".": (".", ".", ".", ".", "#"),
}
# Each gauge's value (#1625), in the pixel digits on a row of its tab under the title: current over capacity with the unit, or a share. Its tab is sized for
# the widest value it can show, VALUE_TEMPLATES: every wide glyph is as wide as a digit, so a template only counts glyphs. The client holds the same
# templates (CockpitHud.Meter); CockpitTitlesClientTest checks the top tier of every part fits. Fuel keeps two decimals, the rest are whole numbers:
# a tank of up to 99 litres, a hull of up to 9999 HP (a tier 6 hull is 1800), a load and lift in the ore tooltips' unitless mass, depth in metres to
# the deepest floor, and heat as a share.
VALUE_TEMPLATES = {"fuel": "00.00/00L", "hull": "0000/0000HP", "cargo": "000/000", "depth": "0000/0000m", "heat": "000%"}
# The SINK readout's value, in metres a second under its title and bar.
SINK_TEMPLATE = "00m/s"
# The row a value takes under the title: a gap of `titleGap`, then the digits.
VALUE_ROW = 1 + DIGIT_H
# The bezel's steel over the window: on a narrow GUI the right-hand titles hang over it, so it is MARGIN and the value row their tabs grew by (#1625), and
# a tab stays short of the window's gasket.
BEZEL_TOP = MARGIN + VALUE_ROW

# The icons, white, tinted by the game in the colour of what they mark, `iconWidth` wide and as tall as the font's capitals. Each gauge's title carries its
# gauge's icon (GAUGE_ICONS). The plate's tally is the ore in the bay, not the LOAD gauge's weight, so it carries the cart, which no gauge has. Each reads apart from the others by its shape, not only by its colour, and none reads as
# a glyph of the game's font beside its text (test_cockpit_ribbon's IconsAreNotGlyphs says how).
ICONS = {
    "fuel": ("..#..", ".###.", ".###.", "#####", "#####", "#####", ".###."),  # a drop
    "hull": ("#####", "#####", "##.##", "#####", ".###.", ".###.", "..#.."),  # a filled shield with its boss
    "weight": ("..#..", ".#.#.", "..#..", ".###.", ".###.", "#####", "#####"),  # a weight with its ring
    "depth": ("..#..", "..#..", "..#..", "..#..", "#####", ".###.", "..#.."),  # an arrow down
    "heat": ("...#.", ".#.##", ".####", "#####", ".###.", ".....", "#####"),  # a flame of two tongues over its burner
    "cart": (".....", ".....", "#...#", "#####", ".###.", ".....", ".#.#."),  # a mine cart's tub on its wheels
}
GAUGE_ICONS = {"fuel": "fuel", "hull": "hull", "cargo": "weight", "depth": "depth", "heat": "heat"}
KIND = {"across": 0, "up": 1}
SHARED = {
    "enabled": 1, "minGuiWidth": MIN_GUI_W, "minGuiHeight": MIN_GUI_H,
    "fuelColor": "#F0A010", "hullColor": "#58B05A", "depthColor": "#F2D21E", "heatColor": "#FF6A1E", "cargoColor": "#6FB7C9", "lowColor": "#FF3A2A",
    # The return gauge's mark on the fuel bar (#1275): cold white, apart from the fuel's amber and the warning red.
    "returnColor": "#E8F4FF",
    "offColor": "#141B19", "hullLowFraction": 0.3, "heatRisePerTick": 0.08, "heatFallPerTick": 0.02, "heatHotSlab": 0.6, "plateGap": 1, "chatGap": 2, "chatReadable": 140,
    "digitsW": DIGIT_W, "digitsH": DIGIT_H, "digitsGap": DIGIT_GAP, "digitsNarrowW": DIGIT_NARROW_W,
    "heatWarning": 0.5, "scannerTitleGap": 2, "lampGap": 2, "tallyGap": 3, "warningGap": 8, "titleGap": 1, "titleTextHeight": 7, "iconWidth": 5, "iconGap": 1,
    "cameraInstalled": 0, "cameraStaticPerHull": 4.0, "cameraStaticFallPerTick": 0.03, "cameraStaticDots": 2400, "cameraDotSize": 2,
    "cameraLensHeatPerTick": 0.01, "cameraLensCoolPerTick": 0.02, "cameraLensDead": 1.0, "cameraLensRecover": 0.6,
    "cameraFlickerMaxChance": 0.35, "cameraFlickerMinTicks": 2, "cameraFlickerMaxTicks": 6, "cameraHazeLines": 14, "cameraHazeAlpha": 90, "cameraVeilAlpha": 150, "cameraDotAlphaMin": 80, "cameraTearBands": 6, "cameraTearAlpha": 90,
    "cameraStaticColor": "#D8DCE0", "cameraVeilColor": "#050707", "cameraHazeColor": "#FF8A3A", "cameraLiveColor": "#38F06E",
    "cameraBadgeStatic": 0.15, "cameraBadgeDot": 5, "cameraBadgeGap": 3, "cameraBadgePad": 2, "cameraBadgeBack": "#C0050707", "cameraBadgeAnchorX": 1, "cameraBadgeAnchorY": 0, "cameraBadgeX": 0, "cameraBadgeY": 24,
    # The signal decay (#502): a time cell is the span an instrument keeps one fault; the dead colour fills a dark instrument; the specks and torn bands are the scanner's noise.
    "decayCellTicks": 3, "decayDeadColor": "#0A0E0D", "decayBaseNoise": 0.7, "decayStaticDots": 400, "decayDotSize": 1, "decayDotAlphaMin": 70, "decayStaticColor": "#B8C4C0",
    "decayTearBands": 3, "decayTearAlpha": 70, "decayTagColor": "#9FB0AB", "decayLostColor": "#FF3A2A",
    "decayCueSlowTicks": 70, "decayCueFastTicks": 12,
    # The SINK readout (#1432): the sink against the hard-landing buffer, the title and a bar on a plate hung under the band's middle while the pod sinks past
    # sinkShowShare of the buffer. The bar's limit mark is after sinkLimit of its segments; it turns ribbonWarn from sinkWarnShare of the buffer and lowColor past
    # it, and stays sinkHoldTicks after the sink.
    "ribbonWarn": "#FFB02E", "sinkShowShare": 0.6, "sinkWarnShare": 0.75, "sinkBarW": 12, "sinkBarH": 5, "sinkSegments": 4, "sinkLimit": 3, "sinkBarGap": 1, "sinkHoldTicks": 20,
    # The beat of layer 7 (#2813): four bars over the crosshair, and what a jar does to the cab and the HULL gauge.
    "beatBarsW": 44, "beatBarsH": 4, "beatBarsAbove": 14, "beatBackColor": "#A0050707", "beatJoltBlocks": 0.16, "beatJoltTicks": 14,
    "beatFlashShare": 0.02, "beatFlashTicks": 30,
}
# The width of the SINK readout's title, "SINK", as the game's font measures it: its I is narrower than FONT_W.
SINK_TITLE_W = 22


# ---------------------------------------------------------------------------------------------------------------------
# Placing a sprite, and the theme keys that say where it went


class Placed:
    """A sprite w x h put on the screen as the game puts a decal: anchor 0 measures from the left or top edge, 1 from the centre, 2 from the right or bottom edge."""

    def __init__(self, w, h, ax, ay, x, y):
        self.w, self.h, self.ax, self.ay, self.x, self.y = w, h, ax, ay, x, y

    def keys(self, prefix):
        return {prefix + "W": self.w, prefix + "H": self.h, prefix + "AnchorX": self.ax, prefix + "AnchorY": self.ay, prefix + "X": self.x, prefix + "Y": self.y}

    def left(self, screen_w):
        return self.x if self.ax == 0 else (screen_w - self.w) // 2 + self.x if self.ax == 1 else screen_w - self.w - self.x

    def top(self, screen_h):
        return self.y if self.ay == 0 else (screen_h - self.h) // 2 + self.y if self.ay == 1 else screen_h - self.h - self.y

    def inner(self, lx, ly, w, h):
        """A rectangle w x h at (lx, ly) in this sprite, put by the same anchors, so that it follows the sprite on every screen size."""
        if self.ax == 1 and (self.w - w) % 2 or self.ay == 1 and (self.h - h) % 2:
            raise ValueError("a rectangle centred on a centred sprite needs the same parity as the sprite, or it moves by a pixel on odd screens")
        x = (self.x + lx, self.x + lx + (w - self.w) // 2, self.x + self.w - w - lx)[self.ax]
        y = (self.y + ly, self.y + ly + (h - self.h) // 2, self.y + self.h - h - ly)[self.ay]
        return Placed(w, h, self.ax, self.ay, x, y)


def anchor_keys(prefix, ax, ay, x, y):
    return {prefix + "AnchorX": ax, prefix + "AnchorY": ay, prefix + "X": x, prefix + "Y": y}


class Look:
    """The Ribbon: its sprites by slot and the keys of `theme/cockpit.json` it owns."""

    def __init__(self):
        self.sprites, self.keys, self.parts = {}, {}, {}

    def sprite(self, slot, sprite, place=None):
        self.sprites[slot] = sprite
        if place is not None:
            self.parts[slot] = place

    def decal(self, slot, place):
        self.keys.update(place.keys(STYLE + _CAMEL[slot]))

    def gauge(self, name, kind, place, segments):
        prefix = STYLE + name.capitalize()
        self.keys.update({prefix + "Kind": KIND[kind], **place.keys(prefix), prefix + "Segments": segments})

    def lamps(self, place):
        self.keys.update(place.keys(STYLE + "Lamps"))


_CAMEL = {"part_a": "PartA", "cap": "Cap", "scanner": "Scanner"}


# ---------------------------------------------------------------------------------------------------------------------
# Steel: bevelled slabs and recessed wells


def slab(w, h, cuts, rng):
    """A bevelled steel slab w x h with a chamfer of cuts = (tl, tr, br, bl) pixels at each corner: a black outline, a lit edge on the top and left, a dark one on
    the bottom and right, brushed metal between."""
    img = Img(w, h)
    tl, tr, br, bl = cuts
    s = math.sqrt(0.5)
    for y in range(h):
        for x in range(w):
            px, py = x + 0.5, y + 0.5
            edges = [(px, (-1, 0)), (py, (0, -1)), (w - px, (1, 0)), (h - py, (0, 1))]
            for size, corner, normal, dist in ((tl, "tl", (-s, -s), (px + py - tl) * s), (tr, "tr", (s, -s), (w - px + py - tr) * s),
                                               (br, "br", (s, s), (w - px + h - py - br) * s), (bl, "bl", (-s, s), (px + h - py - bl) * s)):
                if size and dist < 0:
                    edges.append((dist, normal))
            depth, normal = min(edges, key=lambda e: e[0])
            if depth < 0:
                continue
            lit = -(normal[0] + normal[1]) / math.sqrt(2)
            if depth < 1:
                img.set(x, y, H[6] if lit > 0.3 else H[0])
            elif depth < 2:
                img.set(x, y, H[4] if lit > 0.3 else H[1])
            else:
                img.set(x, y, shade(H[3], 0.05 - 0.11 * y / h))
    img.streaks(0, 0, w, h, rng, 0.045, 16)
    img.jitter(0, 0, w, h, rng, 0.02)
    return img


def well(img, x, y, w, h):
    """A recessed slot: a black gasket, a dark floor, a lit lower edge where the recess catches the light."""
    img.rect(x - 1, y - 1, w + 2, h + 2, H[0])
    img.rect(x, y, w, h, rgb("#050807"))
    img.hline(x - 1, y + h, w + 2, H[5])
    img.vline(x + w, y - 1, h + 2, H[4])


def digits_sheet():
    """The altimeter's glyphs side by side, white where lit: WIDE_GLYPHS, then NARROW_GLYPHS."""
    img = Img(len(WIDE_GLYPHS) * DIGIT_W + len(NARROW_GLYPHS) * DIGIT_NARROW_W, DIGIT_H)
    x = 0
    for glyph in WIDE_GLYPHS + NARROW_GLYPHS:
        rows = GLYPHS[glyph]
        width = DIGIT_W if glyph in WIDE_GLYPHS else DIGIT_NARROW_W
        assert len(rows) == DIGIT_H and all(len(row) == width for row in rows), glyph
        img.mask(rows, x, 0, rgb("#FFFFFF"))
        x += width
    return img


def digits_width(text):
    """The width of `text` in the pixel digits, as PixelDigits works it out: a gap between glyphs, a space as wide as a narrow glyph."""
    unknown = [c for c in text if c != " " and c not in GLYPHS]
    if unknown:
        raise ValueError(f"the pixel digits have no glyph for {unknown!r} in {text!r}")
    widths = [DIGIT_W if c in WIDE_GLYPHS else DIGIT_NARROW_W for c in text]
    return sum(widths) + DIGIT_GAP * (len(text) - 1)


LONGEST_READING_W = digits_width(LONGEST_READING)
# Even: the band is centred on the screen and its bars are even, so an odd recess would move them by a pixel on odd screens. Fixed at the feet-era width (above).
RECESS_W = 40
assert RECESS_W % 2 == 0 and RECESS_W - LONGEST_READING_W >= 2, "the longest reading and a pixel each side fit the recess"


def draw_digits(img, x, y, text, color):
    """`text` in the pixel digits at (x, y), for the preview."""
    for c in text:
        if c in GLYPHS:
            img.mask(GLYPHS[c], x, y, color)
        x += (DIGIT_W if c in WIDE_GLYPHS else DIGIT_NARROW_W) + DIGIT_GAP


def text_width(text):
    return 6 * len(text) - 1


def scanner_bezel(rng, cuts):
    """The frame of the scanner window, BEZEL_W wide: steel with a see-through window SCANNER_W x SCANNER_H, BEZEL_TOP pixels from the top, whose corners are
    rounded, a recessed strip under it for the title, and screws in the corners. Returns the image and the window's top left."""
    w, margin = BEZEL_W, MARGIN
    gap = (margin + 1) // 2
    h = BEZEL_TOP + SCANNER_H + gap + TITLE_H + margin
    img = slab(w, h, cuts, rng)
    wx, wy = (w - SCANNER_W) // 2, BEZEL_TOP
    for y in range(SCANNER_H):
        for x in range(SCANNER_W):
            cx = min(max(x + 0.5, BEZEL_RADIUS), SCANNER_W - BEZEL_RADIUS)
            cy = min(max(y + 0.5, BEZEL_RADIUS), SCANNER_H - BEZEL_RADIUS)
            if math.hypot(x + 0.5 - cx, y + 0.5 - cy) <= BEZEL_RADIUS:
                img.set(wx + x, wy + y, (0, 0, 0, 0))
    for y in range(-2, SCANNER_H + 2):  # a black gasket and a lit lower edge round the window
        for x in range(-2, SCANNER_W + 2):
            if img.get(wx + x, wy + y)[3] == 0:
                continue
            near = min(math.hypot(x + 0.5 - min(max(x + 0.5, BEZEL_RADIUS), SCANNER_W - BEZEL_RADIUS),
                                  y + 0.5 - min(max(y + 0.5, BEZEL_RADIUS), SCANNER_H - BEZEL_RADIUS)) - BEZEL_RADIUS, 9)
            if 0 < near < 1.6:
                img.set(wx + x, wy + y, H[0])
            elif 1.6 <= near < 2.6:
                img.set(wx + x, wy + y, H[5] if y > SCANNER_H // 2 else H[1])
    ty = wy + SCANNER_H + gap
    well(img, wx, ty, SCANNER_W, TITLE_H)
    for sx, sy in ((4, 4), (w - 5, 4), (4, h - 5), (w - 5, h - 5)):
        if img.get(sx, sy)[3] == 255:
            screw(img, sx, sy, rgb("#9aa6b0"), rgb("#3c454e"))
    return img, (wx, wy)


def readout_plate():
    """The plate behind the text readout, 12 x 12 cut in nine: dark and a little see-through, a steel edge."""
    img = Img(12, 12)
    img.rect(0, 0, 12, 12, (8, 12, 11, 222))
    img.outline(0, 0, 12, 12, H[4])
    img.hline(1, 1, 10, H[6])
    img.vline(1, 1, 10, H[5])
    img.hline(1, 10, 10, H[0])
    img.vline(10, 1, 10, H[0])
    for corner in ("tl", "tr", "bl", "br"):
        img.round_corner(corner, 1)
    return Sprite(img, (3, 3, 3, 3))


def title_tab():
    """The tab behind a gauge's title, 5 x 5 cut in nine with a border of 1: the readout plate's dark glass in a steel rim, its corners round."""
    img = Img(5, 5)
    img.rect(0, 0, 5, 5, (8, 12, 11, 222))
    img.outline(0, 0, 5, 5, H[4])
    for corner in ("tl", "tr", "bl", "br"):
        img.round_corner(corner, 1)
    return Sprite(img, (1, 1, 1, 1))


def icon(rows):
    """An icon: white where `rows` has a #, for the game to tint."""
    img = Img(SHARED["iconWidth"], SHARED["titleTextHeight"])
    img.mask(rows, 0, 0, rgb("#FFFFFF"))
    return Sprite(img)


def title_width(text):
    """The width a title takes in its tab, as the coverage assumes the game's font: FONT_W a character."""
    return len(text) * FONT_W


def titles_of(gauge):
    """Every title `gauge`'s tab can show: its word, and for FUEL the short name of each fuel too."""
    return [TITLES[gauge], *FUEL_SHORT_NAMES] if gauge == "fuel" else [TITLES[gauge]]


def tab_size(gauge):
    """The size of `gauge`'s title tab, (width, height): the tab's border and `titleGap` round the icon, `iconGap` and the title, and under them the value's
    row (#1625), as the client works it out."""
    chrome = 2 * (title_tab().border[0] + SHARED["titleGap"])
    title = SHARED["iconWidth"] + SHARED["iconGap"] + max(title_width(text) for text in titles_of(gauge))
    return chrome + max(title, digits_width(VALUE_TEMPLATES[gauge])), chrome + SHARED["titleTextHeight"] + VALUE_ROW


def lamp_well(img, x, y):
    """The recess for the warning lamps: one dark slot that LAMPS lamps of 4 x 5 light in the game. Returns the slot's width."""
    width = LAMPS * 4 + (LAMPS - 1) * SHARED["lampGap"]
    well(img, x, y, width, 5)
    return width


# ---------------------------------------------------------------------------------------------------------------------
# The Ribbon. No frame over the screen: the pod's own cab is the frame. One band across the top with every gauge as a short bar, the altimeter's recess at its middle and the
# warning lamps at its end; the scanner's bezel hangs from the band's right end and a plate (the bay's count, then every other line of the readout) under that.


# The bars, each with its title's tab under it (#1436): the tabs stand TAB_SPACE apart and clear of the room under the recess, and the bars BAR_SPACE apart; the
# band's ends keep EDGE for their screws.
BAR_W, BAR_H, BAR_Y, SEGMENTS = 26, 5, 3, 13
TAB_SPACE, BAR_SPACE, EDGE = 2, 6, 8
# The tabs' top, from the band's top: the row under the bars' lit lower edge, so a tab rides the band's lower lip and hangs only a little below it.
TITLE_Y = BAR_Y + BAR_H + 1


def bar_places():
    """Where each bar, the recess and the lamps go on a band laid out from its left end: ({gauge: x}, recess x, lamps x, band width). The recess is at the band's
    middle, so the band is as wide as twice its wider side."""

    xs = {}

    def place(gauges, bar_end, tab_end):
        """Puts `gauges` left to right after a bar ending at `bar_end` and a tab at `tab_end`; returns where the last bar and tab end."""
        for gauge in gauges:
            width = tab_size(gauge)[0]
            left = -((BAR_W - width) // 2)
            xs[gauge] = max(bar_end + BAR_SPACE, tab_end + TAB_SPACE + left)
            bar_end, tab_end = xs[gauge] + BAR_W, xs[gauge] + width - left
        return bar_end, tab_end

    bar_end, tab_end = place(("fuel", "hull", "cargo"), EDGE - BAR_SPACE, -TAB_SPACE)
    recess = max(bar_end + BAR_SPACE, tab_end + TAB_SPACE)
    bar_end, _ = place(("depth", "heat"), recess + RECESS_W, recess + RECESS_W)
    lamps = bar_end + BAR_SPACE
    side = max(recess, lamps + LAMPS * 4 + (LAMPS - 1) * SHARED["lampGap"] + EDGE - recess - RECESS_W)
    shift = side - recess
    return {g: x + shift for g, x in xs.items()}, side, lamps + shift, 2 * side + RECESS_W


def ribbon():
    look = Look()
    look.sprite("plate", readout_plate())
    look.sprite("tab", title_tab())
    for name, rows in ICONS.items():
        look.sprite(f"icon_{name}", icon(rows))
    look.keys[STYLE + "AltimeterY"] = 3
    look.keys[STYLE + "TitleY"] = TITLE_Y
    xs, recess, lamps_x, w = bar_places()
    h = 14
    band = slab(w, h, (0, 0, 6, 6), random.Random(448_11))
    place = Placed(w, h, 1, 0, 0, 0)
    for name, x in xs.items():
        well(band, x, BAR_Y, BAR_W, BAR_H)
        look.gauge(name, "across", place.inner(x, BAR_Y, BAR_W, BAR_H), SEGMENTS)
    look.keys[STYLE + "CargoLimit"] = LOAD_LIMIT_SEGMENT
    well(band, recess, RECESS_Y, RECESS_W, RECESS_H)  # the altimeter's recess
    lamps_w = lamp_well(band, lamps_x, BAR_Y)
    look.lamps(place.inner(lamps_x, BAR_Y, lamps_w, 5))
    for sx, sy in ((4, 7), (w - 5, 7)):
        screw(band, sx, sy, rgb("#9aa6b0"), rgb("#3c454e"))
    look.sprite("part_a", Sprite(band), place)
    look.decal("part_a", place)
    cap, (wx, wy) = scanner_bezel(random.Random(448_12), (8, 0, 0, 8))
    cap_place = Placed(BEZEL_W, cap.h, 2, 0, 0, h)
    look.sprite("cap", Sprite(cap), cap_place)
    # The plate hangs 2 under the bezel.
    look.keys.update(anchor_keys(STYLE + "Readout", 2, 0, 2, h + cap.h + 2))
    look.decal("cap", cap_place)
    look.decal("scanner", cap_place.inner(wx, wy, SCANNER_W, SCANNER_H))
    return look


# ---------------------------------------------------------------------------------------------------------------------
# Files


def theme_json(look):
    return {**SHARED, **look.keys}


def build() -> dict[Path, bytes]:
    """Every file the generator owns, by path."""
    look = ribbon()
    files: dict[Path, bytes] = {THEME: (json.dumps(theme_json(look), indent=2) + "\n").encode(), DIGITS_SHEET: digits_sheet().to_png()}
    for slot, sprite in look.sprites.items():
        path = SPRITES / STYLE / f"{slot}.png"
        files[path] = sprite.img.to_png()
        if sprite.border:
            files[path.with_name(path.name + ".mcmeta")] = mcmeta_for(sprite)
    return files


def check() -> list[str]:
    """The paths of files that are missing or differ from what the generator makes, relative to the repo; empty when all is as it should be."""
    return sorted(str(path.relative_to(ROOT)) for path, body in build().items() if pngio.stale(path, body))


def write() -> None:
    for path, body in build().items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(body)


# ---------------------------------------------------------------------------------------------------------------------
# What the game draws on top of the sprites, as the preview and the coverage need it


# The states the stills are shot in: the pod's real values, each gauge's value (#1625), the bay's count the plate shows and the alert lines (the plain
# readout's lines after the first four).
STATES = {
    "calm": {"fuel": 0.78, "hull": 1.0, "depth": 0.18, "heat": 0.0, "cargo": 0.0, "bay": "0/7", "alerts": [], "lamps": [0, 0, 0, 0, 0],
             "values": {"fuel": "7.80/10L", "hull": "100/100HP", "cargo": "0/50", "depth": "87/480m", "heat": "0%"}},
    "low-fuel": {"fuel": 0.12, "hull": 0.9, "depth": 0.18, "heat": 0.0, "cargo": 0.25, "bay": "3/7", "alerts": [], "lamps": [1, 0, 0, 0, 0],
                 "values": {"fuel": "1.20/10L", "hull": "90/100HP", "cargo": "13/50", "depth": "87/480m", "heat": "0%"}},
    "burning": {"fuel": 0.7, "hull": 0.45, "depth": 0.18, "heat": 1.0, "cargo": 0.25, "bay": "3/7", "alerts": ["HULL BURNING"], "lamps": [0, 0, 1, 1, 0],
                "values": {"fuel": "7.00/10L", "hull": "45/100HP", "cargo": "13/50", "depth": "87/480m", "heat": "100%"}},
    "deep": {"fuel": 0.5, "hull": 0.8, "depth": 0.92, "heat": 0.0, "cargo": 0.69, "bay": "5/7", "alerts": [], "lamps": [0, 0, 0, 0, 0],
             "values": {"fuel": "5.00/10L", "hull": "80/100HP", "cargo": "35/50", "depth": "441/480m", "heat": "0%"}},
    "overloaded": {"fuel": 0.5, "hull": 0.8, "depth": 0.92, "heat": 0.0, "cargo": 0.85, "bay": "7/7", "alerts": ["OVERLOADED"], "lamps": [0, 0, 0, 1, 1],
                   "values": {"fuel": "5.00/10L", "hull": "80/100HP", "cargo": "52/50", "depth": "441/480m", "heat": "0%"}},
}
FONT_W = 6  # the preview's glyphs, and the width the coverage assumes for a character of the game's font


def plate_rows(state):
    """The rows of the readout plate in `state`, top to bottom, each a list of (text, colour, icon or None): the tally, which since each gauge shows its own value
    (#1625) holds only what no gauge shows, the bay's ore count over its slots after the cart, then every other line of the readout. The account's money is
    not on the plate (#1710)."""
    alerts = [[(s, "#FF5522", None)] for s in state["alerts"]]
    return [[(state["bay"], SHARED["cargoColor"], "cart")]] + alerts


def row_width(row):
    icons = sum(SHARED["iconWidth"] + SHARED["iconGap"] for _, _, icon in row if icon)
    return sum(len(text) * FONT_W - 1 for text, _, _ in row) + icons + SHARED["tallyGap"] * (len(row) - 1)


def plate_inset(look):
    """The space from the plate's edge to its text, (left, top, right, bottom): the plate sprite's border on each side plus `plateGap`, as the client works it out."""
    return tuple(side + SHARED["plateGap"] for side in look.sprites["plate"].border)


def plate_size(look, state):
    """The size of the readout plate the Ribbon draws in `state`."""
    rows = plate_rows(state)
    left, top, right, bottom = plate_inset(look)
    return max(row_width(row) for row in rows) + left + right, len(rows) * 11 - 2 + top + bottom


def sink_box(look):
    """The SINK readout's tab on the 427 x 240 screen, (left, top, width, height), as the client puts it: centred under the band (under the altimeter's recess) and
    hung from its lower edge. The coverage counts it although it shows only while the pod sinks."""
    inset = look.sprites["tab"].border[0] + SHARED["titleGap"]
    width = max(SINK_TITLE_W + SHARED["sinkBarGap"] + SHARED["sinkBarW"], digits_width(SINK_TEMPLATE)) + 2 * inset
    height = max(SHARED["titleTextHeight"], SHARED["sinkBarH"]) + VALUE_ROW + 2 * inset
    band = look.parts["part_a"]
    return band.left(SCREEN_W) + (band.w - width) // 2, band.top(SCREEN_H) + band.h, width, height


def title_box(look, gauge, screen=(SCREEN_W, SCREEN_H)):
    """`gauge`'s title tab on `screen`, (left, top, right, bottom): centred under the bar, its top `ribbonTitleY` under the band's, as the client puts it."""
    t = look.keys
    prefix = STYLE + gauge.capitalize()
    bar = Placed(t[prefix + "W"], t[prefix + "H"], t[prefix + "AnchorX"], t[prefix + "AnchorY"], t[prefix + "X"], t[prefix + "Y"])
    width, height = tab_size(gauge)
    left = bar.left(screen[0]) + (bar.w - width) // 2
    top = look.parts["part_a"].top(screen[1]) + t[STYLE + "TitleY"]
    return left, top, left + width, top + height


def coverage(look):
    """The pixels of a 427 x 240 screen the Ribbon makes opaque in the calm state, as (status, scanner): status is the band and the plate, scanner is its bezel and
    window. The sprites count by their opaque pixels, so a chamfer or a round corner does not, and a pixel under two pieces counts once."""
    status, scanner = set(), set()

    def mark(into, img, place):
        left, top = place.left(SCREEN_W), place.top(SCREEN_H)
        for j in range(img.h):
            for i in range(img.w):
                if img.px[j * img.w + i][3]:
                    into.add((left + i, top + j))

    mark(status, look.sprites["part_a"].img, look.parts["part_a"])
    width, height = plate_size(look, STATES["calm"])
    t = look.keys
    plate = Placed(width, height, t[STYLE + "ReadoutAnchorX"], t[STYLE + "ReadoutAnchorY"], t[STYLE + "ReadoutX"], t[STYLE + "ReadoutY"])
    left, top = plate.left(SCREEN_W), plate.top(SCREEN_H)
    status |= {(left + i, top + j) for j in range(height) for i in range(width)}
    for gauge in GAUGES:
        left, top, right, bottom = title_box(look, gauge)
        status |= {(x, y) for y in range(top, bottom) for x in range(left, right)}
    left, top, width, height = sink_box(look)
    status |= {(left + i, top + j) for j in range(height) for i in range(width)}
    mark(scanner, look.sprites["cap"].img, look.parts["cap"])
    window = Placed(t[STYLE + "ScannerW"], t[STYLE + "ScannerH"], t[STYLE + "ScannerAnchorX"], t[STYLE + "ScannerAnchorY"], t[STYLE + "ScannerX"], t[STYLE + "ScannerY"])
    scanner |= {(window.left(SCREEN_W) + i, window.top(SCREEN_H) + j) for j in range(window.h) for i in range(window.w)}
    status -= scanner
    return len(status), len(scanner)


# Vanilla's hotbar, which a seated pilot keeps (#1457): its 182 x 22 sprite, every pixel of it drawn (the slots are glass, not holes), at the bottom centre,
# and the top row of the 24 x 23 selection frame, which stands a pixel over the bar. It is not a status panel: it shows what the pilot carries, not the pod.
HOTBAR_W, HOTBAR_H, FRAME_W = 182, 22, 24


def hotbar_coverage():
    """The pixels of a 427 x 240 screen vanilla's hotbar covers, the selection frame's row over it included. The held item's name over it comes and goes and is not counted."""
    return HOTBAR_W * HOTBAR_H + FRAME_W


# ---------------------------------------------------------------------------------------------------------------------
# Preview


def world_backdrop(w, h):
    """A stand-in for the view from the seat: dark rock with a lamp-lit wall, so a housing and its edges read against something."""
    img = Img(w, h, rgb("#241a14"))
    rng = random.Random(444)
    for y in range(h):
        for x in range(w):
            glow = max(0.0, 1 - math.hypot(x - w * 0.5, y - h * 0.42) / (w * 0.55))
            img.set(x, y, mix(rgb("#150f0b"), rgb("#6b5640"), glow * 0.9 + (rng.random() - 0.5) * 0.06))
    for y in range(0, h, 24):
        img.hline(0, y, w, rgb("#0d0907", 120))
    return img


def preview_gauge(img, prefix, look, value, color):
    """A bar as the game draws it: segments lit from the start, at least one when the value is above 0, over unlit ones."""
    t = look.keys
    place = Placed(t[prefix + "W"], t[prefix + "H"], t[prefix + "AnchorX"], t[prefix + "AnchorY"], t[prefix + "X"], t[prefix + "Y"])
    left, top = place.left(SCREEN_W), place.top(SCREEN_H)
    n = t[prefix + "Segments"]
    lit = math.ceil(value * n - 1e-9)
    for i in range(n):
        img.rect(left + i * place.w // n, top, (i + 1) * place.w // n - 1 - i * place.w // n + 1, place.h, color if i < lit else rgb(SHARED["offColor"]))


def preview_lamps(img, look, flags):
    t = look.keys
    place = Placed(t[STYLE + "LampsW"], t[STYLE + "LampsH"], t[STYLE + "LampsAnchorX"], t[STYLE + "LampsAnchorY"], t[STYLE + "LampsX"], t[STYLE + "LampsY"])
    left, top = place.left(SCREEN_W), place.top(SCREEN_H)
    size = (place.w - SHARED["lampGap"] * (LAMPS - 1)) // LAMPS
    colors = [SHARED["lowColor"], SHARED["lowColor"], SHARED["heatColor"], SHARED["depthColor"], SHARED["lowColor"]]
    for k in range(LAMPS):
        img.rect(left + k * (size + SHARED["lampGap"]), top, size, place.h, rgb(colors[k]) if flags[k] else rgb(SHARED["offColor"]))


def preview_look(look, state):
    img = world_backdrop(SCREEN_W, SCREEN_H)
    sprites = look.sprites
    t = look.keys
    band = look.parts["part_a"]
    img.blit(sprites["part_a"].img, band.left(SCREEN_W), band.top(SCREEN_H))
    window = Placed(t[STYLE + "ScannerW"], t[STYLE + "ScannerH"], t[STYLE + "ScannerAnchorX"], t[STYLE + "ScannerAnchorY"], t[STYLE + "ScannerX"], t[STYLE + "ScannerY"])
    wl, wt = window.left(SCREEN_W), window.top(SCREEN_H)
    rng = random.Random(7)
    img.rect(wl, wt, window.w, window.h, rgb("#101820"))
    for y in range(0, window.h, 2):
        for x in range(0, window.w, 2):
            if y > window.h * 0.45 + 6 * math.sin(x / 7):
                img.rect(wl + x, wt + y, 2, 2, rgb("#5C5248") if rng.random() > 0.04 else rgb("#E8E8F0"))
    img.rect(wl + window.w // 2 - 2, wt + window.h * 45 // 100, 2, 4, rgb("#38F06E"))
    cap = look.parts["cap"]
    img.blit(sprites["cap"].img, cap.left(SCREEN_W), cap.top(SCREEN_H))
    title = "SCANNER MK 1"
    img.text(wl + (window.w - text_width(title)) // 2, wt + window.h + 3, title, rgb("#FFFFFF"))
    for name in GAUGES:
        value = state[name]
        low = (name == "fuel" and value <= 0.2) or (name == "hull" and value <= SHARED["hullLowFraction"])
        low = low or (name == "cargo" and value * t[STYLE + "CargoSegments"] >= t[STYLE + "CargoLimit"])
        preview_gauge(img, STYLE + name.capitalize(), look, value, rgb(SHARED["lowColor"] if low else SHARED[name + "Color"]))
    preview_lamps(img, look, state["lamps"])
    gauge = Placed(t[STYLE + "CargoW"], t[STYLE + "CargoH"], t[STYLE + "CargoAnchorX"], t[STYLE + "CargoAnchorY"], t[STYLE + "CargoX"], t[STYLE + "CargoY"])
    mark_x = gauge.left(SCREEN_W) + t[STYLE + "CargoLimit"] * gauge.w // t[STYLE + "CargoSegments"] - 1
    img.rect(mark_x, gauge.top(SCREEN_H) - 1, 1, gauge.h + 2, rgb(SHARED["lowColor"]))
    inset = sprites["tab"].border[0] + SHARED["titleGap"]
    for name in GAUGES:
        left, top, right, bottom = title_box(look, name)
        img.blit(nine_slice(sprites["tab"].img, sprites["tab"].border, right - left, bottom - top), left, top)
        img.mask(ICONS[GAUGE_ICONS[name]], left + inset, top + inset, rgb(SHARED[name + "Color"]))
        img.text(left + inset + SHARED["iconWidth"] + SHARED["iconGap"], top + inset, TITLES[name], rgb(SHARED[name + "Color"]))
        value = state["values"][name]
        value_top = top + inset + SHARED["titleTextHeight"] + SHARED["titleGap"]
        draw_digits(img, left + (right - left - digits_width(value)) // 2, value_top, value, rgb(SHARED[name + "Color"]))
    draw_digits(img, (SCREEN_W - digits_width("-1,234 m")) // 2, t[STYLE + "AltimeterY"], "-1,234 m", rgb("#FFFFFF"))
    width, height = plate_size(look, state)
    inset_left, inset_top, _, _ = plate_inset(look)
    plate = Placed(width, height, t[STYLE + "ReadoutAnchorX"], t[STYLE + "ReadoutAnchorY"], t[STYLE + "ReadoutX"], t[STYLE + "ReadoutY"])
    px, py = plate.left(SCREEN_W), plate.top(SCREEN_H)
    img.blit(nine_slice(sprites["plate"].img, sprites["plate"].border, width, height), px, py)
    y = py + inset_top
    for row in plate_rows(state):
        x = px + inset_left
        for text, color, mark in row:
            if mark:
                img.mask(ICONS[mark], x, y, rgb(color))
                x += SHARED["iconWidth"] + SHARED["iconGap"]
            img.text(x, y, text.replace("%", ""), rgb(color))
            x += len(text) * FONT_W - 1 + SHARED["tallyGap"]
        y += 11
    return img


def preview(directory: Path) -> None:
    """A mock of the Ribbon in each state, 2x."""
    directory.mkdir(parents=True, exist_ok=True)
    look = ribbon()
    for name, state in STATES.items():
        (directory / f"preview-{STYLE}-{name}.png").write_bytes(big(preview_look(look, state)).to_png())


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--check", action="store_true", help="list files that differ from what the generator makes; exit 1 if any")
    parser.add_argument("--preview", metavar="DIR", help="write a mock of the Ribbon into DIR")
    parser.add_argument("--coverage", action="store_true", help="print the share of a 427 x 240 screen the Ribbon covers")
    args = parser.parse_args(argv)
    if args.preview:
        preview(Path(args.preview))
        return 0
    if args.coverage:
        status, scanner = coverage(ribbon())
        hotbar = hotbar_coverage()
        screen = SCREEN_W * SCREEN_H
        print(f"{STYLE}: status {status / screen:.1%}, scanner {scanner / screen:.1%}, total {(status + scanner) / screen:.1%}")
        print(f"seated with vanilla's hotbar: hotbar {hotbar / screen:.1%}, total {(status + scanner + hotbar) / screen:.1%}")
        return 0
    if args.check:
        stale = check()
        for path in stale:
            print(f"differs: {path}")
        return 1 if stale else 0
    write()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
