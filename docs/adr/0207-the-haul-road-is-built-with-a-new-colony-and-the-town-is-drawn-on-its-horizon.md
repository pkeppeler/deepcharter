---
status: accepted
---

# The Haul Road is built with a new colony, and the town is drawn on its horizon

[#2200](https://github.com/pkeppeler/deepcharter/issues/2200): the opening walk of [#2193](https://github.com/pkeppeler/deepcharter/issues/2193). The road must be about three minutes long on foot, drivable by a pod, and have the town "a dark shape on the horizon" at its far end. A client holds about 190 blocks of chunks and the surface fog ends at 150, so nothing built is visible from a road 800 blocks long.

## Decision

- **The road is part of the colony's build,** from an optional `haul_road` in `layout.json` (written by `tools/colony/road.py`): its paving, the boxes to level, its structure pieces, its stops, the pit and the vein. A world whose colony was built earlier gets no road.
- **It is level at the pad's height for its whole length,** with the land round it sloped a block a column as far as `ColonyTuning.haulRoadBank`. A pod has no step-up, so the road's cut of ADR 0153, which gives up past 320 blocks, does not serve. The grade reads the natural ground, so it is done once and marked, as the pad's edge is.
- **`colony.HaulRoad` is the one answer for where the stops are.** Its world positions are saved at the build, so a changed layout moves nothing.
- **The town on the horizon is drawn by the client.** `tools/colony/horizon.py` projects the town's blocks and displays, seen from the west, into rectangles (`assets/deepcharter/horizon/town.json`). The server sends the pad's centre at join, and whether the town has power. The client draws them on a plane at the far end of its reach, scaled by the true distance, so every loaded block and entity is in front and the real town covers its own drawing as it loads. It is life size at 150 to 250 blocks and grows farther off (to 1.9 times), and never shrinks as a player comes on. A low rust glow behind it, one falloff from the ground at the shape's middle that is far wider than tall, keeps the near-black shape at least 1.6:1 against what is above its roofs. The chapel candle shows as one warm pixel; the lamps once the town has power. It fades out inside 100 blocks.

## Considered options

- **A road short enough for the town to be real blocks.** Rejected: under 150 blocks is a 35 second walk.
- **Longer fog or render distance on the road.** Rejected: fog is a biome attribute and the road crosses ordinary biomes, and render distance is the player's setting.
- **Block displays as a distant prop.** Rejected: entities are tracked no farther than chunks.
- **A painted texture in the sky.** Rejected: it would drift from the town. The projection is rebuilt with the town and checked by `build.py --check`.
- **Vanilla Distant Horizons style mods.** Rejected: no mod may be required.

## Consequences

- World creation generates and levels about 160 more chunks: about 12 s more on a 4 vCPU container with a software renderer. Client GameTest worlds leave the road out (`test/mixin/ColonyRoadSkipMixin`), for CI's five-minute jobs.
- The silhouette is projected as seen from the west, which is where the road is. Seen from other directions it is the same drawing turned to face the player.
