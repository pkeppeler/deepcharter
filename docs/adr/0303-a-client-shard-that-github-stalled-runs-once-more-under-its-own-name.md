---
status: accepted
---

# A client shard that GitHub stalled runs once more, under its own name

GitHub is sometimes slow to hand a job its actions or its checkout. A client shard's five minutes (ADR 0115) count that time, so a stalled shard with long tests runs out of it with no test failed. The client run is then red, and the merge tools repeat all of its shards (#2670).

## Decision

- **The rule is one tool.** `tools/ci_stalled.py` reads the log of each shard that did not succeed. A shard is stalled when its set-up took `client-stalled-setup-seconds` (`gradle/ci-budget.txt`) or more, it ended at the client action's deadline, and the game was still writing to its log. Any line that only a failed run writes (Fabric's report of a failed test, a crash, a server exception) makes it red first, whatever else the log says.
- **A shard that never reached its tests** counts as stalled when its job could not be set up, when an action could not be downloaded, or when it lasted that long before it ended. A set-up step that failed fast is red.
- **What cannot be read is red**: a missing or empty log, one without the runner's last lines, or a listing without every shard.
- **Waiting for the compile job counts as set-up.** The first wave of a full run waits for it on every run, and can cross the line with no stall at GitHub: in run 52098491514, 9 of its 10 shards took 90 s or more. A first-wave shard that is too heavy can therefore pass on its second try. The weights still catch it: `tools/tests/test_ci_budget.py` fails when a shard holds more than `client-shard-seconds`, and a shard that passes 80% of its time is in the batch summary's warning (#2403).
- **One try, in the same run.** The job `client-gametest-stalls` runs only when a shard did not succeed. If every such shard is stalled, and they are no more than `client-again-shards`, `client-shard-again` runs the same steps (one YAML anchor) for those shards. One real failure among them means no second try: the run is red whatever the others do.
- **The first try stays red, and the second one has its name.** The merge gate judges a check by its newest run, so a pass takes the stalled run's place. The aggregate `client-gametest` passes only if every second try did, and names the shards.
- **A shard's clock starts with its job**, at the start of the runner's `Runner.Worker` process. It used to start after "Set up job", so a slow one ended in the silent kill at five minutes.

## The server shards have no second try

They have the same set-up, but no stall has failed one. In 14 full runs of 12-27 (392 shards) the set-up took p50 23 s and at most 100 s. The two shards that ran past five minutes, 306 and 311 s, had usual set-ups of 31 and 24 s: their tests were too heavy, which #2638 fixed. Since then the heaviest shard of each run left 71 to 132 s for its set-up. A server shard also has no deadline of its own, so its log does not say that it ran out of time. If one fails this way, give it that deadline first and then this tool.

## Consequences

- The merge gate leaves `client-gametest-stalls` itself out: a red one would outlive a green re-run of the whole run, which skips it. A stall costs about 30 s for the decision and one more shard, up to five minutes.
- GitHub shows the workflow run as failed or cancelled after a stall, even when its aggregate passed. Read `tools/merge-pr.sh --check <n>`, as for every other verdict.
- A change to a message of the client action or of the test log that the rule reads fails `tools/tests/test_ci_stalled.py`.

## Rejected

- **The first try ends green with a "stalled" output, and only the aggregate judges.** A shard that tested nothing would then be a passing check, and the gate trusts passing shards. It also needs a job on every run to look for the output.
- **The shard's own step says "stalled".** It cannot when the job ends before that step, and a shard has Python only when it takes the compile job's output. It still measures its set-up and prints it.
- **Re-running the one job through the API.** It copies the run's other jobs without their annotations (#1094).
- **A longer limit or more shards.** Every run would pay for it.
