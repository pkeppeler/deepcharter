---
status: accepted
---

# Strain on a lining counts on the crewed pod beside it

[#715](https://github.com/pkeppeler/deepcharter/issues/715): deep down, a brick that holds lava back should crack, warn and at last let lava in, so that a lined shaft needs a second look. The first design gave every brick a timer from the moment it was laid.

## Context

Measured on 289 straight shafts for each layer, on layer 6's branch (2026-12-28), counting only lava as it generates:

| A shaft, top to floor | Layer 5 | Layer 6 |
|---|---|---|
| Bricks that hold lava back, on average | 6.7 | 14.1, and 33 or more in one shaft in ten |
| Places with such bricks | 3.8 | 1.5 |
| Rows where a pod is beside one | 24 | 10 |

With a timer on each brick, a crew that comes back after an hour finds all of them weeping.

## Decision

- **The strain is one number on the pod** (`LiningStrain`): the time a crewed pod spends with a brick that holds lava back in the walls its lining key reaches. A pod on a cable, or one that falls or climbs past, adds nothing. Layers 1 to 4 have no limit, layer 5 has 60 s and layer 6 has 20 s.
- **At the limit one brick cracks,** the one with the widest crack first. A hairline, 6 s later an open crack with the warning, 6 s later a spit of lava for 1.5 s in every 3. A pod that leaves ends it.
- **The crack is a state of the block** (`SlagBrickBlock.CRACK`), so whoever passes later sees which brick it was. It does nothing by itself. An old crack goes first the next time, after the whole limit and with the whole warning.
- **The crack at work is not saved.** A pod or a shaft that is loaded again is quiet.
- **A spit is harm and no block of lava.** `LavaHazard` asks whether one is on the pod, so the radiator, the heat shield and the hull alarm treat it as lava, and one quench of coolant puts it out. A person on foot in it is burned once a spit, for 4 health at most, and not set alight.
- **A brick laid over a cracked one is a new brick.** The lining key takes cracked bricks first, then the lid; the liner lays them with its next ring; a person on foot uses a brick on them. Each time a place is re-lined its limit doubles, to 16 times the first at most, until the crew re-lines one more than 8 blocks away.
- **Fused is a state of the brick too** (`FUSED`). A pod with liner 2 fuses all it lays, by liner or by hand. Where every brick that holds lava back is fused, strain counts at half the rate.
- **A brick is what was laid last.** A fused brick that a pod without liner 2, or a person on foot, lays again is a plain one, and a plain one that a pod with liner 2 lays again is fused.

## Rejected

- **A timer on every brick.** See above. It also needs a list of bricks or a scan of shafts.
- **A block of lava as the spit.** Flowing lava with no source goes out after 30 ticks and spreads nowhere (measured), so it would have to be set again every few seconds. Each time the shaft is lit twice over, it burns what lies in the cell, and it can meet the pod's own light blocks.
- **Fusing as a bonus of the pod that has liner 2.** A good lining would then help only its maker.

## Consequences

- No block entity, no random tick, and no work for a shaft with nobody in it. A look costs about 17 microseconds at the dearest (96 bricks), once a second for each crewed pod in layers 5 and below.
- Bricks from before this are sound and not fused, and nothing happens to them until a crew stays beside them.
