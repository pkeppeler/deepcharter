#!/usr/bin/env bash
# Tests tools/cost-pair.sh: the base is the merge base of HEAD and the ref, the A B B A order of the two trees, one pool
# file per tree, the build of both before the first run, the base worktree removed after, a LOADED pair cut and run
# again (and a machine LOADED three times refused), a base run that fails but wrote its readings kept while a failing
# branch run stops the session, a run with no readings stopping the session, a reused pool refused, odd counts refused,
# the body line for a clean tree only, the judge's exit status passed on, and the status file (running with the
# script's PID, then the exit code from the EXIT trap, a signal's code after TERM, `running` left with a dead PID
# after a KILL, which is how a reader tells a died run), a TERM during a long run ending the script and its run at
# once, a window only the branch's CampaignCostTest names run in no pair but in the full-list runs (#2687), a window
# declared over several lines read as one, and a reused or planted (dangling symlink) status or pool file refused. Resume (#2180): a run killed in pair 3
# resumes with pairs 1 and 2 kept, the half-finished pair 3 dropped from both pools and measured again with pair 4, and
# the usual body line, over a leftover plain base-tree directory; a ledger line torn to three fields is ignored; a
# resume is refused, leaving <dir> as it was and its lock released, when any recorded key differs (base and branch
# sha, clean, N, R, worlds), for a dirty tree, a held lock, a run still alive or a live PID ps cannot name, no run
# record, pools shorter than the ledger, a ledger longer than N, garbled or not growing, and a planted symlink at pairs
# or base-tree; temps never follow a planted link; a resume that cannot fetch its ref goes on, and an ended run
# resumed is judged again. A stored PID that is the resume's own, or that now names a process started at another time, is
# a dead run (#2184); the status file records the start time where there is a /proc. The bands (#2451): only the reached
# windows and the reference run, the judge gets the reach, the body line names the bands, a dirty tree asks for no
# narrower reach, a run whose every pair is kept is judged again with nothing built, from another commit too, a resume
# takes the recorded worlds, and a reach that cannot be worked out stops the session. The full-list runs (#2516): a short
# list ends with those the judge says are missing, a LOADED one taken again, and a resume keeps the ones it finds. It runs in a temp git repo whose
# tools/cost-run.sh, gradlew, cost_pair.py and cost_reach.py are stubs (no JVM, no Python judge; the reach is
# test_cost_reach.py's; the stub hands --worlds to the real cost_reach.py).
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
has() { # has <description> <fixed text>: in the last run's output
  if grep -qF -- "$2" "$work/out"; then check "$1" 0; else check "$1 (no '$2' in the output)" 1; fi
}

repo=$work/repo
mkdir -p "$repo/tools/lib"
cp "$tools/cost-pair.sh" "$tools/py" "$repo/tools/"
cp "$tools/lib/child-group.sh" "$repo/tools/lib/"
# shellcheck source=lib/gone.sh
source "$tools/tests/lib/gone.sh"
cp "$tools/../.python-version" "$repo/"
# The stub run logs which tree ran (its marker file), its rounds, worlds and pool, and appends one reading line to the
# pool unless STUB_NO_READINGS names that tree. STUB_FAIL_TREE makes that tree's run exit 1 after writing. STUB_LOADED
# lists the run numbers (1 = the first run of the session) whose cost-run line says LOADED. STUB_STATUS_SEEN names a
# file the first run writes its parent's PID and the status file to; STUB_SIGNAL sends that signal to the parent.
# STUB_KILL_AT names a run number that KILLs the parent once its reading is written, as a lost container would.
# STUB_SLEEP makes the run sleep that many seconds in a child of its own, whose PID goes to STUB_SLEEP_PID.
cat >"$repo/tools/cost-run.sh" <<'S'
#!/usr/bin/env bash
here=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
side=$(cat "$here/side")
if [[ -n ${STUB_STATUS_SEEN:-} && ! -e $STUB_STATUS_SEEN ]]; then
  echo "$PPID $(cat "$(dirname "$DEEPCHARTER_CAMPAIGN_COST_POOL")/status")" >"$STUB_STATUS_SEEN"
fi
[[ -n ${STUB_SIGNAL:-} ]] && kill "-$STUB_SIGNAL" "$PPID"
if [[ -n ${STUB_SLEEP:-} ]]; then
  sleep "$STUB_SLEEP" &
  echo $! >"$STUB_SLEEP_PID"
  wait
