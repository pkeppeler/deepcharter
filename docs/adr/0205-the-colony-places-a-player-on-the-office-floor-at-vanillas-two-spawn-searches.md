---
status: accepted
---

# The colony places a player on the office floor at vanilla's two spawn searches

[#2223](https://github.com/pkeppeler/deepcharter/issues/2223): the colony sets the world spawn inside the Continuity Office with a respawn radius of 0, and a new player, or one who died with no bed, stood on the office roof. Vanilla 26.3 takes only the column from the spawn point: `PlayerSpawnFinder.findSpawn` puts the player on its highest motion-blocking block. No game rule, event or saved value changes that in a survival world.

## Decision

- **Two mixins, one for each way in.** `FirstArrivalMixin` wraps `PlayerSpawnFinder.findSpawn` in `PrepareSpawnTask.lambda$start$3`, the supplier of the place of a player with no saved position. `ComeBackMixin` wraps `TeleportTransition.findAdjustedSharedSpawnPos` for a `ServerPlayer`, which a death with no bed or with a lost bed takes. Both ask `ColonySpawns` and fall back to vanilla's search.
- **The colony answers only for its own spawn:** in the overworld, built, readable, and the world spawn still the office. Anything else, `/setworldspawn` included, is vanilla's.
- **The floor search waits for the office chunk,** loaded by a `SPAWN_SEARCH` ticket as vanilla's search is, so a join does not stall the server tick.
- **Each player gets a spot of their own.** Spots fill across the office, then behind the first, then before it; a spot is skipped while a player stands in it or for 10 seconds after it was handed out, which covers players who are still joining. With every spot taken they share one.
- **A spot is a sturdy floor with room for a player.** A shape up to half a block, such as a carpet, is stood on. Fire, campfires, cobweb and powder snow are no spot. With no spot at all, vanilla's search runs.
- **The first arrival is its own value**, `ColonySpawns.FIRST_ARRIVAL`, so [#2201](https://github.com/pkeppeler/deepcharter/issues/2201) can move it to the road head and leave the respawn in the office.
- **Players in the office face its west door:** the world spawn is saved with that yaw, and a wreck's crew is turned the same way. A world built before this keeps facing south, the crew apart.
- **A wreck's crew take spots the same way.** `CrewFate` leaves a member who is on an office spot, as a respawn with no bed puts them, and asks `ColonySpawns` for one for any other.

## Considered Options

- **One mixin inside `findSpawn`.** Rejected: it cannot tell a first join from a respawn, which #2201 needs.
- **Wrap `ServerPlayer.adjustSpawnLocation` for the respawn.** Rejected: it answers a block, so a player could not be stood on a carpet.
- **Everyone on one spot.** Rejected: a player's camera then sits inside another player's head and sees nothing else.
- **A join and respawn event that teleports the player.** Rejected: no event says a join is a first one without a saved flag of our own, and the player would be sent the roof first.
- **An adventure-mode default, which skips the heightmap.** Rejected: it changes what players can break everywhere.
- **A world spawn outside the office, under open sky.** Rejected: the respawn and the start belong in the office, and vanilla would still pick the top of whatever stands on the column.

## Consequences

- `lambda$start$3` is a compiler-made name. A Minecraft update that renames it fails the mixin loudly (`defaultRequire: 1`).
- The end portal's own use of `adjustSpawnLocation` is not hooked; a player leaving the End takes the respawn path.
