#!/usr/bin/env bash
# Gate sweep (#1639): before a PR that adds or tightens a gate lands, check it against the open PRs it would break.
#
# Usage: tools/gate-sweep.sh <pr>                  sweep gate PR <pr>
#        tools/gate-sweep.sh --local <ref>         sweep a local branch before it is a PR (its files: the diff from origin/main)
#        tools/gate-sweep.sh --map [--root <dir>] <path>...   print what each gate path would run (no network)
#
# For gate PR <pr> (a PR that changes gate code) it takes each open, non-draft PR into main, merges it with the gate PR's head in a
# scratch worktree, and runs only the changed gates there, never the whole `check`. What counts as gate code and what runs it is
# data: tools/gate-map.txt (its header has the rules; docs: .claude/skills/deepcharter-conventions/merging.md). It then reports
# which open PRs would fail and why, and prints the `Gate sweep (<sha>):` line the gate PR's body needs; the merge gate checks the
# line's form, that its sha is an ancestor of the PR head, and that the line fits what can be swept (check_gate_sweep in
# tools/lib/pr-body-checks.sh). The line is a prompt to look, not proof the sweep ran.
#
# The gate PR's head merged with main is the baseline: its CI is green, so a failure of a gate task on the merged tree is the open
# PR's. A PR that conflicts with the base is listed apart; the gate did not decide it. A merge that fails with no unmerged path
# is a SWEEP ERROR, and a shallow clone is refused: there git cannot merge an old branch. A Gradle run that fails without any gate
# task failing (lock timeout, a resolution or compile error) is a SWEEP ERROR: listed apart and never blamed on the PR. The gate
# tasks run on the base alone first: one that fails there (it refuses without its -P arguments, or the base is red) is a SWEEP
# ERROR too, and the open PRs are swept without it. A `slot` check (tools/gate-map.txt) runs under the lock and on the base first
# in the same way, and one that never got the lock is a SWEEP ERROR.
# A gate file with nothing to run is listed UNSWEPT with the manual step. Beside swept gates, the printed line then carries a
# caveat. When no gate file can be swept, the line is `nothing swept`, and a person writes what they checked by hand on it.
#
# Gradle tasks and `slot` checks run under the clone's shared slot lock (DEEPCHARTER_GRADLE_LOCK overrides the path) with
# GITHUB_ACTIONS=true, as CI does; the sweep's own Gradle call takes --max-workers=2. GATE_SWEEP_JAVA_HOME names the JDK to
# run it with (default: the environment's);
# GATE_SWEEP_ONLY ("1634 1542") limits the sweep to those open PRs; GATE_SWEEP_DIR names a scratch directory to keep between runs
# for warm builds (default: a temporary one, removed on exit).
# Exit status: 0 no open PR fails; 1 at least one would; 2 usage, a read failure or a sweep error; 3 nothing runnable (all UNSWEPT).
set -euo pipefail

repo=pkeppeler/deepcharter
root=$(cd "$(dirname "$0")/.." && pwd)
# shellcheck source=lib/gate-paths.sh
source "$root/tools/lib/gate-paths.sh"
# shellcheck source=lib/gradle-failure.sh
source "$root/tools/lib/gradle-failure.sh"

usage() {
  echo "usage: tools/gate-sweep.sh <pr-number>" >&2
  echo "       tools/gate-sweep.sh --local <ref>" >&2
  echo "       tools/gate-sweep.sh --map [--root <dir>] <path>..." >&2
  exit 2
}

