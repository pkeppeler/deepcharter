"""The colony a player meets (#244): the Pithead Works layout the user picked in round 2 (docs/design/colony-concepts-2.md, layout A)
at player scale, with the Host, the statue the user picked, at 10 blocks, and the rest of the company town round the square at the
same scale: the hangar, the Continuity Office, the chapel, the bunkhouse, the pay and personnel offices and the Lamp and Pick.

The town is a set of structure pieces in colony coordinates (X east, Z south, from the centre of the pad, Y 0 the pad's ground), the
anchors other features look up (ColonyAnchor), and the pieces a work order places later. build.py writes the structure files and
the layout file (data/deepcharter/colony/layout.json) that ColonyBuilder reads; ColonyPlacementTest and tools/tests/test_colony.py
check them.

Player scale: a pod's bay is 4 wide and 4 high (a Prospector is 2.9 across), a storey is 4 blocks (a player is 1.8), a door is 2
high. The headframe's beacon is at 30.

Fixed by the game and kept clear here: the Conduit's casing (X -5..-3, Z -15..-13, up to Y 10), which ColonyBuilder's Conduit sets;
the terminals, each two blocks high from Y 1 on the ground at its anchor (TERMINALS), and the hangar's console, which ColonyBuilder
and Hangar set.
"""
from dataclasses import dataclass

import parts
import road
import signs
from piece import Piece, state

# Half the pad ColonyBuilder flattens (ColonyTuning.padSize / 2) and the height it clears: every piece stays inside.
PAD_HALF = 40
CLEAR_HEIGHT = 36

CONDUIT = (-5, -15, -3, -13)
CONDUIT_TOP = 10
# The colony's terminals: each stands on the ground at Y 1 and is two blocks high (its monitor is the upper half, at Y 2), and
# faces the way its screen looks. The fuel pump, the ore processor and the repair station wrap the service apron (APRON), so a
# pod parked there refuels, sells and is repaired without moving (#1435, the user's U-bay of 2026-11-26): the pump on its west
# side, the processor and the upgrade terminal at its back, the repair station on its east side. The contract terminal
# stands on the north edge of the square.
TERMINALS = {
    "fuel_pump": ((-25, 1, -11), "east"),
    "ore_processor": ((-23, 1, -14), "south"),
    "upgrade_terminal": ((-22, 1, -14), "south"),
    "repair_station": ((-20, 1, -11), "west"),
    "contract_terminal": ((8, 1, -8), "south"),
}
# The service apron, a painted bay off the north side of the west road (low X, low Z, high X, high Z), where the chapel stood
# before #1908 (the user's West gate of 2026-12-05): hazard bands along its two long sides, its mouth open on the road, a brass
# stop line across its back. A pod drives in north off the road, stops with its nose on the line and backs out the way it came,
# so nobody drives through it to reach anything. APRON_PARK is where a Mole's middle then stands: its 1.9-block box within the
# terminals' reach of all three, its middle within their parking radius. It is #1435's U-bay turned a quarter, every distance kept.
APRON = (-24, -13, -21, -9)
APRON_PARK = (-22.0, -11.0)
# The ore processor's brass pipe to the Conduit (#1938), the cells of its corners in order from the casing to the processor: out of
# the casing's south face at its west column (the design tour looks at the casing up its middle one), up in front of the
# headframe's open south face, west at PIPE_RUN_Y over the square's edge and across the west street, north past the apron's east
# side and west behind the processor, and down into the processor's monitor. Overhead, so a pod on the west street passes under
# it with a block to spare over a 4-high bay, and it crosses no door, bay or the road. PIPE_POSTS are the columns its steel posts
# stand in (none on the west street's paving, which it spans); each stands on a concrete footing, or on the square's hazard band
# where it is on the square.
PIPE_RUN_Y = 6
PIPE_RUN = [(-5, 2, -12), (-5, 2, -10), (-5, PIPE_RUN_Y, -10), (-19, PIPE_RUN_Y, -10), (-19, PIPE_RUN_Y, -15),
            (-23, PIPE_RUN_Y, -15), (-23, 2, -15)]
PIPE_POSTS = [(-10, -10), (-16, -10), (-19, -10), (-19, -15)]
# The road's span, which the gate stands beside.
WEST_ROAD_Z0, WEST_ROAD_Z1 = road.Z0, road.Z1
# The road out of town (#1908): a street from the west street to the pad's west edge (WEST_ROAD, low X, low Z, high X, high Z),
# then ROADS past the edge, which ColonyBuilder lays on the graded ground after the build: full paving for `full` blocks past the
# edge, then a fade (cracked and missing plates to `cracked`, scattered plates to `scattered`, a stray plate to `length`), a
# pattern of the world seed and the column (ColonyRoad). `low` and `high` are the road's Z span, `out` the way it leaves.
WEST_ROAD = (-40, WEST_ROAD_Z0, -16, WEST_ROAD_Z1)
# The west street (low X, low Z, high X, high Z): the hangar's bay, the chapel and the hoist house open on it.
WEST_STREET = (-15, -36, -11, 10)
# Half the square's paving, its hazard band the outermost ring.
SQUARE_HALF = 10
ROADS = [{"out": "west", "low": WEST_ROAD[1], "high": WEST_ROAD[3], "full": 16, "cracked": 50, "scattered": 80, "length": 100}]
# The dig yard (#1908): bare regolith beside the apron and along the road, never paved, where a crew digs its hole down. A
# hazard band edges it on its three open sides (the fourth is the pad's edge), a Company lamp on each corner of the band. The
# pad's regolith digs anywhere it is bare; this is the place the town marks and leaves bare on purpose.
DIG_YARD = (-40, -27, -27, -10)
# The Host: his height in blocks, soles to raised hand, and the top of his plinth.
HOST = 10
PLINTH_TOP = 5
FIGURE = "founder_c"
# The headframe: four lattice posts round the Conduit, the sheave deck, the wheels' hub and the beacon on the gantry over them.
POSTS_X, POSTS_Z = (-7, -1), (-17, -11)
DECK = 22
HUB = 25.5
WHEEL = 5.0
WHEELS_X = (-4.6, -2.4)
WHEELS_Z = -16.0
BEACON = 30
# The hangar's bay and the console Hangar.java stands inside it, from the hangar's anchor.
HANGAR_BOX = (-30, 0, -16, 14)
HANGAR_BAY = (5, 8)
CONSOLE_OFFSET = (5, 0, -3)
# The hangar's anchor, the middle of the bay.
HANGAR_ANCHOR = (-23, 1, 7)
# The hall's flat roof, one block over its walls, and the hatch in it over the middle of the bay (#2279), HATCH_HALF cells each
# way from the anchor: 5 x 5, which the widest chassis (3.9) passes with 0.55 blocks to spare each side. Its frame is luminous
# hazard paint, so it reads from above in a dark town, with a Company lamp on each corner. Hangar.java keeps the bay's places
# round it.
HANGAR_HALL_TOP = 8
HANGAR_ROOF_Y = HANGAR_HALL_TOP + 1
HATCH_HALF = 2


