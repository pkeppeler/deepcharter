---
status: accepted
---

# A player's waypoints are an attachment on the player, sent to them alone

[#2289](https://github.com/pkeppeler/deepcharter/issues/2289): a player who has Map memory places waypoints of their own, in a mine 2,000 blocks deep. This ADR settles where they are kept, who may place one, what is sent, and which one has the line under the objective.

## Decision

- **They are one versioned attachment on the player** (`WaypointState.TYPE`): whether they may place more, the waypoints, and the followed one. It is saved with the player, so a logout or another pod does not touch it, and it is copied on a death.
- **A place is x, depth below sea level and z,** as the wreck's marker has it ([ADR 0225](0225-the-marker-to-a-players-wreck-is-sent-to-them-alone-and-steps-round-the-hud.md)). Depth counts across layers, so one in another layer reads right from anywhere. Outside the surface and the layers (the Nether, the End) none can be placed, and the list says of each "Not in this world".
- **They are synced to their owner's client and no other** (`AttachmentSyncPredicate.targetOnly`). The play log holds nothing of them, and no log line holds a name.
- **The client asks, the server decides** (`WaypointRequestPayload`). A request names no player, so nobody can reach another's. The server cleans the name (24 characters, no formatting codes or control characters), holds the count to 32 and keeps the place inside the world. It does not check that the place is explored: a mark shows only what the player put there.
- **Being aboard a pod with Map memory once opens them for good.** It is recorded on the player. A crewmate who rides in such a pod gets them too.
- **With no Map memory any more, nothing changes:** the waypoints stay in the world and in the list, and new ones can be placed. The map itself does need the part.
- **The wreck is followed while no waypoint is.** A new wreck takes the line once. When it is home, hidden, restored or given up, the waypoint it took the line from has it again, unless the player chose otherwise meanwhile. Each wreck has an id of its own on its sighting (`WreckSightings` version 3), so a tow makes no new wreck, and a Mole restored and wrecked again while its owner was away does. Hiding or removing the followed waypoint gives the line back to the wreck.
- **One HUD part draws them all, the wreck among them** (`client/waypoint/WaypointHud`), so they step round each other. The wreck's own state stays where it was (`WreckSightings`, `WreckMarkers`).

## Considered options

- **A file for each player, as the explored map has.** Rejected: 32 waypoints are under 2 KB, where the map is megabytes.
- **A saved record of the world, keyed by player.** It would let the server reach a player who is offline, which #2290 may want for a crew's shared ones. Rejected for a player's own: the attachment comes with sync, death and versioning. A shared waypoint is the crew's, so it belongs in the crew's record anyway. (It does since #2290: [ADR 0237](0237-a-crews-maps-are-laid-over-each-other-as-they-are-sent-and-never-stored-together.md).)
- **Keep them on the client, as JourneyMap does.** Rejected for the reasons in [ADR 0219](0219-explored-ground-is-kept-by-block-on-the-server-in-a-file-for-each-player.md): they are lost with the computer, and a client cannot tell one world at an address from the next.
- **New ones only with a pod that has Map memory, or the part in the charter's hands.** Rejected. A player who has just lost that pod deep down has the most use for a mark. The rule would also have to know every pod of the charter, loaded or not, and a player on foot could not see why it refuses. What a new part buys is the map.
- **Open them for the whole charter when one pod has the part.** Rejected: a charter's record would then hold a player's right, and leaving the charter would take it.

## Consequences

- One ride as a crewmate's passenger is enough. It costs the shop at most one $250 part for each player.
- Two waypoints at one place are allowed. In the world they show as one that says how many more there are.
- An unreadable attachment is kept as it is. Its owner has no waypoints and can place none until a build that reads it.
