"""The crashed supply lander (#471): a Company lander that fell beside the road to town, and the survey derrick's mast it took
down, in the wreck's own coordinates (X east, Y up, Z south; the lander's foot is at X 0, Z 0, and Y 0 is the ground's top block).

It is seen from the road, which runs east and west to its north, so everything that says what it is lies across that view: the
lander leans east with its nose in the air and its feet to the west, its parachute's lines run down from its side to the canopy
on the ground, and the mast lies along the road on the near side, west of it.

The lander is a shape round a leaning axis: each block asks how far up that axis it is and how far off it, so its outline, its
painted bands and its hatch are straight lines at the lean, stepped as evenly as blocks allow.

Everything of it breaks by hand and gives salvage (surface/LanderBlocks), so it uses no block of the colony kit, which does not
break, and no display, which nothing can break. Struts at 45 degrees are blocks of their own.
"""
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from piece import AIR, Piece, State, state  # noqa: E402
from stable_floats import stable  # noqa: E402

SEED = 471
SIN, COS = 0.6, 0.8  # its lean to the east, 37 degrees: the steps of a line at three to four repeat every few blocks
# How far the lander's foot, the middle of its engine bell, stands above the ground block.
FOOT = 5
RADIUS = 4.6
# Blocks up its axis from its foot: the engine bell hangs below, the hull runs straight from SKIRT to SHOULDER, and the nose comes
# to a point at TIP, painted from CAP up.
BELL, SKIRT, SHOULDER, CAP, TIP = -4.0, 0.5, 16.4, 21.4, 25.6
BANDS = ((0.6, 2.0), (17.4, 18.8))  # painted red round the hull
WINDOWS = (11.2, 13.7, 16.2)  # one straight line of round windows up each side
HATCH = (7, 13)  # the rows of the hatch's sill and head
PLUME = (15.5, -2.1, 1.25)  # how far up the axis the soot over the hatch reaches, how far aside of it, and its half width
# The skin is ripped open on these rows, from this far aside of the axis to its edge: from under the hatch up into the pale hull.
TEAR = {4: 4, 5: 3, 6: 3, 7: 4, 8: 4, 9: 4, 10: 4, 11: 4, 12: 4, 13: 4, 14: 2, 15: 2, 16: 2, 17: 3, 18: 4}
GLOW = (6, 9, 12, 15)  # the rows of the tear that the bay's light shows through, between its ribs
HATCH_HALF = 3  # its frame stands this far either side of the axis, one block thick
FACE = 4  # the blocks south and north of the axis that the hull's sides are flat on


def hull(look: str) -> State:
    return state("deepcharter:lander_hull", look=look)


def strut(run: str, paint: str = "steel", heavy: bool = True) -> State:
    return state("deepcharter:lander_strut", run=run, paint=paint, heavy=str(heavy).lower())


def canopy(colour: str, heap: bool) -> State:
    return state("deepcharter:lander_canopy", colour=colour, heap=str(heap).lower())


def crate(facing: str) -> State:
    return state("deepcharter:salvage_crate", facing=facing, cache="0")


def _round(v: float) -> int:
    return math.floor(v + 0.5)


def _lean(u: float, v: float) -> tuple[int, int]:
    """The X and Y of the block v up the lander's axis and u off it, on the side the nose leans to."""
    return _round(u * COS + v * SIN), _round(v * COS - u * SIN) + FOOT


def lander() -> Piece:
    p, rng = Piece("lander"), random.Random(SEED)
    _furrow(p, rng)
    _hull(p, rng)
    _legs(p)
    _canopy(p)
    _spill(p, rng)
    return p


# -------------------------------------------------------------------------------------------------------------- the ground

