---
status: accepted
---

# The drill turns up the Personnel fuse, and the board counts from when it can

Issue [#2207](https://github.com/pkeppeler/deepcharter/issues/2207), part of the opening redesign ([ADR 0200](0200-no-craft-stands-before-the-first-upgrade.md)).

## Decision

- **The fuse is a drill find, not a placed object.** The first rock bored in the Upper Levels, by a pod's drill or by hand, puts the Personnel fuse in the finder's pack, once per world (`colony/FuseFinds`). A player who only digs finds it, it works in a world whose chunks were drawn before this, and it changes no worldgen.
- **The building is the only gate on repeatable work orders.** The Morale Initiative's layer 3 requirement is gone: kept, waking the office would show nothing for a whole layer. A town built without the office ([ADR 0210](0210-a-building-wakes-by-its-own-fuse.md)) keeps that requirement, so nothing changes for it, and has no board; its counts are kept all the same.
- **The board is a terminal anyone may open** (`records/RecordsTerminal`), so it is shut and awake by the same rule as every other terminal in a building.
- **The board stores only what nothing else does** (`records/RecordsData`): wealth hauled and wrecks salvaged, per charter. Deepest point, orders filled and outposts are read from the data that already holds them, so they are whole in an old world. The two new counts start when a world first loads with them; the charters that existed then are remembered, and the board marks their counts with a star, its foot saying that earlier work is not on file, instead of showing a number that looks complete.

## Considered options

- **A gallery or locker in the Upper Levels holding the fuse.** Rejected: galleries are far apart, so a player who digs straight down misses them; it needs worldgen, and chunks already drawn would never get one.
- **Fill the two counts from the account or the hangar's list.** Rejected: the account is what is left, not what was hauled, and the hangar forgets a scrapped pod.
- **Order the board by a count, or add them up.** Rejected: SPEC section 4 says no single score.
