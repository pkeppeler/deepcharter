---
status: accepted
---

# Pads pair an outpost plate with the Hoist House, and carry nothing mined

Issue #2208, part of #2193. Amends SPEC section 11 (Pads).

## Decision

- **The charter builds one end.** A pad plate, bought at the Hoist House, lies on the floor of one of the charter's outpost halls: one to a hall, not over the drill pit or the hazard band round it (the band since [ADR 0234](0234-a-pod-wider-than-an-outposts-pit-drills-its-hazard-band-too.md)), and within 5 blocks of the hall's pump so that whoever stands on it can press. The town end is the Hoist House, which every charter shares once its fuse is in.
- **The plate is not lost.** No drill takes it, water and lava do not wash it away, it stays when the floor under it is dug, and only its own charter lifts it.
- **Hub and spoke.** A plate pairs with Prosperity only.
- **The fuse** is in the first layer 3 deep crate opened while the Hoist House is shut, by the one rule for all buildings (`colony/FuseFinds`).
- **Pressed where the pod parks.** PADS is on every fuel pump once the Hoist House is awake. A person on foot can also use the Hoist House's desk.
- **A trip takes a 3 second count.** The traveller stands still: on the plate when leaving an outpost, where they pressed in town. Moving off, leaving the seat, damage to the hull or to anyone aboard, a broken plate or a logout calls it off at no cost, and every check runs again when it ends.
- **Power is billed in dollars**: $5 for each started 100 blocks of the plate's depth and each unit of mass (a person 1, a pod 4 a seat). The same fare goes both ways. A press at a fare other than the one billed is refused.
- **Only the way home on foot takes debt.** A person with no pod and no money goes up on the charter's debt, as the tug and the restore do. A pod's trip and the trip down are cash.
- **Nothing mined rides.** A pod's hold, strongbox and spoil rack are empty and it is on no cable. No rider carries ore, finds, scrap or dug rock, in the pack, on the cursor, in the crafting grid, in an open bench (it is closed first), in a bundle or in a box.
- **A pad arrival is no depth reached.** Where a pad brings a player below their charter's record counts for nothing until the charter gets there by its own way.
- **Arrivals** land on the plate or on the town's apron, or the nearest spot round it clear of blocks, liquid, pods and creatures, with a floor under all of it. In a hall where no spot has that, a pod may reach over the open way down (ADR 0234).

## What still travels

Things made from what was dug are supplies, and go: slag brick, ingots and parts smelted from scrap, coal and charcoal in a fuel slot, and what a crate held besides ore (units, canisters, charges). None sells for what ore does. Raw spoil, ore, finds, scrap and rock do not go (`deepcharter:mined`).

## Why

- The count keeps the pad from being the way out of a fight or a lava bath.
- Hauling stays the best way home: the plate pays for the empty trip down, and pad both ways stays under driving in every zone. No price for a unit also holds pad both ways under 0.9 of driving in the Quiet and "pad out, haul home" at 1.0 or more in the Garden: the Quiet asks $7 or more, the Garden $5 or less. $5 is taken. The table is in [mechanics.md](../design/mechanics.md) ("Pads").
- Dollars add no new resource to manage and show the price before the press.

## Consequences

- A world whose town was built before this has no Hoist House, so no pads: they need a new world.
- A stranded person with no pod at an outpost whose plate is gone rides up in a crewmate's pod, or comes back by the Continuity Office. A new plate is bought in town.
- A container mod's own item would hide ore unless it used vanilla's container or bundle components.
- `PadData` is new saved data, versioned as the rest.