def _furrow(p: Piece, rng: random.Random) -> None:
    """The trench it ploughed from the west, deeper toward the pit it stands in, scorched, with its earth thrown up either side."""
    for x in range(-24, 10):
        along = min(1.0, (x + 25) / 18) if x < 3 else max(0.0, (10 - x) / 7)
        half, depth = 1.6 + 3.4 * along, 3.2 * along
        for z in range(-9, 10):
            out = abs(z) / half
            if out < 1:
                cut = round(depth * (1 - out * out))
                for y in range(-cut + 1, 1):
                    p.set(x, y, z, AIR)
                p.set(x, -cut, z, state("deepcharter:basalt_outcrop"))
            elif abs(z) < half + 1.6 and along > 0.35:
                p.set(x, 1, z, state("deepcharter:regolith_packed"))
    for _ in range(26):
        x, z = rng.randint(-22, 16), rng.choice((-1, 1)) * rng.randint(7, 8)
        if p.get(x, 0, z) is None and p.get(x, 1, z) is None:
            p.set(x, 1, z, state("deepcharter:regolith_packed"))


# -------------------------------------------------------------------------------------------------------------- the lander

def _radius(v: float) -> float:
    if v < SKIRT:
        return 1.7 + 2.1 * stable(math.pow((SKIRT - v) / (SKIRT - BELL), 0.8))
    if v <= SHOULDER:
        return RADIUS
    return max(0.0, RADIUS * (1 - stable(math.pow((v - SHOULDER) / (TIP - SHOULDER), 1.15))))


def _hatch(x: int, y: int, w: int) -> str:
    """Whether a block of the hull is in the cargo hatch, in the side toward the road: its "frame", the "way" in or "". Its sill and
    head are level and its sides step as the hull's do, so it is four straight edges."""
    sill, head = HATCH
    aside = abs(x - _round((y - FOOT) * SIN / COS))
    if w > -3 or aside > HATCH_HALF or not sill <= y <= head:
        return ""
    return "frame" if aside == HATCH_HALF or y in HATCH else "way"


def _torn(x: int, y: int, w: int) -> bool:
    """Whether the skin is ripped off a block, up the side toward the road from where it dug in."""
    return y in TEAR and w <= -2 and x - _round((y - FOOT) * SIN / COS) >= TEAR[y]


def _soot(rng: random.Random, u: float, v: float, w: int) -> str:
    """How burnt a pale plate is: black at the skirt and up the underside, grey past that, and black again over the hatch."""
    burn = (6.5 - v) / 6 + 0.55 * max(0.0, u / RADIUS) * (1 - v / 10) + rng.uniform(-0.18, 0.18)
    # The bay burnt: a tongue of black up the hull from the hatch's head, clear of the windows, with clean plate either side.
    top, middle, half = PLUME
    if w < 0 and 6 < v < top and abs(u - middle) < half * (top + 2 - v) / (top - 6):
        burn = 1.0 if abs(u - middle) < half * 0.6 else 0.5
    return "scorched" if burn > 0.72 else "sooty" if burn > 0.3 else "pale"


def _hull(p: Piece, rng: random.Random) -> None:
    windows = {(*_lean(0, v), side * FACE) for v in WINDOWS for side in (-1, 1)}
    for x in range(-12, 26):
        for y in range(-6, 30):
            v, u = x * SIN + (y - FOOT) * COS, x * COS - (y - FOOT) * SIN
            if not BELL <= v <= TIP:
                continue
            r = _radius(v)
            for w in range(-5, 6):
                d = stable(math.hypot(u, w))
                if d > r:
                    continue
                # A skin two blocks deep where it slopes, so no corner of it opens.
                skin = d > r - 1.3 or d > _radius(v + 1) - 0.4
                if v < SKIRT:
                    if skin:
                        p.set(x, y, w, hull("pale" if v < BELL + 1.1 else "scorched"))
                elif skin and _torn(x, y, w):
                    # What is left there is every other rib, set back where there is hull behind it.
                    if d <= r - 0.7 and y % 2:
                        p.set(x, y, w, hull("frame"))
                elif skin and _hatch(x, y, w) != "way":
                    look = "porthole" if (x, y, w) in windows else _look(x, y, w, v)
                    p.set(x, y, w, hull(_soot(rng, u, v, w) if look == "pale" else look))
                elif v < SKIRT + 1.3 or y in HATCH or v > SHOULDER - 1.3:
                    p.set(x, y, w, hull("frame"))
                elif HATCH[0] < y < HATCH[1]:
                    _bay(p, rng, (x, y, w), u)
    _lips(p)
    # The light on its nose still burns: without it the red cap is lost in the night, and the hull looks cut off short.
    x, y = _lean(0, TIP)
    p.set(x, y, 0, hull("lamp"))


