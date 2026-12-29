#!/usr/bin/env bash
# Lint (#983, #2755): every CI job that merges main (compile, the build shards, build-checks, build-style, build-health, the tool-test
# parts and gates, client-changes, client-compile, client-shard) runs main's copy of tools/ci-merge-main.sh, read out of the pinned
# commit in the checkout's own history, so a PR head cannot swap the script. A job that lacks the step, runs the script of its own tree
# or a .ci-main checkout, or has the runner download this repository, fails.
# repo-lint
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
# A command that runs or copies the checkout's script.
# shellcheck disable=SC2016 # the workflow's literal text, not an expansion here
own='((bash|sh|source|cp)[[:space:]]+|^[[:space:]]*(- )?(run:[[:space:]]+)?)["'"'"']?(\./|\$GITHUB_WORKSPACE/)?tools/ci-merge-main\.sh'

# job_block FILE JOB: the lines of the job whose key is JOB (two-space indent under jobs:).
job_block() {
  awk -v job="$2" '
    /^  [A-Za-z0-9_-]+:[[:space:]]*$/ { on = ($1 == job ":") }
    on' "$1"
}

# The workflow's one definition of the step: from `- &merge-main` to the next step.
merge_step() {
  awk '/^      - &merge-main$/ { on = 1; print; next } on && /^      - / { exit } on' "$1"
}

# problems FILE JOB: one line per violation, empty when the job is fine.
# shellcheck disable=SC2016 # literal workflow text
problems() {
  local block step
  block=$(job_block "$1" "$2")
  if [[ -z $block ]]; then echo "$2: job not found in $1"; return; fi
  if ! grep -qE '^      - [*&]merge-main$' <<<"$block"; then echo "$2: missing the merge-main step"; fi
  step=$(merge_step "$1")
  if ! grep -qF 'git show "$MERGE_MAIN_PIN:tools/ci-merge-main.sh"' <<<"$step"; then echo "$2: the step does not read the pinned script"; fi
  if grep -qE "$own" <<<"$block$step"; then echo "$2: runs the tree's own script"; fi
  if grep -qE 'uses:.*merge-main' <<<"$block"; then echo "$2: a merge-main action"; fi
  if grep -qF '.ci-main' <<<"$block"; then echo "$2: .ci-main"; fi
}

fail=0
check() { # check NAME EXPECTED ACTUAL
  if [[ $2 == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: expected [$2] got [$3]"; fail=1; fi
}

# --- the lint itself, on a mutated copy ---
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
ci="$root/.github/workflows/ci.yml"
# shellcheck disable=SC2016 # literal workflow text
sed 's|git show "$MERGE_MAIN_PIN:tools/ci-merge-main.sh" > "$script"|cp tools/ci-merge-main.sh "$script"|' "$ci" >"$tmp/own.yml"
check "mutated: the tree's own script is flagged" \
  "tool-part: the step does not read the pinned script
tool-part: runs the tree's own script" "$(problems "$tmp/own.yml" tool-part)"
grep -vE '^      - \*merge-main$' "$ci" >"$tmp/missing.yml"
check "mutated: missing step is flagged" "tool-part: missing the merge-main step" "$(problems "$tmp/missing.yml" tool-part)"
check "mutated: absent job is flagged" "nope: job not found in $ci" "$(problems "$ci" nope)"

# --- the repo ---
for spec in ci.yml:plan ci.yml:compile ci.yml:build ci.yml:checks ci.yml:style ci.yml:health ci.yml:tool-part ci.yml:tool-gates ci.yml:ci-stalls client-tests.yml:changes client-tests.yml:compile client-tests.yml:client-shard client-tests.yml:client-stalls; do
  file="$root/.github/workflows/${spec%%:*}"
  out=$(problems "$file" "${spec##*:}")
  if [[ -n $out ]]; then echo "FAIL repo: $out"; fail=1; else echo "ok   repo: ${spec#*:} merges with the pinned script"; fi
done

exit "$fail"
