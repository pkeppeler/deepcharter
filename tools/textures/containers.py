#!/usr/bin/env python3
"""Draws the Company look of the vanilla container screens (#1421, #1835, #1837, #1838, ADR 0134): the panels, the furnaces' flames
and arrows, the anvil's name field and the cross the anvil and smithing table draw when they refuse, the creative inventory's tabs
and scroller, and the hints an empty armour, offhand or smithing template slot shows.

Usage: tools/py tools/textures/containers.py [--check]

Writes vanilla GUI textures into the mod's assets/minecraft/textures/gui/, each drawn fresh from tools/textures/palette.json: an
enamel panel in a riveted steel frame, steel slot wells, and a firebox grate and arrow that the lit sprites fill in. The slots, the
player's window, the flame and the arrows sit where vanilla's screens put them (FurnaceScreen, SmokerScreen and BlastFurnaceScreen,
which share AbstractFurnaceScreen's layout, ContainerScreen, InventoryScreen, HopperScreen, DispenserScreen, ShulkerBoxScreen,
CreativeModeInventoryScreen, CraftingScreen, SmithingScreen, AnvilScreen), so nothing moves; the labels vanilla draws in dark grey
stay readable on the light enamel, and the creative search box, whose text vanilla draws in white, is a dark well. generic_54
serves every chest-like screen (chest, double chest, barrel, ender chest, minecart chest), which ContainerScreen cuts from it: the
top (17 plus 18 a row) and the bottom 96 rows from v=126, so the frame runs the same down its whole height and the cut never shows.
dispenser serves the dropper too.

A file whose pixels already match is not rewritten. --check writes nothing and exits 1, listing every file that differs.
Standard library only.
"""
import argparse
import json
import sys
from dataclasses import dataclass
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
sys.path.insert(0, str(HERE))

import pngio  # noqa: E402
from canvas import Canvas, Rng  # noqa: E402

