#!/usr/bin/env bash
# Usage: tools/mark-ready.sh <pr-number>
#
# Takes a draft PR out of draft only once GitHub has registered its head's push, then proves the head got real CI (#1920).
# A ready call that lands before the push registers races: the ready run tests the old head, and the new head's push event,
# stamped while the PR was still a draft, gets only skipped runs (#1914).
#
#   1. Read the PR's head and the branch tip (git/ref); wait until they agree and the `CI` workflow lists a run, skipped
#      counts, for that head. CI triggers on every push to a PR (synchronize), so that run is the push registering.
#   2. Mark it ready (skipped when the PR is already out of draft: the tool then only checks step 3, which repairs a raced PR).
#   3. Wait for a `CI` run on the head with a job that is running or finished other than skipped or cancelled. If every
#      `CI` run on the head has finished with none such MARK_READY_SKIP_GRACE seconds after the ready call, convert the PR to
#      a draft and mark it ready once more (the fix by hand on #1914); a second such outcome fails.
# Before step 1, for each head, it warns of what the merge gate would refuse on the body, labels and files (#2219,
# preview_body_checks in tools/lib/pr-body-checks.sh), so a two-hour cost-pair run is known before the last review cycle.
# A warning, never a refusal: a Cost pair is measured at the last head that changes worldgen, which review fixes may still
# move, and a Gate sweep line may still be missing, so a refusal would block the review that comes first. For a worldgen PR
# the checks fetch, with no time limit (the tools use none; macOS has no `timeout`), and a shallow clone's first one fetches
# its whole history.
#
# If the head moves during any wait, it starts again on the new head (at most MARK_READY_RESTARTS times). Every wait is
# bounded, and a timeout exits 1 naming the head and what it waited for. A conflicting PR gets no CI run at all, so it
# times out in step 1: resolve the conflict and push.
#
# Where it runs decides the ready and draft calls. A cloud session (CLAUDE_CODE_REMOTE=true, which Claude Code sets there)
# reaches only REST, through the session's `pulls/<n>/ccr/` endpoints; anywhere else (the user's Mac) `gh pr ready` and
# `gh pr ready --undo`, since GitHub's REST API has no ready call. MARK_READY_MODE=ccr|gh overrides the detection.
# Reads are REST everywhere, paged with per_page=100&page=N.
#
# Test seams: MARK_READY_POLL (seconds between reads, default 10), MARK_READY_REGISTER_MAX (step 1's bound, default 300),
# MARK_READY_LIVE_MAX (step 3's bound per ready call, default 300), MARK_READY_SKIP_GRACE (default 60), MARK_READY_RESTARTS
# (default 3). Bounds count polls (bound / poll, rounded up), so a stubbed sleep keeps them; real time runs longer by the API
# reads each poll makes. Each restart repeats the bounds, so the worst case is about (MARK_READY_RESTARTS + 1) x
# (MARK_READY_REGISTER_MAX + 2 x MARK_READY_LIVE_MAX), an hour at the defaults, plus those reads.
# The skip grace counts from each ready call: a ready run slower than that to appear costs one extra draft and ready, harmless.
set -euo pipefail

repo=pkeppeler/deepcharter
poll=${MARK_READY_POLL:-10}
register_max=${MARK_READY_REGISTER_MAX:-300}
live_max=${MARK_READY_LIVE_MAX:-300}
skip_grace=${MARK_READY_SKIP_GRACE:-60}
restarts_max=${MARK_READY_RESTARTS:-3}

