"""Proposed Deep Charter ore overlays (16x16 cutouts), stand-in rocks, and the page data.

Run: uv run --with pillow python gen.py  -> data.json, preview/*.png
Light comes from the top left: lit edges top-left, dark rim and shadow bottom-right (skins.md, cluster op).
Only a thread or vein may touch the block edge (ores.md); every other shape keeps a 1 px margin.
"""
import json, math, random, sys
from pathlib import Path

HERE = Path(__file__).parent
SRC = HERE / "src"
RIM, SH = "#16110f", "#241b17"  # palette ore_shadow.0 / .1
N = 16


def hexrgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


class Tex:
    def __init__(self, ramp, seed):
        self.ramp = ramp  # 6 tones, dark -> light; [5] is the glint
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

    def socket(self, mask, rings=((RIM, 0.9), (SH, 0.55))):
        """A soft dark hollow round a mask, drawn before the mask (ores.md B4)."""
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
                        self.rim(*p, RIM)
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


def spaced(rng, n, mindist, m=2, tries=400):
    pts = []
    for _ in range(tries):
        if len(pts) == n:
            break
        p = (rng.randint(m, N - 1 - m), rng.randint(m, N - 1 - m))
        if all(math.hypot(p[0] - q[0], p[1] - q[1]) >= mindist for q in pts):
            pts.append(p)
    return pts


# ---------------------------------------------------------------- the ladder's shapes

def flecks(t, v):  # Ironium: matte steel specks, a few with rust
    rng = t.rng
    for i, (x, y) in enumerate(spaced(rng, 6, 3.6, 2)):
        shape = rng.choice([[(0, 0), (1, 0)], [(0, 0), (0, 1)], [(0, 0)], [(0, 0), (1, 0), (0, 1)]])
        m = {(x + a, y + b) for a, b in shape}
        for j, p in enumerate(sorted(m)):
            t.body(*p, t.ramp[4] if j == 0 else t.ramp[3])
        if i % 3 == 0:
            t.body(*sorted(m)[-1], "#8a4a2c")
        t.outline(m, tl=False)


def beads(t, v):  # Bronzium: two round domes, one dull shine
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
        t.rim(x, y + 1, RIM, vein=True)
    for sx in [(2, 7, 11), (3, 8, 12), (2, 6, 11), (4, 8, 12)][v % 4]:
        sy = ys[sx]
        m = {(sx, sy - 1), (sx + 1, sy - 1), (sx - 1, sy), (sx, sy), (sx + 1, sy), (sx + 2, sy)}
        t.shade(m, glints=1, lo=2, hi=4)
        t.outline(m)


def nugget(t, v):  # Goldium: one big pan nugget and a small one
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


