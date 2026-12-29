"""Every sound the mod ships, as a recipe: a function that makes a Clip from nothing but arithmetic and a fixed seed.

soundgen.py renders each recipe, hashes its PCM into manifest.json and encodes it to
src/main/resources/assets/deepcharter/sounds/<name>.ogg. The names are the paths `sounds.json` points at. The sounds are original: no
sample, no recording and nothing of the original game's audio is an input (docs/design/art-direction.md section 9).

A loop (a name ending `_loop`) closes on itself: its tones have a whole number of cycles over the loop (`cycles`) and its noise is
crossfaded at the seam (`dsp.loopify`).
"""
import math
import random
from functools import cache

import dsp
from dsp import RATE, Clip

# The Lamp Hymn: a lone reed, seven notes, in semitones above A3. Original; it quotes no hymn. It rises, stalls on the sixth step, then falls
# back to where it began and does not resolve. (The notes and their lengths in beats.)
HYMN = ((0, 1.0), (3, 1.0), (5, 2.0), (2, 1.0), (7, 1.0), (5, 1.5), (0, 3.0))
A3 = 220.0


def cycles(count, length, whole, phase=0.0):
    """A sine with `whole` cycles over `length` seconds."""
    return dsp.sine(count, whole / length, phase)


def _loop(length, voice, mono=False):
    """A loop of `length` seconds: `voice(count, side)` makes one channel, a crossfade longer than the loop. A `mono` loop (one the
    game plays at a place, MONO below) uses side 0 for both channels."""
    extra = dsp.seconds(min(2.0, length / 2))
    count = dsp.seconds(length)
    left = dsp.loopify(voice(count + extra, 0), count)
    right = left if mono else dsp.loopify(voice(count + extra, 1), count)
    return dsp.normalize(Clip(left, list(right)), 0.6)


def _same(signal):
    """One signal in both channels: a sound the game plays at a place (MONO below)."""
    return Clip(list(signal), list(signal))


def _gust(count, length, side):
    """A slow, uneven swell of wind, never still: the sum of three slow cycles, shallow so no gust drowns the pod or the terminals (#2252)."""
    return [
        0.55 + 0.10 * a + 0.06 * b + 0.03 * c
        for a, b, c in zip(
            cycles(count, length, 1, 1.0 + 1.7 * side),
            cycles(count, length, 3, 2.0 - side),
            cycles(count, length, 5, 0.5 + side),
        )
    ]


def surface_loop():
    """Wind over regolith, a hiss of dust in the gusts."""
    length = 24.0

    def voice(count, side):
        rng = random.Random(2490 + side)
        gust = _gust(count, length, side)
        wind = dsp.times(dsp.filt(dsp.noise(rng, count), "lp", 320, 0.7), gust)
        howl = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 540, 10), dsp.times(gust, gust))
        # The low-pass keeps the top soft with either encoder: ffmpeg's native one cuts it by itself, libvorbis does not.
        dust = dsp.filt(dsp.filt(dsp.noise(rng, count), "hp", 4500, 0.7), "lp", 8000, 0.7)
        hiss = dsp.times(dust, [0.1 + g * g for g in gust])
        return dsp.plus(dsp.scale(wind, 1.6), dsp.scale(howl, 5.0), dsp.scale(hiss, 0.35))

    return _loop(length, voice)


def surface_groan():
    """A far metallic groan: a low saw sliding down, ring-modulated into metal, then pushed away into a room."""
    count = dsp.seconds(7.0)
    wobble = cycles(count, 7.0, 9)
    freqs = [f * (1 + 0.012 * w) for f, w in zip(dsp.ramp(count, 62, 51), wobble)]
    saw = [(p / dsp.TAU) % 1.0 * 2 - 1 for p in dsp.phase_of(freqs)]
    swept = dsp.filt(saw, "bp", [300 + 600 * math.sin(math.pi * i / count) for i in range(count)], 5)
    metal = dsp.times(swept, [0.7 + 0.5 * v for v in dsp.sine(count, 233.0)])
    body = dsp.filt(dsp.times(metal, dsp.swell(count, 1.4)), "lp", 1400, 0.7)
    return dsp.normalize(dsp.widen(dsp.reverb(body, 2.5, 0.5), 17), 0.6)


def layer_1_loop():
    """Rock held up by a lamp: sub-bass drones, one pair of tones beating once in ten seconds."""
    length = 20.0

    def voice(count, side):
        rng = random.Random(2491 + side)
        breath = [0.8 + 0.2 * v for v in cycles(count, length, 2, 3.0 * side)]
        rumble = dsp.times(
            dsp.filt(dsp.noise(rng, count), "lp", 90, 0.7), [0.6 + 0.4 * v for v in cycles(count, length, 1, side)]
        )
        return dsp.plus(
            dsp.times(dsp.scale(cycles(count, length, 960, 0.9 * side), 0.35), breath),
            dsp.scale(cycles(count, length, 1440, 2.1 * side), 0.35),
            dsp.scale(cycles(count, length, 2880, 0.7 * side), 0.12),
            dsp.scale(cycles(count, length, 1920, 0.0), 0.25),
            dsp.scale(cycles(count, length, 1922, 1.3 * side), 0.25),
            dsp.scale(rumble, 1.8),
            dsp.scale(cycles(count, length, 9600, 0.4 * side), 0.02),
            dsp.scale(cycles(count, length, 9601, 1.1), 0.02),
        )

    return _loop(length, voice)


def layer_2_loop():
    """Lower and slower: a drone a fifth and an octave up, a pair beating once in twenty-four seconds, a thin ringing in the rock. The two
    lowest tones sound again two octaves up, so a small speaker plays some of it (#2304)."""
    length = 24.0

    def voice(count, side):
        rng = random.Random(2492 + side)
        moan = dsp.times(
            dsp.filt(dsp.noise(rng, count), "bp", 150, 3), [0.5 + 0.5 * v * v for v in cycles(count, length, 2, 1.0 + side)]
        )
        return dsp.plus(
            dsp.scale(cycles(count, length, 864, 0.6 * side), 0.4),
            dsp.scale(cycles(count, length, 1296, 1.9 * side), 0.35),
            dsp.scale(cycles(count, length, 3456, 0.6 * side), 0.2),
            dsp.scale(cycles(count, length, 5184, 1.9 * side), 0.175),
            dsp.scale(cycles(count, length, 1440, 0.0), 0.3),
            dsp.scale(cycles(count, length, 1441, 2.2 * side), 0.3),
            dsp.scale(cycles(count, length, 2160, 1.1 * side), 0.12),
            dsp.scale(moan, 4.0),
            dsp.scale(cycles(count, length, 28080, 0.3), 0.012),
            dsp.times(dsp.scale(cycles(count, length, 28083, 1.7 * side), 0.012), [0.5 + 0.5 * v for v in cycles(count, length, 3)]),
        )

    return _loop(length, voice)


def layer_5_loop():
    """The Lattice: a hollow low fifth, and over it five notes of glass that swell and fade each in its own time, so the chord never
    stands still. Partials of struck glass, not of a string: no two are a whole ratio apart."""
    length = 24.0
    glass = ((6336, 1, 0.0), (9384, 2, 2.1), (12744, 1, 4.0), (16152, 3, 1.2), (21528, 2, 5.3))

    def voice(count, side):
        rng = random.Random(2563 + side)
        air = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 210, 4), [0.6 + 0.4 * v for v in cycles(count, length, 1, 2.0 * side)])
        notes = []
        for rank, (tone, swells, at) in enumerate(glass):
            swell = [math.pow(0.5 + 0.5 * v, 2) for v in cycles(count, length, swells, at + 0.8 * side)]
            pair = dsp.plus(cycles(count, length, tone, 0.7 * side), cycles(count, length, tone + 5, 1.3 * side))
            notes.append(dsp.scale(dsp.times(pair, swell), 0.11 / math.pow(rank + 1, 0.7)))
        return dsp.plus(
            dsp.scale(cycles(count, length, 1056, 0.6 * side), 0.35),
            dsp.scale(cycles(count, length, 1585, 1.9 * side), 0.3),
            dsp.scale(cycles(count, length, 3168, 0.6 * side), 0.2),
            dsp.scale(cycles(count, length, 3171, 2.2 * side), 0.2),
            dsp.scale(air, 3.0),
            *notes,
        )

    return _loop(length, voice)


def _furnace(length, seed, beats=0):
    """Layer 6's bed, `length` seconds of it: rock over a fire. A roar with no top to it, two low tones a half step apart that grind on each
    other, and a dull glow an octave and a half up for a small speaker. With `beats`, as many slow double strokes of it, evenly spaced."""

    def voice(count, side):
        rng = random.Random(seed + side)
        breath = [0.7 + 0.3 * v for v in cycles(count, length, 3, 1.7 * side)]
        roar = dsp.times(dsp.filt(dsp.noise(rng, count), "lp", 170, 0.8), breath)
        draught = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 330, 2.5), [0.5 + 0.5 * v for v in cycles(count, length, 2, 2.6 + side)])
        out = dsp.plus(
            dsp.scale(roar, 1.5),
            dsp.scale(draught, 1.3),
            dsp.scale(cycles(count, length, round(41 * length), 0.5 * side), 0.32),
            dsp.scale(cycles(count, length, round(43.5 * length), 1.9 * side), 0.26),
            dsp.scale(cycles(count, length, round(123 * length), 0.8 * side), 0.24),
            dsp.scale(cycles(count, length, round(130.5 * length), 2.3 * side), 0.21),
        )
        if not beats:
            return out
        every = count / beats
        strokes = []
        for i in range(count):
            at = (i % every) / RATE
            strokes.append(sum(w * _stroke(at - start) for start, w in ((0.2, 1.0), (0.75, 0.6))))
        deep = dsp.plus(cycles(count, length, round(54 * length)), dsp.scale(cycles(count, length, round(162 * length)), 0.4))
        return dsp.plus(out, dsp.scale(dsp.times(deep, strokes), 0.8), dsp.times(roar, dsp.scale(strokes, 1.0)))

    return _loop(length, voice)


def _stroke(at):
    """The swell of one stroke `at` seconds after it starts: up in a tenth of a second, gone in one."""
    return 0.0 if at < 0 else math.sin(min(at / 0.12, 1.0) * math.pi / 2) * math.exp(-max(0.0, at - 0.12) / 0.28)


def layer_6_loop():
    """The Magma Belt: a furnace behind the wall, that nobody tends."""
    return _furnace(24.0, 2717)


def layer_6_pulse_loop():
    """The Arteries: the same fire with a pulse in it, twelve to the minute, as the rivers' light has."""
    return _furnace(25.0, 2718, beats=5)


def _creak(seed, length, freqs, rates, q, mono=False):
    """A creak: sparse stick-slip pulses, rung by a narrow band that slides, swelling and fading. A `mono` one is also played at a place
    (MONO below)."""
    rng = random.Random(seed)
    count = dsp.seconds(length)
    phase = 0.0
    pulses = []
    for rate in dsp.ramp(count, *rates):
        phase += rate / RATE
        if phase >= 1.0:
            phase -= 1.0
            pulses.append(0.4 + 0.6 * rng.random())
        else:
            pulses.append(0.0)
    ring = dsp.times(dsp.filt(pulses, "bp", dsp.ramp(count, *freqs), q), dsp.swell(count, 1.5))
    roomed = dsp.reverb(ring, 1.5, 0.3)
    return dsp.normalize(_same(roomed) if mono else dsp.widen(roomed, 11), 0.6)


def layer_1_creak():
    # Also the lampless figure's approach (creature.approach), played where the figure stands.
    return _creak(2493, 3.0, (300, 180), (45, 18), 12, mono=True)


def layer_2_creak():
    return _creak(2494, 4.5, (210, 110), (26, 9), 14)


def layer_5_chime():
    """One far crystal answering another: two notes of glass, the second lower, each a struck tone that rings long in a hall."""
    count = dsp.seconds(6.0)
    out = [0.0] * count
    for at, freq, strength in ((0.0, 987.0, 0.7), (1.3, 739.0, 1.0)):
        start = dsp.seconds(at)
        span = count - start
        for ratio, weight, tau in ((1.0, 1.0, 1.6), (2.32, 0.3, 0.7), (0.5, 0.35, 2.0)):
            tone = dsp.times(dsp.sine(span, freq * ratio), dsp.decay(span, tau))
            for i, v in enumerate(tone):
                out[start + i] += v * weight * strength * min(1.0, i / dsp.seconds(0.03))
    far = dsp.filt(out, "lp", 1900, 0.7)
    return dsp.normalize(dsp.widen(dsp.reverb(dsp.fade(far, 0.0, 1.0), 4.0, 0.55), 19), 0.6)


def _thump(rng, count, freq, tau):
    """A dull knock: a low tone that drops in pitch as it dies, and a short muffled click."""
    pitch = [freq * (1 + 0.5 * math.exp(-i / RATE / 0.03)) for i in range(count)]
    body = [math.sin(p) for p in dsp.phase_of(pitch)]
    click = dsp.times(dsp.filt(dsp.noise(rng, count), "lp", 500, 0.7), dsp.decay(count, 0.02))
    return dsp.times(dsp.plus(body, dsp.scale(click, 1.5)), dsp.decay(count, tau))


def _knock(seed, hits, freq, tau, tail):
    """Knocks at the given times (seconds) and strengths, in a dark room."""
    rng = random.Random(seed)
    count = dsp.seconds(hits[-1][0] + 4 * tau)
    out = [0.0] * count
    for at, strength in hits:
        start = dsp.seconds(at)
        thump = _thump(rng, count - start, freq, tau)
        for i, v in enumerate(thump):
            out[start + i] += v * strength
    return dsp.normalize(dsp.widen(dsp.reverb(out, tail, 0.35), 9), 0.7)


def layer_1_knock():
    return _knock(2495, ((0.0, 1.0), (0.55, 0.7), (1.15, 0.85)), 130, 0.18, 1.2)


def layer_2_knock():
    return _knock(2496, ((0.0, 1.0), (1.4, 0.9)), 78, 0.3, 2.5)


# How each depth plays the hymn. A seconds-per-beat that grows with depth is "slower"; the rest is "more distorted":
# pitch drift (cents), tape wobble (depth, Hz), tanh drive, bit depth and sample hold, the lowpass, and the room.
HYMNS = {
    "colony": dict(beat=0.8, shift=0, drift=0, wobble=(0.002, 5.0), drive=1.2, bits=16, hold=1, lp=3200, tail=2.0, wet=0.3),
    "layer_1": dict(beat=1.2, shift=0, drift=18, wobble=(0.006, 0.7), drive=3.0, bits=9, hold=2, lp=2400, tail=3.0, wet=0.4),
    "layer_2": dict(beat=1.75, shift=-1, drift=40, wobble=(0.015, 0.45), drive=7.0, bits=6, hold=3, lp=1700, tail=4.5, wet=0.5),
}


def _hymn(seed, play, notes=HYMN):
    """The motif (or the opening `notes` of it) played on one reed, then bent by how deep it is."""
    rng = random.Random(seed)
    sin = math.sin
    harmonic_weights = [(h, math.pow(h, 1.1)) for h in range(1, 9)]
    beat = play["beat"]
    length = sum(beats for _, beats in notes) * beat + 0.5
    count = dsp.seconds(length)
    depth, rate = play["wobble"]
    wobble = [depth * v for v in dsp.sine(count, rate)]
    out = [0.0] * count
    at = 0.0
    for step, beats in notes:
        cents = play["shift"] * 100 + rng.uniform(-1, 1) * play["drift"]
        freq = A3 * math.pow(2, (step * 100 + cents) / 1200)
        start = dsp.seconds(at)
        span = min(dsp.seconds(beats * beat + 0.35), count - start)
        phases = dsp.phase_of([freq * (1 + wobble[start + i]) for i in range(span)])
        breath = dsp.filt(dsp.noise(rng, span), "bp", 1800, 1.0)
        for i, p in enumerate(phases):
            reed = sum([sin(h * p) / weight for h, weight in harmonic_weights])
            held = min(1.0, i / dsp.seconds(0.1)) * min(1.0, (span - i) / dsp.seconds(0.35))
            out[start + i] += (reed + 0.08 * breath[i]) * held
        at += beats * beat
    bent = dsp.crush(dsp.shape(dsp.scale(out, 0.25), play["drive"]), play["bits"], play["hold"])
    soft = dsp.filt(bent, "lp", play["lp"], 0.7)
    return dsp.normalize(dsp.widen(dsp.reverb(dsp.fade(soft, 0.02, 0.4), play["tail"], play["wet"]), 23), 0.6)


def hymn_colony():
    return _hymn(2497, HYMNS["colony"])


def hymn_layer_1():
    return _hymn(2498, HYMNS["layer_1"])


def hymn_layer_2():
    return _hymn(2499, HYMNS["layer_2"])


def hymn_convoy():
    """Convoy Nine (#2550): five voices on the hymn, each a little late and a little off the others, through water. They have sung it for 38
    years and are in no hurry. Played at the convoy's head, so it is mono."""
    rng = random.Random(2550)
    beat = 1.15
    count = dsp.seconds(sum(beats for _, beats in HYMN) * beat + 1.0)
    out = [0.0] * count
    # Two men, two women an octave over them, and one between: each a hum with few overtones.
    for octave, level in ((0, 1.0), (0, 0.8), (1, 0.45), (1, 0.4), (0, 0.7)):
        late = rng.uniform(0.0, 0.16)
        off = rng.uniform(-22, 22)
        shake = [0.004 * v for v in dsp.sine(count, rng.uniform(4.2, 5.4), rng.uniform(0, 6))]
        at = late
        for step, beats in HYMN:
            freq = A3 * math.pow(2, octave + (step * 100 + off + rng.uniform(-9, 9)) / 1200) / 2
            start = dsp.seconds(at)
            span = min(dsp.seconds(beats * beat + 0.25), count - start)
            phases = dsp.phase_of([freq * (1 + shake[start + i]) for i in range(span)])
            for i, p in enumerate(phases):
                hum = math.sin(p) + 0.5 * math.sin(2 * p) + 0.3 * math.sin(3 * p) + 0.12 * math.sin(4 * p)
                out[start + i] += level * hum * min(1.0, i / dsp.seconds(0.22)) * min(1.0, (span - i) / dsp.seconds(0.4))
            at += beats * beat
    soft = dsp.filt(dsp.scale(out, 0.2), "lp", 900, 0.7)
    sung = dsp.reverb(dsp.fade(soft, 0.1, 0.5), 3.5, 0.45)
    return dsp.normalize(Clip(sung, list(sung)), 0.6)


def hymn_chapter():
    """A handbook chapter is done: the hymn's first three notes on the colony reed, rising and held on the step where the whole motif
    stalls, with a shorter room, so it is over in a little over four seconds."""
    return _hymn(2520, dict(HYMNS["colony"], tail=1.0), notes=((0, 1.0), (3, 1.0), (5, 1.5)))


def _harmonics(count, length, base, top, falloff):
    """A buzzy tone: the harmonics of `base` cycles, each quieter by 1 / h ** falloff."""
    return dsp.plus(*[dsp.scale(cycles(count, length, base * h), 1 / math.pow(h, falloff)) for h in range(1, top + 1)])


def _pulsed(count, length, rate, depth):
    """A gain that beats `rate` times over the loop: the stroke of an engine."""
    return [1 - depth + depth * (0.5 + 0.5 * v) for v in cycles(count, length, rate, 1.5)]


