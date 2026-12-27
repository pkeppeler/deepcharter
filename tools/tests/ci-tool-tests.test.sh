#!/usr/bin/env bash
# tools/ci-tool-tests.sh warns when a part's tests take far longer than its weights say, and never fails for it (#2686).
# Runs the real script in a copy of the tree that holds three small tests of its own.
# Usage: tools/tests/ci-tool-tests.test.sh
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/tools/tests"
cp "$root/.python-version" "$tmp/"
cp "$root/tools/"{py,ci-tool-tests.sh,ci_tool_parts.py,tool_test_weights.py} "$tmp/tools/"
printf 'sleep 2\n' >"$tmp/tools/tests/slow.test.sh"
printf 'echo "tool-test-seconds: slow.test.sh.fixture 900.0"\n' >"$tmp/tools/tests/quick.test.sh"
printf 'import time\nimport unittest\n\n\nclass T(unittest.TestCase):\n    def test_it(self):\n        time.sleep(2)\n' >"$tmp/tools/tests/test_slow.py"

cases=0
failures=0
check() { # <what> <exit code wanted> <pattern wanted, or !pattern> ; reads $out and $rc
  cases=$((cases + 1))
  local ok=1
  [[ $rc -eq $2 ]] || ok=0
  if [[ $3 == !* ]]; then ! grep -qE -- "${3#!}" <<<"$out" || ok=0; else grep -qE -- "$3" <<<"$out" || ok=0; fi
  if ((ok)); then echo "ok   $1"; else echo "FAIL $1 (exit $rc): $out"; failures=$((failures + 1)); fi
}
weights() { printf '%s\n' "$@" >"$tmp/tools/tests/ci-tool-test-weights.txt"; }
part() { rc=0; out=$("$tmp/tools/ci-tool-tests.sh" "$1" 1/1 2>&1) || rc=$?; }

weights "slow.test.sh 1" "quick.test.sh 1" "test_slow.py 1"
sed -i.bak 's/^STALE_FACTOR = .*/STALE_FACTOR = 0.9/' "$tmp/tools/tool_test_weights.py" # 2 s of tests against a load of 2
part shell
check "a shell part past its weights warns and passes" 0 \
  '^::warning::Tool tests ran past their weights: part shell 1/1 took [0-9]+ s, its weights say 2\. Most over: slow\.test\.sh [0-9]+ s \(weight 1\)\. '
mv "$tmp/tools/tool_test_weights.py.bak" "$tmp/tools/tool_test_weights.py"
weights "slow.test.sh 30" "quick.test.sh 30" "test_slow.py 1"
part shell
check "one within its weights does not" 0 '!::warning::'
part python
check "a Python part past its weights warns and passes" 0 '^::warning::Tool tests ran past their weights: part python 1/1 took [0-9]+ s, its weights say 1\. Most over: test_slow\.py [0-9]+ s'
weights "test_slow.py 60"
part python
check "one far under its weights does not" 0 '!::warning::'

# A fault in the comparison itself fails nothing.
cp "$tmp/tools/tool_test_weights.py" "$tmp/kept.py"
sed 's/^import argparse$/import argparse\nimport sys as _s\nif "stale" in _s.argv:\n    _s.exit("broken")/' "$tmp/kept.py" >"$tmp/tools/tool_test_weights.py"
part python
check "a comparison that breaks fails nothing" 0 'could not compare the seconds'
cp "$tmp/kept.py" "$tmp/tools/tool_test_weights.py"

# The log is read through a pipe: a failing test still fails its part.
printf 'exit 1\n' >"$tmp/tools/tests/quick.test.sh"
part shell
check "a failing shell test still fails the part" 1 '::error::tools/tests/quick\.test\.sh failed'
sed -i.bak 's/time.sleep(2)/self.fail()/' "$tmp/tools/tests/test_slow.py"
part python
check "a failing Python test still fails the part" 1 'FAILED \(failures=1\)'

echo "$cases cases, $failures failures"
((failures == 0))
