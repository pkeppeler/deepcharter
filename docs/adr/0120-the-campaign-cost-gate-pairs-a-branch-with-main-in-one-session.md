---
status: accepted
---

# The campaign cost gate pairs a branch with main in one session

Issue [#1720](https://github.com/pkeppeler/deepcharter/issues/1720). Amends [ADR 0086](0086-each-campaign-band-is-held-to-one-layers-cost-per-row-and-the-whole-worlds-ratio-is-only-tracked.md): its bar on each band's ratio to `tall_layer` stops being the gate and is only tracked, except for a band that main does not have yet.

ADR 0086 held each band's marginal CPU per filled row to 1.15x `tall_layer`'s, on a pool of 3 runs. The denominator is the noisy part. In #1552's session, `tall_layer`'s marginal read 0.0445 and 0.0503 ms per column per row in two pools of one unchanged tree, a 13% swing. `origin/main` (a2d63ed) pooled layer 1 at 1.216x and passed only because ADR 0086's lower bound fell under the bar on one low run. #1552's branch was cheaper than main in absolute terms (0.0571 against 0.0578) and was judged over at 1.283x. One 4-round run in this PR's container read layer 1 at 1.154x and layer 3 at 1.202x on main. A gate that main fails about half the time cannot tell a regression from noise.

## Decision

- **The gate pairs.** `tools/cost-pair.sh` checks `origin/main` out into a worktree beside the branch and builds both before any reading. It then runs `CampaignCostTest`'s measured run once per tree per pair, through each tree's own `tools/cost-run.sh`, 6 rounds a run. The runs are interleaved A B B A A B B A ... (A is main), so a drift over the session falls on both trees alike, and each tree's runs go to its own pool file. Both trees measure the same regions: a round's centre depends only on its index.
- **The statistic.** For each band and pair, the run's marginal CPU per filled row is `(mean(window) - mean(floor)) / rows`, over that run's rounds (ADR 0086's window and floor), and the pair's ratio is the branch run's over the main run's. A band is **over when the geometric mean of its pairs' ratios is above 1.05**. `tools/cost_pair.py` judges, and it needs **8 pairs**, an even number of rounds a run and as many in every run.
- **A mean, not a median, over a run's rounds.** The rounds alternate the order the worlds start in, and a world reads differently in one order than the other: layer 2's floor read about 5.5 to 7 ms in the rounds in one order and about 4 ms in the other, in every run. The mean of an even number of rounds weighs both orders alike, and does so in both trees. A median of 6 picks the middle two, which can be from either order. On the same 10 pairs (below), the mean's pair scatter (sd of the log ratio) was 0.030 to 0.064 per band and the median's 0.044 to 0.084. A trimmed mean (dropping a run's lowest and highest round) was in between, 0.034 to 0.075, because it unbalances the orders too.
- **1.05 sits halfway** between no change and a 10% regression on the log scale. The 8 pairs make both errors small at the measured scatter (below), and they are what main's 19-in-20 pass needs across all four bands at once.
- **A new band** has no main to pair with. It is held to ADR 0086's rule on the branch's own runs: the one-sided 90% lower bound of the runs' ratios to `tall_layer` must not be over 1.15x. The branch names every window and floor and `tall_layer tall_layer_floor` to `tools/cost-pair.sh`, and the judge refuses a new band measured without them. The reference's ratio is also printed for every band when it is measured, as a tracked figure.
- **`CampaignCostTest` no longer asserts on a cost.** It still prints each band's ratio to `tall_layer`, ADR 0086's lower bound and layer 2's ratchet, as tracked figures. Its "judged" line says "tracked, not a gate", and the measured run never fails on them.

## Why

- **The denominator moves with the machine and the session.** A ratio to `tall_layer` measured in another JVM or another hour carries both worlds' noise, and the two do not cancel. A pair's two runs are minutes apart on one machine, so most of what moves `tall_layer` between pools moves both trees together. The scatter that is left is each run's own.
- **Against main, not against a reference world.** What a PR has to answer is whether it made generation dearer. A branch that leaves a band alone reads 1.00x main by construction, whatever that band's ratio to a reference layer is. A band that is dear by design (layer 2, over ADR 0086's bar) is no longer re-judged on every PR.
- **The amendment to ADR 0086 rejected ABAB pairing.** That attempt compared three pooled ratios to `tall_layer`, one per tree, so it kept the noisy denominator and paired nothing. Here each run is paired with its neighbour, and the reference is out of the statistic.
- **Rejected: recalibrating the absolute bar** from a distribution of main's pools. To pass main 19 times in 20, the bar has to sit above main's pool-to-pool spread, and the reference alone swung 13% in one day. A 10% regression then passes most of the time. The bar would also have to be measured again every time a band's cost changes on purpose.

## Consequences

- A gate run is 16 runs of about 4 minutes on the 4 vCPU container below, plus both trees' builds: about 70 minutes, against ADR 0086's 20. It is opt-in, as before, and no CI job runs it. A PR that changes worldgen cost runs it on a quiet machine (one Gradle job: no other GameTest, client or build) and puts the `[cost-pair]` lines in its body.
- A run that a foreign process disturbs is visible in its `[cost-run]` line (LOADED) and as one pair far from the others. Its effect on the geometric mean is bounded by the pair count. The first run of both sessions below was LOADED and the gate still gave the right verdict.
- The tool measures `origin/main`'s test code against the branch's. A branch that changes the pool format or the world names breaks the pairing, and the judge refuses: pools of other worlds, heights, round sizes or round counts do not pair.
- ADR 0086's ratchet, `BandCost.lowerBound` and `BandCost.Pool.judged` now only drive the printed tracked figures. Retiring them is a follow-up, not part of the gate.

## Measured

2026-11-28, a cloud Linux container with 4 vCPU, 15 GB and no other Gradle job. `tools/cost-pair.sh --pairs 10 --rounds 6`, with the default worlds (every band's window and floor, 289 columns a world and round), about 4 minutes a run. Both sessions ended on an earlier draft of the judge (medians, 6 pairs); every figure here is the committed `tools/cost_pair.py` run again on the same pools.

**Main against main.** Base `origin/main` at `8105f17`. The branch is this PR's tree at `32a1993`: the same generator, which changes only the test's log lines and the tools. 10 pairs, 20 runs, one of them LOADED.

| Band | Geometric mean of 10 pairs | sd of log ratio | Pairs |
|---|---|---|---|
| Surface | 0.979x | 0.064 | 0.931 0.947 0.951 0.984 1.042 1.026 0.985 0.862 1.008 1.076 |
| Layer 1 | 0.967x | 0.051 | 0.907 0.985 0.984 0.968 1.071 0.903 0.962 0.919 0.992 0.988 |
| Layer 2 | 1.025x | 0.030 | 0.996 1.010 0.989 1.053 1.039 1.031 1.028 0.981 1.063 1.066 |
| Layer 3 | 0.999x | 0.054 | 0.950 1.031 0.942 1.004 1.062 0.936 1.043 0.936 1.052 1.049 |

- Every band is within, on all 10 pairs.
- **Every 8-pair subset of the 10 passes (45 of 45)**, and every 6-pair subset (210 of 210). The highest band geometric mean over the 8-pair subsets is 1.035x.
- A bootstrap of 20,000 gates of 8 pairs, drawn with replacement from these pairs, fails 0.7% of them, any band counting (6 pairs: 2.1%; 4 pairs: 5.8%). That draws around the measured means, which are up to 2.5% from 1.00, so it overstates main's false fails.
- On a normal model centred on no change, with the measured sd, a band fails 8 pairs with probability 1.5% (surface), 0.5% (layer 3), 0.3% (layer 1) and under 0.01% (layer 2). That is at most 2.4% for the four together, so main passes at least 97.6% of gates.

**A seeded 10% regression.** The branch is this PR's tree at `f8a37a3` with one change, never committed: `ZoneFillFeature.place` spins for 2.8 µs of its thread's CPU per layer 1 row it fills (a layer 1 window has 192 such rows a column and its floor 16). Base `origin/main` at `8105f17`, 10 pairs, one LOADED run (the first, as above).

| Band | Geometric mean of 10 pairs | sd of log ratio | Pairs |
|---|---|---|---|
| Surface | 1.004x | 0.052 | 0.987 0.922 0.968 1.024 0.979 0.984 0.992 1.110 1.068 1.014 |
| **Layer 1** | **1.108x (over)** | 0.052 | 1.095 1.101 1.165 1.161 1.125 0.990 1.077 1.177 1.062 1.138 |
| Layer 2 | 1.002x | 0.035 | 0.960 1.038 1.018 1.005 1.000 1.037 0.987 1.054 0.977 0.947 |
| Layer 3 | 1.010x | 0.040 | 0.980 1.091 1.025 1.033 0.959 1.027 1.021 1.029 0.962 0.980 |

- The gate fails it on layer 1 alone (pooled marginal 0.0510 against main's 0.0460 ms per column per row), and the bands the seed does not touch stay within.
- **Every 8-pair subset of the 10 fails (45 of 45)**, the lowest at 1.092x, as does every 6-pair subset (210 of 210, the lowest at 1.074x).
- A bootstrap of 20,000 gates of 8 pairs fails 99.8% of them. On the normal model with the measured sd, a band truly at 1.10x fails 8 pairs with probability 99.4%.
- The seed was set from a first try at 5 µs a row, which read 1.181x over 3 pairs (1.203, 1.163, 1.178): a spinning worker costs the machine more than its own CPU time. 2.8 µs is that try scaled to 10%.

The first run of both sessions was LOADED, by a Java process outside the run at about 240% of a core, and no later run was. The build that `tools/cost-pair.sh` runs just before it is the likely source; the gate passed and failed as it should with it in.

Analysis scripts and the pools are not committed: the pools are machine data, and the numbers above are what they gave.
