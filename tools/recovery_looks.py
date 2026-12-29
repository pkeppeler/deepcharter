#!/usr/bin/env python3
"""Builds the looks of the Recovery unit and of Checkpoint's warden (#930) for the user to pick from, three of each.

Usage: tools/py tools/recovery_looks.py <assets dir>
  writes for each look geckolib/models/creature/<look>.geo.json, and its texture and glowmask under textures/entity/ there

Nothing it writes is committed. The first of each is what the game shows for now, and has a script of its own
(tools/recovery_unit.py, tools/warden.py). Once the user has picked, this file goes. A unit fits the two-wide bore over a
pod; a warden is three blocks tall. The front is toward -z.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import company_machine  # noqa: E402
import pod_concepts as pc  # noqa: E402
import recovery_unit  # noqa: E402
import warden  # noqa: E402

PAPER = ((214, 206, 182), (196, 186, 160))
CLOTH = ((14, 18, 26), (22, 28, 40), (30, 38, 54), (40, 50, 68), (54, 64, 84))


def paper(canvas, _glow, face, _rng):
    """A receipt: pale paper with lines of print."""
    for j in range(face.h):
        for i in range(face.w):
            printed = j % 3 == 1 and 0 < i < face.w - 1 and (i * 7 + j * 3) % 5 != 0
            canvas.set(face.x + i, face.y + j, (92, 84, 72) if printed else PAPER[(i + j) % 2])


def cloth(canvas, _glow, face, rng):
    """Uniform cloth: dark blue, with folds down it."""
    for j in range(face.h):
        for i in range(face.w):
            level = 2 + (1 if i % 4 == 1 else -1 if i % 4 == 3 else 0) - (1 if face.kind == "bottom" else 0)
            level -= 1 if rng.random() < 0.05 else 0
            canvas.set(face.x + i, face.y + j, CLOTH[max(0, min(4, level))])


def dial(canvas, glow, face, _rng):
    """A punch clock's face: pale, an hour mark at each side, and a dim light behind it."""
    for j in range(face.h):
        for i in range(face.w):
            x, y = i - (face.w - 1) / 2, j - (face.h - 1) / 2
            mark = (abs(x) < 1 and abs(y) > face.h / 2 - 2.5) or (abs(y) < 1 and abs(x) > face.w / 2 - 2.5)
            colour = (58, 46, 34) if mark else PAPER[0]
            canvas.set(face.x + i, face.y + j, colour)
            glow.set(face.x + i, face.y + j, (30, 24, 16) if mark else (92, 78, 48))


pc.MATERIALS.update(paper=paper, cloth=cloth, dial=dial)


def unit_clerk():
    """2, the bailiff's clerk: a brass box with a receipt slot for a mouth, hung from two long clamp arms."""
    m = company_machine.new("recovery_unit_clerk", recovery_unit.HALF, recovery_unit.HEIGHT)
    body = m.bones[0]
    body.box(-5, 3, -4, 5, 12, 4, "brass")
    body.box(-5.5, 11, -4.5, 5.5, 13, 4.5, "iron")
    body.box(-5.5, 2, -4.5, 5.5, 4, 4.5, "iron")
    # The slot and the receipt that hangs out of it.
    body.box(-4, 6, -5, 4, 8, -4, "rubber")
    body.box(-3, 1, -5.5, 3, 7, -4.5, "paper")
    body.box(-4, 9, -5, -1, 11, -4, "amber")
    body.box(1, 9, -5, 4, 11, -4, "steel")
    body.box(-2, 4, 4, 2, 9, 7, "rubber")
    body.box(-2, 1, 0, 2, 2, 3, "amber")
    for side, sx in (("l", 1), ("r", -1)):
        arm = m.bone(f"arm_{side}", "body", (sx * 5, 11, 0))
        arm.box(min(sx * 5, sx * 9), 13, -1, max(sx * 5, sx * 9), 15, 1, "steel")
        arm.box(min(sx * 2, sx * 6), 13, -1.5, max(sx * 2, sx * 6), 16, 1.5, "iron")
        arm.box(min(sx * 9, sx * 11), 2, -1, max(sx * 9, sx * 11), 16, 1, "steel")
        for z in (-3, 1):
            arm.box(min(sx * 8, sx * 12), 0, z, max(sx * 8, sx * 12), 2, z + 2, "iron")
        arm.box(min(sx * 8, sx * 13), 2, -3.5, max(sx * 8, sx * 13), 4, 3.5, "brass")
    return m


