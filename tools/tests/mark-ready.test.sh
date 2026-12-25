#!/usr/bin/env bash
# Tests tools/mark-ready.sh with stub gh and sleep executables on PATH (#1920). The gh stub models GitHub: a PR read pops the
# next head, a ready call adds a CI run on the current head (live or skipped, as the case scripts it), and a draft call puts
# the PR back in draft. Never talks to GitHub.
# Usage: tools/tests/mark-ready.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

script=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/mark-ready.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
export ST="$work/st" LOG="$work/calls.log"

# The Mac has no jq, so the stub prints what the tool's --jq filters would (a count line, then TSV rows); the filters
# themselves are checked on JSON at the end, where jq exists.
# State in $ST: heads (one sha per line; each PR read pops one, the last repeats; cur holds the last read), draft
# (true|false), tip (branch tips, popped like heads; no file: the current head), runs.<sha> ("id<TAB>status<TAB>conclusion"
# CI rows of page 1), runs.<sha>.p2 (page 2; its presence makes page 1 report 100 runs), jobs.<id> ("status<TAB>conclusion"),
# outcome (one per ready call, popped: live, skipped or none; no line: live), branch (the PR's head ref; default 7-branch).
# For the gate report: body (default "Closes #7"), files (the PR's file lines as the gate's --jq prints them), report_fails
# (present: the labels read fails). A PR read with any filter but the tool's own pops no head.
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
echo "gh $*" >>"$LOG"
pop() { # pop <file>: print the first line; drop it unless it is the last.
  head -n 1 "$1"
  if [[ $(wc -l <"$1") -gt 1 ]]; then sed -i.bak 1d "$1"; fi
}
add_run() { # add_run live|skipped: a new CI run on the current head.
  local cur id
  cur=$(cat "$ST/cur")
  id=$(($(cat "$ST/next_id" 2>/dev/null || echo 100) + 1))
  echo "$id" >"$ST/next_id"
  if [[ $1 == live ]]; then
    printf '%s\tin_progress\t\n' "$id" >>"$ST/runs.$cur"
    printf 'completed\tskipped\nin_progress\t\n' >"$ST/jobs.$id"
  else
    printf '%s\tcompleted\tskipped\n' "$id" >>"$ST/runs.$cur"
    printf 'completed\tskipped\n' >"$ST/jobs.$id"
  fi
}
on_ready() {
  local outcome=live
  [[ -s $ST/outcome ]] && outcome=$(pop "$ST/outcome")
  echo false >"$ST/draft"
  [[ $outcome == none ]] || add_run "$outcome"
}
if [[ $1 == pr && $2 == ready ]]; then
  if [[ $3 == --undo ]]; then echo true >"$ST/draft"; else on_ready; fi
  exit 0
fi
[[ $1 == api ]] || exit 1
method=GET path= jq=
prev=
for a in "$@"; do
  [[ $prev == -X ]] && method=$a
  [[ $prev == --jq ]] && jq=$a
  [[ $a == repos/* ]] && path=$a
  prev=$a
done
case $method in
  POST)
    case $path in
      */ccr/ready_for_review) on_ready ;;
      */ccr/convert_to_draft) echo true >"$ST/draft" ;;
      *) exit 1 ;;
    esac
    exit 0
    ;;