fi
echo "$side $2 ${*:3} $(basename "$DEEPCHARTER_CAMPAIGN_COST_POOL") wait=$DEEPCHARTER_COST_WAIT" >> "$STUB_LOG"
n=$(grep -vc '^build' "$STUB_LOG")
verdict=quiet
[[ " ${STUB_LOADED:-} " == *" $n "* ]] && verdict=LOADED
echo "[cost-run] worlds: $2 rounds, run 1 of 1, foreign CPU peak 1% ($verdict), exit 0"
[[ ${STUB_NO_READINGS:-} == "$side" ]] && exit 4
echo "reading $n" >> "$DEEPCHARTER_CAMPAIGN_COST_POOL"
[[ ${STUB_KILL_AT:-} == "$n" ]] && kill -KILL "$PPID"
[[ ${STUB_FAIL_TREE:-} == "$side" ]] && exit 1
exit 0
S
cat >"$repo/gradlew" <<'S'
#!/usr/bin/env bash
echo "build $(cat side) $*" >> "$STUB_LOG"
S
# The judge: STUB_FULL is how many full-list runs it wants in full.tsv, one line each (negative: pairs it cannot judge),
# and STUB_FULL_MORE how many once it has those.
cat >"$repo/tools/cost_pair.py" <<'S'
import os, sys
PAIRS = 4
def lines(path):
    return len(open(path).readlines()) if os.path.exists(path) else 0
if sys.argv[1:2] == ["--missing"]:
    wanted = int(os.environ.get("STUB_FULL", "0"))
    if wanted < 0:
        sys.exit("cannot be judged")
    had = lines(sys.argv[5])
    print(max(0, (wanted if had < wanted else int(os.environ.get("STUB_FULL_MORE", "0"))) - had))
elif __name__ == "__main__":
    print("judge", *[p.rsplit("/", 1)[-1] for p in sys.argv[1:]], "full", lines(sys.argv[4]))
    sys.exit(int(open(sys.argv[1].rsplit("/", 1)[0] + "/judge-status").read()))
S
# The reach: every window, or the lines of the file STUB_REACH names; its two commits go to the log's reach file.
# STUB_WORLDS_EXIT makes --worlds exit with that status after it printed every world.
cat >"$repo/tools/cost_reach.py" <<'S'
import os, subprocess, sys
if sys.argv[1] == "--worlds":
    done = subprocess.run([sys.executable, "-I", os.environ["REAL_REACH"], *sys.argv[1:]])
    sys.exit(done.returncode or int(os.environ.get("STUB_WORLDS_EXIT", "0")))
print(*sys.argv[1:], file=open(os.environ["STUB_LOG"] + ".reach", "a"))
if sys.argv[1] == "--dirty":
    print("campaign_layer_1\treached\tevery band: uncommitted changes")
    sys.exit()
if "STUB_REACH" in os.environ:
    lines = open(os.environ["STUB_REACH"]).read()
    print(lines, end="")
    sys.exit(0 if lines else 2)
for band in ("surface", "layer_1", "layer_2", "layer_3", "layer_4"):
    print(f"campaign_{band}\treached\tevery band: a stub")
S
export REAL_REACH=$tools/cost_reach.py
all_bands="surface layer_1 layer_2 layer_3 layer_4"
# The base's cost test has no layer 4 window; the branch's adds it (a PR that adds a band).
cost_test=$repo/src/gametest/java/io/github/pkeppeler/deepcharter/test/CampaignCostTest.java
mkdir -p "$(dirname "$cost_test")"
{
  for w in campaign_surface campaign_layer_1 campaign_layer_3; do
    printf '            new Window(BAND, "%s", "%s_floor"),\n' "$w" "$w"
  done
  printf '            new Window(\n                    BAND,\n                    "%s",\n                    "%s_floor"),\n' \
    campaign_layer_2 campaign_layer_2
  echo '    private static final String REFERENCE = "tall_layer";'
  echo '    private static final String REFERENCE_FLOOR = "tall_layer_floor";'
  # A name in a comment is not a window: the base must not run layer 4's.
  echo '    // campaign_layer_4 "campaign_layer_4" "campaign_layer_4_floor" comes with layer 4'
} >"$cost_test"
echo base >"$repo/side"
chmod +x "$repo/tools/cost-run.sh" "$repo/gradlew" "$repo/tools/cost-pair.sh"
gitc() { git -C "$repo" -c user.email=t@t -c user.name=t "$@"; }
gitc init --quiet
gitc add -A
gitc commit --quiet -m base
gitc tag base
# The ref moves on past the merge base; the branch is a commit of its own on the merge base.
gitc checkout --quiet -b later
echo later >"$repo/later.txt"
gitc add later.txt
gitc commit --quiet -m later
gitc checkout --quiet base
gitc checkout --quiet -b branch
echo branch >"$repo/side"
echo '            new Window(BAND, "campaign_layer_4", "campaign_layer_4_floor"));' >>"$cost_test"
gitc commit --quiet -am branch
base_sha=$(git -C "$repo" rev-parse base)
branch_sha=$(git -C "$repo" rev-parse HEAD)