def unit_leech():
    """3, the pipe leech: a length of siphon pipe that walks end over end, its flange the clamp."""
    m = company_machine.new("recovery_unit_leech", recovery_unit.HALF, recovery_unit.HEIGHT)
    parent = "body"
    # An arch of five lengths, from the foot that stands to the one that grips.
    joints = ((-12, 1, -78), (-8, 8, -36), (-2, 11, 0), (4, 8, 36), (8, 1, 78))
    for n, (z, y, turn) in enumerate(joints):
        link = m.bone(f"link_{n}", parent)
        link.centred(0, y + 2, z + 2, 6, 6, 7, "iron", (turn, 0, 0))
        link.centred(0, y + 2, z + 2, 8, 8, 2, "steel", (turn, 0, 0))
    for name, z in (("foot", -12), ("grip", 12)):
        flange = m.bone(name, "body")
        flange.box(-6, 0, z - 6, 6, 2, z + 6, "brass")
        flange.box(-4, 2, z - 4, 4, 3, z + 4, "iron")
        for x in (-5, 4):
            for dz in (-5, 4):
                flange.box(x, 2, z + dz, x + 1, 3, z + dz + 1, "steel")
    lamp = m.bone("lamp", "link_2")
    lamp.box(-2, 16, -2, 2, 18, 2, "frame")
    lamp.box(-1.5, 15.5, -3, 1.5, 17.5, -2, "amber")
    lamp.box(-1.5, 8, -1.5, 1.5, 9, 1.5, "amber")
    return m


def warden_clock():
    """2, the booth clock: a punch clock's face on a column in uniform, its two hands refuse and wave."""
    m = company_machine.new("warden_clock", warden.HALF, warden.HEIGHT)
    body = m.bones[0]
    body.box(-6, 0, -5, 6, 2, 5, "iron")
    body.box(-5, 2, -4, 5, 36, 4, "cloth")
    body.box(-7, 32, -4.5, 7, 37, 4.5, "cloth")
    body.box(-8, 36, -5, 8, 38, 5, "brass")
    for y in (8, 14, 20, 26):
        body.box(-1, y, -5, 1, y + 2, -4, "brass")
    head = m.bone("head", "body", (0, 38, 0))
    head.box(-2, 38, -2, 2, 40, 2, "iron")
    head.box(-7, 41, -3, 7, 53, 3, "iron")
    head.box(-6, 40, -3, 6, 54, 3, "iron")
    head.box(-5, 41, -4, 5, 53, -3, "dial")
    # The hands stand off the face: one straight up, one to the side.
    head.box(-0.5, 47, -5, 0.5, 52, -4, "iron")
    head.box(-0.5, 46.5, -5, 4.5, 47.5, -4, "iron")
    up = m.bone("arm_refuses", "body", (8, 34, 0))
    up.box(7, 31, -2, 11, 35, 2, "cloth")
    up.box(8, 35, -1.5, 11, 46, 1.5, "cloth")
    up.box(7.5, 46, -2, 11.5, 51, 0, "brass")
    out = m.bone("arm_waves", "body", (-8, 34, 0))
    out.box(-20, 32, -1.5, -7, 35, 1.5, "cloth")
    out.box(-22, 31.5, -1.5, -20, 35.5, 1.5, "brass")
    return m


def warden_hands():
    """3, open hands: the Founder's outline, thinned and drawn out, palms up and empty."""
    m = company_machine.new("warden_hands", warden.HALF, warden.HEIGHT)
    body = m.bones[0]
    body.box(-7, 0, -5, 7, 4, 5, "iron")
    body.box(-5, 4, -4, 5, 24, 4, "brass")
    body.box(-4, 24, -3, 4, 40, 3, "brass")
    body.box(-6, 38, -3.5, 6, 43, 3.5, "brass")
    body.box(-3, 34, -4, 3, 36, -3, "rubber")
    head = m.bone("head", "body", (0, 43, 0))
    head.box(-1.5, 43, -1.5, 1.5, 46, 1.5, "brass")
    head.box(-3, 46, -3, 3, 55, 3, "brass")
    head.box(-2, 50, -3.5, 2, 51, -2.5, "iron")
    for side, sx in (("l", 1), ("r", -1)):
        arm = m.bone(f"arm_{side}", "body", (sx * 6, 41, 0))
        arm.box(min(sx * 6, sx * 9), 28, -1.5, max(sx * 6, sx * 9), 42, 1.5, "brass")
        arm.box(min(sx * 7, sx * 10), 27, -16, max(sx * 7, sx * 10), 30, -1, "brass")
        arm.box(min(sx * 5, sx * 12), 26, -23, max(sx * 5, sx * 12), 28, -16, "brass")
        for x in (5, 7.5, 10):
            arm.box(min(sx * x, sx * (x + 2)), 27, -26, max(sx * x, sx * (x + 2)), 28, -23, "brass")
    return m


UNITS = {"1": lambda: recovery_unit.crawler("recovery_unit_crawler"), "2": unit_clerk, "3": unit_leech}
WARDENS = {"1": lambda: warden.turnstile("warden_turnstile"), "2": warden_clock, "3": warden_hands}


def build(make):
    """The model of a look, its cubes laid out on its texture, with that texture and its glowmask."""
    m = make()
    return m, *company_machine.paint(m)


def main(argv):
    if len(argv) != 1:
        print(__doc__, file=sys.stderr)
        return 2
    assets = Path(argv[0])
    for make in (*UNITS.values(), *WARDENS.values()):
        m, base, glow = build(make)
        files = {
            f"geckolib/models/creature/{m.name}.geo.json": pc.geo_json(m).encode(),
            f"textures/entity/{m.name}.png": base.png(),
            f"textures/entity/{m.name}_glowmask.png": glow.png(),
        }
        for name, data in files.items():
            (assets / name).parent.mkdir(parents=True, exist_ok=True)
            (assets / name).write_bytes(data)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
