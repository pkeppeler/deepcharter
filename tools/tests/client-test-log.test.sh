#!/usr/bin/env bash
# Lint: every FabricClientGameTest must call ClientTestLog.start(this) so CI names the running
# test. evidence/*Scenario.java is exempt: EvidenceScenario already logs. So is an abstract class (a *Cases base):
# it has no entry of its own, and each concrete class makes the call.
# Usage: tools/tests/client-test-log.test.sh
# repo-lint
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)

# The files under $1 that are client tests and lack the call, one a line.
missing_in() {
  local f
  while IFS= read -r f; do
    case $f in */evidence/*Scenario.java) continue ;; esac
    # The top-level declaration, at column 0: a comment or a nested class does not exempt a file.
    grep -qE '^(public )?abstract class ' "$f" && continue
    grep -q 'ClientTestLog\.start(this)' "$f" || printf '%s\n' "${f#"$1"/}"
  done < <(grep -rl 'implements FabricClientGameTest' "$1")
}

fixtures=$(mktemp -d)
trap 'rm -rf "$fixtures"' EXIT
printf 'abstract class BaseCases implements FabricClientGameTest {}\n' >"$fixtures/BaseCases.java"
printf 'public class LogsClientTest implements FabricClientGameTest { ClientTestLog.start(this); }\n' >"$fixtures/LogsClientTest.java"
printf '// abstract class in a comment\npublic class SilentClientTest implements FabricClientGameTest {}\n' >"$fixtures/SilentClientTest.java"
found=$(missing_in "$fixtures")
if [[ $found != SilentClientTest.java ]]; then
  echo "FAIL: the self-check should name only SilentClientTest.java, it named: $found"
  exit 1
fi
echo "ok   the lint fails a silent class and skips an abstract one"

missing=$(missing_in "$root/src/gametest/java")
if [[ -n $missing ]]; then
  echo "FAIL: missing ClientTestLog.start(this) in src/gametest/java:"
  printf '%s\n' "$missing"
  exit 1
fi
echo "ok   every FabricClientGameTest calls ClientTestLog.start(this)"