fresh() { # fresh <judge status>: an empty log and a pools dir holding only the judge's status
  : >"$work/log"
  rm -rf "$work/pools"
  mkdir -p "$work/pools"
  echo "$1" >"$work/pools/judge-status"
}
run() { # run <judge status> <args...>: sets status; output in $work/out
  status=0
  fresh "$1"
  shift
  STUB_LOG=$work/log "$repo/tools/cost-pair.sh" --base later --out "$work/pools" "$@" >"$work/out" 2>&1 || status=$?
}
runs() { grep -v '^build' "$work/log" | cut -d' ' -f1 | tr '\n' ' '; }
ended() { cat "$work/pools/status"; }
rerun() { # rerun: a run into the pools dir as it stands, with no reset; sets status
  status=0
  STUB_LOG=$work/log "$repo/tools/cost-pair.sh" --base later --pairs 2 --out "$work/pools" >"$work/out" 2>&1 || status=$?
}
resume() { # resume <args...>: --resume the pools dir (or $dir) as it stands, against $ref (default later); sets status
  status=0
  STUB_LOG=$work/log "$repo/tools/cost-pair.sh" --base "${ref:-later}" --resume "${dir:-$work/pools}" "$@" \
    >"$work/out" 2>&1 || status=$?
}

STUB_STATUS_SEEN=$work/seen run 0 --rounds 4 --pairs 2 campaign_layer_1 campaign_layer_1_floor
same "within: exit 0" "$status" 0
read -r parent word pid started ticks <"$work/seen"
same "while it runs, the status says running" "$word" running
same "with the script's own PID" "$pid" "$parent"
if [[ $started =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$ ]]; then
  check "and its UTC start time" 0
else
  check "and its UTC start time (got '$started')" 1
fi
if [[ -r /proc/self/stat ]]; then
  if [[ $ticks =~ ^[0-9]+$ ]]; then check "and its process start time" 0; else check "and its process start time (got '$ticks')" 1; fi
else
  same "no process start time where there is no /proc" "$ticks" ""
fi
same "on exit the trap writes the code" "$(ended)" 0
rm -f "$work/seen"
has "the base is the merge base of HEAD and the ref, not the ref's tip" "base: the merge base $base_sha of HEAD and later"
same "both trees build first, base first" "$(grep '^build' "$work/log" | cut -d' ' -f2 | tr '\n' ' ')" "base branch "
same "the runs go A B B A" "$(runs)" "base branch branch base "
same "each run takes the rounds and worlds" "$(sed -n 3p "$work/log")" \
  "base 4 campaign_layer_1 campaign_layer_1_floor base.tsv wait=600"
same "the branch's pool is its own" "$(sed -n 4p "$work/log" | cut -d' ' -f5)" "branch.tsv"
same "two readings in each pool" "$(wc -l <"$work/pools/base.tsv" | tr -d ' ') $(wc -l <"$work/pools/branch.tsv" | tr -d ' ')" "2 2"
has "the judge reads base then branch, the reach and the full-list runs" "judge base.tsv branch.tsv reach full.tsv full 0"
has "a clean tree gets the body line" "Body line: Cost pair (${branch_sha:0:12}): every band within, 2 pairs against ${base_sha:0:12}, judged $all_bands"
has "a reached band left out of the worlds given is said before the runs" "campaign_layer_2 is reached and not among the worlds measured"
same "the base worktree is removed" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1

run 0
same "the judge's PAIRS is the default count" "$(grep -vc '^build' "$work/log")" 8
same "the default worlds are every window and floor and the reference" "$(sed -n 3p "$work/log")" \
  "base 6 campaign_surface campaign_surface_floor campaign_layer_1 campaign_layer_1_floor campaign_layer_2 campaign_layer_2_floor campaign_layer_3 campaign_layer_3_floor tall_layer tall_layer_floor base.tsv wait=600"
same "both trees of every pair run the same worlds in the same order" \
  "$(grep -v '^build' "$work/log" | cut -d' ' -f2- | sed 's/ [a-z]*\.tsv / /' | sort -u | wc -l | tr -d ' ')" 1
has "a window only the branch's cost test names is said to be in no pair" "only the branch names campaign_layer_4: no pair runs it"
has "and the judge is told that it is new" "judge base.tsv branch.tsv reach full.tsv campaign_layer_4 full 0"
STUB_FULL=2 run 0 --pairs 2
same "the full-list runs of the branch hold it, beside the reference" "$(tail -n 2 "$work/log" | sort -u)" \
  "branch 6 campaign_surface campaign_surface_floor campaign_layer_1 campaign_layer_1_floor campaign_layer_2 campaign_layer_2_floor campaign_layer_3 campaign_layer_3_floor campaign_layer_4 campaign_layer_4_floor tall_layer tall_layer_floor full-run.tsv wait=600"
has "and the body line names it" "Cost pair (${branch_sha:0:12}): every band within, 2 pairs against ${base_sha:0:12}, judged $all_bands"

