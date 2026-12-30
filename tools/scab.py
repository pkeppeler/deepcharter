#!/usr/bin/env python3
"""Writes the Scab (#931), a long arched thing on hooked ribs, with its texture, its glowmask and its animations, and the crust it lays.

Usage:
  tools/py tools/scab.py           write the files into src/main/resources
  tools/py tools/scab.py --check   exit 1 if a written file differs from what this script makes

It crosses a hole and lies down in it as a stitch does. The code knows the files and the animations `walk` and `lay`; its feet are at y 0
and its front at -z. The model at rest lies flat, and `walk` is what lifts it. Model space is Bedrock's: 16 pixels to a block, y up.
What it is made of is the Sleeper's: a black shell with ash on its edges, pale flesh, and the deep's cold light, which nothing else in the
Magma Belt has. The lava it carries shows hot.
"""
import argparse
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import limpet  # noqa: E402
import pngio  # noqa: E402
import pod_concepts as pc  # noqa: E402
import stable_floats  # noqa: E402

ID = "scab"
TEXTURE_SIZE = 128
MODEL_FILE = pc.ASSETS / f"geckolib/models/creature/{ID}.geo.json"
TEXTURE_FILE = pc.ASSETS / f"textures/entity/{ID}.png"
GLOWMASK_FILE = pc.ASSETS / f"textures/entity/{ID}_glowmask.png"
ANIMATION_FILE = pc.ASSETS / f"geckolib/animations/creature/{ID}.animation.json"
CRUST_FILES = {(state, n): pc.ASSETS / f"textures/block/scab_crust_{state}_{n}.png" for state in ("fresh", "cooled") for n in range(3)}
# The renderer culls by this box (client/creature/ScabAssets): the whole model, in every pose, stays inside it.
CULL_REACH_PX = 40
SEGMENTS = 9
SEGMENT_PX = 6
# How far round its loop each segment is behind the one before it, in radians.
LAG = 1.35
# Seconds of one loop: at its walking pace a loop stays where it is on the ground while the body goes on through it.
WALK_SECONDS = 0.9
LAY_SECONDS = 2.4
# How high the wave stands that runs down it as it lays, and how far each segment is behind the one before it, in radians.
PRESS_PX = 3
PRESS_LAG = 0.8
FRAMES = 8
# How far out a rib stands, in degrees from straight down.
RIB_LAID, RIB_WALKING = 78, 40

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


