"""The Haul Road (#2200): the road west of the colony, its lamp posts and its stops, in colony coordinates (X east, Z south, Y 0
the pad's ground block). A new world is built with it: players walk it toward town, so "beyond" counts blocks west of the pad's
west edge and a traveller meets the road head first, the hauler next and the dig site last.

ColonyBuilder levels the ground under AREAS to the pad's height, paves ROAD, places the pieces, digs PIT, fills VEIN with ore and
stands the road head's contract terminal. STOPS is what colony.HaulRoad answers from, so nothing else holds these coordinates.

The hints at the stops are only that: lunches laid out, lamps left on, everyone gone at once. No bodies and no words about why.
"""
import parts
from piece import Piece, state

PAD_WEST = -40
Z0, Z1 = -8, -4          # the west road's span, which town.py takes from here
MIDDLE = -6


def west(beyond: int) -> int:
    """The colony X of the column that many blocks past the pad's west edge."""
    return PAD_WEST - beyond


HEAD_X = west(780)
HAULER_X = west(560)
DIG_X = west(330)

# The road: the west road carried on past its road head, broken plates on its bed the whole way (ColonyRoad.kind). It reaches
# past the head, so the head's pad stands on it.
ROAD = {"out": "west", "low": Z0, "high": Z1, "full": 16, "cracked": 720, "scattered": 775, "length": 800}

# What the builder levels to the pad's height, each a box of columns (X, Z), inclusive: the road, then the stops.
ROAD_AREA = ((west(800), Z0 - 3), (PAD_WEST - 1, Z1 + 3))
HEAD_AREA = ((HEAD_X - 14, Z0 - 10), (HEAD_X + 14, Z1 + 7))
HAULER_AREA = ((HAULER_X - 12, Z0 - 5), (HAULER_X + 12, Z1 + 10))
DIG_AREA = ((DIG_X - 22, Z0 - 13), (DIG_X + 24, Z1 + 18))

# The road head: where a new arrival stands (#2201), eight spots facing the town, and the contract terminal before them on the
# north verge, facing back at them.
ROAD_HEAD = ((HEAD_X, 1, MIDDLE), "east")
SPAWN_SPOTS = [((HEAD_X - 1 - 2 * row, 1, z), "east") for row in range(4) for z in (MIDDLE - 1, MIDDLE + 1)]
TERMINAL = ((HEAD_X + 7, 1, Z0 - 1), "west")

# The hauler's toolbox, at the edge of the road, facing it.
HAULER = ((HAULER_X - 1, 1, Z1 + 1), "north")

# The motor pool: eight bays off the road's north side, nose to the road, four blocks apart, and three clear inside each.
STALL_COUNT = 8
STALL_PITCH = 4
STALL_FIRST_X = DIG_X - 14
STALLS = [((STALL_FIRST_X + STALL_PITCH * i, 1, Z0 - 5), "south") for i in range(STALL_COUNT)]

# The old shaft, south of the road: a pit four blocks square and three deep, so a pod that drives over its lip takes no damage
# from the fall (HardLanding), and under its floor the vein, four layers of it, which the drill takes a slab at a time. The
# floor is the vein's top, so it shows from the lip. A Mole is two blocks square of bore, so any corner of the pit will do.
PIT_X0, PIT_Z0 = DIG_X - 1, Z1 + 5
PIT = ((PIT_X0, -2, PIT_Z0), (PIT_X0 + 3, 0, PIT_Z0 + 3))
VEIN = ((PIT_X0, -6, PIT_Z0), (PIT_X0 + 3, -3, PIT_Z0 + 3))
SHAFT = (PIT_X0 + 1, 1, PIT_Z0 + 1)
VEIN_TOP = (PIT_X0 + 1, -3, PIT_Z0 + 1)

# The two long walks between stops each have something left behind half way.
DROPPED_X = west(670)     # between the road head and the hauler
TRACKS_X = west(445)      # between the hauler and the dig site
TRACKS_AREA = ((TRACKS_X - 14, Z0 - 14), (TRACKS_X + 6, Z1))
AREAS = [ROAD_AREA, HEAD_AREA, HAULER_AREA, DIG_AREA, TRACKS_AREA]

# The road's lamp posts, dark until a signed-on player walks up to them: every LAMP_STEP blocks from the head to the gate, on
# alternate verges, none inside a stop's own footprint.
LAMP_STEP = 18
# Posts start past the graded margin round the pad, where the town's own lamps still show the way.
LAMPS_START = 34
NORTH_VERGE, SOUTH_VERGE = Z0 - 2, Z1 + 2
LAMP_HEIGHT = 3


