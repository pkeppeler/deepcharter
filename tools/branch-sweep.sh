#!/usr/bin/env bash
# Usage: tools/branch-sweep.sh [--delete]
#
# The one-time sweep of remote branches whose work is on main (#1852). The rules are in tools/branch_sweep.py's
# docstring. Prints the branches it would delete and every branch it keeps, each with its reason, as Markdown lists
# (ready for a PR body). The default is a dry run; --delete deletes the listed branches, each leased on the tip the
# plan read, so a branch pushed to since is kept (tools/lib/branch-delete.sh). A failed delete warns and goes on.
# A deleted branch's tip stays reachable through refs/pull/<n>/head when a PR had it as its head.
set -euo pipefail

repo=pkeppeler/deepcharter
cd "$(dirname "${BASH_SOURCE[0]}")/.."
mode=dry
case ${1:-} in
  "") ;;
  --delete) mode=delete ;;
  *) echo "usage: tools/branch-sweep.sh [--delete]" >&2; exit 2 ;;
esac
# shellcheck source=lib/branch-delete.sh
source tools/lib/branch-delete.sh
say() { echo "sweep: $*"; }

# The landed rule reads every main subject: a shallow clone (a cloud session's) holds only the last few.
if [[ $(git rev-parse --is-shallow-repository) == true ]]; then git fetch -q --unshallow origin main; else git fetch -q origin main; fi
plan=$(tools/py tools/branch_sweep.py)
deletes=$(grep -c '^delete' <<<"$plan" || true)
keeps=$(grep -c '^keep' <<<"$plan" || true)

echo "### Delete ($deletes)"
echo
while IFS=$'\t' read -r verdict branch _ reason; do
  [[ $verdict == delete ]] && echo "- \`$branch\`: $reason"
done <<<"$plan"
echo
echo "### Keep ($keeps)"
echo
while IFS=$'\t' read -r verdict branch _ reason; do
  [[ $verdict == keep ]] && echo "- \`$branch\`: $reason"
done <<<"$plan"

if [[ $mode == dry ]]; then
  echo
  echo "Dry run: nothing deleted. Run tools/branch-sweep.sh --delete to delete the $deletes branches above."
  exit 0
fi
echo
while IFS=$'\t' read -r verdict branch tip _; do
  [[ $verdict == delete ]] || continue
  delete_remote_branch "$branch" "$tip"
done <<<"$plan"
echo "sweep: deleted ${#branches_deleted[@]}, already gone ${#branches_gone[@]}, left ${#branches_left[@]}${branches_left[*]:+ (${branches_left[*]})}"
