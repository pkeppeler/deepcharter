---
status: accepted
---

# merge-main is pinned to a main commit that a test compares with main

CI runs the `merge-main` action and `tools/ci-merge-main.sh` from outside the PR head, so a head cannot swap the script it is tested with (#992). At the branch ref `@main`, a push to main changed what every open PR's CI ran (#1284).

## Decision

- Every use names one full commit SHA of main, with a `# main@<date>` comment.
- `tools/tests/test_ci_action_pin.py` fails when the pinned commit's copy of the action and of what it loads differs, in content or mode, from the copy at `git merge-base HEAD origin/main`. Whole-line comments and blank lines after line 1 are left out. A shallow checkout without a merge base compares with `origin/main`.
- The comparison is with the main the tree is built on, not with the tree. A PR that changes the action therefore passes on the old pin and runs main's reviewed copy. A branch without a landed change stays green, and a stale local `origin/main` does not read as lag.
- A clone that is not shallow also requires the pin to be an ancestor of `origin/main`.

## Consequences

- A change to the action is not run by CI until the pin moves. Its own tests are `tools/tests/ci-merge-main.test.sh`.
- Once such a change lands, every head that holds it (each batch, and CI after it merges main) fails `tool-tests`, and the pre-push hook refuses it, until a PR of its own moves the pin. That PR's CI is the first to run the new copy. Land it at once (`tools/merge-batch.sh --solo <reason> <n>`).
- The test needs the pinned commit and `origin/main`. A shallow clone fetches the commit; with neither available the test fails and says it could not check.

## Rejected

- Renovate bumping the digest: it moves on every main commit, whether the action changed or not, so Renovate leaves this pin alone.
- Comparing the pin with the tree under test: a PR that changes the action would have to pin its own commit, and so run its own script.

## Amendment (2026-12-28, #2755, #2750): the script comes out of the checkout, not out of an action download

The runner downloaded the whole repository (18 MB) for every job that merges main, to run one script, and waited 100 s on a transfer that stood still, which no setting of ours reaches. In the 92 shard logs of run 52399760192, two of those downloads took over 60 s.

- **No action.** `.github/actions/merge-main` is gone. A step in `ci.yml` and `client-tests.yml`, written once in each and aliased, reads `tools/ci-merge-main.sh` with `git show "$MERGE_MAIN_PIN:..."` from the checkout's full history and runs it. `MERGE_MAIN_PIN` is the pin, with the same `# main@<date>` comment.
- **A head still cannot swap the script.** It comes from the pinned commit, not from the tree. A head that edits the step or the pin edits a workflow, as it could edit the `uses:` line before.
- **The test** compares the script alone, and fails any `uses:` that names this repository.
- **Every transfer has git's speed limit, a time limit and tries of its own** (for `merge-main`'s script, once the pin names a copy that sets them): the lazy fetch of the script's blob in the step, and in the script its fetch and the merge's lazy fetch. Under 200,000 bytes a second for 15 s is given up, and so is a try that takes 30 s. Only unmerged files are called a merge conflict; a fetch that failed in the merge is retried and then called a network failure.
- **The script also fetches the merge base's copy of each changed file**, which `ci_affected.py` and `comment_length_gate.py` read later. A PR stacked on another branch can still lack one there; that read fetches it itself, as before.
