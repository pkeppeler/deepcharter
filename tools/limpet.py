#!/usr/bin/env python3
"""Writes the limpet (#921): a stone-shelled thing of the Sleeper's, with its texture, its glowmask and its animations.

Usage:
  tools/py tools/limpet.py [--look NAME]   write the model, texture, glowmask and animations into src/main/resources
  tools/py tools/limpet.py --check         exit 1 if a written file differs from what this script makes

It has more than one look (LOOKS), and the game ships the one LOOK names. They share everything the code knows: the files, the animation names,
the bones `shell`, `foot` and `arm_<n>`, the foot at y 0 and the way out of the plate it sits on along +y. So another look is a change of LOOK
and a run of this script, and no code.

On the rock it is a lump of the layer's siltstone. Its flesh is pale and cold, with a rim that gives a little of the deep's own light when the
shell lifts: that rim is what a crew sees come at them. Model space is Bedrock's: pixels, y up.
"""
import argparse
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pngio  # noqa: E402
import pod_concepts as pc  # noqa: E402
import stable_floats  # noqa: E402

ROOT = pc.ROOT
ASSETS = pc.ASSETS
ID = "limpet"
LOOK = "cap"
MODEL_FILE = ASSETS / f"geckolib/models/creature/{ID}.geo.json"
TEXTURE_FILE = ASSETS / f"textures/entity/{ID}.png"
GLOWMASK_FILE = ASSETS / f"textures/entity/{ID}_glowmask.png"
ANIMATION_FILE = ASSETS / f"geckolib/animations/creature/{ID}.animation.json"
TEXTURE_SIZE = 128
# At rest: how far it stands off the plate it sits on and how wide it is, so that it reads as a thing on a hull and not a part of it.
MAX_HEIGHT_PX = 10
MAX_WIDTH_PX = 17
# The glow is a hint, not a lamp.
MIN_GLOW_LUMA = 40
MAX_GLOW_LUMA = 170
# The renderer culls by this box (client/creature/LimpetAssets): the whole model, in every pose, stays inside it.
CULL_REACH_PX = 16

STONE = ((44, 46, 46), (62, 65, 64), (84, 87, 84), (106, 109, 103), (132, 134, 125))
FLESH = ((70, 92, 92), (104, 130, 126), (142, 166, 158), (178, 198, 188), (208, 222, 212))
GLOW = (96, 176, 170)


def _shade(ramp, level):
    return ramp[max(0, min(len(ramp) - 1, level))]


def stone(canvas, face, rng):
    """Siltstone: growth lines round the shell, a lighter crown, pits and a few flecks."""
    for j in range(face.h):
        line = 0 if (j + face.y) % 2 else -1
        for i in range(face.w):
            level = 2 + (1 if face.kind == "top" else line) + rng.choice((-1, 0, 0, 0, 0, 1))
            if face.kind == "bottom":
                level = 0
            canvas.set(face.x + i, face.y + j, _shade(STONE, level))


def flesh(canvas, face, rng):
    for j in range(face.h):
        for i in range(face.w):
            canvas.set(face.x + i, face.y + j, _shade(FLESH, 2 + rng.choice((-1, 0, 0, 1))))


def foot_light(canvas, face, rng):
    """Only the edge of the sole: a pale ring round a dark mouth, which is what a crew sees come at them."""
    if face.kind != "bottom":
        return
    for j in range(face.h):
        for i in range(face.w):
            if min(i, j, face.w - 1 - i, face.h - 1 - j) == 0:
                heat = 0.6 + 0.4 * rng.random()
                canvas.set(face.x + i, face.y + j, tuple(round(c * heat) for c in GLOW))


def sole(canvas, face, rng):
    """The foot: pale flesh in rings, with a dark mouth in the middle of its underside."""
    flesh(canvas, face, rng)
    if face.kind != "bottom":
        return
    for j in range(face.h):
        for i in range(face.w):
            depth = min(i, j, face.w - 1 - i, face.h - 1 - j)
            level = 3 if depth == 0 else 1 if depth % 2 else 2
            if depth >= (min(face.w, face.h) - 1) // 2:
                level = 0
            canvas.set(face.x + i, face.y + j, _shade(FLESH, level) if level else (22, 30, 32))


