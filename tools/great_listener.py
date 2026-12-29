#!/usr/bin/env python3
"""Draws the Great Listener's looks (#929) for the user to pick from: a cluster, an organ and a bell.

Usage: tools/py tools/great_listener.py <assets dir>
  writes geckolib/models/creature/great_listener_<look>.geo.json and textures/entity/great_listener_<look>.png with its glowmask there

Nothing it writes is committed. Once a look is picked, the others leave this file and it writes the shipped model.
Model space: 8 pixels to a block, y 0 at the lair's floor, front at -z. The model is written at GeckoLib's 16 to a block.
"""
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import pod_concepts as pc  # noqa: E402
import stable_floats  # noqa: E402

SIZE = 2048
GROW = 2  # GeckoLib pixels for each of ours
TOP = 560
CRYSTAL = ((72, 112, 168), (110, 154, 208), (150, 192, 236), (188, 220, 250), (232, 246, 255))
# The rock and the nerve of the small Listener (#928).
ROCK = ((30, 29, 36), (44, 43, 52), (58, 57, 67), (74, 73, 84), (92, 91, 104))
VEIN = (196, 200, 220)
PALE = ((84, 96, 126), (118, 134, 166), (154, 172, 204), (188, 204, 230), (224, 234, 250))
GLOW = (120, 176, 214)
HOT = (150, 214, 236)


def crystal_paint(ramp):
    def paint(canvas, _glow, face, rng):
        base = {"front": 3, "right": 2, "back": 2, "left": 1, "top": 2, "bottom": 3}[face.kind]
        slant = rng.randrange(40)
        ridge = face.w * rng.uniform(0.3, 0.7)
        for j in range(face.h):
            for i in range(face.w):
                level = base + (0 if i < ridge else -1)
                if i == 0:
                    level += 1
                elif i == face.w - 1:
                    level -= 1
                if (i * 2 + j + slant) % 46 < 4:
                    level += 1
                if (i * 2 + j + slant * 3) % 71 == 0:
                    level -= 1
                canvas.set(face.x + i, face.y + j, ramp[max(0, min(4, level))])
    return paint