def engine_idle():
    """A slow, soft stroke under the pod's floor."""
    length = 2.0

    def voice(count, side):
        rng = random.Random(2500 + side)
        body = dsp.times(_harmonics(count, length, 90, 6, 1.0), _pulsed(count, length, 12, 0.5))
        return dsp.plus(body, dsp.scale(dsp.filt(dsp.noise(rng, count), "lp", 200, 0.7), 0.6))

    return _loop(length, voice, mono=True)


def engine_drive():
    """Quicker and higher, with the whine of the rotor drive."""
    length = 2.0

    def voice(count, side):
        rng = random.Random(2502 + side)
        body = dsp.times(_harmonics(count, length, 140, 8, 1.0), _pulsed(count, length, 22, 0.5))
        wash = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 700, 1.0), _pulsed(count, length, 22, 0.4))
        return dsp.plus(body, dsp.scale(wash, 1.2), dsp.scale(cycles(count, length, 840, side), 0.08))

    return _loop(length, voice, mono=True)


def _drill_loop(seed, base, rate, grind):
    """The drill biting rock: a low saw chopped into strokes, and a band of grit that chops with it."""
    length = 1.5

    def voice(count, side):
        rng = random.Random(seed + side)
        chop = _pulsed(count, length, rate, 0.7)
        body = dsp.times(_harmonics(count, length, base, 10, 0.8), chop)
        grit = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", grind, 1.2), chop)
        return dsp.plus(body, dsp.scale(grit, 3.0))

    return _loop(length, voice, mono=True)


def engine_drill_side():
    return _drill_loop(2504, 90, 36, 1100)


def engine_drill_down():
    return _drill_loop(2506, 69, 24, 600)


def rotor():
    """Blades beating the air eleven times a second."""
    length = 1.0

    def voice(count, side):
        rng = random.Random(2508 + side)
        blade = [math.pow(v, 2.5) for v in _pulsed(count, length, 11, 1.0)]
        air = dsp.times(dsp.filt(dsp.noise(rng, count), "lp", 450, 0.7), blade)
        return dsp.plus(
            dsp.scale(air, 3.0),
            dsp.times(dsp.scale(cycles(count, length, 90), 0.4), blade),
            dsp.scale(dsp.filt(dsp.noise(rng, count), "hp", 2000, 0.7), 0.04),
        )

    return _loop(length, voice, mono=True)


def _crunch(seed):
    """Rock giving way under a drill bit: a burst of grit, a low thud and a few stones falling."""
    rng = random.Random(seed)
    count = dsp.seconds(0.4)
    grit = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 1400, 0.9), dsp.decay(count, 0.07))
    dust = dsp.times(dsp.filt(dsp.noise(rng, count), "lp", 250, 0.7), dsp.decay(count, 0.12))
    thud = dsp.times(dsp.sine(count, 80), dsp.decay(count, 0.1))
    stones = [0.0] * count
    for _ in range(4):
        at = dsp.seconds(rng.uniform(0.06, 0.2))
        for i in range(dsp.seconds(0.02)):
            stones[at + i] += rng.uniform(-1, 1) * math.exp(-i / RATE / 0.004)
    return dsp.normalize(
        dsp.widen(dsp.plus(dsp.scale(grit, 2.0), dsp.scale(dust, 2.0), dsp.scale(thud, 0.6), dsp.scale(stones, 0.4)), 7), 0.7
    )


def dig_1():
    return _crunch(2510)


def dig_2():
    return _crunch(2511)


def dig_3():
    return _crunch(2512)


def blocked():
    """A bit ringing on rock it cannot cut: a struck bar, its partials not in tune."""
    rng = random.Random(2513)
    count = dsp.seconds(0.7)
    partials = ((1.0, 1.0, 0.25), (2.76, 0.6, 0.15), (5.4, 0.4, 0.1), (8.93, 0.25, 0.06))
    bar = dsp.plus(*[dsp.times(dsp.scale(dsp.sine(count, 420 * ratio), gain), dsp.decay(count, tau)) for ratio, gain, tau in partials])
    tick = dsp.times(dsp.filt(dsp.noise(rng, count), "hp", 3000, 0.7), dsp.decay(count, 0.004))
    return dsp.normalize(_same(dsp.plus(bar, dsp.scale(tick, 0.5))), 0.7)


def power_on():
    """A relay clicks and the cabinet hums up to speed."""
    rng = random.Random(2514)
    count = dsp.seconds(1.6)
    click = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 2200, 1.2), dsp.decay(count, 0.01))
    hum = dsp.plus(*[dsp.scale(dsp.sine(count, 100 * h), 1 / h) for h in (1, 2, 3)])
    rise = [min(1.0, i / dsp.seconds(0.7)) ** 2 for i in range(count)]
    return dsp.normalize(_same(dsp.plus(dsp.scale(click, 1.5), dsp.times(dsp.scale(hum, 0.3), dsp.fade(rise, 0.0, 0.4)))), 0.6)


def terminal_online():
    """A machine comes online: soft square tones in the terminal's voice (`_blips`) stack upward, a step apart, into a held G major
    chord over the cabinet's hum, and ring away. It opens on 0.7 seconds of quiet, the length of `power_on`'s click and hum-up, so the
    server plays both at once and hears "power on, then chord" without a timer."""
    notes = (392.0, 493.88, 587.33, 783.99)
    step, hold = 0.12, 1.1
    count = dsp.seconds(step * (len(notes) - 1) + hold)
    out = [0.0] * count
    for n, freq in enumerate(notes):
        start = dsp.seconds(step * n)
        span = count - start
        tone = [math.tanh(2 * v) for v in dsp.sine(span, freq)]
        rung = dsp.times(dsp.fade(tone, 0.01, 0.5), dsp.decay(span, 1.5))
        for i, v in enumerate(rung):
            out[start + i] += v
    quiet = [0.0] * dsp.seconds(0.7)
    return dsp.normalize(_same(quiet + dsp.filt(out, "lp", 3500, 0.7)), 0.5)


def town_breaker():
    """The gate breaker going in (#2198): the lever's scrape, a slam of iron on brass with its ring, then the bus bars
    humming up as the town takes the load."""
    rng = random.Random(2198)
    count = dsp.seconds(3.2)
    out = [0.0] * count
    scrape = dsp.times(dsp.filt(dsp.noise(rng, dsp.seconds(0.18)), "bp", 1400, 2.0), dsp.fade([1.0] * dsp.seconds(0.18), 0.12, 0.02))
    _place(out, 0.0, scrape, 0.35)
    slam = dsp.seconds(1.2)
    thud = dsp.times(dsp.filt(dsp.noise(rng, slam), "lp", 500, 0.8), dsp.decay(slam, 0.05))
    _place(out, 0.18, thud, 2.2)
    _place(out, 0.18, _brass(slam, 180, ((1.0, 1.0, 0.35), (2.76, 0.6, 0.2), (5.4, 0.35, 0.09))), 0.7)
    span = count - dsp.seconds(0.3)
    hum = dsp.plus(*[dsp.scale(dsp.sine(span, 50 * h), 1 / h) for h in (1, 2, 3, 4, 6)])
    rise = [min(1.0, i / dsp.seconds(1.8)) ** 2 for i in range(span)]
    _place(out, 0.3, dsp.times(hum, dsp.fade(rise, 0.0, 0.8)), 0.45)
    return dsp.normalize(_same(out), 0.7)


def town_lamps():
    """A bank of lamps coming on: a heavy relay, then the filaments ringing as they heat."""
    rng = random.Random(2199)
    count = dsp.seconds(0.6)
    out = [0.0] * count
    thud = dsp.times(dsp.filt(dsp.noise(rng, count), "lp", 700, 0.9), dsp.decay(count, 0.025))
    click = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 2400, 1.3), dsp.decay(count, 0.006))
    _place(out, 0.0, thud, 1.6)
    _place(out, 0.0, click, 0.8)
    _place(out, 0.03, _brass(count - dsp.seconds(0.03), 1180, ((1.0, 1.0, 0.12), (2.3, 0.4, 0.07))), 0.18)
    return dsp.normalize(_same(out), 0.55)


def radio_hal():
    """Hal keying his radio: the relay's click, a breath of band-limited hiss, and two low tones close together."""
    rng = random.Random(117)
    count = dsp.seconds(0.45)
    out = [0.0] * count
    click = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 1500, 1.2), dsp.decay(count, 0.008))
    hiss = dsp.fade(dsp.filt(dsp.noise(rng, count), "bp", 1200, 0.9), 0.02, 0.2)
    tone = dsp.plus(dsp.sine(count, 392), dsp.sine(count, 398))
    _place(out, 0.0, click, 1.4)
    _place(out, 0.0, hiss, 0.22)
    _place(out, 0.06, dsp.fade(tone[: dsp.seconds(0.2)], 0.02, 0.08), 0.16)
    return dsp.normalize(dsp.widen(out, 5), 0.5)


def terminal_hum():
    """A terminal waiting: a low cabinet hum with soft harmonics over a dark room tone, swelling a little and never still, with
    nothing loud above 1 kHz (#1943)."""
    length = 8.0

    def voice(count, side):
        rng = random.Random(2516 + side)
        hum = dsp.plus(*[dsp.scale(cycles(count, length, 8 * 55 * h, 0.4 * h * side), 1 / h) for h in (1, 2, 3, 4, 5, 6)])
        swell = [0.85 + 0.15 * v for v in cycles(count, length, 1, 1.0 + side)]
        room = dsp.filt(dsp.filt(dsp.noise(rng, count), "lp", 300, 0.7), "lp", 300, 0.7)
        return dsp.filt(dsp.plus(dsp.times(hum, swell), dsp.scale(room, 0.8)), "lp", 900, 0.7)

    return _loop(length, voice)


def _typed(seed, freq):
    """One key of a typewriter: a click, a ring and a thump."""
    rng = random.Random(seed)
    count = dsp.seconds(0.09)
    click = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 2400, 1.5), dsp.decay(count, 0.012))
    ring = dsp.times(dsp.sine(count, freq), dsp.decay(count, 0.02))
    thump = dsp.times(dsp.sine(count, 180), dsp.decay(count, 0.03))
    return dsp.normalize(dsp.widen(dsp.plus(dsp.scale(click, 3.0), dsp.scale(ring, 0.6), dsp.scale(thump, 0.4)), 5), 0.7)


def typewriter_1():
    return _typed(2516, 700)


def typewriter_2():
    return _typed(2517, 780)


def typewriter_3():
    return _typed(2518, 650)


def _blips(notes, hardness):
    """A phrase of soft square tones, (Hz, seconds) each, run together: the terminal's voice."""
    out = []
    for freq, length in notes:
        count = dsp.seconds(length)
        tone = [math.tanh(hardness * v) for v in dsp.sine(count, freq)]
        out += dsp.fade(tone, 0.004, min(0.03, length / 2))
    return dsp.normalize(dsp.widen(dsp.filt(out, "lp", 3500, 0.7), 5), 0.5)


def ui_select():
    return _blips(((660, 0.05), (880, 0.07)), 3)


def ui_hover():
    return _blips(((1320, 0.03),), 3)


def ui_purchase():
    return _blips(((784, 0.06), (1047, 0.06), (1568, 0.12)), 3)


def ui_sale():
    return _blips(((1047, 0.05), (1319, 0.05), (1568, 0.05), (2093, 0.14)), 3)


def ui_error():
    return _blips(((150, 0.18), (110, 0.22)), 8)


def ui_refused():
    return _blips(((220, 0.1), (165, 0.2)), 8)


def _put(out, at, signal, gain=1.0):
    """Adds `signal` into `out` from `at` seconds, cut off where `out` ends."""
    start = dsp.seconds(at)
    for i, v in enumerate(signal[: max(0, len(out) - start)]):
        out[start + i] += v * gain


def _soft(count, attack):
    """A gain that rises over the first `attack` seconds, so a hit has no click at its start."""
    head = dsp.seconds(attack)
    return [min(1.0, i / head) for i in range(count)]


def _hit(signal, tau, attack):
    """`signal` dying away with time constant `tau` after a soft start."""
    return dsp.times(dsp.times(signal, dsp.decay(len(signal), tau)), _soft(len(signal), attack))


def _stone(rng, freq, tau):
    """One stone: a dull ringing that dies at once, a little grit in it."""
    count = dsp.seconds(6 * tau)
    grit = dsp.filt(dsp.noise(rng, count), "lp", 2200, 0.7)
    body = [a + 0.5 * b for a, b in zip(dsp.sine(count, freq), grit)]
    return _hit(body, tau, 0.002)


def _stones(rng, out, times, band, tau, gain):
    """Stones at the given times (seconds), each at a pitch drawn between `band` Hz and a loudness drawn up to `gain(at)`."""
    low, high = band
    for at in times:
        freq = low * math.pow(high / low, rng.random())
        _put(out, at, _stone(rng, freq, tau * (0.6 + 0.8 * rng.random())), gain(at) * (0.3 + 0.7 * rng.random()))


def _sub(count, start, end, tau, attack):
    """A body blow felt more than heard: a sine sliding from `start` to `end` Hz as it dies, with a soft start."""
    pitch = [end + (start - end) * math.exp(-i / RATE / 0.25) for i in range(count)]
    body = [math.sin(p) for p in dsp.phase_of(pitch)]
    return _hit(body, tau, attack)


def breach_rumble():
    """A crust giving way, in three parts. The rock strains (a low groan that climbs for under a second, dry ticks, creaks), gives (a
    muffled sub-bass fracture and a dry crackle, nothing bright) and the pod falls through (a dark cave, a trickle of debris, one faint hull
    ping, a low dissonant tone that swells and dies into near silence)."""
    rng = random.Random(2520)
    dry = 4.6
    mix = [0.0] * dsp.seconds(dry)
    strain_count = dsp.seconds(1.15)
    held = dsp.seconds(1.0)
    wobble = cycles(strain_count, 1.15, 6)
    freqs = [f * (1 + 0.02 * w) for f, w in zip(dsp.ramp(strain_count, 44, 74), wobble)]
    saw = [(p / dsp.TAU) % 1.0 * 2 - 1 for p in dsp.phase_of(freqs)]
    groan = dsp.filt(saw, "bp", dsp.ramp(strain_count, 110, 320), 3.5)
    load = [math.pow(i / held, 1.8) if i < held else max(0.0, 1 - (i - held) / dsp.seconds(0.15)) for i in range(strain_count)]
    _put(mix, 0.0, dsp.times(groan, load), 2.2)
    _put(mix, 0.1, _creak(2521, 1.0, (260, 150), (30, 12), 10).left, 0.2)
    for at in (0.18, 0.34, 0.41, 0.62, 0.71, 0.83):
        tick = dsp.times(dsp.filt(dsp.noise(rng, dsp.seconds(0.04)), "lp", 1800, 0.7), dsp.decay(dsp.seconds(0.04), 0.006))
        _put(mix, at, tick, 1.6 * (0.5 + rng.random()))
    give = 1.05
    _put(mix, give, _sub(dsp.seconds(2.2), 62, 26, 0.45, 0.012), 1.0)
    thud = dsp.filt(dsp.noise(rng, dsp.seconds(0.9)), "lp", 120, 0.7)
    _put(mix, give, _hit(thud, 0.18, 0.006), 5.0)
    _stones(rng, mix, [give + 0.03 + 0.5 * math.pow(rng.random(), 1.5) for _ in range(14)], (500, 1400), 0.012, lambda at: 0.28)
    cave = dsp.seconds(3.4)
    dark = dsp.filt(dsp.noise(rng, cave), "lp", dsp.ramp(cave, 220, 70), 0.7)
    _put(mix, 1.15, _hit(dark, 1.3, 0.3), 4.0)
    _stones(rng, mix, [1.5 + 2.9 * math.pow(rng.random(), 1.5) for _ in range(55)], (700, 2600), 0.02, lambda at: 0.14 * (1 - (at - 1.5) / 3.2))
    for ratio, gain, tau in ((1.0, 1.0, 0.9), (2.76, 0.5, 0.5), (5.4, 0.3, 0.25)):
        ping = dsp.times(dsp.sine(dsp.seconds(1.8), 640 * ratio), dsp.decay(dsp.seconds(1.8), tau))
        _put(mix, 2.9, dsp.times(ping, _soft(len(ping), 0.002)), 0.06 * gain)
    tone_count = dsp.seconds(3.1)
    tone = dsp.plus(
        dsp.scale(dsp.sine(tone_count, 55.0), 0.5), dsp.scale(dsp.sine(tone_count, 58.3), 0.4), dsp.scale(dsp.sine(tone_count, 77.8), 0.3)
    )
    rise = [math.sin(math.pi * math.pow(i / (tone_count - 1), 0.6)) ** 2 for i in range(tone_count)]
    _put(mix, 1.5, dsp.times(tone, rise), 0.35)
    cavern = dsp.reverb(dsp.filt(mix, "lp", 3000, 0.7), 1.0, 0.4)
    return dsp.normalize(dsp.widen(dsp.fade(cavern, 0.0, 1.0), 19), 0.8)


def cave_in():
    """Rock coming down on a corridor: a muffled thump, a heavy rockfall of blocks and stones, two lesser thuds as the big ones land and
    a thin trickle of debris. Dull throughout; no blast."""
    rng = random.Random(2522)
    dry = 2.7
    mix = [0.0] * dsp.seconds(dry)
    _put(mix, 0.0, _sub(dsp.seconds(1.6), 70, 30, 0.35, 0.01), 1.0)
    thud = dsp.filt(dsp.noise(rng, dsp.seconds(0.6)), "lp", 200, 0.7)
    _put(mix, 0.0, _hit(thud, 0.15, 0.008), 4.0)
    _put(mix, 0.55, _sub(dsp.seconds(1.2), 55, 28, 0.3, 0.01), 0.5)
    _put(mix, 0.95, _sub(dsp.seconds(1.0), 48, 26, 0.25, 0.01), 0.35)
    count = dsp.seconds(2.2)
    rumble = dsp.filt(dsp.noise(rng, count), "lp", dsp.ramp(count, 260, 100), 0.7)
    _put(mix, 0.05, _hit(rumble, 0.8, 0.1), 3.0)
    _stones(rng, mix, [0.04 + 1.9 * math.pow(rng.random(), 1.6) for _ in range(170)], (180, 1400), 0.03, lambda at: 0.4 * (1 - at / 2.2))
    _stones(rng, mix, [0.05 + 0.9 * rng.random() for _ in range(10)], (120, 400), 0.08, lambda at: 0.6)
    _stones(rng, mix, [1.3 + 1.2 * rng.random() for _ in range(40)], (600, 2400), 0.02, lambda at: 0.1 * (1 - (at - 1.3) / 1.3))
    room = dsp.reverb(dsp.filt(mix, "lp", 3500, 0.7), 1.0, 0.3)
    faded = dsp.fade(room, 0.0, 0.9)
    # Pressed a little before it is levelled: its file stays under full scale without the fall losing loudness.
    pressed = dsp.shape(dsp.scale(faded, 1 / dsp.peak(faded)), 0.9)
    return dsp.normalize(_same(pressed), 0.66)


