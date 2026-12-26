#!/usr/bin/env python3
"""Writes the drowned pods of Convoy Nine (#2550) as block models: the Prospector of tools/pod_concepts.py, worn by still water, every
lamp lit, with its two crew at rest in their seats.

Usage:
  tools/py tools/convoy_models.py           write models/block/drowned_pod_{hull,shell}.json and textures/convoy/drowned_pod.png, which
                                            minecraft/atlases/blocks.json puts on the block atlas
  tools/py tools/convoy_models.py --check   exit 1 when a committed file differs from what this file makes

The pod is a cube of three blocks a side (DrownedPodBlock). A block model reaches one block past its own each way, so the whole pod hangs on
the middle block and the other cells draw nothing. It has no drill: the Hauler at the head bored for all of them, and they were coupled up
behind it. It faces -z, which is north, and the blockstate file turns it. The crew are drawn plainly and kindly: eyes closed, heads leaned a
little together, hands in their laps. Standard library only.
"""
import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pngio  # noqa: E402
import pod_concepts as pc  # noqa: E402
from stable_floats import stable  # noqa: E402

ASSETS = pc.ASSETS
MODELS = ASSETS / "models/block"
TEXTURE = ASSETS / "textures/convoy/drowned_pod.png"
SPRITE = "deepcharter:convoy/drowned_pod"
# The lowest and highest coordinate a block model's box may have.
REACH = (-16, 32)

SKIN = (150, 158, 142)
LID = (104, 112, 102)
MOUTH = (122, 116, 106)
HAIR = (52, 48, 42)
COAT = (74, 72, 58)
COAT_DARK = (58, 58, 48)


def face_paint(canvas, _glow, face, rng):
    """A face at rest: closed eyes, the corners of the mouth turned up a little. The other sides of the head are hair over skin."""
    for j in range(face.h):
        for i in range(face.w):
            rgb = SKIN if face.kind != "top" and j >= 2 else HAIR
            if face.kind == "back" and j < 5:
                rgb = HAIR
            canvas.set(face.x + i, face.y + j, pc.mix(rgb, pc.DROWNED, 0.12 * rng.random()))
    if face.kind == "front":
        for i in (1, 2, 4, 5):
            canvas.set(face.x + i, face.y + 3, LID)
        for i, j in ((2, 5), (3, 6), (4, 5)):
            canvas.set(face.x + i, face.y + j, MOUTH)


def coat(canvas, _glow, face, rng):
    for j in range(face.h):
        for i in range(face.w):
            canvas.set(face.x + i, face.y + j, COAT_DARK if rng.random() < 0.25 else COAT)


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


def paint(model):
    pc.pack(model)
    worn, glow = pc.paint_model(model, "drowned")
    lit = pc.wreck_glow(model, glow, "drowned")
    for _, cube in model.cubes():
        for face in pc.faces_of(cube):
            for j in range(face.h):
                for i in range(face.w):
                    r, g, b, a = lit.get(face.x + i, face.y + j)
                    if a:
                        worn.set(face.x + i, face.y + j, (r, g, b))
    return worn


# Which side of a block each face of a cube is, and whether its texture is laid from the far corner: a block model lays the top and the
# bottom from the north-west and the south-west, and a pod's texture from the corners opposite.
SIDES = {"front": ("north", False), "back": ("south", False), "right": ("east", False), "left": ("west", False),
         "top": ("up", True), "bottom": ("down", True)}


def number(value):
    value = round(stable(value), 4)
    return int(value) if value == int(value) else value


def element(cube, shift, size):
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
    if cube.material == "lens":
        made["light_emission"] = 15
        made["shade"] = False
    unit = 16 / size
    faces = {}
    for face in pc.faces_of(cube):
        side, far = SIDES[face.kind]
        uv = [face.x, face.y, face.x + face.w, face.y + face.h]
        faces[side] = {"uv": [number(c * unit) for c in (uv[2:] + uv[:2] if far else uv)], "texture": "#pod"}
    made["faces"] = faces
    return made


def model_file(elements):
    head = {"ambientocclusion": False, "textures": {"pod": SPRITE, "particle": "deepcharter:block/siltstone_0"}}
    lines = ["{"]
    lines += [f'\t"{key}": {json.dumps(value)},' for key, value in head.items()]
    lines += ['\t"elements": [', ",\n".join("\t\t" + json.dumps(e) for e in elements), "\t]", "}", ""]
    return "\n".join(lines)


def files():
    model = drowned()
    texture = paint(model)
    # The middle cell's floor is the pod's 16.
    hull = [element(cube, (8, -16, 8), model.texture) for _, cube in model.cubes()]
    shell = {"textures": {"particle": "deepcharter:block/siltstone_0"}}
    return {
        MODELS / "drowned_pod_hull.json": model_file(hull).encode(),
        MODELS / "drowned_pod_shell.json": (json.dumps(shell, indent="\t") + "\n").encode(),
        TEXTURE: texture.png(),
    }


pc.MATERIALS.update(CREW)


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
