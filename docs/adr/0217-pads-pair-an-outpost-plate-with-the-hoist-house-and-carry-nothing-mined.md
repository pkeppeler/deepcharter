---
status: accepted
---

# Pads pair an outpost plate with the Hoist House, and carry nothing mined

Issue #2208, part of #2193. Amends SPEC section 11 (Pads).

## Decision

- **The charter builds one end.** A pad plate, bought at the Hoist House, lies on the floor of one of the charter's outpost halls. There is one to a hall, within 5 blocks of its pump so that whoever stands on it can press. The town end is the Hoist House, which every charter shares once its fuse is in.
- **Hub and spoke.** A plate pairs with Prosperity only. There is no plate-to-plate trip.
- **Pressed where the pod parks.** A PADS button is on the fuel pump, in the town and in the hall, so a pilot presses it from the seat. A person on foot can also use the Hoist House's own screen.
- **The fuse** is in the first layer 3 deep crate opened while the Hoist House is shut, by the one rule for all buildings (`colony/FuseFinds`).
- **A trip takes a 3 second count.** The traveller stands still: on the plate when leaving an outpost, where they pressed in town. Moving off, leaving the seat, damage to the hull or to anyone aboard, a broken plate or a logout calls it off at no cost, and every check runs again when it ends.
- **Power is billed in dollars**: $10 for each started 100 blocks of the plate's depth and each unit of mass (a person 1, a pod 4 a seat). The same fare goes both ways. No credit and no debt.
- **Nothing mined rides.** A pod's hold, strongbox and spoil rack are empty and it is on no cable. No rider carries ore, finds, scrap or dug rock, in the pack, on the cursor, in the crafting grid, in a bundle or in a box. Slag brick already pressed travels: it is a supply that nothing buys.
- **Every refusal comes before the first change.** A count holds nothing but memory, and the move takes one tick, so there is no half-made trip.
- **Arrivals** land on the plate or on the town's apron, or the nearest spot round it clear of blocks, liquid, pods and people, with a floor under all of it.

## Why

- The count keeps the pad from being the way out of a fight or a lava bath.
- Driving home still pays. Modelled on a Prospector's layer 3 run (`PadEarningsTest`), going by pad both ways and selling at the outpost earns $482, $524 and $1,142 a minute in the Garden, the Spore Fields and the Quiet, against $782, $822 and $1,432 by driving the ore home.
- The drive is the game. A Mole takes about 72 s down and 119 s up to the floor of layer 3 (`PadCommuteTest`, scaled from 150 blocks), before any surface driving. The pad takes that away only for a trip that carries nothing home.
- Selling at the outpost and going home by pad is allowed. It costs the outpost's cut of the ore and the fare; full price still means hauling it.
- Dollars add no new resource to manage and show the price before the press.

## Consequences

- A breach of "nothing mined" through a container mod's own item would need that item in the `deepcharter:mined` tag or in `PadCargo`.
- A plate that was broken is forgotten on the next trip that looks for it, and the charter may set another.
- `PadData` is new saved data, versioned as the rest.