ROOT = HERE.parent.parent
GUI = ROOT / "src/main/resources/assets/minecraft/textures/gui"
PALETTE = HERE / "palette.json"
SHEET = 256
WIDTH = 176
# The furnace screen: 166 tall, with its input, fuel and result slots, the flame and the arrow (FurnaceScreen, AbstractFurnaceMenu).
FURNACE_HEIGHT = 166
FURNACE_SLOTS = ((55, 16), (55, 52))
RESULT = (111, 30)
FLAME = (56, 36)
ARROW = (79, 34)
# The player's inventory: three rows and the hotbar, 18 apart, from (7, 83) in the furnace and (7, 139) in the chest sheet.
FURNACE_INVENTORY_Y = 83
CHEST_ROWS = 6
CHEST_TOP_Y = 17
CHEST_INVENTORY_Y = 139
CHEST_HEIGHT = 222
SLOT = 18
HOTBAR_GAP = 4
COLUMNS = 9
COLUMN_X = 7
FRAME = 4
# The player's inventory screen (InventoryScreen): the armour column, the offhand, the 2x2 grid and its result, the window the
# player stands in (drawn from (26, 8) to (75, 78), its frame one pixel out) and the arrow between grid and result.
ARMOUR = tuple((7, 7 + SLOT * row) for row in range(4))
OFFHAND = (76, 61)
CRAFTING = ((97, 17), (115, 17), (97, 35), (115, 35))
CRAFTING_RESULT = (153, 27)
PLAYER_WINDOW = (25, 7, 51, 72)
CRAFTING_ARROW = (135, 29)
# The crafting arrow's box: vanilla's inventory.png draws its arrow from (135, 29) to (150, 41).
SMALL_ARROW_SIZE = (16, 13)
# The hopper: 133 tall, five slots in a row, the player's rows from (7, 50).
HOPPER_HEIGHT = 133
HOPPER_SLOTS = tuple((43 + SLOT * column, 19) for column in range(5))
HOPPER_INVENTORY_Y = 50
# The dispenser and dropper: a 3x3 grid from (61, 16).
DISPENSER_SLOTS = tuple((61 + SLOT * column, 16 + SLOT * row) for row in range(3) for column in range(3))
# The shulker box: three rows of nine from (7, 17). Vanilla's screen is 167 tall but its panel 166, as here.
SHULKER_ROWS = 3
# The creative inventory (CreativeModeInventoryScreen): 195 x 136, every grid one pixel further right than the others; its item
# tabs show five rows of nine and the hotbar.
CREATIVE_WIDTH = 195
CREATIVE_HEIGHT = 136
CREATIVE_COLUMN_X = 8
CREATIVE_ROWS_Y = 17
CREATIVE_GRID_ROWS = 5
CREATIVE_HOTBAR_Y = 111
SCROLL_TRACK = (174, 17, 14, 112)
SEARCH_BOX = (80, 4, 90, 12)
# Its inventory tab: armour either side of the player's window, the offhand left of them, and the slot that destroys an item.
CREATIVE_ARMOUR = ((53, 5), (107, 5), (53, 32), (107, 32))
CREATIVE_OFFHAND = (34, 19)
CREATIVE_WINDOW = (72, 5, 34, 45)
CREATIVE_INVENTORY_Y = 53
DESTROY = (172, 111)
# The destroy slot's cross, as vanilla's tab_inventory.png crosses its slot: two strokes two pixels wide, from 4 pixels in, 10 long.
CROSS_INSET = 4
CROSS_LENGTH = 10
# The crafting table (CraftingScreen, CraftingMenu): the 3x3 grid from (29, 16), the result well from (119, 30) and the arrow
# between, where vanilla's crafting_table.png draws its own from (90, 35).
CRAFTING_TABLE_GRID = tuple((29 + SLOT * column, 16 + SLOT * row) for row in range(3) for column in range(3))
CRAFTING_TABLE_RESULT = (119, 30)
CRAFTING_TABLE_ARROW = (89, 34)
# The smithing table (SmithingScreen, SmithingMenu): the template, base and addition wells from (7, 47) and the result at (97, 47),
# the arrow at (67, 48) under the error sprite vanilla draws at (65, 46) for a refused upgrade, and the icon in the free top left.
SMITHING_SLOTS = ((7, 47), (25, 47), (43, 47), (97, 47))
SMITHING_ARROW = (67, 48)
SMITHING_ICON = (9, 9)
# The anvil (AnvilScreen, AnvilMenu): its two inputs at (26, 46) and (75, 46), the plus between them where vanilla's anvil.png draws
# its own from (53, 49), the result at (133, 46), the arrow at (101, 47) under the error sprite at (99, 45), the name field sprite at
# (59, 20) (110 x 16, its text drawn in white) and the icon left of the field.
ANVIL_SLOTS = ((26, 46), (75, 46), (133, 46))
ANVIL_PLUS = (53, 49)
ANVIL_ARROW = (101, 47)
ANVIL_ICON = (19, 9)
NAME_FIELD = (59, 20, 110, 16)
# The error sprite vanilla draws over the arrow, 28 x 21, two pixels up and left of the arrow's box; ours is clear but for the cross,
# so the panel's arrow shows through it.
ERROR_SIZE = (28, 21)
# The noise seeds of the panels' enamel, one per sheet, and of the tabs' faces, one per column from TAB_SEED.
FURNACE_SEED = 14231
SMOKER_SEED = 18361
BLAST_FURNACE_SEED = 18362
CHEST_SEED = 14232
INVENTORY_SEED = 14233
HOPPER_SEED = 14234
DISPENSER_SEED = 14235
SHULKER_SEED = 14236
CREATIVE_SEED = 14237
CRAFTING_TABLE_SEED = 18371
SMITHING_SEED = 18372
ANVIL_SEED = 18373
TAB_SEED = 14240
# A tab is 26 x 32; vanilla draws column c's from tab sprite c + 1, a top tab 28 above the panel and a bottom one 4 above its
# foot, so a tab's last (or first) four rows lie over the panel's frame. Column 0 stands on the panel's left edge, column 6 on its
# right. An unselected tab sits behind the panel and stands two rows shorter.
TAB_WIDTH = 26
TAB_HEIGHT = 32
TAB_OVERLAP = 4
TAB_COLUMNS = 7
SCROLLER = (12, 15)


def palette() -> dict[str, tuple[int, int, int, int]]:
    """Every palette colour as name -> RGBA, a ramp's shades as name.index."""
    colours = json.loads(PALETTE.read_text())["colours"]
    out = {}
    for name, value in colours.items():
        for i, hexcode in enumerate(value if isinstance(value, list) else [value]):
            rgb = tuple(int(hexcode[k:k + 2], 16) for k in (1, 3, 5))
            out[f"{name}.{i}" if isinstance(value, list) else name] = (*rgb, 255)
    return out


C = palette()


def fill(canvas: Canvas, x: int, y: int, w: int, h: int, colour: str) -> None:
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            canvas.put(xx, yy, C[colour])


