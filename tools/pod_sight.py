#!/usr/bin/env python3
"""Looks at a pod's model as the game draws it (#2726): the faces that flicker, and how much of the pilot's view the pod covers.

Usage: tools/py tools/pod_sight.py [pod...]     print both for every pod of tools/pod_concepts.py, or for the ones named

`flickers` lists each two faces that lie in one plane, overlap and can both be seen there: they look the same way, or one is a clear
pane's and the other shows through it. The game cannot tell which is in front, so they shimmer in stripes as the camera moves. `cover`
casts rays from the pilot's eye through the middle of the picture and counts those that end on the pod, at the angle of the cutter that
hides the most. `crowd` asks how much of where a rider in a second row aims is behind the heads before them. All read the model of the
generator, whatever pod it is; tools/tests/test_pod_sight.py holds every pod of pod_concepts.PODS to them.
"""
import argparse
import itertools
import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pod_concepts as pc  # noqa: E402

# Two faces nearer than this flicker, in pixels. The models set apart what would share a plane by 0.1 or more.
SAME_PLANE = 0.05
# The narrowest shared strip that shows, in pixels.
SHOWS = 0.3
# How far in front of a face a point is taken to ask whether anything covers the face there, in pixels.
IN_FRONT = 0.04
# The poses a pod stands in for longer than a moment: (the mount's angle down, how far the cutter has turned, whether the rotor is out).
# A cutter stops at any angle: 0 is where it starts, and at 13 only the planes across its axis are left in line. It points down only
# while it turns.
POSES = ((0, 0, False), (0, 13, False), (90, 13, False), (0, 0, True))

# The pilot's eye: 1.62 blocks over its feet, which are at the pivot of the pilot's seat bone.
EYE = 1.62 * 16
# The game's own field of view, top to bottom in degrees, and the shape of its window.
FIELD = 70
SHAPE = 16 / 9
# The middle of the picture is this share of its width and of its height.
MIDDLE = 0.5
RAYS = (64, 36)
# And where a rider aims is this share of them.
AIM = 0.25
# A rider over its feet, in pixels: the lowest and the highest of the part, and half its width and depth.
HEAD = (22.5, 30, (3.75, 3.75))
TRUNK = (11.25, 22.5, (7.5, 1.9))
# The angles a cutter is looked at in, in degrees: it stops at any.
SPINS = range(0, 91, 15)


def faces(corners):
    """The six faces of a box as (kind, outward normal, the four corners in order), from corners in pod_concepts.corners' order."""
    centre = [sum(p[k] for p in corners) / 8 for k in range(3)]
    for kind, loop in (("right", (0, 1, 3, 2)), ("left", (4, 5, 7, 6)), ("bottom", (0, 1, 5, 4)), ("top", (2, 3, 7, 6)),
                       ("front", (0, 2, 6, 4)), ("back", (1, 3, 7, 5))):
        points = [corners[i] for i in loop]
        middle = [sum(p[k] for p in points) / 4 for k in range(3)]
        out = [m - c for m, c in zip(middle, centre)]
        size = math.hypot(*out)
        yield kind, [v / size for v in out], points


class Solid:
    """A cube where it stands in a pose: its box as a centre, three axes and three half sides, and its faces."""

    def __init__(self, model, bone, cube):
        self.bone, self.cube = bone, cube
        self.corners = list(pc.corners(model, bone, cube))
        self.centre = [sum(p[k] for p in self.corners) / 8 for k in range(3)]
        self.half = [s / 2 for s in cube.size]
        first = self.corners[0]
        self.axes = [[(b - a) / s for a, b in zip(first, self.corners[i])] for i, s in zip((4, 2, 1), cube.size)]
        self.reach = math.hypot(*self.half)

    def holds(self, point):
        away = [p - c for p, c in zip(point, self.centre)]
        return all(abs(sum(a * d for a, d in zip(axis, away))) < h - 1e-9 for axis, h in zip(self.axes, self.half))

    def __repr__(self):
        return f"{self.bone.name}[{self.bone.cubes.index(self.cube)}] {self.cube.material}"


