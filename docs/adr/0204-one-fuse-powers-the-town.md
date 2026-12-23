---
status: accepted
---

# One fuse powers the town

Issue [#2198](https://github.com/pkeppeler/deepcharter/issues/2198), part of the opening redesign ([ADR 0200](0200-no-craft-stands-before-the-first-upgrade.md)). Replaces the repair chain of [ADR 0014](0014-terminal-repair-is-one-world-wide-chain.md).

## Decision

- **Power is one world-wide `SavedData`, `terminal/TownPower`:** on or off, and the game time it went on. A terminal type either needs it or is always online. There are no parts, no order and no repair screen: a dead terminal refuses with a line naming the breaker.
- **It keeps the file of the repair state** (`deepcharter:terminals`), as version 2. A version 1 file with any terminal repaired (every part of it in) loads with the power on and the whole town lit. Parts inserted into a terminal that was never finished are dropped: the fuse that replaces them is free. A crafted part a player still holds reads as one of the metals it was made from, because a saved id that stops reading would make its whole hold unreadable.
- **The town's look is derived, not stored.** `colony/TownLights` lights a block when the power is on and the light has had time to reach it from the breaker. A relog, an unloaded chunk or a restart half way through needs no extra state: a loading chunk is drawn again from the power. The layout names every switched block (`tools/colony/town.py`), so nothing a player built is touched.
- **One lamp burns without it** ([#2223](https://github.com/pkeppeler/deepcharter/issues/2223)): the Continuity Office's battery lamp inside its west door, left off the switched list, so the player who starts in that room can see it. Every other dark room stays dark. A colony built dark before this never lights it, the fuse included: only new worlds get the lamp.
- **The gate's own lamp burns without it too** ([#2253](https://github.com/pkeppeler/deepcharter/issues/2253)): the breaker and the fuse box stand on the outer face of the west gate beside the road, against a wing of luminous paint, with a battery lamp over the breaker, so a player sees them from the road before the gate, in a dark town, on foot or in a pod. The road between the posts stays clear for the widest pod. The unlit street lamp that stood by the road's south verge there is gone from new worlds, because it hid the breaker; the layout lists it as retired, so a colony that has it still sees it switched. Only new worlds get the wing and the lamp. A colony built before keeps its breaker where it stood, behind the gate, and no second one is stood.
- **The breaker and the fuse box are not colony anchors.** A colony saves every anchor and is unreadable without one, so a new anchor would break old worlds. They stand at offsets from the pad's centre that the layout names, and a colony built before them gets them at its next start.
- **The fuse box hands out a fuse to anyone who carries none while the power is off.** That is the whole way back from a lost fuse until the Haul Road gives the fuse a home (#2200).
- **Putting the fuse in takes a charter,** so the handbook step has someone to go to. The power-on pays no bonus: no cash comes before the first dig.
- **No monster needs keeping out of the dark town:** no surface biome lists one ([ADR 0036](0036-the-surface-is-generated-from-data-by-a-replaced-overworld-dimension.md)).

## Considered options

- **Keep the repair state and give each terminal a one-part recipe of the fuse.** Rejected: it keeps the order, the screen and the per-terminal state for one switch.
- **Save which lamps are lit.** Rejected: it can disagree with the power after a crash, and every chunk that was unloaded at the time would need catching up.
- **Leave the dim glow of the dark rooms on.** Rejected: it lit windows in a town that has no power.
