#!/usr/bin/env bash
# Usage: tools/ci-tool-tests.sh <python|shell> <i>/<n>   (run by the tool-tests parts in .github/workflows/ci.yml)
#
# Runs part i of n of the tool tests (tools/ci_tool_parts.py picks the files by weight): the Python unit tests of the part in
# one unittest run, or each shell test of the part, stopping at the first that fails. Each file's seconds go to the log, for
# tools/tool_test_weights.py, which warns at the end when they are far over the part's weights (#2686).
# Locally the whole set is `tools/py -m unittest
# discover -s tools/tests -p 'test_*.py'` and `for t in tools/tests/*.test.sh; do bash "$t"; done`.
set -euo pipefail

if [[ $# -ne 2 ]]; then
  echo "usage: tools/ci-tool-tests.sh <python|shell> <i>/<n>" >&2
  exit 2
fi
kind=$1
slice=$2
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$root"

mapfile -t files < <(tools/py tools/ci_tool_parts.py "$kind" "$slice")
echo "$kind tool tests, part $slice: ${#files[@]} files"

log=$(mktemp)
trap 'rm -f "$log"' EXIT

case $kind in
  python)
    modules=()
    for f in "${files[@]}"; do
      f=${f##*/}
      modules+=("${f%.py}")
    done
    tools/py tools/tool_test_weights.py run "${modules[@]}" | tee "$log"
    ;;
  shell)
    for t in "${files[@]}"; do
      echo "::group::$t"
      start=${EPOCHREALTIME/[.,]/}
      bash "$t" || { echo "::error::$t failed"; exit 1; }
      tenths=$(((${EPOCHREALTIME/[.,]/} - start) / 100000))
      echo "::endgroup::"
      echo "tool-test-seconds: ${t##*/} $((tenths / 10)).$((tenths % 10))" | tee -a "$log"
    done
    ;;
  *)
    echo "usage: tools/ci-tool-tests.sh <python|shell> <i>/<n>" >&2
    exit 2
    ;;
esac

# Advisory: a warning, or a fault in making one, never fails a part whose tests passed.
tools/py tools/tool_test_weights.py stale "$kind $slice" "$log" "${files[@]}" || echo "could not compare the seconds with the weights" >&2
