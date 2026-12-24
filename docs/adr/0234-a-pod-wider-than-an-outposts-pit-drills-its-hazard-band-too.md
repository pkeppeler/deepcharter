---
status: accepted
---

# A pod wider than an outpost's pit drills its hazard band too

[#2355](https://github.com/pkeppeler/deepcharter/issues/2355): the Badger bores 4 x 4, an outpost's pit is 3 x 3, and the rest of the floor is Company plate that no drill takes. A Badger that came down through the hatch could not go on.

## Decision

- **The rule is in the drill, not in the hall.** `OutpostFloor.opensFor` lets a downward slab take the hazard band of a recorded outpost when the slab covers the whole pit and reaches no further than the band. `PodDrill` asks it. The kit builds what it always built.
- **The band is painted again round the hole**, on the footing it now borders.
- **A pad plate on the band keeps the floor under it**, and no new plate is set there.

## Considered options

- **Widen the pit in the kit.** Rejected: the halls that stand would need a rebuild over what players put on their floors, every hall would have a pit wider than a Mole or a Prospector needs, and in layer 3 more of the floor would leak.
- **Close the hole behind the pod.** Rejected: no pod bores up, so a Badger could not come home.

## Consequences

- An outpost of any age works, with no change to its record or its blocks until a Badger drills.
- A chassis up to 5 wide passes by the same rule. A wider one does not fit the hatch.
- The hole is 4 x 4, and 5 x 5 once a second Badger comes down at the other offset. A pad arrival looks over the whole hall for its spot, and as a second choice a pod rests partly over the way down ([mechanics.md](../design/mechanics.md#a-badger-through-an-outpost-2355-a)).
