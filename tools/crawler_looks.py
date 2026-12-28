#!/usr/bin/env python3
"""Draws the Crawler's looks (#713) for the user to pick from: a shell, a boiler and four feet.

Usage: tools/py tools/crawler_looks.py <assets dir>
  writes for each look geckolib/models/pod/crawler_<look>.geo.json, pod/crawler_<look>.json, and its textures under
  textures/entity/pod/ there, as tools/pod_concepts.py does for a pod of the mod

Nothing it writes is committed. Once a look is picked, it moves to pod_concepts.py as the crawler and this file goes.
Each is 3.9 blocks wide and 2.9 tall, a Badger's box, and keeps the bore, swing and cone rules of pod_concepts.py.
Roz's hand lamp hangs on each. It is the first lens of its model, so it is the one lamp that burns on in the wreck.
"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import pod_concepts as pc  # noqa: E402

BORE = 32
HEIGHT = 46.4
SILL = 17
RIG = pc.Rig(-48, axis_y=21, back_z=-14, yoke_x=18)
SCALES = {"tricone": (1.35, 1.35), "stacked": (1.3, 1.35), "fluted": (1.15, 1.15), "cluster": (1.2, 1.35)}
# Two rows of two, for the looks with four seats: half the cab's width, its front and its back.
CAB = (18, -9, 31)
ROWS = (("pilot", 8.5, 5), ("navigator", -8.5, 5), ("operator", 8.5, 20), ("hand", -8.5, 20))
ABREAST = (("pilot", 16, 20), ("navigator", -16, 20), ("operator", 0, 20))

TILE = ((52, 48, 46), (74, 69, 65), (97, 91, 85), (118, 111, 103), (141, 133, 123))
COPPER = ((58, 28, 18), (96, 48, 30), (142, 76, 46), (182, 106, 66), (216, 146, 98))


def tile(canvas, _glow, face, rng):
    """Heat tiles: plain squares set edge to edge with dark joints, no two quite the same grey, some with a corner gone."""
    for j in range(face.h):
        for i in range(face.w):
            joint = i % 7 == 6 or j % 7 == 6
            level = 0 if joint else 1 + (i // 7 * 5 + j // 7 * 3) % 3 + (1 if j % 7 == 0 else 0)
            if face.kind == "bottom":
                level -= 1
            if not joint and rng.random() < 0.03:
                level -= 1
            canvas.set(face.x + i, face.y + j, TILE[max(0, min(4, level))])


def fin(canvas, _glow, face, rng):
    """Radiator copper: bright edges, a darker middle, and the brown and blue that heat leaves on it."""
    for j in range(face.h):
        for i in range(face.w):
            edge = j == 0 or i in (0, face.w - 1)
            colour = COPPER[4 if edge else 2 if (i + j) % 5 else 3]
            if not edge and rng.random() < 0.12:
                colour = pc.mix(colour, (66, 74, 96), 0.45)
            canvas.set(face.x + i, face.y + j, colour)


pc.MATERIALS.update(tile=tile, fin=fin)


def roz_lamp(m, x, y, z):
    """A hand lamp on a hook, its lens turned forward."""
    lamp = m.bone("lamps_roz", "body")
    lamp.box(x - 1, y, z - 1, x + 1, y + 2, z, "lens")
    lamp.box(x - 1.5, y - 1, z, x + 1.5, y + 3, z + 2, "brass")
    lamp.box(x - 0.5, y + 3, z, x + 0.5, y + 5, z + 1, "frame")


def tub(m, half, front, back, seats):
    """The lower hull, the cab's open tub, its back wall, the seats and their bones."""
    body = m.bones[0]
    pc.bevelled_box(body, -half, 9, front, half, 16, back, 3, core_top=pc.CAB_FLOOR)
    pc.wide_tub(body, half, front, back, SILL)
    body.box(-half + 2, 7, front + 2, half - 2, 9, back - 2, "iron")
    for name, x, z in seats:
        pc.seat_back(body, x, z, 8)
        m.bone(f"seat_{name}", "body", (x, pc.SEAT_FEET, z))


def screen(canopy, half, front, deck, pillars):
    """A windscreen from the sill to deck, with a pillar at each x of pillars."""
    canopy.box(-half + 1, SILL, front - 1, half - 1, deck - 1, front, "pane")
    canopy.box(-half + 1, deck - 1, front - 1.5, half - 1, deck, front + 0.5, "brass")
    for x in pillars:
        canopy.box(x - 0.5, SILL, front - 1.5, x + 0.5, deck - 1, front - 0.5, "brass")


