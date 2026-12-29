# The stubs and helpers of the merge-pr*.test.sh files, which run tools/merge-pr.sh and tools/mark-review-passed.sh with stub gh, git
# and uv executables on PATH. The cases are cut over three files so that each fits a part of CI's tool tests (#2681).
# A file sources no-git-env.sh, then this, and ends with `finish`.
# shellcheck shell=bash
# shellcheck disable=SC2034 # the files that source this read what looks unused here

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
script=$tools/merge-pr.sh
mark=$tools/mark-review-passed.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
export LOG="$work/calls.log"
REAL_PYTHON=$("$tools/py" -c 'import sys; print(sys.executable)')
export REAL_PYTHON
# The gh stubs run the script's own --jq over a recorded response when STUB_FIXTURE_PR / STUB_FIXTURE_COMMENTS name one.
FIXTURES=$tools/tests/fixtures/gh-rest
FIXTURE_LIB=$tools/tests/lib/gh-fixture.sh
export FIXTURE_LIB
# The origin/main sha the stubs report, and the sha every deciding run records unless a case says otherwise.
MAIN_SHA=$(printf 'a%.0s' {1..40})
export MAIN_SHA
# gh_list (tools/lib/gh-rest.sh) retries a transient failure without sleeping here.
export GH_LIST_SLEEP=0
OLD_MAIN=$(printf 'b%.0s' {1..40})
# shellcheck source=/dev/null
source "$FIXTURE_LIB"
# The roadmap runs through tools/py, which runs the stub uv on the version .python-version names.
roadmap_line="uv run --no-project --python $(cat "$tools/../.python-version") python -I tools/roadmap.py"

