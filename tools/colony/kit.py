"""The colony kit: every block the colony is built from, with its block-state properties, blockstate file, models and
item definition. ColonyKit.java registers the same blocks; AssetCompletenessTest fails when a state has no variant.

A kit block is one of a few kinds (cube, facing, pillar). Its textures are recipes in tools/textures/recipes/colony_kit.json,
drawn by tools/textures/texgen.py into textures/block/colony/. The display-only pieces (the statue, sheave wheels, the trussed
conveyor) are states of one block, colony_sculpture, which is never placed: block-display entities draw it, scaled and turned.
"""
import math
from dataclasses import dataclass, field
from typing import Callable

from models import Box, Model, cube_all

NS = "deepcharter"
TEX = f"{NS}:block/colony/"
FACINGS = {"north": 0, "east": 90, "south": 180, "west": 270}
AXES = ("x", "y", "z")
# The number of tile states of the enamel sign; KitSignBlock.TILES in Java. signs.py says what each tile shows.
SIGN_TILES = 96


@dataclass(frozen=True)
class KitBlock:
    name: str
    english: str
    properties: dict[str, tuple[str, ...]]
    blockstate: Callable[[], dict]
    models: Callable[[], dict[str, Model]]
    item_model: str
    # The value a structure gets for a property it does not name.
    defaults: dict[str, str] = field(default_factory=dict)

    @property
    def id(self) -> str:
        return f"{NS}:{self.name}"

    def state(self, **props: str) -> tuple[str, dict[str, str]]:
        """A block state of this block, as a structure palette names it. Every property must be given and valid."""
        given = {**self.defaults, **{k: str(v) for k, v in props.items()}}
        if set(given) != set(self.properties):
            raise ValueError(f"{self.name} has properties {sorted(self.properties)}, got {sorted(given)}")
        for key, value in given.items():
            if value not in self.properties[key]:
                raise ValueError(f"{self.name}: {key}={value} is not one of {self.properties[key]}")
        return self.id, given


def halo(colour: str) -> str:
    """The soft glow texture of one of the three light colours (warm, sodium, cold): textures/block/glow/halo_<colour>."""
    return f"{NS}:block/glow/halo_{colour}"


def tex(name: str) -> str:
    return TEX + name


def model_id(name: str) -> str:
    return f"{NS}:block/colony/{name}"


# ---------------------------------------------------------------------------------------------------------------- the kinds

def cube(name: str, english: str, variants: tuple[tuple[str, int], ...] = ()) -> KitBlock:
    """A full block of one texture, or of weighted texture variants (suffix, weight) picked at random per block, so a wall of it
    does not repeat one 16-pixel tile; the first variant is the plain texture."""
    if not variants:
        return KitBlock(name, english, {}, lambda: {"variants": {"": {"model": model_id(name)}}},
                        lambda: {name: cube_all(tex(name))}, model_id(name))
    names = [name + suffix for suffix, _ in variants]

    def states():
        return {"variants": {"": [{"model": model_id(n), "weight": w} for n, (_, w) in zip(names, variants)]}}
    return KitBlock(name, english, {}, states, lambda: {n: cube_all(tex(n)) for n in names}, model_id(name))


WEAR = (("", 8), ("_streaked", 3), ("_patched", 2))


def facing_variants(model: str, extra: str = "") -> dict:
    return {f"facing={f}{extra}": ({"model": model, "y": y} if y else {"model": model}) for f, y in FACINGS.items()}


def facing(name: str, english: str, build: Callable[[], Model]) -> KitBlock:
    """Faces one of four ways; the model is drawn facing north (its front at z = 0) and turned for the others."""
    return KitBlock(name, english, {"facing": tuple(FACINGS)}, lambda: {"variants": facing_variants(model_id(name))},
                    lambda: {name: build()}, model_id(name))


def pillar(name: str, english: str, build: Callable[[], Model]) -> KitBlock:
    """Runs along one of three axes; the model is drawn along Y."""
    def states():
        m = model_id(name)
        return {"variants": {"axis=y": {"model": m}, "axis=z": {"model": m, "x": 90}, "axis=x": {"model": m, "x": 90, "y": 90}}}
    return KitBlock(name, english, {"axis": AXES}, states, lambda: {name: build()}, model_id(name))