def lander_fall():
    """The crashed lander coming down (#471): a second of steel giving way, faster and faster, then the hull's one heavy landing, its
    plates ringing over each other, and a few late ones settling. Big and dull, with no blast in it."""
    rng = random.Random(4711)
    lands = 1.0  # the last rows go about then (surface/LanderFall)
    mix = [0.0] * dsp.seconds(3.0)
    # The hull groans as it tips, climbing until it lands.
    count = dsp.seconds(lands + 0.15)
    saw = [(p / dsp.TAU) % 1.0 * 2 - 1 for p in dsp.phase_of(dsp.ramp(count, 52, 96))]
    load = [min(1.0, math.pow(i / dsp.seconds(lands), 1.2)) * min(1.0, (count - i) / dsp.seconds(0.15)) for i in range(count)]
    _put(mix, 0.0, dsp.times(dsp.filt(saw, "bp", dsp.ramp(count, 180, 420), 3.0), load), 1.4)

    def plate(at, freq, tau, gain):
        """One plate struck: partials that no bell has, over a knock."""
        length = dsp.seconds(6 * tau)
        ring = _brass(length, freq, ((1.0, 1.0, tau), (1.59, 0.7, tau * 0.7), (2.83, 0.45, tau * 0.45), (4.17, 0.2, tau * 0.25)))
        _put(mix, at, dsp.times(ring, _soft(length, 0.003)), gain)
        _put(mix, at, _hit(dsp.filt(dsp.noise(rng, dsp.seconds(0.12)), "lp", 900, 0.7), 0.02, 0.002), 1.5 * gain)

    at = 0.05
    while at < lands:
        plate(at, rng.uniform(190, 520), rng.uniform(0.03, 0.07), 0.12 + 0.2 * at)
        at += rng.uniform(0.06, 0.16) * (1.3 - at)
    _put(mix, lands, _sub(dsp.seconds(1.6), 74, 30, 0.4, 0.008), 1.3)
    _put(mix, lands, _hit(dsp.filt(dsp.noise(rng, dsp.seconds(0.8)), "lp", 240, 0.7), 0.16, 0.006), 4.5)
    for late, freq, tau, gain in ((0.0, 96, 0.4, 0.55), (0.02, 143, 0.3, 0.45), (0.05, 231, 0.2, 0.35)):
        plate(lands + late, freq, tau, gain)
    for _ in range(16):
        after = 1.5 * math.pow(rng.random(), 1.7)
        plate(lands + 0.08 + after, rng.uniform(170, 620), rng.uniform(0.03, 0.09), 0.26 * (1 - after / 1.7))
    _stones(rng, mix, [lands + 0.05 + 1.3 * math.pow(rng.random(), 1.5) for _ in range(60)], (250, 1300), 0.025, lambda t: 0.22 * (1 - (t - lands) / 1.6))
    plain = dsp.fade(dsp.reverb(dsp.filt(mix, "lp", 3000, 0.7), 0.7, 0.18), 0.0, 0.7)
    return dsp.normalize(Clip(plain, list(plain)), 0.67)


def needle():
    """The gramophone needle jumping back a groove (#1337): a short bright scrape and a thump, each pass of the skip."""
    rng = random.Random(1337)
    count = dsp.seconds(0.25)
    scrape = dsp.times(dsp.filt(dsp.filt(dsp.noise(rng, count), "hp", 400, 0.7), "lp", 6000, 0.7), dsp.decay(count, 0.004))
    thump = dsp.times(dsp.filt(dsp.noise(rng, count), "lp", 500, 0.7), dsp.decay(count, 0.012))
    return dsp.normalize(dsp.widen(dsp.plus(scrape, dsp.scale(thump, 0.6)), 3), 0.7)


def lamp_out():
    """A crewmate's lamp going out (#1337): the switch's two clicks and the filament ticking as it cools."""
    rng = random.Random(1338)
    count = dsp.seconds(0.35)
    out = [0.0] * count
    for at, level in ((0.0, 1.0), (0.045, 0.55), (0.16, 0.12), (0.27, 0.07)):
        start = dsp.seconds(at)
        length = count - start
        click = dsp.times(dsp.filt(dsp.noise(rng, length), "bp", 3200, 1.4), dsp.decay(length, 0.003))
        for i, v in enumerate(click):
            out[start + i] += v * level
    # Mono (MONO below): the lamp plays where the crewmate fell, and Minecraft attenuates and pans mono sounds only.
    return dsp.normalize(dsp.Clip(out, list(out)), 0.6)


def _place(out, at, signal, level):
    """Adds `signal` into `out` from `at` seconds, at `level`; what runs past the end of `out` is cut."""
    start = dsp.seconds(at)
    for i, v in enumerate(signal[: len(out) - start]):
        out[start + i] += v * level


def _brass(count, base, partials):
    """A struck piece of brass: (ratio, gain, tau) partials of `base` Hz, each dying away on its own."""
    return dsp.plus(*[dsp.times(dsp.scale(dsp.sine(count, base * ratio), gain), dsp.decay(count, tau)) for ratio, gain, tau in partials])


def _tick(rng, length, band, tau):
    """One tick of a small mechanism: a bright burst of noise in a narrow band, gone in a few milliseconds."""
    count = dsp.seconds(length)
    return dsp.times(dsp.filt(dsp.noise(rng, count), "bp", band, 2.0), dsp.decay(count, tau))


def _world(out, tail, wet, level=0.65):
    """A sound at a place: a small room, the same signal in both channels (MONO below). At this level its file, 3 dB over it
    (soundgen._encode), stays under full scale."""
    roomed = dsp.fade(dsp.reverb(out, tail, wet), 0.0, tail / 2)
    return dsp.normalize(Clip(roomed, list(roomed)), level)


# A worn desk bell: its partials are a little out of true, as an old brass bell's are.
DESK_BELL = ((1.0, 1.0, 0.3), (2.0, 0.45, 0.2), (2.42, 0.35, 0.15), (3.01, 0.2, 0.1), (4.2, 0.12, 0.06))


def _bulk(count, start, end, wobble):
    """Something as wide as the cavern moves: a low tone that bends from `start` to `end` Hz and folds on itself."""
    return [math.sin(p + 0.9 * math.sin(0.5 * p) + wobble * math.sin(0.13 * p)) for p in dsp.phase_of(dsp.ramp(count, start, end))]


def _throat(rng, count, start, end):
    """The part of its groan that a small speaker plays: the fold of the same tone six times as high, rough and breathy."""
    tone = [math.tanh(2 * v) for v in _bulk(count, 6 * start, 6 * end, 0.6)]
    rough = [0.7 + 0.3 * v for v in dsp.sine(count, 11.0)]
    breath = dsp.scale(dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 8 * start, 8 * end), 2.5), 1.2)
    return dsp.filt(dsp.times(dsp.plus(tone, breath), rough), "lp", 900, 0.7)


def _rush(rng, count, start, end, q=0.9):
    """Water on the move: noise whose band goes from `start` to `end` Hz, uneven as a stream is."""
    swept = dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, start, end), q)
    uneven = [0.75 + 0.15 * a + 0.1 * b for a, b in zip(dsp.sine(count, 1.7), dsp.sine(count, 4.3, 1.0))]
    return dsp.times(swept, uneven)


def undertow_stir():
    """The Undertow wakes (#922): a groan from the bottom of the water, twice, and stones that roll after it."""
    rng = random.Random(9220)
    out = [0.0] * dsp.seconds(5.0)
    for at, start, end, level in ((0.0, 41, 58, 1.0), (2.1, 55, 36, 0.8)):
        count = dsp.seconds(2.6)
        _place(out, at, dsp.times(_bulk(count, start, end, 0.6), dsp.swell(count, 1.3)), level)
        _place(out, at, dsp.times(_throat(rng, count, start, end), dsp.swell(count, 1.6)), 0.42 * level)
    for at, level in ((1.7, 0.3), (2.0, 0.22), (2.5, 0.28), (3.4, 0.16), (3.8, 0.1)):
        _place(out, at, _thump(rng, dsp.seconds(0.4), 88, 0.07), level)
    return _world(out, 1.8, 0.5)


def undertow_draw():
    """It lies still and breathes the water in (#922): a rush that climbs and thickens over a low hum."""
    rng = random.Random(9221)
    count = dsp.seconds(4.5)
    rise = [math.pow(min(1.0, i / (RATE * 3.2)), 1.5) for i in range(count)]
    out = dsp.plus(
        dsp.times(_rush(rng, count, 160, 520), rise),
        dsp.scale(dsp.times(_bulk(count, 46, 52, 0.3), rise), 0.5),
    )
    return _world(dsp.fade(out, 0.2, 0.9), 0.8, 0.3)


def undertow_coil():
    """It closes round a pod (#922): three heavy turns laid on the hull, and plates that complain."""
    rng = random.Random(9222)
    out = [0.0] * dsp.seconds(2.2)
    for at, freq in ((0.0, 74), (0.42, 66), (0.8, 58)):
        _place(out, at, _thump(rng, dsp.seconds(0.6), freq, 0.13), 1.0)
        slide = dsp.seconds(0.4)
        _place(out, at, dsp.times(_rush(rng, slide, 420, 240, 1.4), dsp.swell(slide, 1.2)), 1.3)
    plates = dsp.seconds(1.2)
    strain = dsp.times(dsp.filt(dsp.noise(rng, plates), "bp", dsp.ramp(plates, 310, 245), 14), [0.2 + 0.8 * abs(v) ** 4 for v in dsp.sine(plates, 4.5)])
    _place(out, 0.95, dsp.times(strain, dsp.swell(plates, 1.0)), 2.6)
    return _world(out, 0.5, 0.25)


def undertow_crush():
    """The coils take a bite of the hull (#922): a short groan of bent plate, and a rivet that gives."""
    rng = random.Random(9228)
    out = [0.0] * dsp.seconds(0.75)
    bend = dsp.seconds(0.5)
    plate = dsp.filt(dsp.noise(rng, bend), "bp", dsp.ramp(bend, 380, 265), 9)
    _place(out, 0.0, dsp.times(plate, dsp.swell(bend, 1.1)), 1.5)
    _place(out, 0.0, dsp.times([math.sin(p) for p in dsp.phase_of(dsp.ramp(bend, 118, 84))], dsp.swell(bend, 1.2)), 0.5)
    _place(out, 0.3, _thump(rng, dsp.seconds(0.2), 160, 0.04), 0.6)
    return _world(out, 0.2, 0.2, 0.5)


def undertow_cut():
    """The drill parts a coil (#922): a tight rope of flesh gives, and its weight slides off the hull."""
    rng = random.Random(9223)
    out = [0.0] * dsp.seconds(1.0)
    give = dsp.seconds(0.4)
    rope = [math.sin(p) + 0.5 * math.sin(1.51 * p) for p in dsp.phase_of(dsp.ramp(give, 210, 84))]
    _place(out, 0.0, dsp.times(rope, dsp.decay(give, 0.09)), 0.9)
    tear = dsp.seconds(0.14)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, tear), "bp", 900, 0.8), dsp.decay(tear, 0.03)), 0.8)
    slide = dsp.seconds(0.7)
    _place(out, 0.18, dsp.times(_rush(rng, slide, 380, 170, 1.2), dsp.swell(slide, 1.4)), 0.7)
    return _world(out, 0.4, 0.25)


def undertow_hurt():
    """A charge hurts it (#922): a long bellow under water that breaks upward."""
    count = dsp.seconds(2.8)
    shudder = [0.7 + 0.3 * v for v in dsp.sine(count, 8.0)]
    bellow = dsp.times(dsp.times(_bulk(count, 58, 128, 1.1), shudder), [min(1.0, i / (RATE * 0.12)) * math.exp(-i / (RATE * 1.0)) for i in range(count)])
    rng = random.Random(9227)
    out = [0.0] * dsp.seconds(3.0)
    _place(out, 0.0, bellow, 1.0)
    cry = dsp.times(_throat(rng, count, 50, 88), [min(1.0, i / (RATE * 0.12)) * math.exp(-i / (RATE * 0.8)) for i in range(count)])
    _place(out, 0.0, cry, 0.5)
    _place(out, 0.05, dsp.scale(dsp.filt(bellow, "hp", 180, 0.7), 0.8), 0.7)
    return _world(out, 1.5, 0.45)


def undertow_throw():
    """It throws the water off (#922): a wall of water that starts at full weight and spends itself."""
    rng = random.Random(9224)
    count = dsp.seconds(2.2)
    spent = [min(1.0, i / (RATE * 0.08)) * math.exp(-i / (RATE * 0.75)) for i in range(count)]
    out = dsp.plus(dsp.times(_rush(rng, count, 620, 140), spent), dsp.scale(dsp.times(_bulk(count, 70, 34, 0.2), spent), 0.6))
    return _world(out, 0.8, 0.3)


def undertow_wall():
    """A pod the water has thrown strikes rock (#922): a hull's blunt knock, and gravel."""
    rng = random.Random(9225)
    out = [0.0] * dsp.seconds(1.1)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.5), 92, 0.11), 1.0)
    ring = dsp.seconds(0.6)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, ring), "bp", 460, 8), dsp.decay(ring, 0.14)), 1.2)
    for at, level in ((0.2, 0.2), (0.29, 0.14), (0.43, 0.16), (0.6, 0.08)):
        _place(out, at, _thump(rng, dsp.seconds(0.15), 210, 0.02), level)
    return _world(out, 0.3, 0.2)


def undertow_sink():
    """It goes down into the deep water (#922): the groan of its waking, falling until there is only the water."""
    rng = random.Random(9226)
    count = dsp.seconds(6.0)
    dying = [min(1.0, i / (RATE * 0.5)) * math.pow(1 - i / count, 1.6) for i in range(count)]
    falling = dsp.times(dsp.plus(_bulk(count, 66, 28, 0.6), dsp.scale(_throat(rng, count, 60, 36), 0.45)), dying)
    water = dsp.times(_rush(rng, count, 420, 110), dsp.swell(count, 1.4))
    return _world(dsp.plus(falling, dsp.scale(water, 0.45)), 2.0, 0.5)


def tally_take():
    """A Tally takes its sample (#1450): a counter ticks over, a receipt is stamped, a desk bell rings."""
    rng = random.Random(1450)
    out = [0.0] * dsp.seconds(1.3)
    # The counter's wheels roll over, the units carrying into the tens and the hundreds: three ticks, each lower and duller.
    for at, level, band in ((0.0, 1.0, 3400), (0.045, 0.8, 2900), (0.09, 0.65, 2500)):
        _place(out, at, _tick(rng, 0.05, band, 0.004), level)
    # The stamp: a rubber face thudding on paper, and the paper's slap.
    stamp = dsp.seconds(0.25)
    slap = dsp.times(dsp.filt(dsp.noise(rng, stamp), "bp", 900, 0.8), dsp.decay(stamp, 0.015))
    _place(out, 0.2, dsp.plus(_thump(rng, stamp, 110, 0.04), dsp.scale(slap, 1.2)), 0.7)
    # The bell, with a slow beat between its two near partials.
    ring = dsp.seconds(0.9)
    bell = dsp.times(_brass(ring, 1180, DESK_BELL), [1 + 0.15 * v for v in dsp.sine(ring, 3.0)])
    _place(out, 0.36, dsp.fade(dsp.filt(bell, "lp", 3500, 0.7), 0.0, 0.2), 0.5)
    return _world(out, 0.4, 0.2)


# The first colony's pit bell: a big cast bell, its hum a little flat of the octave below the strike, as a cast one's is.
PIT_BELL = ((0.5, 0.6, 2.2), (1.0, 1.0, 1.4), (1.19, 0.55, 1.0), (1.5, 0.35, 0.8), (2.0, 0.3, 0.6), (2.61, 0.18, 0.4))


def find_set_place():
    """A find set down on its plinth for good (#1878): a heavy thing on stone, and a short clink of metal settling."""
    rng = random.Random(1878)
    out = [0.0] * dsp.seconds(0.7)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.35), 90, 0.06), 1.0)
    _place(out, 0.09, _brass(dsp.seconds(0.4), 1650, DESK_BELL), 0.25)
    _place(out, 0.14, _tick(rng, 0.04, 2600, 0.004), 0.4)
    return _world(out, 0.3, 0.2)


def find_set_complete():
    """A find set made whole (#1878): the rig's crank turns over, then the pit bell rings twice and hums away."""
    rng = random.Random(18780)
    out = [0.0] * dsp.seconds(4.5)
    # The crank: a ratchet of six ticks, slowing.
    at = 0.0
    for step in range(6):
        _place(out, at, _tick(rng, 0.05, 1800 - 120 * step, 0.006), 0.7)
        at += 0.07 + 0.02 * step
    ring = dsp.seconds(3.6)
    bell = _brass(ring, 392, PIT_BELL)
    _place(out, 0.7, dsp.filt(bell, "lp", 3000, 0.7), 0.7)
    _place(out, 1.5, dsp.filt(bell, "lp", 3000, 0.7), 0.45)
    return _world(out, 0.9, 0.3)


def tower_low():
    """A light tower's warning that its tank runs low (#2512): a tired lamp relay stutters on the mast, then its buzzer sounds
    two slow notes, the second lower and weaker. Soft and dull beside the cab's buzzers, so no pilot takes it for their own gauge."""
    rng = random.Random(2512)
    out = [0.0] * dsp.seconds(1.5)
    for at, level in ((0.0, 1.0), (0.07, 0.5), (0.19, 0.8)):
        _place(out, at, _tick(rng, 0.05, 1900, 0.005), 1.5 * level)
    for at, freq, level in ((0.32, 294.0, 0.7), (0.82, 220.0, 0.4)):
        note = dsp.filt([math.tanh(3 * v) for v in dsp.sine(dsp.seconds(0.38), freq)], "lp", 1600, 0.7)
        _place(out, at, dsp.fade(note, 0.03, 0.1), level)
    return _world(out, 0.3, 0.2, 0.17)


def pad_count():
    """One beat of a launch count from the loudspeaker on a pad (#2512): a short, flat beep through a small horn. The last beat of
    a count is the same beep played higher."""
    tone = [math.tanh(4 * v) for v in dsp.sine(dsp.seconds(0.16), 620.0)]
    horn = dsp.filt(dsp.filt(tone, "hp", 450, 0.7), "lp", 2200, 0.7)
    out = [0.0] * dsp.seconds(0.3)
    _place(out, 0.0, dsp.fade(horn, 0.008, 0.02), 1.0)
    return _world(out, 0.15, 0.15, 0.38)


def return_chime():
    """The return gauge's point of no return (#1275): two strokes of a small brass bell, the second a fourth lower, dying in the cab.

    Clean where the fuel alarms grate, so it reads as a reckoning, not an alarm: the tank still holds the climb home, only just.
    """
    out = [0.0] * dsp.seconds(1.4)
    ring = dsp.seconds(1.0)
    _place(out, 0.0, dsp.filt(_brass(ring, 1320, DESK_BELL), "lp", 3000, 0.7), 0.7)
    _place(out, 0.32, dsp.filt(_brass(ring, 990, DESK_BELL), "lp", 3000, 0.7), 0.7)
    roomed = dsp.fade(dsp.reverb(out, 0.3, 0.15), 0.0, 0.2)
    return dsp.normalize(dsp.widen(roomed, 4), 0.7)


def _tally_click(seed, bands):
    """A Tally counting as it flies: the tick and tock of a brass escapement, with a faint ring of the wheel."""
    rng = random.Random(seed)
    out = [0.0] * dsp.seconds(0.15)
    _place(out, 0.0, _tick(rng, 0.03, bands[0], 0.003), 1.0)
    _place(out, 0.06, _tick(rng, 0.03, bands[1], 0.003), 0.7)
    _place(out, 0.0, _brass(dsp.seconds(0.15), 4600, ((1.0, 1.0, 0.01),)), 0.15)
    return _world(out, 0.15, 0.15)


