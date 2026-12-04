---
status: accepted
---

# A shell is exposed where it faces a pocket of open air too big to be a room

[ADR 0072](0072-creatures-break-exposed-unrated-blocks-even-while-nobody-is-near.md) says a creature breaks only what it can reach, and that "exposure is computed from open space reachable from outside the shell". [ADR 0079](0079-away-settling-rolls-visits-in-fixed-windows-of-game-time-from-draws-surveyed-while-loaded-and-applies-them-when-the-zone-is-loaded.md) left that rule as a stub that counted every block reachable. Issue [#1239](https://github.com/pkeppeler/deepcharter/issues/1239) (slice A of [#926](https://github.com/pkeppeler/deepcharter/issues/926)) fills it. A Minecraft world has no "outside": a cave, a shaft and a hall are all air. So "outside" needs a definition the game can compute from blocks alone, cheaply, and that a player can predict.

## Decision

- **Open cells.** A cell is open when a creature could stand in it: air, a fluid, anything with no collision box (a torch, a plant), or a door, trapdoor or gate whose `open` property is set. Everything else is a block.
- **Outside is size, not sky.** A face-connected pocket of open cells is **outside** when any of these holds; otherwise it is a **room**:
  - it spans more than `ShellTuning.openSpan` (32) blocks along any axis;
  - it holds more than `ShellTuning.pocketCap` (4,096) cells;
  - it reaches a chunk that is not loaded (nothing is known of it, so nothing is promised).

  32 blocks covers any hall the kit builds (9 across, 5 high) and a shaft twice the Company's tallest room. 4,096 is a 16 cube. A real cave, a pod shaft from above, or a long drive is outside; a sealed hall, a closet or a short airlock is a room.
- **Reached and exposed.** A block is reached when it is itself an outside cell or has a face on one. A Sleeper's visit breaks only reached blocks that the depth does not hold (`OutpostSettling.breakable`: not air or a fluid, not in `deepcharter:never_settled`, and not meeting `DepthRatings.forLayer` on every axis; a depth with no rated material holds nothing). The Retained take only from reached storage, so a closed shell of any material keeps them out (CREATURES section 9: Moloch's things never break or open a door).
- **Doors fall out of the rule.** A closed door is a block like any other. Rated for the depth, it is shell. Unrated, it stops reach but is itself a candidate, and once broken the room behind it is outside.
- **Natural blocks are never candidates.** A new tag, `deepcharter:wild` (natural stone, ores, the undiggable blocks, the crusts, gas pockets and the Hollows' growth), joins `never_settled`, so a visit never eats the cave round a hall.
- **The survey floods lazily, once per pocket.** `OutpostShell.survey` scans the zone ([ADR 0079](0079-away-settling-rolls-visits-in-fixed-windows-of-game-time-from-draws-surveyed-while-loaded-and-applies-them-when-the-zone-is-loaded.md)'s hall plus reach) and floods a pocket only when a breakable block or a storage block asks about it. A flood stops as soon as its pocket is known to be outside (a limit passed, an unloaded chunk, or a cell already known outside), so a cave of millions of cells next to the zone costs one flood of at most 4,097 cells. A test holds a zone beside such a cave under 60,000 block reads. The rule never loads a chunk.
- **Breaks update the survey.** A visit tells the shell each block it broke (`Shell.opened`). The rooms that block touched are flooded again, and only the candidates round what changed are re-read, so a visit that breaks its way in exposes what is behind the break on its next pick. A test checks the result equals a fresh survey.
- **The survey is skipped when it cannot matter.** Away settling floods nothing for a layer whose Sleeper's rate is 0 and whose zone stores no fuel or ore.
- **SHELTERED is a stronger promise.** The placement readout reads SHELTERED ("Inside a closed, rated shell") for a block that would not hold on its own when every cell round the spot that a creature could stand in or break through (open, or breakable at the depth) makes one closed pocket under the same limits. That is: it is walled in by blocks that hold, or by the world's rock, so no number of visits reaches it. A spot whose pocket touches an unloaded chunk is not promised. The client floods at most once a second per spot.
- **The unattended risk line.** Every terminal of an outpost's hall shows one more line under its header: "UNATTENDED: SEALED AND QUIET" in phosphor when nothing is exposed, the hall's shell (walls, floor, ceiling, the kit's hatch) has no cell open onto the outside, and the hall is lit; otherwise, in amber, the count of exposed blocks (candidates and reached storage), the gaps in the shell, and "HALL DARK".

## Considered options

- **Outside is where the sky is.** Rejected: there is no sky underground, and every outpost would be "inside".
- **Outside is anything a flood from the zone's edge reaches.** Rejected: it makes the zone's size part of the rule, so the same hall would be safe or exposed depending on a tunable that has nothing to do with it, and a pocket wider than the zone could never be closed.
- **Path-find from where creatures spawn.** Rejected: creatures are not simulated while nobody is near ([ADR 0079](0079-away-settling-rolls-visits-in-fixed-windows-of-game-time-from-draws-surveyed-while-loaded-and-applies-them-when-the-zone-is-loaded.md)), and spawn rules change with every creature.
- **SHELTERED as "not reached now".** Rejected: an unrated block behind an unrated wall is not reached until the wall goes, so the readout would promise what the next visit breaks.

## Consequences

- The kit's hall leaves a 5 by 5 hatch in its ceiling, over the shaft the pod came down. A tall shaft is outside, so every hatch cell open to it is a gap and the hall's unrated contents are exposed until the player closes it; slice B of #926 and [#1005](https://github.com/pkeppeler/deepcharter/issues/1005) build on that.
- Fuel in a closed hall is safe from the Retained whatever the hall is made of. The pacing table of away settling rolls from surveyed counts, so it holds for fuel a creature reaches: a hall open to its shaft, as a kit hall is until its hatch is closed.
- A server GameTest of the rule runs on `GridBlocks`, a block world in memory, so the limits are tested at their edges without carving rock.