def rim_light(canvas, face, rng):
    for j in range(face.h):
        for i in range(face.w):
            heat = 0.55 + 0.45 * rng.random()
            canvas.set(face.x + i, face.y + j, tuple(round(c * heat) for c in GLOW))


MATERIALS = {"stone": stone, "flesh": flesh, "sole": sole, "rim": flesh}
GLOWS = {"rim": rim_light, "sole": foot_light}


class LimpetBone(pc.Bone):
    def box(self, x0, y0, z0, x1, y1, z1, material, rotation=None):
        if material not in MATERIALS:
            raise ValueError(f"unknown material {material!r}")
        self.cubes.append(pc.Cube((x0, y0, z0), (x1 - x0, y1 - y0, z1 - z0), material, rotation))
        return self


class LimpetModel(pc.Model):
    def bone(self, name, parent=None, pivot=(0, 0, 0), rotation=(0, 0, 0)):
        if any(b.name == name for b in self.bones):
            raise ValueError(f"{self.name}: two bones named {name}")
        bone = LimpetBone(self, name, parent, pivot, rotation)
        self.bones.append(bone)
        return bone


def _arms(model, count, radius, make):
    """`count` arms round the foot, each a bone turned to its place whose own -z points out; `make` gives one its cubes."""
    for n in range(count):
        angle = 360 / count * n
        out = math.radians(angle)
        # The bone's pivot is where it joins; its cubes are laid along -z from there and the bone's turn sets them round.
        pivot = (stable_floats.stable(-math.sin(out) * radius), 1, stable_floats.stable(-math.cos(out) * radius))
        make(model.bone(f"arm_{n}", "foot", pivot, (0, stable_floats.stable(angle), 0)), pivot)


def cap():
    """A limpet as a tide pool has them: a low ridged cone with its crown off centre, and a fringe of short feelers folded under its rim."""
    model = LimpetModel(ID, bore=8, height=MAX_HEIGHT_PX, texture=TEXTURE_SIZE)
    model.bone("root")
    foot = model.bone("foot", "root")
    foot.box(-5, 0, -5, 5, 1, 5, "sole")
    foot.box(-4, 1, -4, 4, 3, 4, "flesh")
    shell = model.bone("shell", "root", (0, 1, 5))
    shell.box(-7, 1, -5, 7, 3, 5, "stone")
    # A hair off the slab it crosses: seen through a cab window, two faces in one plane flicker.
    shell.box(-5, 1.0625, -7, 5, 3.0625, 7, "stone")
    shell.box(-5, 3, -5, 5, 5, 5, "stone")
    shell.box(-4, 5, -3, 3, 7, 4, "stone")
    shell.box(-2, 7, 0, 1, 8, 3, "stone")
    for x, z in ((-7, -7), (5, -7), (-7, 5), (5, 5)):
        shell.box(x + (1 if x < 0 else -1), 1.125, z + (1 if z < 0 else -1), x + 2 + (1 if x < 0 else -1), 2.125, z + 2 + (1 if z < 0 else -1), "stone")

    def feeler(bone, at):
        x, y, z = at
        # Folded, it lies along the sole: a hair off its plane too.
        bone.box(x - 0.5, y - 0.96875, z - 4, x + 0.5, y + 0.03125, z, "rim")

    _arms(model, 8, 3, feeler)
    return model


def barnacle():
    """A barnacle grown too large: a tall crater of leaning plates with a dark mouth, from which pale combs reach."""
    model = LimpetModel(ID, bore=8, height=MAX_HEIGHT_PX, texture=TEXTURE_SIZE)
    model.bone("root")
    foot = model.bone("foot", "root")
    foot.box(-5, 0, -5, 5, 1, 5, "sole")
    foot.box(-3, 1, -3, 3, 6, 3, "rim")
    shell = model.bone("shell", "root", (0, 1, 5))
    for x0, z0, x1, z1, turn in (
        (-4, -7, 4, -5, (-16, 0, 0)),
        (-4, 5, 4, 7, (16, 0, 0)),
        (-7, -4, -5, 4, (0, 0, 16)),
        (5, -4, 7, 4, (0, 0, -16)),
    ):
        shell.box(x0, 0, z0, x1, 8, z1, "stone", turn)
    for x, z in ((-5, -5), (2, -5), (-5, 2), (2, 2)):
        shell.box(x, 0, z, x + 3, 7, z + 3, "stone", (0, 45, 0))

    def comb(bone, at):
        x, y, z = at
        bone.box(x - 0.5, y + 4, z - 1, x + 0.5, y + 8, z, "rim")

    _arms(model, 6, 1, comb)
    return model