def panel(canvas: Canvas, height: int, seed: int, width: int = WIDTH) -> None:
    """The enamel face in a steel frame: a dark outline, a bevelled steel band, a brass rivet at each corner."""
    rng = Rng(seed)
    fill(canvas, 0, 0, width, height, "steel.0")
    fill(canvas, 1, 1, width - 2, height - 2, "steel.3")
    fill(canvas, 1, 1, width - 2, 1, "steel.5")
    fill(canvas, 1, 1, 1, height - 2, "steel.5")
    fill(canvas, 1, height - 2, width - 2, 1, "steel.1")
    fill(canvas, width - 2, 1, 1, height - 2, "steel.1")
    for y in range(FRAME, height - FRAME):
        for x in range(FRAME, width - FRAME):
            canvas.put(x, y, C["enamel.2"] if rng.unit() > 0.03 else C["enamel.1"])
    fill(canvas, FRAME - 1, FRAME - 1, width - 2 * FRAME + 2, 1, "steel.1")
    fill(canvas, FRAME - 1, FRAME - 1, 1, height - 2 * FRAME + 2, "steel.1")
    for x, y in ((0, 0), (width - 1, 0), (0, height - 1), (width - 1, height - 1)):
        canvas.put(x, y, (0, 0, 0, 0))
    for x, y in ((1, 1), (width - 3, 1), (1, height - 3), (width - 3, height - 3)):
        canvas.put(x, y, C["brass.5"])
        canvas.put(x + 1, y, C["brass.4"])
        canvas.put(x, y + 1, C["brass.4"])
        canvas.put(x + 1, y + 1, C["brass.2"])


def well(canvas: Canvas, x: int, y: int, size: int = SLOT, height: int | None = None, inside: str = "steel.4",
         edge: str = "steel.1") -> None:
    """A sunken slot: edge-dark at the top and left, light at the bottom and right, steel inside. Its item draws at (x+1, y+1). A
    well of another height (a scroll track, a search box, the player's window) takes height."""
    tall = size if height is None else height
    fill(canvas, x, y, size, tall, inside)
    fill(canvas, x, y, size - 1, 1, edge)
    fill(canvas, x, y, 1, tall - 1, edge)
    fill(canvas, x + 1, y + tall - 1, size - 1, 1, "enamel.3")
    fill(canvas, x + size - 1, y + 1, 1, tall - 1, "enamel.3")


def inventory(canvas: Canvas, top: int, left: int = COLUMN_X) -> None:
    for row in range(3):
        for column in range(COLUMNS):
            well(canvas, left + column * SLOT, top + row * SLOT)
    for column in range(COLUMNS):
        well(canvas, left + column * SLOT, top + 3 * SLOT + HOTBAR_GAP)


# The firebox grate the flame fills, 14 x 14, and the arrow the burn fills, 24 x 16: '#' is drawn, '.' left as it is.
GRATE = [
    "..............",
    "......##......",
    ".....####.....",
    "....##..##....",
    "....#....#....",
    "...##....##...",
    "...#......#...",
    "..##......##..",
    "..#........#..",
    "..##########..",
    "..............",
    ".############.",
    ".#.#.#..#.#.#.",
    ".############.",
]


def _arrow() -> list[str]:
    """A shaft four rows thick and a head that widens back from its point, in a 24 x 16 box."""
    rows = []
    for y in range(16):
        row = ""
        for x in range(24):
            shaft = 1 <= x <= 14 and 6 <= y <= 9
            head = 14 <= x <= 22 and 1 <= y <= 14 and (22 - x) >= abs(y - 7.5) - 0.5
            row += "#" if shaft or head else "."
        rows.append(row)
    return rows


ARROW_SHAPE = _arrow()


def _small_arrow() -> list[str]:
    """The crafting grid's arrow: a shaft three rows thick and a head that widens back from its point, in its box."""
    width, height = SMALL_ARROW_SIZE
    tip = width - 1
    middle = height // 2
    rows = []
    for y in range(height):
        row = ""
        for x in range(width):
            shaft = 0 <= x <= 9 and middle - 1 <= y <= middle + 1
            head = 9 <= x <= tip and (tip - x) >= abs(y - middle) - 0.5
            row += "#" if shaft or head else "."
        rows.append(row)
    return rows


SMALL_ARROW = _small_arrow()

# The anvil's plus, 13 x 13 with arms three wide, as vanilla's anvil.png draws its own.
PLUS = ["#############" if 5 <= y <= 7 else ".....###....." for y in range(13)]

# The workstations' icons in the top left, as vanilla draws a hammer there: the anvil's riveted sledge with a brass-banded haft, and
# the smithing table's spanner. h head, l its lit edge, d its shade, r a rivet, w the haft, b a brass band.
ICON_COLOURS = {"h": "steel.4", "l": "steel.6", "d": "steel.1", "r": "brass.5", "w": "timber.3", "k": "timber.1", "b": "brass.4",
                "o": "steel.0"}
