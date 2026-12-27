---
status: accepted
---

# merge-main is pinned to a main commit that a test compares with main

CI runs the `merge-main` action and `tools/ci-merge-main.sh` from outside the PR head, so a head cannot swap the script it is tested with (#992). At the branch ref `@main`, a push to main changed what every open PR's CI ran (#1284).

## Decision

- Every use names one full commit SHA of main, with a `# main@<date>` comment.
- `tools/tests/test_ci_action_pin.py` fails when the pinned commit's copy of the action and of what it loads differs from `origin/main`'s, whole-line comments and blank lines aside.
- The comparison is with main, not with the tree under test. A PR that changes the action therefore passes on the old pin and runs main's reviewed copy.

## Consequences

- A change to the action is not run by CI until the pin moves. Its own tests are `tools/tests/ci-merge-main.test.sh`.
- Once such a change lands, `tool-tests` is red on every head, and the pre-push hook refuses, until a PR of its own moves the pin. That PR's CI is the first to run the new copy. Land it at once (`tools/merge-batch.sh --solo`).
- The test needs the pinned commit and `origin/main`. A shallow clone fetches the commit; with neither available the test fails and says it could not check.

## Rejected

- Renovate bumping the digest: it moves on every main commit, whether the action changed or not, so Renovate leaves this pin alone.
- Comparing the pin with the tree under test: a PR that changes the action would have to pin its own commit, and so run its own script.
