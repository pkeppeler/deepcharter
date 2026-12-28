#!/usr/bin/env bash
# Lint: CI warns with the words tools/merge-batch.sh looks for, so a client shard near its deadline (#2403) and a tool-test
# part past its weights (#2686) are listed in the batch summary. merge-batch.test.sh tests what the tool does with them.
# Usage: tools/tests/near-deadline-words.test.sh
# repo-lint
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
failures=0
# same_words <words> <text the source holds> <source>
same_words() {
  if grep -qF -- "$2" "$root/$3" && grep -qF "words=\"$1\"" "$root/tools/merge-batch.sh"; then
    echo "ok   $3 warns with the words tools/merge-batch.sh looks for"
  else
    echo "FAIL $3 and note_ci_warnings in tools/merge-batch.sh do not both say '$1'"
    failures=$((failures + 1))
  fi
}
same_words "Client GameTests passed 80%" "::warning::Client GameTests passed 80%" .github/actions/client-gametest/action.yml
same_words "Tool tests ran past their weights" 'STALE_WORDS = "Tool tests ran past their weights"' tools/tool_test_weights.py
((failures == 0))
