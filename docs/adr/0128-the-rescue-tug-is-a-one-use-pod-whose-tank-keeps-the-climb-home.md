---
status: accepted
---

# The rescue tug is a one-use pod whose tank keeps the climb home

Issue [#1627](https://github.com/pkeppeler/deepcharter/issues/1627), user decisions of 2026-11-27 and 2026-11-30, and the footprint the user picked on 2026-11-30. It sits beside [ADR 0117](0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md): a wreck keeps its owner's place, and a solo player needs a way to bring their own wreck home. It does not change [ADR 0104](0104-a-stranded-pod-is-the-players-to-get-home-and-the-company-sends-no-crew.md): the tug tows only a wreck, never a stranded pod that still works, and a player flies it.

## Decision

- **A constrained pod, not a new vehicle.** The tug is a third chassis, `Chassis.TUG`, registered as `deepcharter:rescue_tug`, on the same `PodEntity`, movement, fuel, towing and wreck code as every pod. It has one seat, a part cap of 0 (it takes no parts, no reserve tank and no fitted unit), and no drill: `PodDrill` refuses it and tells the pilot why. It is not in `Chassis.all()`, the working chassis; `Chassis.drawn()` adds it for its look and model.
- **Footprint.** The model is one block wide and two long, 1.9 blocks tall, an open tub for one seated pilot whose head rises over the windscreen. The hitbox is square, 0.95 a side and 1.9 tall, because an entity's box is axis-aligned and does not turn with it: no hitbox can be 1 x 2. The nose and the tail stand half a block past the hitbox. In a 2 x 2 shaft the whole model fits at any heading; in a 2-wide tunnel its corners graze the walls for a moment mid-turn, which is visual only. The bay spaces tugs 2 blocks apart, the bore width plus the bay's gap. A true 1 x 2 shape (a multipart entity) was rejected by the user for its cost.
- **Bought, one use, no place.** The hangar console sells it (`buy_tug`) for `HangarTuning.tugPrice`, $100, what a Mole restore costs. It stands in a free place in the bay, full, registered to the buyer's charter. It holds no Mole place and is no pod of the charter's count, so any member may buy one whatever their Mole's state. A tug that has left the bay and lands back on its floor docks: its pilot steps out, the wreck it tows comes off the cable by the console, and the tug is gone. A tug that has not yet left the bay never docks, so climbing in and out does not lose it. Whether it has left is a saved attachment (`deepcharter:tug`, version 1), so a restart mid-trip still docks it.
- **Wrecks only.** On foot with a tow cable, the tug is picked first and the wreck second, as for any tow (#1605). A tug picked to tow a pod that still works is refused: "A tug tows wrecks only: that pod still works". A towed wreck weighs on a tug at one fixed load, `TugTuning.towLoad` (30, under a stock rotor's climb limit of 50), whatever its hold or its crew's stores, so no wreck pins a tug to the floor.
- **Lost, not wrecked.** At hull 0 the tug is removed, with no wreck. Its crew meet a wrecked pod's crew's fate, but with no wreck to hold their packs, what they carry drops where they fall. A wreck it towed comes off the cable where it hangs.
- **The tank keeps the climb home.** The tug burns at the Mole's rates. Its reserve at a depth is `TugTuning.reserveLitres`: the climb from that depth to sea level and a margin of 48 blocks above it, each block at the litres a climb at the rotor's top speed burns, times 1.5. The tug never burns below its reserve where it is (`PodFuel` clamps the burn and `PodFuel.drain`), and it is held from sinking deeper than its fuel keeps the climb home for (`PodTug.holdDepth`, after each tick, with a line to the pilot). A climb lowers the reserve faster than it burns fuel, so the fuel never falls under it, and the margin keeps the tank from emptying: a tug is never stranded. Its tank, `TugTuning.tankLitres`, is the reserve of the campaign world's deepest floor and 300 seconds of driving, about 18.8 litres against the Mole's 10. The cockpit's DEPTH tab reads RANGE on a tug: its depth over the deepest its fuel keeps the climb home from.

## Considered options

- **A sealed tank sized for the deepest round trip, and nothing else.** Rejected: an idle pilot or a long drive could still burn it dry, so it is no guarantee.
- **Fuelled at purchase from the pump for the trip asked.** Rejected: the player does not know the wreck's depth to the block, and it adds a choice to a rescue.
- **No fuel at all.** Rejected by the brief: the range must be a number on the cockpit, not hidden.
- **A tug that tows any pod.** Rejected by the user: it would be a paid rescue of a stranded pod, which ADR 0104 rules out.

## Consequences

- A solo player can always fetch their own wreck: $100, a tow cable, and the bores they dug.
- The tug cannot reach a wreck below a floor its bores do not reach, and a pilot who wastes the tank by flying up and down stops shallower: the RANGE tab shows it, and the reserve still brings them home.
- `TugTuning` is the knob; `RescueTugTest` measures the climb burn under tow against the reserve, the reserve held while idling, and the hold at the range, and `RescueTugHangarTest` the purchase and the dock.
