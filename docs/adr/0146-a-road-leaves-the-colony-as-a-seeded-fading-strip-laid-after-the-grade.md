---
status: accepted
---

# A road leaves the colony as a seeded, fading strip laid after the grade, and the apron moves off the square

[#1908](https://github.com/pkeppeler/deepcharter/issues/1908) asks for a road that leads out of town into the open and wears away as it goes. On 2026-12-05 the user also asked for a rearranged town: the service apron off the through-route but central, a road of about 100 blocks into town, and an open place to dig the hole down near both. The user picked the West gate of three round 2 layouts (the comment on #1908). This amends [ADR 0039](0039-the-colony-is-placed-from-a-layout-file-and-the-host-has-his-hands-as-a-later-piece.md): the town stays a layout file of structure pieces, and the layout now also names the roads that leave the pad and a dig yard.

## Decision

- **The layout names its roads, and `ColonyBuilder` lays them past the pad on the ground it has graded.** `layout.json` gets `roads`: each one leaves the pad's edge on one side (`out`), as wide as the street it continues (`across`), with four band ends (`full`, `cracked`, `scattered`, `length`). Inside the pad the road is ordinary paving in the `streets` piece. Past the edge, the builder replaces the ground block of each column that `ColonyRoad.kind` gives a plate (footing concrete, the streets' block) or a bed (packed regolith, where a plate is gone). So the road lies on the graded ground, and on the natural ground past the margin, and never floats. A column whose surface is fluid is skipped, and so is one whose ground is not the surface's own block (a salvage crate, a stalk), so the road never replaces anything a feature or a player put there.
- **The road wears away by bands, as a pure function of the world seed and the column.** It is full paving for 16 blocks past the edge, then cracked and missing plates to 50 (clumped, the edges first), scattered plates on bare ground to 80, a stray plate now and then to 100, and nothing past that. One column beyond each edge strays a plate once the full paving ends, so the edges are ragged. The same world always builds the same road, and laying it again (a build that stopped half way) sets the same blocks.
- **It is laid on every build, after the pieces, and loads its chunks the way the grade does** (`loadChunks`, all tickets first, #1297). The road beyond the margin adds a handful of chunks to the build.
- **The West gate layout.** A new street, the west road, runs from the west street to the pad's west edge (z -8 to -4). The service apron is #1435's U-bay turned a quarter, as one unit: a bay off the road's north side, where the chapel stood, driven into north and backed out onto the road. Its three terminals keep their distances from the parking spot (2.55 blocks to each middle), stand on the apron's own footing, and stand off every street, the road and the square. The apron's old corner of the square is the square's paving again. The chapel moves 9 blocks north on the west street, its door still on the street, with a clear line out. Nothing else moves: the Conduit, the headframe, the Works and the hoist house are tied to the Conduit's coordinates (the casing is at the same place in every layer), and the square, the office (the world spawn), the south row and the hangar stay.
- **The processor's brass pipe goes under the pad.** The processor now stands 18 blocks from the Conduit's casing, across the west street, so the `terminals` piece is a short brass pipe out of the casing's south face that turns down into the pad: it runs under the town to the processor, and nothing draws it there. It stays a piece of pipe alone, so `StaleClientLightCases` still wipes a piece with no opaque block (#1890).
- **The dig yard is a box of the pad the town leaves bare.** `dig_yard` in the layout, 14 by 18, between the apron and the gate, along the road's north edge: regolith, never paved, a Company lamp on each corner (the south-west lamp is also the gate's north lamp), clear of the Conduit's casing. The pad's regolith digs anywhere it is bare. This is the place the town keeps bare on purpose, beside paving to park on.
- **Old worlds keep their town.** The colony is built once per world, so a world whose colony was finished before this layout gets no road and keeps its apron where it was. `ColonyRoadTest` holds this.

## Considered Options

- **A road placed as a structure piece past the pad.** Rejected: a structure is a fixed shape, and the ground past the pad is graded to a height that differs by world and by column. The road must follow it.
- **A road with its own grade, a level causeway.** Rejected: the issue says the road lies on the graded ground. A pod has no step-up, so a rise past the colony's flat plateau needs the rotor, on the road as anywhere on the plain.
- **The North gate (the hangar and the chapel swap) and the East gate (only the apron moves).** Shown in round 2. The user picked the West gate.
- **The processor's pipe as an overhead run to the Conduit.** Rejected for now: it would cross the west street and thread the headframe's west face. It can replace the stub that drops into the pad if wanted.

## Consequences

- A pilot out on the plain who finds the road can follow it home: it leads through the gate to the apron and the square.
- The road's far end reaches the salvage crate ring (100 to 160 blocks from the colony). A crate standing on a road column keeps its place.
- `ServiceApronTest` and its evidence scenario drive into the apron off the road. `ColonyRoadTest` checks the road on the built colony, the drive from the apron out of town, the dig yard, and an old world. The GameTest world is flat past the graded margin, so the far bands are checked on the road's pattern there, and on the ground in the design tour.