esac
case $path in
  */pulls/*/files*) cat "$ST/files" 2>/dev/null || true ;;
  */issues/*/labels*) ;;
  */contents/*) echo "gh: Not Found (HTTP 404)"; exit 1 ;;
  */actions/runs\?head_sha=*)
    sha=${path#*head_sha=}
    sha=${sha%%&*}
    file=$ST/runs.$sha
    count=
    if [[ $path == *page=2 ]]; then
      file=$file.p2
    elif [[ -e $file.p2 ]]; then
      count=100
    fi
    rows=$(cat "$file" 2>/dev/null || true)
    [[ -n $count ]] || count=$(grep -c . <<<"$rows" || true)
    echo "$count"
    [[ -z $rows ]] || echo "$rows"
    ;;
  */actions/runs/*/jobs*)
    id=${path%/jobs*}
    id=${id##*/}
    grep -c . "$ST/jobs.$id" || true
    cat "$ST/jobs.$id"
    ;;
  */git/ref/heads/*)
    if [[ -s $ST/tip ]]; then pop "$ST/tip"; else cat "$ST/cur"; fi
    ;;
  */pulls/*)
    case $jq in
      '.labels[].name') [[ ! -e $ST/report_fails ]] || { echo "gh: Not Found (HTTP 404)" >&2; exit 1; }; exit 0 ;;
      '.body // ""') cat "$ST/body" 2>/dev/null || echo "Closes #7"; exit 0 ;;
      .head.ref) cat "$ST/branch" 2>/dev/null || echo 7-branch; exit 0 ;;
    esac
    pop "$ST/heads" >"$ST/cur"
    printf 'open\t%s\t%s\t%s\n' "$(cat "$ST/draft")" "$(cat "$ST/cur")" "$(cat "$ST/branch" 2>/dev/null || echo 7-branch)"
    ;;
  *) exit 1 ;;
esac
STUB
cat >"$work/bin/sleep" <<'STUB'
#!/usr/bin/env bash
echo "sleep $*" >>"$LOG"
STUB
# The gate report's cost check reads git: it finds none here, so it asks for the run.
cat >"$work/bin/git" <<'STUB'
#!/usr/bin/env bash
[[ $* == "rev-parse --is-shallow-repository" && -e $ST/shallow ]] && { echo true; exit 0; }
exit 1
STUB
chmod +x "$work/bin/gh" "$work/bin/sleep" "$work/bin/git"

A=$(printf 'a%.0s' {1..40})
B=$(printf 'b%.0s' {1..40})
C=$(printf 'c%.0s' {1..40})
D=$(printf 'd%.0s' {1..40})
E=$(printf 'e%.0s' {1..40})
R=repos/pkeppeler/deepcharter

fail=0
check() { # check NAME EXPECTED ACTUAL
  if [[ $2 == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: expected [$2] got [$3]"; fail=1; fi
}
has() { # has NAME PATTERN FILE: a fixed-string match
  if grep -qF -- "$2" "$3"; then echo "ok   $1"; else echo "FAIL $1: no [$2] in $3:"; sed 's/^/    /' "$3"; fail=1; fi
}
count_of() { grep -cF -- "$1" "$LOG" || true; }

# setup <head...>: a fresh draft PR whose reads return those heads in turn.
setup() {
  rm -rf "$ST" && mkdir "$ST" && : >"$LOG"
  printf '%s\n' "$@" >"$ST/heads"
  echo true >"$ST/draft"
}
# draft_run <sha>: the skipped run a push to a draft gets.
draft_run() {
  local id=$(($(cat "$ST/next_id" 2>/dev/null || echo 10) + 1))
  echo "$id" >"$ST/next_id"
  printf '%s\tcompleted\tskipped\n' "$id" >>"$ST/runs.$1"
  printf 'completed\tskipped\n' >"$ST/jobs.$id"
}
# run [env...]: the tool on PR $target (default 7) in ccr mode with short bounds; sets rc, out (stdout and stderr).
run() {
  rc=0
  out=$(env PATH="$work/bin:$PATH" CLAUDE_CODE_REMOTE=true MARK_READY_POLL=1 MARK_READY_REGISTER_MAX=3 \
    MARK_READY_LIVE_MAX=5 MARK_READY_SKIP_GRACE=1 "$@" bash "$script" "${target:-7}" 2>&1) || rc=$?
  printf '%s\n' "$out" >"$work/out"
}
READY="api -X POST $R/pulls/7/ccr/ready_for_review"
UNDO="api -X POST $R/pulls/7/ccr/convert_to_draft"

# 1. A run present: the push registered, so it marks ready once and sees the live run.
setup "$A"
draft_run "$A"
run
check "present: exit 0" 0 "$rc"
check "present: one ready call" 1 "$(count_of "$READY")"
check "present: no draft call" 0 "$(count_of "$UNDO")"
has "present: says the head is ready" "ready: ${A:0:9} has a CI run that is not skipped" "$work/out"

# 2. No run within the bound: never marks ready, and names the head and what it waited for.
setup "$A"
run
check "no run: exit 1" 1 "$rc"
check "no run: no ready call" 0 "$(count_of "$READY")"
has "no run: names the head" "register the push of $A" "$work/out"
has "no run: names what it waited for" "last read: no CI run listed" "$work/out"

# 3. The head moves while it waits: it starts again on the new head and marks that one ready.
setup "$A" "$B"
draft_run "$B"
run
check "moved: exit 0" 0 "$rc"
check "moved: one ready call" 1 "$(count_of "$READY")"
has "moved: says so" "the head moved from ${A:0:9} to ${B:0:9}" "$work/out"
has "moved: the live run is on the new head" "in_progress" "$ST/runs.$B"
has "moved: ready on the new head" "ready: ${B:0:9}" "$work/out"

# 3b. The head moves after the ready call: the restart finds the PR out of draft and only checks the new head.
setup "$A" "$B"
draft_run "$A"
printf 'none\n' >"$ST/outcome"
printf '91\tin_progress\t\n' >"$ST/runs.$B"
printf 'in_progress\t\n' >"$ST/jobs.91"
run
check "moved after ready: exit 0" 0 "$rc"
check "moved after ready: one ready call, no draft call" "1 0" "$(count_of "$READY") $(count_of "$UNDO")"
has "moved after ready: checks the new head" "already out of draft: checking ${B:0:9}" "$work/out"
has "moved after ready: the new head is ready" "ready: ${B:0:9}" "$work/out"

# 4. Only skipped runs after ready (#1914): converts to draft and marks ready once more.
setup "$A"
draft_run "$A"
printf 'skipped\nlive\n' >"$ST/outcome"
run
check "skipped then live: exit 0" 0 "$rc"
check "skipped then live: two ready calls" 2 "$(count_of "$READY")"
check "skipped then live: one draft call" 1 "$(count_of "$UNDO")"
has "skipped then live: says why" "has only skipped CI runs: converting to draft" "$work/out"

# 5. Still only skipped after the second ready: fails, naming the head.
setup "$A"
draft_run "$A"
printf 'skipped\nskipped\n' >"$ST/outcome"
run
check "skipped twice: exit 1" 1 "$rc"
check "skipped twice: two ready calls" 2 "$(count_of "$READY")"
has "skipped twice: names the head" "$A still has only skipped or cancelled CI runs" "$work/out"

# 6. The ready call adds no run at all (the race's other face): same repair, after the grace.
setup "$A"
draft_run "$A"
printf 'none\nlive\n' >"$ST/outcome"
run
check "no ready run: exit 0" 0 "$rc"
check "no ready run: one draft call" 1 "$(count_of "$UNDO")"

# 7. A run that stays queued is not judged skipped, and the wait times out naming the head.
setup "$A"
printf '11\tqueued\t\n' >"$ST/runs.$A"
: >"$ST/jobs.11"
printf 'none\n' >"$ST/outcome"
run
check "queued: exit 1" 1 "$rc"
check "queued: no draft call" 0 "$(count_of "$UNDO")"
has "queued: names the head" "waiting for a CI run on $A with a job that is not skipped" "$work/out"

# 8. Outside a cloud session the calls are gh pr ready, never the ccr paths.
setup "$A"
draft_run "$A"
printf 'skipped\nlive\n' >"$ST/outcome"
run CLAUDE_CODE_REMOTE= MARK_READY_MODE=
check "mac: exit 0" 0 "$rc"
check "mac: no ccr call" 0 "$(count_of "/ccr/")"
ready_cmd="gh p""r ready" # built apart, so the REST-only lint sees no call here
check "mac: two ready calls" 2 "$(grep -cxF "$ready_cmd 7 -R pkeppeler/deepcharter" "$LOG" || true)"
check "mac: one undo call" 1 "$(count_of "$ready_cmd --undo 7 -R pkeppeler/deepcharter")"
run CLAUDE_CODE_REMOTE= MARK_READY_MODE=bogus
check "mode: a bad override exits 2" 2 "$rc"

# 9. Already out of draft with a live run: no ready call; with only skipped runs it repairs the PR.
setup "$A"
echo false >"$ST/draft"
printf '11\tin_progress\t\n' >"$ST/runs.$A"
printf 'in_progress\t\n' >"$ST/jobs.11"
run
check "already ready: exit 0" 0 "$rc"
check "already ready: no ready call" 0 "$(count_of "$READY")"
setup "$A"
echo false >"$ST/draft"
draft_run "$A"
run
check "raced earlier: exit 0" 0 "$rc"
check "raced earlier: draft then ready" "1 1" "$(count_of "$UNDO") $(count_of "$READY")"

# 10. The branch tip lags the PR's head: waits for it before the ready call.
setup "$A"
draft_run "$A"
printf '%s\n%s\n' "$C" "$A" >"$ST/tip"
run
check "tip lags: exit 0" 0 "$rc"
check "tip lags: one ready call" 1 "$(count_of "$READY")"
check "tip lags: two tip reads before the ready call" 2 "$(awk -v r="gh $READY" '$0 == r { exit } /git\/ref\/heads/ { n++ } END { print n + 0 }' "$LOG")"

# 10b. A branch name with % and # reaches the ref endpoint encoded.
setup "$A"
draft_run "$A"
echo '7-50%#x' >"$ST/branch"
run
check "branch encoded: exit 0" 0 "$rc"
has "branch encoded: the ref path" "git/ref/heads/7-50%25%23x" "$LOG"

# 11. Paging: the CI run is on page 2.
setup "$A"
: >"$ST/runs.$A"
draft_run "$A"
mv "$ST/runs.$A" "$ST/runs.$A.p2"
: >"$ST/runs.$A"
run
check "page 2: exit 0" 0 "$rc"
has "page 2: read page 2" "page=2" "$LOG"
check "page 2: the run and job reads never --paginate" 0 "$(grep -F -- --paginate "$LOG" | grep -c actions/ || true)"

# 12. A head that keeps moving fails after the restart bound.
setup "$A" "$B" "$C" "$D" "$E"
run MARK_READY_RESTARTS=2
check "keeps moving: exit 1" 1 "$rc"
has "keeps moving: says so" "the head moved 3 times" "$work/out"
check "keeps moving: no ready call" 0 "$(count_of "$READY")"

# 12b. The gate report (#2219): what the merge would refuse is printed before the ready call, as a warning only.
setup "$A"
draft_run "$A"
run
has "report: a clean PR says so" "body, label and file checks pass on ${A:0:9}" "$work/out"
check "report: a clean PR has no warning" 0 "$(grep -c WARNING "$work/out" || true)"
# A PR number above every check's first number, so the cost pair and gate sweep apply.
setup "$A"
draft_run "$A"
printf 'modified\tsrc/main/resources/data/deepcharter/worldgen/noise/x.json\t\nmodified\tgradle/keybind-gate.gradle.kts\t\n' >"$ST/files"
echo "nothing closes" >"$ST/body"
target=9000
run
target=
check "report: refusals do not stop the ready call" "0 1" "$rc $(count_of "$R/pulls/9000/ccr/ready_for_review")"
has "report: the cost pair" "WARNING: the merge will refuse: it changes worldgen" "$work/out"
has "report: the gate sweep" "WARNING: the merge will refuse: it changes gate code" "$work/out"
has "report: the demo, after an earlier refusal" "WARNING: the merge will refuse: it changes in-game code" "$work/out"
has "report: the closing reference" "has no closing reference" "$work/out"
has "report: says what to do about a cost pair" "start it at the last head that changes worldgen" "$work/out"
check "report: a full clone says nothing of its history" 0 "$(grep -c shallow\  "$work/out" || true)"
check "report: printed before the ready call" 1 "$(awk '/WARNING/ { w = 1 } /marking .* ready/ { print w + 0; exit }' "$work/out")"
setup "$A"
draft_run "$A"
: >"$ST/report_fails"
run
check "report: an unreadable read does not stop the ready call" "0 1" "$rc $(count_of "$READY")"
has "report: says the checks could not run" "could not run the merge gate's body checks:" "$work/out"
has "report: says why" "it has no readable labels" "$work/out"
check "report: claims no refusal it does not know of" 0 "$(grep -c 'will refuse' "$work/out" || true)"
# A shallow clone: the wait for its history is announced before the checks.
setup "$A"
draft_run "$A"
: >"$ST/shallow"
echo "nothing closes" >"$ST/body"
run
has "report: a shallow clone says the fetch may take minutes" "this clone is shallow: a worldgen PR's cost check" "$work/out"
check "report: says it before the checks" 1 "$(awk '/this clone is shallow/ { s = 1 } /WARNING/ { print s + 0; exit }' "$work/out")"
check "report: no cost pair advice when no cost pair is missing" 0 "$(grep -c 'cost pair takes' "$work/out" || true)"
# A check that crashes, in a copy of the tool: it is not a pass.
cp -R "$(dirname "$script")" "$work/tools"
printf '\ncheck_demo() { exit 127; }\n' >>"$work/tools/lib/pr-body-checks.sh"
setup "$A"
draft_run "$A"
real=$script script=$work/tools/mark-ready.sh
run
script=$real
check "report: a crashed check does not stop the ready call" "0 1" "$rc $(count_of "$READY")"
has "report: a crashed check is named" "could not check check_demo" "$work/out"
check "report: a crashed check is no pass" 0 "$(grep -c 'checks pass' "$work/out" || true)"
# A check that passes with a note (a biome change that owes no cost pair, #2442): said, and no warning.
# shellcheck disable=SC2016 # the stub expands $pr, not this script
printf '\ncheck_demo() { echo "NOTE: PR #$pr owes no cost pair: a note"; }\n' >>"$work/tools/lib/pr-body-checks.sh"
setup "$A"
draft_run "$A"
script=$work/tools/mark-ready.sh
run
script=$real
has "report: a check's note is printed" "PR #7 owes no cost pair: a note" "$work/out"
check "report: a note is no warning" 0 "$(grep -c 'WARNING.*a note' "$work/out" || true)"
# A branch with no issue number asks for no issue's labels.
setup "$A"
draft_run "$A"
echo no-number >"$ST/branch"
run
has "report: the branch is refused" "has head branch 'no-number'" "$work/out"
check "report: no issue's labels are read" 0 "$(count_of "/issues/")"

# 13. Usage.
rc=0
bash "$script" >/dev/null 2>&1 || rc=$?
check "usage: no argument exits 2" 2 "$rc"

# 14. The tool's --jq filters on JSON, where jq exists (CI's runners have it).
if command -v jq >/dev/null; then
  filter() { grep -o -- "--jq '[^']*'" "$script" | sed -n "${1}p" | sed "s/^--jq '//; s/'\$//"; }
  pr_json='{"state":"open","draft":true,"head":{"sha":"'"$A"'","ref":"7-branch"}}'
  check "jq: the PR read" "$(printf 'open\ttrue\t%s\t7-branch' "$A")" "$(jq -r "$(filter 1)" <<<"$pr_json")"
  runs_json='{"workflow_runs":[{"id":5,"name":"Client tests","status":"completed","conclusion":"skipped"},{"id":6,"name":"CI","status":"queued","conclusion":null}]}'
  check "jq: the run listing counts every run and keeps CI's" "$(printf '2\n6\tqueued\t')" "$(jq -r "$(filter 2)" <<<"$runs_json")"
  jobs_json='{"jobs":[{"status":"completed","conclusion":"skipped"},{"status":"in_progress","conclusion":null}]}'
  check "jq: the job listing" "$(printf '2\ncompleted\tskipped\nin_progress\t')" "$(jq -r "$(filter 3)" <<<"$jobs_json")"
else
  echo "SKIP jq filters: no jq here (CI runs them)"
fi

exit "$fail"
