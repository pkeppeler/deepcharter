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

A game-Java push's client run is now the changes job, the compile job and one wave of shards in a row: about 14 to 18 s, then 175 to 195 s, then 153 to 226 s (the changes, `client-compile` and shard jobs of runs 46429050265 and 46432228268), so 6 to 7 minutes to green, against about 4 minutes when the shards compiled from a warm cache. That breaks the 5-minute total-to-green rule ([ADR 0115](0115-no-ci-job-runs-longer-than-five-minutes.md)), and **the user accepted it as an exception on 2026-11-30** (PR #1800): a push that changes game Java may take 6 to 7 minutes to green, because the alternative was a red run on every ABI change and a `full-ci` relabel to get past it (about 17 minutes). Every job still fits its five minutes. #1801 wins about 45 s back by overlapping the shards' setup with the compile job (below). The exception the user accepted stays as accepted, 6 to 7 minutes; such a push now measures about 5 to 6.

The server shards and `build-checks` in `ci.yml` still compile for themselves on a warm cache; their overhead has not run out of time yet. If it does, the same flag extends to them. (It did: `build-checks` ran out of time on PR #2019, and [ADR 0176](0176-build-checks-runs-as-two-jobs-and-a-game-java-push-takes-the-compile-jobs-output.md) sends `ci.yml`'s jobs through its compile job on a game-Java push, by `game-java`.)

## Considered options

- **Count the self-compile in the shard overhead when packing.** With 160 s median and 196 s worst before the first test, a shard on a slow runner has under 60 s for tests (`(270 - 15) / 1.3 = 196`), and no room for a class over that weight: 17 classes weigh over 60 s (p90 79 s, max 104 s). Packing cannot fix it.
- **Start the shards with the compile job and have them wait for its output.** Would overlap the shards' checkout and cache restore with the compile. Not done here: it adds a polling wait inside every shard. #1801 took it up, in the gated form below: started with the compile job, a shard would idle for the whole compile inside its own five minutes.

## Amended: the shards set up while gametest compiles (#1801, PR #1821)

- `client-compile` compiles in two Gradle calls, `Compile main and client` then `Compile gametest`. A `client-compile-gate` job (`tools/ci_await.py step`) ends 20 s after the first call succeeds, and the shards need it instead of the compile job.
- A shard sets up (checkout, Gradle cache, assets, and the run's dependencies in a project cache of its own) while gametest compiles. It then polls for the `compiled-client` artifact of the compile job's current attempt (`tools/ci_await.py artifact`), downloads it and runs. The compile job's post steps no longer hold it back.
- The daemon registry moves to `$RUNNER_TEMP` in the shard, so the artifact's `.gradle/` does not hide the resolve call's warm daemon.

Why gated, not started with the compile job: a shard's deadline counts from its own start (ADR 0115). Started with the compile job, it would idle about 95 s, leaving (270 - 15) / 1.3 - 95 - 65 ≈ 36 s for tests, under many single classes. Released at the end of the first call, the shards still idled up to 28 s, and their setup rose to 68 to 73 s, over the budget's 65 s. The 20 s delay brings it back to about 45 s.

Measured on #1821's full runs, from the end of the artifact's upload to each first-wave shard's run step (median), against 39 to 67 s (about 50 s) on the runs above:

| Run | Change | Gate delay | Gametest step | Upload end to run step | Shard setup |
|---|---|---|---|---|---|
| 46556784872 | comment in `src/main` (client and gametest from the cache) | 0 | 24 s | 15 to 34 s (22) | 38 to 55 s |
| 46560388453 | ABI change in `src/main` | 0 | 67 s | 6 to 11 s (8) | 68 to 73 s |
| 46563637027 | ABI change in `src/main` | 20 s | 64 s | 3 to 26 s (5) | 43 to 64 s (45) |

Measured totals: the PR-tier game-Java runs 46516864487, 46515838200 and 46519165563 (before #1801) took 5:20, 5:56 and 6:44 from creation to the `client-gametest` aggregate; taking about 45 s off gives about 4:35 to 6:00. On #1821's three runs, the changes job's start to the last first-wave shard's end took 325, 353 and 356 s, against 438 and 415 s on the two full runs above. A finer shard split does not close the rest. The critical path is the changes job (about 18 s), then the compile up to its upload (about 137 s on an ABI change), then a shard's Gradle and Minecraft start (about 20 s). That leaves about 125 s for tests within 5 minutes, against 120 s of weight per shard that runs up to 1.35 times its weight. A split fine enough to fit would cut the per-shard budget to about 80 s and add shards, and a class heavier than that (17 weigh over 60 s, up to 104 s) cannot be split. The exception therefore stays as the user accepted it (6 to 7 minutes); a push that changes game Java now measures about 5 to 6.

## Amended: client-compile leaves Error Prone to ci.yml, and the gametest scan reads each file once (#2681)

`client-compile` took 258 s of its 300 in batch #2679. Its two Gradle calls were 218 s of that.

- Both calls pass `-PskipErrorProne=true`, which compiles without Error Prone and NullAway. javac's own lints and `-Werror` stay on.
- **The checks run in `ci.yml`.** Its `compile` job compiles the same three source sets with them for every PR that changes game Java, and the required check `build` fails unless that job succeeded. The merge gate accepts a head only when both workflows merged the same current main, so it is the same tree. `tools/tests/test_compile_checks.py` fails when `ci.yml` stops doing so, or when the flag reaches another compile.
- **The class files are the same bytes.** The flag also passes `-XDcompilePolicy=simple`, the order Error Prone makes javac compile in; with javac's own order one class of 4,275 differed, in a line number.
- **The flag is an input of the compile tasks**, set only when it is passed. Unchecked classes never come from the build cache in place of checked ones, and a compile without the flag keeps the keys `cache-seed.yml` fills. A shard that compiles for itself passes no flag.
- `scanGametestSources` runs beside the gametest compile and took about 90 s, so the step would have stayed that long without Error Prone. It read a method's body again for every call path that reaches it, and a file's code again for every marker it asked about; it now reads each once, with the same verdicts.
- The gate's 20 s delay is gone: the gametest step and the upload now take about as long as a shard's setup.

Measured on one 4-core cloud container about as fast as #2679's runner, each with a cold daemon and no build cache, in seconds:

| Task | Before | Now |
|---|---|---|
| `compileJava` | 43.5 | 10.9 |
| `compileClientJava` | 19.4 | 3.3 |
| `compileGametestJava` | 103.9 | 19.4 |
| `scanGametestSources` | 93.5 | 18.3 |

Garbage collection was 4 s of the 167 s of compiles, so a larger heap for the daemon gains nothing.

Not taken: the gametest source set in a job of its own. It needs the main and client classes, so that job would compile them again or wait for them, and the longest compile would stay as long as it was.

## Amended: the compile that the server shards wait for leaves the checks out too (#2698)

The server shards wait for `ci.yml`'s `compile` job, which took 159 to 250 s of its 300 in full runs of 2026-12-27, about four fifths of a compile being Error Prone and NullAway. The amendment above had `client-compile` rely on that job for the checks. They now run beside the shards instead.

- `compile` passes `-PskipErrorProne=true`, with the class files unchanged (compared file by file, PR of #2698).
- `compile-checks-main` compiles main and client with the checks. `compile-checks-gametest` downloads the compile job's output, skips `compileJava` and `compileClientJava`, and compiles gametest with them: its classes in the download were made with the flag, which is an input of the task, so Gradle makes them again. Two jobs, because one that compiles all three with the checks does not keep a slow runner under the budget of `gradle/ci-budget.txt`.
- Both run exactly when `compile` does, and `build` needs them. A run that skips `compile` compiles with the checks in `build-checks`, as before. `tools/tests/test_compile_checks.py` holds all of this.
- **Cache.** Both read the entry that `compile` reads (the seed, or the PR's own) and save none: a save under the same key would race the compile job's, and one under a key of their own would be preferred to a newer seed (#2686) and would take room in the 10 GB that the seed shares. So a source set that the PR changed compiles again with the checks in each later push, which the compile job did too on the push that changed it.
- **Cost.** The seed holds checked classes only, so `compile` no longer takes unchanged source sets from it on a PR's first push; without Error Prone they are cheap (the #2681 table). Its own save gives later pushes the unchecked ones.

Measured on CI run 52204342638, a full compile (no compile task from the cache), against the one `compile` job that did everything on batch #2679's runner. "Start" is the seconds from the Gradle step to "Configure project", the runner's speed; the last column scales the whole job to #2679's 19.8 s.

| Job | Job | Gradle step | Start | At 19.8 s |
|---|---|---|---|---|
| `compile`, before (#2679) | 250 | 210 | 19.8 | 250 |
| `compile` | 83 | 49 | 10.5 | about 160 |
| `compile-checks-main` | 99 | 82 | 16 | about 125 |
| `compile-checks-gametest` | 138 | 106 | 14 | about 195 |

The first server shard began 94 s after `compile` did.