def posed(model, variant, mount=0, spin=0, rotor_out=False):
    """The solids of model with one cutter, in a pose, as client/pod/PodPose sets it."""
    rest = {bone.name: bone.rotation for bone in model.bones}
    try:
        for bone in model.bones:
            if bone.name == "drill_mount":
                bone.rotation = (float(mount), 0.0, 0.0)
            elif bone.name.startswith(pc.CUTTER_BONES):
                bone.rotation = (0.0, 0.0, float(spin if bone.name.startswith("drill_head") else -spin))
            elif bone.name.startswith("blade_") and not rotor_out:
                bone.rotation = (0.0, 90.0 if bone.pivot[0] > 0 else -90.0, 0.0)
        return [Solid(model, bone, cube) for bone, cube in model.cubes(variant)]
    finally:
        for bone in model.bones:
            bone.rotation = rest[bone.name]


def _shared(one, other):
    """What two convex polygons of one plane share, given as 2D points."""
    area = sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(other, other[1:] + other[:1]))
    if area < 0:
        other = other[::-1]
    shape = one
    for a, b in zip(other, other[1:] + other[:1]):
        kept = []
        side = [(b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) for p in shape]
        for i, p in enumerate(shape):
            j = (i + 1) % len(shape)
            if side[i] >= 0:
                kept.append(p)
            if (side[i] > 0) != (side[j] > 0) and side[i] != side[j]:
                t = side[i] / (side[i] - side[j])
                kept.append(tuple(u + t * (v - u) for u, v in zip(p, shape[j])))
        shape = kept
        if len(shape) < 3:
            return []
    return shape


def _narrow(shape):
    """Under SHOWS across, whichever way it lies."""
    for a, b in zip(shape, shape[1:] + shape[:1]):
        edge = math.dist(a, b)
        if edge > 1e-6 and max(abs((b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])) for p in shape) / edge < SHOWS:
            return True
    return False


def flickers(model):
    """Each two faces that flicker, once, whichever cutter or pose shows it: (the solids' names, the face, the pose)."""
    found = {}
    for variant in model.cutters() or [None]:
        for pose in POSES:
            for one, other, kind in _flickers_in(posed(model, variant, *pose)):
                found.setdefault((id(one.cube), id(other.cube), kind), (repr(one), repr(other), kind, (variant, *pose)))
    return list(found.values())


def _flickers_in(solids):
    planes = {}
    for solid in solids:
        for kind, out, points in faces(solid.corners):
            # Faces that look opposite ways share a plane's key: way tells them apart.
            normal = max(out, [-n for n in out], key=lambda n: [round(c * 200) for c in n])
            way = 1 if normal is out else -1
            at = sum(n * p for n, p in zip(normal, points[0]))
            key = tuple(round(n * 200) for n in normal)
            for cell in (math.floor(at), math.floor(at) + 1):
                planes.setdefault((key, cell), []).append((at, way, normal, points, kind, solid))
    # A pane hides nothing: the pilot looks through it.
    opaque = [solid for solid in solids if solid.cube.material != "pane"]
    seen = set()
    for group in planes.values():
        for (at, way, normal, points, kind, one), (level, turned, other_normal, others, _, other) in itertools.combinations(group, 2):
            pair = (id(one), id(other), kind)
            if one is other or pair in seen or abs(at - level) > SAME_PLANE or sum(a * b for a, b in zip(normal, other_normal)) < 1 - 1e-6:
                continue
            seen.add(pair)
            if way == turned:
                sides = [way]
            else:
                # Back to back, two solid boxes hide each other's face. Through a pane both show: the game draws a face from behind too.
                sides = [-w for w, solid in ((way, one), (turned, other)) if solid.cube.material == "pane"]
            if sides and _shows(points, others, normal, [w * max(w * at, w * level) + w * IN_FRONT for w in sides], opaque):
                yield one, other, kind


def _shows(points, others, normal, levels, opaque):
    """Whether what two faces of one plane share is wide enough to see, and open to view at one of the levels along normal."""
    u = [b - a for a, b in zip(points[0], points[1])]
    size = math.hypot(*u)
    u = [c / size for c in u]
    v = [normal[1] * u[2] - normal[2] * u[1], normal[2] * u[0] - normal[0] * u[2], normal[0] * u[1] - normal[1] * u[0]]
    flat = [[(sum(a * b for a, b in zip(p, u)), sum(a * b for a, b in zip(p, v))) for p in loop] for loop in (points, others)]
    shape = _shared(*flat)
    if not shape or _narrow(shape):
        return False
    middle = [sum(p[k] for p in shape) / len(shape) for k in (0, 1)]
    for level, corner, share in itertools.product(levels, shape, (0.0, 0.5, 0.85)):
        x, y = (m + share * (c - m) for m, c in zip(middle, corner))
        point = [x * a + y * b + level * n for a, b, n in zip(u, v, normal)]
        if not any(math.dist(point, solid.centre) < solid.reach and solid.holds(point) for solid in opaque):
            return True
    return False


