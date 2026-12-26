"""The chain: eight pale vertebrae on glowing filaments, 0.55 blocks across at the head and tapering to a third of that
at the tail, about 3.5 blocks long in a loose S, with a toothed, eyeless maw at its head and two hooked feelers.

Each link is a spindle of two boxes twisted on one another, an octagonal prism along the chain, between two thin
ribbed rings, so that a string of them reads as a spine and not as blobs. A faint halo, small and steep, keeps a link
a point of light at range without washing out the form.

Every joint (`bulb_<i>`) is a bone of the one before, so a wave runs down the chain and no link can leave its filament.
What is drawn at a joint hangs from it in bones of its own, the link (`link_<i>`), its halo and the filament to the next,
so that a link swells or pops without the rest of the chain. No keyframe is written by hand for the shape at rest: the
motion says which way each link runs on in the world, so another shape needs no new keys.
"""
import math

from drifter_forms import kit
from drifter_forms.kit import Cube
from stable_floats import stable

IDENT = "chain"
# The box round the middle of the string in blocks, and what of the model hangs below it (`DrifterTuning.Body`).
BOX = kit.Box(1.2, 1.2, 1.03)
SEED = 3301
SIZE = 512
BULBS = 8
HEAD_RADIUS = 4.6
TAIL_RADIUS = 1.6
SKIN = (176, 204, 232)
CORE = (206, 232, 255)
COLD = (170, 220, 255)
DARK = (14, 20, 30)
FEELER_RUNS = (9.0, 8.5, 7.0)
FEELER_WIDTHS = (1.4, 1.05, 0.8)
# Drawn, the chain runs straight back and a little down from its head.
TAUT = kit.unit((0.0, -0.3, 1.0))
# How large a full swell makes the whole chain; and the size each link and each halo in it grows to as the light passes,
# and the one it keeps: a link smaller than at rest, in a chain drawn wider apart, is a light of its own.
GROWN = 1.2
LINK = (1.28, 0.88)
HALO = (1.5, 1.0)
# The shiver before the burst: how long, in ticks, and how wide at the last, in degrees.
SHIVER_TICKS = 10
SHIVER = 9.0
FEELER_TURNS = ((0.85, 0.55, 0.15), (0.55, 0.3, -0.25), (-0.15, -0.8, -0.7))


def centre(i):
    """Where link i is at rest: from the head, high and forward, back and down along a loose S."""
    s = i / (BULBS - 1)
    return (9.0 * math.sin(2 * math.pi * s), 44.0 - 36.0 * s, -16.0 + 32.0 * s)


def radius(i):
    return HEAD_RADIUS + (TAIL_RADIUS - HEAD_RADIUS) * math.pow(i / (BULBS - 1), 0.85)


def axis(i):
    """The direction the chain runs at link i, towards the tail."""
    a, b = centre(max(0, i - 1)), centre(min(BULBS - 1, i + 1))
    return kit.unit(kit.sub(b, a))


def length(i):
    return radius(i) * (1.9 if i == 0 else 1.5)


def paint_link(t):
    swirl = kit.fbm(t.x * 0.35, t.y * 0.35, t.z * 0.35, SEED)
    lit = 0.5 + 0.35 * t.ny + 0.25 * (swirl - 0.5)
    colour = kit.mix((80, 104, 138), SKIN, lit)
    # The ends of a spindle glow where the filament joins it.
    ends = max(abs(2 * t.fv - 1) - 0.8, 0.0) * 5
    return (*colour, 255), (*kit.mix(COLD, CORE, ends), 115 + 70 * swirl + 70 * ends)


def paint_ring(t):
    """A thin ribbed ring: an annulus with a notched outer edge, lit along its edges."""
    x, y = 2 * t.fu - 1, 2 * t.fv - 1
    # Stable: a texel of the ring can lie exactly on one of these edges.
    d = stable(math.hypot(x, y))
    spike = stable(0.84 + 0.16 * (0.5 + 0.5 * math.cos(math.atan2(y, x) * 8)))
    if d > spike or d < 0.52:
        return (0, 0, 0, 0), None
    rim = d > spike - 0.2 or d < 0.66
    return (*kit.mix((110, 140, 178), SKIN, 0.7 if rim else 0.2), 255), (*kit.mix(COLD, CORE, 0.5), 230 if rim else 40)


