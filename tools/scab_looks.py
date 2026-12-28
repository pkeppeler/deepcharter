#!/usr/bin/env python3
"""Draws the looks of the Scabs (#931) and of their crust for the user to pick from: a raft, a suture and a kiln.

Usage: tools/py tools/scab_looks.py <assets dir>
  writes geckolib/models/creature/scab_<look>_<pose>.geo.json, textures/entity/scab_<look>_<pose>.png with its glowmask, and
  textures/block/scab_crust_<state>_<n>.png there

Nothing it writes is committed. Once a look is picked, the others leave this file and it writes the shipped model and its animations.
Model space is Bedrock's: 16 pixels to a block, y up, the feet at y 0, front at -z. Each look has two poses, `walk` and `lay`.
What they share is the Sleeper's: a black shell with ash on its edges, pale flesh, and the deep's cold light, which nothing else in the
Magma Belt has. The lava they carry shows hot.
"""
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import limpet  # noqa: E402
import pod_concepts as pc  # noqa: E402
import stable_floats  # noqa: E402

SIZE = 128
SHELL = ((16, 16, 20), (28, 28, 34), (44, 44, 52), (64, 64, 74), (92, 92, 102))
ASH = ((104, 102, 104), (136, 133, 132), (166, 162, 158))
FLESH = ((92, 104, 106), (130, 144, 144), (168, 182, 178), (202, 214, 208))
COLD = (120, 206, 210)
HOT = ((96, 14, 12), (178, 28, 22), (234, 62, 40), (255, 156, 116))


def _cells(face):
    return ((i, j) for j in range(face.h) for i in range(face.w))


def _edge(face, i, j):
    return min(i, j, face.w - 1 - i, face.h - 1 - j)


def shell(canvas, _glow, face, rng):
    """Black plate, pitted, with a rim of ash that draws its outline before dark rock and before lava."""
    base = {"top": 3, "bottom": 0}.get(face.kind, 2)
    for i, j in _cells(face):
        level = base + rng.choice((-1, 0, 0, 0, 1))
        colour = SHELL[max(0, min(4, level))]
        if face.kind != "bottom" and (j == 0 or (face.kind == "top" and _edge(face, i, j) == 0)) and rng.random() < 0.8:
            colour = rng.choice(ASH)
        canvas.set(face.x + i, face.y + j, colour)


def flesh(canvas, _glow, face, rng):
    for i, j in _cells(face):
        canvas.set(face.x + i, face.y + j, FLESH[max(0, min(3, (0 if face.kind == "bottom" else 2) + rng.choice((-1, 0, 0, 1))))])


def cold(canvas, glow, face, rng):
    """Flesh with the deep's own light in it."""
    for i, j in _cells(face):
        heat = 0.7 + 0.3 * rng.random()
        canvas.set(face.x + i, face.y + j, FLESH[3])
        glow.set(face.x + i, face.y + j, tuple(round(c * heat) for c in COLD))


def hot(canvas, glow, face, rng):
    """Carried lava: brightest in the middle, with skin on it at the rim."""
    for i, j in _cells(face):
        level = min(3, 1 + _edge(face, i, j) + rng.choice((-1, 0, 0, 1)))
        colour = HOT[max(0, level)]
        canvas.set(face.x + i, face.y + j, colour)
        glow.set(face.x + i, face.y + j, colour)


MATERIALS = {"shell": shell, "flesh": flesh, "cold": cold, "hot": hot}


class ScabBone(pc.Bone):
    def box(self, x0, y0, z0, x1, y1, z1, material, rotation=None):
        if material not in MATERIALS:
            raise ValueError(f"unknown material {material!r}")
        self.cubes.append(pc.Cube((x0, y0, z0), (x1 - x0, y1 - y0, z1 - z0), material, rotation))
        return self


class ScabModel(pc.Model):
    def bone(self, name, parent=None, pivot=(0, 0, 0), rotation=(0, 0, 0)):
        if any(b.name == name for b in self.bones):
            raise ValueError(f"{self.name}: two bones named {name}")
        bone = ScabBone(self, name, parent, pivot, tuple(stable_floats.stable(r) for r in rotation))
        self.bones.append(bone)
        return bone