if [[ $# -ne 1 || ! $1 =~ ^[0-9]+$ ]]; then
  echo "usage: tools/mark-ready.sh <pr-number>" >&2
  exit 2
fi
pr=$1
# The gate's checks read git in the repo this tool is in.
tools=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
cd "$tools/.."
# shellcheck source=lib/cost-paths.sh
source "$tools/lib/cost-paths.sh"
for value in "$poll" "$register_max" "$live_max" "$skip_grace" "$restarts_max"; do
  [[ $value =~ ^(0|[1-9][0-9]*)$ ]] || { echo "mark-ready: the MARK_READY_* settings must be whole numbers" >&2; exit 2; }
done
((poll > 0)) || { echo "mark-ready: MARK_READY_POLL must be at least 1" >&2; exit 2; }

mode=${MARK_READY_MODE:-}
if [[ -z $mode ]]; then
  if [[ ${CLAUDE_CODE_REMOTE:-} == true ]]; then mode=ccr; else mode=gh; fi
fi
[[ $mode == ccr || $mode == gh ]] || { echo "mark-ready: MARK_READY_MODE must be ccr or gh, not '$mode'" >&2; exit 2; }

say() { echo "mark-ready: PR #$pr: $*"; }
fail() {
  echo "mark-ready: PR #$pr: FAILED: $*" >&2
  exit 1
}
# polls_for <seconds>: how many reads a bound allows, rounded up, at least 1.
polls_for() {
  local n=$((($1 + poll - 1) / poll))
  echo $((n > 0 ? n : 1))
}

# read_pr: sets state, draft, head, branch from GET pulls/<n>.
read_pr() {
  local line
  line=$(gh api "repos/$repo/pulls/$pr" --jq '[.state, .draft, .head.sha, .head.ref] | @tsv') \
    || fail "could not read the PR"
  IFS=$'\t' read -r state draft head branch <<<"$line"
  [[ $head =~ ^[0-9a-f]{40}$ ]] || fail "the PR has no readable head commit"
  [[ $state == open ]] || fail "the PR is $state, not open"
}

# branch_tip: the sha origin's branch points at, or empty when unreadable.
# A branch name can hold `%` and `#` (git refuses `?` and spaces), so those are encoded; `/` stays a path separator, as the
# endpoint expects.
branch_tip() {
  local ref=${branch//%/%25}
  ref=${ref//#/%23}
  gh api "repos/$repo/git/ref/heads/$ref" --jq .object.sha 2>/dev/null || true
}

# ci_runs <sha>: one "id<TAB>status<TAB>conclusion" line per `CI` run on the head, every page. Fails when a page fails.
ci_runs() {
  local page=1 out count
  while true; do
    out=$(gh api "repos/$repo/actions/runs?head_sha=$1&per_page=100&page=$page" \
      --jq '(.workflow_runs | length), (.workflow_runs[] | select(.name == "CI") | [.id, .status, (.conclusion // "")] | @tsv)') \
      || return 1
    count=${out%%$'\n'*}
    [[ $out == *$'\n'* ]] && printf '%s\n' "${out#*$'\n'}"
    [[ $count =~ ^[0-9]+$ && $count -ge 100 ]] || return 0
    page=$((page + 1))
  done
}

# run_is_live <run id>: 0 when the run has a job that is running, or finished other than skipped or cancelled; 1 when it has
# none; 2 when a page fails. A draft's run has only skipped jobs; a queued job may still be skipped, so it does not count yet.
run_is_live() {
  local page=1 out count
  while true; do
    out=$(gh api "repos/$repo/actions/runs/$1/jobs?per_page=100&page=$page" \
      --jq '(.jobs | length), (.jobs[] | [.status, (.conclusion // "")] | @tsv)') || return 2
    count=${out%%$'\n'*}
    if awk -F'\t' 'NR > 1 && ($1 == "in_progress" || ($1 == "completed" && $2 != "skipped" && $2 != "cancelled")) { found = 1 }
      END { exit !found }' <<<"$out"; then
      return 0
    fi
    [[ $count =~ ^[0-9]+$ && $count -ge 100 ]] || return 1
    page=$((page + 1))
  done
}

# head_moved: 0 (and says so) when the PR's head is no longer $sha.
head_moved() {
  read_pr
  if [[ $head != "$sha" ]]; then
    say "the head moved from ${sha:0:9} to ${head:0:9}: starting again"
    return 0
  fi
  return 1
}

# set_draft ready|draft: the call for where this runs.
set_draft() {
  if [[ $mode == ccr ]]; then
    local endpoint=ready_for_review
    [[ $1 == draft ]] && endpoint=convert_to_draft
    gh api -X POST "repos/$repo/pulls/$pr/ccr/$endpoint" >/dev/null || fail "the $endpoint call failed on ${sha:0:9}"
  elif [[ $1 == draft ]]; then
    gh pr ready --undo "$pr" -R "$repo" >/dev/null || fail "gh pr ready --undo failed on ${sha:0:9}" # mac-only: no REST call exists
  else
    gh pr ready "$pr" -R "$repo" >/dev/null || fail "gh pr ready failed on ${sha:0:9}" # mac-only: no REST call exists
  fi
}

# warn_gate: print what the merge gate would refuse on $sha. Never fails: this is advice.
warn_gate() {
  local report rc=0 line refusals=0 pair=''
  report=$(
    # Not followed: the lib's own $branch stays in this subshell.
    # shellcheck source=/dev/null
    source "$tools/lib/pr-body-checks.sh"
    preview_body_checks 2>&1
  ) || rc=$?
  # A failure here is a read that failed before any check ran, so nothing is known of what the merge would refuse.
  if ((rc != 0)); then
    say "WARNING: could not run the merge gate's body checks: ${report//"REFUSED: PR #$pr "/it }"
    return 0
  fi
  while IFS= read -r line; do
    case $line in
      # A check that passed for a reason worth saying, such as a biome change that owes no cost pair.
      "NOTE: "*) say "${line#NOTE: }"; continue ;;
      "REFUSED: PR #$pr "*) say "WARNING: the merge will refuse: it ${line#"REFUSED: PR #$pr "}" ;;
      "UNCHECKED: "*) say "WARNING: could not check ${line#UNCHECKED: }" ;;
      *) continue ;;
    esac
    # Every cost pair refusal names the tool.
    [[ $line != *tools/cost-pair.sh* ]] || pair=". A cost pair takes about two hours: start it at the last head that changes worldgen"
    refusals=$((refusals + 1))
  done <<<"$report"
  if ((refusals)); then
    say "going on: fix each before the merge$pair"
  else
    say "the merge gate's body, label and file checks pass on ${sha:0:9}"
  fi
}