def paint_filament(_t):
    return (150, 200, 245, 255), (*COLD, 160)


def halo_painter(strength):
    def paint(t):
        d = math.hypot(2 * t.fu - 1, 2 * t.fv - 1)
        fall = math.pow(max(0.0, 1 - d), 2.4)
        return (*COLD, 0), (*kit.mix(COLD, CORE, fall), strength * fall)

    return paint


def paint_maw(t):
    """The mouth, seen end on: a black throat ringed by teeth that interlock, and no eye anywhere."""
    x, y = 2 * t.fu - 1, 2 * t.fv - 1
    d = math.hypot(x, y)
    tooth = 0.5 + 0.5 * math.cos(math.atan2(y, x) * 7)
    if d > 0.98:
        return (0, 0, 0, 0), None
    if d < 0.5 + 0.22 * tooth:
        return (*DARK, 255), None
    if d > 0.64 + 0.34 * tooth:
        return (*kit.mix((90, 112, 150), SKIN, 0.4), 255), (*COLD, 60)
    return (*kit.mix(SKIN, CORE, 0.7), 255), (*CORE, 240)


def paint_jaw(t):
    return (*kit.mix((150, 176, 210), CORE, t.fv), 255), (*COLD, 90 + 160 * t.fv * t.fv)


def feeler_painter(k):
    def paint(t):
        if k == 2 and t.fv > 0.55:
            return (*CORE, 255), (*CORE, 255)
        return (*kit.mix((110, 140, 178), SKIN, t.fv), 255), (*COLD, 120 if t.fv < 0.1 else 70)

    return paint


def add_link(model, i):
    name = f"link_{i}"
    c, r, a = centre(i), radius(i), axis(i)
    model.bone(f"bulb_{i}", f"bulb_{i - 1}" if i else "root", c)
    model.bone(name, f"bulb_{i}", c)
    run = length(i)
    # The second box is a little shorter, so that its ends do not lie in the ends of the first.
    for twist, tall in ((0.0, run), (45.0, run - 2 * kit.LEAF)):
        model.add(
            name,
            Cube((c[0] - r * 0.55, c[1] - tall / 2, c[2] - r * 0.55), (r * 1.1, tall, r * 1.1), paint_link, kit.aim_twisted(a, twist), c, 3.0),
        )
    for side in (-1, 1):
        p = kit.add(c, kit.scale(a, side * run * 0.62))
        size = r * 3.0
        model.add(name, Cube.flat(p, size, size, kit.aim(a), paint_ring, 3.0))


def add_filament(model, i):
    """From inside link i to inside the next one, so near their middles that both ends stay inside however a link turns
    or shrinks."""
    a, b = centre(i), centre(i + 1)
    start = kit.add(a, kit.scale(axis(i), 0.45 * radius(i)))
    end = kit.sub(b, kit.scale(axis(i + 1), 0.45 * radius(i + 1)))
    direction = kit.sub(end, start)
    run = kit.length(direction)
    mid = kit.scale(kit.add(start, end), 0.5)
    model.bone(f"string_{i}", f"bulb_{i}", a)
    model.add(f"string_{i}", Cube.strut(mid, run, 0.9, kit.aim(direction), paint_filament))


def add_halo(model, i):
    c, r = centre(i), radius(i)
    size = 4.0 * r
    strength = 130 - 10 * i / (BULBS - 1)
    model.bone(f"halo_{i}", f"bulb_{i}", c)
    for turn in (0.0, 90.0):
        model.add(f"halo_{i}", Cube.plane(c, size, size, (0.0, turn, 0.0), halo_painter(strength), 3.0))


