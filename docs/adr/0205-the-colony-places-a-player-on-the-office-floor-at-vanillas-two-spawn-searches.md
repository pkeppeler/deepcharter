---
status: accepted
---

# The colony places a player on the office floor at vanilla's two spawn searches

[#2223](https://github.com/pkeppeler/deepcharter/issues/2223): the colony sets the world spawn inside the Continuity Office with a respawn radius of 0, and a new player, or one who died with no bed, stood on the office roof. Vanilla 26.3 takes only the column from the spawn point: `PlayerSpawnFinder.findSpawn` puts the player on its highest motion-blocking block. No game rule, event or saved value changes that in a survival world.

## Decision

- **Two mixins wrap `PlayerSpawnFinder.findSpawn`, one at each caller.** `FirstArrivalMixin` wraps it in `PrepareSpawnTask.lambda$start$3`, the supplier of the place of a player with no saved position. `ComeBackMixin` wraps it in `ServerPlayer.adjustSpawnLocation`, which every trip to the world spawn takes, a death with no bed included. Both ask `ColonySpawns` and fall back to vanilla's search.
- **The colony answers only for its own spawn:** in the overworld, built, readable, and the world spawn still the office. Anything else, `/setworldspawn` included, is vanilla's.
- **The place is the nearest spot to the anchor, on its floor and within 2 blocks of it, where a standing player fits.** Several players share it: players do not collide. With no such spot, vanilla's search runs.
- **The first arrival is its own value**, `ColonySpawns.FIRST_ARRIVAL`, so [#2201](https://github.com/pkeppeler/deepcharter/issues/2201) can move it to the road head and leave the respawn in the office.
- **The world spawn is saved facing the office's west door.** A world built before this keeps facing south.

## Considered Options

- **One mixin inside `findSpawn`.** Rejected: it cannot tell a first join from a respawn, which #2201 needs.
- **A join and respawn event that teleports the player.** Rejected: no event says a join is a first one without a saved flag of our own, and the player would be sent the roof first.
- **An adventure-mode default, which skips the heightmap.** Rejected: it changes what players can break everywhere.
- **A world spawn outside the office, under open sky.** Rejected: the respawn and the start belong in the office, and vanilla would still pick the top of whatever stands on the column.

## Consequences

- `lambda$start$3` is a compiler-made name. A Minecraft update that renames it fails the mixin loudly (`defaultRequire: 1`).
