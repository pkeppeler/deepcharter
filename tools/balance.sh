#!/usr/bin/env bash
# Usage: tools/balance.sh            rewrite balance/snapshot.txt and the later starts' start_stages.json from the game's
#                                    own values (about a minute)
#        tools/balance.sh --survey   measure the ore on cave walls again first, on 25 patches of real terrain (a test
#                                    walks only the first 5), then the snapshot
#
# The progression model (docs/design/balance.md, ADR 0222). Run it after a change that means to move the balance, read
# `git diff balance/`, commit it, and give the PR a `Balance change: <what and why>` line.
# The hard questions are not in the file: BalanceModelTest holds them (ADR 0230).
# It also rewrites the figures that docs/design quotes from the snapshot (tools/snapshot_figures.py): read that diff too.
set -euo pipefail

# Only the tests that write a file: another of the class may well fail on a balance that is about to be judged.
snapshot='balance_model_test_the_balance_is_what_the_committed*'
files=snapshot.txt,start_stages.json
filters=("$snapshot")
case ${1-} in
  '') ;;
  --survey) files=cave-ore.txt,$files; filters=('cave_ore_survey_test*' "$snapshot") ;;
  *) echo "usage: tools/balance.sh [--survey]" >&2; exit 2 ;;
esac

cd "$(dirname "${BASH_SOURCE[0]}")/.."
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Ddeepcharter.balance.write=$files"
for filter in "${filters[@]}"; do
  tools/gametest.sh "$filter"
done
# The figures the design docs quote follow the snapshot (#2622).
tools/py tools/snapshot_figures.py write
git --no-pager diff --stat -- balance docs/design src/main/resources/data/deepcharter/start_stages.json
echo "balance.sh: now run the rest of the model's tests: tools/gametest.sh 'balance_model_test*'"
