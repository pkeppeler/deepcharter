#!/usr/bin/env python3
"""The paired campaign cost gate (ADR 0124, amending ADR 0086): each band of a branch against the same band of a base.

Usage: tools/py tools/cost_pair.py [--missing] <base-pool> <branch-pool> <reach> <full-pool> [<new band>...]

Each pool is a CampaignCostTest pool file (DEEPCHARTER_CAMPAIGN_COST_POOL): one reading a line, tab-separated run, tree,
columns, world, height and CPU ms per column. tools/cost-pair.sh fills the two in one session on one machine, the
trees' runs interleaved A B B A A B B A ..., so the k-th run of each pool is a pair measured minutes apart. Both runs of
a pair started the same worlds in the same order, or nothing is judged: a world's CPU holds leftovers of the one before
it, so a world in one tree's run alone moves its neighbours there (#2687).

For each band (a world W with a floor W_floor in both pools, besides the reference) and each pair, the run's marginal
CPU per filled row is (mean(W) - mean(W_floor)) / (rows of W - rows of W_floor) over that run's own rounds, and the
pair's ratio is the branch run's marginal over the base run's. A mean, not a median: the rounds alternate the order
the worlds start in, a world reads several percent dearer in one order than the other, and the mean of an even
number of rounds weighs both orders alike in both trees, where a median picks a middle pair of either (ADR 0124).

A band is over when either holds:
- the geometric mean of its pairs' ratios is above LIMIT (the paired gate: no PR makes a band dearer than main);
- the one-sided 90% lower bound of the branch runs' own ratios to the reference (tall_layer, over its floor) is above
  the band's ceiling, CEILINGS or else CEILING (a loose absolute bar, so that 1.05x a PR cannot creep up unseen).
A band only the branch has is new: the caller names it, no pair holds it, and it has no paired gate. It is held to ADR
0086's BAR, or its CEILINGS entry, by the ceiling's own rule on the runs of every world (below). The branch pool needs the
reference worlds; the reference's pooled ratio is printed as well.

The ratio to the reference depends on which worlds a run started: with four worlds plain main reads 1.54x in layer 1,
with every one about 0.97x (#2516, ADR 0124). The ceiling and BAR were set on runs of every world, so they are judged on
such runs alone: the branch's pairs when they are such, and those of <full-pool>, a pool file of the branch's tree that
tools/cost-pair.sh fills after pairs of a short list. Which worlds a run started is read from its readings. Every world
is the window and floor of each band <reach> names, and the reference's, no more and no fewer. FULL_RUNS (3) such runs
are enough when each of them is at or under the ceiling (a new band's BAR or entry) in every reached band. Otherwise the
lower bound is taken over PAIRS (10) of them, the first 3 among them, since over 3 it is too wide to find a band just
over. With fewer, or 4 to 9, nothing is judged. A <full-pool> that does not exist holds none. --missing prints how many more runs
are needed, and judges nothing.

<reach> is what tools/cost_reach.py printed for the two trees. Only the bands it calls reached are judged (#2451): the
others print as `not reached` with why, and with their pairs' mean when the pools hold them. A reached band the pools do
not hold is not judged, whatever the others read.

Each band prints the scatter of its pairs (the sd of the log ratios) and its standard error (sd / sqrt(pairs)). When
LIMIT lies within one standard error of the mean, the line says so and how many pairs, at this scatter, would put it
outside. That takes a new run: --resume holds a run to the pairs it began with. It is advice: the verdict is the rule above either way.

Exit status: 0 when every band is within, 1 when one is over, 2 when the pools cannot be judged (too few or an odd
number of pairs, pools that do not pair, pairs of unlike worlds, no reference, too few runs of every world). Every band's line prints first.
"""

import contextlib
import math
import statistics
import sys
from dataclasses import dataclass
from pathlib import Path