# ---------------------------------------------------------------------------------------------------------------- shapes

def framed_cube(front: str, glow: str | None = None, halo_colour: str | None = None, lit: bool = True) -> Model:
    """A full block whose north face is front (with an optional glow layer over it, and an optional halo of a light colour in front
    of that) and whose other faces are side."""
    side = "riveted_plate"
    textures = {"front": tex(front), "side": tex(side), "particle": tex(side)}
    boxes = [Box((0, 0, 0), (16, 16, 16), {"north": "#front", "*": "#side"}, cull=True)]
    if glow and lit:
        textures["glow"] = tex(glow)
        boxes.append(Box((0, 0, -0.01), (16, 16, 0), {"north": "#glow"}, glow=True))
    if halo_colour and lit:
        textures["halo"] = halo(halo_colour)
        boxes.append(halo_z(-0.8, (-4, 20), (-4, 20), both=False))
    return Model(textures, boxes)


def window(glass: str, side: str) -> Model:
    """A window in a wall: the glazing (a frame round clear panes, a cutout) on the north and south faces (the outside and the
    inside), the plain frame on the other four."""
    textures = {"glass": tex(glass), "side": tex(side), "particle": tex(side)}
    boxes = [Box((0, 0, 0), (16, 16, 16), {"north": "#glass", "south": "#glass", "*": "#side"}, cull=True)]
    return Model(textures, boxes)


# How far a steel beam runs on past each end of its block, in model units. The beam is inset 2 units from the sides of its block, so where
# one meets another at a right angle (a post under a header, a header against a post) its end stops 2 units short of the other's side: a visible gap.
# The beam's own profile carries on across that gap, inside the next block, where it meets the other beam's side (#241). It has no cap, so a
# stack of beams has no plate in the channel of the one above, and a beam that ends in the open shows its recessed end.
BEAM_REACH = 2.0


def i_beam() -> Model:
    t = {"flange": tex("beam"), "web": tex("beam_web"), "end": tex("beam_end"), "particle": tex("beam")}
    profile = (((2, 2), (14, 4.5), {"*": "#flange"}), ((2, 11.5), (14, 14), {"*": "#flange"}),
               ((6.75, 4.5), (9.25, 11.5), {"*": "#web", "north": None, "south": None}))
    boxes = [Box((lo[0], 0, lo[1]), (hi[0], 16, hi[1]), {**faces, "up": "#end", "down": "#end"}, cull=True) for lo, hi, faces in profile]
    for lo, hi, faces in profile:
        for y0, y1 in ((-BEAM_REACH, 0), (16, 16 + BEAM_REACH)):
            boxes.append(Box((lo[0], y0, lo[1]), (hi[0], y1, hi[1]), {**faces, "up": None, "down": None}))
    return Model(t, boxes)


def lattice(texture: str) -> Model:
    """A latticed box girder: four open-laced faces round a hollow core. Each wall is also drawn facing in, so the far lacing shows
    through the near one."""
    t = {"lattice": tex(texture), "end": tex(texture + "_end"), "particle": tex(texture)}
    e = 0.02
    return Model(t, [
        Box((0, 0, 0), (16, 16, 16), {"north": "#lattice", "south": "#lattice", "east": "#lattice", "west": "#lattice",
                                      "up": "#end", "down": "#end"}, cull=True),
        Box((0, 0, 16 - e), (16, 16, 16), {"north": "#lattice"}),
        Box((0, 0, 0), (16, 16, e), {"south": "#lattice"}),
        Box((16 - e, 0, 0), (16, 16, 16), {"west": "#lattice"}),
        Box((0, 0, 0), (e, 16, 16), {"east": "#lattice"}),
    ], ambient_occlusion=False)


