---
status: accepted
---

# Pods of one charter that collide lose hull by closing speed

Issue #1660. At the friends playtest a player asked that pods meeting in mid-air should be wrecked, and the operator wanted it so that a crew sharing one bore keeps a traffic rule. The user decided (2026-11-28): two pods of the same charter that collide take hull damage by their closing speed, a hard enough impact can kill, with no cap, and pods of different charters never damage each other, so SPEC section 6's no-PvP rule between charters stands.

## Decision

- **Who can hurt whom.** Only two pods of the same live charter. A pod that is unowned, or whose owner is dormant or gone, is anyone's (`PodComponents.ownerCharter`), so it belongs to no charter and neither hurts nor is hurt; components the build cannot read leave the owner unknown, which counts the same. A wreck is skipped both ways. A tug and the pods on its cables never hurt each other, nor do two pods on one tug's cables, since the lines drag them into each other.
- **The hard landing's curve.** Each pod loses `HardLanding.hullDamage(stats, closingSpeed)`: free up to `hardLandingSpeed` (14 blocks a second), then `hullDamagePerSpeed` (3.5 hull for each block a second over), by its own stats. One safe speed for both hazards, which the SINK gauge already shows. No cap: a free fall onto a crewmate's pod wrecks both, and their crews die through the wreck rule, as a free fall onto rock does.
- **Closing speed, once per contact.** `PodCollisions` notes each pod that ticks and, at the end of its level's tick, sweeps each pair from their positions at the tick's start to their positions now. A pair hits only when the boxes start apart and meet during the tick, so a long overlap costs once, and a pod put down overlapping another costs nothing. The speed is the difference of the two pods' velocities along the face they met on, taken before blocks cut the move short; a towed pod has none of its own. A pod's move counts only as far as its own velocity, since blocks only shorten a move: the rest was a placement inside the tick (a tow step, a rock escape, a slot), which `setPos` makes without moving the tick's start. (Amended 2026-12-06, #2011: each pod is swept along its own move this tick, and a pod set down after its own move starts the tick where it ends, so it cannot be charged a meeting it did not drive into; mechanics.md, Pod collisions.)
- **Pods stay passable.** The hit is hull, the crash sound and an action-bar line for each seated player with the closing speed against the safe one; neither pod is stopped. A hit on an empty pod, or one that wrecks a pod, is also told to the charter's online members in chat. Solid pods would change towing, hangar slots and the tug's dock.

## Consequences

- A crew sharing a bore has to coordinate: down one side, up the other, or one pod at a time. Head-on driving at the stock 4 blocks a second is free; two pods sprinting head on lose 7 hull each.
- Griefing between charters is impossible by construction; griefing inside a charter is the charter's own business, as its shared money is.
- A pod docking beside a parked pod in the hangar at drive speed is under the threshold and costs nothing.
- A future landing-skid part that raises `hardLandingSpeed` softens collisions too. If that is unwanted, collisions get their own tuning then.