# A band of the branch may cost at most this many times the base's, per filled row (geometric mean over the pairs).
LIMIT = 1.05
# The pairs the gate needs before it judges. Detection odds and the false-fail rate for this count: ADR 0124.
PAIRS = 10
# The runs of every world that settle the ceiling when each is at or under it; else it takes PAIRS of them (ADR 0124).
FULL_RUNS = 3
# Past this many pairs the judge names no number that would settle a band: nobody runs them.
SETTLE_MOST = 200
# ADR 0086's bar on the reference ratio, which only a new band with no entry in CEILINGS is still held to.
BAR = 1.15
# The absolute ceiling on a band's ratio to the reference: about 15% over the dearest unratcheted band on main (layer
# 3 at about 1.2x), so the reference's swing between sessions (about 13%) does not reach it (ADR 0124).
CEILING = 1.40
# The bands with a ceiling of their own, new ones too: a new band dearer than BAR needs an entry, which a reviewer sees.
# An entry is the band's measured ratio plus 15%, and names here the open issue that tracks the cost.
# All three went down with #2775: the figure before it times what its pairs read (ADR 0124).
# Layer 2: ADR 0086's ratchet, 1.597x, now 1.211x, from before that rule (its issue, #1132, is closed).
# Layer 5: came in at 2.356x (#2563), now 1.920x. #233, filling a band only near a player, tracks the cost.
# Layer 6: came in at 1.993x (#2717), now 1.405x. #233 again.
CEILINGS = {"campaign_layer_2": 1.393, "campaign_layer_5": 2.208, "campaign_layer_6": 1.616}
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
        # The worlds of each run, in the order it started them.
        self.started = {run: list(dict.fromkeys(r.world for r in readings if r.run == run)) for run in self.runs}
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
    for pair, runs in enumerate(zip(base.runs, branch.runs), 1):
        ran = [pool.started[run] for pool, run in zip((base, branch), runs)]
        alone = sorted(set(ran[0]) ^ set(ran[1]))
        if alone:
            raise Unjudged(f"pair {pair} ran {', '.join(alone)} in one tree alone, which moves the cost of the worlds"
                           " beside it there (#2687): a pair runs the same worlds in both trees")
        if ran[0] != ran[1]:
            raise Unjudged(f"pair {pair} ran its worlds in another order in each tree: a world's cost depends on the one"
                           " before it")
    if not branch.has_reference():
        raise Unjudged(f"the branch pool has no {REFERENCE} and {REFERENCE}{FLOOR}: the ceiling and a new band's bar"
                       " are judged on them")
    for world in base.worlds:
        if base.heights[world] != branch.heights[world]:
            raise Unjudged(f"{world} is {base.heights[world]} rows in the base and {branch.heights[world]} in the branch")
        counts = {pool.rounds(run, world) for pool in (base, branch) for run in pool.runs}
        if len(counts) != 1 or 0 in counts:
            raise Unjudged(f"{world} has {sorted(counts)} rounds across the runs: every run takes as many of every world")
        if counts.pop() % 2:
            raise Unjudged(f"{world} has an odd number of rounds a run: the mean weighs both world orders alike only"
                           " over an even number")


@contextlib.contextmanager
def full_pool_refusals():
    """Adds the way out to a refusal of the full pool."""
    try:
        yield
    except Unjudged as e:
        raise Unjudged(f"{e}; move <dir>/full.tsv away and resume, which takes the runs again") from None


def every_world_pool(branch, full, reach, new):
    """The branch's runs that started every world, its pairs' and the full pool's, as one pool; None without any."""
    every = {w for band in (*reach, *branch.bands(), *new, REFERENCE) for w in (band, band + FLOOR)}
    readings = [r for r in branch.readings if set(branch.started[r.run]) == every]
    if full is not None:
        for run, worlds in full.started.items():
            started = set(worlds)
            if run in branch.started:
                raise Unjudged(f"run {run} is in both the branch pool and the {full.name} pool")
            if every - started:
                raise Unjudged(f"run {run} of the {full.name} pool did not start {', '.join(sorted(every - started))}:"
                               " the ceiling is judged on runs of every world")
            if started - every:
                raise Unjudged(f"run {run} of the {full.name} pool started {', '.join(sorted(started - every))} beside"
                               " every world the ceiling is judged on")
        # The two pools together must hold one tree, at one height a world.
        Pool("branch and full-list", branch.readings + full.readings)
        readings += full.readings
    if not readings:
        return None
    pool = Pool("full-list", readings)
    if pool.columns != branch.columns:
        raise Unjudged(f"the {pool.name} runs' rounds are of {sorted(pool.columns)} columns, the pairs' of {sorted(branch.columns)}")
    rounds = {pool.rounds(run, world) for run in pool.runs for world in every}
    if rounds != {branch.rounds(branch.runs[0], REFERENCE)}:
        raise Unjudged(f"the {pool.name} runs have {sorted(rounds)} rounds of a world, which is not the pairs' number")
    return pool


