---
status: accepted
---

# The Brickworks' fuse is uncovered by the drill in the Deep Claim

Issue [#2206](https://github.com/pkeppeler/deepcharter/issues/2206), part of [#2193](https://github.com/pkeppeler/deepcharter/issues/2193).

## Decision

- **The Brickworks is an entry in `colony/Building` ([ADR 0210](0210-a-building-wakes-by-its-own-fuse.md)) with a kiln house of its own** behind the ore processor, on the west street: its breaker, shutter, hatches and stack. It has no terminal. It has no wall sign: the town's sign tiles are all in use.
- **The fuse is not placed by worldgen.** A pod bores wherever its pilot likes, so nothing fixed in the rock is on every pilot's way. While the Brickworks is shut, a pod that bores down into layer 1's Deep Claim, piloted by a player with no Brickworks fuse, gets a lit fuse box in the wall of its bore, on the side it faces. The next slab it bores fetches the fuse into the pilot's pack. A pilot can also drill or use the box.
- **No saved state.** Taking a fuse puts rock back where the box was, so the bore keeps its walls. A box stays in the wall only when the pack is full. A pilot who loses the fuse gets another box on the next slab of the Deep Claim.
- **Brick is gated at the processor alone.** A shut Brickworks takes the brick line, MAKE SLAG BRICK and PRESS CRATE off the screen and refuses both actions. The spoil hopper, the liner and the heat shield stay on sale, and their text says the brick is the Brickworks'.
- **A town lit before this has it awake**, as every building that opens on something a world could already do.

## Measured

`BrickworksFuseBoxTest` drives a real pod with the drill held and nothing else, from two rows of Stone Benches into the Deep Claim: no box stands above it, and the pilot has seen the box and holds the fuse by the second row of the Deep Claim. Lava is only in the Deep Claim in layer 1 and takes 10 s to wreck a stock Mole, and a row takes about 2 s to bore.

## Considered options

- **A box fixed by worldgen, such as in the claim shafts.** Rejected: a 2 x 2 bore misses any structure sparse enough to read as one, and it would need the fuse on sale to be the normal way.
- **A rolled ore-like block, dense enough to be met.** Rejected: at the density that makes a bore certain to meet one in a few rows, the rock is full of fuse boxes. It also adds nothing to worlds already generated.
- **The fuse straight into the pack with a line of chat.** Rejected: nothing is found, only told.
- **Hide the hopper, liner and heat shield until the Brickworks has power.** Rejected: it changes what the upgrade terminal sells, which the issue does not ask.
