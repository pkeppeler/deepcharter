#!/usr/bin/env python3
"""Writes the drowned pods of Convoy Nine (#2550) as block models: the Prospector of tools/pod_concepts.py, worn by still water, every
lamp lit, with its two crew at rest in their seats. And MOLE-0117 (#2760): the Mole, worn by the same water, with one lamp left burning and nobody in it.

Usage:
  tools/py tools/convoy_models.py           write models/block/drowned_pod_{hull,shell}.json and textures/convoy/drowned_pod.png, which
                                            minecraft/atlases/blocks.json puts on the block atlas, and the same of mole_0117
  tools/py tools/convoy_models.py --check   exit 1 when a committed file differs from what this file makes

The pod is a cube of three blocks a side (DrownedPodBlock). A block model reaches one block past its own each way, so the whole pod hangs on
the middle block and the other cells draw nothing. It has no drill: the Hauler at the head bored for all of them, and they were coupled up
behind it. It faces -z, which is north, and the blockstate file turns it. The crew are drawn plainly and kindly: eyes closed, heads leaned a
little together, hands in their laps. Standard library only.
"""
import argparse
import json
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pngio  # noqa: E402
import pod_concepts as pc  # noqa: E402
from stable_floats import stable  # noqa: E402

ASSETS = pc.ASSETS
MODELS = ASSETS / "models/block"
TEXTURES = ASSETS / "textures/convoy"
# The lowest and highest coordinate a block model's box may have.
REACH = (-16, 32)

SKIN = (214, 172, 142)
CHEEK = (204, 150, 122)
LID = (84, 56, 46)
MOUTH = (158, 100, 84)
HAIR = ((44, 30, 24), (72, 46, 30))
COAT = ((58, 74, 92), (112, 66, 44))
COLLAR = (206, 196, 168)
# The light of the lamp Hal left on his pod, as MoleLamp draws it from afar (theme/mole_lamp.json).
OIL = (255, 170, 72)
WICK = (255, 240, 192)
OIL_GLASS = "oil_glass"
# The cab's own lamp still burns, so the two in it are a little lighter than the water round the pod.
CAB_LIGHT = {"crew_face": 8, "crew_coat": 5}


def face_paint(canvas, face, rng, who):
    """A face at rest: closed eyes under the hair, the corners of the mouth turned up a little. The rest of the head is hair."""
    for j in range(face.h):
        for i in range(face.w):
            fringe = j < 2 or (j == 2 and i in (0, face.w - 1))
            skin = face.kind == "bottom" or (face.kind == "front" and not fringe) or (face.kind in ("left", "right") and j >= 4)
            canvas.set(face.x + i, face.y + j, pc.mix(SKIN if skin else HAIR[who], (0, 0, 0), 0.06 * rng.random()))
    if face.kind == "front":
        for i in (1, 2, 4, 5):
            canvas.set(face.x + i, face.y + 3, LID)
        for i in (1, 5):
            canvas.set(face.x + i, face.y + 4, CHEEK)
        for i in (2, 3, 4):
            canvas.set(face.x + i, face.y + 5, MOUTH)


def coat(canvas, face, rng, who):
    """A miner's coat, buttoned, with a pale collar at the neck: a seam down the front tells the body from the seat."""
    for j in range(face.h):
        for i in range(face.w):
            rgb = pc.mix(COAT[who], (0, 0, 0), 0.25 if rng.random() < 0.2 else 0)
            if face.kind == "front" and face.h > 8:
                if j == 0 or (j == 1 and 2 <= i <= 5):
                    rgb = COLLAR
                elif i == face.w // 2:
                    rgb = pc.mix(COAT[who], (0, 0, 0), 0.45)
            canvas.set(face.x + i, face.y + j, rgb)


CREW = {"crew_face": face_paint, "crew_coat": coat}


def crew(model):
    """Two miners in the Prospector's seats, each leaning toward the other."""
    for n, (x, z) in enumerate(pc.PROSPECTOR_SEATS):
        bone = model.bone(f"crew_{n}", "body")
        lean = 7 if x > 0 else -7
        bone.centred(x, 19.5, z, 8, 11, 4, "crew_coat", (0, 0, -lean))
        bone.centred(x, 16, z - 4, 9, 3, 5, "crew_coat")
        bone.centred(x - lean / 5, 28, z - 0.5, 7, 7, 7, "crew_face", (0, 0, -2 * lean))


def drowned():
    """The Prospector with its crew, a coupling where its drill was, and its rotor's blades dropped off."""
    model = pc.prospector()
    for bone in model.bones:
        if bone.name == "drill_mount" or pc.is_cutter(model, bone) or bone.name.startswith("blade_"):
            bone.cubes = []
    coupling = model.bone("coupling", "body")
    coupling.box(-1, 9, -16, 1, 11, -4, "frame")
    coupling.box(-3, 8, -18, 3, 12, -16, "brass")
    crew(model)
    return model


def mole_0117():
    """Hal's Mole with one cutter on its yoke, as a Mole has in play. Its cab is empty."""
    model = pc.mole()
    for bone in model.bones:
        if pc.is_cutter(model, bone) and not bone.name.endswith("_stacked"):
            bone.cubes = []
    # Hal's own lamp on the masthead, over the rotor, so that no side of the Mole hides it. Its glass is Mole0117Block.LAMP.
    lamp = model.bone("hals_lamp", "body")
    lamp.box(-2.5, 42, 2.5, 2.5, 43, 7.5, "brass")
    lamp.box(-2, 43, 3, 2, 47, 7, OIL_GLASS)
    lamp.box(-2.5, 47, 2.5, 2.5, 48, 7.5, "brass")
    return model


