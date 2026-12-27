#!/usr/bin/env bash
# Tests tools/merge-pr.sh and tools/mark-review-passed.sh with stub
# gh/git/uv executables on PATH.
# Usage: tools/tests/merge-pr.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
script=$tools/merge-pr.sh
mark=$tools/mark-review-passed.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
export LOG="$work/calls.log"
REAL_PATH=$PATH
export REAL_PATH
# The gh stubs run the script's own --jq over a recorded response when STUB_FIXTURE_PR / STUB_FIXTURE_COMMENTS name one.
FIXTURES=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/fixtures/gh-rest
FIXTURE_LIB=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib/gh-fixture.sh
export FIXTURE_LIB
# The origin/main sha the stubs report, and the sha every deciding run records unless a case says otherwise.
MAIN_SHA=$(printf 'a%.0s' {1..40})
export MAIN_SHA
# gh_list (tools/lib/gh-rest.sh) retries a transient failure without sleeping here.
export GH_LIST_SLEEP=0
OLD_MAIN=$(printf 'b%.0s' {1..40})
# shellcheck source=lib/gh-fixture.sh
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
# The closing-reference parser really runs (through the real uv) and is not logged; everything else is the roadmap.
if [[ $* == *closing_refs.py* || $* == *merge_message.py* ]]; then PATH=$REAL_PATH exec uv "$@"; fi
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

# --- the production jq filters over recorded REST responses ---
# STUB_FIXTURE_PR / STUB_FIXTURE_COMMENTS: the stub evaluates the script's own --jq on a file from
# tools/tests/fixtures/gh-rest (README.md there says which files are recorded and which hand-edited). Needs jq.
if gh_fixture_available; then
  open_pr=$FIXTURES/pulls-open.json
  fx_sha=$(jq -r .head.sha "$FIXTURES/pulls-merged.json")
  fx_pr() { echo "STUB_FIXTURE_PR=$FIXTURES/$1"; }
  fx_comments() { echo "STUB_FIXTURE_COMMENTS=$FIXTURES/$1"; }
  refusal "fixture: a recorded merged PR is MERGED" "(state: MERGED)" "$(fx_pr pulls-merged.json)"
  refusal "fixture: a recorded open PR passes the state read" "lacks the review-passed label" "$(fx_pr pulls-open.json)"
  reviewed=pulls-open-reviewed
  refusal "fixture: mergeable null is UNKNOWN" "(mergeable: UNKNOWN)" "$(fx_pr $reviewed.mergeable-null.hand-edited.json)" \
    "$(fx_comments issue-comments.json)" "STUB_SHA=$fx_sha"
  refusal "fixture: mergeable false is CONFLICTING" "(mergeable: CONFLICTING)" "$(fx_pr $reviewed.mergeable-false.hand-edited.json)" \
    "$(fx_comments issue-comments.json)" "STUB_SHA=$fx_sha"
  refusal "fixture: a foreign login's review-passed comment does not count" "has no 'review-passed $fx_sha' comment" \
    "$(fx_pr $reviewed.hand-edited.json)" "$(fx_comments issue-comments.foreign-login.hand-edited.json)" "STUB_SHA=$fx_sha"
  run_script "$(fx_pr $reviewed.hand-edited.json)" "$(fx_comments issue-comments.json)" "STUB_SHA=$fx_sha"
  exited "fixture: the recorded comment with its proxy footer passes the gate" 0
  fx_title=$(jq -r .title "$open_pr")
  fx_body_first=$(jq -r '.body | split("\n")[0]' "$open_pr")
  logged "fixture: the merge is pinned to the recorded head sha and sends its title and the body's first line" \
    "gh api -X PUT repos/pkeppeler/deepcharter/pulls/7/merge -f merge_method=squash -f sha=$fx_sha -f commit_title=$fx_title (#7) -f commit_message=$fx_body_first"
  open_sha=$(jq -r .head.sha "$open_pr")
  SCRIPT=$mark run_script "$(fx_pr pulls-open.json)" "STUB_SHA=$open_sha"
  exited "fixture: mark reads the head sha and ref from the recorded PR" 0
  logged "fixture: mark comments on the recorded head sha" "gh api -X POST repos/pkeppeler/deepcharter/issues/7/comments -f body=review-passed $open_sha"
else
  echo "SKIP fixture cases (no jq: tools/tests/lib/gh-fixture.sh needs it; CI runs them)"
fi

refusal "closed PR" "REFUSED: PR #7 is not open" STUB_STATE=CLOSED
refusal "merged PR" "REFUSED: PR #7 is not open" STUB_STATE=MERGED
refusal "draft PR" "REFUSED: PR #7 is a draft" STUB_DRAFT=true
# Closing set: REST has no closingIssuesReferences, so the gate reads the body for closing keywords
# (STUB_BODY in the stub). It must be exactly {this repo's branch issue}. The default stub is branch
# 12-some-slug with the body "Closes #12".
mismatch="but branch 12-some-slug is for issue #12 only"
me=pkeppeler/deepcharter
nl=$'\n'
refusal "closes another issue" "$mismatch" "STUB_BODY=Closes #13"
refusal "no closing reference" "has no closing reference (put 'Closes #12' in the body)" "STUB_BODY=No keyword here, see #12."
refusal "closing set changes before the merge" "closing set changed during the gate (was #12, now #12 #13); re-run" \
  "STUB_BODY_LATER=Closes #12${nl}Closes #13"
refusal "closing set emptied before the merge" "closing set changed during the gate (was #12, now empty)" STUB_BODY_LATER=
refusal "closes branch issue and another" "closes #12 #13 but branch 12-some-slug is for issue #12 only (the closing set must be exactly {#12}): mention any other issue in prose, not after a closing keyword, and close it by hand after the merge" \
  "STUB_BODY=Closes #12${nl}Closes #13"
refusal "closes two others" "closes #13 #14 but" "STUB_BODY=Closes #13${nl}Closes #14"
refusal "closes the same number in another repo" "closes owner/repo#12 but" "STUB_BODY=Closes owner/repo#12"
refusal "closes branch issue and another repo's" "closes #12 owner/repo#54 but" "STUB_BODY=Closes #12${nl}Closes owner/repo#54"
refusal "closing references unreadable" "has no readable closing references" STUB_BODY_FAIL_AT=2
refusal "body unreadable" "has no readable body" STUB_BODY_FAIL_AT=1
# GitHub closes only for a PR into the default branch.
refusal "base other than main" "REFUSED: PR #7 targets 'release', not main" STUB_BASE=release
refusal "base unreadable" "has no readable base branch" STUB_BASE_FAIL=1
refusal "branch without issue number" "has head branch 'main-fix', not <issue>-<slug>" STUB_BRANCH=main-fix
refusal "branch number without slug" "not <issue>-<slug>" STUB_BRANCH=12
# A Renovate branch names the replacement-PR route: Renovate rewrites its own body, so the gate
# cannot hold on it (#758).
refusal "renovate branch names the replacement route" "push Renovate's commits to <issue>-<slug>" STUB_BRANCH=renovate/foo-1.x
# GitHub's keywords, in any case, with an optional colon, and the issue URL form, all count.
for body in "Fixes #12" "resolved #12" "CLOSED: #12" "Closes https://github.com/$me/issues/12" "Closes $me#12" "Summary${nl}${nl}Resolves #12${nl}${nl}More text."; do
  run_script "STUB_BODY=$body"
  exited "closing form [${body//$'\n'/ }] merges" 0
done
# GitHub links nothing from code or comments, so the gate reads none.
refusal "keyword in a fenced block does not count" "has no closing reference" "STUB_BODY=\`\`\`${nl}Closes #12${nl}\`\`\`"
refusal "keyword in an HTML comment does not count" "has no closing reference" "STUB_BODY=<!-- Closes #12 -->"
# A bare '#N' with no keyword is not a closing reference.
refusal "issue number without a keyword does not count" "has no closing reference" "STUB_BODY=Part of #12"
# Known limit of reading the body ourselves: prose such as "the same fix #252 verified" holds a keyword.
refusal "keyword in prose counts as a closing reference" "closes #12 #252 but" \
  "STUB_BODY=Closes #12${nl}Uses the same fix #252 verified."
logged "closing references read from the PR body" 'gh api repos/pkeppeler/deepcharter/pulls/7 --jq .body // ""'
run_script
exited "matching closing reference is merged" 0
logged "matching close merge invocation" "$merge_line"
count "merge sends the title and body from the PR" "^gh api -X PUT .*commit_title=A title (#7) -f commit_message=Closes #12\$" 1

# REST mappings: state is open/closed plus a merged flag, and mergeable null means GitHub is still computing it.
refusal "closed PR is reported with its state" "(state: CLOSED)" STUB_STATE=CLOSED
refusal "merged PR is detected from the merged flag" "(state: MERGED)" STUB_STATE=MERGED
refusal "mergeable null is the UNKNOWN wait path" "is not mergeable (mergeable: UNKNOWN)" STUB_MERGEABLE=null
refusal "mergeable false is a conflict" "(mergeable: CONFLICTING); merge origin/main into the branch" STUB_MERGEABLE=false
refusal "stale-base refusal carries the stable marker" "[stale-base]" "STUB_MERGED_MAIN=$OLD_MAIN" STUB_DIFF=src/A.java

# ADR numbers: a PR may not ADD docs/adr/NNNN-*.md when NNNN is already on
# origin/main (any slug). Main's default ADRs are 0007 and 0018; next free is 0019.
adr_msg="adds docs/adr/0007-new-slug.md but ADR 0007 already exists on origin/main (docs/adr/0007-seven.md); the next free number is 0019"
refusal "ADR number clash" "$adr_msg" "STUB_FILES=$(files added:docs/adr/0007-new-slug.md)"
refusal "ADR clash beside other files" "ADR 0007 already exists" \
  "STUB_FILES=$(files modified:README.md added:docs/adr/0007-new-slug.md)"
refusal "ADR rename to a number held by a different ADR" "ADR 0007 already exists" \
  "STUB_FILES=$(files renamed:docs/adr/0007-new-slug.md:docs/adr/0018-eighteen.md)"
refusal "two added ADRs with one new number" "adds docs/adr/0019-b.md but also adds docs/adr/0019-a.md with ADR 0019" \
  "STUB_FILES=$(files added:docs/adr/0019-a.md added:docs/adr/0019-b.md)"
run_script "STUB_FILES=$(files renamed:docs/adr/0018-renamed.md:docs/adr/0018-eighteen.md)"
exited "same-number ADR rename merges" 0
run_script "STUB_FILES=$(files removed:docs/adr/0018-eighteen.md added:docs/adr/0018-new.md)"
exited "removed ADR and added ADR of the same number merges" 0
refusal "next free number counts the PR's own ADRs" "the next free number is 0021" \
  "STUB_FILES=$(files added:docs/adr/0020-mine.md added:docs/adr/0007-new-slug.md)"
refusal "ADR file list unreadable" "could not read its changed files: gh exited nonzero with no error text" \
  STUB_FILES_FAILS=1 STUB_FILES_ERR=
refusal "changed files failing on a later page refuse" "could not read its changed files: gh: Server Error (HTTP 500)" \
  STUB_FILES_FAILS=3 "STUB_FILES_PAGE1=$(files modified:docs/a.md)" "STUB_FILES_ERR=gh: Server Error (HTTP 500)"
run_script STUB_FILES_FAILS=1 "STUB_FILES=$(files modified:docs/a.md modified:src/main/java/A.java)"
printed "changed files read after a 502 decide on the full list" "changes in-game code (src/main/java/A.java) with no demo"
count "the failed changed-files listing was read again" "/pulls/7/files" 2
refusal "origin/main fetch fails" "could not read origin/main (fetch failed)" STUB_FETCH_FAIL=1
refusal "origin/main ADR list unreadable" "could not read the ADR list on origin/main" STUB_MAIN_ADRS_FAIL=1
refusal "origin/main ADR list empty" "could not read the ADR list on origin/main" STUB_MAIN_ADRS=
run_script "STUB_FILES=$(files added:docs/adr/0019-free.md)"
exited "new ADR with a free number merges" 0
merged_via_rest "ADR merge invocation"
logged "ADR list read from origin/main" "git ls-tree --name-only origin/main docs/adr/"
run_script "STUB_FILES=$(files added:README.md modified:tools/merge-pr.sh)"
exited "PR with no ADR merges" 0
run_script STUB_FILES=
exited "PR with no files merges" 0
run_script "STUB_FILES=$(files added:docs/adr/README.md added:docs/adr/0007-seven.md.bak added:docs/adr/sub/0007-x.md)"
exited "non-ADR files under docs/adr merge" 0
run_script "STUB_FILES=$(files modified:docs/adr/0007-seven.md removed:docs/adr/0018-eighteen.md)"
exited "PR modifying or removing an existing ADR merges" 0

