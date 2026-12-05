---
status: accepted
---

# Find sets are charter-owned, placed for good, and pay one reward kind per layer

[#1878](https://github.com/pkeppeler/deepcharter/issues/1878) gives each layer's six finds ([#1659](https://github.com/pkeppeler/deepcharter/issues/1659)) a use besides the sale: a charter that places a whole set at the colony gets that layer's reward. The user settled the collection's rules on 2026-12-04, grilled with the orchestrator; this records them and the choices made in building them.

## Decision

- **The collection belongs to the charter (user decision).** Any member's placed find counts for everyone, as a Note does. The record is one versioned `SavedData` (`FindSetData`), keyed by `CharterId`: the finds placed on each set, where each set's plinth stands, the first colony's vault once made, and what came home from wrecked strongboxes. A charter keeps it while dormant.
- **A placed find stays for good (user decision).** It cannot come back out to sell, so the choice between selling and keeping is real. A plinth with a find on it cannot be broken (a `PlayerBlockBreakEvents.BEFORE` veto, and bedrock's explosion resistance); an empty one comes away as an item.
- **One plinth per set per charter, chosen by its first find (A).** One plinth block serves every set, rather than one block per set, so the colony needs no new item for each later layer. A second plinth refuses a set the charter already stands elsewhere. A plinth stands only on the colony's pad.
- **One model, not placed blocks (user decision).** The trophy is drawn by the plinth's block entity renderer, one block model per find, so it grows as finds arrive and cannot be taken apart or griefed block by block. Before the set is whole the plinth shows its count and "???", and no silhouette of what is missing. The models' one source is `tools/find_set_models.py`.
- **One reward kind per layer (user decision).** Layer 1 a perk (the scanners read finds from tier 1, twice as far), layer 2 a hidden vault (a payroll and the colony strongbox), layer 3 a unique part (the fossil sensor, which upgrades the passive listener, ADR 0145). A set's reward switches on, or its vault appears, the moment it completes, for every member, and its Note is filed for the charter.
- **The vault is placed at run time, not by worldgen (A).** Its place is chosen when the set completes and saved, in a chunk no other charter's vault holds; its room is carved, sealed first, inside one chunk when that chunk next loads (or by a check every second while it is loaded already), and held from clients until its light settles. No worldgen data or cost path changes. Each reward step is guarded on its own, and a whole set with no vault makes one the next time its plinth is used or ticks, so a failed step never leaves a set paid for and empty.
- **The reward parts are tracks of their own (A).** The strongbox and the fossil sensor are `ComponentTrack`s with one tier whose unit no recipe makes and no terminal sells (`ComponentTrack.source()` is `FIND_SET`; the terminal's lock is `TrackOffer.Lock.FIND_SET`, which names the layer), so fitting one takes no shop part's place, the hangar moves them with a pod's better parts, and a wreck keeps them. The strongbox's four slots are a pod attachment (`PodStrongbox`, versioned) outside the hold, which is why a Tally, a sale, a jettison and a salvage cannot reach them; a wreck or a write-off sends their contents to the owner charter's record, collected at the pit bell's plinth (an event, `PodStrongbox.GOES_HOME`, so the pod package does not reach into the colony's). They weigh as cargo, so a teleport drops them with the hold, and a scrapped wreck hands what its box kept to the scrapper. The pod drill never bores a plinth that holds a find (`DrillProof`).

## Considered Options

- **Each member collects alone.** Rejected by the user: the charter is the unit of progress, as for Notes.
- **Finds that can be taken back off the plinth.** Rejected by the user: the choice would cost nothing.
- **The trophy as placed blocks.** Rejected by the user: a build of blocks can be broken apart, and a half-built one shows what is missing.
- **The vault as a worldgen structure.** Rejected: it exists only for the charters that complete the set, at a place chosen then, and a worldgen change needs a cost pair.
- **The strongbox's slots as part of the hold.** Rejected: every reader of the hold (Tally, sale, jettison, salvage, wreck) would need a rule to skip them; slots apart need none.

## Consequences

- A later layer's set adds its finds, its part models in `tools/find_set_models.py`, a case in `FindSets`' reward switch and a Note.
- The layer 1 perk's window is up to twenty times the plain slice's volume at tier 5, so its scan reads only the chunk sections whose palettes can hold a find: the cost stays near the plain slice's while the window stays whole.
- The capstone for every set waits for layer 8 (#1879).
