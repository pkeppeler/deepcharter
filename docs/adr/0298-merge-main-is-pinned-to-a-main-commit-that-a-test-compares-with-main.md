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
