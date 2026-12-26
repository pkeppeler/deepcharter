"""The shared kit of the drifter forms (#1204): a model of cubes and flat planes, the texture atlas they share, a
painter that colours each texel by where it lies on the creature (so a vein or a gradient runs on across the cubes),
noise, and the animation keyframes.

Model space is Bedrock's: pixels, y up, 16 pixels to a block, the floor at y 0. A cube turns about its pivot, first
about x, then y, then z (the matrix is Rz * Ry * Rx). The angles here are the maths of a right-handed frame with y
up; `TURN` maps them to the signs the files want. A flat plane is a cube with no thickness on one axis: a
membrane, drawn from both sides, whose texture's alpha cuts its outline.

A skin texel above the shader's alpha cut (about 25 of 255) writes depth, and the glow layer is tested against that
depth, so what glows inside a see-through skin is hidden by it. A membrane is therefore painted with alpha 0 in the
skin and carried by the glowmask, which adds light (the forms in the stills of #1204 showed it); only what is meant
to be opaque, or has nothing glowing behind it, has skin alpha.
"""
import math
from dataclasses import dataclass, field

import pngio
from stable_floats import dumps, stable

# The signs between this file's rotations and the numbers in the files, for a cube and for a bone's keyframes alike:
# GeckoLib mirrors the model's x and turns by the file's (-x, -y, z) (`GeometryCube.bake`, `BoneSnapshot`).
TURN = (-1, 1, -1)
# How thick a plane is written that has a skin (`Cube.leaf`), in pixels: enough for the depth test to tell its two faces
# apart, and too thin for the edge of the far one, whose light is not drawn, to be seen beside the near one.
LEAF = 0.005
# The game leaves out a texel of the skin with less alpha than this.
ALPHA_CUT = 25
FACES = ("north", "south", "east", "west", "up", "down")
PAD = 1


def rotation_matrix(rx, ry, rz):
    """Rz * Ry * Rx for angles in degrees, as rows."""
    ax, ay, az = (math.radians(a) for a in (rx, ry, rz))
    cx, sx, cy, sy, cz, sz = math.cos(ax), math.sin(ax), math.cos(ay), math.sin(ay), math.cos(az), math.sin(az)
    return (
        (cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx),
        (sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx),
        (-sy, cy * sx, cy * cx),
    )


def apply(matrix, v):
    return tuple(sum(matrix[i][j] * v[j] for j in range(3)) for i in range(3))


def add(a, b):
    return (a[0] + b[0], a[1] + b[1], a[2] + b[2])


def sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def scale(a, k):
    return (a[0] * k, a[1] * k, a[2] * k)


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def length(a):
    return math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])


def unit(a):
    return scale(a, 1 / length(a))


def aim(axis):
    """The turn (rx, ry, 0) that carries the +y axis of a cube onto the direction `axis`."""
    ux, uy, uz = unit(axis)
    return (math.degrees(math.acos(max(-1.0, min(1.0, uy)))), math.degrees(math.atan2(ux, uz)), 0.0)


def face_on(normal):
    """The turn (rx, ry, 0) that carries the +z face of a plane onto the direction `normal`."""
    nx, ny, nz = unit(normal)
    return (-math.degrees(math.asin(max(-1.0, min(1.0, ny)))), math.degrees(math.atan2(nx, nz)), 0.0)


def aim_twisted(axis, twist):
    """The turn (rx, ry, rz) that carries the +y axis of a cube onto `axis` after the cube has been twisted `twist`
    degrees about +y: a second box twisted 45 degrees on the first makes an octagonal prism along the axis."""
    ax, ay, az = aim(axis)
    return euler(matmul(rotation_matrix(ax, ay, az), rotation_matrix(0.0, twist, 0.0)))


def euler(m):
    """The turn (rx, ry, rz) in degrees of a rotation matrix: `rotation_matrix` the other way round."""
    ry = math.asin(max(-1.0, min(1.0, -m[2][0])))
    if abs(m[2][0]) > 1 - 1e-9:
        return (math.degrees(math.atan2(-m[1][2], m[1][1])), math.degrees(ry), 0.0)
    return (math.degrees(math.atan2(m[2][1], m[2][2])), math.degrees(ry), math.degrees(math.atan2(m[1][0], m[0][0])))


