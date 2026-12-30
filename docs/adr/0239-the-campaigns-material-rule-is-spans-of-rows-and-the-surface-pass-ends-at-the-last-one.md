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

## Amendment (#2775): the pass walks past the rows it lays nothing in

A span without a rule still cost its rows: the walk read each block twice, once on its way down and once to look for the ground's lower side, and set the rule's context before it asked. That is most of what the pass costs in such a row, so not asking the rule alone gained only a quarter to a half of what not walking does ([ADR 0124](0124-the-campaign-cost-gate-pairs-a-branch-with-main-in-one-session.md) has the readings).

- **The change.** `MaterialSystemMixin` wraps the two calls to `BlockColumn.getBlock(I)` in `MaterialSystem.buildSurface` (checked against the 26.3 jar), and both see air in the rows `SpansRule.idleRows` names, so vanilla's loop does nothing more there. The rows are those of layer 2, which never had a rule, and of layers 3 to 6, whose strata the fill lays ([ADR 0108](0108-the-campaigns-noise-fill-writes-layer-1s-strata-rock-in-advance.md)).
- **Why the world stays the same.** Air resets what the walk counts on its way down: the stone depth and the water height. So a row is left out only when every rule under it is a block or a strata rule, which read neither. The stone depth from below is cut short too, which only a `ceiling` condition reads, and `SpansRuleTest` already fails on one.
- **Not chosen: moving the loop's own row variable.** It would save the last comparison a row, and hang on the order of the method's local variables.
- A rule of another type under a span without one makes the pass walk that span again: slower, never wrong.
- The wrap wants exactly two calls (`require` and `allow` are 2), so a Minecraft update that adds or drops one fails the load.
