#!/usr/bin/env bash
# Usage: tools/ci-merge-main.sh <pr-head-sha> [<main-sha>]   (run by CI's merge-main step, from a pinned commit of main)
#
# In a checkout of the PR head: fetch origin/main now, merge it in, and check the result. Prints a `merged-main`
# notice annotation holding the main sha (tools/merge-pr.sh reads it back) and, when $GITHUB_OUTPUT is set,
# `main-sha=<sha>`. Fails on a merge conflict, on a checkout that is not the head, and when the merge's parents
# are not the head and the main sha it fetched. With <main-sha> it merges exactly that commit instead of the tip of
# main, so every job of a workflow run tests the same merge when one job picked the sha (#1571). Nothing is pushed.
#
# git never gives up a dead or slow transfer by itself, so it is told to: under 200,000 bytes a second for 15 s. Each try
# also has a time limit of its own, for what that misses (#2755). The checkout is blobless, so `git merge` fetches file
# contents too. The fetch, and a merge whose fetch failed, are tried 4 times with backoff. A conflict never retries, and
# nothing but a conflict is reported as one (#2750).
set -euo pipefail

if [[ $# -lt 1 || $# -gt 2 || ! $1 =~ ^[0-9a-f]{40}$ || (${2-} != "" && ! ${2-} =~ ^[0-9a-f]{40}$) ]]; then
  echo "usage: tools/ci-merge-main.sh <pr-head-sha> [<main-sha>]" >&2
  exit 2
fi
head_sha=$1
pinned_main=${2-}

[[ $(git rev-parse HEAD) == "$head_sha" ]] \
  || { echo "::error::The checkout is not the PR head $head_sha (check out github.event.pull_request.head.sha)"; exit 1; }

export GIT_HTTP_LOW_SPEED_LIMIT=${GIT_HTTP_LOW_SPEED_LIMIT:-200000}
export GIT_HTTP_LOW_SPEED_TIME=${GIT_HTTP_LOW_SPEED_TIME:-15}
try_seconds=${CI_FETCH_TRY_SECONDS:-30}
attempts=4
log=$(mktemp)
trap 'rm -f "$log"' EXIT

# limited <command...>: ends it after try_seconds, with what it started. A Mac has no `timeout`; the runners do.
limited() {
  if command -v timeout >/dev/null; then timeout -k 5 "$try_seconds" "$@"; else "$@"; fi
}

# backoff <attempt> <what failed>: warns and sleeps 5, 10, then 20 s; fails after the last attempt.
backoff() {
  (($1 < attempts)) || return 1
  local delay=$((5 << ($1 - 1)))
  echo "::warning::$2 (attempt $1 of $attempts); retrying in ${delay}s"
  sleep "$delay"
}

# A fetch can fail on a passing network or GitHub error (#1189). Any failure retries; each attempt's error is printed.
fetch_ref=${pinned_main:-main}
for ((attempt = 1; ; attempt++)); do
  limited git fetch --no-tags origin "$fetch_ref" && break
  backoff "$attempt" "git fetch origin $fetch_ref failed" && continue
  echo "::error::Network failure: git fetch origin $fetch_ref failed after $attempts attempts (the last error is above)"
  exit 1
done
main_sha=$(git rev-parse FETCH_HEAD)
[[ -z $pinned_main || $main_sha == "$pinned_main" ]] \
  || { echo "::error::Fetched $main_sha, not the pinned main $pinned_main"; exit 1; }

git config user.name "ci-merge-main"
git config user.email "ci-merge-main@users.noreply.github.com"
for ((attempt = 1; ; attempt++)); do
  status=0
  limited git merge --no-ff --no-edit "$main_sha" -m "Merge origin/main ${main_sha:0:9} into ${head_sha:0:9}" >"$log" 2>&1 || status=$?
  cat "$log"
  ((status != 0)) || break
  unmerged=$(git ls-files -u)
  git merge --abort 2>/dev/null || true
  if [[ -n $unmerged ]]; then
    echo "::error::Merge conflict: PR head ${head_sha:0:9} does not merge with origin/main ${main_sha:0:9}. Merge origin/main into the branch, resolve the conflict and push."
    exit 1
  fi
  # What git says when the lazy fetch of a file's contents fails, whatever failed it; 124 and 137 are the time limit's.
  if ((status != 124 && status != 137)) && ! grep -q 'from promisor remote' "$log"; then
    echo "::error::git merge failed, and not on a conflict (the error is above)"
    exit 1
  fi
  rm -f "$(git rev-parse --git-path index.lock)"  # a killed git leaves it
  git reset -q --hard "$head_sha"
  backoff "$attempt" "git merge could not fetch file contents" && continue
  echo "::error::Network failure, not a merge conflict: git merge could not fetch file contents in $attempts attempts (the last error is above)"
  exit 1
done

# Self-check: either main is already in the head (no merge commit), or the merge's parents are exactly the
# head and the main sha fetched above.
merged=$(git rev-parse HEAD)
if [[ $merged == "$head_sha" ]]; then
  git merge-base --is-ancestor "$main_sha" "$head_sha" \
    || { echo "::error::Nothing was merged, yet main ${main_sha:0:9} is not in the PR head"; exit 1; }
else
  parents=$(git rev-list --parents -n 1 HEAD)
  [[ $parents == "$merged $head_sha $main_sha" ]] \
    || { echo "::error::The merge commit's parents are not the PR head and the fetched main ${main_sha:0:9}: $parents"; exit 1; }
fi

# Later steps read the merge base's copy of each changed file (ci_affected.py, comment_length_gate.py). Fetched here in one
# batch, under the same limits and tries; a read that still lacks one fetches it itself.
base=$(git merge-base "$main_sha" "$head_sha")
for ((attempt = 1; ; attempt++)); do
  limited git diff --numstat --no-renames "$base" "$head_sha" >/dev/null && break
  backoff "$attempt" "git could not fetch the old copies of the changed files" && continue
  echo "::warning::the old copies of the changed files were not fetched; the steps that read them fetch their own"
  break
done

echo "Tested: PR head $head_sha merged with origin/main $main_sha"
echo "::notice title=merged-main::$main_sha"
[[ -z ${GITHUB_OUTPUT-} ]] || echo "main-sha=$main_sha" >>"$GITHUB_OUTPUT"