# Demo gate: in-game code (src/main/, src/client/, src/lang/) needs the `demo` label plus an
# embedded pr-media/7/ image, or the `no-demo` label plus a `No demo:` line.
# Embedded pr-media needs the `demo` label. Default labels: infra, review-passed.
game=$(files modified:src/main/java/Foo.java)
gif="Closes #12${nl}![demo](https://github.com/pkeppeler/deepcharter/blob/pr-media/7/run.gif?raw=true)"
png="Closes #12${nl}![shot](https://github.com/pkeppeler/deepcharter/blob/pr-media/7/shot.png?raw=true)"
demo_labels="infra${nl}review-passed${nl}demo"
nodemo_labels="infra${nl}review-passed${nl}no-demo"
refusal "in-game change with no demo" "changes in-game code (src/main/java/Foo.java) with no demo" "STUB_FILES=$game"
refusal "refusal names the recorder" "tools/record-evidence.sh" "STUB_FILES=$game"
refusal "refusal names the no-demo fix" "label it 'no-demo' and add a body line 'No demo: <reason>'" "STUB_FILES=$game"
refusal "client change with no demo" "changes in-game code (src/client/java/Bar.java)" \
  "STUB_FILES=$(files modified:README.md added:src/client/java/Bar.java)"
refusal "assets change with no demo" "changes in-game code (src/main/resources/assets/x/lang/en_us.json)" \
  "STUB_FILES=$(files modified:src/main/resources/assets/x/lang/en_us.json)"
refusal "lang fragment change with no demo" "changes in-game code (src/lang/en_us/x.json)" \
  "STUB_FILES=$(files modified:src/lang/en_us/x.json)"
refusal "no-demo reason empty under CRLF" "no 'No demo: <reason>' line" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" \
  "STUB_BODY=Closes #12"$'\r'"${nl}No demo:"$'\r'
refusal "rename out of in-game code with no demo" "changes in-game code" \
  "STUB_FILES=$(files renamed:docs/Foo.java:src/main/java/Foo.java)"
refusal "demo label without media" "label but its body embeds no pr-media/7/" "STUB_FILES=$game" "STUB_LABELS=$demo_labels"
refusal "demo label with other PR's media" "embeds no pr-media/7/" "STUB_FILES=$game" "STUB_LABELS=$demo_labels" \
  "STUB_BODY=Closes #12${nl}pr-media/8/run.gif"
refusal "demo label with non-image media" "embeds no pr-media/7/" "STUB_FILES=$game" "STUB_LABELS=$demo_labels" \
  "STUB_BODY=Closes #12${nl}pr-media/7/run.mp4"
refusal "no-demo label without a reason line" "no 'No demo: <reason>' line" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels"
refusal "no-demo reason line is empty" "no 'No demo: <reason>' line" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" \
  "STUB_BODY=Closes #12${nl}No demo:   "
refusal "no-demo reason not at line start" "no 'No demo: <reason>' line" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" \
  "STUB_BODY=Closes #12${nl}- No demo: tooling only"
refusal "both demo and no-demo labels" "both the 'demo' and 'no-demo' labels" "STUB_FILES=$game" \
  "STUB_LABELS=$demo_labels${nl}no-demo" "STUB_BODY=$gif${nl}No demo: x"
refusal "media without the demo label" "links or embeds pr-media media but lacks the 'demo' label" "STUB_BODY=$gif"
refusal "media without the demo label on in-game change" "links or embeds pr-media media but lacks the 'demo' label" \
  "STUB_BODY=$png" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels"
refusal "demo label lookalike does not count" "with no demo" "STUB_FILES=$game" "STUB_LABELS=infra${nl}review-passed${nl}demos"
refusal "labels unreadable" "has no readable labels" "STUB_FILES=$game" STUB_LABELS_FAIL=1
run_script "STUB_FILES=$game" "STUB_LABELS=$demo_labels" "STUB_BODY=$gif"
exited "in-game change with demo label and gif merges" 0
merged_via_rest "demo merge invocation"
run_script "STUB_FILES=$game" "STUB_LABELS=$demo_labels" "STUB_BODY=$png"
exited "in-game change with demo label and png merges" 0
run_script "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" "STUB_BODY=Closes #12${nl}No demo: logic only, nothing visible."
exited "in-game change with no-demo reason merges" 0
run_script "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" "STUB_BODY=Closes #12"$'\r'"${nl}No demo: logic only"$'\r'
exited "no-demo reason line with CRLF merges" 0
run_script "STUB_FILES=$(files modified:src/client/java/Bar.java)" "STUB_LABELS=$demo_labels" "STUB_BODY=$gif"
exited "client change with demo merges" 0
run_script "STUB_LABELS=$demo_labels" "STUB_BODY=$gif"
exited "non-game PR with demo label and media merges" 0
run_script "STUB_FILES=$(files modified:tools/merge-pr.sh added:src/test/java/T.java added:src/mainly/x.java)"
exited "non-game files need no demo" 0

# Client-suite gate: when the changed paths (a rename's old path too) or the `gameplay` label make
# tools/ci-client-needed.sh print true, `client-gametest` needs a non-skipped passing run on the head sha.
client_msg="changes game code or is labelled gameplay but has no passing client-gametest run"
cg_labels="infra${nl}review-passed${nl}no-demo"
cg_body="Closes #12${nl}No demo: x"
# client_args <runs> <files> [labels]: the STUB_* arguments shared by the client-gate cases.
client_args() { client_vars=("STUB_RUNS=$1" "STUB_FILES=$2" "STUB_LABELS=${3-$cg_labels}" "STUB_BODY=$cg_body"); }
docs_files=$(files modified:README.md added:tools/x.sh)
client_args "$(runs "${required_pass_specs[@]}")" "$game"
refusal "game path, no client run" "$client_msg" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:skipped)" "$game"
refusal "game path, client run only skipped" "$client_msg" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:failure)" "$game"
refusal "game path, client run failed" "client-gametest (newest non-skipped run: failure)" "${client_vars[@]}"
# A failed shard refuses by name, even when the aggregate is absent or passed.
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:failure")" "$game"
refusal "game path, one shard failed" "client-gametest-shard 2 (newest non-skipped run: failure)" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:cancelled")" "$game"
refusal "game path, one shard cancelled, no aggregate" "client-gametest-shard 2 (newest non-skipped run: cancelled)" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:in_progress")" "$game"
refusal "game path, one shard still running" "client-gametest-shard 2 (newest non-skipped run: in_progress)" "${client_vars[@]}"
# [client-only] (#1451; conditions in merge-pr.sh's header).
# client_only <name> <expect: yes|no> <runs>: refuses either way; the marker is there exactly when expected.
client_only() {
  client_args "$3" "$game"
  run_script "${client_vars[@]}"
  if [[ $rc -ne 0 && $out == *"REFUSED:"* && ( ($2 == yes && $out == *"[client-only]"*) || ($2 == no && $out != *"[client-only]"*) ) ]]; then
    pass "$1"
  else
    fail "$1 (rc=$rc out=$out)"
  fi
}
client_only "client-only: a failed shard and aggregate carry the marker" yes \
  "$(runs "${required_pass_specs[@]}" client-gametest:3:failure "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:failure")"
printed "client-only: the refusal still names the first failed check" "not passing: client-gametest (newest non-skipped run: failure)"
printed "client-only: the refusal says to re-run the whole run" "re-run the whole Client tests run"
client_only "client-only: a timed-out shard carries the marker" yes \
  "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:5:timed_out")"
client_only "client-only: a cancelled aggregate carries the marker" yes "$(runs "${required_pass_specs[@]}" client-gametest:3:cancelled)"
client_only "client-only: a shard still running has no marker" no \
  "$(runs "${required_pass_specs[@]}" client-gametest:3:failure "client-gametest-shard 2:6:in_progress")"
client_only "client-only: a failed build beside a failed shard has no marker" no \
  "$(runs build:2:failure tool-tests:2:success client-gametest:3:failure "client-gametest-shard 1:5:failure")"
printed "client-only: a failed build is named" "not passing: build (newest non-skipped run: failure)"
client_only "client-only: failed tool-tests beside a failed aggregate has no marker" no \
  "$(runs build:2:success tool-tests:2:failure client-gametest:3:failure)"
client_only "client-only: a skipped required check beside a failed aggregate has no marker" no \
  "$(runs build:2:success tool-tests:2:skipped client-gametest:3:failure)"
client_only "client-only: another failed check beside a failed shard has no marker" no \
  "$(runs "${required_pass_specs[@]}" lint:4:failure "client-gametest-shard 1:5:failure")"
client_only "client-only: a failed stalls job beside a failed shard does not hide the marker" yes \
  "$(runs "${required_pass_specs[@]}" client-gametest:3:failure "client-gametest-shard 1:5:failure" client-gametest-stalls:6:failure)"
client_only "client-only: a lookalike name has no marker" no \
  "$(runs "${required_pass_specs[@]}" client-gametest-extra:4:failure)"
# Only the shard template is dropped: another template-named check that failed still refuses.
# shellcheck disable=SC2016 # a literal template, not an expansion
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}" 'other-job ${{ matrix.x }}:7:failure')" "$game"
# shellcheck disable=SC2016 # a literal template, not an expansion
refusal "game path, a different template-named check failed" 'other-job ${{ matrix.x }} (newest non-skipped run: failure)' "${client_vars[@]}"
# A cancelled matrix job that never started keeps its template name; it must not refuse a passing suite.
# shellcheck disable=SC2016 # a literal template, not an expansion
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}" 'client-gametest-shard ${{ matrix.shard }}:7:cancelled')" "$game"
run_script "${client_vars[@]}"
exited "game path, passing shards beside a never-started cancelled matrix job merges" 0
# A stalled shard's second try runs under the first one's name in the same run (#2670, ADR 0303): its pass takes the place of the red one.
for first in failure cancelled; do
  client_args "$(runs "${required_pass_specs[@]}" client-gametest:9:success "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:$first" \
    client-gametest-stalls:7:success "client-gametest-shard 2:8:success")" "$game"
  run_script "${client_vars[@]}"
  exited "game path, a stalled shard ($first) whose second try passed merges" 0
  client_args "$(runs "${required_pass_specs[@]}" client-gametest:9:failure "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:$first" \
    client-gametest-stalls:7:success "client-gametest-shard 2:8:failure")" "$game"
  refusal "game path, a stalled shard ($first) whose second try failed" "[client-only]" "${client_vars[@]}"
done
# A red stalls job of the first attempt does not outlive a green re-run of the whole run, which skips it.
client_args "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:4:failure" client-gametest-stalls:5:failure client-gametest:6:failure \
  "client-gametest-shard 1:7:success" client-gametest-stalls:8:skipped client-gametest:9:success)" "$game"
run_script "${client_vars[@]}"
exited "game path, a green re-run after a red stalls job merges" 0
# A PR-tier run can select no client class: no shard runs, and the aggregate's notice is the record.
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success)" "$game"
run_check STUB_TIER_3=pr "${client_vars[@]}"
exited "game path, a PR-tier aggregate with no shard passes --check" 0
logged "shardless client-gametest run's annotations read" "gh api repos/pkeppeler/deepcharter/check-runs/3/annotations?per_page=100 --paginate --jq .[] | select(.title == \"merged-main\") | .message"
refusal "aggregate passed, no shard and no notice" "client-gametest run 3 recorded no merged main sha" STUB_TIER_3=pr "STUB_MERGED_MAIN_3=" "${client_vars[@]}"
refusal "shardless aggregate merged an older main" "client-gametest run 3 merged main" STUB_TIER_3=pr "STUB_MERGED_MAIN_3=$OLD_MAIN" "STUB_DIFF=src/A.java" "${client_vars[@]}"
refusal "a PR-tier aggregate with no shard is not landable" "[pr-tier]" STUB_TIER_3=pr "${client_vars[@]}"
refusal "a full-tier aggregate with no shard run" "client-gametest passed but no client-gametest-shard run did" "${client_vars[@]}"
# A passing shard's own notice is read, so the aggregate's is not.
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}")" "$game"
run_script "STUB_MERGED_MAIN_3=$OLD_MAIN" "STUB_DIFF=src/A.java" "${client_vars[@]}"
exited "aggregate with a notice plus passing shards merges on the shards' notices" 0
# A never-started template shard is no passing shard.
# shellcheck disable=SC2016 # a literal template, not an expansion
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success 'client-gametest-shard ${{ matrix.shard }}:7:cancelled')" "$game"
refusal "aggregate with a notice beside only a template shard" "client-gametest passed but no client-gametest-shard run did" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success "client-gametest-shard 1:5:failure")" "$game"
refusal "aggregate with a notice beside a failed shard" "client-gametest-shard 1 (newest non-skipped run: failure)" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success "client-gametest-shard 1:5:skipped")" "$game"
refusal "aggregate with a notice beside only a skipped shard" "client-gametest passed but no client-gametest-shard run did" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:success")" "$game"
refusal "game path, shards passed but the aggregate never ran" "$client_msg" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}" client-gametest:4:skipped)" "$game"
run_script "${client_vars[@]}"
exited "game path, client passed then skipped later merges" 0
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:skipped "client-gametest-shard 1:5:skipped")" "$docs_files"
run_script "${client_vars[@]}"
exited "docs/tools-only, client skipped merges" 0
client_args "$(runs "${required_pass_specs[@]}")" "$docs_files"
run_script "${client_vars[@]}"
exited "docs/tools-only, no client run merges" 0
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}")" "$(files modified:README.md)" "$cg_labels${nl}gameplay"
run_script "${client_vars[@]}" "STUB_BODY=$cg_body${nl}No map change: x"
exited "gameplay label, client passed merges" 0
client_args "$(runs "${required_pass_specs[@]}")" "$(files modified:README.md)" "$cg_labels${nl}gameplay"
refusal "gameplay label, no client run" "$client_msg" "${client_vars[@]}" "STUB_BODY=$cg_body${nl}No map change: x"
client_args "$(runs "${required_pass_specs[@]}")" "$(files renamed:docs/Foo.java:src/main/java/Foo.java)"
refusal "rename into game path, no client run" "$client_msg" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}")" "$(files renamed:docs/Foo.java:src/main/java/Foo.java | awk -F'\t' -v OFS='\t' '{print $1, $3, $2}')"
refusal "rename out of game path, no client run" "$client_msg" "${client_vars[@]}"

