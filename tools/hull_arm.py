#!/usr/bin/env python3
"""Writes the textures of the operator's manipulator arm (#921): dark riveted iron and brass fingers, 16 pixels a side, which client/pod/HullArmRenderer lays along
each bar of the arm.

Usage: tools/py tools/hull_arm.py [--check]
"""
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pngio  # noqa: E402
import pod_concepts as pc  # noqa: E402

FILE = pc.ASSETS / "textures/entity/pod/hull_arm.png"
CLAW = pc.ASSETS / "textures/entity/pod/hull_claw.png"
SIZE = 16


def texture():
    rng = random.Random(921)
    canvas = pc.Canvas(SIZE)
    for y in range(SIZE):
        for x in range(SIZE):
            level = 2 + rng.choice((-1, 0, 0, 0, 1))
            if y % 8 == 0:
                level = 1
            canvas.set(x, y, pc.shade("iron", level))
    for y in (4, 12):
        for x in (1, 6):
            canvas.set(x, y, pc.shade("brass", 2))
            canvas.set(x, y + 1, pc.shade("iron", 0))
    return canvas.png()


def claw():
    """The fingers: worn brass, lighter at the edges, so they show against the hull in dark water."""
    rng = random.Random(922)
    canvas = pc.Canvas(SIZE)
    for y in range(SIZE):
        for x in range(SIZE):
            canvas.set(x, y, pc.shade("brass", 3 if x == 0 or y % 8 == 0 else 2 + rng.choice((-1, 0, 0, 1))))
    return canvas.png()


def main(argv):
    files = {FILE: texture(), CLAW: claw()}
    if "--check" in argv:
        return 1 if any(pngio.stale(file, data) for file, data in files.items()) else 0
    for file, data in files.items():
        file.write_bytes(data)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
