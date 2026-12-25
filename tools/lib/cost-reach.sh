# Sourced by tools/lib/pr-body-checks.sh: whether a `Cost pair` body line names every band its change reaches (#2451, ADR
# 0124). The reach is worked out again by tools/cost_reach.py, the code tools/cost-pair.sh chose the bands with, between
# the measured commit and its merge base with origin/main. check_cost_pair judges what changed after that commit.
# Compatible with bash 3.2.

# cost_line_covers <verdict> <measured sha>: 0 when the verdict (the line after `Cost pair (<sha>): `) covers the reach.
# A verdict that names no bands is one of all of them, but only from before tools/cost_reach.py: a tree that has the
# tool prints the bands, so there they were cut off, and it is refused. Returns 1 on that, on a missing band and on any
# doubt, the reason in $cost_doubt. check_cost_pair has fetched origin/main and the head by then (cost_pr_untouched).
cost_line_covers() {
  local verdict=$1 measured=$2 tools had bands base missing errors reason status=0
  tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
  if [[ ! $verdict =~ ^(every\ band\ within,\ [0-9]+\ pairs\ against\ [0-9a-f]+|over),\ judged((\ [a-z0-9_]+)+) ]]; then
    had=$(git ls-tree --full-tree --name-only "$measured" -- tools/cost_reach.py 2>/dev/null) \
      || { cost_doubt="git could not read the measured commit $measured, to tell whether its tool names the bands"; return 1; }
    [[ $had != tools/cost_reach.py ]] || { cost_doubt="it names no bands, and that commit's tools/cost-pair.sh prints them: paste its line whole"; return 1; }
    return 0
  fi
  bands=${BASH_REMATCH[2]# }
  base=$(git merge-base --all origin/main "$measured" 2>/dev/null) || base=
  [[ $base =~ ^[0-9a-f]{40}$ ]] || { cost_doubt="found no single merge base of origin/main and $measured"; return 1; }
  errors=$(mktemp) || { cost_doubt="could not create a temporary file"; return 1; }
  missing=$("$tools/py" "$tools/cost_reach.py" --covers "$bands" "$base" "$measured" 2>"$errors") || status=$?
  reason=$(tail -n 1 "$errors")
  rm -f "$errors"
  [[ $status -ne 0 ]] || return 0
  if [[ $status -eq 1 && -n $missing ]]; then
    cost_doubt="it judged $bands, and the change also reaches ${missing//$'\n'/; }: run tools/cost-pair.sh again and paste its line"
  else
    cost_doubt="tools/cost_reach.py could not work out what the change reaches (exit $status): $reason"
  fi
  return 1
}
