#!/usr/bin/env python3
"""Writes Checkpoint's warden (#930), the Turnstile: its model, texture, glowmask and animations.

Usage:
  tools/py tools/warden.py          write the files into src/main/resources
  tools/py tools/warden.py --check  exit 1 if a written file differs from what this script makes

A tall, narrow bronze coat with a speaker's grille for a face and one long arm. Model space is Bedrock's: pixels, y up,
its foot at y 0, the front toward -z.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import company_machine as machine  # noqa: E402

NAME = "warden"
# Its half width with the arm out before it, and its height, in pixels.
HALF = 22
HEIGHT = 56


def turnstile(name=NAME):
    m = machine.new(name, HALF, HEIGHT)
    body = m.bones[0]
    body.box(-8, 0, -7, 8, 3, 7, "iron")
    body.box(-7, 3, -6, 7, 18, 6, "brass")
    body.box(-6, 18, -5, 6, 34, 5, "brass")
    body.box(-8, 34, -5, 8, 42, 5, "brass")
    body.box(-1, 5, -6.5, 1, 40, -5.5, "iron")
    for y in (22, 27, 32, 37):
        body.box(-3, y, -6, -2, y + 1, -5, "steel")
        body.box(2, y, -6, 3, y + 1, -5, "steel")
    head = m.bone("head", "body", (0, 44, 0))
    body.box(-2, 42, -2, 2, 44, 2, "iron")
    head.box(-5, 44, -4, 5, 54, 4, "brass")
    head.box(-4, 45, -5, 4, 53, -4, "grille")
    head.box(-5.5, 53, -4.5, 5.5, 55, 4.5, "iron")
    head.box(-1, 55, -1, 1, 56, 1, "amber")
    # The arm is straight out before it, its palm up.
    arm = m.bone("arm", "body", (10.5, 39, 0))
    arm.box(8, 36, -3, 13, 42, 3, "iron")
    arm.box(9, 37, -20, 12, 40, -3, "steel")
    arm.box(8.5, 36.5, -13, 12.5, 40.5, -11, "brass")
    hand = m.bone("hand", "arm", (10.5, 38.5, -21))
    hand.box(8, 36, -22, 13, 45, -20, "brass")
    for x in (8, 10, 12):
        hand.box(x, 45, -22, x + 1, 49, -20, "brass")
    # The lamp in its palm, by which the hand is seen across the hall.
    hand.box(9, 38, -23, 12, 43, -22, "amber")
    return m


# The hand's turn that brings its fingers in line with the arm.
FLAT = 90
# How far the wave begins to its own side of straight ahead, in degrees.
SWEEP = -100
# How far it is raised over straight out as it waves.
RAISED = 14


def animations():
    """At rest the arm hangs; it goes up, palm out; and it sweeps from its side to the front, again and again."""
    keys = machine.keys
    return {
        "animation.warden.rest": (4.0, {"arm": {"rotation": keys(4.0, (84, 0, 0))}, "hand": {"rotation": keys(4.0, (FLAT, 0, 0))}}),
        "animation.warden.refuse": (
            1.0,
            {
                "arm": {"rotation": keys(1.0, (0, 0, 0), (-3, 0, 0), (0, 0, 0))},
                "hand": {"rotation": keys(1.0, (0, 0, 0), (3, 0, 0), (0, 0, 0))},
            },
        ),
        "animation.warden.wave": (
            1.2,
            {
                "arm": {"rotation": keys(1.2, *((-RAISED, SWEEP * share, 0) for share in (1, 0.5, 0, 0, 0.5, 1)))},
                "hand": {"rotation": keys(1.2, (FLAT, 0, 0))},
            },
        ),
    }


def build():
    return machine.files(turnstile(), animations())


if __name__ == "__main__":
    sys.exit(machine.run("tools/warden.py", __doc__.splitlines()[0], build, None))
