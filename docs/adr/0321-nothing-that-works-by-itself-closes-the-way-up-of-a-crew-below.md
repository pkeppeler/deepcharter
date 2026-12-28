---
status: accepted
---

# Nothing that works by itself closes the way up of a crew below

[#2743](https://github.com/pkeppeler/deepcharter/issues/2743): pods drill down and sideways and never up. With two pods in one shaft, the upper pod's liner bricked over the lava in and beside its floor, and the crew below was shut in until somebody broke the bricks on foot, beside lava. The coolant had the same fault: it sets lava to rock, and one block plugs a shaft two wide.

## Decision

The liner and the coolant ask one predicate, `PodLining.overACrew`. A crew is a pod with a player aboard. A cell stays open when:

- it lies over a crewed pod, at any row up to 12 rows, to the top of the lower pod; or
- it is in the floor of the pod above, a crewed pod is below (the same 12 rows) and within 12 blocks across, and the cell under it is open and no source of lava. A dug shaft has air or running lava there, so this finds the shaft of a crew that went down and then sideways. A lake of lava has a source there, and is lined as ever.

The liner lays no brick in such a cell. The coolant boils its lava off to air in place of rock, so the hull is still spared. While the pod stands still it does that once for a cell: lava that is back there is left, since a source two blocks out can flow back over a roof for ever. Measured on a tier 2 rack of 16 quenches, such a source took 38 quenches a minute.

The lining key stays the pilot's own choice. Whoever flies is told once in 30 seconds when lava is left ("Crew below: lava left open. Lining by hand shuts them in"), so that they do not take the liner for broken and line by hand. While a creature holds them the line goes to chat, past the creature's own line.

## Considered

- **Only the cells below the upper pod's feet.** The first rule. The protection lasted one ring: the pod sank, and the same cells were no longer below it.
- **A pod with nobody aboard.** Covered as before: nobody is shut in, lava would reach the parked pod, and its owner on foot can break a brick.

## Consequences

- The price: lava beside the upper hull inside the lower shaft stays open too. A skipped cell is not caught up later, when the crew has left.
- While the pod stands still over such a cell, lava that comes back burns the hull as lava does.
- Not covered: a shaft that lies beside the upper pod and leads off sideways below. Its cells in the ring are over no pod and in no floor.
