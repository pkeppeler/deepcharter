---
status: accepted
---

# A PR push that changes game Java sends the client shards through the compile job

Amends the "No compile job on the PR tier" point of [ADR 0116](0116-ci-runs-the-affected-tests-on-a-pr-push-and-the-full-suites-on-a-batch.md) for the client suite. Issue #1788.

## Measured

ADR 0116 lets a PR-tier client shard on a warm cache compile for itself, taking each source set it did not change from the Gradle build cache. A change to the Java of `src/main` or `src/client` misses that cache for its own source set, and an ABI change misses it for every source set that compiles against it, so every shard recompiles. PR #1786 changed `TerminalView`'s ABI, and its client shards ran out of their 270 s deadline on four heads in a row. Over the 27 shard jobs of runs 46396177666, 46405339001 and 46410226702:

- the compile tasks (`compileJava` to `runClientGameTest`) took 25 to 106 s inside each shard, 79 s at the median;
- the job's start to its first test was 103 to 196 s (median 160 s), against p50 61 s and max 97 s for a shard that downloads the compile job's output (`gradle/client-overhead.txt`).

Per-class durations were within runner noise: only the compile moved.

A change to `src/gametest` Java alone costs less but still too much. On run 46309577929 (PR #1779, gametest Java only), `compileJava` and `compileClientJava` came from the cache and `compileGametestJava` (Error Prone on) ran, and the one shard reached its first test 119 s after its start, 58 s over the p50. A shard packed to the 120 s budget would then need (119 + 120) * 1.3 = 311 s on a slow runner, past the 270 s deadline. In the same sample of runs, the shards whose every compile task came from the cache (run 46310448392, 15 shards) reached their first test in 43 to 80 s.

## Decision

- `tools/ci_affected.py` prints `client-compile`: `true` for a full run and for any change to a `.java` file under `src/main/java`, `src/client/java` or `src/gametest/java` ("game Java" below; a deletion or rename counts by its paths), `false` otherwise.
- The `client-compile` job runs when that output is `true` or the cache is cold, and the shards download its output and skip their compile tasks, as on a full run. A PR-tier run that changes only lang, assets or nothing Gradle reads keeps compiling in the shards, from the cache.
- The `client-gametest` aggregate fails a run whose plan needed the compile job and skipped it, with its own message: the job's `if:` disagrees with the plan, which a re-run does not fix.

Any Java change counts, ABI or not: telling them apart needs a compile, and a non-ABI change still recompiles its own source set in every shard.

## Consequences

A game-Java push's client run is now the changes job, the compile job and one wave of shards in a row: about 14 to 18 s, then 175 to 195 s, then 153 to 226 s (the changes, `client-compile` and shard jobs of runs 46429050265 and 46432228268), so 6 to 7 minutes to green, against about 4 minutes when the shards compiled from a warm cache. That breaks the 5-minute total-to-green rule ([ADR 0115](0115-no-ci-job-runs-longer-than-five-minutes.md)), and **the user accepted it as an exception on 2026-11-30** (PR #1800): a push that changes game Java may take 6 to 7 minutes to green, because the alternative was a red run on every ABI change and a `full-ci` relabel to get past it (about 17 minutes). Every job still fits its five minutes. #1801 wins time back by overlapping the shards' setup with the compile job.

The server shards and `build-checks` in `ci.yml` still compile for themselves on a warm cache; their overhead has not run out of time yet. If it does, the same flag extends to them.

## Considered options

- **Count the self-compile in the shard overhead when packing.** With 160 s median and 196 s worst before the first test, a shard on a slow runner has under 60 s for tests (`(270 - 15) / 1.3 = 196`), and no room for a class over that weight: 17 classes weigh over 60 s (p90 79 s, max 104 s). Packing cannot fix it.
- **Start the shards with the compile job and have them wait for its output.** Would overlap the shards' checkout and cache restore with the compile and win back about a minute. Not done here: it adds a polling wait inside every shard. It is the next step, #1801.
