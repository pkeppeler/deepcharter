---
status: accepted
---

# A density term confined to some rows is gated by y_band, not range_choice

Issue [#1367](https://github.com/pkeppeler/deepcharter/issues/1367). Follows [ADR 0086](0086-each-campaign-band-is-held-to-one-layers-cost-per-row-and-the-whole-worlds-ratio-is-only-tracked.md)'s cost note on layer 1's caves (#1277).

In 26.3, `RangeChoiceFunction$Sampler.sampleVolume` samples both of its branches over the whole volume and picks per value afterwards. A term gated to a band of rows with `range_choice` on `y` is therefore computed for every row of every band, wherever it carves. Layer 1's caves were gated that way and cost the surface band about 1.25x main a row (#1300).

## Decision

- **`deepcharter:y_band`** (`layer/gen/YBandFunction`) is its `input` in rows `min_inclusive <= y < max_exclusive` and the constant `outside` elsewhere. On a volume it samples only the rows inside the band, as a sub-volume of their own, and fills the rest with `outside`. A point sample outside the band never touches the input.
- **Worldgen data gates an expensive term to its rows with `y_band`**, not `range_choice`. `range_choice` stays fine for cheap choices inside a band (a gradient picked by depth), where sampling both sides costs nothing worth gating.
- **A `y_band` over an interpolated input (`interpolated`, `deepcharter:narrow_cave`) keeps `min_inclusive` on that input's cell grid** (a multiple of its `cell_size_y`). The sub-volume starts at the band's bottom edge, so its cells start there; on the grid they are the cells the whole volume would have had, and the blocks come out the same. A stepped volume whose rows step over the bottom edge is sampled whole and its outside rows overwritten, since its band rows would start off the edge. `YBandFunctionTest.everyShippedBandOverAnInterpolationStartsOnItsCellGrid` checks every shipped band.
- **A replacement must leave the world unchanged.** The outside constant matches what the replaced expression gave there, to the sign: the caves' outer band is `-0.0`, as `range_choice`'s product was. `YBandFunctionTest` compares the shipped function with its `range_choice` original (`test/claim_caves_vanilla`) float for float across every band edge, and `CampaignWorldHashTest` gives the same chunk lines before and after.

## Why

- **Not a mixin on `range_choice`.** Changing a vanilla function's sampling would change every pack's and vanilla's own use of it; our own type changes only the data that names it.
- **Not `cache_once`, `flat_cache` or a marker.** None of them stops a branch being sampled over rows it does not need.
- **Worldgen stays in-chunk** ([ADR 0088](0088-layer-features-never-write-outside-their-own-chunk.md)): the function reads nothing but its input and the row, and writes nothing.

## Consequences

- Measured on #1367's PR with `tools/cost-pair.sh` (ADR 0124), 10 pairs: the surface band at 0.869x the base per filled row, layer 1 at 0.966x, layer 3 at 0.881x, layer 2 at 0.971x; every band within. The surface's ratio to `tall_layer` is 0.577x pooled, under ADR 0086's 1.15x.
- A later band of caves or any density term confined to some rows uses `y_band`, with its bottom on the cell grid of whatever it wraps. A band edge off the grid is allowed over a non-interpolated input, which `test/y_band_odd` covers.
