---
status: accepted
---

# The best scanner reads its box by the cube, on one budget for the whole server

Issue [#2291](https://github.com/pkeppeler/deepcharter/issues/2291), a step of the scanner path the user approved (the table is on [#2264](https://github.com/pkeppeler/deepcharter/issues/2264)). Scanner 4 is to scan two sheets at right angles and scanner 5 the whole box round the pod, so that the explored map ([ADR 0219](0219-explored-ground-is-kept-by-block-on-the-server-in-a-file-for-each-player.md)) fills in without turning the pod. Tier 5's box is 145 by 145 by 121 blocks, 2.5 million, where its sheet was 17,545. This ADR settles how a scan of that size is read, kept and sent.

## Decision

- **Tier 4 reads two sheets** (`SheetScan`), 1,200 cells a tick for each player as before. A whole scan takes 16 ticks, inside the 20 between two scans. The column that both sheets hold is read with the first one only: a cell is marked as beside lava for its own sheet, and the two would write over each other for ever.
- **Tier 5 reads the whole box** (`BoxScan`), nothing of it cut. It goes by the 16-block cube, the nearest to the pod first, 800 to 900 of them.
- **One budget for the server, not one for each pod.** All the boxes under way share 30 units a tick (`ExploredRecorder.BOX_BUDGET`): a cube costs 1 to read and 4 more to write. The last cube of a tick may go over by up to 4, and the next tick has that much less, so no tick costs more than 34 however many pods scan. The pods read the longest ago go first, so none is left out, and with more pods each waits longer.
- **Only what changed is written.** Each cube of the map keeps a mark of what the last box showed there. A cube that shows the same is read and compared, and not unpacked, written, saved or sent. Anything else that writes to the cube (digging, standing, sight, a sheet) takes the mark away, so the next box reads it against the map again.
- **A pod that stands still is scanned again after 5 seconds.** One that has moved is scanned again once its last scan is done, and at least a second after that one began.
- **A scan ends with the ride.** It is dropped, sheet or box, when the player leaves the pod it was begun in or its scanner is changed.
- **A cube the box writes stays packed** unless the player is in it. Unpacked, a box would hold 7 MB for each player.
- **The box marks lava, not the rock beside it,** and takes away such a mark that a lesser scanner left. That warning says how near lava lies to the one sheet a pod digs in. The box shows the lava itself, wherever it is, and a mark it kept would stay after the lava has gone. The cockpit still shows the warning.
- **A Tally's echo is left out of the box** as it is out of a sheet, from where the Tally is in the tick a cube is read, so the map cannot tell which ore the cockpit shows is false.
- **A full map drops in three steps:** solid ground first, then caves the player only saw, then what they dug or walked, the longest unseen first of each. There were two, with caves and tunnels in one: a box is full of caves, and they would have pushed out old tunnels.
- **The format of the store, the file and the payload is unchanged.** The cockpit's scan, the live scan on the map, the ranges and the prices are unchanged too.

## The numbers

Measured with a temporary test in the campaign sample, one spot in the middle of each layer, on a cloud container with 4 cores, once the code is compiled. The first box after a start costs up to three times as much.

| | Layer 1 | Layer 2 | Layer 3 | Layer 4 |
|---|---|---|---|---|
| Packed size of a full box (800 cubes) | 775 KB | 682 KB | 272 KB | 323 KB |
| What each block further down adds | 5.1 KB | 7.4 KB | 2.3 KB | 2.4 KB |
| Payloads of 32 KB to send a box | 21 | 18 | 6 | 7 |

| The server's time | |
|---|---|
| A cube that shows what it showed | 33 to 41 us |
| A new cube, read and written | 96 to 133 us in layers 3 and 4, 227 in layer 2 |
| A box in one piece, for comparison | 77 to 106 ms new in layers 3 and 4, 27 to 33 ms known |
| Tier 4's sheet, twice for two | 2 to 6 ms in one piece, so about 0.4 ms a tick |

By the budget, from those counts:

| | One pod | Five pods |
|---|---|---|
| A tick | about 1 ms | about 1 ms |
| A first box | 134 ticks, 7 s | 34 s |
| A box that is known | 27 ticks | 7 s |
| A box 4 blocks on from the last | 57 ticks | 14 s |

- **The traffic** only flows while the player has the map open, at most 32 KB a tick as before. A first box is 0.3 to 0.8 MB, once.
- **The client's drawing** (`ExploredPictureClientTest`, a view of 1,600 by 900 pixels at two pixels a block, on the container's processor). A drawing works out the same pieces as over a lesser scanner's sheets. A new cut through a box takes 22 ms a frame against 15 to 20, with the slowest frame 59 ms. A pan takes 16 ms the first time. Taking in 6,000 cubes known through and through takes 0.28 s, spread over the time they are sent in.
- **The store.** 32 MB for each player, as before, is about 40 boxes side by side in layer 1 and 100 in layer 3, or 4,500 to 14,000 blocks of digging on new ground. Past that the map drops solid ground the player has not seen for longest. A full map takes up to 50 s to send, once a session.
- **`WideScanTest` holds the limit** for five pods at once, in units and not in time, as a slow machine would fail a time.

## Considered options

- **The box in one piece, once a second.** Rejected: 27 ms of a 50 ms tick for one pod, and more than a tick for two.
- **Only the shell that is new.** It costs less on the move. Rejected as the only rule: it never shows ore a crewmate has dug in ground already scanned. Reading a known cube is a quarter of the cost, so the shell is what costs anyway.
- **A thinner box** (every second block, or ore alone). Rejected: the whole box fits the budget, and the cuts and the 3D view (#2292) need the rock.
- **On another thread.** Rejected: a chunk is not safe to read off the server's thread, and a copy of the box costs what reading it does.
- **A higher limit than 32 MB.** Rejected for now: five players would hold more than 160 MB, and no pod takes tier 5 yet.

## Consequences

- **In rock rich with ore a cut through a box is crowded.** A side view draws ore over rock 9 blocks deep (the user's design on #2264), and in layer 1 about one block in twenty is ore, so a third of the cells show some. A thinner cut would thin it out. That is a change to the approved view, so it is left as it is.
- With many pods on tier 5 a box fills slowly. Five that fall together faster than about 4 blocks a second leave gaps in the far ground, not near the pod.
- No chassis takes tier 5 yet, so its half is only reached by tests until one does. The tests raise a pod's tier cap (`TopScanner`).
- A later scanner that shows less than everything cannot use the box as it is: `ScannerTuning` refuses an `allRoundTier` below the tiers that tell lava, gas and finds.