# Map gate (#510): a `gameplay` PR must change docs/feature-map/map.json or carry a `No map change: <reason>` body line.
gameplay_labels="infra${nl}review-passed${nl}gameplay"
refusal "gameplay PR with no map change" "does not change docs/feature-map/map.json" "STUB_LABELS=$gameplay_labels"
refusal "refusal names the skill and the escape" "or add a body line 'No map change: <reason>'" "STUB_LABELS=$gameplay_labels"
refusal "generated map files alone are not a map change" "does not change docs/feature-map/map.json" "STUB_LABELS=$gameplay_labels" \
  "STUB_FILES=$(files modified:docs/FEATURE-MAP.md modified:docs/feature-map/index.html)"
refusal "no-map-change reason empty" "does not change docs/feature-map/map.json" "STUB_LABELS=$gameplay_labels" "STUB_BODY=Closes #12${nl}No map change:   "
refusal "no-map-change reason not at line start" "does not change docs/feature-map/map.json" "STUB_LABELS=$gameplay_labels" \
  "STUB_BODY=Closes #12${nl}- No map change: tooling only"
run_script "STUB_LABELS=$gameplay_labels" "STUB_FILES=$(files modified:docs/feature-map/map.json)"
exited "gameplay PR that changes the map merges" 0
run_script "STUB_LABELS=$gameplay_labels" "STUB_BODY=Closes #12${nl}No map change: a tuning number, no new feature."
exited "gameplay PR with a no-map-change reason merges" 0
run_script "STUB_LABELS=$gameplay_labels" "STUB_BODY=Closes #12"$'\r'"${nl}No map change: tuning"$'\r'
exited "no-map-change reason line with CRLF merges" 0
run_script "STUB_LABELS=infra${nl}review-passed${nl}gameplays"
exited "gameplay label lookalike needs no map change" 0
run_script "STUB_FILES=$(files modified:README.md)"
exited "PR without the gameplay label needs no map change" 0

# Stale-node gate (#510): a map node that cites the PR's issue or the PR must be built at the PR head.
stale=$'retained-kill\tin-progress\t#12'
refusal "node citing the closed issue is not built" "the feature map node 'retained-kill' citing #12, which this PR closes or is, but the node is still in-progress" "STUB_MAP_STALE=$stale"
refusal "stale-node refusal names the escape" "or add a body line 'No map change: <reason>'" "STUB_MAP_STALE=$stale"
refusal "node citing the PR itself is not built" "citing #7" "STUB_MAP_STALE=$(printf 'scanner-t1\tplanned\t#7')"
refusal "map unreadable at the PR head" "has no readable docs/feature-map/map.json" STUB_MAP_FAIL=500
run_script "STUB_MAP_STALE=$stale" "STUB_BODY=Closes #12${nl}No map change: the node is flipped in a follow-up."
exited "no-map-change line skips the stale-node check" 0
run_script "STUB_MAP_STALE="
exited "no stale node merges" 0
run_script STUB_MAP_FAIL=404
exited "branch with no map at its head merges" 0

refusal "missing label" "REFUSED: PR #7 lacks the review-passed label" STUB_LABELS=infra
refusal "no labels at all" "REFUSED: PR #7 lacks the review-passed label" STUB_LABELS=
refusal "similar label only" "REFUSED: PR #7 lacks the review-passed label" STUB_LABELS=review-passed-ish
refusal "no review marker" "has no 'review-passed abc123' comment" STUB_COMMENT=
# The cloud proxy appends a footer to every comment it posts: the first line is the marker. Only the trusted account counts.
footer=$'\n\n---\n_Generated by [Claude Code](https://claude.ai/code)_'
run_script "STUB_COMMENT=review-passed abc123$footer"
exited "marker with the proxy footer passes" 0
refusal "footer after a different sha" "has no 'review-passed abc123' comment" "STUB_COMMENT=review-passed 999999$footer"
refusal "marker on the second line only" "has no 'review-passed abc123' comment" "STUB_COMMENT=hello${nl}review-passed abc123"
refusal "exact marker from another login" "has no 'review-passed abc123' comment" STUB_COMMENT_USER=someone-else
run_check STUB_COMMENT_USER=someone-else
printed "check reports the pass as missing for another login" "review-passed: no"
refusal "stale review marker" "has no 'review-passed abc123' comment" STUB_COMMENT="review-passed 999999"
refusal "marker with extra text" "has no 'review-passed abc123' comment" "STUB_COMMENT=review-passed abc123 please"
refusal "zero checks" "REFUSED: PR #7 has no checks reported" STUB_RUNS=
refusal "pending check" "REFUSED: PR #7 has a check that is not passing: lint (newest non-skipped run: in_progress)" \
  "STUB_RUNS=$(runs build:1:success lint:2:in_progress)"
refusal "queued check" "(newest non-skipped run: queued)" "STUB_RUNS=$(runs build:1:success lint:2:queued)"
refusal "failing check" "(newest non-skipped run: failure)" "STUB_RUNS=$(runs build:1:success lint:2:failure)"
refusal "cancelled check" "(newest non-skipped run: cancelled)" "STUB_RUNS=$(runs build:1:cancelled lint:2:success)"
refusal "timed out check" "(newest non-skipped run: timed_out)" "STUB_RUNS=$(runs lint:1:timed_out)"
refusal "action required check" "(newest non-skipped run: action_required)" "STUB_RUNS=$(runs lint:1:action_required)"
refusal "stale check" "(newest non-skipped run: stale)" "STUB_RUNS=$(runs lint:1:stale)"

# Same-name runs: a later skipped run (a label event) must not hide a real result.
refusal "failed run then newer skipped run" "lint (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs lint:1:failure lint:2:skipped)"
refusal "in-progress run then newer skipped run" "lint (newest non-skipped run: in_progress)" \
  "STUB_RUNS=$(runs lint:1:in_progress lint:2:skipped)"
refusal "newer skipped run listed first" "lint (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs lint:2:skipped lint:1:failure)"
refusal "newer failure after success" "lint (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs lint:1:success lint:2:failure)"
# #1754: two runs of one workflow on one head; the concurrency group cancels the older. GitHub stamps the cancelled job
# with a start time at its cancellation, so it sorts newest by time, yet a later-created (higher id) run of the same
# name supersedes it: the gate judges the survivor (waits while it runs, passes when it passes).
refusal "a concurrency-cancelled duplicate waits on the surviving run" "client-changes (newest non-skipped run: in_progress)" \
  "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:9:cancelled:20 client-changes:5:in_progress:21)"
run_script "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:9:cancelled:20 client-changes:5:success:21)"
exited "a concurrency-cancelled duplicate beside a passing survivor merges" 0
refusal "a cancelled run with the highest id still refuses" "client-changes (newest non-skipped run: cancelled)" \
  "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:5:success:20 client-changes:9:cancelled:21)"
refusal "a cancelled run beside a newer failure refuses on the failure" "client-changes (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:9:cancelled:20 client-changes:5:failure:21)"
refusal "a cancelled run superseded only by a skipped run still refuses" "client-changes (newest non-skipped run: cancelled)" \
  "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:5:cancelled:20 client-changes:3:skipped:21)"
run_script "STUB_RUNS=$(runs build:1:success tool-tests:1:success lint:1:failure lint:2:success lint:3:skipped)"
exited "failed run then newer success merges" 0
merged_via_rest "merge after re-run"
refusal "conflicting PR" "REFUSED: PR #7 is not mergeable" STUB_MERGEABLE=false
refusal "unknown mergeability" "REFUSED: PR #7 is not mergeable" STUB_MERGEABLE=null
refusal "conflicting PR says to merge origin/main" "merge origin/main into the branch" STUB_MERGEABLE=false
refusal "PR read fails silently" "REFUSED: PR #7 could not be read" STUB_VIEW_FAIL=1
refusal "unreadable check runs include gh's error" "could not read every check run of abc123: gh: Not Found (HTTP 404)" \
  STUB_RUNS_FAILS=1 "STUB_RUNS_ERR=gh: Not Found (HTTP 404)"

# A listing that fails on a later page has printed the pages before it; a failing check on the lost page must not
# pass unseen (#1484). The first page here is all green.
refusal "check runs failing on a later page refuse" "could not read every check run of abc123: gh: Server Error (HTTP 502)" \
  STUB_RUNS_FAILS=3 "STUB_RUNS_PAGE1=$DEFAULT_RUNS"
count "a transient check-run failure is retried up to 3 times" "/check-runs?filter=all" 3
refusal "a non-transient check-run failure on a later page refuses at once" "could not read every check run of abc123: gh: Forbidden (HTTP 403)" \
  STUB_RUNS_FAILS=1 "STUB_RUNS_PAGE1=$DEFAULT_RUNS" "STUB_RUNS_ERR=gh: Forbidden (HTTP 403)"
count "a non-transient check-run failure is not retried" "/check-runs?filter=all" 1
run_script STUB_RUNS_FAILS=1 "STUB_RUNS_PAGE1=$(runs build:2:success)" "STUB_RUNS=$(runs build:2:success tool-tests:2:success lint:3:failure)"
printed "a check-run listing retried after a 502 decides on the full listing" "lint (newest non-skipped run: failure)"
count "the check-run listing was read twice" "/check-runs?filter=all" 2
run_script STUB_RUNS_FAILS=2 "STUB_RUNS_ERR=Get \"https://api.github.com/x\": net/http: TLS handshake timeout"
exited "check runs read after two timeouts merge" 0
printed "a retry says why" "failed (attempt 1 of 3, retrying)"
# A body cut off mid-response is transient too (#2145): it cost batch #2144.
run_script STUB_RUNS_FAILS=1 "STUB_RUNS_ERR=unexpected end of JSON input" "STUB_RUNS_PAGE1=$(runs build:2:success)" "STUB_RUNS=$(runs build:2:success tool-tests:2:success lint:3:failure)"
printed "a check-run listing cut off once is retried and decides on the full listing" "lint (newest non-skipped run: failure)"
count "the cut-off check-run listing was read twice" "/check-runs?filter=all" 2
refusal "a rate-limited check-run listing refuses at once" "could not read every check run of abc123: gh: API rate limit exceeded (HTTP 429)" \
  STUB_RUNS_FAILS=1 "STUB_RUNS_ERR=gh: API rate limit exceeded (HTTP 429)"
count "a rate-limited check-run listing is not retried" "/check-runs?filter=all" 1
refusal "a secondary-limit 403 refuses at once" "could not read every check run of abc123: gh: You have exceeded a secondary rate limit (HTTP 403)" \
  STUB_RUNS_FAILS=1 "STUB_RUNS_ERR=gh: You have exceeded a secondary rate limit (HTTP 403)"
count "a secondary-limit 403 is not retried" "/check-runs?filter=all" 1
# The review-passed read goes through gh_list too: a cut-off comment listing is read again and finds the pass, and one
# that stays unreadable refuses with gh's error, not as a missing pass.
run_script STUB_COMMENTS_FAILS=1 "STUB_COMMENTS_ERR=unexpected end of JSON input"
exited "a comment listing cut off once still finds the pass and merges" 0
count "the cut-off comment listing was read twice" "/issues/7/comments" 2
refusal "an unreadable comment listing refuses with gh's error" "could not read its comments: gh: Forbidden (HTTP 403)" \
  STUB_COMMENTS_FAILS=1 "STUB_COMMENTS_ERR=gh: Forbidden (HTTP 403)"
refusal "a bad GH_LIST_ATTEMPTS refuses with the reason" "could not read its comments: GH_LIST_ATTEMPTS and GH_LIST_SLEEP must be whole numbers" \
  GH_LIST_ATTEMPTS=x
refusal "a bad GH_LIST_SLEEP refuses with the reason" "GH_LIST_ATTEMPTS and GH_LIST_SLEEP must be whole numbers" \
  GH_LIST_SLEEP=1.5
