#!/usr/bin/env bash
# Tests .githooks/pre-push (one Gradle run, budget, failing task named) with stub gradlew, uv, java and shellcheck: skip rules, docs-only pushes skipping Gradle, failure blocking, worktree cwd, the JDK 25 the gate checks get.
# Usage: tools/tests/pre-push-hook.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

mkdir -p "$work/.githooks" "$work/bin" "$work/tools/lib"
cp "$repo/tools/shellcheck.sh" "$repo/tools/py" "$work/tools/"
cp "$repo/tools/lib/jdk25.sh" "$work/tools/lib/"
cp "$repo/.python-version" "$work/.python-version"
cp "$repo/.githooks/pre-push" "$work/.githooks/pre-push"
git init -q "$work" # tools/shellcheck.sh asks git which files to lint
# The hook's repo lints step runs the real runner over the marked tests of the tree being pushed: here one fixture lint.
add_lint() { # add_lint <tree>
  mkdir -p "$1/tools/tests"
  cp "$repo/tools/repo-lints.sh" "$1/tools/"
  cat >"$1/tools/tests/fixture-lint.test.sh" <<'S'
#!/usr/bin/env bash
# repo-lint
echo "fixture-lint ran" >>"${STUB_LOG:-/dev/null}.lints"
[[ ${STUB_FAIL:-} != lint ]] || { echo "FAIL src/A.java: add the missing call"; exit 1; }
S
}
add_lint "$work"
cat >"$work/gradlew" <<'S'
#!/usr/bin/env bash
echo "gradlew $*" >>"$STUB_LOG"
echo "> Task :compileJava"
[[ ${STUB_FAIL:-} != compile ]] || { echo "> Task :compileClientJava FAILED"; exit 1; }
[[ ${STUB_FAIL:-} != gradle ]] || { echo "> Task :spotlessJavaCheck FAILED"; echo "Execution failed for task ':spotlessJavaCheck'."; exit 1; }
S
# The hook runs Python through tools/py, which runs uv: the stub uv plays the interpreter.
cat >"$work/bin/uv" <<'S'
#!/usr/bin/env bash
[[ $* == *' -c pass' ]] && exit 0 # the availability probe is not a counted call
echo "uv $*" >>"$STUB_LOG"
[[ -z ${STUB_GIT_INIT:-} ]] || { git init -q "$STUB_GIT_INIT" && git -C "$STUB_GIT_INIT" config deepcharter.leak 1; }
case "$*" in
  *conflict_markers*) [[ ${STUB_FAIL:-} != conflict ]] ;;
  *comment_length_gate*) [[ ${STUB_FAIL:-} != comment ]] ;;
  *lang_repeat_gate*) [[ ${STUB_FAIL:-} != lang ]] ;;
  *tool_tests*) cat "${!#}" >"$STUB_LOG.changed"; [[ ${STUB_FAIL:-} != unittest ]] ;;
  *gate_checks*) echo "JAVA_HOME=${JAVA_HOME:-} java=$(command -v java)" >"$STUB_LOG.gate" ;;
  *) true ;;
esac
S
cat >"$work/bin/shellcheck" <<'S'
#!/usr/bin/env bash
if [[ ${1:-} == --version ]]; then echo "version: ${STUB_SC_VERSION-0.11.0}"; exit 0; fi
# The pass over the sourced files is part of the one lint step, so it is not a call of its own.
[[ " $* " == *' -s bash '* ]] || echo "shellcheck $*" >>"$STUB_LOG"
[[ ${STUB_FAIL:-} != shellcheck ]]
S
# stub_java <bin dir> <version>: a java that reports <version> as a JDK does. The gate checks need 25 (tools/lib/jdk25.sh).
stub_java() {
  mkdir -p "$1"
  printf '#!/usr/bin/env bash\necho "openjdk version \\"%s\\" 2026-10-20" >&2\n' "$2" >"$1/java"
  chmod +x "$1/java"
}
stub_java "$work/bin" 25.0.1
chmod +x "$work/gradlew" "$work/bin/uv" "$work/bin/shellcheck" "$work/.githooks/pre-push" "$work/tools/py"

