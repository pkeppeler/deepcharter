---
status: accepted
---

# A crossing keeps a copy whose light is settling, and its watch sends the light

Issue [#1997](https://github.com/pkeppeler/deepcharter/issues/1997). Amends the crossing's skip in [ADR 0089](0089-a-seam-is-crossed-by-a-swap-to-a-client-world-built-ahead-and-the-teleport-with-its-fade-is-the-fallback.md), slice 2, and adds a source of records to the net of [ADR 0068](0068-a-held-chunks-light-is-compared-after-its-hold-and-a-change-no-broadcast-sent-is-sent.md).

## Context

ADR 0089 skips a chunk the rider was sent ahead "unless the chunk changed since ... or `LightSync` is settling its light". The second condition exists because a copy built while light was pending may carry old light, and the net had no record of what the rider was sent: a rider in layer 1 does not track the layer-2 chunk, so a watch drops it within one comparison (`retainAll(tracking)`). The resend is safe, but it costs a full chunk where a light packet would do. A chunk sent ahead averages about 62 KB. On `SeamDataAheadTest`'s watched site, a crossing that met 12 watched chunks sent 740,754 bytes for them.

## Decision

- **Each copy sent ahead has a record.** `SeamSender` takes the light print (`LightSync.lightPrint`) of each chunk it sends ahead, before it builds the packet, and keeps it with the rider's seam. Light published in between can only cause an extra light packet, never a missed one.
- **A crossing keeps a watched copy.** At the crossing, a chunk the rider was sent ahead, and which has not changed since, is skipped even while `LightSync.watching` holds. The rider's print is handed to the chunk's watch (`LightSync.keepSeamCopy`, which opens one if there is none). The watch compares it once the chunk can be sent, as it does any player's record, and sends one light packet if the light differs. A chunk that is not loaded (`keepSeamCopy` returns false) is sent again in full, as before.
- **Holds and ring offers leave a kept copy to its watch.** The end of a hold already skipped a rider whose crossing skipped the chunk. An armed ring offer now skips such a rider too, but only when the chunk's watch holds that rider's record (`keptAtCrossing`). A copy skipped while no watch was open, and later offered while the chunk could not be sent, has no record (`watchNet` records only a sendable chunk's players), so the offer sends it.
- **Unchanged:** the stale rule (any block change in the 3x3 makes the copy stale, and a stale copy is sent again), the fresh carve's skip, the missed window and the held set of #1694.

## Consequences

- On the watched site, the crossing sends 12 full chunks (the carve's) instead of 24, and about 31 KB more in light packets: about 710 KB less a crossing.
- A rider can hold a kept copy whose light is old for as long as the chunk stays held. It is put right when the hold ends, the time a full resend would have taken to arrive anyway.
- One `lightPrint` per chunk built ahead, once a tick per chunk, shared by every rider.

## Considered and rejected

- **Keeping the rider's record in the watch while it is in layer 1**, as #1997 first suggested. That would change `compareLight`'s `retainAll(tracking)` for every watch, and leave a record in `LightSync` for a rider that never crosses.
- **A record for every skipped chunk, watched or not.** It would also cover a copy whose light changed while no watch was open. But it would cost a 100-tick watch on 49 chunks a crossing, and no measured case needs it.
