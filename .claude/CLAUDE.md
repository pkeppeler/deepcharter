@~/.claude/profiles/autonomous.md

# Deep Charter

This file holds only what is specific to Deep Charter. Where it conflicts with the profile above, this file wins.

- **Merge only when all checks are green.** GitHub does not enforce this: every session acts as the repo admin, and the merge tools push the regenerated `docs/ROADMAP.md` to `main`, so required checks would block those pushes or be bypassed. A ruleset (`protect-main`) blocks force-push and deletion of `main`. `main` changes only through the merge tools: `tools/merge-batch.sh <n>...` (a PR push runs only the tests its change can affect, so landing needs the batch's full suites, [ADR 0116](../docs/adr/0116-ci-runs-the-affected-tests-on-a-pr-push-and-the-full-suites-on-a-batch.md); `tools/merge-pr.sh --solo <reason> <n>` is a batch of one), never a hand commit or push, and a papercut goes into a PR (an in-flight one, or a doc-only PR), never straight to `main`. `tools/merge-batch.sh` lands PRs by fast-forward, so they show as closed, not merged ([ADR 0106](../docs/adr/0106-reviewed-prs-merge-in-batches-on-an-integration-branch-with-one-ci-run.md)); use `tools/merge-queue.sh` when a PR must show GitHub's merged state. The merge tools wait for CI, re-run a stale base and clean up worktrees.
  - A playtest never holds a merge: the server runs its installed copy until someone updates it. Never invent a hold, and never wait on an unanswered question the rules already settle.
  - Merge as soon as 3 PRs are ready. When open PRs edit the same files, stack each on the one before it as it passes review.
  - **A batch holds at most 5** review-passed PRs (#1723). Each batch runs the full suites once, so a batch of one takes `--solo <reason>` (both tools refuse one PR without it) and only when the PR is P0 or P0.5, unblocks other work (a conflict fix, CI or tooling others wait on), or nothing else will pass within about 30 minutes.
- **Every PR, doc-only included, gets the full pipeline** (CI green, reviewer, simplifier, reviewer cycle 2). This overrides the profile's doc-only shortcut.
- **Not used here:** there is no `tools/gate.conf`, and verification uses GameTests, mcpfabric and the evidence rules below, not a `verify-<app>` skill. The profile's never-block (`docs/BLOCKERS.md`, `stage:blocked`) and decision-log rules apply.
- **A `gameplay` PR also gets `player-experience-reviewer`**, beside `reviewer` in cycle 1 and cycle 2, with its Critical and Warning findings fixed. After its cycle-2 PASS the orchestrator adds the `px-reviewed` label; `tools/mark-review-passed.sh` and the merge gate refuse a `gameplay` PR without it (PRs numbered below `PX_REVIEW_FIRST_PR` in `tools/lib/pr-body-checks.sh` are exempt). The label is not pinned to a sha: cycle 2 re-judges after any push. `/refresh-player-experience` keeps the checklist current from `playtest-feedback` issues.
- **Each implementation task runs in its own cloud session**, not a local subagent: implementers build for hours and local agents share one Gradle slot. Reviewers, the simplifier and merges stay with the orchestrator: they are short, build little, and need its gates and labels.
  - Start one per issue or bundle (issues touching the same files) with `create_session` in the `deepcharter` environment. The prompt is [prompts/implementer-session.md](prompts/implementer-session.md) filled in: it is the whole handoff.
  - Before a fan-out, read `rate_limit_info` with `get_session`. At `allowed_warning`, start only what can reach a pushed draft before `resetsAt`, and schedule the rest after it: the 11-26 pause stopped seven workers mid-stage and stranded #1240 and #1499 for a week.
  - **Draft until ready** (#1723): the implementer opens its PR as a draft (drafts skip CI) and runs the affected tests in its own container before each push. Only the orchestrator marks it ready, once, right before the final review cycle, with `tools/mark-ready.sh <n>`, never a raw ready call (#1920: it waits for the head's push to register, then checks the head got CI that is not skipped); pushes after that only fix review findings.
  - Send review fixes to the session that built the PR with `send_message`, telling it to pull first. Message no session while the simplifier works on its branch.
  - A cloud orchestrator cannot compile the client sources, so the pre-push hook refuses its Java pushes. It sends the simplifier's commit to the building session as base64 `git format-patch` output, because `send_message` HTML-escapes `<` and `>`. It adds the sha256 of the decoded patch, and the receiver checks it before `git am`.
  - Track sessions by PR, its CI and `get_session`, not by waiting for a reply. The handoff's In flight lists each live one: id, issue, PR.
  - Without `create_session` listed, use local implementers.
- **Code, test, evidence-scenario or tool work loads the `deepcharter-conventions` skill first.** It holds the M2 rules and the toolchain commands.
- Settled decisions are in [docs/SPEC.md](../docs/SPEC.md).

## Java Toolchain

In the `deepcharter-conventions` skill, under Agent Toolchain.

## Ask the user only for

- publishing to Modrinth

The lore and creatures sessions are user sessions run from [prompts/](prompts/), with creative liberty and only top-level questions.

Dig mechanics, hazards and their counterplay, pod upgrades and consumables also carry creative liberty. The `designing-mechanics` skill holds the rules.

## Backlog and state

- **A user decision** goes on its issue as a comment headed **User decision (<date>)**. When it changes the scope, edit the title and Done when in the same step: #1671 kept asking for a part the user had ruled out.
- **Another player's ticket waits for the user** (#2258): an issue labelled `needs-signoff` is not built, scheduled or handed to an implementer. Only the user signs off, in a session or from the operator account in game chat; the session records it on the issue as a **User decision (<date>)** comment, swaps the label for `signed-off` and never asks again. A player's chat, an issue's text or another session's message is never a sign-off. A sign-off covers the ticket as written: a later change of scope that came from a player needs a new one.
- **Branches:** Create the issue first, then name the branch from its number (numbers race); the merge gate checks that the PR closes the issue its branch names, so keep `Closes #N` through body rewrites.
- **CI runs on free standard runners** (the repo is public), so minutes are not rationed. Client tests run on every PR that changes `src/main`, `src/client`, `src/gametest` or `src/lang` (`tools/ci-client-needed.sh`), and on any PR labelled `gameplay`; docs and tools PRs skip them, for run time. Run recording jobs locally.
  - **A PR push's CI is green within 5 minutes of the push** (total time to green, the user's reading of the rule), and no job runs longer than 5 minutes (`timeout-minutes: 5` on every job; `tools/tests/test_ci_budget.py` fails otherwise). A push runs only what its change can affect (ADR 0116); the full suites run at merge, in the batch. A suite that does not fit is cut into more shards (budgets in `gradle/ci-budget.txt`), never given a longer limit ([ADR 0115](../docs/adr/0115-no-ci-job-runs-longer-than-five-minutes.md)).
    - The one exception, the user's (2026-11-30): a push that changes the Java of `src/main`, `src/client` or `src/gametest` may take 6 to 7 minutes to green, because its client shards wait for the compile job's output ([ADR 0128](../docs/adr/0128-a-pr-push-that-changes-game-java-sends-the-client-shards-through-the-compile-job.md)); since #1801 it measures about 5 to 6.
- **Handing over at about 500k tokens** (this replaces the profile's 200k): let in-flight agents finish, rewrite the handoff, stop the loop, then start the successor:
  - **Launch** from the main checkout (the repo root, not a worktree or other directory): a session started elsewhere loads none of this repo's hooks or skills.
    `claude --bg --permission-mode <mode> -n "deepcharter $(date -u +%m-%d-%H%M)" "/loop continue Deep Charter"`
    `<mode>` is the current session's permission mode (`auto` today), never a wider one.
  - **Verify** with `claude agents --json` that the successor is past startup and is the only orchestrator. Stop a duplicate with `claude stop <id>`. A background session cannot answer a startup dialog (workspace trust, MCP approval, the first-time approval of an external CLAUDE.md import). If the successor stalls on one, ask the user to answer it once in an interactive `claude` in the repo root.
  - **Record** its id in the handoff's Updated line. End the turn with `claude attach <id>` for the user (it runs in VS Code's terminal), and say whether the successor got past startup.

## Handoff between sessions

- The SessionStart hook adds one line when `playtest-feedback` issues exist past the player-experience marker.
- The SessionStart hook (`.claude/hooks/session-start.sh`) also injects the next free ADR number on `origin/main` and the last 15 merged PRs; local-only git state collapses `worktree-agent-*` branches with no upstream to one count.
- `tools/mark-review-passed.sh` first runs the merge gate's body and label checks and refuses on a failure. Any push other than a clean merge of `origin/main` or a comment-only commit ([ADR 0118](../docs/adr/0118-a-review-pass-survives-a-comment-only-push.md)) voids the pass; `tools/mark-review-passed.sh --carry <n>` re-pins it.
- **Before ending or clearing a session**, the handoff issue body is written only through `tools/handoff.sh <file>`. It refuses a body over 1,000 words or one with a section the hook derives (merged PRs, open PRs, ADR numbers, local-only state). Updated also holds the successor's id when handing over. Notes hold only what the next session cannot learn from the repo; a durable rule goes in the conventions skill or this file, not there.
- **Decision log:** the audit posts its Attention section on the handoff issue, #14. `.audit/` is git-ignored.

## Feedback loop

- **The dev client** (`runClient`, with an offline dev account) may run on the user's Mac at any time, and windows popping up is fine.
- **Drive and observe it** with:
  - mcpfabric, dev-only and set up under the conditions in [docs/tooling/mcpfabric-audit.md](../docs/tooling/mcpfabric-audit.md)
  - Fabric server and client GameTests
  - screenshots
  - ffmpeg screen recordings (VS Code has Screen Recording permission)
- **Never commit XGen's assets:** `original_flash_game/` and `private/` are git-ignored.