failures=0
check() { # check <description> <expected> <actual>
  if [[ $2 == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: expected [$2] got [$3]"; failures=$((failures + 1)); fi
}

zero=0000000000000000000000000000000000000000
sha=1111111111111111111111111111111111111111

# run_hook <stdin>: prints "<exit status>:<number of stub calls>"
run_hook() {
  : >"$work/calls"
  local status=0
  (cd "$work" && printf '%s' "$1" | STUB_LOG="$work/calls" PATH="$work/bin:$PATH" bash "$work/.githooks/pre-push" origin url) \
    >"$work/out" 2>&1 || status=$?
  echo "$status:$(wc -l <"$work/calls" | tr -d ' ')"
}

nl=$'\n'
check "normal push runs gradle and python" "0:7" "$(run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
check "branch delete is skipped" "0:0" "$(run_hook "(delete) $zero refs/heads/b $sha$nl")"
check "push to pr-media is skipped" "0:0" "$(run_hook "refs/heads/pr-media $sha refs/heads/pr-media $zero$nl")"
check "empty push is skipped" "0:0" "$(run_hook "")"
check "delete plus normal push still runs checks" "0:7" "$(run_hook "(delete) $zero refs/heads/a $sha${nl}refs/heads/b $sha refs/heads/b $zero$nl")"
lint_runs() { wc -l <"$work/calls.lints" 2>/dev/null | tr -d ' ' || echo 0; }
out_has() { grep -qF -- "$1" "$work/out" && echo yes || echo no; }
rm -f "$work/calls.lints"
check "a passing repo lint does not block, and runs once" "0:7:1" "$(run_hook "refs/heads/b $sha refs/heads/b $zero$nl"):$(lint_runs)"
check "each lint is named as it is waited on" "yes" "$(out_has 'repo lint tools/tests/fixture-lint.test.sh')"
check "a failing repo lint blocks, gradle not reached" "1:3" "$(STUB_FAIL=lint run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
check "the failure names the lint" "yes" "$(out_has 'FAIL repo lint tools/tests/fixture-lint.test.sh:')"
check "the failure shows the lint's own message" "yes" "$(out_has 'FAIL src/A.java: add the missing call')"
check "the hook says which step failed" "yes" "$(out_has 'pre-push: repo lints')"
rm -f "$work/calls.lints"
check "a branch delete runs no lint" "0:0:no" "$(run_hook "(delete) $zero refs/heads/b $sha$nl"):$([[ -e $work/calls.lints ]] && echo yes || echo no)"

# Markers: not-run and unmarked tests stay out, a missing command skips with a warning, a bad marker or an empty list fails.
other=$work/tools/tests/other.test.sh
with_other() { # with_other <header line>: the hook's result with a second shell test that always fails
  printf '#!/usr/bin/env bash\n%s\necho "other failed"\nexit 1\n' "$1" >"$other"
  run_hook "refs/heads/b $sha refs/heads/b $zero$nl"
}
check "an unmarked shell test is not run" "0:7" "$(with_other '# a tool test')"
check "a not-run test is not run" "0:7" "$(with_other '# repo-lint: not-run it starts Gradle')"
check "a marker below the header comment does not count" "0:7" "$(with_other $'true\n# repo-lint')"
check "a needed command that is missing skips the lint" "0:7" "$(with_other '# repo-lint: needs bash no-such-command')"
check "the skip is warned, naming the lint and the command" "yes" \
  "$(out_has 'repo lint tools/tests/other.test.sh needs no-such-command, not found: skipping')"
check "a needed command that is there runs the lint" "1:3" "$(with_other '# repo-lint: needs bash')"
check "an unreadable marker blocks and names the test" "1:3:yes" \
  "$(with_other '# repo-lint: sometimes'):$(out_has 'FAIL repo lint tools/tests/other.test.sh: unreadable marker')"
check "two markers in one test block and name it" "1:3:yes" \
  "$(with_other $'# repo-lint: not-run it starts Gradle\n# repo-lint'):$(out_has 'other.test.sh: more than one')"
rm "$other"
mv "$work/tools/tests/fixture-lint.test.sh" "$work/fixture-lint.aside"
check "no marked test at all blocks: nothing was checked" "1:3:yes" \
  "$(run_hook "refs/heads/b $sha refs/heads/b $zero$nl"):$(out_has 'nothing was checked')"
mv "$work/fixture-lint.aside" "$work/tools/tests/fixture-lint.test.sh"

# The lints run at the same time: each of these two waits for the other's file, which a serial run never makes in time.
for pair in "a b" "b a"; do
  read -r me you <<<"$pair"
  printf '#!/usr/bin/env bash\n# repo-lint\n: >"%s/%s.up"\nfor _ in {1..100}; do [[ -e "%s/%s.up" ]] && exit 0; sleep 0.1; done\nexit 1\n' \
    "$work" "$me" "$work" "$you" >"$work/tools/tests/$me.test.sh"
done
check "the lints run in parallel" "0:7" "$(run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
rm "$work/tools/tests/a.test.sh" "$work/tools/tests/b.test.sh"

# A lint that hangs: stopped at the limit with what it started, or when the run is stopped.
printf '#!/usr/bin/env bash\n# repo-lint\nsleep 30 &\necho $! >"%s/sleeper"\nwait\n' "$work" >"$other"
# A killed child nobody has reaped yet (state Z) is gone.
alive() { case $(ps -o stat= -p "$(cat "$work/sleeper")" 2>/dev/null) in '' | Z*) echo gone ;; *) echo alive ;; esac; }
check "a lint past the limit blocks, names itself and takes its children with it" "1:yes:gone" \
  "$(DEEPCHARTER_REPO_LINT_SECONDS=1 run_hook "refs/heads/b $sha refs/heads/b $zero$nl" | cut -d: -f1):$(out_has 'other.test.sh: still running after 1 s'):$(alive)"