# The gh stub is REST only (`gh api`, as the scripts call it; a `gh pr` or `gh issue` call finds no case and
# fails). It answers the scripts' `--jq <expr>` calls with the plain text a real gh prints after the jq filter,
# driven by STUB_* variables: a single-PR read is told apart by its filter, the other endpoints by their path.
# STUB_FIXTURE_PR and STUB_FIXTURE_COMMENTS (a file under tools/tests/fixtures/gh-rest) replace those canned answers:
# the stub prints what the script's own --jq gives on the recorded response.
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
echo "gh $*" >>"$LOG"
[[ $1 == api ]] || exit 1
# shellcheck source=lib/gh-fixture.sh
source "$FIXTURE_LIB"
method=GET
path=
jq=
prev=
for a in "$@"; do
  [[ $prev == -X ]] && method=$a
  [[ $prev == --jq ]] && jq=$a
  [[ $a == repos/* ]] && path=$a
  # The commit message the merge request sends, byte for byte, for the tests to judge.
  [[ $a == commit_message=* ]] && printf '%s' "${a#commit_message=}" >"$LOG.message"
  [[ $a == commit_title=* ]] && printf '%s' "${a#commit_title=}" >"$LOG.title"
  prev=$a
done
# fails_first <NAME>: the first STUB_<NAME>_FAILS calls of a listing (counted in $LOG.<NAME>) print the first page
# (STUB_<NAME>_PAGE1) and then STUB_<NAME>_ERR on stderr and exit 1, as `gh api --paginate` does when a later page fails.
fails_first() {
  local n fails=STUB_$1_FAILS page=STUB_$1_PAGE1 err=STUB_$1_ERR
  n=$(cat "$LOG.$1" 2>/dev/null || echo 0)
  echo $((n + 1)) >"$LOG.$1"
  [[ $n -lt ${!fails-0} ]] || return 0
  [[ -z ${!page-} ]] || printf '%s\n' "${!page}"
  echo "${!err-gh: Server Error (HTTP 502)}" >&2
  exit 1
}
case "$method $path" in
  "GET "*/pulls/*/files*)
    fails_first FILES
    # What a PR changes in balance/limits.txt (#2316): the patch alone, as the gate's --jq prints it.
    if [[ $jq == *.patch* ]]; then printf '%s' "${STUB_LIMITS_PATCH-}"; exit; fi
    printf '%s' "${STUB_FILES-}" ;;
  "GET "*/contents/docs/feature-map/map.json*)
    # STUB_MAP_FAIL: 404 (no map at that head) or 500 (unreadable). STUB_MAP_STALE: the lines the gate's --jq prints.
    [[ ${STUB_MAP_FAIL-0} == 404 ]] && { echo "gh: Not Found (HTTP 404)"; exit 1; }
    [[ ${STUB_MAP_FAIL-0} == 500 ]] && { echo "gh: Server Error (HTTP 500)"; exit 1; }
    printf '%s' "${STUB_MAP_STALE-}" ;;
  "GET "*/check-runs/*/annotations*)
    # The merged-main annotation of run <id>: STUB_FIXTURE_ANNOTATIONS (a recorded response) run through the script's
    # own --jq, else STUB_MERGED_MAIN_<id>, else STUB_MERGED_MAIN, else the default main sha. Empty prints nothing.
    fails_first ANN
    if [[ -n ${STUB_FIXTURE_ANNOTATIONS-} ]]; then gh_fixture_jq "$STUB_FIXTURE_ANNOTATIONS" "$jq"; exit; fi
    id=${path#*check-runs/}
    id=${id%%/*}
    # The ci-tier notice (ADR 0116): STUB_TIER_<id>, else STUB_TIER, else none (CI from before the tiers).
    # The ci-gradle notice (ADR 0116): STUB_GRADLE=skipped says the push changed nothing a Gradle task reads.
    if [[ $jq == *'"ci-gradle"'* ]]; then
      [[ -z ${STUB_GRADLE-} ]] || printf '%s\n' "$STUB_GRADLE"
      exit
    fi
    if [[ $jq == *'"ci-tier"'* ]]; then
      var=STUB_TIER_$id
      recorded=${!var-${STUB_TIER-}}
      [[ -z $recorded ]] || printf '%s\n' "$recorded"
      exit
    fi
    var=STUB_MERGED_MAIN_$id
    recorded=${!var-${STUB_MERGED_MAIN-$MAIN_SHA}}
    [[ -z $recorded ]] || printf '%s\n' "$recorded" ;;
  "GET "*/check-runs*)
    fails_first RUNS
    echo "${STUB_RUNS-$DEFAULT_RUNS}" ;;
  "GET "*/issues/comments/*)
    # The comment a "User decision:" line links (#2315), as the gate's --jq prints it: its URL, then its body.
    [[ -n ${STUB_DECISION-} ]] || { echo "gh: Not Found (HTTP 404)" >&2; exit 1; }
    printf '%s\n' "$STUB_DECISION" ;;
  "GET "*/issues/*/labels*)
    # The closing issue's labels (#2258), as the gate's --jq prints them: one name a line.
    [[ ${STUB_ISSUE_LABELS_FAIL-0} == 1 ]] && { echo "gh: Not Found (HTTP 404)" >&2; exit 1; }
    printf '%s' "${STUB_ISSUE_LABELS-}" ;;
  "GET "*/issues/*/comments*)
    fails_first COMMENTS
    if [[ -n ${STUB_FIXTURE_COMMENTS-} ]]; then gh_fixture_jq "$STUB_FIXTURE_COMMENTS" "$jq"; exit; fi
    # What the gate's --jq prints: the first line of each comment by the login the filter selects, as JSON. The
    # comment is STUB_COMMENT (a body, possibly with a footer) by STUB_COMMENT_USER (default pkeppeler).
    user=${STUB_COMMENT_USER-pkeppeler}
    if [[ $jq == *"select(.user.login == \"$user\")"* ]]; then
      body=${STUB_COMMENT-review-passed ${STUB_SHA-abc123}}
      printf '"%s"\n' "${body%%$'\n'*}"
    fi ;;
  "GET "*/pulls\?base=*) [[ ${STUB_LIST_FAIL-0} == 1 ]] && exit 1; printf '%s' "${STUB_STACKED-}" ;; # open PR numbers whose base is the head branch
  "PATCH "*/pulls/*) [[ ${STUB_EDIT_FAIL-0} == 1 ]] && exit 1; exit 0 ;;
  "PUT "*/pulls/*/merge)
    touch "$LOG.merged"
    [[ -z ${STUB_MERGE_ERR-} ]] || echo "$STUB_MERGE_ERR" >&2
    exit "${STUB_MERGE_RC:-0}" ;;
  "POST "*/issues/*) exit 0 ;;
  "GET "*/compare/*)
    # The gate-sweep or cost-pair sha against the head (#1639, ADR 0124): STUB_COMPARE is GitHub's status,
    # STUB_COMPARE_FILES the files changed between them (space-separated, after the status), STUB_COMPARE_FAIL an
    # unreadable compare. STUB_FIXTURE_COMPARE is a whole answer, read by the gate's own --jq.
    [[ ${STUB_COMPARE_FAIL-0} == 1 ]] && { echo "gh: Not Found (HTTP 404)" >&2; exit 1; }
    if [[ -n ${STUB_FIXTURE_COMPARE-} ]]; then gh_fixture_jq "$STUB_FIXTURE_COMPARE" "$jq"; exit; fi
    # shellcheck disable=SC2086 # the list is split on purpose
    gh_fixture_jq <(command jq -n --arg status "${STUB_COMPARE-ahead}" \
      '{status: $status, files: [$ARGS.positional[] | {filename: .}]}' --args ${STUB_COMPARE_FILES-}) "$jq" ;;
  "GET "*/pulls/*)
    [[ ${STUB_VIEW_FAIL-0} == 1 ]] && exit 1
    if [[ -n ${STUB_FIXTURE_PR-} ]]; then gh_fixture_jq "$STUB_FIXTURE_PR" "$jq"; exit; fi
    case "$jq" in
      '.head.sha + " " + .head.ref') echo "${STUB_SHA-abc123} ${STUB_BRANCH-12-some-slug}" ;;
      .head.sha) echo "${STUB_SHA-abc123}" ;;
      # REST state is open/closed plus a merged flag. STUB_STATE keeps the words OPEN, CLOSED, MERGED.
      '"\(.merged) \(.state)"')
        st=${STUB_STATE-OPEN}
        [[ ! -e $LOG.merged ]] || st=${STUB_STATE_AFTER-MERGED}
        case "$st" in
          MERGED) echo "true closed" ;;
          CLOSED) echo "false closed" ;;
          *) echo "false open" ;;
        esac ;;
      .draft) [[ ${STUB_DRAFT_FAIL-0} == 1 ]] && exit 1; echo "${STUB_DRAFT-false}" ;;
      .head.ref) echo "${STUB_BRANCH-12-some-slug}" ;;
      .base.ref) [[ ${STUB_BASE_FAIL-0} == 1 ]] && exit 1; echo "${STUB_BASE-main}" ;;
      .title) echo "${STUB_TITLE-A title}" ;;
      *.body*)
        # The gate reads the body twice before the closing set is re-read: reads after those answer with
        # STUB_BODY_LATER, STUB_BODY_FAIL_AT=<n> fails the nth read.
        n=$(cat "$LOG.body" 2>/dev/null || echo 0)
        n=$((n + 1))
        echo "$n" >"$LOG.body"
        [[ ${STUB_BODY_FAIL_AT-0} == "$n" ]] && exit 1
        if [[ $n -le 2 ]]; then printf '%s\n' "${STUB_BODY-Closes #12}"; else printf '%s\n' "${STUB_BODY_LATER-${STUB_BODY-Closes #12}}"; fi ;;
      '.labels[].name')
        [[ ${STUB_LABELS_FAIL-0} == 1 ]] && exit 1
        echo "${STUB_LABELS-infra
review-passed}" ;;
      # REST: true, false, or null while GitHub computes it. gh prints a null as an empty line; the script asks
      # for tostring, so the stub prints the word.
      '.mergeable | tostring') echo "${STUB_MERGEABLE-true}" ;;
    esac ;;
  *) exit 1 ;;
esac
STUB

cat >"$work/bin/git" <<'STUB'
#!/usr/bin/env bash
echo "git $*" >>"$LOG"
case "$1" in
  fetch) [[ ${STUB_FETCH_FAIL-0} == 1 ]] && exit 1 ;;
  rev-parse)
    [[ ${STUB_REVPARSE_FAIL-0} == 1 ]] && exit 1
    [[ $* != *--is-shallow-repository* ]] || { echo "${STUB_SHALLOW-false}"; exit 0; }
    # The pass carry reads the fetched head and a commit's tree (#1568).
    [[ $* != *FETCH_HEAD* ]] || { echo "${STUB_FETCH_HEAD-}"; exit 0; }
    [[ $* != *'^{tree}'* ]] || { echo "${STUB_TREE-}"; exit 0; }
    # The cost check resolves a line's sha (#2797): it names itself.
    [[ $* != *'^{commit}' ]] || { sha=${*: -1}; echo "${sha%^*}"; exit 0; }
    echo "${STUB_MAIN_SHA-$MAIN_SHA}" ;;
  rev-list) printf '%s\n' "${STUB_REVLIST-}" ;; # the head's "<sha> <parent>..." line
  merge-tree) printf '%s\n' "${STUB_MTREE-}"; exit "${STUB_MTREE_RC:-0}" ;; # the tree git makes of the merge, or a conflict
  merge-base) exit "${STUB_MERGE_BASE_RC:-0}" ;; # a recorded sha that is (0) or is not (1) on origin/main
  diff) [[ ${STUB_DIFF_FAIL-0} == 1 ]] && exit 1; printf '%s' "${STUB_DIFF-}" ;; # files changed on main since the recorded sha
  ls-tree)
    [[ ${STUB_MAIN_ADRS_FAIL-0} == 1 ]] && exit 1
    printf '%s' "${STUB_MAIN_ADRS-docs/adr/0007-seven.md
docs/adr/0018-eighteen.md
}" ;;
  ls-remote)
    # The branch tip on origin: STUB_REMOTE_SHA, else the PR's head sha. STUB_LSREMOTE_FAIL=1 fails; empty prints no line.
    [[ ${STUB_LSREMOTE_FAIL-0} == 1 ]] && exit 1
    remote_sha=${STUB_REMOTE_SHA-${STUB_SHA-abc123}}
    [[ -z $remote_sha ]] || printf '%s\t%s\n' "$remote_sha" "$3" ;;
  remote) echo "${STUB_ORIGIN-git@github.com:pkeppeler/deepcharter.git}" ;;
  cat-file) [[ ${STUB_ROADMAP_PRESENT-1} == 1 ]] || exit 1 ;;
  worktree) if [[ $2 == add ]]; then mkdir -p "$4"; fi ;;
  -C)
    case "$3" in
      status) if [[ ${STUB_ROADMAP_CHANGED-0} == 1 ]]; then echo " M docs/ROADMAP.md"; fi ;;
      push)
        n=$(cat "$LOG.push" 2>/dev/null || echo 0)
        echo $((n + 1)) >"$LOG.push"
        [[ $n -ge ${STUB_PUSH_FAILS-0} ]] || exit 1 ;;
    esac ;;
esac
exit 0
STUB

cat >"$work/bin/uv" <<'STUB'
#!/usr/bin/env bash
# The closing-reference parser really runs (on the interpreter the real uv picks) and is not logged; everything else is the roadmap.
# `run --no-project --python <version> python` is what tools/py passes: the interpreter runs at once, without a uv start-up a call.
if [[ $* == *closing_refs.py* || $* == *merge_message.py* ]]; then exec "$REAL_PYTHON" "${@:6}"; fi
echo "uv $*" >>"$LOG"
exit "${STUB_ROADMAP_RC:-0}"
STUB
chmod +x "$work/bin/"*

# runs <name:id:state>...: fake check-run lines as the script's --jq prints them
# (name, start time, id, status, conclusion). state is a conclusion, or
# in_progress/queued for a run that has not finished. A higher id is a newer run.
runs() {
  local spec n i st id status concl
  for spec in "$@"; do
    IFS=: read -r n i st id <<<"$spec"
    status=completed
    concl=$st
    if [[ $st == in_progress || $st == queued ]]; then status=$st; concl=; fi
    printf '%s\t2026-01-01T00:00:%02dZ\t%s\t%s\t%s\n' "$n" "$i" "${id:-$i}" "$status" "$concl"
  done
}

# files <status:path[:previous]>...: fake PR file lines as the script's --jq prints
# them (status, path, previous path or empty), one per line.
files() {
  local spec status rest path previous
  for spec in "$@"; do
    status=${spec%%:*}
    rest=${spec#*:}
    path=${rest%%:*}
    previous=
    [[ $rest == *:* ]] && previous=${rest#*:}
    printf '%s\t%s\t%s\n' "$status" "$path" "$previous"
  done
}

# The production REQUIRED_CHECKS, so no case depends on its value: the default
# fake runs report each one as succeeding, plus an unrelated skipped one.
required=$(sed -n 's/^REQUIRED_CHECKS=(\(.*\))$/\1/p' "$tools/lib/ci-gate.sh")
[[ -n $required ]] || { echo "cannot read REQUIRED_CHECKS from $tools/lib/ci-gate.sh" >&2; exit 1; }
# The client suite is `client-gametest-shard <i>` jobs plus the aggregate `client-gametest` (#1079).
cg_pass_specs=("client-gametest:3:success" "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:success")
default_specs=(docs:1:skipped "${cg_pass_specs[@]}")
skipped_required_specs=(docs:1:skipped)
required_pass_specs=()
for name in $required; do
  default_specs+=("$name:2:success")
  required_pass_specs+=("$name:2:success")
  skipped_required_specs+=("$name:2:skipped")
done
DEFAULT_RUNS=$(runs "${default_specs[@]}")
export DEFAULT_RUNS

cases=0
failures=0
out=""
rc=0

pass() { cases=$((cases + 1)); echo "ok   $1"; }
fail() { cases=$((cases + 1)); failures=$((failures + 1)); echo "FAIL $1"; }

reset() { rm -f "$LOG" "$LOG".{merged,push,body,message,title,RUNS,ANN,FILES,COMMENTS}; : >"$LOG"; }

# run_script [VAR=value ...]: run $SCRIPT (default merge-pr.sh, as --direct: the merge through GitHub's endpoint, #1567)
# on PR 7 with stub env overrides.
run_script() {
  local flag=(--direct)
  reset
  rc=0
  [[ ${SCRIPT-} != "$mark" ]] || flag=()
  out=$(env "$@" PATH="$work/bin:$PATH" bash "${SCRIPT:-$script}" ${flag[@]+"${flag[@]}"} 7 2>&1) || rc=$?
}

# The pattern is one log line: grep -F splits a multi-line pattern into several, and an empty one matches any blank line.
logged() {
  [[ $2 != *$'\n'* ]] || { echo "logged: the pattern for '$1' has a newline; match one line" >&2; exit 1; }
  if grep -qxF -- "$2" "$LOG"; then pass "$1"; else fail "$1 (missing: $2)"; fi
}
not_logged() { if grep -q -- "$2" "$LOG"; then fail "$1 (found: $2)"; else pass "$1"; fi; }
exited() { if [[ $rc -eq $2 ]]; then pass "$1"; else fail "$1 (rc=$rc, wanted $2: $out)"; fi; }
printed() { if [[ $out == *"$2"* ]]; then pass "$1"; else fail "$1 (out: $out)"; fi; }
count() { # <name> <grep pattern> <expected count>
  local n
  n=$(grep -c -- "$2" "$LOG" || true)
  if [[ $n -eq $3 ]]; then pass "$1"; else fail "$1 (got $n, wanted $3)"; fi
}

# refusal <name> <expected message> [VAR=value ...]
refusal() {
  local name=$1 msg=$2
  shift 2
  run_script "$@"
  if [[ $rc -ne 0 && $out == *"$msg"* ]] \
    && ! grep -qE '^gh api -X PUT|^git worktree|push' "$LOG"; then
    pass "$name"
  else
    fail "$name (rc=$rc out=$out)"
  fi
}

# run_check [VAR=value ...]: run `merge-pr.sh --check 7`.
run_check() {
  reset
  rc=0
  out=$(env "$@" PATH="$work/bin:$PATH" bash "$script" --check 7 2>&1) || rc=$?
}

# last_line_is NAME TEXT: the output's last line is exactly TEXT.
last_line_is() { local last=${out##*$'\n'}; if [[ $last == "$2" ]]; then pass "$1"; else fail "$1 (got: $last)"; fi; }

wt() { grep -o '[^ ]*/wt' "$LOG" | head -1; }

# The merge is one REST call pinned to the head sha, with the repo's squash subject "<title> (#n)" and the body.
merge_prefix="gh api -X PUT repos/pkeppeler/deepcharter/pulls/7/merge -f merge_method=squash -f sha=abc123 -f commit_title=A title (#7) -f commit_message="
merge_line="${merge_prefix}Closes #12"
merged_via_rest() { if grep -qF -- "$merge_prefix" "$LOG"; then pass "$1"; else fail "$1 (no merge request with the pinned sha and title)"; fi; }

# What cases of more than one file use: a newline, the labels of a PR with no demo, and the stale-base refusal's advice.
nl=$'\n'
nodemo_labels="infra${nl}review-passed${nl}no-demo"
stale_hint="by re-running the whole runs holding the head's newest non-skipped build, tool-tests and client-gametest jobs [stale-base]"

# finish: the file's last line; its count, and its exit status.
finish() {
  echo
  echo "$cases cases, $failures failed"
  [[ $failures -eq 0 ]]
}