ICONS = {
    "hammer": [
        "oooooooooooooooooo",
        "ollllllllllllllldo",
        "olhhhhhhhhhhhhhhdo",
        "olhrhhhhhhhhhhrhdo",
        "olhhhhhhhhhhhhhhdo",
        "olhhhhhhhhhhhhhhdo",
        "olhrhhhhhhhhhhrhdo",
        "oldddddddddddddddo",
        "oooooooobbbooooooo",
        "........obbo......",
        "........owko......",
        "........owko......",
        "........owko......",
        "........owko......",
        "........obbo......",
        "........owko......",
        "........owko......",
        "........owko......",
        "........owko......",
        "........obbo......",
        "........oooo......",
    ],
    "spanner": [
        "..........oooo......",
        ".........olllo......",
        "........olhhdo..oo..",
        "........olhdo..oldo.",
        "........olho..olhdo.",
        "........olhooolhhdo.",
        ".......olhhhhhhhdo..",
        "......olhhhhhhhdo...",
        ".....olhhrhhdddo....",
        "....olhhhhhdooo.....",
        "...olhhhhdo.........",
        "..olhhhhdo..........",
        ".olhhhhdo...........",
        "olhhhhdo............",
        "ohhhhdo.............",
        "ohhhdo..............",
        "oddoo...............",
        "ooo.................",
    ],
}


def shape(canvas: Canvas, rows: list[str], x: int, y: int, colour) -> None:
    for dy, row in enumerate(rows):
        for dx, ch in enumerate(row):
            if ch != ".":
                canvas.put(x + dx, y + dy, colour(dx, dy) if callable(colour) else C[colour])


def furnace_panel(seed: int) -> Canvas:
    """The furnace's screen, which the smoker and blast furnace share with their own enamel seed."""
    canvas = Canvas.blank(SHEET, SHEET)
    panel(canvas, FURNACE_HEIGHT, seed)
    for x, y in FURNACE_SLOTS:
        well(canvas, x, y)
    well(canvas, *RESULT, size=26)
    shape(canvas, GRATE, *FLAME, "steel.5")
    shape(canvas, ARROW_SHAPE, *ARROW, "steel.5")
    inventory(canvas, FURNACE_INVENTORY_Y)
    return canvas


@dataclass(frozen=True)
class Screen:
    """A screen's panel as data: its size and enamel seed, the single wells (slot corners), the rows of nine (each row's first
    corner), the wells of other shapes (x, y, width, height, inside, edge), the player's rows and hotbar (their top, or None) and
    the extras some screens draw: the crafting arrow, the workstations' long arrow, plus and icon, and the destroy slot."""

    height: int
    seed: int
    inventory_y: int | None
    slots: tuple[tuple[int, int], ...] = ()
    rows: tuple[tuple[int, int], ...] = ()
    shaped: tuple[tuple[int, int, int, int, str, str], ...] = ()
    arrow: tuple[int, int] | None = None
    long_arrow: tuple[int, int] | None = None
    plus: tuple[int, int] | None = None
    icon: tuple[str, int, int] | None = None
    destroy: tuple[int, int] | None = None
    width: int = WIDTH
    left: int = COLUMN_X


def _player_window(x: int, y: int, w: int, h: int) -> tuple[int, int, int, int, str, str]:
    """The dark window the player's figure stands in, sunk like a well with a darker edge."""
    return x, y, w, h, "steel.2", "steel.0"


def _rows(x: int, top: int, count: int) -> tuple[tuple[int, int], ...]:
    """The first corner of each of count rows of nine wells, one slot apart, from (x, top)."""
    return tuple((x, top + SLOT * row) for row in range(count))


def _creative_grid(*shaped: tuple[int, int, int, int, str, str]) -> Screen:
    """A creative item tab: five rows of nine, the hotbar and the scroll track, and any other well (the search box)."""
    rows = _rows(CREATIVE_COLUMN_X, CREATIVE_ROWS_Y, CREATIVE_GRID_ROWS)
    return Screen(CREATIVE_HEIGHT, CREATIVE_SEED, None, rows=(*rows, (CREATIVE_COLUMN_X, CREATIVE_HOTBAR_Y)),
                  shaped=((*SCROLL_TRACK, "steel.4", "steel.1"), *shaped), width=CREATIVE_WIDTH)


