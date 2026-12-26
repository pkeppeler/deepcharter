---
status: accepted
---

# build-checks runs as two jobs, and a game-Java push takes the compile job's output

Issue #2020. Amends [ADR 0115](0115-no-ci-job-runs-longer-than-five-minutes.md) (its job table), [ADR 0116](0116-ci-runs-the-affected-tests-on-a-pr-push-and-the-full-suites-on-a-batch.md) ("No compile job on the PR tier") and extends [ADR 0128](0128-a-pr-push-that-changes-game-java-sends-the-client-shards-through-the-compile-job.md) to `ci.yml`, as its Consequences said it would if `build-checks` ran out of time.

Amended 2026-12-26 (#2524): the checks run as three jobs. `build-checks` leaves out `checkstyleGametest` and `spotlessCheck` too, which run in `build-style`, selected, skipped, required and read by the merge gate as `build-health` is. At 492 thousand lines of Java `build-checks` had reached its budget. `checkstyleGametest` was its longest task and the one it ended on, on one thread, so it left first; the first CI run of that cut still had `build-checks` at 89 s of tasks and `build-style` at 55. On a 4-core container moving `spotlessCheck` as well takes `build-checks` from 57 to 43 s and `build-style` from 46 to 50. On CI they then took 50 and 52 s, in one run. Moving the Checkstyle of the main sources instead gives 48 and 50 s. A 2 GB heap for `checkstyleGametest` made no clear difference. The seconds, the runs they come from and the room left are in `gradle/ci-budget.txt`; the figures below are those of 2026-12-06. `tools/tests/build_jobs_gate_check.py` compares the jobs' Gradle calls with the task graph of `build` and fails a task that is in no job or in two.

## Measured

On PR #2019 at 765ad3b21, `build-checks` printed `BUILD SUCCESSFUL in 4m 47s` and was cancelled at the 5-minute limit (job 146231031708), so `build` failed on a green build. Over the 13 `build-checks` jobs of 2026-12-06 that ran:

- **Overhead** (the job's start to its first Gradle task): setup 15 to 36 s, then Gradle's start and configuration 23 to 59 s (no configuration cache entry is ever reused in CI); together 38 to 81 s, p50 68.
- **With the compile job's output, or with every compile task from the build cache** (7 jobs): the tasks took 79 to 134 s, the job 129 to 206 s.
- **Compiling game Java for itself** (6 jobs, every one a PR-tier push on a warm cache that changed `src/main`, `src/client` or `src/gametest` Java): the tasks took 139 to 237 s, the job 192 to 311 s. The one cancelled is of this kind.

A profile on a 4-core container (CI's runners have 4) shows why splitting tasks alone cannot fix the second kind. With `--rerun-tasks` the build took 163 s, and its critical path is `compileJava` (41 s, Error Prone) then `compileClientJava` (16 s) then `compileGametestJava` (61 s) then `buildHealth`'s analysis of the gametest bytecode (`computeActualUsageGametest`, 41 s): 159 s of the 163. Every part that holds `buildHealth` or the gametest checkstyle sits on that chain. Alone, `buildHealth checkstyleGametest checkTestOnlyMembers` took 138 s there, about 200 s on CI plus the overhead: no room.

After a downloaded compile (`-x compileJava -x compileClientJava -x compileGametestJava`, as CI runs it), the profile is: `build -x runGameTest` 83 to 95 s; without `buildHealth` 61 to 69 s; `buildHealth` alone 40 to 44 s. The heaviest tasks are `checkstyleGametest` (26 to 44 s), the dependency analysis (`computeActualUsage*` and `explodeJar*`, about 100 s of CPU together), `scanGametestSources` (20 to 28 s), `checkEnumSwitchGate` (19 to 26 s), Spotless (17 to 25 s) and `checkstyleMain` and `checkstyleClient` (14 to 20 s each).

## Decision

- **A push that changes game Java takes the compile job's output.** `tools/ci_affected.py` prints `game-java` (`true` for any change to a `.java` file under `src/main/java`, `src/client/java` or `src/gametest/java`, the same test as `client-compile`). `ci.yml`'s `compile` job runs when it is `true`, beside a full run and a cold cache, and the shards, `build-checks`, `build-health` and the gate-check jobs download its output. The `build` aggregate fails a run whose plan needed the compile job and skipped it. Any other PR-tier push on a warm cache still compiles for itself, wholly from the build cache, which measured like a downloaded compile (98 s of tasks).
- **`buildHealth` runs in its own job, `build-health`.** `build-checks` runs `build -x runGameTest -x buildHealth` and the client run tasks' dry run; `build-health` runs `buildHealth`. Between them they run every task `build -x runGameTest` did, which `tools/tests/test_build_shards.py` checks from the two Gradle calls. `build-health` has the same `needs` and `if` as `build-checks`, so the plan selects and skips both alike; it only reads the Gradle cache, which `build-checks` still saves, and it sets up no Python (no task it runs calls any).
- **`build` needs both.** The aggregate passes only when `build-checks` and `build-health` each succeeded, or were both skipped because nothing Gradle reads changed, and compares `build-health`'s merged main with the plan's like the others. The merge gate (`tools/lib/ci-gate.sh`) holds `build-health` to `build-checks`' rule once the head has a run of it, and reads its `merged-main` notice; CI from before has none and is read as before.
- **A budget that grows with the code.** `gradle/ci-budget.txt` holds the overhead (81 s, the worst measured) and each job's task seconds at 360 thousand lines of Java (97 and 62 s: the container's shares at CI's worst ratio to it, 134 / 95). `tools/tests/test_ci_budget.py` scales the task seconds by the Java lines the tree has now and fails a job whose overhead and tasks, times 1.3, pass 280 s. Today: `build-checks` 231 s, `build-health` 186 s; the single job would have been (81 + 134) * 1.3 = 280 s, at the edge, which is what #2020 saw. `build-checks` reaches 280 s with about 38 % more Java.

## Why this cut

- The cut that shortens the longest part after a downloaded compile is the one that takes the dependency analysis away from the source checks: `buildHealth` is the only task that reads every source set's bytecode, and its analysis tasks are about 100 s of CPU that otherwise compete with checkstyle and Spotless for 4 cores.
- Cutting the gametest side away instead (`buildHealth`, `checkstyleGametest`, `checkTestOnlyMembers`) gave 30 and 70 s: its longest part was no shorter, because `scanGametestSources` then `checkstyleGametest` is itself a 55 s chain, and it needs three task names kept in step in two jobs rather than one.
- A third job would add another 38 to 81 s of overhead for a part that is mostly overhead already.

## Consequences

- A game-Java push's `build-checks` and server shards now start after the compile job (102 to 178 s on the runs above) instead of compiling for themselves (the self-compiling server shards of the same runs took 237 to 294 s, also near the limit). Its time to green on `ci.yml` is about the compile job plus the longest of them, about 5 to 6.5 minutes, inside the 6 to 7 minutes the user accepted for such a push in ADR 0128, whose client path is as long.
- `ci.yml` has one more job per Gradle run, about 1.5 minutes of runner time.
- A new heavy check task is not seen by the budget test until CI measures it; the budget then needs re-measuring from that run's logs.
- Only CI can confirm the split's numbers: the job seconds above are the container's profile scaled to CI, not yet measured on CI.
