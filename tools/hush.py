#!/usr/bin/env python3
"""Writes the Hush's skin (#920), a caul: the membrane's texture and the glowmask of its veins, 16 blocks a side and
tiling.

Usage:
  tools/py tools/hush.py           write the files into src/main/resources
  tools/py tools/hush.py --check   exit 1 if a written file differs from what this script makes

The files are seeded and the same on every run. The renderer multiplies them by theme/hush.json.
"""
import argparse
import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import pngio  # noqa: E402
from stable_floats import stable  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src/main/resources/assets/deepcharter/textures/entity"
N = 256


def lattice(cells, seed):
    rng = random.Random(seed)
    return [[rng.random() for _ in range(cells)] for _ in range(cells)]


def value(grid, u, v):
    n = len(grid)
    x, y = u * n, v * n
    i, j = math.floor(x), math.floor(y)
    fx, fy = x - i, y - j
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    a, b = grid[i % n][j % n], grid[(i + 1) % n][j % n]
    c, d = grid[i % n][(j + 1) % n], grid[(i + 1) % n][(j + 1) % n]
    return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy


def points(cells, seed):
    rng = random.Random(seed)
    return [[(i + rng.random(), j + rng.random()) for j in range(cells)] for i in range(cells)]


def worley(pts, u, v):
    """The two nearest distances, in cells, of a tiling point set."""
    n = len(pts)
    x, y = u * n, v * n
    ci, cj = math.floor(x), math.floor(y)
    best = [9.0, 9.0]
    for i in range(ci - 1, ci + 2):
        for j in range(cj - 1, cj + 2):
            px, py = pts[i % n][j % n]
            dx, dy = px + (i - i % n) - x, py + (j - j % n) - y
            d = math.sqrt(dx * dx + dy * dy)
            if d < best[0]:
                best = [d, best[0]]
            elif d < best[1]:
                best[1] = d
    return best


def clamp(x):
    return max(0.0, min(1.0, x))


def mix(a, b, t):
    return tuple(p + (q - p) * t for p, q in zip(a, b))


def level(share):
    """A channel's byte. The share is rounded first, so that the last digit of a sine or a root cannot tip a byte."""
    return round(255 * clamp(stable(share)))


def textures():
    """The skin and the glowmask, as PNG bytes."""
    texel = caul()
    skin, glow = bytearray(), bytearray()
    for y in range(N):
        for x in range(N):
            s, g = texel((x + 0.5) / N, (y + 0.5) / N)
            skin += bytes(level(c) for c in s)
            glow += bytes(level(c) for c in g)
    return [pngio.encode(pngio.Rgba(N, N, bytes(sheet))) for sheet in (skin, glow)]


WARP = [lattice(6, 1), lattice(6, 2), lattice(14, 3), lattice(14, 4)]


def warped(u, v, a):
    return (u + a * (value(WARP[0], u, v) - 0.5) + a * 0.4 * (value(WARP[2], u, v) - 0.5),
            v + a * (value(WARP[1], u, v) - 0.5) + a * 0.4 * (value(WARP[3], u, v) - 0.5))


def caul():
    big, small = points(4, 11), points(11, 12)
    mott, fine = lattice(20, 13), lattice(64, 14)

    def texel(u, v):
        a, b = warped(u, v, 0.16)
        f = worley(big, a, b)
        g = worley(small, a, b)
        trunk = clamp(1 - (f[1] - f[0]) / 0.075)
        branch = clamp(1 - (g[1] - g[0]) / 0.10) * clamp(1.25 - (f[1] - f[0]) * 1.6)
        vein = max(trunk, 0.6 * branch)
        m = 0.65 * value(mott, u, v) + 0.35 * value(fine, u, v)
        color = mix((0.60, 0.60, 0.58), (0.90, 0.88, 0.82), m)
        color = mix(color, (0.46, 0.50, 0.56), 0.55 * vein)
        return (*color, 0.62 + 0.22 * m + 0.2 * vein), (0.62, 0.9, 1.0, math.pow(vein, 1.5))
    return texel


def build():
    return dict(zip((OUT / "hush.png", OUT / "hush_glowmask.png"), textures(), strict=True))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="fail if a written file differs from what this script makes")
    args = parser.parse_args(argv)
    stale = []
    for path, data in build().items():
        if not args.check:
            path.write_bytes(data)
        elif pngio.stale(path, data):
            stale.append(path.relative_to(ROOT))
    if stale:
        print("stale, run tools/py tools/hush.py: " + ", ".join(str(p) for p in stale), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
