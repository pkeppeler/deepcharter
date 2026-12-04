#!/usr/bin/env python3
"""The paired campaign cost gate (ADR 0124, amending ADR 0086): each band of a branch against the same band of a base.

Usage: tools/py tools/cost_pair.py <base-pool> <branch-pool>

Each pool is a CampaignCostTest pool file (DEEPCHARTER_CAMPAIGN_COST_POOL): one reading a line, tab-separated run, tree,
columns, world, height and CPU ms per column. tools/cost-pair.sh fills the two in one session on one machine, the
trees' runs interleaved A B B A A B B A ..., so the k-th run of each pool is a pair measured minutes apart.

For each band (a world W with a floor W_floor in both pools, besides the reference) and each pair, the run's marginal
CPU per filled row is (mean(W) - mean(W_floor)) / (rows of W - rows of W_floor) over that run's own rounds, and the
pair's ratio is the branch run's marginal over the base run's. A mean, not a median: the rounds alternate the order
the worlds start in, a world reads several percent dearer in one order than the other, and the mean of an even
number of rounds weighs both orders alike in both trees, where a median picks a middle pair of either (ADR 0124).

A band is over when either holds:
- the geometric mean of its pairs' ratios is above LIMIT (the paired gate: no PR makes a band dearer than main);
- the one-sided 90% lower bound of the branch runs' own ratios to the reference (tall_layer, over its floor) is above
  the band's ceiling, CEILINGS or else CEILING (a loose absolute bar, so that 1.05x a PR cannot creep up unseen).
A band only the branch has is new and has no base to pair with: it is held to ADR 0086's BAR on the same lower bound
instead of the ceiling. The branch pool needs the reference worlds; the reference's pooled ratio is printed as well.

Exit status: 0 when every band is within, 1 when one is over, 2 when the pools cannot be judged (too few or an odd
number of pairs, pools that do not pair, a band the branch lost, no reference). Every band's line prints first.
"""

import math
import statistics
import sys
from dataclasses import dataclass
from pathlib import Path

# A band of the branch may cost at most this many times the base's, per filled row (geometric mean over the pairs).
LIMIT = 1.05
# The pairs the gate needs before it judges. Detection odds and the false-fail rate for this count: ADR 0124.
PAIRS = 10
# ADR 0086's bar on the reference ratio, which only a new band is still held to.
BAR = 1.15
# The absolute ceiling on a band's ratio to the reference: about 15% over the dearest unratcheted band on main (layer
# 3 at about 1.2x), so the reference's swing between sessions (about 13%) does not reach it (ADR 0124).
CEILING = 1.40
# A band over CEILING on main keeps ADR 0086's ratchet ceiling (its measured 1.597x plus 15%) as its own.
CEILINGS = {"campaign_layer_2": 1.837}
REFERENCE = "tall_layer"
FLOOR = "_floor"
# One-sided 90% Student t for 1 to 9 degrees of freedom (BandCost.T90), and the 10-or-more value.
T90 = (3.078, 1.886, 1.638, 1.533, 1.476, 1.440, 1.415, 1.397, 1.383)
T90_LIMIT = 1.372


class Unjudged(Exception):
    """The pools cannot be judged; the message says why and what to do."""


@dataclass(frozen=True)
class Reading:
    run: str
    tree: str
    columns: int
    world: str
    height: int
    cpu: float