# What could not be judged however it read is refused before a build.
unmeasurable() { # unmeasurable <description> <text the refusal names>: the last run
  same "$1: refused" "$status" 2
  has "$1: names it" "$2"
  same "$1: before any build or run" "$(wc -l <"$work/log" | tr -d ' ')" 0
}
STUB_WORLDS_EXIT=2 run 0 --pairs 2
unmeasurable "worlds that cannot be read" "cannot read the worlds of $base_sha"
run 0 --pairs 2 campaign_layer_4 campaign_layer_4_floor
unmeasurable "a list with no world of the base's" "names none of the worlds"
sed -i.bak '/new Window(BAND, "campaign_layer_3"/d' "$cost_test"
rm "$cost_test.bak"
gitc commit --quiet -am "layer 3 removed"
run 0 --pairs 2
unmeasurable "a band the branch removes" "the branch's CampaignCostTest does not name campaign_layer_3"
gitc reset --quiet --hard HEAD~1
sed -i.bak 's/print("campaign_layer_1\\treached/print("campaign_layer_4\\treached/' "$repo/tools/cost_reach.py"
run 0 --pairs 2
unmeasurable "a new band on a dirty tree" "campaign_layer_4 is new, and is measured in runs of the branch's commit"
mv "$repo/tools/cost_reach.py.bak" "$repo/tools/cost_reach.py"

run 1 --pairs 2
same "a band over: exit 1" "$status" 1
same "and the status says 1" "$(ended)" 1
has "and the accepted-cost line to complete" "Cost pair (${branch_sha:0:12}): over, judged $all_bands, accepted: <why"
run 2 --pairs 2
same "not judged: exit 2" "$status" 2
if grep -q "Body line" "$work/out"; then check "not judged: no body line" 1; else check "not judged: no body line" 0; fi

printf 'campaign_surface\tnot reached\tnothing of it\ncampaign_layer_1\treached\tits ore\ncampaign_layer_2\tnot reached\tnothing of it\n' >"$work/layer1"
rm -f "$work/log.reach"
STUB_REACH=$work/layer1 run 0 --pairs 2
same "only the reached band and the reference run" "$(sed -n 4p "$work/log")" \
  "branch 6 campaign_layer_1 campaign_layer_1_floor tall_layer tall_layer_floor branch.tsv wait=600"
same "the reach is asked of the base and the branch commit" "$(cat "$work/log.reach")" "$base_sha $branch_sha"
same "which is the tool's answer" "$(cat "$work/pools/reach")" "$(cat "$work/layer1")"
has "each band's reach is printed with why" "campaign_surface: not reached: nothing of it"
has "the body line names the band judged" "2 pairs against ${base_sha:0:12}, judged layer_1"

# The full-list runs (#2516): a short list ends with the runs of every world that the judge says are missing.
every="campaign_surface campaign_surface_floor campaign_layer_1 campaign_layer_1_floor campaign_layer_2 campaign_layer_2_floor tall_layer tall_layer_floor"
export STUB_FULL=3 STUB_REACH=$work/layer1
STUB_LOADED="6" run 0 --pairs 2
same "a short list ends with the missing full-list runs of the branch, a LOADED one again" "$(runs)" \
  "base branch branch base branch branch branch branch "
same "each of every world, in the list's order" "$(tail -n 4 "$work/log" | sort -u)" "branch 6 $every full-run.tsv wait=600"
same "the LOADED one's reading is not kept, and the pairs' pools hold none" \
  "$(tr '\n' ' ' <"$work/pools/full.tsv")|$(tr '\n' ' ' <"$work/pools/branch.tsv")" "reading 5 reading 7 reading 8 |reading 2 reading 3 "
if [[ -e $work/pools/full-run.tsv ]]; then check "no half-kept run is left" 1; else check "no half-kept run is left" 0; fi
has "and the judge reads them" "judge base.tsv branch.tsv reach full.tsv full 3"
has "to the usual body line" "2 pairs against ${base_sha:0:12}, judged layer_1"
same "they run in a worktree of the branch sha, built after the pairs" "$(grep -n '^build' "$work/log" | cut -d' ' -f1-2 | tr '\n' '|')" \
  "1:build base|2:build branch|7:build branch|"
same "which is removed" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1
STUB_FULL_MORE=5 run 0 --pairs 2
same "when the judge asks for more after the third, they are taken too" "$(wc -l <"$work/pools/full.tsv" | tr -d ' ')" 5
STUB_LOADED="5 6 7" run 0 --pairs 2
same "a full-list run LOADED three times stops the session" "$status" 3
has "and says so" "a full-list run was LOADED three times"
STUB_FULL=-1 run 2 --pairs 2
same "pairs that cannot be judged get no full-list run" "$(runs)" "base branch branch base "
same "and the judge says why" "$status" 2

# A run that dies in its second full-list run resumes with the first one kept, on a worktree of the measured commit, from
# any checkout; runs an earlier session took are placed as full.tsv, and then nothing is built or run.
STUB_KILL_AT=6 run 0 --pairs 2
same "a run killed in its full-list runs" "$status|$(cat "$work/pools/full.tsv")" "137|reading 5"
git -C "$repo" worktree remove --force "$work/pools/base-tree"
gitc commit --quiet --allow-empty -m "main merged"
echo later >"$repo/side"
before=$(wc -l <"$work/log")
resume --pairs 2
same "resumes with only the missing ones, of the measured commit" "$status|$(tail -n +$((before + 1)) "$work/log" | cut -d' ' -f1-2 | tr '\n' '|')" \
  "0|build branch|branch 6|branch 6|"
