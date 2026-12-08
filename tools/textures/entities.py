#!/usr/bin/env python3
"""Draws the Company look of vanilla entity textures the campaign shows (#1837, ADR 0134): the armour stand, which a player
places and which the smithing table's screen shows beside its result.

Usage: tools/py tools/textures/entities.py [--check]

Writes into the mod's assets/minecraft/textures/entity/, drawn fresh from tools/textures/palette.json. The armour stand keeps
vanilla's UV layout (ArmorStandModel's boxes, each unfolded as Minecraft unfolds a cube: top and bottom above, then the right,
front, left and back faces in a row); everything else on the sheet stays clear. Its poles are polished steel with brass bands,
its shoulder and hip bars Company red enamel, its base a riveted steel plate edged in hazard stripes.

A file whose pixels already match is not rewritten. --check writes nothing and exits 1, listing every file that differs.
Standard library only.
"""
import argparse
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
sys.path.insert(0, str(HERE))

import pngio  # noqa: E402
from canvas import Canvas, Rng  # noqa: E402
from containers import C, ROOT  # noqa: E402

ENTITY = ROOT / "src/main/resources/assets/minecraft/textures/entity"
SHEET = 64
# ArmorStandModel's boxes as (u, v, width, height, depth): the head pole, the legs, the hip poles, the arms, the shoulder bar,
# the base plate and the hip bar. They are a copy of the 26.3 model, pinned by test_entities: a Minecraft update must check them.
POLES = {
    "head": (0, 0, 2, 7, 2),
    "right_leg": (8, 0, 2, 11, 2),
    "right_hip": (16, 0, 2, 7, 2),
    "right_arm": (24, 0, 2, 12, 2),
    "left_arm": (32, 16, 2, 12, 2),
    "left_leg": (40, 16, 2, 11, 2),
    "left_hip": (48, 16, 2, 7, 2),
}
SHOULDERS = (0, 26, 12, 3, 3)
BASE = (0, 32, 12, 1, 12)
HIPS = (0, 48, 8, 2, 2)
SEED = 18421


def faces(u: int, v: int, w: int, h: int, d: int) -> dict[str, tuple[int, int, int, int]]:
    """A box's six faces on the sheet as (x, y, width, height), as Minecraft unfolds a cube."""
    return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d),
            "right": (u, v + d, d, h), "front": (u + d, v + d, w, h),
            "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h)}


def boxes() -> list[tuple[int, int, int, int, int]]:
    return [*POLES.values(), SHOULDERS, BASE, HIPS]


# Each face of a pole in its own tone, as lit from the front left, so a two-pixel pole reads round rather than ribbed.
POLE_TONES = {"front": "steel.5", "right": "steel.4", "left": "steel.3", "back": "steel.2"}


def pole(canvas: Canvas, rng: Rng, box: tuple[int, int, int, int, int]) -> None:
    """Polished steel, flecked darker, a brass band at each end of the side faces and a brass cap on the top."""
    for name, (x, y, w, h) in faces(*box).items():
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                if name in ("top", "bottom"):
                    canvas.put(xx, yy, C["brass.5" if name == "top" else "brass.2"])
                else:
                    canvas.put(xx, yy, C[POLE_TONES[name] if rng.unit() > 0.12 else "steel.2"])
        if name not in ("top", "bottom"):
            for xx in range(x, x + w):
                canvas.put(xx, y, C["brass.5"])
                canvas.put(xx, y + h - 1, C["brass.3"])


def bar(canvas: Canvas, rng: Rng, box: tuple[int, int, int, int, int]) -> None:
    """Company red enamel with a steel edge along its top and bottom and a brass rivet at each end of the long faces."""
    for name, (x, y, w, h) in faces(*box).items():
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                canvas.put(xx, yy, C["company.2" if rng.unit() > 0.08 else "company.1"])
        if name in ("front", "back"):
            for xx in range(x, x + w):
                canvas.put(xx, y, C["steel.5"])
                canvas.put(xx, y + h - 1, C["steel.1"])
            for xx in (x + 1, x + w - 2):
                canvas.put(xx, y + h // 2, C["brass.5"])
        elif name == "top":
            for xx in range(x, x + w):
                canvas.put(xx, y, C["steel.5"])


def base(canvas: Canvas, rng: Rng) -> None:
    """The plate: riveted steel on top inside a hazard-striped rim, dark steel below and on its edges."""
    for name, (x, y, w, h) in faces(*BASE).items():
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                if name == "top":
                    colour = "steel.3" if rng.unit() > 0.1 else "steel.4"
                else:
                    colour = "steel.1" if rng.unit() > 0.1 else "steel.2"
                canvas.put(xx, yy, C[colour])
        if name == "top":
            for yy in range(y, y + h):
                for xx in range(x, x + w):
                    if min(xx - x, yy - y, x + w - 1 - xx, y + h - 1 - yy) == 0:
                        canvas.put(xx, yy, C["hazard.3" if (xx + yy) % 4 < 2 else "steel.0"])
            for rx, ry in ((2, 2), (w - 3, 2), (2, h - 3), (w - 3, h - 3)):
                canvas.put(x + rx, y + ry, C["brass.5"])
        elif name != "bottom":
            for xx in range(x, x + w):
                canvas.put(xx, y, C["hazard.3" if xx % 4 < 2 else "steel.0"])


def armor_stand() -> Canvas:
    canvas = Canvas.blank(SHEET, SHEET)
    rng = Rng(SEED)
    for box in POLES.values():
        pole(canvas, rng, box)
    bar(canvas, rng, SHOULDERS)
    bar(canvas, rng, HIPS)
    base(canvas, rng)
    return canvas


def outputs() -> dict[Path, Canvas]:
    return {ENTITY / "armorstand/armorstand.png": armor_stand()}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="write nothing; exit 1 listing every file that differs")
    args = parser.parse_args()
    stale = []
    for path, canvas in outputs().items():
        body = pngio.encode(canvas.to_rgba())
        if pngio.stale(path, body):
            stale.append(path)
            if not args.check:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(body)
    if args.check and stale:
        print("entities: out of date:", *(p.relative_to(ROOT).as_posix() for p in stale), sep="\n  ")
        return 1
    print(f"entities: {len(stale)} file(s) {'stale' if args.check else 'written'}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
