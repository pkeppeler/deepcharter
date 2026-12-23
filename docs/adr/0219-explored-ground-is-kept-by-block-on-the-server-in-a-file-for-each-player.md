---
status: accepted
---

# Explored ground is kept by block, on the server, in a file for each player

Issue [#2264](https://github.com/pkeppeler/deepcharter/issues/2264). The large scanner view is to show everything a player has explored, in three planes: level, and two upright ones at right angles. This ADR settles what is remembered, where, and what is sent. The screen has its own decisions.

## Decision

- **One record for each block, by its place in the world.** A map holds a `Reading` (a kind, such as rock, ore or lava, and the block state as it was drawn) for each block seen, in cubes of 16. No picture of a slice is kept, so any plane at any depth can be read from it. A block that is not in the map is unknown.
- **Four things fill it, all on the server** (`ExploredRecorder`): the scan of the pod the player rides, the blocks they or their pod stand in, the blocks they dig by hand, and the surfaces of open space they can see. It does not depend on what is fitted, so an add-on bought later shows what was explored before it. Every crew member keeps the scan in their own map. It counts on the surface and in the layers. A spectator remembers nothing; a creative player does, because their scanner works.
- **It holds what the scanner showed, never the block behind it.** A reading is made from the scan's own cells, at the tier fitted: gas a tier cannot tell is stone, a hidden find is its host rock, lava a tier cannot tell is open space. Ground in an unloaded chunk and the echo of a Tally are left out. Nothing looks up a remembered block again, so ore a crewmate mined stays until the player's scanner shows that place.
- **Sight is rays from the eyes** (`ExploredSight`): up to 192 a tick, up to 48 blocks, over the whole sphere. Each goes from block face to block face and stops at the first block that cannot be seen past, so it cannot slip past the corner of a wall. They lie a block apart at 16 blocks. One that shows something farther off is followed by eight more round it, so they lie a block apart at 48 too, and nothing between them is guessed. The open block before a surface needs light. Within 8 blocks the player makes out space from rock in the dark too, but no more: an ore or a find there is remembered as plain rock, because they could not see it. What was seen by light, or scanned, is not made less by the dark. The open air over the ground is left out.
- **Where the player has been is kept apart from space they only saw,** so the map can draw their own tunnels over a cave.
- **A cut draws open space over ore, and ore over rock** (the user's "Tunnels on top", 2026-12-23). `Reading.Kind.drawOrder` holds the order, for the side views and for one level from above.
- **A lesser scanner corrects a memory but does not erase it.** When it shows just what it would show of the remembered block, the memory stays; anything else replaces it. The rule reads the two readings alone, so it cannot tell a player more than the scan does.
- **Each player has a file,** `<world>/deepcharter/explored/<uuid>.dat`, with a version. It is keyed by player and not by entity, so a death, another pod or another level does not touch it. A save leaves the file before it beside the new one, as `_old`. When the file is missing or damaged that copy is read, and a damaged file is put aside as `_damaged`, so the next save cannot put it in the good copy's place. A file of another version, or one with no good copy, is kept as it is, logged, and nothing new is recorded for that player.
- **Reading and writing have a thread of their own.** A map is read when its player joins. What changed is written with the world's save, when the player leaves and when the server stops. The server thread hands over only the cubes that changed. A crash loses what the world itself loses: the time since the last save.
- **A map holds at most 32 MB in memory;** past that cubes go, those with no open space in them first and the longest unseen first of each. What a player dug and walked is the last to go. It is logged once for each map.

## What is sent

- Nothing is sent until the map is open, and nothing to a pod that does not show it (`MapFeatures`).
- **The player's whole map goes once in a session**, the cubes nearest the pod first, at most 32 KB a tick, so the game's own packets are never held up for long. The client keeps it until it disconnects or changes level: it holds one level, so a change of level sends the new one whole. A second opening sends only what is new or has changed. Until it is whole the screen says `LOADING MAP`, because black means "not explored".
- It is the whole map because three views at once, the outlines beside a cut and "all depths" from above between them need nearly all of it, and a later 3D view needs the rest.
- **The scan of now is not sent and not saved.** The client lays the cockpit's own scan over the map, cell for cell, a Tally's echo included, so the map cannot tell which ore the cockpit shows is false.
- A cube goes as the readings above. A cube with nothing seen in it is never mentioned.

## The numbers

Measured in the campaign sample with a temporary test, on a cloud container: a straight descent of 1,050 blocks from the surface, and a level run of 170 blocks in each of the four layers, at each tier.

| | Tier 1 | Tier 3 | Tier 5 |
|---|---|---|---|
| Packed size of a cube, mean (range of the runs) | 64 to 98 B | 79 to 163 B | 84 to 170 B |
| Cubes from the whole descent | 67 | 355 | 740 |
| Packed size of the whole descent | 6 KB | 38 KB | 77 KB |
| One scan, read and remembered | 0.02 ms | 1.0 to 1.3 ms | 3.9 to 4.8 ms |

A full campaign, modelled and set high: 56 hours (8 layers of 7 hours), half of it in a pod over new ground at 1.5 blocks a second, with the widest scanner from the first minute. That is 151,000 blocks of travel, 18 million blocks seen and about 71,000 cubes.

| A map of 71,040 cubes | |
|---|---|
| File | 8.8 MB |
| Memory on the server, while the player is online | 16.5 MB, half the limit (the bytes are measured, 128 B of objects for each cube is an estimate) |
| Write, off the server thread | 0.14 s |
| Read at login, off the server thread | 0.3 s |

- **The server thread.** A scan is read at most 1,200 cells a tick. At the measured cost of a cell that is 0.3 to 0.4 ms, so no step of it nears 1 ms. The whole scan takes 1 tick at tier 1, 7 at tier 4 (the Badger's, 8,118 cells, 1.8 to 3.1 ms in one piece) and 16 or 17 at tier 5. A tier 1 pod on the move is scanned every 5 ticks, and a wider scan when the pod has crossed an eighth of its width, turned, or a second has passed.
- **The save.** Copying all 71,040 cubes on the server thread took 12 to 26 ms, which is why it hands over only the changed ones: the 740 of a tier 5 descent took under 2 ms.
- **The wire, once a session.** The mine of the evidence recording, three shafts and a cave, is 63 KB: two ticks. The high case is 8.8 MB, about 14 seconds. A usual campaign, by the same model with a tier 3 scanner (45 B a block of travel) and half the travel, is about 3.4 MB, 5 to 6 seconds.
- **Sight.** About 0.3 ms a tick for each player on the move, in the open, where rays run longest. A player who stays put is done after about 32 ticks in a tunnel, and some seconds in a great cave.
- **The client's drawing**, measured by `ExploredPictureClientTest` on a made-up map of 71,040 cubes, one view of 1,600 by 900 pixels, on the cloud container's processor and without the upload to the graphics card. Nothing changed: nothing is drawn. A pan: 8 to 9 ms a frame. A step of the cut: 10 to 20 ms, or 14 to 25 ms at a pixel a block and farther (several runs). One changed cube works out one piece of the cut, and none when it lies out of reach. A frame works out at most 192 pieces, so a new cut fills in from the middle: 3 frames at the usual zoom, 25 at the farthest. Taking in the whole map costs 1.3 s in all, spread over the 14 s it is sent in. The first frames after a start are slower, up to about 130 ms, until the code is compiled.
- **What sight adds to the size is not in the model above.** The model counts scans alone.

## Considered options

- **Keep the slices as pictures.** Rejected: a plane at right angles cannot be cut from them.
- **An attachment on the player.** Rejected: the player's save is written whole on the server thread at every autosave, and an attachment is synced whole.
- **Keep it on the client, as JourneyMap does.** It costs the server nothing. Rejected: it is lost with the computer, and a client cannot tell one world at an address from the next.
- **Region files, as the world has.** They would keep far cubes off the heap. Rejected for now: at 16.5 MB for the high case the gain is small, and every read would be a wait. The cubes are packed already, so a later version can move to them.
- **Send only the cubes a view crosses, and a summary of each column for "all depths".** It was the first plan here. Rejected for now: the three views, the outlines (cubes up to 32 blocks either side) and a summary kept up to date on the server come to nearly the whole map and more code. The client works the columns out from the cubes. At the high case it costs a 14-second fill once a session, where a summary would show "all depths" at once.
- **Drop nothing when the map is full.** Rejected: something must bound it. The limit is about twice the high case.

## Consequences

- With eight players online the high case holds 130 MB of the server's memory.
- Marks past the scan's cells (the find set's, the vault) are not ground and are not remembered. Marks on the map (#2160, #2262) need their own store.
- **Wider scans later (#2291).** Both planes at tier 4 about double what a block of travel adds. The whole box at tier 5 is 2.5 million blocks round one spot: by estimate it fills the 32 MB within some thousands of blocks of travel, so that issue must thin what it keeps or raise the limit.
- Ground scanned before this change is not in the map: it starts empty in an old world.