def outward(heading, degrees):
    """The keyframe that swings a bone that hangs straight down `degrees` out towards `heading` (in degrees, as a cube's
    yaw), in the signs of the model file; less than 0 swings it in."""
    x, z = -math.cos(math.radians(heading)), math.sin(math.radians(heading))
    c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))
    turn = euler((
        (c + x * x * (1 - c), -z * s, x * z * (1 - c)),
        (z * s, c, -x * s),
        (x * z * (1 - c), x * s, c + z * z * (1 - c)),
    ))
    return tuple(turn[i] * TURN[i] for i in range(3))


def matmul(a, b):
    return tuple(tuple(sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)) for i in range(3))


def bent_down(radial, tangent, bend, turn):
    """The unit direction of a strand that has bent `bend` degrees from straight down, towards `radial` turned `turn`
    degrees about it towards `tangent`: the same bend at a larger turn spirals the strand round."""
    bend, turn = math.radians(bend), math.radians(turn)
    sideways = add(scale(radial, math.cos(turn)), scale(tangent, math.sin(turn)))
    return add((0.0, -math.cos(bend), 0.0), scale(sideways, math.sin(bend)))


def disc(centre, y, height, radius, strips, paint, density=2.0, cap_density=0.3):
    """The cubes of a round slab: `strips` thin boxes through the centre, turned an even step apart, whose ends are the
    sides of a regular polygon of 2 * strips sides and the given circumradius, about the (x, z) of `centre`. The
    union of the strips is the whole polygon."""
    half = math.pi / (2 * strips)
    run, thin = radius * math.cos(half), radius * math.sin(half)
    return [
        Cube(
            (centre[0] - thin, y, centre[1] - run),
            (2 * thin, height, 2 * run),
            paint,
            (0.0, 180.0 * k / strips, 0.0),
            density=density,
            cap_density=cap_density,
            faces=("north", "south", "up", "down"),
        )
        for k in range(strips)
    ]


def mix(a, b, t):
    t = max(0.0, min(1.0, t))
    return tuple(a[i] + (b[i] - a[i]) * t for i in range(len(a)))


def smooth(t):
    t = max(0.0, min(1.0, t))
    return t * t * (3 - 2 * t)


def _hash(ix, iy, iz, seed):
    h = (ix * 374761393 + iy * 668265263 + iz * 2147483647 + seed * 1442695041) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return (h ^ (h >> 16)) & 0xFFFFFFFF


def lerp(a, b, t):
    return a + (b - a) * t


def noise(x, y, z, seed):
    """Smooth value noise in 0..1."""
    ix, iy, iz = math.floor(x), math.floor(y), math.floor(z)
    fx, fy, fz = smooth(x - ix), smooth(y - iy), smooth(z - iz)

    def at(dx, dy, dz):
        return _hash(ix + dx, iy + dy, iz + dz, seed) / 4294967295.0

    return lerp(
        lerp(lerp(at(0, 0, 0), at(1, 0, 0), fx), lerp(at(0, 1, 0), at(1, 1, 0), fx), fy),
        lerp(lerp(at(0, 0, 1), at(1, 0, 1), fx), lerp(at(0, 1, 1), at(1, 1, 1), fx), fy),
        fz,
    )


def fbm(x, y, z, seed, octaves=3):
    total, weight, amount = 0.0, 0.0, 1.0
    for octave in range(octaves):
        total += amount * noise(x, y, z, seed + octave * 31)
        weight += amount
        x, y, z, amount = x * 2.03, y * 2.03, z * 2.03, amount * 0.5
    return total / weight


def cells(x, y, z, seed):
    """Worley noise: the distances to the nearest and the second nearest of a jittered point in each unit cell."""
    ix, iy, iz = math.floor(x), math.floor(y), math.floor(z)
    first = second = 9.0
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for dz in (-1, 0, 1):
                h = _hash(ix + dx, iy + dy, iz + dz, seed)
                px = ix + dx + (h & 1023) / 1023.0
                py = iy + dy + ((h >> 10) & 1023) / 1023.0
                pz = iz + dz + ((h >> 20) & 1023) / 1023.0
                d = math.sqrt((px - x) ** 2 + (py - y) ** 2 + (pz - z) ** 2)
                if d < first:
                    first, second = d, first
                elif d < second:
                    second = d
    return first, second


@dataclass(frozen=True)
class Box:
    """The box a form is hit in, in blocks, and how much of the model hangs below it: `DrifterTuning.Body`."""

    width: float
    height: float
    hang: float


@dataclass
class Texel:
    """Where a texel lies: its place in model space at rest, the way the face looks, and where it is on its
    face (0 to 1)."""

    x: float
    y: float
    z: float
    nx: float
    ny: float
    nz: float
    fu: float
    fv: float


