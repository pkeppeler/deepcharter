---
status: accepted
---

# A pod pushes through Scab crust where its drill cannot reach

A drill bores down and ahead, never up. Crust over a shaft ([ADR 0317](0317-scab-crust-closes-only-rows-a-crewed-drill-just-bored-and-crumbles-by-itself.md)) that only a drill could open would keep the pod under it until the pilot got out and dug, or it crumbled.

## Decision

- **A pod that climbs or backs into crust breaks the row it leans on** (`PodCrustPush`), 1.5 s for a fresh row and 2 s for a cold one, up to twice that with all the load it can climb with. It is the way home that they close, so a full hold makes it dearer. Letting go for longer than a second starts the row over; a shorter rest loses nothing.
- **Ahead and below the drill does it,** as any block. The rescue tug has none, so it goes through every way, and sinks through crust it stands on.
- **Fresh crust costs 3% of the full hull a row,** times the radiator's ratio. A heat shield's bricks soak it as they soak lava, and only what the pod would else pay: none burn for a hull that is at its last 5%. **It never takes the last 5%:** crust is a delay and a bill, never what wrecks a pod.
- **Coolant saves the hull from a fresh row,** 2 quenches whatever its width, only for what a heat shield would let past, and only while half the rack stays: it is first of all what keeps a pod out of lava.
- **A pod with a tow opens the width of the widest on its cable,** or a tug would come up through a lid and leave the wreck under it.
- **It reads the pod after its own move,** through `PodEvents.AFTER_TICK`. `PodMovement` is unchanged, and a pushing rotor burns what a climbing one burns.

## Rejected

- **A drill that works upward for crust only.** Pilots would try it on rock, and learn the wrong rule.
- **Crust with no collision overhead.** Then nothing is closed.
- **Damage by the second while the pod touches it.** A pilot who hesitates under a lid would pay more than one who drives on, for a rule nobody can see.

## Consequences

- A pod too heavy to climb cannot push up either. It has to shed load first, as it does without crust.
- A pod with no fuel waits for the crust to crumble, or its crew opens it by hand.
