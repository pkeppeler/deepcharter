#!/usr/bin/env python3
"""Writes the sprite of the silt that goes with the Undertow's water (#922): a streak of grit, drawn out along the way it
goes, which client/creature/undertow/UndertowSilt lays along the current and colours.

Usage: tools/py tools/undertow.py [--check]
"""
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pngio  # noqa: E402
from drifter_forms import kit  # noqa: E402

FILE = Path(__file__).resolve().parent.parent / "src/main/resources/assets/deepcharter" / "textures/particle/silt.png"
SIZE = 32
# The rows a streak runs in, and how strong each is, in tenths.
ROWS = {15: 10, 16: 5}


def silt():
    """Pale grains, thickest at the head of the streak and thinner and fewer toward its tail."""
    rng = random.Random(922)
    canvas = kit.Canvas(SIZE)
    for y, strength in ROWS.items():
        for x in range(SIZE):
            # Whole numbers all through, so that every machine writes the same bytes.
            head = min((x + 2) // 2, 2 * (SIZE - x))
            alpha = 255 * strength * min(head, 10) // 100
            if rng.randrange(14) <= head:
                grey = 225 + rng.randrange(31)
                canvas.set(x, y, (grey, grey, grey, alpha))
    return canvas.png()


def main(argv):
    body = silt()
    if "--check" in argv:
        return 1 if pngio.stale(FILE, body) else 0
    FILE.write_bytes(body)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