def bars(t, v):  # Platinium: two level bands, the upper one off both edges
    rng = t.rng
    tops = rng.choice([(4, 10), (3, 9), (5, 10), (4, 9)])
    for k, y0 in enumerate(tops):
        bend = rng.randint(5, 10)
        lo, hi = (1, N - 2) if k == 0 else (rng.randint(2, 4), rng.randint(11, 13))
        for x in range(N):
            y = y0 + (1 if x >= bend else 0) * (1 if k == 0 else -1)
            if k == 0 and x in (0, N - 1):
                t.body(x, y + 1, t.ramp[3], vein=True)
                t.rim(x, y + 2, RIM, vein=True)
                continue
            if not lo <= x <= hi:
                continue
            t.body(x, y, t.ramp[4])
            t.body(x, y + 1, t.ramp[2])
            t.rim(x, y + 2, RIM)
            t.rim(x, y - 1, t.ramp[0])
        t.rim(lo - 1, y0 + (1 if lo >= bend else 0) * (1 if k == 0 else -1), t.ramp[0])
        t.rim(hi + 1, y0 + 1 + (1 if hi >= bend else 0) * (1 if k == 0 else -1), RIM)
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
        t.body(x, y, RIM if (x + y) % 3 else SH)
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
                x = round(bx + ox + dx * tt + px * o - 0.01)
                y = round(by - 0.5 + dy * tt + py * o)
                tone = 4 if o < 0 or w == 0 else 2
                cells[(x, y)] = max(cells.get((x, y), 0), tone)
        cells = {p: c for p, c in cells.items() if Tex.inside(p, 1)}
        for p, c in cells.items():
            t.body(*p, t.ramp[c])
        tip = max(cells, key=lambda p: (p[0] - bx - ox) * dx + (p[1] - by) * dy)
        t.body(*tip, t.ramp[5])
        lit = [p for p, c in cells.items() if c == 4]
        if ln >= 8 and lit:
            t.body(*sorted(lit, key=lambda p: p[1])[len(lit) // 2], t.ramp[5])
        t.outline(set(cells))


def botryoid(t, v):  # Fermium: a bunch of glossy bubbles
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


def star(t, v):  # Mendelevium: a burst of needles from a dark centre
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
        t.rim(p[0] + 1, p[1] + 1, RIM)
    core = disc(cx, cy, 1.6)
    t.shade(core, glints=1, lo=3, hi=4)
    for p in rng.sample(tips, 6):
        t.body(*p, t.ramp[5])
    t.outline(core)


def drip(t, v):  # Nobelium: liquid-metal drips seeping down from the top edge
    rng = t.rng
    cols = rng.choice([(4, 10), (5, 11), (3, 9), (6, 11)])
    union = set()
    for k, x in enumerate(cols):
        end = 15 if k == 0 else rng.randint(9, 11)
        for y in range(0, end + 1):
            t.body(x, y, t.ramp[4], vein=True)
            t.body(x + 1, y, t.ramp[2], vein=True)
            t.rim(x + 2, y, RIM, vein=True)
            union |= {(x, y), (x + 1, y)}
        for gy in rng.sample(range(1, end - 2), 2):
            t.body(x, gy, t.ramp[5], vein=True)
        drops = [(x + 0.5, rng.randint(4, 6), 1.6), (x + 0.5, end - 0.6 if k else rng.randint(9, 11), 2.2 if k else 1.7)]
        for (dx, dy, r) in drops:
            m = {p for p in disc(dx + 0.25, dy, r, r * 1.1) if Tex.inside(p, 1)}
            t.shade(m, glints=1, lo=1, hi=4)
            t.outline(m)
            union |= m
    for x, y in [(7, 2), (8, 13), (13, 5)]:
        if (x, y) not in union and rng.random() < 0.8:
            m = {(x, y), (x, y + 1)}
            t.shade(m, glints=1, lo=2, hi=4)
            t.outline(m)


def coral(t, v):  # Lawrencium: a branching coral tree with knobbed tips
    rng = t.rng
    bx = rng.choice([7, 7, 8, 8])
    pts = {}
    tips = []

    def grow(x, y, a, ln, depth, width):
        x1, y1 = x + ln * math.sin(a), y - ln * math.cos(a)
        for p in line(x, y, x1, y1):
            if Tex.inside(p, 1):
                pts[p] = max(pts.get(p, 0), 4 if math.sin(a) <= 0.2 else 3)
                if width > 0 and Tex.inside((p[0] + 1, p[1]), 1):
                    pts[(p[0] + 1, p[1])] = max(pts.get((p[0] + 1, p[1]), 0), 2)
        if depth == 0:
            tips.append((round(x1), round(y1)))
            return
        for s in (-1, 1):
            grow(x1, y1, a + s * rng.uniform(0.55, 0.85), ln * rng.uniform(0.72, 0.9), depth - 1, width - 1)

    grow(bx, 14, rng.uniform(-0.15, 0.15), 5.0, 2, 3)
    base = {(bx - 1, 14), (bx, 14), (bx + 1, 14), (bx + 2, 14)}
    for p, c in pts.items():
        t.body(*p, t.ramp[c])
    for p in base:
        t.body(*p, t.ramp[1])
    union = set(pts) | base
    for (x, y) in tips:
        knob = {p for p in disc(x + 0.5, y - 0.4, 1.9) if Tex.inside(p, 1)}
        t.shade(knob, glints=1, lo=2, hi=4)
        union |= knob
    t.outline(union)


def stepcut(t, v):  # Emerald: emerald-cut gems with step facets, set in matrix
    layouts = [[(7.5, 7, 5.5, 4), (12.5, 13, 1.5, 1.2)], [(8, 8.5, 5.5, 4), (3, 3, 1.5, 1.2)],
               [(7.5, 7.5, 4, 5.5), (13, 3, 1.2, 1.5)], [(8, 7, 5.5, 4), (3, 13, 1.5, 1.2)]]
    for (cx, cy, hw, hh) in layouts[v % 4]:
        m = set()
        for y in range(N):
            for x in range(N):
                dx, dy = abs(x - cx), abs(y - cy)
                if dx <= hw and dy <= hh and dx + dy <= hw + hh - (2.4 if hw > 2 else 1.4) and Tex.inside((x, y), 1):
                    m.add((x, y))
        big = len(m) > 12
        if big:
            t.socket(m, rings=((RIM, 0.75),))
        for (x, y) in m:
            dx, dy = x - cx, y - cy
            ring = min(hw - abs(dx), hh - abs(dy), (hw + hh - 2.4 - abs(dx) - abs(dy)) * 0.75)
            tl = dx + dy < 0
            if ring < 1:
                c = t.ramp[4] if tl else t.ramp[1]
            elif ring < 2 and big:
                c = t.ramp[1] if tl else t.ramp[4]
            else:
                c = t.ramp[3] if big else t.ramp[4]
            t.body(x, y, c)
        table = [p for p in m if min(hw - abs(p[0] - cx), hh - abs(p[1] - cy)) >= 2]
        if table:
            a = min(table, key=lambda p: p[0] + p[1])
            t.body(*a, t.ramp[5])
            t.body(a[0] + 1, a[1], t.ramp[4])
            t.body(a[0], a[1] + 1, t.ramp[4])
            t.body(*max(table, key=lambda p: p[0] + p[1]), t.ramp[4])
        corner = min(m, key=lambda p: p[0] + p[1])
        t.body(*corner, t.ramp[5])
        if big:
            t.body(min(m, key=lambda p: p[0] - p[1] * 0.1)[0] + 1, round(cy), t.ramp[5])
            t.body(round(cx), min(p[1] for p in m) + 1, t.ramp[5])
        t.outline(m)


def cabochon(t, v):  # Ruby: domed cabochons, each with a white sparkle
    layouts = [[(7, 7, 4.6), (12.4, 12.4, 2.3)], [(8.5, 8.5, 4.6), (3.4, 3.4, 2.3)], [(8.5, 7, 4.6), (3.4, 12.4, 2.3)], [(7, 8.5, 4.6), (12.4, 3.4, 2.3)]]
    for (cx, cy, r) in layouts[v % 4]:
        m = {p for p in disc(cx, cy, r) if Tex.inside(p, 1)}
        t.shade(m, glints=0, lo=1, hi=4, spread=2.2)
        sx, sy = round(cx - r * 0.35), round(cy - r * 0.35)
        arm = 2 if r > 3 else 1
        for k in range(1, arm + 1):
            for p in ((sx - k, sy), (sx + k, sy), (sx, sy - k), (sx, sy + k)):
                if p in m:
                    t.body(*p, t.ramp[5] if k == 1 else t.ramp[4])
        t.body(sx, sy, t.ramp[5])
        if r > 3:
            for p in ((sx + 3, sy + 4), (sx + 4, sy + 3)):
                if p in m:
                    t.body(*p, t.ramp[4])
        t.outline(m)


def shards(t, v):  # Rutherfordium: broken ice-glass shards, sharp facets
    rng = t.rng
    sets = [[((1, 10), (8, 2), (10, 11)), ((8, 13), (14, 6), (14, 14)), ((2, 14), (4, 11), (7, 14))],
            [((2, 2), (12, 3), (6, 11)), ((8, 14), (14, 6), (14, 14)), ((1, 13), (3, 8), (6, 14))],
            [((1, 7), (13, 2), (8, 10)), ((3, 14), (8, 9), (12, 14)), ((11, 12), (14, 8), (14, 14))],
            [((2, 13), (6, 2), (11, 10)), ((9, 2), (14, 2), (13, 8)), ((9, 14), (13, 10), (14, 14))]]

    def inside_tri(p, a, b, c):
        def s(p1, p2, p3):
            return (p1[0] - p3[0]) * (p2[1] - p3[1]) - (p2[0] - p3[0]) * (p1[1] - p3[1])
        d1, d2, d3 = s(p, a, b), s(p, b, c), s(p, c, a)
        return not (((d1 < 0) or (d2 < 0) or (d3 < 0)) and ((d1 > 0) or (d2 > 0) or (d3 > 0)))

    union = set()
    for (a, b, c) in sets[v % 4]:
        m = {(x, y) for y in range(N) for x in range(N) if inside_tri((x, y), a, b, c) and Tex.inside((x, y), 1)}
        apex = min((a, b, c), key=lambda q: q[0] + q[1])
        others = [q for q in (a, b, c) if q != apex]
        mid = ((others[0][0] + others[1][0]) / 2, (others[0][1] + others[1][1]) / 2)
        ridge = set(line(apex[0], apex[1], mid[0], mid[1]))
        for (x, y) in m:
            side = (mid[0] - apex[0]) * (y - apex[1]) - (mid[1] - apex[1]) * (x - apex[0])
            lit = side > 0 if (mid[0] - apex[0]) >= (mid[1] - apex[1]) else side < 0
            t.body(x, y, t.ramp[3] if (x, y) in ridge else (t.ramp[4] if lit else t.ramp[2]))
        rl = [p for p in sorted(ridge, key=lambda q: q[0] + q[1]) if p in m]
        for p in rl[:1] + rl[len(rl) // 3:len(rl) // 3 + 1] + rl[2 * len(rl) // 3:2 * len(rl) // 3 + 1]:
            t.body(*p, t.ramp[5])
        union |= m
    t.outline(union)


def sagenite(t, v):  # Dubnium: a woven net of threads with diamond nodes
    rng = t.rng
    c1, c2 = rng.choice([(0, 0), (2, 6), (4, 2), (6, 4)])
    cx, cy = 7.5, 7.5
    net = set()
    for y in range(N):
        for x in range(N):
            on = (x - y - c1) % 8 == 0 or (x + y - c2) % 8 == 0
            d = math.hypot(x - cx, y - cy)
            if on and (d < 7.2 or (x - y - c1) % 16 == 0):
                net.add((x, y))
    for (x, y) in net:
        edge = x in (0, N - 1) or y in (0, N - 1)
        t.body(x, y, t.ramp[3], vein=edge)
        if (x + 1, y) not in net and x + 1 < N - 1 and 0 < y < N - 1:
            t.body(x + 1, y, t.ramp[2])
        t.rim(x + 1, y + 1, RIM, vein=edge or x + 1 == N - 1 or y + 1 == N - 1)
    nodes = [(x, y) for (x, y) in net if (x - y - c1) % 8 == 0 and (x + y - c2) % 8 == 0 and Tex.inside((x, y), 3)]
    for (x, y) in nodes:
        m = {(x + a, y + b) for a in range(-2, 3) for b in range(-2, 3) if abs(a) + abs(b) <= 2}
        for (px, py) in m:
            a, b = px - x, py - y
            t.body(px, py, t.ramp[4] if a + b < 0 else (t.ramp[3] if a + b == 0 else t.ramp[2]))
        t.body(x, y, t.ramp[5])
        t.body(x - 1, y - 1, t.ramp[5])
        t.outline(m)


def eye(t, v):  # Seaborgium: eye agate, rings round a dark slit
    rng = t.rng
    cx, cy, rx, ry = [(7.5, 7.5, 7.0, 5.2), (7.5, 8, 7.0, 5.0), (7.5, 7.5, 6.8, 5.4), (7.5, 7.5, 7.0, 5.1)][v % 4]
    lens = set()
    for y in range(N):
        for x in range(N):
            dx = (x - cx) / rx
            if abs(dx) < 1 and abs(y - cy) <= ry * (1 - dx * dx) and Tex.inside((x, y), 1):
                lens.add((x, y))
    ix, iy = cx + rng.choice((-0.6, 0, 0.6)), cy
    for (x, y) in lens:
        d = math.hypot(x - ix, (y - iy) * 1.1)
        lidd = ry * (1 - ((x - cx) / rx) ** 2) - abs(y - cy)
        if d <= 3.4:
            c = t.ramp[3] if (x - ix) + (y - iy) < 0.5 else t.ramp[2]
            if 2.7 < d:
                c = t.ramp[1]
        elif lidd < 0.9:
            c = t.ramp[2] if y < cy else t.ramp[1]
        else:
            c = t.ramp[4]
        t.body(x, y, c)
    for y in range(round(iy) - 1, round(iy) + 2):
        t.body(round(ix), y, RIM)
    t.body(round(ix) - 1, round(iy) - 1, t.ramp[5])
    t.body(round(ix) - 2, round(iy) - 1, t.ramp[5])
    t.body(round(ix) + 1, round(iy) + 1, t.ramp[4])
    ring = [p for p in lens if 2.0 < math.hypot(p[0] - ix, (p[1] - iy) * 1.1) < 2.7]
    for p in rng.sample(sorted(ring), 3):
        t.body(*p, t.ramp[5])
    top = [p for p in lens if (p[0], p[1] - 1) not in lens]
    for p in rng.sample(sorted(top), 3):
        t.body(*p, t.ramp[5])
    t.outline(lens)
    for (x, y) in [(2, 3), (13, 12), (12, 2), (3, 13)]:
        if rng.random() < 0.6 and all(abs(x - p[0]) + abs(y - p[1]) > 2 for p in lens):
            t.body(x, y, t.ramp[5])
            t.rim(x + 1, y + 1, RIM)


def geode(t, v):  # Amazonite: a crystal geode with white-streaked veins
    rng = t.rng
    cx, cy = [(7.5, 7.5), (7, 8), (8, 7), (8, 8)][v % 4]
    R = 6.9
    teeth = 12
    off = rng.uniform(0, 1)
    vein_rows = [[2, 13], [3, 13], [2, 12], [3, 12]][v % 4]
    for vy in vein_rows:
        for x in range(N):
            if math.hypot(x - cx, vy - cy) > R - 0.2:
                t.body(x, vy, t.ramp[3] if x % 3 else t.ramp[5], vein=True)
                t.rim(x, vy + 1, RIM, vein=True)
    m = set()
    for y in range(N):
        for x in range(N):
            dx, dy = x - cx, y - cy
            a = math.atan2(dy, dx)
            rr = R + 0.45 * math.sin(a * 3 + off * 6)
            d = math.hypot(dx, dy)
            if d > rr or not Tex.inside((x, y), 1):
                continue
            m.add((x, y))
            sector = int(((a / (2 * math.pi)) * teeth + off) % teeth)
            facing = -(dx + dy) / max(d, 0.1)  # >0 on the top-left wall, which faces away from the light inside a hollow
            if d > rr - 1.1:
                c = RIM if rng.random() < 0.6 else SH
            elif d > rr - 2.4:
                c = t.ramp[2 if sector % 2 else 3] if facing > 0 else t.ramp[4 if sector % 2 else 3]
            elif d > 1.4:
                c = t.ramp[3] if facing > 0.3 else t.ramp[4]
            else:
                c = t.ramp[1]
            t.body(x, y, c)
    inner = [p for p in m if 1.6 < math.hypot(p[0] - cx, p[1] - cy) < R - 1.4 and (p[0] - cx) + (p[1] - cy) > -1]
    for p in rng.sample(sorted(inner), 12):
        t.body(*p, t.ramp[5])
    t.body(round(cx), round(cy), t.ramp[3])
    t.outline(m)


# ---------------------------------------------------------------- Amazonite: three tries at "more sparkly"

def sparkle(t, on, x, y, size):
    """A painted star glint at most 3 px across, kept on the ore (`on`): 1 a white point, 2 a white point
    with mint arms, 3 a white plus. A white plus's diagonals drop to mid turquoise so the cross reads."""
    r = t.ramp
    if size == 3:
        for p in ((x - 1, y - 1), (x + 1, y - 1), (x - 1, y + 1), (x + 1, y + 1)):
            if p in on and t.px[p][0] in r[3:]:
                t.body(*p, r[2])
    if size >= 2:
        for p in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
            if p in on:
                t.body(*p, r[5] if size == 3 else r[4])
    t.body(x, y, r[5])


def place_sparkles(t, on, plan, score, gap=1):
    """Put the sparkles of `plan` (sizes, biggest first) on the best-scoring free pixels of `on`."""
    reach = {1: 0, 2: 1, 3: 1}
    cand = sorted((p for p in on if all(q in on for q in ((p[0] - 1, p[1]), (p[0] + 1, p[1]), (p[0], p[1] - 1), (p[0], p[1] + 1)))),
                  key=lambda p: -score(p))
    put = []
    for size in plan:
        for p in cand:
            if all(max(abs(p[0] - q[0]), abs(p[1] - q[1])) > reach[size] + reach[s] + gap for q, s in put):
                put.append((p, size))
                break
    for p, size in put:
        sparkle(t, on, *p, size)
    return put


def polygon(verts):
    def inside(x, y):
        n, hit = len(verts), False
        for i in range(n):
            (x0, y0), (x1, y1) = verts[i], verts[(i + 1) % n]
            if (y0 > y) != (y1 > y) and x < x0 + (y - y0) * (x1 - x0) / (y1 - y0):
                hit = not hit
        return hit
    return {(x, y) for y in range(N) for x in range(N) if inside(x + 0.5, y + 0.5)}


def starcrystal(t, v):  # Amazonite A: a straight-edged crystal, flat cleavage facets, star glints scattered over it
    rng = t.rng
    cx, cy = [(7.5, 7.2), (7.8, 7.5), (7.2, 7.8), (7.5, 7.5)][v % 4]
    k = 7
    a0 = rng.uniform(0, 2 * math.pi / k)
    verts = []
    for i in range(k):
        a = a0 + 2 * math.pi * i / k + rng.uniform(-0.2, 0.2)
        r = rng.uniform(6.0, 7.2)
        verts.append((cx + 0.5 + r * math.cos(a), cy + 0.5 + r * 0.95 * math.sin(a)))
    mass = {p for p in polygon(verts) if 1 <= p[0] <= 13 and 1 <= p[1] <= 13}
    cuts = []  # cleavage planes: each straight line splits the facets it crosses
    for _ in range(4):
        px, py, a = cx + rng.uniform(-2.5, 2.5), cy + rng.uniform(-2.5, 2.5), rng.uniform(0, math.pi)
        cuts.append((px, py, math.cos(a), math.sin(a)))
    facet = {(x, y): tuple((x - px) * sy - (y - py) * sx > 0 for (px, py, sx, sy) in cuts) for (x, y) in mass}
    members = {}
    for q, f in facet.items():
        members.setdefault(f, []).append(q)
    tone = {}
    for f, ps in members.items():
        mx, my = sum(q[0] for q in ps) / len(ps), sum(q[1] for q in ps) / len(ps)
        g = -((mx - cx) + (my - cy)) / 6.0 + rng.uniform(-0.4, 0.4)
        tone[f] = 3 if g > -0.15 else (2 if g > -0.9 else 1)
    for (x, y), f in facet.items():
        c = tone[f]
        if (x - 1, y) not in mass or (x, y - 1) not in mass:
            c = 4 if c == 3 else 3
        if (x + 1, y) not in mass or (x, y + 1) not in mass:
            c = 1
        t.body(x, y, t.ramp[c])
    lit = lambda p: -((p[0] - cx) + (p[1] - cy)) * 0.2 + rng.uniform(0, 4)
    place_sparkles(t, mass, [3, 3, 3, 2, 2, 2, 1, 1, 1, 1], lit)
    t.outline(mass)


def octahedra(t, v):  # Amazonite B: a cluster of faceted octahedra with white facet edges and hot peaks
    layouts = [[(12, 10, 2.8, 4.0), (3, 11, 2.6, 3.6), (12, 3, 1.8, 2.4), (2, 3, 1.2, 1.6), (7, 7, 5.2, 6.2)],
               [(3, 10, 2.8, 4.0), (12, 11, 2.6, 3.6), (3, 3, 1.8, 2.4), (13, 3, 1.2, 1.6), (8, 7, 5.2, 6.2)],
               [(12, 5, 2.8, 4.0), (3, 4, 2.6, 3.6), (12, 12, 1.8, 2.2), (2, 12, 1.2, 1.6), (7, 8, 5.2, 6.0)],
               [(3, 5, 2.8, 4.0), (12, 4, 2.6, 3.6), (3, 12, 1.8, 2.2), (13, 13, 1.2, 1.6), (8, 8, 5.2, 6.0)]][v % 4]  # back to front
    union = set()
    for (cx, cy, w, h) in layouts:
        m = {(x, y) for y in range(N) for x in range(N) if abs(x - cx) / w + abs(y - cy) / h <= 1 and Tex.inside((x, y), 1)}
        for (x, y) in m:
            dx, dy = x - cx, y - cy
            outer = any(q not in m for q in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)))
            if dx == 0 and dy == 0:
                c = 5
            elif dx == 0:
                c = (5 if dy > 1 - h else 4) if dy < 0 else 3
            elif dy == 0:
                c = (5 if dx > 1 - w else 4) if dx < 0 else 2
            elif dx < 0 and dy < 0:
                c = 4 if outer else 3
            elif dx > 0 and dy > 0:
                c = 1
            else:
                c = 3 if outer and dy < 0 else 2
            t.body(x, y, t.ramp[c])
        for (x, y) in m:  # cast a shadow on the crystals behind
            for q in ((x + 1, y), (x, y + 1), (x + 1, y + 1)):
                if q in union and q not in m:
                    t.body(*q, t.ramp[0])
        union |= m
        t.outline(m)


def glitter(t, v):  # Amazonite C: an open geode whose hollow is full of glitter in three light levels
    rng = t.rng
    cx, cy = [(7.5, 7), (7, 7.5), (8, 7), (7.5, 7.5)][v % 4]
    R = 6.9
    off = rng.uniform(0, 1)
    vy = [13, 1, 14, 1][v % 4]
    for x in range(N):
        if math.hypot(x - cx, vy - cy) > R - 0.4:
            t.body(x, vy, t.ramp[3] if x % 4 else t.ramp[4], vein=True)
            t.rim(x, vy + 1, RIM, vein=True)
    m = set()
    for y in range(N):
        for x in range(N):
            dx, dy = x - cx, y - cy
            a = math.atan2(dy, dx)
            rr = R + 0.4 * math.sin(a * 3 + off * 6)
            d = math.hypot(dx, dy)
            if d > rr or not Tex.inside((x, y), 1):
                continue
            m.add((x, y))
            sector = int(((a / (2 * math.pi)) * 12 + off) % 12)
            facing = -(dx + dy) / max(d, 0.1)  # >0 on the top-left inner wall, which faces away from the light
            if d > rr - 1.0:
                c = RIM if rng.random() < 0.6 else SH
            elif d > rr - 2.3:
                c = t.ramp[1 if sector % 2 else 2] if facing > 0.2 else t.ramp[3 if sector % 2 else 4]
            else:
                c = t.ramp[1] if facing > 0.2 else t.ramp[2]
            t.body(x, y, c)
    hollow = sorted(p for p in m if math.hypot(p[0] - cx, p[1] - cy) < R - 1.1)
    light = {p: ((p[0] - cx) + (p[1] - cy)) / R + rng.uniform(-0.3, 0.3) for p in hollow}  # the far wall faces the light
    order = sorted(hollow, key=lambda p: -(light[p] + rng.uniform(0, 1.4)))
    bright = []
    for p in order:  # white and mint points, none touching
        if len(bright) < 20 and all(max(abs(p[0] - q[0]), abs(p[1] - q[1])) >= 2 for q in bright):
            bright.append(p)
    for p in bright:
        t.body(*p, t.ramp[5] if light[p] > -0.45 else t.ramp[4])
    dim = []
    for p in order[::-1]:  # turquoise points in the shadow, between the bright ones
        if t.px[p][0] in t.ramp[1:3] and rng.random() < 0.6 and all(abs(p[0] - q[0]) + abs(p[1] - q[1]) >= 2 for q in bright + dim):
            dim.append(p)
    for p in dim[:12]:
        t.body(*p, t.ramp[3])
    t.outline(m)


TRIES = [  # key, label, shape fn, what it is; the ladder uses A
    ("geode", "Amazonite as proposed", geode, "The look proposed before: a geode lined with turquoise teeth, white-flecked veins out to the edges."),
    ("A", "A: star crystal", starcrystal, "A faceted turquoise crystal with flat cleavage faces, scattered with about ten star glints, none over 3 px across: three white pluses, then mint-armed stars and single points."),
    ("B", "B: octahedra", octahedra, "A cluster of five turquoise octahedra. The edges of each lit facet are white lines and each peak is a white hot spot, so every crystal carries a cross."),
    ("C", "C: glitter geode", glitter, "The geode opened wide, its hollow full of glitter in three light levels: white on the lit far wall, mint in the middle, turquoise in the shadow."),
]


def scar(t, v, family=True):  # Cicatrium and the catalyst family: a stitched scar across the block
    rng = t.rng
    y0, y1 = [(12, 3), (11, 4), (13, 4), (12, 2)][v % 4]
    path = []
    for x in range(N):
        base = y0 + (y1 - y0) * x / (N - 1)
        path.append((x, round(base + (rng.choice((-1, 0, 0, 1)) if 1 < x < 14 else 0))))
    for (x, y) in path:
        t.body(x, y, RIM, vein=True)
        t.body(x, y + 1, RIM, vein=True)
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
        t.rim(sx + 1, y - 2, RIM)
        t.rim(sx + 1, y + 3, RIM)
    lip = [p for p in t.px if t.px[p][1] == "body"]
    for p in lip:
        t.rim(p[0], p[1] + 1, RIM)


# ---------------------------------------------------------------- ores

ORES = [
    # key, label, where, price, mass, shape fn, ramp (dark->light, [5] glint), mark, vocabulary, existing?
    ("ironium", "Ironium", "L1", 30, 1, flecks, ["#1a1c20", "#3c4048", "#5c626c", "#7e8590", "#9aa0a8", "#b0b4b8"], "#7c8594", "flecks", True),
    ("bronzium", "Bronzium", "L1", 60, 1, beads, ["#2a1206", "#6e3210", "#a8561c", "#d27a30", "#eea050", "#ffc890"], "#c2702c", "round beads", True),
    ("silverium", "Silverium", "L1", 100, 1, wire, ["#1c2228", "#56626c", "#8e9aa4", "#c2ccd4", "#e4ecf2", "#ffffff"], "#b4c0d0", "wire", True),
    ("goldium", "Goldium", "L1", 250, 2, nugget, ["#2e1e04", "#7a560a", "#c08c16", "#efc23a", "#ffe27a", "#fff8d0"], "#ffd21e", "pan nugget", True),
    ("platinium", "Platinium", "L1 Deep Claim", 750, 3, bars, ["#241f26", "#6b6470", "#aba3b2", "#d4cddc", "#f0eaf6", "#ffffff"], "#d8c0ff", "two bands", True),
    ("cobaltium", "Cobaltium", "L2 Shift Change", 1200, 3, cubes, ["#060c2a", "#14287e", "#2448c8", "#4a78ff", "#98bcff", "#eef4ff"], "#4a7cff", "cubes", False),
    ("einsteinium", "Einsteinium", "L2 Prospector's Run", 2000, 4, prisms, ["#04201c", "#0b5248", "#169480", "#36ccae", "#8af4da", "#e8fff8"], "#2ef0c8", "prisms in a socket", True),
    ("fermium", "Fermium", "L3 Spore Fields", 3200, 4, botryoid, ["#2a0618", "#6e1240", "#b8246c", "#f04a9a", "#ff9ccc", "#fff2f8"], "#ff58b4", "bubble cluster", False),
    ("mendelevium", "Mendelevium", "L3 the Quiet", 5000, 5, star, ["#142004", "#3a5a08", "#6aa012", "#a6e030", "#d8ff70", "#fbffe6"], "#c4ff3a", "needle burst", False),
    ("nobelium", "Nobelium", "L4 Black Water", 8000, 5, drip, ["#1a0630", "#4a1488", "#7a32d8", "#a868ff", "#d6b4ff", "#fbf4ff"], "#ac6cff", "drips", False),
    ("lawrencium", "Lawrencium", "L4 the Basin", 12500, 6, coral, ["#2a0804", "#7a1e0c", "#c8401c", "#ff6e3a", "#ffae86", "#fff2ea"], "#ff7444", "coral branches", False),
    ("emerald", "Emerald", "L5 Singing Halls", 20000, 6, stepcut, ["#021a0c", "#0a4a24", "#14803e", "#28c060", "#86f4a8", "#f0fff4"], "#3cff7a", "step-cut gems", False),
    ("ruby", "Ruby", "L5 the Switchboard", 32000, 7, cabochon, ["#2a0208", "#7a0c20", "#c81834", "#ff4058", "#ffa0ac", "#fff4f6"], "#ff2a4a", "cabochons", False),
    ("rutherfordium", "Rutherfordium", "L6 the Arteries", 50000, 8, shards, ["#04141e", "#0e3a52", "#2a7898", "#5ec4e0", "#b8f2ff", "#ffffff"], "#a6f6ff", "glass shards", False),
    ("dubnium", "Dubnium", "L6 Checkpoint", 80000, 9, sagenite, ["#200424", "#5a0c64", "#a01ca8", "#e440ec", "#ffa4ff", "#fff4ff"], "#ff50f6", "woven net", False),
    ("seaborgium", "Seaborgium", "L7 the Watching Wall", 125000, 10, eye, ["#2a1402", "#7a3e06", "#c87410", "#ffaa28", "#ffe49a", "#fffcee"], "#ffac1c", "eye agate", False),
    ("amazonite", "Amazonite", "L7 Floor of Bones", 250000, 12, starcrystal, ["#021e1a", "#06584c", "#10a08a", "#30dcc0", "#a4fff2", "#ffffff"], "#40ffe0", "star crystal", False),
]
CATALYST = ("cicatrium", "Cicatrium", "L2 Shift Change down", None, 2, scar, ["#24060a", "#5a0f16", "#8a1c26", "#b8404a", "#e0a08e", "#ffd8c8"], "#c8243e", "stitched scar", True)
FAMILY = [  # the same scar in the other catalysts' colours (LORE.md section 11 proposals)
    ("mycium", "Mycium", ["#1e1a10", "#4a4430", "#7a7050", "#a89c74", "#d8ceaa", "#f4f0e0"]),
    ("lymphium", "Lymphium", ["#0a1620", "#24405a", "#4a7090", "#7aa4c0", "#c0dcee", "#f4fbff"]),
    ("haemium", "Haemium", ["#1a0204", "#460610", "#741022", "#a01c30", "#d06070", "#f4c8cc"]),
]

LOOK = {
    "ironium": "Six steel-grey flecks, a few rusted. Matte, no glint: the baseline you learn to ignore.",
    "bronzium": "Two round orange beads and a chip; one dull shine.",
    "silverium": "A thin bright wire that runs off both sides and lines up with the next block, with three small swells that glint.",
    "goldium": "A big pan nugget and a small one, three glints. Today's nugget, made bigger.",
    "platinium": "Two lilac-white bands, the upper one off both sides, glints on their top edges. Today's two bars, kept.",
    "cobaltium": "Three bevelled cobalt-blue cubes: the only right angles on the ladder.",
    "einsteinium": "Four teal prisms standing in a dark socket. Today's socket, with crystals that stand up.",
    "fermium": "A bunch of glossy pink bubbles, a glint on each.",
    "mendelevium": "A burst of lime needles round a bright core, like a sound that stopped.",
    "nobelium": "Violet liquid metal seeping down from the top edge in beaded drips.",
    "lawrencium": "A branching red-orange coral with a lit knob at every tip.",
    "emerald": "An emerald-cut gem in a dark setting, step facets, two table glints.",
    "ruby": "Two domed rubies, each with a white sparkle on its lit side.",
    "rutherfordium": "Broken shards of ice-blue glass, each a lit facet and a dark one.",
    "dubnium": "A woven net of magenta threads with bright diamond knots.",
    "seaborgium": "An amber eye agate: rings round a dark slit, open in the bone.",
    "amazonite": "A faceted turquoise crystal scattered with star glints: the most glints and the most ore on the ladder (option A below).",
    "cicatrium": "A stitched scar: a dark crack, raised lips, pale stitches. No glint, no nugget.",
}
HOME = {  # zone each ore is shown on in the ladder
    "ironium": "topsoil", "bronzium": "topsoil", "silverium": "benches", "goldium": "benches", "platinium": "deep",
    "cobaltium": "shift", "einsteinium": "run", "fermium": "spore", "mendelevium": "quiet", "nobelium": "blackwater",
    "lawrencium": "basin", "emerald": "halls", "ruby": "switch", "rutherfordium": "arteries", "dubnium": "checkpoint",
    "seaborgium": "wall", "amazonite": "bones", "cicatrium": "shift",
}

# ---------------------------------------------------------------- stand-in rocks for layers 4 to 7 (claim_grey tones)
G = ["#191919", "#2b2b2b", "#434343", "#606060", "#808080", "#a6a6a6"]


def silt(seed):  # L4: wet laminated silt-stone
    r = random.Random(seed)
    band = [r.choice([2, 3, 3, 4]) for _ in range(N)]
    out = {}
    for y in range(N):
        for x in range(N):
            yy = (y + (1 if (x // 5 + seed) % 3 == 0 else 0)) % N
            c = band[yy]
            if r.random() < 0.08:
                c = max(1, c - 1)
            out[(x, y)] = G[c]
        if r.random() < 0.3:
            x0 = r.randint(1, 10)
            for x in range(x0, x0 + r.randint(2, 4)):
                out[(x, y)] = G[5]
    return out


def facets(seed):  # L5: lattice quartzite, flat facets with lit and dark edges
    r = random.Random(seed)
    pts = [(r.uniform(0, 16), r.uniform(0, 16), r.choice([2, 3, 3, 4])) for _ in range(7)]
    def cell(x, y):
        best = None
        for i, (px, py, c) in enumerate(pts):
            for ox in (-16, 0, 16):
                for oy in (-16, 0, 16):
                    d = abs(x - px - ox) * 1.0 + abs(y - py - oy) * 0.8
                    if best is None or d < best[0]:
                        best = (d, i)
        return best[1]
    ids = {(x, y): cell(x + 0.5, y + 0.5) for y in range(N) for x in range(N)}
    out = {}
    for (x, y), i in ids.items():
        c = pts[i][2]
        if ids[((x - 1) % N, y)] != i or ids[(x, (y - 1) % N)] != i:
            c = 5
        elif ids[((x + 1) % N, y)] != i or ids[(x, (y + 1) % N)] != i:
            c = 1
        out[(x, y)] = G[c]
    return out


def scoria(seed):  # L6: cinder scoria, pores lit on their lower-right inner wall
    r = random.Random(seed)
    out = {(x, y): G[r.choice([2, 2, 3, 3, 3, 4])] for y in range(N) for x in range(N)}
    for _ in range(9):
        x, y = r.randrange(N), r.randrange(N)
        s = r.choice([1, 2, 2])
        for i in range(s):
            for j in range(s):
                out[((x + i) % N, (y + j) % N)] = G[0]
        out[((x + s) % N, (y + s - 1) % N)] = G[5]
        out[((x + s - 1) % N, (y + s) % N)] = G[4]
        out[((x - 1) % N, (y - 1) % N)] = G[1]
    return out


def bone(seed):  # L7: bone-stone, a pale matrix with rounded pores in a vertical grain
    r = random.Random(seed)
    out = {(x, y): G[4 if (x + seed) % 5 else 3] for y in range(N) for x in range(N)}
    for _ in range(7):
        x, y = r.randrange(N), r.randrange(N)
        h = r.choice([2, 3, 3])
        for j in range(h):
            out[(x, (y + j) % N)] = G[1]
            out[((x + 1) % N, (y + j) % N)] = G[2]
        out[(x, (y - 1) % N)] = G[5]
        out[((x + 2) % N, (y + 1) % N)] = G[3]
    for _ in range(14):
        out[(r.randrange(N), r.randrange(N))] = G[5]
    return out


STAND_INS = {"silt": silt, "facets": facets, "scoria": scoria, "bone": bone}

# ---------------------------------------------------------------- zones
ZONES = [  # key, name, layer, rock, tint, built?
    ("topsoil", "Topsoil Claims", 1, "hardpan", "#C7EA68", True),
    ("benches", "Stone Benches", 1, "packed_shale", "#D2805A", True),
    ("deep", "Deep Claim", 1, "black_shale", "#9FAFD4", True),
    ("upper", "Upper Levels", 2, "green_shale", "#69937C", True),
    ("shift", "Shift Change", 2, "green_shale", "#9A9060", True),
    ("run", "Prospector's Run", 2, "green_shale", "#5E8494", True),
    ("garden", "the Garden", 3, "basalt_core", "#6E84B1", True),
    ("spore", "Spore Fields", 3, "basalt_core", "#70C8A8", True),
    ("quiet", "the Quiet", 3, "basalt_core", "#8C8CA4", True),
    ("blackwater", "Black Water", 4, "silt", "#56708C", False),
    ("basin", "the Basin", 4, "silt", "#7C8C70", False),
    ("halls", "Singing Halls", 5, "facets", "#9090B8", False),
    ("switch", "the Switchboard", 5, "facets", "#74A4B0", False),
    ("arteries", "the Arteries", 6, "scoria", "#B86454", False),
    ("checkpoint", "Checkpoint", 6, "scoria", "#9C9284", False),
    ("wall", "the Watching Wall", 7, "bone", "#B4AE98", False),
    ("bones", "Floor of Bones", 7, "bone", "#C89A8A", False),
]
FILL = {  # today's zone_fill chances (worldgen/feature/fill_*.json), plus guessed rates for the new ores
    "topsoil": {"ironium": .02, "bronzium": .024, "silverium": .005, "goldium": .001},
    "benches": {"ironium": .02, "bronzium": .024, "silverium": .005, "goldium": .001},
    "deep": {"ironium": .019667, "bronzium": .0236, "silverium": .005583, "goldium": .001117, "platinium": 3.3e-05},
    "upper": {"ironium": .013333, "bronzium": .016, "silverium": .016611, "goldium": .003278, "platinium": .000611},
    "shift": {"ironium": .013333, "bronzium": .016, "silverium": .0165, "goldium": .003167, "platinium": .0005, "cicatrium": .0002, "cobaltium": .0003},
    "run": {"ironium": .012609, "bronzium": .01513, "silverium": .015603, "goldium": .005168, "platinium": .000908, "einsteinium": 8.2e-05, "cicatrium": .0006, "cobaltium": .0006},
    "garden": {"ironium": .01, "bronzium": .012, "silverium": .012375, "goldium": .012375, "platinium": .002375, "einsteinium": .000375, "cicatrium": .0008, "cobaltium": .0008},
    "spore": {"ironium": .01, "bronzium": .012, "silverium": .012375, "goldium": .012375, "platinium": .002375, "einsteinium": .000375, "cicatrium": .001, "cobaltium": .0008, "fermium": .0002},
    "quiet": {"ironium": .009217, "bronzium": .011061, "silverium": .011407, "goldium": .011407, "platinium": .00532, "einsteinium": .000972, "cicatrium": .0012, "cobaltium": .001, "fermium": .0004, "mendelevium": .0001},
}
CURRENT_MARKS = {"ironium": "#F2F2FF", "bronzium": "#FFE4C8", "silverium": "#C8ECFF", "goldium": "#FFF070",
                 "platinium": "#C8FFE8", "einsteinium": "#DCCCFF", "cicatrium": "#FFC8E4"}

ALPHA = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"


def encode(cells):
    pal, rows = [], []
    for y in range(N):
        r = ""
        for x in range(N):
            c = cells.get((x, y))
            if c is None:
                r += "."
                continue
            c = c.lower()
            if c not in pal:
                pal.append(c)
            r += ALPHA[pal.index(c)]
        rows.append(r)
    return {"p": pal, "d": "".join(rows)}


def read_png(path):
    from PIL import Image
    im = Image.open(path).convert("RGBA")
    out = {}
    for y in range(N):
        for x in range(N):
            r, g, b, a = im.getpixel((x, y))
            if a:
                out[(x, y)] = "#%02x%02x%02x" % (r, g, b)
    return out


def value_cue(t):
    """(ore pixels, glints) of a texture: the ramp's tones 1 to 5, and its glint tone 5."""
    cols = [c.lower() for c in t.export().values()]
    ramp = [c.lower() for c in t.ramp]
    return sum(c in ramp[1:] for c in cols), sum(c == ramp[5] for c in cols)


def seed(key, v):
    return sum(map(ord, key)) * 31 + v * 7919


def build():
    data = {"ores": [], "catalyst": None, "family": [], "zones": [], "fill": FILL, "rock": {}, "cur": {}, "pro": {}, "tries": [], "tex": {}}
    problems = []
    for (key, label, where, price, mass, fn, ramp, mark, vocab, existing) in ORES + [CATALYST]:
        texs = []
        for v in range(4):
            t = Tex(ramp, seed(key, v))
            fn(t, v)
            bad = t.edge_violations()
            if bad:
                problems.append((key, v, bad))
            texs.append(encode(t.export()))
        data["pro"][key] = texs
        entry = {"key": key, "name": label, "where": where, "price": price, "mass": mass, "mark": mark,
                 "shape": vocab, "look": LOOK[key], "home": HOME[key], "existing": existing, "curMark": CURRENT_MARKS.get(key)}
        if existing:
            data["cur"][key] = [encode(read_png(SRC / f"{key}_ore_overlay_{v}.png")) for v in range(4)]
        if key == "cicatrium":
            data["catalyst"] = entry
        else:
            data["ores"].append(entry)
    rows = {r[0]: r for r in ORES}
    seaborgium = ("seaborgium", "Seaborgium", eye, "The next ore down the price list: an amber eye agate, open in the bone.")
    for (key, label, fn, note), ore in [(seaborgium, "seaborgium")] + [(t, "amazonite") for t in TRIES]:
        texs, cues = [], []
        for v in range(4):
            t = Tex(rows[ore][6], seed(ore, v))
            fn(t, v)
            if t.edge_violations():
                problems.append((key, v, t.edge_violations()))
            texs.append(encode(t.export()))
            cues.append(value_cue(t))
        data["tex"][key] = texs
        data["tries"].append({"key": key, "name": label, "note": note, "home": HOME[ore], "price": rows[ore][3],
                              "px": sum(c[0] for c in cues) / 4, "glints": sum(c[1] for c in cues) / 4})
    for (key, label, ramp) in FAMILY:
        t = Tex(ramp, 4242)
        scar(t, 0)
        data["family"].append({"key": key, "name": label, "tex": [encode(t.export())]})
    for (key, name, layer, rock, tint, built) in ZONES:
        data["zones"].append({"key": key, "name": name, "layer": layer, "rock": rock, "tint": tint, "built": built})
    for rock in ["hardpan", "packed_shale", "black_shale", "green_shale", "basalt_core"]:
        data["rock"][rock] = [encode(read_png(SRC / f"{rock}_{v}.png")) for v in range(10)]
    for rock, fn in STAND_INS.items():
        data["rock"][rock] = [encode(fn(s)) for s in range(4)]
    if problems:
        print("EDGE VIOLATIONS", problems, file=sys.stderr)
    return data


if __name__ == "__main__":
    d = build()
    (HERE / "data.json").write_text(json.dumps(d, separators=(",", ":")))
    print("ok", len(json.dumps(d)))


def stats():
    import statistics
    d = build()
    A = ALPHA
    for (key, *_r) in ORES + [CATALYST]:
        ramp = [c.lower() for c in _r[5]]
        rows = []
        for t in d["pro"][key]:
            cols = [t["p"][A.index(ch)] for ch in t["d"] if ch != "."]
            ore = [c for c in cols if c in ramp[1:]]
            lum = [sum(w * v for w, v in zip((0.2126, 0.7152, 0.0722), hexrgb(c))) for c in ore]
            rows.append((len(ore), sum(c == ramp[5] for c in cols), statistics.mean(lum) if lum else 0))
        print(f"{key:14s} ore px {statistics.mean(r[0] for r in rows):5.1f}  glints {statistics.mean(r[1] for r in rows):4.1f}  mean lum {statistics.mean(r[2] for r in rows):5.1f}")
