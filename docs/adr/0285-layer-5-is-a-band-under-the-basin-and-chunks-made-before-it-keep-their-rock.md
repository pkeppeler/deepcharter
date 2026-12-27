---
status: accepted
---

# Layer 5 is a band under the Basin, and chunks made before it keep their rock

[#2563](https://github.com/pkeppeler/deepcharter/issues/2563) builds the Lattice, Y -1280 to -1025. Unbuilt depth moves down to Y -2032 to -1281. [ADR 0059](0059-the-campaign-world-has-fixed-bands-from-y-320-to-y-minus-2032-and-old-worlds-are-not-migrated.md) fixed the bands and said old worlds are not migrated. This says what a crew in an old world meets.

## Decision

- **A chunk that exists keeps its rock.** Its rows of layer 5 are the green shale of unbuilt depth, with no zone, no ore and no crust at Y -1280. A chunk made from now on has the Lattice. The world format stays 4, where layers 3 and 4 each took a new number and closed every older world. What fills those rows in an old chunk is solid rock, not air, so nothing falls and nothing needs a new world.
- **Layer 4's floor opens in old chunks too.** Its crust was always there; only the drill refused it, because it was the last layer's. The refusal moves to layer 5's floor.
- **Nothing opens the last layer's floor rows, whatever they are made of, nor any row under them** (`LastFloor`). An old chunk has plain shale where the new crust would be. Without this rule a pod there would bore on for 750 blocks into depth that nothing has built. The drill, a set, launched or shaped charge, a stick and a gas pocket's blast all ask the one rule, and a drill already under the floor takes nothing. No hand tool cuts rock that deep.
- **The Lattice is sideways from an old shaft.** An old chunk ends at a chunk side, and the halls beside it are open. A bore out past the ground that was ever loaded reaches them. From a shaft whose crew went nowhere else that is the view distance and the 80 blocks measured below: 240 blocks on a server at 10 chunks, 272 in a single-player world at 12. The line a crew reads there says about 300, and to go away from where crews have been, since a chunk loaded from the surface is old to its floor.
- **Rejected: rebuilding the old chunks.** It would erase whatever a crew built or dug at the bottom, which is where an old world's crews are.

## Measured

A world made by the build before this one, with 3 x 3 chunks loaded, was saved and opened in this one (2026-12-26). It opens, and a block set in the old shale at Y -1100 is still there. The nine chunks and the four round them that the old build had begun hold plain shale. One ring beyond those had its biomes and no blocks: it gets the Lattice's halls and its crust, with no crystal, ore or zone name. The next chunk is the whole Lattice. So the Lattice starts about 80 blocks past the ground a crew ever had loaded.

## Consequences

- An altimeter in an old chunk reads layer 5, and no zone is named there, because a zone is a biome.
- The next layer's PR moves the refusal down again, and needs no other change for old chunks.