def reference_ratio(pool, band):
    return pool.pooled_marginal(band) / pool.pooled_marginal(REFERENCE)


def pair_logs(base, branch, band):
    """The log of each pair's ratio."""
    return [math.log(branch.marginal(b, band) / base.marginal(a, band)) for a, b in zip(base.runs, branch.runs)]


def closeness(logs, limit):
    """What to say of a mean whose standard error reaches the limit; empty when it does not."""
    distance = abs(statistics.fmean(logs) - math.log(limit))
    sd = statistics.stdev(logs)
    if distance > sd / math.sqrt(len(logs)):
        return ""
    # The fewest pairs, an even number, whose standard error is under the distance.
    needed = 2 * (math.floor((sd / distance) ** 2 / 2) + 1) if distance else math.inf
    settle = f"a new run of about {needed} pairs would settle it"
    if needed > SETTLE_MOST:
        settle = f"no run of {SETTLE_MOST} pairs or fewer would settle it"
    return f"; {limit:.2f}x is within one standard error of the mean, {settle} at this scatter"


def read_reach(path):
    """tools/cost_reach.py's lines: each band to (reached, why)."""
    reach = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        fields = line.split("\t", 2)
        if len(fields) != 3 or fields[1] not in ("reached", "not reached"):
            raise Unjudged(f"{path}: '{line}' is not a band, 'reached' or 'not reached', and why, tab-separated")
        reach[fields[0]] = fields[1] == "reached", fields[2]
    if not any(reached for reached, _ in reach.values()):
        raise Unjudged(f"{path} calls no band reached, so there is nothing to judge")
    return reach


def checked(base, branch, reach, full, new):
    """every_world_pool's answer, once the pairs can be judged; raises Unjudged when they cannot."""
    check_pairs(base, branch)
    paired = sorted(band for band in new if band in base.worlds)
    if paired:
        raise Unjudged(f"{', '.join(paired)} is called new, and the base's runs hold it")
    measured = {*branch.bands(), *new}
    unmeasured = sorted(band for band, (reached, _) in reach.items() if reached and band not in measured)
    if unmeasured:
        raise Unjudged(f"the change reaches {', '.join(unmeasured)}, which the pools do not hold: measure it")
    with full_pool_refusals():
        return every_world_pool(branch, full, reach, new)


def reached_bands(branch, reach, new):
    """The measured bands to judge: one the reach does not name is judged."""
    return [band for band in sorted({*branch.bands(), *new}) if reach.get(band, (True, ""))[0]]


def ceiling_of(band, new):
    """What a band's ratio to the reference is held to."""
    return CEILINGS.get(band, BAR if band in new else CEILING)


def reference_ratios(pool, band):
    """Each run's own ratio to the reference."""
    return [pool.marginal(run, band) / pool.marginal(run, REFERENCE) for run in pool.runs]


def lacking(branch, reach, every, new):
    """How many more runs of every world settle the ceiling: up to FULL_RUNS, or to PAIRS when one of those is over."""
    taken = len(every.runs) if every else 0
    if taken < FULL_RUNS:
        return FULL_RUNS - taken
    if taken == FULL_RUNS and all(
        ratio <= ceiling_of(band, new)
        for band in reached_bands(branch, reach, new)
        for ratio in reference_ratios(every, band)
    ):
        return 0
    return max(0, PAIRS - taken)