@dataclass
class Cube:
    """A box, or a plane when one size is 0. `paint` colours a texel: it returns the skin (r, g, b, a) and the glow (r,
    g, b, a) or None.

    `density` is texels to a model pixel; `cap_density` is the same for the top and bottom faces, for a slab whose caps
    are hardly seen.
    """

    origin: tuple
    size: tuple
    paint: object
    rotation: tuple = (0.0, 0.0, 0.0)
    pivot: tuple = None
    density: float = 3.0
    cap_density: float = None
    faces: tuple = field(default=None)
    uv: dict = field(default_factory=dict)
    # Whether it is a plane with a skin, which `Model.textures` finds out. The skin is drawn from both sides, so the two
    # faces of a plane would lie on one another: which one shows is chance, pixel by pixel, and the light of the other is
    # lost behind it. Such a plane is written `LEAF` thick, half to each side. One that only glows writes no depth.
    leaf: bool = False

    def __post_init__(self):
        self.origin, self.size = stable((self.origin, self.size))
        # atan2 gives -180 or 180 for one and the same turn, by the last digit of its input.
        self.rotation = tuple(180.0 if angle == -180.0 else angle for angle in stable(self.rotation))
        if self.pivot is None:
            self.pivot = tuple(self.origin[i] + self.size[i] / 2 for i in range(3))
        self.pivot = stable(self.pivot)
        if self.faces is None:
            flat = [i for i in range(3) if self.size[i] == 0]
            self.faces = (("east", "west"), ("up", "down"), ("north", "south"))[flat[0]] if flat else FACES
        self.matrix = rotation_matrix(*self.rotation)

    @staticmethod
    def plane(centre, width, height, turn, paint, density=3.0):
        """A vertical plane, `width` across and `height` up before it is turned by `turn`, centred on `centre`."""
        origin = (centre[0] - width / 2, centre[1] - height / 2, centre[2])
        return Cube(origin, (width, height, 0), paint, turn, centre, density)

    @staticmethod
    def flat(centre, width, depth, turn, paint, density=3.0):
        """A horizontal plane, `width` by `depth`, facing up and down before it is turned."""
        origin = (centre[0] - width / 2, centre[1], centre[2] - depth / 2)
        return Cube(origin, (width, 0, depth), paint, turn, centre, density)

    @staticmethod
    def strut(centre, run, width, turn, paint):
        """A square rod `run` long and `width` thick, centred on `centre` and turned by `turn` from standing along y."""
        origin = (centre[0] - width / 2, centre[1] - run / 2, centre[2] - width / 2)
        return Cube(origin, (width, run, width), paint, turn, centre)

    def world(self, point):
        return add(self.pivot, apply(self.matrix, sub(point, self.pivot)))

    def face_pixels(self, face):
        """The texels a face takes: its model size times the density, at least one each way."""
        w, h, d = self.size
        across, down = {"north": (w, h), "south": (w, h), "east": (d, h), "west": (d, h), "up": (w, d), "down": (w, d)}[face]
        density = self.cap_density if self.cap_density and face in ("up", "down") else self.density
        return max(1, round(across * density)), max(1, round(down * density))

    def face_point(self, face, fu, fv):
        """The place on a face at (fu, fv), before the cube is turned, and the way the face looks, as GeckoLib lays a
        face out, found by baking a cube through its loader (#1204). The loader negates the model's x, so the north and
        south faces run the other way along x, the up and down faces run the other way along z, and the file's "east"
        face is the one at the low x and "west" at the high x."""
        ox, oy, oz = self.origin
        w, h, d = self.size
        if face == "north":
            return (ox + w * fu, oy + h * (1 - fv), oz), (0, 0, -1)
        if face == "south":
            return (ox + w * (1 - fu), oy + h * (1 - fv), oz + d), (0, 0, 1)
        if face == "east":
            return (ox, oy + h * (1 - fv), oz + d * (1 - fu)), (-1, 0, 0)
        if face == "west":
            return (ox + w, oy + h * (1 - fv), oz + d * fu), (1, 0, 0)
        if face == "up":
            return (ox + w * fu, oy + h, oz + d * (1 - fv)), (0, 1, 0)
        return (ox + w * fu, oy, oz + d * fv), (0, -1, 0)

    def emit(self, drop):
        thick = [LEAF if self.leaf and size == 0 else 0.0 for size in self.size]
        origin = tuple(self.origin[i] - thick[i] / 2 for i in range(3))
        body = {"origin": lowered(origin, drop), "size": [self.size[i] + thick[i] for i in range(3)]}
        if self.rotation != (0.0, 0.0, 0.0):
            body["pivot"] = lowered(self.pivot, drop)
            body["rotation"] = [round(self.rotation[i] * TURN[i], 3) for i in range(3)]
        body["uv"] = {
            face: {"uv": [self.uv[face][0], self.uv[face][1]], "uv_size": [self.uv[face][2], self.uv[face][3]]}
            for face in self.faces
        }
        return body


