#!/usr/bin/env bash
# Tests the test weights a landing of tools/merge-batch.sh writes and what its summary says of them (#2780), with the real
# tools/landing_weights.py over small job logs. What the tool reads and computes is in test_landing_weights.py.
# Usage: tools/tests/merge-batch-weights.test.sh
# repo-lint: not-run its merge tool cases take about 15 s
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"
# shellcheck source=lib/merge-batch-harness.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/merge-batch-harness.sh"

client_file=gradle/client-test-weights.txt
server_file=gradle/server-test-weights.txt
old_client=$'# a header\nAlphaClientTest 30\nGammaClientTest 40\n'
old_server=$'# a header\nAlphaTest 10\n'

# weighed N <client class>: PR N, which brings the weights tools, a suite of three client classes (Alpha, Gamma and the named
# one) and one server class, and the weights files above.
weighed() {
  local n=$1 name d=$work/dev
  mkpr "$n"
  mkdir -p "$d/tools" "$d/gradle" "$d/.github/workflows" "$d/src/gametest/java/test"
  cp "$tools"/{landing_weights,client_weights,server_weights,ci_shards}.py "$d/tools/"
  printf '%s' "$old_client" >"$d/$client_file"
  printf '%s' "$old_server" >"$d/$server_file"
  printf 'client-shard-seconds 107\nserver-shard-seconds 104\nspare-shards 3\n' >"$d/gradle/ci-budget.txt"
  printf 'env:\n  CLIENT_SHARDS: 2\n' >"$d/.github/workflows/client-tests.yml"
  printf 'env:\n  BUILD_SHARDS: 1\n' >"$d/.github/workflows/ci.yml"
  for name in AlphaClientTest GammaClientTest "$2"; do
    echo "class $name implements FabricClientGameTest {}" >"$d/src/gametest/java/test/$name.java"
  done
  printf 'class AlphaTest {\n    @GameTest\n    public void first(GameTestHelper h) {}\n}\n' >"$d/src/gametest/java/test/AlphaTest.java"
  # The tests that say whether a mark may go: here they always pass.
  mkdir -p "$d/tools/tests"
  for name in test_ci_budget test_ci_affected; do
    printf 'import unittest\n\n\nclass T(unittest.TestCase):\n    def test_it(self):\n        pass\n' >"$d/tools/tests/$name.py"
  done
  git -C "$d" add -A
  git -C "$d" commit -q -m "weights $n"
  git -C "$d" push -q -f origin "$n-slug:refs/heads/$n-slug" "$n-slug:refs/pull/$n/head" 2>/dev/null
  git -C "$d" rev-parse HEAD >"$ST/sha.$n"
}

