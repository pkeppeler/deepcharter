---
status: accepted
---

# The server keeps a play log that names no one

[#2317](https://github.com/pkeppeler/deepcharter/issues/2317): the balance model is checked against one timed playtest. Each session with friends should correct it.

## Decision

- **One JSON object a line in `deepcharter-playlog.jsonl`, in the world's own folder.** Nothing is sent anywhere and nothing is shown to a player. `tools/playlog.py` reads it.
- **Every line has `v` (1) and `type`** (`dive`, `purchase`, `loss` or `back`, and one `start` in a world that began at a later stage, [ADR 0232](0232-a-new-world-can-start-at-a-later-stage-with-the-kit-the-balance-model-gives.md)). `player` is a number in the order players joined; no name and no UUID is written. `minutes` is that one player's play time in the world, so time away does not count. A reader skips a line it cannot use.
- **A dive** is one pilot's trip in one pod, from leaving the colony and every outpost until its haul goes, a wreck, or coming home with nothing. It is written only if it reached a layer.
- **A dive's clock is its own pilot's, never a rider's.** `seconds` counts only the time that pilot was in the pod, to within one look (a second); walking about at the dig site is not counted, because it cannot be told from dying there or going to town. `start_minutes` is when the dive left.
- **Each ore is counted once:** `ores` is what the hold gained since the dive left.
- **Money is counted once:** only `sale` and `order` give `dollars`. A sale gives all that sold, and `carried` says how much of it earlier dives had left aboard. A haul taken out again is `kept`; one withdrawn or dumped is `withdrawn` or `dumped`; all give no dollars. A sale is the sale of that pod, not any sale.
- **A loss writes two lines:** `loss` at once, on the clock of whoever had the controls, and `back` when that player is next down, with what became of the pod (`restored`, `given_up`, `towed_home`, `left`), whether it was at home already, and the minutes between. A pilot who never dives again still leaves the loss. A loss whose player's clock is not known (nobody flying, owner away) writes neither.
- **A pad's fare** is taken after its countdown, outside any action, so the pad says when it has billed one (`PadEvents.BILLED`): `what` is `pad_fare`, `price` the whole fare however it was paid, `player` whoever pressed. Any other charge no action claims has no `player` and no `minutes`.
- **A tow is kept:** a wreck towed home and then scrapped stays `towed_home`. A write-off is `given_up` with its cost, towed or not.
- **What a line needs from before it is saved with the world** (`PlayLogData`: the player numbers, dives still out, losses), so a restart or a logoff loses no dive.
- **At 8 MiB the file is moved to `.1`,** over the one before, so a world holds at most 16 MiB. Lines are appended where they happen: they are a few hundred bytes and a few a minute. A failed write is logged once and the line dropped.

## Considered Options

- **A writer thread with a queue.** Rejected: at this rate it saves nothing, and a queue can lose lines at a crash.
- **Reading the dives out of the server log.** Rejected: it rotates, holds names, and has no hull or haul figures.
- **One line a loss, written when the pilot is next down.** Rejected: the pilot who quits after a loss is the one the model most needs to see.

## Consequences

- A change to a line's meaning bumps `v`, and the tool learns both.
- The play time of a player who is away when a tug brings their dive home is the last one seen.
- A work order's pay is in the log only when its delivery empties a dive's hold.
- The market and the repair station each gained an event (`MarketEvents`, `RepairEvents.TELEPORTED`), so that the log is told what emptied a hold and does not guess, and the pad one for its fare.