def pipe(texture: str) -> Model:
    t = {"pipe": tex(texture), "flange": tex(texture + "_flange"), "particle": tex(texture)}
    return Model(t, [
        Box((5, 0, 5), (11, 16, 11), {"*": "#pipe", "up": "#flange", "down": "#flange"}, cull=True),
        Box((4, 0, 4), (12, 1.5, 12), {"*": "#flange"}, cull=True),
    ])


# Each arm of a pipe joint is drawn pointing down; the blockstate turns it to each direction its state names.
ARM_TURNS = {"down": {}, "up": {"x": 180}, "south": {"x": 90}, "north": {"x": 270}, "west": {"x": 90, "y": 90},
             "east": {"x": 90, "y": 270}}


def joint_core(texture: str) -> Model:
    """A pipe joint's knuckle: a flanged cube a size up from the pipe, so a turn reads as a fitting, not two pipes meeting."""
    t = {"flange": tex(texture + "_flange"), "particle": tex(texture)}
    return Model(t, [Box((4, 4, 4), (12, 12, 12), {"*": "#flange"})])


def _joint_arm_boxes() -> list:
    """One arm, from the knuckle down to the block's face, with the pipe's flange ring where it meets the next pipe."""
    return [
        Box((5, 0, 5), (11, 4, 11), {"*": "#pipe", "up": None, "down": "#flange"}, cull=True),
        Box((4, 0, 4), (12, 1.5, 12), {"*": "#flange"}, cull=True),
    ]


def joint_arm(texture: str) -> Model:
    t = {"pipe": tex(texture), "flange": tex(texture + "_flange"), "particle": tex(texture)}
    return Model(t, _joint_arm_boxes())


def joint_item(texture: str) -> Model:
    """The joint as an item: an elbow, its knuckle with arms down and north."""
    north = [Box((5, 5, 0), (11, 11, 4), {"*": "#pipe", "south": None, "north": "#flange"}),
             Box((4, 4, 0), (12, 12, 1.5), {"*": "#flange"})]
    return Model(joint_arm(texture).textures, joint_core(texture).boxes + _joint_arm_boxes() + north)


def cable() -> Model:
    t = {"cable": tex("cable"), "particle": tex("cable")}
    return Model(t, [Box((7, 0, 7), (9, 16, 9), {"*": "#cable"}, cull=True)], ambient_occlusion=False)


def brace(texture: str) -> Model:
    """A 45-degree lattice brace rising toward the north: one member along the block's diagonal, so braces set diagonally in a
    line join end to end."""
    t = {"lattice": tex(texture), "end": tex(texture + "_end"), "particle": tex(texture)}
    half = 8 * math.pow(2, 0.5)
    return Model(t, [
        Box((3, 3, 8 - half), (13, 13, 8 + half), {"*": "#lattice", "north": "#end", "south": "#end"}, rotation=(45, 0, 0)),
    ], ambient_occlusion=False)


def railing() -> Model:
    """A catwalk railing on the north edge of its block: two posts, a top rail, a knee rail and a kick plate."""
    t = {"rail": tex("railing"), "kick": tex("hazard_band"), "particle": tex("railing")}
    return Model(t, [
        Box((1, 0, 0.5), (2.5, 15, 2), {"*": "#rail"}),
        Box((13.5, 0, 0.5), (15, 15, 2), {"*": "#rail"}),
        Box((0, 14, 0.25), (16, 15.5, 2.25), {"*": "#rail"}),
        Box((0, 8, 0.75), (16, 9, 1.75), {"*": "#rail"}),
        Box((0, 0, 0.75), (16, 2, 1.5), {"*": "#kick"}),
    ], ambient_occlusion=False)


def halo_x(y: tuple[float, float], z: tuple[float, float]) -> Box:
    """A flat glow plane across x through the middle of the block, seen from both sides: a halo round a lens (texture variable #halo,
    a translucent soft glow)."""
    return Box((8, y[0], z[0]), (8, y[1], z[1]), {"east": "#halo", "west": "#halo"}, glow=True, full_uv=True)


