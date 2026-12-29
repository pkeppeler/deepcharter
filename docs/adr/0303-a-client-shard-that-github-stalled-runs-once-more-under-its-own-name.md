---
status: accepted
---

# A CI job that GitHub stalled runs once more, under its own name

GitHub is sometimes slow to hand a job its actions or its checkout. A client shard's five minutes (ADR 0115) count that time, so a stalled shard with long tests runs out of it with no test failed. The client run is then red, and the merge tools repeat all of its shards (#2670). The jobs of `ci.yml` have the same limit, so the rule covers them too (#2697); what differs there has its own section below.

## Decision

- **The rule is one tool.** `tools/ci_stalled.py` reads the log of each shard that did not succeed. A shard is stalled when its set-up took `stalled-setup-seconds` (`gradle/ci-budget.txt`) or more, it ended at the client action's deadline, and the game was still writing to its log. Any line that only a failed run writes (Fabric's report of a failed test, a crash, a server exception) makes it red first, whatever else the log says.
- **A shard that never reached its tests** counts as stalled when its job could not be set up, when an action could not be downloaded, or when it lasted that long before it ended. A set-up step that failed fast is red.
- **What cannot be read is red**: a missing or empty log, one without the runner's last lines, or a listing without every shard.
- **Waiting for the compile job counts as set-up.** The first wave of a full run waits for it on every run, and can cross the line with no stall at GitHub: in run 52098491514, 9 of its 10 shards took 90 s or more. A first-wave shard that is too heavy can therefore pass on its second try. The weights still catch it: `tools/tests/test_ci_budget.py` fails when a shard holds more than `client-shard-seconds`, and a shard that passes 80% of its time is in the batch summary's warning (#2403).
- **One try, in the same run.** The job `client-gametest-stalls` runs only when a shard did not succeed. If every such shard is stalled, and they are no more than `client-again-shards`, `client-shard-again` runs the same steps (one YAML anchor) for those shards. One real failure among them means no second try: the run is red whatever the others do.
- **The first try stays red, and the second one has its name.** The merge gate judges a check by its newest run, so a pass takes the stalled run's place. The aggregate `client-gametest` passes only if every second try did, and names the shards.
- **A shard's clock starts with its job**, at the start of the runner's `Runner.Worker` process. It used to start after "Set up job", so a slow one ended in the silent kill at five minutes.

## The jobs of ci.yml (#2697)

`build-shard 14` of run 52187413220 took 166 s to download the compiled build, where the run's 27 other shards took 4 to 15, and GitHub cancelled it at five minutes with its tests still passing.

