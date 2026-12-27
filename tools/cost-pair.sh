#!/usr/bin/env bash
# Usage: tools/cost-pair.sh [--pairs N] [--rounds R] [--base <ref>] [--out <dir> | --resume <dir>] [<world>...]
#
# The campaign cost gate (ADR 0124, amending ADR 0086): measures this checkout (the branch) and its merge base with <ref>
# (default origin/main, fetched first) in one session on this machine, and judges each band of the branch against the
# base's. The merge base, not <ref>'s tip, so the pairs measure the branch's own change and nothing main gained since.
#
# It checks the base out into a worktree under <dir>, builds both trees before any reading, then runs
# CampaignCostTest's measured run once per tree per pair through each tree's own tools/cost-run.sh, R rounds each
# (default 6, even), interleaved A B B A A B B A ... (A the base), so a drift over the session falls on both trees alike.
# Each tree's runs go to its own pool file in <dir> (base.tsv, branch.tsv; <dir> defaults to a new temp directory
# and is kept, the worktree is not). Last, tools/cost_pair.py judges the pools (its header says how). N defaults to
# cost_pair.PAIRS, the fewest the judge takes, and must be even.
#
# The full-list runs (#2516): the absolute ceiling is judged on runs that started every world alone (cost_pair.py's
# header says why, and how many). So after pairs of a short list come the runs of the branch that the judge says are
# missing, over every band's window and floor and the reference, about 10 minutes each, into <dir>/full.tsv. It says
# none when the pairs are such runs and no band is new, or when the pairs cannot be judged anyway. They run in a worktree
# of the branch sha, so a HEAD that moved meanwhile changes nothing. A LOADED one is dropped and taken again like a pair.
#
# Worlds: none means the window and floor of each band the change can reach, and always the reference (tall_layer and its
# floor), in both trees. The reference feeds the absolute ceiling and a new band's bar, and its ratio is printed for every
# band. Each band needs its floor. Worlds given by hand are measured as given, but a reached band left out is not judged
# (exit 2).
#
# Both trees of a pair run the same worlds in the same order (#2687): those of the list that both commits'
# CampaignCostTest names. The rounds turn the order round, and a world's CPU holds leftovers of the one before it, so a
# world in one tree's run alone moves its neighbours there. A band only the branch names (a new band) is therefore in no
# pair: the full-list runs above hold it beside the reference, and the judge asks for 10 of them, not 3, about an hour
# and a half more than the pairs. It needs a clean tree, since they measure the commit. A world the branch no longer
# names is refused before any build: the judge has no rule for a band that is gone.
#
# The bands (#2451): tools/cost_reach.py works out from both commits' files which bands the change can reach, and its
# header says how; in doubt, every one. Its answer goes to <dir>/reach, and the judge judges the reached bands and prints
# the others as not reached. Uncommitted changes are not in a commit, so a dirty tree reaches every band.
#
# A disturbed pair is measured again. When cost-run.sh marks either run of a pair LOADED (a foreign process took more
# than DEEPCHARTER_COST_MAX_LOAD cores), both runs' readings are cut from the pools and the pair runs again, up to
# 2 more times; a third LOADED attempt stops the session (exit 3). Each run waits for the load average to fall first
# (DEEPCHARTER_COST_WAIT, default here 600 s). A base run whose own test fails but wrote its readings is kept (a tree
# older than ADR 0124 asserts its absolute bar once its pool is full); a branch run that fails stops the session.
#
# On a clean branch tree it ends with the line for the PR body, which the merge gate reads for a PR that changes the
# worldgen paths in tools/cost-paths.txt: `Cost pair (<branch sha>): every band within, N pairs against <base sha>, judged
# <band> ...`, or for a branch judged over, the start of a line its author completes with why the cost is accepted. The
# merge gate works the reach out again and refuses a line that does not name every band of it (tools/lib/cost-reach.sh).
#
# Exit status: cost_pair.py's (0 within, 1 a band over, 2 not judged), 2 for a usage error, 3 for a machine that stayed
# loaded, and a run's own status when it wrote no readings or a branch run failed.
#
# Status file (#2033): once <dir> is known, <dir>/status reads `running <pid> <UTC start time>`, then where there is a
# /proc the process start time in clock ticks (/proc/<pid>/stat field 22; macOS writes none), and on exit the exit
# status alone, written by the EXIT trap (128 + the signal for a HUP, INT or TERM). A reader of a detached run tells
# three states apart: ended (a number), running (`running` and the PID alive), and died (`running` and the PID gone,
# or reused by a process with another start time, as after a SIGKILL or a lost container). An error before <dir> is
# known (a usage error, a refused --out) writes none.
# A HUP, INT or TERM ends the script at once: each build and run is in a process group of its own, which it stops.
#
# Resume (#2180): a run takes hours, and a lost container ends it. At its start a run writes <dir>/run (the base and
# branch shas, whether the tree was clean, N, R and the worlds), and after each whole pair <dir>/pairs gains
# `<pair> <base lines> <branch lines>`, the two pools' lengths then. `--resume <dir>` in place of `--out <dir>`, with
# the rest of the command as before,
# keeps the pairs <dir>/pairs lists, cuts both pools back to that pair's lengths (a half-finished pair, one tree's run
# written and the other's not, is dropped from both and measured again), rebuilds both trees and runs the missing
# pairs from the next one, in the same A B B A order. It refuses, naming what differs, when any recorded value is not
# this command's, and refuses a dirty tree, a <dir> without a run record, a planted symlink, a ledger whose pool
# lengths do not grow, and a run whose PID is alive and still a cost-pair.sh (or alive where ps cannot say). A PID that
# is the resume's own, or whose process started at another time than the status records, is a dead run (#2184): a new
# container can hand it out again. A ledger
# line with no newline is a torn write and is ignored. A mkdir lock, <dir>/.lock, holds from that check to the status
# write, so two resumes cannot both pass it. With no worlds given, a resume takes the recorded ones, so a run of all
# bands goes on as it began. A run whose every pair is kept is judged again, by this tool's rules, with nothing built or
# run: the verdict and its line are of the recorded commits, so the checkout may stand elsewhere (on a later merge of
# main, or in another worktree that has a newer tool), and only N, R and any worlds given are compared. When its full-list
# runs are missing, a resume takes them and no pair. Runs of every world that an earlier session took of the branch sha
# count too, with as many rounds: put their pool file at <dir>/full.tsv. A pool does not say how loaded the machine was,
# so only runs whose [cost-run] line says (quiet) may go there, from the same kind of machine, and every one taken.
# Pairs whose two trees ran different worlds are refused, before anything is cut or built: a tool older than #2687 ran a
# new band's window in the branch's half of them. Such a run's branch.tsv is still good as the full.tsv of a new run of
# the same branch sha when its runs started every world; put it there while the new pairs run.
# On resume a failed fetch of <ref> is a warning: the local ref still names the base the record is checked against. The
# PID check covers a lost container, where the whole tree died: a kill of this script alone (the OOM
# killer) can leave its cost-run.sh and JVM appending to a pool, so stop them before a resume. The judge still sees N
# whole pairs from one base sha and one branch sha, so the verdict means what it did; only a pair's two runs need be
# minutes apart, so the pairs on either side of the break may come from two containers (ADR 0124).
set -euo pipefail

