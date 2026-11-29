# Sourced by tools/lib/pr-body-checks.sh: which paths are worldgen, so a change to them needs the paired cost gate's body
# line (ADR 0124). The globs are data, in tools/cost-paths.txt. Compatible with bash 3.2.

cost_paths_file() { echo "${COST_PATHS_FILE:-$(dirname "${BASH_SOURCE[0]}")/../cost-paths.txt}"; }

# is_cost_path <path>: a glob of tools/cost-paths.txt matches the path.
is_cost_path() {
  local glob
  [[ -n $1 ]] || return 1
  while IFS= read -r glob; do
    [[ -n ${glob//[[:space:]]/} && $glob != \#* ]] || continue
    # shellcheck disable=SC2053 # the glob is the rule
    [[ $1 == $glob ]] && return 0
  done <"$(cost_paths_file)"
  return 1
}