refusal "a leading-zero GH_LIST_SLEEP refuses before a retry could abort the files check" "GH_LIST_ATTEMPTS and GH_LIST_SLEEP must be whole numbers" \
  GH_LIST_SLEEP=08 STUB_FILES_FAILS=1
refusal "wrong origin" "REFUSED: origin is" STUB_ORIGIN=git@github.com:someone/else.git

# A relative $0 (./merge-pr.sh from tools/) must still find tools/lib/adr.sh after the script's cd.
reset
rc=0
out=$(cd "$tools" && env PATH="$work/bin:$PATH" ./merge-pr.sh --direct 7 2>&1) || rc=$?
exited "runs as ./merge-pr.sh from tools/" 0

# Required checks: a copy of the script with the array filled in (the production
# script has no override seam).
mkdir "$work/tools"
cp -R "$tools/lib" "$work/tools/lib"
cp "$tools/py" "$tools/closing_refs.py" "$tools/merge_message.py" "$tools/ci-client-needed.sh" "$work/tools/"
cp "$tools/../.python-version" "$work/.python-version"
cp "$script" "$work/tools/merge-pr.sh"
sed -i.bak 's/^REQUIRED_CHECKS=(.*)$/REQUIRED_CHECKS=(build lint)/' "$work/tools/lib/ci-gate.sh"
grep -q 'REQUIRED_CHECKS=(build lint)' "$work/tools/lib/ci-gate.sh" || fail "required-checks copy was not patched"
SCRIPT=$work/tools/merge-pr.sh refusal "required check absent" "lacks required check: lint" \
  "STUB_RUNS=$(runs build:1:success)"
SCRIPT=$work/tools/merge-pr.sh refusal "required check name is exact" "lacks required check: build" \
  "STUB_RUNS=$(runs prebuild:1:success lint:1:success)"
SCRIPT=$work/tools/merge-pr.sh refusal "required check only skipped" "required check that was only skipped: lint" \
  "STUB_RUNS=$(runs build:1:success lint:1:skipped lint:2:skipped)"
SCRIPT=$work/tools/merge-pr.sh run_script "STUB_RUNS=$(runs build:1:success lint:1:success)"
exited "all required checks present merges" 0
merged_via_rest "required-checks merge invocation"

# The production names: dropping any one of them is refused.
for name in $required; do
  others=(docs:1:skipped)
  for other in $required; do
    [[ $other == "$name" ]] || others+=("$other:2:success")
  done
  refusal "production check $name absent" "lacks required check: $name" "STUB_RUNS=$(runs "${others[@]}")"
  refusal "production check $name only skipped" "required check that was only skipped: $name" \
    "STUB_RUNS=$(runs "${others[@]}" "$name:3:skipped")"
done

# Stale base (#979): CI records the main sha it merged in a `merged-main` annotation on each job's check run; the gate
# refuses unless the deciding run of every required job (and of each passing client-gametest-shard) recorded the current origin/main.
# Default stubs: every run recorded $MAIN_SHA, which is origin/main.
stale_hint="by re-running the whole runs holding the head's newest non-skipped build, tool-tests and client-gametest jobs [stale-base]"
run_script
exited "runs that merged the current main pass" 0
logged "main fetched before comparing" "git fetch origin main"
logged "build run's annotations read" "gh api repos/pkeppeler/deepcharter/check-runs/2/annotations?per_page=100 --paginate --jq .[] | select(.title == \"merged-main\") | .message"
logged "client-gametest-shard run's annotations read" "gh api repos/pkeppeler/deepcharter/check-runs/5/annotations?per_page=100 --paginate --jq .[] | select(.title == \"merged-main\") | .message"
not_logged "equal sha needs no file comparison" "^git diff"
refusal "a run that merged an older main is stale" "$stale_hint" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=src/main/java/Charters.java"
refusal "refusal names the run, both shas and the moved path" "build run 2 merged main bbbbbbbbb but origin/main is aaaaaaaaa: src/main/java/Charters.java changed since" \
  "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=src/main/java/Charters.java"
refusal "a run with no record is stale (a run from before CI recorded it)" "recorded no merged main sha" "STUB_MERGED_MAIN="
refusal "a run with no record carries the marker" "$stale_hint" "STUB_MERGED_MAIN="
refusal "a record that is not a sha is stale" "recorded no merged main sha" "STUB_MERGED_MAIN=main"
refusal "annotations unreadable" "could not read the annotations of build run 2: gh exited nonzero with no error text" \
  STUB_ANN_FAILS=1 STUB_ANN_ERR=
refusal "annotations failing on a later page refuse" "could not read the annotations of build run 2: gh: Server Error (HTTP 503)" \
  STUB_ANN_FAILS=3 "STUB_ANN_PAGE1=$MAIN_SHA" "STUB_ANN_ERR=gh: Server Error (HTTP 503)"
run_script STUB_ANN_FAILS=1
exited "annotations read after a 502 merge" 0
# build and tool-tests share run id 2 in the default runs: two reads, plus the retry, plus the read of the build run's ci-tier notice.
count "the failed annotations listing was read again" "/check-runs/2/annotations" 4
refusal "only a client shard merged an older main" "client-gametest-shard 2 run 6 merged main" "STUB_MERGED_MAIN_6=$OLD_MAIN" "STUB_DIFF=src/A.java"
not_logged "with passing shards the aggregate's annotations are not read" "check-runs/3/annotations"
refusal "a client shard with no record" "client-gametest-shard 2 run 6 recorded no merged main sha" "STUB_MERGED_MAIN_6="
refusal "only tool-tests merged an older main" "tool-tests run 4 merged main" "STUB_DIFF=src/A.java" \
  "STUB_RUNS=$(runs build:1:success tool-tests:4:success)" "STUB_MERGED_MAIN_1=$MAIN_SHA" "STUB_MERGED_MAIN_4=$OLD_MAIN"
refusal "a recorded sha off origin/main is stale" "which is not on origin/main" "STUB_MERGED_MAIN=$OLD_MAIN" STUB_MERGE_BASE_RC=1
refusal "files changed since unreadable" "could not list the files changed on origin/main since" "STUB_MERGED_MAIN=$OLD_MAIN" STUB_DIFF_FAIL=1
refusal "origin/main sha unreadable" "could not read the sha of origin/main" STUB_REVPARSE_FAIL=1
refusal "refusal lists only the first paths" "(+2 more)" "STUB_MERGED_MAIN=$OLD_MAIN" \
  "STUB_DIFF=a.java${nl}b.java${nl}c.java${nl}d.java${nl}e.java${nl}f.java${nl}g.java"
# Roadmap and papercut commits land on main after each merge and no required job reads those two files, so a main
# that moved only by them is the same base. Anything else, a lookalike path included, is not.
run_script "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=docs/ROADMAP.md${nl}.papercuts.jsonl"
exited "main moved only by the roadmap and papercuts is the same base" 0
logged "that comparison reads the changed files" "git diff --name-only --no-renames $OLD_MAIN $MAIN_SHA"
refusal "another docs file moving is not neutral" "$stale_hint" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=docs/ROADMAP.md${nl}docs/SPEC.md"
refusal "code beside the roadmap is not neutral" "tools/merge-pr.sh" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=docs/ROADMAP.md${nl}tools/merge-pr.sh"
refusal "nested papercuts lookalike is not neutral" "$stale_hint" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=sub/.papercuts.jsonl"
refusal "nested roadmap lookalike is not neutral" "$stale_hint" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=sub/docs/ROADMAP.md"
# Two tiers (ADR 0116): the `build` and `client-gametest` aggregates record a `ci-tier` notice. Landing a PR, and a batch PR's CI
# verdict (--ci), need `full`; --check takes `pr` and says so; no notice is CI from before the tiers, which ran everything.
tier_hint="[pr-tier] has CI of the PR tier only"
run_script STUB_TIER=full
exited "tier: a full-tier head merges" 0
run_script STUB_TIER=
exited "tier: a head with no ci-tier notice (before the tiers) merges" 0
refusal "tier: a PR-tier head is refused" "$tier_hint" STUB_TIER=pr
refusal "tier: the refusal names the way to land it" "tools/merge-batch.sh 7" STUB_TIER=pr
refusal "tier: a PR-tier server suite alone is refused" "server suite pr, client suite full" STUB_TIER_2=pr
run_check STUB_TIER=pr
exited "tier: --check accepts a PR-tier head" 0
printed "tier: --check says which tier ran" "ci tier: pr (server suite: pr, client suite: pr)"
run_check STUB_TIER=full
printed "tier: --check says a full tier" "ci tier: full (server suite: full, client suite: full)"
reset
rc=0
out=$(env STUB_TIER=pr PATH="$work/bin:$PATH" bash "$script" --ci 7 2>&1) || rc=$?
if [[ $rc -ne 0 && $out == *"$tier_hint"* ]]; then pass "tier: --ci (a batch PR's CI) refuses a PR-tier head"; else fail "tier: --ci refuses a PR-tier head (rc=$rc out=$out)"; fi
reset
rc=0
out=$(env STUB_TIER=full PATH="$work/bin:$PATH" bash "$script" --ci 7 2>&1) || rc=$?
exited "tier: --ci takes a full-tier head" 0
# A PR-tier run that selected no server class has no build-shard job: the aggregate's notice is the record, and `build` passing is enough.
refusal "tier: no shard passed and the build ran the full tier" "no build-shard run passed" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success)" STUB_TIER=full
run_check "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success)" STUB_TIER=pr
exited "tier: --check accepts a PR-tier build that ran no server shard" 0
refusal "tier: that PR-tier build is still not landable" "$tier_hint" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success)" STUB_TIER=pr
run_check STUB_TIER=pr
printed "tier: --check's last line says a PR-tier head lands only as a batch" "ci tier: pr, lands only as a batch (tools/merge-batch.sh 7 <n>..., or --solo <reason> 7)"
run_check STUB_TIER=
printed "tier: a head with no ci-tier notice is logged as [pre-tier]" "[pre-tier]"
run_check STUB_TIER=full
if [[ $out == *"[pre-tier]"* ]]; then fail "tier: a head with a notice is not logged as [pre-tier]"; else pass "tier: a head with a notice is not logged as [pre-tier]"; fi
# The library lands unless told otherwise: a caller that sets nothing refuses a PR-tier head.
refusal "tier: landing is the default" "[pr-tier]" STUB_TIER=pr
# A push that changes nothing a Gradle task reads (docs, tools) runs no Gradle job: build-checks and the shards are only skipped, and the
# `build` aggregate's ci-gradle notice says why (ADR 0116). Without the notice the same runs are refused.
no_gradle_runs=$(runs build:2:success tool-tests:3:success "build-checks:13:skipped")
run_script "STUB_RUNS=$no_gradle_runs" STUB_GRADLE=skipped STUB_TIER=pr
exited "gradle skipped: a PR-tier head with no Gradle job is refused only for landing, by its tier" 1
printed "gradle skipped: the refusal is the tier's" "[pr-tier]"
run_check "STUB_RUNS=$no_gradle_runs" STUB_GRADLE=skipped STUB_TIER=pr
exited "gradle skipped: --check accepts it" 0
printed "gradle skipped: --check says the tier" "ci tier: pr"
refusal "gradle skipped: no notice, no build-checks, refused" "build-checks did not pass" "STUB_RUNS=$no_gradle_runs"
refusal "gradle skipped: a notice that says anything else is refused" "build-checks did not pass" "STUB_RUNS=$no_gradle_runs" STUB_GRADLE=ran
# The build runs as `build-shard <i>` jobs and `build-checks` beside the `build` aggregate (#1327). The gate reads the merged-main
# notice of each passing shard, of build-checks and of the aggregate, which records the main all of them agreed on.
bs_specs=("build:2:success" "tool-tests:3:success" "build-shard 1:11:success" "build-shard 2:12:success" "build-checks:13:success")
annotations_of() { echo "gh api repos/pkeppeler/deepcharter/check-runs/$1/annotations?per_page=100 --paginate --jq .[] | select(.title == \"merged-main\") | .message"; }
run_script "STUB_RUNS=$(runs "${bs_specs[@]}")"
exited "build shards: all passed and merged the current main merges" 0
logged "build shards: the aggregate's annotations read" "$(annotations_of 2)"
logged "build shards: shard 1's annotations read" "$(annotations_of 11)"
logged "build shards: shard 2's annotations read" "$(annotations_of 12)"
logged "build shards: build-checks's annotations read" "$(annotations_of 13)"
refusal "build shards: one shard failed" "build-shard 2 (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 2:14:failure")"
# A newer skipped run (a re-run whose matrix never started) does not hide the older failed one.
refusal "build shards: a skipped run over a failed shard" "build-shard 2 (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 2:14:failure" "build-shard 2:15:skipped")"
refusal "build shards: one shard cancelled" "build-shard 1 (newest non-skipped run: cancelled)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 1:14:cancelled")"
refusal "build shards: one shard still running" "build-shard 1 (newest non-skipped run: in_progress)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 1:14:in_progress")"
refusal "build shards: build-checks failed" "build-checks (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-checks:14:failure")"
refusal "build shards: one shard merged an older main" "build-shard 2 run 12 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_12=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build shards: a shard merging an older main is stale-base" "$stale_hint" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_12=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build shards: build-checks merged an older main" "build-checks run 13 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_13=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build shards: a shard with no record" "build-shard 1 run 11 recorded no merged main sha" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_11="
refusal "build shards: the aggregate's stale notice still refuses" "build run 2 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_2=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build shards: a shard only skipped" "has a build shard that was only skipped: build-shard 3" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 3:14:skipped")"
refusal "build shards: shards passed but build-checks never ran" "build-checks did not pass" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-shard 1:11:success")"
refusal "build shards: build-checks only skipped" "build-checks did not pass" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-checks:14:skipped" | grep -v $'^build-checks\t[^\t]*\t13\t')"
refusal "build shards: build-checks passed but no shard did" "no build-shard run passed" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success)"
# shellcheck disable=SC2016 # a literal template, not an expansion
refusal "build shards: only a never-started template shard beside the aggregate" "no build-shard run passed" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success 'build-shard ${{ matrix.shard }}:14:cancelled')"
# shellcheck disable=SC2016 # a literal template, not an expansion
run_script "STUB_RUNS=$(runs "${bs_specs[@]}" 'build-shard ${{ matrix.shard }}:14:cancelled')"
exited "build shards: passing shards beside a never-started template shard merge" 0
refusal "build shards: shards passed but the aggregate never ran" "lacks required check: build" \
  "STUB_RUNS=$(runs tool-tests:3:success "build-shard 1:11:success" build-checks:13:success)"