def _lips(p: Piece) -> None:
    """The torn skin, peeled outward along the near edge of the tear: pale plates that catch the light, with the band's red among
    them. The rows in GLOW show the bay's light behind the ribs."""
    for y, aside in TEAR.items():
        x = _round((y - FOOT) * SIN / COS) + aside
        if HATCH[0] <= y <= HATCH[1]:
            # Beside the hatch the strips curl off the ribs, so its frame stays whole.
            if y % 2 and y < HATCH[1]:
                p.set(x + 1, y, -FACE, hull("pale"))
                p.set(x + 1, y, -FACE - 1, hull("pale"))
        elif p.get(x - 1, y, -FACE) is not None:
            p.set(x - 1, y, -FACE - 1, hull("red" if y < 6 else "pale"))
            if y in (5, 14):
                p.set(x, y, -FACE - 2, hull("red" if y < 6 else "pale"))
        if y in GLOW:
            behind = next((z for z in range(-FACE, 1) if p.get(x, y, z) is not None), None)
            if behind is not None:
                p.set(x, y, behind, hull("lamp"))


def _look(x: int, y: int, w: int, v: float) -> str:
    if _hatch(x, y, w):
        return "hazard"
    if v >= CAP or any(low <= v < high for low, high in BANDS):
        return "red"
    return "pale"


def _bay(p: Piece, rng: random.Random, at, u: float) -> None:
    """The cargo bay, seen through the hatch: crates still on the deck, high enough to show over the sill from the ground, and one lamp
    still burning over them."""
    x, y, w = at
    if y == HATCH[1] - 1 and w == -2 and abs(u) < 0.5:
        p.set(*at, hull("lamp"))
    elif w in (-3, -2) and y == HATCH[0] + 1:
        p.set(*at, hull("frame"))
    elif w == -3 and -2.0 < u < 1.3 and y == HATCH[0] + 2:
        p.set(*at, crate(rng.choice(("north", "south", "east", "west"))))
    elif w > 1 or abs(u) > 2.8:
        p.set(*at, hull("frame"))


SNAPPED = 5  # the row the broken strut ends on


def _legs(p: Piece) -> None:
    """Four legs, each an A of two struts on one foot. The west one hangs in the air where the lander tipped off it, the south one
    stands, the north one has lost the strut under the lean, and the east one has folded under and sticks out of the dirt."""
    # West: out from the stage's upper side, a knee, and its foot on edge.
    x, y = _lean(-5.2, 2.5)
    for z in (-2, 2):
        for i in range(4):
            p.set(x - i, y, z, strut("x"))
        for i in range(4):
            p.set(x - 4 - i, y - 1 - i, z, strut("up_east"))
    _foot_on_edge(p, x - 8, y - 4)
    # North and south: down and out to a foot on the ground.
    for side, run in ((-1, "up_south"), (1, "up_north")):
        for u in (-2, 2):
            x, y = _lean(u, 2.5)
            z = 5 * side
            while y > 1:
                # The strut under the lean on the road's side has snapped: a stub at the hull, and the rest on the ground.
                if p.get(x, y, z) is None and not ((side, u) == (-1, 2) and y < SNAPPED):
                    p.set(x, y, z, strut(run))
                y, z = y - 1, z + side
        _foot(p, _lean(0, 2.5)[0], (_lean(0, 2.5)[1] + 4) * side)
    x, y = _lean(2, 2.5)
    p.set(x + 1, SNAPPED - 1, -5 - (y - SNAPPED) - 1, strut("up_west"))
    for i in range(5):
        p.set(x + 1 + i, 1, -12 + (i > 2), strut("x"))
    # East: folded under, both ends showing.
    for z in (-2, 2):
        for i in range(3):
            p.set(10 + i, 1 + i, z, strut("up_east"))


