---
status: accepted
---

# The Lattice's crystal is placed by features in a decoration step of its own

Layer 5 ([#2563](https://github.com/pkeppeler/deepcharter/issues/2563)) needs closed geodes, long spires and threads that hang down whole wells. Each band is held to one layer's cost per row ([ADR 0086](0086-each-campaign-band-is-held-to-one-layers-cost-per-row-and-the-whole-worlds-ratio-is-only-tracked.md)), a feature writes only its own chunk ([ADR 0088](0088-layer-features-never-write-outside-their-own-chunk.md)), and what is above must not change.

## Decision

- **The open space is density, the crystal is features.** The faults through the Geode Fields, the halls, the wells and the galleries that join the wells are noise terms gated to the band ([ADR 0136](0136-a-density-term-confined-to-some-rows-is-gated-by-y-band-not-range-choice.md)). The geodes, spires and threads are written after it.
- **Geodes are drawn whole by every chunk they touch.** The zone is cut into cells, and each cell's geode comes from the world's seed and the cell alone. Each chunk draws those that reach it and writes only its own part, so a geode up to 42 blocks wide is whole in any order of generation. Its wall is thicker than the lining looks deep (3 blocks along an axis): the lining of the chunk beside it cannot tell a geode drawn already from one still to come, so it must not see into either.
- **Spires stay inside their chunk.** A spire's middle keeps clear of the chunk's sides, so no neighbour is read. Its crystal keeps a mark (`grown`) where it took the place of air, so a neighbour's lining and lava read the cave as open there, before the spire and after. Two chunks by two in every six by six, drawn from the seed, grow none: a clearing.
- **A thread runs from a well's roof to its floor.** One that starts under the hall above starts at that hall's roof, so it shows the way down from the hall. One block in eight gives light, by its row, and the moving pulse is the texture's, so nothing ticks.
- **All of layer 5 is in decoration step 0**, which nothing else uses, so no feature above is reseeded ([ADR 0015](0015-zones-are-filled-block-by-block-from-the-originals-rows.md)'s amendment).
- **Rejected: vanilla's geode feature.** It writes outside its chunk, places amethyst and budding blocks, and draws its size from vanilla's own ranges.

## Consequences

- **The layers do not hang on the order their chunks are decorated in.** The first build did: two runs with one seed differed in 15 blocks of 400 chunks, fourteen beside a geode and one beside a spire, each a hazard that one run had turned to rock. `DrownedDeepOrderTest` now decorates 24 chunks itself, first to last and last to first, and compares every block of every layer. To load the chunks in two orders does not test it: the game decorates a chunk's neighbours side by side, whichever is asked for first.
- Lava, gas and Company Rock are kept off the faces of the band's open space, so the crystal is what a crew sees there, and no lava runs down a well.
- A clearing in the Halls holds a box of 24 x 32 x 24 with nothing solid in it (`LatticeTest`), for #929's arena.
- Crate caves are cut after the seal, so Company Rock can show in the wall of one.