refusal "build shards: shards passed but the aggregate failed" "build (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" build:14:failure)"
# buildHealth runs in its own `build-health` job (#2020): once the head has a run of it, it must pass like build-checks, and its notice is read.
bh_specs=("${bs_specs[@]}" "build-health:15:success")
run_script "STUB_RUNS=$(runs "${bh_specs[@]}")"
exited "build-health: passing beside build-checks and the shards merges" 0
logged "build-health: its annotations read" "$(annotations_of 15)"
logged "build-health: build-checks's annotations still read" "$(annotations_of 13)"
refusal "build-health: failed" "build-health (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bh_specs[@]}" "build-health:16:failure")"
refusal "build-health: only skipped while build-checks passed" "build-health did not pass" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-health:15:skipped")"
refusal "build-health: merged an older main" "build-health run 15 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${bh_specs[@]}")" "STUB_MERGED_MAIN_15=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build-health: alone, with no build-checks run, still needs build-checks" "build-checks did not pass" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-shard 1:11:success" "build-health:15:success")"
run_check "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-checks:13:skipped" "build-health:15:skipped")" STUB_GRADLE=skipped STUB_TIER=pr
exited "build-health: skipped with build-checks on a push no Gradle task reads is accepted by --check" 0
refusal "build-health: skipped with build-checks and no ci-gradle notice is refused" "build-checks did not pass" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-checks:13:skipped" "build-health:15:skipped")"
# checkstyleGametest and Spotless run in their own `build-style` job (#2524), under the same rule as build-health.
st_specs=("${bh_specs[@]}" "build-style:17:success")
run_script "STUB_RUNS=$(runs "${st_specs[@]}")"
exited "build-style: passing beside the other checks jobs and the shards merges" 0
logged "build-style: its annotations read" "$(annotations_of 17)"
logged "build-style: build-health's annotations still read" "$(annotations_of 15)"
refusal "build-style: failed" "build-style (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${st_specs[@]}" "build-style:18:failure")"
refusal "build-style: only skipped while the others passed" "build-style did not pass" \
  "STUB_RUNS=$(runs "${bh_specs[@]}" "build-style:17:skipped")"
refusal "build-style: merged an older main" "build-style run 17 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${st_specs[@]}")" "STUB_MERGED_MAIN_17=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build-style: alone, with no build-checks run, still needs build-checks" "build-checks did not pass" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-shard 1:11:success" "build-style:17:success")"
run_check "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-checks:13:skipped" "build-health:15:skipped" "build-style:17:skipped")" \
  STUB_GRADLE=skipped STUB_TIER=pr
exited "build-style: skipped with the others on a push no Gradle task reads is accepted by --check" 0
# CI from before #1327: one `build` job, no shard run, its own notice decides (the default runs are this shape).
run_script "STUB_RUNS=$(runs build:2:success tool-tests:3:success)"
exited "legacy single build job merges" 0
refusal "legacy single build job merged an older main" "build run 2 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success)" "STUB_MERGED_MAIN_2=$OLD_MAIN" "STUB_DIFF=src/A.java"
if command -v jq >/dev/null; then
  # The recorded annotations of a real run (fixtures/gh-rest/README.md): the script's own filter reads its sha.
  run_script STUB_FIXTURE_ANNOTATIONS="$FIXTURES/check-run-annotations.json" "STUB_MAIN_SHA=$(gh_fixture_jq "$FIXTURES/check-run-annotations.json" '.[] | select(.title == "merged-main") | .message')"
  exited "the recorded annotation of a real run reads as its main sha" 0
  refusal "a recorded real run is stale once main moves" "$stale_hint" STUB_FIXTURE_ANNOTATIONS="$FIXTURES/check-run-annotations.json" "STUB_MAIN_SHA=$OLD_MAIN" "STUB_DIFF=src/A.java"
  refusal "a recorded run with no merged-main annotation is stale" "recorded no merged main sha" STUB_FIXTURE_ANNOTATIONS="$FIXTURES/check-run-annotations.no-record.hand-edited.json"
else
  echo "SKIP the recorded annotation cases (jq missing)"
fi

# Happy path: roadmap changed, so it is committed and pushed.
run_script STUB_ROADMAP_CHANGED=1
exited "happy path exits 0" 0
merged_via_rest "happy path merge invocation"
logged "labels read from pinned repo" "gh api repos/pkeppeler/deepcharter/pulls/7 --jq .labels[].name"
logged "roadmap regenerated" "$roadmap_line"
logged "worktree of origin/main" "git worktree add --detach $(wt) origin/main"
logged "roadmap commit message" "git -C $(wt) commit -m Regenerate roadmap after #7"
logged "roadmap pushed to main" "git -C $(wt) push origin HEAD:main"
logged "worktree removed" "git worktree remove --force $(wt)"
logged "worktree pruned" "git worktree prune"

# A skipped non-required check is fine (the default runs include one); the
# unchanged roadmap is not committed. Runs are read from the pinned sha, all pages.
run_script
exited "skipped non-required check merges" 0
merged_via_rest "skipped non-required merge invocation"
logged "check-runs read for pinned sha" "gh api repos/pkeppeler/deepcharter/commits/abc123/check-runs?filter=all&per_page=100 --paginate --jq .check_runs[] | [.name, (.started_at // \"9999-12-31T23:59:59Z\"), (.id | tostring), .status, (.conclusion // \"\")] | @tsv"
refusal "every check skipped" "required check that was only skipped" "STUB_RUNS=$(runs "${skipped_required_specs[@]}")"
not_logged "unchanged roadmap not committed" "git -C .* commit"

# Stacked PRs: an open PR based on this PR's head branch is retargeted to this PR's
# base before the merge call, because GitHub deletes the head branch on merge and that would close it (#663).
run_script "STUB_STACKED=21
22
"
exited "stacked PRs merge" 0
logged "stacked PRs listed by base" "gh api repos/pkeppeler/deepcharter/pulls?base=12-some-slug&state=open&per_page=100 --paginate --jq .[].number"
logged "first stacked PR retargeted" "gh api -X PATCH repos/pkeppeler/deepcharter/pulls/21 -f base=main"
logged "second stacked PR retargeted" "gh api -X PATCH repos/pkeppeler/deepcharter/pulls/22 -f base=main"
printed "retarget is announced" "Retargeted PR #21 to main"
retarget_at=$(grep -n '^gh api -X PATCH .*pulls/22 ' "$LOG" | cut -d: -f1)
merge_at=$(grep -n '^gh api -X PUT .*/merge' "$LOG" | cut -d: -f1)
if [[ -n $retarget_at && -n $merge_at && $retarget_at -lt $merge_at ]]; then
  pass "retarget happens before the merge call"
else
  fail "retarget happens before the merge call (edit line '$retarget_at', merge line '$merge_at')"
fi
refusal "failed retarget refuses the merge" "REFUSED: PR #7 cannot retarget stacked PR #21 to main" STUB_STACKED=21 STUB_EDIT_FAIL=1
refusal "unreadable stacked list refuses the merge" "REFUSED: PR #7 could not list the PRs stacked on 12-some-slug" STUB_LIST_FAIL=1
run_script
not_logged "no stacked PR means no retarget" "^gh api -X PATCH"
logged "the merged head branch is deleted, leased on the merged sha (#1852)" "git -c push.negotiate=false push --force-with-lease=refs/heads/12-some-slug:abc123 origin :refs/heads/12-some-slug"
printed "the delete is logged" "deleted branch 12-some-slug"
not_logged "no REST delete" "DELETE"

# The merge request fails after GitHub merged (a timeout): the PR's real state decides.
run_script STUB_MERGE_RC=1
exited "merged-despite-error continues to roadmap" 0
printed "merged-despite-error warns" "the merge request failed but PR #7 is MERGED"
logged "merged-despite-error ran roadmap" "$roadmap_line"
run_script STUB_MERGE_RC=1 STUB_STATE_AFTER=OPEN
exited "failed merge exits nonzero" 1
printed "failed merge says not merged" "PR #7 is not merged"
not_logged "failed merge skips roadmap" "^uv"

# The API's refusal text reaches the output (#1007).
run_script STUB_MERGE_RC=1 STUB_STATE_AFTER=OPEN "STUB_MERGE_ERR=gh: Merge refused: commit_message contains a URL (HTTP 403)"
printed "failed merge prints the API's error" "Merge refused: commit_message contains a URL (HTTP 403)"

# Long URLs in the body are shortened in the commit message only (#1007).
adr_path=docs/adr/0074-pods-stay-server-authoritative-and-the-client-slides-them-over-two-ticks.md
adr_url=https://github.com/pkeppeler/deepcharter/blob/961-smooth-pod-driving/$adr_path
run80=$(printf 'a%.0s' {1..80})
short_url=https://github.com/pkeppeler/deepcharter/blob/main/docs/SPEC.md
sent() { cat "$LOG.message"; }
sent_is() { if [[ $(sent) == "$2" ]]; then pass "$1"; else fail "$1 (sent: $(sent))"; fi; }
sent_has_no_tripping_url() {
  local tripping
  tripping=$(tools/py tools/merge_message.py --list <"$LOG.message")
  if [[ -z $tripping ]]; then pass "$1"; else fail "$1 (sent: $(sent))"; fi
}
sent_title_has_no_tripping_url() {
  local tripping
  tripping=$(tools/py tools/merge_message.py --list <"$LOG.title")
  if [[ -z $tripping ]]; then pass "$1"; else fail "$1 (sent: $(cat "$LOG.title"))"; fi
}
run_script "STUB_BODY=Closes #12${nl}ADR: [74]($adr_url) and $adr_url"
exited "a 150-character ADR blob link: merged" 0
sent_is "the ADR blob link is sent as its backticked path" "Closes #12${nl}ADR: 74 (\`$adr_path\`) and \`$adr_path\`"
sent_has_no_tripping_url "the sent message has no tripping URL (ADR link)"
run_script "STUB_BODY=Closes #12${nl}Clip https://example.com/m/$run80.mp4 end"
sent_is "a URL with an 80-character run is removed" "Closes #12${nl}Clip  end"
sent_has_no_tripping_url "the sent message has no tripping URL (long run)"
run_script "STUB_BODY=Closes #12${nl}[spec]($short_url) https://example.com/a?b=c"
sent_is "short URLs are kept" "Closes #12${nl}[spec]($short_url) https://example.com/a?b=c"
run_script "STUB_TITLE=Fix $adr_url"
if [[ $(cat "$LOG.title") == "Fix \`$adr_path\` (#7)" ]]; then pass "a tripping URL in the title is rewritten"; else fail "a tripping URL in the title is rewritten (sent: $(cat "$LOG.title"))"; fi
run_script "STUB_TITLE=Fix https://example.com/m/$run80"
sent_title_has_no_tripping_url "the sent title has no tripping URL"
run_check "STUB_BODY=Closes #12${nl}ADR $adr_url"
exited "--check with a long URL still passes" 0
printed "--check warns about a long URL" "WARNING: the title or body holds 1 URL(s) the merge proxy refuses"
printed "--check says the merge rewrites it" "the merge rewrites them in the commit message"
run_check STUB_BODY="Closes #12${nl}[spec]($short_url)"
if [[ $out == *"merge proxy refuses"* ]]; then fail "--check is quiet about a short URL"; else pass "--check is quiet about a short URL"; fi