# The west gate (#2198), where the road leaves the pad: a post of luminous paint each side of the road, clear of a pod
# that drives or flies under the lintel, the town's name on it facing out. The breaker and the fuse box stand on the outer
# face of the gate beside the road (#2253), against a wing of luminous paint on the south post, with a battery lamp over
# the breaker, so a player sees them before they pass under; TownLights stands them in a colony built before them.
GATE_X = -38
GATE_POSTS_Z = (WEST_ROAD_Z0 - 1, WEST_ROAD_Z1 + 1)
GATE_HEIGHT = 5
# Both face west, so whoever uses them looks east up the street, standing just outside the gate to do it.
# Level with the gate's lamp post (streets), south of it, so that post stands behind them from every row of the road.
BREAKER = (GATE_X - 2, 1, WEST_ROAD_Z1 + 2)
FUSE_RACK = (GATE_X - 2, 1, WEST_ROAD_Z1 + 3)
# The battery lamp over the breaker, one of the lamps the power does not switch.
GATE_LAMP = (BREAKER[0], 3, BREAKER[2])
# The wing they stand against: from the south post out to the fuse box.
GATE_WING_X = GATE_X - 1
GATE_WING_TOP = 3
# The buildings that stay shut until their own fuse is in (#2205, colony/Building), by the id the Java list gives them,
# which is also the piece's path: where the breaker stands outside the door, the way both face, the doorway the shutter
# fills, and where the building's own terminal stands inside. TownLights stands them, in a colony built before them too.
SITES = {
    "pay_office": {"breaker": (-10, 1, 13), "facing": "north", "door": [(-12, 1, 14), (-12, 2, 14)], "terminal": (-10, 1, 16),
                   "house_before": True},
    # No terminal of its own: what it makes is on the ore processor's screen.
    "brickworks": {"breaker": (-15, 1, -16), "facing": "east", "door": [(-16, 1, -18), (-16, 2, -18)]},
    "personnel_office": {"breaker": (18, 1, 13), "facing": "north", "door": [(16, 1, 14), (16, 2, 14)],
                         "terminal": (18, 1, 17), "house_before": True},
    "hoist_house": {"breaker": (-11, 1, -31), "facing": "west", "door": [(-10, 1, -33), (-10, 2, -33)], "terminal": (-6, 1, -33),
                    "house_before": True},
}

# The dim glow's light level, which TownLights restores.
GLOW_LEVEL = parts.GLOW_LEVEL

# The buildings whose lamps are lit behind their windows (the Works' ore house at work, the office the world spawn is in, Joy's desk,
# the Brickworks' kiln once its fuse is in).
# Every other building is dark inside, a dim glow in place of lamps (parts.dim_glow): a town of lit rooms and nobody in them reads as
# eerie, a few left on reads as lived in. A piece is named by its structure path.
LIT_PIECES = ("works", "office", "personnel_office", "brickworks")


def dark(piece: str) -> bool:
    return piece not in LIT_PIECES


@dataclass(frozen=True)
class Door:
    """A way in: the cell a player stands in just outside it (for an opening wider than one, its first cell, the lowest along its
    wall), the way it faces, and how wide and high it is. Its sight line runs straight out from there."""

    building: str
    outside: tuple[int, int, int]
    facing: str
    width: int = 1
    height: int = 2

    def json(self) -> dict:
        return {"building": self.building, "outside": list(self.outside), "facing": self.facing, "width": self.width,
                "height": self.height}


def _keep_clear(piece: Piece) -> None:
    """Fails when a piece puts a block where the game puts one: the Conduit's casing, or a terminal's cell."""
    x0, z0, x1, z1 = CONDUIT
    for (x, y, z) in piece.blocks:
        if x0 <= x <= x1 and z0 <= z <= z1 and 0 <= y <= CONDUIT_TOP:
            raise ValueError(f"{piece.name}: a block at {x} {y} {z} is in the Conduit's casing")
        if any((x, z) == (tx, tz) and y in (ty, ty + 1) for (tx, ty, tz), _ in TERMINALS.values()):
            raise ValueError(f"{piece.name}: a block at {x} {y} {z} is where a terminal stands")


# ------------------------------------------------------------------------------------------------------------- the gate

