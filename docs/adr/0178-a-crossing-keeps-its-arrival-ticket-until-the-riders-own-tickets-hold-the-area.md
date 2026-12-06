---
status: accepted
---

# A crossing keeps its arrival ticket until the riders' own tickets hold the area

Issue [#1994](https://github.com/pkeppeler/deepcharter/issues/1994). Amends the release of the arrival ticket in [ADR 0089](0089-a-seam-is-crossed-by-a-swap-to-a-client-world-built-ahead-and-the-teleport-with-its-fade-is-the-fallback.md).

Under heavy load (the GameTest server pinned to one core), `SeamDataAheadTest` saw chunks of the arrival area sent twice to the same player in layer 2, the second copy in full and unchanged. A log of every chunk marked for sending, with its caller, and of each area chunk's sendable state per tick showed one sequence each time:

- The `deepcharter:seam_arrival` ticket holds the area while a vehicle nears the floor. At the crossing the approach ends, and the ticket lapsed 100 ticks after its last refresh, as ADR 0089 said.
- Vanilla gives a player's own chunks their `PLAYER_LOADING` tickets through a throttled dispatcher, nearest first (`DistanceManager.PlayerTicketTracker`). On one core it had given 14 of the area's 49 chunks theirs, or none, when the arrival ticket lapsed, so the rest stopped ticking at once.
- Over the next 2,000 ticks each got its ticket and ticked again. Vanilla offers a chunk to every player tracking it whenever it comes to tick (`ChunkMap.onChunkReadyToSend`), so each was sent again, in full, to a player that already held it.

ADR 0089 already named the race ("the area's ticket lapses before the player's own tickets take over") and #1694 skipped that offer once, for the chunks a crossing had skipped. A chunk the rider was sent the vanilla way (one that changed since it was sent ahead, one whose light was settling, the carved pocket, or all of them for a client without the seam channels) had no such guard.

## Decision

- **The crossing holds the ticket.** When a vehicle whose approach holds an arrival ticket crosses, `BreachService` calls `SeamStreaming.holdArrival` with the riders that arrived. Each tick it refreshes the same ticket (the approach's centre, `seamRadius`) every `seamRefreshTicks`, until each of those riders still in the level has a `PLAYER_LOADING` ticket of its own on every chunk of the area sent ahead within the view distance, or none of them is left in the level. Then the ticket lapses on its timeout, as before.
- **Why that condition is enough.** Vanilla's player ticket sits at the entity-ticking level (31) on each chunk within the view distance, so such a chunk, and through it each chunk next to it, keeps ticking once the arrival ticket goes: none of them stops and comes back. A chunk further out gets no ticket of the player's; it stops ticking for good and is never offered again, so it is never resent.
- **The view distance is vanilla's.** The tracker uses `Mth.clamp(viewDistance, 2, 32)` (`ChunkMap.setServerViewDistance`); the hold computes the same from `PlayerList.getViewDistance()`. A GameTest server reports 0, which is 2.
- **The tickets are read from the level's `TicketStorage`** (`getDataStorage().computeIfAbsent(TicketStorage.TYPE)`, the instance the chunk cache holds), through public methods: no mixin.
- **A crossing whose approach held no ticket** (it came from below the trigger zone, or was not streamed) is held by nothing, as before.

## Consequences

- Under load the arrival area keeps ticking from the approach through the crossing, instead of stopping about 100 ticks in and coming back over the next minute or two. A chunk is no longer sent twice to a player that held it: about 60 KB a chunk, up to the whole area (49 chunks, about 3 MB) for a client without the seam channels.
- The ticket lasts longer after a crossing, but only over chunks the riders' own tickets are about to hold. On an unloaded server they hold them within a few ticks, and nothing changes.
- A rider that stays where vanilla never gives the chunks their tickets (a spectator that does not generate chunks) keeps the ticket while it stays in the level. It holds the 81 chunks of one area, the same cost as the approach it came from.
- `SeamSender.takeHeldWhenReady` (#1694) stays. It now covers a crossing with no ticket of its approach, and any chunk that stops ticking for another reason.
- `SeamDataAheadTest.theArrivalTicketLastsUntilTheRidersOwnTicketsHoldTheArea` holds back vanilla's ticket on one chunk of the area (`PlayerTicketGate`, a test mixin on `TicketStorage.addTicket(long, Ticket)`): the arrival ticket must outlast its old lapse with that chunk sendable throughout, and lapse once the ticket is let through. It fails with the hold removed ("the arrival ticket lapsed 97 ticks after the crossing").