def parse(path):
    readings = []
    for number, line in enumerate(Path(path).read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        fields = line.split("\t")
        if len(fields) != 6:
            raise Unjudged(f"{path}:{number}: a pool line is run, tree, columns, world, height and CPU, tab-separated")
        readings.append(Reading(fields[0], fields[1], int(fields[2]), fields[3], int(fields[4]), float(fields[5])))
    return readings


class Pool:
    """One tree's readings, its runs in the order they were taken."""

    def __init__(self, name, readings):
        self.name = name
        self.readings = readings
        trees = {r.tree for r in readings}
        if len(trees) != 1:
            raise Unjudged(f"the {name} pool holds {len(trees)} trees ({sorted(trees)}): one tree to a pool")
        self.tree = trees.pop()
        self.runs = list(dict.fromkeys(r.run for r in readings))
        self.worlds = set(r.world for r in readings)
        self._cpu = {}
        self.heights = {}
        for r in readings:
            self._cpu.setdefault((r.run, r.world), []).append(r.cpu)
            if self.heights.setdefault(r.world, r.height) != r.height:
                raise Unjudged(f"the {name} pool holds {r.world} at two heights")
        self.columns = {r.columns for r in readings}

    def rounds(self, run, world):
        return len(self._cpu.get((run, world), []))

    def mean(self, run, world):
        return statistics.fmean(self._cpu[(run, world)])

    def pooled_mean(self, world):
        return statistics.fmean(c for (_, w), cpu in self._cpu.items() if w == world for c in cpu)

    def marginal(self, run, world):
        floor = world + FLOOR
        return (self.mean(run, world) - self.mean(run, floor)) / (self.heights[world] - self.heights[floor])

    def pooled_marginal(self, world):
        floor = world + FLOOR
        rows = self.heights[world] - self.heights[floor]
        return (self.pooled_mean(world) - self.pooled_mean(floor)) / rows

    def bands(self):
        return sorted(w for w in self.worlds if w != REFERENCE and w + FLOOR in self.worlds)

    def has_reference(self):
        return {REFERENCE, REFERENCE + FLOOR} <= self.worlds


def lower_bound(values):
    """The one-sided 90% lower bound of the values' mean (BandCost.lowerBound)."""
    n = len(values)
    mean = statistics.fmean(values)
    if n < 2:
        return mean
    t = T90[n - 2] if n - 2 < len(T90) else T90_LIMIT
    return mean - t * statistics.stdev(values) / math.sqrt(n)


def check_pairs(base, branch):
    if base.columns != branch.columns or len(base.columns) != 1:
        raise Unjudged(f"the pools' rounds are not one size: {sorted(base.columns)} and {sorted(branch.columns)}")
    if len(base.runs) != len(branch.runs):
        raise Unjudged(f"the pools hold {len(base.runs)} and {len(branch.runs)} runs: a run of each tree to a pair")
    if len(base.runs) < PAIRS:
        raise Unjudged(f"{len(base.runs)} pairs; the gate judges {PAIRS} or more (tools/cost-pair.sh --pairs {PAIRS})")
    if len(base.runs) % 2:
        raise Unjudged(f"{len(base.runs)} pairs: an even number, so A B B A puts each tree first as often")
    lost = sorted(set(base.bands()) - set(branch.bands()))
    if lost:
        raise Unjudged(f"the branch has no readings of {', '.join(lost)}: measure every band the base has")
    if not branch.has_reference():
        raise Unjudged(f"the branch pool has no {REFERENCE} and {REFERENCE}{FLOOR}: the ceiling and a new band's bar"
                       " are judged on them")
    for world in base.worlds & branch.worlds:
        if base.heights[world] != branch.heights[world]:
            raise Unjudged(f"{world} is {base.heights[world]} rows in the base and {branch.heights[world]} in the branch")
        counts = {pool.rounds(run, world) for pool in (base, branch) for run in pool.runs}
        if len(counts) != 1 or 0 in counts:
            raise Unjudged(f"{world} has {sorted(counts)} rounds across the runs: every run takes as many of every world")
        if counts.pop() % 2:
            raise Unjudged(f"{world} has an odd number of rounds a run: the mean weighs both world orders alike only"
                           " over an even number")


def reference_ratio(pool, band):
    return pool.pooled_marginal(band) / pool.pooled_marginal(REFERENCE)


def judge(base, branch, limit=LIMIT):
    """One line per band and whether any is over; raises Unjudged when the pools cannot be judged."""
    check_pairs(base, branch)
    lines = []
    over = False
    for band in branch.bands():
        per_run = [branch.marginal(run, band) / branch.marginal(run, REFERENCE) for run in branch.runs]
        bound = lower_bound(per_run)
        tracked = f"{REFERENCE} ratio {reference_ratio(branch, band):.3f}x pooled, at least {bound:.3f}x"
        if band not in base.bands():
            band_over = bound > BAR
            over |= band_over
            lines.append(f"{band}: new band, {tracked} of {BAR:.2f}x ({'over' if band_over else 'within'})")
            continue
        ceiling = CEILINGS.get(band, CEILING)
        ratios = [branch.marginal(b, band) / base.marginal(a, band) for a, b in zip(base.runs, branch.runs)]
        logs = [math.log(r) for r in ratios]
        geo = math.exp(statistics.fmean(logs))
        band_over = geo > limit or bound > ceiling
        over |= band_over
        lines.append(
            f"{band}: {geo:.3f}x the base per filled row (geometric mean of {len(ratios)} pairs, of {limit:.2f}x;"
            f" pairs {' '.join(f'{r:.3f}' for r in ratios)}; sd of log {statistics.stdev(logs):.3f};"
            f" pooled {branch.pooled_marginal(band):.4f} over {base.pooled_marginal(band):.4f} ms per column per row);"
            f" {tracked} of the {ceiling:.3f}x ceiling ({'over' if band_over else 'within'})")
    return lines, over


def main(argv):
    if len(argv) != 3:
        print("usage: tools/py tools/cost_pair.py <base-pool> <branch-pool>", file=sys.stderr)
        return 2
    try:
        base = Pool("base", parse(argv[1]))
        branch = Pool("branch", parse(argv[2]))
        lines, over = judge(base, branch)
    except (Unjudged, OSError, ValueError) as e:
        print(f"[cost-pair] not judged: {e}")
        return 2
    print(f"[cost-pair] base {base.tree}, branch {branch.tree}, {len(base.runs)} pairs; each band at most {LIMIT:.2f}x")
    for line in lines:
        print(f"[cost-pair] {line}")
    print(f"[cost-pair] judged: {'over' if over else 'every band within'}")
    return 1 if over else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