def lowered(point, drop):
    return [point[0], point[1] - drop, point[2]]


class Canvas:
    def __init__(self, size):
        self.size = size
        self.pixels = bytearray(size * size * 4)

    def set(self, x, y, rgba):
        i = (y * self.size + x) * 4
        self.pixels[i:i + 4] = bytes(int(round(stable(max(0, min(255, c))))) for c in rgba)

    def png(self):
        return pngio.encode(pngio.Rgba(self.size, self.size, bytes(self.pixels)))


class Model:
    def __init__(self, ident, size, bounds, drop=0.0):
        """`drop` is how far the whole model is written below where it is built, in pixels: the box a drifter is hit in
        stands on y 0 and is its body, and what trails hangs below it."""
        self.drop = drop
        self.ident = ident
        self.size = size
        self.bounds = bounds
        self.bones = {}

    def bone(self, name, parent, pivot):
        self.bones[name] = {"parent": parent, "pivot": pivot, "cubes": []}

    def add(self, bone, cube):
        self.bones[bone]["cubes"].append(cube)

    def _layout(self):
        """Gives every face a rectangle of the atlas, tallest first in rows; a plane's two faces share one."""
        wanted = []
        for bone in self.bones.values():
            for cube in bone["cubes"]:
                shared = cube.faces[0] if 0 in cube.size else None
                for face in cube.faces:
                    if shared and face != shared:
                        continue
                    wanted.append((cube, face))
        wanted.sort(key=lambda item: -item[0].face_pixels(item[1])[1])
        x = y = row = 0
        for cube, face in wanted:
            w, h = cube.face_pixels(face)
            if x + w + PAD > self.size:
                x, y, row = 0, y + row + PAD, 0
            if y + h + PAD > self.size:
                raise ValueError(f"the atlas of {self.ident} is full: {self.size} wide is too small")
            cube.uv[face] = (x, y, w, h)
            x += w + PAD
            row = max(row, h)
        for bone in self.bones.values():
            for cube in bone["cubes"]:
                for face in cube.faces:
                    cube.uv.setdefault(face, cube.uv[cube.faces[0]])

    def textures(self):
        """The skin and the glowmask, painted texel by texel."""
        self._layout()
        skin, glow = Canvas(self.size), Canvas(self.size)
        for bone in self.bones.values():
            for cube in bone["cubes"]:
                painted = set()
                for face in cube.faces:
                    x0, y0, w, h = cube.uv[face]
                    if (x0, y0) in painted:
                        continue
                    painted.add((x0, y0))
                    for j in range(h):
                        for i in range(w):
                            fu, fv = (i + 0.5) / w, (j + 0.5) / h
                            local, normal = cube.face_point(face, fu, fv)
                            place = cube.world(local)
                            look = apply(cube.matrix, normal)
                            colour, light = cube.paint(Texel(*stable(place), *stable(look), fu, fv))
                            skin.set(x0 + i, y0 + j, colour)
                            cube.leaf |= 0 in cube.size and colour[3] > ALPHA_CUT
                            if light is not None:
                                glow.set(x0 + i, y0 + j, light)
        return skin, glow

    def geo(self):
        bones = []
        for name, bone in self.bones.items():
            body = {"name": name}
            if bone["parent"]:
                body["parent"] = bone["parent"]
            body["pivot"] = lowered(bone["pivot"], self.drop)
            if bone["cubes"]:
                body["cubes"] = [cube.emit(self.drop) for cube in bone["cubes"]]
            bones.append(body)
        return {
            "format_version": "1.12.0",
            "minecraft:geometry": [{
                "description": {
                    "identifier": f"geometry.deepcharter.{self.ident}",
                    "texture_width": self.size,
                    "texture_height": self.size,
                    "visible_bounds_width": self.bounds[0],
                    "visible_bounds_height": self.bounds[1],
                    "visible_bounds_offset": [0, self.bounds[2], 0],
                },
                "bones": bones,
            }],
        }

    def cubes(self):
        return [cube for bone in self.bones.values() for cube in bone["cubes"]]


def rounded(values):
    """The numbers of one keyframe as the file holds them."""
    return [round(stable(v), 4) + 0.0 for v in values]