def _foot(p: Piece, x: int, z: int) -> None:
    for dx in (-2, -1, 0, 1, 2):
        for dz in (-1, 0, 1):
            p.set(x + dx, 1, z + dz, hull("hazard"))


def _foot_on_edge(p: Piece, x: int, y: int) -> None:
    for dy in (-1, 0, 1):
        for dz in (-2, -1, 0, 1, 2):
            p.set(x, y + dy, dz, hull("hazard"))


# The parachute's crown lines meet here, on the ground east of the nose, and its cloth fans out from here toward the road's far end.
HARNESS = (4.6, 11.0)  # where they leave the hull: blocks off its axis and up it
CANOPY = (21, 0)
CANOPY_LENGTH, CANOPY_HALF_ANGLE, CANOPY_TURN = 12.0, 48, -20
GORES = 7


def _canopy(p: Piece) -> None:
    """The parachute, flat on the ground: gores of two colours that run to one point, its hem heaped where the wind left it, and the
    lines from the hull to that point."""
    cx, cz = CANOPY
    reach = math.ceil(CANOPY_LENGTH)
    for x in range(cx, cx + reach + 1):
        for z in range(cz - reach, cz + reach + 1):
            d, turn = stable(math.hypot(x - cx, z - cz)), stable(math.degrees(math.atan2(z - cz, x - cx))) - CANOPY_TURN
            gore = (turn + CANOPY_HALF_ANGLE) / (2 * CANOPY_HALF_ANGLE) * GORES
            if not 0 <= gore < GORES or p.get(x, 0, z) is not None or p.get(x, 1, z) is not None:
                continue
            # Each gore's hem bows out between its seams.
            hem = CANOPY_LENGTH - 1.6 * abs(gore % 1 - 0.5) * 2
            if d <= hem:
                p.set(x, 1, z, canopy("pale" if int(gore) % 2 else "orange", d > hem - 1.5))
    # Bundled up where the lines come down, so they read as its lines and not as stays.
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            d = stable(math.hypot(x - cx, z - cz))
            for y in (1, 2):
                if d < 4.2 - 1.4 * y and p.get(x, 0, z) is None:
                    p.set(x, y, z, canopy("pale" if (x + z) % 4 == 0 else "orange", True))
    # Taut from the hull's underside, clear of the nose, so its point stands out against the sky.
    for z in (-1, 1):
        x, y = _lean(HARNESS[0], HARNESS[1])
        while y > 0:
            if p.get(x, y, z) is None:
                p.set(x, y, z, strut("up_west", heavy=False))
            x, y = x + 1, y - 1


def _spill(p: Piece, rng: random.Random) -> None:
    """Crates that fell from the hatch, on the ground under it."""
    for x, z in ((8, -8), (9, -10), (7, -6), (11, -5)):
        if p.get(x, 1, z) is None and p.get(x, 0, z) is None:
            p.set(x, 1, z, crate(rng.choice(("north", "south", "east", "west"))))
    for x, z, look in ((-4, -10, "pale"), (-3, -10, "pale"), (-4, -11, "pale"), (-3, -11, "hazard"), (10, -7, "pale"), (11, -7, "sooty"), (12, -9, "pale")):
        p.set(x, 1, z, hull(look))


# ---------------------------------------------------------------------------------------------------------------- the mast

MAST_FOOT, MAST_Z = -46, -12
# The mast in sections from its foot: how many blocks wide, how many bays of bracing. Pale rails, with a red collar at each bay.
SECTIONS = ((7, 2), (5, 2), (3, 2))