def eye(model, seat="pilot"):
    """The eye of who sits in seat, in the model's pixels."""
    x, y, z = next(bone.pivot for bone in model.bones if bone.name == f"seat_{seat}")
    return x, y + EYE, z


class Rider:
    """The head or the trunk of who sits in another seat: a box that stands as the model does."""

    axes = ((1, 0, 0), (0, 1, 0), (0, 0, 1))

    def __init__(self, seat, low, high, half):
        x, y, z = seat.pivot
        self.centre = (x, y + (low + high) / 2, z)
        self.half = (half[0], (high - low) / 2, half[1])


def riders(model, seat):
    """Everybody in a seat of model before seat, head and trunk."""
    back = eye(model, seat)[2]
    before = [bone for bone in model.bones if bone.name.startswith("seat_") and bone.pivot[2] < back - 1]
    return [Rider(bone, *part) for bone in before for part in (HEAD, TRUNK)]


def crowd(model, seat, down=0):
    """The share of the middle of the picture that the riders before seat cover, for one there who looks ahead and down degrees down."""
    start = eye(model, seat)
    tall = math.tan(math.radians(FIELD / 2)) * AIM
    turn, dip = math.cos(math.radians(down)), math.sin(math.radians(down))
    slabs = [list(_slabs(rider, start)) for rider in riders(model, seat)]
    hits = 0
    for j, i in itertools.product(range(RAYS[1]), range(RAYS[0])):
        up = tall * (1 - 2 * (j + 0.5) / RAYS[1])
        right = tall * SHAPE * (2 * (i + 0.5) / RAYS[0] - 1)
        ray = (-right, up * turn - dip, -(turn + up * dip))
        hits += any(_hit(box, ray) is not None for box in slabs)
    return hits / (RAYS[0] * RAYS[1])


def _slabs(solid, start):
    """The three pairs of planes that bound the solid, as (axis, how far from start along it the near plane and the far one are)."""
    away = [c - s for c, s in zip(solid.centre, start)]
    for axis, half in zip(solid.axes, solid.half):
        to = sum(a * d for a, d in zip(axis, away))
        yield axis, to - half, to + half


def _hit(slabs, ray):
    """How far along ray the solid between slabs is first met, or None."""
    near, far = 0.0, math.inf
    for (ax, ay, az), low, high in slabs:
        along = ax * ray[0] + ay * ray[1] + az * ray[2]
        if -1e-9 < along < 1e-9:
            if low > 0 or high < 0:
                return None
            continue
        low, high = low / along, high / along
        if low > high:
            low, high = high, low
        if low > near:
            near = low
        if high < far:
            far = high
        if near > far:
            return None
    return near


def _span(at, half, count):
    """The rays, of count spread over -half to half, that points at the angles' tangents at can lie on."""
    first, last = ((1 + edge / half) * count / 2 for edge in (min(at), max(at)))
    return range(max(0, math.floor(first)), min(count, math.ceil(last) + 1))


