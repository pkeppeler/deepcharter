#!/usr/bin/env python3
"""Writes the body of the Great Listener (#929): a cluster of crystal grown down out of the roof, on four legs of its own crystal.

Usage:
  tools/py tools/great_listener_body.py          write the model, the texture and its two glowmasks into src/main/resources
  tools/py tools/great_listener_body.py --check  exit 1 if a written file differs from what this script makes

It is look A of tools/great_listener.py, whose paint it uses, cut into the bones that the code moves (client/creature/GreatListenerRig): the
legs have no pose of their own here. One glowmask is the nerve, which goes out while it sleeps or is held, the other its nodes.
Model space is that tool's: 8 pixels to a block, y 0 at the lair's floor. The written model has its y 0 at the entity, 16 blocks up.
"""
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import great_listener as looks  # noqa: E402
import pod_concepts as pc  # noqa: E402

NAME = "great_listener"
BLOCK = 8
SIZE = 512
# GreatListenerBody.UP: the bones of the legs turn about the entity, and the code puts them where they belong.
UP = 16 * BLOCK
# GreatListenerPose.HUB, and how far apart the pieces of the stem over it are.
HUB = 26 * BLOCK
STEM = 32
STEMS = 12
# The length of a thigh, of each of the three pieces of a shin that slide into each other, and of a claw.
THIGH = 112
SECTION = 84
CLAW = 51
CLAWS = 6
# The node's middle under the ankle, and its width.
NODE_DOWN = 20
NODE = 16

EMBER = ((96, 30, 14), (255, 170, 60))
CHARGE = ((120, 34, 30), (160, 50, 40), (206, 176, 120))


