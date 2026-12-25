#!/usr/bin/env bash
# Usage: tools/record-merge-ref.sh <pr-number>
#
# Picks the one merge commit a `Record evidence` run shows (#2490). While a PR conflicts with its base, GitHub leaves
# refs/pull/<n>/merge at the last version that merged, so recording that ref publishes an old version as the PR's evidence.
# Fetches the ref into FETCH_HEAD and writes `sha`, `head` and `base` (the merge commit and its two parents' roles) to
# $GITHUB_OUTPUT, or fails with one message. Needs a repository whose `origin` is the PR's, and GH_TOKEN.
#
# The ref is current when GitHub calls the PR mergeable, the merge's second parent is the PR's head, and its first parent
# holds the base GitHub reports. An older first parent passes while the merge commit is under MAX_BASE_AGE old: GitHub
# rebuilds a test merge on a new head, a moved merge base, or after 12 hours, not on every push to the base
# (github.blog/changelog/2026-02-19). A ref or a mergeable state that is only late is waited for, TRIES times.
set -euo pipefail

TRIES=7
WAIT_SECONDS=10
MAX_BASE_AGE=$((13 * 3600)) # GitHub's 12 hours and one more

repo=${GITHUB_REPOSITORY:-pkeppeler/deepcharter}

if [[ $# -ne 1 || ! $1 =~ ^[0-9]+$ ]]; then
  echo "usage: tools/record-merge-ref.sh <pr-number>" >&2
  exit 2
fi
pr=$1

fail() {
  echo "::error::$1"
  exit 1
}

# Sets sha, head and base and returns 0 when the ref is current. Returns 1 with `late` saying why it is not yet, and
# fails at once on what no wait can change.
check() {
  local answer state mergeable base_sha base_ref commit first second made status
  late="GitHub's API did not answer"
  answer=$(gh api "repos/${repo}/pulls/${pr}" --jq '"\(.state) \(.mergeable) \(.head.sha) \(.base.sha) \(.base.ref)"') || return 1
  read -r state mergeable head base_sha base_ref <<<"$answer"
  [[ $state == open ]] || fail "PR #${pr} is not open, so it has no current merge to record."
  if [[ $mergeable == false ]]; then
    fail "PR #${pr} conflicts with ${base_ref}, so its merge ref is an old version. Merge ${base_ref} into the branch, push, and record again."
  fi
  late="GitHub has not said whether it merges with ${base_ref}"
  [[ $mergeable == true ]] || return 1
  late="it has no merge ref"
  git fetch -q --no-tags --depth 1 origin "refs/pull/${pr}/merge" || return 1
  sha=$(git rev-parse FETCH_HEAD)
  commit=$(git cat-file commit "$sha")
  # The headers end at the first blank line: a message line cannot pass for a parent.
  read -r first second <<<"$(sed -n '/^$/q; s/^parent //p' <<<"$commit" | tr '\n' ' ')"
  made=$(sed -n '/^$/q; s/^committer .* \([0-9]*\) [+-][0-9]*$/\1/p' <<<"$commit")
  late="the merge ref holds head ${second:0:8}, not ${head:0:8}"
  [[ $second == "$head" ]] || return 1
  base=$first
  [[ $first != "$base_sha" ]] || return 0
  late="GitHub's API did not answer"
  status=$(gh api "repos/${repo}/compare/${base_sha}...${first}?per_page=1" --jq .status) || return 1
  [[ $status != identical && $status != ahead ]] || return 0
  if (($(date +%s) - made <= MAX_BASE_AGE)); then
    echo "::notice::The merge ref is on ${base_ref} at ${first:0:8}, older than ${base_sha:0:8}; GitHub rebuilds it after 12 hours."
    return 0
  fi
  late="the merge ref is over 12 hours old and on an older ${base_ref} (${first:0:8}, not ${base_sha:0:8})"
  return 1
}

for ((try = 1; ; try++)); do
  if check; then break; fi
  ((try < TRIES)) || fail "PR #${pr} has no current merge to record after $(((TRIES - 1) * WAIT_SECONDS)) s: ${late}. Merge the base branch into the branch, push, and record again."
  echo "waiting ${WAIT_SECONDS} s: ${late}"
  sleep "$WAIT_SECONDS"
done

printf 'sha=%s\nhead=%s\nbase=%s\n' "$sha" "$head" "$base" | tee -a "${GITHUB_OUTPUT:-/dev/null}"
