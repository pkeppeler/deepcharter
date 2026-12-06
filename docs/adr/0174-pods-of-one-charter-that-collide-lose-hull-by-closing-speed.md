---
status: accepted
---

# Pods of one charter that collide lose hull by closing speed

Issue #1660. At the friends playtest a player asked that pods meeting in mid-air should be wrecked, and the operator wanted it so that a crew sharing one bore keeps a traffic rule. The user decided (2026-11-28): two pods of the same charter that collide take hull damage by their closing speed, a hard enough impact can kill, with no cap, and pods of different charters never damage each other, so SPEC section 6's no-PvP rule between charters stands.

Amended by #2011: each pod is swept along its own move, and a pod set down after its own move starts the tick where it ends (see [Amended, 2026-12-06 (#2011)](#amended-2026-12-06-2011-each-pod-is-swept-along-its-own-move)).

## Decision

- **Who can hurt whom.** Only two pods of the same live charter. A pod that is unowned, or whose owner is dormant or gone, is anyone's (`PodComponents.ownerCharter`), so it belongs to no charter and neither hurts nor is hurt; components the build cannot read leave the owner unknown, which counts the same. A wreck is skipped both ways. A tug and the pods on its cables never hurt each other, nor do two pods on one tug's cables, since the lines drag them into each other.
- **The hard landing's curve.** Each pod loses `HardLanding.hullDamage(stats, closingSpeed)`: free up to `hardLandingSpeed` (14 blocks a second), then `hullDamagePerSpeed` (3.5 hull for each block a second over), by its own stats. One safe speed for both hazards, which the SINK gauge already shows. No cap: a free fall onto a crewmate's pod wrecks both, and their crews die through the wreck rule, as a free fall onto rock does.
- **Closing speed, once per contact.** `PodCollisions` notes each pod that ticks and, at the end of its level's tick, sweeps each pair along each pod's own move this tick to its position now. A pair hits only when the boxes start apart and meet during the tick, so a long overlap costs once, and a pod put down overlapping another costs nothing. The speed is the difference of the two pods' velocities along the face they met on, taken before blocks cut the move short; a towed pod has none of its own. A pod set down inside the tick after its own move (a tow step, a rock escape, a slot, all `setPos`) starts the tick where it ends, moved zero and with no velocity (amended, #2011, below).
- **Pods stay passable.** The hit is hull, the crash sound and an action-bar line for each seated player with the closing speed against the safe one; neither pod is stopped. A hit on an empty pod, or one that wrecks a pod, is also told to the charter's online members in chat. Solid pods would change towing, hangar slots and the tug's dock.

## Consequences

- A crew sharing a bore has to coordinate: down one side, up the other, or one pod at a time. Head-on driving at the stock 4 blocks a second is free; two pods sprinting head on lose 7 hull each.
- Griefing between charters is impossible by construction; griefing inside a charter is the charter's own business, as its shared money is.
- A pod docking beside a parked pod in the hangar at drive speed is under the threshold and costs nothing.
- A future landing-skid part that raises `hardLandingSpeed` softens collisions too. If that is unwanted, collisions get their own tuning then.

## Amended, 2026-12-06 (#2011): each pod is swept along its own move

The rule above first swept each pod from where it was when the tick began and counted its move only as far as its own velocity, reading the rest as a placement. A pod set down inside the tick was then swept from its end less its velocity, a place it never occupied, so a fast pod set down beside or into a crewmate could be charged a hit at its full speed. Now `PodMovement` records each pod's own move (`OwnMove`: its velocity, where it began and ended, and the tick), and `PodCollisions` sweeps that move. A pod that is towed, did not move this tick, or no longer sits where its own move ended was set down: it moved zero and its velocity counts as zero, so it cannot be charged a meeting it did not drive into, while a crewmate that drives into it still meets it at its own speed. A placement before the pod's own move only shifts where that move starts. The towed pod's zero velocity stays: a third pod's hit on a tow is charged off by at most the tow's speed, low head-on and high when overtaking (mechanics.md, Pod collisions).
