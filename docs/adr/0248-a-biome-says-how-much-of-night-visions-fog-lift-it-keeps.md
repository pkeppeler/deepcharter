---
status: accepted
---

# A biome says how much of night vision's fog lift it keeps

Issue [#1201](https://github.com/pkeppeler/deepcharter/issues/1201): night vision scales an air fog colour's brightest channel to full unless one of its channels is exactly 0 (26.3 `FogRenderer.computeFogColor`). Every layer's near-black fog has no 0 channel, so under the potion each layer turned into bright haze (`#181820` read as `#b6b5ef`), and where the camera blends the last layer into the black unbuilt depth the haze snapped to black within a block.

## Decision

- **`deepcharter:visual/night_vision_fog_lift`** (`layer/LayerAttributes`) is an environment attribute of our own, from 0 to 1, default 1, spatially interpolated. Every biome under the surface sets 0: the zone biomes and the unbuilt depth. No surface biome sets it.
- **`client/layer/mixin/FogRendererNightVisionMixin`** multiplies the night vision scale that `FogRenderer.computeFogColor` asks `GameRenderer.nightVisionScale` for by the attribute at the camera. `require` is 1 through `defaultRequire`, so a rename fails the load.

So under the surface night vision lights the rock as vanilla does and leaves the fog as dark as it is without it. Without night vision nothing changes at all. The camera blends the attribute over the biomes as it blends the fog's colour, so the way down from the surface fades over the same blocks, with no edge.

## Considered Options

- **A channel at 0 in each zone's fog**, as the water fogs have. Rejected: the smallest channel of the zone fogs is 2 to 28 of 255, so zeroing one visibly recolours every layer without night vision. It also only moves the snap: the surface's fog has no 0 channel, so the blend at the top of layer 1 would be lifted to full and drop to dark in one block.
- **Turn the lift off by the camera's height.** Rejected: a second rule about where the surface ends, which a flat layer dimension does not follow, and it needs its own ramp to match the biome blend.
- **Key on the sky light factor, which every layer sets to 0.** Rejected: it ties night vision to the sky timeline's held value at the surface.
- **Make the lift a mechanic** (night vision shows a layer's fog, not the abyss). Rejected: a bright haze hides the rock behind it and breaks the dark.

## Consequences

- A new biome under the surface sets the attribute; `CampaignAtmosphereTest.nightVisionLiftsNoFogUnderTheSurface` fails one that does not, and `NightVisionFogClientTest` and `NightVisionFadeClientTest` read the frames.
- Water is not touched: under water the client lifts by the eyes' adjustment, not night vision, and the zone water fogs stop that with a 0 channel (ADR 0062's note of #1187).
