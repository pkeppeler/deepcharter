---
status: accepted
---

# A rider may take the operator's seat while it is free, and no pod is left to fly itself

Issue [#923](https://github.com/pkeppeler/deepcharter/issues/923). Changes what [ADR 0127](0127-riders-sit-in-a-tub-on-seat-bones-and-the-prospectors-crew-sit-side-by-side.md) and #1088 took for granted: that a seat is a rider's place in the boarding order.

## Context

The operator's seat was the third aboard's, so its launcher needed three players. Most crews are one or two. Vanilla has no change of seat to copy: a boat's riders keep the order they boarded in.

## Decision

- **The operator's seat can be chosen.** The pod screen has a button for it. The rider who takes it holds that seat; everyone else holds the pilot's and the navigator's in their order. So two players are a pilot and an operator, and who boards a pod whose only rider is at the launcher pilots it.
- **Coming back takes nobody's seat.** A rider who leaves the launcher goes last in the order: the controls if nobody holds them, otherwise the navigator's seat.
- **No pod is left to fly itself.** A pilot may leave the controls in flight only when another player aboard takes them; alone, only while the pod is at rest. A lone operator whose pod loses its floor is back at the controls on that tick, and is told.
- **Whoever becomes the pilot by someone else's move is told,** with a sound, and so is the operator.
- **A lone operator minds the pod.** `PodSeats.onWatch` is the pilot, or with nobody at the controls the operator alone aboard. The gauges, the alarms and the lines about the hull go to them.
- **The server holds it in the seat assignment** (`PodSeats`), which clients already read. It is not saved: a loaded pod seats its riders in boarding order, and a lone rider is its pilot.
- **`PodEntity` changes in three places,** which the M2 rules otherwise freeze: `getControllingPassenger` asks for the pilot's seat and not the first passenger, a rider is placed by seat, and a rider's own use click passes through the pod to the item in hand. With a seat free it was taken as boarding again, so a lone pilot of a Prospector or a Badger could use no item from the seat. Nothing else in the entity knows of it.

## Considered

- **A key.** Refused: a change of seat is rare, and the inventory key already opens the pod's screen from every seat.
- **Firing from the pilot's seat.** Then the third seat has nothing of its own, and the aim and the drive want the same mouse and hands.
- **Moving the rider in the passenger list.** Vanilla puts a player who boards before any creature and has no call to reorder, and a lone rider would still be first in the list.

## Consequences

- Code that means "a person is aboard" asks for the first passenger, and code that means "someone flies it" asks for the controlling one, and code that tells someone about the pod asks `onWatch`. After this they differ.

## Amended by #713: a fourth seat, the fitter's

A chassis with four seats has a fitter's seat past the operator's. No pod in the game has one until the Crawler; the tests run on a four-seat chassis of the test mod. One thing here is for every pod with a work seat, the Badger and the Hauler too: the line that nobody flies.

**What the fitter does.** They work the brick press while the pod drives, drills, falls or hangs on a tow cable, and they cover lava as the pod meets it (`PodFitter`): the lining key starts and ends the watch, a brick goes over each lava cell in reach and over the open cells beside it, and the pod is not held still. They build no whole ring: that is still the pilot's, with the pod at rest. **The watch never lays a lid,** not even with lava over the roof, as the automatic liner never does: no drill goes up, so a lid shuts the pilot in. From lava above, a crew climbs out, or the fitter ends the watch and the pilot lines at rest, lid and all. They learn it from the readouts: LAVA ABOVE: NOT COVERED for whoever minds the pod, LAVA ABOVE: LEFT OPEN on the fitter's panel, ahead of what else the watch does and for two seconds after. **Nor does it close another way out.** The watch leaves the way up of a crew below open by the rule of the automatic liner and the coolant ([ADR 0321](0321-nothing-that-works-by-itself-closes-the-way-up-of-a-crew-below.md)), and its fitter reads the liner's line about it. Beside a pod in the air, the open cells of a passage as wide and tall as the bore stay open, since no drill works from the air; lava in it is covered. **A cracked brick that holds lava back is lava to the watch** ([ADR 0316](0316-strain-on-a-lining-counts-on-the-crewed-pod-beside-it.md)): it is laid again at its hairline, for one brick. So a crew that keeps a watch and has brick is not warned of cracks at all. A pilot who lines by hand decides for themselves. One person lines at a time. A lone pilot has all they had before.

**What they see.** A panel where the operator's stands (`FitterHud`): the brick in the rack and their pack, the spoil, what they are at, and what to press. Whoever minds the pod reads FITTER ON LAVA WATCH in the pod's readout for as long as the watch is on, and FITTER COVERS LAVA while bricks go down and two seconds after; when it goes, the watch is over. The pod screen has a button for each work seat.

**Who sits where.** The operator's and the fitter's seats are the work seats. `PodSeats.State.chosen` names who holds one by choice; everyone else fills the seats left, in their order. The cases, each with a test in `FitterSeatTest`:

| Case | What happens |
|---|---|
| One to four board | Pilot, navigator, operator, fitter, in that order |
| A rider takes a free work seat | They hold it. If they flew, the next in order flies. Nobody else moves: a third aboard who sat at the launcher by boarding order keeps it |
| The operator takes the fitter's seat, or the fitter the operator's | They go straight there, and the work seat they left is free |
| A rider leaves a work seat | The controls if nobody holds them, else the navigator's seat, else they are refused and stay |
| Two press for one work seat in the same tick | The first press has it; the second stays where they sat and is told it is taken |
| One boards in the tick another takes the seat they would get | The boarder gets the seat that is left |
| A pilot in flight presses for a work seat | Only if a player not at a work seat takes the controls, as before |
| The pilot gets off | The next not at a chosen work seat flies. Riders who hold a work seat only by boarding order move up, as before, but for a fitter at work: starting the press or the watch from that seat makes it their choice |
| The pilot gets off a pod at rest and everyone left is at a work seat | Nobody flies. Each rider is told so, with a sound, and how to take over, the first three times it happens to them in a world; after that the seat button says it alone, since a pilot hops out at nearly every stop. The first who presses their seat's button has the controls |
| Only work seats are manned and the pod falls | The first in order is back at the controls, and the other keeps their work seat |
| Whoever presses gets off, dies or logs out | The batch ends. Bricks made stay in the rack, the rest stays spoil |
| Someone else gets off while the fitter presses | The batch goes on |
| Whoever presses changes seats | Into the fitter's seat, the batch goes on and the pod may move. Out of it, the batch goes on only if the pod has stood still since it began |

Considered: moving nobody up when the pilot gets off, on any pod. Refused: it changes the Badger and the Hauler, whose operator moves up today, and #713 is to change no shipped pod.