usage() {
  echo "usage: tools/cost-pair.sh [--pairs N] [--rounds R] [--base <ref>] [--out <dir> | --resume <dir>] [<world>...]" >&2
  echo "  --resume <dir>: continue a run that died in <dir>; give the rest of its command line unchanged" >&2
  exit 2
}
here=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
pairs=
rounds=6
base_ref=origin/main
out=
resume=
while [[ ${1-} == --* ]]; do
  case $1 in
    --pairs | --rounds)
      [[ ${2-} =~ ^[1-9][0-9]*$ ]] || usage
      [[ $1 == --pairs ]] && pairs=$2 || rounds=$2
      ;;
    --base) [[ -n ${2-} ]] || usage; base_ref=$2 ;;
    --out) [[ -n ${2-} ]] || usage; out=$2 ;;
    --resume) [[ -n ${2-} ]] || usage; resume=$2 ;;
    *) usage ;;
  esac
  shift 2
done
[[ -z $out || -z $resume ]] || usage
if [[ -z $pairs ]]; then
  pairs=$("$here/tools/py" -c 'import sys; sys.path.insert(0, sys.argv[1]); import cost_pair; print(cost_pair.PAIRS)' \
    "$here/tools")
fi
if ((pairs % 2 || rounds % 2)); then
  echo "cost-pair.sh: --pairs and --rounds must be even (A B B A pairs, and both world orders in every run)" >&2
  exit 2