def rock_paint(veins):
    def paint(canvas, glow, face, rng):
        grain = {}
        for j in range(face.h):
            for i in range(face.w):
                key = (i // 2, j // 2)
                if key not in grain:
                    grain[key] = rng.choice((-1, 0, 0, 0, 1))
                canvas.set(face.x + i, face.y + j, ROCK[max(0, min(4, 2 + grain[key]))])
        if not veins:
            return
        for _ in range(max(1, face.w // 22)):
            at = rng.randrange(face.w)
            for j in range(face.h):
                for i in (at, min(face.w - 1, at + 1)):
                    heat = 0.65 + 0.35 * rng.random()
                    canvas.set(face.x + i, face.y + j, VEIN)
                    glow.set(face.x + i, face.y + j, tuple(round(c * heat) for c in GLOW))
                if rng.random() < 0.5:
                    at = max(0, min(face.w - 1, at + rng.choice((-1, 1))))
    return paint


def light_paint(canvas, glow, face, rng):
    """A node: a bright core set in three steps of deeper blue crystal, with lit cracks that run out from it."""
    mid_x, mid_y = (face.w - 1) / 2, (face.h - 1) / 2
    cracks = set()
    for n in range(5):
        turn = 2 * math.pi * (n + rng.uniform(-0.3, 0.3)) / 5
        for out in range(face.w + face.h):
            cracks.add((round(mid_x + out / 2 * math.sin(turn)), round(mid_y + out / 2 * math.cos(turn))))
    for j in range(face.h):
        for i in range(face.w):
            inset = min(i, j, face.w - 1 - i, face.h - 1 - j) / max(1, min(mid_x, mid_y))
            step = 3 if inset >= 0.5 else int(inset * 6)
            # Lit from inside: a step's upper edge is in shade, its lower one catches the light.
            level = step + (0 if step == 3 else 0.5 if j > mid_y else 0)
            if step < 3 and (i, j) in cracks:
                level = 2.8
            heat = 0.35 + 0.65 * level / 3
            colour = pc.mix((56, 112, 172), (232, 250, 255), level / 3)
            canvas.set(face.x + i, face.y + j, tuple(round(c) for c in colour))
            glow.set(face.x + i, face.y + j, tuple(round(c * heat) for c in HOT))


def thread_paint(canvas, glow, face, rng):
    phase = rng.randrange(60)
    for j in range(face.h):
        lit = (j + phase) % 60 < 22
        for i in range(face.w):
            canvas.set(face.x + i, face.y + j, (206, 226, 240) if lit else (120, 140, 166))
            if lit:
                glow.set(face.x + i, face.y + j, GLOW)


MATERIALS = {
    "crystal": crystal_paint(CRYSTAL),
    "pale": crystal_paint(PALE),
    "rock": rock_paint(False),
    "nerve": rock_paint(True),
    "light": light_paint,
    "thread": thread_paint,
}


class CrystalBone(pc.Bone):
    """A bone whose paint is its own generator's: the pods' table of paint stays as it is."""

    def box(self, x0, y0, z0, x1, y1, z1, material, rotation=None):
        self.cubes.append(pc.Cube((x0, y0, z0), (x1 - x0, y1 - y0, z1 - z0), material, rotation))
        return self


class CrystalModel(pc.Model):
    def bone(self, name, parent=None, pivot=(0, 0, 0), rotation=(0, 0, 0)):
        if any(b.name == name for b in self.bones):
            raise ValueError(f"{self.name}: two bones named {name}")
        bone = CrystalBone(self, name, parent, pivot, rotation)
        self.bones.append(bone)
        return bone


class Look(CrystalModel):
    def __init__(self, name):
        super().__init__(name, bore=1000, height=1000, texture=SIZE)
        self.bone("root")
        self.n = 0

    def box(self, x0, y0, z0, x1, y1, z1, material, rotation=None):
        self.bones[0].box(x0, y0, z0, x1, y1, z1, material, rotation)

    def along(self, start, end, sections):
        """Boxes laid end to end from start to end: (share of the way, width, material)."""
        length = math.dist(start, end)
        d = [(b - a) / length for a, b in zip(start, end)]
        rx = -math.degrees(math.asin(max(-1, min(1, d[2]))))
        rz = math.degrees(math.atan2(d[0], d[1]))
        self.n += 1
        bone = self.bone(f"part_{self.n}", "root", start, (rx, 0, rz))
        total = sum(share for share, _, _ in sections)
        at, done = 0, 0.0
        for share, width, material in sections:
            done += share
            to = max(at + 1, round(length * done / total))
            bone.box(start[0] - width / 2, start[1] + at, start[2] - width / 2, start[0] + width / 2, start[1] + to, start[2] + width / 2, material)
            at = to
        return bone

    def blade(self, start, end, width, material="crystal"):
        steps = [(6, width, material)]
        for w in range(width - 2, 0, -2):
            steps.append((6 / max(1, width // 2), w, material))
        if width % 2 == 0:
            steps.append((1.2 / max(1, width // 2), 1, material))
        self.along(start, end, steps)


def polar(r, turn, y):
    return (r * math.sin(turn), y, r * math.cos(turn))


def cluster():
    """A: the approved cluster, grown down out of the roof, on four legs of its own crystal."""
    m, rng = Look("great_listener_cluster"), random.Random("a")
    m.box(-15, 210, -15, 15, TOP, 15, "nerve")
    m.box(-21, 300, -21, 21, TOP, 21, "rock")
    m.box(-40, 190, -30, 40, 226, 30, "nerve")
    m.box(-30, 184, -40, 30, 222, 40, "nerve")
    m.box(-26, 222, -26, 26, 246, 26, "nerve")
    m.box(-32, 178, -26, 32, 192, 26, "rock")
    for ring, (count, r, drop, out, width) in enumerate(((1, 0, 106, 0, 20), (6, 17, 82, 20, 14), (9, 30, 58, 34, 12), (12, 38, 26, 56, 10))):
        for n in range(count):
            turn = 2 * math.pi * (n + 0.5 * (ring % 2)) / count + rng.uniform(-0.12, 0.12)
            k = rng.uniform(0.75, 1.2)
            m.blade(polar(r * 0.8, turn, 194), polar(r + out * k, turn, 188 - drop * k), width)
    for n in range(9):
        turn = 2 * math.pi * n / 9 + 0.2
        k = rng.uniform(0.7, 1.25)
        m.blade(polar(20, turn, 220), polar(20 + 44 * k, turn, 232 + 46 * k), 10)
    for sx in (-1, 1):
        for sz in (-1, 1):
            hip, knee, foot = (sx * 28, 208, sz * 28), (sx * 78, 250, sz * 78), (sx * 72, 0, sz * 72)
            m.along(hip, knee, [(1, 14, "nerve"), (1, 12, "nerve")])
            m.blade((sx * 72, 244, sz * 72), (sx * 96, 300, sz * 96), 10)
            shin = (sx * 72.4, 14, sz * 72.4)
            m.along(knee, shin, [(1, 14, "nerve"), (4, 14, "crystal"), (3, 12, "crystal"), (3, 10, "crystal")])
            m.along(shin, (foot[0], -14, foot[2]), [(1, 8, "crystal"), (1, 5, "crystal"), (1, 2, "crystal")])
            node(m, sx * 72, 20, sz * 72, 16)
            for turn in (0.4, 2.5, 4.4):
                m.blade((sx * 72, 30, sz * 72), (sx * 72 + 22 * math.sin(turn), 48, sz * 72 + 22 * math.cos(turn)), 6)
    return m


def node(m, x, y, z, size):
    half = size / 2
    m.box(x - half, y - half, z - half, x + half, y + half, z + half, "light")


def organ():
    """B: a church organ of crystal: ranks of upright pipes under a crown of rock, dead straight, four of them down to the floor."""
    m = Look("great_listener_organ")
    m.box(-34, 262, -34, 34, TOP, 34, "rock")
    m.box(-70, 246, -44, 70, 266, 44, "nerve")
    m.box(-44, 246, -70, 44, 266, 70, "nerve")
    m.box(-58, 242, -58, 58, 262, 58, "rock")
    for gx in range(-4, 5):
        for gz in range(-4, 5):
            far = max(abs(gx), abs(gz))
            if abs(gx) == 4 and abs(gz) == 4:
                continue
            # Ranks rise in steps toward the middle of each side, as a case of pipes does, and hang longest at its heart.
            step = min(abs(gx), abs(gz))
            length = {0: 170, 1: 96, 2: 118, 3: 74, 4: 92}[far] + step * (18 if far > 2 else 8)
            x, z = gx * 15, gz * 15
            w = 10 if (gx + gz) % 2 == 0 else 8
            low = 246 - length
            m.box(x - w / 2, low, z - w / 2, x + w / 2, 246, z + w / 2, "pale" if (gx + gz) % 2 else "crystal")
            m.box(x - w / 2 + 1, low - 2, z - w / 2 + 1, x + w / 2 - 1, low, z + w / 2 - 1, "light")
            m.box(x - w / 2 - 1, low + 12, z - w / 2 - 1, x + w / 2 + 1, low + 16, z + w / 2 + 1, "rock")
    for sx in (-1, 1):
        for sz in (-1, 1):
            x, z = sx * 72, sz * 72
            m.box(x - 14, 238, z - 14, x + 14, 268, z + 14, "nerve")
            m.along((sx * 50, 254, sz * 50), (x, 254, z), [(1, 14, "nerve")])
            for w, low, high in ((16, 150, 240), (13, 74, 150), (10, 26, 74)):
                m.box(x - w / 2, low, z - w / 2, x + w / 2, high, z + w / 2, "crystal")
                m.box(x - w / 2 - 2, low, z - w / 2 - 2, x + w / 2 + 2, low + 5, z + w / 2 + 2, "rock")
            # The mouth it sets on the floor to listen with, and the light in it.
            m.box(x - 7, 14, z - 7, x + 7, 26, z + 7, "light")
            for dx, dz, wx, wz in ((-12, 0, 3, 16), (12, 0, 3, 16), (0, -12, 16, 3), (0, 12, 16, 3)):
                m.box(x + dx - wx / 2, -6, z + dz - wz / 2, x + dx + wx / 2, 12, z + dz + wz / 2, "crystal")
            m.box(x - 13, 12, z - 13, x + 13, 15, z + 13, "rock")
    return m


def bell():
    """C: an open bell of thin crystal petals with a lit heart, trailing threads of nerve; four of them lie weighted on the floor."""
    m, rng = Look("great_listener_bell"), random.Random("c")
    m.box(-9, 256, -9, 9, TOP, 9, "nerve")
    m.box(-16, 330, -16, 16, TOP, 16, "rock")
    m.box(-20, 246, -20, 20, 268, 20, "nerve")
    profile = ((14, 262), (40, 250), (62, 222), (76, 186), (96, 158))
    count = 12
    for n in range(count):
        turn = 360 * n / count
        long = n % 2 == 0
        for s in range(len(profile) - 1):
            (r0, y0), (r1, y1) = profile[s], profile[s + 1]
            if s == 3 and not long:
                r1, y1 = r0 + 8, y0 - 12
            length = max(4, round(math.hypot(r1 - r0, y1 - y0)))
            tilt = math.degrees(math.atan2(r1 - r0, y0 - y1))
            wide = max(6, round(2 * math.pi * r0 / count * (1.08 if s < 3 else 0.8)))
            name = f"petal_{n}_{s}"
            spin = m.bone(name + "_spin", "root", (0, 0, 0), (0, turn, 0))
            leaf = m.bone(name, spin.name, (0, y0, r0), (tilt, 0, 0))
            # Hangs from its upper edge; checked by eye, the sign below turns it outward.
            leaf.box(-wide / 2, y0 - length, r0 - 2, wide / 2, y0 + 1, r0 + 2, "crystal" if long else "pale")
    for y, w in ((232, 14), (214, 24), (196, 18), (182, 8)):
        m.box(-w / 2, y - w / 2, -w / 2, w / 2, y + w / 2, w / 2, "light", (45, 0, 45))
    for n in range(26):
        turn = 2 * math.pi * n / 26
        r = 14 + 62 * ((n * 7) % 13) / 13
        low = 70 + rng.randrange(90)
        x, _, z = polar(r, turn, 0)
        m.box(x - 1, low, z - 1, x + 1, low + round(228 - r * 0.4 - low), z + 1, "thread")
        m.box(x - 2.5, low - 9, z - 2.5, x + 2.5, low, z + 2.5, "crystal")
    for sx in (-1, 1):
        for sz in (-1, 1):
            x, z = sx * 72, sz * 72
            m.along((sx * 52, 200, sz * 52), (x, 118, z), [(1, 5, "thread")])
            m.along((x, 119, z), (x, 34, z), [(1, 5, "thread")])
            # A seed of crystal at the end of each, which it lays on the floor.
            m.box(x - 8, 28, z - 8, x + 8, 38, z + 8, "nerve")
            m.box(x - 7, 12, z - 7, x + 7, 28, z + 7, "light")
            m.box(x - 4, -8, z - 4, x + 4, 12, z + 4, "crystal")
            # Its claws stand open above the light: nothing is in front of a node.
            for dx, dz in ((-1, -1), (-1, 1), (1, -1), (1, 1)):
                m.blade((x + dx * 6, 34, z + dz * 6), (x + dx * 17, 46, z + dz * 17), 5)
    return m


FACES = {"front": "north", "back": "south", "right": "east", "left": "west", "top": "up", "bottom": "down"}


def geo(m, up=0):
    """The model file. What it calls y 0 is `up` pixels over our own."""
    def down(point):
        return (point[0], point[1] - up, point[2])

    bones = []
    for bone in m.bones:
        cubes = []
        for c in bone.cubes:
            cube = {
                "origin": [v * GROW for v in down(c.origin)],
                "size": [v * GROW for v in c.size],
                "uv": {FACES[f.kind]: {"uv": [f.x, f.y], "uv_size": [f.w, f.h]} for f in pc.faces_of(c)},
            }
            if c.rotation:
                cube["pivot"] = [v * GROW for v in down(c.pivot)]
                cube["rotation"] = list(c.rotation)
            cubes.append(cube)
        entry = {"name": bone.name, "pivot": [v * GROW for v in down(bone.pivot)], "cubes": cubes}
        if bone.parent:
            entry["parent"] = bone.parent
        if any(bone.rotation):
            entry["rotation"] = list(bone.rotation)
        bones.append(entry)
    return stable_floats.dumps({"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": f"geometry.deepcharter.{m.name}", "texture_width": m.texture, "texture_height": m.texture,
                        "visible_bounds_width": 64, "visible_bounds_height": 90, "visible_bounds_offset": [0, 40, 0]},
        "bones": bones}]})


LOOKS = {"cluster": cluster, "organ": organ, "bell": bell}


def build(look):
    """The files of one look, keyed by their path under an assets directory."""
    m = LOOKS[look]()
    pc.pack(m)
    canvas, glow = pc.Canvas(SIZE), pc.Canvas(SIZE)
    for n, (_, cube) in enumerate(m.cubes()):
        for face in pc.faces_of(cube):
            MATERIALS[cube.material](canvas, glow, face, random.Random(f"{m.name}:{n}:{face.kind}"))
    return m, {
        f"geckolib/models/creature/{m.name}.geo.json": geo(m).encode(),
        f"textures/entity/{m.name}.png": canvas.png(),
        f"textures/entity/{m.name}_glowmask.png": glow.png(),
    }


def main(argv):
    check = argv[:1] == ["--check"]
    if len(argv) != 1 + check:
        print("usage: tools/py tools/great_listener.py [--check] <assets dir>", file=sys.stderr)
        return 2
    stale = []
    for look in LOOKS:
        m, files = build(look)
        lo, hi = pc.rest_bounds(m)
        print(f"{look}: {len(m.cubes())} cubes, {(hi[0] - lo[0]) / 8:.1f} blocks wide")
        for name, data in files.items():
            path = Path(argv[-1]) / name
            if check:
                stale += [] if path.is_file() and path.read_bytes() == data else [name]
                continue
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    for name in stale:
        print(f"{name} is not what the generator makes", file=sys.stderr)
    return 1 if stale else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