def tally_click_1():
    return _tally_click(1452, (3000, 2400))


def tally_click_2():
    return _tally_click(1453, (3300, 2600))


def tally_clamp():
    """A Tally clamps on: a catch snaps, and a brass jaw closes on the hatch or the pack with a short clank."""
    rng = random.Random(1454)
    out = [0.0] * dsp.seconds(0.45)
    _place(out, 0.0, _tick(rng, 0.02, 4000, 0.003), 0.8)
    jaw = dsp.seconds(0.4)
    _place(out, 0.035, _brass(jaw, 520, ((1.0, 1.0, 0.06), (2.9, 0.6, 0.04), (4.6, 0.4, 0.03), (6.3, 0.25, 0.02))), 0.8)
    _place(out, 0.035, _thump(rng, jaw, 120, 0.05), 0.6)
    return _world(out, 0.3, 0.2)


def recovery_chime():
    """A Recovery unit is on its way (#930): a recorded chime out of a small worn speaker, three polite notes that go up as a
    question does, and the hiss of the wire after them."""
    rng = random.Random(9300)
    out = [0.0] * dsp.seconds(1.9)
    for at, freq in ((0.0, 659.0), (0.26, 784.0), (0.52, 1047.0)):
        _place(out, at, _brass(dsp.seconds(1.2), freq, ((1.0, 1.0, 0.32), (2.0, 0.35, 0.16), (3.0, 0.15, 0.08))), 0.8)
    wire = dsp.scale(dsp.fade(dsp.filt(dsp.noise(rng, len(out)), "bp", 2400, 0.8), 0.02, 0.5), 0.05)
    speaker = [math.tanh(1.8 * v) for v in dsp.filt(dsp.filt(dsp.plus(out, wire), "hp", 420, 0.7), "lp", 3000, 0.7)]
    # Polite: well under the pod's alarms, and still over its drill.
    return _world(speaker, 0.3, 0.15, 0.28)


def recovery_clamp():
    """A Recovery unit takes hold (#930): six iron feet come down one after another, and its mouth seals on the hatch."""
    rng = random.Random(9301)
    out = [0.0] * dsp.seconds(1.1)
    for step, at in enumerate((0.0, 0.05, 0.11, 0.15, 0.22, 0.27)):
        foot = dsp.seconds(0.3)
        _place(out, at, _thump(rng, foot, 105 + 9 * (step % 3), 0.05), 0.8)
        _place(out, at, _brass(foot, 430 + 40 * (step % 3), ((1.0, 0.8, 0.05), (2.7, 0.5, 0.03), (4.4, 0.3, 0.02))), 0.5)
    seal = dsp.seconds(0.45)
    _place(out, 0.42, dsp.times(_rush(rng, seal, 1400, 300, 1.4), dsp.decay(seal, 0.12)), 0.9)
    _place(out, 0.5, _thump(rng, seal, 80, 0.09), 1.0)
    return _world(out, 0.3, 0.2)


def recovery_siphon():
    """An ore goes up its hose (#930): a gulp of air, the lump that knocks from coil to coil, and the counter's tick."""
    rng = random.Random(9302)
    out = [0.0] * dsp.seconds(0.95)
    gulp = dsp.seconds(0.35)
    _place(out, 0.0, dsp.times(_rush(rng, gulp, 260, 900, 1.8), dsp.swell(gulp, 1.0)), 1.4)
    for step, at in enumerate((0.3, 0.4, 0.49, 0.57)):
        _place(out, at, _thump(rng, dsp.seconds(0.14), 170 + 25 * step, 0.03), 0.7 - 0.1 * step)
    _place(out, 0.68, _tick(rng, 0.05, 2800, 0.004), 1.0)
    return _world(out, 0.25, 0.2)


def recovery_blow():
    """Somebody strikes a Recovery unit (#930): a hollow riveted tank, half full."""
    rng = random.Random(9303)
    out = [0.0] * dsp.seconds(0.6)
    ring = dsp.seconds(0.5)
    _place(out, 0.0, _tick(rng, 0.03, 1900, 0.005), 0.9)
    _place(out, 0.0, _brass(ring, 290, ((1.0, 1.0, 0.11), (2.32, 0.6, 0.07), (3.61, 0.4, 0.04), (5.2, 0.2, 0.02))), 0.8)
    _place(out, 0.0, _thump(rng, ring, 95, 0.06), 0.7)
    return _world(out, 0.3, 0.2)


def recovery_let_go():
    """A Recovery unit lets go (#930): the seal sighs open, the feet lift off, and its feed punches a receipt."""
    rng = random.Random(9304)
    out = [0.0] * dsp.seconds(1.2)
    sigh = dsp.seconds(0.4)
    _place(out, 0.0, dsp.times(_rush(rng, sigh, 350, 1500, 1.2), dsp.decay(sigh, 0.14)), 0.9)
    for at in (0.22, 0.3, 0.39):
        _place(out, at, _brass(dsp.seconds(0.2), 460, ((1.0, 0.8, 0.04), (2.7, 0.5, 0.03))), 0.5)
    for step in range(5):
        _place(out, 0.6 + 0.055 * step, _tick(rng, 0.04, 2300, 0.005), 0.7)
    _place(out, 0.92, _thump(rng, dsp.seconds(0.2), 120, 0.03), 0.7)
    return _world(out, 0.3, 0.2)


def recovery_break():
    """A Recovery unit comes apart (#930): the tank splits, its plates fall, and the hose lets out what air it had."""
    rng = random.Random(9305)
    out = [0.0] * dsp.seconds(1.5)
    split = dsp.seconds(0.4)
    _place(out, 0.0, _thump(rng, split, 75, 0.12), 1.0)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, split), "bp", 900, 0.7), dsp.decay(split, 0.05)), 1.1)
    for n in range(7):
        at = 0.12 + 0.13 * n + rng.uniform(0.0, 0.05)
        plate = _brass(dsp.seconds(0.35), rng.uniform(260, 620), ((1.0, 1.0, 0.07), (2.4, 0.6, 0.05), (3.9, 0.3, 0.03)))
        _place(out, at, plate, 0.6 - 0.06 * n)
    air = dsp.seconds(0.9)
    _place(out, 0.25, dsp.times(_rush(rng, air, 1600, 350, 1.3), dsp.decay(air, 0.25)), 0.5)
    return _world(out, 0.4, 0.25)


def _turnstile(rng, out, at, steps, slowing):
    """The ratchet of a turnstile: `steps` clicks, each a little later than the one before."""
    for step in range(steps):
        _place(out, at, _tick(rng, 0.05, 1500 - 60 * step, 0.007), 0.8)
        _place(out, at, _brass(dsp.seconds(0.12), 520, ((1.0, 0.6, 0.02), (2.8, 0.4, 0.015))), 0.4)
        at += 0.05 + slowing * step
    return at


def warden_refuse():
    """A warden of Checkpoint raises its palm (#930): its ratchet runs up and locks, and its speaker gives one flat, low note."""
    rng = random.Random(9306)
    out = [0.0] * dsp.seconds(1.5)
    locked = _turnstile(rng, out, 0.0, 6, 0.004)
    _place(out, locked, _thump(rng, dsp.seconds(0.3), 100, 0.07), 1.0)
    note = [math.tanh(3 * v) for v in dsp.sine(dsp.seconds(0.55), 233.0)]
    speaker = dsp.filt(dsp.filt(note, "hp", 300, 0.7), "lp", 1800, 0.7)
    _place(out, locked + 0.12, dsp.fade(speaker, 0.02, 0.12), 0.5)
    return _world(out, 0.8, 0.3)


def warden_wave():
    """A warden waves you through (#930): the lock drops, the turnstile runs round and slows, and the speaker goes up a fourth."""
    rng = random.Random(9307)
    out = [0.0] * dsp.seconds(2.0)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.25), 130, 0.05), 0.8)
    slowed = _turnstile(rng, out, 0.08, 9, 0.012)
    for at, freq in ((slowed, 311.0), (slowed + 0.22, 415.0)):
        note = [math.tanh(2 * v) for v in dsp.sine(dsp.seconds(0.24), freq)]
        _place(out, at, dsp.fade(dsp.filt(dsp.filt(note, "hp", 300, 0.7), "lp", 2000, 0.7), 0.02, 0.08), 0.45)
    return _world(out, 0.8, 0.3, 0.4)


def launcher_fire():
    """The operator's launcher (#923): a catch lets go, a slug of compressed air punches the charge out of its tube, and
    the tube rings hollow while the air bleeds off."""
    rng = random.Random(923)
    out = [0.0] * dsp.seconds(0.7)
    _place(out, 0.0, _tick(rng, 0.02, 2600, 0.004), 0.5)
    body = dsp.seconds(0.4)
    _place(out, 0.02, _sub(body, 150, 48, 0.09, 0.003), 1.0)
    _place(out, 0.02, _brass(body, 210, ((1.0, 0.7, 0.07), (2.4, 0.3, 0.04))), 0.5)
    air = dsp.seconds(0.6)
    _place(out, 0.03, _hit(dsp.filt(dsp.noise(rng, air), "bp", 900, 0.7), 0.13, 0.004), 0.9)
    return _world(out, 0.3, 0.2)


def limpet_stir():
    """A limpet grinds loose from the rock (#921): stone dragged on stone in short catches, low, and a little grit falling."""
    rng = random.Random(921)
    out = [0.0] * dsp.seconds(1.3)
    at = 0.0
    for step in range(9):
        length = dsp.seconds(rng.uniform(0.08, 0.16))
        rub = dsp.filt(dsp.noise(rng, length), "bp", 330 + 40 * step, 1.6)
        _place(out, at, dsp.times(rub, dsp.swell(length, 1.0)), 1.6 * (0.5 + 0.06 * step))
        _place(out, at, _thump(rng, dsp.seconds(0.12), 85, 0.03), 0.35)
        at += rng.uniform(0.07, 0.13)
    for _ in range(6):
        _place(out, rng.uniform(0.5, 1.1), _tick(rng, 0.03, rng.uniform(1200, 2000), 0.004), 0.12)
    # Quieter than the rest: its grit comes out of the encoder well over its peak.
    return _world(out, 0.4, 0.2, 0.5)


def limpet_knock():
    """A limpet settles on the hull (#921), heard inside it: three slow knocks of stone on a plate, each with the hull's low ring."""
    rng = random.Random(9210)
    out = [0.0] * dsp.seconds(1.7)
    for at, level in ((0.0, 0.8), (0.42, 1.0), (0.8, 0.65)):
        body = dsp.seconds(0.6)
        _place(out, at, _thump(rng, body, 105, 0.07), 1.0 * level)
        _place(out, at, _brass(body, 196, ((1.0, 1.0, 0.16), (2.31, 0.4, 0.1), (3.9, 0.2, 0.05))), 0.5 * level)
        _place(out, at, _tick(rng, 0.03, 1500, 0.005), 0.5 * level)
    return _world(out, 0.5, 0.25)


def limpet_pry():
    """A limpet's seal lets go (#921): a wet suck that breaks with a pop, and the shell scraping off the plate."""
    rng = random.Random(9211)
    out = [0.0] * dsp.seconds(0.8)
    suck = dsp.seconds(0.18)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, suck), "bp", 520, 2.0), dsp.ramp(suck, 0.1, 1.0)), 1.4)
    _place(out, 0.18, _sub(dsp.seconds(0.2), 260, 90, 0.04, 0.002), 1.0)
    scrape = dsp.seconds(0.35)
    _place(out, 0.22, dsp.times(dsp.filt(dsp.noise(rng, scrape), "bp", 1100, 1.2), dsp.decay(scrape, 0.09)), 0.7)
    return _world(out, 0.3, 0.2)


def limpet_crack():
    """A suit's seal cracks (#921): a glassy snap at the ear, and the air that hisses out after it."""
    rng = random.Random(9213)
    out = [0.0] * dsp.seconds(1.0)
    for at, level in ((0.0, 1.0), (0.05, 0.6)):
        _place(out, at, _tick(rng, 0.05, 1700, 0.008), 1.0 * level)
        _place(out, at, _thump(rng, dsp.seconds(0.2), 180, 0.03), 0.8 * level)
    hiss = dsp.seconds(0.8)
    _place(out, 0.1, dsp.times(dsp.filt(dsp.noise(rng, hiss), "bp", 1400, 0.8), dsp.decay(hiss, 0.3)), 0.9)
    # Driven, so that a warning about a life is a little louder than `suit_warning`, and still under `suit_critical`.
    return _world(dsp.shape(dsp.normalize(Clip(out, out), 1.0).left, 2.0), 0.4, 0.15, 0.47)


def arm_reach():
    """The operator's arm goes out (#921): a pump takes up, a ram slides, and iron fingers close on a shell."""
    rng = random.Random(9212)
    out = [0.0] * dsp.seconds(1.1)
    ram = dsp.seconds(0.75)
    whine = [math.sin(p) for p in dsp.phase_of(dsp.ramp(ram, 150, 210))]
    hiss = dsp.filt(dsp.noise(rng, ram), "bp", 800, 1.0)
    _place(out, 0.0, dsp.times(dsp.plus(dsp.scale(whine, 0.35), dsp.scale(hiss, 0.5)), dsp.swell(ram, 0.6)), 1.0)
    for at, level in ((0.72, 0.8), (0.79, 1.0)):
        _place(out, at, _brass(dsp.seconds(0.3), 430, ((1.0, 1.0, 0.05), (2.7, 0.5, 0.03))), 0.6 * level)
        _place(out, at, _thump(rng, dsp.seconds(0.2), 120, 0.04), 0.7 * level)
    return _world(out, 0.3, 0.2)


def _glass(count, freq, tau):
    """A struck point of crystal: `freq` and its uneven overtones, the higher the sooner gone."""
    out = [0.0] * count
    for ratio, weight, share in ((1.0, 1.0, 1.0), (2.32, 0.45, 0.6), (4.25, 0.18, 0.3)):
        tone = dsp.times(dsp.sine(count, freq * ratio), dsp.decay(count, tau * share))
        out = dsp.plus(out, dsp.scale(tone, weight))
    return [v * min(1.0, i / dsp.seconds(0.004)) for i, v in enumerate(out)]


def _over_a_drill(out, drive, tail, wet, level):
    """A sound at a place (`_world`) that is heard over the pod's own drill from 20 blocks off: its body is brought up toward its peaks."""
    peak = max(abs(v) for v in out)
    return _world(dsp.shape([v / peak for v in out], drive), tail, wet, level)


def listener_wake():
    """A Listener hears and lifts itself (#928): its points shiver one after another, each higher, over a groan of rock coming loose."""
    rng = random.Random(928)
    out = [0.0] * dsp.seconds(2.6)
    for n, freq in enumerate((392, 466, 554, 659, 784)):
        at = 0.32 * n
        _place(out, at, _glass(dsp.seconds(2.4 - at), freq, 0.55), 0.3 + 0.1 * n)
    groan = dsp.seconds(1.5)
    _place(out, 0.1, dsp.times(dsp.filt(dsp.noise(rng, groan), "bp", 210, 2.0), dsp.swell(groan, 1.0)), 1.3)
    return _over_a_drill(out, 3.0, 0.6, 0.25, 0.45)


def listener_walk():
    """One step of it (#928): a point of crystal set down on rock, and the short clear ring of the rest of it."""
    rng = random.Random(9281)
    out = [0.0] * dsp.seconds(0.8)
    _place(out, 0.0, _tick(rng, 0.04, 1500, 0.006), 0.6)
    _place(out, 0.0, _glass(dsp.seconds(0.75), 740, 0.16), 0.6)
    _place(out, 0.14, _tick(rng, 0.03, 1900, 0.004), 0.35)
    _place(out, 0.14, _glass(dsp.seconds(0.6), 880, 0.1), 0.3)
    return _over_a_drill(out, 3.5, 0.4, 0.2, 0.4)


def listener_cut():
    """It cuts (#928): two blades of crystal come down, a crack, and a short scream of glass dragged over plate."""
    rng = random.Random(9282)
    out = [0.0] * dsp.seconds(1.1)
    for at, level in ((0.0, 1.0), (0.05, 0.8)):
        _place(out, at, _thump(rng, dsp.seconds(0.3), 140, 0.05), 1.0 * level)
        _place(out, at, _tick(rng, 0.05, 1800, 0.01), 1.0 * level)
    drag = dsp.seconds(0.4)
    _place(out, 0.05, dsp.times(dsp.filt(dsp.noise(rng, drag), "bp", 1700, 5.0), dsp.decay(drag, 0.12)), 2.0)
    _place(out, 0.02, _glass(dsp.seconds(1.0), 587, 0.2), 0.5)
    return _over_a_drill(out, 4.0, 0.4, 0.2, 0.54)


def listener_freeze():
    """Silence, and it stops (#928): a ring that is choked off as if a hand closed on it, and nothing after."""
    rng = random.Random(9283)
    out = [0.0] * dsp.seconds(0.6)
    ring = dsp.seconds(0.2)
    _place(out, 0.0, dsp.times(_glass(ring, 659, 0.6), dsp.ramp(ring, 1.0, 0.25)), 0.7)
    _place(out, 0.19, _tick(rng, 0.03, 1100, 0.005), 0.6)
    _place(out, 0.19, _thump(rng, dsp.seconds(0.2), 120, 0.03), 0.5)
    return _world(out, 0.2, 0.12, 0.4)


def listener_leave():
    """Silence has lasted, and it goes (#928): the notes it woke with, falling, and the rock of it settling."""
    rng = random.Random(9286)
    out = [0.0] * dsp.seconds(2.2)
    for n, freq in enumerate((659, 554, 466, 392)):
        at = 0.28 * n
        _place(out, at, _glass(dsp.seconds(2.1 - at), freq, 0.4), 0.6 - 0.05 * n)
    settle = dsp.seconds(0.9)
    _place(out, 0.9, dsp.times(dsp.filt(dsp.noise(rng, settle), "bp", 190, 2.0), dsp.decay(settle, 0.3)), 1.0)
    return _over_a_drill(out, 2.0, 0.6, 0.25, 0.37)


def listener_break():
    """It falls to dust (#928): one crack, then the points of it raining down, smaller and lower until there is only grit."""
    rng = random.Random(9284)
    out = [0.0] * dsp.seconds(1.9)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.3), 160, 0.05), 1.0)
    _place(out, 0.0, _tick(rng, 0.06, 1600, 0.012), 1.0)
    for n in range(26):
        at = 0.04 + 1.2 * math.pow(n / 26, 1.4) + rng.uniform(0, 0.05)
        _place(out, at, _glass(dsp.seconds(0.3), rng.uniform(900, 1700) * (1 - 0.35 * n / 26), 0.05), 0.4 * (1 - n / 34))
    grit = dsp.seconds(0.9)
    _place(out, 0.7, dsp.times(dsp.filt(dsp.noise(rng, grit), "bp", 1300, 0.8), dsp.swell(grit, 0.5)), 0.35)
    return _world(out, 0.5, 0.2, 0.5)


def great_listener_wake():
    """The Great Listener moves in the roof (#929): rock grinds loose far overhead, and four deep points of crystal answer it."""
    rng = random.Random(929)
    out = [0.0] * dsp.seconds(4.0)
    grind = dsp.seconds(3.2)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, grind), "bp", 130, 1.6), dsp.swell(grind, 1.2)), 1.6)
    for n, freq in enumerate((196, 233, 277, 330)):
        at = 0.5 + 0.55 * n
        _place(out, at, _glass(dsp.seconds(3.8 - at), freq, 0.9), 0.35 + 0.08 * n)
    return _over_a_drill(out, 2.5, 0.8, 0.35, 0.45)


