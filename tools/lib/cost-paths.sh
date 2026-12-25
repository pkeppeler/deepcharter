# Sourced by tools/lib/pr-body-checks.sh: which paths are worldgen, so a change to them needs the paired cost gate's body
# line (ADR 0124). The globs are data, in tools/cost-paths.txt: a `!<glob>` there beats every other. Compatible with bash 3.2.

# is_cost_path <path>: a glob of tools/cost-paths.txt matches the path, and no `!` glob does.
is_cost_path() {
  local glob listed=1
  [[ -n $1 ]] || return 1
  # The `||` keeps a last line with no newline, which `read` would drop.
  while IFS= read -r glob || [[ -n $glob ]]; do
    [[ -n ${glob//[[:space:]]/} && $glob != \#* ]] || continue
    if [[ $glob == '!'* ]]; then
      # shellcheck disable=SC2053 # the glob is the rule
      [[ $1 == ${glob#?} ]] && return 1
    else
      # shellcheck disable=SC2053
      [[ $1 == $glob ]] && listed=0
    fi
  done <"$(dirname "${BASH_SOURCE[0]}")/../cost-paths.txt"
  return "$listed"
}

# shallow_cost_note: in a shallow clone (a cloud session's), print that the cost check may fetch the whole history first
# (cost_pr_untouched). tools/mark-ready.sh and tools/merge-batch.sh print it before they capture the checks' output, so
# that the wait is not taken for a hang.
shallow_cost_note() {
  [[ $(git rev-parse --is-shallow-repository 2>/dev/null) == true ]] || return 0
  echo "this clone is shallow: a worldgen PR's cost check may fetch the whole history first, which can take minutes, once per clone"
}
