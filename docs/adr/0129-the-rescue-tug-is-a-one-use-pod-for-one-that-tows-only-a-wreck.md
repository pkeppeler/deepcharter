---
status: accepted
---

# The rescue tug is a one-use pod for one that tows only a wreck

Issue [#1627](https://github.com/pkeppeler/deepcharter/issues/1627): the user's decisions of 2026-11-27 and 2026-11-30, and the 1 x 2 footprint they picked on 2026-11-30. It sits beside [ADR 0117](0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md): a wreck keeps its owner's place, and a solo player needs a way to bring their own wreck home. It does not change [ADR 0104](0104-a-stranded-pod-is-the-players-to-get-home-and-the-company-sends-no-crew.md): the tug tows only a wreck, never a stranded pod that still works, and a player flies it on fuel they manage.

## Decision

- **A constrained pod, not a new vehicle.** The tug is a third chassis, `Chassis.TUG`, registered as `deepcharter:rescue_tug`. It uses the same `PodEntity`, movement, fuel, towing and wreck code as every pod. It has one seat and no drill: `PodDrill` refuses it and tells the pilot why. Its one kind of part is a fuel tank (`Chassis.takes`), up to tier 3. Every other part, a fitted unit or an upgrade purchase, is refused with a line, and so is a reserve tank. It is not in `Chassis.all()`, the working chassis; `Chassis.drawn()` adds it for its look and model.
- **Footprint.** The model is one block wide and two long, 1.9 blocks tall: an open tub for one seated pilot, whose head rises over the windscreen. The hitbox is square, 0.95 a side and 1.9 tall, because an entity's box is axis-aligned and does not turn with it, so no hitbox can be 1 x 2. The nose and the tail stand half a block past the hitbox. In a 2 x 2 shaft the whole model fits at any heading. In a 2-wide tunnel its corners graze the walls for a moment mid-turn, which is only visual. The bay spaces tugs 2 blocks apart. A true 1 x 2 shape (a multipart entity) was rejected by the user for its cost. The renderer poses one drill mount on every pod, so the tug's model has an empty one.
- **Fuel, as any pod.** The tug burns at the Mole's rates, shows FUEL and DEPTH as the Mole does, refuels at the pump or by hand, and strands when it runs dry, to be refuelled or towed home like any pod. Its tank is `TugTuning.tankShare` (0.7) of what the same fuel tank part gives a Mole: 7 L stock, 9.1 at tier 1 (the crafted unit), 11.9 at tier 2 ($500 at the upgrade terminal) and 15.4 at tier 3 ($1,250). The tiers are the Mole's own fuel tank ladder, with its prices. A tug with a stock tank reaches layer 1's floor and back with a minute to find the wreck. Tier 2 reaches layer 2's floor and tier 3 layer 3's (`RescueTugTest` measures the climb with a wreck in tow and holds the tiers to it).
- **Bought, one each, no place.** The hangar console sells it (`buy_tug`) for `HangarTuning.tugPrice`, $100, what a Mole restore costs. It stands in a free place in the bay, full, registered to the buyer's charter. It holds no Mole place and is no pod of the charter's count. Each member may have one tug out at a time, recorded in `HangarData` (version 3; versions 1 and 2 read as no tug out), so tugs cannot fill the bay and lock out a Mole. The record goes when the tug leaves the world for good. `/deepcharter hangar release` frees it as it frees a Mole place.
- **Wrecks only.** `PodTowing.refusal` refuses a tug with a pod that still works, so the tow cable and the tether both obey it: "A tug tows wrecks only: that pod still works". A towed wreck weighs a fixed `TugTuning.towLoad` (30, under a stock rotor's climb limit of 50) on a tug, whatever its hold, so no wreck pins a tug to the floor.
- **Docking uses it up.** A tug that has left the bay and lands back on its floor docks. Its pilot steps out and is told (one line with a wreck in tow, another without). What its hold and fuel slot carry drops in the bay, the wreck comes off the cable, and the tug is removed at the end of the tick. Wherever a tug can dock, a wreck on its cable is within the console's reach (`Hangar.farthestDockedWreck`, held by a test), so the console restores it. A tug that has not yet left the bay never docks, so climbing in and out does not lose it. Whether it has left is a saved attachment, `deepcharter:tug` (version 1). Unreadable, it reads as never launched: such a tug never docks, but still flies, refuels and can be lost.
- **Lost, not wrecked.** At hull 0 the tug is removed and leaves no wreck. Its crew meet a wrecked pod's crew's fate, but with no wreck to hold their packs, what they carry drops where they fall, as does what the tug's hold and fuel slot held. A wreck it towed comes off the cable.

## Considered options

- **A fuel reserve the tug never burns, and a hold at the depth it can climb back from.** Built first and reversed by the user (2026-11-30): the tug manages fuel as any pod does.
- **A tug that takes no parts.** Reversed by the user: its tanks are tiered, so a tug reaches deeper as the charter grows.
- **A tug that tows any pod.** Rejected by the user: it would be a paid rescue of a stranded pod, which ADR 0104 rules out.
- **Keeping tugs out of the Mole places instead of one each.** Rejected: a tug a player parks still stands on a place, and the bay has no other room.

## Consequences

- A solo player can fetch their own wreck: $100, a tow cable, the bores they dug, and a tank big enough for the depth.
- A tug that runs dry is the pilot's to get home, as a Mole is. A member whose tug is stranded deep cannot buy another until it docks or is lost.
- `TugTuning` and the fuel tank ladder are the knobs; `RescueTugTest` and `RescueTugHangarTest` hold them.