def halo_z(z: float, x: tuple[float, float], y: tuple[float, float], both: bool = True) -> Box:
    """A flat glow plane across z at {z}: seen from the north only, or from both sides."""
    faces = {"north": "#halo", "south": "#halo"} if both else {"north": "#halo"}
    return Box((x[0], y[0], z), (x[1], y[1], z), faces, glow=True, full_uv=True)


def wall_lamp(lit: bool = True) -> Model:
    """A caged sodium lamp on an arm, fixed to the wall behind it (south) and facing north. Out, its glass is dark iron and
    nothing about it glows."""
    t = {"iron": tex("lamp_iron"), "lit": tex("lamp_lit" if lit else "lamp_iron"), "particle": tex("lamp_iron")}
    boxes = [
        Box((6, 4, 13), (10, 12, 16), {"*": "#iron"}),
        Box((7, 10, 6), (9, 11.5, 13), {"*": "#iron"}),
        Box((5, 6.5, 4), (11, 10, 9), {"*": "#iron"}),
        Box((5.5, 3, 4.5), (10.5, 6.5, 8.5), {"*": "#lit", "up": None}, glow=lit),
        Box((6.5, 2.5, 5.5), (9.5, 3, 7.5), {"*": "#iron"}),
    ]
    if lit:
        t["halo"] = halo("sodium")
        boxes += [halo_x((-7, 17), (-4, 20)), halo_z(5, (-4, 20), (-7, 17))]
    return Model(t, boxes, ambient_occlusion=False)


def floodlight(lit: bool = True) -> Model:
    """A floodlight box on a yoke, its lens tilted down to the north."""
    t = {"iron": tex("lamp_iron"), "lens": tex("flood_lens" if lit else "lamp_iron"), "particle": tex("lamp_iron")}
    boxes = [
        Box((7, 0, 9), (9, 6, 11), {"*": "#iron"}),
        Box((3, 5, 4), (13, 13, 12), {"*": "#iron"}, rotation=(-25, 0, 0), pivot=(8, 9, 8)),
        Box((3.5, 5.5, 3.95), (12.5, 12.5, 4), {"north": "#lens"}, rotation=(-25, 0, 0), pivot=(8, 9, 8), glow=lit),
    ]
    if lit:
        t["halo"] = halo("sodium")
        boxes += [halo_z(2.5, (-5, 21), (-3, 21)), halo_x((-3, 21), (-8, 16))]
    return Model(t, boxes, ambient_occlusion=False)


def lume_band() -> Model:
    """Hazard paint with luminous chevrons on every side: it glows faintly of itself and gives no light, so the gate is
    found in a town with no power."""
    t = {"base": tex("hazard_band"), "glow": tex("lume_stripes"), "particle": tex("hazard_band")}
    return Model(t, [Box((0, 0, 0), (16, 16, 16), {"*": "#base"}, cull=True),
                     Box((-0.01, 0, -0.01), (16.01, 16, 16.01), {"north": "#glow", "south": "#glow", "east": "#glow",
                                                                 "west": "#glow"}, glow=True)])


