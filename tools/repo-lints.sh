#!/usr/bin/env bash
# Runs the repo lints: the shell tests that judge the repo's own files, so a change to a source, doc or workflow can turn them
# red (#2447). .githooks/pre-push calls this; CI runs every shell test anyway. A test says what it is in its header comment:
#   # repo-lint                      run it
#   # repo-lint: needs <command>...  run it, or skip it with a warning when a command is missing
#   # repo-lint: not-run <reason>    it reads repo files, but the hook does not run it
# tools/tests/test_repo_lints.py fails a shell test that reads the repo's own files and says none of these.
# Usage: tools/repo-lints.sh          run them in parallel; prints each failure with that test's output
#        tools/repo-lints.sh --list   print "<test file><TAB><text after 'repo-lint:'>" for each marked test
# bash 3.2 (macOS): no mapfile, no wait -n, and no expansion of an empty array.
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$root"

# The marker of $1, read from its header comment block only (a fixture further down is not one). Fails when it has none.
marker_of() {
  awk 'NR > 1 && !/^#/ { exit }
    /^# repo-lint(:|$)/ { sub(/^# repo-lint:? */, ""); print; found = 1; exit }
    END { exit !found }' "$1"
}

list=0
case ${1:-} in
  '') ;;
  --list) list=1 ;;
  *) echo "usage: tools/repo-lints.sh [--list]" >&2; exit 2 ;;
esac

logs=$(mktemp -d)
trap 'rm -rf "$logs"' EXIT
names=()
pids=()
failed=0
for t in tools/tests/*.test.sh; do
  how=$(marker_of "$t") || continue
  if [[ $list -eq 1 ]]; then
    printf '%s\t%s\n' "$t" "$how"
    continue
  fi
  case $how in
    '') ;;
    'needs '*)
      missing=
      for command in ${how#needs }; do
        command -v "$command" >/dev/null 2>&1 || missing="$missing $command"
      done
      if [[ -n $missing ]]; then
        echo "repo lint $t needs$missing, not found: skipping it (CI runs it)" >&2
        continue
      fi
      ;;
    'not-run '*) continue ;;
    *)
      echo "FAIL repo lint $t: unreadable marker '# repo-lint: $how' (tools/repo-lints.sh lists the forms)"
      failed=1
      continue
      ;;
  esac
  bash "$t" >"$logs/${t##*/}" 2>&1 &
  pids+=("$!")
  names+=("$t")
done
[[ $list -eq 0 ]] || exit 0

# Nothing to run is a broken marker or a moved directory, never a pass.
if [[ ${#names[@]} -eq 0 ]]; then
  echo "FAIL repo lints: no test under tools/tests/ was run; nothing was checked"
  exit 1
fi
for i in "${!names[@]}"; do
  if ! wait "${pids[$i]}"; then
    echo "FAIL repo lint ${names[$i]}:"
    cat "$logs/${names[$i]##*/}"
    failed=1
  fi
done
exit "$failed"
