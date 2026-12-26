---
status: accepted
---

# The ore ladder is two sale ores a layer, in a sliding window

Amended by [ADR 0222](0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md): layer 3's income is no longer bounded in runs. The progression model gives each part a time in minutes, in `balance/snapshot.txt`.

Issue [#1685](https://github.com/pkeppeler/deepcharter/issues/1685). Amends [ADR 0015](0015-zones-are-filled-block-by-block-from-the-originals-rows.md), which placed only the original's ores.

## Context

The ladder stopped at Einsteinium, which players find in layer 2, so layer 3 paid in layer 2's ores and a deep hold was mostly Ironium. The user settled the ladder on 2026-12-04: ores are the steady income, finds (#1659) lump money and a collection, crates (#1653) what money cannot buy.

## Decision

- **Two new sale ores a layer**, from layer 2 to layer 7: one in the middle zone and one at the floor (in the four-zone layers 4 and 7, the third zone and the floor). Layer 8 gets none. Cicatrium stays as it is, the dearest ore above layer 3.
- **Prices step about 1.6x**, from Cobaltium's $1,200 to Seaborgium's $125,000, and **Amazonite jumps 2x** to $250,000 as the jackpot. Einsteinium's line goes on with real heavy elements (Fermium, Mendelevium, Nobelium, Lawrencium, Rutherfordium, Dubnium, Seaborgium); layer 5 has the gems (Emerald, Ruby). The full table is in [mechanics.md](../design/mechanics.md#the-ore-ladder-1685-adr-0143). An ore ships with its layer: Cobaltium, Fermium and Mendelevium with layers 2 and 3, Nobelium and Lawrencium with layer 4 (#2162).
- **A sliding window.** Each zone holds 6 to 7 sale ores, Cicatrium counted, so the cheapest drop out with depth. A dropped ore's chance is not handed on. Layer 1 and the Upper Levels hold every ore that exists at their depth (4 or 5), so there the window's ceiling is what exists; the 6-to-7 rule holds from Shift Change down, and no zone holds more than 7.
- **A new ore's chance comes from its neighbours** in each zone: the geometric mean of the ore below it and the original's ore above it, or half the ore below where nothing above it places. The original's ores keep ADR 0015's chances. A dearer ore is always the rarer. (Amended by [ADR 0251](0251-each-zone-of-layer-1-pays-better-than-the-one-above-it.md): layer 1's four common ores have chances of their own, and there Silverium is commoner than Ironium in the lower two zones and than Bronzium in the Deep Claim.)
- **Layer 3's prices are bounded** as layer 2's are: a tier 4 part ($5,000) takes at most 4 layer 3 runs of a Prospector with tier 3 parts from the outpost (`EconomyAffordabilityTest`), and each zone is pinned at its measured count (Garden 3, Spore Fields 3, the Quiet 2) so a jump in layer 3's income fails.
- **Every ore has its own look** (docs/design/ores.md), one texgen shape op each, and value reads in the art.

## Consequences

- `OreType` gains each ore at the end of its declaration order, which is the save and network ordinal.
- `OrePlacementTest` counts layer 3 as well as layers 1 and 2, holds every fill to the neighbour rule and measures the window in the world.
- Existing chunks keep their ore, as ADR 0015 says of any table change: a world generated before #1685 has no new ore in the chunks it already made, and keeps Ironium in its Prospector's Run.
- The economy model gains a layer 3 run (`EarlyRunModel.layerThreeRun`), from the layer 1 outpost until a deeper outpost exists.
