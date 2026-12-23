---
status: accepted
---

# A building wakes by its own fuse

Issue [#2205](https://github.com/pkeppeler/deepcharter/issues/2205), part of the opening redesign ([#2193](https://github.com/pkeppeler/deepcharter/issues/2193)). Builds on [ADR 0204](0204-one-fuse-powers-the-town.md).

## Decision

- **One closed list, `colony/Building`.** Each entry is a building that stays shut and dark until its own fuse is in: its fuse item, the fuse's price, its door line, its terminal and whether it was open before it had a door. The Pay Office is the first. A later building is an entry, its layout site and its art.
- **Awake is world-wide `SavedData`, `colony/BuildingPower`,** as the town's power is: once per world, for every charter. `Buildings.isAwake` asks it, `BuildingEvents.WOKE` is the one-time hook. Everything that shows a building is derived from the two power states, so a chunk that loads or a restart half way is drawn right.
- **A breaker stands outside the door, and a shutter fills the doorway.** The breaker is the gate's block. Its place, the doorway and the terminal inside are layout data, not colony anchors, so a colony built before them gets them at its next start (the same reasoning as ADR 0204).
- **A shut building's terminal refuses,** not only its door: a pod parked outside the wall reaches it.
- **The upgrade terminal sells each shut building's fuse** ($100 for the Pay Office). It refuses a fuse for an awake building and one the buyer already carries. A fuse is used up only when it wakes something, so a second copy stays in the pack. A fuse lost in a death or with a player who logs off is bought again.
- **The wares are split over three counters** ([mechanics](../design/mechanics.md#buildings-wake-by-fuse-and-the-company-store-2205-a)): the Company Store, the fuel pump and the repair station, which is never shut.
- **A world whose town was lit before loads with the Pay Office awake.** `BuildingPower` saves which buildings it has heard of. The first start that meets a new one, in a powered town, wakes it if its trade was open before it had a door (`openBefore`). A dark town starts with it shut.

## Considered options

- **Put the awake set in `TownPower` as version 3.** Rejected: a later building would need another version bump to tell an old lit world from a new one. The saved list of known buildings needs none, though it only ever decides for the Pay Office, in a world from before this change: a later building never stands in an existing town.
- **Sell the Store's wares at the repair station until the fuse is in, and move them then.** Rejected: the shop's place would change under the player with no story reason.
- **Lock only the door.** Rejected: a pod parked against the wall reaches the terminal inside.

## Consequences

- The Pay Office's note (N02) is behind the shutter until the building wakes.
- A crew in a new world buys explosives only after it buys the fuse. #2204 gives the fuse a source in the dig, and the door line changes with it.

## A town built before a building

A finished colony never gains a piece (ADR 0030). So the colony saves which buildings it was built with (`ColonySite` version 3; older saves count as holding the Pay Office), and `Buildings.stands` answers. A building that does not stand has no breaker, shutter or terminal and no lamps of its own, its fuse never turns up and is never sold, and nothing sends a player to it. What worked before it existed goes on working: an `openBefore` building that does not stand is awake while the town has power. One that is not `openBefore` needs a new world.

Its lamps follow its house. A site marked `house_before` in the layout had a house before it had a breaker: in a colony without the building, that house's lamps and glow are the town's, measured from the gate breaker and lit with it. A new house is not there to light.

## What a building needs

`BuildingTest.everyBuildingHasAllItsParts` walks `Building.values()` and fails on a missing one.

- A constant in `Building` (fuse price, `openBefore`) and its case in `terminal()`.
- A site in `tools/colony/town.py` (`SITES`): breaker, facing, doorway, terminal cell when it has a terminal. Its piece holds the shutter in the doorway, and at least one of its lights is tagged with it. `house_before` where the house stood before (`SITES`).
- Lang: `building.deepcharter.<id>`, `item.deepcharter.<id>_fuse`, `deepcharter.spec.item.<id>_fuse`, `message.deepcharter.building.<id>.shut`, `.carried`, `.woke` and `.found`, `message.deepcharter.fuse.not_yet.<id>`, `screen.deepcharter.upgrade.fuse.where.<id>`, `screen.deepcharter.upgrade.about.fuse.<id>`.
- The fuse's item model, `items/<id>_fuse.json`, and its line in `shipped-item-ids.txt`.
- Where its fuse turns up (`FuseFinds.where`), or its layer in `FuseSale.layerOf`.

A service a building adds to another building's terminal (#2206 and #2207 on the ore processor) checks `Buildings.isAwake` on the server itself: `Terminals` refuses only a terminal that stands inside a shut building.

## When a fuse is sold

A replacement is for sale once the fuse has turned up, or once the charter has gone past the layer it turns up in. A world without that layer sells it from its last layer on. A fuse in the last layer is sold only once it has turned up.
