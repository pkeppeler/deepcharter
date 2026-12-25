---
status: accepted
---

# Open water in the campaign world does not freeze

[#2481](https://github.com/pkeppeler/deepcharter/issues/2481): a pale blue box in the underwater shot of `fog-edges` was ice. A pool open to the sky on the surface froze a few blocks at a time.

## What 26.3 does

- `Biome.shouldFreeze` asks for the biome's temperature at a height over `LevelReader.getSeaLevel()`. More than 17 blocks over it, the temperature falls by 0.00125 a block.
- The campaign's sea level is its `min_y` of -2032 ([ADR 0029](0029-the-campaign-is-one-tall-world-and-the-uncharted-chain-joins-through-seams.md)), so at Y 64 a biome of 0.5 reads about -2.

## Decision

- **In the campaign world, freezing reads the temperature from `LayerTuning.seaLevel`**, the surface's depth 0. `BiomeFreezeMixin` changes the `getSeaLevel()` call in `Biome.shouldFreeze(LevelReader, BlockPos, boolean)`.
- **Rejected: raise `sea_level`.** Vanilla puts lava under `min(-54, sea_level)`, so every cave would flood.
- **Rejected: override the level's sea level.** It also moves what reads it for spawning and for the client.
- **Rejected: warmer biomes.** It takes a temperature over 3 in every biome, which also changes their default colours.

## Consequences

- World generation calls `shouldFreeze` with a `WorldGenRegion`, which the mixin passes through. No biome of ours has a feature that freezes (`freeze_top_layer` or a lake), so nothing freezes at generation. A biome that adds one needs the fix extended.
- Ice already in a world stays until it is broken or lit.
- Vanilla's other height cooling reads the same sea level. It matters only for snow and rain, and no biome of ours has precipitation.
