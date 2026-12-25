---
status: accepted
---

# The crashed lander is set down by the colony's build, and breaks by hand into salvage

[#471](https://github.com/pkeppeler/deepcharter/issues/471): the wrecked prefab that [ADR 0047](0047-the-surface-has-no-ore-the-bootstraps-metal-is-salvage-and-the-yard-is-a-biome.md) left for later. The user picked a downed supply lander with a fallen derrick mast beside it ([salvage-prefab-concepts.md](../design/salvage-prefab-concepts.md)), and asked that each look unmistakably like what it is.

## Decision

- **One wreck a world, set down when the colony is built**, as the Haul Road is ([ADR 0207](0207-the-haul-road-is-built-with-a-new-colony-and-the-town-is-drawn-on-its-horizon.md)). Nothing runs in a generating chunk, so it costs a new column nothing and owes no cost pair. A world whose colony was built earlier has none.
- **`colony.CrashSite` chooses the place** from the generator's own heights, before any of its chunks exist. All of it lies in the yard's ring, west of the town, and more than half the pad's width from the pad's middle row. The road and the town both lie inside that width, so the wreck never stands between a walker and the town. Levelling its ground, the banks round it too, changes no column of the land graded round the pad: no levelled area meets it, and a bank reaches it only where the graded ground is already within the bank's slope. A rule that no bank may reach it at all was measured and dropped: it put the wreck in sight of 0 and 5 blocks of road on two of twelve seeds, where this one has at least 25 on each. Of the places that pass, it takes a trade of flat ground, a clear line of sight from the road, and nearness to it. The place is saved (`deepcharter:crash_site`, version 1) before anything is built, so a build that stopped half way finishes in the same place.
- **It has blocks of its own**: `lander_hull` (by `look`), `lander_strut` (by `run`, `paint` and `heavy`) and `lander_canopy`. The colony kit does not break, and a block display cannot be broken at all, so neither can be in something that is there to be taken apart. A strut at 45 degrees is a block, so legs and braces are straight bars. None has an item: a wreck breaks into salvage, not into building plate.
- **It comes apart in panels, and falls.** A break takes the blocks of that kind within 2 of it. What is then joined to no block that stands on the ground comes down from the top over about a second, crates and all (`LanderFall`), one block in five of it seen to fall. The check starts when a block of the lander or the mast goes, or a crate, so digging the ground out from under it starts none. Crates that hold no part of it come down only on its own ground: a player's stack of them stays up anywhere else, in a cave under the wreck and in another level too, so the saved site names its level. A block that a hand takes and one that comes down each roll their loot once, so felling it gives what picking it apart gives. A falling hull's lands in heaps by the foot, with one lamp whole and lit beside them; a block that a pod's drill breaks gives none, as with the crates, but what then comes down still pays.
- **A fall is scheduled block ticks, one a block**, and not a list in memory: the chunk saves them, so a stop or an unload half way finishes the fall on the next load. All the salvage is rolled and dropped when the part is let go, and a block with a tick scheduled gives nothing more, so the tick is also the saved mark that it is paid for. The mark is a place and a kind of block: a crate set down where one was still due clears it, and one that a piston moves in that second leaves it behind and pays again, which is left so, for a crate's worth at most a push. Scheduling one does not have its chunk saved, so `LanderFall` marks it. What is seen to fall is vanilla's falling block with its drop off: it places nothing and drops nothing.
- **It lies across the view from the road.** The lander leans along the road's line, so its outline shows a nose, a hull and legs. North of the road the pieces are mirrored, and the same side still faces the walker.
- **It carries a little light.** Its windows, the tip of its nose and the bay, through its hatch and the tear beside it, are lit, in the art direction's warm white. Under the deep night sky ([ADR 0120](0120-the-surface-sky-is-held-at-the-deep-night-with-the-dusks-fog-distances.md)) an unlit wreck is a dark heap at 40 blocks, which is what the concept was.

## Considered options

- **A structure set in the yard's biome.** Rejected: it runs in every generating chunk, owes the cost pair, cannot see the road or the town, and gives some worlds none and some several.
- **The concept's pieces as they were.** Rejected: they are colony kit and displays, and at the night sky they read as a heap.
- **Kit blocks that break outside the pad.** Rejected: whether a block breaks would depend on where it stands.
- **Every block drops itself.** Rejected: some hundreds of plates would be a building supply, and more iron than a player's whole lot.

## Consequences

- World creation takes about 1.3 s more on a 4 vCPU container. Client GameTest worlds leave it out with the road.
- A lot's crates ([ADR 0158](0158-each-player-who-signs-on-brings-a-salvage-lot-of-crates-into-the-yard.md)) pass over its ground.
- In some worlds hills by the road hide it from most of the road; the place is then chosen for its ground.
- The ids of the three blocks and the saved record are permanent.