at() { printf '2026-12-29T08:%02d:%02d.0000000Z %s\n' $(($1 / 60)) $(($1 % 60)) "$2"; }
# client_log <job> <class> <seconds>...: a passed client shard that ran those classes.
client_log() {
  local id=$1 now=0
  shift
  while (($# > 0)); do
    at "$now" "CLIENT-GAMETEST START $1" >>"$ST/log.$id"
    now=$((now + $2))
    shift 2
  done
  at "$now" "BUILD SUCCESSFUL in 1m" >>"$ST/log.$id"
}
# server_log <job> <seconds>: the passed build shard, which ran AlphaTest beside vanilla's test.
server_log() {
  {
    at 0 "  SHARD: 1/1"
    at 0 "(Minecraft) Running test environment 'minecraft:default' batch 0 (2 tests)..."
    at 0 "(Minecraft) [+_]"
    at "$2" "(Minecraft) ========= 2 GAME TESTS COMPLETE IN $2.00 s ======================"
  } >"$ST/log.$1"
}
# passed <job>:<name>...: the batch head's check runs, all passed.
passed() {
  local run runs=()
  for run in "$@"; do runs+=("{\"id\": ${run%%:*}, \"name\": \"${run#*:}\", \"conclusion\": \"success\"}"); done
  (IFS=,; printf '{"total_count": %s, "check_runs": [%s]}' "$#" "${runs[*]}") >"$ST/weightruns"
}
all_passed() { passed "11:client-gametest-shard 1" "12:client-gametest-shard 2" "13:build-shard 1"; }
on_main() { git --git-dir="$ORIGIN" show "refs/heads/main:$1" && echo .; }
holds() { # <name> <file> <text>
  if [[ $(on_main "$2") == "$3." ]]; then pass "$1"; else fail "$1 (main has: $(on_main "$2"))"; fi
}
head_files() { git --git-dir="$ORIGIN" show --format= --name-only refs/heads/main | tr '\n' ' '; }
silent() { if [[ $out == *"$2"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi; }

# --- a class without a line gets one in the landing commit, scaled by the classes it shares with the file ---
reset
weighed 1 BetaClientTest; mkpr 2
# Alpha and Gamma took twice their 70 s, so Beta's 90 count as 45.
client_log 11 AlphaClientTest 60 BetaClientTest 90
client_log 12 GammaClientTest 80
server_log 13 10
all_passed
run_b 1 2
exited "missing line: the batch lands" 0
holds "missing line: written in its place, the others and the header as they were" "$client_file" \
  $'# a header\nAlphaClientTest 30\nBetaClientTest 45 # measured in batches #100\nGammaClientTest 40\n'
holds "missing line: a suite with none missing keeps its file" "$server_file" "$old_server"
if [[ $(head_files) == "docs/ROADMAP.md $client_file " ]]; then pass "missing line: one landing commit, of the roadmap and the file"; else fail "missing line: the landing commit holds $(head_files)"; fi
if [[ $(git --git-dir="$ORIGIN" log -1 --format=%s refs/heads/main) == "Regenerate roadmap after batch #100" ]]; then pass "missing line: the commit keeps the subject other tools look for"; else fail "missing line: subject"; fi
printed "missing line: the summary says it" "  test weights: added to $client_file: BetaClientTest 45"
silent "missing line: no warning" "test weights (warning)"
count "missing line: each log is fetched once, for the lines and the comparison" "/logs" 3

# --- the roadmap failing does not take the weights with it ---
reset
weighed 1 BetaClientTest
client_log 11 AlphaClientTest 30 BetaClientTest 45
client_log 12 GammaClientTest 40
server_log 13 10
all_passed
: >"$ST/roadmap_fail"
run_b --solo "a test batch of one" 1
exited "batch of one, no roadmap: it lands" 0
if [[ $(git --git-dir="$ORIGIN" log -1 --format=%s refs/heads/main) == "Add test weights after batch #100" && $(head_files) == "$client_file " ]]; then
  pass "batch of one, no roadmap: the weights are the landing commit"
else
  fail "batch of one, no roadmap: $(git --git-dir="$ORIGIN" log -1 --format=%s refs/heads/main): $(head_files)"
fi

# --- every class has a line: nothing is fetched before the push, and the comparison after it names a line far below ---
reset
weighed 1 AlphaClientTest
client_log 11 AlphaClientTest 80
client_log 12 GammaClientTest 40
server_log 13 10
all_passed
run_b --solo "a test batch of one" 1
exited "far below: the batch lands" 0
holds "far below: the line stays" "$client_file" "$old_client"
push_at=$(grep -nF ":refs/heads/main" "$LOG" | head -n 1 | cut -d: -f1)
log_at=$(grep -nF "/logs" "$LOG" | head -n 1 | cut -d: -f1)
if [[ -n $push_at && -n $log_at && $push_at -lt $log_at ]]; then pass "far below: no log is read before the push"; else fail "far below: push at $push_at, first log at $log_at"; fi
silent "far below: a line within the threshold is not named" "far below batch"
reset
weighed 1 AlphaClientTest
client_log 11 AlphaClientTest 200
client_log 12 GammaClientTest 40
server_log 13 10
all_passed
run_b --solo "a test batch of one" 1
# 240 s for the 70 of the file: Alpha's 200 count as 58, Gamma's 40 as 12.
printed "far below: the summary names the class with both numbers" "$client_file is far below batch #100: AlphaClientTest counts 30 s and took 58."
printed "far below: and the command that measures anew" "tools/py tools/client_weights.py --run"
silent "far below: the class beside it is not named" "GammaClientTest"

# --- a line an earlier landing measured is measured again, and with three batches it loses its mark ---
reset
weighed 1 BetaClientTest
sed -i.bak 's/^GammaClientTest 40$/BetaClientTest 60 # measured in batches #90 #95\n&/' "$work/dev/$client_file" && rm "$work/dev/$client_file.bak"
git -C "$work/dev" commit -q -am "a marked line"
git -C "$work/dev" push -q -f origin "1-slug:refs/heads/1-slug" "1-slug:refs/pull/1/head" 2>/dev/null
git -C "$work/dev" rev-parse HEAD >"$ST/sha.1"
client_log 11 AlphaClientTest 30 BetaClientTest 90
client_log 12 GammaClientTest 40
server_log 13 10
all_passed
run_b --solo "a test batch of one" 1
exited "marked line: the batch lands" 0
holds "marked line: the mean of its three runs, without the mark" "$client_file" $'# a header\nAlphaClientTest 30\nBetaClientTest 70\nGammaClientTest 40\n'
printed "marked line: the summary says it" "test weights: measured again in $client_file: BetaClientTest 70"

# --- logs that cannot be read are one warning, and the batch lands without the lines ---
reset
weighed 1 BetaClientTest
client_log 11 AlphaClientTest 30 BetaClientTest 45
server_log 13 10
all_passed
run_b --solo "a test batch of one" 1
exited "unreadable log: the batch lands" 0
holds "unreadable log: no line is written" "$client_file" "$old_client"
warned=$(grep -c "test weights (warning)" <<<"$out" || true)
if [[ $warned -eq 1 ]]; then pass "unreadable log: one warning"; else fail "unreadable log: $warned warnings (out: $out)"; fi
printed "unreadable log: it names the log and why" "batch #100 was not measured for $client_file: actions/jobs/12/logs: gh: Not Found (HTTP 404)"

# --- no client run in the batch ---
reset
weighed 1 BetaClientTest
server_log 13 10
passed "13:build-shard 1"
run_b --solo "a test batch of one" 1
exited "no client run: the batch lands" 0
holds "no client run: no line is written" "$client_file" "$old_client"
printed "no client run: the summary says so" "2 of the 2 client-gametest-shard jobs did not pass or did not run"

# --- two batches land in one run: the second is built on the main the first left, so its new weights cost no rebuild ---
reset
weighed 1 BetaClientTest; mkpr 2
client_log 11 AlphaClientTest 30 BetaClientTest 90
client_log 12 GammaClientTest 40
server_log 13 10
all_passed
printf '1\nREFUSED: PR #100 has a check that is not passing: build (newest non-skipped run: failure)\n' >"$ST/ci.1"
run_b 1 2
exited "two batches: both land" 0
printed "two batches: the red one is split" "merged:  #1 #2"
count "two batches: the red batch and one for each half, no rebuild" "gh api -X POST repos/pkeppeler/deepcharter/pulls " 3
count "two batches: one CI verdict each" "merge-pr --ci" 3
silent "two batches: nothing is stale" "rebuilding on the new main"
holds "two batches: the second measures the first's line again" "$client_file" \
  $'# a header\nAlphaClientTest 30\nBetaClientTest 90 # measured in batches #101 #102\nGammaClientTest 40\n'

# --- a tool that breaks takes nothing with it ---
reset
weighed 1 BetaClientTest
echo 'open("gradle/client-test-weights.txt", "w").close(); raise SystemExit("broken")' >"$work/dev/tools/landing_weights.py"
git -C "$work/dev" commit -q -am "a broken tool"
git -C "$work/dev" push -q -f origin "1-slug:refs/heads/1-slug" "1-slug:refs/pull/1/head" 2>/dev/null
git -C "$work/dev" rev-parse HEAD >"$ST/sha.1"
run_b --solo "a test batch of one" 1
exited "broken tool: the batch lands" 0
holds "broken tool: what it wrote is undone" "$client_file" "$old_client"
printed "broken tool: the summary says so" "test weights (warning): tools/landing_weights.py add failed on batch #100"

echo "$cases cases, $failures failures"
[[ $failures -eq 0 ]]