def loop(period, values, phase=0.0, steps=8):
    """Keyframes of a loop of `period` seconds: `values(angle)` at each of `steps` points of one turn, started `phase`
    of a turn in."""
    frames = {}
    for step in range(steps + 1):
        angle = 2 * math.pi * (step / steps + phase)
        frames[f"{period * step / steps:.2f}"] = rounded(values(angle))
    return frames


def turns(a):
    return a / (2 * math.pi)


def animation(period, bones, puffs=()):
    """A loop. At each moment of `puffs`, in seconds, the client lets a puff of spores out under it (`DrifterPuffs`)."""
    held = {"loop": True, "animation_length": period, "bones": bones}
    if puffs:
        held["particle_effects"] = {f"{at:.2f}": {"effect": "puff"} for at in puffs}
    return held


def keys(length, values):
    """Keyframes of a motion that runs once in `length` seconds: `values(t)` at even steps of t from 0 to 1."""
    steps = 10
    return {f"{length * step / steps:.3f}": rounded(values(step / steps)) for step in range(steps + 1)}


def once(length, bones):
    """A motion the renderer reads at the moment the drifter's state says (`DrifterMotion`), so it runs on no clock."""
    return {"loop": "hold_on_last_frame", "animation_length": length, "bones": bones}


# The swell lasts the three seconds the server counts (`DrifterTuning.armTicks`), the burst the ten ticks of the husk.
SWELL_SECONDS = 3.0
BURST_SECONDS = 0.5
BURST_TICKS = 10
# The bone with nothing to draw whose scale is the form's light: how strong the glowmask is, how strong the flare on top
# of it, and how solid the skin.
GLOW = "glow"
# Another, in a motion a form's state plays: its x scale is how much is left of the loop under it, for the bones that
# the motion moves. A form that holds its breath leaves none. Without it the loop runs on under the motion.
LOOPS = "loops"
# The bone of what a form is once it is torn: the game draws it, and what hangs from it, only while the form bursts.
TORN = "torn"
# How many times over the glowmask is drawn on top of itself at the height of the flare: the masks are faint, and the
# Hollows' haze eats most of what is drawn once.
FLARE = 2.5


def swelling(t):
    """How far the swell has come at t, from 0 to 1: seen from its first moment, and faster towards the end."""
    return 0.5 * t + 0.5 * t * t


def swell(bones):
    return once(SWELL_SECONDS, {**bones, GLOW: {"scale": keys(SWELL_SECONDS, lambda t: (1, FLARE * swelling(t), 1))}})


def fading(values, t):
    """The line through the points (moment, value) of `values`, read at t."""
    for (t0, a), (t1, b) in zip(values, values[1:]):
        if t <= t1:
            return lerp(a, b, (t - t0) / (t1 - t0))
    return values[-1][1]


def burst(bones, solid_until=0.6, light_until=0.6, puffs=None):
    """One flash at the pop, then the light goes out from `light_until` of the burst on, and the skin from `solid_until`.
    `puffs` names, for a moment in seconds, the bone the client lets a puff of spores out at (`DrifterPuffs`)."""
    light = ((0, 1), (light_until, 1), (1, 0))
    flare = ((0, 0), (0.1, FLARE), (0.4, 0.6 * FLARE), (0.8, 0), (1, 0))
    skin = ((0, 1), (solid_until, 1), (1, 0))
    held = once(
        BURST_SECONDS,
        {**bones, GLOW: {"scale": keys(BURST_SECONDS, lambda t: tuple(fading(line, t) for line in (light, flare, skin)))}},
    )
    if puffs:
        held["particle_effects"] = {f"{at:.2f}": {"effect": "puff", "locator": bone} for at, bone in puffs.items()}
    return held


def flicker():
    """What the flare of a swell is multiplied by: three uneven beats in a second and a half, so never more than three
    flashes in any one second."""
    beats = {"0.0": 0.55, "0.2": 1.0, "0.45": 0.5, "0.75": 0.95, "0.95": 0.45, "1.2": 0.85, "1.5": 0.55}
    return animation(1.5, {GLOW: {"scale": {time: [1.0, value, 1.0] for time, value in beats.items()}}})


def animations_json(ident, idle, drawn, swell, burst):
    held = {"idle": idle, "drawn": drawn, "swell": swell, "burst": burst, "flicker": flicker()}
    body = {"format_version": "1.8.0", "animations": {f"animation.drifter_{ident}.{name}": a for name, a in held.items()}}
    return dumps(body, indent="\t")