# Roadmap script missing on main: warn, still succeed.
run_script STUB_ROADMAP_PRESENT=0
exited "missing roadmap.py exits 0" 0
printed "missing roadmap.py warns" "WARNING: tools/roadmap.py not on origin/main"
not_logged "missing roadmap.py runs nothing" "^uv"

# Roadmap failure after merge: loud, nonzero, and no push.
run_script STUB_ROADMAP_RC=1 STUB_ROADMAP_CHANGED=1
exited "roadmap failure exits nonzero" 1
printed "roadmap failure says merged" "is MERGED, but the roadmap regeneration FAILED"
merged_via_rest "roadmap failure still merged"
not_logged "roadmap failure not pushed" "git -C .* push"
logged "roadmap failure removes worktree" "git worktree remove --force $(wt)"

# Push race: one retry from the new origin/main, then loud failure.
run_script STUB_ROADMAP_CHANGED=1 STUB_PUSH_FAILS=1
exited "push rejected once recovers" 0
count "retry pushed twice" "push origin HEAD:main" 2
count "retry reran roadmap.py" "^uv" 2
logged "retry reset worktree to origin/main" "git -C $(wt) reset --hard origin/main"
run_script STUB_ROADMAP_CHANGED=1 STUB_PUSH_FAILS=2
exited "push rejected twice fails" 1
printed "push rejected twice says merged" "is MERGED, but the roadmap regeneration FAILED"
count "no third push" "push origin HEAD:main" 2

# --- a review pass carried across a clean merge of origin/main (#1568; the rules over real git: pass-carry.test.sh) ---
carried_p=$(printf 'c%.0s' {1..40})
carried_m=$(printf 'd%.0s' {1..40})
carry_env=("STUB_COMMENT=review-passed $carried_p" STUB_FETCH_HEAD=abc123 "STUB_REVLIST=abc123 $carried_p $carried_m" STUB_MTREE=tree1 STUB_TREE=tree1)
run_check "${carry_env[@]}"
exited "carry: a clean merge of main on a passed head passes the gate" 0
printed "carry: the check says where the pass came from" "review-passed: yes (carried from ccccccccc across: clean merge of origin/main)"
run_script "${carry_env[@]}"
exited "carry: the merge goes ahead" 0
merged_via_rest "carry: merged through the pinned sha"
refusal "carry voided: a conflicted merge (merge-tree exits 1)" "has no 'review-passed abc123' comment" "${carry_env[@]}" STUB_MTREE_RC=1
refusal "carry voided: a tree that merge-tree does not reproduce" "has no 'review-passed abc123' comment" "${carry_env[@]}" STUB_TREE=tree2
refusal "carry voided: a head that is not a merge" "has no 'review-passed abc123' comment" "${carry_env[@]}" "STUB_REVLIST=abc123 $carried_p"
refusal "carry voided: an octopus merge" "has no 'review-passed abc123' comment" "${carry_env[@]}" "STUB_REVLIST=abc123 $carried_p $carried_m $carried_m"
refusal "carry voided: a second parent that is not on origin/main" "has no 'review-passed abc123' comment" "${carry_env[@]}" STUB_MERGE_BASE_RC=1
refusal "carry voided: a fetched head that is not the PR's head" "has no 'review-passed abc123' comment" "${carry_env[@]}" STUB_FETCH_HEAD=999999
refusal "carry voided: the pass is for another commit" "has no 'review-passed abc123' comment" "${carry_env[@]}" "STUB_COMMENT=review-passed $carried_m"

# mark --carry re-pins the pass to the head, and only when it carries.
run_carry_mark() {
  reset
  rc=0
  out=$(env "$@" PATH="$work/bin:$PATH" bash "$mark" --carry 7 2>&1) || rc=$?
}
run_carry_mark "${carry_env[@]}"
exited "mark --carry: a carriable head is marked" 0
printed "mark --carry: names the carried pass" "Carrying the pass of ccccccccc to abc123 across: clean merge of origin/main"
logged "mark --carry: comments the head's own pass" "gh api -X POST repos/pkeppeler/deepcharter/issues/7/comments -f body=review-passed abc123"
run_carry_mark "${carry_env[@]}" STUB_MTREE_RC=1
exited "mark --carry: a conflicted merge is refused" 1
printed "mark --carry: says it needs a review" "cannot carry a review pass to abc123"
not_logged "mark --carry: a refused carry writes nothing" "^gh api -X POST"
reset
rc=0
out=$(PATH="$work/bin:$PATH" bash "$mark" --carry 2>&1) || rc=$?
exited "mark --carry without a PR is a usage error" 2

# With --solo the PR merges as a batch of one (#1567): the script hands the PR and the reason to the batch tool and touches
# neither GitHub nor git itself. Without a flag it refuses (#1723: review-passed PRs merge in batches of at most 5). MERGE_BATCH
# is the test seam.
cat >"$work/batch" <<'STUB'
#!/usr/bin/env bash
echo "batch $*" >>"$LOG"
exit "${STUB_BATCH_RC:-0}"
STUB
chmod +x "$work/batch"
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --solo "P0 crash fix" 7 2>&1) || rc=$?
exited "solo: merges as a batch of one" 0
logged "solo: the batch tool gets the reason and the PR" "batch --solo P0 crash fix 7"
not_logged "solo: the script itself calls neither gh nor git" "^gh\|^git"
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" STUB_BATCH_RC=1 PATH="$work/bin:$PATH" bash "$script" --solo "unblocks #9" 7 2>&1) || rc=$?
exited "solo: the batch tool's refusal is the exit status" 1
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" 7 2>&1) || rc=$?
exited "no flag: refused" 2
printed "no flag: names the batch rule" "at most 5 review-passed PRs a batch"
not_logged "no flag: never reaches the batch tool" "^batch"
for bad in "" " "; do
  reset
  rc=0
  out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --solo "$bad" 7 2>&1) || rc=$?
  exited "solo '$bad': a blank reason is a usage error" 2
  not_logged "solo '$bad': never reaches the batch tool" "^batch"
done
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --solo "P0" --check 7 2>&1) || rc=$?
exited "solo with --check: a usage error" 2
not_logged "solo with --check: never reaches the batch tool" "^batch"
# A flag in the reason's place is not a reason: `--solo --check 7` must not merge 7 with "--check" as the reason.
for flag in --check --direct --preflight --ci --solo; do
  reset
  rc=0
  out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --solo "$flag" 7 2>&1) || rc=$?
  exited "solo $flag 7: a flag as the reason is a usage error" 2
  printed "solo $flag 7: says why" "not a flag"
  not_logged "solo $flag 7: never reaches the batch tool" "^batch"
  not_logged "solo $flag 7: never calls gh" "^gh"
done
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --direct 7 2>&1) || rc=$?
not_logged "--direct never reaches the batch tool" "^batch"
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --check 7 2>&1) || rc=$?
not_logged "--check never reaches the batch tool" "^batch"

# Argument validation: exit 2, and gh is never called.
check_args() { # <name> <args...>
  local name=$1
  shift
  reset
  rc=0
  out=$(PATH="$work/bin:$PATH" bash "$script" "$@" 2>&1) || rc=$?
  if [[ $rc -eq 2 && $out == *"usage:"* ]] && ! grep -q '^gh' "$LOG"; then
    pass "$name"
  else
    fail "$name (rc=$rc out=$out)"
  fi
}
check_args "no argument"
check_args "extra flag in one argument" "7 --admin"
check_args "two arguments" 7 --admin
check_args "non-numeric argument" abc
check_args "trailing newline" $'7\n'

# merge-pr.sh --check <n>: the gate's verdict, read-only.
run_check
exited "check passes a PR the gate would merge" 0
if [[ $out != *"this clone is shallow"* ]]; then pass "check says nothing of a full clone's history"; else fail "check says nothing of a full clone's history (out: $out)"; fi
run_check STUB_SHALLOW=true
printed "check says a shallow clone's cost check may fetch the history" "this clone is shallow"
printed "check prints a required check's state" "check build: pass"
printed "check prints the main a run merged" "merged main build (run 2): $MAIN_SHA"
printed "check says the gate passes" "GATE OK: PR #7 at abc123 passes the merge gate"
not_logged "check never merges" "^gh api -X PUT"
not_logged "check never edits or retargets" "^gh api -X PATCH"
not_logged "check never comments or labels" "^gh api -X POST"
not_logged "check never retargets (no stacked-PR listing)" "pulls?base="
not_logged "check never pushes" "push"
run_check "STUB_LABELS=infra" "STUB_COMMENT=nope"
exited "check passes before the review pass is marked" 0
printed "check notes the missing review pass" "review-passed: no"
if grep -qxF "review-passed: no (lacks the review-passed label)" <<<"$out"; then pass "check prints the missing-pass reason once"; else fail "check prints the missing-pass reason once (out: $out)"; fi
run_check
if grep -qxF "review-passed: yes" <<<"$out"; then pass "check prints yes for a marked pass"; else fail "check prints yes for a marked pass (out: $out)"; fi
run_check "STUB_LABELS=infra" "STUB_COMMENT=nope"
last_line_is "check's last line names the missing review pass" "GATE OK except: no review pass (the merge would refuse until then)"
run_check STUB_DRAFT=true
exited "check passes a draft" 0
printed "check notes the draft" "draft: yes"
last_line_is "check's last line names the draft" "GATE OK except: draft (the merge would refuse until then)"
run_check STUB_DRAFT=true "STUB_LABELS=infra"
last_line_is "check's last line names both" "GATE OK except: draft, no review pass (the merge would refuse until then)"
run_check STUB_DRAFT_FAIL=1
exited "check refuses an unreadable draft flag" 1
printed "check keeps the one-line contract on an unreadable draft flag" "REFUSED: PR #7 could not read isDraft"
run_check "STUB_BODY=nothing closes"
exited "check refuses a body with no closing reference" 1
printed "check names the closing fix" "has no closing reference (put 'Closes #12' in the body)"
run_check "STUB_RUNS=$(runs build:1:failure build:2:skipped tool-tests:3:success)"
exited "check refuses a failed run hidden by a later skipped run" 1
printed "check names the failing check" "not passing: build (newest non-skipped run: failure)"
printed "check lists the passing check beside the failing one" "check tool-tests: pass"
printed "check lists the failing check" "check build: failure"
run_check "STUB_RUNS=$(runs build:1:failure build:2:skipped tool-tests:3:success)" STUB_MERGEABLE=false
exited "check refuses a conflicting PR" 1
run_check "STUB_RUNS=$(runs build:1:success tool-tests:2:in_progress)"
exited "check refuses a running required check" 1
printed "check shows the running state" "check tool-tests: in_progress"
run_check "STUB_RUNS=$(runs build:1:success)"
exited "check refuses a missing required check" 1
printed "check names the missing check" "lacks required check: tool-tests"
run_check STUB_ORIGIN=git@github.com:someone/else.git
exited "check refuses wrong origin" 1
reset
rc=0
out=$(PATH="$work/bin:$PATH" bash "$script" --check 7 8 2>&1) || rc=$?
exited "check with two PRs is a usage error" 2
rc=0
out=$(PATH="$work/bin:$PATH" bash "$script" --check 2>&1) || rc=$?
exited "check without a PR is a usage error" 2
rc=0
out=$(PATH="$work/bin:$PATH" bash "$script" --verify 7 2>&1) || rc=$?
exited "unknown flag is a usage error" 2

