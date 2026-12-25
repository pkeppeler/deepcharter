#!/usr/bin/env bash
# Usage: tools/ci-evidence-comment.sh <pr-number> <scenario> <snippet-file> <head-sha> <base-sha>
#
# Posts the markdown snippet from tools/pr-media.sh as a PR comment naming the PR head it shows and the base commit it was
# merged with, or edits the comment this script posted for the same scenario before. Needs GH_TOKEN with pull-requests: write.
# A hidden marker line identifies the comment, so a re-run replaces it instead of adding another.
set -euo pipefail

repo=${GITHUB_REPOSITORY:-pkeppeler/deepcharter}

if [[ $# -ne 5 || ! $1 =~ ^[0-9]+$ || ! $2 =~ ^[a-z0-9][a-z0-9-]*$ || ! -f $3 || ! $4 =~ ^[0-9a-f]{40}$ || ! $5 =~ ^[0-9a-f]{40}$ ]]; then
  echo "usage: tools/ci-evidence-comment.sh <pr-number> <scenario> <snippet-file> <head-sha> <base-sha>" >&2
  exit 2
fi
pr=$1
scenario=$2
snippet=$3
head=$4
base=$5

marker="<!-- record-evidence:${scenario} -->"
body=$(
  printf '%s\n' "$marker"
  printf 'CI evidence for %s, recorded from head %s merged with base %s. Paste what you need into the PR body:\n\n' \
    "$scenario" "$head" "$base"
  cat "$snippet"
)

existing=$(gh api --paginate "repos/${repo}/issues/${pr}/comments" \
  --jq ".[] | select(.user.login == \"github-actions[bot]\" and (.body | startswith(\"${marker}\"))) | .id" | awk 'NR == 1')

if [[ -n $existing ]]; then
  gh api --method PATCH "repos/${repo}/issues/comments/${existing}" -f body="$body" >/dev/null
  echo "updated comment ${existing}"
else
  gh api --method POST "repos/${repo}/issues/${pr}/comments" -f body="$body" >/dev/null
  echo "posted comment"
fi
