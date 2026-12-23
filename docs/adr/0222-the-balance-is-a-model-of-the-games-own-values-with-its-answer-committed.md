---
status: accepted
---

# The balance is a model of the game's own values, with its answer committed

Issue [#2294](https://github.com/pkeppeler/deepcharter/issues/2294), part of the opening's pacing target ([#2193](https://github.com/pkeppeler/deepcharter/issues/2193)). Differs on purpose from [ADR 0054](0054-the-feature-map-outputs-are-generated-not-committed.md).

## Context

About 40 price checks held each price to a number of "runs", and players still bought everything within minutes. A "run" was 26 seconds of digging, not a dive. It counted no minutes, no crew and no ore on cave walls. The user asked (2026-12-23) for an audit and "a model for upgrade progression", up to date and committed in the repo, so that the balance "can't drift, unless by design".

## Decision

- **One model plays a charter's climb dive by dive** (`test/support/balance`): out until the hold is full, the pod can lift no more or the tank says go home, then sell, mend, refuel and buy. It keeps the clock. It gives a time in minutes for every lasting thing the game sells, for one player and for a crew of four.
- **It reads the game's values and copies none:** the tuning records, the zone fills, the transmissions. Its own judgments about how people play are one enum, `Assumption`, each with its number.
- **What only the world can tell is measured.** `CaveOreSurveyTest` flies simulated pilots through real terrain and holds the ore they pass to `balance/cave-ore.txt`. The model reads that file.
- **Its answer is committed:** `balance/snapshot.txt`, one fact a line, in a fixed order, rounded. `tools/balance.sh` rewrites it. A change whose code gives another answer fails until the file is rewritten, so it is seen in review whatever caused it.
- **Minutes count from the first pod in layer 1,** so a change to the opening does not move every line.
- **The drill's speed is an input, never a knob** (user, 2026-12-22). Nothing here suggests changing it.

## Why commit an output, when ADR 0054 does not

The feature map's outputs restate a file that is reviewed anyway. The snapshot shows what no other file shows: that a change to one ore moved forty upgrades. Its diff is the point of it. The cost is the same as before ADR 0054: two PRs that both move the balance conflict in the file. That is wanted, since each was judged against a balance that the other changed. Rounding to about a twentieth keeps small changes from touching the same lines.

## Consequences

- A change to a price, an ore, a fuel rate, a pod part or layer terrain runs `tools/balance.sh`, or `--survey` for terrain, and commits the diff.
- The model is right to about a third. It leaves out skill, building, getting lost and talking, so it is a ruler for changes and not a forecast of a session.
- It is held to the one timed playtest. The next one's marks belong in the same test.