def side_panes(canopy, half, deck, spans):
    for sx in (-1, 1):
        x0, x1 = (half, half + 1) if sx > 0 else (-half - 1, -half)
        for z0, z1 in spans:
            canopy.box(x0, SILL, z0, x1, deck - 1, z1, "pane")
            canopy.box(x0 - 0.5, deck - 1, z0 - 1, x1 + 0.5, deck, z1 + 1, "brass")
            canopy.box(x0 - 0.5, SILL, z0 - 1, x1 + 0.5, deck - 1, z0, "brass")
            canopy.box(x0 - 0.5, SILL, z1, x1 + 0.5, deck - 1, z1 + 1, "brass")


def rotor(m, z, foot, hub, reach):
    mast = m.bone("mast", "body")
    mast.box(-1, foot, z - 1, 1, hub - 1, z + 1, "frame")
    head = m.bone("rotor", "mast", (0, hub, z))
    head.box(-1.5, hub - 1, z - 1.5, 1.5, hub + 1, z + 1.5, "brass")
    for side, sx in (("l", 1), ("r", -1)):
        blade = m.bone(f"blade_{side}", "rotor", (sx * 2, hub, z))
        for near, far, material in ((2, reach - 4, "paint"), (reach - 4, reach, "trim")):
            blade.box(min(sx * near, sx * far), hub - 0.5, z - 1, max(sx * near, sx * far), hub + 0.5, z + 1, material)


def drills(m):
    pc.cone_mount(m, RIG)
    for name, cutter in pc.CUTTERS.items():
        cutter(m, RIG.scaled(*SCALES[name]), "_" + name)
    return m


def new(look):
    m = pc.Model(f"crawler_{look}", bore=BORE, height=HEIGHT, texture=512)
    m.bone("body")
    return m


def shell():
    """A: a tortoise. Tiled scutes hang over the whole pod, down past the tracks, and the crew look out from under the rim."""
    m = new("shell")
    half, front, back = CAB
    deck = 30
    tub(m, half, front, back, ROWS)
    body = m.bones[0]
    roz_lamp(m, -20, 20, -11)
    body.box(-half, SILL, back - 2, half, deck, back, "paint")
    canopy = m.bone("canopy", "body")
    screen(canopy, half, front, deck, (0,))
    side_panes(canopy, half, deck, ((-3, 9), (13, 27)))
    flank = m.bone("hull_flank", "body")
    for sx in (-1, 1):
        x0, x1 = sorted((sx * (half + 0.5), sx * 30.5))
        pc.bevelled_box(flank, x0, 10, -12, x1, 18, 31, 2)
        x0, x1 = sorted((sx * 30.5, sx * 31.5))
        for z in (-14, 1, 16):
            flank.box(x0, 5, z, x1, 17, z + 14, "tile")
        flank.box(min(sx * 21, sx * 29), 11, 31, max(sx * 21, sx * 29), 17, 32, "grille")
    # The scutes: two rows a side and one along the spine, a dark gap between each two, and a rim of plate under them.
    scutes = m.bone("hull_scutes", "body")
    scutes.box(-half - 1, deck, front - 1, half + 1, deck + 3, 31, "iron")
    for z in (-13, 2, 17):
        for sx in (-1, 1):
            scutes.centred(sx * 24.4, 30.5, z + 7, 14, 3, 13, "tile", (0, 0, sx * 28))
            scutes.centred(sx * 24.4, 28.8, z + 7, 14, 1, 14, "trim", (0, 0, sx * 28))
            scutes.centred(sx * 14.5, 35.5, z + 7, 12, 3, 13, "tile", (0, 0, sx * 18))
            # A boss on each, as a tortoise's plates have.
            scutes.centred(sx * 24.9, 32.2, z + 7, 6, 1, 5, "iron", (0, 0, sx * 28))
        scutes.box(-9, 36, z + 0.5, 9, 40, z + 13.5, "tile")
        scutes.box(-4, 40, z + 3, 4, 41, z + 11, "iron")
    scutes.box(-8, 35, -11, 8, 38, 30, "iron")
    scutes.centred(0, 32.5, front - 3, 34, 3, 7, "tile", (-28, 0, 0))
    lamps = m.bone("lamps", "body")
    for sx in (-1, 1):
        pc.caged_lamp(lamps, sx * 26, 21, -14)
    hatch = m.bone("hatch", "body")
    for x in (-6, 2):
        hatch.box(x, 41, 5, x + 4, 42, 9, "brass")
    # It breathes out low at the back, where nothing stands up to be knocked off.
    exhaust = m.bone("exhaust", "body")
    for x in (-15, 10):
        exhaust.box(x, 20, 30, x + 5, 25, 32, "exhaust")
    rotor(m, 15, 40, 45, 26)
    wheels = ((-8, 6), (1, 6), (10, 6), (19, 6), (27, 5))
    pc.track(m, "l", "body", 20, 29, -14, 31, 9, wheels)
    pc.track(m, "r", "body", -29, -20, -14, 31, 9, wheels)
    return drills(m)