for signal in INT TERM HUP QUIT; do
  rm -f "$work/sleeper"
  # -m gives the runner a group of its own and leaves its INT handler in place, as a Ctrl-C at a terminal finds it.
  set -m
  STUB_LOG="$work/calls" bash "$work/tools/repo-lints.sh" >"$work/out" 2>&1 &
  runner=$!
  set +m
  for _ in {1..100}; do [[ -s $work/sleeper ]] && break; sleep 0.1; done
  kill -"$signal" "$runner"
  wait "$runner" || true
  sleep 0.2
  check "$signal to the runner stops the running lints" "gone" "$(alive)"
done
# A lint that ignores TERM, and so does what it starts, is killed.
printf '#!/usr/bin/env bash\n# repo-lint\ntrap "" TERM\nsleep 30 &\necho $! >"%s/sleeper"\nwait\n' "$work" >"$other"
rm -f "$work/sleeper"
set -m
STUB_LOG="$work/calls" bash "$work/tools/repo-lints.sh" >"$work/out" 2>&1 &
runner=$!
set +m
for _ in {1..100}; do [[ -s $work/sleeper ]] && break; sleep 0.1; done
kill -INT "$runner"
wait "$runner" || true
sleep 0.2
check "a lint that ignores TERM does not outlive a Ctrl-C" "gone" "$(alive)"
rm "$other"

check "conflict-marker failure blocks, gradle not reached" "1:1" "$(STUB_FAIL=conflict run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
check "conflict-marker failure message names the reason" "yes" "$(grep -q 'conflict markers failed' "$work/out" && echo yes || echo no)"
check "comment-length gate failure blocks, gradle not reached" "1:2" "$(STUB_FAIL=comment run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
check "comment-length gate failure message names the reason" "yes" "$(grep -q 'comment-length gate failed' "$work/out" && echo yes || echo no)"
run_hook "refs/heads/b $sha refs/heads/b $zero$nl" >/dev/null
check "one ref: the gate gets --fetch --head <sha> once" "1" "$(grep -c "comment_length_gate.py --fetch --head $sha\$" "$work/calls" || true)"
sha2=2222222222222222222222222222222222222222
check "reworded-lang gate failure blocks, gradle not reached" "1:3" "$(STUB_FAIL=lang run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
check "reworded-lang gate failure message names the reason" "yes" "$(grep -q 'reworded-lang gate failed' "$work/out" && echo yes || echo no)"
run_hook "refs/heads/b $sha refs/heads/b $zero$nl" >/dev/null
check "the reworded-lang gate reads the pushed sha" "1" "$(grep -c "lang_repeat_gate.py --head $sha\$" "$work/calls" || true)"
run_hook "refs/heads/a $sha refs/heads/a $zero${nl}refs/heads/b $sha2 refs/heads/b $zero$nl" >/dev/null
check "two refs: the gate runs once per pushed sha" "1:1" "$(grep -c "comment_length_gate.py --fetch --head $sha\$" "$work/calls" || true):$(grep -c "comment_length_gate.py --fetch --head $sha2\$" "$work/calls" || true)"
check "gradle failure blocks, tool unit tests not reached" "1:4" "$(STUB_FAIL=gradle run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
check "failure message names the failing Gradle task" "yes" "$(grep -q 'pre-push: Gradle task :spotlessJavaCheck failed' "$work/out" && echo yes || echo no)"
check "a compile failure names its task" "yes" "$(STUB_FAIL=compile run_hook "refs/heads/b $sha refs/heads/b $zero$nl" >/dev/null; grep -q 'pre-push: Gradle task :compileClientJava failed' "$work/out" && echo yes || echo no)"
check "the time budget is printed before Gradle runs" "yes" "$(awk '/budget about [0-9]+ s warm, up to [0-9]+ s on a cold/ {b=NR} /^> Task :compileJava/ {t=NR} END {print (b && t && b < t) ? "yes" : "no"}' "$work/out")"
check "one Gradle run covers the compiles, spotless, generateGametestModJson and the source-scanning gates" "gradlew --console=plain compileJava compileClientJava compileGametestJava compileHitchProbe spotlessCheck generateGametestModJson checkColourGate checkConstantParams checkEntityQueryGate checkEnumSwitchGate checkFixedPosGate checkInputLiteralGate checkKeepClearGate checkLang checkNullMarkedGate checkOrphanCommentGate checkRecordHolderGate" \
  "$(STUB_FAIL=none run_hook "refs/heads/b $sha refs/heads/b $zero$nl" >/dev/null; grep '^gradlew' "$work/calls")"