def _outside(x: int, z: int) -> bool:
    for (x0, z0), (x1, z1) in (HEAD_AREA, HAULER_AREA, DIG_AREA):
        if x0 <= x <= x1 and z0 <= z <= z1:
            return False
    return True


def _road_posts() -> list[tuple[int, int]]:
    posts = []
    x = HEAD_X + 16
    side = 0
    while x <= PAD_WEST - LAMPS_START:
        z = (NORTH_VERGE, SOUTH_VERGE)[side % 2]
        if _outside(x, z):
            posts.append((x, z))
        x += LAMP_STEP
        side += 1
    return posts


# The stops' own posts, which light as the road's do.
HEAD_POSTS = [(HEAD_X - 4, NORTH_VERGE), (HEAD_X + 12, SOUTH_VERGE)]
HAULER_POSTS = [(HAULER_X - 11, NORTH_VERGE), (HAULER_X + 11, SOUTH_VERGE)]
DIG_POSTS = [(DIG_X - 20, SOUTH_VERGE), (DIG_X - 16, Z0 - 2), (DIG_X + 18, Z0 - 2), (DIG_X + 9, Z1 + 3), (DIG_X + 22, SOUTH_VERGE)]
POSTS = sorted(_road_posts() + HEAD_POSTS + HAULER_POSTS + DIG_POSTS)
LAMPS = [(x, LAMP_HEIGHT, z) for x, z in POSTS]


def lamp_posts() -> Piece:
    p = Piece("road_lamps")
    for x, z in POSTS:
        p.fill(x, 1, z, x, LAMP_HEIGHT - 1, z, state("steel_beam", axis="y"))
        p.set(x, 0, z, state("concrete_footing"))
        p.set(x, LAMP_HEIGHT, z, state("deepcharter:company_lamp", active="false"))
    return p


def _table(p: Piece, x0: int, x1: int, z: int, pails: tuple[int, ...]) -> None:
    """A long table of grating with lunch pails laid out on it, and a bench along its south side."""
    for x in range(x0, x1 + 1):
        p.set(x, 1, z, state("grating"))
        p.set(x, 1, z + 1, state("steel_beam", axis="x"))
    for x in pails:
        p.set(x, 2, z, state("deepcharter:lunch_pail", facing="south"))