same "beside the one kept" "$(tr '\n' ' ' <"$work/pools/full.tsv")" "reading 5 reading 7 reading 8 "
has "to the measured commit's body line" "Cost pair (${branch_sha:0:12}): every band within, 2 pairs"
same "and its worktree is removed" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1
before=$(wc -l <"$work/log")
printf 'a\nb\nc\n' >"$work/pools/full.tsv"
resume --pairs 2
same "runs of an earlier session are judged, with nothing built or run" "$status|$(tail -n +$((before + 1)) "$work/log")" "0|"
has "all of them" "full.tsv full 3"
rm "$work/pools/full.tsv"
ln -s "$work/escaped" "$work/pools/full.tsv"
resume --pairs 2
same "a planted symlink at full.tsv is refused" "$status" 2
has "and named" "full.tsv is a symlink"
echo branch >"$repo/side"
gitc reset --quiet --hard HEAD~1
unset STUB_FULL STUB_REACH

: >"$work/none"
STUB_REACH=$work/none run 0 --pairs 2
same "a reach that cannot be worked out stops the session" "$status" 2
same "before any build or run" "$(wc -l <"$work/log" | tr -d ' ')" 0

STUB_LOADED="2" run 0 --pairs 2
same "a LOADED pair runs again" "$(runs)" "base branch base branch branch base "
same "and its readings are cut" "$(tr '\n' ' ' <"$work/pools/base.tsv")|$(tr '\n' ' ' <"$work/pools/branch.tsv")" \
  "reading 3 reading 6 |reading 4 reading 5 "
has "and says so" "pair 1 had a LOADED run"
STUB_LOADED="1 3 5" run 0 --pairs 2
same "three LOADED attempts stop the session" "$status" 3
same "and the status says 3" "$(ended)" 3
has "and say the machine is not quiet" "LOADED three times"

STUB_FAIL_TREE=base run 0 --pairs 2
same "a failing base run with readings is kept" "$status" 0
has "and says so" "the base run exited 1; its readings are kept"
STUB_FAIL_TREE=branch run 0 --pairs 2
same "a failing branch run stops the session" "$status" 1
same "at the first branch run" "$(runs)" "base branch "

STUB_NO_READINGS=branch run 0 --pairs 2
same "a run with no readings stops with its status" "$status" 4
same "and the status file says 4" "$(ended)" 4
same "and still removes the worktree" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1

STUB_SIGNAL=TERM run 0 --pairs 2
same "a TERM stops the session with 143" "$status" 143
same "and the status says 143" "$(ended)" 143
same "and removes the worktree" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1

# A TERM while a run is in progress ends the script at once, not when the run would have ended, and stops the run.
fresh 0
STUB_LOG=$work/log STUB_SLEEP=30 STUB_SLEEP_PID=$work/sleeper \
  "$repo/tools/cost-pair.sh" --base later --pairs 2 --out "$work/pools" >"$work/out" 2>&1 &
pair_pid=$!
for ((i = 0; i < 200; i++)); do
  [[ -s $work/sleeper ]] && break
  sleep 0.1
done
started=$SECONDS
kill -TERM "$pair_pid"
status=0
wait "$pair_pid" || status=$?
took=$((SECONDS - started))
same "a TERM during a run stops the session with 143" "$status" 143
if [[ $took -le 2 ]]; then check "at once, not when the run ends" 0; else check "at once, not when the run ends (took ${took}s)" 1; fi
sleeper=$(cat "$work/sleeper")
if gone "$sleeper"; then check "and the run's own child is stopped" 0; else check "and the run's own child is stopped" 1; kill "$sleeper"; fi
same "and the status says 143" "$(ended)" 143
same "and the worktree is removed" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1
rm -f "$work/sleeper"

STUB_STATUS_SEEN=$work/seen STUB_SIGNAL=KILL run 0 --pairs 2
read -r parent _ <"$work/seen"
same "a KILL leaves the status at running and its PID" "$(cut -d' ' -f1-2 <"$work/pools/status")" "running $parent"
if kill -0 "$parent" 2>/dev/null; then check "and that PID is gone: the run died" 1; else check "and that PID is gone: the run died" 0; fi
rm -f "$work/seen"
git -C "$repo" worktree remove --force "$work/pools/base-tree" 2>/dev/null || true
git -C "$repo" worktree prune

# Resume: run 5 (pair 3's base run) writes its reading and the script dies, so pair 3 is half finished.
STUB_KILL_AT=5 run 0 --pairs 4
same "the killed run ends with the KILL's status" "$status" 137
same "the run record holds what makes it resumable" "$(tr '\n' '|' <"$work/pools/run")" \
  "base $base_sha|branch $branch_sha|clean 1|pairs 4|rounds 6|worlds $(printf 'campaign_%s ' surface{,_floor} layer_{1,2,3,4}{,_floor})tall_layer tall_layer_floor|"