SCREENS = {
    "generic_54": Screen(CHEST_HEIGHT, CHEST_SEED, CHEST_INVENTORY_Y, rows=_rows(COLUMN_X, CHEST_TOP_Y, CHEST_ROWS)),
    "inventory": Screen(FURNACE_HEIGHT, INVENTORY_SEED, FURNACE_INVENTORY_Y, slots=(*ARMOUR, OFFHAND, *CRAFTING, CRAFTING_RESULT),
                        shaped=(_player_window(*PLAYER_WINDOW),), arrow=CRAFTING_ARROW),
    "hopper": Screen(HOPPER_HEIGHT, HOPPER_SEED, HOPPER_INVENTORY_Y, slots=HOPPER_SLOTS),
    "dispenser": Screen(FURNACE_HEIGHT, DISPENSER_SEED, FURNACE_INVENTORY_Y, slots=DISPENSER_SLOTS),
    "shulker_box": Screen(FURNACE_HEIGHT, SHULKER_SEED, FURNACE_INVENTORY_Y,
                          rows=_rows(COLUMN_X, CHEST_TOP_Y, SHULKER_ROWS)),
    "crafting_table": Screen(FURNACE_HEIGHT, CRAFTING_TABLE_SEED, FURNACE_INVENTORY_Y, slots=CRAFTING_TABLE_GRID,
                             shaped=((*CRAFTING_TABLE_RESULT, 26, 26, "steel.4", "steel.1"),), long_arrow=CRAFTING_TABLE_ARROW),
    "smithing": Screen(FURNACE_HEIGHT, SMITHING_SEED, FURNACE_INVENTORY_Y, slots=SMITHING_SLOTS, long_arrow=SMITHING_ARROW,
                       icon=("spanner", *SMITHING_ICON)),
    "anvil": Screen(FURNACE_HEIGHT, ANVIL_SEED, FURNACE_INVENTORY_Y, slots=ANVIL_SLOTS,
                    shaped=((*NAME_FIELD, "steel.2", "steel.1"),), long_arrow=ANVIL_ARROW, plus=ANVIL_PLUS,
                    icon=("hammer", *ANVIL_ICON)),
    "creative_inventory/tab_items": _creative_grid(),
    "creative_inventory/tab_item_search": _creative_grid((*SEARCH_BOX, "steel.2", "steel.1")),
    "creative_inventory/tab_inventory": Screen(CREATIVE_HEIGHT, CREATIVE_SEED, CREATIVE_INVENTORY_Y,
                                               slots=(*CREATIVE_ARMOUR, CREATIVE_OFFHAND),
                                               shaped=(_player_window(*CREATIVE_WINDOW),), destroy=DESTROY,
                                               width=CREATIVE_WIDTH, left=CREATIVE_COLUMN_X),
}


def screen_panel(screen: Screen) -> Canvas:
    canvas = Canvas.blank(SHEET, SHEET)
    panel(canvas, screen.height, screen.seed, screen.width)
    for x, y in screen.slots:
        well(canvas, x, y)
    for x, y in screen.rows:
        for column in range(COLUMNS):
            well(canvas, x + column * SLOT, y)
    for x, y, w, h, inside, edge in screen.shaped:
        well(canvas, x, y, w, h, inside, edge)
    if screen.arrow is not None:
        shape(canvas, SMALL_ARROW, *screen.arrow, "steel.5")
    if screen.long_arrow is not None:
        shape(canvas, ARROW_SHAPE, *screen.long_arrow, "steel.5")
    if screen.plus is not None:
        shape(canvas, PLUS, *screen.plus, "steel.5")
    if screen.icon is not None:
        name, x, y = screen.icon
        shape(canvas, ICONS[name], x, y, lambda dx, dy, rows=ICONS[name]: C[ICON_COLOURS[rows[dy][dx]]])
    if screen.inventory_y is not None:
        inventory(canvas, screen.inventory_y, screen.left)
    if screen.destroy is not None:
        destroy(canvas, *screen.destroy)
    return canvas


def destroy(canvas: Canvas, x: int, y: int) -> None:
    """The slot that destroys what is dropped in it: a well in the Company's red with a dark cross."""
    well(canvas, x, y, inside="company.1")
    far = CROSS_INSET + CROSS_LENGTH - 1
    for i in range(CROSS_LENGTH):
        for dx, dy in ((CROSS_INSET + i, CROSS_INSET + i), (far - i, CROSS_INSET + i)):
            canvas.put(x + dx, y + dy, C["steel.0"])
            canvas.put(x + dx + 1, y + dy, C["steel.0"])


def framed(width: int, height: int, inside, face: str, seed: int) -> Canvas:
    """A shape's steel frame drawn by its depth from the edge, as the panel's is: an outline, a band lit where the outside lies above
    or to the left and shaded where it lies below or to the right, and the face within. inside(x, y) says whether a point, which may
    lie past the canvas, is in the shape, so a tab joined to the panel frames the join as one outline."""
    canvas = Canvas.blank(width, height)
    rng = Rng(seed)

    def reach(x: int, y: int, dx: int, dy: int) -> int:
        for k in range(1, FRAME + 1):
            if not inside(x + dx * k, y + dy * k):
                return k
        return FRAME + 1

    for y in range(height):
        for x in range(width):
            if not inside(x, y):
                continue
            depth = next((k for k in range(1, FRAME + 1) if any(
                not inside(x + dx, y + dy) for dx in range(-k, k + 1) for dy in range(-k, k + 1))), FRAME + 1)
            if depth > FRAME:
                canvas.put(x, y, C[face] if rng.unit() > 0.03 else C["enamel.1" if face == "enamel.2" else "enamel.0"])
                continue
            if min(reach(x, y, 1, 0), reach(x, y, 0, 1)) <= depth:
                lit = False
            elif min(reach(x, y, -1, 0), reach(x, y, 0, -1)) <= depth:
                lit = True
            else:
                lit = not inside(x - depth, y - depth)
            canvas.put(x, y, C[{1: "steel.0", 2: "steel.5" if lit else "steel.1", 3: "steel.3",
                                4: "steel.1" if lit else "steel.3"}[depth]])
    return canvas


