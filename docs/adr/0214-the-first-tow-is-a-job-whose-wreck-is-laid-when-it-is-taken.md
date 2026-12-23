---
status: accepted
---

# The first tow is a job whose wreck is laid when it is taken

Issue [#2204](https://github.com/pkeppeler/deepcharter/issues/2204), part of [#2193](https://github.com/pkeppeler/deepcharter/issues/2193). The user wants towing to be met before it is needed. It sits beside [ADR 0129](0129-the-rescue-tug-is-a-one-use-pod-for-one-that-tows-only-a-wreck.md), whose tug the job hands out, and leaves [ADR 0104](0104-a-stranded-pod-is-the-players-to-get-home-and-the-company-sends-no-crew.md) alone.

## Decision

- **Laid at the press, not by worldgen.** Taking the job at the hangar console carves a lamplit chamber under the colony's dig yard, 199 m down in the Stone Benches, and puts a wrecked Mole in it, registered to the charter. So every world has it, one generated before this build too, each charter gets its own, and no new chunk costs more.
- **The column is cleared.** Over the chamber, up to the pad's ground, whatever a stock drill cannot bore or should not meet (undiggable rock, lava, water, gas) becomes the ground round it. Air is left, so a bore already dug stays open. A stock Mole can always dig there and a tug follow.
- **One job a charter, first tug free.** The record is `TowJobData`, apart from the hangar's. The next tug the charter takes while it holds the job costs nothing; later ones cost as always and go on debt, so a lost tug never blocks.
- **Home is the bay.** The job pays when the wreck is off its cable by the bay, or is on a working pod that has landed in it; a tug's wreck counts once the tug docks. It pays $250 as a sale, so half goes to a debt, and hands the Pay Office fuse to the nearest member while that building is shut. The Company takes the wreck, so it cannot be restored into a spare Mole or scrapped.
- **A wreck that leaves the world any other way opens the job again.** A wreck dropped on the way falls, still the charter's to hook.

## Considered options

- **A worldgen structure**, as the Prospector's scar is. Rejected: it misses chunks already generated, holds one wreck for the whole world, and adds to every layer 1 chunk's cost.
- **The fuse as an item in the wreck's hold.** Rejected: a pilot could drill down, take it and walk off without towing.
- **A marker on the surface.** Rejected: the dig yard is already a marked place, and the chamber is as wide as most of it.

## Consequences

- A charter whose wreck is lost with its chunk's entities (a crash between two saves) cannot take the job again. The same is accepted for a Prospector's wreck.
- The bounty is one to one to two layer 1 runs: more than a tier 1 part ($200), less than a tier 2 one ($500).
