#!/usr/bin/env python3
"""Writes the Listener (#928): a blind crystal thing of the Lattice, with its texture, its glowmask and its animations.

Usage:
  tools/py tools/listener.py                 write the model, texture, glowmask and animations into src/main/resources
  tools/py tools/listener.py --check         exit 1 if a written file differs from what this script makes
  tools/py tools/listener.py --look <name>   the same for another of the looks the user chose among

The code knows the files, the animation names and that the feet are at y 0. Standing, it is one more cluster of the Geode Fields' crystal
grown out of a lump of nerve-veined rock. Waking, it lifts off the ground: what looked like points of the cluster are its legs and its two
arms. It has no face. Threads of the layer's nerve show in the rock and give a little of the deep's own light while it is awake.
Model space is Bedrock's: pixels, y up, front at -z.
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

ROOT = pc.ROOT
ASSETS = pc.ASSETS
ID = "listener"
MODEL_FILE = ASSETS / f"geckolib/models/creature/{ID}.geo.json"
TEXTURE_FILE = ASSETS / f"textures/entity/{ID}.png"
GLOWMASK_FILE = ASSETS / f"textures/entity/{ID}_glowmask.png"
ANIMATION_FILE = ASSETS / f"geckolib/animations/creature/{ID}.animation.json"
TEXTURE_SIZE = 128
# Standing, it is no taller than its box and a little wider, as a cluster is.
MAX_HEIGHT_PX = 33
MAX_WIDTH_PX = 26
# The renderer culls by this box (client/creature/ListenerAssets): the whole model stays inside it at rest, and its arms in every pose.
CULL_REACH_PX = 48
MIN_GLOW_LUMA = 40
MAX_GLOW_LUMA = 200

# The Geode Fields' crystal and rock, and the light of the threads in the Switchboard.
CRYSTAL = ((88, 91, 110), (132, 136, 156), (174, 178, 196), (208, 211, 226), (240, 242, 250))
ROCK = ((30, 29, 36), (44, 43, 52), (58, 57, 67), (74, 73, 84), (92, 91, 104))
VEIN = (196, 200, 220)
GLOW = (120, 176, 214)


def _shade(ramp, level):
    return ramp[max(0, min(len(ramp) - 1, level))]


def crystal(canvas, face, rng):
    """A facet: one lit edge, one dark, a slant of light across it, and paler toward the point."""
    if not face.side:
        for j in range(face.h):
            for i in range(face.w):
                canvas.set(face.x + i, face.y + j, _shade(CRYSTAL, 3 if (i + j) % 3 == 0 else 2))
        return
    base = {"front": 3, "right": 2, "back": 2, "left": 1}[face.kind]
    slant = rng.randrange(7)
    for j in range(face.h):
        for i in range(face.w):
            level = base
            if i == 0 and face.w > 1:
                level += 1
            elif i == face.w - 1 and face.w > 2:
                level -= 1
            if (i + j + slant) % 9 == 0:
                level += 1
            canvas.set(face.x + i, face.y + j, _shade(CRYSTAL, level))


def _vein(face, seed):
    """The cells of a face that a thread of nerve crosses: one crooked line from top to bottom."""
    rng = random.Random(f"vein:{seed}:{face.kind}")
    at = rng.randrange(max(1, face.w))
    cells = set()
    for j in range(face.h):
        cells.add((at, j))
        if rng.random() < 0.45:
            at = max(0, min(face.w - 1, at + rng.choice((-1, 1))))
            cells.add((at, j))
    return cells


def rock(canvas, face, rng):
    for j in range(face.h):
        for i in range(face.w):
            canvas.set(face.x + i, face.y + j, _shade(ROCK, 2 + rng.choice((-1, 0, 0, 0, 1)) - (1 if face.kind == "bottom" else 0)))


def _nerve(canvas, face, rng, seed):
    rock(canvas, face, rng)
    if face.side:
        for i, j in _vein(face, seed):
            canvas.set(face.x + i, face.y + j, VEIN)


def _nerve_light(glow, face, rng, seed):
    if face.side:
        for i, j in _vein(face, seed):
            heat = 0.7 + 0.3 * rng.random()
            glow.set(face.x + i, face.y + j, tuple(round(c * heat) for c in GLOW))


def _thread(canvas, face, _rng, _seed):
    for j in range(face.h):
        for i in range(face.w):
            canvas.set(face.x + i, face.y + j, VEIN)


def _thread_light(glow, face, rng, _seed):
    for j in range(face.h):
        for i in range(face.w):
            heat = 0.6 + 0.4 * rng.random()
            glow.set(face.x + i, face.y + j, tuple(round(c * heat) for c in GLOW))


MATERIALS = {
    "crystal": lambda canvas, face, rng, _seed: crystal(canvas, face, rng),
    "rock": lambda canvas, face, rng, _seed: rock(canvas, face, rng),
    "nerve": _nerve,
    "thread": _thread,
}
GLOWS = {"nerve": _nerve_light, "thread": _thread_light}


class ListenerBone(pc.Bone):
    def box(self, x0, y0, z0, x1, y1, z1, material, rotation=None):
        if material not in MATERIALS:
            raise ValueError(f"unknown material {material!r}")
        self.cubes.append(pc.Cube((x0, y0, z0), (x1 - x0, y1 - y0, z1 - z0), material, rotation))
        return self


class ListenerModel(pc.Model):
    def bone(self, name, parent=None, pivot=(0, 0, 0), rotation=(0, 0, 0)):
        if any(b.name == name for b in self.bones):
            raise ValueError(f"{self.name}: two bones named {name}")
        bone = ListenerBone(self, name, parent, pivot, rotation)
        self.bones.append(bone)
        return bone


def blade(model, name, parent, pivot, rotation, length, width, material="crystal"):
    """A point of crystal, `length` along its bone's +y from `pivot`, that comes to a tip by steps of a pixel."""
    bone = model.bone(name, parent, pivot, rotation)
    x, y, z = pivot
    steps = [(length * 5 // 10, width)]
    for wide in range(width - 1, 0, -1):
        left = length - sum(rows for rows, _ in steps)
        steps.append((max(1, left // wide), wide))
    at = y - 1
    for rows, wide in steps:
        bone.box(x - wide / 2, at, z - wide / 2, x + wide / 2, at + rows, z + wide / 2, material)
        at += rows
    return bone


def cluster():
    """One more cluster of points on a lump of rock: the outer points are its legs, the two tallest its arms."""
    model = ListenerModel(ID, bore=16, height=MAX_HEIGHT_PX, texture=TEXTURE_SIZE)
    model.bone("root")
    body = model.bone("body", "root", (0, 8, 0))
    body.box(-4, 3, -4, 4, 10, 4, "nerve")
    body.box(-3, 1, -5, 3, 8, 5, "nerve")
    body.box(-5, 4, -3, 5, 8, 3, "rock")
    body.box(-3, 10, -3, 3, 13, 3, "nerve")
    for n, (x, z, tilt_x, tilt_z, length, width) in enumerate(
        ((0, 1, -4, 3, 15, 5), (-3, -2, 18, -20, 11, 3), (3, -2, 14, 24, 9, 3), (-2, 3, -26, -14, 10, 3), (2, 3, -22, 18, 12, 4))
    ):
        blade(model, f"crown_{n}", "body", (x, 11, z), (tilt_x, 0, tilt_z), length, width)
    for side, sign in (("l", 1), ("r", -1)):
        # Folded, an arm stands up beside the crown as one more point of it.
        upper = blade(model, f"arm_{side}", "body", (sign * 5, 9, -1), (4, 0, sign * 10), 12, 3)
        upper.box(sign * 5 - 1, 19, -2, sign * 5 + 1, 21, 0, "nerve")
        blade(model, f"claw_{side}", f"arm_{side}", (sign * 5, 20, -1), (0, 0, 0), 13, 3)
    for n, (x, z) in enumerate(((5, -5), (-5, -5), (-5, 5), (5, 5))):
        yaw = math.degrees(math.atan2(-x, -z))
        leg = model.bone(f"leg_{n}", "root", (x * 0.6, 6, z * 0.6), (0, stable_floats.stable(yaw), 0))
        px, pz = x * 0.6, z * 0.6
        # Out along its own -z and down to the ground.
        leg.box(px - 1.5, 4, pz - 6, px + 1.5, 7, pz, "crystal", (-16, 0, 0))
        leg.box(px - 1, 0, pz - 8, px + 1, 6, pz - 6, "crystal", (10, 0, 0))
    return model


def fork():
    """A tuning fork as tall as a person: two prongs on one stem, with threads of glass strung between them."""
    model = ListenerModel(ID, bore=16, height=MAX_HEIGHT_PX, texture=TEXTURE_SIZE)
    model.bone("root")
    body = model.bone("body", "root", (0, 8, 0))
    body.box(-3, 3, -3, 3, 9, 3, "nerve")
    body.box(-2, 9, -2, 2, 14, 2, "crystal")
    body.box(-5, 13, -2, 5, 16, 2, "crystal")
    for n, y in enumerate((17, 20, 23)):
        body.box(-3, y, -0.5, 3, y + 1, 0.5, "thread")
    for side, sign in (("l", 1), ("r", -1)):
        blade(model, f"arm_{side}", "body", (sign * 4, 15, 0), (0, 0, sign * 2), 9, 3)
        blade(model, f"claw_{side}", f"arm_{side}", (sign * 4, 23, 0), (0, 0, 0), 10, 3)
    for n, (x, z) in enumerate(((5, -5), (-5, -5), (-5, 5), (5, 5))):
        yaw = math.degrees(math.atan2(-x, -z))
        px, pz = x * 0.5, z * 0.5
        leg = model.bone(f"leg_{n}", "root", (px, 6, pz), (0, stable_floats.stable(yaw), 0))
        leg.box(px - 1, 3, pz - 6, px + 1, 6, pz, "crystal", (-24, 0, 0))
        leg.box(px - 0.5, 0, pz - 8, px + 0.5, 4, pz - 7, "crystal")
    return model


def geode():
    """A geode on legs: a shell of rock, cracked open on rows of crystal teeth."""
    model = ListenerModel(ID, bore=16, height=MAX_HEIGHT_PX, texture=TEXTURE_SIZE)
    model.bone("root")
    body = model.bone("body", "root", (0, 9, 0))
    body.box(-6, 5, -5, 6, 11, 6, "nerve")
    body.box(-5, 3, -4, 5, 5, 5, "rock")
    for n, x in enumerate((-5, -2, 1, 4)):
        blade(model, f"tooth_{n}", "body", (x, 11, -4), (12, 0, (x + 0.5) * 3), 5, 2)
    lid = model.bone("crown_0", "body", (0, 13, 6), (0, 0, 0))
    lid.box(-6, 14, -5, 6, 19, 6, "nerve")
    lid.box(-5, 19, -4, 5, 22, 5, "rock")
    lid.box(-3, 22, -2, 3, 23, 3, "rock")
    body.box(-5, 11, -3, 5, 14, 5, "crystal")
    for side, sign in (("l", 1), ("r", -1)):
        blade(model, f"arm_{side}", "body", (sign * 7, 8, -2), (8, 0, sign * 14), 11, 3)
        blade(model, f"claw_{side}", f"arm_{side}", (sign * 7, 18, -2), (0, 0, 0), 9, 3)
    for n, (x, z) in enumerate(((6, -5), (-6, -5), (-6, 6), (6, 6))):
        yaw = math.degrees(math.atan2(-x, -z))
        px, pz = x * 0.7, z * 0.7
        leg = model.bone(f"leg_{n}", "root", (px, 6, pz), (0, stable_floats.stable(yaw), 0))
        leg.box(px - 1.5, 3, pz - 5, px + 1.5, 6, pz, "crystal", (-14, 0, 0))
        leg.box(px - 1, 0, pz - 6, px + 1, 5, pz - 4, "crystal")
    return model


LOOKS = {"cluster": cluster, "fork": fork, "geode": geode}
# The user's pick, once made; until then the one the session stands behind.
CHOSEN = "cluster"


def check(model, glow):
    lo, hi = limpet.extent(model)
    if hi[1] > MAX_HEIGHT_PX:
        raise ValueError(f"the Listener stands {hi[1]:.1f} px tall, over {MAX_HEIGHT_PX}")
    if max(hi[0] - lo[0], hi[2] - lo[2]) > MAX_WIDTH_PX:
        raise ValueError(f"the Listener is {max(hi[0] - lo[0], hi[2] - lo[2]):.1f} px across, over {MAX_WIDTH_PX}")
    if lo[1] < -1.5:
        raise ValueError(f"the Listener reaches {-lo[1]:.1f} px into the floor")
    if max(abs(v) for v in (*lo, *hi)) > CULL_REACH_PX:
        raise ValueError("the Listener leaves the box the renderer culls by")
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
            seed = f"{bone.name}:{n}"
            MATERIALS[cube.material](canvas, face, random.Random(f"{ID}:{seed}:{face.kind}"), seed)
            if cube.material in GLOWS:
                GLOWS[cube.material](glow, face, random.Random(f"glow:{seed}:{face.kind}"), seed)
    return canvas, glow


# How high it lifts its body off the ground when it wakes, in pixels, and how many times as long its legs grow to carry it: folded, they are
# low points of the cluster. A leg hangs from LEG_TOP.
LIFT = 9
STRETCH = 1.9
LEG_TOP = 6
LEG_UP = LEG_TOP * (STRETCH - 1)
# How deep it stands in the floor, in pixels: its core and its legs are under it, and what shows is a cluster's points.
SINK = 10


def _wave(length, frames, value):
    """Keys over one loop of `length` seconds: `value` of the share of it that has passed."""
    return {f"{length * n / frames:.2f}": [stable_floats.stable(v) for v in value(n / frames)] for n in range(frames + 1)}


def _held(length, value):
    return {"0.00": list(value), f"{length:.2f}": list(value)}


def animations(model):
    """Every animation: its length, whether it loops, and its bones' channels, each a dict of second -> [x, y, z].

    An arm's x turn tips its far end forward when it is negative here, as in the model's own space of a bone that points up."""
    names = [b.name for b in model.bones]
    legs = [n for n in names if n.startswith("leg_")]
    crowns = [n for n in names if n.startswith(("crown_", "tooth_"))]
    # Awake: the arms come down in front, the claws folded back at the elbow like a mantis.
    up, elbow = 62, -118

    def awake(length, sway=0.0):
        pose = {
            "body": {"position": _held(length, (0, LIFT, 0)), "rotation": _held(length, (10, 0, 0))},
            "arm_l": {"rotation": _held(length, (up, 0, 12))},
            "arm_r": {"rotation": _held(length, (up, 0, -12))},
            "claw_l": {"rotation": _held(length, (elbow, 0, 0))},
            "claw_r": {"rotation": _held(length, (elbow, 0, 0))},
        }
        for leg in legs:
            pose[leg] = {"position": _held(length, (0, LEG_UP, 0)), "rotation": _held(length, (0, 0, 0)), "scale": _held(length, (1, STRETCH, 1))}
        for n, crown in enumerate(crowns):
            if sway:
                pose[crown] = {
                    "rotation": _wave(length, 4, lambda t, n=n: (sway * math.sin(2 * math.pi * (t + n / 5)), 0, sway * math.cos(2 * math.pi * (t + n / 5))))
                }
        return pose

    def walk(length):
        pose = awake(length, 1.5)
        pose["body"] = {
            "position": _wave(length, 8, lambda t: (0, LIFT + 0.8 * abs(math.sin(2 * math.pi * t)), 0)),
            "rotation": _wave(length, 8, lambda t: (10, 0, 3 * math.sin(2 * math.pi * t))),
        }
        for n, leg in enumerate(legs):
            phase = 0.5 * (n % 2)
            pose[leg] = {
                "position": _wave(length, 8, lambda t, p=phase: (0, LEG_UP + 3 * max(0, math.sin(2 * math.pi * (t + p))), 0)),
                "scale": _held(length, (1, STRETCH, 1)),
                "rotation": _wave(length, 8, lambda t, p=phase, s=1 if n in (0, 3) else -1: (0, s * 20 * math.cos(2 * math.pi * (t + p)), 0)),
            }
        return pose

    def frozen(length):
        """In mid-step: one pair of legs off the ground, an arm further up."""
        pose = awake(length)
        for n, leg in enumerate(legs):
            if n % 2:
                pose[leg] = {"position": _held(length, (0, LEG_UP + 3, 0)), "rotation": _held(length, (0, 14, 0)), "scale": _held(length, (1, STRETCH, 1))}
        pose["arm_l"] = {"rotation": _held(length, (up - 26, 0, 12))}
        return pose

    def ease(length, start, end, begin=0.0):
        """From one pose to another between `begin` and the end."""
        keys = {"0.00": list(start)}
        for n in range(5):
            t = n / 4
            eased = t * t * (3 - 2 * t)
            keys[f"{begin + (length - begin) * t:.2f}"] = [stable_floats.stable(a + (b - a) * eased) for a, b in zip(start, end)]
        return keys

    wake = {
        "body": {"position": ease(3, (0, -SINK, 0), (0, LIFT, 0), 0.6), "rotation": ease(3, (0, 0, 0), (10, 0, 0), 1.0)},
        "arm_l": {"rotation": ease(3, (0, 0, 0), (up, 0, 12), 1.2)},
        "arm_r": {"rotation": ease(3, (0, 0, 0), (up, 0, -12), 1.5)},
        "claw_l": {"rotation": ease(3, (0, 0, 0), (elbow, 0, 0), 1.2)},
        "claw_r": {"rotation": ease(3, (0, 0, 0), (elbow, 0, 0), 1.5)},
        **{leg: {"position": ease(3, (0, -SINK, 0), (0, LEG_UP, 0), 0.6), "scale": ease(3, (1, 1, 1), (1, STRETCH, 1), 0.6)} for leg in legs},
        # The points shiver from the first moment: the ring it heard.
        **{
            crown: {"rotation": _wave(3, 24, lambda t, n=n: (3 * (1 - t) * math.sin(2 * math.pi * (6 * t + n / 5)), 0, 0))}
            for n, crown in enumerate(crowns)
        },
    }
    cut = awake(2)
    # Up for a second, down at the end of it, and back: the cut lands 1 s in, as ListenerTuning.raiseTicks says.
    for side, sign, late in (("l", 1, 0.0), ("r", -1, 0.05)):
        cut[f"arm_{side}"] = {
            "rotation": {
                "0.00": [up, 0, sign * 12],
                "0.55": [up - 74, 0, sign * 20],
                "0.90": [up - 80, 0, sign * 20],
                f"{1.0 + late:.2f}": [up + 34, 0, sign * 4],
                "1.30": [up + 30, 0, sign * 4],
                "2.00": [up, 0, sign * 12],
            }
        }
        cut[f"claw_{side}"] = {
            "rotation": {
                "0.00": [elbow, 0, 0],
                "0.55": [elbow + 40, 0, 0],
                "0.90": [elbow + 44, 0, 0],
                f"{1.0 + late:.2f}": [elbow + 100, 0, 0],
                "1.30": [elbow + 96, 0, 0],
                "2.00": [elbow, 0, 0],
            }
        }
    cut["body"]["rotation"] = {"0.00": [10, 0, 0], "0.90": [-4, 0, 0], "1.00": [20, 0, 0], "1.30": [18, 0, 0], "2.00": [10, 0, 0]}
    stunned = awake(0.4, 5)
    stunned["body"]["rotation"] = _wave(0.4, 8, lambda t: (10 + 2 * math.sin(4 * math.pi * t), 0, 3 * math.cos(4 * math.pi * t)))
    dust = {
        name: {"scale": {"0.00": [1, 1, 1], "0.80": [1, 0.1, 1], "1.00": [0.1, 0.1, 0.1]}}
        for name in ("body", *legs)
    }
    still = {name: {"position": _held(1, (0, -SINK, 0))} for name in ("body", *legs)}
    return {
        "animation.listener.stand": (1.0, True, still),
        "animation.listener.wake": (3.0, False, wake),
        "animation.listener.walk": (1.0, True, walk(1.0)),
        "animation.listener.cut": (2.0, True, cut),
        "animation.listener.freeze": (1.0, True, frozen(1.0)),
        "animation.listener.stunned": (0.4, True, stunned),
        "animation.listener.dust": (1.0, False, dust),
    }


def animation_json(model):
    blocks = []
    for name, (length, loops, bones) in animations(model).items():
        bone_lines = []
        for bone, channels in bones.items():
            parts = []
            for channel, keys in channels.items():
                frames = ", ".join(f'"{t}": {limpet.vector_text(v)}' for t, v in sorted(keys.items(), key=lambda key: float(key[0])))
                parts.append(f'"{channel}": {{{frames}}}')
            bone_lines.append(f'\t\t\t\t"{bone}": {{{", ".join(parts)}}}')
        loop = "true" if loops else '"hold_on_last_frame"'
        blocks.append(
            f'\t\t"{name}": {{\n\t\t\t"loop": {loop},\n\t\t\t"animation_length": {pc.number(length)},\n\t\t\t"bones": {{\n'
            + ",\n".join(bone_lines)
            + "\n\t\t\t}\n\t\t}"
        )
    return '{\n\t"format_version": "1.8.0",\n\t"animations": {\n' + ",\n".join(blocks) + "\n\t}\n}\n"


def build(look=CHOSEN):
    """The model and its files, keyed by path. Throws if a rule is broken."""
    model = LOOKS[look]()
    pc.pack(model)
    canvas, glow = paint(model)
    check(model, glow)
    files = {
        MODEL_FILE: pc.geo_json(model).encode(),
        TEXTURE_FILE: canvas.png(),
        GLOWMASK_FILE: glow.png(),
        ANIMATION_FILE: animation_json(model).encode(),
    }
    return model, files


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="fail if a written file differs from what this script makes")
    parser.add_argument("--look", choices=sorted(LOOKS), default=CHOSEN, help="which look to write")
    args = parser.parse_args(argv)
    model, files = build(args.look)
    lo, hi = limpet.extent(model)
    print(f"{ID}: {len(model.bones)} bones, {len(model.cubes())} cubes, {hi[1] - lo[1]:.1f} px tall, {hi[0] - lo[0]:.1f} px wide")
    stale = []
    for path, data in files.items():
        if args.check:
            if pngio.stale(path, data):
                stale.append(path.relative_to(ROOT))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    if stale:
        print("stale, run tools/py tools/listener.py: " + ", ".join(str(p) for p in stale), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