def tab(top: bool, selected: bool, column: int) -> Canvas:
    """A creative tab. A selected one opens into the panel: its face runs on into the panel's and the panel's frame turns up (or down)
    its sides; on the panel's edge columns the tab's outer side is the panel's own side."""
    short = 0 if selected else 2
    first, last = (short, TAB_HEIGHT - 1) if top else (0, TAB_HEIGHT - 1 - short)
    corners = {(0, first), (TAB_WIDTH - 1, first)} if top else {(0, last), (TAB_WIDTH - 1, last)}
    left = 0 if column == 0 else -CREATIVE_WIDTH
    right = TAB_WIDTH - 1 if column == TAB_COLUMNS - 1 else CREATIVE_WIDTH

    def inside(x: int, y: int) -> bool:
        in_tab = 0 <= x < TAB_WIDTH and first <= y <= last and (x, y) not in corners
        if not selected:
            return in_tab
        in_panel = left <= x <= right and (y >= TAB_HEIGHT - TAB_OVERLAP if top else y < TAB_OVERLAP)
        return in_tab or in_panel

    return framed(TAB_WIDTH, TAB_HEIGHT, inside, "enamel.2" if selected else "enamel.1", TAB_SEED + column)


def scroller(enabled: bool) -> Canvas:
    """The scroll handle: a steel block lit at the top and left with grip ridges, dark steel when there is nothing to scroll."""
    w, h = SCROLLER
    canvas = Canvas.blank(w, h)
    body, ridge = ("steel.5", "steel.3") if enabled else ("steel.3", "steel.2")
    fill(canvas, 0, 0, w, h, "steel.1")
    fill(canvas, 0, 0, w - 1, h - 1, "steel.6" if enabled else "steel.4")
    fill(canvas, 1, 1, w - 2, h - 2, body)
    for y in range(2, h - 2, 2):
        fill(canvas, 2, y, w - 4, 1, ridge)
    return canvas


def _glyph(rows: list[str]) -> list[str]:
    """A hint drawn short: every row padded to 16 and the rows to 16, all '.' where nothing is drawn."""
    rows = [row or "." * 16 for row in rows]
    return rows + ["." * 16] * (16 - len(rows))


