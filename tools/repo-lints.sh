#!/usr/bin/env bash
# Runs the repo lints: the shell tests that judge the repo's own files, so a change to a source, doc or workflow can turn them
# red (#2447). .githooks/pre-push calls this; CI runs every shell test anyway. A test says what it is in its header comment:
#   # repo-lint                      run it
#   # repo-lint: needs <command>...  run it, or skip it with a warning when a command is missing
#   # repo-lint: not-run <reason>    it reads repo files, but the hook does not run it
# tools/tests/test_repo_lints.py fails a shell test that reads the repo's own files and says none of these.
# Usage: tools/repo-lints.sh          run them in parallel; names each as it is waited on, prints each failure with its output.
#                                     A test still running after 120 s (DEEPCHARTER_REPO_LINT_SECONDS) is stopped and fails.
#        tools/repo-lints.sh --list   print "<test file><TAB><text after 'repo-lint:'>" for each marked test
# bash 3.2 (macOS): no mapfile, no wait -n, and no expansion of an empty array.
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$root"

# The marker of $1, read from its header comment block only (a fixture further down is not one). Exits 1 when it has none and
# 2 when it has more than one.
marker_of() {
  awk 'NR > 1 && !/^#/ { exit }
    /^# repo-lint(:|$)/ { sub(/^# repo-lint:? */, ""); marker = $0; found++ }
    END { if (found != 1) exit (found ? 2 : 1); print marker }' "$1"
}

list=0
case ${1:-} in
  '') ;;
  --list) list=1 ;;
  *) echo "usage: tools/repo-lints.sh [--list]" >&2; exit 2 ;;
esac

limit=${DEEPCHARTER_REPO_LINT_SECONDS:-120}
logs=$(mktemp -d)
names=()
pids=()
# Ends a lint and everything it started: each one is a process group of its own (set -m at the launch).
stop_lint() { # stop_lint <pid> [TERM|KILL]
  kill -"${2:-TERM}" -- "-$1" 2>/dev/null || true
}
# Each gets TERM and, a second later, KILL: a lint that ignores TERM must not outlive the run.
# shellcheck disable=SC2329 # the traps call it
stop_all() {
  local pid
  [[ ${#pids[@]} -gt 0 ]] || return 0
  for pid in "${pids[@]}"; do stop_lint "$pid"; done
  sleep 1
  for pid in "${pids[@]}"; do stop_lint "$pid" KILL; done
}
trap 'rm -rf "$logs"' EXIT
trap 'stop_all; exit 129' HUP
trap 'stop_all; exit 130' INT
trap 'stop_all; exit 131' QUIT
trap 'stop_all; exit 143' TERM
failed=0
for t in tools/tests/*.test.sh; do
  rc=0
  how=$(marker_of "$t") || rc=$?
  [[ $rc -ne 1 ]] || continue
  if [[ $rc -ne 0 ]]; then
    echo "FAIL repo lint $t: more than one '# repo-lint' line, or its header cannot be read"
    failed=1
    continue
  fi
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
  # -m only around the launch: left on, a Ctrl-C could reach a foreground command's group and not this script.
  set -m
  bash "$t" </dev/null >"$logs/${t##*/}" 2>&1 &
  pids+=("$!")
  set +m
  names+=("$t")
done
[[ $list -eq 0 ]] || exit "$failed"

# Nothing to run is a broken marker or a moved directory, never a pass.
if [[ ${#names[@]} -eq 0 ]]; then
  echo "FAIL repo lints: no test under tools/tests/ was run; nothing was checked"
  exit 1
fi
# They all started just now, so one deadline is each one's limit.
deadline=$((SECONDS + limit))
for i in "${!names[@]}"; do
  echo "repo lint ${names[$i]}" >&2
  while kill -0 "${pids[$i]}" 2>/dev/null && ((SECONDS < deadline)); do sleep 0.1; done
  how=
  if kill -0 "${pids[$i]}" 2>/dev/null; then
    stop_lint "${pids[$i]}"
    sleep 1
    stop_lint "${pids[$i]}" KILL
    how=" still running after $limit s, stopped. Its output so far:"
  elif wait "${pids[$i]}"; then
    continue
  fi
  echo "FAIL repo lint ${names[$i]}:$how"
  cat "$logs/${names[$i]##*/}"
  failed=1
done
exit "$failed"
