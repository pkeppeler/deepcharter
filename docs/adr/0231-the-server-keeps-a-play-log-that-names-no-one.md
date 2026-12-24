---
status: accepted
---

# The server keeps a play log that names no one

[#2317](https://github.com/pkeppeler/deepcharter/issues/2317): the balance model is checked against one timed playtest. Each session with friends should correct it. [#2350](https://github.com/pkeppeler/deepcharter/issues/2350): the user decided on 2026-12-24 that what moves the economy is logged by construction, and that the log also sees a player stop.

## Decision

- **One JSON object a line in `deepcharter-playlog.jsonl`, in the world's own folder.** Nothing is sent anywhere and nothing is shown to a player. `tools/playlog.py` reads it.
- **A kind of line is one record of the sealed `Line`,** written by one exhaustive switch; its components are the keys. A new kind does not compile until it is written, and `test_playlog_lines.py` holds `playlog.py` to the same kinds and keys. `write` takes only a `Line`.
- **Every line has `v` (1) and `type`** (`dive`, `money`, `loss`, `back`, `session`, `pod` or `moved`, and one `start` in a world that began at a later stage, [ADR 0232](0232-a-new-world-can-start-at-a-later-stage-with-the-kit-the-balance-model-gives.md)). A new kind needs no new `v`: a reader skips a type it does not know. `player` is a number in the order players joined; no name and no UUID is written. `minutes` is that one player's play time in the world, so time away does not count. A reader skips a line it cannot use.
- **A dive** is one pilot's trip in one pod, from leaving the colony and every outpost until its haul goes, a wreck, or coming home with nothing. It is written only if it reached a layer.
- **A dive's clock is its own pilot's, never a rider's.** `seconds` counts only the time that pilot was in the pod, to within one look (a second); walking about at the dig site is not counted, because it cannot be told from dying there or going to town. `start_minutes` is when the dive left.
- **Each ore is counted once:** `ores` is what the hold gained since the dive left.
- **Money has one door.** Every verb of `CharterData` changes the account or the debt through one method, which writes the `money` line: each entry of the economy in the payment (`entry`, `units`, `dollars`, and `list`, the registered figure the model reads), `account_change`, `debt_change`, `account` and `debt`. `player` and `minutes` are whoever's action it ran in, and are left out for what nobody did: a message's bonus is nobody's even inside an action. `test_playlog_doors.py` fails a change to an account or a debt outside that method. An operator's money is `operator/deposit` or `operator/spend`.
- **Money is counted once:** the report's money comes from `money` lines alone. A dive's `dollars` says what its own sale or work order paid, for figures of that dive. A sale gives all that sold, and `carried` says how much of it earlier dives had left aboard. A haul taken out again is `kept`; one withdrawn or dumped is `withdrawn` or `dumped`; all give no dollars. A sale is the sale of that pod, not any sale.
- **Pods have one door.** `Pods` makes a pod, takes it out of the world or says it changed, each with a `PodReason`, and writes the `pod` line (`why`, `chassis`; no player). A pod is not logged until it is in the world, so a placed wreck is `found` alone. A pod that a command or the void takes is `destroyed`: the unload says its removal destroys it and the door did not ask. `checkPodDoorGate` reads the compiled classes and fails a pod made or removed elsewhere (`// pod-door: <reason>` excepts one). It does not see a pod held as a plain `Entity`, nor one made by `/summon`, from NBT or added with a bare `addFreshEntity`. A tug's line comes when it is removed, at the end of the tick.
- **The hold has one door.** Every verb of `PodCargo` that changes it takes a `HoldReason`; outside the `pod` package the hold hands out copies only, so the one way left is a live stack from the pod screen's vanilla slots (`holdSlot(i).getItem()`, `menu.slots`), whose change is counted at the next `changed`. The cargo counts what ore and finds went in or out since its last change, so a stack moved within it is nothing. A dive's line gives `in` and `out` by `<reason>/<ore or finds>`; what no dive line takes is a `moved` line when the pod next dives or is removed, or as the server stops. What came in less what went out is what the hold holds, from when the log began counting: ore a save already held has no `in`.
- **`session` is one stay of a player in the world:** `start_minutes` and `minutes`, the deepest `layer` and `zone` they have been, their charter's `account` and `debt`, the `chassis` and `parts` of the pod they last piloted (a tug aside), `last` (`dive`, `loss`, `purchase` or `none`: the last of these the log has of them, in this stay or an earlier one) and `after_minutes` since it. It is written as they leave or the server stops. A crash soon after can have it written again when they next join, and the report keeps the last line for one player and start. The running stay is saved with the world, so after a crash it is written when they next join, as far as the last save.
- **A loss writes two lines:** `loss` at once, on the clock of whoever had the controls, and `back` when that player is next down, with what became of the pod (`restored`, `given_up`, `towed_home`, `left`), whether it was at home already, and the minutes between. A pilot who never dives again still leaves the loss. A loss whose player's clock is not known (nobody flying, owner away) writes neither.
- **An old log still reads:** `purchase` lines are no longer written, and the tool takes them beside the `money` lines of a part.
- **A tow is kept:** a wreck towed home and then scrapped stays `towed_home`. A write-off is `given_up` with its cost, towed or not.
- **What a line needs from before it is saved with the world** (`PlayLogData`: the player numbers, dives still out, losses, and each player's stay; version 2, and version 1 is still read), so a restart or a logoff loses no dive.
- **At 8 MiB the file is moved to `.1`,** over the one before, so a world holds at most 16 MiB. Lines are appended where they happen: they are a few hundred bytes and a few a minute. A failed write is logged once and the line dropped.

## Considered Options

- **A writer thread with a queue.** Rejected: at this rate it saves nothing, and a queue can lose lines at a crash.
- **Each feature fires an event that the log hears.** Rejected: a new way to move something is missing until somebody remembers (the user, 2026-12-24).
- **Reading the dives out of the server log.** Rejected: it rotates, holds names, and has no hull or haul figures.
- **One line a loss, written when the pilot is next down.** Rejected: the pilot who quits after a loss is the one the model most needs to see.

## Consequences

- A change to a line's meaning bumps `v`, and the tool learns both.
- The play time of a player who is away when a tug brings their dive home is the last one seen.
- The strongbox is not counted: ore moved into it reads as `by_hand` out, and what leaves it after is in no line. Its slots hand out the stored stacks, which are changed in place, so counting it needs more than a diff at its writes.
- A pod in a corrupted chunk is gone with no line: noticing it would need a list of every logged pod and a look into chunks that are not loaded.
- A world started at a later stage (#2345) is not told apart here; its own change marks it.
- The report's "nothing they could buy" is an account under the next tier of every part, at the model's prices.
