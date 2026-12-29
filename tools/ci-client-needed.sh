#!/usr/bin/env bash
# Decides whether CI runs the client GameTest suite for a PR (client-tests.yml). Reads the PR's changed
# paths on stdin, one per line; prints `true` when the suite runs, `false` when it is skipped.
# It runs when the PR changes src/main (resources included), src/client, src/gametest or src/lang, or when
# the `gameplay` label is set, the manual override. It also runs when the PR changes what runs the suite: the
# workflow, the action (and the loom-assets and compile output actions, the gradle/actions fetch and the GL fetch it uses), the shard weights or the scan in gametest.gradle.kts
# (#1325), or the run-log gate and its allow list (#1561). Docs and tools skip it.
# Why: a missed label let a src/main change break the suite on main (#885).
# Usage: git diff --name-only BASE HEAD | tools/ci-client-needed.sh <gameplay-label-present: 1|0>
set -euo pipefail

if [[ ${1-} != 0 && ${1-} != 1 ]]; then
  echo "usage: ci-client-needed.sh <gameplay-label-present: 1|0>" >&2
  exit 2
fi

if [[ $1 == 1 ]]; then
  cat >/dev/null # drain stdin, so a producer under pipefail does not die of SIGPIPE
  echo true
  exit 0
fi

needed=false
while IFS= read -r path; do
  [[ $path =~ ^src/(main|client|gametest|lang)/ ]] && needed=true
  [[ $path =~ ^(\.github/workflows/client-tests\.yml|gradle/client-test-weights\.txt|gradle/gametest\.gradle\.kts|gradle/log-gate\.gradle\.kts|gradle/log-gate-allow\.txt)$ || $path == .github/actions/client-gametest/* || $path == .github/actions/loom-assets/* || $path == .github/actions/download-compiled/* || $path == .github/actions/upload-compiled/* || $path == tools/ci-gradle-actions.sh || $path == tools/ci-gl-fetch.sh || $path == tools/ci-gl-sources.sh ]] && needed=true
done
echo "$needed"
