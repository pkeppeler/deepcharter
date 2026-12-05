#!/usr/bin/env python3
"""Writes the block models of the find sets' trophies (#1878): one model for each find, the part it adds to the build on
its plinth, and the fossil skull's jaw, which the completion moment closes.

Usage:
  tools/py tools/find_set_models.py           write src/main/resources/assets/deepcharter/models/block/find_set/*.json
  tools/py tools/find_set_models.py --check   exit 1 when a committed model differs from what this file makes

The models are boxes in plinth space, in model pixels: the plinth's top is y = -16 and its middle is x = z = 8, so a
model reaches a block to either side of the plinth and three blocks up. The renderer (client/colony/PlinthRenderer)
draws each placed find's model two blocks above the plinth's corner and, for the fossils, shifted along the build by the
block offset in its OFFSETS table. A box may lean on one axis by 22.5 or 45 degrees, as block models allow; a positive
angle about x leans its top toward +z, about z toward -x. Standard library only.
"""
import argparse
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src/main/resources/assets/deepcharter/models/block/find_set"

TIMBER = "deepcharter:block/find_set_timber"
STEEL = "deepcharter:block/find_set_steel"
BRASS = "deepcharter:block/find_set_brass"
BONE = "deepcharter:block/find_set_bone"


def box(lo, hi, tex="t", lean=None):
    """A box from `lo` to `hi`, every face textured with `#tex`; `lean` is (axis, angle, origin)."""
    faces = {face: {"texture": "#" + tex} for face in ("north", "south", "east", "west", "up", "down")}
    element = {"from": list(lo), "to": list(hi), "faces": faces}
    if lean:
        axis, angle, origin = lean
        element["rotation"] = {"origin": list(origin), "axis": axis, "angle": angle}
    return element


# The claim-era tools: a prospector's hand drill rig. A tripod over the plinth's middle, the rod and its star bit
# down its axis, the crank wheel on its side, a lantern hung on a leg and the claim stake beside it.
CLAIM_TOOLS = {
    "tripod_legs": [
        box((7, -16, 19), (9, 12, 21), lean=("x", -22.5, (8, -16, 20))),
        box((-5, -16, 7), (-3, 12, 9), lean=("z", -22.5, (-4, -16, 8))),
        box((19, -16, 7), (21, 12, 9), lean=("z", 22.5, (20, -16, 8))),
        box((5, 9, 5), (11, 12, 11)),
    ],
    "crank_wheel": [
        box((11, -2, 3), (12, 8, 13)),
        box((12, 2, 7), (14, 4, 9)),
        box((14, 2, 7), (15, 8, 8)),
    ],
    "drill_rod": [box((7.5, -13, 7.5), (8.5, 12, 8.5))],
    "star_bit": [
        box((5, -16, 7.5), (11, -13, 8.5)),
        box((7.5, -16, 5), (8.5, -13, 11)),
    ],
    "claim_lantern": [
        box((14, -6, 6), (17, -1, 9), "b"),
        box((15, -1, 7), (16, 2, 8), "b"),
    ],
    "claim_stake": [
        box((-6, -16, 3), (-4, 2, 5)),
        box((-4, -4, 3.5), (0, 0, 4), "b"),
    ],
}

# The first colony's relics: the pit bell on its headframe. Two legs and a cross beam (with its braces), the winding
# wheel on top, the cable drum at its foot, the bell hung from the beam and the nameplate below it.
COLONY_RELICS = {
    "headframe_leg": [
        box((-8, -16, 6), (-5, 30, 10)),
        box((21, -16, 6), (24, 30, 10)),
    ],
    "headframe_brace": [
        box((-8, 26, 5), (24, 30, 11)),
        box((-5, 6, 7), (21, 8, 9)),
    ],
    "winding_wheel": [
        box((3, 30, 7.5), (13, 32, 8.5), "s"),
        box((2, 26, 7.5), (3, 32, 8.5), "s"),
        box((13, 26, 7.5), (14, 32, 8.5), "s"),
    ],
    "cable_drum": [
        box((2, -16, 13), (14, -8, 19), "s"),
        box((0, -14, 15), (16, -10, 17), "t"),
    ],
    "pit_bell": [
        box((7.5, 16, 7.5), (8.5, 26, 8.5), "s"),
        box((6, 13, 6), (10, 16, 10), "b"),
        box((5, 7, 5), (11, 13, 11), "b"),
        box((4, 4, 4), (12, 7, 12), "b"),
    ],
    "colony_nameplate": [box((0, 19, 4.5), (16, 24, 5.5), "b")],
}