def mast() -> Piece:
    """The survey derrick's mast, whole but down: four corner rails that step in twice toward the crown, painted by section, open
    between them but for the bracing, with the crown wheel still on its end and its feet torn off the footing."""
    p = Piece("mast")
    x, wheel_at = MAST_FOOT, 0
    for wide, bays in SECTIONS:
        half, inner = wide // 2, wide - 2
        for bay in range(bays):
            _collar(p, x, wide)
            for i in range(1, inner + 1):
                for y in (1, wide):
                    for z in (MAST_Z - half, MAST_Z + half):
                        p.set(x + i, y, z, strut("x", "pale"))
                # One brace across each side of the bay, the other way in the next.
                k = i if bay % 2 else inner + 1 - i
                rise = "up_east" if bay % 2 else "up_west"
                slant = "south_east" if bay % 2 else "north_east"
                for z in (MAST_Z - half, MAST_Z + half):
                    p.set(x + i, 1 + k, z, strut(rise, "pale", False))
                for y in (1, wide):
                    p.set(x + i, y, MAST_Z - half + k, strut(slant, "pale", False))
            x += inner + 1
        wheel_at = x
    _collar(p, wheel_at, 3)
    _wheel(p, wheel_at + 1)
    _feet(p)
    return p


def _collar(p: Piece, x: int, wide: int) -> None:
    half = wide // 2
    for k in range(wide):
        for y in (1, wide):
            p.set(x, y, MAST_Z - half + k, strut("z", "red"))
        for z in (MAST_Z - half, MAST_Z + half):
            if 0 < k < wide - 1:
                p.set(x, 1 + k, z, strut("y", "red"))


def _wheel(p: Piece, x: int) -> None:
    """The crown wheel, standing on its rim: a pale rim round a hub on four spokes."""
    for dx in range(0, 7):
        for dy in range(0, 7):
            d = stable(math.hypot(dx - 3, dy - 3))
            if 2.5 < d < 3.5:
                p.set(x + dx, 1 + dy, MAST_Z, hull("pale"))
            elif d < 0.5:
                p.set(x + dx, 1 + dy, MAST_Z, hull("red"))
            elif d <= 2.5 and (dx == 3 or dy == 3):
                p.set(x + dx, 1 + dy, MAST_Z, strut("x" if dy == 3 else "y", heavy=False))


def _feet(p: Piece) -> None:
    """The footing's four stubs west of the mast's foot, bent the way it fell."""
    for z in (MAST_Z - 3, MAST_Z + 3):
        for x in (MAST_FOOT - 2,):
            p.set(x, 1, z, hull("hazard"))
            p.set(x, 2, z, strut("y", "red"))
            p.set(x + 1, 3, z, strut("up_east", "red"))


# ---------------------------------------------------------------------------------------------------------------- the layout

def _outline(columns: set[tuple[int, int]]) -> list[tuple[int, int]]:
    """The corners of the smallest convex shape that holds every column."""
    def half(points):
        line: list[tuple[int, int]] = []
        for x, z in points:
            while len(line) > 1 and ((line[-1][0] - line[-2][0]) * (z - line[-2][1])
                                     - (line[-1][1] - line[-2][1]) * (x - line[-2][0])) <= 0:
                line.pop()
            line.append((x, z))
        return line[:-1]
    ordered = sorted(columns)
    return half(ordered) + half(ordered[::-1])


OPEN = 6  # the ground is levelled and cleared this far past each piece on the road's side, so no stalk stands in the view


def layout(placed: list[dict], pieces: list[Piece]) -> dict:
    """The layout file's `lander`, from the lander's foot: the two pieces, the box of columns each is levelled on, and the corners
    of the ground the two take together, which the builder looks for a place for."""
    areas = []
    for piece in pieces:
        xs, zs = [x for x, _, _ in piece.blocks], [z for _, _, z in piece.blocks]
        areas.append({"from": [min(xs), 0, min(zs) - OPEN], "to": [max(xs), 0, max(zs)]})
    corners = _outline({(x, z) for piece in pieces for x, _, z in piece.blocks})
    return {"pieces": placed, "areas": areas, "outline": [[x, 0, z] for x, z in corners]}
