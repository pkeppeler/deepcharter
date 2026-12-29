---
status: accepted
---

# A comment-only worldgen change owes no cost pair

[#2219](https://github.com/pkeppeler/deepcharter/issues/2219): `check_cost_pair` went by path alone, so two lines of Javadoc in `surface/SurfaceTuning.java` asked #2214 for a two-hour `tools/cost-pair.sh` run, and only the merge said so. Amends [ADR 0124](0124-the-campaign-cost-gate-pairs-a-branch-with-main-in-one-session.md).

## Decision

- **Comment-only counts as no change.** The proof is `tools/semantic_diff.py`, the one [ADR 0118](0118-a-review-pass-survives-a-comment-only-push.md) uses for a review pass, asked about the worldgen paths only. Its rules hold unchanged, so a comment a gate or tool reads is code.
- **The PR's own change.** A PR owes no `Cost pair` line when every worldgen path it changes is comment-only between its head and its merge base with `origin/main`. Main's tip would add what others landed.
- **After the measured sha, the same.** A commit after a `Cost pair (<sha>)` line used to void it whenever it touched a worldgen path, comments or not. It now voids it only when the worldgen change since `<sha>` is more than comments.
- **The paths come from both lists.** The worldgen paths GitHub lists and those git says differ are all judged, so once GitHub lists one worldgen path, what its list leaves out is still judged. A list with none is not checked against git, unless it is after the measured sha and full: GitHub's compare stops at 300 files, so from there on git's whole list is judged beside it ([#2797](https://github.com/pkeppeler/deepcharter/issues/2797)). And a listed path that git does not show as changed is a doubt.
- **Any doubt asks for the run.** A rename, an added or deleted file, a mode change, a file that is not Java, one the tool cannot lex, a failed fetch, no single merge base, a tool that fails or answers anything but `comment-only`. The refusal says which.
- **`tools/mark-ready.sh` warns and does not refuse.** For each head it prints what the merge would refuse on the body, labels and files (`preview_body_checks`): closing reference, sign-off, demo, map, gate sweep, cost pair, balance. Not `px-reviewed`, which is set after the last review cycle, nor the checks only `merge-pr.sh` holds: the base branch, an ADR number clash, mergeability, CI and the review pass. A refusal there would block that cycle for lines that are not due yet: the cost pair is measured at the last head that changes worldgen, which review fixes can move, and the gate sweep line may still be missing.

## Consequences

- The gate now fetches `origin/main` and the PR head for a PR that lists a worldgen path, with `--no-write-fetch-head`, because `tools/merge-batch.sh` reads `FETCH_HEAD`.
- A shallow clone (the orchestrator's) is unshallowed by the check, as `tools/branch-sweep.sh` does, which can take minutes the first time. A failed unshallow is a doubt.
- The fetch has no time limit: none of these tools uses one, and macOS has no `timeout`.