check "tool unit test failure blocks, shellcheck beside it still reported" "1:6" "$(STUB_FAIL=unittest run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
check "tool unit test failure message names the reason" "yes" "$(grep -q 'tool unit tests failed' "$work/out" && echo yes || echo no)"
STUB_SC_VERSION='' run_hook "refs/heads/b $sha refs/heads/b $zero$nl" >/dev/null
check "unreadable local version warns clearly" "yes" "$(grep -q 'could not read the local shellcheck version; CI pins 0.11.0' "$work/out" && echo yes || echo no)"
check "shellcheck failure blocks, gate checks not reached" "1:6" "$(STUB_FAIL=shellcheck run_hook "refs/heads/b $sha refs/heads/b $zero$nl")"
check "shellcheck failure message names the reason" "yes" "$(grep -q 'shellcheck failed' "$work/out" && echo yes || echo no)"
run_hook "refs/heads/b $sha refs/heads/b $zero$nl" >/dev/null
check "pinned local version prints no warning" "no" "$(grep -q 'CI pins' "$work/out" && echo yes || echo no)"
STUB_SC_VERSION=0.9.0 run_hook "refs/heads/b $sha refs/heads/b $zero$nl" >/dev/null
check "other local version warns with both versions" "yes" "$(grep -q 'local version is 0.9.0 but CI pins 0.11.0' "$work/out" && echo yes || echo no)"
check "last line without a newline still counts" "0:7" "$(run_hook "refs/heads/b $sha refs/heads/b $zero")"

# The gate checks get a JDK 25 (#1632): PATH's when it is one, else one from Gradle's jdks dir; with none the push fails loudly.
# run_hook_jdk <PATH prefix> <GRADLE_USER_HOME>: "<status>:<stub calls>" for a normal push, with a JDK 21 first on PATH.
stub_java "$work/bin21" 21.0.9
run_hook_jdk() {
  : >"$work/calls"
  rm -f "$work/calls.gate"
  local status=0
  (cd "$work" && printf 'refs/heads/b %s refs/heads/b %s\n' "$sha" "$zero" \
    | STUB_LOG="$work/calls" GRADLE_USER_HOME="$2" PATH="$1:$work/bin:$PATH" bash "$work/.githooks/pre-push" origin url) \
    >"$work/out" 2>&1 || status=$?
  echo "$status:$(wc -l <"$work/calls" | tr -d ' ')"
}
check "JDK 25 on PATH: the push passes" "0:7" "$(run_hook_jdk "$work/bin" "$work/nogradle")"
check "JDK 25 on PATH: the gate checks run it, JAVA_HOME untouched" "JAVA_HOME=${JAVA_HOME:-} java=$work/bin/java" "$(cat "$work/calls.gate")"
stub_java "$work/gh/jdks/eclipse_adoptium-25-amd64-linux.2/bin" 25.0.4.1
check "JDK 21 on PATH, 25 in Gradle's jdks dir: the push passes" "0:7" "$(run_hook_jdk "$work/bin21" "$work/gh")"
check "the gate checks get Gradle's JDK 25 first on PATH and in JAVA_HOME" \
  "JAVA_HOME=$work/gh/jdks/eclipse_adoptium-25-amd64-linux.2 java=$work/gh/jdks/eclipse_adoptium-25-amd64-linux.2/bin/java" "$(cat "$work/calls.gate" 2>/dev/null)"
