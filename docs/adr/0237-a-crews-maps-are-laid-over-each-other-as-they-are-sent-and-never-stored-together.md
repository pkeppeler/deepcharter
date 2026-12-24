---
status: accepted
---

# A crew's maps are laid over each other as they are sent, and never stored together

[#2290](https://github.com/pkeppeler/deepcharter/issues/2290): with the crew map, a $2,500 scanner part, a player's map also shows what the rest of their charter explored, where each of them is, and the waypoints they share. This ADR settles who is shown what, where it is kept, and what it costs.

## Decision

- **Sharing is free, seeing is the part.** Everybody's exploring is recorded already ([ADR 0219](0219-explored-ground-is-kept-by-block-on-the-server-in-a-file-for-each-player.md)), and every member's map is open to their charter. A pilot whose pod has the part sees it all, so one buyer never waits for the others. As with the other map parts, anybody aboard that pod sees it.
- **Nothing new is stored of the ground.** The crew's map is the maps of the players on the roster now, laid over each other while somebody looks. The saved format of a map does not change.
- **So leaving needs no rule of its own.** Who leaves the charter, or is removed, keeps their own map, whole. The crew's clients are told to forget the cubes that only the leaver knew, and theirs to forget the crew's: within a few seconds, also while the view is closed. The rest of the crew's ground is not sent again. Whoever had looked at the crew's ground is told in chat when some of it goes, and whose it was; nobody else is. Who joins brings all they ever explored. A pilot without a charter sees their own map alone.
- **A cube that adds nothing any more is taken back.** The server remembers which cubes each client was given. When a mate scans a tunnel that has been filled in, the client is told to forget it. Only the crew's maps are watched for this. When the player's own map learns more, the client draws that over the crew's at once, as it lays the two over each other itself. When it learns less (the player scans rock where they remembered a cave that a mate remembers too), the crew's word for that block was never sent, so it shows once a mate's map of that cube changes, or at the next login.
- **A pod without the part shows none of it,** and what the client has stays with it: back in a pod with the part it is there at once, and only what changed meanwhile is sent.
- **An offline member's map is read from their file** when somebody opens a crew map, and held until all who opened one have logged out or are their crewmates no longer. A file that could not be read then is tried again when its owner logs in. It is the same object if they come back meanwhile, so nothing is read or sent twice.
- **Where two memories of a block differ, the one that says more is believed** (`Reading.with`): a sharper scanner's word over a duller one's, dug or open space over the ground that was there, and lava over everything. No time is kept for a block, so the newest cannot be told. It does not matter whose is asked first.
- **What the player knows themselves stays theirs** (`Reading.addsTo`). A block is the crew's where the player's map says nothing of it or less, for example a crewmate's tunnel through rock the player had scanned. The screen draws slanted lines over the crew's ground (all of it coloured where a block is under three pixels), draws the outlines of tunnels only the crew knows dashed and in the crew's colour, and says "your crew's" of a block under the pointer. It does not say whose of the crew.
- **The server does the laying** (`CrewFeed`, `CrewMerge`), on a thread of its own, and leaves out what the viewer's own map says already. The server thread copies the cubes that are open and hands over the packed ones as they are.
- **Members' places** go out while the map is open, twice a second and only when they differ (`CrewPlacesPayload`): name, block and depth below sea level, so a member in another layer reads right. One who is offline, a spectator or in another world has none. It is no radar: only the charter's own players are in it.
- **Nothing nobody in the crew has seen is sent.** What goes out is made from the members' readings alone, never from the world.
- **A shared waypoint is the charter's** (`SharedWaypoints`, a saved record by charter): private is the default, SHARE on the waypoint's own screen puts a copy in the record, and the copy follows its name and icon. It is in the record and not on its owner, so it is there while the owner is offline. Who leaves takes theirs back; it does not follow them to another charter.
- **Crewmates see shared waypoints with the crew map:** on the map, in the list and in the world, aboard a pod with the part and on foot after it, until they board a pod without it or log out. HIDE is for the one who presses it. KEEP takes a copy into the player's own list, once, which can be followed and stays when the original goes, and hides the original from them. So nothing that is followed can vanish because somebody else removed it.
- **The marker of a player's own wreck stays its owner's,** and is not shared.

## The numbers

Five players. A usual campaign is 27,000 cubes for each (the model of ADR 0219, tier 3). Measured with a test on a cloud container, on made-up cubes that pack as a scan's do; the limits are in `CrewMapTest` and `CrewWaypointTest`.

| | Measured | Limit in the test |
|---|---|---|
| Sent once a session, the four others all explored apart: the most there can be | 15.4 MB, in 437 payloads: 22 s at one a tick | 18 MB |
| The same when the crew rode together | 24 B | 200 B |
| One payload | 35 KB | 64 KB |
| Four mates digging at 1.5 blocks a second with a tier 3 scan, map open | 2.1 KB a second | 4 KB a second |
| Map closed, or a pod without the part | nothing | nothing |
| Memory on the server for four offline mates' maps | 28 MB | 32 MB |
| Disk, ground | nothing | |
| Disk, waypoints: all that five players can share, names at their longest in three-byte letters, each hidden by the four others | 49 KB | 56 KB |
| The laying, off the server thread | 10 s for the 15.4 MB | |
| The longest the server thread was held in one tick, once at the opening | 17 ms, the first of a cold start; under 3 ms after | |

- The player's own map goes first and the crew's after it, so while the map fills the two never add up to more than one payload a tick. After that a tick can carry one of each.
- Once the client has it all, changes are gathered for a second and then sent, a payload a tick, until there are no more. A mate who joins late is not gathered: 3,000 cubes of theirs take as long as they would have at first.
- To forget a campaign's 27,000 cubes takes at most 100 ticks and 8 bytes a cube, 216 KB.
- **The client** sums up the player's own ground and the crew's apart, so a pod without the part shows the first at once. Taking in a whole map of 71,000 cubes costs 2.0 s in all where it was 1.3 (`ExploredPictureClientTest`), spread over the time they are sent in. A drawing costs what it did.
- ADR 0219's high case (71,000 cubes each) is 2.6 times all this: 40 MB and about a minute.

### With the best scanner

Tier 5 reads the whole box round a pod ([ADR 0238](0238-the-best-scanner-reads-its-box-by-the-cube-on-one-budget-for-the-server.md)), and a cube of it packs to about 850 B where a sheet's takes 142. No pod takes it yet. Measured in `CrewMapTest` on made-up ground that packs to 0.7 MB a box, near the 0.8 MB of layer 1, with the server's whole budget for boxes spent by four mates far from each other.

| | Tier 3 | Tier 5 | Limit in the test, tier 5 |
|---|---|---|---|
| Four mates digging at 1.5 blocks a second | 2.1 KB a second | 30 KB a second | 48 KB a second |
| Four mates falling at 20 blocks a second | | 56 KB a second | nothing owed 2 seconds after |
| One payload | 35 KB | 34 KB | 64 KB |
| The first box of all four | | 2.4 MB in 73 ticks | 100 ticks |
| Server memory for four offline mates' maps | 28 MB | up to 128 MB, four full maps | |
| Sent once a session, all explored apart | 15.4 MB, 22 s | up to 128 MB, about 3.5 minutes | |

- **The feed cannot fall behind for good.** The server writes at most 6 cubes of boxes a tick, however many pods scan, and a payload carries over 30.
- The last two rows are worked out from the 32 MB that a map may take, not measured. They need four mates who each filled a map of their own, and what is dug meanwhile comes after them. They are to be looked at again before a pod takes tier 5.

## Considered options

- **One stored map for each charter.** Rejected: it doubles the disk, needs a rule for what a leaver takes out of it (blocks do not say whose they are), and a second copy can disagree with the first.
- **Send each member's map as it is and let the client lay them.** No thread on the server. Rejected: a crew that rides together has nearly the same map five times, which is four times the traffic for nothing.
- **Lay them on the server thread.** Rejected: a cube takes about 0.1 ms, so it is either a slow fill or a slow tick.
- **Keep the leaver's ground for the crew.** Rejected: a leaver "stops sharing" in the issue's words, and it needs the stored map.
- **Everybody in the charter sees it once one pod has the part.** Rejected: then one part serves five pods, and the other map parts each serve the pod they are fitted to.
- **Follow a crewmate's waypoint directly.** Rejected for KEEP: the line under the objective would go when its owner removes it, logs a new one or leaves.

## Consequences

- A crew can lose sight of a good part of its mine when a member leaves.
- A tunnel that a crewmate remembers and somebody has filled since still shows as open, until that crewmate scans it again.
- With the best scanner a crew that explored apart for a whole campaign has a long first fill and holds four full maps in memory (above).
