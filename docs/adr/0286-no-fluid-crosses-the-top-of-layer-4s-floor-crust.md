---
status: accepted
---

# No fluid crosses the top of layer 4's floor crust

The way from the Basin down to the Lattice ([#2563](https://github.com/pkeppeler/deepcharter/issues/2563)) is under water. Vanilla water would pour through the hole, fill the shaft and drain the Basin wherever its water is not a source with sources beside it.

## Decision

- **A plane holds the water.** In the campaign world no fluid passes between the row on top of layer 4's floor crust (Y -1021) and the row under it, down or up (`BreachWater`). It is one check in vanilla's `FlowingFluid.canPassThroughWall`, before any other.
- **Why a rule and not blocks.** The hole can be made by a drill, a charge, a hand or a mod's tool, by one pod or by three at once. A block that seals the hole would need each of them to place it, and would have to let a pod and a person through. The plane has no state and no tick, so a hole is dry on the tick it opens, and nothing has to be cleaned up.
- **What a player sees:** the Basin's water stands over the hole like a ceiling, and the pod drops out of it into dry rock. This is the only place in the campaign where water does that, and the breach is where the story wants one. It looks like a fault, so each player reads once, on their first way down, that the water stays up there (`DryBreach`).
- **Water below the plane is ordinary.** A bucket emptied in the shaft flows down it.

## Rejected

- **A dry lock built round the breach.** The breach is wherever a crew drills, not at one place.
- **Letting it flood.** The Lattice is dry, its spires and threads give way to water, and a flooded shaft would drown whoever is on foot in it.

## Consequences

- `BreachWaterTest` opens the crust with a pod, with a convoy of three, by hand and through grained crust, sets charges off round the hole, puts a block in it and takes it out, empties a cell of the pool and puts lava under the water. It watches the water for 8 seconds after each, and fails on one wet cell under the plane or one lost source over it. It does the same to the Basin as it generates.
- The check runs on every fluid spread in the game. It compares two rows first, so it costs nothing measurable elsewhere.
- A flooded layer above a dry one needs the same plane at its own floor. Only layer 4 has it.
