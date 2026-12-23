---
status: accepted
---

# Explored ground is kept by block, on the server, in a file for each player

Issue [#2264](https://github.com/pkeppeler/deepcharter/issues/2264). The large scanner view is to show everything a player has explored, in three planes: level, and two upright ones at right angles. This ADR settles what is remembered, where, and what is sent. The screen has its own decisions.

## Decision

- **One record for each block, by its place in the world.** A map holds a `Reading` (a kind, such as rock, ore or lava, and the block state as it was drawn) for each block seen, in cubes of 16. No picture of a slice is kept, so any plane at any depth can be read from it. A block that is not in the map is unknown.
- **Four things fill it, all on the server** (`ExploredRecorder`): the scan of the pod the player rides, the blocks they or their pod stand in, the blocks they dig by hand, and the surfaces of open space they can see. It does not depend on what is fitted, so an add-on bought later shows what was explored before it. Every crew member keeps the scan in their own map. It counts on the surface and in the layers. A spectator remembers nothing; a creative player does, because their scanner works.
- **It holds what the scanner showed, never the block behind it.** A reading is made from the scan's own cells, at the tier fitted: gas a tier cannot tell is stone, a hidden find is its host rock, lava a tier cannot tell is open space. Ground in an unloaded chunk and the echo of a Tally are left out. Nothing looks up a remembered block again, so ore a crewmate mined stays until the player's scanner shows that place.
- **Sight is rays from the eyes** (`ExploredSight`): 64 a tick, up to 48 blocks, spread over the whole sphere. Each goes from block face to block face and stops at the first block that cannot be seen past, so it cannot slip past the corner of a wall. A surface in the dark is not seen: the open block before it needs light. The open air over the ground is left out.
- **A lesser scanner corrects a memory but does not erase it.** When it shows just what it would show of the remembered block, the memory stays; anything else replaces it. The rule reads the two readings alone, so it cannot tell a player more than the scan does.
- **Each player has a file,** `<world>/deepcharter/explored/<uuid>.dat`, with a version. It is keyed by player and not by entity, so a death, another pod or another level does not touch it. A file this build cannot read is kept as it is, logged, and nothing new is recorded for that player.
- **Reading and writing have a thread of their own.** A map is read when its player joins. What changed is written with the world's save, when the player leaves and when the server stops. The server thread hands over only the cubes that changed. A crash loses what the world itself loses: the time since the last save.
- **A map holds at most 32 MB in memory;** past that the cubes seen longest ago go.

## What is sent

- Nothing is sent until the map is open, and nothing to a pod that does not show it (`MapFeatures`).
- **The player's whole map goes once in a session**, the cubes nearest the pod first, at most 128 KB every 4 ticks. The client keeps it until it disconnects. A second opening sends only what is new or has changed.
- It is the whole map because three views at once, the outlines beside a cut and "all depths" from above between them need nearly all of it, and a later 3D view needs the rest.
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

- **The server thread.** A tier 1 pod on the move is scanned every 5 ticks, and a wider scan when the pod has crossed an eighth of its width, turned, or a second has passed. At tier 5 that is about 0.2 ms a tick on a straight run, in single steps of 4 to 5 ms. A pod driven at a slant leaves its plane every few blocks and is scanned up to every 5 ticks, about 1 ms a tick at tier 5. The single steps are the largest cost here. Tiers 4 and 5 wait for a pod that is not in the game yet.
- **The save.** Copying all 71,040 cubes on the server thread took 12 to 26 ms, which is why it hands over only the changed ones: the 740 of a tier 5 descent took under 2 ms.
- **The wire.** The high case takes about 14 seconds at the limit, once a session, with the ground round the pod there at once. That descent is 77 KB, one payload.
- **Sight.** About 0.2 ms a tick for each player on the move in the open, where rays run longest. A player who stays put is done after 64 ticks.
- **What sight adds to the size is not in the model above.** The model counts scans alone.

## Considered options

- **Keep the slices as pictures.** Rejected: a plane at right angles cannot be cut from them.
- **An attachment on the player.** Rejected: the player's save is written whole on the server thread at every autosave, and an attachment is synced whole.
- **Keep it on the client, as JourneyMap does.** It costs the server nothing. Rejected: it is lost with the computer, and a client cannot tell one world at an address from the next.
- **Region files, as the world has.** They would keep far cubes off the heap. Rejected for now: at 16.5 MB for the high case the gain is small, and every read would be a wait. The cubes are packed already, so a later version can move to them.
- **Send only the cubes a view crosses.** It was the first plan here. Rejected: see "What is sent".
- **Drop nothing when the map is full.** Rejected: something must bound it. The limit is about twice the high case.

## Consequences

- With eight players online the high case holds 130 MB of the server's memory.
- A player who leaves a pod within a second of moving can lose the last strip a wide scan showed.
- Marks past the scan's cells (the find set's, the vault) are not ground and are not remembered. Marks on the map (#2160, #2262) need their own store.
- Ground scanned before this change is not in the map: it starts empty in an old world.
