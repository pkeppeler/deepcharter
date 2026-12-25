"""The crashed supply lander (#471): a Company lander that fell beside the road to town, and the survey derrick's mast it took
down, in the wreck's own coordinates (X east, Y up, Z south; the lander's foot is at X 0, Z 0, and Y 0 is the ground's top block).

It is seen from the road, which runs east and west to its north, so everything that says what it is lies across that view: the
lander leans east with its nose in the air and its feet to the west, its parachute's lines run down from the nose to the canopy
on the ground, and the mast lies along the road on the near side, west of it.

The lander is drawn upright and then turned by three shears (_lean). Each shear only slides rows of blocks along, so the turn
moves every block to a place of its own: the skin has no hole and no doubled block, and a painted band stays a band.

Everything of it breaks by hand and gives salvage (surface/LanderBlocks), so it uses no block of the colony kit, which does not
break, and no display, which nothing can break. Struts at 45 degrees are blocks of their own.
"""
import math
import random

from piece import AIR, Piece, State, state

SEED = 471
LEAN = math.degrees(math.atan(3 / 4))  # the lean whose shears repeat evenly, so the hull's steps do too
# How far the lander's foot, the middle of its engine bell, stands above the ground block.
FOOT = 4
BODY_RADIUS = 4.6
STAGE_RADIUS = 5.4
STAGE_TOP, BODY_TOP, NOSE_TOP = 5, 14, 21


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


def _lean(u: int, v: int, w: int) -> tuple[int, int, int]:
    """Where a block of the upright lander (u east, v up its axis, w south) stands once it leans LEAN degrees to the east."""
    slide, lift = math.tan(math.radians(LEAN) / 2), math.sin(math.radians(LEAN))
    u += _round(slide * v)
    v -= _round(lift * u)
    u += _round(slide * v)
    return u, v + FOOT, w


def lander() -> Piece:
    p, rng = Piece("lander"), random.Random(SEED)
    _furrow(p, rng)
    _hull(p, rng)
    _legs(p)
    _canopy(p, rng)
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

def _radius(v: int) -> float:
    if v < 0:
        return 2.6
    if v < 2:
        return 1.8
    if v <= STAGE_TOP:
        return STAGE_RADIUS
    if v <= BODY_TOP:
        return BODY_RADIUS
    return (4.6, 4.2, 3.7, 3.1, 2.3, 1.5, 0.8)[v - BODY_TOP - 1]


def _hatch(u: int, v: int, w: int) -> str:
    """Where a skin block is in the cargo hatch, square in the side toward the road and torn open: its "door", its "rim" or ""."""
    if w > -3 or abs(u) > 3 or not 6 <= v <= 9:
        return ""
    return "rim" if abs(u) == 3 or v == 9 else "door"


# One row of round windows under the nose, all the way round.
WINDOWS = {(4, 0), (3, 3), (0, 4), (-3, 3), (-4, 0), (-3, -3), (0, -4), (3, -3)}
WINDOW_ROW = 12


def _hull(p: Piece, rng: random.Random) -> None:
    for v in range(-2, NOSE_TOP + 1):
        r = _radius(v)
        reach = math.ceil(r)
        for u in range(-reach, reach + 1):
            for w in range(-reach, reach + 1):
                d = math.hypot(u, w)
                if v in range(2, STAGE_TOP + 1):
                    d = max(abs(u), abs(w), (abs(u) + abs(w)) * 0.72)  # the stage under it is eight-sided
                if d > r:
                    continue
                at = _lean(u, v, w)
                skin = d > r - 1.05
                if v < 2:
                    if skin:
                        p.set(*at, hull("scorched"))
                elif skin and _hatch(u, v, w) != "door":
                    p.set(*at, hull(_look(u, v, w)))
                elif v in (2, 5, 10, 14) or v > 16:
                    p.set(*at, hull("frame"))
                elif 6 <= v <= 9:
                    _bay(p, rng, at, u, v, w)
    x, y, z = _lean(0, NOSE_TOP, 0)
    p.set(x + 1, y + 1, z, strut("up_east", heavy=False))


