#!/usr/bin/env python3
"""Draws the Company look of the vanilla furnace and chest screens (#1421, ADR 0134): the panels and the furnace's flame and arrow.

Usage: tools/py tools/textures/containers.py [--check]

Writes four vanilla GUI textures into the mod's assets/minecraft/textures/gui/, each drawn fresh from tools/textures/palette.json:
an enamel panel in a riveted steel frame, steel slot wells, and a firebox grate and arrow that the lit sprites fill in. The slots,
the flame and the arrow sit where vanilla's screens put them (FurnaceScreen, ContainerScreen), so nothing moves; the labels vanilla
draws in dark grey stay readable on the light enamel. generic_54 serves every chest-like screen (chest, double chest, barrel,
ender chest, minecart chest), which ContainerScreen cuts from it: the top (17 plus 18 a row) and the bottom 96 rows from v=126,
so the frame runs the same down its whole height and the cut never shows.

A file whose pixels already match is not rewritten. --check writes nothing and exits 1, listing every file that differs.
Standard library only.
"""
import argparse
import json
import sys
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


def panel(canvas: Canvas, height: int, seed: int) -> None:
    """The enamel face in a steel frame: a dark outline, a bevelled steel band, a brass rivet at each corner."""
    rng = Rng(seed)
    fill(canvas, 0, 0, WIDTH, height, "steel.0")
    fill(canvas, 1, 1, WIDTH - 2, height - 2, "steel.3")
    fill(canvas, 1, 1, WIDTH - 2, 1, "steel.5")
    fill(canvas, 1, 1, 1, height - 2, "steel.5")
    fill(canvas, 1, height - 2, WIDTH - 2, 1, "steel.1")
    fill(canvas, WIDTH - 2, 1, 1, height - 2, "steel.1")
    for y in range(FRAME, height - FRAME):
        for x in range(FRAME, WIDTH - FRAME):
            canvas.put(x, y, C["enamel.2"] if rng.unit() > 0.03 else C["enamel.1"])
    fill(canvas, FRAME - 1, FRAME - 1, WIDTH - 2 * FRAME + 2, 1, "steel.1")
    fill(canvas, FRAME - 1, FRAME - 1, 1, height - 2 * FRAME + 2, "steel.1")
    for x, y in ((0, 0), (WIDTH - 1, 0), (0, height - 1), (WIDTH - 1, height - 1)):
        canvas.put(x, y, (0, 0, 0, 0))
    for x, y in ((1, 1), (WIDTH - 3, 1), (1, height - 3), (WIDTH - 3, height - 3)):
        canvas.put(x, y, C["brass.5"])
        canvas.put(x + 1, y, C["brass.4"])
        canvas.put(x, y + 1, C["brass.4"])
        canvas.put(x + 1, y + 1, C["brass.2"])


def well(canvas: Canvas, x: int, y: int, size: int = SLOT) -> None:
    """A sunken slot: dark at the top and left, light at the bottom and right, steel inside. Its item draws at (x+1, y+1)."""
    fill(canvas, x, y, size, size, "steel.4")
    fill(canvas, x, y, size - 1, 1, "steel.1")
    fill(canvas, x, y, 1, size - 1, "steel.1")
    fill(canvas, x + 1, y + size - 1, size - 1, 1, "enamel.3")
    fill(canvas, x + size - 1, y + 1, 1, size - 1, "enamel.3")


def inventory(canvas: Canvas, top: int) -> None:
    for row in range(3):
        for column in range(COLUMNS):
            well(canvas, COLUMN_X + column * SLOT, top + row * SLOT)
    for column in range(COLUMNS):
        well(canvas, COLUMN_X + column * SLOT, top + 3 * SLOT + HOTBAR_GAP)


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
            head = 14 <= x <= 22 and y >= 1 and y <= 14 and (22 - x) >= abs(y - 7.5) - 0.5
            row += "#" if shaft or head else "."
        rows.append(row)
    return rows


ARROW_SHAPE = _arrow()


def shape(canvas: Canvas, rows: list[str], x: int, y: int, colour) -> None:
    for dy, row in enumerate(rows):
        for dx, ch in enumerate(row):
            if ch == "#":
                canvas.put(x + dx, y + dy, colour(dx, dy) if callable(colour) else C[colour])


def furnace_panel() -> Canvas:
    canvas = Canvas.blank(SHEET, SHEET)
    panel(canvas, FURNACE_HEIGHT, 14231)
    for x, y in FURNACE_SLOTS:
        well(canvas, x, y)
    well(canvas, *RESULT, size=26)
    shape(canvas, GRATE, *FLAME, "steel.5")
    shape(canvas, ARROW_SHAPE, *ARROW, "steel.5")
    inventory(canvas, FURNACE_INVENTORY_Y)
    return canvas


def chest_panel() -> Canvas:
    canvas = Canvas.blank(SHEET, SHEET)
    panel(canvas, CHEST_HEIGHT, 14232)
    for row in range(CHEST_ROWS):
        for column in range(COLUMNS):
            well(canvas, COLUMN_X + column * SLOT, CHEST_TOP_Y + row * SLOT)
    inventory(canvas, CHEST_INVENTORY_Y)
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


def outputs() -> dict[Path, Canvas]:
    return {
        GUI / "container/furnace.png": furnace_panel(),
        GUI / "container/generic_54.png": chest_panel(),
        GUI / "sprites/container/furnace/lit_progress.png": lit_progress(),
        GUI / "sprites/container/furnace/burn_progress.png": burn_progress(),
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