def head_frame():
    """The head's forward direction and the two directions at right angles to it, sideways and up."""
    forward = kit.unit(kit.sub(centre(0), centre(1)))
    side = kit.unit(kit.cross((0.0, 1.0, 0.0), forward))
    up = kit.cross(forward, side)
    return forward, side, up


def add_head(model):
    forward, side, up = head_frame()
    head, r = centre(0), radius(0)
    mouth = kit.add(head, kit.scale(forward, length(0) / 2 + 0.7))
    model.add("link_0", Cube.flat(mouth, r * 3.2, r * 3.2, kit.aim(forward), paint_maw, 4.0))
    # Two hooked jaws that close on the maw from either side, the veil of the old chain's name.
    model.bone("veil", "link_0", mouth)
    for sign in (-1, 1):
        base = kit.add(mouth, kit.scale(side, sign * r * 1.05))
        tip_dir = kit.unit(kit.add(kit.scale(forward, 0.8), kit.scale(side, -sign * 0.45)))
        run = r * 2.2
        centre_ = kit.add(base, kit.scale(tip_dir, run / 2))
        model.add("veil", Cube.strut(centre_, run, 1.4, kit.aim(tip_dir), paint_jaw))
    for sign in (-1, 1):
        parent, start = "link_0", kit.add(kit.add(head, kit.scale(forward, length(0) * 0.35)), kit.scale(side, sign * r * 1.1))
        for k, (fwd, lat, dn) in enumerate(FEELER_TURNS):
            direction = kit.unit(kit.add(kit.add(kit.scale(forward, fwd), kit.scale(side, sign * lat)), kit.scale(up, dn)))
            run, width = FEELER_RUNS[k], FEELER_WIDTHS[k]
            end = kit.add(start, kit.scale(direction, run))
            mid = kit.scale(kit.add(start, end), 0.5)
            name = f"feeler_{'lr'[(sign + 1) // 2]}_{'abc'[k]}"
            model.bone(name, parent, start)
            model.add(name, Cube.strut(mid, run, width, kit.aim(direction), feeler_painter(k)))
            parent, start = name, end


def build():
    model = kit.Model(IDENT, SIZE, (3, 4, 1.4), BOX.hang * 16)
    # The root turns and grows about the middle of the string.
    model.bone("root", None, (0, 26.0, 0))
    model.bone(kit.GLOW, "root", (0, 0, 0))
    model.bone(kit.LOOPS, "root", (0, 0, 0))
    for i in range(BULBS):
        add_link(model, i)
    for i in range(BULBS - 1):
        add_filament(model, i)
    add_head(model)
    # The halos last: the translucent planes blend over what is behind them.
    for i in range(BULBS):
        add_halo(model, i)
    return model


def run_on(i):
    """The way the chain runs on from link i at rest, and how far it is to the next one; the last goes on as it came."""
    a, b = (centre(i), centre(i + 1)) if i < BULBS - 1 else (centre(i - 1), centre(i))
    step = kit.sub(b, a)
    return kit.unit(step), kit.length(step)


def carry(a, b):
    """The least turn that carries the direction `a` onto `b`, as a matrix."""
    v, c = kit.cross(a, b), sum(p * q for p, q in zip(a, b))
    k = 1 / (1 + c)
    x, y, z = v
    return (
        (c + k * x * x, k * x * y - z, k * x * z + y),
        (k * x * y + z, c + k * y * y, k * y * z - x),
        (k * x * z - y, k * y * z + x, c + k * z * z),
    )


def swung(way, aside, up):
    """The direction `way` swung `aside` degrees round and `up` degrees up."""
    x, y, z = way
    flat, yaw = math.hypot(x, z), math.atan2(x, z) + math.radians(aside)
    pitch = math.atan2(y, flat) + math.radians(up)
    return (math.cos(pitch) * math.sin(yaw), math.sin(pitch), math.cos(pitch) * math.cos(yaw))


