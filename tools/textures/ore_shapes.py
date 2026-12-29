"""The ore looks of #1685 (docs/design/ore-looks/, approved 2026-12-04): one shape function per ore, each a texgen op.

Every shape is lit from the top left, with lit edges top left and a dark rim and shadow bottom right. Only a thread or vein reaches
the block edge (docs/design/ores.md): every other pixel keeps a 1 px margin, and Tex.edge_violations lists any that does not.

The shapes draw with Python's random.Random, as the approved reference did, so the pixels are the approved ones: an int seed and the
draws used here (random, randint, choice, uniform, sample) give the same numbers on every Python 3 the repo pins. Each op takes a
seed and a variant (0 to 3; some layouts are chosen by variant, not by the seed), a 6-shade ramp dark to light whose last shade is
the glint, the dark rim and socket shadow colours, and, for flecks, a rust colour.
"""
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from stable_floats import stable  # noqa: E402

N = 16


class Tex:
    def __init__(self, ramp, seed, dark, shadow, rust):
        self.ramp = ramp  # 6 tones, dark -> light; [5] is the glint
        self.dark, self.shadow, self.rust = dark, shadow, rust
        self.px = {}  # (x, y) -> (colour, kind) kind in body|vein|rim
        self.rng = random.Random(seed)

    def inb(self, x, y):
        return 0 <= x < N and 0 <= y < N

    def body(self, x, y, c, vein=False):
        if self.inb(x, y):
            self.px[(x, y)] = (c, "vein" if vein else "body")

    def rim(self, x, y, c, vein=False):
        if not self.inb(x, y) or (x, y) in self.px:
            return
        if not vein and not self.inside((x, y), 1):
            return  # only a thread or vein reaches the block edge
        self.px[(x, y)] = (c, "vein" if vein else "rim")

    def socket(self, mask):
        """A soft dark hollow round a mask, drawn before the mask (ores.md B4)."""
        rings = ((self.dark, 0.9), (self.shadow, 0.55))
        done = set(mask)
        frontier = set(mask)
        for colour, share in rings:
            nxt = set()
            for (x, y) in frontier:
                for dx in (-1, 0, 1):
                    for dy in (-1, 0, 1):
                        p = (x + dx, y + dy)
                        if p not in done:
                            nxt.add(p)
            for p in sorted(nxt):
                if self.rng.random() < share and self.inside(p, 1):
                    self.rim(*p, colour)
            done |= nxt
            frontier = nxt

    @staticmethod
    def inside(p, m):
        return m <= p[0] < N - m and m <= p[1] < N - m

    def outline(self, mask, tl=True, br=True, tlc=None):
        tlc = tlc or self.ramp[0]
        for (x, y) in mask:
            for dx, dy in ((1, 0), (0, 1), (1, 1), (-1, 0), (0, -1), (-1, -1), (1, -1), (-1, 1)):
                p = (x + dx, y + dy)
                if p in mask:
                    continue
                if dx >= 0 and dy >= 0:
                    if br:
                        self.rim(*p, self.dark)
                elif tl and not (dx == 1 and dy == -1) and not (dx == -1 and dy == 1):
                    self.rim(*p, tlc)

    def shade(self, mask, glints=0, lo=1, hi=4, spread=1.6, gmin=2):
        """Dome shading lit from the top left; returns the glint pixels."""
        if not mask:
            return []
        xs = [p[0] for p in mask]
        ys = [p[1] for p in mask]
        cx, cy = sum(xs) / len(xs), sum(ys) / len(ys)
        rx = max(1.0, (max(xs) - min(xs)) / 2 + 0.5)
        ry = max(1.0, (max(ys) - min(ys)) / 2 + 0.5)
        score = {}
        for (x, y) in mask:
            g = ((cx - x) / rx + (cy - y) / ry) / 2
            i = round((lo + hi) / 2 + spread * g)
            br = (x + 1, y) not in mask or (x, y + 1) not in mask
            tl = (x - 1, y) not in mask or (x, y - 1) not in mask
            if br and not tl:
                i = min(i, lo + 1) if (x + 1, y + 1) in mask else lo
            elif tl and not br:
                i = max(i, hi - 1)
            i = max(lo, min(hi, i))
            self.body(x, y, self.ramp[i])
            if not br:
                score[(x, y)] = g
        picks = []
        for p in sorted(score, key=lambda q: -score[q]):
            if len(picks) >= glints:
                break
            if all(abs(p[0] - q[0]) + abs(p[1] - q[1]) >= gmin for q in picks):
                picks.append(p)
        for p in picks:
            self.body(*p, self.ramp[5])
        return picks

    def export(self):
        return {p: c for p, (c, k) in self.px.items()}

    def edge_violations(self):
        bad = []
        for (x, y), (c, k) in self.px.items():
            if (x in (0, N - 1) or y in (0, N - 1)) and k != "vein":
                bad.append((x, y))
        return bad



