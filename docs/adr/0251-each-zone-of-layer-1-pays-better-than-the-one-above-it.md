---
status: accepted
---

# Each zone of layer 1 pays better than the one above it

Issue [#2418](https://github.com/pkeppeler/deepcharter/issues/2418). Builds on [ADR 0230](0230-the-balance-is-judged-by-six-questions-and-three-of-them-can-fail-a-build.md) and amends [ADR 0015](0015-zones-are-filled-block-by-block-from-the-originals-rows.md).

## Context

With #2267's parts a minute of digging paid $258 in Topsoil Claims, $177 in Stone Benches and $117 in the Deep Claim, so a player who follows the money stayed at the top. The user agreed (2026-12-24) that deeper should pay better, with #2267's prices as they are.

The rock was equally rich in all three zones. The top won by its open caves: a pilot passes about 5.4 ores a row on its walls and 0.5 below. On the first five starts surveyed the Deep Claim paid $119 less than the top: about $49 was danger, $38 the longer way and $32 scarcer ore on walls.

## Decision

- **Gold and silver lie deeper.** The top zone's rock gives up most of its gold and some silver, the two below get more, and iron and bronze make room, so about 5% of the rock stays ore.
- **This adds gold and does not only move it.** What the top gives up is too little to outweigh its caves.
- **The Deep Claim's gold is on its cave walls.** Its rock holds less gold than layer 2's, and rock alone then stops near $230 a minute. It has seven more seam tries a chunk (`deep_claim_cave_ores`), most of them gold. Seven is the fewest that a player feels after 40 minutes; with eight, heat shield 2 falls under the user's 5%.
- **No seam of layer 1 holds Platinium.** One could fill a hold with $6,000, and a Mole's main parts cost about $8,050. Traces stay in the rock.
- **The model holds the order,** from the top zone to layer 2's first, for the pod a player has by then and for the best main parts (`Questions.steps`). A pod on its way down has to find at least 3% more; the smallest step was measured at 4.95%. The survey holds that the top zone's caves show silver early.
- **The model reads 25 starts and not 5.** `balance/cave-ore.txt` holds the five patches that every run walks again and the sum of 20 more, which only `tools/balance.sh --survey` walks. On five starts alone the order hung on cave luck: it held on three of five such sets.

## Considered options

- **Much more gold in the Deep Claim's rock.** Rejected: 1.2% there against 0.3% in layer 2 reads as if the layer below were poorer. Its silver does read that way, 3% against 1.66%: that is the price of the cap on gold.
- **A much poorer top zone.** Rejected: at about $195 a minute the first haul would no longer pay for the scanner, the lights and the first bay.
- **Fewer caves at the top.** Rejected: that is terrain, and those caves are the zone's character.

## Consequences

- It needs a new world. An old one keeps its ore in the chunks it has.
- For a stock Mole the top zone still pays best.
- With the best main parts a minute now pays $225, $245 and $255, then $434 in layer 2's first zone. For the pod after 40 minutes Stone Benches pays $194 and the Deep Claim $203.
- **The order is the typical pilot's,** who takes one ore in two. For one who takes one in four the top still pays best: $239, $217, $228. The top was worth $292 to them before.
- The check guards the average, not every place: a stretch with few caves pays less.
- More first hauls hold no silver or gold: about 30 in 100, against 10 before.
- Emptying a whole Deep Claim cave is worth more than before (about $24,200 on the first five starts, against $11,800), over a dozen dives or more.
