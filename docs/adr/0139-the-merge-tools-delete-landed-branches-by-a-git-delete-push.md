---
status: accepted
---

# The merge tools delete landed branches by a git delete push

[#1852](https://github.com/pkeppeler/deepcharter/issues/1852): by 12-04, 217 remote branches were left, most from landed PRs and `batch/*` runs. [ADR 0106](0106-reviewed-prs-merge-in-batches-on-an-integration-branch-with-one-ci-run.md) has the batch tool delete each original PR's branch and its own batch branch, and it called `gh api -X DELETE repos/.../git/refs/heads/<b>` with its error dropped. The cloud sessions' GitHub proxy refuses that write with HTTP 403, so since the orchestrator moved to the cloud no branch was deleted and nothing said so. A landed branch still compares as "ahead of main" (the batch squashes), which hid the few branches that hold unlanded work.

## Decision

- **One delete, in `tools/lib/branch-delete.sh`.** `merge-batch.sh` (so `merge-pr.sh --solo`), `merge-pr.sh --direct` (so `merge-queue.sh`) and `tools/branch-sweep.sh` call `delete_remote_branch <branch> [<sha>]`.
- **A delete-only `git push` first, REST second.** `git push origin :refs/heads/<b>` goes through the git proxy, the same path the landing push to `main` takes, and `.githooks/pre-push` skips a delete-only push. The REST delete is the fallback for a checkout whose push is refused.
- **Leased on the landed sha.** An original PR's branch is deleted with `--force-with-lease=refs/heads/<b>:<sha>`, where `<sha>` is the head the batch squashed (or the sha `--direct` merged). A branch pushed to since keeps those commits. The REST fallback reads the tip first and keeps the branch when it moved.
- **Only once `main` holds the landing.** The batch deletes after its fast-forward push succeeds; `--direct` after the merge call. A retired batch's own branch is deleted as before.
- **Never fails the merge.** Each outcome is logged (`deleted branch`, `already gone`, `warning: left branch`, `warning: could not delete`), and the batch summary lists the branches deleted and left.
- **A one-time sweep** (`tools/branch-sweep.sh`, dry run by default, `--delete` to act) clears what was left: the rules are in `tools/branch_sweep.py`.

## Consequences

- If the git proxy also refuses a delete push, the tools say so on every merge, and the branches pile up visibly instead of silently; the SessionStart hook's orphaned-work lines name the ones that matter.
- A deleted branch's tip stays reachable through `refs/pull/<n>/head` when a PR had it as its head; a branch with no PR is deleted only when its tip is on `main`.

## Considered options

- **Keep REST and surface its error.** Honest, but every cloud merge would warn and delete nothing.
- **Rely on `delete_branch_on_merge`.** GitHub applies it only to its own merges; batch landings are fast-forward pushes, which close the PRs without merging them.