# mark-review-passed.sh
SCRIPT=$mark run_script STUB_SHA=def456 STUB_SHALLOW=true
printed "mark says a shallow clone's cost check may fetch the history" "this clone is shallow"
SCRIPT=$mark run_script STUB_SHA=def456
exited "mark-review-passed exits 0" 0
logged "mark reads head sha and branch in one call" "gh api repos/pkeppeler/deepcharter/pulls/7 --jq .head.sha + \" \" + .head.ref"
logged "mark comments exact body" "gh api -X POST repos/pkeppeler/deepcharter/issues/7/comments -f body=review-passed def456"
logged "mark adds label" "gh api -X POST repos/pkeppeler/deepcharter/issues/7/labels -f labels[]=review-passed"
# The player-experience pass (#1555): a gameplay PR numbered PX_REVIEW_FIRST_PR or above needs the px-reviewed label; a lower number is exempt.
px_first=$(sed -n 's/^PX_REVIEW_FIRST_PR=\([0-9][0-9]*\)$/\1/p' "$tools/lib/pr-body-checks.sh")
[[ -n $px_first ]] || { echo "cannot read PX_REVIEW_FIRST_PR from tools/lib/pr-body-checks.sh" >&2; exit 1; }
# px_run <script> <pr> [VAR=value ...]
px_run() {
  local s=$1 n=$2 flag=(--direct)
  shift 2
  reset
  rc=0
  [[ $s == "$script" ]] || flag=() # the merge is the direct one (#1567); mark takes no flag
  out=$(env STUB_BODY="Closes #12
No map change: test" "$@" PATH="$work/bin:$PATH" bash "$s" ${flag[@]+"${flag[@]}"} "$n" 2>&1) || rc=$?
}
gpl="STUB_LABELS=gameplay
demo
review-passed"
gpx="STUB_LABELS=gameplay
demo
review-passed
px-reviewed"
for who in mark merge; do
  if [[ $who == mark ]]; then s=$mark; else s=$script; fi
  px_run "$s" $((px_first - 1)) "$gpl" "STUB_BRANCH=12-some-slug"
  if [[ $out == *"px-reviewed"* ]]; then fail "$who: a gameplay PR below PX_REVIEW_FIRST_PR is exempt (out: $out)"; else pass "$who: a gameplay PR below PX_REVIEW_FIRST_PR is exempt"; fi
  px_run "$s" "$px_first" "$gpl"
  exited "$who: a gameplay PR at PX_REVIEW_FIRST_PR without the label is refused" 1
  printed "$who: names the px fix" "lacks the 'px-reviewed' label"
  px_run "$s" $((px_first + 5)) "$gpl"
  exited "$who: a gameplay PR above PX_REVIEW_FIRST_PR without the label is refused" 1
  px_run "$s" "$px_first" "$gpx"
  if [[ $out == *"px-reviewed"* ]]; then fail "$who: px-reviewed lets a gameplay PR through (out: $out)"; else pass "$who: px-reviewed lets a gameplay PR through"; fi
  px_run "$s" "$px_first" STUB_LABELS=infra
  if [[ $out == *"px-reviewed"* ]]; then fail "$who: a non-gameplay PR is unaffected (out: $out)"; else pass "$who: a non-gameplay PR is unaffected"; fi
done
px_run "$mark" "$px_first" "$gpl"
not_logged "mark refuses a gameplay PR without px-reviewed before writing anything" "^gh api -X POST"
px_run "$mark" "$px_first" "$gpx"
exited "mark allows a gameplay PR with px-reviewed" 0
count "the px check reads no comments (no lookup that can fail open)" "comments?per_page" 0
# The gate sweep (#1639): a PR that changes gate code says what its sweep found, with a `Gate sweep (<sha>):` body line whose sha is
# an ancestor of the head. A PR numbered below GATE_SWEEP_FIRST_PR is exempt (it was open before the rule).
gs_first=$(sed -n 's/^GATE_SWEEP_FIRST_PR=\([0-9][0-9]*\)$/\1/p' "$tools/lib/pr-body-checks.sh")
[[ -n $gs_first ]] || { echo "cannot read GATE_SWEEP_FIRST_PR from tools/lib/pr-body-checks.sh" >&2; exit 1; }
gate_files="STUB_FILES=$(files modified:gradle/keybind-gate.gradle.kts)"
gs_ok="Gate sweep (abc1234): none affected"
# gs_run <who> <pr> <body line or empty> [VAR=value ...]: a PR whose body is "Closes #12" plus the line. <who> is mark,
# merge (the direct merge) or preflight.
gs_run() {
  local who=$1 n=$2 line=$3 s=$script flag=(--direct)
  shift 3
  reset
  rc=0
  [[ $who != mark ]] || { s=$mark; flag=(); }
  [[ $who != preflight ]] || flag=(--preflight)
  out=$(env "STUB_BODY=Closes #12${line:+
$line}" "$@" PATH="$work/bin:$PATH" bash "$s" ${flag[@]+"${flag[@]}"} "$n" 2>&1) || rc=$?
}
gs_refused() { # <name> [message part]
  if [[ $rc -eq 1 && $out == *"${2:-has no 'Gate sweep (<sha>): none affected'}"* ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi
}
gs_allowed() { # <name>
  if [[ $out == *"Gate sweep"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  gs_run "$who" "$gs_first" "" "$gate_files"
  gs_refused "$who: a gate PR with no Gate sweep line is refused"
  printed "$who: names the sweep command" "tools/gate-sweep.sh $gs_first"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files"
  gs_allowed "$who: 'none affected' with a sha passes"
  logged_compare=$(grep -c "^gh api repos/pkeppeler/deepcharter/compare/abc1234...abc123 " "$LOG" || true)
  if [[ $logged_compare -eq 1 ]]; then pass "$who: the sweep sha is compared with the head"; else fail "$who: the sweep sha is compared with the head ($logged_compare)"; fi
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): #1546 fixed, #1542 notified" "$gate_files"
  gs_allowed "$who: a list of PRs passes"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): none affected."$'\r' "$gate_files"
  gs_allowed "$who: a trailing period and CRLF pass"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234):   " "$gate_files"
  gs_refused "$who: an empty Gate sweep line is refused"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): done" "$gate_files"
  gs_refused "$who: a Gate sweep line that names neither 'none affected' nor a PR is refused"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): #1546 mentioned" "$gate_files"
  gs_refused "$who: a PR that is neither fixed nor notified is refused"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): none affected, but see #5" "$gate_files"
  gs_refused "$who: 'none affected' with trailing prose is refused"
  gs_run "$who" "$gs_first" "Gate sweep: none affected" "$gate_files"
  gs_refused "$who: a line with no sha is refused"
  gs_run "$who" "$gs_first" "Gate sweep (xyz): none affected" "$gate_files"
  gs_refused "$who: a line whose sha is not hex is refused"
  gs_run "$who" "$gs_first" "- $gs_ok" "$gate_files"
  gs_refused "$who: a Gate sweep line not at line start is refused"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE=diverged
  gs_refused "$who: a sweep sha that is not an ancestor of the head is refused" "not an ancestor of the head"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE=behind
  gs_refused "$who: a sweep sha ahead of the head is refused" "not an ancestor of the head"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE=identical
  gs_allowed "$who: a sweep at the head itself passes"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE_FAIL=1
  gs_refused "$who: an unreadable compare is refused, not let through" "could not be verified"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE=
  gs_refused "$who: an empty compare answer is refused, not let through" "could not be verified"
  if [[ $rc -ne 0 ]] && ! grep -q '^gh api -X PUT' "$LOG"; then pass "$who: an unverified sweep sha never reaches a merge"; else fail "$who: an unverified sweep sha reached a merge"; fi
  gs_run "$who" $((gs_first - 1)) "" "$gate_files"
  gs_allowed "$who: a PR below GATE_SWEEP_FIRST_PR is exempt"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:README.md modified:tools/merge-pr.sh)"
  gs_allowed "$who: a PR that changes no gate needs no line"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files renamed:docs/x.md:tools/old_gate.py)"
  gs_refused "$who: a PR that renames a gate away is a gate PR"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:gradle/keybind-allowlist.txt)"
  gs_refused "$who: a gate list change is a gate change"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:.githooks/pre-push)"
  gs_refused "$who: a pre-push hook change is a gate change" "has no 'Gate sweep (<sha>): nothing swept"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:gradle/gametest.gradle.kts)"
  gs_refused "$who: the gametest gates are gate code"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:tools/tests/conflict_markers.py)"
  gs_refused "$who: a repo-wide lint is gate code"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:.github/workflows/ci.yml)"
  gs_refused "$who: a workflow is gate code" "has no 'Gate sweep (<sha>): nothing swept"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:tools/tests/keybind_gate_check.py)"
  gs_allowed "$who: a gate's own fixture test is not gate code"
done
gs_run mark "$gs_first" "" "$gate_files"
not_logged "mark refuses a gate PR with no sweep line before writing anything" "^gh api -X POST"
# The paired cost gate (ADR 0124): a PR that changes a worldgen path (tools/cost-paths.txt) carries tools/cost-pair.sh's
# `Cost pair (<sha>):` body line, whose sha is an ancestor of the head with no worldgen change after it, or an accepted
# cost with a reason. A PR numbered below COST_PAIR_FIRST_PR is exempt. gs_run serves for it: it only sets the body line.
cp_first=$(sed -n 's/^COST_PAIR_FIRST_PR=\([0-9][0-9]*\)$/\1/p' "$tools/lib/pr-body-checks.sh")
[[ -n $cp_first ]] || { echo "cannot read COST_PAIR_FIRST_PR from tools/lib/pr-body-checks.sh" >&2; exit 1; }
wg_files="STUB_FILES=$(files modified:src/main/java/io/github/pkeppeler/deepcharter/ore/ZoneFillFeature.java)"
cp_ok="Cost pair (abc1234): every band within, 10 pairs against 3310c5fe73a3"
# Worldgen paths are in-game code, so each case also carries the demo check's no-demo label and line.
cp_run() { # cp_run <who> <pr> <cost line or empty> [VAR=value ...]
  local who=$1 n=$2 line=$3
  shift 3
  gs_run "$who" "$n" "No demo: worldgen cost only${line:+
$line}" "STUB_LABELS=$nodemo_labels" "$@"
}
cp_refused() { gs_refused "$1" "${2:-but its body has no}"; }
cp_allowed() { # <name>
  if [[ $out == *"Cost pair"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  cp_run "$who" "$cp_first" "" "$wg_files"
  cp_refused "$who: a worldgen PR with no Cost pair line is refused"
  printed "$who: names the cost-pair command" "tools/cost-pair.sh"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files"
  cp_allowed "$who: the within line with a sha passes"
  cp_run "$who" "$cp_first" "$cp_ok."$'\r' "$wg_files"
  cp_allowed "$who: a trailing period and CRLF pass"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): over, accepted: the halls' lava light is the point" "$wg_files"
  cp_allowed "$who: an accepted cost with a reason passes"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): over, accepted: fine" "$wg_files"
  cp_refused "$who: an accepted cost with a one-word reason is refused"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): over, accepted: <why, for the reviewer>" "$wg_files"
  cp_refused "$who: the tool's unfilled template is refused"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): over" "$wg_files"
  cp_refused "$who: a bare over is refused"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): every band within" "$wg_files"
  cp_refused "$who: a within line without its pairs and base is refused"
  cp_run "$who" "$cp_first" "Cost pair: every band within, 8 pairs against 3310c5fe73a3" "$wg_files"
  cp_refused "$who: a line with no sha is refused"
  cp_run "$who" "$cp_first" "- $cp_ok" "$wg_files"
  cp_refused "$who: a line not at line start is refused"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE=diverged
  cp_refused "$who: a measured sha that is not an ancestor of the head is refused" "not an ancestor of the head"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE=identical
  cp_allowed "$who: a measurement at the head itself passes"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE_FILES="README.md tools/cost-pair.sh"
  cp_allowed "$who: a later change outside worldgen keeps the measurement"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" \
    STUB_COMPARE_FILES="README.md src/main/resources/data/deepcharter/worldgen/density_function/claim_caves.json"
  cp_refused "$who: a later worldgen change voids the measurement" "the worldgen path src/main/resources/data/deepcharter/worldgen/density_function/claim_caves.json changed after it"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE_FAIL=1
  cp_refused "$who: an unreadable compare is refused, not let through" "could not be verified"
  cp_run "$who" $((cp_first - 1)) "" "$wg_files"
  cp_allowed "$who: a PR below COST_PAIR_FIRST_PR is exempt"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files modified:src/main/java/io/github/pkeppeler/deepcharter/pod/Pod.java)"
  cp_allowed "$who: a PR that changes no worldgen path needs no line"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files renamed:docs/x.md:src/main/resources/data/minecraft/dimension/overworld.json)"
  cp_refused "$who: a PR that renames a worldgen file away is a worldgen PR"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files added:src/main/resources/data/deepcharter/worldgen/placed_feature/x.json)"
  cp_refused "$who: an added worldgen file is a worldgen change"
  # The colony's pieces, which no chunk places, owe nothing (#2248); every other structure file still does.
  piece=src/main/resources/data/deepcharter/structure/colony/gate.nbt
  other=src/main/resources/data/deepcharter/structure/halls/gate.nbt
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "modified:$piece")"
  cp_allowed "$who: a PR whose only listed file is a colony piece needs no line"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "modified:$other")"
  cp_refused "$who: another structure file still owes a line" "changes worldgen ($other)"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "modified:$piece" "modified:$other")"
  cp_refused "$who: a PR with a colony piece and another structure file owes a line" "changes worldgen ($other)"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "renamed:$piece:$other")"
  cp_refused "$who: a structure file moved out of the colony's folder owes a line"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "renamed:$other:$piece")"
  cp_refused "$who: a structure file moved into the colony's folder owes a line"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE_FILES="$piece"
  cp_allowed "$who: a later colony piece change keeps the measurement"
  printf '{"status":"ahead","files":[{"filename":"%s","previous_filename":"%s"}]}' "$piece" "$other" >"$work/compare.json"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_FIXTURE_COMPARE="$work/compare.json"
  cp_refused "$who: a later move of a structure file into the colony's folder voids the measurement" "the worldgen path $other changed after it"
  for n in 299 300; do
    cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE_FILES="$(seq -s ' ' "$n")"
    if [[ $n == 299 ]]; then
      cp_allowed "$who: $n files after the measurement are all read"
    else
      cp_refused "$who: a full compare list of $n files is refused" "too many files since it to verify"
    fi
  done