# The fossils: the skeleton of something that lived down there before the fungus. Laid along the build's length, tail
# to skull; each part is shifted by its block in OFFSETS, so these boxes are within a block or so of their own origin.
FOSSILS = {
    "fossil_tail": [
        box((0, -6, 7), (16, -3, 9)),
        box((-12, -8, 7.5), (0, -6, 8.5)),
    ],
    "fossil_hind_limb": [
        box((2, -3, 3), (14, 3, 13)),
        box((4, -16, 3), (7, -3, 6)),
        box((4, -16, 10), (7, -3, 13)),
    ],
    "fossil_ribcage": [
        box((-2, 4, 7), (18, 7, 9)),
        *[box((x, -6, 2), (x + 2, 5, 3)) for x in (1, 5, 9, 13)],
        *[box((x, -6, 13), (x + 2, 5, 14)) for x in (1, 5, 9, 13)],
    ],
    "fossil_forelimb": [
        box((0, -2, 3), (8, 3, 13)),
        box((2, -16, 3), (5, -2, 6)),
        box((2, -16, 10), (5, -2, 13)),
    ],
    "fossil_neck": [
        box((8, 4, 7), (16, 7, 9)),
        box((14, 6, 7), (24, 9, 9), lean=("z", 22.5, (14, 6, 8))),
    ],
    "fossil_skull": [
        box((16, 8, 4), (26, 16, 12)),
        box((26, 9, 5), (32, 14, 11)),
    ],
    "fossil_jaw": [box((18, 4, 5), (32, 8, 11))],
}

TEXTURES = {
    "claim_tools": {"t": TIMBER, "s": STEEL, "b": BRASS},
    "colony_relics": {"t": TIMBER, "s": STEEL, "b": BRASS},
    "fossils": {"t": BONE},
}
# The claim rig's steel parts and the fossils' bone take their own default texture.
DEFAULT = {"drill_rod": STEEL, "star_bit": STEEL, "crank_wheel": STEEL}


def models():
    """Every model this file makes, by its file name."""
    made = {}
    for kind, parts in (("claim_tools", CLAIM_TOOLS), ("colony_relics", COLONY_RELICS), ("fossils", FOSSILS)):
        for name, elements in parts.items():
            textures = dict(TEXTURES[kind])
            if name in DEFAULT:
                textures["t"] = DEFAULT[name]
            used = {face["texture"][1:] for element in elements for face in element["faces"].values()}
            textures = {key: value for key, value in textures.items() if key in used}
            textures["particle"] = textures[sorted(used)[0]]
            made[f"{name}.json"] = {"textures": textures, "elements": elements}
    return made


def check_bounds(made):
    """Every box lies within what a block model may hold, -16 to 32 on each axis."""
    for name, model in made.items():
        for element in model["elements"]:
            for value in element["from"] + element["to"]:
                if not -16 <= value <= 32:
                    raise SystemExit(f"{name}: a box reaches {value}, outside -16 to 32")


def text(model):
    return json.dumps(model, indent=2) + "\n"


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args(argv)
    made = models()
    check_bounds(made)
    if args.check:
        stale = sorted(name for name, model in made.items()
                       if not (OUT / name).is_file() or (OUT / name).read_text() != text(model))
        extra = sorted(p.name for p in OUT.glob("*.json") if p.name not in made) if OUT.is_dir() else []
        for name in stale:
            print(f"find set models: {name} is not what tools/find_set_models.py makes; run it")
        for name in extra:
            print(f"find set models: {name} is made by nothing; remove it")
        return 1 if stale or extra else 0
    OUT.mkdir(parents=True, exist_ok=True)
    for name, model in made.items():
        (OUT / name).write_text(text(model))
    print(f"find set models: {len(made)} written")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