def disc(cx, cy, rx, ry=None):
    ry = rx if ry is None else ry
    out = set()
    for y in range(N):
        for x in range(N):
            if ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1.0:
                out.add((x, y))
    return out


def line(x0, y0, x1, y1):
    pts = []
    x0, y0, x1, y1 = map(round, (x0, y0, x1, y1))
    dx, dy = abs(x1 - x0), -abs(y1 - y0)
    sx, sy = (1 if x0 < x1 else -1), (1 if y0 < y1 else -1)
    err = dx + dy
    while True:
        pts.append((x0, y0))
        if x0 == x1 and y0 == y1:
            break
        e2 = 2 * err
        if e2 >= dy:
            err += dy
            x0 += sx
        if e2 <= dx:
            err += dx
            y0 += sy
    return pts


def spaced(rng, n, mindist, m):
    pts = []
    for _ in range(400):
        if len(pts) == n:
            break
        p = (rng.randint(m, N - 1 - m), rng.randint(m, N - 1 - m))
        if all(math.hypot(p[0] - q[0], p[1] - q[1]) >= mindist for q in pts):
            pts.append(p)
    return pts



def flecks(t, _v):  # Ironium: matte steel specks, a few with rust
    rng = t.rng
    for i, (x, y) in enumerate(spaced(rng, 6, 3.6, 2)):
        shape = rng.choice([[(0, 0), (1, 0)], [(0, 0), (0, 1)], [(0, 0)], [(0, 0), (1, 0), (0, 1)]])
        m = {(x + a, y + b) for a, b in shape}
        for j, p in enumerate(sorted(m)):
            t.body(*p, t.ramp[4] if j == 0 else t.ramp[3])
        if i % 3 == 0:
            t.body(*sorted(m)[-1], t.rust)
        t.outline(m, tl=False)


def beads(t, _v):  # Bronzium: two round domes, one dull shine
    rng = t.rng
    for k, (x, y) in enumerate(spaced(rng, 2, 6.0, 3)):
        m = disc(x + 0.5, y + 0.5, 1.6)
        t.shade(m, glints=1 if k == 0 else 0, lo=1, hi=4)
        t.outline(m, tl=False)
    x, y = spaced(rng, 1, 1, 3)[0]
    if all((x + a, y + b) not in t.px for a in (-1, 0, 1, 2) for b in (-1, 0, 1, 2)):
        m = {(x, y), (x + 1, y), (x, y + 1)}
        t.shade(m, lo=2, hi=3)
        t.outline(m, tl=False)


def wire(t, v):  # Silverium: a thin level wire that runs off both edges, with two swells
    rng = t.rng
    y0 = rng.randint(6, 10)
    ys, y = [], y0
    for x in range(N):
        if 2 < x < 13 and rng.random() < 0.35:
            y = max(y0 - 2, min(y0 + 2, y + rng.choice((-1, 1))))
        if x >= 13:
            y = y0 if abs(y - y0) <= 1 else y + (1 if y < y0 else -1)
        ys.append(y)
    ys[-1] = ys[0] = y0
    for x, y in enumerate(ys):
        t.body(x, y, t.ramp[3], vein=True)
        t.rim(x, y + 1, t.dark, vein=True)
    for sx in [(2, 7, 11), (3, 8, 12), (2, 6, 11), (4, 8, 12)][v % 4]:
        sy = ys[sx]
        m = {(sx, sy - 1), (sx + 1, sy - 1), (sx - 1, sy), (sx, sy), (sx + 1, sy), (sx + 2, sy)}
        t.shade(m, glints=1, lo=2, hi=4)
        t.outline(m)


def nugget(t, _v):  # Goldium: one big pan nugget and a small one
    rng = t.rng
    cx, cy = rng.choice([(7, 8), (8, 7), (7, 7), (8, 8)])
    m = disc(cx, cy, 3.2, 2.6) | disc(cx + rng.choice((-2.5, 2.5)), cy + 1.2, 2.0) | disc(cx + 1, cy - 2, 1.6)
    m = {p for p in m if Tex.inside(p, 2)}
    t.shade(m, glints=3, lo=1, hi=4, gmin=3)
    t.outline(m)
    far = [p for p in [(3, 3), (12, 3), (3, 12), (12, 12)] if all(math.hypot(p[0] - q[0], p[1] - q[1]) > 3.5 for q in m)]
    sx, sy = rng.choice(far)
    s = {(sx, sy), (sx + 1, sy), (sx, sy + 1), (sx + 1, sy + 1)}
    t.shade(s, glints=1, lo=2, hi=4)
    t.outline(s)


