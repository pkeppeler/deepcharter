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

## Amended by #2743: the liner closes no crew's way out

Lava in the floor over a crewed pod up to 12 blocks below stays, and no brick goes into that pod's own shaft where it lies half beside, for the automatic liner. A pilot who lines by hand decides for themselves. Pods never drill up, so those bricks would shut the crew below in. A pod with nobody aboard is covered as before: nobody is shut in, lava would reach the parked pod, and an owner on foot can break a brick.
