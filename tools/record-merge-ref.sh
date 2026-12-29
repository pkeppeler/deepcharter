#!/usr/bin/env bash
# Usage: tools/record-merge-ref.sh <pr-number>
#
# Picks the one merge commit a `Record evidence` run shows (#2490). While a PR conflicts with its base, GitHub leaves
# refs/pull/<n>/merge at the last version that merged, so recording that ref publishes an old version as the PR's evidence.
# Fetches the ref into FETCH_HEAD and writes `sha`, `head`, `base` (the merge commit and its two parents' roles) and
# `behind` to $GITHUB_OUTPUT, or fails with one message. Needs a repository whose `origin` is the PR's, and GH_TOKEN.
#
# The ref is current when GitHub calls the PR mergeable and the merge's second parent is the PR's head. Its first parent
# may be an older base: GitHub does not rebuild a test merge on every push to the base, and promises no time for it. So
# the log always says how many commits (`behind`) it is behind the live tip. A ref or a mergeable state that is only late
# is waited for, TRIES times.
set -euo pipefail

TRIES=7
WAIT_SECONDS=10
# Short, so that a fetch that hangs at every try still ends with our message inside the job's five minutes.
FETCH_SECONDS=15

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

# git never gives up a dead or slow transfer by itself (#2755). A Mac has no `timeout`; the runners do.
export GIT_HTTP_LOW_SPEED_LIMIT=${GIT_HTTP_LOW_SPEED_LIMIT:-200000}
export GIT_HTTP_LOW_SPEED_TIME=${GIT_HTTP_LOW_SPEED_TIME:-15}
limited() {
  if command -v timeout >/dev/null; then timeout -k 5 "${CI_FETCH_TRY_SECONDS:-$FETCH_SECONDS}" "$@"; else "$@"; fi
}

# Sets sha, head, base and behind and returns 0 when the ref is current. Returns 1 with `late` saying why it is not yet,
# and fails at once on what no wait can change.
check() {
  local answer state mergeable base_ref commit second tip
  late="GitHub's API did not answer"
  answer=$(gh api "repos/${repo}/pulls/${pr}" --jq '"\(.state) \(.mergeable) \(.head.sha) \(.base.ref)"') || return 1
  read -r state mergeable head base_ref <<<"$answer"
  [[ $state == open ]] || fail "PR #${pr} is not open, so it has no current merge to record."
  if [[ $mergeable == false ]]; then
    fail "PR #${pr} conflicts with ${base_ref}, so its merge ref is an old version. Merge ${base_ref} into the branch, push, and record again."
  fi
  late="GitHub has not said whether it merges with ${base_ref}"
  [[ $mergeable == true ]] || return 1
  late="its merge ref could not be fetched"
  limited git fetch -q --no-tags --depth 1 origin "refs/pull/${pr}/merge" || return 1
  sha=$(git rev-parse FETCH_HEAD)
  commit=$(git cat-file commit "$sha")
  # The headers end at the first blank line: a message line cannot pass for a parent.
  read -r base second <<<"$(sed -n '/^$/q; s/^parent //p' <<<"$commit" | tr '\n' ' ')"
  late="the merge ref holds head ${second:0:8}, not ${head:0:8}"
  [[ $second == "$head" ]] || return 1
  # The live tip: the PR's own `base.sha` stays old until the PR is updated.
  late="GitHub's API did not answer"
  tip=$(gh api "repos/${repo}/git/ref/heads/${base_ref}" --jq .object.sha) || return 1
  behind=$(gh api "repos/${repo}/compare/${base}...${tip}?per_page=1" --jq .ahead_by) || return 1
  echo "The merge ref is on ${base_ref} at ${base:0:8}, ${behind} commits behind the live ${base_ref} (${tip:0:8})."
}

for ((try = 1; ; try++)); do
  if check; then break; fi
  ((try < TRIES)) || fail "PR #${pr} has no current merge to record after $(((TRIES - 1) * WAIT_SECONDS)) s: ${late}. Run the workflow again."
  echo "waiting ${WAIT_SECONDS} s: ${late}"
  sleep "$WAIT_SECONDS"
done

printf 'sha=%s\nhead=%s\nbase=%s\nbehind=%s\n' "$sha" "$head" "$base" "$behind" | tee -a "${GITHUB_OUTPUT:-/dev/null}"