same "the ledger lists the two whole pairs" "$(tr '\n' '|' <"$work/pools/pairs")" "1 1 1|2 2 2|"
# A write torn to three fields (`3 3 13` cut short) has no newline: ignored, not read as pair 3.
printf '3 3 1' >>"$work/pools/pairs"
# A leftover plain directory where the worktree was, as a fresh container leaves it.
git -C "$repo" worktree remove --force "$work/pools/base-tree"
mkdir -p "$work/pools/base-tree"
echo stale >"$work/pools/base-tree/stale"
snapshot() { cat "$1/base.tsv" "$1/branch.tsv" "$1/status" "$1/pairs" | cksum; }
refused() { # refused <description> <text the refusal names>: the last resume refused, and the pools are as they were
  same "$1: refused" "$status" 2
  has "$1: names it" "$2"
  same "$1: the pools are untouched" "$(snapshot "${dir:-$work/pools}")" "$kept"
  if [[ -e ${dir:-$work/pools}/.lock ]]; then check "$1: the lock is released" 1; else check "$1: the lock is released" 0; fi
}
kept=$(snapshot "$work/pools")
resume --pairs 6
refused "a resume with another N" "pairs was '4', this command's is '6'"
resume --pairs 4 --rounds 4
refused "a resume with another R" "rounds was '6', this command's is '4'"
resume --pairs 4 campaign_layer_1 campaign_layer_1_floor
refused "a resume with other worlds" "worlds was 'campaign_surface"
ref=branch resume --pairs 4
refused "a resume against another base sha" "base was '$base_sha', this command's is '$branch_sha'"
gitc commit --quiet --allow-empty -m moved
resume --pairs 4
refused "a resume on another branch sha" "branch was '$branch_sha'"
gitc reset --quiet --hard HEAD~1
echo dirty >"$repo/side"
resume --pairs 4
refused "a resume of a dirty tree" "uncommitted changes"
echo branch >"$repo/side"
sed -i.bak 's/^clean 1$/clean 0/' "$work/pools/run"
resume --pairs 4
refused "a clean resume of a run started on a dirty tree" "clean was '0', this command's is '1'"
mv "$work/pools/run.bak" "$work/pools/run"
mkdir "$work/pools/.lock"
resume --pairs 4
same "a resume while another holds the lock: refused" "$status" 2
has "and names the lock" "another resume holds $work/pools/.lock"
rmdir "$work/pools/.lock"
# copy: a copy of the pools dir, for a resume that goes through and so finishes the run; prints its path.
copy() {
  rm -rf "$work/copy"
  cp -R "$work/pools" "$work/copy"
  echo "$work/copy"
}
cp "$work/log" "$work/log.died" # the resumes below log their runs too, and the checks after count the died run's
bash -c 'sleep 30; :' cost-pair.sh &
live=$!
cp "$work/pools/status" "$work/status.died"
echo "running $live 2026-12-08T00:00:00Z" >"$work/pools/status"
kept=$(snapshot "$work/pools")
resume --pairs 4
refused "a resume of a run still alive" "still going (PID $live"
mkdir -p "$work/nops"
printf '#!/usr/bin/env bash\nexit 1\n' >"$work/nops/ps"
chmod +x "$work/nops/ps"
PATH=$work/nops:$PATH resume --pairs 4
refused "a live PID that ps cannot name" "PID $live is alive and ps cannot say"
if [[ -r /proc/$live/stat ]]; then
  stat=$(cat "/proc/$live/stat")
  read -ra fields <<<"${stat##*) }" # field 3 of the file on, so field 22, the start time, is the 20th of these
  echo "running $live 2026-12-08T00:00:00Z ${fields[19]}" >"$work/pools/status"
  kept=$(snapshot "$work/pools")
  resume --pairs 4
  refused "a resume of a run still alive, its start time recorded" "still going (PID $live"
  # The same PID, but a process that started at another time: the run is gone and its number was reused (#2184).
  echo "running $live 2026-12-08T00:00:00Z 1" >"$work/pools/status"
  dir=$(copy) resume --pairs 4
  same "a resume whose stored PID now names a later process goes on" "$status" 0
  has "and keeps the pairs" "pairs 1 to 2 kept"
fi
kill "$live"
wait "$live" 2>/dev/null || true
# A lost container can give the resume the very PID the dead run had (#2184): planted by writing $$ and then exec, which keeps it.
for planted in '2026-12-08T00:00:00Z' '2026-12-08T00:00:00Z 1'; do
  status=0
  # shellcheck disable=SC2016 # the inner bash expands these
  STUB_LOG=$work/log bash -c 'echo "running $$ $1" >"$2/status"; exec "$3" --base later --resume "$2" --pairs 4' \
    _ "$planted" "$(copy)" "$repo/tools/cost-pair.sh" >"$work/out" 2>&1 || status=$?
  same "a resume whose own PID is the stored one goes on ($planted)" "$status" 0
  has "and keeps the pairs ($planted)" "pairs 1 to 2 kept"
done
mv "$work/status.died" "$work/pools/status"
mv "$work/log.died" "$work/log"
kept=$(snapshot "$work/pools")
mkdir -p "$work/norecord"
dir=$work/norecord resume --pairs 4
same "a dir with no run record is refused" "$status" 2
has "and says so" "holds no run record"
status=0
STUB_LOG=$work/log "$repo/tools/cost-pair.sh" --out "$work/pools" --resume "$work/pools" >"$work/out" 2>&1 || status=$?
same "--out with --resume is a usage error" "$status" 2