def picture(model, variant=None, spin=0):
    """What the pilot sees of its own pod in the middle of the picture, looking level, with the cutter turned by spin degrees: rows from the
    top, each a list of the solid that each ray ends on, or None where it leaves the pod."""
    start = eye(model)
    tall = math.tan(math.radians(FIELD / 2)) * MIDDLE
    wide = tall * SHAPE
    nearest = [[(math.inf, None)] * RAYS[0] for _ in range(RAYS[1])]
    for solid in posed(model, variant, spin=spin):
        # A pane is clear but for its glints and its rim. The game does not draw the rider's own body.
        if solid.cube.material == "pane":
            continue
        # The corners as the picture has them: how far ahead, to the right (the pilot faces -z, the pod's left is +x) and down.
        ahead = []
        for x, y, z in ([p - s for p, s in zip(corner, start)] for corner in solid.corners):
            ahead.append((-z, -x, -y))
        if max(depth for depth, _, _ in ahead) <= 0:
            continue
        columns, lines = range(RAYS[0]), range(RAYS[1])
        if min(depth for depth, _, _ in ahead) > 0.01:
            columns = _span([x / depth for depth, x, _ in ahead], wide, RAYS[0])
            lines = _span([y / depth for depth, _, y in ahead], tall, RAYS[1])
        slabs = list(_slabs(solid, start))
        for j in lines:
            low = tall * (2 * (j + 0.5) / RAYS[1] - 1)
            for i in columns:
                right = wide * (2 * (i + 0.5) / RAYS[0] - 1)
                at = _hit(slabs, (-right, -low, -1))
                if at is not None and at < nearest[j][i][0]:
                    nearest[j][i] = (at, solid)
    return [[solid for _, solid in row] for row in nearest]


def bore(model, variant=None, spin=0):
    """What fills the middle of the pilot's picture in a bore of the pod's own size, as shares: the pod, and past it the bore's left wall,
    right wall, floor and roof."""
    x, y, _ = eye(model)
    # A bore is whole blocks high.
    height = math.ceil(model.height / 16) * 16
    tall = math.tan(math.radians(FIELD / 2)) * MIDDLE
    count = dict.fromkeys(("pod", "left", "right", "floor", "roof"), 0)
    for j, row in enumerate(picture(model, variant, spin)):
        rise = tall * (1 - 2 * (j + 0.5) / RAYS[1])
        for i, solid in enumerate(row):
            across = tall * SHAPE * (1 - 2 * (i + 0.5) / RAYS[0])
            reach = {"left" if across > 0 else "right": (math.copysign(model.bore, across) - x) / across,
                     "roof" if rise > 0 else "floor": ((height if rise > 0 else 0) - y) / rise}
            count["pod" if solid else min(reach, key=reach.get)] += 1
    return {part: n / (RAYS[0] * RAYS[1]) for part, n in count.items()}


def sights(model, variant=None):
    """bore at each angle of the cutter; a pod with no drill has one."""
    return [bore(model, variant, spin) for spin in (SPINS if variant else (0,))]


def cover(model, variant=None):
    """The share of the middle of the pilot's picture that the pod covers, at the angle of the cutter that hides the most."""
    return max(sight["pod"] for sight in sights(model, variant))


def covers(model):
    """The cover with each cutter of the model, by the cutter's name; a pod with no drill has one, under None."""
    return {variant: cover(model, variant) for variant in model.cutters() or [None]}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("pods", nargs="*", metavar="pod", help=f"one of {', '.join(pc.PODS)}; every one if none is named")
    parser.add_argument("--parts", action="store_true", help="also print what the pilot sees of the bore, and which parts of the pod cover it, most first")
    parser.add_argument("--faces", action="store_true", help="also print each two faces that flicker")
    args = parser.parse_args(argv)
    for name in args.pods or pc.PODS:
        model = pc.PODS[name]()
        pairs = flickers(model)
        print(f"{name}: {len(pairs)} pairs of faces flicker; the pod covers "
              + ", ".join(f"{share:.0%} with {cutter or 'no drill'}" for cutter, share in covers(model).items()))
        if args.faces:
            for one, other, kind, pose in pairs:
                print(f"  {one} and {other}: {kind}, {pose}")
        if args.parts:
            for variant in model.cutters() or [None]:
                seen = sights(model, variant)
                print(f"  {variant}: at the least " + ", ".join(
                    f"{min(sight[part] for sight in seen):.1%} {part}" for part in ("left", "right", "floor", "roof")))
                count = {}
                for solid in itertools.chain.from_iterable(picture(model, variant)):
                    if solid is not None:
                        part = "cutter" if pc.is_cutter(model, solid.bone) else repr(solid)
                        count[part] = count.get(part, 0) + 1
                total = RAYS[0] * RAYS[1]
                print(f"  {variant}: " + ", ".join(f"{part} {n / total:.1%}" for part, n in sorted(count.items(), key=lambda c: -c[1])))
    return 0


if __name__ == "__main__":
    sys.exit(main())
