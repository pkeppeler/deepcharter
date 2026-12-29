#!/usr/bin/env python3
"""Writes the Recovery unit (#930), the Siphon crawler: its model, texture, glowmask and animations.

Usage:
  tools/py tools/recovery_unit.py          write the files into src/main/resources
  tools/py tools/recovery_unit.py --check  exit 1 if a written file differs from what this script makes

A low riveted tank on six short legs, a hose coiled on its back, and amber work lamps: on its back, in its mouth, at its
tail, and one under it for whoever stands below. It fits the two-wide bore over a pod. Model space is Bedrock's: pixels, y up, the feet at y 0,
the front toward -z.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import company_machine as machine  # noqa: E402

NAME = "recovery_unit"
# Its half width and its height, in pixels. The bore is 32 wide.
HALF = 14
HEIGHT = 18
# How far it lets its body down on a hull it holds.
SQUAT = 3
# How far its feet hook in as it holds, how far its mouth turns down onto a hull, and how far it rears up before a person.
HOOK = 14
MOUTH_DOWN = 80
REAR = 28
# How far a leg swings to either side of straight out as it walks, in degrees.
STRIDE = 30


def crawler(name=NAME):
    m = machine.new(name, HALF, HEIGHT)
    body = m.bones[0]
    body.box(-6, 4, -8, 6, 11, 8, "paint")
    body.box(-7, 5, -7, 7, 10, 7, "paint")
    for z in (-5, 3):
        body.box(-7.5, 4.5, z, 7.5, 11.5, z + 2, "iron")
    body.box(-4, 5, 8, 4, 10, 9, "trim")
    body.box(-1, 7, 9, 1, 9, 10, "amber")
    # The mouth: a flange with a rubber lip, low at the front.
    mouth = m.bone("mouth", "body", (0, 5, -8))
    mouth.box(-4, 3, -10, 4, 9, -8, "steel")
    mouth.box(-3, 4, -11, 3, 8, -10, "rubber")
    # A lamp in its throat: what a pilot sees through the windscreen as it holds.
    mouth.box(-2, 5, -11.5, 2, 7, -10.5, "amber")
    # Its neck, folded away in the tank until the renderer draws it out over a windscreen.
    m.bone("reach", "body", (0, 7, -4)).box(-1.5, 6, -7.5, 1.5, 9, 0.5, "rubber")
    m.bone("neck", "body", (0, 9, -4)).box(-1.5, 5, -5.5, 1.5, 9, -2.5, "rubber")
    hose = m.bone("hose", "body", (0, 11, 1))
    for y, r in ((11, 5), (13, 4)):
        for x0, z0, x1, z1 in ((-r, -r, r, -r + 2), (-r, r - 2, r, r), (-r, -r + 2, -r + 2, r - 2), (r - 2, -r + 2, r, r - 2)):
            hose.box(x0, y, z0 + 1, x1, y + 2, z1 + 1, "rubber")
    # From the coil down to the mouth.
    body.box(-1, 11, -10, 1, 13, -4, "rubber")
    body.box(-1, 8, -9.9, 1, 11, -7.9, "rubber")
    lamp = m.bone("lamp", "body", (5, 11, -6))
    lamp.box(4, 11, -7, 6, 13, -5, "frame")
    lamp.box(3, 13, -8, 7, 17, -4, "frame")
    lamp.box(3.5, 13.5, -9, 6.5, 16.5, -8, "amber")
    body.box(-2, 3, -2, 2, 4, 2, "amber")
    for side, sx in (("l", 1), ("r", -1)):
        for n, z in enumerate((-6, -1, 4)):
            leg = m.bone(f"leg_{side}{n}", "body", (sx * 7, 7, z + 1))
            leg.box(min(sx * 7, sx * 11), 6, z, max(sx * 7, sx * 11), 8, z + 2, "steel")
            # Apart from the leg: on a hull whose skin is under its box, the renderer draws the shins out to reach it.
            shin = m.bone(f"shin_{side}{n}", leg.name, (sx * 11, 6, z + 1))
            shin.box(min(sx * 10, sx * 12), 0, z, max(sx * 10, sx * 12), 6, z + 2, "iron")
            foot = m.bone(f"foot_{side}{n}", leg.name, (sx * 11, 0, z + 1))
            foot.box(min(sx * 9, sx * 13), 0, z - 0.5, max(sx * 9, sx * 13), 1, z + 2.5, "brass")
    return m


def _legs():
    """Each leg: its name, its side, and whether it is of the three that step first."""
    return [(f"leg_{side}{n}", sx, (n + (sx < 0)) % 2 == 0) for side, sx in (("l", 1), ("r", -1)) for n in range(3)]


def _walk(load):
    """Three legs at a time. With what it took it goes low, its hose full."""
    keys = machine.keys
    pose = {
        "body": {"position": keys(0.4, (0, -load, 0), (0, 0.5 - load, 0), (0, -load, 0), (0, 0.5 - load, 0), (0, -load, 0))},
        "hose": {"scale": keys(0.4, (1 + 0.15 * load, 1 + 0.25 * load, 1 + 0.15 * load))},
    }
    for leg, side, first in _legs():
        reach = STRIDE if first else -STRIDE
        # Forward through the air, back along the ground, toward -z being forward.
        low, up = (0, load, 0), (0, 2 + load, 0)
        pose[leg] = {
            "rotation": keys(0.4, (0, reach * side, 0), (0, 0, 0), (0, -reach * side, 0), (0, 0, 0), (0, reach * side, 0)),
            "position": keys(0.4, *((low, low, low, up, low) if first else (low, up, low, low, low))),
        }
    return pose


def _grip(hose):
    """Flat on a hull, its legs hooked in and its mouth turned down onto it, with what its hose does."""
    keys = machine.keys
    return {
        "body": {"position": keys(1.0, (0, -SQUAT, 0))},
        "mouth": {"rotation": keys(1.0, (MOUTH_DOWN, 0, 0)), "position": keys(1.0, (0, 1, -1))},
        "hose": hose,
        # The feet stay on the hull as the body comes down.
        **{leg: {"position": keys(1.0, (0, SQUAT, 0)), "rotation": keys(1.0, (0, 0, HOOK * side))} for leg, side, _ in _legs()},
    }


def _stow(hose):
    """It stands low with what it took, before it goes, and its hose is still winding in."""
    keys = machine.keys
    return {
        "body": {"position": keys(1.0, (0, -1, 0))},
        "hose": hose,
        **{leg: {"position": keys(1.0, (0, 1, 0))} for leg, _, _ in _legs()},
    }


def animations():
    """What it does, each to be told from the others without a word."""
    keys = machine.keys
    swallow = {"scale": keys(1.0, (1, 1, 1), (1.15, 1.35, 1.15), (0.95, 0.9, 0.95), (1, 1, 1))}
    shackle = {
        # Reared up before the person, its front legs round them.
        "body": {"rotation": keys(1.0, (-REAR, 0, 0)), "position": keys(1.0, (0, 1, 3))},
        "hose": swallow,
    }
    for leg, side, _ in _legs():
        if leg.endswith("0"):
            shackle[leg] = {"rotation": keys(1.0, (0, 60 * side, 0), (0, 66 * side, 0), (0, 60 * side, 0)), "position": keys(1.0, (0, 1, -2))}
        else:
            shackle[leg] = {"rotation": keys(1.0, (REAR, 0, 0))}
    return {
        "animation.recovery_unit.stand": (4.0, {"lamp": {"rotation": keys(4.0, (0, 0, 0), (0, 25, 0), (0, 0, 0), (0, -25, 0), (0, 0, 0))}}),
        "animation.recovery_unit.walk": (0.4, _walk(0)),
        "animation.recovery_unit.grip": (1.0, _grip({"scale": keys(1.0, (1, 1, 1))})),
        "animation.recovery_unit.drink": (1.0, _grip(swallow)),
        "animation.recovery_unit.shackle": (1.0, shackle),
        "animation.recovery_unit.stow": (1.0, _stow(swallow)),
        "animation.recovery_unit.carry": (0.4, _walk(1)),
    }


def build():
    return machine.files(crawler(), animations())


if __name__ == "__main__":
    sys.exit(machine.run("tools/recovery_unit.py", __doc__.splitlines()[0], build, None))