def oil_glass(canvas, face):
    """The glass of a lamp that burns oil: near white at the wick, amber to its edge, dark at the frame."""
    for j in range(face.h):
        for i in range(face.w):
            out = math.hypot(i - (face.w - 1) / 2, j - (face.h - 1) / 2) / (face.w / 2)
            canvas.set(face.x + i, face.y + j, pc.mix(WICK, OIL, min(1, stable(out) * 0.8)))


def paint(model, lamps):
    """The pod's texture, worn by still water. lamps is a kind of pod_concepts.wreck_glow: which of the pod's own burn."""
    pc.pack(model)
    worn, glow = pc.paint_model(model, "drowned")
    lit = pc.wreck_glow(model, glow, lamps)
    for _, cube in model.cubes():
        for face in pc.faces_of(cube):
            for j in range(face.h):
                for i in range(face.w):
                    r, g, b, a = lit.get(face.x + i, face.y + j)
                    if a:
                        worn.set(face.x + i, face.y + j, (r, g, b))
    for bone, cube in model.cubes():
        if cube.material in CREW:
            for face in pc.faces_of(cube):
                CREW[cube.material](worn, face, random.Random(f"{bone.name} {cube.material} {face.kind}"), int(bone.name[-1]))
        if cube.material == OIL_GLASS:
            for face in pc.faces_of(cube):
                oil_glass(worn, face)
    return worn


# Which side of a block each face of a cube is, and whether its texture is laid from the far corner: a block model lays the top and the
# bottom from the north-west and the south-west, and a pod's texture from the corners opposite.
SIDES = {"front": ("north", False), "back": ("south", False), "right": ("east", False), "left": ("west", False),
         "top": ("up", True), "bottom": ("down", True)}


def number(value):
    value = round(stable(value), 4)
    return int(value) if value == int(value) else value


def element(cube, shift, size, lit):
    """One box of a block model. shift moves the pod's space, whose middle is x = z = 0 on the ground, into the block's."""
    lo = [number(o + d) for o, d in zip(cube.origin, shift)]
    hi = [number(o + s + d) for o, s, d in zip(cube.origin, cube.size, shift)]
    if min(lo) < REACH[0] or max(hi) > REACH[1]:
        raise SystemExit(f"a {cube.material} box at {lo}..{hi} is past a block model's reach")
    made = {"from": lo, "to": hi}
    if cube.rotation:
        turned = [(axis, angle) for axis, angle in zip("xyz", cube.rotation) if angle]
        if len(turned) > 1:
            raise SystemExit(f"a {cube.material} box turns about more than one axis: {cube.rotation}")
        if turned:
            axis, angle = turned[0]
            # Bedrock's angles about x and z run the other way round (pod_concepts.rotate).
            angle = angle if axis == "y" else -angle
            made["rotation"] = {"origin": [number(p + d) for p, d in zip(cube.pivot, shift)], "axis": axis, "angle": number((angle + 180) % 360 - 180)}
    if lit:
        made["light_emission"] = 15
        made["shade"] = False
    if cube.material in CAB_LIGHT:
        made["light_emission"] = CAB_LIGHT[cube.material]
    unit = 16 / size
    faces = {}
    for face in pc.faces_of(cube):
        side, far = SIDES[face.kind]
        uv = [face.x, face.y, face.x + face.w, face.y + face.h]
        faces[side] = {"uv": [number(c * unit) for c in (uv[2:] + uv[:2] if far else uv)], "texture": "#pod"}
    made["faces"] = faces
    return made


def model_file(elements, sprite):
    head = {"ambientocclusion": False, "textures": {"pod": sprite, "particle": "deepcharter:block/siltstone_0"}}
    lines = ["{"]
    lines += [f'\t"{key}": {json.dumps(value)},' for key, value in head.items()]
    lines += ['\t"elements": [', ",\n".join("\t\t" + json.dumps(e) for e in elements), "\t]", "}", ""]
    return "\n".join(lines)


def pod_files(name, model, lamps, shift):
    texture = paint(model, lamps)
    burning = (OIL_GLASS, "lens") if lamps == "drowned" else (OIL_GLASS,)
    hull = [element(cube, shift, model.texture, cube.material in burning) for _, cube in model.cubes()]
    shell = {"textures": {"particle": "deepcharter:block/siltstone_0"}}
    return {
        MODELS / f"{name}_hull.json": model_file(hull, f"deepcharter:convoy/{name}").encode(),
        MODELS / f"{name}_shell.json": (json.dumps(shell, indent="\t") + "\n").encode(),
        TEXTURES / f"{name}.png": texture.png(),
    }


def files():
    # The middle cell's floor is the pod's 16. A Mole is two cells wide, so its middle is the drawing cell's south-east edge.
    return (pod_files("drowned_pod", drowned(), "drowned", (8, -16, 8))
            | pod_files("mole_0117", mole_0117(), "derelict", (16, -16, 16)))


def under_the_wear(_canvas, _glow, _face, _rng):
    """The crew are painted last (paint), over what still water did to the pod."""


pc.MATERIALS.update({name: under_the_wear for name in (*CREW, OIL_GLASS)})


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="fail if a committed file differs from what this script makes")
    args = parser.parse_args(argv)
    stale = []
    for path, data in files().items():
        if not args.check:
            path.write_bytes(data)
        elif pngio.stale(path, data):
            stale.append(path.name)
    if stale:
        print("stale, run tools/py tools/convoy_models.py: " + ", ".join(stale), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