def raft(m, lay):
    """A: broad overlapping plates on a dozen short legs, a piece of the river's skin that got up. Laying, it presses flat."""
    up = 1 if lay else 4
    body = m.bone("body", "root", (0, up, 0))
    body.box(-7, up, -9, 7, up + 2, 9, "flesh")
    body.box(-8, up + 1, -6, 8, up + 2, 6, "cold")
    for n, (z, wide, tilt) in enumerate(((7, 14, -14), (1, 20, -10), (-5, 22, -8), (-11, 16, -4))):
        plate = m.bone(f"plate_{n}", "body", (0, up + 2 + n * 0.4, z), (0 if lay else tilt, 0, 0))
        half = wide // 2
        plate.box(-half, up + 2 + n * 0.4, z - 4, half, up + 4 + n * 0.4, z + 5, "shell")
        plate.box(-half + 3, up + 4 + n * 0.4, z - 3, half - 3, up + 5 + n * 0.4, z + 3, "shell")
        # The seam between two plates: what it carries shows through.
        plate.box(-half + 2, up + 2.4 + n * 0.4, z + 4.5, half - 2, up + 3.4 + n * 0.4, z + 5.5, "hot")
    for side in (-1, 1):
        for n, z in enumerate((-9, -5, -1, 3, 7)):
            step = 0 if lay else (12 if n % 2 else -12)
            leg = m.bone(f"leg_{'l' if side > 0 else 'r'}{n}", "root", (side * 7, up + 1, z), (step, 0, side * (74 if lay else 38)))
            leg.box(side * 7 - 1, up - 4, z - 1, side * 7 + 1, up + 1, z + 1, "flesh")
            leg.box(side * 7 - 0.5, up - 6, z - 0.5, side * 7 + 0.5, up - 4, z + 0.5, "shell")
        lip = m.bone(f"lip_{'l' if side > 0 else 'r'}", "root", (side * 4, up + 1, -13), (22 if lay else -6, side * 14, 0))
        lip.box(side * 4 - 2, up, -18, side * 4 + 2, up + 1, -13, "shell")
        lip.box(side * 4 - 1, up + 1, -17, side * 4 + 1, up + 2, -13, "cold")