def boiler():
    """B: a locomotive. A finned copper boiler lies along the nose, and the crew sit behind it, three abreast under a deep roof."""
    m = new("boiler")
    half, front, back, deck = 26, 6, 31, 35
    tub(m, half, front, back, ABREAST)
    body = m.bones[0]
    roz_lamp(m, -22, 30, 4)
    body.box(-half, SILL, back - 2, half, deck, back, "paint")
    canopy = m.bone("canopy", "body")
    screen(canopy, half, front, deck, (-9, 9))
    side_panes(canopy, half, deck, ((13, 26),))
    for sx in (-1, 1):
        body.box(min(sx * half, sx * (half + 1)), SILL, front, max(sx * half, sx * (half + 1)), deck, front + 5, "paint")
    roof = m.bone("hull_roof", "body")
    roof.box(-29, deck, 1, 29, deck + 2, 32, "trim")
    pc.bevelled_box(roof, -24, deck + 2, 4, 24, deck + 7, 31, 2)
    # The boiler: a round barrel in fins, with brass at both ends, on a firebox as wide as the frame.
    barrel = m.bone("hull_boiler", "body")
    cy = 28
    pc.slab(barrel, -14, 20, 11, "iron", "frame", cy=cy)
    pc.slab(barrel, -13, 2, 14.5, "brass", "brass", cy=cy)
    for z in range(-10, 4, 3):
        pc.slab(barrel, z, 1, 14.5, "fin", "fin", cy=cy)
    barrel.box(-4, 38, -4, 4, 43, 3, "brass")
    barrel.box(-5, 42, -5, 5, 43, 4, "iron")
    pc.bevelled_box(barrel, -23, 9, -13, 23, 18, 7, 2)
    barrel.box(-23.5, 17, -13.5, 23.5, 18, -11.5, "hazard")
    for sx in (-1, 1):
        x0, x1 = sorted((sx * 16, sx * 24))
        for z in (-10, -2):
            barrel.box(x0, 18, z, x1, 23, z + 6, "tile")
        x0, x1 = sorted((sx * 26, sx * 31))
        barrel.box(x0, 11, -14, x1, 16, 6, "tank")
    pc.arm_lamps(m, half, 1)
    hatch = m.bone("hatch", "body")
    for x in (-16, 0, 16):
        hatch.box(x - 3, 42, 16, x + 3, 43, 21, "brass")
    exhaust = m.bone("exhaust", "body")
    for x in (-23, 18):
        exhaust.box(x, 42, 24, x + 5, 45, 29, "exhaust")
        exhaust.box(x - 0.5, 45, 23.5, x + 5.5, 46, 29.5, "frame")
    rotor(m, 12, 42, 45, 24)
    wheels = ((-9, 6), (0, 6), (9, 6), (18, 6), (27, 6))
    pc.track(m, "l", "body", half, 31, -14, 32, 9, wheels)
    pc.track(m, "r", "body", -31, -half, -14, 32, 9, wheels)
    fender = m.bone("fender", "body")
    for sx in (-1, 1):
        x0, x1 = sorted((sx * (half - 1), sx * 31))
        fender.box(x0, 9, -15, x1, 10, 32, "paint")
        x0, x1 = sorted((sx * 30, sx * 31))
        fender.box(x0, 10, -15, x1, 11, 32, "trim")
    return drills(m)


def foot(m, side, sx, z):
    """One of four tracks: a belt in a triangle round a sprocket, on an arm of its own."""
    name = f"{side}{'f' if z < 0 else 'b'}"
    tread = m.bone(f"tread_{name}", "body")
    x0, x1 = sorted((sx * 21, sx * 30))
    for low, high, reach in ((1, 5, 13), (5, 9, 11), (9, 13, 8), (13, 17, 5)):
        tread.box(x0, low, z - reach, x1, high, z + reach, "rubber")
    links = m.bone(f"links_{name}", tread.name)
    for n in range(-12, 11, 3):
        links.box(x0, 0, z + n, x1, 1, z + n + 2, "frame")
    outer = 30.5 if sx > 0 else -30.5
    for n, (y, dz, size) in enumerate(((5, -8, 6), (5, 0, 5), (5, 8, 6), (12, 0, 7))):
        bone = m.bone(f"wheel_{name}{n + 1}", tread.name, (outer, y, z + dz))
        pc.road_wheel(bone, outer, y, z + dz, 1, size)
    guard = m.bone(f"fender_{name}", "body")
    guard.box(x0, 18, z - 8, x1, 20, z + 8, "tile")
    for dz in (-1, 1):
        guard.centred((x0 + x1) / 2, 15.2, z + dz * 10.8, 9, 2, 8, "tile", (dz * 42, 0, 0))
    arm = m.bone(f"strut_{name}", "body")
    x0, x1 = sorted((sx * 17, sx * 24))
    arm.box(x0, 12, z - 2, x1, 16, z + 2, "brass")