def gate() -> Piece:
    """The west gate: two posts of luminous hazard paint either side of the road, a hazard lintel across them, the town's
    name on it facing the road outside, a floodlight over each post, and the breaker and the fuse box outside it beside the road,
    against a wing of luminous paint on the south post under a battery lamp (#2253)."""
    p = Piece("gate")
    north, south = GATE_POSTS_Z
    for z in (north, south):
        p.fill(GATE_X, 1, z, GATE_X, GATE_HEIGHT, z, state("lume_band"))
        p.set(GATE_X, GATE_HEIGHT + 2, z, state("floodlight", facing="west"))
    p.fill(GATE_X, GATE_HEIGHT + 1, north, GATE_X, GATE_HEIGHT + 1, south, state("hazard_band"))
    width = signs.SIGNS["gate"].width
    middle = (north + south) // 2
    parts.sign(p, "gate", GATE_X - 1, GATE_HEIGHT + 1, middle - width // 2, "west")
    p.fill(GATE_WING_X, 1, south, GATE_WING_X, GATE_WING_TOP, FUSE_RACK[2], state("lume_band"))
    p.set(*GATE_LAMP, state("wall_lamp", facing="west"))
    p.set(*BREAKER, state("breaker", facing="west"))
    p.set(*FUSE_RACK, state("fuse_rack", facing="west"))
    return p


# ------------------------------------------------------------------------------------------------------------- the square

def square() -> Piece:
    """The square in the Works' language, the Host HOST blocks tall on a riveted plinth at its centre: a hazard-edged base, a red
    shaft with the brass plaque, a brass cornice with floodlights at its corners. Pipe lamp posts stand round it. He stands without
    his hands (HANDS)."""
    p = Piece("square")
    parts.square_paving(p, SQUARE_HALF, "riveted_plate", "hazard_band")
    for x in range(-9, 10, 3):
        for z in (-6, 0, 6):
            if abs(x) > 4 or abs(z) > 4:
                p.set(x, 0, z, state("brass_trim"))
    p.fill(-4, 1, -4, 4, 1, 4, state("hazard_band"))
    p.fill(-3, 1, -3, 3, 1, 3, state("riveted_plate"))
    p.fill(-2, 2, -2, 2, PLINTH_TOP - 1, 2, state("riveted_plate_red"))
    p.fill(-3, PLINTH_TOP, -3, 3, PLINTH_TOP, 3, state("brass_trim"))
    parts.sign(p, "founder", -2, 3, 3, "south")
    for x, z, facing in ((-3, -3, "north"), (3, -3, "north"), (-3, 3, "south"), (3, 3, "south")):
        p.set(x, PLINTH_TOP + 1, z, state("floodlight", facing=facing))
    parts.statue(p, FIGURE, PLINTH_TOP, float(HOST))
    for x, z, faces in ((-10, 4, ("east",)), (10, 4, ("west",)), (-10, 10, ("east", "north")), (10, 10, ("west", "north"))):
        parts.lamp_post(p, x, z, 4, faces)
    return p


def hands() -> Piece:
    """The Host's hands: the one display a work order places on his raised and lowered arms."""
    p = Piece("host_hands")
    parts.statue_hands(p, FIGURE, PLINTH_TOP, float(HOST))
    return p


DIRECTIONS = {(1, 0, 0): "east", (-1, 0, 0): "west", (0, 1, 0): "up", (0, -1, 0): "down", (0, 0, 1): "south", (0, 0, -1): "north"}
AXIS_OF = {"east": "x", "west": "x", "up": "y", "down": "y", "south": "z", "north": "z"}


def pipe_cells(corners: list[tuple[int, int, int]]) -> list[tuple[int, int, int]]:
    """Every cell of a run of pipe through its corners in order, each straight leg along one axis."""
    cells = [corners[0]]
    for (x0, y0, z0), (x1, y1, z1) in zip(corners, corners[1:]):
        if sum(a != b for a, b in ((x0, x1), (y0, y1), (z0, z1))) != 1:
            raise ValueError(f"a pipe leg from {(x0, y0, z0)} to {(x1, y1, z1)} is not along one axis")
        steps = max(abs(x1 - x0), abs(y1 - y0), abs(z1 - z0))
        dx, dy, dz = (x1 - x0) // steps, (y1 - y0) // steps, (z1 - z0) // steps
        cells += [(x0 + dx * i, y0 + dy * i, z0 + dz * i) for i in range(1, steps + 1)]
    return cells


def lay_pipe(p: Piece, corners: list[tuple[int, int, int]], first: str, last: str) -> None:
    """A run of brass pipe through its corners: a straight pipe where it runs on, a joint with an arm each way where it turns.
    first and last are the ways its two ends join what they serve (the face of the casing, the back of a terminal)."""
    cells = pipe_cells(corners)
    for i, (x, y, z) in enumerate(cells):
        ways = set()
        for j, end in ((i - 1, first), (i + 1, last)):
            if 0 <= j < len(cells):
                nx, ny, nz = cells[j]
                ways.add(DIRECTIONS[(nx - x, ny - y, nz - z)])
            else:
                ways.add(end)
        axes = {AXIS_OF[w] for w in ways}
        if len(axes) == 1:
            p.set(x, y, z, state("pipe_brass", axis=axes.pop()))
        else:
            p.set(x, y, z, state("pipe_brass_joint", **{w: str(w in ways).lower() for w in AXIS_OF}))


def on_square(x: int, z: int) -> bool:
    return abs(x) <= SQUARE_HALF and abs(z) <= SQUARE_HALF


def pipe_run() -> Piece:
    """The ore processor's pipe to the Conduit (PIPE_RUN): brass, out of the casing's south face and overhead to the back of the
    processor's monitor, a joint at each turn, on steel posts (PIPE_POSTS), on concrete footings off the square."""
    p = Piece("pipe_run")
    # It joins the casing's south face northward, and the processor from behind, the way the processor faces.
    lay_pipe(p, PIPE_RUN, "north", TERMINALS["ore_processor"][1])
    for x, z in PIPE_POSTS:
        if not on_square(x, z):
            p.set(x, 0, z, state("concrete_footing"))
        p.fill(x, 1, z, x, PIPE_RUN_Y - 1, z, state("steel_beam", axis="y"))
    return p


def apron() -> Piece:
    """The service apron the pump, the processor and the repair station face (APRON): a pad of footing concrete banded with
    hazard paint on its long sides, a brass stop line across its back (its north end), and a hazard-striped bollard at each corner,
    beside the pump and the repair station, the bay and its three terminals on a footing that runs to the road. The processor's
    pipe comes down into its monitor's back from overhead (pipe_run)."""
    p = Piece("apron")
    x0, z0, x1, z1 = APRON
    for x in range(x0 - 1, x1 + 2):
        for z in range(z0 - 1, z1 + 1):
            inside = x0 <= x <= x1 and z0 <= z
            p.set(x, 0, z, state("hazard_band" if inside and x in (x0, x1) else "brass_trim" if inside and z == z0
                                 else "concrete_footing"))
    # The bollards are hazard band, not the riveted steel of a terminal's cabinet, so the bay reads as three terminals and
    # their bollards, not a row of cabinets (#1880).
    for x in (x0 - 1, x1 + 1):
        for z in (z0, z1):
            p.set(x, 1, z, state("hazard_band"))
    return p


def streets() -> Piece:
    """Paving between the buildings: the south street the doors of the Lamp and Pick, the offices and the bunkhouse open on, the west
    street the chapel, the hangar's bay and the hoist house open on, the west road from the west street to the pad's edge (the
    apron opens off it), the way to the Continuity Office, and the yard before the Works' bay; and the hazard band round the dig
    yard (DIG_YARD), on its north and east sides and along the road. Caged sodium lamps stand along them, one on each corner of the
    dig yard's band, the south-west one by the gate's north post. South of the road the gate has its own lamp (GATE_LAMP)."""
    p = Piece("streets")
    paving = state("concrete_footing")
    for x in range(-15, 39):
        for z in (11, 12, 13):
            p.set(x, 0, z, paving)
    street_x0, street_z0, street_x1, street_z1 = WEST_STREET
    for x in range(street_x0, street_x1 + 1):
        for z in range(street_z0, street_z1 + 1):
            p.set(x, 0, z, paving)
    road_x0, road_z0, road_x1, road_z1 = WEST_ROAD
    for x in range(road_x0, road_x1 + 1):
        for z in range(road_z0, road_z1 + 1):
            p.set(x, 0, z, paving)
    for x in range(11, 14):
        for z in (-1, 0, 1):
            p.set(x, 0, z, paving)
    for x in range(10, 18):
        for z in range(-10, -4):
            p.set(x, 0, z, paving)
    yard_x0, yard_z0, yard_x1, yard_z1 = DIG_YARD
    for x in range(yard_x0, yard_x1 + 2):
        for z in range(yard_z0 - 1, yard_z1 + 2):
            if x == yard_x1 + 1 or z in (yard_z0 - 1, yard_z1 + 1):
                p.set(x, 0, z, state("hazard_band"))
    lamps = [(-14, 11), (12, 11), (22, 11), (32, 11), (-15, -30), (-15, -12), (-15, 2), (-30, road_z1 + 1)]
    lamps += [(yard_x0, yard_z0 - 1), (yard_x1 + 1, yard_z0 - 1), (yard_x0, yard_z1 + 1), (yard_x1 + 1, yard_z1 + 1)]
    for x, z in lamps:
        p.set(x, 1, z, state("deepcharter:company_lamp", active="true"))
    return p


# ------------------------------------------------------------------------------------------------------------- A. Pithead Works

def headframe(bin_y: int) -> Piece:
    """Boomtown's black lattice headframe at half its height: four lattice posts round the Conduit, X-braced every six blocks,
    a railed sheave deck at 22 with two 5-block wheels, a gantry and beacon over them at 30, back legs raking north to footings
    before the hoist house, ropes down the shaft to two skips and back to the drums. A riveted tipple bin hangs on its east
    face at bin_y with a hopper under it. SHAFT NO 1 on the board over the collar, the Company on the deck's front."""
    p = Piece("headframe")
    x0, x1 = POSTS_X
    z0, z1 = POSTS_Z
    for x in POSTS_X:
        for z in POSTS_Z:
            p.fill(x - 1, 0, z - 1, x + 1, 1, z + 1, state("concrete_footing"))
            parts.lattice_post(p, x, z, 2, DECK - 1, "lattice_girder")
    # The front face is open below 8, where the skips land at the collar.
    parts.xbraced_face(p, x0, x1, z1, 8, DECK - 2, "x")
    parts.xbraced_face(p, x0, x1, z0, 2, DECK - 2, "x")
    for x in POSTS_X:
        parts.xbraced_face(p, z0, z1, x, 2, DECK - 2, "z")
    # The deck, railed, and the bearings and axle of the wheels.
    p.fill(x0 - 1, DECK, z0 - 1, x1 + 1, DECK, z1 + 1, state("grating"))
    parts.railing_round(p, x0 - 1, z0 - 1, x1 + 1, z1 + 1, DECK + 1)
    for x in (-6, -1):
        p.fill(x, DECK + 1, -17, x, DECK + 3, -15, state("riveted_plate"))
        p.set(x, DECK + 4, -16, state("brass_trim"))
    p.beam(state("pipe_brass", axis="y"), (-5.5, HUB, WHEELS_Z), (-0.5, HUB, WHEELS_Z), thickness=0.5, segment=1.0)
    for wx in WHEELS_X:
        parts.sheave(p, (wx, HUB, WHEELS_Z), "x", WHEEL)
    # The gantry over the wheels and its beacon.
    for x in (-6, -1):
        p.fill(x, DECK + 5, -16, x, BEACON - 2, -16, state("steel_beam", axis="y"))
    p.fill(-6, BEACON - 1, -16, -1, BEACON - 1, -16, state("steel_beam", axis="x"))
    p.set(-4, BEACON, -16, state("floodlight", facing="south"))
    p.set(-3, BEACON - 1, -15, state("wall_lamp", facing="south"))
    # The Company on a red board at the deck's front, toward the square.
    p.fill(x0, DECK + 1, z1 + 1, x1, DECK + 2, z1 + 1, state("riveted_plate_red"))
    parts.sign(p, "company", x0, DECK + 2, z1 + 2, "south")
    # The collar on the Conduit, the board over it, the ropes down to the skips.
    p.fill(-5, CONDUIT_TOP + 1, -15, -3, CONDUIT_TOP + 1, -13, state("riveted_plate"))
    p.fill(-5, CONDUIT_TOP + 2, -15, -3, CONDUIT_TOP + 2, -13, state("hazard_band"))
    p.fill(x0 + 1, 8, z1, x1 - 1, 9, z1, state("riveted_plate_red"))
    parts.sign(p, "shaft", -6, 9, z1 + 1, "south")
    front = WHEELS_Z + WHEEL / 2
    # One skip on its way up, the other at the bank on the collar.
    for wx, skip_top in ((WHEELS_X[0], 19), (WHEELS_X[1], 15)):
        bx = int(wx // 1)
        p.fill(bx, skip_top - 2, -14, bx, skip_top, -14, state("riveted_plate_red"))
        p.set(bx, skip_top - 3, -14, state("hazard_band"))
        p.fill(bx, skip_top + 1, -14, bx, DECK - 1, -14, state("cable", axis="y"))
        p.beam(state("cable", axis="y"), (wx, HUB, front), (wx, skip_top + 0.9, front), thickness=0.16, segment=3.0)
    # Back legs from the deck to footings before the hoist house, with struts across them.
    top_z, foot_z = z0 + 0.5, -26.5
    for x in POSTS_X:
        p.fill(x - 1, 0, -28, x + 1, 1, -26, state("concrete_footing"))
        p.beam(state("lattice_girder", axis="y"), (x + 0.5, DECK - 0.5, top_z), (x + 0.5, 1.8, foot_z), thickness=1.0, segment=1.0)
    for y in (8.0, 15.0):
        z = top_z + (foot_z - top_z) * (DECK - 0.5 - y) / (DECK - 0.5 - 1.8)
        p.beam(state("lattice_girder", axis="y"), (x0 + 1.0, y, z), (x1, y, z), thickness=0.8, segment=1.0)
    # The ropes, from the top of each wheel back to its drum in the hoist house.
    for wx in WHEELS_X:
        p.beam(state("cable", axis="y"), (wx, HUB + WHEEL / 2 - 0.1, WHEELS_Z - 0.4), (wx, 6.5, -29.0), thickness=0.16, segment=3.0)
    # Amber lamps up the outer posts, and floodlights on the deck's corners.
    for y in range(6, DECK - 1, 6):
        p.set(x0 - 1, y, z1, state("wall_lamp", facing="west"))
        p.set(x1 + 1, y, z1, state("wall_lamp", facing="east"))
    for x, z, facing in ((x0 - 1, z1 + 1, "south"), (x1 + 1, z1 + 1, "south"), (x0 - 1, z0 - 1, "north"), (x1 + 1, z0 - 1, "north")):
        p.set(x, DECK + 1, z, state("floodlight", facing=facing))
    tipple_bin(p, bin_y)
    return p


def tipple_bin(p: Piece, y: int) -> None:
    """The riveted bin the skips tip into, hung on the east face of the headframe, banded at its top, a hopper under it and a
    chute back into the tower."""
    x0, x1 = POSTS_X[1] + 1, POSTS_X[1] + 3
    p.fill(x0, y, -16, x1, y + 3, -13, state("riveted_plate"))
    p.fill(x0, y + 3, -16, x1, y + 3, -13, state("hazard_band"))
    p.fill(x0, y - 1, -15, x1, y - 1, -14, state("riveted_plate"))
    cx = (x0 + x1 + 1) / 2
    p.beam(state("pipe", axis="y"), (cx, y - 1.0, -14.5), (cx - 2.0, y - 4.0, -14.0), thickness=0.8, segment=1.0)
    p.fill(x0, y + 4, -16, x1, y + 4, -13, state("grating"))
    for z in range(-16, -12):
        p.set(x1, y + 5, z, state("railing", facing="east"))


BIN_Y = 13


def bin_mouth() -> tuple[float, float, float]:
    """Where a conveyor leaves the tipple bin: the middle of its outer face, at the top of the bin."""
    return (POSTS_X[1] + 4.0, BIN_Y + 3.5, -14.5)


def hoist_house(doors: list[Door]) -> Piece:
    """The winding engine house the ropes run to, in the Works' language: riveted plate in red pilasters, glowing hatches, the rope
    ports in its south wall, a door on the west street, a ladder to its railed roof, and a riveted stack."""
    p = Piece("hoist_house")
    walls = parts.works_hall(p, -10, -36, 2, -30, 6, {"south": (-6, -2), "north": (-6, -2)}, dark("hoist_house"))
    south = walls["south"]
    for x in range(-5, -1):
        p.set(x, 6, -30, state("hazard_band"))
    for wx in WHEELS_X:
        p.clear(int(wx // 1), 6, -30)
    doors.append(Door("hoist_house", parts.door(p, walls["west"], -33), "west"))
    # Shut until the Hoist House's fuse is in (SITES): TownLights takes the shutter away then.
    for cell in SITES["hoist_house"]["door"]:
        p.set(*cell, state("shutter", facing="west"))
    parts.ladder(p, walls["east"], -33, 7)
    parts.wall_sign(p, south, "slogan", -4, 4)
    parts.stack(p, 5.5, -33.5, 1.3, 18)
    return p


def works(doors: list[Door]) -> Piece:
    """The compact ore house beside the headframe: one Works hall of two storeys, its bay and door on the square (the door between two terminals), the tipple
    bin's conveyor dropping into a crusher house on its roof, two ore bins on legs behind it and a stack."""
    p = Piece("works")
    x0, z0, x1, z1 = 3, -21, 16, -11
    walls = parts.works_hall(p, x0, z0, x1, z1, 8, {"south": (7, 9, 14), "north": (7, 12), "west": (-16,), "east": (-16,)},
                            dark("works"))
    front = walls["south"]
    parts.bay(p, front, 10, 13)
    doors.append(Door("works", parts.door(p, front, 6), "south"))
    doors.append(Door("works bay", front.outside(10, 1), "south", 4, 4))
    for x in (4, 5):
        p.set(x, 2, z1, state("gauge_panel", facing="south"))
    parts.wall_sign(p, front, "ore_house", 11.5, 7)
    parts.wall_sign(p, front, "company", 5.5, 7)
    for x in range(4, 16):
        if p.get(x, 8, z1 + 1) is None:
            p.set(x, 8, z1 + 1, state("pipe_brass", axis="x"))
    parts.ladder(p, walls["east"], -13, 9)
    # The crusher house on the roof, its hatches glowing, the conveyor from the tipple bin into its west wall.
    parts.machine_house(p, 9, -19, 14, -14, 10, 13, 12)
    for x in (10, 13):
        p.fill(x, 15, -17, x, 18, -17, state("pipe", axis="y"))
    parts.conveyor_truss(p, bin_mouth(), (9.0, 13.0, -16.5))
    # Two ore bins on legs behind the hall and the stack beside them.
    for cx in (6.5, 12.5):
        parts.silo(p, cx, -25.5, 2.2, 5, 14)
    p.fill(5, 15, -26, 14, 15, -25, state("grating"))
    parts.stack(p, 19.5, -17.5, 1.3, 22)
    # The ore cars on their track out of the bay.
    parts.track(p, 13, -15, -5)
    parts.ore_cars(p, 13, -8, 2)
    return p


# ------------------------------------------------------------------------------------------------------------- the rest of the town

def hangar(doors: list[Door]) -> Piece:
    """The hangar west of the square: a Works hall 15 x 15 with its bay, 4 wide and 4 high, on the west street, a pad for the pods
    on its floor and the console beside the bay (Hangar.java stands it from the anchor)."""
    p = Piece("hangar")
    x0, z0, x1, z1 = HANGAR_BOX[0], HANGAR_BOX[1], HANGAR_BOX[2], HANGAR_BOX[3]
    walls = parts.works_hall(p, x0, z0, x1, z1, HANGAR_HALL_TOP, {"east": (2, 12), "west": (4, 10), "north": (-26, -20), "south": (-26, -20)}, dark("hangar"))
    front = walls["east"]
    parts.bay(p, front, *HANGAR_BAY)
    doors.append(Door("hangar bay", front.outside(HANGAR_BAY[0], 1), "east", 4, 4))
    p.fill(-26, 0, 4, -20, 0, 10, state("hazard_band"))
    p.fill(-25, 0, 5, -21, 0, 9, state("riveted_plate"))
    parts.wall_sign(p, front, "hangar", 7, 7)
    hatch(p)
    return p


def hatch(p: Piece) -> None:
    """The square opening in the hangar's roof over the middle of the bay, in a frame of luminous paint with a lamp on each corner."""
    ax, _, az = HANGAR_ANCHOR
    frame = HATCH_HALF + 1
    for dx in range(-frame, frame + 1):
        for dz in range(-frame, frame + 1):
            if max(abs(dx), abs(dz)) <= HATCH_HALF:
                p.clear(ax + dx, HANGAR_ROOF_Y, az + dz)
            else:
                p.set(ax + dx, HANGAR_ROOF_Y, az + dz, state("lume_band"))
    for dx in (-frame, frame):
        for dz in (-frame, frame):
            p.set(ax + dx, HANGAR_ROOF_Y + 1, az + dz, state("deepcharter:company_lamp", active="true"))


def office(doors: list[Door]) -> Piece:
    """The Continuity Office in the east of the square: an open house whose floor has the blue pad the world spawn is on, the
    lectern and a low shelf, with the Continuity Plan leaflet (N04) on it, where a player's eyes look down on it."""
    p = Piece("office")
    walls = parts.cabin(p, 14, -4, 22, 4, 5, {"west": (-2, 2), "east": (-2, 2), "north": (18,), "south": (18,)}, dark("office"))
    west = walls["west"]
    doors.append(Door("continuity office", parts.door(p, west, 0), "west"))
    p.fill(17, 0, -1, 19, 0, 1, state("minecraft:light_blue_concrete"))
    p.set(21, 1, -3, state("minecraft:lectern", facing="west", has_book="false", powered="false"))
    p.fill(15, 1, -3, 16, 1, -3, state("minecraft:bookshelf"))
    p.set(15, 2, -3, state("deepcharter:note", note="4"))
    parts.wall_sign(p, west, "continuity", 0, 4)
    return p


def chapel(doors: list[Door]) -> Piece:
    """A small chapel on the west street, north of the apron, one candle on its altar. It burns, and nobody says why. The visitors'
    book (N03) lies on the altar's second block, and the pews are spruce slabs."""
    p = Piece("chapel")
    walls = parts.cabin(p, -24, -31, -16, -22, 6, {"east": (-29,), "west": (-26,), "north": (-20,), "south": (-20,)}, dark("chapel"))
    east = walls["east"]
    doors.append(Door("chapel", parts.door(p, east, -26), "east"))
    p.fill(-22, 1, -27, -22, 1, -26, state("brass_trim"))
    p.set(-22, 2, -26, state("minecraft:candle", candles="1", lit="true", waterlogged="false"))
    p.set(-22, 2, -27, state("deepcharter:note", note="3"))
    pew = state("minecraft:spruce_slab", type="bottom", waterlogged="false")
    for x in (-20, -18):
        for z in (-30, -29, -28, -24, -23):
            p.set(x, 1, z, pew)
    parts.wall_sign(p, east, "chapel", -26, 5)
    return p


def bunkhouse(doors: list[Door]) -> Piece:
    """Rows of bunks, all made up: eight beds in two rows along the long walls, an aisle between them."""
    p = Piece("bunkhouse")
    walls = parts.cabin(p, 23, 14, 36, 21, 5, {"north": (25, 33), "south": (25, 29, 33), "west": (17,), "east": (17,)}, dark("bunkhouse"))
    north = walls["north"]
    doors.append(Door("bunkhouse", parts.door(p, north, 29), "north"))
    for z in (15, 20):
        for x in (24, 27, 30, 33):
            p.set(x, 1, z, bed("foot"))
            p.set(x + 1, 1, z, bed("head"))
    parts.wall_sign(p, north, "bunkhouse", 29, 5)
    return p


def bed(part: str):
    return state("minecraft:white_bed", facing="east", occupied="false", part=part)


def brickworks(doors: list[Door]) -> Piece:
    """A kiln house behind the ore processor, on the west street: furnace hatches in its front and inside, the slag bricks
    of its last firing stacked beside it, a lamp over the door and its stack. All of its light waits for its fuse."""
    p = Piece("brickworks")
    walls = parts.cabin(p, -22, -20, -16, -16, 5, {"north": (-19,), "west": (-18,)}, dark("brickworks"))
    east = walls["east"]
    doors.append(Door("brickworks", parts.door(p, east, -18), "east"))
    for cell in SITES["brickworks"]["door"]:
        p.set(*cell, state("shutter", facing="east"))
    for z in (-19, -17):
        p.set(-21, 1, z, state("furnace_hatch", facing="east"))
    p.fill(-19, 1, -19, -18, 1, -19, state("deepcharter:slag_brick"))
    p.set(-18, 2, -19, state("deepcharter:slag_brick"))
    # The front reads apart from the chapel's: two hatches glow beside the door once the fuse is in, under a lamp, and
    # the bricks stand on the street.
    for z in (-19, -17):
        p.set(-16, 1, z, state("furnace_hatch", facing="east"))
    p.set(-15, 3, -18, state("wall_lamp", facing="east"))
    p.fill(-15, 1, -21, -15, 1, -20, state("deepcharter:slag_brick"))
    p.set(-15, 2, -20, state("deepcharter:slag_brick"))
    parts.stack(p, -20.5, -18.5, 0.8, 11)
    return p


def pay_office(doors: list[Door]) -> Piece:
    """A counter with a grille and a gate, and barrels of pay stubs that nobody came for; one stub (N02) lies on a barrel."""
    p = Piece("pay_office")
    walls = parts.cabin(p, -14, 14, -6, 22, 5, {"north": (-8,), "south": (-10,), "west": (18,), "east": (18,)}, dark("pay_office"))
    north = walls["north"]
    doors.append(Door("pay office", parts.door(p, north, -12), "north"))
    # Shut until the Pay Office's fuse is in (SITES): TownLights takes the shutter away then.
    for cell in SITES["pay_office"]["door"]:
        p.set(*cell, state("shutter", facing="north"))
    p.fill(-13, 1, 17, -8, 1, 17, state("riveted_plate"))
    p.fill(-13, 2, 17, -8, 2, 17, state("grating"))
    for x in (-13, -11, -9, -7):
        p.set(x, 1, 20, state("minecraft:barrel", facing="up", open="false"))
    p.set(-11, 2, 20, state("deepcharter:note", note="2"))
    parts.wall_sign(p, north, "pay_office", -11, 5)
    return p


def personnel_office(doors: list[Door]) -> Piece:
    """Joy's desk, with her calendar (N01) on it: she recorded the templates."""
    p = Piece("personnel_office")
    walls = parts.cabin(p, 12, 14, 20, 22, 5, {"north": (13, 19), "south": (16,), "west": (18,), "east": (18,)}, dark("personnel_office"))
    north = walls["north"]
    doors.append(Door("personnel office", parts.door(p, north, 16), "north"))
    # Shut until the Personnel Office's fuse is in (SITES).
    for cell in SITES["personnel_office"]["door"]:
        p.set(*cell, state("shutter", facing="north"))
    p.fill(15, 1, 20, 17, 1, 20, state("minecraft:spruce_planks"))
    p.set(16, 2, 20, state("deepcharter:note", note="1"))
    parts.wall_sign(p, north, "personnel", 16, 5)
    return p


def lamp_and_pick(doors: list[Door]) -> Piece:
    """The miners' bar, burned out: no lamps lit inside, only a dim glow (parts.dim_glow), a scorch of coal on its floor, a counter with stools and barrels, the canteen dispenser, and its lit
    sign over a door that faces the square across the south street."""
    p = Piece("lamp_and_pick")
    walls = parts.cabin(p, -3, 14, 9, 24, 5, {"north": (0, 6), "south": (3,), "west": (19,), "east": (19,)}, dark("lamp_and_pick"))
    north = walls["north"]
    doors.append(Door("the Lamp and Pick", parts.door(p, north, 3), "north"))
    p.fill(1, 0, 16, 5, 0, 18, state("minecraft:coal_block"))
    p.fill(-2, 1, 21, 6, 1, 21, state("riveted_plate"))
    p.fill(-2, 2, 21, 6, 2, 21, state("brass_trim"))
    for x in (0, 2, 4):
        p.set(x, 1, 19, state("pipe", axis="y"))
    for x in (-1, 1, 3, 5, 7):
        p.set(x, 1, 23, state("minecraft:barrel", facing="up", open="false"))
    # The canteen dispenser: a ration on every use (CanteenBlock). It gives no light, so the room stays dark.
    p.set(8, 1, 20, state("canteen", facing=walls["east"].inward))
    parts.wall_sign(p, north, "bar", 3, 5)
    return p


# ------------------------------------------------------------------------------------------------------------- the town

# Where each anchor is, from the pad's centre: the block a player stands in, for the terminals the lower half's block,
# for the statue the block he stands in (over his plinth), for the candle the candle's block, for the Conduit its centre column.
ANCHORS = {
    **{name: at for name, (at, _) in TERMINALS.items()},
    "hangar": HANGAR_ANCHOR,
    "continuity_office": (18, 1, 0),
    "statue": (0, PLINTH_TOP + 1, 0),
    "chapel_candle": (-22, 2, -26),
    "bunkhouse": (29, 1, 17),
    "pay_office": (-12, 1, 15),
    "personnel_office": (16, 1, 16),
    "lamp_and_pick": (3, 1, 16),
    "conduit": (-4, 1, -14),
}


@dataclass(frozen=True)
class Town:
    """What ColonyBuilder places: the pieces (each with its structure path under colony/), the doors, the anchors, and the pieces
    a work order places later."""

    pieces: list[tuple[str, Piece]]
    later: list[tuple[str, Piece]]
    doors: list[Door]
    anchors: dict[str, tuple[int, int, int]]
    # The Haul Road's pieces (road.py), which stand outside the pad and take no part in the town's power.
    road: list[tuple[str, Piece]]

    def rooms(self) -> list[tuple[str, tuple[int, int, int], tuple[int, int, int], bool]]:
        """Every room of every piece (the piece's path, the room's low corner and high corner, whether it is dark), in colony coordinates."""
        return [(path, low, high, dark) for path, piece in self.pieces for low, high, dark in piece.rooms]


def build() -> Town:
    doors: list[Door] = []
    built = [
        ("square", square()),
        ("pipe_run", pipe_run()),
        ("apron", apron()),
        ("headframe", headframe(BIN_Y)),
        ("works", works(doors)),
        ("hoist_house", hoist_house(doors)),
        ("hangar", hangar(doors)),
        ("office", office(doors)),
        ("chapel", chapel(doors)),
        ("bunkhouse", bunkhouse(doors)),
        ("brickworks", brickworks(doors)),
        ("pay_office", pay_office(doors)),
        ("personnel_office", personnel_office(doors)),
        ("lamp_and_pick", lamp_and_pick(doors)),
        ("gate", gate()),
    ]
    # The paving goes round everything else's ground row.
    taken = {(x, z) for _, piece in built for (x, y, z) in piece.blocks if y == 0}
    street = streets()
    for (x, y, z) in [pos for pos in street.blocks if pos[1] == 0]:
        if (x, z) in taken:
            street.clear(x, y, z)
    built.insert(1, ("streets", street))
    for _, piece in built:
        _keep_clear(piece)
        taken = site_cells() & set(piece.blocks)
        if taken:
            raise ValueError(f"{piece.name}: blocks at {sorted(taken)}, where a building's breaker, door or terminal stands")
    return Town(built, [("host_hands", hands())], doors, dict(ANCHORS), road.pieces())


# The blocks of the town that need power: every one of them is out until the fuse is in (TownLights).
SWITCHED = ("deepcharter:wall_lamp", "deepcharter:floodlight", "deepcharter:furnace_hatch", "deepcharter:gauge_panel",
            "deepcharter:company_lamp")


def site_cells() -> set[tuple[int, int, int]]:
    """The cells a site's runtime parts stand in, which no piece may fill: the breaker and both halves of the terminal. (The
    building's own piece fills its doorway with the shutter.)"""
    cells = set()
    for site in SITES.values():
        cells.add(site["breaker"])
        if "terminal" in site:
            x, y, z = site["terminal"]
            cells |= {(x, y, z), (x, y + 1, z)}
    return cells


# The lamps the power does not switch: the Continuity Office's own battery lamp (#2223), inside its west door on the north
# side, so the room a new player starts in can be seen before the fuse goes in; and the gate's (GATE_LAMP, #2253), so the
# breaker is found in the dark.
EMERGENCY_LAMP = (15, 4, -2)
UNSWITCHED_LAMPS = (EMERGENCY_LAMP, GATE_LAMP)
# Lamps a colony built earlier has and a new one does not, which the power still switches there: the street lamp that stood
# by the road's south verge at the gate, where it hid the breaker (#2253).
RETIRED_LAMPS = (((WEST_ROAD[0], 1, WEST_ROAD_Z1 + 1), "deepcharter:company_lamp"),)


def lights(built: Town) -> list[tuple[tuple[int, int, int], str, str | None]]:
    """Every block of the built town that the power switches, as (position, block id, building), in position order: the
    lamps and glowing panels, the lit tiles of the signs, and the dim glow of the dark rooms. The building is the id of
    the shut building a block belongs to (SITES), which also needs that building's fuse, or None. The chapel's candle and
    the two battery lamps (UNSWITCHED_LAMPS) burn without either."""
    found = []
    of = {pos: path for path, piece in built.pieces if path in SITES for pos in piece.blocks}
    cells = world(built)
    for lamp in UNSWITCHED_LAMPS:
        if cells.get(lamp, ("",))[0] != "deepcharter:wall_lamp":
            raise ValueError(f"the battery lamp at {lamp} is not a wall lamp")
    for pos, (name, props) in cells.items():
        if pos in UNSWITCHED_LAMPS:
            continue
        lit_sign = name == "deepcharter:enamel_sign" and signs.lit(int(props["tile"]))
        if name in SWITCHED or name == "minecraft:light" or lit_sign:
            found.append((pos, name, of.get(pos)))
    return sorted(found, key=lambda light: light[0])


def world(built: Town) -> dict[tuple[int, int, int], tuple[str, dict]]:
    """Every block of every piece the colony builds, in colony coordinates, the later piece over the earlier on the ground row (a
    footing over the square's paving). Fails for a cell above the ground two pieces both set: one of them would overwrite the other
    when ColonyBuilder places them."""
    cells: dict[tuple[int, int, int], tuple[str, dict]] = {}
    owner: dict[tuple[int, int, int], str] = {}
    for path, piece in built.pieces:
        for pos, s in piece.blocks.items():
            if pos in cells and pos[1] > 0:
                raise ValueError(f"{path} and {owner[pos]} both set the block at {pos}")
            cells[pos] = s
            owner[pos] = path
    return cells
