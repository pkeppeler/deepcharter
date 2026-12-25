#!/usr/bin/env bash
# Tests that check_cost_pair (tools/lib/pr-body-checks.sh, through tools/lib/cost-reach.sh) refuses a `Cost pair` line
# whose bands do not cover what the change reaches (#2451, ADR 0124), over real git with this checkout's own data: a bare
# origin whose main is this tree's worldgen without tools/cost_reach.py (a base from before it) or with it, and a PR that
# changes layer 1's ore. A stub gh answers the compare. Never talks to GitHub.
# repo-lint: not-run it walks the worldgen data about 15 times, 16 s, and adds 13 s to the lints of every push
# Usage: tools/tests/cost-reach.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com
mkdir "$work/bin"
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
[[ $1 == api && $2 == */compare/* ]] || exit 1
printf 'ahead\n0\n'
STUB
chmod +x "$work/bin/gh"
export PATH="$work/bin:$PATH"

failures=0
pass() { echo "ok   $1"; }
fail() { echo "FAIL $1"; failures=$((failures + 1)); }

data=src/main/resources/data/deepcharter/worldgen
ore=$data/feature/fill_deep_claim.json
git init -q --bare -b main "$work/origin.git"
git clone -q "$work/origin.git" "$work/r" 2>/dev/null
cd "$work/r"
mkdir -p src/main/resources src/gametest/resources src/gametest/java/io/github/pkeppeler/deepcharter/test tools
cp -R "$root/src/main/resources/data" src/main/resources/
cp -R "$root/src/gametest/resources/data" src/gametest/resources/
cp -R "$root/src/gametest/templates" src/gametest/
cost_test=src/gametest/java/io/github/pkeppeler/deepcharter/test/CampaignCostTest.java
cp "$root/$cost_test" "$cost_test"
git add -A && git commit -qm "before the tool" && git push -q origin main
old=$(git rev-parse HEAD)
echo "# the tool" >tools/cost_reach.py
git add -A && git commit -qm "with the tool"
new=$(git rev-parse HEAD)

# pr <base> <file to change>...: a PR head off <base> with a space added to each file; main stands at <base>.
pr() {
  local base=$1 file
  shift
  git push -qf origin "$base:main"
  git checkout -q -B pr "$base"
  for file in "$@"; do echo >>"$file"; done
  git add -A && git commit -qm change && git push -qf origin pr:refs/pull/7/head
  head=$(git rev-parse HEAD)
}
# gate <what follows the sha in the line>: check_cost_pair on the PR; sets rc and out.
gate() {
  rc=0
  # shellcheck disable=SC2034 # the sourced lib reads them
  out=$(
    repo=pkeppeler/deepcharter
    # shellcheck source=/dev/null
    source "$root/tools/lib/pr-body-checks.sh"
    pr=7 COST_PAIR_FIRST_PR=1 sha=$head body="Cost pair ($head): $1" pr_files="modified"$'\t'"$ore"$'\t'
    check_cost_pair 2>&1
  ) || rc=$?
}
allowed() { if [[ $rc -eq 0 ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi; }
refused() { # refused <name> <part of the reason>
  if [[ $rc -eq 1 && $out == *"$2"* ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi
}
within="every band within, 10 pairs against ${old:0:12}"
why="accepted: the richer ore is the point"

pr "$new" "$ore"
gate "$within, judged layer_1"
allowed "the one band reached"
gate "$within, judged surface layer_1 layer_2 layer_3 layer_4."$'\r'
allowed "every band, with a trailing period and CRLF"
gate "$within, judged layer_2"
refused "another band than the one reached" "the change also reaches layer_1 (deepcharter/worldgen/feature/fill_deep_claim.json <-"
gate "over, judged layer_1, $why"
allowed "an accepted cost of the band reached"
gate "over, judged surface, $why"
refused "an accepted cost of another band" "also reaches layer_1"
gate "over, judged layer_1, accepted: fine"
refused "an accepted cost with a one-word reason" "but its body has no"
gate "$within, judged"
refused "a line cut off after judged" "but its body has no"
gate "$within"
refused "a line without its bands from a commit that has the tool" "names no bands"
gate "over, $why"
refused "an accepted cost without its bands from a commit that has the tool" "names no bands"

pr "$old" "$ore"
gate "$within"
allowed "a line without bands from before the tool is one of all bands"
gate "over, $why"
allowed "and so is an accepted cost"
gate "$within, judged layer_1"
allowed "a run from before the tool, judged again by it"
gate "$within, judged layer_2"
refused "which must cover the reach too" "also reaches layer_1"

pr "$new" "$ore" "$data/noise/claim_contact.json"
gate "$within, judged layer_1"
refused "a noise every band reads beside the ore" "also reaches surface ("
pr "$new" "$ore" "$data/feature/fill_garden.json"
gate "$within, judged layer_1"
refused "a second layer's ore" "also reaches layer_3 ("
gate "$within, judged layer_3 layer_1"
allowed "both layers, in any order"

# A tool that fails says nothing about the reach.
mkdir "$work/broken"
cp -R "$root/tools" "$work/broken/tools"
echo 'import sys; print("boom", file=sys.stderr); sys.exit(3)' >"$work/broken/tools/cost_reach.py"
cp "$root/.python-version" "$work/broken/"
real_root=$root
root=$work/broken
gate "$within, judged layer_1 layer_3"
refused "a tool that fails" "could not work out what the change reaches (exit 3): boom"
root=$real_root

[[ $failures -eq 0 ]] || { echo "$failures failed"; exit 1; }
echo "all passed"
