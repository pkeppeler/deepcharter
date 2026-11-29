---
status: accepted
---

# Riders sit in a tub on seat bones, and the Prospector's crew sit side by side

Amends [ADR 0040](0040-a-pod-look-is-a-file-per-chassis-and-the-drill-tier-picks-the-cutter.md) (the cabs and the Prospector's look) and the seat height of [ADR 0043](0043-the-mole-is-tall-for-an-upright-pilot-and-the-ladder-is-the-bore-width.md). Issues #1683 and #1684, both the user's decisions at the friends playtest (2026-11-27): a seated player did not look seated, because the hull cut through the chest, and the Prospector's two crew sit side by side, not one behind the other.

## Decision

- **The hull under the sill is a tub.** A seated player's hips are 11.25 pixels above its feet, its body rises 11.25 more and its head 7.5 more, and its legs run forward from the hips. With the feet on the pod's floor, the solid hull from 13 to the sill at 17 ran through the body. Now the lower hull stops at the cab's floor (13 pixels), and a rim, a dash at the front and the back of the tub rise from it to the sill. The rider's feet are 2.5 pixels up (`PodRegistry.SEAT_FEET`), so its hips rest on the floor, its head is in the window band under the roof, and the seat sits far enough back that the legs end under the dash. The seat back drops to the floor and stops under the head.
- **The seats are bones of the model.** Each model has a `seat_<role>` bone per seat, pilot first, with no cubes; its pivot is where the seated rider's feet are. The offsets stay Java (a dedicated server has no models), and `PodSeatsClientTest` holds each passenger attachment to its bone, so a new chassis or skin cannot move its cab off its seats. `seat` is a bone word with the `FIXED` role.
- **Seats now.** The Mole's pilot sits on the middle line 9 pixels back of the pod's middle (was 5). The Prospector's pilot sits 7.5 pixels to the left and the navigator 7.5 to the right, both 10 back (were 3.5 and 14.5, in tandem).
- **The Prospector's cab is one wide cab.** One windscreen across both seats, split by a pillar between them (the two pillars in front of a lone pilot are gone), two side windows a side as before, a seat back and a roof hatch over each seat.
- **A rider steps out on its own side.** Vanilla puts a dismounting rider on top of the vehicle's box, which for a pod is the roof. `PodEntity.getDismountLocationForPassenger` (`PodDismount`) tries the ground beside the pod instead: on the rider's own seat's side first (the pilot's left, the navigator's right; the Mole's pilot, on the middle line, the left), then the other side, then behind, each within a block up or down and clear of the pod's box. A spot is refused, as vanilla's safe dismount refuses one, when the block at the feet or the floor under them is one the rider takes harm from (lava, fire, magma, cactus), or the feet stand in a fluid. Only when no spot is left, as in a bore the pod fills or with lava all round, does the rider climb out on the roof as before. `PodDismountTest` holds each seat of both chassis to it, the hazards, and the roof.
- **The test holds the whole rider.** `PodSeatsClientTest` now fails when a rider's body, not only its head, touches a cube of the cab, and checks that every rider, the navigator too, sees ahead and the cutter through a pane. The legs and arms are not held: the legs lie on the floor under the dash, and the arms hang over the rim.

## The footprint is unchanged

"Wider rather than longer" is the cab, not the frame. The Prospector's hitbox stays 2.9 x 2.9 (`Chassis.PROSPECTOR`) and its model's bounds stay as they were (the cab was already 34 pixels across inside the canopy), so the 3 x 3 bore, the lining, the sounder, the hangar slot and the tow cable, which all derive from the chassis, do not move. The user's leave to grow a pod past 2 x 2 for its cab is not used. Its hull is still a third longer than the Mole's (`PodGeoModelTest`).

## Consequences

- `tools/pod_concepts.py` builds the tubs and the seat bones, and the textures are regenerated with it.
- A rider's body follows its own yaw; the test holds it facing ahead, as it sits to drive. A rider who turns to look behind may brush the seat back.
- The chase view (#1680) and the first-person eye are unchanged in kind: the eye moved with the seat, and the test still holds it clear of every cube by the near plane's reach.