def star():
    """Five stone arms round a low boss, clenched to the plate like a fist: it opens as it swims, and closes on what it finds."""
    model = LimpetModel(ID, bore=8, height=MAX_HEIGHT_PX, texture=TEXTURE_SIZE)
    model.bone("root")
    foot = model.bone("foot", "root")
    foot.box(-3, 0, -3, 3, 2, 3, "sole")
    shell = model.bone("shell", "root", (0, 1, 0))
    shell.box(-4, 2, -4, 4, 5, 4, "stone")
    shell.box(-2, 5, -2, 2, 7, 2, "stone")

    def arm(bone, at):
        x, y, z = at
        bone.box(x - 1.5, y + 1, z - 4, x + 1.5, y + 3, z, "stone")
        bone.box(x - 1, y - 1, z - 5, x + 1, y + 2, z - 3, "stone")
        bone.box(x - 0.5, y, z - 3, x + 0.5, y + 1, z, "flesh")

    _arms(model, 5, 2.5, arm)
    return model


LOOKS = {"cap": cap, "barnacle": barnacle, "star": star}


def extent(model):
    points = [p for bone, cube in model.cubes() for p in pc.corners(model, bone, cube)]
    return tuple(min(p[a] for p in points) for a in range(3)), tuple(max(p[a] for p in points) for a in range(3))


def check(model, glow):
    lo, hi = extent(model)
    if hi[1] - lo[1] > MAX_HEIGHT_PX:
        raise ValueError(f"the limpet stands {hi[1] - lo[1]:.1f} px off its plate, over {MAX_HEIGHT_PX}")
    if max(hi[0] - lo[0], hi[2] - lo[2]) > MAX_WIDTH_PX:
        raise ValueError(f"the limpet is {max(hi[0] - lo[0], hi[2] - lo[2]):.1f} px across, over {MAX_WIDTH_PX}")
    if lo[1] < -1:
        raise ValueError(f"the limpet reaches {-lo[1]:.1f} px into the plate it sits on")
    if max(abs(v) for v in (lo[0], hi[0], lo[2], hi[2], hi[1])) > CULL_REACH_PX:
        raise ValueError("the limpet leaves the box the renderer culls by")
    lit = [glow.get(x, y) for y in range(glow.size) for x in range(glow.size) if glow.get(x, y)[3]]
    if not lit:
        raise ValueError("the glowmask has no lit texel: nothing shows as it comes")
    for texel in lit:
        if not MIN_GLOW_LUMA <= pc.luma(texel) <= MAX_GLOW_LUMA:
            raise ValueError(f"a glowmask texel {tuple(texel[:3])} has luma {pc.luma(texel):.0f}, not {MIN_GLOW_LUMA} to {MAX_GLOW_LUMA}")


def paint(model):
    canvas = pc.Canvas(model.texture)
    glow = pc.Canvas(model.texture)
    for n, (bone, cube) in enumerate(model.cubes()):
        for face in pc.faces_of(cube):
            MATERIALS[cube.material](canvas, face, random.Random(f"{model.name}:{bone.name}:{n}:{face.kind}"))
            if cube.material in GLOWS:
                GLOWS[cube.material](glow, face, random.Random(f"glow:{model.name}:{n}:{face.kind}"))
    return canvas, glow


# How far, in degrees, an arm of each look stands up from its rest as the shell opens.
OPEN = {"cap": 25, "barnacle": -35, "star": 55}
# How many times its length at rest an arm stretches to then: feelers folded under a rim have to reach past it.
STRETCH = {"cap": 2.2, "barnacle": 1.6, "star": 1.0}