def road_head() -> Piece:
    """A shift shelter at the far end of the road: a roof on four posts, the table set for a meal under it, the road's end barred
    behind and the town's name pointing on."""
    p = Piece("road_head")
    for x in range(HEAD_X - 9, HEAD_X + 10):
        for z in range(Z0 - 2, Z0):
            p.set(x, 0, z, state("concrete_footing"))
    x0, x1, z0, z1 = HEAD_X - 6, HEAD_X + 2, Z0 - 7, Z0 - 3
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            p.set(x, 0, z, state("concrete_footing"))
    for x in (x0, x1):
        for z in (z0, z1):
            p.fill(x, 1, z, x, 3, z, state("steel_beam", axis="y"))
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            p.set(x, 4, z, state("riveted_plate_red" if x in (x0, x1) else "riveted_plate"))
    for x in range(x0 + 1, x1):
        for y in (1, 2, 3):
            p.set(x, y, z0, state("riveted_plate"))
    _table(p, x0 + 2, x1 - 2, z0 + 2, (x0 + 2, x0 + 4, x1 - 2))
    # The road ends in a barrier.
    end = HEAD_X - 11
    for z in range(Z0, Z1 + 1):
        p.set(end, 1, z, state("hazard_band"))
    # The town's name and how far it is, on two posts over the north verge, above the terminal's screen.
    sign_x = HEAD_X + 12
    width = parts.signs.SIGNS["road_name"].width
    for z in (Z0 - 1, Z0 - 2 - width):
        p.fill(sign_x, 1, z, sign_x, 4, z, state("steel_beam", axis="y"))
    parts.sign(p, "road_name", sign_x, 4, Z0 - 1 - width, "west")
    parts.sign(p, "road_distance", sign_x, 3, Z0 - 1 - width + (width - parts.signs.SIGNS["road_distance"].width) // 2, "west")
    return p


def hauler() -> Piece:
    """An ore hauler run off the road and left: cab to the town end with its lamp showing from the road behind, a wheel
    gone, its load of cars, and its toolbox set out on a painted patch at the road's edge under a lamp."""
    p = Piece("hauler")
    z0, z1 = Z1 + 4, Z1 + 7
    back, front = HAULER_X - 6, HAULER_X + 4
    # The bed, on its frame: a floor one up, low sides.
    for x in range(back, front - 3):
        for z in range(z0, z1 + 1):
            p.set(x, 1, z, state("riveted_plate_red"))
            if x == back or z in (z0, z1):
                p.set(x, 2, z, state("hazard_band" if x == back else "riveted_plate_red"))
    for x in (back + 1, back + 3, back + 5):
        p.set(x, 2, z0 + 1, state("ore_car", facing="east", looted="true"))
    p.set(back + 2, 2, z1 - 1, state("minecraft:barrel", facing="up", open="false"))
    # The cab: walls two high and a roof, its door on the road side gone. Its back window looks down the road the way a
    # player comes, with the lamp behind it.
    for x in range(front - 3, front + 1):
        for z in range(z0, z1 + 1):
            p.set(x, 1, z, state("riveted_plate_red"))
            p.set(x, 4, z, state("riveted_plate_red"))
            if x in (front - 3, front) or z == z1:
                p.set(x, 2, z, state("riveted_plate_red"))
                glazed = x in (front - 3, front) or z == z1
                p.set(x, 3, z, state("window_glass", facing="west" if x == front - 3 else "north") if glazed
                      else state("riveted_plate_red"))
    p.set(front - 2, 3, z0 + 1, state("deepcharter:company_lamp", active="true"))
    p.set(front - 2, 2, z1 - 1, state("deepcharter:lunch_pail", facing="north"))
    # Solid wheels, one of them lying where it came off.
    for x in (back, back + 4, front - 1):
        for z in (z0 - 1, z1 + 1):
            if (x, z) != (front - 1, z0 - 1):
                p.set(x, 1, z, state("riveted_plate"))
    p.set(front + 2, 1, z0, state("riveted_plate"))
    # The toolbox, on hazard paint at the road's edge, with a lamp hung right over it.
    (bx, by, bz), facing = HAULER
    for x in range(bx - 1, bx + 2):
        for z in (bz, bz + 1):
            p.set(x, 0, z, state("hazard_band"))
    p.set(bx, by, bz, state("hauler_locker", facing=facing, active="true"))
    p.fill(bx, 1, bz + 1, bx, 4, bz + 1, state("steel_beam", axis="y"))
    p.set(bx, 4, bz, state("steel_beam", axis="z"))
    p.set(bx, 3, bz, state("deepcharter:company_lamp", active="true"))
    return p


def dig_site() -> Piece:
    """The motor pool off the road's north side and the old shaft off its south: bays painted and empty, a table still set, the
    shaft's rail, ladder and lamps, a winch frame over its far lip."""
    p = Piece("dig_site")
    paving = state("concrete_footing")
    west_x = STALL_FIRST_X - 2
    east_x = west_x + STALL_PITCH * STALL_COUNT
    north = Z0 - 8
    for x in range(west_x, east_x + 1):
        for z in range(north, Z0):
            line = (x - west_x) % STALL_PITCH == 0 and z <= Z0 - 2
            p.set(x, 0, z, state("hazard_band") if line else paving)
    # A back rail to each bay, with a number of posts, and the pool's name over the road end of the row.
    for x in range(west_x, east_x + 1):
        p.set(x, 1, north - 1, state("railing", facing="south"))
        p.set(x, 0, north - 1, paving)
    for x in range(west_x, east_x + 1, STALL_PITCH):
        p.fill(x, 1, north, x, 2, north, state("steel_beam", axis="y"))
    for number, x in enumerate(range(west_x, east_x, STALL_PITCH), start=1):
        parts.sign(p, f"bay_{number}", x, 2, north + 1, "south")
    width = parts.signs.SIGNS["motor_pool"].width
    for z in (Z0 - 2, Z0 - 3 - width):
        p.fill(west_x - 1, 1, z, west_x - 1, 3, z, state("steel_beam", axis="y"))
    parts.sign(p, "motor_pool", west_x - 1, 3, Z0 - 2 - width, "west")

    # The table, set by the east end of the row, and the cars the shift left on their track.
    _table(p, east_x + 3, east_x + 7, Z0 - 5, (east_x + 3, east_x + 5, east_x + 6))
    p.set(east_x + 7, 2, Z0 - 5, state("deepcharter:company_lamp", active="true"))
    for x in range(DIG_X + 8, DIG_X + 20):
        p.set(x, 1, Z1 + 12, state("mine_track", facing="east"))
    for x in (DIG_X + 9, DIG_X + 10, DIG_X + 14):
        p.set(x, 1, Z1 + 12, state("ore_car", facing="east", looted="true"))

    # Spoil round the shaft, so the ground by it reads as what was dug out of it and not as more hole.
    (sx0, _, sz0), (sx1, _, sz1) = PIT
    for x in range(sx0 - 5, sx1 + 6):
        for z in range(sz0 - 2, sz1 + 7):
            if not (sx0 <= x <= sx1 and sz0 <= z <= sz1):
                p.set(x, 0, z, state("deepcharter:regolith_packed"))
    for x, z, height in ((sx0 - 4, sz1 + 2, 2), (sx0 - 3, sz1 + 2, 1), (sx0 - 4, sz1 + 3, 1), (sx1 + 4, sz1 + 1, 2),
                         (sx1 + 4, sz1 + 2, 1), (sx1 + 5, sz1 + 1, 1)):
        p.fill(x, 1, z, x, height, z, state("deepcharter:regolith_packed"))

    # The shaft: a painted lip open to the road, a rail on the other three sides and a ladder down the south wall.
    (x0, _, z0), (x1, _, z1) = PIT
    for x in range(x0 - 1, x1 + 2):
        for z in range(z0 - 1, z1 + 2):
            if x in (x0 - 1, x1 + 1) or z in (z0 - 1, z1 + 1):
                p.set(x, 0, z, state("hazard_band"))
    for x in range(x0, x1 + 1):
        p.set(x, 1, z1 + 1, state("railing", facing="south"))
    for z in range(z0, z1 + 1):
        p.set(x0 - 1, 1, z, state("railing", facing="west"))
        p.set(x1 + 1, 1, z, state("railing", facing="east"))
    for y in range(-2, 1):
        p.set(x1, y, z1, state("steel_ladder", facing="north"))
    p.set(x0, -1, z1, state("wall_lamp", facing="north", active="true"))
    # The winch frame stands clear of the mouth, so a pod flies straight up out of it.
    for x in (x0 - 1, x1 + 1):
        p.fill(x, 1, z1 + 2, x, 5, z1 + 2, state("lattice_girder", axis="y"))
    p.fill(x0, 5, z1 + 2, x1, 5, z1 + 2, state("lattice_girder", axis="x"))
    p.set(x0 + 1, 4, z1 + 2, state("cable", axis="y"))
    p.set(x0 + 1, 3, z1 + 2, state("deepcharter:company_lamp", active="true"))
    width = parts.signs.SIGNS["shaft"].width
    middle = x0 + 2
    parts.sign(p, "shaft", middle + width // 2, 6, z1 + 2, "north")
    return p


def left_behind() -> Piece:
    """What the walks between the stops pass: a lantern and a lunch dropped under a lamp, and, further on, two tyre
    tracks that leave the road for the open ground, with the car that came off at the end of them."""
    p = Piece("left_behind")
    post_x = min((x for x, z in POSTS if z == NORTH_VERGE), key=lambda x: abs(x - DROPPED_X))
    p.set(post_x - 1, 1, NORTH_VERGE, state("minecraft:lantern", hanging="false", waterlogged="false"))
    p.set(post_x - 2, 1, NORTH_VERGE, state("deepcharter:lunch_pail", facing="east"))
    for step in range(14):
        x = TRACKS_X + 4 - step
        swerve = min(step // 2, 6)
        for z in (Z0 + 2 - swerve - step // 5, Z0 - swerve - step // 5):
            p.set(x, 0, z, state("deepcharter:basalt_outcrop"))
    p.set(TRACKS_X - 11, 1, Z0 - 9, state("ore_car", facing="north", looted="true"))
    return p


def pieces() -> list[tuple[str, Piece]]:
    return [("road_lamps", lamp_posts()), ("road_head", road_head()), ("hauler", hauler()), ("dig_site", dig_site()),
            ("left_behind", left_behind())]


def _spot(spot) -> dict:
    at, facing = spot
    return {"at": list(at), "facing": facing}


def _box(box) -> dict:
    return {"from": list(box[0]), "to": list(box[1])}


def layout(placed: list[dict]) -> dict:
    """The layout file's `haul_road`, given the placed pieces' entries."""
    return {
        "road": ROAD,
        "areas": [{"from": [x0, 0, z0], "to": [x1, 0, z1]} for (x0, z0), (x1, z1) in AREAS],
        "pieces": placed,
        "pit": _box(PIT),
        "vein": _box(VEIN),
        "stops": {
            "road_head": _spot(ROAD_HEAD),
            "spawn_spots": [_spot(s) for s in SPAWN_SPOTS],
            "terminal": _spot(TERMINAL),
            "hauler": _spot(HAULER),
            "stalls": [_spot(s) for s in STALLS],
            "shaft": list(SHAFT),
            "vein": list(VEIN_TOP),
            "lamps": [list(at) for at in LAMPS],
            "end": [PAD_WEST - 1, 1, MIDDLE],
        },
    }