# The outlines an empty armour, offhand or smithing template slot shows, 16 x 16, in light steel so they read on the dark wells: a
# suit helmet with its visor, a suit's torso, its trousers, its boots, a riveted plate for the offhand, and the two template plates
# the smithing table's empty template slot cycles through, one with a trim's chevrons and one with an upgrade's arrow, and what its
# base and addition slots cycle through once a template is in: the tools and the spear, the ingot and the six trim materials.
SLOT_HINTS = {
    "helmet": [
        "................",
        "................",
        ".....######.....",
        "...##......##...",
        "..#..........#..",
        "..#.########.#..",
        "..#.#......#.#..",
        "..#.#......#.#..",
        "..#.########.#..",
        "..#..........#..",
        "..##........##..",
        "...##########...",
        "....#......#....",
        "....########....",
        "................",
        "................",
    ],
    "chestplate": [
        "................",
        "...###....###...",
        "..#...####...#..",
        ".#............#.",
        ".#..#......#..#.",
        ".#..#......#..#.",
        ".####......####.",
        "....#......#....",
        "....#......#....",
        "....#..##..#....",
        "....#......#....",
        "....#......#....",
        "....########....",
        "................",
        "................",
        "................",
    ],
    "leggings": [
        "................",
        "...##########...",
        "...#........#...",
        "...##########...",
        "...#........#...",
        "...#...##...#...",
        "...#..#..#..#...",
        "...#..#..#..#...",
        "...#..#..#..#...",
        "...#..#..#..#...",
        "...#..#..#..#...",
        "..##..#..#..##..",
        "..#...#..#...#..",
        "..#####..#####..",
        "................",
        "................",
    ],
    "boots": [
        "................",
        "................",
        "....###..###....",
        "....#.#..#.#....",
        "....#.#..#.#....",
        "....#.#..#.#....",
        "....#.#..#.#....",
        "....#.#..#.#....",
        "...##.#..#.##...",
        "..#...#..#...#..",
        ".#....#..#....#.",
        ".######..######.",
        ".#....#..#....#.",
        ".######..######.",
        "................",
        "................",
    ],
    "shield": [
        "................",
        "..############..",
        "..#..........#..",
        "..#.#......#.#..",
        "..#..........#..",
        "..#..........#..",
        "..#..........#..",
        "..#..........#..",
        "...#........#...",
        "...#........#...",
        "....#......#....",
        ".....#....#.....",
        "......#..#......",
        ".......##.......",
        "................",
        "................",
    ],
    "sword": _glyph(['', '............###.', '...........#..#.', '..........#..#..', '.........#..#...', '........#..#....', '.......#..#.....', '..#...#..#......', '..##.#..#.......', '...##..#........', '....###.........', '...#.##.........', '..#...##........', '.#.#...#........', '.##.............']),
    "pickaxe": _glyph(['', '....######......', '...#......##....', '....####....#...', '........#...#...', '.......#.#...#..', '......#.#.#..#..', '.....#.#...#.#..', '....#.#.....##..', '...#.#..........', '..#.#...........', '.#.#............', '.##.............']),
    "axe": _glyph(['', '........###.....', '.......#...#....', '......#.....#...', '.....#..##...#..', '......##.##..#..', '.......#..####..', '......#.#.......', '.....#.#........', '....#.#.........', '...#.#..........', '..#.#...........', '.#.#............', '.##.............']),
    "hoe": _glyph(['', '.......#####....', '......#....#....', '......####.#....', '........#.#.....', '.......#.#......', '......#.#.......', '.....#.#........', '....#.#.........', '...#.#..........', '..#.#...........', '.#.#............', '.##.............']),
    "shovel": _glyph(['', '..........###...', '.........#...#..', '........#.....#.', '........#.....#.', '.........#...#..', '........#.###...', '.......#.#......', '......#.#.......', '.....#.#........', '....#.#.........', '..##.#..........', '.#..#...........', '.#.#............', '..#.............']),
    "spear": _glyph(['', '.............##.', '............#.#.', '...........#..#.', '..........#..#..', '.........#.##...', '........#.#.....', '.......#.#......', '......#.#.......', '.....#.#........', '....#.#.........', '...#.#..........', '..#.#...........', '.#.#............', '.##.............']),
    "ingot": _glyph(['', '', '', '', '.....######.....', '....#......#....', '...#........#...', '..#..........#..', '.##############.', '.#............#.', '.##############.']),
    "redstone_dust": _glyph(['', '', '......#.........', '....#...#.......', '.......#..#.....', '...#..###...#...', '....#.#.#.#.....', '..#..###..#.....', '......#..#...#..', '...#.....#......', '.....#.#....#...', '........#.......', '....#.......#...']),
    "lapis_lazuli": _glyph(['', '', '.....#####......', '....#.....#.....', '...#.......##...', '...#.........#..', '..#..........#..', '..#.........#...', '..#.........#...', '...#.......#....', '....##....#.....', '......####......']),
    "quartz": _glyph(['', '......#.........', '.....#.#....#...', '.....#.#...#.#..', '....#...#..#.#..', '....#...#.#...#.', '....#...#.#...#.', '....#...#.#...#.', '....#...##....#.', '....#...#.....#.', '....#####.#####.']),
    "diamond": _glyph(['', '', '....########....', '...#..#..#..#...', '..#..#....#..#..', '.##############.', '..#...#..#...#..', '...#...##...#...', '....#..##..#....', '.....#.##.#.....', '......####......', '.......##.......']),
    "emerald": _glyph(['', '......####......', '.....#....#.....', '....#.####.#....', '...#.#....#.#...', '...#.#....#.#...', '...#.#....#.#...', '...#.#....#.#...', '...#.#....#.#...', '....#.####.#....', '.....#....#.....', '......####......']),
    "amethyst_shard": _glyph(['', '........#.......', '.......#.#......', '......#...#.....', '......#...#.#...', '.....#...#.#.#..', '.....#...#.#..#.', '....#...#...#.#.', '....#...#....#..', '...#...#....#...', '...#####.####...']),
    "smithing_template_armor_trim": [
        "................",
        "...##########...",
        "..#..........#..",
        "..#.#......#.#..",
        "..#..........#..",
        "..#.#......#.#..",
        "..#..#....#..#..",
        "..#...#..#...#..",
        "..#....##....#..",
        "..#.#......#.#..",
        "..#..#....#..#..",
        "..#...#..#...#..",
        "..#....##....#..",
        "..#..........#..",
        "...##########...",
        "................",
    ],
    "smithing_template_netherite_upgrade": [
        "................",
        "...##########...",
        "..#..........#..",
        "..#.#......#.#..",
        "..#....##....#..",
        "..#...####...#..",
        "..#..##..##..#..",
        "..#.##....##.#..",
        "..#....##....#..",
        "..#....##....#..",
        "..#....##....#..",
        "..#....##....#..",
        "..#.#......#.#..",
        "..#..........#..",
        "...##########...",
        "................",
    ],
}