def _look(u: int, v: int, w: int) -> str:
    if v <= STAGE_TOP:
        return "hazard" if v == STAGE_TOP else "scorched" if v == 2 else "red"
    if v > BODY_TOP:
        return "red"
    if v == WINDOW_ROW and (u, w) in WINDOWS:
        return "porthole"
    if _hatch(u, v, w):
        return "hazard"
    return "scorched" if v == STAGE_TOP + 1 and (u * 7 + w * 3) % 4 == 0 else "pale"


def _bay(p: Piece, rng: random.Random, at, u: int, v: int, w: int) -> None:
    """The cargo bay, seen through the hatch: crates still racked on the deck, and one lamp still burning at the back."""
    if (u, v, w) == (-1, 9, 0):
        p.set(*at, hull("lamp"))
    elif v == 6 and w == -3 and -3 < u < 1 or (u, v, w) == (-1, 7, -3):
        p.set(*at, crate(rng.choice(("north", "south", "east", "west"))))
    elif w > 1 or abs(u) > 2:
        p.set(*at, hull("frame"))


def _legs(p: Piece) -> None:
    """Four legs, each an A of two struts on one foot. The west one hangs in the air where the lander tipped off it, the north and
    south ones stand, and the east one has folded under it and sticks out of the dirt."""
    # West: out from the stage's upper side, a knee, and its foot on edge.
    x, y, _ = _lean(-6, 3, 0)
    for z in (-2, 2):
        for i in range(4):
            p.set(x - i, y, z, strut("x"))
        for i in range(4):
            p.set(x - 4 - i, y - 1 - i, z, strut("up_east"))
    _foot_on_edge(p, x - 8, y - 4)
    # North and south: down and out to a foot on the ground.
    for side, run in ((-1, "up_south"), (1, "up_north")):
        for u in (-2, 2):
            x, y, z = _lean(u, 4, 6 * side)
            while y > 1:
                if p.get(x, y, z) is None:
                    p.set(x, y, z, strut(run))
                y, z = y - 1, z + side
        _foot(p, _lean(0, 4, 0)[0], (_lean(0, 4, 0)[1] + 5) * side)
    # East: snapped, both ends showing.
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


CANOPY = (21, 1)  # its middle
SLACK = 6


def _canopy(p: Piece, rng: random.Random) -> None:
    """The parachute, down east of the nose: gores of two colours, half collapsed, and the lines to it from the nose."""
    cx, cz = CANOPY
    for x in range(cx - 7, cx + 8):
        for z in range(cz - 7, cz + 8):
            d = math.hypot(x - cx, (z - cz) * 1.1)
            if d > 6.6 or p.get(x, 1, z) is not None:
                continue
            turn = (math.atan2(z - cz, x - cx) / (2 * math.pi) * 8) % 8
            colour = "orange" if int(turn) % 2 else "pale"
            height = max(0, round(3.4 * math.cos(min(1.0, d / 6.6) * math.pi / 2) - 0.6 * rng.random()))
            for y in range(1, height + 1):
                if y >= height - 1:
                    p.set(x, y, z, canopy(colour, True))
            if height == 0 and rng.random() < 0.9:
                p.set(x, 1, z, canopy(colour, False))
    x, y, _ = _lean(0, NOSE_TOP, 0)
    for z in (-1, 1):
        # Slack: it hangs straight from the nose, then runs out to the cloth.
        for i in range(1, SLACK + 1):
            p.set(x + 1, y - i, z, strut("y", heavy=False))
        i = 1
        while p.get(x + 1 + i, y - SLACK - i, z) is None and y - SLACK - i > 0:
            p.set(x + 1 + i, y - SLACK - i, z, strut("up_west", heavy=False))
            i += 1