def ways(pull=0.0, wave=None):
    """The way each link runs on: at rest, or `pull` of the way to taut. `wave` is the moment of a turn, degrees aside and
    degrees up: it starts at the head, is one whole chain long and swings wider towards the tail."""
    held = []
    for i in range(BULBS):
        way = kit.unit(tuple(kit.lerp(a, b, pull) for a, b in zip(run_on(i)[0], TAUT)))
        if wave:
            u, aside, up = wave
            phase, wide = 2 * math.pi * (u - i / BULBS), 0.45 + 0.55 * i / (BULBS - 1)
            way = swung(way, aside * wide * math.sin(phase), up * wide * math.cos(phase))
        held.append(way)
    return held


def turned(i, held):
    """The keyframe of joint i when the links run `held`: it turns with the joint before it, so only what it turns
    further."""
    mine = carry(run_on(i)[0], held[i])
    if i:
        before = tuple(zip(*carry(run_on(i - 1)[0], held[i - 1])))
        mine = kit.matmul(before, mine)
    return tuple(a * s for a, s in zip(kit.euler(mine), kit.TURN))


def middle(held):
    """The middle of the chain, from its head, when the links run `held`."""
    at, total = (0.0, 0.0, 0.0), (0.0, 0.0, 0.0)
    for i in range(BULBS - 1):
        at = kit.add(at, kit.scale(held[i], run_on(i)[1]))
        total = kit.add(total, at)
    return kit.scale(total, 1 / BULBS)


def centred(held):
    """How far the root moves so that the middle of the chain stays where it is at rest, in its box."""
    return kit.sub(middle(ways()), middle(held))


def feelers():
    for side, sign in (("l", 1), ("r", -1)):
        for k in range(3):
            yield f"feeler_{side}_{'abc'[k]}", sign, k


def animations(period, pull, aside, up, bob, flap):
    """A wave that travels from the head to the tail while the middle of the chain stays where the box is."""

    def over(values):
        return kit.loop(period, lambda a: values(kit.turns(a)), steps=16)

    def held(u):
        return ways(pull, (u, aside, up))

    bones = {"root": {"position": over(lambda u: kit.add(centred(held(u)), (0.0, bob * math.sin(2 * math.pi * u), 0.0)))}}
    for i in range(BULBS):
        bones[f"bulb_{i}"] = {"rotation": over(lambda u, i=i: turned(i, held(u)))}
    bones["veil"] = {"rotation": over(lambda u: (flap * max(0.0, math.sin(2 * math.pi * (u - 0.2))), 0, 0))}
    for name, sign, k in feelers():

        def feel(u, k=k, sign=sign):
            a = 2 * math.pi * (u + 0.1 + 0.1 * k)
            return (1.4 * flap * math.sin(a), 0, 1.6 * sign * flap * math.sin(a + 0.8))

        bones[name] = {"rotation": over(feel)}
    return kit.animation(period, bones)


def lit(t, i, most, left):
    """The size of link i, or of its halo, at t of the swell: a bulge of light runs down the chain, from the head, which
    shows it from the first tick. A link grows to `most` as it passes and keeps `left`, so that at the end each is a light
    of its own."""
    start = 0.09 * i
    up = kit.smooth((t - start) / 0.2) if i else min(1.0, t / 0.2)
    return kit.lerp(kit.lerp(1, most, up), left, kit.smooth((t - start - 0.2) / 0.17))


def shiver(i):
    """The keyframes of joint i in a swell: it holds still, and in the last half second it shivers, wider and wider, each
    link against the next, so that the burst is seen to come."""
    frames = {"0.000": [0.0, 0.0, 0.0]}
    for tick in range(SHIVER_TICKS + 1):
        wide = SHIVER * tick / SHIVER_TICKS * (-1 if i % 2 else 1) * math.sin(math.pi * tick / 2)
        frames[f"{kit.SWELL_SECONDS - (SHIVER_TICKS - tick) / 20:.3f}"] = [round(stable(v), 4) + 0.0 for v in (0.5 * wide, wide, 0.0)]
    return frames