def bars(t, _v):  # Platinium: two level bands, the upper one off both edges
    rng = t.rng
    tops = rng.choice([(4, 10), (3, 9), (5, 10), (4, 9)])
    for k, y0 in enumerate(tops):
        bend = rng.randint(5, 10)
        lo, hi = (1, N - 2) if k == 0 else (rng.randint(2, 4), rng.randint(11, 13))
        for x in range(N):
            y = y0 + (1 if x >= bend else 0) * (1 if k == 0 else -1)
            if k == 0 and x in (0, N - 1):
                t.body(x, y + 1, t.ramp[3], vein=True)
                t.rim(x, y + 2, t.dark, vein=True)
                continue
            if not lo <= x <= hi:
                continue
            t.body(x, y, t.ramp[4])
            t.body(x, y + 1, t.ramp[2])
            t.rim(x, y + 2, t.dark)
            t.rim(x, y - 1, t.ramp[0])
        t.rim(lo - 1, y0 + (1 if lo >= bend else 0) * (1 if k == 0 else -1), t.ramp[0])
        t.rim(hi + 1, y0 + 1 + (1 if hi >= bend else 0) * (1 if k == 0 else -1), t.dark)
        for gx in rng.sample(range(lo + 1, hi), 2 if k == 0 else 1):
            t.body(gx, y0 + (1 if gx >= bend else 0) * (1 if k == 0 else -1), t.ramp[5])


def cubes(t, v):  # Cobaltium: bevelled cubes, right angles only
    rng = t.rng
    layouts = [[(3, 4, 5), (8, 7, 4), (5, 10, 3)], [(7, 3, 4), (3, 7, 5), (9, 9, 4)],
               [(4, 3, 4), (8, 5, 5), (4, 9, 3), (10, 11, 3)], [(3, 6, 5), (9, 4, 4), (8, 10, 4)]]
    for (x0, y0, s) in layouts[v % 4]:
        m = {(x0 + i, y0 + j) for i in range(s) for j in range(s)}
        for (x, y) in m:
            i, j = x - x0, y - y0
            if i == s - 1 or j == s - 1:
                c = t.ramp[1]
            elif i == 0 or j == 0:
                c = t.ramp[4]
            else:
                c = t.ramp[3] if i + j < s - 1 else t.ramp[2]
            t.body(x, y, c)
        t.body(x0, y0, t.ramp[5])
        if s >= 4:
            t.body(x0 + 1, y0 + 1, t.ramp[5])
        t.outline(m)


