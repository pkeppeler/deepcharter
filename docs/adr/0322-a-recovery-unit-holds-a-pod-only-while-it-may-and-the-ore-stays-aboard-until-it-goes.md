---
status: accepted
---

# A Recovery unit holds a pod only while it may, and the ore stays aboard until it goes

[#930](https://github.com/pkeppeler/deepcharter/issues/930): in act 3 the Company sends machines that clamp a pod below its authorised depth, draw off its ore and bill the charter. A thing that acts by itself may not close a crew's way up, leave a pod without the fuel to get home, or lose ore that nobody saw go.

## Decision

- **It comes through open space, and only by a way of 36 cells or more.** A search runs out from the hull ring by ring, each cell once, to 96 steps and 4,000 cells, and the unit starts at the nearest cell 36 steps off or more that is out of everybody's sight. If the search runs out of cells before its budget, that was all the room there is. If it stops at the budget, as in a wide hall, it goes on outward for 4,000 cells more. An outward way may wind, so its length proves nothing. There the start has to be 36 steps off along the axes. No way leads out of the layer or over the top of the world. At its 3 blocks a second 36 cells are the 12 s of notice, so it is on its way for the whole of the warning and never waits in the dark by the pod. The first draft took 10 cells and fell back to the nearest cell there was. Then a unit could appear inside a pocket that the crew had shut, and a lid was no answer. A shut pocket with more than 36 cells of way still counts as open: it comes from the far end.
- **What has no collision shape does not stop it.** A sign, a rail or a plant is no wall. A lid is, and so is a light tower's light. It looks at each cell before it steps in, and searches again where the way has closed. After a search that found nothing it waits twice as long, up to 8 s, because each one can read 8,000 cells. An approach ends 90 s after the chime, however the pod moves.
- **The pod stands, and burns, bores and loses nothing.** It has no pilot while it is held, and only the drill keys are read: they cut the clamp. The ore in the hose stays in the hold until the unit lets go, so a crash, a logout or an unloaded chunk costs nothing. Nothing of it is saved.
- **It holds only what it may still come to.** Every reason that keeps one away is asked again as it clamps and once a second while it holds: a wreck, no power, no charter, a tower's light, another crew within 12 rows below. Then it lets go and takes nothing. A hold or a pack that is emptied ends no hold: the hose takes what is there when its time comes. An empty pod is the exception while it holds: getting out stops the siphon and not the 30 s, or hopping out would answer every visit. An empty pod is not clamped, though, so getting out during the notice does avoid one. It costs the crew the same half minute, on foot, beside lava. It stays so.
- **A cable frees a pod as the arm does,** with what is in the hose. **A pod moved more than 2 blocks is not pulled back,** so a teleporter is a way out. The unit's tick and the pod's both ask this before either puts anything in its place, so the order of the listeners does not matter.
- **One hold at a time.** `PodHolds` is where each thing that takes a pod says that it has one: the Hush, the Undertow's coils, a Tally on the hatch, a Recovery unit. A unit gives way to all the others. A limpet is no hold.
- **A blast that reaches the held pod breaks the unit,** wherever on the hull it sits. The rule is the reach at which a blast costs hull.
- **The fee is billed when the unit has got away,** 10 s after it let go. Until then it can be broken and the ore won back, and then there is nothing to bill or to refund. A unit that is gone by an unload or a stop bills nothing. The fee is $1,000 or what the account has, and is never owed. The receipt names what was taken, and goes to everybody it robbed, wherever they are by then, but for one who has left the game. One that is killed or cleared away as it leaves drops the ore where it was.
- **A person on foot is shackled for 8 s at most, and never to their harm.** The unit takes no hold of anybody with less than half of their suit or breath left, and lets go of one who comes to that or is hurt. It takes two loose ores at most, and their own charter pays. The shackle is a modifier on speed and jump that is never saved. Each server tick takes it off everybody whose unit is gone or stands in a chunk that does not tick, going by the modifier and not by a record of units. The game narrows the field of view of a slow player, so a client mixin on `AbstractClientPlayer.getFieldOfViewModifier` leaves this one modifier out.
- **Act 3 is the Chairman's first notice in the charter's list of messages,** and the authorised area ends at the floor of layer 5. Neither is a state of its own: the first is saved already, the second follows from the level, on both sides. The line never moves.

## Rejected

- **An outward search alone.** Its steps are not a distance: in a small shut room it can wind for 36 steps, and a unit would start inside.
- **The ore on the unit from the first click.** Anything that removes the unit would then lose ore or have to give it back.
- **To push the pod back after its pilot has moved it.** The pod turned and drove for a tick each tick, and a teleport or a cable was undone.
- **To clear the grip in the unit's `remove()` alone.** An unloading chunk does not call it.
