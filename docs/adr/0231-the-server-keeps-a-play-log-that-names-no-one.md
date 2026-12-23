---
status: accepted
---

# The server keeps a play log that names no one

[#2317](https://github.com/pkeppeler/deepcharter/issues/2317): the balance model is checked against one timed playtest. Each session with friends should correct it.

## Decision

- **One JSON object a line in `deepcharter-playlog.jsonl`, in the world's own folder.** Nothing is sent anywhere and nothing is shown to a player. `tools/playlog.py` reads it.
- **Every line has `v` (1), `type`, `player` and `minutes`.** `player` is a number in the order players joined; no name and no UUID is written. `minutes` is that player's play time in the world, so time away does not count. `type` is `dive`, `purchase`, `loss` or `back`. A reader skips a line it cannot use.
- **A dive** is one pilot's trip in one pod, from leaving the colony and every outpost to the sale, a wreck, or coming home with nothing. It is written only if it reached a layer. A haul waits for its sale and is `kept` if the pod goes out again. A tug makes no dive.
- **A loss writes two lines:** `loss` at once, and `back` when its pilot is next down, with what became of the pod (`restored`, `given_up`, `towed_home`, `left`) and the minutes between. A pilot who never dives again still leaves the loss.
- **What a line needs from before it is saved with the world** (`PlayLogData`: the player numbers, dives still out, losses), so a restart or a logoff loses no dive.
- **At 8 MiB the file is moved to `.1`,** over the one before, so a world holds at most 16 MiB. Lines are appended where they happen: they are a few hundred bytes and a few a minute. A failed write is logged once and the line dropped.

## Considered Options

- **A writer thread with a queue.** Rejected: at this rate it saves nothing, and a queue can lose lines at a crash.
- **Reading the dives out of the server log.** Rejected: it rotates, holds names, and has no hull or haul figures.
- **One line a loss, written when the pilot is next down.** Rejected: the pilot who quits after a loss is the one the model most needs to see.

## Consequences

- A change to a line's meaning bumps `v`, and the tool learns both.
- The play time of a player who is away when a tug brings their dive home is the last one seen.
