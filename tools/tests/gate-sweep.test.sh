#!/usr/bin/env bash
# Tests the file-to-gate mapping of tools/gate-sweep.sh (tools/lib/gate-paths.sh): which paths are gate code, and which Gradle
# tasks or tools each one runs, through `gate-sweep.sh --map`, which reads only the tree it is given; and one sweep end to end
# over a local origin, a stub gh and a fake gradlew. No network, no Gradle.
# Usage: tools/tests/gate-sweep.test.sh
# repo-lint
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
sweep=$tools/gate-sweep.sh
repo=$(cd "$tools/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
# shellcheck source=../lib/gate-paths.sh
source "$tools/lib/gate-paths.sh"

cases=0
failures=0
pass() { cases=$((cases + 1)); echo "ok   $1"; }
fail() { cases=$((cases + 1)); failures=$((failures + 1)); echo "FAIL $1"; }

# is_gate <path> / not_gate <path>
is_gate() { if is_gate_path "$1"; then pass "gate path: $1"; else fail "gate path: $1"; fi; }
not_gate() { if is_gate_path "$1"; then fail "not a gate path: $1"; else pass "not a gate path: $1"; fi; }
is_gate gradle/keybind-gate.gradle.kts
is_gate gradle/keybind-allowlist.txt
is_gate gradle/vanilla-sound-allowlist.txt
is_gate gradle/banned-vanilla-sounds.txt
is_gate gradle/literals.gradle.kts
is_gate tools/EnumSwitchGate.java
is_gate tools/comment_length_gate.py
is_gate .githooks/pre-push
is_gate gradle/gametest.gradle.kts
is_gate gradle/server-test-weights.txt
is_gate gradle/lang.gradle.kts
is_gate gradle/run-jvm.gradle.kts
is_gate build.gradle.kts
is_gate config/checkstyle/checkstyle.xml
is_gate tools/check-homage.py
is_gate .github/workflows/ci.yml
is_gate tools/tests/conflict_markers.py
is_gate tools/tests/test_docs.py
is_gate tools/tests/test_loot_table_format.py
is_gate tools/tests/no-pipe-grep-q.test.sh
not_gate gradle/libs.versions.toml
not_gate tools/tests/test_drifter.py
not_gate tools/tests/merge-pr.test.sh
not_gate tools/tests/keybind_gate_check.py
not_gate tools/merge-pr.sh
not_gate src/main/java/A.java
not_gate ""

# A fixture tree: two gates that share a Java scanner, a list one gate reads, a helper that registers no task.
t=$work/tree
mkdir -p "$t/gradle" "$t/tools"
cat >"$t/gradle/alpha-gate.gradle.kts" <<'KTS'
val gateSource = file("tools/ScanGate.java")
tasks.register("checkAlphaGate") { }
tasks.register<Exec>("checkAlphaExtra") { }
tasks.register("notAGate") { }
KTS
cat >"$t/gradle/beta-gate.gradle.kts" <<'KTS'
val gateSource = file("tools/ScanGate.java")
val list = file("gradle/beta-allowlist.txt")
tasks.register("checkBetaGate") { }
KTS
printf 'x\n' >"$t/gradle/helper-gate.gradle.kts"
printf 'x\n' >"$t/gradle/beta-allowlist.txt"
printf 'x\n' >"$t/tools/ScanGate.java"
printf 'x\n' >"$t/tools/other_gate.py"

# map <path>...: the mapping over the fixture tree, tab-separated lines joined by `;`.
map() { "$sweep" --map --root "$t" "$@" | tr '\n' ';'; }
expect() { # <name> <wanted> <path>...
  local name=$1 want=$2 got
  shift 2
  got=$(map "$@")
  if [[ $got == "$want" ]]; then pass "$name"; else fail "$name (got: $got, wanted: $want)"; fi
}
tab=$'\t'
expect "a gate file maps to every check task it registers, and only those" \
  "gradle${tab}checkAlphaGate;gradle${tab}checkAlphaExtra;" gradle/alpha-gate.gradle.kts
expect "a list maps to the gate that reads it" "gradle${tab}checkBetaGate;" gradle/beta-allowlist.txt
expect "a shared scanner maps to every gate that names it" \
  "gradle${tab}checkAlphaGate;gradle${tab}checkAlphaExtra;gradle${tab}checkBetaGate;" tools/ScanGate.java
expect "a Python gate maps to the tool" "py${tab}tools/other_gate.py;" tools/other_gate.py
expect "a gate file that registers no task is reported unswept" \
  "unswept${tab}gradle/helper-gate.gradle.kts${tab}registers no check task: run ./gradlew check -x runGameTest;" gradle/helper-gate.gradle.kts
expect "the pre-push hook is reported unswept" \
  "unswept${tab}.githooks/pre-push${tab}a hook, not a build task: read its diff against each open PR by hand;" .githooks/pre-push
expect "a deleted gate file is reported unswept" \
  "unswept${tab}gradle/gone-gate.gradle.kts${tab}no longer in the tree: nothing to run;" gradle/gone-gate.gradle.kts
expect "a path that is not a gate maps to nothing" "" src/main/java/A.java tools/merge-pr.sh
expect "two paths naming one task list it once" \
  "gradle${tab}checkBetaGate;gradle${tab}checkAlphaGate;gradle${tab}checkAlphaExtra;" gradle/beta-allowlist.txt tools/ScanGate.java

# The map is data: a rule file of its own drives it.
printf 'foo/*  tasks one two; unswept by hand\nbar/*  ignore\n' >"$work/map.txt"
mkdir -p "$work/mt/foo"
touch "$work/mt/foo/x"
got=$(GATE_MAP_FILE=$work/map.txt "$sweep" --map --root "$work/mt" foo/x bar/y baz/z | tr '\n' ';')
if [[ $got == "gradle${tab}one;gradle${tab}two;unswept${tab}foo/x${tab}by hand;" ]]; then pass "a rule file picks the actions: tasks, unswept, ignore"; else fail "a rule file picks the actions (got: $got)"; fi
printf 'gradle/*  script; skip checkAlphaExtra; tasks extra\n' >"$work/skip-map.txt"
got=$(GATE_MAP_FILE=$work/skip-map.txt "$sweep" --map --root "$t" gradle/alpha-gate.gradle.kts | tr '\n' ';')
if [[ $got == "gradle${tab}checkAlphaGate;gradle${tab}extra;" ]]; then pass "skip drops a task the rule's other actions yield"; else fail "skip drops a task (got: $got)"; fi
# The real tree.
real=$("$sweep" --map --root "$repo" gradle/gametest.gradle.kts | tr '\n' ';')
# checkGametestFixtures is gate_batch.py's fixture harness, not a gate of the tree: it refuses without its -P arguments (#2079).
if [[ $real == "gradle${tab}checkReadsLightGate;gradle${tab}scanGametestSources;gradle${tab}generateGametestModJson;" ]]; then pass "gametest.gradle.kts runs its check, its scan and generateGametestModJson, not the fixture harness"; else fail "gametest.gradle.kts mapping (got: $real)"; fi
real=$("$sweep" --map --root "$repo" tools/tests/test_docs.py tools/tests/no-pipe-grep-q.test.sh tools/check-homage.py | tr '\n' ';')
if [[ $real == "unittest${tab}tools/tests/test_docs.py;shell${tab}tools/tests/no-pipe-grep-q.test.sh;py${tab}tools/check-homage.py;" ]]; then pass "repo-wide lints and tests map to what runs them"; else fail "repo-wide lints (got: $real)"; fi
real=$("$sweep" --map --root "$repo" .github/workflows/ci.yml | cut -f1,2 | tr '\n' ';')
if [[ $real == "unswept${tab}.github/workflows/ci.yml;" ]]; then pass "what cannot run is UNSWEPT with a manual step"; else fail "UNSWEPT mapping (got: $real)"; fi
real=$("$sweep" --map --root "$repo" tools/tests/gate_checks.py tools/tests/gate_batch.py gradle/server-test-weights.txt | tr '\n' ';')
if [[ $real == "slot${tab}tools/tests/gate_checks.py;" ]]; then pass "the fixture harness and the server weights run gate_checks.py in the slot, once"; else fail "slot mapping (got: $real)"; fi

# The real tree: the shipped gates the incidents came from.
real=$("$sweep" --map --root "$repo" gradle/keybind-allowlist.txt | tr '\n' ';')
if [[ $real == "gradle${tab}checkKeybindGate;" ]]; then pass "the keybind list runs checkKeybindGate"; else fail "the keybind list runs checkKeybindGate (got: $real)"; fi
real=$("$sweep" --map --root "$repo" tools/EnumSwitchGate.java | tr '\n' ';')
if [[ $real == "gradle${tab}checkEnumSwitchGate;" ]]; then pass "EnumSwitchGate.java runs checkEnumSwitchGate"; else fail "EnumSwitchGate.java runs checkEnumSwitchGate (got: $real)"; fi
real=$("$sweep" --map --root "$repo" tools/comment_length_gate.py | tr '\n' ';')
if [[ $real == "py${tab}tools/comment_length_gate.py;" ]]; then pass "the comment-length gate runs as a tool"; else fail "the comment-length gate runs as a tool (got: $real)"; fi
# Every shipped gate file maps to something runnable or is reported: none vanishes silently.
silent=
for f in "$repo"/gradle/*gate*.gradle.kts; do
  rel=gradle/$(basename "$f")
  [[ -n $("$sweep" --map --root "$repo" "$rel") ]] || silent="$silent $rel"
done
if [[ -z $silent ]]; then pass "every shipped gate file maps to a task or is reported"; else fail "gate files that map to nothing:$silent"; fi

# Failure parsing: a recorded Gradle failure (tools/tests/fixtures/gate-sweep/README.md says where it is from).
# shellcheck source=../lib/gradle-failure.sh
source "$tools/lib/gradle-failure.sh"
log=$tools/tests/fixtures/gate-sweep/vanilla-sound-gate-failure.gradle.log
got=$(gradle_failed_tasks "$log")
if [[ $got == "checkVanillaSoundGate" ]]; then pass "the failed task is named without its colon"; else fail "the failed task is named (got: $got)"; fi
msg=$(gradle_failure_message "$log")
case $msg in
  "Banned vanilla sounds. "*"HangarTerminal.java:94 banned vanilla sound 'MoleState.WRECKED'"*) pass "the message keeps the gate's text and the offending line" ;;
  *) fail "the message keeps the gate's text and the offending line (got: $msg)" ;;
esac
case $msg in
  *"Execution failed for task"*|*"* Try"*|*"--stacktrace"*|*$'\n'*) fail "the message drops Gradle's boilerplate and stays on one line (got: $msg)" ;;
  *) pass "the message drops Gradle's boilerplate and stays on one line" ;;
esac
printf 'FAILURE: Build failed with an exception.\n\n* What went wrong:\nCould not resolve all files.\n\n* Try:\n' >"$work/nogate.log"
if [[ -z $(gradle_failed_tasks "$work/nogate.log") && $(gradle_failure_message "$work/nogate.log") == "Could not resolve all files." ]]; then
  pass "a build that failed before any task names no task and keeps its message"
else
  fail "a build that failed before any task"
fi
: >"$work/empty.log"
if [[ -z $(gradle_failed_tasks "$work/empty.log") && -z $(gradle_failure_message "$work/empty.log") ]]; then pass "an empty log parses to nothing"; else fail "an empty log parses to nothing"; fi

# Coverage: every Gradle script that registers a check task is gate code, or is listed here as one that is not (none today); and a
# task registered under a name built at runtime would be missed by `script`, so none may exist.
not_gate_scripts=" "
uncovered=
for f in "$repo"/gradle/*.kts "$repo"/build.gradle.kts; do
  rel=${f#"$repo"/}
  [[ -n $(gate_check_tasks "$f") ]] || continue
  if ! is_gate_path "$rel" && [[ $not_gate_scripts != *" $rel "* ]]; then uncovered="$uncovered $rel"; fi
done
if [[ -z $uncovered ]]; then pass "every script that registers a check task is gate code"; else fail "scripts that register a check task but are no gate path (add a rule to tools/gate-map.txt):$uncovered"; fi
unseen=
for f in "$repo"/gradle/*.kts "$repo"/build.gradle.kts; do
  loose=$(grep -cE 'register.*"check' "$f" || true)
  strict=$(gate_check_tasks "$f" | wc -l | tr -d ' ')
  [[ $loose -le $strict ]] || unseen="$unseen ${f#"$repo"/}"
done
if [[ -z $unseen ]]; then pass "no check task is registered under a name the mapping cannot read"; else fail "check tasks registered by a non-literal name (list them with 'tasks' in tools/gate-map.txt):$unseen"; fi
# A task that `check` runs under a name without "check" is not found by its name: the map lists it.
unlisted=
map_tasks=" $(grep '^build.gradle.kts ' "$repo/tools/gate-map.txt") "
while IFS= read -r task; do
  [[ -z $task || $map_tasks == *" $task "* ]] || unlisted="$unlisted $task"
done <<<"$(sed -nE 's/^tasks\.check \{ dependsOn\(([A-Za-z]+)\) \}$/\1/p' "$repo/build.gradle.kts")"
if [[ -z $unlisted ]]; then pass "every task check depends on is in the map"; else fail "tasks of build.gradle.kts that check depends on (list them with 'tasks' in tools/gate-map.txt):$unlisted"; fi
# The gametest entry points the map names exist.
for task in scanGametestSources generateGametestModJson checkGametestFixtures; do
  if grep -qE "\"$task\"|val $task([^[:alnum:]_]|$)" "$repo/gradle/gametest.gradle.kts"; then pass "gametest.gradle.kts defines $task"; else fail "gametest.gradle.kts defines $task"; fi
done

# End to end (#2079): a check task that refuses to run without its -P arguments fails on the base too, so it is a SWEEP ERROR,
# never an open PR's failure; a real gate failure is still the PR's. A local origin (its path ends in the repo's GitHub name, which
# the origin check reads), a stub gh that lists the open PRs, and a fake gradlew.
e2e=$work/e2e
origin_dir=$e2e/github.com/pkeppeler/deepcharter.git
c=$e2e/clone
git init -q --bare "$origin_dir"
git init -q -b main "$c"
# The pushing user's global config must not reach these commits: a signer that is locked would refuse the push.
git -C "$c" config commit.gpgsign false
mkdir -p "$c/tools/lib" "$c/gradle" "$e2e/bin"
cp "$sweep" "$c/tools/"
cp "$tools/lib/gate-paths.sh" "$tools/lib/gradle-failure.sh" "$tools/lib/gh-rest.sh" "$c/tools/lib/"
printf 'gradle/*gate*.gradle.kts  script\ntools/slot_check.py  slot\n' >"$c/tools/gate-map.txt"
# A slot check, and a tools/py that runs it with bash.
printf '#!/usr/bin/env bash\nexec bash "$@"\n' >"$c/tools/py"
cat >"$c/tools/slot_check.py" <<'SH'
[[ ! -f slot-bad.txt ]] || { echo "FAIL: slot-bad.txt breaks the slot check"; seq 20; exit 1; }
SH
chmod +x "$c/tools/py"
printf 'tasks.register("checkRealGate") { }\ntasks.register("checkNeedsArgs") { }\n' >"$c/gradle/fix-gate.gradle.kts"
printf 'tasks.register("checkOwnGate") { }\n' >"$c/gradle/own-gate.gradle.kts"
printf 'tasks.register("checkScan") { }\ntasks.register("checkDependent") { }\n' >"$c/gradle/dep-gate.gradle.kts"
cat >"$c/gradlew" <<'SH'
#!/usr/bin/env bash
# Fake Gradle --continue: checkNeedsArgs refuses without -PneedsCases; checkRealGate, checkOwnGate and checkScan fail when
# bad.txt, own-bad.txt and scan-bad.txt are in the tree; checkDependent depends on checkScan, so it is skipped (no `> Task` line,
# not listed as failed) when checkScan fails.
args=" $* " failures=0 scan_ok=1
for task in checkRealGate checkNeedsArgs checkOwnGate checkScan checkDependent; do
  [[ $args == *" $task "* || ($task == checkScan && $args == *" checkDependent "*) ]] || continue
  why=
  case $task in
    checkNeedsArgs) [[ $args == *" -PneedsCases="* ]] || why="-PneedsCases is required" ;;
    checkRealGate) [[ ! -f bad.txt ]] || why="bad.txt breaks the real gate" ;;
    checkOwnGate) [[ ! -f own-bad.txt ]] || why="own-bad.txt breaks the gate PR's own gate" ;;
    checkScan) [[ ! -f scan-bad.txt ]] || { why="scan-bad.txt breaks the scan"; scan_ok=; } ;;
    checkDependent) [[ -n $scan_ok ]] || continue ;;
  esac
  if [[ -z $why ]]; then
    printf '> Task :%s\n' "$task"
    continue
  fi
  failures=$((failures + 1))
  printf '> Task :%s FAILED\n\n* What went wrong:\nExecution failed for task '"'"':%s'"'"'.\n> %s\n\n* Try:\n' "$task" "$task" "$why"
done
[[ $failures -eq 0 ]]
SH
chmod +x "$c/gradlew"
g() { git -C "$c" -c push.negotiate=false -c user.name=t -c user.email=t@example.invalid "$@"; }
g add -A
g commit -qm main
g remote add origin "$origin_dir"
g push -q origin main
g checkout -qb gate
printf '// tightened\n' >>"$c/gradle/fix-gate.gradle.kts"
g commit -qam gate
g checkout -q -b pr7 main
printf 'x\n' >"$c/fine.txt"
g add fine.txt
g commit -qm pr7
g push -q origin HEAD:refs/pull/7/head
g checkout -q -b pr8 main
printf 'x\n' >"$c/bad.txt"
g add bad.txt
g commit -qm pr8
g push -q origin HEAD:refs/pull/8/head
# gate-own: a gate PR that breaks its own gate on the base. gate-dep: one whose base fails a task another gate task depends on.
g checkout -q -b gate-own main
printf '// tightened\n' >>"$c/gradle/own-gate.gradle.kts"
printf 'x\n' >"$c/own-bad.txt"
g add -A
g commit -qm gate-own
g checkout -q -b gate-dep main
printf '// tightened\n' >>"$c/gradle/dep-gate.gradle.kts"
printf 'x\n' >"$c/scan-bad.txt"
g add -A
g commit -qm gate-dep
# pr10 fails the slot check; gate-slot changes that check; gate-slot-red fails it on the base.
g checkout -q -b pr10 main
printf 'x\n' >"$c/slot-bad.txt"
g add -A
g commit -qm pr10
g push -q origin HEAD:refs/pull/10/head
g checkout -q -b gate-slot main
printf '# tightened\n' >>"$c/tools/slot_check.py"
g commit -qam gate-slot
g checkout -q -b gate-slot-red
printf 'x\n' >"$c/slot-bad.txt"
g add -A
g commit -qm gate-slot-red
# pr11 shares no history with main; pr12 conflicts with gate-slot.
g checkout -q --orphan pr11
g commit -qm pr11
g push -q origin HEAD:refs/pull/11/head
g checkout -q -b pr12 main
printf '# another edit\n' >>"$c/tools/slot_check.py"
g commit -qam pr12
g push -q origin HEAD:refs/pull/12/head
g checkout -q gate
cat >"$e2e/bin/gh" <<SH
#!/usr/bin/env bash
printf '7\t%s\tfalse\n8\t%s\tfalse\n9\t%s\ttrue\n10\t%s\tfalse\n11\t%s\tfalse\n12\t%s\tfalse\n' "$(g rev-parse pr7)" "$(g rev-parse pr8)" "$(g rev-parse pr8)" "$(g rev-parse pr10)" "$(g rev-parse pr11)" "$(g rev-parse pr12)"
SH
chmod +x "$e2e/bin/gh"
rc=0
out=$(PATH="$e2e/bin:$PATH" DEEPCHARTER_GRADLE_LOCK=$e2e/lock "$c/tools/gate-sweep.sh" --local gate 2>&1) || rc=$?
pr7=$(sed -n '/^--- PR #7/,/^--- PR #8/p' <<<"$out")
pr8=$(sed -n '/^--- PR #8/,/^===/p' <<<"$out")
if [[ $out == *"SWEEP ERROR (fails on the base, so not swept on the PRs): checkNeedsArgs"* ]]; then
  pass "a check task that refuses without its -P arguments is a sweep error on the base"
else
  fail "a check task that refuses without its -P arguments is a sweep error on the base (got: $out)"
fi
if [[ $pr7 == *"  ok"* && $pr7 != *checkNeedsArgs* && $pr8 != *checkNeedsArgs* ]]; then
  pass "the refusing task is blamed on no open PR"
else
  fail "the refusing task is blamed on no open PR (got: $out)"
fi
if [[ $pr8 == *"WOULD FAIL"*"checkRealGate: bad.txt breaks the real gate"* && $out == *"would fail: #8"$'\n'* ]]; then
  pass "a real gate failure is still the open PR's"
else
  fail "a real gate failure is still the open PR's (got: $out)"
fi
if [[ $out == *"not swept (draft): #9"$'\n'* && $out != *"--- PR #9"* ]]; then
  pass "a draft is named as not swept, and not swept"
else
  fail "a draft is named as not swept, and not swept (got: $out)"
fi
if [[ $rc -eq 2 && $out == *"Sweep incomplete: no body line."* ]]; then pass "a sweep error leaves no body line"; else fail "a sweep error leaves no body line (rc=$rc)"; fi
rc=0
out=$(PATH="$e2e/bin:$PATH" DEEPCHARTER_GRADLE_LOCK=$e2e/lock "$c/tools/gate-sweep.sh" --local gate-own 2>&1) || rc=$?
if [[ $rc -eq 2 && $out == *"SWEEP ERRORS"*"base: gradle checkOwnGate fails"* && $out == *"Sweep incomplete: no body line."* \
  && $out != *"Body line:"* && $out != *"would fail:"* && $out != *"--- PR #"* ]]; then
  pass "a gate PR that breaks its own gate is a sweep error, blamed on no PR, with no body line"
else
  fail "a gate PR that breaks its own gate (rc=$rc, got: $out)"
fi
rc=0
out=$(PATH="$e2e/bin:$PATH" DEEPCHARTER_GRADLE_LOCK=$e2e/lock "$c/tools/gate-sweep.sh" --local gate-dep 2>&1) || rc=$?
if [[ $rc -eq 2 && $out == *"gradle checkScan fails on the base"*"and checkDependent did not run there"* && $out != *"--- PR #"* ]]; then
  pass "a base failure that skips a dependent gate task stops once, naming both, before any PR"
else
  fail "a base failure that skips a dependent gate task (rc=$rc, got: $out)"
fi

# A slot check. The stub flock runs the first FLOCK_GRANTS commands and then times out, as `flock -w` does.
cat >"$e2e/bin/flock" <<'SH'
#!/usr/bin/env bash
calls=$(($(cat "$FLOCK_CALLS" 2>/dev/null || echo 0) + 1))
echo "$calls" >"$FLOCK_CALLS"
[[ $calls -le $FLOCK_GRANTS ]] || exit 1
shift 4 # -o -w <seconds> <lock>
exec "$@"
SH
chmod +x "$e2e/bin/flock"
# slot_sweep <grants> <branch> [<open PRs>]: sets $out and $rc.
slot_sweep() {
  rm -f "$e2e/flock-calls"
  rc=0
  out=$(PATH="$e2e/bin:$PATH" FLOCK_CALLS=$e2e/flock-calls FLOCK_GRANTS=$1 DEEPCHARTER_GRADLE_LOCK=$e2e/lock \
    GATE_SWEEP_ONLY="${3:-7 10}" "$c/tools/gate-sweep.sh" --local "$2" 2>&1) || rc=$?
}
slot_sweep 9 gate-slot
if [[ $rc -eq 1 && $out == *"--- PR #7"$'\n'"  ok"* && $out == *"WOULD FAIL"*"tools/slot_check.py: FAIL: slot-bad.txt breaks the slot check"* \
  && $out == *"would fail: #10"$'\n'* && $(cat "$e2e/flock-calls") == 3 ]]; then
  pass "a slot check runs under the lock, on the base first, and its failure is the open PR's"
else
  fail "a slot check that fails on one open PR (rc=$rc, got: $out)"
fi
slot_sweep 9 gate-slot-red
if [[ $rc -eq 2 && $out == *"base: tools/slot_check.py fails"* && $out == *"Sweep incomplete: no body line."* && $out != *"--- PR #"* ]]; then
  pass "a slot check that fails on the base is a sweep error, blamed on no PR"
else
  fail "a slot check that fails on the base (rc=$rc, got: $out)"
fi
slot_sweep 1 gate-slot
if [[ $rc -eq 2 && $out == *"#10: tools/slot_check.py did not get the Gradle slot lock"* && $out != *"would fail:"* && $out != *"Body line:"* ]]; then
  pass "a slot check that never got the lock is a sweep error, blamed on no PR"
else
  fail "a slot check that never got the lock (rc=$rc, got: $out)"
fi

slot_sweep 0 gate-slot
if [[ $rc -eq 2 && $out == *"base: tools/slot_check.py did not run on"* && $out != *"fails on"* ]]; then
  pass "a lock timeout on the base says the check did not run, not that it fails"
else
  fail "a lock timeout on the base (rc=$rc, got: $out)"
fi
slot_sweep 9 gate-slot 12
if [[ $rc -eq 0 && $out == *"conflict with the gate PR (not swept): #12"$'\n'* && $out == *"Body line:"* ]]; then
  pass "a PR with unmerged paths is a conflict"
else
  fail "a PR with unmerged paths is a conflict (rc=$rc, got: $out)"
fi
slot_sweep 9 gate-slot 11
if [[ $rc -eq 2 && $out == *"#11: git could not merge it: "*"unrelated histories"* && $out != *"conflict with the gate PR"* \
  && $out != *"Body line:"* ]]; then
  pass "a merge that fails with no unmerged path is a sweep error with git's message, and no body line"
else
  fail "a merge that fails with no unmerged path (rc=$rc, got: $out)"
fi
git clone -q --depth 1 -b main "file://$origin_dir" "$e2e/shallow"
rc=0
out=$("$e2e/shallow/tools/gate-sweep.sh" --local HEAD 2>&1) || rc=$?
if [[ $rc -eq 2 && $out == *"shallow"*"git fetch --unshallow origin"* ]]; then
  pass "a shallow clone is refused with the fix"
else
  fail "a shallow clone is refused with the fix (rc=$rc, got: $out)"
fi

# Every `skip` in the shipped map names a task its rule's script registers: a mistyped one would skip nothing, silently.
bad_skips=
while read -r glob actions; do
  [[ -n $glob && $glob != \#* && $actions == *skip* ]] || continue
  while IFS= read -r action; do
    read -r verb args <<<"$action"
    [[ $verb == skip ]] || continue
    for task in $args; do
      grep -qE "tasks\.register(<[A-Za-z]+>)?\(\"$task\"\)" "$repo/$glob" 2>/dev/null || bad_skips="$bad_skips $glob:$task"
    done
  done <<<"${actions//;/$'\n'}"
done <"$repo/tools/gate-map.txt"
if [[ -z $bad_skips ]]; then pass "every skip names a task its rule's script registers"; else fail "skips that name no task the rule's script registers:$bad_skips"; fi

# Usage errors.
rc=0
"$sweep" >/dev/null 2>&1 || rc=$?
if [[ $rc -eq 2 ]]; then pass "no argument is a usage error"; else fail "no argument is a usage error (rc=$rc)"; fi
rc=0
"$sweep" abc >/dev/null 2>&1 || rc=$?
if [[ $rc -eq 2 ]]; then pass "a non-number is a usage error"; else fail "a non-number is a usage error (rc=$rc)"; fi

echo
echo "$cases cases, $failures failed"
[[ $failures -eq 0 ]]
