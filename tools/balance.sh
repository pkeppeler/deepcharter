#!/usr/bin/env bash
# Usage: tools/balance.sh            rewrite balance/snapshot.txt from the game's own values (about a minute)
#        tools/balance.sh --survey   measure the ore on cave walls again first, on real terrain, then the snapshot
#
# The progression model (docs/design/balance.md, ADR 0222). Run it after a change that means to move the balance, read
# `git diff balance/`, commit it, and give the PR a `Balance change: <what and why>` line. It never touches
# balance/targets.txt: that is the user's decision.
set -euo pipefail

files=snapshot.txt
filters=(balance_model_test)
case ${1-} in
  '') ;;
  --survey) files=cave-ore.txt,snapshot.txt; filters=(cave_ore_survey_test balance_model_test) ;;
  *) echo "usage: tools/balance.sh [--survey]" >&2; exit 2 ;;
esac

cd "$(dirname "${BASH_SOURCE[0]}")/.."
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Ddeepcharter.balance.write=$files"
for filter in "${filters[@]}"; do
  tools/gametest.sh "$filter*"
done
git --no-pager diff --stat -- balance