if [[ ${1:-} == --map ]]; then
  shift
  map_root=$root
  if [[ ${1:-} == --root ]]; then
    [[ $# -ge 2 ]] || usage
    map_root=$2
    shift 2
  fi
  gate_targets "$map_root" "$@"
  exit 0
fi
local_ref=
if [[ ${1:-} == --local ]]; then
  [[ $# -eq 2 ]] || usage
  local_ref=$2
  pr=local
  exclude=0
else
  [[ $# -eq 1 && $1 =~ ^[1-9][0-9]*$ ]] || usage
  pr=$1
  exclude=$1
fi

# shellcheck source=lib/gh-rest.sh
source "$root/tools/lib/gh-rest.sh"
cd "$root"
origin=$(git remote get-url origin)
[[ $origin =~ github\.com[:/]$repo(\.git)?$ ]] || { echo "REFUSED: origin is '$origin', not $repo" >&2; exit 2; }

die() { echo "gate-sweep: $1" >&2; exit 2; }

[[ $(git rev-parse --is-shallow-repository) == false ]] \
  || die "this clone is shallow, so git cannot merge an older PR branch: run 'git fetch --unshallow origin' first"

# A scratch worktree a killed run left behind is not a worktree any more.
git worktree prune

if [[ -n $local_ref ]]; then
  git fetch -q origin main || die "could not fetch origin/main"
  gate_head=$(git rev-parse --verify "$local_ref^{commit}") || die "no such ref: $local_ref"
  files=$(git diff --name-only "origin/main...$gate_head") || die "could not diff $local_ref against origin/main"
  label="branch $local_ref"
else
  gate_head=$(pr_get "$pr" .head.sha) || die "could not read PR #$pr"
  files=
  gh_list files "repos/$repo/pulls/$pr/files?per_page=100" '.[] | .filename, (.previous_filename // "")' \
    || die "could not read the changed files of PR #$pr: $gh_list_err"
  label="PR #$pr"
fi
gate_paths=()
while IFS= read -r path; do
  if is_gate_path "$path"; then gate_paths+=("$path"); fi
done <<<"$files"
if [[ ${#gate_paths[@]} -eq 0 ]]; then
  echo "$label changes no gate code: nothing to sweep."
  exit 0
fi
echo "Gate sweep for $label at ${gate_head:0:12}; gate files: ${gate_paths[*]}"

if [[ -z $local_ref ]]; then
  git fetch -q origin "refs/pull/$pr/head" || die "could not fetch the head of PR #$pr"
  [[ $(git rev-parse FETCH_HEAD) == "$gate_head" ]] || die "the pull ref of PR #$pr lags its head $gate_head (wait and retry)"
fi

made_dir=
dir=${GATE_SWEEP_DIR:-}
if [[ -z $dir ]]; then
  dir=$(mktemp -d)
  made_dir=1
fi
mkdir -p "$dir"
tree=$dir/tree
cleanup() {
  [[ -z $made_dir ]] || { git worktree remove --force "$tree" >/dev/null 2>&1 || true; rm -rf "${dir:?}"; }
}
trap cleanup EXIT
# reset_tree <commit>: the scratch tree at <commit>, clean (a kept tree may hold a half-finished merge from a killed run).
reset_tree() {
  git -C "$tree" merge --abort >/dev/null 2>&1 || true
  git -C "$tree" reset -q --hard
  git -C "$tree" checkout -q -f --detach "$1"
  git -C "$tree" clean -fdq
}
if [[ -d $tree ]]; then
  reset_tree "$gate_head"
else
  git worktree add -q --detach "$tree" "$gate_head"
fi

# The base every open PR is merged into: the gate PR's head with the current main, as CI tests it. A gate PR that conflicts with
# main is not swept: merge main into it first.
git fetch -q origin main || die "could not fetch origin/main"
if ! merge_out=$(git -C "$tree" -c user.name=gate-sweep -c user.email=gate-sweep@example.invalid merge -q --no-edit "$(git rev-parse FETCH_HEAD)" 2>&1); then
  git -C "$tree" merge --abort >/dev/null 2>&1 || true
  die "$label could not be merged with origin/main (on a conflict, merge main into its branch first); git says: $(tr '\n' ' ' <<<"$merge_out")"
fi
base=$(git -C "$tree" rev-parse HEAD)

# The gates to run come from the gate PR's own head.
gradle_tasks=()
tools=() # <kind> <file>: py, unittest, shell or slot
unswept=()
while IFS=$'\t' read -r kind a b; do
  case $kind in
    gradle) gradle_tasks+=("$a") ;;
    py | unittest | shell | slot) tools+=("$kind $a") ;;
    unswept) unswept+=("$a: $b") ;;
  esac
done <<<"$(gate_targets "$tree" "${gate_paths[@]}")"
echo "gradle tasks: ${gradle_tasks[*]:-none}; tools: ${tools[*]:-none}"
sha=${gate_head:0:12}

print_unswept() {
  [[ ${#unswept[@]} -gt 0 ]] || return 0
  echo "UNSWEPT (no gate to run; check each by hand against the open PRs):"
  printf '  %s\n' "${unswept[@]}"
}

if [[ ${#gradle_tasks[@]} -eq 0 && ${#tools[@]} -eq 0 ]]; then
  echo
  echo "=== Gate sweep for $label: not swept, nothing in its gate files can run"
  print_unswept
  files_unswept=$(gate_unswept_files "$tree" "${gate_paths[@]}") || die "could not judge the gate files"
  files_unswept=${files_unswept//$'\n'/, }
  echo "Body line: Gate sweep ($sha): nothing swept ($files_unswept). Checked by hand: <what you checked, and on which open PRs>"
  echo "Nothing was checked for you. Do the manual steps, then write on that line, in place of <...>, what you checked and on which"
  echo "open PRs. The merge gate refuses the line as printed."
  exit 3
fi

open=
gh_list open "repos/$repo/pulls?state=open&per_page=100" \
  ".[] | select(.base.ref == \"main\") | select(.number != $exclude) | [.number, .head.sha, .draft] | @tsv" \
  || die "could not list the open PRs: $gh_list_err"
drafts=$(awk -F'\t' '$3 == "true" { printf " #%s", $1 }' <<<"$open")
open=$(awk -F'\t' '$3 != "true"' <<<"$open")

lock=${DEEPCHARTER_GRADLE_LOCK:-$(cd "$(git rev-parse --git-common-dir)" && pwd -P)/gradle-slot.lock}
gradle_env=(GITHUB_ACTIONS=true)
[[ -z ${GATE_SWEEP_JAVA_HOME:-} ]] || gradle_env+=("JAVA_HOME=$GATE_SWEEP_JAVA_HOME" "PATH=$GATE_SWEEP_JAVA_HOME/bin:$PATH")

# in_slot <command>...: the command in the scratch tree with the Gradle environment, under the slot lock.
in_slot() {
  local lock_cmd=()
  if command -v flock >/dev/null 2>&1 && { : >>"$lock"; } 2>/dev/null; then lock_cmd=(flock -o -w "${DEEPCHARTER_GRADLE_LOCK_WAIT:-3600}" "$lock"); fi
  # Never the caller's stdin: in the loop over the open PRs, that is the list of them.
  (cd "$tree" && env "${gradle_env[@]}" ${lock_cmd[@]+"${lock_cmd[@]}"} "$@" </dev/null)
}

# run_gradle <log>: the gate tasks, all of them even after a failure.
run_gradle() {
  in_slot ./gradlew --console=plain --continue --max-workers=2 -Dorg.gradle.workers.max=2 "${gradle_tasks[@]}" >"$1" 2>&1
}

# run_tool <kind> <file>: one non-Gradle gate in the scratch tree; its output (without uv's warnings) in $tool_out. Returns 1 when
# the gate fails, 2 when a slot gate never got the lock and so did not run.
run_tool() {
  local args=() ok=1 got
  case $1 in
    py)
      case $2 in
        tools/comment_length_gate.py | tools/lang_repeat_gate.py) args=(--base "$base" --head HEAD) ;;
      esac
      tool_out=$(cd "$tree" && tools/py "$2" ${args[@]+"${args[@]}"} 2>&1) || ok=
      ;;
    unittest)
      tool_out=$(cd "$tree" && tools/py -m unittest discover -s tools/tests -p "${2##*/}" 2>&1) || ok=
      ;;
    shell)
      tool_out=$(cd "$tree" && bash "$2" 2>&1) || ok=
      ;;
    slot)
      # The marker is written by the command the lock runs: without it, the failure is the lock's, not the gate's.
      got=$(cd "$dir" && pwd)/slot.got
      rm -f "$got"
      # shellcheck disable=SC2016 # the child shell expands them
      tool_out=$(in_slot bash -c ': >"$0"; exec "$@"' "$got" tools/py "$2" 2>&1) || ok=
      [[ -e $got ]] || { tool_out="did not get the Gradle slot lock $lock"; return 2; }
      # Name the failed tests; a run that never reached them reports at its end.
      if [[ -z $ok ]]; then
        got=$(grep -E '^(FAIL|ERROR):' <<<"$tool_out" || true)
        tool_out=${got:-$(grep -v '^Picked up ' <<<"$tool_out" | tail -8)}
      fi
      ;;
  esac
  [[ -n $ok ]] || { tool_out=$(grep -v '^warning:' <<<"$tool_out" || true); return 1; }
}

failed=()
conflicted=()
swept_ok=()
sweep_errors=()

# The baseline run (#2079): the gate tasks on the base alone, as the header says.
if [[ ${#gradle_tasks[@]} -gt 0 ]]; then
  echo "--- base (${base:0:12})"
  log=$dir/base.gradle.log
  if ! run_gradle "$log"; then
    base_failed=" $(gradle_failed_tasks "$log") "
    kept=()
    dropped=
    unrun=
    for task in "${gradle_tasks[@]}"; do
      if [[ $base_failed == *" $task "* ]]; then
        dropped="$dropped $task"
      else
        kept+=("$task")
        # --continue skips a task whose dependency failed and does not list it as failed: it never printed its `> Task` line.
        grep -qE "^> Task :$task( |\$)" "$log" || unrun="$unrun $task"
      fi
    done
    # No gate task of ours failed (a lock timeout, a resolution or compile error): nothing can be swept.
    [[ -n $dropped ]] || die "gradle did not run the gate tasks on the base: $(gradle_failure_message "$log")"
    # A kept task that did not run would fail the same way on every PR: one error, not one per PR.
    [[ -z $unrun ]] || die "gradle$dropped fails on the base ($label merged with main), and$unrun did not run there (it depends on what failed): nothing to sweep; fix the base first: $(gradle_failure_message "$log")"
    gradle_tasks=()
    [[ ${#kept[@]} -eq 0 ]] || gradle_tasks=("${kept[@]}")
    echo "  SWEEP ERROR (fails on the base, so not swept on the PRs):$dropped"
    sweep_errors+=("base: gradle$dropped fails on $label merged with main: $(gradle_failure_message "$log")")
  else
    echo "  ok"
  fi
fi

# The slot gates run on the base alone too: one that fails there is not run on the PRs.
kept=()
for entry in "${tools[@]+"${tools[@]}"}"; do
  [[ -n $entry ]] || continue
  if [[ $entry != "slot "* ]]; then
    kept+=("$entry")
    continue
  fi
  echo "--- base (${base:0:12}): ${entry#slot }"
  reset_tree "$base"
  rc=0
  run_tool slot "${entry#slot }" || rc=$?
  if [[ $rc -eq 0 ]]; then
    echo "  ok"
    kept+=("$entry")
  else
    what="fails on"
    [[ $rc -ne 2 ]] || what="did not run on"
    echo "  SWEEP ERROR ($what the base, so not swept on the PRs): ${entry#slot }"
    sweep_errors+=("base: ${entry#slot } $what $label merged with main: $(tr '\n' ' ' <<<"$tool_out")")
  fi
done
tools=(${kept[@]+"${kept[@]}"})
if [[ ${#gradle_tasks[@]} -eq 0 && ${#tools[@]} -eq 0 ]]; then
  echo "nothing else to run: the open PRs are not swept"
  open=
fi

while IFS=$'\t' read -r n _; do
  [[ -n $n ]] || continue
  [[ -z ${GATE_SWEEP_ONLY:-} || " $GATE_SWEEP_ONLY " == *" $n "* ]] || continue
  echo "--- PR #$n"
  reset_tree "$base"
  if ! git fetch -q origin "refs/pull/$n/head"; then
    echo "  could not fetch it: sweep error"
    sweep_errors+=("#$n: could not fetch refs/pull/$n/head")
    continue
  fi
  # FETCH_HEAD is per worktree: name the fetched commit.
  if ! merge_out=$(git -C "$tree" -c user.name=gate-sweep -c user.email=gate-sweep@example.invalid merge -q --no-edit "$(git rev-parse FETCH_HEAD)" 2>&1); then
    unmerged=$(git -C "$tree" ls-files -u)
    git -C "$tree" merge --abort >/dev/null 2>&1 || true
    if [[ -n $unmerged ]]; then
      echo "  conflicts with the gate PR: not decided by the gate"
      conflicted+=("#$n")
    else
      merge_out=$(tr '\n' ' ' <<<"$merge_out")
      echo "  SWEEP ERROR (git could not merge it): $merge_out"
      sweep_errors+=("#$n: git could not merge it: $merge_out")
    fi
    continue
  fi
  why=
  errors=
  if [[ ${#gradle_tasks[@]} -gt 0 ]]; then
    log=$dir/pr-$n.gradle.log
    if ! run_gradle "$log"; then
      # A failure counts against the PR only when a gate task we asked for failed; anything else (a lock timeout, a resolution or
      # compile error) says nothing about the gate.
      hit=
      for task in $(gradle_failed_tasks "$log"); do
        [[ " ${gradle_tasks[*]} " == *" $task "* ]] && hit="$hit $task"
      done
      if [[ -n $hit ]]; then
        why="${why}gradle${hit}: $(gradle_failure_message "$log")"$'\n'
      else
        errors="${errors}gradle did not run the gate tasks: $(gradle_failure_message "$log")"$'\n'
      fi
    fi
  fi
  for entry in "${tools[@]+"${tools[@]}"}"; do
    [[ -n $entry ]] || continue
    rc=0
    run_tool "${entry%% *}" "${entry#* }" </dev/null || rc=$?
    case $rc in
      0) ;;
      2) errors="${errors}${entry#* } $tool_out"$'\n' ;;
      *) why="${why}${entry#* }: $(head -8 <<<"$tool_out" | tr '\n' ' ')"$'\n' ;;
    esac
  done
  if [[ -n $errors ]]; then
    echo "  SWEEP ERROR (not the PR's fault):"
    while IFS= read -r line; do printf '    %s\n' "$line"; done <<<"${errors%$'\n'}"
    sweep_errors+=("#$n: ${errors%$'\n'}")
  fi
  if [[ -n $why ]]; then
    echo "  WOULD FAIL:"
    while IFS= read -r line; do printf '    %s\n' "$line"; done <<<"${why%$'\n'}"
    failed+=("#$n")
  elif [[ -z $errors ]]; then
    echo "  ok"
    swept_ok+=("#$n")
  fi
done <<<"$open"

echo
echo "=== Gate sweep for $label: ${#failed[@]} open PR(s) would fail, ${#swept_ok[@]} pass, ${#conflicted[@]} conflict, ${#sweep_errors[@]} sweep error(s)"
[[ -z $drafts ]] || echo "not swept (draft):$drafts"
if [[ $((${#failed[@]} + ${#swept_ok[@]})) -eq 0 ]]; then
  echo "NOTE: 0 open PRs were swept: this run shows nothing about whether any open PR passes these gates."
fi
[[ ${#failed[@]} -eq 0 ]] || echo "would fail: ${failed[*]}"
[[ ${#conflicted[@]} -eq 0 ]] || echo "conflict with the gate PR (not swept): ${conflicted[*]}"
if [[ ${#sweep_errors[@]} -gt 0 ]]; then
  echo "SWEEP ERRORS (the gate was not run on these; fix the cause and re-run):"
  printf '  %s\n' "${sweep_errors[@]}"
fi
print_unswept
caveat="The line covers only the swept gates: also say in the PR body what you checked by hand for the UNSWEPT files."
if [[ ${#sweep_errors[@]} -gt 0 ]]; then
  echo "Sweep incomplete: no body line."
  exit 2
fi
if [[ ${#failed[@]} -gt 0 ]]; then
  list=
  for n in "${failed[@]}"; do list="${list:+$list, }$n fixed"; done
  echo "Fix each (or notify its author), then put this in the gate PR's body (write notified for a PR you only notified): Gate sweep ($sha): $list"
  [[ ${#unswept[@]} -eq 0 ]] || echo "$caveat"
  exit 1
fi
echo "Body line: Gate sweep ($sha): none affected"
[[ ${#unswept[@]} -eq 0 ]] || echo "$caveat"