fi
worlds=("$@")
cd "$here"
if [[ $base_ref == origin/* ]] && ! git fetch --quiet origin "${base_ref#origin/}"; then
  [[ -n $resume ]] || { echo "cost-pair.sh: cannot fetch $base_ref" >&2; exit 2; }
  echo "[cost-pair] cannot fetch $base_ref; resuming against the local ref" >&2
fi
tip=$(git rev-parse --verify "$base_ref^{commit}") || { echo "cost-pair.sh: no commit $base_ref" >&2; exit 2; }
sha=$(git merge-base HEAD "$tip") || { echo "cost-pair.sh: HEAD and $base_ref share no commit" >&2; exit 2; }
branch_sha=$(git rev-parse HEAD)
clean=1
[[ -z $(git status --porcelain --untracked-files=no) ]] || clean=0
# read_reach: sets $reach to tools/cost_reach.py's lines for $sha and $branch_sha, $bands to every band's world in them
# and $reached to those of the reached ones.
read_reach() {
  local from=$sha world state
  [[ $clean == 1 ]] || from=--dirty
  reach=$("$here/tools/py" "$here/tools/cost_reach.py" "$from" "$branch_sha") \
    || { echo "cost-pair.sh: cannot work out the bands the change reaches" >&2; exit 2; }
  bands=()
  reached=()
  while IFS=$'\t' read -r world state _; do
    bands+=("$world")
    [[ $state != reached ]] || reached+=("$world")
  done <<<"$reach"
}
# with_floors <band>...: sets $floored to the window and floor of each band, then of the reference.
with_floors() {
  local band
  floored=()
  for band in "$@" tall_layer; do floored+=("$band" "${band}_floor"); done
}
cost_test=src/gametest/java/io/github/pkeppeler/deepcharter/test/CampaignCostTest.java
# declared <commit>: the lines of its CampaignCostTest that declare a world, as a window (`new Window(<band>, "<world>",
# "<floor>")`) or a world-name constant (`String <NAME> = "<world>";`). A name in a comment or elsewhere does not count.
declared() {
  local source
  source=$(git show "$1:$cost_test") || { echo "cost-pair.sh: cannot read $cost_test of $1" >&2; exit 2; }
  grep -E '^[[:space:]]*new Window\(|static final String [A-Z_]+ = "' <<<"$source" || true
}
# split_worlds: sets $paired to those of $worlds that both commits name, in the list's order, and $new_bands to the
# bands among them that only the branch names. Exits 2 when the pairs could not be judged whatever they read.
split_worlds() {
  local world in_base in_branch
  in_base=$(declared "$sha")
  in_branch=$(declared "$branch_sha")
  paired=()
  new_bands=()
  for world in "${worlds[@]}" "${bands[@]}"; do
    if [[ $in_branch != *"\"$world\""* ]]; then
      echo "cost-pair.sh: the branch's CampaignCostTest does not name $world: a band or world that is gone cannot be judged" >&2
      exit 2
    fi
  done
  for world in "${worlds[@]}"; do
    if [[ $in_base == *"\"$world\""* ]]; then
      paired+=("$world")
    elif [[ " ${bands[*]} " == *" $world "* ]]; then
      new_bands+=("$world")
    fi
  done
  if [[ ${#paired[@]} -eq 0 ]]; then
    echo "cost-pair.sh: the base's CampaignCostTest names none of the worlds, so there is nothing to pair" >&2
    exit 2
  fi
  if [[ ${#new_bands[@]} -gt 0 && $clean == 0 ]]; then
    echo "cost-pair.sh: ${new_bands[*]} is new, and is measured in runs of the branch's commit: commit the changes first" >&2
    exit 2
  fi
}
# What makes a run resumable, one `<key> <value>` line each; a resume compares it line by line.
record() {
  printf 'base %s\nbranch %s\nclean %s\npairs %s\nrounds %s\nworlds %s\n' \
    "$sha" "$branch_sha" "$clean" "$pairs" "$rounds" "${worlds[*]}"
}
lock=
refuse() { echo "cost-pair.sh: cannot resume $out: $1" >&2; exit 2; }
# worlds_of <pool file> <lines>: the worlds that the file's first <lines> lines read, one a line.
worlds_of() { head -n "$2" "$1" | cut -s -f4 | sort -u; }
lines() { if [[ -e $1 ]]; then wc -l <"$1" | tr -d ' '; else echo 0; fi; }
# started <pid>: when the process started, in clock ticks since boot; nothing where /proc cannot say. The name in
# parentheses (field 2) may hold spaces, so fields are counted from after it: the 20th there is field 22.
started() {
  local stat fields
  stat=$(cat "/proc/$1/stat" 2>/dev/null) || return 0
  read -ra fields <<<"${stat##*) }"
  echo "${fields[19]:-}"
}
# put <file>: stdin to a temp file in <dir> renamed over <file>, so a planted link is replaced, never followed.
put() {
  local tmp
  tmp=$(mktemp "$out/.put.XXXXXX")
  cat >"$tmp"
  mv -f "$tmp" "$1"
}
# cut_to <file> <lines>: drops what a run appended after the file had <lines> lines.
cut_to() {
  [[ -e $1 ]] || return 0
  head -n "$2" "$1" | put "$1"
}
done_pairs=0
finished=
if [[ -n $resume ]]; then
  [[ -d $resume ]] || { echo "cost-pair.sh: --resume $resume is not a directory" >&2; exit 2; }
  out=$(cd "$resume" && pwd)
  mkdir "$out/.lock" 2>/dev/null || refuse "another resume holds $out/.lock (remove it if none is running)"
  lock=$out/.lock
  trap 'rmdir "$lock"' EXIT
  for f in run pairs base.tsv branch.tsv full.tsv status base-tree full-tree reach; do
    [[ ! -L $out/$f ]] || refuse "$f is a symlink"
  done
  [[ -f $out/run ]] || refuse "it holds no run record (run); only a run started by a cost-pair.sh that writes one resumes"
  had() { sed -n "s/^$1 //p" "$out/run"; }
  if [[ -e $out/pairs && $(lines "$out/pairs") == "$(had pairs)" ]]; then
    finished=1
    clean=$(had clean)
    sha=$(had base)
    branch_sha=$(had branch)
    for commit in "$sha" "$branch_sha"; do
      if [[ ! $commit =~ ^[0-9a-f]{40}$ ]] || ! git cat-file -e "$commit^{commit}" 2>/dev/null; then
        refuse "it measured '$commit', which is no commit of this clone: fetch it"
      fi
    done
  fi
  if [[ ${#worlds[@]} -eq 0 ]]; then
    [[ $(had worlds) =~ ^[a-z0-9_]+(\ [a-z0-9_]+)*$ ]] || refuse "its recorded worlds do not read as a list of worlds"
    read -ra worlds <<<"$(had worlds)"
  fi
  [[ $clean == 1 ]] || refuse "the branch tree has uncommitted changes, so its runs could not be told from the earlier ones"
  mismatch=
  while read -r key want; do
    [[ $(had "$key") == "$want" ]] || mismatch+="; $key was '$(had "$key")', this command's is '$want'"
  done < <(record)
  [[ -z $mismatch ]] || refuse "the recorded run differs${mismatch}"
  read_reach
  read -r word pid _ ticks <"$out/status" 2>/dev/null || word=
  if [[ $word == running && $pid =~ ^[0-9]+$ && $pid != "$$" ]] && kill -0 "$pid" 2>/dev/null &&
    now_ticks=$(started "$pid") && [[ -z $ticks || -z $now_ticks || $ticks == "$now_ticks" ]]; then
    args=$(ps -o args= -p "$pid" 2>/dev/null) || args=
    [[ -n $args ]] || refuse "its run's PID $pid is alive and ps cannot say whether it is still this run"
    [[ $args != *cost-pair.sh* ]] || refuse "its run is still going (PID $pid: $args)"
  fi
  # The ledger, every line checked. A plain read skips a last line with no newline: a torn write, ignored.
  ledger=
  base_keep=0
  branch_keep=0
  if [[ -e $out/pairs ]]; then
    while read -r row; do
      [[ $row =~ ^([0-9]+)\ ([0-9]+)\ ([0-9]+)$ && ${BASH_REMATCH[1]} -eq $((done_pairs + 1)) ]] \
        || refuse "its ledger's line $((done_pairs + 1)) reads '$row', not '<pair> <base lines> <branch lines>'"
      ((BASH_REMATCH[2] > base_keep && BASH_REMATCH[3] > branch_keep)) \
        || refuse "its ledger's pool lengths do not grow at pair ${BASH_REMATCH[1]} ('$row' after $base_keep $branch_keep)"
      done_pairs=${BASH_REMATCH[1]}
      base_keep=${BASH_REMATCH[2]}
      branch_keep=${BASH_REMATCH[3]}
      ledger+="$row"$'\n'
    done <"$out/pairs"
  fi
  ((done_pairs <= pairs)) || refuse "its ledger lists $done_pairs pairs, more than $pairs"
  base_had=$(lines "$out/base.tsv")
  branch_had=$(lines "$out/branch.tsv")
  if ((base_had < base_keep || branch_had < branch_keep)); then
    refuse "the pools hold $base_had and $branch_had lines, fewer than pair $done_pairs left ($base_keep and $branch_keep)"
  fi
  if ((done_pairs)); then
    alone=$(comm -3 <(worlds_of "$out/base.tsv" "$base_keep") <(worlds_of "$out/branch.tsv" "$branch_keep") | tr -d '\t' | tr '\n' ' ')
    [[ -z $alone ]] || refuse "its pairs ran ${alone% } in one tree alone, as this tool did before #2687, so they compare no band: \
start a new run with --out. Where the runs in its branch.tsv started every world, they count as the new run's full.tsv (see the header)"
  fi
  split_worlds
  cut_to "$out/base.tsv" "$base_keep"
  cut_to "$out/branch.tsv" "$branch_keep"
  printf '%s' "$ledger" | put "$out/pairs"
  dropped="dropped $((base_had - base_keep)) base and $((branch_had - branch_keep)) branch lines of a half-finished pair"
  ((base_had > base_keep || branch_had > branch_keep)) || dropped="no half-finished pair"
  echo "[cost-pair] resuming $out: pairs 1 to $done_pairs kept; $dropped"
else
  read_reach
  if [[ ${#worlds[@]} -eq 0 ]]; then
    with_floors "${reached[@]}"
    worlds=("${floored[@]}")
  fi
  split_worlds
  if [[ -z $out ]]; then
    out=$(mktemp -d)
  fi
  mkdir -p "$out"
  out=$(cd "$out" && pwd)
  for f in base.tsv branch.tsv full.tsv full-run.tsv status run pairs reach; do
    if [[ -e $out/$f || -L $out/$f ]]; then
      echo "cost-pair.sh: $out/$f exists: a pool holds one session's runs, so pick a new --out (or --resume a run that died)" >&2
      exit 2
    fi
  done
fi
tree=$out/base-tree
full_tree=$out/full-tree
# drop_trees: the worktrees, registered or not.
drop_trees() {
  local dir
  for dir in "$tree" "$full_tree"; do git -C "$here" worktree remove --force "$dir" 2>/dev/null || true; done
}
put_status() { echo "$1" | put "$out/status"; } # a reader never sees the status empty
# shellcheck source=lib/child-group.sh
source "$here/tools/lib/child-group.sh"
# shellcheck disable=SC2329 # the EXIT trap runs it; shellcheck misses that past the final exit
finish() {
  local status=$?
  stop_child
  drop_trees
  put_status "$status"
  [[ -z $lock ]] || rmdir "$lock" 2>/dev/null || true
}
trap finish EXIT
# Bash runs the EXIT trap with $? 0 after a fatal signal, so each one exits with its own code first.
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM
ticks=$(started $$)
put_status "running $$ $(date -u +%Y-%m-%dT%H:%M:%SZ)${ticks:+ $ticks}"
if [[ -n $resume ]]; then
  # A worktree a died run left, registered or (after a lost container) only a directory.
  drop_trees
  git worktree prune
  rm -rf "$tree" "$full_tree"
  # The status now names this live run, which a second resume's PID check refuses, so the lock has done its work.
  rmdir "$lock"
  lock=
else
  record | put "$out/run"
fi
put "$out/reach" <<<"$reach"
while IFS=$'\t' read -r world state why; do
  echo "[cost-pair] $world: $state: $why"
  if [[ $state == reached && " ${worlds[*]} " != *" $world "* ]]; then
    echo "[cost-pair] $world is reached and not among the worlds measured, so this run will not be judged"
  fi
done <<<"$reach"
if [[ ${#new_bands[@]} -gt 0 ]]; then
  echo "[cost-pair] only the branch names ${new_bands[*]}: no pair runs it, and the full-list runs of the branch judge it"
fi
build() { # build <tree dir>
  cd "$1"
  run_child ./gradlew --quiet --no-daemon runGameTest -x runGameTest || { echo "cost-pair.sh: $1 does not build" >&2; exit 1; }
  cd "$here"
}
if [[ -n $finished ]]; then
  echo "[cost-pair] every pair is measured: judging the kept pools of $sha and $branch_sha again"
else
  git worktree add --quiet --detach "$tree" "$sha"
  echo "[cost-pair] base: the merge base $sha of HEAD and $base_ref ($tip), in $tree; branch $here; $pairs pairs of $rounds rounds; pools in $out"
  # Both trees are built before the first reading, so no compile lands in one.
  build "$tree"
  build "$here"
fi

loaded=
run_one() { # run_one <side> <tree dir> <pool file> <world>...: sets $loaded when cost-run.sh marked the run LOADED
  local before after status=0 log
  before=$(lines "$3")
  log=$(mktemp)
  run_child env DEEPCHARTER_COST_WAIT="${DEEPCHARTER_COST_WAIT:-600}" DEEPCHARTER_CAMPAIGN_COST_POOL="$3" \
    "$2/tools/cost-run.sh" campaign "$rounds" "${@:4}" >"$log" 2>&1 || status=$?
  cat "$log"
  grep -qE '^\[cost-run\] .*\(LOADED\)' "$log" && loaded=1
  rm -f "$log"
  after=$(lines "$3")
  if [[ $after -le $before ]]; then
    echo "cost-pair.sh: the $1 run in $2 wrote no readings (exit $status)" >&2
    exit $((status == 0 ? 1 : status))
  fi
  if [[ $status -ne 0 && $1 == branch ]]; then
    echo "cost-pair.sh: the branch run failed (exit $status); a branch whose own test fails is not judged" >&2
    exit "$status"
  fi
  if [[ $status -ne 0 ]]; then
    echo "[cost-pair] the base run exited $status; its readings are kept"
  fi
}

for ((pair = done_pairs + 1; pair <= pairs; pair++)); do
  if ((pair % 2 == 1)); then order="base branch"; else order="branch base"; fi
  for attempt in 1 2 3; do
    base_lines=$(lines "$out/base.tsv")
    branch_lines=$(lines "$out/branch.tsv")
    loaded=
    for side in $order; do
      echo "[cost-pair] pair $pair of $pairs, attempt $attempt: $side"
      if [[ $side == base ]]; then run_one base "$tree" "$out/base.tsv" "${paired[@]}"; else run_one branch "$here" "$out/branch.tsv" "${paired[@]}"; fi
    done
    if [[ -z $loaded ]]; then
      echo "$pair $(lines "$out/base.tsv") $(lines "$out/branch.tsv")" >>"$out/pairs"
      break
    fi
    cut_to "$out/base.tsv" "$base_lines"
    cut_to "$out/branch.tsv" "$branch_lines"
    if [[ $attempt -eq 3 ]]; then
      echo "cost-pair.sh: pair $pair was LOADED three times: the machine is not quiet enough to judge" >&2
      exit 3
    fi
    echo "[cost-pair] pair $pair had a LOADED run: its readings are cut and it runs again"
  done
done
# The full-list runs the ceiling and a new band's bar lack. Pairs that cannot be judged print no number:
# the judge below says why.
judge=("$out/base.tsv" "$out/branch.tsv" "$out/reach" "$out/full.tsv" ${new_bands[@]+"${new_bands[@]}"})
ask() { missing=$("$here/tools/py" "$here/tools/cost_pair.py" --missing "${judge[@]}") || missing=0; }
ask
if ((missing)); then
  with_floors "${bands[@]}"
  git worktree add --quiet --detach "$full_tree" "$branch_sha"
  build "$full_tree"
fi
while ((missing)); do
  for attempt in 1 2 3; do
    rm -f "$out/full-run.tsv"
    loaded=
    echo "[cost-pair] full-list run, $missing to go, attempt $attempt: branch"
    run_one branch "$full_tree" "$out/full-run.tsv" "${floored[@]}"
    [[ -n $loaded ]] || break
    if [[ $attempt -eq 3 ]]; then
      echo "cost-pair.sh: a full-list run was LOADED three times: the machine is not quiet enough to judge" >&2
      exit 3
    fi
    echo "[cost-pair] the full-list run was LOADED: its readings are dropped and it runs again"
  done
  { [[ ! -e $out/full.tsv ]] || cat "$out/full.tsv"; cat "$out/full-run.tsv"; } | put "$out/full.tsv"
  rm -f "$out/full-run.tsv"
  ask
done
status=0
"$here/tools/py" "$here/tools/cost_pair.py" "${judge[@]}" || status=$?
judged="${reached[*]#campaign_}"
echo "[cost-pair] pools kept in $out"
if [[ $clean == 0 ]]; then
  echo "[cost-pair] the branch tree has uncommitted changes, so there is no body line"
elif [[ $status -eq 0 ]]; then
  echo "[cost-pair] Body line: Cost pair (${branch_sha:0:12}): every band within, $pairs pairs against ${sha:0:12}, judged $judged"
elif [[ $status -eq 1 ]]; then
  echo "[cost-pair] Body line, if the cost is meant: Cost pair (${branch_sha:0:12}): over, judged $judged, accepted: <why, for the reviewer>"
fi
exit "$status"
