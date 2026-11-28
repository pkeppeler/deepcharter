#!/usr/bin/env bash
# Usage: tools/cost-pair.sh [--pairs N] [--rounds R] [--base <ref>] [--out <dir>] [<world>...]
#
# The campaign cost gate (ADR 0120, amending ADR 0086): measures this checkout (the branch) and <ref> (default
# origin/main, the base) in one session on this machine, and judges each band of the branch against the base's.
#
# It checks the base out into a worktree under <dir>, builds both trees before any reading, then runs
# CampaignCostTest's measured run once per tree per pair through each tree's own tools/cost-run.sh, R rounds each
# (default 6), interleaved A B B A A B B A ... (A the base), so a drift over the session falls on both trees alike.
# Each tree's runs go to its own pool file in <dir> (base.tsv, branch.tsv; <dir> defaults to a new temp directory
# and is kept, the worktree is not). Last, tools/cost_pair.py judges the pools: per band and pair, the branch run's
# marginal CPU per filled row over the base run's, and the band is over when the pairs' geometric mean is above
# cost_pair.LIMIT. N defaults to cost_pair.PAIRS, the fewest the judge takes.
#
# Worlds: none means every band's window and floor. A branch that adds a band names them all and the reference too
# (tall_layer tall_layer_floor), since a new band has no base to pair with and is held to ADR 0086's bar on it; the
# reference's ratio is then also printed for every band, as a tracked figure. Each band needs its floor.
#
# Each run waits for the load average to fall, as cost-run.sh does (DEEPCHARTER_COST_WAIT, default here 600 s), and
# prints cost-run.sh's lines, LOADED verdict included. Read a LOADED run before trusting the verdict.
# A base run whose own test fails (a tree older than ADR 0120 asserts its absolute bar once its pool is full) is
# kept when it wrote its readings.
#
# Exit status: cost_pair.py's (0 within, 1 a band over, 2 not judged), 2 for a usage error, and a run's own status
# when it wrote no readings.
set -euo pipefail

usage() {
  echo "usage: tools/cost-pair.sh [--pairs N] [--rounds R] [--base <ref>] [--out <dir>] [<world>...]" >&2
  exit 2
}
here=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
pairs=
rounds=6
base_ref=origin/main
out=
while [[ ${1-} == --* ]]; do
  case $1 in
    --pairs | --rounds)
      [[ ${2-} =~ ^[1-9][0-9]*$ ]] || usage
      [[ $1 == --pairs ]] && pairs=$2 || rounds=$2
      ;;
    --base) [[ -n ${2-} ]] || usage; base_ref=$2 ;;
    --out) [[ -n ${2-} ]] || usage; out=$2 ;;
    *) usage ;;
  esac
  shift 2
done
if [[ -z $pairs ]]; then
  pairs=$("$here/tools/py" -c 'import sys; sys.path.insert(0, sys.argv[1]); import cost_pair; print(cost_pair.PAIRS)' \
    "$here/tools")
fi
worlds=$(IFS=,; echo "$*")
if [[ -z $worlds ]]; then
  worlds=campaign_surface,campaign_surface_floor,campaign_layer_1,campaign_layer_1_floor
  worlds+=,campaign_layer_2,campaign_layer_2_floor,campaign_layer_3,campaign_layer_3_floor
fi
cd "$here"
sha=$(git rev-parse --verify "$base_ref^{commit}") || { echo "cost-pair.sh: no commit $base_ref" >&2; exit 2; }
if [[ -z $out ]]; then
  out=$(mktemp -d)
fi
mkdir -p "$out"
out=$(cd "$out" && pwd)
for f in base.tsv branch.tsv; do
  if [[ -e $out/$f ]]; then
    echo "cost-pair.sh: $out/$f exists: a pool holds one session's runs, so pick a new --out" >&2
    exit 2
  fi
done
tree=$out/base-tree
remove_tree() { git -C "$here" worktree remove --force "$tree" 2>/dev/null || true; }
trap remove_tree EXIT
git worktree add --quiet --detach "$tree" "$sha"
echo "[cost-pair] base $base_ref ($sha) in $tree, branch $here, $pairs pairs of $rounds rounds, pools in $out"

# Both trees are built before the first reading, so no compile lands in one.
for dir in "$tree" "$here"; do
  (cd "$dir" && ./gradlew --quiet --no-daemon runGameTest -x runGameTest) || { echo "cost-pair.sh: $dir does not build" >&2; exit 1; }
done

run_one() { # run_one <tree dir> <pool file>
  local before after status=0
  before=$(wc -l <"$2" 2>/dev/null || echo 0)
  DEEPCHARTER_COST_WAIT=${DEEPCHARTER_COST_WAIT:-600} DEEPCHARTER_CAMPAIGN_COST_POOL=$2 \
    "$1/tools/cost-run.sh" campaign "$rounds" ${worlds//,/ } || status=$?
  after=$(wc -l <"$2" 2>/dev/null || echo 0)
  if [[ $after -le $before ]]; then
    echo "cost-pair.sh: the run in $1 wrote no readings (exit $status)" >&2
    exit $((status == 0 ? 1 : status))
  fi
  if [[ $status -ne 0 ]]; then
    echo "[cost-pair] the run in $1 exited $status; its readings are kept"
  fi
}

for ((pair = 1; pair <= pairs; pair++)); do
  if ((pair % 2 == 1)); then order="base branch"; else order="branch base"; fi
  for side in $order; do
    echo "[cost-pair] pair $pair of $pairs: $side"
    if [[ $side == base ]]; then run_one "$tree" "$out/base.tsv"; else run_one "$here" "$out/branch.tsv"; fi
  done
done
status=0
"$here/tools/py" "$here/tools/cost_pair.py" "$out/base.tsv" "$out/branch.tsv" || status=$?
echo "[cost-pair] pools kept in $out"
exit "$status"
