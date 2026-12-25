#!/usr/bin/env bash
# Lint: the player-experience skill carries the marker line .claude/hooks/session-start.sh counts playtest issues from.
# /refresh-player-experience edits it. session-start.test.sh tests what the hook does with it.
# Usage: tools/tests/playtest-marker.test.sh
# repo-lint
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
skill=.claude/skills/player-experience/SKILL.md
marker=$(sed -n 's/^Learned through playtest-feedback issue: #\([0-9][0-9]*\).*/\1/p' "$root/$skill")
if [[ $marker =~ ^[0-9]+$ ]]; then
  echo "ok   the skill carries a marker the hook can read"
else
  echo "FAIL $skill needs one line 'Learned through playtest-feedback issue: #<number>'"
  exit 1
fi
