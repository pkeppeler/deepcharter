#!/usr/bin/env bash
# Tests tools/cost-pair.sh: the A B B A order of the two trees, one pool file per tree, the base checked out at the ref
# and removed after, the build of both before the first run, a base run that fails but wrote its readings kept, a run
# with no readings stopping the session, a reused pool refused, and the judge's exit status passed on. It runs in a
# temp git repo whose tools/cost-run.sh, gradlew and cost_pair.py are stubs (no JVM, no Python judge).
# Usage: tools/tests/cost-pair.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

failures=0
check() { # check <description> <condition-result: 0 = ok>
  if [[ $2 -eq 0 ]]; then echo "ok   $1"; else echo "FAIL $1"; failures=$((failures + 1)); fi
}
same() { # same <description> <actual> <expected>
  if [[ $2 == "$3" ]]; then check "$1" 0; else check "$1 (got '$2', want '$3')" 1; fi
}

repo=$work/repo
mkdir -p "$repo/tools"
cp "$tools/cost-pair.sh" "$tools/py" "$repo/tools/"
cp "$tools/../.python-version" "$repo/"
# The stub run logs which tree ran (its marker file), its rounds, worlds and pool, and appends one reading line to
# the pool unless STUB_NO_READINGS names that tree. STUB_FAIL_TREE makes that tree's run exit 1 after writing.
cat >"$repo/tools/cost-run.sh" <<'S'
#!/usr/bin/env bash
here=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
side=$(cat "$here/side")
echo "$side $2 ${*:3} $(basename "$DEEPCHARTER_CAMPAIGN_COST_POOL") wait=$DEEPCHARTER_COST_WAIT" >> "$STUB_LOG"
[[ ${STUB_NO_READINGS:-} == "$side" ]] && exit 4
echo "reading" >> "$DEEPCHARTER_CAMPAIGN_COST_POOL"
[[ ${STUB_FAIL_TREE:-} == "$side" ]] && exit 1
exit 0
S
cat >"$repo/gradlew" <<'S'
#!/usr/bin/env bash
echo "build $(cat side) $*" >> "$STUB_LOG"
S
cat >"$repo/tools/cost_pair.py" <<'S'
import sys
PAIRS = 3
if __name__ == "__main__":
    print("judge", *[p.rsplit("/", 1)[1] for p in sys.argv[1:]])
    sys.exit(int(open(sys.argv[1].rsplit("/", 1)[0] + "/judge-status").read()) if len(sys.argv) > 2 else 0)
S
echo base >"$repo/side"
chmod +x "$repo/tools/cost-run.sh" "$repo/gradlew" "$repo/tools/cost-pair.sh"
git -C "$repo" init --quiet
git -C "$repo" -c user.email=t@t -c user.name=t add -A
git -C "$repo" -c user.email=t@t -c user.name=t commit --quiet -m base
git -C "$repo" tag base
# The branch is the same checkout with its marker changed (uncommitted, as a dirty tree is measured too).
echo branch >"$repo/side"

run() { # run <judge status> <args...>: sets status; output in $work/out
  status=0
  : >"$work/log"
  rm -rf "$work/pools"
  mkdir -p "$work/pools"
  echo "$1" >"$work/pools/judge-status"
  shift
  STUB_LOG=$work/log "$repo/tools/cost-pair.sh" --base base --out "$work/pools" "$@" >"$work/out" 2>&1 || status=$?
}

run 0 --rounds 4 campaign_layer_1 campaign_layer_1_floor
same "within: exit 0" "$status" 0
same "both trees build first, base first" "$(grep '^build' "$work/log" | cut -d' ' -f2 | tr '\n' ' ')" "base branch "
same "the runs go A B B A A B" "$(grep -v '^build' "$work/log" | cut -d' ' -f1 | tr '\n' ' ')" \
  "base branch branch base base branch "
same "each run takes the rounds and worlds" "$(sed -n 3p "$work/log")" \
  "base 4 campaign_layer_1 campaign_layer_1_floor base.tsv wait=600"
same "the branch's pool is its own" "$(sed -n 4p "$work/log" | cut -d' ' -f5)" "branch.tsv"
same "three readings in each pool" "$(wc -l <"$work/pools/base.tsv" | tr -d ' ') $(wc -l <"$work/pools/branch.tsv" | tr -d ' ')" "3 3"
grep -qx "judge base.tsv branch.tsv" "$work/out"
check "the judge reads base then branch" $?
same "the base worktree is removed" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1

run 0 --pairs 2
same "--pairs 2 runs four" "$(grep -vc '^build' "$work/log")" 4
same "the default worlds are every window and floor" "$(sed -n 3p "$work/log")" \
  "base 6 campaign_surface campaign_surface_floor campaign_layer_1 campaign_layer_1_floor campaign_layer_2 campaign_layer_2_floor campaign_layer_3 campaign_layer_3_floor base.tsv wait=600"
run 1
same "a band over: exit 1" "$status" 1
run 2
same "not judged: exit 2" "$status" 2

STUB_FAIL_TREE=base run 0
same "a failing base run with readings is kept" "$status" 0
grep -q "exited 1; its readings are kept" "$work/out"
check "and says so" $?

STUB_NO_READINGS=branch run 0
same "a run with no readings stops with its status" "$status" 4
same "after the first branch run" "$(grep -vc '^build' "$work/log")" 2
same "and still removes the worktree" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1

status=0
echo old >"$work/pools/base.tsv"
STUB_LOG=$work/log "$repo/tools/cost-pair.sh" --base base --out "$work/pools" >"$work/out" 2>&1 || status=$?
same "a used pool is refused" "$status" 2

status=0
"$repo/tools/cost-pair.sh" --pairs x >"$work/out" 2>&1 || status=$?
same "a bad count is a usage error" "$status" 2

if [[ $failures -gt 0 ]]; then
  echo "$failures failed"
  exit 1
fi
echo "all passed"