def great_listener_stand():
    """Its legs come to stand (#929): four heavy points set down on rock, not quite together, and the floor answers."""
    rng = random.Random(9291)
    out = [0.0] * dsp.seconds(1.6)
    for n, at in enumerate((0.0, 0.11, 0.2, 0.34)):
        _place(out, at, _thump(rng, dsp.seconds(0.4), 95, 0.07), 1.0 - 0.1 * n)
        _place(out, at, _tick(rng, 0.05, 1300, 0.008), 0.5)
        _place(out, at, _glass(dsp.seconds(1.1), 311 + 40 * n, 0.25), 0.3)
    return _over_a_drill(out, 4.5, 0.5, 0.3, 0.5)


def great_listener_lift():
    """A leg hangs over a place (#929): one tone of glass that climbs for as long as it hangs there, over crystal dust that falls."""
    rng = random.Random(9292)
    count = dsp.seconds(2.9)
    out = [0.0] * dsp.seconds(3.0)
    for ratio, weight in ((1.0, 1.0), (1.5, 0.5), (2.32, 0.25)):
        tone = [math.sin(p) for p in dsp.phase_of(dsp.ramp(count, 262 * ratio, 659 * ratio))]
        _place(out, 0.0, dsp.times(tone, dsp.ramp(count, 0.25, 1.0)), 0.5 * weight)
    for _ in range(22):
        _place(out, rng.uniform(0.1, 2.6), _glass(dsp.seconds(0.25), rng.uniform(1000, 1700), 0.04), 0.12)
    # It stops as the leg comes down: the blow is a sound of its own.
    return _over_a_drill([v * min(1.0, (len(out) - i) / dsp.seconds(0.15)) for i, v in enumerate(out)], 2.5, 0.3, 0.25, 0.42)


def great_listener_strike():
    """The leg comes down (#929): a blow that the floor gives under, and splinters thrown off it."""
    rng = random.Random(9293)
    out = [0.0] * dsp.seconds(1.8)
    for freq, tau, weight in ((62, 0.16, 1.0), (120, 0.07, 0.9)):
        _place(out, 0.0, _thump(rng, dsp.seconds(0.7), freq, tau), weight)
    _place(out, 0.0, _tick(rng, 0.07, 1500, 0.014), 1.0)
    for _ in range(16):
        _place(out, rng.uniform(0.03, 0.7), _glass(dsp.seconds(0.3), rng.uniform(800, 1500), 0.05), 0.25)
    return _over_a_drill(out, 3.5, 0.6, 0.3, 0.5)


def great_listener_fold():
    """A charge has broken a node (#929): its light goes out in a crack, and the whole leg falls through its notes as it folds."""
    rng = random.Random(9294)
    out = [0.0] * dsp.seconds(2.6)
    _place(out, 0.0, _tick(rng, 0.06, 1400, 0.012), 1.0)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.4), 130, 0.06), 1.0)
    for n, freq in enumerate((622, 494, 392, 294, 220)):
        at = 0.1 + 0.24 * n
        _place(out, at, _glass(dsp.seconds(2.4 - at), freq, 0.35), 0.55)
    groan = dsp.seconds(1.5)
    _place(out, 0.5, dsp.times(dsp.filt(dsp.noise(rng, groan), "bp", 160, 2.0), dsp.decay(groan, 0.5)), 1.1)
    return _over_a_drill(out, 2.5, 0.6, 0.3, 0.45)


def great_listener_rise():
    """A folded leg pulls itself up again (#929): rock grinds, and the notes that it fell through climb back, one point after another."""
    rng = random.Random(9297)
    out = [0.0] * dsp.seconds(3.0)
    grind = dsp.seconds(2.4)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, grind), "bp", 170, 1.8), dsp.swell(grind, 1.0)), 1.2)
    for n, freq in enumerate((220, 294, 392, 494, 622)):
        at = 0.15 + 0.42 * n
        _place(out, at, _glass(dsp.seconds(2.8 - at), freq, 0.3), 0.35 + 0.06 * n)
        _place(out, at, _tick(rng, 0.04, 1200, 0.006), 0.3)
    return _over_a_drill(out, 2.5, 0.5, 0.3, 0.42)


def great_listener_draw():
    """It has grown quiet, and its legs draw up (#929): four points let go of the floor one after another, and glass slides away upward."""
    rng = random.Random(9298)
    out = [0.0] * dsp.seconds(2.4)
    for n, at in enumerate((0.0, 0.16, 0.3, 0.5)):
        _place(out, at, _tick(rng, 0.05, 1100, 0.008), 0.5)
        _place(out, at, _glass(dsp.seconds(1.0), 440 - 50 * n, 0.25), 0.45)
    slide = dsp.seconds(1.6)
    tone = [math.sin(p) for p in dsp.phase_of(dsp.ramp(slide, 220, 330))]
    _place(out, 0.5, dsp.times(tone, dsp.decay(slide, 0.5)), 0.5)
    _place(out, 0.4, dsp.times(dsp.filt(dsp.noise(rng, slide), "bp", 180, 1.8), dsp.decay(slide, 0.5)), 1.0)
    return _over_a_drill(out, 5.0, 0.5, 0.3, 0.42)


def great_listener_leave():
    """It draws up into the roof for good (#929): the notes it woke with, falling and further off each time, and the rock closes."""
    rng = random.Random(9295)
    out = [0.0] * dsp.seconds(5.0)
    for n, freq in enumerate((330, 277, 233, 196, 165)):
        at = 0.6 * n
        _place(out, at, _glass(dsp.seconds(4.8 - at), freq, 0.9), 0.6 - 0.07 * n)
    close = dsp.seconds(1.8)
    _place(out, 2.9, dsp.times(dsp.filt(dsp.noise(rng, close), "bp", 110, 1.6), dsp.decay(close, 0.5)), 1.4)
    return _over_a_drill(out, 2.0, 1.0, 0.4, 0.42)


def great_listener_call():
    """It hums asleep in its roof (#929): one deep chord of crystal that swells and dies like a breath, with rock stirring under it."""
    rng = random.Random(9296)
    count = dsp.seconds(4.4)
    out = [0.0] * dsp.seconds(4.6)
    for freq, weight in ((98, 0.8), (147, 0.7), (196, 0.6), (294, 0.35), (588, 0.12)):
        # Two strings a little apart, so that it beats slowly.
        for off in (1.0, 1.004):
            _place(out, 0.0, dsp.times(dsp.sine(count, freq * off), dsp.swell(count, 1.4)), 0.3 * weight)
    _place(out, 0.3, dsp.times(dsp.filt(dsp.noise(rng, dsp.seconds(3.6)), "bp", 140, 2.0), dsp.swell(dsp.seconds(3.6), 1.4)), 0.5)
    return _over_a_drill(out, 1.6, 0.4, 0.3, 0.34)


def sonar_burst():
    """The sonar's burst (#928): the ping's tone driven until it tears, a blow in the hull, and the rock ringing after it."""
    rng = random.Random(9285)
    out = [0.0] * dsp.seconds(3.0)
    tone = dsp.seconds(1.4)
    sweep = [math.sin(p) for p in dsp.phase_of(dsp.ramp(tone, 620, 430))]
    _place(out, 0.0, dsp.shape(dsp.times(sweep, dsp.decay(tone, 0.45)), 3.0), 0.9)
    _place(out, 0.0, _sub(dsp.seconds(1.0), 110, 46, 0.3, 0.004), 1.2)
    _place(out, 0.02, _thump(rng, dsp.seconds(0.5), 90, 0.09), 1.0)
    for n, freq in enumerate((523, 698, 932)):
        _place(out, 0.25 + 0.2 * n, _glass(dsp.seconds(2.0), freq, 0.5), 0.22)
    return _world(out, 1.2, 0.3, 0.7)


def tally_break():
    """A Tally breaks: a crack, flat cracked brass, and its wheels and springs fall out in a rattle."""
    rng = random.Random(1455)
    out = [0.0] * dsp.seconds(0.9)
    crack = dsp.seconds(0.1)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, crack), "hp", 1500, 0.7), dsp.decay(crack, 0.01)), 1.0)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, crack), "bp", 700, 0.9), dsp.decay(crack, 0.03)), 0.8)
    ring = dsp.seconds(0.6)
    cracked = dsp.times(
        _brass(ring, 760, ((1.0, 1.0, 0.12), (2.3, 0.7, 0.09), (3.7, 0.5, 0.06), (5.1, 0.3, 0.04))),
        [0.6 + 0.4 * v for v in dsp.sine(ring, 37)],
    )
    _place(out, 0.005, cracked, 0.6)
    pieces = sorted(rng.uniform(0.08, 0.6) for _ in range(9))
    for n, at in enumerate(pieces):
        level = 0.5 * (1 - n / len(pieces)) + 0.1
        _place(out, at, _tick(rng, 0.03, rng.uniform(2000, 5000), 0.004), level)
        _place(out, at, _brass(dsp.seconds(0.05), rng.uniform(2500, 4200), ((1.0, 1.0, 0.015),)), level * 0.3)
    return _world(out, 0.4, 0.2)


def retained_dread_loop():
    """While a Retained holds the pod or the person (#1450): a low, looping bed of dread, never a scare."""
    length = 16.0
    beat = length / 12

    def voice(count, side):
        rng = random.Random(1456 + side)
        swell = [0.75 + 0.25 * v for v in cycles(count, length, 2, 1.7 * side)]
        tones = dsp.plus(dsp.scale(cycles(count, length, 656, 0.4 * side), 0.35), dsp.scale(cycles(count, length, 928, 1.3 * side), 0.2))
        held = []
        for i in range(count):
            at = (i / RATE) % beat
            second = at - 0.28
            # Each beat rises over 20 ms, so it lands soft, not as a click.
            first = min(1.0, at / 0.02) * math.exp(-at / 0.09)
            held.append(first + (0.6 * min(1.0, second / 0.02) * math.exp(-second / 0.1) if second >= 0 else 0.0))
        weight = dsp.times(cycles(count, length, 832), held)
        low = dsp.shape(dsp.plus(dsp.times(tones, swell), weight), 3.0)
        drag = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", 310, 6), [0.3 + 0.7 * max(0.0, v) ** 2 for v in cycles(count, length, 4, side)])
        glass = dsp.times(
            dsp.plus(cycles(count, length, 16744, side), cycles(count, length, 17739, 0.7)), [0.5 + 0.5 * v for v in cycles(count, length, 3)]
        )
        return dsp.plus(low, dsp.scale(drag, 1.5), dsp.scale(glass, 0.012))

    return _loop(length, voice)


def _skin(seed, length, start, end, tau):
    """A great wet skin struck far off: a low tone that sags from `start` to `end` Hz, and the breath of the air it moves."""
    rng = random.Random(seed)
    count = dsp.seconds(length)
    tone = [math.sin(p) + 0.35 * math.sin(1.59 * p) + 0.2 * math.sin(2.14 * p) for p in dsp.phase_of(dsp.ramp(count, start, end))]
    air = dsp.filt(dsp.noise(rng, count), "bp", start * 3.2, 1.2)
    return dsp.times(dsp.plus(tone, dsp.scale(air, 0.7)), [min(1.0, i / (RATE * 0.06)) * math.exp(-i / (RATE * tau)) for i in range(count)])


def _taut(seed, length, freqs, rate):
    """Hide stretched slowly: a band of noise that catches and lets go, `rate` times a second, along `freqs`."""
    rng = random.Random(seed)
    count = dsp.seconds(length)
    swept = dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, *freqs), 9)
    catch = [0.25 + 0.75 * abs(v) ** 3 for v in dsp.sine(count, rate)]
    return dsp.times(swept, dsp.times(catch, dsp.swell(count, 1.0)))


def hush_ripple():
    """A noise crosses the Hush's skin (#920): one soft beat of a skin the size of a hall."""
    out = [0.0] * dsp.seconds(1.8)
    _place(out, 0.0, _skin(920, 1.8, 74, 58, 0.45), 1.0)
    return _world(out, 1.0, 0.45, 0.6)


def hush_lower():
    """The Hush comes down on someone (#920): hide stretching overhead, and a groan under it that sinks."""
    length = 3.6
    out = [0.0] * dsp.seconds(length)
    _place(out, 0.0, _taut(921, length, (520, 240), 5.0), 0.8)
    count = dsp.seconds(length)
    sink = dsp.times([math.sin(p + 0.8 * math.sin(0.5 * p)) for p in dsp.phase_of(dsp.ramp(count, 88, 47))], dsp.swell(count, 1.0))
    _place(out, 0.0, sink, 0.9)
    return _world(out, 1.2, 0.4)


def hush_hold():
    """The Hush closes on what it has reached (#920): a blunt, wet clench, and all the air gone out of the room."""
    rng = random.Random(922)
    out = [0.0] * dsp.seconds(1.4)
    _place(out, 0.0, _skin(923, 1.4, 96, 44, 0.25), 1.0)
    wrap = dsp.seconds(0.5)
    _place(out, 0.02, dsp.times(dsp.filt(dsp.noise(rng, wrap), "bp", 380, 1.0), dsp.decay(wrap, 0.12)), 0.6)
    _place(out, 0.3, _taut(924, 1.0, (300, 420), 7.0), 0.5)
    return _world(out, 0.3, 0.15)


def hush_let_go():
    """The Hush lets go of what it held (#920): the skin peels off with a soft kiss, and the air comes back."""
    rng = random.Random(932)
    out = [0.0] * dsp.seconds(1.2)
    _place(out, 0.0, _skin(933, 0.5, 118, 150, 0.09), 0.7)
    breath = dsp.seconds(1.0)
    _place(out, 0.08, dsp.times(dsp.filt(dsp.noise(rng, breath), "bp", 620, 0.8), dsp.swell(breath, 1.6)), 0.5)
    return _world(out, 0.3, 0.2, 0.5)


def hush_recoil():
    """A charge drives the Hush up (#920): a shudder through the whole skin, and a groan that flees upward."""
    length = 3.0
    out = [0.0] * dsp.seconds(length)
    count = dsp.seconds(length)
    flee = [math.sin(p + 1.4 * math.sin(0.5 * p)) for p in dsp.phase_of(dsp.ramp(count, 62, 190))]
    shudder = [0.6 + 0.4 * v for v in dsp.sine(count, 11.0)]
    _place(out, 0.0, dsp.times(dsp.times(flee, shudder), dsp.decay(count, 0.9)), 1.0)
    for beat in range(5):
        _place(out, 0.12 + 0.24 * beat, _skin(925 + beat, 1.2, 84 - 6 * beat, 60 - 4 * beat, 0.2), 0.6 - 0.09 * beat)
    return _world(out, 1.4, 0.45)


def hush_strand():
    """A strand of the growth is cut (#920): a gut string let go, and its slack end slapping the hull."""
    rng = random.Random(931)
    out = [0.0] * dsp.seconds(0.9)
    count = dsp.seconds(0.8)
    string = [math.sin(p) + 0.5 * math.sin(2.01 * p) + 0.25 * math.sin(3.03 * p) for p in dsp.phase_of(dsp.ramp(count, 172, 118))]
    _place(out, 0.0, dsp.times(string, dsp.decay(count, 0.14)), 0.8)
    snap = dsp.seconds(0.12)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, snap), "bp", 1300, 0.9), dsp.decay(snap, 0.012)), 0.9)
    _place(out, 0.16, _thump(rng, dsp.seconds(0.3), 130, 0.05), 0.5)
    return _world(out, 0.4, 0.25)


MINOR_SECOND = 1.0595  # the ratio of a semitone: two saws this far apart grate


def _buzz(freqs, chop, drive, floor):
    """One alarm pulse, as long as `freqs` (a pitch in Hz per sample): two detuned saws a minor second apart (they grate), chopped by a square `chop` Hz, then driven hard and thinned of its lows."""
    count = len(freqs)
    voices = []
    for ratio in (1.0, MINOR_SECOND):
        phases = dsp.phase_of([f * ratio for f in freqs])
        voices.append([(p / dsp.TAU) % 1.0 * 2 - 1 for p in phases])
    gate = [0.45 + 0.55 * (1.0 if v > 0 else 0.0) for v in dsp.sine(count, chop)]
    raw = dsp.times(dsp.plus(*voices), gate)
    harsh = dsp.filt(dsp.shape(raw, drive), "hp", floor, 0.7)
    return dsp.fade(harsh, 0.003, 0.02)


def fuel_low():
    """The low-fuel alarm (#1597): one short, grating buzzer pulse. Steady pitch, at the pace of the slow beep."""
    pulse = _buzz([415.0] * dsp.seconds(0.3), 48, 5, 220)
    return dsp.normalize(dsp.widen(pulse, 4), 0.7)


def fuel_critical():
    """The nearly-dry alarm (#1597): a 0.3 s klaxon, two pulses a fourth apart, then 0.2 s of silence so the pod's other cues come through.

    Higher, louder and denser than `fuel_low`; the whole clip is the 10-tick period `LowFuelBeep` repeats it at.
    """
    count = dsp.seconds(0.3)
    half = count // 2
    freqs = [880.0] * half + [660.0] * (count - half)
    pulse = _buzz(freqs, 90, 9, 300)
    gap = [0.0] * dsp.seconds(0.2)
    return dsp.normalize(dsp.widen(pulse + gap, 4), 0.85)


def hull_critical():
    """The low-hull alarm (#1664): a 0.3 s whoop, a square sweeping down from 1.5 kHz to 420 Hz over a square an octave under it, rattled and hard-driven.

    Unlike the fuel buzzers (saws that hold a pitch), it falls, so a pilot tells the two apart without looking. `HullAlarm` repeats it
    faster as the hull empties, every 12 ticks at the fastest, so the whole whoop is shorter than that.
    """
    count = dsp.seconds(0.3)
    freqs = [1500.0 * math.pow(420.0 / 1500.0, i / count) for i in range(count)]
    voices = []
    for ratio, level in ((1.0, 1.0), (0.5, 0.6)):
        phases = dsp.phase_of([f * ratio for f in freqs])
        voices.append([level if (p / dsp.TAU) % 1.0 < 0.5 else -level for p in phases])
    rattle = [0.55 + 0.45 * v for v in dsp.sine(count, 34)]
    raw = dsp.times(dsp.plus(*voices), rattle)
    harsh = dsp.filt(dsp.shape(raw, 6), "hp", 260, 0.7)
    return dsp.normalize(dsp.widen(dsp.fade(harsh, 0.003, 0.03), 4), 0.85)


def rest():
    """Three seconds of silence: the placeholder of the layers' music slots, so the drone beds are all a layer plays until a score is dropped in."""
    count = dsp.seconds(3.0)
    return Clip([0.0] * count, [0.0] * count)


def coolant_quench():
    """The coolant system fires (#1666): a valve knocks open, a cold spray hisses and dies as the lava sets, and the new rock
    ticks as it cools. Higher and shorter than the lava's own roar, so the counter is never heard as the burn."""
    rng = random.Random(1666)
    out = [0.0] * dsp.seconds(0.9)
    _place(out, 0.0, _tick(rng, 0.03, 1800, 0.006), 0.7)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.15), 160, 0.03), 0.5)
    spray = dsp.seconds(0.7)
    hiss = dsp.times(dsp.filt(dsp.noise(rng, spray), "hp", 4200, 0.7), dsp.decay(spray, 0.18))
    _place(out, 0.02, hiss, 0.8)
    for at in (0.45, 0.58, 0.74):
        _place(out, at, _tick(rng, 0.02, 5200, 0.003), 0.25)
    return _world(out, 0.25, 0.15)


