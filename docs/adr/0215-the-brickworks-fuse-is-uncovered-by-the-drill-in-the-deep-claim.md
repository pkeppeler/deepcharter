---
status: accepted
---

# A drilled fuse turns up as a box in the wall of the bore

Issue [#2206](https://github.com/pkeppeler/deepcharter/issues/2206), part of [#2193](https://github.com/pkeppeler/deepcharter/issues/2193).

## Decision

- **A box puts rock back when it is emptied,** so the bore keeps its walls.
- **The Brickworks is an entry in `colony/Building` ([ADR 0210](0210-a-building-wakes-by-its-own-fuse.md)) with a kiln house of its own** behind the ore processor, on the west street: its breaker, shutter, hatches and stack. It has no terminal. It has no wall sign: the town's sign tiles are all in use.
- **Where a fuse turns up is `colony/FuseFinds`'** (from #2207): a zone or a layer's deep crates, once per world. The Brickworks is one case, the Deep Claim.
- **A drilled find shows as a fuse box, for every building.** A pod that bores down in the zone while the fuse is due, piloted by a player with no such fuse, gets a lit box in the wall of its bore, at the pilot's eye row, on the side it faces. The next slab fetches it into the pilot's pack; drilling or using the box does too. Rock dug by hand and deep crates put the fuse straight in the pack, as before.
- **The fuse turns up when it reaches a pack, not when the box appears.** A box left behind (the pilot stops, dies or logs off) loses nothing: anyone may use it, and the next slab bored in the zone uncovers another. A full pack leaves the box. A box whose fuse has turned up since is empty. A box broken any other way drops nothing and the fuse stays due.
- **No worldgen**, so a world whose chunks were already drawn has it, and nothing fixed in the rock has to be on a pilot's way.
- **Brick is gated at the processor alone.** A shut Brickworks takes the brick line, MAKE SLAG BRICK and PRESS CRATE off the screen and refuses both actions. The spoil hopper, the liner and the heat shield stay on sale, and their text says the brick is the Brickworks'.
- **A town lit before this has it awake**, as every building that opens on something a world could already do.

## Measured

`FuseBoxTest` drives a real pod with the drill held and nothing else, from two rows of Stone Benches into the Deep Claim: no box stands above it, and the pilot has seen the box and holds the fuse by the second row of the Deep Claim. Lava is only in the Deep Claim in layer 1 and takes 10 s to wreck a stock Mole, and a row takes about 2 s to bore.

## Considered options

- **A box fixed by worldgen, such as in the claim shafts.** Rejected: a 2 x 2 bore misses any structure sparse enough to read as one, and it would need the fuse on sale to be the normal way.
- **A rolled ore-like block, dense enough to be met.** Rejected: at the density that makes a bore certain to meet one in a few rows, the rock is full of fuse boxes. It also adds nothing to worlds already generated.
- **The fuse straight into the pack with a line of chat** (`FuseFinds` alone). Rejected for a drilled find: nothing is found, only told.
- **A box for each building, or a loot table on the box.** Rejected: one block with the building as its state serves all, and a dropped item under a moving pod is a lost one.
- **Hide the hopper, liner and heat shield until the Brickworks has power.** Rejected: it changes what the upgrade terminal sells, which the issue does not ask.