def breaker(on: bool) -> Model:
    """The gate breaker, facing north: an iron cabinet on a footing, a fuse socket in its face and a knife lever beside
    it. Off, the socket is empty, ringed in luminous paint, and the lever hangs down. On, the fuse is in, the lever is up
    and the pilot lamp burns."""
    t = {"iron": tex("lamp_iron"), "plate": tex("riveted_plate_red"), "brass": tex("brass_trim"),
         "hazard": tex("hazard_band"), "lume": tex("lume"), "particle": tex("riveted_plate_red")}
    boxes = [
        Box((1, 0, 6), (15, 2, 15), {"*": "#iron"}),
        Box((2, 2, 7), (14, 15, 14), {"*": "#plate"}),
        Box((1.5, 15, 6.5), (14.5, 16, 14.5), {"*": "#hazard"}),
        # The socket's brass surround, open in the middle.
        Box((3, 11.5, 6.5), (9, 12.5, 7), {"*": "#brass"}),
        Box((3, 5.5, 6.5), (9, 6.5, 7), {"*": "#brass"}),
        Box((3, 6.5, 6.5), (4, 11.5, 7), {"*": "#brass"}),
        Box((8, 6.5, 6.5), (9, 11.5, 7), {"*": "#brass"}),
        # A luminous arrow under the socket, so it is found in the dark.
        Box((3.5, 3.5, 6.9), (8.5, 4.5, 7), {"north": "#lume"}, glow=True),
        Box((5, 4.5, 6.9), (7, 5, 7), {"north": "#lume"}, glow=True),
        # The lever's pivot.
        Box((10.5, 8, 6), (12.5, 10, 7), {"*": "#iron"}),
    ]
    if on:
        t["fuse"] = tex("fuse_ceramic")
        t["pilot"] = tex("lamp_lit")
        boxes += [
            Box((4.5, 7, 5.5), (7.5, 11, 7), {"*": "#fuse"}),
            Box((4.25, 7, 5.25), (7.75, 8, 7), {"*": "#brass"}),
            Box((4.25, 10, 5.25), (7.75, 11, 7), {"*": "#brass"}),
            Box((11, 9, 4.5), (12, 14, 6), {"*": "#iron"}),
            Box((10, 13, 3.5), (13, 15, 5.5), {"*": "#hazard"}),
            Box((10.5, 3.5, 6.5), (12.5, 5.5, 7), {"*": "#pilot"}, glow=True),
        ]
    else:
        boxes += [
            Box((11, 4, 4.5), (12, 9, 6), {"*": "#iron"}),
            Box((10, 3, 3.5), (13, 5, 5.5), {"*": "#hazard"}),
            Box((11, 3.5, 3.4), (12, 4.5, 3.5), {"north": "#lume"}, glow=True),
        ]
    return Model(t, boxes, ambient_occlusion=False)


def fuse_rack(full: bool) -> Model:
    """The fuse box beside the breaker: a low open iron box on legs, the spare gate fuse lying across it, its band painted
    luminous. Empty once the breaker has its fuse."""
    t = {"iron": tex("lamp_iron"), "plate": tex("riveted_plate"), "hazard": tex("hazard_band"),
         "particle": tex("riveted_plate")}
    boxes = [Box((x, 0, z), (x + 2, 5, z + 2), {"*": "#iron"}) for x in (2, 12) for z in (4, 10)]
    boxes += [
        Box((1, 5, 3), (15, 6, 13), {"*": "#plate"}),
        Box((1, 6, 3), (15, 8, 4), {"*": "#hazard"}),
        Box((1, 6, 12), (15, 8, 13), {"*": "#plate"}),
        Box((1, 6, 4), (2, 8, 12), {"*": "#plate"}),
        Box((14, 6, 4), (15, 8, 12), {"*": "#plate"}),
    ]
    if full:
        t.update({"fuse": tex("fuse_ceramic"), "brass": tex("brass_trim"), "lume": tex("lume")})
        boxes += [
            Box((4, 7, 5.5), (12, 11, 10.5), {"*": "#fuse"}),
            Box((3, 6.5, 5), (5, 11.5, 11), {"*": "#brass"}),
            Box((11, 6.5, 5), (13, 11.5, 11), {"*": "#brass"}),
            Box((7, 6.9, 5.4), (9, 11.1, 10.6), {"*": "#lume"}, glow=True),
        ]
    return Model(t, boxes, ambient_occlusion=False)


