#!/usr/bin/env bash
# Lint: the client action warns with the words tools/merge-batch.sh looks for, so a shard near its deadline is listed in the
# batch summary (#2403). merge-batch.test.sh tests what the tool does with them.
# Usage: tools/tests/near-deadline-words.test.sh
# repo-lint
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
words="Client GameTests passed 80%"
if grep -qF "::warning::$words" "$root/.github/actions/client-gametest/action.yml"; then
  echo "ok   the client action warns with the words tools/merge-batch.sh looks for"
else
  echo "FAIL .github/actions/client-gametest/action.yml no longer warns '::warning::$words': update note_near_deadline in tools/merge-batch.sh"
  exit 1
fi