def light_out():
    """A light going out (#1937): a thrown flare burning down, a light tower's lamp going dark, and (as light.fizzle) a charge's
    fuse that will not take. The flame sputters, each pop sparser and weaker, falls in on itself with a soft breath, and the casing
    ticks as it cools. The tower plays it pitched down, a bigger lamp."""
    rng = random.Random(1937)
    out = [0.0] * dsp.seconds(1.2)
    # The sputter: pops of burning composition, thinning out over half a second.
    at = 0.0
    while at < 0.5:
        level = 1.0 - at / 0.6
        _place(out, at, _tick(rng, 0.03, rng.uniform(1200, 2600), 0.004), level * rng.uniform(0.5, 1.0))
        at += 0.02 + 0.12 * (at / 0.5) * rng.random() + 0.02 * rng.random()
    # The flame falls in: a soft, low breath that swells for a moment and is cut off.
    gasp = dsp.seconds(0.25)
    breath = dsp.times(dsp.filt(dsp.noise(rng, gasp), "lp", 500, 0.7), dsp.swell(gasp, 1.5))
    _place(out, 0.42, dsp.fade(breath, 0.0, 0.04), 1.6)
    # The casing cools: three faint ticks, each later and quieter.
    for at, level in ((0.75, 0.25), (0.92, 0.18), (1.08, 0.12)):
        _place(out, at, _tick(rng, 0.02, 3000, 0.003), level)
    return _world(out, 0.3, 0.15)


def _bubble(freq, tau, climb):
    """One bubble in water: a sine that climbs from `freq` by `climb` times as it dies, which is what makes it sound wet."""
    count = dsp.seconds(5 * tau)
    pitch = dsp.ramp(count, freq, freq * climb)
    return _hit([math.sin(p) for p in dsp.phase_of(pitch)], tau, 0.003)


def cab_leak():
    """The cab starting to flood (#2171): a seal gives with a wet knock, water gushes in and gurgles, and the gush settles into a
    run of bubbles. All of it low and wet, in a space as small as the cab: no hiss, no lone drop and no cave."""
    rng = random.Random(2171)
    out = [0.0] * dsp.seconds(1.8)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.2), 170, 0.04), 0.8)
    _place(out, 0.0, _tick(rng, 0.05, 900, 0.01), 0.8)
    # The gush: a band of water noise whose strength jumps some twenty times a second.
    count = dsp.seconds(1.3)
    steps = [0.25 + 0.75 * rng.random() for _ in range(32)]
    chop = dsp.filt([steps[i * 24 // dsp.RATE] for i in range(count)], "lp", 40, 0.7)
    water = dsp.filt(dsp.filt(dsp.noise(rng, count), "bp", 650, 0.8), "lp", 1800, 0.7)
    _place(out, 0.03, _hit(dsp.times(water, chop), 0.55, 0.05), 2.2)
    # The bubbles, thick at first and thinning out.
    at = 0.04
    while at < 1.55:
        level = 1.0 - at / 1.7
        _place(out, at, _bubble(rng.uniform(260, 950), rng.uniform(0.012, 0.028), rng.uniform(1.3, 1.9)), 0.4 * level * rng.uniform(0.4, 1.0))
        at += rng.uniform(0.008, 0.03) * (1 + 2.5 * (at / 1.55) ** 2)
    cab = dsp.fade(dsp.reverb(out, 0.15, 0.12), 0.0, 0.3)
    return dsp.normalize(dsp.widen(cab, 6), 0.7)


def air_low():
    """The cab's air running out (#2171), as the HUD's air line turns red: three quick dry taps on a hollow air bottle, each
    weaker. Metal and a rhythm, where the leak is water, so it is never heard as the leak again."""
    out = [0.0] * dsp.seconds(0.6)
    ring = dsp.seconds(0.2)
    bottle = ((1.0, 1.0, 0.045), (2.32, 0.35, 0.025), (3.9, 0.12, 0.012))
    tap = dsp.times(_brass(ring, 540, bottle), _soft(ring, 0.003))
    for at, level in ((0.0, 1.0), (0.13, 0.8), (0.26, 0.6)):
        _place(out, at, tap, level)
    return dsp.normalize(dsp.widen(dsp.fade(out, 0.0, 0.1), 4), 0.63)


# The bin's plate: a thin steel tray, its partials far out of tune and gone in a few hundredths of a second.
STEEL_BIN = ((1.0, 1.0, 0.045), (1.58, 0.6, 0.035), (2.83, 0.4, 0.022), (4.1, 0.2, 0.012))


def _ore_drop(seed, bin_hz, stone_hz, bounce):
    """A piece of ore dropping into the hold's steel bin (#1700): the stone's knock, the tray's short ring, and one smaller bounce
    `bounce` seconds later."""
    rng = random.Random(seed)
    out = [0.0] * dsp.seconds(0.3)
    ring = dsp.seconds(0.2)
    for at, level in ((0.0, 1.0), (bounce, 0.4)):
        _place(out, at, dsp.times(_brass(ring, bin_hz, STEEL_BIN), _soft(ring, 0.001)), 0.6 * level)
        _place(out, at, _stone(rng, stone_hz, 0.012), 0.8 * level)
    return dsp.normalize(_same(dsp.fade(dsp.filt(out, "lp", 4500, 0.7), 0.0, 0.08)), 0.6)


def ore_drop_1():
    return _ore_drop(1700, 640, 310, 0.075)


def ore_drop_2():
    return _ore_drop(1701, 700, 270, 0.092)


def ore_drop_3():
    return _ore_drop(1702, 590, 340, 0.064)


def ore_drop_4():
    return _ore_drop(1703, 665, 290, 0.108)


def cargo_full():
    """More load than the rotor can lift (#1700): the weight comes down on its stop, a dull thud on timber and steel, and the frame
    creaks once under it. A stop, not an alarm: no pitch held, nothing bright."""
    rng = random.Random(1704)
    out = [0.0] * dsp.seconds(0.55)
    count = dsp.seconds(0.4)
    _place(out, 0.0, dsp.times(_thump(rng, count, 105, 0.07), _soft(count, 0.002)), 1.0)
    _place(out, 0.0, dsp.times(_brass(count, 236, ((1.0, 1.0, 0.07), (1.49, 0.7, 0.05), (2.6, 0.35, 0.03))), _soft(count, 0.002)), 0.5)
    _place(out, 0.13, _creak(1705, 0.35, (420, 300), (60, 30), 6).left[: dsp.seconds(0.4)], 0.35)
    return dsp.normalize(_same(dsp.fade(dsp.filt(out, "lp", 1100, 0.7), 0.0, 0.12)), 0.62)


def roof_bolt():
    """A roof bolt driven home (#1700): the rod scrapes up its hole, two blows seat it, the second shorter and higher as the rock takes
    hold, and the plate rattles still."""
    rng = random.Random(1706)
    out = [0.0] * dsp.seconds(0.75)
    count = dsp.seconds(0.14)
    scrape = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 900, 1700), 2.0), dsp.swell(count, 1.0))
    _place(out, 0.0, scrape, 0.5)
    blow = dsp.seconds(0.4)
    for at, freq, level in ((0.14, 410, 1.0), (0.33, 465, 0.85)):
        rod = _brass(blow, freq, ((1.0, 1.0, 0.05), (2.76, 0.6, 0.035), (5.4, 0.25, 0.018)))
        _place(out, at, dsp.times(rod, _soft(blow, 0.001)), 0.6 * level)
        _place(out, at, _thump(rng, blow, 130, 0.035), 0.8 * level)
    for at, level in ((0.4, 0.25), (0.45, 0.16), (0.49, 0.1)):
        _place(out, at, _tick(rng, 0.04, 1500, 0.006), level)
    return _world(out, 0.3, 0.2, level=0.6)


def scanner_ping():
    """The sonar's ping (#1700): the transducer's relay closes, one plain tone goes out, sagging a little as it dies, and the rock
    hands a fainter copy back. One tone and its echo, where the return gauge's chime is two struck bells."""
    rng = random.Random(1707)
    out = [0.0] * dsp.seconds(1.3)
    _place(out, 0.0, _tick(rng, 0.03, 1300, 0.005), 0.35)
    count = dsp.seconds(0.9)
    sag = [905 - 25 * i / count for i in range(count)]
    phases = dsp.phase_of(sag)
    tone = _hit([math.sin(p) + 0.18 * math.sin(2 * p) for p in phases], 0.16, 0.006)
    _place(out, 0.02, tone, 0.8)
    _place(out, 0.44, dsp.filt(tone, "lp", 900, 0.7), 0.22)
    return _world(dsp.fade(out, 0.002, 0.0), 0.5, 0.25, level=0.33)


def ui_confirm():
    """A terminal takes note (#1700): a relay pulls in, its contact settles, and one low, soft tone of the terminal's voice (`_blips`)
    answers. One tone, where a purchase climbs three."""
    rng = random.Random(1708)
    out = [0.0] * dsp.seconds(0.32)
    _place(out, 0.0, _tick(rng, 0.03, 1500, 0.005), 1.0)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.12), 190, 0.02), 0.45)
    _place(out, 0.035, _tick(rng, 0.03, 2100, 0.003), 0.45)
    count = dsp.seconds(0.2)
    tone = dsp.fade([math.tanh(2 * v) for v in dsp.sine(count, 523.25)], 0.008, 0.12)
    _place(out, 0.07, tone, 0.3)
    return dsp.normalize(_same(dsp.fade(dsp.filt(out, "lp", 3500, 0.7), 0.002, 0.03)), 0.35)


def transmission_incoming():
    """A transmission comes in (#1700): the tape reel's relay drops, the carrier hisses up, and a teleprinter's two tones chatter
    a line of it. Longer than Hal's click and hum, and busy where his is still."""
    rng = random.Random(1709)
    out = [0.0] * dsp.seconds(0.95)
    _place(out, 0.0, _tick(rng, 0.04, 1200, 0.008), 1.0)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.15), 150, 0.03), 0.5)
    count = dsp.seconds(0.85)
    hiss = dsp.fade(dsp.filt(dsp.noise(rng, count), "bp", 1400, 0.8), 0.06, 0.2)
    _place(out, 0.05, hiss, 0.16)
    # Eighteen marks and spaces, 36 ms each. The phase runs on through a change of tone, so none clicks.
    marks = "101101001011001101"
    unit = dsp.seconds(0.036)
    freqs = [620.0 if marks[i // unit] == "1" else 790.0 for i in range(len(marks) * unit)]
    keyed = dsp.fade([math.tanh(1.5 * math.sin(p)) for p in dsp.phase_of(freqs)], 0.015, 0.05)
    _place(out, 0.16, keyed, 0.3)
    _place(out, 0.88, _tick(rng, 0.04, 1500, 0.005), 0.5)
    return dsp.normalize(dsp.widen(dsp.fade(dsp.filt(out, "lp", 3000, 0.7), 0.002, 0.02), 5), 0.25)


def pad_ride():
    """The pad's ride (#1700): clamps close on the pod, a winding motor hauls up to speed and is let go, the air brake dumps, and the
    clamps open. Machinery from end to end. It is heard where the ride starts and where it ends."""
    rng = random.Random(1710)
    out = [0.0] * dsp.seconds(1.7)
    clamp = dsp.seconds(0.35)
    jaw = dsp.times(_brass(clamp, 300, ((1.0, 1.0, 0.07), (2.3, 0.6, 0.045), (3.9, 0.35, 0.03))), _soft(clamp, 0.001))
    for at, level in ((0.0, 0.8), (0.09, 0.6), (1.42, 0.5)):
        _place(out, at, jaw, 0.6 * level)
        _place(out, at, _thump(rng, clamp, 85, 0.05), level)
    # The motor: a buzz of low harmonics climbing for a second, its gear teeth growling, cut as the clutch lets go.
    count = dsp.seconds(1.15)
    climb = [60 + 150 * math.pow(min(1.0, i / dsp.seconds(0.95)), 1.6) for i in range(count)]
    phases = dsp.phase_of(climb)
    motor = [math.sin(p) + 0.6 * math.sin(2 * p) + 0.45 * math.sin(3 * p) + 0.3 * math.sin(5 * p) for p in phases]
    teeth = [0.7 + 0.3 * math.sin(p / 4) for p in phases]
    load = [min(1.0, i / dsp.seconds(0.5)) for i in range(count)]
    _place(out, 0.12, dsp.fade(dsp.times(dsp.times(motor, teeth), load), 0.02, 0.18), 0.32)
    # The air brake.
    gust = dsp.seconds(0.45)
    air = dsp.filt(dsp.filt(dsp.noise(rng, gust), "hp", 900, 0.7), "lp", 3200, 0.7)
    _place(out, 1.08, _hit(air, 0.11, 0.015), 0.6)
    return _world(dsp.fade(out, 0.002, 0.0), 0.4, 0.2, level=0.6)


def refuel():
    """Fuel going in (#1700): the nozzle knocks into the filler neck, a hand pump throws four strokes with the fuel slopping after each,
    and the nozzle clicks off."""
    rng = random.Random(1711)
    out = [0.0] * dsp.seconds(1.65)
    neck = dsp.seconds(0.2)
    spout = dsp.times(_brass(neck, 480, ((1.0, 1.0, 0.03), (2.6, 0.5, 0.02), (4.7, 0.25, 0.012))), _soft(neck, 0.001))
    _place(out, 0.0, spout, 0.6)
    _place(out, 0.0, _thump(rng, neck, 160, 0.03), 0.6)
    for stroke in range(4):
        at = 0.16 + 0.3 * stroke
        count = dsp.seconds(0.28)
        surge = dsp.filt(dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 380, 720), 1.1), "lp", 1600, 0.7)
        _place(out, at, dsp.times(surge, dsp.swell(count, 1.2)), 1.5)
        _place(out, at, _thump(rng, dsp.seconds(0.15), 120, 0.035), 0.45)
        for _ in range(5):
            slop = _bubble(rng.uniform(220, 520), rng.uniform(0.014, 0.026), rng.uniform(1.2, 1.6))
            _place(out, at + rng.uniform(0.08, 0.28), slop, rng.uniform(0.15, 0.35))
    _place(out, 1.45, _tick(rng, 0.04, 1700, 0.006), 0.9)
    _place(out, 1.45, spout, 0.25)
    return _world(dsp.fade(out, 0.002, 0.0), 0.25, 0.12, level=0.6)


def nanobots():
    """Hull nanobots at work (#1700): a swarm of small tools, picks, files and ratchets, on thin plate. They come on, crowd in and thin
    out. No single blow stands out, so it is never one hammer on an anvil."""
    rng = random.Random(1712)
    length = 1.3
    out = [0.0] * dsp.seconds(length)
    for _ in range(85):
        at = (rng.random() + rng.random()) / 2 * (length - 0.12)
        level = rng.uniform(0.25, 0.6)
        _place(out, at, _tick(rng, 0.03, rng.uniform(1100, 3000), rng.uniform(0.002, 0.005)), level)
        tap = dsp.seconds(0.05)
        plate = _brass(tap, rng.uniform(700, 1900), ((1.0, 1.0, 0.009), (2.4, 0.4, 0.005)))
        _place(out, at, dsp.times(plate, _soft(tap, 0.001)), level * 0.4)
    # Two ratchets run through the swarm.
    for start, gap, band in ((0.22, 0.027, 1500), (0.7, 0.033, 1250)):
        for tooth in range(10):
            _place(out, start + gap * tooth, _tick(rng, 0.02, band, 0.003), 0.45)
    return _world(dsp.filt(out, "lp", 4500, 0.7), 0.2, 0.15, level=0.43)


def hull_crash():
    """The hull taking a blow (#1700): plate buckles with a deep, dead boom, the frame groans out of tune, and what was loose in the
    cab rattles down. `PodCues` plays it lower and louder the harder the hit."""
    rng = random.Random(1713)
    out = [0.0] * dsp.seconds(1.1)
    count = dsp.seconds(0.9)
    _place(out, 0.0, _sub(count, 120, 48, 0.12, 0.002), 1.0)
    crunch = dsp.filt(dsp.noise(rng, count), "lp", 1300, 0.7)
    _place(out, 0.0, _hit(crunch, 0.045, 0.001), 1.6)
    plate = _brass(count, 172, ((1.0, 1.0, 0.16), (1.41, 0.8, 0.13), (2.23, 0.6, 0.1), (3.37, 0.4, 0.07), (5.13, 0.25, 0.04)))
    buckle = [0.75 + 0.25 * v for v in dsp.sine(count, 27)]
    _place(out, 0.004, dsp.times(dsp.times(plate, buckle), _soft(count, 0.002)), 0.5)
    for n in range(9):
        at = 0.14 + 0.07 * n + 0.04 * rng.random()
        level = 0.3 * (1 - n / 10)
        _place(out, at, _tick(rng, 0.03, rng.uniform(900, 2200), 0.005), level)
        _place(out, at, _stone(rng, rng.uniform(240, 600), 0.01), level * 0.7)
    return _world(dsp.shape(dsp.scale(out, 0.5), 2.5), 0.4, 0.2, level=0.64)


def _rasp():
    """One rasp of the reed in the helmet, thin and dry (#1700). Smaller than the cab's buzzers, and one reed where theirs are two that
    grate."""
    count = dsp.seconds(0.16)
    phases = dsp.phase_of([520.0] * count)
    reed = [math.tanh(4 * (math.sin(p) + 0.5 * math.sin(2 * p) + 0.4 * math.sin(3 * p))) for p in phases]
    chopped = dsp.times(reed, [0.75 + 0.25 * v for v in dsp.sine(count, 62)])
    return dsp.fade(dsp.filt(dsp.filt(chopped, "hp", 420, 0.7), "lp", 3800, 0.7), 0.004, 0.04)


def suit_warning():
    """The suit's reserve runs low (#1700): one rasp."""
    return dsp.normalize(_same(_rasp()), 0.62)


def suit_critical():
    """The suit's reserve is nearly gone (#1700): two rasps close together. `SuitTicker` plays it once a second, and drawn out and low when
    the reserve is spent."""
    out = [0.0] * dsp.seconds(0.37)
    for at in (0.0, 0.2):
        _place(out, at, _rasp(), 1.0)
    return dsp.normalize(_same(out), 0.64)


def _cue(out, tail, wet, level):
    """A cue at a place: `_world`, with nothing under 30 Hz to push the speaker and a start from silence, so it neither thumps nor clicks."""
    return _world(dsp.fade(dsp.filt(out, "hp", 30, 0.7), 0.001, 0.0), tail, wet, level)