def hauler_locker(full: bool) -> Model:
    """The hauler's toolbox set down by the road: a red steel chest as wide as its block, with brass corners, a
    luminous band and its lid propped open. The gate fuse lies in it until the town has it."""
    t = {"red": tex("riveted_plate_red"), "iron": tex("lamp_iron"), "brass": tex("brass_trim"),
         "lume": tex("lume"), "particle": tex("riveted_plate_red")}
    boxes = [
        Box((0, 0, 2), (16, 2, 14), {"*": "#iron"}),
        Box((0, 2, 2), (16, 11, 3), {"*": "#red"}),
        Box((0, 2, 13), (16, 11, 14), {"*": "#red"}),
        Box((0, 2, 3), (1, 11, 13), {"*": "#red"}),
        Box((15, 2, 3), (16, 11, 13), {"*": "#red"}),
        Box((0, 6, 1.9), (16, 8, 2), {"*": "#lume"}, glow=True),
        # The lid, standing open at the back (south).
        Box((0, 11, 14), (16, 16, 15), {"*": "#red"}),
    ]
    boxes += [Box((x, 10, z), (x + 2, 12, z + 2), {"*": "#brass"}) for x in (0, 14) for z in (2, 12)]
    if full:
        t.update({"fuse": tex("fuse_ceramic")})
        boxes += [
            Box((3, 8, 5), (13, 13, 11), {"*": "#fuse"}),
            Box((2, 7.5, 4.5), (4, 13.5, 11.5), {"*": "#brass"}),
            Box((12, 7.5, 4.5), (14, 13.5, 11.5), {"*": "#brass"}),
            Box((7, 7.9, 4.9), (9, 13.1, 11.1), {"*": "#lume"}, glow=True),
        ]
    return Model(t, boxes, ambient_occlusion=False)


def shutter() -> Model:
    """The Company's roller shutter in a shut building's doorway: ribbed steel across the middle of the block, with a
    lock plate in luminous paint on both faces, so a shut door reads as shut in a town with no lamps."""
    t = {"steel": tex("shutter"), "brass": tex("brass_trim"), "lume": tex("lume"), "particle": tex("shutter")}
    return Model(t, [
        Box((0, 0, 6), (16, 16, 10), {"*": "#steel"}),
        Box((5.5, 6, 5.75), (10.5, 10, 10.25), {"*": "#brass"}),
        Box((7, 7, 5.7), (9, 9, 5.75), {"north": "#lume"}, glow=True),
        Box((7, 7, 10.25), (9, 9, 10.3), {"south": "#lume"}, glow=True),
    ])


def sign_tile(index: int, lit: bool = True) -> Model:
    """One tile of a Company sign: a plate 2 units thick against the wall behind it (south), its face to the north, with the lit
    letters of a lit sign drawn full-bright over it while it has power."""
    import signs
    t = {"face": tex(f"sign/tile_{index}"), "edge": tex("sign_edge"), "particle": tex("sign_edge")}
    boxes = [Box((0, 0, 14), (16, 16, 16), {"north": "#face", "*": "#edge"})]
    if signs.lit(index) and lit:
        t["glow"] = tex(f"sign/tile_{index}_glow")
        boxes.append(Box((0, 0, 13.98), (16, 16, 14), {"north": "#glow"}, glow=True))
    return Model(t, boxes)


def steel_ladder() -> Model:
    """A safety-yellow steel ladder on the wall behind it (south): two stiles and four rungs."""
    t = {"rail": tex("railing"), "particle": tex("railing")}
    boxes = [Box((2, 0, 14), (3.5, 16, 15.5), {"*": "#rail"}), Box((12.5, 0, 14), (14, 16, 15.5), {"*": "#rail"})]
    for y in (2, 6, 10, 14):
        boxes.append(Box((3.5, y, 14.4), (12.5, y + 1, 15.2), {"*": "#rail"}))
    return Model(t, boxes, ambient_occlusion=False)


def mine_track() -> Model:
    """Mine track running north: two steel rails on three sleepers, flat on the ground."""
    t = {"rail": tex("track_rail"), "sleeper": tex("track_sleeper"), "particle": tex("track_sleeper")}
    boxes = [Box((0, 0, z), (16, 1.5, z + 3), {"*": "#sleeper", "down": None}) for z in (1.5, 6.5, 11.5)]
    for x in (3, 11.5):
        boxes.append(Box((x, 1.5, 0), (x + 1.5, 3, 16), {"*": "#rail", "down": None}))
    return Model(t, boxes, ambient_occlusion=False)


