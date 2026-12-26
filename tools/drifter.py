#!/usr/bin/env python3
"""Writes the three Drifters (#1203): a jellyfish, a spore sac and a chain, each with its model, texture, glowmask and
animations.

Usage:
  tools/py tools/drifter.py           write the files into src/main/resources
  tools/py tools/drifter.py --check   exit 1 if a written file differs from what this script makes

The forms are in tools/drifter_forms/: one module each over the shared kit. Each is rounded planes and thin slabs
whose texture is painted by where a texel lies on the creature, so the detail is in the skin and the glow, not in
tiny cubes. The glow is the deep's own cold light, drawn at full bright; the skin is see-through where the creature
is. The files are seeded and the same on every run.

Model space is Bedrock's: pixels, y up, the floor at y 0, 16 pixels to a block.
"""
import argparse
import sys
from functools import cache
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pngio  # noqa: E402
from drifter_forms import chain, jellyfish, kit, sac  # noqa: E402
from stable_floats import dumps  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/deepcharter"
MOTE = ASSETS / "textures/particle/spore_mote.png"
PUFF = ASSETS / "textures/particle/spore_puff.png"
# How far each texel of it goes from the bruise to the full colour of gas, in tenths.
SPORES = ("........", "...1....", "..142...", "...3..1.", ".1...143", "142...2.", ".1..1...", "........")
BRUISE = (0x5C, 0x3A, 0x5E)
# The colour of gas on the scanner and the sonar (theme/scanner.json, gasColor).
GAS = (0xE0, 0x40, 0xE0)
# A speck of a sac's breath, from clear to its full strength in tenths: a soft clot, no ring or disc.
SPECK = ("........", "...22...", "..2541..", ".25873..", ".148962.", "..26741.", "...231..", "........")
FORMS = {"jellyfish": jellyfish, "sac": sac, "chain": chain}


def paths(ident):
    return {
        "model": ASSETS / f"geckolib/models/creature/drifter_{ident}.geo.json",
        "animation": ASSETS / f"geckolib/animations/creature/drifter_{ident}.animation.json",
        "texture": ASSETS / f"textures/entity/drifter_{ident}.png",
        "glowmask": ASSETS / f"textures/entity/drifter_{ident}_glowmask.png",
    }


@cache
def form(ident):
    """The model of a form, its two textures and its animation file's text."""
    model, animation = FORMS[ident].files()
    skin, glow = model.textures()
    return model, skin, glow, animation


def mote():
    """The sprite of a mote at the edge of a burst drifter's gas: a few spores that cling together, in the scanner's gas
    violet gone grey, as a bruise."""
    canvas = kit.Canvas(len(SPORES))
    for y, row in enumerate(SPORES):
        for x, shade in enumerate(row):
            if shade != ".":
                canvas.set(x, y, (*kit.mix(BRUISE, GAS, int(shade) / 10), 160 + 20 * int(shade)))
    return canvas.png()


def puff():
    """The sprite of a speck of a spore sac's breath, in the colours of its veins and its skin."""
    canvas = kit.Canvas(len(SPECK))
    for y, row in enumerate(SPECK):
        for x, shade in enumerate(row):
            if shade != ".":
                canvas.set(x, y, (*kit.mix(sac.VEIN, sac.BONE, int(shade) / 10), 25.5 * int(shade)))
    return canvas.png()


def build():
    files = {}
    for ident in FORMS:
        model, skin, glow, animation = form(ident)
        where = paths(ident)
        files[where["model"]] = dumps(model.geo(), indent="\t").encode()
        files[where["animation"]] = animation.encode()
        files[where["texture"]] = skin.png()
        files[where["glowmask"]] = glow.png()
    files[MOTE] = mote()
    files[PUFF] = puff()
    return files


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="fail if a written file differs from what this script makes")
    args = parser.parse_args(argv)
    stale = []
    for path, data in build().items():
        if args.check:
            if pngio.stale(path, data):
                stale.append(path.relative_to(ROOT))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    if stale:
        print("stale, run tools/py tools/drifter.py: " + ", ".join(str(p) for p in stale), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