def cargo_jettison():
    """A stack or a hold let go (#2448): the bay's flap falls open on its stop, and the load tumbles out over the sill and lands loose."""
    rng = random.Random(2448)
    out = [0.0] * dsp.seconds(1.15)
    flap = dsp.seconds(0.35)
    _place(out, 0.0, _tick(rng, 0.03, 1500, 0.005), 0.6)
    _place(out, 0.04, _thump(rng, flap, 120, 0.05), 0.9)
    _place(out, 0.04, dsp.times(_brass(flap, 265, ((1.0, 1.0, 0.06), (1.53, 0.7, 0.045), (2.9, 0.35, 0.025))), _soft(flap, 0.001)), 0.55)
    # The load: knocks on the sill at first, then on the ground, each lower and further apart.
    at = 0.14
    for n in range(11):
        level = 0.75 - 0.05 * n
        _place(out, at, _stone(rng, rng.uniform(180, 420), 0.022), level)
        if n < 5:
            ring = dsp.seconds(0.15)
            _place(out, at, dsp.times(_brass(ring, rng.uniform(520, 700), STEEL_BIN), _soft(ring, 0.001)), 0.3 * level)
        at += 0.035 + 0.006 * n + 0.03 * rng.random()
    return _cue(out, 0.25, 0.15, level=0.6)


def _strain(seed, length, freqs, rates, crack_at):
    """Rock and timber under load, close by (#2448): stick-slip pulses rung by a sliding band and its body an octave down, dry, with a
    crack at each of `crack_at` seconds. It climbs to its end, so it reads as something about to go."""
    rng = random.Random(seed)
    count = dsp.seconds(length)
    phase = 0.0
    pulses = []
    for rate in dsp.ramp(count, *rates):
        phase += rate * (0.7 + 0.6 * rng.random()) / RATE
        pulses.append(0.0)
        if phase >= 1.0:
            phase -= 1.0
            pulses[-1] = 0.5 + 0.5 * rng.random()
    slide = dsp.ramp(count, *freqs)
    ring = dsp.plus(dsp.filt(pulses, "bp", slide, 9), dsp.scale(dsp.filt(pulses, "bp", [f / 2 for f in slide], 6), 0.8))
    ring = dsp.scale(ring, 1 / dsp.peak(ring))
    out = dsp.times(ring, [0.35 + 0.65 * i / count for i in range(count)])
    for at in crack_at:
        _place(out, at, _stone(rng, 260, 0.014), 0.7)
        _place(out, at, _tick(rng, 0.03, 1700, 0.005), 0.6)
    return dsp.fade(out, 0.01, 0.12)


def roof_creak():
    """The roof about to come down (#2448), three seconds before it does: a warning, so it is close, dry and climbing, and it cracks
    three times. The layer's own far creak (`layer_1_creak`) sags and rings in a room."""
    return _cue(dsp.shape(_strain(2449, 1.7, (230, 420), (26, 60), (0.55, 1.05, 1.4)), 2.0), 0.25, 0.12, level=0.62)


def rock_shatter():
    """A rock from the roof breaking on a person (#2448): one hard knock, split at once, and its pieces scattering."""
    rng = random.Random(2450)
    out = [0.0] * dsp.seconds(0.75)
    count = dsp.seconds(0.4)
    _place(out, 0.0, _thump(rng, count, 115, 0.05), 1.0)
    split = dsp.filt(dsp.noise(rng, count), "bp", 1100, 0.8)
    _place(out, 0.0, _hit(split, 0.03, 0.001), 1.2)
    _stones(rng, out, [0.03 + 0.5 * math.pow(rng.random(), 1.5) for _ in range(26)], (350, 1500), 0.014, lambda at: 0.6 * (1 - at / 0.7))
    return _cue(out, 0.25, 0.15, level=0.6)


def grain_tighten():
    """The grained crust half a second before it flexes (#2448): two quick dry cracks of fibre and a short rising strain. A warning, over
    before the squeeze it warns of."""
    rng = random.Random(2451)
    out = _strain(2452, 0.42, (420, 700), (50, 120), (0.02, 0.13))
    _place(out, 0.0, _thump(rng, dsp.seconds(0.2), 170, 0.03), 0.5)
    return _cue(dsp.shape(out, 3.0), 0.12, 0.1, level=0.5)


def grain_squeeze():
    """The grain flexes shut (#2448): a deep fibrous groan bearing in, and a dull crunch at its height."""
    rng = random.Random(2453)
    out = dsp.scale(_strain(2454, 0.8, (260, 130), (90, 30), (0.3,)), 0.8)
    _place(out, 0.0, _sub(dsp.seconds(0.7), 95, 48, 0.2, 0.03), 0.9)
    crunch = dsp.filt(dsp.noise(rng, dsp.seconds(0.3)), "lp", 700, 0.7)
    _place(out, 0.28, _hit(crunch, 0.06, 0.01), 1.6)
    return _cue(out, 0.25, 0.15, level=0.46)


def grain_soak():
    """Water or lava taken up by the grain (#2448): a short dry draught in, and three bubbles going under."""
    rng = random.Random(2455)
    out = [0.0] * dsp.seconds(0.5)
    count = dsp.seconds(0.38)
    draw = dsp.filt(dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 900, 320), 1.6), "lp", 1800, 0.7)
    _place(out, 0.0, dsp.times(draw, dsp.swell(count, 1.3)), 1.4)
    for at, freq in ((0.08, 420), (0.17, 330), (0.27, 250)):
        _place(out, at, _bubble(freq, 0.02, 0.7), 0.4)
    return _cue(out, 0.15, 0.12, level=0.4)


def drill_skate():
    """The bit skating across the grain (#2448): steel chattering on something it cannot bite, twice a second. Dry and rough, a tooth
    skipping, with no squeal held long enough to be a tone."""
    rng = random.Random(2456)
    out = [0.0] * dsp.seconds(0.37)
    for n in range(9):
        at = 0.036 * n + 0.008 * rng.random()
        tooth = dsp.seconds(0.06)
        level = 0.9 - 0.05 * n
        bit = _brass(tooth, rng.uniform(820, 980), ((1.0, 1.0, 0.012), (2.37, 0.7, 0.009), (4.1, 0.4, 0.005)))
        _place(out, at, dsp.times(bit, _soft(tooth, 0.001)), 0.6 * level)
        _place(out, at, _tick(rng, 0.04, 2300, 0.007), 0.8 * level)
    return _cue(out, 0.12, 0.1, level=0.55)


def winch():
    """The hand winch hauling (#2448): the pawl drops, the drum grinds round a tooth and takes the strain. Under half a second, so each
    clank is over before the next."""
    rng = random.Random(2460)
    out = [0.0] * dsp.seconds(0.4)
    pawl = dsp.seconds(0.2)
    _place(out, 0.0, dsp.times(_brass(pawl, 340, ((1.0, 1.0, 0.035), (2.2, 0.6, 0.025), (3.7, 0.35, 0.015))), _soft(pawl, 0.001)), 0.7)
    _place(out, 0.0, _thump(rng, pawl, 110, 0.035), 0.8)
    drum = dsp.seconds(0.26)
    grind = dsp.times(dsp.filt(dsp.noise(rng, drum), "bp", 520, 1.4), [0.5 + 0.5 * max(0.0, v) for v in dsp.sine(drum, 38)])
    _place(out, 0.07, dsp.times(grind, dsp.swell(drum, 0.8)), 0.7)
    return _cue(out, 0.1, 0.12, level=0.6)


def bolt_shot():
    """The bolt driver fires (#2448): a slug of pressed air knocks the bolt out, the piston slaps home and the air spits after it."""
    rng = random.Random(2461)
    out = [0.0] * dsp.seconds(0.4)
    count = dsp.seconds(0.3)
    _place(out, 0.0, _thump(rng, count, 170, 0.03), 1.0)
    burst = dsp.filt(dsp.filt(dsp.noise(rng, count), "hp", 500, 0.7), "lp", 3800, 0.7)
    _place(out, 0.0, _hit(burst, 0.03, 0.001), 1.0)
    _place(out, 0.055, dsp.times(_brass(count, 610, ((1.0, 1.0, 0.025), (2.6, 0.5, 0.015))), _soft(count, 0.001)), 0.45)
    _place(out, 0.08, _hit(burst, 0.07, 0.01), 0.25)
    return _cue(out, 0.2, 0.15, level=0.62)


def kit_throw():
    """A flare, a decoy or a charge leaving the hand (#2448): cloth, and a short turn of air."""
    rng = random.Random(2462)
    out = [0.0] * dsp.seconds(0.3)
    cloth = dsp.seconds(0.09)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, cloth), "lp", 900, 0.7), dsp.swell(cloth, 1.0)), 0.6)
    air = dsp.seconds(0.22)
    whirl = dsp.filt(dsp.noise(rng, air), "bp", dsp.ramp(air, 500, 1100), 2.0)
    _place(out, 0.05, dsp.times(whirl, dsp.swell(air, 1.6)), 1.0)
    return _cue(out, 0.1, 0.1, level=0.25)


def flare_light():
    """A flare catching (#2448): the cap is struck, the composition spits twice and flares up into a steady burn. Its end is
    `light_out`."""
    rng = random.Random(2463)
    out = [0.0] * dsp.seconds(1.2)
    _place(out, 0.0, _tick(rng, 0.03, 1900, 0.005), 0.8)
    for at in (0.09, 0.15, 0.19):
        _place(out, at, _tick(rng, 0.04, rng.uniform(1300, 2400), 0.007), 0.5)
    count = dsp.seconds(0.98)
    burn = dsp.filt(dsp.filt(dsp.noise(rng, count), "bp", 1200, 0.6), "lp", 3400, 0.7)
    spit = [0.6 + 0.4 * v for v in dsp.filt(dsp.noise(rng, count), "lp", 26, 0.7)]
    rise = [min(1.0, i / dsp.seconds(0.05)) * (0.35 + 0.65 * math.exp(-i / RATE / 0.22)) for i in range(count)]
    _place(out, 0.21, dsp.fade(dsp.times(dsp.times(burn, spit), rise), 0.0, 0.45), 1.3)
    roar = dsp.filt(dsp.noise(rng, count), "lp", 260, 0.7)
    _place(out, 0.21, _hit(roar, 0.16, 0.02), 1.4)
    return _cue(out, 0.2, 0.12, level=0.36)


def decoy_ring():
    """The thrown decoy (#2448): a clockwork clapper rattling five times on a tin gong, once a second. Flat and hurried, no bell to
    be fond of: it is meant to be the loudest fool in the hall."""
    rng = random.Random(2464)
    out = [0.0] * dsp.seconds(0.7)
    tin = ((1.0, 1.0, 0.07), (1.34, 0.8, 0.055), (2.21, 0.6, 0.04), (3.6, 0.35, 0.02))
    ring = dsp.seconds(0.35)
    for n in range(5):
        _place(out, 0.075 * n, dsp.times(_brass(ring, 705, tin), _soft(ring, 0.001)), 0.8 - 0.06 * n)
        _place(out, 0.075 * n, _tick(rng, 0.03, 1700, 0.004), 0.6)
    return _cue(out, 0.2, 0.15, level=0.45)


def stalk_cough():
    """A stalk bursting (#2448): a wet cough of breath, and the flesh of it slapping down."""
    rng = random.Random(2465)
    out = [0.0] * dsp.seconds(0.85)
    count = dsp.seconds(0.4)
    throat = dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 620, 260), 1.8)
    flutter = [0.6 + 0.4 * v for v in dsp.sine(count, 31)]
    _place(out, 0.0, _hit(dsp.times(throat, flutter), 0.09, 0.008), 1.8)
    _place(out, 0.0, _sub(count, 130, 70, 0.08, 0.006), 0.5)
    for at, level in ((0.17, 1.0), (0.27, 0.55), (0.4, 0.35)):
        slap = dsp.seconds(0.15)
        _place(out, at, _hit(dsp.filt(dsp.noise(rng, slap), "lp", 1100, 0.9), 0.025, 0.002), 1.3 * level)
        _place(out, at + 0.01, _bubble(rng.uniform(260, 420), 0.022, 1.5), 0.5 * level)
    return _cue(out, 0.3, 0.18, level=0.6)


def hull_burning():
    """The hull in lava (#2448), every three quarters of a second: molten rock spitting on plate over a low boil, and the plate
    ticking as it swells. The loudest of the pod's hisses: it is the hull going."""
    rng = random.Random(2470)
    count = dsp.seconds(0.85)
    out = [0.0] * count
    sizzle = dsp.filt(dsp.filt(dsp.noise(rng, count), "bp", 1500, 0.5), "lp", 4200, 0.7)
    grain = [0.45 + 0.55 * abs(v) for v in dsp.filt(dsp.noise(rng, count), "lp", 70, 0.7)]
    _place(out, 0.0, dsp.times(dsp.times(sizzle, grain), dsp.fade([1.0] * count, 0.03, 0.4)), 1.1)
    boil = dsp.filt(dsp.noise(rng, count), "lp", 190, 0.9)
    _place(out, 0.0, dsp.fade(boil, 0.05, 0.35), 2.6)
    for at in (0.02, 0.11, 0.24, 0.33, 0.47, 0.6):
        _place(out, at + 0.02 * rng.random(), _brass(dsp.seconds(0.06), rng.uniform(700, 1300), ((1.0, 1.0, 0.012), (2.7, 0.5, 0.007))), 0.5)
        _place(out, at + 0.03 * rng.random(), _bubble(rng.uniform(120, 240), 0.03, 1.5), 0.5)
    return _cue(dsp.shape(dsp.scale(out, 0.6), 2.0), 0.15, 0.1, level=0.52)


def lining_place():
    """A slag brick set in the bore's wall (#2448): it scrapes in and is knocked home."""
    rng = random.Random(2471)
    out = [0.0] * dsp.seconds(0.4)
    count = dsp.seconds(0.13)
    scrape = dsp.times(dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 700, 1100), 1.5), dsp.swell(count, 1.0))
    _place(out, 0.0, scrape, 0.6)
    for at, level in ((0.12, 1.0), (0.23, 0.6)):
        _place(out, at, _thump(rng, dsp.seconds(0.15), 145, 0.03), 0.7 * level)
        _place(out, at, _stone(rng, 390, 0.018), 0.7 * level)
    return _cue(out, 0.15, 0.12, level=0.5)


def lining_tick():
    """A hairline in a lining brick (#715): one small dry tick of stone, and a grain that falls after it. It only informs."""
    rng = random.Random(7151)
    out = [0.0] * dsp.seconds(0.4)
    _place(out, 0.0, _stone(rng, 620, 0.016), 0.9)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.12), 210, 0.02), 0.5)
    _place(out, 0.17, _stone(rng, 880, 0.01), 0.35)
    return _cue(out, 0.12, 0.1, level=0.5)


def lining_creak():
    """A lining brick cracks open (#715), six seconds before it lets lava in: the wall strains upwards, splits twice, and the lava
    behind it growls. A warning, so it is close and dry, and louder than the bricks being laid."""
    out = dsp.shape(_strain(7152, 1.3, (170, 330), (22, 48), (0.5, 0.95)), 2.0)
    rng = random.Random(7153)
    count = len(out)
    growl = dsp.fade(dsp.filt(dsp.noise(rng, count), "lp", 130, 1.0), 0.4, 0.4)
    _place(out, 0.0, growl, 1.6)
    return _cue(out, 0.25, 0.12, level=0.58)


def lining_spit():
    """A cracked brick spits lava at the hull (#715), every three seconds for one and a half: pressure lets go through the crack, and
    the molten rock slaps on the plate and spatters. It says when, and
    stays under `hull_burning`, which says that the hull is going."""
    rng = random.Random(7154)
    count = dsp.seconds(1.5)
    out = [0.0] * count
    rush = dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 620, 260), 0.7)
    _place(out, 0.0, dsp.fade(dsp.times(rush, dsp.decay(count, 0.7)), 0.02, 0.4), 1.3)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.4), 90, 0.07), 1.0)
    for n in range(14):
        _place(out, 0.05 + 0.085 * n + 0.03 * rng.random(), _bubble(rng.uniform(140, 320), 0.035, 1.6), 0.8 - 0.04 * n)
    return _cue(dsp.shape(out, 1.6), 0.3, 0.12, level=0.36)


def brick_press():
    """The brick press closing on a brick (#2508), one every 0.4 s: the ram lets its air go, comes down on the mould with a dull iron
    knock, and the spoil crunches under it. Lower and heavier than `lining_place`, whose brick is set by hand."""
    rng = random.Random(2508)
    out = [0.0] * dsp.seconds(0.4)
    air = dsp.seconds(0.1)
    _place(out, 0.0, dsp.times(dsp.filt(dsp.noise(rng, air), "bp", dsp.ramp(air, 1300, 800), 0.9), dsp.swell(air, 1.0)), 0.5)
    _place(out, 0.09, _thump(rng, dsp.seconds(0.2), 95, 0.045), 0.9)
    _place(out, 0.09, _brass(dsp.seconds(0.2), 310, ((1.0, 1.0, 0.03), (2.6, 0.4, 0.02))), 0.35)
    for n in range(6):
        _place(out, 0.1 + 0.02 * n, _stone(rng, rng.uniform(300, 520), 0.012), 0.4 - 0.05 * n)
    return _cue(out, 0.15, 0.12, level=0.5)


def glaze_burn():
    """The heat shield spending a brick (#2448), in lava one every 0.4 s at tier 1 and every 0.8 s at tier 3: slag glaze crazing in a run of
    glassy cracks. Bright and brief over `hull_burning`'s boil, so a pilot hears what still stands between."""
    rng = random.Random(2472)
    out = [0.0] * dsp.seconds(0.4)
    at = 0.0
    for n in range(14):
        level = 0.9 - 0.045 * n
        shard = dsp.seconds(0.05)
        glass = _brass(shard, rng.uniform(1900, 3100), ((1.0, 1.0, 0.01), (1.62, 0.6, 0.007)))
        _place(out, at, dsp.times(glass, _soft(shard, 0.0005)), 0.4 * level)
        _place(out, at, _tick(rng, 0.03, 2600, 0.004), level)
        at += 0.012 + 0.025 * rng.random()
    _place(out, 0.0, _stone(rng, 330, 0.02), 0.5)
    return _cue(dsp.shape(out, 2.0), 0.1, 0.1, level=0.4)


def seep_hiss():
    """Gas leaking from a pocket under the drill (#2448): a narrow, whistling leak through a crack in rock. It warns, faster as the
    pocket nears, so it is thin and high where lava and steam are broad."""
    rng = random.Random(2473)
    count = dsp.seconds(0.42)
    noise = dsp.noise(rng, count)
    leak = dsp.plus(dsp.filt(noise, "bp", dsp.ramp(count, 1750, 1500), 9), dsp.scale(dsp.filt(noise, "bp", 2900, 5), 0.6))
    flutter = [0.8 + 0.2 * v for v in dsp.sine(count, 23)]
    puff = [min(1.0, i / dsp.seconds(0.03)) * math.exp(-i / RATE / 0.16) for i in range(count)]
    return _cue(dsp.times(dsp.times(leak, flutter), puff), 0.1, 0.08, level=0.6)


def signal_crackle():
    """The pod's signal breaking up (#2448): a loose contact on the line, a few dry snaps and a scrap of hiss."""
    rng = random.Random(2474)
    out = [0.0] * dsp.seconds(0.3)
    at = 0.0
    while at < 0.14:
        _place(out, at, _tick(rng, 0.03, rng.uniform(800, 1500), 0.005), rng.uniform(0.4, 1.0))
        at += 0.008 + 0.03 * rng.random()
    count = dsp.seconds(0.13)
    _place(out, 0.01, dsp.fade(dsp.filt(dsp.noise(rng, count), "bp", 1300, 1.0), 0.01, 0.06), 0.3)
    return dsp.normalize(dsp.widen(dsp.fade(dsp.filt(out, "lp", 2600, 0.7), 0.001, 0.03), 4), 0.45)


