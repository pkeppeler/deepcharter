#!/usr/bin/env bash
# Tests tools/record-merge-ref.sh (#2490) with a real git merge ref on a local origin, a stub gh for the API and a stub
# sleep, and that record-evidence.yml checks out only the sha it picks.
# Usage: tools/tests/record-merge-ref.test.sh
# repo-lint
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
script=$root/tools/record-merge-ref.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@t GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@t

failures=0
check() { if [[ $2 == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: expected [$3] got [$2]"; failures=$((failures + 1)); fi; }
has() { if [[ $out == *"$2"* ]]; then echo "ok   $1"; else echo "FAIL $1 (out: $out)"; failures=$((failures + 1)); fi; }

mkdir -p "$work/bin"
# The pulls call prints $work/pull, the compare call $work/compare; a missing file is a failed call.
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
case $2 in
  */compare/*) cat "$STATE/compare" ;;
  */pulls/*) cat "$STATE/pull" ;;
  *) exit 1 ;;
esac
STUB
# Each sleep is logged and runs $work/on-sleep, so a test can let GitHub catch up.
cat >"$work/bin/sleep" <<'STUB'
#!/usr/bin/env bash
echo "$1" >>"$STATE/sleeps"
[[ ! -f $STATE/on-sleep ]] || bash "$STATE/on-sleep"
STUB
chmod +x "$work/bin/gh" "$work/bin/sleep"

git init -q --bare "$work/origin.git"
git init -q -b main "$work/seed"
tree=$(git -C "$work/seed" mktree </dev/null)
# commit <message> [parent...]: a commit in the seed repo; COMMIT_DATE sets when it was made.
commit() {
  local args=(-m "$1") p
  for p in "${@:2}"; do args+=(-p "$p"); done
  GIT_COMMITTER_DATE=${COMMIT_DATE:-$(date +%s) +0000} git -C "$work/seed" commit-tree "${args[@]}" "$tree"
}
old_main=$(commit old-main)
new_main=$(commit new-main "$old_main")
old_head=$(commit old-head "$old_main")
head=$(commit head "$old_head")
# merge_ref <first parent> <second parent>: points PR 7's merge ref at a new merge of the two and prints it.
merge_ref() {
  local sha
  sha=$(commit merge "$1" "$2")
  git -C "$work/seed" push -q -f "$work/origin.git" "$sha:refs/pull/7/merge"
  echo "$sha"
}
export -f commit merge_ref
export work tree

answer() { echo "${1:-open} ${2:-true} $head $new_main main" >"$work/pull"; } # [state] [mergeable]
reset_state() {
  rm -rf "$work/pr" "$work/sleeps" "$work/on-sleep" "$work/compare" "$work/output"
  git init -q "$work/pr"
  git -C "$work/pr" remote add origin "file://$work/origin.git"
  : >"$work/output"
  answer
}
run() { # sets rc and out
  rc=0
  out=$(cd "$work/pr" && PATH="$work/bin:$PATH" STATE="$work" GITHUB_OUTPUT="$work/output" bash "$script" 7 2>&1) || rc=$?
}
sleeps() { if [[ -f $work/sleeps ]]; then awk '{ s += $1 } END { print NR " " s }' "$work/sleeps"; else echo none; fi; }

# A fresh merge ref.
reset_state
merge=$(merge_ref "$new_main" "$head")
run
check "a fresh ref passes" "$rc" 0
check "it outputs the merge, the head and the base" "$(tr '\n' ' ' <"$work/output")" "sha=$merge head=$head base=$new_main "
check "it leaves the merge in FETCH_HEAD" "$(git -C "$work/pr" rev-parse FETCH_HEAD)" "$merge"
check "it does not wait" "$(sleeps)" none

# The case of #2490: the PR conflicts, so the ref still holds an old head on an old main.
reset_state
merge_ref "$old_main" "$old_head" >/dev/null
answer open false
run
check "a stale ref of a conflicting PR fails" "$rc" 1
has "it says what to do" "::error::PR #7 conflicts with main, so its merge ref is an old version. Merge main into the branch, push, and record again."
check "it fails at once" "$(sleeps)" none
check "it outputs nothing" "$(cat "$work/output")" ""

# The second parent is not the head and stays so: waited for a minute, then refused.
reset_state
merge_ref "$new_main" "$old_head" >/dev/null
run
check "a ref that never gets the head fails" "$rc" 1
check "it waited 60 s" "$(sleeps)" "6 60"
has "it names both heads" "the merge ref holds head ${old_head:0:8}, not ${head:0:8}"
has "it says to merge and record again" "Merge the base branch into the branch, push, and record again."

# A ref that is only late.
reset_state
merge_ref "$new_main" "$old_head" >/dev/null
echo "merge_ref $new_main $head >/dev/null" >"$work/on-sleep"
run
check "a late ref passes once it arrives" "$rc" 0
check "it waited once" "$(sleeps)" "1 10"

reset_state
merge_ref "$new_main" "$head" >/dev/null
answer open null
echo "echo 'open true $head $new_main main' >'$work/pull'" >"$work/on-sleep"
run
check "an unknown mergeable state is waited for" "$rc $(sleeps)" "0 1 10"
reset_state
answer open null
run
check "one that stays unknown fails" "$rc" 1
has "and says so" "GitHub has not said whether it merges with main"

# An older base: the usual lag under 13 hours, stale over it, and fine when it holds the base GitHub names.
reset_state
merge_ref "$old_main" "$head" >/dev/null
echo behind >"$work/compare"
run
check "a young merge on an older main passes" "$rc" 0
has "it says the main is older" "::notice::The merge ref is on main at ${old_main:0:8}"
reset_state
COMMIT_DATE="$(($(date +%s) - 14 * 3600)) +0000" merge_ref "$old_main" "$head" >/dev/null
echo behind >"$work/compare"
run
check "a merge over 13 hours old on an older main fails" "$rc" 1
has "it says why" "over 12 hours old and on an older main"
echo ahead >"$work/compare"
run
check "an old merge that holds the reported base passes" "$rc" 0

reset_state
answer closed null
run
check "a closed PR fails at once" "$rc $(sleeps)" "1 none"
reset_state
rm "$work/pull"
run
check "an API that never answers fails" "$rc" 1
has "and says so" "GitHub's API did not answer"

# The workflow: one job picks the sha, and no job checks out the moving ref.
workflow=$root/.github/workflows/record-evidence.yml
check "no job checks out the merge ref by name" "$(grep -c 'ref:.*refs/pull' "$workflow" || true)" 0
# shellcheck disable=SC2016 # the workflow expressions are matched as written
check "compile checks out the picked sha" "$(grep -c 'ref: ${{ steps.merge.outputs.sha }}' "$workflow")" 1
# shellcheck disable=SC2016
check "capture and publish check out the same sha" "$(grep -c 'ref: ${{ needs.compile.outputs.sha }}' "$workflow")" 2

[[ $failures -eq 0 ]] || { echo "$failures failure(s)"; exit 1; }
echo "all passed"