def swell():
    """The wave stops and the chain recoils into its S; then light runs down it, link after link, while the whole of it
    grows. At the last it shivers."""
    seconds = kit.SWELL_SECONDS
    bones = {
        kit.LOOPS: {"scale": kit.keys(seconds, lambda t: (1 - kit.smooth(t / 0.1),) * 3)},
        "root": {"scale": kit.keys(seconds, lambda t: (kit.lerp(1, GROWN, kit.swelling(t)),) * 3)},
        "veil": {"rotation": kit.keys(seconds, lambda t: (22 * kit.smooth(t), 0, 0))},
    }
    for i in range(BULBS):
        bones[f"bulb_{i}"] = {"rotation": shiver(i)}
        bones[f"link_{i}"] = {"scale": kit.keys(seconds, lambda t, i=i: (lit(t, i, *LINK),) * 3)}
        bones[f"halo_{i}"] = {"scale": kit.keys(seconds, lambda t, i=i: (lit(t, i, *HALO),) * 3)}
    for name, sign, _ in feelers():
        bones[name] = {"rotation": kit.keys(seconds, lambda t, s=sign: (-6 * kit.smooth(t), 0, -6 * s * kit.smooth(t)))}
    return kit.swell(bones)


def thrown(i, t):
    """Where the burst has thrown link i at t of it, from where it hung: out from the middle of the chain and to one side
    and the other, no two alike, fast at first, then it sinks."""
    way = kit.unit(run_on(i)[0])
    aside = kit.unit(kit.cross(way, (0.0, 1.0, 0.0)))
    along = 2 * i / (BULBS - 1) - 1
    lift = 0.9 * kit.noise(i * 2.3, 5, 0, SEED + 72)
    out = kit.add(kit.scale(way, 0.8 * along), kit.scale(aside, 1.0 if i % 2 else -1.0))
    far = 13 + 9 * kit.noise(i * 1.7, 3, 0, SEED + 71)
    way = kit.unit(kit.add(out, (0.0, lift, 0.0)))
    return kit.add(kit.scale(way, far * (1 - (1 - t) * (1 - t))), (0.0, -7 * t * t, 0.0))


def popping(i):
    """The part of the burst at which link i pops: the head a tick after the filaments snap, the next a tick later."""
    return (i + 1) / kit.BURST_TICKS


def burst():
    """The filaments are gone in the first tick and the links fly apart. From the head down, a tick apart, each swells
    once more and is gone, and lets out a puff where it was."""
    seconds = kit.BURST_SECONDS

    def left(t, i, puffed):
        """The size of link i, which grows by `puffed` up to its pop and is gone a tick later."""
        return kit.lerp(1, 1 + puffed, t / popping(i)) if t < popping(i) + 1e-6 else 0.0

    bones = {}
    for i in range(BULBS):
        # A joint moves with the one before: only what it is thrown further.
        bones[f"bulb_{i}"] = {
            "position": kit.keys(seconds, lambda t, i=i: kit.sub(thrown(i, t), thrown(i - 1, t)) if i else thrown(0, t))
        }
        bones[f"link_{i}"] = {"scale": kit.keys(seconds, lambda t, i=i: (left(t, i, 0.3),) * 3)}
        bones[f"halo_{i}"] = {"scale": kit.keys(seconds, lambda t, i=i: (left(t, i, 0.15),) * 3)}
        if i < BULBS - 1:
            bones[f"string_{i}"] = {"scale": kit.keys(seconds, lambda t: (1.0 if t == 0 else 0.0,) * 3)}
    puffs = {seconds * popping(i): f"bulb_{i}" for i in range(BULBS)}
    return kit.burst(bones, solid_until=0.9, light_until=0.8, puffs=puffs)


def files():
    idle = animations(3.6, 0.0, 24.0, 12.0, 0.9, 6.0)
    drawn = animations(1.6, 0.85, 11.0, 6.0, 1.2, 12.0)
    return build(), kit.animations_json(IDENT, idle, drawn, swell(), burst())