def ore_car(looted: bool = False) -> Model:
    """A riveted ore car on four iron wheels, its tub heaped with ore, coupled front and back. It runs north and south, and stands on
    its own length of mine track (the sleepers and rails of mine_track under it), so it replaces a track block and never floats.
    A looted car (its ration tins taken, OreCarBlock) is the same car with the heap gone and the bare tub showing."""
    t = {"tub": tex("ore_car"), "ore": tex("ore_car_load"), "iron": tex("lamp_iron"), "rim": tex("beam"), "rail": tex("track_rail"),
         "sleeper": tex("track_sleeper"), "particle": tex("ore_car")}
    boxes = [Box((0, 0, z), (16, 1.5, z + 3), {"*": "#sleeper", "down": None}) for z in (1.5, 6.5, 11.5)]
    for x in (3, 11.5):
        boxes.append(Box((x, 1.5, 0), (x + 1.5, 3, 16), {"*": "#rail", "down": None}))
    lift = 3

    def car(lo, hi, faces):
        return Box((lo[0], lo[1] + lift, lo[2]), (hi[0], hi[1] + lift, hi[2]), faces)

    for x0, x1 in ((2.5, 4), (12, 13.5)):
        for z0 in (2, 11):
            boxes.append(car((x0, 0, z0), (x1, 4, z0 + 3), {"*": "#iron"}))
    boxes.append(car((3, 2.5, 1.5), (13, 5, 14.5), {"*": "#iron"}))
    boxes.append(car((1.5, 5, 1), (14.5, 12, 15), {"*": "#tub", "up": "#tub" if looted else "#ore", "down": "#iron"}))
    boxes.append(car((1, 12, 0.5), (15, 13.5, 2), {"*": "#rim"}))
    boxes.append(car((1, 12, 14), (15, 13.5, 15.5), {"*": "#rim"}))
    boxes.append(car((1, 12, 2), (2.5, 13.5, 14), {"*": "#rim"}))
    boxes.append(car((13.5, 12, 2), (15, 13.5, 14), {"*": "#rim"}))
    if not looted:
        boxes.append(car((3, 12, 3), (13, 13.5, 13), {"*": "#ore", "down": None}))
    for z0, z1 in ((0, 1), (15, 16)):
        boxes.append(car((7, 6, z0), (9, 8, z1), {"*": "#iron"}))
    return Model(t, boxes)


# ---------------------------------------------------------------------------------------------------------------- the catalogue

def _joint(name: str, english: str, texture: str) -> KitBlock:
    """A pipe's joint (KitJointBlock): its knuckle always, and an arm to each direction whose property is true, as a fence."""
    core, arm = f"{name}_core", f"{name}_arm"

    def states():
        parts = [{"apply": {"model": model_id(core)}}]
        for direction, turn in ARM_TURNS.items():
            parts.append({"when": {direction: "true"}, "apply": {"model": model_id(arm), **turn}})
        return {"multipart": parts}

    return KitBlock(name, english, {d: ("false", "true") for d in ARM_TURNS}, states,
                    lambda: {core: joint_core(texture), arm: joint_arm(texture), name: joint_item(texture)}, model_id(name))


def switched(name: str, english: str, build: Callable[[bool], Model], default: str = "true") -> KitBlock:
    """A block that faces one of four ways and is switched: build(True) is its model while active, build(False) while not."""
    off = f"{name}_off"

    def states():
        variants = facing_variants(model_id(name), ",active=true")
        variants.update(facing_variants(model_id(off), ",active=false"))
        return {"variants": dict(sorted(variants.items()))}

    return KitBlock(name, english, {"facing": tuple(FACINGS), "active": ("false", "true")}, states,
                    lambda: {name: build(True), off: build(False)}, model_id(name), {"active": default})


def _signs() -> KitBlock:
    def states():
        variants = {}
        for i in range(SIGN_TILES):
            variants.update(facing_variants(model_id(f"sign_{i}"), f",active=true,tile={i}"))
            variants.update(facing_variants(model_id(f"sign_{i}_off"), f",active=false,tile={i}"))
        return {"variants": dict(sorted(variants.items()))}

    def models():
        built = {f"sign_{i}": sign_tile(i) for i in range(SIGN_TILES)}
        built.update({f"sign_{i}_off": sign_tile(i, False) for i in range(SIGN_TILES)})
        return built

    return KitBlock("enamel_sign", "Enamel Sign",
                    {"facing": tuple(FACINGS), "active": ("false", "true"), "tile": tuple(str(i) for i in range(SIGN_TILES))},
                    states, models, model_id("sign_0"), {"active": "true"})


