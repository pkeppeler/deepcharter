---
status: accepted
---

# Each player who signs on brings a salvage lot of crates into the yard

[#1945](https://github.com/pkeppeler/deepcharter/issues/1945): five players in three charters found the salvage crates short on a new map. The host asked for crates sized for a group of about six, in as many charters as they found. Builds on [ADR 0047](0047-the-surface-has-no-ore-the-bootstraps-metal-is-salvage-and-the-yard-is-a-biome.md) (the yard is a ring of crates that never come back) and [ADR 0117](0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md) (a Mole for each member). A call under the creative liberty of `designing-mechanics`; the numbers and the alternatives are in [mechanics.md](../design/mechanics.md#salvage-lots-1945-a).

## Decision

- **A lot for each player, once.** The first time a player is on a charter (they found, join or revive one), the Company sets down `SurfaceTuning.lotCrates` (24) salvage crates for them in the yard, in patches of 8. 24 is a Mole and a scanner for 9 players in 10, measured by `SalvageLotsTest`. The saved data `deepcharter:salvage_lots` (`SalvageLotsData`, version 1) records each player who has had a lot, by UUID, so leaving and founding again brings none.
- **The yard grows; it does not refill.** A lot's crate is the yard's crate (cache 0, the yard's loot table). Anyone may break it, and a broken one never comes back. ADR 0047's "the crates do not come back" stands, and the press stays the way to more.
- **A world that exists gets its lots.** A charter member with no lot gets theirs when they next log in, so a world made by an older build is helped the day it updates. The player is told in chat, with the count and the ring.
- **Set down where the yard's own crates stand, only when ticking.** Each patch is saved with its centre until a player is near enough for that chunk to tick (`isPositionEntityTicking`), checked once a second. Its crates go only where the yard's biome is, on the surface's own ground blocks, within 2 blocks of the centre's height, into air: never on a build, in a shaft or outside the ring, and never into a chunk that is not ticking, so no light packet is lost (m2-rules). A patch whose ground takes too few crates moves the rest to a new centre, up to `lotRerolls` (16) times, then gives up with a warning in the log. A centre is drawn uniformly over the ring's area, far enough inside its edges that the patch's spread stays in it.
- **Only in a world with a yard.** A world whose overworld generator cannot place `deepcharter:salvage_yard` (a superflat, another preset) grants no lot and records nobody, so a player there is not told of crates that cannot exist.
- **The ring is read from tuning.** `SurfaceTuning.yardInner` and `yardOuter` copy `density_function/surface/yard.json`; `SalvageLotsTest` fails when they differ. The biome check is the truth at set-down time, so a pack that moves the ring without the tuning only costs rerolls.

## Considered Options

- **More crates per new world.** Rejected: the friends' ring is already generated, so it helps the next map only, and a fixed count is sized for one crew size. It would also change worldgen and need a cost pair.
- **Crates that come back over time.** Rejected: the issue keeps "never respawn", and a regrowing yard makes the press pointless.
- **A top-up per charter founded.** Rejected: Moles are per member, so six players in one charter would get one top-up for six Moles.
- **Lots placed at grant time into unloaded chunks.** Rejected: loading a chunk on the server thread stalls the tick, and placing into a chunk that is not ticking loses its light update.

## Consequences

- A group of six now has about 315 crates for a 144-crate need (90th percentile) instead of about 170, so the first hour of a big group is easier than on main. A solo player gains 24 crates.
- An alternative account brings a lot too; on a friends' server that is the host's business.
- `SalvageLotsData` is a new saved data: `WorldDataGuard` watches it, and `SalvageLotsTest` checks that unreadable data never throws on the tick or the grant.
