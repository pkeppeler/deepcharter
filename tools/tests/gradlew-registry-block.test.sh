#!/usr/bin/env bash
# Lint: gradlew carries the #1120 block that gives each checkout its own daemon registry, exactly as
# tools/gradlew-registry-block.sh writes it. gradle-worktree-isolation.test.sh tests what the block does, with real daemons.
# Usage: tools/tests/gradlew-registry-block.test.sh
# repo-lint
set -uo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

failures=0
check() { # check <description> <condition-result: 0 = ok>
  if [[ $2 -eq 0 ]]; then echo "ok   $1"; else echo "FAIL $1"; failures=$((failures + 1)); fi
}

grep -qF -- 'org.gradle.daemon.registry.base' "$root/gradlew"; check "gradlew has the #1120 block" $?
# The restore tool's copy of the block must be the one gradlew carries: strip it and restore it, byte for byte.
# Drops the block and the blank line above it, which is what Gradle's template has there.
awk '/^$/ { if (held) print ""; held = 1; next }
  /^# Deep Charter \(#1120\)/ { skip = 1; held = 0 }
  skip { if (/^esac$/) skip = 0; next }
  { if (held) print ""; held = 0; print }' "$root/gradlew" >"$work/gradlew"
bash "$root/tools/gradlew-registry-block.sh" "$work/gradlew" >/dev/null 2>&1
cmp -s "$work/gradlew" "$root/gradlew"; check "tools/gradlew-registry-block.sh restores gradlew's block exactly" $?
if [[ $failures -ne 0 ]]; then
  echo "$failures check(s) failed: run tools/gradlew-registry-block.sh to put the #1120 block back in gradlew (a 'gradle wrapper' run,"
  echo "Renovate's wrapper update included, regenerates gradlew and drops it)"
  exit 1
fi
