---
status: accepted
---

# Each zone of layer 1 pays better than the one above it

Issue [#2418](https://github.com/pkeppeler/deepcharter/issues/2418). Builds on [ADR 0230](0230-the-balance-is-judged-by-six-questions-and-three-of-them-can-fail-a-build.md) and amends [ADR 0015](0015-zones-are-filled-block-by-block-from-the-originals-rows.md).

## Context

With #2267's parts a minute of digging paid $248 in Topsoil Claims, $176 in Stone Benches and $112 in the Deep Claim, so a player who follows the money stayed at the top. The user agreed (2026-12-24) that deeper should pay better, with #2267's prices as they are.

The rock was equally rich in all three zones. The top won by its open caves: a pilot passes about 5.4 ores a row on its walls and 0.5 below. Of the Deep Claim's gap about $49 was danger, $38 the longer way and $32 scarcer ore on walls.

## Decision

- **Gold and silver lie deeper.** The top zone's rock gives up most of its gold and some silver, the two below get more, and iron and bronze make room, so about 5% of the rock stays ore.
- **This adds gold and does not only move it.** What the top gives up is too little to outweigh its caves.
- **The Deep Claim's gold is on its cave walls.** Its rock holds less gold than layer 2's, and rock alone then stops near $230 a minute. It has six more seam tries a chunk (`deep_claim_cave_ores`), most of them gold.
- **No seam of layer 1 holds Platinium.** One could fill a hold with $6,000, and a Mole's main parts cost about $8,050. Traces stay in the rock.
- **The model holds the order,** from the top zone to layer 2's first, for the pod a player has by then and for the best main parts (`Questions.steps`). The survey holds that no cave pays for a Mole's main parts in one hold, and that the top zone's caves show silver early.

## Considered options

- **Much more gold in the Deep Claim's rock.** Rejected: 1.2% there against 0.3% in layer 2 reads as if the layer below were poorer.
- **A much poorer top zone.** Rejected: at about $195 a minute the first haul would no longer pay for the scanner, the lights and the first bay.
- **Fewer caves at the top.** Rejected: that is terrain, and those caves are the zone's character.

## Consequences

- It needs a new world. An old one keeps its ore in the chunks it has.
- For a stock Mole the top zone still pays best.
- The lower zones hang on cave luck: in two of five surveys of five starts each the order did not hold, in all of them pooled it did. The check guards the average.
- Emptying a whole Deep Claim cave is worth about $28,500 on the surveyed ground, over a dozen dives or more.