def suture():
    """The model as it lies in a hole: flat, its ribs out to the walls."""
    m = ScabModel(ID, bore=32, height=32, texture=TEXTURE_SIZE)
    m.bone("root")
    at = 1
    for n in range(SEGMENTS):
        z = (n - SEGMENTS // 2) * SEGMENT_PX
        half = 4 if 1 < n < SEGMENTS - 2 else 3
        seg = m.bone(f"seg_{n}", "root", (0, at, z))
        seg.box(-half, at, z - 3, half, at + 3, z + 3, "flesh")
        seg.box(-half - 1, at + 3, z - 4, half + 1, at + 5, z + 3, "shell")
        seg.box(-1, at + 5, z - 3, 1, at + 7, z, "shell")
        seg.box(-half - 0.5, at + 1, z - 1, half + 0.5, at + 2, z + 1, "cold")
        for side, name in ((-1, "r"), (1, "l")):
            rib = m.bone(f"rib_{name}{n}", seg.name, (side * half, at + 2, z), (0, 0, side * RIB_LAID))
            rib.box(side * half - 0.5, at - 5, z - 0.5, side * half + 0.5, at + 2, z + 0.5, "shell")
            hook = m.bone(f"hook_{name}{n}", rib.name, (side * half, at - 5, z), (0, 0, -side * 50))
            hook.box(side * half - 0.5, at - 9, z - 0.5, side * half + 0.5, at - 5, z + 0.5, "shell")
    end = (SEGMENTS // 2) * SEGMENT_PX + 3
    tail = m.bone("tail", "root", (0, at + 1, end), (-30, 0, 0))
    tail.box(-3, at, end, 3, at + 4, end + 4, "hot")
    tail.box(-2, at + 4, end, 2, at + 5, end + 3, "shell")
    return m


def _walking(turn):
    """What each bone adds to the model at rest at `turn` radians into a loop: its rotation and its shift."""
    moves = {}
    for n in range(SEGMENTS):
        phase = n * LAG - turn
        moves[f"seg_{n}"] = ((-24 * math.cos(phase), 8 * math.sin(n * 0.7 - turn), 0), (0, 3 + 4.5 * (1 + math.sin(phase)), 0))
        for side, name in ((-1, "r"), (1, "l")):
            # A rib reaches forward while its segment is up and pulls back while it is down.
            moves[f"rib_{name}{n}"] = ((-16 * math.sin(phase + side * 0.6), 0, side * (RIB_WALKING - RIB_LAID)), (0, 0, 0))
    moves["tail"] = ((50, 0, 0), moves[f"seg_{SEGMENTS - 1}"][1])
    return moves


def _lying(turn):
    """A wave that runs down it as it presses the crust in: a body at work, and no rail that was laid."""
    moves = {}
    for n in range(SEGMENTS):
        phase = n * PRESS_LAG - turn
        rise = PRESS_PX / 2 * (1 + math.sin(phase))
        slope = math.degrees(math.atan(PRESS_PX / 2 * PRESS_LAG * math.cos(phase) / SEGMENT_PX))
        moves[f"seg_{n}"] = ((-slope, 0, 0), (0, rise, 0))
    moves["tail"] = ((0, 0, 0), moves[f"seg_{SEGMENTS - 1}"][1])
    return moves


MOVES = {"animation.scab.walk": (WALK_SECONDS, _walking), "animation.scab.lay": (LAY_SECONDS, _lying)}


def animations():
    """Every animation: its length and its bones' channels, each a dict of second -> [x, y, z]."""
    made = {}
    for name, (length, moves) in MOVES.items():
        bones = {}
        for frame in range(FRAMES + 1):
            # The last frame is the first one's, to the digit, so the loop has no seam.
            for bone, (rotation, shift) in moves(2 * math.pi * (frame % FRAMES) / FRAMES).items():
                for channel, value in (("rotation", rotation), ("position", shift)):
                    keys = bones.setdefault(bone, {}).setdefault(channel, {})
                    keys[f"{length * frame / FRAMES:.3f}"] = [stable_floats.stable(v) for v in value]
        for channels in bones.values():
            for channel in [c for c, keys in channels.items() if not any(any(v) for v in keys.values())]:
                del channels[channel]
        made[name] = (length, bones)
    return made


def animation_json():
    blocks = []
    for name, (length, bones) in animations().items():
        lines = ",\n".join(f'\t\t\t\t"{bone}": {stable_floats.dumps(channels).strip()}' for bone, channels in bones.items())
        blocks.append(f'\t\t"{name}": {{\n\t\t\t"loop": true,\n\t\t\t"animation_length": {length},\n\t\t\t"bones": {{\n{lines}\n\t\t\t}}\n\t\t}}')
    return '{\n\t"format_version": "1.8.0",\n\t"animations": {\n' + ",\n".join(blocks) + "\n\t}\n}\n"


def posed(name, turn):
    """The model as an animation holds it at `turn` radians into its loop."""
    model = suture()
    shifts = {}
    for bone, (rotation, shift) in MOVES[name][1](turn).items():
        held = next(b for b in model.bones if b.name == bone)
        held.rotation = tuple(a + b for a, b in zip(held.rotation, rotation, strict=True))
        shifts[bone] = shift
    for bone in model.bones:
        up, at = 0, bone
        while at is not None:
            up += shifts.get(at.name, (0, 0, 0))[1]
            at = next((b for b in model.bones if b.name == at.parent), None)
        bone.pivot = (bone.pivot[0], bone.pivot[1] + up, bone.pivot[2])
        for cube in bone.cubes:
            cube.origin = (cube.origin[0], cube.origin[1] + up, cube.origin[2])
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


def paint(model):
    canvas, glow = pc.Canvas(TEXTURE_SIZE), pc.Canvas(TEXTURE_SIZE)
    for n, (_, cube) in enumerate(model.cubes()):
        for face in pc.faces_of(cube):
            MATERIALS[cube.material](canvas, glow, face, random.Random(f"suture:{n}:{face.kind}"))
    return canvas, glow


def check():
    for name in MOVES:
        for frame in range(FRAMES):
            lo, hi = limpet.extent(posed(name, 2 * math.pi * frame / FRAMES))
            if max(abs(v) for v in (*lo, *hi)) > CULL_REACH_PX:
                raise ValueError(f"the Scab leaves the box the renderer culls by in {name}")


def build():
    """The model and its files, keyed by path. Throws if a rule is broken."""
    model = suture()
    pc.pack(model)
    canvas, glow = paint(model)
    check()
    files = {
        MODEL_FILE: pc.geo_json(model).encode(),
        TEXTURE_FILE: canvas.png(),
        GLOWMASK_FILE: glow.png(),
        ANIMATION_FILE: animation_json().encode(),
    }
    files.update({path: crust(state, n) for (state, n), path in CRUST_FILES.items()})
    return model, files


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="fail if a written file differs from what this script makes")
    args = parser.parse_args(argv)
    model, files = build()
    print(f"{ID}: {len(model.bones)} bones, {len(model.cubes())} cubes")
    stale = []
    for path, data in files.items():
        if args.check:
            if pngio.stale(path, data):
                stale.append(path.relative_to(pc.ROOT))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    if stale:
        print("stale, run tools/py tools/scab.py: " + ", ".join(str(p) for p in stale), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
