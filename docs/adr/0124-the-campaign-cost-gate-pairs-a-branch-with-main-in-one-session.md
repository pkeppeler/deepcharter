---
status: accepted
---

# The campaign cost gate pairs a branch with main in one session

Issue [#1720](https://github.com/pkeppeler/deepcharter/issues/1720). Amends [ADR 0086](0086-each-campaign-band-is-held-to-one-layers-cost-per-row-and-the-whole-worlds-ratio-is-only-tracked.md): its bar on each band's ratio to `tall_layer` stops being the gate and is only tracked, except for a band that main does not have yet.

ADR 0086 held each band's marginal CPU per filled row to 1.15x `tall_layer`'s, on a pool of 3 runs. The denominator is the noisy part. In #1552's session, `tall_layer`'s marginal read 0.0445 and 0.0503 ms per column per row in two pools of one unchanged tree, a 13% swing. `origin/main` (a2d63ed) pooled layer 1 at 1.216x and passed only because ADR 0086's lower bound fell under the bar on one low run. #1552's branch was cheaper than main in absolute terms (0.0571 against 0.0578) and was judged over at 1.283x. One 4-round run in this PR's container read layer 1 at 1.154x and layer 3 at 1.202x on main. A gate that main fails about half the time cannot tell a regression from noise.

## Decision

- **The gate pairs.** `tools/cost-pair.sh` fetches `origin/main`, checks out the branch's **merge base** with it into a worktree beside the branch, and builds both before any reading. It then runs `CampaignCostTest`'s measured run once per tree per pair, through each tree's own `tools/cost-run.sh`, 6 rounds a run, over the window and floor of each band the change can reach (below) and the reference (`tall_layer` and its floor). The runs are interleaved A B B A A B B A ... (A is the base), so a drift over the session falls on both trees alike, and each tree's runs go to its own pool file. Both trees measure the same regions: a round's centre depends only on its index.
- **Against the merge base, not main's tip.** The pairs then measure the branch's own change. Main's tip would charge the branch for what landed on main since it branched, in either direction, and a branch that is behind would be judged on someone else's work. The body line names the base it was measured against.
- **The statistic.** For each band and pair, the run's marginal CPU per filled row is `(mean(window) - mean(floor)) / rows`, over that run's rounds (ADR 0086's window and floor), and the pair's ratio is the branch run's over the base run's. `tools/cost_pair.py` judges, and it needs **10 pairs** (an even number), an even number of rounds a run and as many in every run. A band is **over when either holds**:
  - the geometric mean of its pairs' ratios is above **1.05x**;
  - the one-sided 90% lower bound of the branch runs' own ratios to `tall_layer` is above its **ceiling**: 1.40x, and layer 2's ADR 0086 ratchet ceiling (1.837x, since [#2775](#the-surface-pass-leaves-out-the-deep-layers) 1.393x) for layer 2. Only runs that started every world count for it (below).
- **A mean, not a median, over a run's rounds.** The rounds alternate the order the worlds start in, and a world reads differently in one order than the other: layer 2's floor read about 5.5 to 7 ms in the rounds in one order and about 4 ms in the other, in every run. The mean of an even number of rounds weighs both orders alike, and does so in both trees. A median of 6 picks the middle two, which can be from either order. On the same 10 pairs (below), the mean's pair scatter (sd of the log ratio) was 0.030 to 0.064 per band and the median's 0.044 to 0.084. A trimmed mean (dropping a run's lowest and highest round) was in between, 0.034 to 0.075, because it unbalances the orders too.
- **1.05 sits halfway** between no change and a 10% regression on the log scale. 10 pairs is the smallest even count at which main passed at least 19 gates in 20, over the four bands at once, in each of the two main-against-main sessions below. The first session alone allowed 8; the second, whose layer 1 scattered almost twice as much, did not.
- **The ceiling stops creep.** 1.05x a PR lets cost grow by up to 5% per PR with no PR ever failing. The ceiling is an absolute bound on the same statistic ADR 0086 used, loose enough that the reference's swing between sessions does not reach it. Main reads layer 1 at about 1.15x to 1.22x and layer 3 at about 1.2x; 1.40x is about 15% over the dearest unratcheted band. Layer 2, already over 1.40x, keeps the ratchet ceiling it had. A band that creeps up to its ceiling fails there, whatever its pairs say.
- **The ceiling is judged on runs of every world** ([#2516](https://github.com/pkeppeler/deepcharter/issues/2516)). A band's ratio to `tall_layer` depends on which worlds the run started ([figures](#the-ceiling-and-the-world-list)), and the ceilings were set on runs of all of them. Pairs of a short list (#2451, below) are therefore followed by **full-list runs** of the branch alone, over every band's window and floor and the reference, in a worktree of its sha, about 10 minutes each. `tools/cost_pair.py` reads from the pools which worlds each run started, and judges the ceiling on the runs that started exactly the full list: these, or the pairs' own when every band is reached. While runs are missing it judges nothing, so no line says "within". The paired rule keeps the short list, its 1.05x and its 10 pairs.
- **Three full-list runs when each is under the ceiling, else ten.** When every one of 3 runs reads at or under its ceiling in every reached band, the ceiling is within. Otherwise 7 more are taken and the lower bound is judged over the 10, the first 3 among them; 4 to 9 runs give no verdict. The bound over 3 alone would loosen the ceiling, since its t is 1.886 on 2 degrees of freedom: runs of 1.42x, 1.43x and 1.58x, all over 1.40x, read "within" by it. How often a band is called over (40,000 simulated gates a line, normal logs):

  | sd of a run's log ratio | True cost over the ceiling | Bound over 10 runs (as before) | Bound over 3 runs | 3 all under, else 10 (the rule) | Takes the 10 |
  |---|---|---|---|---|---|
  | 3% | -5% | 0.0% | 0.0% | 0.0% | 13% |
  | 3% | +2% | 76.9% | 35.1% | 76.4% | 98% |
  | 3% | +5% | 100.0% | 80.4% | 100.0% | 100% |
  | 5% | -10% | 0.0% | 0.0% | 0.0% | 5% |
  | 5% | -5% | 0.0% | 0.2% | 0.0% | 39% |
  | 5% | 0% | 10.9% | 9.8% | 10.7% | 87% |
  | 5% | +2% | 48.9% | 23.4% | 48.5% | 96% |
  | 5% | +5% | 95.7% | 51.3% | 95.4% | 100% |
  | 5% | +10% | 100.0% | 88.3% | 100.0% | 100% |
  | 8% | -5% | 0.1% | 1.4% | 0.1% | 60% |
  | 8% | +5% | 74.0% | 32.1% | 73.5% | 98% |

  So the rule finds a dear band as often as 10 runs did, to within half a point, and pays the extra 70 minutes only near or over a ceiling.
- **A new band** has no base to pair with. It is held to ADR 0086's 1.15x, not the ceiling, unless `cost_pair.CEILINGS` names it, on the same full-list runs and by the same rule: each of 3 at or under it, else the lower bound over 10.
- **Both trees of a pair run the same worlds in the same order** ([#2687](https://github.com/pkeppeler/deepcharter/issues/2687)). The even rounds run the list backwards, and a world's CPU holds leftovers of the one before it. A new band's window used to run in the branch's half of each pair alone, so in those rounds its neighbour followed another world in the branch than in the base. On #2574 layer 3 read 1.196x over all rounds and 1.016x in the list-order ones, and layer 4 0.895x and 1.146x. The mean over a run's rounds weighs both orders alike in both trees only when both run the same worlds. Now:
  - A pair runs only the worlds that both commits' `CampaignCostTest` names, and the judge refuses pairs whose two runs started different worlds or in another order.
  - A new band is in no pair. It is judged on the full-list runs by the rule above, three or else ten; it used to get ten only because the branch's pairs were such runs themselves. That adds about half an hour to the cost pair of a PR that adds a band, or 100 minutes when it takes the ten, and nothing to any other.
  - So a new band dearer than 1.15x needs a `CEILINGS` entry, which a reviewer sees: its measured ratio plus 15%, with the open issue that tracks the cost.
  - A world the branch no longer names is refused before any build, as is a new band on a tree with uncommitted changes, since the full-list runs measure the commit.
  - `--resume` refuses a run whose kept pairs ran unlike worlds. The lines of its `branch.tsv` that `<dir>/pairs` covers can serve as the `full.tsv` of a new run of the same branch sha.
- **A disturbed pair is measured again.** When `cost-run.sh` marks either run of a pair LOADED (a foreign process over `DEEPCHARTER_COST_MAX_LOAD` cores), both runs' readings are cut from the pools and the pair runs again, up to twice more; a pair LOADED three times stops the session (exit 3). A base run whose own test fails but wrote its readings is kept: a base older than this ADR asserts its absolute bar once its pool is full. A branch run that fails stops the session.
- **Only the bands a change can reach are measured and judged** ([#2451](https://github.com/pkeppeler/deepcharter/issues/2451)). Every band called "over" by chance is a false fail, and the pairs scatter about twice as much as when the 10 pairs and 1.05x were set: two PRs in two days were over in a band that their change could not touch. `tools/cost_reach.py` works the reach out from both commits' data files, from each window's world down.
  - Too narrow is the one dangerous mistake, so every doubt reaches every band; the tool's header has the rules. What narrows the reach is the band source: a window holds only its rows' biomes, and a chunk decorates with the features of the biomes in it alone. Carvers are the exception: vanilla carves every chunk of every world from the biome at y 0. The noise settings, with their density functions, noises and material rules, are one for the whole world, so they reach every band. A biome that differs only in keys no generating chunk reads (#2442, below) reaches nothing, so a colour beside another layer's ore leaves the reach at the ore's band.
  - The proof is not the tool's own word. `CostReachTest` walks the running game's objects for each window (its generator, the biomes its resolver gives, the structure sets) and fails when a file behind one of them is not in the tool's reach for that band (`src/gametest/resources/cost-reach.tsv`, which a unit test holds equal to the tool). What Java looks up by name is in no object: a unit test holds generation code to the registries it names today.
  - The reference and its floor are always measured, and a band's window and floor go together. The judge prints an unreached band as `not reached` with why, and refuses to judge when a reached band was not measured.
- **The judge says how sure it is** (#2451). Each band's line has the scatter of its pairs and the standard error of their mean. When 1.05x lies within one standard error of the mean, it says so and how many pairs a new run would need to settle it at that scatter. The rule for over and within is the same: it is advice on whether to run more pairs, never a pass.
- **A resumed run pools pairs from more than one session** (#2180). `tools/cost-pair.sh --resume` keeps the whole pairs a lost container left and measures the rest, from the same base and branch shas, N, R and worlds. The paired rule still holds: each pair's two runs are minutes apart on one machine, so each pair's ratio cancels the machine and the hour as before. A resume whose every pair is kept builds and runs nothing: it judges the recorded commits' pools by the rules of the tool that resumes it, from any checkout of the clone, so a run from before #2451 can be judged on the bands its change reaches. When only its full-list runs are missing, it takes those and no pair, and it counts full-list runs of the branch sha from an earlier session (`<dir>/full.tsv`). A pool does not record the machine's load, so only runs that `cost-run.sh` called quiet may be put there. What mixes sessions is the pooled `tall_layer` ratio behind the ceiling, which already moves about 13% between sessions and gates only through a loose bar set above that swing.
- **The merge gate asks for the verdict.** A PR that changes a worldgen path (`tools/cost-paths.txt`, the one list) needs a body line `Cost pair (<sha>): every band within, N pairs against <base>, judged <band> ...`, which the tool prints on a clean tree. The merge gate (`check_cost_pair`) refuses the PR without it, or when `<sha>` is not an ancestor of the head, or when a worldgen path changed after `<sha>`. A cost the PR means to add (a new hall, a denser feature) is `Cost pair (<sha>): over, judged <band> ..., accepted: <why>`, with a reason the reviewer judges; the ceiling is not waived by it. The gate works out the reach of the measured commit again, by the same code, and refuses a line whose bands do not cover it. A line with no bands is from before #2451, when every band was judged: it passes only when the measured commit has no `tools/cost_reach.py`, since a later tool always prints them. Like the gate sweep's line, it is a prompt to measure, not proof the run happened.
- **A comment-only change owes no pair** (#2219, [ADR 0247](0247-a-comment-only-worldgen-change-owes-no-cost-pair.md)), for a whole PR and for commits after the measured sha.
- **A biome key no generating chunk reads owes no pair** ([#2442](https://github.com/pkeppeler/deepcharter/issues/2442)), the same way. `tools/cost_inert.py` lists those keys, each with what reads it in 26.3, and compares the parsed JSON. A biome added, removed or renamed, any other key and unreadable JSON still owe it.
- **The colony's pieces owe no pair** (#2248). `structure/colony/` is placed by the colony's own code and never by a generating chunk, so the pair reads 1.00x whatever it holds. `tools/cost-paths.txt` exempts that folder alone, and `test_cost_paths.py` fails when worldgen data, a cost path's Java or an exempt callee can reach a file in it.
- **`CampaignCostTest` no longer asserts on a cost.** A JVM of one tree can only judge that tree's own pool, and the only statistic it has there is the ratio to `tall_layer` this ADR moves out of the gate. The verdict needs both trees' pools, so it lives in `tools/cost_pair.py`. The test still prints each band's ratio to `tall_layer`, ADR 0086's lower bound and layer 2's ratchet, as tracked figures.

## Why

- **The denominator moves with the machine and the session.** A ratio to `tall_layer` measured in another JVM or another hour carries both worlds' noise, and the two do not cancel. A pair's two runs are minutes apart on one machine, so most of what moves `tall_layer` between pools moves both trees together. The scatter that is left is each run's own.
- **Against the base, not against a reference world.** What a PR has to answer is whether it made generation dearer. A branch that leaves a band alone reads 1.00x the base by construction, whatever that band's ratio to a reference layer is. The ceiling is loose for that reason: it is there for drift over many PRs, not as a PR's test.
- **The amendment to ADR 0086 rejected ABAB pairing.** That attempt compared three pooled ratios to `tall_layer`, one per tree, so it kept the noisy denominator and paired nothing. Here each run is paired with its neighbour, and the reference is out of the paired statistic.
- **Rejected: recalibrating the absolute bar** from a distribution of main's pools. To pass main 19 times in 20, the bar has to sit above main's pool-to-pool spread, and the reference alone swung 13% in one day. A 10% regression then passes most of the time. The bar would also have to be measured again every time a band's cost changes on purpose.

## Consequences

- A gate run is 20 runs of about 6 minutes on the 4 vCPU container below (the reference is in every run, and each run first waits for the load to fall), plus both trees' builds: about two hours, against ADR 0086's 20 minutes, and more when a pair is LOADED and runs again. A change that reaches fewer bands takes less: each band left out is 2 worlds of the 12 in every pair, against about half an hour for 3 full-list runs, or 100 minutes for 10. That is the price of a verdict main passes 19 times in 20 at the scatter measured. It is opt-in and no CI job runs it; the merge gate only reads its line.
- The body line's sha must be the head's ancestor with no worldgen change after it, so a worldgen PR measures last, after review fixes to its worldgen code.
- The tool measures the base's test code against the branch's. A branch that changes the pool format or the world names breaks the pairing, and the judge refuses: pools of other worlds, heights, round sizes or round counts do not pair, and a band the branch no longer measures is refused, not passed.
- ADR 0086's ratchet, `BandCost.lowerBound` and `BandCost.Pool.judged` now only drive the printed tracked figures; the ceiling's arithmetic is `cost_pair.lower_bound`. Retiring the Java copy is a follow-up, not part of the gate.

## Measured

2026-11-28 and 29, a cloud Linux container with 4 vCPU, 15 GB and no other Gradle job, 289 columns a world and round, 6 rounds a run.

- **Sessions 1 and 3** (main against main, then the seeded regression) ran `tools/cost-pair.sh --pairs 10 --rounds 6` against `origin/main`'s tip, over every band's window and floor, without the reference, about 4 minutes a run. The merge base, the ceiling and the LOADED re-run came after review. They ended on an earlier draft of the judge (medians, 6 pairs); every paired figure here is the committed statistic on the same pools.
- **Session 2** (main against main, about four hours later, on a fresh container and a newer main) ran the tool as committed at its head, at its defaults then (8 pairs, the reference in every run).

**Session 1: main against main.** Base `origin/main` at `8105f17`. The branch is this PR's tree at `32a1993`: the same generator, which changes only the test's log lines and the tools. 10 pairs, one LOADED run.

| Band | Geometric mean of 10 pairs | sd of log ratio | Pairs |
|---|---|---|---|
| Surface | 0.979x | 0.064 | 0.931 0.947 0.951 0.984 1.042 1.026 0.985 0.862 1.008 1.076 |
| Layer 1 | 0.967x | 0.051 | 0.907 0.985 0.984 0.968 1.071 0.903 0.962 0.919 0.992 0.988 |
| Layer 2 | 1.025x | 0.030 | 0.996 1.010 0.989 1.053 1.039 1.031 1.028 0.981 1.063 1.066 |
| Layer 3 | 0.999x | 0.054 | 0.950 1.031 0.942 1.004 1.062 0.936 1.043 0.936 1.052 1.049 |

Every band is within, so the session is one passing 10-pair gate. Every 8-pair subset of the 10 passes as well (45 of 45; the highest band geometric mean 1.035x).

**Session 2: main against main, another hour.** Base the merge base `3310c5f` (`origin/main`, after #1552); branch this PR at `5f44933`, the same generator. 8 pairs; pair 1 had a LOADED run and was cut and measured again.

| Band | Geometric mean of 8 pairs | sd of log ratio | Pairs | `tall_layer` ratio, lower bound, ceiling |
|---|---|---|---|---|
| Surface | 1.014x | 0.057 | 0.969 1.065 0.920 1.033 1.103 0.983 1.032 1.016 | 0.672x, 0.662x, 1.40x |
| Layer 1 | 0.995x | 0.095 | 1.157 1.106 0.950 1.030 0.970 0.993 0.870 0.918 | 1.270x, 1.236x, 1.40x |
| Layer 2 | 1.004x | 0.055 | 1.051 0.997 0.927 1.108 0.965 1.006 0.972 1.021 | 1.542x, 1.511x, 1.837x |
| Layer 3 | 0.983x | 0.061 | 1.007 1.087 0.965 1.024 0.985 0.893 0.921 0.996 | 1.162x, 1.150x, 1.40x |

Every band is within, on both rules: one passing gate. Layer 1 scattered almost twice as much as in session 1, and its pairs fell across the session (1.157 first, 0.870 and 0.918 last), a drift A B B A spreads but does not remove.

**The false-fail rate.** A bootstrap of 20,000 gates, drawn with replacement from a session's pairs, a gate failing when any of the four bands is over 1.05x:

| Pairs a gate | Session 1 (10 pairs) | Session 2 (8 pairs) | Both (18 pairs) | Both, each band's pairs centred on 1.00 |
|---|---|---|---|---|
| 8 | 0.7% | 7.9% | 2.0% | 3.8% |
| 10 | 0.3% | 5.0% | 0.9% | 2.1% |
| 12 | 0.1% | 3.0% | 0.4% | 1.2% |

- At 10 pairs, main fails 0.9% of gates on the two sessions' pairs together, and 5.0% on session 2's alone, the worse of the two hours. That is the rate of two sessions of 18 pairs in all, on one kind of machine, for the four bands at once; a noisier machine or hour fails more.
- The centred column takes out each band's measured offset from 1.00 (up to 2.5%), which may be noise or a real difference between the trees' JVMs.
- 8 pairs, which session 1 alone allowed, fails 7.9% of gates at session 2's scatter, more than one in 20. 12 pairs would cost another 25 minutes for about half the false fails.

**Session 3: a seeded 10% regression.** The branch is this PR's tree at `f8a37a3` with one change, never committed: `ZoneFillFeature.place` spins for 2.8 µs of its thread's CPU per layer 1 row it fills (a layer 1 window has 192 such rows a column and its floor 16). Base `origin/main` at `8105f17`, 10 pairs, one LOADED run (the first).

| Band | Geometric mean of 10 pairs | sd of log ratio | Pairs |
|---|---|---|---|
| Surface | 1.004x | 0.052 | 0.987 0.922 0.968 1.024 0.979 0.984 0.992 1.110 1.068 1.014 |
| **Layer 1** | **1.108x (over)** | 0.052 | 1.095 1.101 1.165 1.161 1.125 0.990 1.077 1.177 1.062 1.138 |
| Layer 2 | 1.002x | 0.035 | 0.960 1.038 1.018 1.005 1.000 1.037 0.987 1.054 0.977 0.947 |
| Layer 3 | 1.010x | 0.040 | 0.980 1.091 1.025 1.033 0.959 1.027 1.021 1.029 0.962 0.980 |

- The 10-pair gate fails it on layer 1 alone (pooled marginal 0.0510 against main's 0.0460 ms per column per row), and the bands the seed does not touch stay within.
- A bootstrap of 20,000 gates of 10 pairs fails 99.9% of them; every 8-pair subset of the 10 fails too (45 of 45, the lowest at 1.092x).
- On a normal model, a band truly at 1.10x fails 10 pairs with probability 99.8% at this session's scatter (sd 0.052), and 94% at session 2's layer 1 scatter (0.095), the worst measured.
- The seed was set from a first try at 5 µs a row, which read 1.181x over 3 pairs (1.203, 1.163, 1.178): a spinning worker costs the machine more than its own CPU time. 2.8 µs is that try scaled to 10%.

**LOADED runs.** The first run of all three sessions was LOADED, by a Java process outside the run at about 240% of a core, and no later run was; the build `tools/cost-pair.sh` runs just before it is the likely source. Sessions 1 and 3 kept that run and still gave the right verdicts; session 2's tool cut the pair and measured it again.

### The ceiling and the world list

2026-12-25, layer 1, the same kind of container ([#2516](https://github.com/pkeppeler/deepcharter/issues/2516)). The two mains differ in nothing that layer 1's generation runs.

| Run | Worlds started | Tree | Layer 1, ms per column per row | `tall_layer` | Ratio | Lower bound |
|---|---|---|---|---|---|---|
| Morning, pairs | 12 | main `9705e3534` | 0.0799 | 0.0821 | 0.974x | 0.961x |
| | 12 | #2418's branch, `d6099653e` | 0.0815 | 0.0844 | 0.965x | 0.953x |
| Evening, 20 pairs | 4 | main `054b1a12f` | 0.1085 | 0.0703 | 1.543x | 1.524x |
| | 4 | the branch, `9fcc1d45d` | 0.1052 | 0.0683 | 1.540x | 1.521x |
| Night, 3 runs | 12 | the branch, `9fcc1d45d` | 0.0716 | 0.0717 | 0.998x | 0.956x |
| Night, 1 run | 12 | main `054b1a12f` | 0.0630 | 0.0664 | 0.949x | |

With the short list plain main is over its own ceiling. The paired rule is not touched by this: both trees of a pair start the same worlds, and the branch read 0.969x its base (standard error 0.016). It does measure the band where it costs about 45% more than in a full run, so a cost of a fixed size is a smaller share of it there.

The same commit reads 1.540x with 4 worlds and 0.998x with 12, and nearly all of the gap is layer 1 itself. `tall_layer` beside few campaign worlds makes the band dear (two quiet runs of each list on main's generator, one container):

| Worlds started | Layer 1, ms per column per row |
|---|---|
| Layer 1 alone | 0.086, 0.078 |
| Layer 1 and `tall_layer` | 0.109, 0.101 |
| All five bands, no `tall_layer` | 0.071, 0.069 |

More warm-up would not help: beside `tall_layer`, layer 1 is cheapest in the first round and dearer after it. That the JVM compiles the shared generator code for the world that runs most of it is a guess; no profile was taken. Short pairs still [keep it](#short-pairs-without-tall_layer).

### Short pairs without `tall_layer`

[#2522](https://github.com/pkeppeler/deepcharter/issues/2522). The rule, written before the first reading:

- One unchanged tree, built twice, against itself. The lists are a band's window and floor, with `tall_layer` and its floor or without, for layer 1 and layer 3. Each pair runs both lists of both bands, the trees in A B B A order and the order of the lists alternating.
- For each band, `s_with` and `s_without` are the sd of the pairs' log ratios. `R` is the pooled `s_without` over the pooled `s_with`, pooled as the root of the mean of the two bands' variances. Its bounds are one-sided 90%, by the F distribution with `2 (pairs - 1)` degrees of freedom a list.
- The pairs leave out `tall_layer` only when `R` is at most 1.00, its upper bound is at most 1.25, and neither band's own `s_without / s_with` is over 1.25.
- It is looked at after 12 pairs. When the pairs leave out `tall_layer` by then, or `R`'s lower bound is over 1.00 (worse), that is the answer. Else it goes to 20 pairs, and a list that does not pass then stays as it is ("cannot be told").
- 1.25 is about what 20 pairs can exclude at an `R` of 1.00.

**The answer: the pairs keep `tall_layer`.** After 20 pairs `R` is 1.15, over 1.00, with bounds of 0.93 to 1.42. That is "cannot be told". Leaving it out would save about 50 minutes over 10 pairs.

2026-12-26, main `517660c78`, one 4 vCPU container, one session, 80 pairs of runs, none LOADED. The intervals are two-sided 90% (chi-square), so they assume normal logs.

After 20 pairs:

| Band | List | Geometric mean | sd of log ratio, 90% interval | ms per column per row | sd of a pair's difference, ms per column per row | A run |
|---|---|---|---|---|---|---|
| Layer 1 | with | 1.015x | 0.060, 0.048 to 0.083 | 0.099 | 0.0059 | 261 s |
| | without | 0.987x | 0.075, 0.059 to 0.102 | 0.079 | 0.0059 | 106 s |
| Layer 3 | with | 0.990x | 0.081, 0.064 to 0.111 | 0.071 | 0.0059 | 262 s |
| | without | 1.025x | 0.089, 0.070 to 0.121 | 0.057 | 0.0052 | 103 s |

| | Layer 1 alone | Layer 3 alone | Pooled `R`, one-sided 90% bounds |
|---|---|---|---|
| 12 pairs | 1.43 | 1.06 | 1.18, 0.89 to 1.56 |
| 20 pairs | 1.24 | 1.10 | 1.15, 0.93 to 1.42 |

- **The ratio and the milliseconds say different things.** Without the reference a band reads about 0.8x as dear, and its pairs scatter no more in milliseconds. So a cost of a fixed size stands out about as well or better, while the sd of the log ratio, which sets how often an unchanged band fails 1.05x, is higher. On a normal model at 10 pairs, a band that costs the same is called over 0.5% of the time with the reference and 2.0% without in layer 1, and 2.8% against 4.2% in layer 3. The rule was written on the sd of the log ratio before this was seen, and it stands.
- Measure again only if a run changes, such as to more rounds.

Analysis scripts and the pools are not committed: the pools are machine data, and the numbers above are what they gave.

## Layer 5 is held to its own figure

[#2563](https://github.com/pkeppeler/deepcharter/issues/2563), 2026-12-27.

- **The decision.** Layer 5, a new band, reads 2.356x `tall_layer` (3 runs of every world at `d4669c19d`: 2.317x, 2.308x and 2.447x; 10 pairs at `6dbf9ddb6` read 2.400x), over a new band's 1.15x. It is held to that figure plus 15%, 2.709x, as ADR 0086 holds layer 2, and the figure is only ever lowered. This covers layer 5's own cost only: every other band keeps its 1.05x and its ceiling.
- **Why it is dear.** The layer is mostly open and lit. Built up part by part in single runs (each about 10% either way), of 2.65x: the shape of the caverns 0.62x, the ore and hazard fill 0.66x, the lining 0.49x, and the rest the geodes, spires, threads and their light.
- **What went in.** One map of the open cells for the lining, writes straight into the section (`ChunkWrites`), and one comparison to tell a spire's crystal. A 10-pair run before them read 2.674x.
- **What it cost layer 4, and no longer does.** Layer 4's lining took the same map and writes, and its flood the same writes, and a 10-pair run at `d4669c19d` read layer 4 at 1.073x main, of 1.05x. It holds a quarter of layer 5's seals, so to read the cells round each one is quicker there: the number of seals a row now decides (`OpenCells`). The flood looked its section up again for every block of water. With both put right, 8 runs of each tree in turn read layer 4 at 1.002x main (standard error 0.014), and the tree before at 1.101x (0.017).
- **What gained nothing we could measure, and stays out.** Slicing the 2D noises, remembering per state whether it is growth, testing a geode against the geodes that overlap it only, and skipping seals deep in closed sections.
- **The light stays as it is.** Its cost follows the open space that is lit, not the number of crystals:
  - lighting one crystal in 2, 3 or 4 read 2.10x to 2.63x against 2.48x and 2.56x for all of them, and left 27% to 35% of the Geode Fields' cells darker;
  - buried crystal kept dark read 2.43x and 2.60x: it looks the same and gains nothing;
  - no crystal light at all read 1.64x, and is not the layer the user chose.
- **Where this leads.** A chunk is made at its whole height, so each band adds its share to every new chunk whichever layer the player is in: net of their floors, about 11 ms of CPU a column for the surface, 12, 15, 14 and 17 for layers 1 to 4, and 40 for layer 5. Three runs in turn read a whole column at 185 ms with layer 5 and 158 without. The known way out is to fill a band only when a player comes near it ([#233](https://github.com/pkeppeler/deepcharter/issues/233)), to be weighed before layer 6. Nothing about it is decided here.

## Layer 6 is held to its own figure

[#2717](https://github.com/pkeppeler/deepcharter/issues/2717), 2026-12-29.

- **The decision.** Layer 6, a new band, reads 1.993x `tall_layer` (3 runs of every world at `c8b22d499`: 1.883x, 2.066x and 2.033x), over a new band's 1.15x. It is held to that figure plus 15%, 2.292x, on layer 5's terms, and the figure is only ever lowered.
- **What it costs.** Built up feature by feature, 3 runs of 6 rounds each with the reference in every run, of 1.87x: the shape and its rock 0.92x, the ore and hazard fill 0.45x, the lining 0.24x, the zones' own features (rivers, blisters, the hall) 0.15x, the crate caves 0.11x. The last two are near the scatter between runs, about 0.1x.
- **What might save something.** A CPU profile puts about a third of the layer's work in the surface pass. It asks the strata rule again for each solid block, to write the rock that the noise fill already put there (ADR 0108). Layer 6's contacts are never moved by noise, so there the fill's guess is exact. Done since: [below](#the-surface-pass-leaves-out-the-deep-layers).
- **The old bands.** The 10 pairs against `fc0f5ff0a` read the six bands above at 1.005x to 1.048x, each within its 1.05x. No cause was found:
  - The bands move together: the mean of the six in each pair runs from 0.96x to 1.14x, with 1.14x in the first pair. So they are closer to one reading than to six, 1.033x with a standard error of 0.017, or 1.022x without the first pair.
  - Profiles of layers 2 and 5 on both trees, 2 runs each, give each part of the work (surface pass, noise fill, ore fill, light, lining) the same share on both to about one point in a hundred. Median CPU a column was 22.1 and 20.2 ms on main against 22.1 and 20.2 for layer 2, and 33.7 and 33.2 against 31.3 and 33.3 for layer 5.
  - A cost that all bands share, of a percent or two, is not ruled out.

## The surface pass leaves out the deep layers

[#2775](https://github.com/pkeppeler/deepcharter/issues/2775), 2026-12-30. The strata of layers 3 to 6 never move, so the noise fill lays their final rock, and the surface pass no longer walks those rows, nor layer 2's, which never had a rule ([ADR 0108](0108-the-campaigns-noise-fill-writes-layer-1s-strata-rock-in-advance.md), [ADR 0239](0239-the-campaigns-material-rule-is-spans-of-rows-and-the-surface-pass-ends-at-the-last-one.md)).

- **What it gained.** 10 pairs of `3d421927a` against `b5ba9b624`, one 4 vCPU container. The third and fourth columns are CPU a column, net of the floor. The last is the pooled ratio to `tall_layer` in this session:

  | Band | Against main (standard error of the log) | Main, ms | Branch, ms | `tall_layer` ratio, main and branch |
  |---|---|---|---|---|
  | Surface | 0.999x (0.032) | 10.9 | 10.9 | 0.441x, 0.434x |
  | Layer 1 | 1.012x (0.028) | 11.8 | 11.9 | 0.999x, 0.993x |
  | Layer 2 | 0.758x (0.029) | 14.9 | 11.3 | 0.923x, 0.688x |
  | Layer 3 | 0.842x (0.020) | 12.1 | 10.2 | 0.751x, 0.621x |
  | Layer 4 | 0.786x (0.023) | 15.0 | 11.8 | 0.932x, 0.722x |
  | Layer 5 | 0.815x (0.024) | 31.0 | 25.2 | 1.924x, 1.540x |
  | Layer 6 | 0.705x (0.017) | 30.6 | 21.6 | 1.900x, 1.317x |

- **A whole column** (`campaign_full`) reads 156 ms of CPU, from 174: 0.89x. 3 runs of 4 rounds a tree in turn, run means 180, 174 and 170 on main and 157, 157 and 153 on the branch. The bands' own savings add up to 24 ms, 5 more than this. Why is not known.
- **Not walking the rows is most of it.** The CPU time of the surface pass alone, taken chunk by chunk in one run with the three ways in turn, is 24.4 ms a whole column before, 20.2 when the rule is not asked and 11.5 when the rows are not walked either. In layer 6 it is 4.9, 2.9 and 0.5 ms. The pairs read a larger gain in layer 6, 9 ms. That run mixed the three ways in one JVM and the pairs do not, which may be why; it was not looked into.
- **The ceilings go down by the pairs' ratios, not to this session's readings.** Main's layer 5 reads 1.924x here and 2.356x in the session that set its figure, so a ceiling of 1.540x plus 15% could fail an unchanged tree in a session like that one. The pairs' ratio does not depend on the session. So each figure is the old one times its ratio, and the ceiling is that plus 15%:

  | Band | Figure | Ceiling |
  |---|---|---|
  | Layer 2 | 1.597x to 1.211x | 1.837x to 1.393x |
  | Layer 5 | 2.356x to 1.920x | 2.709x to 2.208x |
  | Layer 6 | 1.993x to 1.405x | 2.292x to 1.616x |

- **Layer 7** gets this for nothing if its strata have an `amplitude` and a `surface_depth_multiplier` of 0. With a moving contact it pays for the pass as layer 1 does.