check "the hook says which JDK the gate checks use" "yes" "$(grep -qF "java: $work/gh/jdks/eclipse_adoptium-25-amd64-linux.2" "$work/out" && echo yes || echo no)"
check "JDK 21 on PATH and none in Gradle's jdks dir: the push fails, the gate checks never run" "1:6:no" \
  "$(run_hook_jdk "$work/bin21" "$work/nogradle"):$([[ -e $work/calls.gate ]] && echo yes || echo no)"
check "the failure names the lookup and where it looked" "yes:yes" \
  "$(grep -q 'JDK 25 lookup for the gate checks failed' "$work/out" && echo yes || echo no):$(grep -qF "looked at: java on PATH, $work/nogradle/jdks/*/bin/java" "$work/out" && echo yes || echo no)"

# No uv on PATH stops the hook before any check, with tools/py's install hint. PATH holds only a bin dir with the tools the hook needs.
mkdir -p "$work/nouvbin"
for tool in bash git dirname cat; do ln -sf "$(command -v "$tool")" "$work/nouvbin/$tool"; done
: >"$work/calls"
status=0
(cd "$work" && printf '%s' "refs/heads/b $sha refs/heads/b $zero$nl" | STUB_LOG="$work/calls" PATH="$work/nouvbin" "$(command -v bash)" "$work/.githooks/pre-push" origin url) \
  >"$work/out" 2>&1 || status=$?
check "missing uv blocks the push" "1" "$status"
check "missing uv message says how to install it" "yes" "$(grep -q 'uv not found on PATH.*brew install uv' "$work/out" && echo yes || echo no)"
check "missing uv stops before any check" "0" "$(wc -l <"$work/calls" | tr -d ' ')"
status=0
(cd "$work" && printf '%s' "(delete) $zero refs/heads/b $sha$nl" | PATH="$work/nouvbin" "$(command -v bash)" "$work/.githooks/pre-push" origin url) \
  >/dev/null 2>&1 || status=$?
check "missing uv does not block a skipped push" "0" "$status"

# A push whose range touches nothing Gradle reads skips the compile, checkstyle and gate-check steps (3 stub calls: conflict markers,
# unit tests, shellcheck). Any other path, a new branch off a known origin/main with such a path, an unknown base or a second ref that
# does touch one runs all 5. The repo is real so the hook can diff the range.
g=$work/g
mkdir -p "$g/.githooks" "$g/tools/tests" "$g/tools/lib" "$g/docs" "$g/src" "$g/gradle" "$g/config/checkstyle"
cp "$repo/.githooks/pre-push" "$g/.githooks/pre-push"
cp "$repo/tools/py" "$repo/tools/shellcheck.sh" "$g/tools/"
cp "$repo/tools/lib/jdk25.sh" "$g/tools/lib/"
cp "$repo/.python-version" "$g/.python-version"
cp "$work/gradlew" "$g/gradlew"
add_lint "$g"
git init -q -b main "$g"
echo a >"$g/docs/a.md"
git -C "$g" add -A
git -C "$g" -c user.name=t -c user.email=t@example.com commit -q -m base
base=$(git -C "$g" rev-parse HEAD)
git -C "$g" update-ref refs/remotes/origin/main "$base"
commit_with() { # commit_with <path>...: one commit touching each path (new content), prints its sha
  local f
  for f in "$@"; do mkdir -p "$g/$(dirname "$f")"; echo "$RANDOM$RANDOM" >"$g/$f"; done
  git -C "$g" add -A
  git -C "$g" -c user.name=t -c user.email=t@example.com commit -q -m "touch $*"
  git -C "$g" rev-parse HEAD
}
run_range() { # run_range <local sha> <remote sha or $zero>: "<status>:<stub calls>" for a push from the repo $g
  : >"$work/calls"
  local status=0
  (cd "$g" && printf 'refs/heads/b %s refs/heads/b %s\n' "$1" "$2" | STUB_LOG="$work/calls" PATH="$work/bin:$PATH" bash "$g/.githooks/pre-push" origin url) \
    >"$work/out" 2>&1 || status=$?
  echo "$status:$(wc -l <"$work/calls" | tr -d ' ')"
}
rm -f "$work/calls.lints"
docs=$(commit_with docs/b.md README.md tools/x.py .claude/CLAUDE.md)
check "docs-only push skips the Gradle steps" "0:5" "$(run_range "$docs" "$base")"
check "docs-only push still runs the repo lints" "yes" "$(grep -q 'fixture-lint ran' "$work/calls.lints" && echo yes || echo no)"
check "docs-only push says it skipped them" "yes" "$(grep -q 'no Gradle input changed.*skipping' "$work/out" && echo yes || echo no)"
check "docs-only push never calls gradlew or the gate checks" "0" "$(grep -cE 'gradlew|gate_checks' "$work/calls" || true)"
check "docs-only new branch (origin/main is the base) skips them" "0:5" "$(run_range "$docs" "$zero")"
changed() { tr '\n' ' ' <"$work/calls.changed"; }
check "the tool tests are told every path of the pushed range" ".claude/CLAUDE.md README.md docs/b.md tools/x.py " "$(changed)"
run_range "$docs" "$sha" >/dev/null
check "a range that cannot be read tells the tool tests nothing, so all run" "" "$(changed)"
for path in src/A.java gradle/libs.versions.toml build.gradle.kts gradle/x.gradle.kts settings.gradle.kts tools/TestOnlyGate.java \
  tools/hitch/HitchProbe.java \
  tools/tests/room_carver_gate_check.py tools/tests/gate_batch.py tools/tests/gate_checks.py gradle.properties gradle.lockfile config/checkstyle/checkstyle.xml; do
  prev=$(git -C "$g" rev-parse HEAD)
  tip=$(commit_with docs/c.md "$path")
  check "a change to $path runs everything" "0:7" "$(run_range "$tip" "$prev")"
done
check "a range that includes a Gradle path anywhere in it runs everything" "0:7" "$(run_range "$tip" "$base")"
check "a new branch with a Gradle path runs everything" "0:7" "$(run_range "$tip" "$zero")"
check "an unknown remote sha runs everything" "0:7" "$(run_range "$docs" "$sha")"
# A source moved out of src/ shows under its new name only when git detects the rename: the hook must still see the old path.
prev=$(git -C "$g" rev-parse HEAD)
git -C "$g" mv src/A.java docs/moved-from-src.txt
git -C "$g" -c user.name=t -c user.email=t@example.com commit -q -m "move src/A.java out of src"
moved=$(git -C "$g" rev-parse HEAD)
check "a source moved out of src/ runs everything" "0:7" "$(run_range "$moved" "$prev")"
git -C "$g" update-ref -d refs/remotes/origin/main
check "a new branch with no origin/main runs everything" "0:7" "$(run_range "$docs" "$zero")"
git -C "$g" update-ref refs/remotes/origin/main "$base"
two_refs_status=0
: >"$work/calls"
(cd "$g" && printf 'refs/heads/a %s refs/heads/a %s\nrefs/heads/b %s refs/heads/b %s\n' "$docs" "$base" "$tip" "$docs" \
  | STUB_LOG="$work/calls" PATH="$work/bin:$PATH" bash "$g/.githooks/pre-push" origin url) >"$work/out" 2>&1 || two_refs_status=$?
check "one docs-only ref plus one Gradle ref runs everything" "0:9" "$two_refs_status:$(wc -l <"$work/calls" | tr -d ' ')"

# Git hands a hook GIT_DIR. A test that runs `git init` must hit its own temp dir, never the repo GIT_DIR names: here a sacrificial
# bare repo stands in for the real one, and the stub uv plays the test.
git init -q --bare "$work/sacrificial.git"
fingerprint() { (cd "$work/sacrificial.git" && find . -type f -exec cksum {} + | sort | cksum); }
before=$(fingerprint)
: >"$work/calls"
(cd "$work" && printf '%s' "refs/heads/b $sha refs/heads/b $zero$nl" | GIT_DIR="$work/sacrificial.git" STUB_GIT_INIT="$work/fixture" \
  STUB_LOG="$work/calls" PATH="$work/bin:$PATH" bash "$work/.githooks/pre-push" origin url) >"$work/out" 2>&1 || true
check "a test's git init under the hook's GIT_DIR leaves that repo untouched" "$before" "$(fingerprint)"
check "the test's git config landed in its own temp repo" "1" "$(git -C "$work/fixture" config --local --get deepcharter.leak || true)"
check "the sacrificial repo has no marker from the test" "none" "$(git --git-dir="$work/sacrificial.git" config --get deepcharter.leak || echo none)"

# Missing shellcheck: warn, skip it, and let the push through. The PATH holds only the tools the hook needs.
mkdir -p "$work/nosc"
for tool in bash env dirname sed awk cat sleep tee mktemp grep head rm; do ln -s "$(command -v "$tool")" "$work/nosc/$tool"; done
ln -sf /bin/rm "$work/nosc/rm" # the real rm: a sandbox may put a guard wrapper first on PATH
ln -s "$work/bin/uv" "$work/nosc/uv"
ln -s "$work/bin/java" "$work/nosc/java"
: >"$work/calls"
missing_status=0
(cd "$work" && printf '%s' "refs/heads/b $sha refs/heads/b $zero$nl" | STUB_LOG="$work/calls" PATH="$work/nosc" "$(command -v bash)" "$work/.githooks/pre-push" origin url) \
  >"$work/out" 2>&1 || missing_status=$?
check "missing shellcheck does not block the push" "0" "$missing_status"
check "missing shellcheck is skipped with a warning" "yes" "$(grep -q 'shellcheck not found, skipping' "$work/out" && echo yes || echo no)"

# A relative core.hooksPath runs the hook from each worktree's own root.
tr_repo=$work/tr
mkdir -p "$tr_repo/.githooks" "$tr_repo/tools"
cp "$repo/.githooks/pre-push" "$tr_repo/.githooks/pre-push"
cp "$repo/tools/py" "$tr_repo/tools/py"
cp "$repo/.python-version" "$tr_repo/.python-version"
add_lint "$tr_repo"
cat >"$tr_repo/gradlew" <<'S'
#!/usr/bin/env bash
echo "gradlew in $PWD" >>"$STUB_LOG"
S
chmod +x "$tr_repo/.githooks/pre-push" "$tr_repo/gradlew"
git init -q -b main "$tr_repo"
git init -q --bare "$work/remote.git"
git -C "$tr_repo" config core.hooksPath .githooks
git -C "$tr_repo" remote add origin "$work/remote.git"
git -C "$tr_repo" add -A
git -C "$tr_repo" -c user.name=t -c user.email=t@example.com commit -q -m init
git -C "$tr_repo" worktree add -q -b wt "$work/wt"
: >"$work/calls"
STUB_LOG="$work/calls" PATH="$work/bin:$PATH" git -C "$work/wt" push -q origin wt >"$work/out" 2>&1 || true
check "hook runs from a second worktree, in that worktree" "gradlew in $(cd "$work/wt" && pwd -P)" "$(sed -n 4p "$work/calls")"

# An absolute core.hooksPath shared by every worktree: the hook of the pushing worktree runs, and git's stdin reaches it.
cat >"$work/wt/.githooks/pre-push" <<'S'
#!/usr/bin/env bash
echo "wt hook, $(wc -l | tr -d ' ') ref line(s) on stdin" >>"$STUB_LOG"
S
git -C "$tr_repo" config core.hooksPath "$tr_repo/.githooks"
: >"$work/calls"
STUB_LOG="$work/calls" PATH="$work/bin:$PATH" git -C "$work/wt" push -q origin wt >"$work/out" 2>&1 || true
check "shared hooks path: the pushing worktree's own hook runs" "wt hook, 1 ref line(s) on stdin" "$(sed -n 1p "$work/calls")"
check "shared hooks path: the main copy does not also run" "1" "$(wc -l <"$work/calls" | tr -d ' ')"

# The Gradle steps take the shared lock (DEEPCHARTER_GRADLE_LOCK, else <git common dir>/gradle-slot.lock) and wait while another holder
# has it. Without flock on PATH (the Mac) they run unlocked.
refs="refs/heads/b $sha refs/heads/b $zero$nl"
if command -v flock >/dev/null; then
  lock=$work/held.lock
  # hook_with <env assignment>...: run the copied hook in $work with the given env; output in $work/out.
  hook_with() { (cd "$work" && printf '%s' "$refs" | env "$@" STUB_LOG="$work/calls" PATH="$work/bin:$PATH" bash "$work/.githooks/pre-push" origin url) >"$work/out" 2>&1; }
  flock "$lock" sleep 30 &
  holder=$!
  trap 'kill "$holder" 2>/dev/null || true; rm -rf "$work"' EXIT
  sleep 0.5
  : >"$work/calls"
  hook_with DEEPCHARTER_GRADLE_LOCK="$lock" &
  hook=$!
  sleep 2
  check "a held lock keeps the hook from running gradle" "0" "$(grep -c gradlew "$work/calls" || true)"
  check "the hook waits and says so while the lock is held" "yes" "$(kill -0 "$hook" 2>/dev/null && grep -q 'waits if another Gradle' "$work/out" && echo yes || echo no)"
  kill "$holder"
  status=0
  wait "$hook" || status=$?
  check "the hook runs gradle once the lock is released" "0:1" "$status:$(grep -c gradlew "$work/calls" || true)"
  check "DEEPCHARTER_GRADLE_LOCK names the lock file" "yes" "$([[ -f $lock ]] && echo yes || echo no)"
  # A lock that stays held past DEEPCHARTER_GRADLE_LOCK_WAIT fails the hook with a message naming the lock and --no-verify.
  flock "$lock" sleep 30 &
  holder=$!
  sleep 0.5
  : >"$work/calls"
  status=0
  hook_with DEEPCHARTER_GRADLE_LOCK="$lock" DEEPCHARTER_GRADLE_LOCK_WAIT=1 || status=$?
  kill "$holder" 2>/dev/null || true
  check "a lock held past the wait limit blocks the push" "1:0" "$status:$(grep -c gradlew "$work/calls" || true)"
  check "the timeout message names the lock and --no-verify" "yes" "$(grep -q "timed out.*$lock.*--no-verify" "$work/out" && echo yes || echo no)"
  check "the timeout is not reported as a compile failure" "no" "$(grep -q 'Gradle task .* failed' "$work/out" && echo yes || echo no)"
  # A lock file flock cannot open is named as such.
  status=0
  hook_with DEEPCHARTER_GRADLE_LOCK="$work/no/such/dir.lock" || status=$?
  check "an unopenable lock file blocks with its own message" "1:yes" "$status:$(grep -q 'cannot open the Gradle lock file' "$work/out" && echo yes || echo no)"
  # A push made inside `flock <the lock>` would wait for itself: the hook fails at once and says so.
  : >"$work/calls"
  status=0
  (cd "$work" && printf '%s' "$refs" | DEEPCHARTER_GRADLE_LOCK="$lock" STUB_LOG="$work/calls" PATH="$work/bin:$PATH" flock -o "$lock" bash "$work/.githooks/pre-push" origin url) \
    >"$work/out" 2>&1 || status=$?
  check "a push inside the Gradle lock fails at once" "1:0" "$status:$(grep -c gradlew "$work/calls" || true)"
  check "the self-lock message says what to do" "yes" "$(grep -q 'already holds the Gradle lock.*outside the flock' "$work/out" && echo yes || echo no)"
  # The default lock is shared by every worktree of the clone: it lives in the git common dir.
  : >"$work/calls"
  (cd "$g" && printf 'refs/heads/b %s refs/heads/b %s\n' "$tip" "$zero" | STUB_LOG="$work/calls" PATH="$work/bin:$PATH" bash "$g/.githooks/pre-push" origin url) \
    >"$work/out" 2>&1 || true
  check "the default lock file is in the git common dir" "yes" "$([[ -f $g/.git/gradle-slot.lock ]] && echo yes || echo no)"
else
  echo "skip the lock cases (no flock on PATH)"
fi
# No flock on PATH: gradle runs, unlocked. A real holder of the lock would block a locking hook, so the run finishing proves it.
mkdir -p "$work/noflock"
for tool in bash env dirname sed awk git cat sleep tee mktemp grep head rm; do ln -sf "$(command -v "$tool")" "$work/noflock/$tool"; done
ln -sf /bin/rm "$work/noflock/rm"
ln -sf "$work/bin/uv" "$work/noflock/uv"
ln -sf "$work/bin/java" "$work/noflock/java"
: >"$work/calls"
status=0
(cd "$work" && printf '%s' "$refs" | DEEPCHARTER_GRADLE_LOCK="$work/none.lock" STUB_LOG="$work/calls" PATH="$work/noflock" "$(command -v bash)" "$work/.githooks/pre-push" origin url) \
  >"$work/out" 2>&1 || status=$?
check "without flock the hook still runs gradle" "0:1" "$status:$(grep -c gradlew "$work/calls" || true)"
check "without flock no lock file is made" "no" "$([[ -e $work/none.lock ]] && echo yes || echo no)"

exit "$((failures > 0))"
