---
status: accepted
---

# Explosives drop from a flying pod, and charges are set by hand on foot

Amends [ADR 0050](0050-company-rock-can-be-blasted-and-the-drill-still-refuses-it.md), [ADR 0052](0052-the-prospectors-best-drill-bites-company-rock-and-a-shaped-charge-clears-a-column.md) and [ADR 0121](0121-a-charge-is-set-on-the-face-ahead-of-the-pod-as-well-as-under-it.md). Issues #1644 and #1656. The user decided both at the friends playtest (2026-11-27), and gave the details on 2026-11-28:

- **#1644:** every explosive can be dropped while flying. It falls to the ground and goes off there, on a 2 second fuse that starts when it lands. A pod still hovering in reach when it goes off takes the hit, so the pilot drops and climbs away.
- **#1656:** blasting charges work by hand, on foot, both ways. A person sets a blasting or shaped charge on a block face and runs clear before the fuse ends. A thrown charge sticks to the face it hits, wall or floor, instead of bouncing off a wall, and blasts into that face.

## Decision

- **One blast, more ways to place it.** A charge that no resting pod sets is a `ThrownKitEntity` that sticks to the face it reaches, builds a `ChargeSite` from that face (`ChargeSite.onFace`, or `ChargeSite.cube` for the sticks) and burns a `PodCharge.Fuse`. The joints, the blast, the cave-in and the refusals are the pod's own (`PodCharge.burn`, `PodCharge.whyNot`). `LooseCharges` builds the sites. Dynamite and plastic explosives join as a third kind of blast, `CUBE`: the natural rock of the cube, never Company rock.
- **Dropped in flight.** From the seat of a pod that is not on the ground, dynamite, plastic explosives, the blasting charge and the shaped charge drop from under the pod as a falling charge you can see (the item's sprite) and hear (the charge's sound as it leaves). It sticks to the first face it reaches. At rest, each works as before: ADR 0050's "refused when the pod is in the air" is gone, and so is the `charge_not_resting` line.
  - Its fuse is `RepairTuning.dropFuseTicks`, 40 ticks (2 s), counted from the landing.
  - It blasts what it would from a resting pod, centred where it lands. The blasting charge clears the bore square (2 x 2, `looseWidth`, from the struck block toward +x and +z, as a Mole's footprint sits) `chargeDepth` rows down. The shaped charge clears the Company rock runs of that square, at most `shapedDepth`. Dynamite and plastic clear their cube round the cell over the floor, as round a pod's feet.
  - The action bar says "Charge dropped: CLIMB 3 blocks over where it lands, blast 2 s after it lands" (5 for dynamite and 6 for plastic, whose cubes stand over the floor), then "Charge landed 7 blocks below: CLIMB clear, blast in 2 s", and counts down.
- **Who it hurts.** A loose charge (dropped or set by hand) hurts by the thrown charge's rule: a pod in `chargeReach` of the volume that the setter's charter may use takes `chargeDamage` less its distance share, and so does a person, never fatally, with the setter and their crew always in it and others only where PvP is on. A pod of another charter is not hurt. A pod's own seated charge keeps ADR 0050's rule that every pod in reach is hurt (A).
- **Refused where it lands: it fizzles.** A dropped charge checks the pod's refusals at the landing site: no Company rock in a blasting charge's volume, no run to start or a run ending on lava for a shaped charge, no natural rock in a cube. Refused, it fizzles with a hiss and a line ("The charge landed on no Company rock and fizzled: it is back in your pack", and a line for lava and for plain air), and the item goes back to the dropper, as a drowned flare does (A). Lining, bricks, structures, bedrock, crust and fluids are never cleared, as before.
- **Set by hand on foot.** A person on foot right-clicks a floor or a wall with any of the four. The item's use on a block (`ConsumableItem.useOn`) sets it on that face. Refusals keep the item, as from the seat.
  - **Sizes (A).** A blasting or shaped charge's face is the 2 x 2 bore square, from the struck block toward the positive ends of the two axes in the face. On a wall that opens a 2 x 2 hole upward from the struck block, one a person walks through. Its depth is the pod's: down `chargeDepth` / `shapedDepth`, into a wall `chargeSideDepth` / `shapedSideDepth`. Dynamite and plastic clear their cube round the cell in front of the face. They come too, though the issue left them open: the cube is the same code, and a stick a person sets clears plain rock that a hand tool takes a minute a block on ([ADR 0069](0069-a-hand-tool-can-brute-force-a-pod-only-block-at-a-ruinous-cost.md)). At $120 and $400 they are no cheaper path than the pod.
  - **Fuse:** `chargeFuseTicks`, 3 s, from the moment it is set.
  - **Refusals:** the underside of a block (a charge bores down or sideways, never up), and the pod's refusals at the site, worded for a person ("No Company rock where you aim: use dynamite for plain rock"). Used at nothing on foot, the line says to aim at a floor or a wall.
  - **The bar** names the way and the distance: "Charge set on the floor: GET 3 blocks CLEAR, blast in 3 s", "Charge set on the wall: BACK AWAY 3 blocks, blast in 3 s".
- **A thrown charge sticks.** It sticks to the face it hits, wall or floor, and blasts the 3 x 3 face round the struck block, `depth` (1) deep along the throw: on a floor the 3 x 3 under it, as before. A ceiling still turns it back. Its other rules (fuse, clears only where its volume holds Company rock, never fatal) stand.
- **Not saved**, as every fuse: a loose charge whose chunk unloads is spent.

## Consequences

- A pilot clears Company rock or a gas pocket below without landing on it: drop, climb, and wait two seconds. Measured (`DroppedChargeTest`): a stock Mole hovering 2 rows over the floor that drops plastic and holds the rotor is 9.1 rows up when it goes off, clear of the 6 the cube needs, and takes nothing. A laden pod climbs slower; that is modelled, not measured, and a pod too heavy to climb must not drop over its own feet.
- A crew on foot opens Company rock where no pod fits, and blasts sideways on foot, which ADR 0121 gave only a pod square to the wall.
- SPEC section 9 gains blasting by hand, and the rule that an item used on foot is refused ([repair/Consumables.java](../../src/main/java/io/github/pkeppeler/deepcharter/repair/Consumables.java)) has the explosives as its exception.
- The handbook gains a controls page after "The Mole: blasting", "Charges: flying, on foot": in flight the use key drops it, on foot it sets it on a floor or a wall, and a thrown charge sticks. The blasting page is full at the smallest GUI, so the new lines have their own page. The spec sheets say a charge drops in flight and is set on foot.