# Damaged copies of the pools dir, each refused without a change.
damaged() { # damaged <name>: a copy of the pools dir, without its base-tree, at $work/<name>; sets dir and kept
  rm -rf "${work:?}/$1"
  mkdir "$work/$1"
  cp "$work/pools/run" "$work/pools/pairs" "$work/pools/base.tsv" "$work/pools/branch.tsv" "$work/pools/status" "$work/$1/"
  dir=$work/$1
}
damaged shrunk
head -n 1 "$dir/base.tsv" >"$dir/b" && mv "$dir/b" "$dir/base.tsv"
kept=$(snapshot "$dir")
resume --pairs 4
refused "pools shorter than the ledger" "the pools hold 1 and 2 lines, fewer than pair 2 left (2 and 2)"
damaged long
printf '1 1 1\n2 2 2\n3 3 3\n4 4 4\n5 5 5\n' >"$dir/pairs"
kept=$(snapshot "$dir")
resume --pairs 4
refused "a ledger longer than N" "its ledger lists 5 pairs, more than 4"
damaged flat
printf '1 1 1\n2 1 2\n' >"$dir/pairs"
kept=$(snapshot "$dir")
resume --pairs 4
refused "a ledger whose pool lengths do not grow" "do not grow at pair 2 ('2 1 2' after 1 1)"
damaged garbled
printf '1 1 1\nx\n' >"$dir/pairs"
kept=$(snapshot "$dir")
resume --pairs 4
refused "a garbled ledger line" "line 2 reads 'x'"
# A tool from before #2687 ran a new band's window in the branch's half of a pair (#2687): half way or ended, such pairs
# are not judged or added to. Pairs of one list of worlds, whoever ran them, go on.
readings() { # readings <file> <world>...: two runs of the worlds, a line each
  local file=$1 run world
  shift
  for run in 1 2; do for world in "$@"; do printf 'run%s\ttree\t289\t%s\t16\t5.0\n' "$run" "$world"; done; done >"$file"
}
damaged unlike
readings "$dir/base.tsv" campaign_layer_3 tall_layer
readings "$dir/branch.tsv" campaign_layer_3 campaign_layer_4 tall_layer
printf '1 2 3\n2 4 6\n' >"$dir/pairs"
kept=$(snapshot "$dir")
before=$(wc -l <"$work/log")
resume --pairs 4
refused "pairs of an old tool with a new band in them" "its pairs ran campaign_layer_4 in one tree alone"
has "and which lines of its branch.tsv count" "its first 6 lines count as the new run's full.tsv"
sed -i.bak 's/^pairs 4$/pairs 2/' "$dir/run"
resume --pairs 2
refused "an ended run of them" "its pairs ran campaign_layer_4 in one tree alone"
same "with nothing built or run" "$(wc -l <"$work/log")" "$before"
damaged alike
echo 0 >"$dir/judge-status"
cp "$work/log" "$work/log.died"
readings "$dir/base.tsv" campaign_layer_3 tall_layer
readings "$dir/branch.tsv" campaign_layer_3 tall_layer
printf '1 2 2\n2 4 4\n' >"$dir/pairs"
resume --pairs 4
same "pairs of an old tool of one list of worlds go on" "$status" 0
has "and are kept" "pairs 1 to 2 kept"
mv "$work/log.died" "$work/log"
for f in pairs base-tree; do
  damaged "link-$f"
  rm -rf "${dir:?}/$f"
  ln -s "$work/escaped" "$dir/$f"
  kept=$(cat "$dir/base.tsv" "$dir/branch.tsv" "$dir/status" | cksum)
  resume --pairs 4
  same "a dangling symlink at $f: refused" "$status" 2
  has "and named" "$f is a symlink"
  if [[ -e $work/escaped ]]; then check "and nothing is written through it" 1; rm -rf "$work/escaped"; else check "and nothing is written through it" 0; fi
done
dir=

before=$(wc -l <"$work/log")
resume --pairs 4
same "the resume ends within" "$status" 0
same "it takes the recorded worlds that both trees name" "$(tail -n 1 "$work/log" | cut -d' ' -f3-14)" "$(sed -n 's/^worlds //p' "$work/pools/run" | cut -d' ' -f1-8) tall_layer tall_layer_floor base.tsv wait=600"
has "it keeps pairs 1 and 2 and drops the half pair's base line" \
  "pairs 1 to 2 kept; dropped 1 base and 0 branch lines of a half-finished pair"
same "both trees build again, then only pairs 3 and 4 run, in A B B A order" \
  "$(tail -n +$((before + 1)) "$work/log" | cut -d' ' -f1 | tr '\n' ' ')" "build build base branch branch base "
same "the half pair's reading is gone and both pools hold four whole pairs" \
  "$(tr '\n' ' ' <"$work/pools/base.tsv")|$(tr '\n' ' ' <"$work/pools/branch.tsv")" \
  "reading 1 reading 4 reading 6 reading 9 |reading 2 reading 3 reading 7 reading 8 "
