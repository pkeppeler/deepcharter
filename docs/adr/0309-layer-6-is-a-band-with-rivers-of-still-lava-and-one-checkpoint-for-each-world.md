---
status: accepted
---

# Layer 6 is a band with rivers of still lava, and one Checkpoint for each world

[#2717](https://github.com/pkeppeler/deepcharter/issues/2717) builds the Magma Belt, Y -1536 to -1281, in three zones: the Cinder Crust, the Arteries and Checkpoint. Unbuilt depth moves down to Y -2032 to -1537. What a crew in an old world meets is [ADR 0285](0285-layer-5-is-a-band-under-the-basin-and-chunks-made-before-it-keep-their-rock.md)'s, unchanged.

## Decision

- **The rivers stand still.** Each of three rivers follows the middle of a hall of the Arteries, at one row, as lava sources. A generated river must not flow or cost a fluid tick until something opens its bed. So one feature cuts the channel: in every column of a hall, all rows from the river's surface to under the hall's lowest cell are rock but for the river's lava. Each source then has rock or lava beside and under it, and only air over it.
- **The pulse is a texture, chosen by place.** The lava of layer 6 is drawn with one of 16 animated sprites, by its column, so a bright front runs along a river twelve times a minute. The arteries, closed pillars with lava in them, have eight steps by height. Nothing ticks, and no light changes.
- **Rivers are one block deep.** The cost was the same at one and at three (2.0 times a plain layer a row), and a cut lets out less.
- **A river ends in a bank of rock at old ground.** The ring of chunks round an old world's ground keeps its biomes and gets the halls' air, but no river: the game runs the feature there too, beside new ground, and the feature refuses a chunk whose biome is not the layer's. Without the bank a river would stand open beside that air.
- **The layer has decoration step 11 to itself,** so no feature above it is reseeded.
- **Checkpoint's place is settled once for a world and saved** (`FixedSites`, since #2813 for each `FixedPlace`). The seed gives sites ring by ring, the first as far out as the Badger's shrine (96 to 192 blocks). As the level loads, before any chunk of it is made, the hall takes the first site that no saved chunk touches. A new world takes the first of all. An old one, whose shafts are where the first site is, takes one past its ground.

## Rejected

- **Placing the hall by the seed alone.** Every old world would have lost it, since players dig near the origin.
- **Flowing lava with the pulse in it.** It costs fluid ticks for every river, and a river that moves finds a way out.
- **Moving light with the pulse.** Relighting a hall twelve times a minute costs more than the rest of the layer.

## Consequences

- `MagmaBeltTest` looks at every lava block of 36 chunks for a face it could flow from, and for waiting fluid ticks. `DrownedDeepOrderTest` holds that a chunk is the same whichever neighbour was decorated first.
- The bed's rows reach four under the lava, past the hall's floor. The lining runs before the rivers and the hall, and reads the chunks beside its own, where they may be drawn already or not. So it does not read those cells: each of the two features says by the rule it draws with what it makes of a cell (`DrawsAfterLining`), and a crate cave cuts no such cell either. Read in place of asked, 12 blocks of 24 chunks hung on the order, hazards that one order turned to rock and the other left.
- If the saved chunks cannot be read as a world opens, or the record is a later build's, no hall is drawn in that run and the log says so. Two halls are worse than one that comes at the next start.
- A chunk made in a run without a settled site stays without its part of the hall. The next start sees that it is there and goes further out.