def feet():
    """C: four feet. Each corner stands on a track of its own, the cab hangs glazed between them, and copper sails carry off the heat."""
    m = new("feet")
    half, front, back = CAB
    deck = 33
    tub(m, half, front, back, ROWS)
    body = m.bones[0]
    roz_lamp(m, -20, 24, -11)
    body.box(-half, SILL, back - 2, half, deck, back, "paint")
    canopy = m.bone("canopy", "body")
    screen(canopy, half, front, deck, (0,))
    side_panes(canopy, half, deck, ((-5, 8), (12, 27)))
    roof = m.bone("hull_roof", "body")
    roof.box(-half - 1, deck, front - 2, half + 1, deck + 1, 32, "trim")
    pc.bevelled_box(roof, -half + 1, deck + 1, front, half - 1, deck + 6, 31, 2)
    body.box(-12, 19, 31, 12, 30, 32, "grille")
    # The sails: plates of copper across the wind along each side of the roof, tallest in the middle, on a rail.
    for sx in (-1, 1):
        x0, x1 = sorted((sx * 18, sx * 30))
        for n, top in enumerate((38, 41, 43, 43, 43, 41, 38)):
            z = -5 + 5 * n
            roof.box(x0, 27, z, x1, top, z + 1, "fin")
        x0, x1 = sorted((sx * 21, sx * 23))
        roof.box(x0, 29, -7, x1, 31, 28, "brass")
        x0, x1 = sorted((sx * 26, sx * 28))
        roof.box(x0, 29, -7, x1, 31, 28, "brass")
        for z in (-17, 17):
            foot(m, "l" if sx > 0 else "r", sx, z)
    lamps = m.bone("lamps", "body")
    for sx in (-1, 1):
        lamps.box(sx * 26 - 1, 20, -20, sx * 26 + 1, 22, -18, "frame")
        pc.caged_lamp(lamps, sx * 26, 25, -20)
    hatch = m.bone("hatch", "body")
    for x in (-8.5, 8.5):
        for z in (3, 18):
            hatch.box(x - 3, deck + 6, z, x + 3, deck + 7, z + 5, "brass")
    exhaust = m.bone("exhaust", "body")
    exhaust.box(-2, deck + 6, 26, 2, 44, 30, "exhaust")
    exhaust.box(-2.5, 44, 25.5, 2.5, 45, 30.5, "frame")
    rotor(m, 14, deck + 6, 45, 26)
    return drills(m)


LOOKS = {"shell": shell, "boiler": boiler, "feet": feet}


def build(look):
    """The model of one look and its files, keyed by their path under an assets directory."""
    m = LOOKS[look]()
    pc.check_model(m)
    pc.pack(m)
    base, glow = pc.paint_model(m)
    worn, _ = pc.paint_model(m, "scorched")
    skin = f"textures/entity/pod/{m.name}"
    file = {
        "model": f"deepcharter:pod/{m.name}",
        "texture": f"deepcharter:{skin}.png",
        "glow": "lit",
        "paint": f"deepcharter:{skin}_paint.png",
        "cutters": {str(tier): name for tier, name in enumerate(pc.CUTTERS)},
        "wreck": {"texture": f"deepcharter:{skin}_wreck.png", "glow": "always", "hide": ["rotor"]},
    }
    return m, {
        f"geckolib/models/pod/{m.name}.geo.json": pc.geo_json(m).encode(),
        f"pod/{m.name}.json": json.dumps(file, indent="\t").encode(),
        f"{skin}.png": base.png(),
        f"{skin}_glowmask.png": glow.png(),
        f"{skin}_paint.png": pc.paint_mask(m, base).png(),
        f"{skin}_hot.png": pc.hot_mask(m, base).png(),
        f"{skin}_wreck.png": worn.png(),
        f"{skin}_wreck_glowmask.png": pc.wreck_glow(m, glow, "scorched").png(),
    }


def main(argv):
    if len(argv) != 1:
        print("usage: tools/py tools/crawler_looks.py <assets dir>", file=sys.stderr)
        return 2
    for look in LOOKS:
        m, files = build(look)
        print(pc.describe(m))
        for name, data in files.items():
            path = Path(argv[0]) / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
