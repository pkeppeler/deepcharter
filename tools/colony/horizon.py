"""The town's silhouette from the Haul Road (#2200): the town as built, seen from the west, cut into rectangles for the
client to draw on the horizon, far past the reach of the game's own chunks (client/colony/TownSilhouette).

It is projected from the pieces themselves, so it changes when the town does. A rectangle is [u0, y0, u1, y1] in blocks,
exclusive at the high end: u runs south from the pad's centre and y up from the pad's ground, so it reads as a viewer
looking east sees it. `lit` holds the lamps the town's power switches, which shine once the fuse is in. The colours are
this file's art: a resource pack restyles the whole drawing by replacing it.
"""
import math

import preview

# How the drawing is drawn, all of it this file's art. Colours are ARGB. `grow` lists [blocks from the town, times life
# size] that the drawing passes through, between straight lines, from life size where the real town takes over: it grows
# faster than distance alone would make it, and never shrinks as a player comes on. `near` and `fade` are the distance
# at which it is gone and the blocks over which it goes. `glow` is the low rust light behind the shape, which the shape
# reads dark against: brightest on the ground at the shape's own middle and gone `radii` (to each side, up) from
# there, one falloff with no edge, and carried `depth` under the ground. `candle` is the chapel's, the one light the dark town shows: its size is a share of the drawing's distance, so
# it stays about a pixel. `lamp` is a lit lamp's side in blocks.
ART = {"color": "#FF040102", "litColor": "#FFE89A3C", "grow": [[400, 1.9], [600, 1.75], [820, 1.5]],
       "near": 50, "fade": 50, "lamp": 0.7,
       "glow": {"color": "#FF6C3221", "radii": [130, 65], "depth": 24},
       "candle": {"color": "#FFFFC46A", "size": 0.0028}}
HALF, HEIGHT = 40, 40
# How far the drawing's feet reach under the pad's ground, so it never floats over the edge of the ground a client has.
DEPTH = 24


def _cells(built) -> set[tuple[int, int]]:
    """Every (u, y) square above the ground that some block or display of the town covers."""
    cells = set()
    for _, piece in built.pieces:
        for (_, y, z), (name, _props) in piece.blocks.items():
            if y >= 1 and name not in ("minecraft:light", "minecraft:barrier"):
                cells.add((z, y - 1))
        for display in piece.displays:
            _, boxes = preview.display_boxes(display)
            for corners in boxes:
                zs, ys = [c[2] for c in corners], [c[1] for c in corners]
                for u in range(math.floor(min(zs) + 0.5), math.ceil(max(zs) - 0.5) + 1):
                    for y in range(math.floor(min(ys) - 0.5), math.ceil(max(ys) - 1.5) + 1):
                        cells.add((u, y))
    return {(u, y) for u, y in cells if -HALF <= u < HALF and 0 <= y < HEIGHT}


def rectangles(cells: set[tuple[int, int]]) -> list[list[int]]:
    """The cells as few rectangles: each row's runs, and runs that repeat in the rows above joined to them."""
    left = set(cells)
    found = []
    while left:
        u0, y0 = min(left, key=lambda c: (c[1], c[0]))
        u1 = u0
        while (u1, y0) in left:
            u1 += 1
        y1 = y0 + 1
        while all((u, y1) in left for u in range(u0, u1)):
            y1 += 1
        left -= {(u, y) for u in range(u0, u1) for y in range(y0, y1)}
        found.append([u0, y0, u1, y1])
    return found


def drawing(built, lit: list[tuple[tuple[int, int, int], str, str | None]]) -> dict:
    _, candle_y, candle_z = built.anchors["chapel_candle"]
    cells = _cells(built)
    # A shut building's own lamps wait for its fuse, so the drawing lights only what the gate fuse lights.
    lamps = sorted({(z, y - 1) for (_, y, z), name, building in lit
                    if building is None and name != "minecraft:light" and y >= 1})
    rects = [[u0, -DEPTH if y0 == 0 else y0, u1, y1] for u0, y0, u1, y1 in rectangles(cells)]
    art = {**ART, "candle": {**ART["candle"], "at": [candle_z, candle_y - 1]}}
    return {**art, "rects": rects, "lit": [list(at) for at in lamps if at in cells]}