def _ore_car() -> KitBlock:
    """The ore car has two states of its tins: full, or looted (OreCarBlock.LOOTED), drawn without the heap."""
    def states():
        variants = {}
        for looted in ("false", "true"):
            variants.update(facing_variants(model_id("ore_car_looted" if looted == "true" else "ore_car"), f",looted={looted}"))
        return {"variants": dict(sorted(variants.items()))}
    return KitBlock("ore_car", "Ore Car", {"facing": tuple(FACINGS), "looted": ("false", "true")}, states,
                    lambda: {"ore_car": ore_car(), "ore_car_looted": ore_car(True)}, model_id("ore_car"))


def _sculpture() -> KitBlock:
    import sculptures
    pieces = sculptures.PIECES

    def states():
        return {"variants": {f"piece={p}": {"model": model_id(f"sculpture/{p}")} for p in pieces}}

    def models():
        return {f"sculpture/{p}": build() for p, build in pieces.items()}

    return KitBlock("colony_sculpture", "Colony Sculpture", {"piece": tuple(pieces)}, states, models, model_id(f"sculpture/{next(iter(pieces))}"))


CATALOGUE: dict[str, KitBlock] = {block.name: block for block in [
    cube("riveted_plate", "Riveted Plate", WEAR),
    cube("riveted_plate_red", "Red Riveted Plate"),
    cube("hazard_band", "Hazard Band"),
    cube("concrete_footing", "Concrete Footing", (("", 6), ("_cracked", 2))),
    cube("grating", "Steel Grating"),
    cube("brass_trim", "Brass Trim"),
    facing("window_glass", "Company Window", lambda: window("window_glass", "riveted_plate")),
    switched("furnace_hatch", "Crusher Hatch",
             lambda lit: framed_cube("furnace_hatch", "furnace_hatch_glow", lit=lit)),
    switched("gauge_panel", "Gauge Panel",
             lambda lit: framed_cube("gauge_panel", "gauge_panel_glow", "sodium", lit=lit)),
    switched("wall_lamp", "Company Wall Lamp", wall_lamp),
    switched("floodlight", "Company Floodlight", floodlight),
    KitBlock("lume_band", "Luminous Hazard Band", {}, lambda: {"variants": {"": {"model": model_id("lume_band")}}},
             lambda: {"lume_band": lume_band()}, model_id("lume_band")),
    switched("breaker", "Company Breaker", breaker, "false"),
    switched("fuse_rack", "Fuse Box", fuse_rack),
    switched("hauler_locker", "Driver's Toolbox", hauler_locker),


    facing("shutter", "Company Shutter", shutter),
    facing("railing", "Catwalk Railing", railing),
    facing("steel_ladder", "Steel Ladder", steel_ladder),
    facing("brace", "Lattice Brace", lambda: brace("lattice")),
    facing("mine_track", "Mine Track", mine_track),
    _ore_car(),
    facing("canteen", "Canteen Dispenser", lambda: framed_cube("canteen_front")),
    pillar("steel_beam", "Steel Beam", i_beam),
    pillar("lattice_girder", "Lattice Girder", lambda: lattice("lattice")),
    pillar("pipe", "Steel Pipe", lambda: pipe("pipe")),
    pillar("pipe_brass", "Brass Pipe", lambda: pipe("pipe_brass")),
    _joint("pipe_brass_joint", "Brass Pipe Joint", "pipe_brass"),
    pillar("cable", "Winding Cable", cable),
    _signs(),
    _sculpture(),
]}


def block(name: str) -> KitBlock:
    if name not in CATALOGUE:
        raise KeyError(f"no kit block {name!r}; the kit has {sorted(CATALOGUE)}")
    return CATALOGUE[name]