done
cp_run mark "$cp_first" "" "$wg_files"
not_logged "mark refuses a worldgen PR with no Cost pair line before writing anything" "^gh api -X POST"
# The balance (#2294): a PR that changes balance/snapshot.txt carries `Balance change: <what and why>`.
# gs_run serves for it: it only sets the body line.
ba_snapshot="STUB_FILES=$(files modified:balance/snapshot.txt)"
ba_allowed() { # <name>
  if [[ $out == *"Balance "* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  gs_run "$who" 7 "" "$ba_snapshot"
  gs_refused "$who: a PR that moves the balance with no line is refused" "no 'Balance change:"
  gs_run "$who" 7 "Balance change: tier 2 parts cost twice as much, so the Mole lasts an hour" "$ba_snapshot"
  ba_allowed "$who: a line with what and why passes"
  gs_run "$who" 7 "Balance change: rebalance" "$ba_snapshot"
  gs_refused "$who: a one-word reason is refused" "no 'Balance change:"
  gs_run "$who" 7 "Balance change: <what and why>" "$ba_snapshot"
  gs_refused "$who: the unfilled template is refused" "no 'Balance change:"
  gs_run "$who" 7 "- Balance change: tier 2 parts cost twice as much" "$ba_snapshot"
  gs_refused "$who: a line not at line start is refused" "no 'Balance change:"
  gs_run "$who" 7 "" "STUB_FILES=$(files renamed:docs/old.txt:balance/snapshot.txt)"
  gs_refused "$who: moving the snapshot away is a change to it" "no 'Balance change:"
  gs_run "$who" 7 "" "STUB_FILES=$(files modified:balance/cave-ore.txt)"
  ba_allowed "$who: the survey alone needs no line"
done
gs_run mark 7 "" "$ba_snapshot"
not_logged "mark refuses a balance PR with no line before writing anything" "^gh api -X POST"
# The limits of the balance (#2315): a PR that changes balance/limits.txt links a comment that is a user decision.
bl_limits="STUB_FILES=$(files modified:balance/limits.txt)"
bl_link="https://github.com/pkeppeler/deepcharter/issues/2267#issuecomment-123"
bl_allowed() { # <name>
  if [[ $out == *"user's decision"* || $out == *"User decision"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  gs_run "$who" 7 "" "$bl_limits"
  gs_refused "$who: a PR that changes a limit with no decision is refused" "no 'User decision:"
  gs_run "$who" 7 "User decision: they said it is fine" "$bl_limits"
  gs_refused "$who: a decision with no link is refused" "no 'User decision:"
  gs_run "$who" 7 "User decision: https://github.com/pkeppeler/other/issues/1#issuecomment-1" "$bl_limits"
  gs_refused "$who: a link to another repo is refused" "no 'User decision:"
  gs_run "$who" 7 "User decision: $bl_link" "$bl_limits" "STUB_DECISION=$bl_link${nl}**User decision (2026-12-24)**${nl}raise it"
  bl_allowed "$who: a linked decision passes"
  gs_run "$who" 7 "User decision: $bl_link" "$bl_limits" "STUB_DECISION=$bl_link${nl}I think we may raise it"
  gs_refused "$who: a link to any other comment is refused" "no comment here that starts with"
  gs_run "$who" 7 "User decision: $bl_link" "$bl_limits" "STUB_DECISION=${bl_link/2267/9}${nl}**User decision**"
  gs_refused "$who: a comment of another issue than the link says is refused" "no comment here that starts with"
  gs_run "$who" 7 "User decision: $bl_link" "$bl_limits"
  gs_refused "$who: a comment that is not there is refused" "no comment here that starts with"
  gs_run "$who" 7 "" "STUB_FILES=$(files removed:balance/limits.txt)"
  gs_refused "$who: taking the limits away is a change to them" "no 'User decision:"
  gs_run "$who" 7 "" "STUB_FILES=$(files added:balance/limits.txt)"
  bl_allowed "$who: the first limits need no decision"
done
# A known miss that is mended or shrinks needs no decision (#2316); every other change to the file does.
bl_patch() { # <allowed|refused> <name> <changed line>...
  local want=$1 name=$2 patch='@@ -1,3 +1,3 @@ limits' line
  shift 2
  for line in ' # a comment' "$@" ' payoff_least 0.05'; do patch+=$nl$line; done
  gs_run mark 7 "" "$bl_limits" "STUB_LIMITS_PATCH=$patch"
  if [[ $want == allowed ]]; then bl_allowed "$name"; else gs_refused "$name" "no 'User decision:"; fi
}
bl_patch allowed "a mended miss needs no decision" '-miss payoff engine 1: 0.04'
bl_patch allowed "a payoff nearer its range needs none" '-miss payoff engine 1: 0.04' '+miss payoff engine 1: 0.045'
bl_patch allowed "a pace less too soon needs none" '-miss pace layer 2, too soon: 30' '+miss pace layer 2, too soon: 40'
bl_patch allowed "a loss less too dear needs none" '-miss stakes layer 3, a tow, too dear: 10.3' '+miss stakes layer 3, a tow, too dear: 9'
bl_patch refused "a payoff further from its range" '-miss payoff engine 1: 0.04' '+miss payoff engine 1: 0.03'
bl_patch refused "a loss that is dearer" '-miss stakes layer 3, a tow, too dear: 9' '+miss stakes layer 3, a tow, too dear: 10.3'
bl_patch refused "a new miss" '+miss payoff engine 2: 0.01'
bl_patch refused "a miss under another name" '-miss payoff engine 1: 0.04' '+miss payoff engine 2: 0.04'
bl_patch refused "a mended miss beside a wider range" '-miss payoff engine 1: 0.04' '-payoff_least 0.05' '+payoff_least 0.03'
bl_patch refused "a changed comment" '-# the user' '+# anyone'
# The rules of the balance model and the list of where money moves (#2315): a PR that changes one says why.
br_rules=src/gametest/java/io/github/pkeppeler/deepcharter/test/support/balance/Rules.java
br_allowed() { # <name>
  if [[ $out == *"Balance rules"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  for file in balance/money-moves.txt "$br_rules" "${br_rules%/*}"/{Buy,Assumption,Effect,Ready,Hazards}.java \
    "${br_rules%/balance/*}"/{MoneyMoves,EarlyRunModel}.java; do
    gs_run "$who" 7 "" "STUB_FILES=$(files "modified:$file")"
    gs_refused "$who: a change to ${file##*/} with no line is refused" "no 'Balance rules:"
    gs_run "$who" 7 "Balance rules: because" "STUB_FILES=$(files "modified:$file")"
    gs_refused "$who: a one-word reason for ${file##*/} is refused" "no 'Balance rules:"
    gs_run "$who" 7 "Balance rules: the flare gun is a choice, bought once" "STUB_FILES=$(files "modified:$file")"
    br_allowed "$who: a change to ${file##*/} that says why passes"
  done
  gs_run "$who" 7 "" "STUB_FILES=$(files "added:$br_rules")"
  br_allowed "$who: the first rules need no line"
  gs_run "$who" 7 "" "STUB_FILES=$(files "removed:${br_rules%/*}/Stakes.java")"
  gs_refused "$who: taking a file of the model away is a change to it" "no 'Balance rules:"
  gs_run "$who" 7 "" "STUB_FILES=$(files "renamed:${br_rules%/balance/*}/Stakes.java:${br_rules%/*}/Stakes.java")"
  gs_refused "$who: moving a file out of the model is a change to it" "no 'Balance rules:"
  gs_run "$who" 7 "" "STUB_FILES=$(files "modified:${br_rules%/balance/*}/OreBlocks.java")"
  br_allowed "$who: another file of the test support needs no line"
done
# The user's sign-off (#2258): a PR whose closing issue carries needs-signoff is refused. The labels are the ISSUE's
# (#12, from the branch), not the PR's. gs_run serves: it runs mark, the merge or the preflight.
so_refused() { # <name> <message part>
  if [[ $rc -eq 1 && $out == *"$2"* ]] && ! grep -qE '^gh api -X (PUT|POST)' "$LOG"; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi
}
for who in mark merge preflight; do
  gs_run "$who" 7 "" "STUB_ISSUE_LABELS=playtest-feedback
needs-signoff"
  so_refused "$who: a PR that closes a needs-signoff issue is refused" "closes #12, which is labelled 'needs-signoff'"
  printed "$who: says what to do about a needs-signoff issue" "swap the label for 'signed-off'"
  gs_run "$who" 7 "" "STUB_ISSUE_LABELS=playtest-feedback
signed-off"
  exited "$who: a PR that closes a signed-off issue passes" 0
  count "$who: reads the labels of the closing issue" "^gh api repos/pkeppeler/deepcharter/issues/12/labels?per_page=100 " 1
  gs_run "$who" 7 "" STUB_ISSUE_LABELS_FAIL=1
  so_refused "$who: issue labels that cannot be read are refused" "could not read the labels of issue #12"
done
gs_run mark 7 "" "STUB_LABELS=signed-off" "STUB_ISSUE_LABELS=needs-signoff"
so_refused "mark: a signed-off label on the PR does not stand for the issue's" "labelled 'needs-signoff'"
run_check STUB_ISSUE_LABELS=needs-signoff
exited "check refuses a needs-signoff issue" 1
# merge-pr.sh calls the lib's steps one at a time, interleaved with its other checks, and mark calls them through
# check_pr_body_and_labels, its loads and then PR_BODY_CHECKS: the two lists must hold the same steps.
lib=$tools/lib/pr-body-checks.sh
wrapped=$(sed -n '/^check_pr_body_and_labels() {$/,/^}$/p' "$lib" | sed -n 's/^  \(load_[a-z_]*\)$/\1/p'
  sed -n '/^PR_BODY_CHECKS=(/,/)$/p' "$lib" | grep -oE 'check_[a-z_]+')
# check_ci_gate and check_client_suite_ran are the CI half (tools/lib/ci-gate.sh), which mark never runs.
called=$(grep -oE '^(check|load)_[a-z_]+' "$script" | grep -vE '^check_(ci_gate|client_suite_ran)$' || true)
[[ -n $wrapped ]] || { echo "cannot read check_pr_body_and_labels from $lib" >&2; exit 1; }
if [[ $(sort <<<"$wrapped") == "$(sort -u <<<"$called")" ]]; then
  pass "merge-pr.sh and check_pr_body_and_labels call the same steps"
else
  fail "keep the two lists in step: check_pr_body_and_labels calls [$(tr '\n' ' ' <<<"$wrapped")] but merge-pr.sh calls [$(sort -u <<<"$called" | tr '\n' ' ')]"
fi

# mark runs the merge gate's closing-reference, demo and map checks (tools/lib/pr-body-checks.sh), and never waits for CI.
SCRIPT=$mark run_script STUB_SHA=def456 STUB_REMOTE_SHA=abc123
exited "mark refuses a head that lags the pushed branch" 1
printed "mark names both shas and the fix" "head def456 on GitHub but origin/12-some-slug is at abc123 (wait and retry)"
not_logged "mark stale head refused before commenting" "^gh api -X POST"
SCRIPT=$mark run_script STUB_REMOTE_SHA=
exited "mark refuses a branch missing on origin" 1
printed "mark names the missing branch" "origin has no branch 12-some-slug"
SCRIPT=$mark run_script STUB_LSREMOTE_FAIL=1
exited "mark refuses when origin is unreadable" 1
printed "mark names the unreadable origin" "could not read origin/12-some-slug"
SCRIPT=$mark run_script
logged "mark reads the branch tip" "git ls-remote origin refs/heads/12-some-slug"
SCRIPT=$mark run_script "STUB_BODY=nothing closes"
exited "mark refuses a body with no closing reference" 1
printed "mark names the closing fix" "has no closing reference (put 'Closes #12' in the body)"
not_logged "mark refused before writing anything" "^gh api -X POST"
SCRIPT=$mark run_script STUB_FILES="$(files modified:src/main/A.java)" STUB_LABELS=infra
exited "mark refuses an in-game PR with no demo" 1
printed "mark names the demo fix" "changes in-game code (src/main/A.java) with no demo"
SCRIPT=$mark run_script STUB_LABELS=gameplay STUB_BODY="Closes #12"
exited "mark refuses a gameplay PR with no map change line" 1
printed "mark names the map fix" "No map change: <reason>"
SCRIPT=$mark run_script STUB_LABELS=gameplay STUB_BODY="Closes #12
No map change: tooling only"
exited "mark passes a gameplay PR with a map change line" 0
SCRIPT=$mark run_script STUB_MAP_STALE="$(printf 'n1\tplanned\t#12')"
exited "mark refuses a stale map node" 1
printed "mark names the stale node" "the node is still planned"
SCRIPT=$mark run_script
not_logged "mark does not wait for CI" "check-runs"
SCRIPT=$mark run_script STUB_ORIGIN=git@github.com:someone/else.git
exited "mark refuses wrong origin" 1
not_logged "mark wrong origin calls no gh" "^gh"
reset
rc=0
out=$(PATH="$work/bin:$PATH" bash "$mark" "7 --x" 2>&1) || rc=$?
exited "mark rejects bad argument" 2
not_logged "mark bad argument calls no gh" "^gh"

echo
echo "$cases cases, $failures failed"
[[ $failures -eq 0 ]]
