---
status: accepted
---

# Nothing that works by itself closes the way up of a crew below

[#2743](https://github.com/pkeppeler/deepcharter/issues/2743): pods drill down and sideways and never up. With two pods in one shaft, the upper pod's liner bricked over the lava in and beside its floor, and the crew below was shut in until somebody broke the bricks on foot, beside lava. The coolant had the same fault: it sets lava to rock, and one block plugs a shaft two wide.

## Decision

The liner and the coolant ask one predicate, `PodLining.overACrew`. A crew is a pod with a player aboard, and what that pod has on its cable counts as the crew's box too. A cell stays open when:

- it is no lower than the box's feet and lies over it, at any height: a lid shuts the crew in however far up it is; or
- it is in the floor of the pod above and no lower than the feet of such a box, within 64 rows from the box's top and 32 blocks across, and the cell under it is open and no source of lava. A crew a few rows down and then aside has its tunnel level with that floor. A dug shaft has air or running lava there, so this finds the shaft of a crew that went down and then sideways. A lake of lava has a source there, and is lined as ever.

The liner lays no brick in such a cell. The coolant boils its lava off to air in place of rock, every time, so the hull holds while the rack lasts.

The four bricks that the lining key lays round a mouth against the Scabs (#931) ask it too: a side that is open only over a crew stays without one, and the pilot reads "Bricks left off: 1. Crew 12 m below: move off to line". While a side is left off, the key lays no ring there. The pod's own way out is [ADR 0330](0330-no-lining-shuts-the-way-its-own-pod-came-by.md)'s. What else the key lays, over lava and in the ring, stays the pilot's own choice. Whoever minds the pod (its pilot, or the operator alone aboard) is told what became of the lava and where the highest crew that keeps it open is, feet to feet: "Crew 34 m below: ..." when it is under the pod's feet, "Crew beside you: ..." when it is level with them or over them (#2785). There are two lines: the liner's "Crew 34 m below: lava left open. Lining by hand traps them", so that they do not take the liner for broken and line by hand, and the coolant's "Crew 34 m below: lava boiled off, not plugged. Move off", since waiting there costs the rack. Each line comes at most once in 30 seconds. The coolant's is never held back for the liner's, and the liner's is held back for 30 seconds after the coolant's. While a creature holds them a line goes to chat, past the creature's own line.

Amended 2026-12-29 ([#713](https://github.com/pkeppeler/deepcharter/issues/713)): the fitter's lava watch asks the predicate too. The key only starts it; it lays each brick by itself while the pilot drives ([ADR 0260](0260-a-rider-may-take-the-operators-seat-while-it-is-free-and-no-pod-is-left-to-fly-itself.md)). The fitter on watch reads the "left open" line as well as who minds the pod.

## Considered

- **Only the cells below the upper pod's feet.** The first rule. The protection lasted one ring: the pod sank, and the same cells were no longer below it.
- **A limit of 12 rows over the lower pod.** Two crews in one shaft are often 30 or 60 rows apart.
- **Boil a cell off once while the pod stands, then leave the lava.** It saved the rack from lava that flows back over a roof (38 quenches a minute from one source, on a tier 2 rack of 16), and wrecked the pod that stood there with 14 quenches left.
- **A pod with nobody aboard.** Covered as before: no player in a pod is shut in, lava would reach the parked pod, and its owner on foot can break a brick.

## Consequences

- The price: lava over a crew's pod stays open however high, beside the upper hull too. A skipped cell is not caught up later, when the crew has left.
- A source that flows back into such a cell drinks the coolant rack while the pod stands there.
- A pod with nobody aboard, beside running lava over a crew, drains its rack in about 25 seconds and can be a wreck soon after, where rock used to save it. Accepted, because it is rare: lava that was there before the crew came by has long been set.
- Each job asks once for the pods within 32 blocks across, at any depth, and the tow line's reach further across and above, for a wreck whose tug stands outside: one entity query, then arithmetic for each cell. Measured with four pods, 0.7 ms cold; with up to three, 14 to 40 microseconds warm, both before the query reached that much further.

Not covered:

- a shaft that lies beside the upper pod and leads off sideways below: its cells in the ring are over no pod and in no floor;
- a crew that went down and sideways more than 64 rows or 32 blocks from the upper pod's floor;
- a crew that has logged out: a lone pilot's pod leaves the world with them, so their empty shaft can be closed meanwhile;
- two sources of lava one over the other in a dug shaft, which read as a lake at the upper cell: it is lined;
- a crew that went down through a real lake and then sideways;
- a crew in a side tunnel level with the upper pod or higher, whose tunnel mouth the ring closes as the pod passes;
- a crewed pod's own coolant, which sets rock in the row over its own roof ([#2754](https://github.com/pkeppeler/deepcharter/issues/2754)).