same "the ledger lists four pairs, the torn line gone" "$(tr '\n' '|' <"$work/pools/pairs")" "1 1 1|2 2 2|3 3 3|4 4 4|"
has "it ends with the usual body line" \
  "[cost-pair] Body line: Cost pair (${branch_sha:0:12}): every band within, 4 pairs against ${base_sha:0:12}, judged $all_bands"
same "and the status says 0" "$(ended)" 0
same "and the worktree is removed" "$(git -C "$repo" worktree list | wc -l | tr -d ' ')" 1
if [[ -e $work/pools/.lock ]]; then check "and the lock is gone" 1; else check "and the lock is gone" 0; fi

# Links planted at the temp names an older version wrote through are never followed: temps are mktemp names.
for f in pairs.tmp base.tsv.tmp branch.tsv.tmp run.tmp; do ln -s "$work/escaped-$f" "$work/pools/$f"; done
# An unreachable origin: a fresh run refuses, a resume warns and checks the record against the local ref.
git -C "$repo" update-ref refs/remotes/origin/later later
status=0
STUB_LOG=$work/log "$repo/tools/cost-pair.sh" --base origin/later --out "$work/other" >"$work/out" 2>&1 || status=$?
same "a fresh run that cannot fetch its ref refuses" "$status" 2
before=$(wc -l <"$work/log")
ref=origin/later resume --pairs 4
same "a resume that cannot fetch its ref goes on" "$status" 0
has "and says so" "cannot fetch origin/later; resuming against the local ref"
has "a resume of an ended run says nothing was dropped" "pairs 1 to 4 kept; no half-finished pair"
same "and builds and runs nothing" "$(tail -n +$((before + 1)) "$work/log")" ""
has "and judges it again, to the same line" "Body line: Cost pair (${branch_sha:0:12}): every band within, 4 pairs"
# From a later commit, on a dirty tree, by a rule that reaches one band: the recorded commits are judged, not HEAD.
gitc commit --quiet --allow-empty -m "main merged"
echo dirty >"$repo/side"
rm -f "$work/log.reach"
STUB_REACH=$work/layer1 resume --pairs 4
same "an ended run is judged again from another commit" "$status" 0
has "to a line of the measured commit and the bands of today's rule" \
  "Body line: Cost pair (${branch_sha:0:12}): every band within, 4 pairs against ${base_sha:0:12}, judged layer_1"
same "its reach is the recorded commits'" "$(cat "$work/log.reach")" "$base_sha $branch_sha"
same "and nothing is built or run" "$(tail -n +$((before + 1)) "$work/log")" ""
echo branch >"$repo/side"
gitc reset --quiet --hard HEAD~1
kept=$(snapshot "$work/pools")
resume --pairs 6
refused "an ended run with another N" "pairs was '4', this command's is '6'"
damaged stranger
sed -i.bak "s/^base .*/base $(printf 'd%.0s' {1..40})/" "$dir/run"
kept=$(snapshot "$dir")
resume --pairs 4
refused "an ended run of a commit this clone lacks" "which is no commit of this clone"
dir=
escaped=$(find "$work" -maxdepth 1 -name 'escaped-*' | wc -l | tr -d ' ')
same "nothing is written through a planted temp-name link" "$escaped" 0
rm -f "$work"/pools/*.tmp

echo dirty >"$repo/side"
run 0 --pairs 2
has "a dirty tree gets no body line" "uncommitted changes, so there is no body line"
same "and asks for no reach narrower than every band" "$(tail -n 1 "$work/log.reach")" "--dirty $branch_sha"
has "and says why beside the band" "campaign_layer_1: reached: every band: uncommitted changes"
echo branch >"$repo/side"

echo old >"$work/pools/base.tsv"
rerun
same "a used pool is refused" "$status" 2
rm "$work/pools/base.tsv"
echo "running 1 earlier" >"$work/pools/status"
rerun
same "a used status file is refused" "$status" 2
same "and is left as it was" "$(ended)" "running 1 earlier"
# A dangling symlink is not -e, so a planted one must still be refused, or a later write would follow it out of <dir>.
for f in status base.tsv full.tsv; do
  fresh 0
  ln -s "$work/escaped" "$work/pools/$f"
  rerun
  same "a dangling symlink at $f is refused" "$status" 2
  if [[ -e $work/escaped ]]; then check "and nothing is written through it" 1; rm -f "$work/escaped"; else check "and nothing is written through it" 0; fi
done

for bad in "--pairs x" "--pairs 3" "--rounds 5"; do
  status=0
  # shellcheck disable=SC2086 # the flags are the words
  STUB_LOG=$work/log "$repo/tools/cost-pair.sh" $bad >"$work/out" 2>&1 || status=$?
  same "'$bad' is a usage error" "$status" 2
done

if [[ $failures -gt 0 ]]; then
  echo "$failures failed"
  exit 1
fi
echo "all passed"