def prisms(t, v):  # Einsteinium: hexagonal prisms standing in a socket, a small druse
    rng = t.rng
    bx, by = rng.choice([(7.5, 12), (8, 12), (7, 12), (8.5, 12)])
    base = {p for p in disc(bx, by + 0.5, 4.2, 1.7) if Tex.inside(p, 1)}
    t.socket(base)
    for (x, y) in base:
        t.body(x, y, t.dark if (x + y) % 3 else t.shadow)
    sets = [[(-3, -22, 7), (0, 4, 10), (3, 28, 8), (5, 60, 4)], [(-3, -12, 9), (0, 18, 8), (3, 40, 6), (-5, -55, 4)],
            [(-3, -34, 7), (0, -6, 10), (3, 18, 9), (5, 50, 4)], [(-3, -26, 8), (-0.5, 0, 10), (3, 32, 7), (-5, -60, 4)]]
    for ox, ang, ln in sets[v % 4]:
        a = math.radians(ang)
        dx, dy = math.sin(a), -math.cos(a)
        px, py = math.cos(a), math.sin(a)
        cells = {}
        for k in range(int(ln * 2) + 1):
            tt = k / 2
            w = 0.5 if tt < ln - 1.2 else 0.0
            for o in (-w, w):
                x = round(stable(bx + ox + dx * tt + px * o - 0.01))
                y = round(stable(by - 0.5 + dy * tt + py * o))
                tone = 4 if o < 0 or w == 0 else 2
                cells[(x, y)] = max(cells.get((x, y), 0), tone)
        cells = {p: c for p, c in cells.items() if Tex.inside(p, 1)}
        for p, c in cells.items():
            t.body(*p, t.ramp[c])
        tip = max(cells, key=lambda p: stable((p[0] - bx - ox) * dx + (p[1] - by) * dy))
        t.body(*tip, t.ramp[5])
        lit = [p for p, c in cells.items() if c == 4]
        if ln >= 8 and lit:
            t.body(*sorted(lit, key=lambda p: p[1])[len(lit) // 2], t.ramp[5])
        t.outline(set(cells))


def botryoid(t, _v):  # Fermium: a bunch of glossy bubbles
    rng = t.rng
    cx, cy = rng.choice([(7.5, 7.5), (8, 7), (7, 8), (8, 8)])
    blobs = []
    for _ in range(40):
        if len(blobs) == 9:
            break
        a, d = rng.uniform(0, 2 * math.pi), rng.uniform(0, 4.0)
        r = rng.choice([1.5, 1.7, 1.9, 2.1])
        b = (cx + d * math.cos(a), cy + d * math.sin(a) * 0.9, r)
        if all(math.hypot(b[0] - c[0], b[1] - c[1]) > 1.6 for c in blobs):
            blobs.append(b)
    union = set()
    for (x, y, r) in sorted(blobs, key=lambda b: b[1] + b[0] * 0.3):
        m = {p for p in disc(x, y, r) if Tex.inside(p, 2)}
        t.shade(m, glints=1 if r >= 1.5 else 0, lo=1, hi=4)
        union |= m
    t.outline(union)


def star(t, _v):  # Mendelevium: a burst of needles from a dark centre
    rng = t.rng
    cx, cy = rng.choice([(7, 7), (8, 8), (7, 8), (8, 7)])
    n = 9
    off = rng.uniform(0, math.pi / n)
    ray = set()
    tips = []
    for k in range(n):
        a = off + 2 * math.pi * k / n + rng.uniform(-0.12, 0.12)
        ln = rng.uniform(5.6, 7.0)
        pts = [p for p in line(cx, cy, cx + ln * math.cos(a), cy + ln * math.sin(a)) if Tex.inside(p, 1)]
        lit = math.cos(a) + math.sin(a) < 0  # rays toward the top left catch the light
        for i, p in enumerate(pts[1:]):
            t.body(*p, t.ramp[4] if lit else t.ramp[3])
            ray.add(p)
            if i < 2 and Tex.inside((p[0] + 1, p[1]), 1) and (p[0] + 1, p[1]) not in ray:
                t.body(p[0] + 1, p[1], t.ramp[2])
                ray.add((p[0] + 1, p[1]))
        if pts:
            tips.append(pts[-1])
    for k in range(n):
        a = off + 2 * math.pi * (k + 0.5) / n
        for p in line(cx + 1.5 * math.cos(a), cy + 1.5 * math.sin(a), cx + 3.2 * math.cos(a), cy + 3.2 * math.sin(a)):
            if Tex.inside(p, 1):
                t.body(*p, t.ramp[2])
                ray.add(p)
    for p in ray:
        t.rim(p[0] + 1, p[1] + 1, t.dark)
    core = disc(cx, cy, 1.6)
    t.shade(core, glints=1, lo=3, hi=4)
    for p in rng.sample(tips, 6):
        t.body(*p, t.ramp[5])
    t.outline(core)



def scar(t, v):  # Cicatrium and the catalyst family: a stitched scar across the block
    rng = t.rng
    y0, y1 = [(12, 3), (11, 4), (13, 4), (12, 2)][v % 4]
    path = []
    for x in range(N):
        base = y0 + (y1 - y0) * x / (N - 1)
        path.append((x, round(base + (rng.choice((-1, 0, 0, 1)) if 1 < x < 14 else 0))))
    for (x, y) in path:
        t.body(x, y, t.dark, vein=True)
        t.body(x, y + 1, t.dark, vein=True)
    for (x, y) in path:
        if 0 < x < N - 1:
            t.body(x, y - 1, t.ramp[3])
            t.body(x, y + 2, t.ramp[1])
            if rng.random() < 0.5:
                t.body(x, y - 2, t.ramp[2])
    for sx in [3, 7, 11] if v % 2 == 0 else [4, 8, 12]:
        y = path[sx][1]
        for dy in range(-2, 4):
            if Tex.inside((sx, y + dy), 1):
                t.body(sx, y + dy, t.ramp[4] if dy < 0 else t.ramp[3])
        t.rim(sx + 1, y - 2, t.dark)
        t.rim(sx + 1, y + 3, t.dark)
    lip = [p for p in t.px if t.px[p][1] == "body"]
    for p in lip:
        t.rim(p[0], p[1] + 1, t.dark)


def tools(t, v):  # Claim-era tools (#1659): a drill rod crossing a crank wheel, rust at the joints
    rng = t.rng
    cx, cy = [(6, 9), (9, 9), (7, 10), (9, 8)][v % 4]
    wheel = {p for p in disc(cx, cy, 3.1) if Tex.inside(p, 2)} - disc(cx, cy, 1.4)
    t.shade(wheel, glints=0, lo=2, hi=4)
    for a in range(0, 360, 60):
        x = round(cx + 2.2 * math.cos(math.radians(a + 15 * v)))
        y = round(cy + 2.2 * math.sin(math.radians(a + 15 * v)))
        t.body(x, y, t.ramp[2])
    t.body(cx, cy, t.rust)
    t.outline(wheel)
    x0, y0, x1, y1 = [(3, 3, 12, 12), (12, 3, 3, 12), (3, 4, 12, 13), (12, 4, 3, 13)][v % 4]
    rod = [p for p in line(x0, y0, x1, y1) if Tex.inside(p, 2)]
    for i, (x, y) in enumerate(rod):
        t.body(x, y, t.ramp[4] if i % 4 else t.ramp[3])
        t.rim(x + 1, y + 1, t.dark)
    t.body(*rod[0], t.ramp[5])
    t.body(*rod[-1], t.rust)
    if rng.random() < 0.5:
        t.body(*rod[len(rod) // 2], t.rust)


def relic(t, v):  # First-colony relics (#1659): a riveted brass plate, bent, with a bolt hole
    x0, y0, w, h = [(3, 4, 9, 7), (4, 5, 8, 7), (3, 5, 10, 6), (4, 4, 8, 8)][v % 4]
    plate = {(x0 + i, y0 + j) for i in range(w) for j in range(h)}
    plate -= {(x0, y0), (x0 + w - 1, y0 + h - 1)}
    for (x, y) in plate:
        i, j = x - x0, y - y0
        c = t.ramp[4] if (i == 0 or j == 0) else t.ramp[2] if (i == w - 1 or j == h - 1) else t.ramp[3 if (i + j) % 5 else 2]
        t.body(x, y, c)
    for (i, j) in [(1, 1), (w - 2, 1), (1, h - 2), (w - 2, h - 2)]:
        t.body(x0 + i, y0 + j, t.ramp[5])
    t.body(x0 + w // 2, y0 + h // 2, t.dark)
    for dy in range(h):
        if dy % 2 == v % 2:
            t.body(x0 + w // 2 - 1, y0 + dy, t.rust)
    t.outline(plate)


def bones(t, v):  # Fossils (#1659): a curve of vertebrae with a rib or two, bone in the stone
    rng = t.rng
    start, bend = [((3, 11), 0.35), ((3, 5), -0.35), ((4, 12), 0.25), ((3, 7), -0.2)][v % 4]
    x, y = start
    spine = []
    for k in range(5):
        spine.append((round(x), round(y)))
        x += 2.0
        y -= 2.0 * bend * (2 - k) * 0.8
    union = set()
    for (bx, by) in spine:
        m = {p for p in disc(bx + 0.5, by + 0.5, 1.2) if Tex.inside(p, 2)}
        t.shade(m, glints=0, lo=2, hi=4)
        union |= m
    for (bx, by) in spine[1:4]:
        for dy in (2, 3) if bend > 0 else (-2, -3):
            p = (bx + rng.choice((0, 1)), by + dy)
            if Tex.inside(p, 2):
                t.body(*p, t.ramp[3])
                union.add(p)
    t.outline(union)


def scrap(t, v):  # Buried scrap (#1959): a bent strap and a nut, rusted, and a curl of copper wire, junk of the first claims
    rng = t.rng
    x0, y0, a, b = [(3, 3, 7, 6), (5, 3, 6, 7), (3, 4, 8, 5), (4, 3, 5, 7)][v % 4]
    strap = {(x0 + i, y0 + j) for i in range(a) for j in range(2)}
    strap |= {(x0 + a - 2 + i, y0 + j) for i in range(2) for j in range(b)}
    strap = {p for p in strap if Tex.inside(p, 2)}
    t.shade(strap, glints=1, lo=1, hi=4)
    for p in rng.sample(sorted(strap), 3):
        t.body(*p, t.ramp[1])
    t.outline(strap)
    nx, ny = [(5, 11), (10, 12), (11, 11), (5, 12)][v % 4]
    nut = {p for p in disc(nx, ny, 1.9) if Tex.inside(p, 2)} - {(nx, ny)}
    t.shade(nut, glints=0, lo=2, hi=4)
    t.body(nx, ny, t.dark)
    t.outline(nut)
    wx, wy = [(11, 6), (2, 9), (11, 7), (10, 10)][v % 4]
    for k, (dx, dy) in enumerate(((0, 0), (1, 1), (1, 2), (0, 3), (-1, 3), (-1, 4))):
        p = (wx + dx, wy + dy)
        if Tex.inside(p, 2):
            t.body(*p, t.rust if k % 3 else t.ramp[5])
            t.rim(p[0] + 1, p[1] + 1, t.dark)


# The approved looks of the layer 4 ores (docs/design/ore-looks/data.json, 2026-12-04), drawn as the reference drew them: a row per
# pixel row, `.` clear, a digit that shade of the ore's ramp and `d` the dark rim. A pixel on the block edge is a drip's or a
# branch's run off it, a vein.
DRIPS = (
    (
        "...42d...42d....",
        "...42d00.42d....",
        "..042d03d42d....",
        "..0532d3d42d....",
        "..0321dd042d00..",
        "..0211d.0532d3d.",
        "...42dd.0321d3d.",
        "...42d.00231ddd.",
        "..042d.05332d...",
        "..0532d03321d...",
        "..0321d03321d...",
        "..0211d.d211d...",
        "...42dd00dddd...",
        "...42d.03d......",
        "...42d.03d......",
        "...42d..........",
    ),
    (
        ".....42d...42d..",
        ".....42d...42d..",
        ".....423d..52d..",
        "....0423d.052d..",
        "....0532d.0532d.",
        "....0321d.0321d.",
        "....0211d.0211d.",
        "....052dd0043dd.",
        "....0532d05332d.",
        "....0321d03321d.",
        "....0211d03321d.",
        ".....42dd.d211d.",
        ".....42d0..dddd.",
        ".....42d3d......",
        ".....42d3d......",
        ".....42d........",
    ),
    (
        "...42d...42d....",
        "...42d...42d....",
        "..042d...42d....",
        "..0532d.042d....",
        "..0321d.0532d0..",
        "..0211d.0321d3d.",
        "...42dd.0211d3d.",
        "...52d...42dddd.",
        "...42d.0043d....",
        "..042d.05332d...",
        "..0532d03321d...",
        "..0321d03321d...",
        "..0211d00211d...",
        "...42dd03dddd...",
        "...42d.03d......",
        "...42d..........",
    ),
    (
        "...42d...42d....",
        "...52d00.52d....",
        "...42d03d42d....",
        "...42d03d52d....",
        "..052d.d042d00..",
        "..0532d.0532d3d.",
        "..0321d00331d3d.",
        "..0211d05332ddd.",
        "..042dd03321d...",
        "..0532d03321d...",
        "..0321d.0211d...",
        "..0211d..dddd...",
        "...42dd00.......",
        "...42d.03d......",
        "...42d.03d......",
        "...42d..........",
    ),
)

CORAL = (
    (
        "................",
        "...0053d...000..",
        "...04333d.0043d.",
        ".0003332d.05333.",
        ".053d32dd.03332.",
        ".4333d42d.00323.",
        ".3332442d.03252.",
        ".d32dd042003332.",
        "..ddd.042332dd2.",
        ".......042ddd.d.",
        ".......042d.....",
        ".......042d.....",
        ".......042d.....",
        "......0042d.....",
        "......01111d....",
        "................",
    ),
    (
        "................",
        "..05433d.0053d..",
        "..03332d.04333d.",
        ".00032dd.033320.",
        ".53042d..0032d3.",
        ".43342d..042d52.",
        ".33242d.0043332.",
        ".32dd420032dd02.",
        ".ddd.d4232dd..d.",
        "......042dd.....",
        "......042d......",
        "......042d......",
        "......042d......",
        ".....0042d......",
        ".....01111d.....",
        "................",
    ),
    (
        "................",
        "....0053d05433d.",
        "....04333d3332d.",
        "..0003332d03200.",
        ".0053032dd042d3.",
        ".0433342d..0423.",
        ".0333242d.00432.",
        "..032d0420032dd.",
        "...ddd.d4232dd..",
        "........042dd...",
        "........042d....",
        ".......0042d....",
        ".......042dd....",
        "......0042d.....",
        "......01111d....",
        "................",
    ),
    (
        "................",
        "...0005433d0043.",
        "..00533332d0532.",
        "..0433332dd0332.",
        "..0333242d.0032.",
        "...d32442d.032d.",
        "....ddd42d00333.",
        ".......042032d3.",
        ".......04232ddd.",
        "........042dd...",
        "........042d....",
        ".......0042d....",
        ".......042dd....",
        "......0042d.....",
        "......01111d....",
        "................",
    ),
)

# Layer 5's gems (#2563), from the same approved reference.
STEP_CUT = (
    (
        "................",
        "................",
        "....dddddddd....",
        "...dd544444dd...",
        "..dd41115111dd..",
        ".dd4543333441dd.",
        ".0414333333441d.",
        ".0453333333341d.",
        ".d411333333441d.",
        "..d4113333441dd.",
        "..dd44444441dd..",
        "....d111111dd...",
        "....dddddddd00..",
        "...........051d.",
        "............ddd.",
        "................",
    ),
    (
        "................",
        "..00............",
        ".0040...........",
        ".0511d..........",
        "..010ddd0ddd....",
        "...dd4444444dd..",
        "..dd411151141dd.",
        "..d51543333441d.",
        "..d45433333341d.",
        "..d41333333341d.",
        "..d41133333441d.",
        "...d414444441dd.",
        "...dd1111111dd..",
        "....ddddddddd...",
        "................",
        "................",
    ),
    (
        "................",
        ".....dd00d..00..",
        "....d05444dd040.",
        "...0d441544d511.",
        "...d44543141d1d.",
        "...d41433341ddd.",
        "...d41333341d...",
        "...d41333341d...",
        "...d45333341d...",
        "...d41333341d...",
        "...044333341d...",
        "...011433411d...",
        "....d114411dd...",
        ".....d1111dd....",
        ".....dddddd.....",
        "................",
    ),
    (
        "................",
        "................",
        "....d0d0ddd0d...",
        "...dd5444444dd..",
        "..dd441151111dd.",
        "..044543333411d.",
        "..d41433333341d.",
        "..045333333341d.",
        "..041333333341d.",
        "..d44133333411d.",
        "..dd414444411dd.",
        "..00d1111111dd..",
        ".004ddddddddd...",
        ".0511d..........",
        "..01dd..........",
        "................",
    ),
)

CABOCHONS = (
    (
        "................",
        "................",
        "....000000......",
        "...0044333d.....",
        "..0045333320....",
        "..0455543222d...",
        "..0435332221d...",
        "..0334322221d...",
        "..0333222421d...",
        "..0332224211d...",
        "...d2222211dd00.",
        "....d21111d4532.",
        ".....dddddd5551.",
        "..........03521.",
        "..........02111.",
        "................",
    ),
    (
        "................",
        ".00000..........",
        ".04532d.........",
        ".05551d000......",
        ".03521004300....",
        ".02111443333d...",
        "..dd044533322d..",
        "...0045554222d..",
        "...04335322222d.",
        "...03334222221d.",
        "....d33222241dd.",
        "....032222411d..",
        ".....0222211dd..",
        "......dd21ddd...",
        "........ddd.....",
        "................",
    ),
    (
        "................",
        "................",
        "......00000.....",
        ".....004433d....",
        "....00453333d...",
        "....045554322d..",
        "...0043533222d..",
        "...03334322222d.",
        "....033322241dd.",
        "....033222411d..",
        ".0000d222211dd..",
        ".04532d2111dd...",
        ".05551dddddd....",
        ".03521d.........",
        ".02111d.........",
        "................",
    ),
    (
        "................",
        "..........00000.",
        "..........04532.",
        "......00..05551.",
        "....00030003521.",
        "...0044333d2111.",
        "..004533332dddd.",
        "..0455543222d...",
        "..0435332221d...",
        "..0334322221d...",
        "..0333222411d...",
        "...d3222411dd...",
        "....d22211dd....",
        ".....dd2ddd.....",
        ".......dd.......",
        "................",
    ),
)

# Layer 6's ores (#2717), from the same approved reference.
SHARDS = (
    (
        "................",
        ".......00.......",
        ".......05d......",
        "......003d......",
        ".....0034d......",
        "....00254d...00.",
        "...002234d...05.",
        "..00222344d.005.",
        ".002225444d0033.",
        ".022223444d0233.",
        ".22222344402344.",
        ".ddd5dddd022544.",
        "..0054d00222344.",
        ".002544d2123444.",
        ".0123443dddddd4.",
        "................",
    ),
    (
        "................",
        ".00.............",
        ".05d000000000...",
        "..d3522222222d..",
        "..0443222222dd..",
        "...04432222dd00.",
        "...0444532dd.05.",
        "..00d44443d.003.",
        "..05d4444dd0034.",
        "..03d044dd00234.",
        ".005404dd.02544.",
        ".022304d.002344.",
        ".02254dd0022344.",
        ".22234d00225444.",
        ".ddddd4d2223444.",
        "................",
    ),
    (
        "................",
        "............00..",
        "..........0002d.",
        "........00022dd.",
        ".....0000222dd..",
        "...000222222d...",
        ".0002235333dd...",
        ".533534444dd.00.",
        ".ddd444444d..05.",
        "....dd442dd.002.",
        ".....0022d.0054.",
        "....00222200233.",
        "...002222532544.",
        "..0023333444d44.",
        "..05534344444d4.",
        "................",
    ),
    (
        "................",
        ".....00.0000000.",
        ".....05d0522222.",
        ".....030.d5322d.",
        "....0034d.0453d.",
        "....02540.0444d.",
        "....02344d.d44d.",
        "...0023444d.04d.",
        "...0225444d.04d.",
        "...02234444d0dd.",
        "..002234444402d.",
        "..0222344dd022d.",
        ".00222dddd0223d.",
        ".02dddd.002354d.",
        "..dd....0554444.",
        "................",
    ),
)
WEAVE = (
    (
        "....3...........",
        ".....324d32.....",
        "....005432d.....",
        "....044522d.....",
        "..00.0322200....",
        ".3240322d324032.",
        ".05432dd005432d.",
        ".44522d.044522d.",
        ".d3222d0.03222d.",
        ".322d3240322d32.",
        "..ddd05432ddd.3.",
        "....044522d....3",
        "32...03222d.....",
        ".32..322d32.....",
        "..32..ddd.32....",
        "...3.......d....",
    ),
    (
        "3...............",
        ".3200..323200...",
        "..324d32d.3240..",
        ".005432d.005432.",
        ".044522d.044522.",
        "..d322200.d3222.",
        "..322d324d322d3.",
        ".32dd005432ddd.d",
        "..d..044522d....",
        ".3200.d322200...",
        "..324d322d324d3.",
        ".005432dd005432d",
        ".044522d.044522.",
        "..03222d..03222.",
        "...d2d32..322d3.",
        ".......d...d...3",
    ),
    (
        "..3.............",
        "...3232.........",
        "....32d.....32..",
        "...323200..3232.",
        "..32d.324d32d.d.",
        ".32d.005432d....",
        "..d..044522d....",
        ".3200.0322200...",
        "..324d322d32403.",
        ".005432dd005432d",
        ".044522d.044522.",
        "..d3222d..d3222.",
        "..322d32..322d3.",
        "...ddd.3232ddd.3",
        "32......32d.....",
        ".3.......d......",
    ),
    (
        "....3...........",
        ".....324d32.....",
        "....005432d.....",
        "....044522d.....",
        "..00.0322200....",
        ".3240322d324032.",
        ".05432dd005432d.",
        ".44522d.044522d.",
        ".d3222d0.03222d.",
        ".322d3240322d32.",
        "..ddd05432ddd.3.",
        "....044522d....3",
        "32...03222d.....",
        ".32..322d32.....",
        "..32..ddd.32....",
        "...3.......d....",
    ),
)


def _approved(t, grid):
    for y, row in enumerate(grid):
        for x, ch in enumerate(row):
            if ch == ".":
                continue
            colour = t.dark if ch == "d" else t.ramp[int(ch)]
            t.body(x, y, colour, vein=x in (0, N - 1) or y in (0, N - 1))


def drips(t, v):  # Nobelium: violet liquid metal seeping down from the top edge in beaded drips
    _approved(t, DRIPS[v % 4])


def coral(t, v):  # Lawrencium: a branching red-orange coral with a lit knob at every tip
    _approved(t, CORAL[v % 4])


def step_cut(t, v):  # Emerald: an emerald-cut gem in a dark setting, step facets, two table glints
    _approved(t, STEP_CUT[v % 4])


def cabochons(t, v):  # Ruby: two domed rubies, each with a white sparkle on its lit side
    _approved(t, CABOCHONS[v % 4])


def shards(t, v):  # Rutherfordium: broken shards of ice-blue glass, each a lit facet and a dark one
    _approved(t, SHARDS[v % 4])


def weave(t, v):  # Dubnium: a woven net of magenta threads with bright diamond knots
    _approved(t, WEAVE[v % 4])


SHAPES = {
    "flecks": flecks,
    "beads": beads,
    "wire": wire,
    "nugget": nugget,
    "bars": bars,
    "cubes": cubes,
    "prisms": prisms,
    "bubbles": botryoid,
    "needles": star,
    "scar": scar,
    "tools": tools,
    "relic": relic,
    "bones": bones,
    "scrap": scrap,
    "drips": drips,
    "coral": coral,
    "gem": step_cut,
    "cabochons": cabochons,
    "shards": shards,
    "net": weave,
}


def draw(shape: str, ramp, seed: int, variant: int, dark, shadow, rust) -> Tex:
    """The look of one shape, as a Tex: each pixel with its colour and whether it is ore body, a vein (may reach the edge) or rim."""
    t = Tex(list(ramp), seed, dark, shadow, rust)
    SHAPES[shape](t, variant)
    return t
