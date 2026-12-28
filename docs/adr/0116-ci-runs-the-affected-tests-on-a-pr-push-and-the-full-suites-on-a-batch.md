---
status: accepted
---

# CI runs the affected tests on a PR push and the full suites on a batch

Amended 2026-11-28 (#1721) by [ADR 0122](0122-a-pr-push-selects-the-gametests-its-changed-members-reach.md): a change reaches tests by the member names it touched, a hub and a test pass nothing on, a change is followed one game class deep, and init code, lang keys and assets are narrowed instead of running everything. The entry-point and mixin-reach rules below are replaced; a changed mixin still runs everything.

Amended 2026-11-30 (#1788) by [ADR 0128](0128-a-pr-push-that-changes-game-java-sends-the-client-shards-through-the-compile-job.md): a PR-tier client run that changes the Java of `src/main`, `src/client` or `src/gametest` runs the client compile job, and its shards download its output.

Amended 2026-12-24 (#2332): a changed file whose change reaches no test no longer runs nothing. A hub (more than 40 referrers) passes on only the names its change touched, so its override bodies and class header were silent (`TerminalBlock` at 40 referrers selected its users' tests; at 41, none). Any changed Java file that reaches no test now runs the tests of its package, or of the nearest package above that has any, the ones that name its type most often first; `why-full` names it and the log lists what was left out. A hub is judged suite by suite, since the graph stops following it: one server test that shares a lang key says nothing about the client suite. A non-hub the graph reaches in one suite only gets no fall-back in the other, as the graph followed all its references. The balance classes do not count as reaching, as every change to the game runs them. A change of comments and layout alone, a file under `evidence/`, and a test-support file nothing refers to still run nothing. A test mixin, and a class `fabric.mod.template.json` names as an entrypoint, run both suites whole: no Java file refers to them, and they can change every test.

The fall-back has `fallback-server-shards` and `fallback-client-shards` of `gradle/ci-budget.txt` beside what the change selects, within one wave (`server-wave-shards`, `client-wave-shards`), and each silent file gets its best test even past both. The cap keeps a push in its time: a whole suite is many waves of jobs, and the `pod` package's own tests are about 15 server and 35 client shards against waves of 6 and 10, so neither can be the fall-back. The cap, about half a wave, trades coverage for time; the batch's full suites stay the proof. A cap that fills the wave costs about twice the jobs per hub change.

Amended 2026-12-24 (#2374, #2376): two changes a push ran no test for, and the batch found 10 to 25 minutes in.

- A test that repeats a lang value word for word names no key. `tools/lang_repeat_gate.py` (pre-push hook and `tool-tests`) fails a branch that changes or removes a value while a string literal of `src/gametest` still holds one of its parts between placeholders, of 15 letters or more, that no value has any more; literals joined by `+` (parentheses and char literals included) or `.concat(` are read as one. The planner also runs any test that repeats a part of a changed value, gone or not, since a value with a sentence added still holds the old one and an equality check on it fails. Neither sees a sentence built another way; the gate's header lists them.
- An asset whose naming files reach no client test (a GUI sprite named by `PanelLook` and drawn by the hub `CrtDraw`) ran no client test and said nothing. It now takes the fall-back of a silent hub: the client tests of the naming files' packages, under the same caps, with the reason in `why-full`; with no client test in any package above, the client suite runs whole. Each changed event of `sounds.json` is judged on its own; a `.ogg` file is judged once over all the events that play it, so one a client test sees hides the others.

Amended 2026-12-25 (#2174): a changed `X.java` of `src/main` or `src/client` (still in the tree, changed beyond comments and layout) also always runs `XTest` and `XClientTest` when they exist: a test may reach its class only through an event and name none of its members.

Amended 2026-12-28 (#2735): a changed class that extends a container screen or its menu also runs `ScreenLayoutClientTest`, and a change to how a pod moves over a hole (`_POD_OVER_HOLE` in `tools/ci_affected.py`) runs one `LaterStart*ClientTest` class for each stage: both walk what changed without naming it. A batch still runs every later start.

Issue #1592, part 2 of #1574. [ADR 0115](0115-no-ci-job-runs-longer-than-five-minutes.md) cut every suite into shards that fit five minutes: 29 client shards, 16 server shards, 8 tool-test parts, a compile job each for CI and the client suite, and the aggregates, about 50 jobs. Run on every PR push, that is more than the account's concurrent-job cap allows more than one PR at a time, and most pushes change one class.

## Decision

- **Two tiers.** A PR push runs the build (compile and the gates in `build-checks`, Spotless in `build-style` (#2524)), the tool tests and only the GameTest classes its change can affect. A batch PR (head ref `batch/*`), a PR labelled `full-ci` when it is pushed, and a change that can reach every test run the full suites.
- **The mapping is `tools/ci_affected.py`.** Run by the `ci-plan` job (server suite) and the `client-changes` job (client suite) on the PR's changed paths, it prints the classes, the shard count and the matrix. A class is affected when it is a changed file or mentions, by name, a class that is, transitively through main, client and test-support code (a test class is a leaf). Docs, tools and the shard weights affect no test. It falls back to the whole suite for build files, workflows and actions, mixins, data and lang resources, a file that reaches a mod entry point (`DeepCharter` runs both suites whole, `DeepCharterClient` the client's; nothing in the code names an entry point, so a chain that ends there has no test to select), a file that reaches a mixin (the suites it applies to), a change under `src/` it does not understand, any `src/` path it does not understand, and an affected set over half the suite's weight. Textures, models and sounds run the whole client suite and the server classes that name an asset path.
- **A partial run is the same machinery.** `-PgametestClasses=<names>` (new) and `-PclientTests` select the classes, `-PgametestShard` and `-PclientShard` split them, and the count is the fewest shards whose heaviest holds the budget of `gradle/ci-budget.txt`. With no class selected the shard jobs and the compile job are skipped.
- **Each aggregate says which tier ran.** `build` and `client-gametest` record a `ci-tier` notice, `full` or `pr` (none, from before the tiers, counts as `full`). `tools/lib/ci-gate.sh` reads it, accepts a head with no shard only when the notice says `pr`, and, when landing, refuses a PR-tier head with `[pr-tier]`.
- **The merge tools.** `tools/merge-pr.sh --check <n>` takes either tier and prints which, so review and the stage labels run on PR-tier green. Landing needs the full tier: `--direct` and `--ci <batch pr>` refuse a PR-tier head with `[pr-tier]`. `tools/merge-pr.sh <n>` and `tools/merge-batch.sh <n>...` land through a batch PR (a lone PR is a batch of one, #1567), whose head ref `batch/*` runs the full suites, so a PR-tier head lands there. `tools/merge-queue.sh` stops on the refusal and names them. A PR can land directly when its own CI was full, because the change reaches every test or it carried `full-ci`.

## Time to green

The user's reading of the rule (#1574): a PR push's CI is green within 5 minutes of the push, end to end; the full suites at merge may take longer. So this tier is the core of the rule, and [ADR 0115](0115-no-ci-job-runs-longer-than-five-minutes.md)'s shards are for the merge.

What a push runs, and what keeps it short:

- **`build-needed`.** The plan says whether any changed path is one a Gradle task reads: the deny list of `tools/ci-reuse-compiled.sh` (docs, tools, workflows, agent files, root prose) is the list of paths it does not, except the Java gates and gate checks under `tools/`. When none is, `compile`, `build-checks`, the shards and the gate checks are skipped, the `build` aggregate records a `ci-gradle` notice, and the merge gate takes the skipped `build-checks` on the strength of it. A docs or tools push runs only the tool-test parts, the plan and the aggregates.
- **No compile job on the PR tier.** (Amended by [ADR 0176](0176-build-checks-runs-as-two-jobs-and-a-game-java-push-takes-the-compile-jobs-output.md), #2020: a push that changes game Java runs the compile job, and every Gradle job of `ci.yml` takes its output.) `compile` runs only for a full run, whose shards download one compile. A PR-tier `build-checks`, shard or gate job compiles for itself, beside the others, so the critical path is the longest of them and not compile plus that. Each takes the compile of the source sets it did not change from the Gradle build cache (`org.gradle.caching` is on in CI, `tools/ci-gradle-resolve.sh`), which `cache-seed.yml` fills from main on a push that touches `src/` and `build-checks` saves for the PR's later pushes.
- **A diff against the PR's base branch**, not against main's tip: the same paths for a PR into main, and measurable on a throwaway PR into another branch.

Measured on throwaway PRs into this branch (2026-11-27, one probe commit each; the account's queue held jobs 2 to 5 minutes before a runner, so the table gives the time of the jobs on the critical path and not the wall clock, which is in the last column):

| Push | Critical path (job seconds) | Sum | Wall clock with the queue |
| --- | --- | --- | --- |
| docs only | `setup` 4, plan 16, tool-test parts 70 to 134, aggregate 9, between-job gaps about 15 | about 165 | 13 min 40 s |
| tools only (`tools/merge-queue.sh`) | `setup` 4, plan 22, parts 70 to 142, aggregate 7, gaps about 15 | about 170 | 18 min |
| one server class, cold cache | `setup` 4, plan 20, `build-checks` 259 (its Gradle build 223), aggregate, gaps | about 310 | 18 min |
| one server class, warm cache | `setup` 3, plan 26, `build-checks` 207 (58 tasks from the cache, `compileJava` and `compileClientJava` among them), gaps and the aggregate about 25 | about 260 | 7 min 53 s |
| the same, client side | `client-changes` 11, one client shard 216 to 222, aggregate about 10 | about 250 | 6 min 12 s (of 3 min 30 s of it before a runner started the first shard) |

So a docs or tools push is green in about 3 minutes and a source push in about 4 minutes 20 seconds when the cache is warm, with no queue. Cold, a source push is 5 minutes and 10 seconds: `build-checks` compiles from nothing. The cache is cold for a PR's first push until main's seed has run once after this lands (`cache-seed.yml` now fires on `src/`); a PR's later pushes find its own `build-checks` entry. With the queue the account's other runs make, the wall clock is what the last column says, and no change to this workflow shortens it.

Cold cache: a PR-tier job that compiles for itself from nothing took 260 to 277 s on the first probe push (a client shard was cancelled at the limit), which at best leaves no margin. So the plan looks up a marker that `cache-seed.yml` saves after it has filled main's Gradle cache (a lookup only, nothing downloaded). Without the marker (a repository whose seed has not run, or whose entries GitHub's 10 GB cache evicted) the run takes the compile job's output, like a full run: `compile` runs, and the shards, `build-checks` and the gate checks download it and skip their compile tasks. No job then compiles from nothing, and none has timed out; the push takes the compile job's time before them. With the marker, the run is the warm one measured above. Seeding on every main push that touches `src/` or a Gradle input keeps the marker, and the entries it stands for, fresh.

The tool-test parts always run, on every push: the Python and shell parts take 70 to 142 s together in parallel and need no Gradle, so the plan does not choose among them. The plan, the diff base and the labels are read when a run starts: a re-run of a run keeps the labels and base it had, so a `full-ci` label added after a push needs a new push.

A full run (a batch, `full-ci`, or a change to a build file or workflow) takes the merge tier's longer time, as the user accepted.

## Concurrent jobs

GitHub's usage-limits table allows 20 concurrent jobs on the Free plan, 40 on Pro, 60 on Team, per account. The records of 6,936 jobs over the last five days show 40 running for 10,550 s on 2026-11-27, so the account is on Pro with 40. Measured: when other sessions' runs fill it, a PR's jobs wait 4 to 6 minutes for a runner.

| Run | Jobs | Peak at once |
| --- | --- | --- |
| Full `CI` (batch) | plan, compile, 9 tool parts and 3 gate-check jobs, 16 server shards, the 3 checks jobs, aggregates | about 10 (shards in waves of 6) |
| Full `Client tests` (batch) | changes, compile, 36 client shards, aggregate | 10 (waves of 10) |
| PR tier, one class changed | plan, 9 tool parts, 3 gate-check jobs, `build-checks`, `build-style` (#2524), `build-health` and 1 server shard, each compiling for itself (no compile job), aggregates; the client suite's changes job and the shards its classes reach | about 17 |
| PR tier, docs or tools only | plan and the 9 tool parts, aggregates: no Gradle job | about 9 |

A batch holds about 20 of the 40 and a PR run 9 to 17, so a batch leaves room for one to two PR runs, and a batch CI takes about 15 minutes (three waves of five-minute client shards). Were the plan Free (20), one batch fills it and the rest queue.

Since 2026-12-27 (#2681) there are 15 tool parts, not 9: about 15 jobs at once for a push of docs or tools only, and about 23 for one class changed.

## Why

- Over-approximating by name is conservative where it matters. A class that uses another through a string, a registry id or a mixin target is not seen, which is why mixins, data and lang resources run everything; Java code that names what it uses is. Every PR still passes the full suites once, in the batch, before it lands, so a miss costs a red batch and a split, not a broken `main`.
- The tier is read from the notice, not recomputed by the gate. The gate has no checkout of the PR's tree, and the plan job is the one place that knows what it chose.
- The batch rather than a label that forces the full tier on a PR push. The batch is the way to land (a lone PR is a batch of one since #1567), and it already reruns on a stale base.

## Alternatives

- Run the full suites on every push and raise the cap. The cap is the plan's; the next plan is paid.
- A static map from source directories to test classes. It rots as classes move, where the name graph is read from the code.
- Pin the main every job of a run merges. Shards queued for minutes merge a later main than the first, and the aggregate then fails ("merged different mains"), which a pin in `merge-main` would end; that action runs main's copy, so it needs its own PR first.

## Consequences

- A PR's review and CI feedback take the PR tier (a few jobs); landing takes a batch's full CI. The queue (`tools/merge-queue.sh`) stops on `[pr-tier]` and names `merge-batch.sh`.
- The mapping, the count and the gate rules have tests (`test_ci_affected.py`, `merge-pr*.test.sh`, `merge-batch.test.sh`), and the planner's shard arithmetic is the same mirror `test_ci_budget.py` checks the full counts with.
- A batch PR is the only run that exercises the full matrix on most days, so a break in the full tier (a shard count too small, a class over the budget) shows there first; `test_ci_budget.py` runs on every PR for that reason.