# wait_registered: 0 once the branch tip is $sha and a CI run lists it; 2 when the head moved; fails on timeout.
wait_registered() {
  local i polls tip runs="" seen="no CI run"
  polls=$(polls_for "$register_max")
  for ((i = 1; i <= polls; i++)); do
    tip=$(branch_tip)
    if [[ $tip != "$sha" ]]; then
      seen="origin/$branch at ${tip:-an unreadable sha}"
    elif ! runs=$(ci_runs "$sha"); then
      seen="the run listing failed"
    elif [[ -n $runs ]]; then
      return 0
    else
      seen="no CI run listed"
    fi
    sleep "$poll"
    head_moved && return 2
  done
  fail "timed out after ${register_max}s waiting for GitHub to register the push of $sha (the branch tip to match it and a CI run to list it; last read: $seen). A conflicting PR gets no run: resolve and push."
}

# wait_live: 0 once a CI run on $sha has a live job; 2 when the head moved; 3 when every CI run finished skipped after the
# grace; fails on timeout.
wait_live() {
  local i polls grace_polls runs id status unfinished live job_rc
  polls=$(polls_for "$live_max")
  grace_polls=$(polls_for "$skip_grace")
  for ((i = 1; i <= polls; i++)); do
    # An unreadable listing counts as unfinished, so unreadable data never triggers the draft and ready again.
    unfinished=0 live=0
    runs=$(ci_runs "$sha") || unfinished=1
    while IFS=$'\t' read -r id status _; do
      [[ -n $id ]] || continue
      [[ $status == completed ]] || unfinished=1
      job_rc=0
      run_is_live "$id" || job_rc=$?
      ((job_rc != 0)) || { live=1 && break; }
      ((job_rc != 2)) || unfinished=1
    done <<<"$runs"
    ((live)) && return 0
    if ((i > grace_polls && !unfinished)) && [[ -n $runs ]]; then
      return 3
    fi
    sleep "$poll"
    head_moved && return 2
  done
  fail "timed out after ${live_max}s waiting for a CI run on $sha with a job that is not skipped, after the ready call"
}

restarts=0
read_pr
while true; do
  sha=$head
  rc=0
  note=$(shallow_cost_note)
  [[ -z $note ]] || say "$note"
  warn_gate
  if [[ $draft == true ]]; then
    say "waiting for GitHub to register the push of ${sha:0:9}"
    wait_registered || rc=$?
    if ((rc == 0)); then
      say "marking ${sha:0:9} ready ($mode)"
      set_draft ready
    fi
  else
    say "already out of draft: checking ${sha:0:9} got real CI"
  fi
  redone=0
  while ((rc == 0)); do
    wait_live || rc=$?
    if ((rc == 0)); then
      say "ready: ${sha:0:9} has a CI run that is not skipped"
      exit 0
    fi
    ((rc == 3)) || break
    ((redone == 0)) || fail "after a draft and ready again, $sha still has only skipped or cancelled CI runs"
    say "${sha:0:9} has only skipped CI runs: converting to draft and marking ready again"
    set_draft draft
    sleep "$poll"
    set_draft ready
    redone=1 rc=0
  done
  # rc is 2: the head moved.
  restarts=$((restarts + 1))
  ((restarts <= restarts_max)) || fail "the head moved $restarts times (last ${head}); push less often or run this again"
done