def _spill(p: Piece, rng: random.Random) -> None:
    """Crates that fell from the hatch, on the ground under it."""
    for x, z in ((5, -8), (4, -11), (8, -9), (1, -12)):
        if p.get(x, 1, z) is None and p.get(x, 0, z) is None:
            p.set(x, 1, z, crate(rng.choice(("north", "south", "east", "west"))))
    for x, z, look in ((-4, -10, "pale"), (-3, -10, "pale"), (-4, -11, "pale"), (-3, -11, "hazard"), (11, -7, "red"), (12, -7, "red")):
        p.set(x, 1, z, hull(look))


# ---------------------------------------------------------------------------------------------------------------- the mast

MAST_FOOT, MAST_Z = -40, -12
# The mast in sections from its foot: how many blocks wide, how many bays of bracing.
SECTIONS = ((7, 2, "pale"), (5, 2, "red"), (3, 3, "pale"))


def mast() -> Piece:
    """The survey derrick's mast, whole but down: four corner rails that step in twice toward the crown, painted by section, open
    between them but for the bracing, with the crown wheel still on its end and its feet torn off the footing."""
    p = Piece("mast")
    x, wheel_at = MAST_FOOT, 0
    for wide, bays, paint in SECTIONS:
        half, inner = wide // 2, wide - 2
        for bay in range(bays):
            _collar(p, x, wide, paint)
            for i in range(1, inner + 1):
                for y in (1, wide):
                    for z in (MAST_Z - half, MAST_Z + half):
                        p.set(x + i, y, z, strut("x", paint))
                # One brace across each side of the bay, the other way in the next.
                k = i if bay % 2 else inner + 1 - i
                rise = "up_east" if bay % 2 else "up_west"
                slant = "south_east" if bay % 2 else "north_east"
                for z in (MAST_Z - half, MAST_Z + half):
                    p.set(x + i, 1 + k, z, strut(rise, paint, False))
                for y in (1, wide):
                    p.set(x + i, y, MAST_Z - half + k, strut(slant, paint, False))
            x += inner + 1
        wheel_at = x
    _collar(p, wheel_at, 3, "pale")
    _wheel(p, wheel_at + 1)
    _feet(p)
    return p


def _collar(p: Piece, x: int, wide: int, paint: str) -> None:
    half = wide // 2
    for k in range(wide):
        for y in (1, wide):
            p.set(x, y, MAST_Z - half + k, strut("z", paint))
        for z in (MAST_Z - half, MAST_Z + half):
            if 0 < k < wide - 1:
                p.set(x, 1 + k, z, strut("y", paint))


def _wheel(p: Piece, x: int) -> None:
    """The crown wheel, standing on its rim: a ring round a hub on four spokes."""
    for dx in range(0, 5):
        for dy in range(0, 5):
            d = math.hypot(dx - 2, dy - 2)
            if 1.9 < d < 2.5:
                p.set(x + dx, 1 + dy, MAST_Z, hull("frame"))
            elif d < 0.5:
                p.set(x + dx, 1 + dy, MAST_Z, hull("hazard"))
            elif d < 1.9 and (dx == 2 or dy == 2):
                p.set(x + dx, 1 + dy, MAST_Z, strut("x" if dy == 2 else "y", heavy=False))


def _feet(p: Piece) -> None:
    """The footing's four stubs west of the mast's foot, bent the way it fell."""
    for z in (MAST_Z - 3, MAST_Z + 3):
        for x in (MAST_FOOT - 5, MAST_FOOT - 2):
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


def layout(placed: list[dict], pieces: list[Piece]) -> dict:
    """The layout file's `lander`, from the lander's foot: the two pieces, the box of columns each is levelled on, and the corners
    of the ground the two take together, which the builder looks for a place for."""
    areas = []
    for piece in pieces:
        xs, zs = [x for x, _, _ in piece.blocks], [z for _, _, z in piece.blocks]
        areas.append({"from": [min(xs), 0, min(zs)], "to": [max(xs), 0, max(zs)]})
    corners = _outline({(x, z) for piece in pieces for x, _, z in piece.blocks})
    return {"pieces": placed, "areas": areas, "outline": [[x, 0, z] for x, z in corners]}
