"""What the scripts of the Company's machines share (tools/recovery_unit.py, tools/warden.py; #930): their materials, and
how a model with its animations becomes the files the game reads."""
import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pngio  # noqa: E402
import pod_concepts as pc  # noqa: E402
import stable_floats  # noqa: E402

TEXTURE_SIZE = 128
AMBER = ((255, 196, 92), (244, 158, 52), (196, 104, 26))
# The same glass while the machine holds or refuses somebody.
RED = ((255, 92, 64), (232, 40, 24), (170, 18, 12))


def amber(canvas, glow, face, _rng):
    """A work lamp's glass, lit from inside."""
    for j in range(face.h):
        for i in range(face.w):
            edge = face.w > 2 and face.h > 2 and (i in (0, face.w - 1) or j in (0, face.h - 1))
            colour = AMBER[2 if edge else 0 if (i + j) % 3 == 0 else 1]
            canvas.set(face.x + i, face.y + j, colour)
            glow.set(face.x + i, face.y + j, colour)


pc.MATERIALS["amber"] = amber


def new(name, half, height):
    """An empty model with a body at the floor, which the rest hangs from."""
    model = pc.Model(name, bore=half, height=height, texture=TEXTURE_SIZE)
    model.bone("body")
    return model


def bounds(model):
    """The least and the most of the model along each axis, at rest."""
    points = [point for bone, cube in model.cubes() for point in pc.corners(model, bone, cube)]
    return [(min(axis), max(axis)) for axis in zip(*points)]


def paint(model):
    """Lays the cubes out on the texture and gives that texture and its glowmask."""
    pc.pack(model)
    return pc.paint_model(model)


def keys(length, *values):
    """Keys spread evenly over `length` seconds; one value alone is held."""
    values = values if len(values) > 1 else values * 2
    return {
        f"{length * n / (len(values) - 1):.2f}": [stable_floats.stable(v) for v in value] for n, value in enumerate(values)
    }


def _animation_json(animations):
    blocks = []
    for name, (length, bones) in animations.items():
        lines = []
        for bone, channels in bones.items():
            parts = [
                f'"{channel}": {{' + ", ".join(f'"{at}": {pc.vector(value)}' for at, value in frames.items()) + "}"
                for channel, frames in channels.items()
            ]
            lines.append(f"\t\t\t\t{json.dumps(bone)}: {{{', '.join(parts)}}}")
        blocks.append(
            f'\t\t"{name}": {{\n\t\t\t"loop": true,\n\t\t\t"animation_length": {pc.number(length)},\n\t\t\t"bones": {{\n'
            + ",\n".join(lines)
            + "\n\t\t\t}\n\t\t}"
        )
    return '{\n\t"format_version": "1.8.0",\n\t"animations": {\n' + ",\n".join(blocks) + "\n\t}\n}\n"


def alert(glow):
    """The glowmask with every amber lamp red."""
    red = pc.Canvas(glow.size)
    for y in range(glow.size):
        for x in range(glow.size):
            texel = glow.get(x, y)
            if texel[3]:
                red.set(x, y, RED[AMBER.index(tuple(texel[:3]))])
    return red


def files(model, animations):
    """The files of a machine by path. Throws if an animation turns a bone the model lacks or nothing on it is lit."""
    names = {bone.name for bone in model.bones}
    for name, (_, bones) in animations.items():
        if not names >= set(bones):
            raise ValueError(f"{name} turns {sorted(set(bones) - names)}, which {model.name} lacks")
    base, glow = paint(model)
    if not any(glow.pixels):
        raise ValueError(f"no lamp of {model.name} is lit")
    return {
        pc.ASSETS / f"geckolib/models/creature/{model.name}.geo.json": pc.geo_json(model).encode(),
        pc.ASSETS / f"textures/entity/{model.name}.png": base.png(),
        pc.ASSETS / f"textures/entity/{model.name}_glowmask.png": glow.png(),
        pc.ASSETS / f"textures/entity/{model.name}_alert_glowmask.png": alert(glow).png(),
        pc.ASSETS / f"geckolib/animations/creature/{model.name}.animation.json": _animation_json(animations).encode(),
    }


def run(script, about, build, argv):
    """The command line of a machine's script: writes its files, or with --check says which are stale."""
    parser = argparse.ArgumentParser(description=about)
    parser.add_argument("--check", action="store_true", help="fail if a written file differs from what this script makes")
    args = parser.parse_args(argv)
    stale = []
    for path, data in build().items():
        if args.check:
            if pngio.stale(path, data):
                stale.append(str(path.relative_to(pc.ROOT)))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    if stale:
        print(f"stale, run tools/py {script}: " + ", ".join(stale), file=sys.stderr)
        return 1
    return 0