def suture(m, lay):
    """B: a long arched thing on hooked ribs. It crosses a hole and lies down in it as a stitch does."""
    count = 9
    for n in range(count):
        z = (n - count // 2) * 6
        # It loops as it walks; laying, it is drawn out flat.
        lift = 1 if lay else 4 + 4.5 * (1 + math.sin(n * 1.35)) / 2 * 2
        slope = 0 if lay else 24 * math.cos(n * 1.35)
        turn = 0 if lay else 8 * math.sin(n * 0.7)
        half = 4 if 1 < n < count - 2 else 3
        at = stable_floats.stable(lift)
        seg = m.bone(f"seg_{n}", "root", (0, at, z), (-slope, turn, 0))
        seg.box(-half, at, z - 3, half, at + 3, z + 3, "flesh")
        seg.box(-half - 1, at + 3, z - 4, half + 1, at + 5, z + 3, "shell")
        seg.box(-1, at + 5, z - 3, 1, at + 7, z, "shell")
        seg.box(-half - 0.5, at + 1, z - 1, half + 0.5, at + 2, z + 1, "cold")
        for side in (-1, 1):
            rib = m.bone(f"rib_{'l' if side > 0 else 'r'}{n}", f"seg_{n}", (side * half, at + 2, z), (0, 0, side * (78 if lay else 40)))
            rib.box(side * half - 0.5, at - 5, z - 0.5, side * half + 0.5, at + 2, z + 0.5, "shell")
            hook = m.bone(f"hook_{'l' if side > 0 else 'r'}{n}", rib.name, (side * half, at - 5, z), (0, 0, -side * 50))
            hook.box(side * half - 0.5, at - 9, z - 0.5, side * half + 0.5, at - 5, z + 0.5, "shell")
    end = (count // 2) * 6 + 3
    at = 1 if lay else stable_floats.stable(4 + 4.5 * (1 + math.sin((count - 1) * 1.35)))
    tail = m.bone("tail", "root", (0, at + 1, end), (-30 if lay else 20, 0, 0))
    tail.box(-3, at, end, 3, at + 4, end + 4, "hot")
    tail.box(-2, at + 4, end, 2, at + 5, end + 3, "shell")


def kiln(m, lay):
    """C: it walks on two long arms with lava in an open belly on its back, and spreads it with flat hands."""
    lean = 34 if lay else 14
    body = m.bone("body", "root", (0, 11, 5), (-lean, 0, 0))
    body.box(-7, 8, -4, 7, 18, 8, "shell")
    body.box(-8, 10, -2, 8, 16, 6, "shell")
    # The bowl: a rim of plates that stand open round what it carries.
    body.box(-5, 18, -2, 5, 20, 6, "hot")
    for x0, z0, x1, z1 in ((-7, -4, 7, -2), (-7, 6, 7, 8), (-7, -2, -5, 6), (5, -2, 7, 6)):
        body.box(x0, 18, z0, x1, 21 if z0 != -4 else 20, z1, "shell")
    body.box(-6, 6, -3, 6, 8, 7, "flesh")
    # One crooked crack down its front that the cold light shows through; it has no face.
    for x, y0, y1 in ((-3, 15, 18), (-2, 12, 15), (-1, 11, 13), (0, 8, 11), (1, 12, 14), (2, 14, 15)):
        body.box(x, y0, -4.5, x + 1, y1, -3.5, "cold")
    for side in (-1, 1):
        name = "l" if side > 0 else "r"
        swing = 58 if lay else (24 if side > 0 else -4)
        arm = m.bone(f"arm_{name}", "root", (side * 9, 17, 0), (swing, 0, side * 8))
        arm.box(side * 9 - 3, 15, -3, side * 9 + 3, 20, 3, "shell")
        arm.box(side * 9 - 1.5, 9, -1.5, side * 9 + 1.5, 15, 1.5, "flesh")
        fore = m.bone(f"fore_{name}", arm.name, (side * 9, 9, 0), (-24 if lay else -14, 0, 0))
        fore.box(side * 9 - 2.5, 2, -2.5, side * 9 + 2.5, 9, 2.5, "shell")
        fore.box(side * 9 - 1.5, 6, -3, side * 9 + 1.5, 7, 3, "cold")
        hand = m.bone(f"hand_{name}", fore.name, (side * 9, 2, 0), ((-34 if lay else -10), 0, 0))
        hand.box(side * 9 - 4, 0, -7, side * 9 + 4, 2, 3, "shell")
        if lay:
            hand.box(side * 9 - 3, -1, -7, side * 9 + 3, 0, -1, "hot")
        leg = m.bone(f"leg_{name}", "root", (side * 4, 8, 7), (-8 if side > 0 else 10, 0, side * 6))
        leg.box(side * 4 - 2, 2, 5, side * 4 + 2, 9, 9, "flesh")
        leg.box(side * 4 - 3, 0, 3, side * 4 + 3, 2, 9, "shell")


LOOKS = {"raft": raft, "suture": suture, "kiln": kiln}
POSES = ("walk", "lay")


def make(look, pose):
    model = ScabModel(f"scab_{look}_{pose}", bore=32, height=32, texture=SIZE)
    model.bone("root")
    LOOKS[look](model, pose == "lay")
    return model


def crust(state, n):
    """One texture of the crust. Fresh: skin in islands on what is still molten. Cooled: a pale scab of plates, shut."""
    rng = random.Random(f"crust:{n}")
    points = [(rng.uniform(0, 16), rng.uniform(0, 16), rng.random()) for _ in range(7)]
    canvas = pc.Canvas(16)
    for y in range(16):
        for x in range(16):
            near = sorted(
                (math.hypot(min(abs(x - px), 16 - abs(x - px)), min(abs(y - py), 16 - abs(y - py))), shade) for px, py, shade in points
            )
            gap = near[1][0] - near[0][0]
            shade = near[0][1]
            if state == "fresh":
                colour = HOT[3] if gap < 0.5 else HOT[2] if gap < 1.2 else HOT[1] if gap < 1.8 else SHELL[1 + round(shade * 2)]
            elif gap < 0.8:
                colour = HOT[0] if shade > 0.75 else SHELL[1]
            else:
                level = round(shade * 1.4) + (1 if gap > 3 else 0) - (1 if gap < 1.5 else 0) + rng.choice((0, 0, 0, -1))
                colour = ASH[max(0, min(2, level))]
            canvas.set(x, y, colour)
    return canvas.png()


def build(look, pose):
    """The files of one look in one pose, keyed by their path under an assets directory."""
    model = make(look, pose)
    pc.pack(model)
    canvas, glow = pc.Canvas(SIZE), pc.Canvas(SIZE)
    for n, (_, cube) in enumerate(model.cubes()):
        for face in pc.faces_of(cube):
            MATERIALS[cube.material](canvas, glow, face, random.Random(f"{look}:{n}:{face.kind}"))
    return model, {
        f"geckolib/models/creature/{model.name}.geo.json": pc.geo_json(model).encode(),
        f"textures/entity/{model.name}.png": canvas.png(),
        f"textures/entity/{model.name}_glowmask.png": glow.png(),
    }


def main(argv):
    if len(argv) != 1:
        print("usage: tools/py tools/scab_looks.py <assets dir>", file=sys.stderr)
        return 2
    files = {f"textures/block/scab_crust_{state}_{n}.png": crust(state, n) for state in ("fresh", "cooled") for n in range(3)}
    for look in LOOKS:
        for pose in POSES:
            model, made = build(look, pose)
            lo, hi = limpet.extent(model)
            print(f"{model.name}: {len(model.cubes())} cubes, " + " x ".join(f"{hi[a] - lo[a]:.0f}" for a in (0, 1, 2)) + f" px, lowest {lo[1]:.1f}")
            files.update(made)
    for name, data in files.items():
        path = Path(argv[0]) / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
