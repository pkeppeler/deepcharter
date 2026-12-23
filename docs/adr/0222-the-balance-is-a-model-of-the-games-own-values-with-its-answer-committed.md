---
status: accepted
---

# The balance is a model of the game's own values, with its answer committed

Issue [#2294](https://github.com/pkeppeler/deepcharter/issues/2294), part of the opening's pacing target ([#2193](https://github.com/pkeppeler/deepcharter/issues/2193)). Differs on purpose from [ADR 0054](0054-the-feature-map-outputs-are-generated-not-committed.md).

## Context

About 40 price checks held each price to a number of "runs", and players still bought everything within minutes. A "run" was 26 seconds of digging, not a dive. It counted no minutes, no crew and no ore on cave walls. The user asked (2026-12-23) for an audit and "a model for upgrade progression", up to date and committed in the repo, so that the balance "can't drift, unless by design".

## Decision

- **One model plays a charter's climb dive by dive** (`test/support/balance`): out until the hold is full, the pod can lift no more or the tank says go home, then sell, mend, refuel and buy. It keeps the clock. It gives a time in minutes for every lasting thing the game sells, for one player and for a crew of four.
- **It reads the game's values and copies none:** the tuning records, the zone fills, the transmissions. A pod's stats come from a real pod with the parts on it, so what a liner or a sounder does to the drill is the game's own sum. Its own judgments about how people play are one enum, `Assumption`, each with its number, and its Javadoc lists the few that stand elsewhere.
- **What only the world can tell is measured.** `CaveOreSurveyTest` flies simulated pilots through real terrain and holds the ore they pass to `balance/cave-ore.txt`. The model reads that file.
- **Its answer is committed:** `balance/snapshot.txt`, one fact a line, in a fixed order, rounded. `tools/balance.sh` rewrites it. A change whose code gives another answer fails until the file is rewritten, so it is seen in review whatever caused it.
- **It has no targets yet.** The snapshot says that the balance moved, not whether it is good. Three curves were offered and the user found one curve too narrow (2026-12-23), so the targets come with [#2316](https://github.com/pkeppeler/deepcharter/issues/2316), as answers to six questions.
- **No payout or charge is left out quietly.** `balance/money-sites.txt` lists every class that pays or charges a charter, and whether the model counts it or why not. A new one fails until it has a line. The check is a scan of the source for the calls that pay and charge, so it is a stopgap: it does not see money that moves another way, nor a price that is only shown. [#2315](https://github.com/pkeppeler/deepcharter/issues/2315) replaces it with a list that every price must be entered in to exist.
- **The merge gate asks for words:** a PR that changes the snapshot has a `Balance change: <what and why>` line.
- **It runs on every push that changes the game,** whatever the affected-test graph says ([ADR 0116](0116-ci-runs-the-affected-tests-on-a-pr-push-and-the-full-suites-on-a-batch.md)), because it reads values from further away than the graph follows. A batch runs it on the merged tree, so two PRs that move the balance only together are caught there.
- **There is one model of income.** The old checks in runs are gone or count in its dives. `EarlyRunModel` keeps the zones and the bore that tests of creatures and hazards use, and works out no income.
- **Minutes count from the first pod in layer 1,** so a change to the opening does not move every line.
- **The drill's speed is an input, never a knob** (user, 2026-12-22). Nothing here suggests changing it.

## Why commit an output, when ADR 0054 does not

The feature map's outputs restate a file that is reviewed anyway. The snapshot shows what no other file shows: that a change to one ore moved forty upgrades. Its diff is the point of it. The cost is the same as before ADR 0054: two PRs that both move the balance conflict in the file. That is wanted, since each was judged against a balance that the other changed. Rounding to about a twentieth keeps small changes from touching the same lines.

## Consequences

- A change to a price, an ore, a fuel rate, a pod part or layer terrain runs `tools/balance.sh`, or `--survey` for terrain, and commits the diff.
- The model is right to about a third. It leaves out skill, building, getting lost and talking, so it is a ruler for changes and not a forecast of a session.
- What went with the old checks: the bands that held each part, suit tier and chassis to a number of runs, the floor under each layer 3 zone's income, and the literals of a layer 2 run from the outpost. The snapshot shows every one of those moves, and until #2316 nothing says how far is too far. The bands of items, creatures and finds were carried over from runs to dives by one factor for each layer, so none is looser, and no price moved.
- It is held to the one timed playtest, at the prices of that day, so a new price does not fail it. The next playtest's marks belong in the same test, with their own day's prices.
- **Nothing but the snapshot fails on a price.** What the model says of the balance, how far it hangs on each assumption included, is a line there, and `tools/balance.sh` accepts it. No other test of the model holds a number of minutes or dives that a new price could move.
