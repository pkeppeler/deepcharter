---
status: accepted
---

# The campaign's material rule is spans of rows, and the surface pass ends at the last one

Issue [#1406](https://github.com/pkeppeler/deepcharter/issues/1406): a new world waits for the chunks under the colony and the Haul Road, and 47% of the worker time of those chunks was the surface pass. Vanilla runs the material rule on every solid block of a column. The campaign is 2352 rows tall, its rule was a tree of `y_above` conditions, and every row tested up to six of them. The 1008 rows of unbuilt depth tested five and laid nothing.

## Decision

- **`deepcharter:spans`** (`layer/gen/SpansRule`) lists the campaign's bands and crusts, top first, each with its floor and the rule that lays it. A span without a rule (layer 2's rock) and the rows under the last span keep the fill's blocks. The rule looks a span up when the row leaves the last one, so a row costs two comparisons.
- **The surface pass ends at the last span's floor.** `layer/mixin/MaterialSystemMixin` wraps the one call to `ChunkAccess.getMinY()` in `MaterialSystem.buildSurface` (checked against the 26.3 jar), the row each column's walk and its scan for the ground's lower side end at. Only a settings' own top rule is asked (`SpansRule.floorOf`), so every other generator walks its whole world. `require` is 1 through `defaultRequire`, so a rename fails the load.

## Why the world stays the same

- The spans hold the same rules over the same rows as the conditions did, and each condition was exact (no stone depth, no surface depth).
- Under the last span the rule laid nothing, so not asking it changes nothing.
- The one value the early end changes is the stone depth from below, which only a `ceiling` condition reads. The campaign's rule has none, and `SpansRuleTest` fails if it, or a rule or condition file it references, gains one.

## Considered Options

- **Reorder the conditions.** Measured and rejected in [ADR 0086](0086-each-campaign-band-is-held-to-one-layers-cost-per-row-and-the-whole-worlds-ratio-is-only-tracked.md): it moves the cost from one band to the unbuilt depth.
- **The spans rule without the mixin.** Rejected: the walk still reads every block of the unbuilt depth twice.
- **Ask for the chunks earlier.** Tried on 4 cores: the wait moved and did not shrink.
- **Build the colony over several ticks, or behind the players.** Rejected: nobody may stand on ground that is not built, so nobody would wait less.

## Consequences

- A lost mixin would change no block and only cost time, so `SpansRuleTest` checks that it is applied.
- A new layer adds its spans to `campaign.json`; `CampaignTerrainTest` checks the floors against `CampaignBands`.
- No test compares the spans with the old conditions. It was proved once: every block and heightmap of the colony, the road and two patches of 6 x 6 chunks, floor to sky, hashed the same before and after on three seeds (the PR has the hashes).
- A Minecraft update that adds a reader of the walk's lowest row to `buildSurface` is not seen by the mixin. Re-read the method when the version moves.
