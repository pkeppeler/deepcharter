# Sourced by tools/merge-queue.sh and tools/merge-batch.sh: wait for a head's CI and re-run it whole.
# The caller sets $repo, $ci_poll, $ci_max (seconds) and a `say` function, and sources gh-rest.sh (gh_list).
# Test seams: MERGE_RERUN_CONFIRM_POLLS and MERGE_RERUN_CONFIRM_SLEEP (seconds), rerun_started's bound.

# wait_ci <branch> <sha>: return once no run for that head is unfinished; 1 on timeout.
wait_ci() {
  local branch=$1 sha=$2 pending started=$SECONDS
  while true; do
    pending=$(gh run list -R "$repo" --branch "$branch" --limit 50 --json status,headSha \
      --jq ".[] | select(.headSha == \"$sha\" and .status != \"completed\") | .status" 2>/dev/null || echo unreadable)
    if [[ -z $pending ]]; then
      return 0
    fi
    if ((SECONDS - started >= ci_max)); then
      return 1
    fi
    say "waiting for CI on ${sha:0:9} ($(tr '\n' ' ' <<<"$pending")) ..."
    sleep "$ci_poll"
  done
}

# rerun_ci <pr> <sha> [<workflow|job|optional>...]: re-run the workflow runs holding the given jobs; by default the
# jobs whose `merged-main` record the gate reads (build, tool-tests and, when it ran, client-gametest; each merges the
# live main itself, or its shards or its aggregate record what they merged). The aggregates `build` and
# `client-gametest` are matched, not a shard: `build` sits in the same `CI` run as every `build-shard <i>` job,
# `build-checks` (#1327), `build-health` (#2020) and `build-style` (#2524), `client-gametest` in the same `Client tests`
# run as every `client-gametest-shard <i>` job (#1079); each is skipped exactly when its shards are. Never a single job:
# a job re-run copies the run's other finished jobs without their annotations, so the gate calls the base stale again
# (#1094).
# Per job it takes the newest non-skipped one across the head sha's runs (#1092), then re-runs each distinct run whole.
# Returns 1 and sets $rerun_err when a non-optional job has no such job, a listing fails or the API refuses a re-run
# and the run shows no new attempt within rerun_started's bound.
# An unfinished run is skipped (the API refuses to re-run into it); if it finishes stale, the next retry re-runs it.
# Nothing is re-run once the PR's head has moved past <sha> (#1723): the re-run would join the PR's concurrency group and
# cancel the new head's run, then test a head nobody merges. The caller's next pass reads the new head.
rerun_ci() {
  local pr=$1 sha=$2 rows target workflow job optional picks="" run_id run_status run_attempt jobs_rows hit handled="," head
  shift 2
  (($#)) || set -- "CI|build|0" "CI|tool-tests|0" "Client tests|client-gametest|1"
  rerun_err=
  head=$(pr_get "$pr" .head.sha 2>/dev/null || true)
  if [[ -n $head && $head != "$sha" ]]; then
    say "PR #$pr moved to ${head:0:9}: not re-running the runs of ${sha:0:9}"
    return 0
  fi
  gh_list rows "repos/$repo/actions/runs?head_sha=$sha&per_page=100" \
    '.workflow_runs[] | [.id, .name, .status, .conclusion, .run_attempt] | @tsv' \
    || { rerun_err="PR #$pr: could not list the workflow runs of ${sha:0:9}: $gh_list_err"; return 1; }
  for target in "$@"; do
    IFS='|' read -r workflow job optional <<<"$target"
    hit=
    # The API lists newest first. A skipped run (a label event adds one) has only skipped jobs; an unfinished
    # job has no conclusion, so it counts as not skipped.
    while IFS=$'\t' read -r run_id run_status run_attempt; do
      gh_list jobs_rows "repos/$repo/actions/runs/$run_id/jobs?per_page=100" \
        '.jobs[] | [.id, .name, .status, .conclusion] | @tsv' \
        || { rerun_err="PR #$pr: could not list the jobs of $workflow run $run_id: $gh_list_err"; return 1; }
      if [[ -n $(awk -F'\t' -v j="$job" '$2 == j && $4 != "skipped" { print $1; exit }' <<<"$jobs_rows") ]]; then
        hit="$run_id"$'\t'"$workflow"$'\t'"$run_status"$'\t'"$run_attempt"
        break
      fi
    done < <(awk -F'\t' -v w="$workflow" '$2 == w && $4 != "skipped" { print $1 "\t" $3 "\t" $5 }' <<<"$rows")
    if [[ -n $hit ]]; then
      picks+="$hit"$'\n'
    elif [[ $optional == 0 ]]; then
      rerun_err="PR #$pr: no non-skipped $job job of $workflow exists for $sha to re-run"
      rerun_err+=" (push, or start the workflows by hand)"
      return 1
    fi
  done
  while IFS=$'\t' read -r run_id workflow run_status run_attempt; do
    [[ -n $run_id && $handled != *",$run_id,"* ]] || continue
    handled+="$run_id,"
    if [[ $run_status != completed ]]; then
      say "run $run_id ($workflow) is still in progress ($run_status): not re-running it"
      continue
    fi
    say "re-running $workflow run $run_id"
    gh api -X POST "repos/$repo/actions/runs/$run_id/rerun" >/dev/null 2>&1 \
      || rerun_started "$run_id" "$workflow" "$run_attempt" \
      || {
        rerun_err="PR #$pr: GitHub refused to re-run $workflow run $run_id and $rerun_seen (older than 30 days? push a commit instead)"
        return 1
      }
  done <<<"$picks"
}

# rerun_started <run id> <workflow> <attempt before, or empty>: after a re-run request that errored, read the run up to
# MERGE_RERUN_CONFIRM_POLLS times (default 6), MERGE_RERUN_CONFIRM_SLEEP seconds apart (default 10). The re-run endpoint
# can answer an error (a 502, a 403 "already running") while the re-run does start (#1746), so a higher run_attempt, or a
# status other than completed (the run was completed when it was picked), returns 0. Else returns 1 with $rerun_seen
# saying what the last read showed.
rerun_started() {
  local run_id=$1 workflow=$2 before=$3 polls=${MERGE_RERUN_CONFIRM_POLLS:-6} pause=${MERGE_RERUN_CONFIRM_SLEEP:-10} i line attempt status
  rerun_seen="the run could not be read after $polls reads"
  for ((i = 1; i <= polls; i++)); do
    sleep "$pause"
    if line=$(gh api "repos/$repo/actions/runs/$run_id" --jq '[.run_attempt, .status] | @tsv' 2>/dev/null) && [[ -n $line ]]; then
      IFS=$'\t' read -r attempt status <<<"$line"
      if [[ $status != completed || ($attempt =~ ^[0-9]+$ && $before =~ ^[0-9]+$ && attempt -gt before) ]]; then
        say "the re-run request errored, but the re-run of $workflow run $run_id started anyway (attempt $attempt, $status)"
        return 0
      fi
      rerun_seen="the run showed attempt $attempt still $status after $polls reads"
    fi
  done
  return 1
}

# cancel_unfinished <sha>: cancel every unfinished workflow run of a head that is being abandoned (a retired batch PR,
# whose branch is deleted), so it stops holding runners nobody will read (#1723). Best effort: a failure is only said.
cancel_unfinished() {
  local sha=$1 rows run_id
  rows=$(gh api "repos/$repo/actions/runs?head_sha=$sha&per_page=100" --paginate \
    --jq '.workflow_runs[] | [.id, .name, .status, .conclusion] | @tsv' 2>/dev/null) \
    || { say "could not list the runs of ${sha:0:9} to cancel them"; return 0; }
  # shellcheck disable=SC2013 # a run id is one word
  for run_id in $(awk -F'\t' '$3 != "completed" { print $1 }' <<<"$rows"); do
    say "cancelling run $run_id of the retired head ${sha:0:9}"
    gh api -X POST "repos/$repo/actions/runs/$run_id/cancel" >/dev/null 2>&1 || say "could not cancel run $run_id"
  done
}