def slot_hint(name: str) -> Canvas:
    canvas = Canvas.blank(16, 16)
    shape(canvas, SLOT_HINTS[name], 0, 0, "steel.6")
    return canvas


def name_field(enabled: bool) -> Canvas:
    """The anvil's name field: a dark sunken well, since vanilla draws the name in white; darker still while there is nothing to
    name."""
    width, height = NAME_FIELD[2:]
    canvas = Canvas.blank(width, height)
    well(canvas, 0, 0, width, height, "steel.2" if enabled else "steel.1", "steel.0")
    return canvas


def refused() -> Canvas:
    """The cross vanilla draws over the arrow when the anvil or smithing table refuses: two red strokes, two pixels wide, on a clear
    sprite, so the panel's arrow shows through."""
    width, height = ERROR_SIZE
    canvas = Canvas.blank(width, height)
    for i in range(14):
        for dx, dy in ((7 + i, 3 + i), (20 - i, 3 + i)):
            canvas.put(dx, dy, C["signal.3"])
            canvas.put(dx + 1, dy, C["signal.2"])
    return canvas


def lit_progress() -> Canvas:
    """The fire in the grate, hottest at its foot; the screen shows it from the bottom up as the fuel burns down."""
    canvas = Canvas.blank(14, 14)
    ramp = ["lavaglow.5", "lavaglow.4", "lavaglow.3", "lavaglow.2"]
    shape(canvas, GRATE, 0, 0, lambda dx, dy: C[ramp[min(3, (13 - dy) // 3)]] if dy < 10 else C["lavaglow.3"])
    for y in range(3, 9):
        for x in range(5, 9):
            if GRATE[y][x] == "." and abs(x - 6.5) < (y - 1) / 2:
                canvas.put(x, y, C["lavaglow.4"] if y > 5 else C["lavaglow.5"])
    return canvas


def burn_progress() -> Canvas:
    """The arrow in brass, which the screen fills from the left as the item cooks."""
    canvas = Canvas.blank(24, 16)
    shape(canvas, ARROW_SHAPE, 0, 0, lambda dx, dy: C["brass.5"] if dy < 8 else C["brass.4"])
    return canvas


# The three furnace screens and their enamel seeds: each has its own panel, flame and arrow files, drawn alike.
FURNACES = {"furnace": FURNACE_SEED, "smoker": SMOKER_SEED, "blast_furnace": BLAST_FURNACE_SEED}


def outputs() -> dict[Path, Canvas]:
    return {
        **{GUI / f"container/{name}.png": furnace_panel(seed) for name, seed in FURNACES.items()},
        **{GUI / f"sprites/container/{name}/lit_progress.png": lit_progress() for name in FURNACES},
        **{GUI / f"sprites/container/{name}/burn_progress.png": burn_progress() for name in FURNACES},
        **{GUI / f"container/{name}.png": screen_panel(screen) for name, screen in SCREENS.items()},
        **{GUI / f"sprites/container/slot/{name}.png": slot_hint(name) for name in SLOT_HINTS},
        GUI / "sprites/container/anvil/text_field.png": name_field(True),
        GUI / "sprites/container/anvil/text_field_disabled.png": name_field(False),
        **{GUI / f"sprites/container/{name}/error.png": refused() for name in ("anvil", "smithing")},
        GUI / "sprites/container/creative_inventory/scroller.png": scroller(True),
        GUI / "sprites/container/creative_inventory/scroller_disabled.png": scroller(False),
        **{GUI / f"sprites/container/creative_inventory/tab_{row}_{state}_{column + 1}.png":
           tab(row == "top", state == "selected", column)
           for row in ("top", "bottom") for state in ("selected", "unselected") for column in range(TAB_COLUMNS)},
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="write nothing; exit 1 listing every file that differs")
    args = parser.parse_args()
    stale = []
    for path, canvas in outputs().items():
        body = pngio.encode(canvas.to_rgba())
        if pngio.stale(path, body):
            stale.append(path)
            if not args.check:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(body)
    if args.check and stale:
        print("containers: out of date:", *(p.relative_to(ROOT).as_posix() for p in stale), sep="\n  ")
        return 1
    print(f"containers: {len(stale)} file(s) {'stale' if args.check else 'written'}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
