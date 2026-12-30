---
status: accepted
---

# A tow passes no block but the stone lava and water leave

A towed pod that did not fit where its line swung it was set on the first open point of its tower's path, however far that was (#2781). It came through walls, out of closed rooms, and to its tower when the cable was hooked. The same jump also brought home every wreck whose way was too small for it.

## Decision

- **A tow moves only as a pod could:** into open space, less than a block or swept there, a block a tick at most, or as far as its tower falls. A tow that no such step helps stops, and its tower's crew reads what holds it.
- **One exception, until #2799:** where nothing but vanilla stone, cobblestone or obsidian stands in the way of its hull to an open place on or beside the path, 10 blocks off at most, it goes there at once (`PodTowing.beyondFormedStone`). The whole way is swept, along the three axes in turn: a single block of natural rock in it, to the side too, holds the tow. So does a way through such stone that turns twice on one axis, as an S-bend does: the tow stays, and its crew reads what holds it. Lava and water leave these blocks, and the layers' own rock is never one. A collapsed gallery (`StructureKind.GALLERY`) has a floor and rubble of cobblestone, so a tow goes through those too. Such a block that a player placed counts too.

## Why the exception

In layer 4 lava and water meet in a fresh shaft and close it, on every pod: the pods that dug four shafts there were stopped in their own way up after 6 to 110 blocks. Breaking the stone feeds it, for the lava and water run in again: 61 blocks broken in 37 seconds left three standing, and a charge the same. Without the exception none of 12 tows measured there came home, against 6 with the old rule. With it all 12 do: the old rule waited for a point in the middle of the path, and this one takes the open place beside it.

#2799 lets a climbing pod push through that stone with what hangs on its cable. It deletes the exception and its test.

## Consequences

- **A way narrower or lower than the wreck no longer takes it.** A Badger's drift is a row too low for a Hauler. The Badger drives it again a row lower.
- **How long that takes** in solid rock, first drive and second pass, in seconds:

  | Drift | Layer 4's siltstone, tier 3 drill | Layer 5's hornfels, tier 4 drill |
  |---|---|---|
  | 5 blocks | 10 and 15 | 48 and 75 |
  | 10 blocks | 19 and 24 | 94 and 122 |
  | 20 blocks | 37 and 42 | 188 and 215 |

  A tier 5 drill, which a Hauler takes and a Badger does not, drives 20 blocks of hornfels in 31. A Hauler's own drift needs no second pass.
- **Considered and not built:** a Badger with a Hauler on its cable takes the row under its drift too. Layer 4's figure did not ask for it.
- A tow in the exception still leaps, by up to 8 blocks in the flights measured. The old rule leapt 12.
- **The tower's path is not saved.** After a restart a wreck that lies round a bend waits until its tower flies back to it, and the crew reads that it needs a wider way.
- **A tow looks no further than 32 blocks from itself** (`PodTowing.LOOK_REACH`). A look loads every chunk it crosses, and a tow left behind may be far from its tower. A pod that ticks has two rings of chunks loaded round its own, and 32 blocks never leave the second.