- **Covered:** every job that takes the compile job's output: the server shards, `build-checks`, `compile-checks-gametest`, `build-style`, `build-health` and the gate checks (`tool-tests-gates`). `ci-stalls` decides for all of them at once, and each has a second-try job with its steps, its name and one YAML anchor. A test fails when a job that downloads the output is not covered.
- **Not covered:** `compile-checks-main`, which downloads no build; when it fails, no other job gets a second try (#2698). And the `tool-tests-part` jobs. They download no build, none has stalled, and a part is budgeted at 155 s of its 300 (`gradle/ci-budget.txt`), so it takes a longer stall to end one. A part that failed also means no second try for the others: the run is red anyway.
- **The end of the log is GitHub's.** These jobs have no deadline of their own. A job cancelled at its limit logs only `The operation was canceled.`, as any cancelled job does, so the rule also asks that the job had lasted its five minutes by then. The set-up is the time from the job's start to the step that runs Gradle.
- **The same line, 90 s.** In the 36 full attempts of 12-27 and 12-28 (`gradle/ci-budget.txt` has the runs), 1018 server shards' set-up took p50 24 s and p99 70, and the 216 other jobs' p50 27 and p99 79. Five green or red jobs took 100 to 146 s and still ended in time; a job that reached its Gradle step gets a second try only if it also ran out of time.
- **What the line lets through:** a shard that is somewhat too heavy, after a set-up of 90 s or more, gets a second try as well, though after a usual set-up it would have fitted. That hides no failed test: the second try must pass whole. The weights still catch such a shard, as for the client's first wave.
- **How long a job may be silent** before it counts as hung: 90 s, and 180 for the gate checks, whose one Gradle run keeps its output to itself, and for `compile-checks-gametest`, where Error Prone on that set wrote nothing but its task header for 89 s on a mid-speed runner, about 126 on a slow one (#2698). The longest silences of green jobs were 55.5 s (`build-shard 10`) and 133 s (`tool-tests-gates 18`), and a slow runner takes 1.3 times as long. A limit that is too short costs more than one job its second try, because one red job ends it for all. A hang that happens every time runs into the limit again in the second try.
- **At most `ci-again-jobs`** of them run again, one wave of server shards.

## Consequences

- The merge gate leaves `client-gametest-stalls` and `ci-stalls` themselves out: a red one would outlive a green re-run of the whole run, which skips it. A stall costs about 30 s for the decision and one more job, up to five minutes; the limit of each job bounds it at ten.
- `build` and `tool-tests` wait for `ci-stalls`, so each reports when the slower of the two suites is done. The run itself ends later only by the seconds of two aggregates that start after the last shard, about 7 s each.
- GitHub shows the workflow run as failed or cancelled after a stall, even when its aggregate passed. Read `tools/merge-pr.sh --check <n>`, as for every other verdict.
- A change to a message of the client action or of the test log that the rule reads, or to the step that runs a job's Gradle, fails `tools/tests/test_ci_stalled.py`.

## Rejected

- **The first try ends green with a "stalled" output, and only the aggregate judges.** A shard that tested nothing would then be a passing check, and the gate trusts passing shards. It also needs a job on every run to look for the output.
- **The shard's own step says "stalled".** It cannot when the job ends before that step, and a shard has Python only when it takes the compile job's output. It still measures its set-up and prints it.
- **Re-running the one job through the API.** It copies the run's other jobs without their annotations (#1094).
- **A longer limit or more shards.** Every run would pay for it.
- **A deadline inside each job of `ci.yml`**, as the client action has. It would take seconds from every shard for the message, and the cancelled log already says enough.

## Amendment (2026-12-28, #2755): a third and last try

In run 52399760192 GitHub stalled shard 65 twice, and the merge tool repeated all 78 shards for it.

- **A job whose second try also stalled runs a third time**, in the same run, under the same name. `client-stalls-again` and `ci-stalls-again` run the first stalls job's steps over the second tries, so `judge` is the rule for every try. A second try that failed a test, crashed, hung or was too heavy makes the run red at once.
- **Which log is the second try's.** It has the first one's name. `tools/ci_stalled.py` takes the listed job of that name that was not skipped and has the highest id, and asks again until there are two.
- **The jobs of `ci.yml` too**, six of them beside `ci-stalls-again`. A red `build` is never repeated by a merge tool, so a second stall there cost the whole batch.
- **The cap holds for each try** (`client-again-shards`, `ci-again-jobs`).
- **There is no fourth try.** A third try that fails leaves the aggregate red, naming what stalled once and twice. The merge tools then do what they did before: they repeat the whole `Client tests` run once for a `[client-only]` failure, and stop on a red `build` or `tool-tests`.
- A stall that lasts both tries costs about 30 s more for the decision and up to five minutes for the job; each job's own limit bounds a run's chain at fifteen.
- **Our own downloads that give up** (`##[error]Network failure`, from `merge-main` or `tools/ci-gradle-actions.sh`) count as a job that never began, as the runner's "Failed to download action" does.

## Amendment (2026-12-29, #2755): a checkout that is slow, not dead

The first limit on a checkout, under 1000 bytes a second for 20 s (#2746), let the real case through. In run 52410973460 the lazy fetch of `client-gametest-shard 25`'s checkout took 236 s, was never slow enough to be given up, and ended green, so no second try ran. That fetch is 14.4 MB: a healthy one takes a few seconds, and that one averaged about 61,000 bytes a second (worked out from the size; the log has no rate).

- **The speed limit is 200,000 bytes a second over 15 s**, for every transfer we set one on. In a clone from a cloud container the server began to send after 0.4 s and was done in 2 s.
- **The first checkout also has `timeout-minutes: 1`.** Of 941 checkout steps in 11 recent runs all but 7 took 15 s or less, and those 7 took 62 to 297 s. The runner reports a step ended by the limit as failed, so the second checkout runs. `actions/checkout` removes a leftover `index.lock` itself.
- **A step between them runs `pkill -KILL '^git'`.** The runner signals only the action's process, so its `git` can live on beside the second checkout.
- **Our own fetches have a time limit for each try too** (`merge-main`, `tools/ci-gradle-actions.sh`).
- **The second checkout has `timeout-minutes: 2`**, so it cannot eat the whole job.
- **A job whose second checkout failed is stalled**, however fast it failed: two quick give-ups end at about 50 s, under `stalled-setup-seconds`. `tools/ci_stalled.py` knows the step by GitHub's default name for it, so a checkout step has no `name:`.
- **The job's end is the last cancellation in the log.** A checkout ended by its limit writes one too.
- **The `git ls-remote` of `ci.yml`'s `setup` and the fetch of `tools/record-merge-ref.sh`** have a time limit as well.
- **The later tries are shown by a drill that stays** (`merging.md`): a real stall cannot be called up, and a commit that plants one would be red. Under the label `stall-drill`, the first two tries of shard 1 of each suite get a git proxy on a closed port in their checkouts.
