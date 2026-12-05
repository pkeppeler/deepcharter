---
status: accepted
---

# The road holds the pad's level through a rise until the ground meets it

[#1915](https://github.com/pkeppeler/deepcharter/issues/1915) follows #1908. A pod has no step-up: treads on the ground, a rotor to fly. The road out of town ([ADR 0146](0146-a-road-leaves-the-colony-as-a-seeded-fading-strip-laid-after-the-grade.md)) followed the graded ring, which steps a block at a time, so on real terrain a Mole driving out along it met a rise within 16 blocks and stopped. In the design tour's world it is worse: the land west of the town climbs 17 blocks into a hill about 110 blocks across, so no road that follows the ground can be driven out of town there. The playtester's picture was driving out of town along the road onto the plain. This amends ADR 0146, which rejected a level causeway.

## Decision

- **The road holds the pad's level as a cutting through the rise and a causeway over the dips before it, until the ground meets it.** `ColonyRoadCut` plans it from the ground as graded. Reading outward along the road's own columns, the ground meets the road at the first column past both the side's graded margin and the road's last plate from which the ground across the road holds the pad's level or lower for `roadCutMeet` (8) columns, room for a pod to stop. So wherever the road lies, a pod can drive it. The cut runs from the pad's edge to the column before that. Along it, the road holds the pad's level wherever the ground ahead still rises to it, and comes down with the ground where the ground stays lower all the way to the end. A road leaving a pad above the land therefore falls with the grade as it did before, and a dip short of a rise is filled.
- **The banks are graded at a block a column.** Every column round the road is cut or filled to within a block a column of it, the cut winning where both reach, so the banks of the cutting and the sides of the causeway are walkable and a player climbs out anywhere. A column the rule leaves within reach keeps its ground, so the cut blends into the ring and the hill with no seam. Each changed column is topped and filled as the grade does it, fluid columns are left alone, and fluid that would border a cleared cell is sealed with rock first.
- **It is part of the grade.** The builder cuts each road right after grading the edge, inside the same once, because it reads the graded ground and a second cut would find the ground already cut. The plates are laid on the cut afterwards, as before.
- **Bounds.** No cut where the ground does not meet the road within `roadCutLength` (320) blocks, or where a column of the road would be cut or filled more than `roadCutDepth` (32) blocks: there the road follows the grade as before, and a pilot lifts over its rises with the rotor. No cut where the ground already holds the level.
- **The cut can outrun the paving.** The cut runs to where the ground meets it, which can lie past the road's last stray plate (100 blocks). Past the plates the cut is bare ground, as though the Company's cut outlasted its paving. In the design tour's world it is 248 columns long and up to 23 deep through the hill.

## Considered Options

- **A one-block step-up for pods on treads.** Rejected here: it changes "a pod has no step-up" and the frozen `PodMovement` and `PodTuning`, which is the user's call (the orchestrator's pick on #1915). It would also change drilling, bores and ledges as hazards.
- **The meet just past the graded margin.** Rejected: in the design tour's world the west margin is 32 blocks, the ground there is back at the pad's level, and the hill starts 45 blocks out. The cut would be 32 columns long and a block deep, and the road's plates, out to 100 blocks, would climb a 17-block hill no pod can drive. A road a pilot finds on the plain must lead somewhere a pod can go.
- **The meet at the first column at or below the pad's level.** Rejected: in the design tour's world the plain past the hill is a block above the pad for 30 columns, so the Mole would leave the cut and stop on the next column. Eight columns at the level or lower leave room to stop and turn.
- **Steep, walled sides to the cutting.** Rejected: walls a player cannot climb, along up to 300 blocks of road. Banks graded at a block a column keep the ring's own rule.
- **Bending the road round the hill.** Rejected for now: a road leaves the pad straight (`ColonyRoad`), and a bend needs a different road shape for every world.

## Consequences

- A Mole drives from the apron along the road onto the open plain where the ground meets it, in any world where a cut fits the bounds. Past that, the plain's own relief stops it at its first rise, as anywhere on the plain.
- A pilot coming home along the road drives the cut level to the pad, wherever the cut reaches.
- The colony's build loads the chunks along the road out to where the ground meets it, and the cut's box when there is one. In a world with nothing to cut, no chunk past the margin is loaded.
- `ColonyRoadTest` cuts a road through a hill it makes and drives a Mole through it, and checks the plan makes no cut where none is needed or none fits. The `colony-road` evidence scenario drives through the cut onto the plain in the design tour's world.
- Old worlds keep their town: the colony is built once per world, so only worlds made after this get the cut.