def dark_paint(canvas, _glow, face, rng):
    """A node with no light in it."""
    looks.light_paint(canvas, pc.Canvas(canvas.size), face, rng)
    for j in range(face.h):
        for i in range(face.w):
            canvas.set(face.x + i, face.y + j, tuple(c // 4 for c in canvas.get(face.x + i, face.y + j)[:3]))


def ember_paint(canvas, glow, face, _rng):
    """A node that a charge is about to break: hot from its middle out."""
    for j in range(face.h):
        for i in range(face.w):
            inset = min(i, j, face.w - 1 - i, face.h - 1 - j) / (min(face.w, face.h) / 2)
            colour = tuple(round(c) for c in pc.mix(*EMBER, min(1, inset + 0.25 * ((i + j) % 3 == 0))))
            canvas.set(face.x + i, face.y + j, colour)
            glow.set(face.x + i, face.y + j, colour)


def charge_paint(canvas, _glow, face, rng):
    for j in range(face.h):
        for i in range(face.w):
            canvas.set(face.x + i, face.y + j, CHARGE[2] if i % 6 == 0 else CHARGE[rng.randrange(2)])


def tip_paint(canvas, glow, face, rng):
    """The point of a claw: the ring that they stand in before a strike has to be seen in the dark."""
    looks.MATERIALS["crystal"](canvas, glow, face, rng)
    for j in range(face.h):
        for i in range(face.w):
            canvas.set(face.x + i, face.y + j, looks.HOT)
            glow.set(face.x + i, face.y + j, looks.HOT)


MATERIALS = {**looks.MATERIALS, "dark": dark_paint, "ember": ember_paint, "charge": charge_paint, "tip": tip_paint}
pc.MATERIALS.update(MATERIALS)
# What glows on the mask of the nodes; all other glow is on the nerve's.
NODES = ("light", "ember")
# Cubes of one size and material share their texels, but of the points of crystal this many differ.
KINDS = 2


class Body(pc.Model):
    def __init__(self):
        super().__init__(NAME, bore=1000, height=1000, texture=SIZE)

    def blade(self, name, parent, start, end, width):
        """A point of crystal from start to end, in three steps."""
        length = math.dist(start, end)
        d = [(b - a) / length for a, b in zip(start, end)]
        # To the next 8 pixels, so that more of them share their texels.
        length = 8 * round(length / 8)
        turned = (-math.degrees(math.asin(max(-1, min(1, d[2])))), 0, math.degrees(math.atan2(d[0], d[1])))
        rows(self.bone(name, parent, start, turned), start, length, width)


def rows(bone, start, length, width, tip="crystal"):
    """Three boxes along the bone's own +y from start, each narrower."""
    x, y, z = start
    at = 0
    for share, wide, material in ((0.5, width, "crystal"), (0.82, max(2, round(width * 0.65)), "crystal"), (1, max(1, round(width * 0.3)), tip)):
        to = round(length * share)
        bone.box(x - wide / 2, y + at, z - wide / 2, x + wide / 2, y + to, z + wide / 2, material)
        at = to


def model():
    m, rng = Body(), random.Random("a")
    m.bone("root")
    for n in range(STEMS):
        wide = 30 if n < 2 else 38
        m.bone(f"stem_{n}", "root").box(-wide / 2, HUB + STEM * n, -wide / 2, wide / 2, HUB + STEM * (n + 1), wide / 2, "nerve")
    # Moved to where the roof is: what it has grown out of.
    crown = m.bone("crown", "root", (0, UP, 0))
    crown.box(-25, UP - 9, -25, 25, UP + 5, 25, "rock")
    for n in range(7):
        turn = 2 * math.pi * n / 7
        m.blade(f"crown_{n}", "crown", looks.polar(20, turn, UP), looks.polar(rng.uniform(40, 58), turn, UP - rng.uniform(18, 40)), 12)
    body = m.bone("body", "root", (0, HUB, 0))
    # A lump of eight corners, of the same three boxes twice.
    for name, turn in (("core", 0), ("core_turned", 45)):
        core = m.bone(name, "body", (0, HUB, 0), (0, turn, 0))
        core.box(-29, 188, -29, 29, 224, 29, "nerve")
        core.box(-21, 224, -21, 21, 244, 21, "nerve")
        core.box(-22, 178, -22, 22, 188, 22, "rock")
    for ring, (count, r, drop, out, width) in enumerate(((1, 0, 106, 0, 20), (6, 17, 82, 20, 14), (8, 30, 58, 34, 12), (10, 38, 26, 56, 10))):
        m.bone(f"ring_{ring}", "body", (0, 194, 0))
        for n in range(count):
            turn = 2 * math.pi * (n + 0.5 * (ring % 2)) / count + rng.uniform(-0.12, 0.12)
            k = rng.uniform(0.75, 1.2) if ring else 1
            m.blade(f"point_{ring}_{n}", f"ring_{ring}", looks.polar(r * 0.8, turn, 194), looks.polar(r + out * k, turn, 188 - drop * k), width)
    m.bone("crest", "body", (0, 220, 0))
    for n in range(7):
        turn, k = 2 * math.pi * n / 7 + 0.2, rng.uniform(0.7, 1.25)
        m.blade(f"crest_{n}", "crest", looks.polar(20, turn, 220), looks.polar(20 + 44 * k, turn, 232 + 46 * k), 10)
    for n in range(4):
        leg(m, n)
    return m


def leg(m, n):
    """Leg n: each of its bones points along +y from the entity, but the foot, which stands upright under its ankle."""
    at = (0, UP, 0)
    thigh = m.bone(f"thigh_{n}", "root", at)
    thigh.box(-7, UP + 20, -7, 7, UP + 66, 7, "nerve")
    thigh.box(-6, UP + 66, -6, 6, UP + THIGH, 6, "nerve")
    thigh.box(-8, UP + THIGH - 8, -8, 8, UP + THIGH + 8, 8, "rock")
    rows(m.bone(f"spur_{n}", f"thigh_{n}", at), (0, UP + THIGH + 8, 0), 44, 10)
    for name, wide, material in (("upper", 14, "crystal"), ("middle", 12, "pale"), ("lower", 10, "crystal")):
        section = m.bone(f"{name}_{n}", "root", at)
        section.box(-wide / 2, UP, -wide / 2, wide / 2, UP + SECTION, wide / 2, material)
        # Where one slides into the next.
        section.box(-wide / 2 - 1, UP + SECTION - 6, -wide / 2 - 1, wide / 2 + 1, UP + SECTION, wide / 2 + 1, "rock")
    foot = m.bone(f"foot_{n}", "root", at)
    foot.box(-6, UP - 2, -6, 6, UP + 8, 6, "nerve")
    foot.box(-4, UP - NODE_DOWN + 6, -4, 4, UP - 2, 4, "crystal")
    foot.box(-3, UP - 36, -3, 3, UP - NODE_DOWN - 6, 3, "crystal")
    foot.box(-1, UP - 44, -1, 1, UP - 36, 1, "crystal")
    half = NODE / 2
    for name in ("light", "dark", "ember"):
        m.bone(f"{name}_{n}", f"foot_{n}", at).box(-half, UP - NODE_DOWN - half, -half, half, UP - NODE_DOWN + half, half, name)
    m.bone(f"charge_{n}", f"foot_{n}", at).box(-9, UP - NODE_DOWN - 2, -9, 9, UP - NODE_DOWN + 2, 9, "charge")
    # Shut, they meet in the middle of the node; open, one is over it and one under.
    m.bone(f"lid_up_{n}", f"foot_{n}", at).box(-10, UP - NODE_DOWN, -10, 10, UP - NODE_DOWN + 10, 10, "rock")
    m.bone(f"lid_low_{n}", f"foot_{n}", at).box(-10, UP - NODE_DOWN - 10, -10, 10, UP - NODE_DOWN, 10, "rock")
    for k in range(CLAWS):
        m.bone(f"turn_{n}_{k}", f"foot_{n}", at, (0, 360 * k / CLAWS, 0))
        rows(m.bone(f"claw_{n}_{k}", f"turn_{n}_{k}", at), at, CLAW, 6, "tip")


def pack(m):
    """Gives each cube its texels, which cubes of one size and material share, and answers the cubes that have their own."""
    def key(n, cube):
        return cube.size, cube.material, n % KINDS if cube.material == "crystal" and cube.size[1] < SECTION else 0

    own = {}
    for n, (_, cube) in enumerate(m.cubes()):
        own.setdefault(key(n, cube), cube)

    class Own:
        name, texture = m.name, m.texture

        @staticmethod
        def cubes():
            return [(None, cube) for cube in own.values()]

    pc.pack(Own)
    for n, (_, cube) in enumerate(m.cubes()):
        cube.uv = own[key(n, cube)].uv
    return own


def build():
    """The files, keyed by their path under the assets directory."""
    m = model()
    canvas, nerve, nodes = pc.Canvas(SIZE), pc.Canvas(SIZE), pc.Canvas(SIZE)
    for (size, material, kind), cube in pack(m).items():
        for face in pc.faces_of(cube):
            glow = nodes if material in NODES else nerve
            MATERIALS[material](canvas, glow, face, random.Random(f"{NAME}:{size}:{material}:{kind}:{face.kind}"))
    return m, {
        f"geckolib/models/creature/{NAME}.geo.json": looks.geo(m, UP).encode(),
        f"textures/entity/{NAME}.png": canvas.png(),
        f"textures/entity/{NAME}_glowmask.png": nerve.png(),
        f"textures/entity/{NAME}_nodes_glowmask.png": nodes.png(),
    }


def main(argv):
    check = argv == ["--check"]
    if argv and not check:
        print(__doc__, file=sys.stderr)
        return 2
    m, files = build()
    print(f"{len(m.cubes())} cubes, {len(m.bones)} bones")
    stale = []
    for name, data in files.items():
        path = pc.ASSETS / name
        if not check:
            path.write_bytes(data)
        elif not path.is_file() or path.read_bytes() != data:
            stale.append(name)
    for name in stale:
        print(f"{name} is not what tools/great_listener_body.py makes: run it", file=sys.stderr)
    return 1 if stale else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