def missing_runs(base, branch, reach, full, new):
    """How many more runs of every world the ceiling needs."""
    return lacking(branch, reach, checked(base, branch, reach, full, new), new)


def judge(base, branch, reach, full, new, limit=LIMIT):
    """One line per band and whether any is over; raises Unjudged when the pools cannot be judged."""
    every = checked(base, branch, reach, full, new)
    lacks = lacking(branch, reach, every, new)
    bands = reached_bands(branch, reach, new)
    if lacks:
        taken = len(every.runs) if every else 0
        raise Unjudged(f"the branch holds {taken} of the {taken + lacks} runs of every world that"
                       f" the ceiling of {', '.join(bands)} is judged on: tools/cost-pair.sh --resume <dir> with the"
                       " same --pairs, --rounds and --base takes the missing ones, without new pairs")
    lines = []
    over = False
    for band in sorted({*reach, *branch.bands(), *new}):
        if band not in bands:
            read = ""
            if band in branch.bands():
                read = f" (read {math.exp(statistics.fmean(pair_logs(base, branch, band))):.3f}x, not judged)"
            lines.append(f"{band}: not reached: {reach[band][1]}{read}")
            continue
        per_run = reference_ratios(every, band)
        # Of FULL_RUNS runs each is at or under the limit here (lacking), so the dearest says more than the bound.
        few = len(per_run) == FULL_RUNS
        bound = max(per_run) if few else lower_bound(per_run)
        ceiling = ceiling_of(band, new)
        tracked = (f"{REFERENCE} ratio over {len(every.runs)} runs of every world {reference_ratio(every, band):.3f}x pooled"
                   f" (runs {' '.join(f'{r:.3f}' for r in per_run)}), {'each at most' if few else 'at least'} {bound:.3f}x")
        if band in new:
            band_over = bound > ceiling
            over |= band_over
            lines.append(f"{band}: new band, {tracked} of {ceiling:.2f}x ({'over' if band_over else 'within'})")
            continue
        logs = pair_logs(base, branch, band)
        ratios = [math.exp(log) for log in logs]
        geo = math.exp(statistics.fmean(logs))
        band_over = geo > limit or bound > ceiling
        over |= band_over
        lines.append(
            f"{band}: {geo:.3f}x the base per filled row (geometric mean of {len(ratios)} pairs, of {limit:.2f}x;"
            f" pairs {' '.join(f'{r:.3f}' for r in ratios)}; sd of log {statistics.stdev(logs):.3f},"
            f" standard error {statistics.stdev(logs) / math.sqrt(len(logs)):.3f}{closeness(logs, limit)};"
            f" pooled {branch.pooled_marginal(band):.4f} over {base.pooled_marginal(band):.4f} ms per column per row);"
            f" {tracked} of the {ceiling:.3f}x ceiling ({'over' if band_over else 'within'})")
    return lines, over


def main(argv):
    args = argv[1:]
    counting = args[:1] == ["--missing"]
    args = args[counting:]
    if len(args) < 4:
        print("usage: tools/py tools/cost_pair.py [--missing] <base-pool> <branch-pool> <reach> <full-pool> [<new band>...]", file=sys.stderr)
        return 2
    new = args[4:]
    try:
        base = Pool("base", parse(args[0]))
        branch = Pool("branch", parse(args[1]))
        reach = read_reach(args[2])
        with full_pool_refusals():
            full = Pool("full-list", parse(args[3])) if Path(args[3]).exists() else None
        if counting:
            print(missing_runs(base, branch, reach, full, new))
            return 0
        lines, over = judge(base, branch, reach, full, new)
    except (Unjudged, OSError, ValueError) as e:
        print(f"[cost-pair] not judged: {e}")
        return 2
    print(f"[cost-pair] base {base.tree}, branch {branch.tree}, {len(base.runs)} pairs; each band at most {LIMIT:.2f}x")
    for line in lines:
        print(f"[cost-pair] {line}")
    print(f"[cost-pair] judged: {'over' if over else 'every band judged is within'}")
    return 1 if over else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
