---
status: accepted
---

# The Hush is a height both sides compute, with no entity and no blocks

The Hush ([#920](https://github.com/pkeppeler/deepcharter/issues/920)) is a membrane under the roof of the whole Quiet. It ripples at every noise, lowers one lobe at a time, and holds what the lobe reaches. The Quiet has no edge across the floor, and its fog closes at 48 blocks.

## Decision

- **`HushShape` is the membrane.** It gives the skin's height over every column from the column's coordinates and the lobe, and nothing else. The server reads it to decide what the tip touches. The client reads it to draw.
- **The client draws a sheet round its camera**, as far as the fog. The server sends only the lobe (its tip and depth, every 2 ticks while it moves) and one small packet for each ripple.
- **A fight belongs to the wreck it guards.** The Badger's own tick drives it. Whether the Hush is awake and how much growth is left are the Badger's saved attachment (`PodGrowth`). The world saves only which charters are done with it (`HushData`).
- **What reads creatures through an entity query gets a door.** The passive listener asks `PodListening.VOICES` for what moves and is no entity, and a `HeardContact` names its kind by an id.

## Considered options

- **One entity.** Its box would have to cover the arena, so every query near it would find it, and it would be culled, saved, unloaded and tracked by one chunk while its body hangs over hundreds. A `/kill` or a lost chunk would end the boss.
- **Several entities, a grid of panels.** The same faults many times over, and a cost that grows with the area.
- **Blocks.** Moving a lobe would write thousands of blocks a second, each with light and chunk packets, into ground other features own. It would look like blocks, too.

## Consequences

- The cost does not depend on the size of the Quiet: a frame is bounded by the fog, and a server tick by the players near one Badger.
- The skin has no collision: a pod or a person passes through it where it rests, and only the tip holds.
- A change to `HushShape` changes both sides at once. A client whose build has another shape would draw the skin elsewhere than the server has it, so both must run the same one.
- Nothing hits it by an entity query. A charge reaches it through `PodCharge.BLASTED`, and a new weapon that should reach it needs its own call.
- The client draws it only where the cavern is open, asked of the blocks round each corner. Known limit: a room dug or built at its height with six blocks of air and more round a corner of it shows a patch. No bore, tunnel or crossing of tunnels does.
- A sonar ping gives no echo of it.