def animations(model, look):
    """Every animation: its length and its bones' channels, each a dict of second -> [x, y, z]. A bone's x turn lifts an arm's far end."""
    arms = [b.name for b in model.bones if b.name.startswith("arm_")]
    wide = OPEN[look]

    def scale(share):
        long = stable_floats.stable(1 + (STRETCH[look] - 1) * share)
        # A barnacle's combs stand up out of its mouth; the others' arms lie out along their own -z.
        return [1, long, 1] if look == "barnacle" else [1, 1, long]

    def held(share):
        return {
            arm: {
                "rotation": {"0.00": [wide * share, 0, 0], "1.00": [wide * share, 0, 0]},
                "scale": {"0.00": scale(share), "1.00": scale(share)},
            }
            for arm in arms
        }

    waving = {
        arm: {
            "rotation": {
                f"{t:.2f}": [stable_floats.stable(wide + 14 * math.sin(2 * math.pi * (t / 1.2 + n / len(arms)))), 0, 0]
                for t in (0.0, 0.3, 0.6, 0.9, 1.2)
            },
            "scale": {"0.00": scale(1), "1.20": scale(1)},
        }
        for n, arm in enumerate(arms)
    }
    return {
        # Shut on the rock or sinking.
        "animation.limpet.shut": (1.0, held(0)),
        # Stirring on the rock: the shell grinds a little one way and the other, and lifts.
        "animation.limpet.stir": (
            1.0,
            {
                "shell": {
                    "rotation": {"0.00": [0, -4, 0], "0.25": [-6, 3, 0], "0.50": [-2, 5, 0], "0.75": [-8, -2, 0], "1.00": [0, -4, 0]}
                },
                **held(0.4),
            },
        ),
        # Swimming: open, its arms working.
        "animation.limpet.swim": (
            1.2,
            {"shell": {"rotation": {"0.00": [-10, 0, 0], "0.60": [-16, 0, 0], "1.20": [-10, 0, 0]}}, **waving},
        ),
        # Sealed: shut on the plate, and every so often it turns against the seal.
        "animation.limpet.seal": (
            2.0,
            {
                "shell": {
                    "rotation": {"0.00": [0, 0, 0], "1.20": [0, 0, 0], "1.45": [0, 9, 0], "1.70": [0, -7, 0], "2.00": [0, 0, 0]}
                },
                **held(0),
            },
        ),
    }


def vector_text(values):
    return "[" + ", ".join(pc.number(v) for v in values) + "]"


def animation_json(model, look):
    blocks = []
    for name, (length, bones) in animations(model, look).items():
        bone_lines = []
        for bone, channels in bones.items():
            parts = []
            for channel, keys in channels.items():
                frames = ", ".join(f'"{t}": {vector_text(v)}' for t, v in keys.items())
                parts.append(f'"{channel}": {{{frames}}}')
            bone_lines.append(f'\t\t\t\t"{bone}": {{{", ".join(parts)}}}')
        blocks.append(
            f'\t\t"{name}": {{\n\t\t\t"loop": true,\n\t\t\t"animation_length": {pc.number(length)},\n\t\t\t"bones": {{\n'
            + ",\n".join(bone_lines)
            + "\n\t\t\t}\n\t\t}"
        )
    return '{\n\t"format_version": "1.8.0",\n\t"animations": {\n' + ",\n".join(blocks) + "\n\t}\n}\n"


def build(look=LOOK):
    """The model and the files of the limpet in `look`, keyed by path. Throws if a rule is broken."""
    model = LOOKS[look]()
    pc.pack(model)
    canvas, glow = paint(model)
    check(model, glow)
    files = {
        MODEL_FILE: pc.geo_json(model).encode(),
        TEXTURE_FILE: canvas.png(),
        GLOWMASK_FILE: glow.png(),
        ANIMATION_FILE: animation_json(model, look).encode(),
    }
    return model, files


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="fail if a written file differs from what this script makes")
    parser.add_argument("--look", choices=sorted(LOOKS), default=LOOK, help="the look to write, to try one that is not shipped")
    args = parser.parse_args(argv)
    model, files = build(args.look)
    lo, hi = extent(model)
    print(f"{ID} ({args.look}): {len(model.bones)} bones, {len(model.cubes())} cubes, {hi[1] - lo[1]:.1f} px tall, {hi[0] - lo[0]:.1f} px wide")
    stale = []
    for path, data in files.items():
        if args.check:
            if pngio.stale(path, data):
                stale.append(path.relative_to(ROOT))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    if stale:
        print("stale, run tools/py tools/limpet.py: " + ", ".join(str(p) for p in stale), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