def signal_lost():
    """The signal gone (#2448): the line's tone runs down like a tape let go, the relay drops, and nothing is on the line."""
    rng = random.Random(2475)
    out = [0.0] * dsp.seconds(1.5)
    count = dsp.seconds(0.95)
    fall = [70 + 390 * math.pow(1 - i / count, 1.7) for i in range(count)]
    tone = [math.tanh(1.8 * math.sin(p)) for p in dsp.phase_of(fall)]
    hiss = dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 1500, 400), 1.0)
    _place(out, 0.0, dsp.fade(dsp.plus(dsp.scale(tone, 0.5), dsp.scale(hiss, 0.35)), 0.01, 0.12), 1.0)
    _place(out, 0.96, _thump(rng, dsp.seconds(0.4), 85, 0.09), 1.0)
    _place(out, 0.96, _tick(rng, 0.04, 1300, 0.007), 0.7)
    return dsp.normalize(dsp.widen(dsp.fade(dsp.filt(out, "lp", 3000, 0.7), 0.002, 0.1), 5), 0.46)


def drifter_hiss():
    """A drifter's gas pressing at its skin (#2448): a breath through a wet slit, with the skin stretching under it. It plays once a second
    while one swells, up to an octave higher as it fills (`Drifter`). Skin and
    breath are in it both, where the leak under the drill (`seep_hiss`) is a thin whistle."""
    rng = random.Random(1212)
    count = dsp.seconds(0.8)
    noise = dsp.noise(rng, count)
    breath = dsp.plus(dsp.filt(noise, "bp", dsp.ramp(count, 850, 1250), 1.6), dsp.scale(dsp.filt(noise, "bp", 2300, 2.0), 0.3))
    flutter = [0.75 + 0.25 * v for v in dsp.sine(count, 17)]
    press = [min(1.0, i / dsp.seconds(0.06)) * (0.55 + 0.45 * i / count) for i in range(count)]
    out = dsp.fade(dsp.times(dsp.times(breath, flutter), press), 0.0, 0.2)
    skin = dsp.filt(_strain(1213, 0.7, (300, 470), (38, 75), ()), "lp", 900, 0.7)
    _place(out, 0.04, skin, 0.5)
    return _cue(dsp.shape(out, 1.5), 0.12, 0.1, level=0.43)


def drifter_burst():
    """A drifter letting go (#2448): the wet skin gives with a slack pop, the flaps of it slap, and the gas sighs out and sinks. Soft and
    close, with no boom under it: what harms is the cloud it leaves, not a blast."""
    rng = random.Random(1214)
    out = [0.0] * dsp.seconds(1.35)
    skin = dsp.seconds(0.2)
    _place(out, 0.0, _hit(dsp.filt(dsp.noise(rng, skin), "bp", dsp.ramp(skin, 900, 320), 1.4), 0.035, 0.003), 1.6)
    _place(out, 0.0, _sub(skin, 210, 120, 0.05, 0.004), 0.5)
    for at, level in ((0.07, 0.8), (0.13, 0.5), (0.22, 0.3)):
        _place(out, at, _hit(dsp.filt(dsp.noise(rng, skin), "lp", 1300, 0.9), 0.02, 0.002), level)
        _place(out, at + 0.01, _bubble(rng.uniform(300, 520), 0.02, 1.6), 0.4 * level)
    count = dsp.seconds(1.2)
    gas = dsp.filt(dsp.noise(rng, count), "bp", dsp.ramp(count, 1500, 480), 1.1)
    _place(out, 0.03, dsp.fade(_hit(gas, 0.4, 0.05), 0.0, 0.3), 1.1)
    return _cue(dsp.shape(out, 1.3), 0.3, 0.15, level=0.42)


def lampless_hurt():
    """A Retained struck (#2448): a blow on something hollow and dry, and the breath knocked out of it with no voice in it."""
    rng = random.Random(2480)
    out = [0.0] * dsp.seconds(0.5)
    count = dsp.seconds(0.35)
    _place(out, 0.0, _thump(rng, count, 150, 0.035), 0.8)
    _place(out, 0.0, _stone(rng, 215, 0.03), 0.8)
    breath = dsp.plus(dsp.filt(dsp.noise(rng, count), "bp", 480, 4), dsp.scale(dsp.filt(dsp.noise(rng, count), "bp", 1150, 5), 0.6))
    _place(out, 0.04, _hit(breath, 0.09, 0.02), 1.5)
    return _cue(out, 0.3, 0.2, level=0.6)


def lampless_death():
    """A Retained coming apart (#2448): a long breath let go that never becomes a word, sinking, and the ash of it pattering down."""
    rng = random.Random(2481)
    out = [0.0] * dsp.seconds(1.9)
    count = dsp.seconds(1.5)
    breath = dsp.noise(rng, count)
    low = dsp.filt(breath, "bp", dsp.ramp(count, 560, 270), 5)
    high = dsp.filt(breath, "bp", dsp.ramp(count, 1300, 820), 6)
    shake = [0.8 + 0.2 * v for v in dsp.sine(count, 6.5)]
    _place(out, 0.0, dsp.times(dsp.times(dsp.plus(low, dsp.scale(high, 0.5)), shake), dsp.swell(count, 1.3)), 1.6)
    _place(out, 0.05, _sub(count, 90, 45, 0.4, 0.1), 0.35)
    for _ in range(34):
        at = 0.7 + 1.1 * rng.random()
        _place(out, at, _tick(rng, 0.02, rng.uniform(1200, 2600), 0.003), 0.18 * (1 - (at - 0.7) / 1.3))
    return _cue(out, 0.6, 0.3, level=0.42)


def alarm_drone():
    """The drifters' alarm through a whole band of the depth (#2448), every five seconds for three minutes: two low reeds a quarter tone
    apart swell together and beat. It warns, so it stands over the engines; it comes thirty-six times, so it has no edge."""
    rng = random.Random(2482)
    count = dsp.seconds(2.8)
    voices = []
    for freq in (174.0, 179.2, 348.7):
        phases = dsp.phase_of([freq * (1 + 0.004 * v) for v in dsp.sine(count, 0.9)])
        voices.append([sum([math.sin(h * p) / h for h in (1, 2, 3, 4)]) for p in phases])
    swarm = dsp.filt(dsp.noise(rng, count), "bp", 700, 3)
    mix = [a + b + 0.35 * c + 0.5 * d for a, b, c, d in zip(*voices, swarm)]
    soft = dsp.filt(dsp.times(mix, dsp.swell(count, 1.4)), "lp", 1500, 0.7)
    return dsp.normalize(dsp.widen(dsp.fade(dsp.reverb(soft, 0.8, 0.3), 0.01, 0.4), 13), 0.42)


def transmission_menace():
    """A transmission from nobody (#2448): the teleprinter's relay drops as it always does, and then there is only a carrier, sagging,
    with something under it that has the shape of speech and no words."""
    rng = random.Random(2483)
    out = [0.0] * dsp.seconds(1.7)
    _place(out, 0.0, _tick(rng, 0.04, 1200, 0.008), 0.9)
    _place(out, 0.0, _thump(rng, dsp.seconds(0.15), 150, 0.03), 0.5)
    count = dsp.seconds(1.55)
    sag = [208 - 46 * i / count for i in range(count)]
    glottis = [(p / dsp.TAU) % 1.0 * 2 - 1 for p in dsp.phase_of([f / 2 * (1 + 0.03 * v) for f, v in zip(sag, dsp.sine(count, 5.3))])]
    # Vowels that slide into each other, a syllable every quarter second.
    shapes = ((420, 900), (300, 1700), (560, 1000), (340, 780), (480, 1500), (300, 700), (380, 850))
    step = count / (len(shapes) - 1)
    glide = [[], []]
    for i in range(count):
        n = min(int(i / step), len(shapes) - 2)
        share = i / step - n
        for formant in (0, 1):
            glide[formant].append(shapes[n][formant] * (1 - share) + shapes[n + 1][formant] * share)
    speech = dsp.plus(dsp.filt(glottis, "bp", glide[0], 6), dsp.scale(dsp.filt(glottis, "bp", glide[1], 8), 0.7))
    syllables = [0.25 + 0.75 * abs(v) for v in dsp.sine(count, 1.95)]
    _place(out, 0.1, dsp.fade(dsp.times(speech, syllables), 0.1, 0.35), 1.1)
    carrier = [math.sin(p) for p in dsp.phase_of(sag)]
    _place(out, 0.1, dsp.fade(carrier, 0.15, 0.4), 0.22)
    hiss = dsp.fade(dsp.filt(dsp.noise(rng, count), "bp", 1400, 0.8), 0.06, 0.3)
    _place(out, 0.05, hiss, 0.13)
    return dsp.normalize(dsp.widen(dsp.fade(dsp.filt(out, "lp", 2600, 0.7), 0.002, 0.05), 7), 0.56)


RECIPES = {
    "pod/cab_leak": cab_leak,
    "pod/launcher_fire": launcher_fire,
    "pod/air_low": air_low,
    "pod/coolant_quench": coolant_quench,
    "ambient/surface_loop": surface_loop,
    "ambient/surface_groan": surface_groan,
    "ambient/layer_1_loop": layer_1_loop,
    "ambient/layer_1_creak": layer_1_creak,
    "ambient/layer_1_knock": layer_1_knock,
    "ambient/layer_2_loop": layer_2_loop,
    "ambient/layer_2_creak": layer_2_creak,
    "ambient/layer_2_knock": layer_2_knock,
    "ambient/layer_5_loop": layer_5_loop,
    "ambient/layer_5_chime": layer_5_chime,
    "ambient/layer_6_loop": layer_6_loop,
    "ambient/layer_6_pulse_loop": layer_6_pulse_loop,
    "hymn/colony": hymn_colony,
    "hymn/layer_1": hymn_layer_1,
    "hymn/layer_2": hymn_layer_2,
    "hymn/chapter": hymn_chapter,
    "hymn/convoy": hymn_convoy,
    "pod/engine_idle_loop": engine_idle,
    "pod/engine_drive_loop": engine_drive,
    "pod/engine_drill_side_loop": engine_drill_side,
    "pod/engine_drill_down_loop": engine_drill_down,
    "pod/rotor_loop": rotor,
    "drill/dig_1": dig_1,
    "drill/dig_2": dig_2,
    "drill/dig_3": dig_3,
    "drill/blocked": blocked,
    "terminal/power_on": power_on,
    "terminal/online": terminal_online,
    "town/breaker": town_breaker,
    "town/lamps": town_lamps,
    "terminal/hum_loop": terminal_hum,
    "radio/hal": radio_hal,
    "ui/typewriter_1": typewriter_1,
    "ui/typewriter_2": typewriter_2,
    "ui/typewriter_3": typewriter_3,
    "ui/select": ui_select,
    "ui/hover": ui_hover,
    "ui/purchase": ui_purchase,
    "ui/sale": ui_sale,
    "ui/error": ui_error,
    "ui/refused": ui_refused,
    "breach/rumble": breach_rumble,
    "layer/cave_in": cave_in,
    "surface/lander_fall": lander_fall,
    "alarm/fuel_low": fuel_low,
    "alarm/fuel_critical": fuel_critical,
    "alarm/return_chime": return_chime,
    "alarm/hull_critical": hull_critical,
    "music/rest": rest,
    "continuity/needle": needle,
    "continuity/lamp_out": lamp_out,
    "light/out": light_out,
    "creature/tally_take": tally_take,
    "creature/undertow_stir": undertow_stir,
    "creature/undertow_draw": undertow_draw,
    "creature/undertow_coil": undertow_coil,
    "creature/undertow_crush": undertow_crush,
    "creature/undertow_cut": undertow_cut,
    "creature/undertow_hurt": undertow_hurt,
    "creature/undertow_throw": undertow_throw,
    "creature/undertow_wall": undertow_wall,
    "creature/undertow_sink": undertow_sink,
    "creature/tally_click_1": tally_click_1,
    "creature/tally_click_2": tally_click_2,
    "creature/tally_clamp": tally_clamp,
    "creature/tally_break": tally_break,
    "creature/recovery_chime": recovery_chime,
    "creature/recovery_clamp": recovery_clamp,
    "creature/recovery_siphon": recovery_siphon,
    "creature/recovery_blow": recovery_blow,
    "creature/recovery_let_go": recovery_let_go,
    "creature/recovery_break": recovery_break,
    "creature/warden_refuse": warden_refuse,
    "creature/warden_wave": warden_wave,
    "creature/limpet_stir": limpet_stir,
    "creature/limpet_knock": limpet_knock,
    "creature/limpet_pry": limpet_pry,
    "creature/listener_wake": listener_wake,
    "creature/listener_walk": listener_walk,
    "creature/listener_cut": listener_cut,
    "creature/listener_freeze": listener_freeze,
    "creature/listener_leave": listener_leave,
    "creature/listener_break": listener_break,
    "creature/great_listener_wake": great_listener_wake,
    "creature/great_listener_stand": great_listener_stand,
    "creature/great_listener_lift": great_listener_lift,
    "creature/great_listener_strike": great_listener_strike,
    "creature/great_listener_fold": great_listener_fold,
    "creature/great_listener_rise": great_listener_rise,
    "creature/great_listener_draw": great_listener_draw,
    "creature/great_listener_leave": great_listener_leave,
    "creature/great_listener_call": great_listener_call,
    "pod/sonar_burst": sonar_burst,
    "pod/arm_reach": arm_reach,
    "suit/limpet_crack": limpet_crack,
    "creature/retained_dread_loop": retained_dread_loop,
    "creature/hush_ripple": hush_ripple,
    "creature/hush_lower": hush_lower,
    "creature/hush_hold": hush_hold,
    "creature/hush_let_go": hush_let_go,
    "creature/hush_recoil": hush_recoil,
    "creature/hush_strand": hush_strand,
    "find_set/place": find_set_place,
    "find_set/complete": find_set_complete,
    "cargo/collect_1": ore_drop_1,
    "cargo/collect_2": ore_drop_2,
    "cargo/collect_3": ore_drop_3,
    "cargo/collect_4": ore_drop_4,
    "cargo/full": cargo_full,
    "layer/roof_bolt": roof_bolt,
    "scanner/ping": scanner_ping,
    "ui/confirm": ui_confirm,
    "transmission/incoming": transmission_incoming,
    "terminal/pad_ride": pad_ride,
    "fuel/refuel": refuel,
    "repair/nanobots": nanobots,
    "pod/crash": hull_crash,
    "suit/warning": suit_warning,
    "suit/critical": suit_critical,
    "cargo/jettison": cargo_jettison,
    "layer/roof_creak": roof_creak,
    "layer/rock_shatter": rock_shatter,
    "layer/grain_tighten": grain_tighten,
    "layer/grain_squeeze": grain_squeeze,
    "layer/grain_soak": grain_soak,
    "drill/skate": drill_skate,
    "tool/winch": winch,
    "tool/bolt_shot": bolt_shot,
    "tool/throw": kit_throw,
    "light/flare": flare_light,
    "light/tower_low": tower_low,
    "pad/count": pad_count,
    "tool/decoy": decoy_ring,
    "surface/stalk_cough": stalk_cough,
    "pod/hull_burning": hull_burning,
    "pod/lining_place": lining_place,
    "pod/lining_tick": lining_tick,
    "pod/lining_creak": lining_creak,
    "pod/lining_spit": lining_spit,
    "pod/brick_press": brick_press,
    "pod/glaze_burn": glaze_burn,
    "pod/seep_hiss": seep_hiss,
    "pod/signal_crackle": signal_crackle,
    "pod/signal_lost": signal_lost,
    "creature/drifter_hiss": drifter_hiss,
    "creature/drifter_burst": drifter_burst,
    "creature/lampless_hurt": lampless_hurt,
    "creature/lampless_death": lampless_death,
    "creature/alarm_drone": alarm_drone,
    "transmission/menace": transmission_menace,
}

# Recipes the game plays at a place in the world: written as mono Vorbis, because Minecraft attenuates and pans mono sounds only. Their
# recipe makes a Clip whose two channels are the same.
MONO = frozenset(
    {
        "hymn/convoy",
        "continuity/lamp_out",
        "light/out",
        "pod/coolant_quench",
        "pod/launcher_fire",
        "layer/cave_in",
        "surface/lander_fall",
        "creature/tally_take",
        "creature/undertow_stir",
        "creature/undertow_draw",
        "creature/undertow_coil",
        "creature/undertow_crush",
        "creature/undertow_cut",
        "creature/undertow_hurt",
        "creature/undertow_throw",
        "creature/undertow_wall",
        "creature/undertow_sink",
        "creature/tally_click_1",
        "creature/tally_click_2",
        "creature/tally_clamp",
        "creature/tally_break",
        "creature/recovery_chime",
        "creature/recovery_clamp",
        "creature/recovery_siphon",
        "creature/recovery_blow",
        "creature/recovery_let_go",
        "creature/recovery_break",
        "creature/warden_refuse",
        "creature/warden_wave",
        "creature/hush_ripple",
        "creature/hush_lower",
        "creature/hush_hold",
        "creature/hush_let_go",
        "creature/hush_recoil",
        "creature/hush_strand",
        "creature/limpet_stir",
        "creature/limpet_knock",
        "creature/limpet_pry",
        "creature/listener_wake",
        "creature/listener_walk",
        "creature/listener_cut",
        "creature/listener_freeze",
        "creature/listener_leave",
        "creature/listener_break",
        "creature/great_listener_wake",
        "creature/great_listener_stand",
        "creature/great_listener_lift",
        "creature/great_listener_strike",
        "creature/great_listener_fold",
        "creature/great_listener_rise",
        "creature/great_listener_draw",
        "creature/great_listener_leave",
        "creature/great_listener_call",
        "pod/sonar_burst",
        "pod/arm_reach",
        "suit/limpet_crack",
        "find_set/place",
        "find_set/complete",
        "pod/engine_idle_loop",
        "pod/engine_drive_loop",
        "pod/engine_drill_side_loop",
        "pod/engine_drill_down_loop",
        "pod/rotor_loop",
        "drill/blocked",
        "terminal/power_on",
        "terminal/online",
        "town/breaker",
        "town/lamps",
        "ambient/layer_1_creak",
        "cargo/collect_1",
        "cargo/collect_2",
        "cargo/collect_3",
        "cargo/collect_4",
        "cargo/full",
        "layer/roof_bolt",
        "scanner/ping",
        "ui/confirm",
        "terminal/pad_ride",
        "fuel/refuel",
        "repair/nanobots",
        "pod/crash",
        "suit/warning",
        "suit/critical",
        "cargo/jettison",
        "layer/roof_creak",
        "layer/rock_shatter",
        "layer/grain_tighten",
        "layer/grain_squeeze",
        "layer/grain_soak",
        "drill/skate",
        "tool/winch",
        "tool/bolt_shot",
        "tool/throw",
        "light/flare",
        "light/tower_low",
        "pad/count",
        "tool/decoy",
        "surface/stalk_cough",
        "pod/hull_burning",
        "pod/lining_place",
        "pod/lining_tick",
        "pod/lining_creak",
        "pod/lining_spit",
        "pod/brick_press",
        "pod/glaze_burn",
        "pod/seep_hiss",
        "creature/drifter_hiss",
        "creature/drifter_burst",
        "creature/lampless_hurt",
        "creature/lampless_death",
    }
)


@cache
def render(name):
    """The Clip a recipe makes, made once per run (a recipe takes up to a few seconds). An unknown name is a KeyError."""
    return RECIPES[name]()
