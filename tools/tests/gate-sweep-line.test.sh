#!/usr/bin/env bash
# Tests the `nothing swept` body line (#2594) of check_gate_sweep (tools/lib/pr-body-checks.sh), over real git: a bare "origin"
# with refs/pull/7/head, a clone and PR branches. The gate judges for itself whether each gate file can be swept, on the head
# merged with main. A stub gh answers the compare. The tool's side is gate-sweep-run.test.sh, the swept line merge-pr-lines.test.sh.
# Never talks to GitHub.
# Usage: tools/tests/gate-sweep-line.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com
# A user config with push.negotiate=true warns on every push to a local bare repo.
export GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=push.negotiate GIT_CONFIG_VALUE_0=false

# gh answers the compare alone: $COMPARE is the status, and empty is an unreadable compare. `origin` answers as GitHub does, from
# $ORIGIN_GIT, where a tag or branch named like a short sha wins over the commit.
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
[[ $1 == api && $2 == */compare/* && -n $COMPARE ]] || exit 1
[[ $COMPARE == origin ]] || { echo "$COMPARE"; exit; }
range=${2##*/compare/}
old=$(git -C "$ORIGIN_GIT" rev-parse --verify -q "${range%...*}^{commit}") || exit 1
new=$(git -C "$ORIGIN_GIT" rev-parse --verify -q "${range#*...}^{commit}") || exit 1
if [[ $old == "$new" ]]; then echo identical
elif git -C "$ORIGIN_GIT" merge-base --is-ancestor "$old" "$new"; then echo ahead
else echo diverged; fi
STUB
chmod +x "$work/bin/gh"
export PATH="$work/bin:$PATH"
export ORIGIN_GIT=$work/origin.git

flow=.github/workflows/ci.yml
hook=.githooks/pre-push
gate=gradle/foo-gate.gradle.kts
list=gradle/foo-allowlist.txt
scan=tools/foo_gate.py
odd=".github/workflows/é (copy).yml"

git init -q --bare -b main "$work/origin.git"
git clone -q "$work/origin.git" "$work/r" 2>/dev/null
cd "$work/r"
mkdir -p .github/workflows .githooks gradle tools
echo 'pass' >"$scan"
echo 'on: push' >"$odd"
echo 'on: push' >"$flow"
echo '#!/bin/sh' >"$hook"
printf '// reads gradle/foo-allowlist.txt\ntasks.register("checkFooGate") { }\n' >"$gate"
echo 'x' >"$list"
git add -A && git commit -qm base && git push -q origin main
base=$(git rev-parse HEAD)

cases=0
failures=0
pass() { cases=$((cases + 1)); echo "ok   $1"; }
fail() { cases=$((cases + 1)); failures=$((failures + 1)); echo "FAIL $1"; }

# branch: a fresh PR branch off the first commit. publish: commits the tree and makes it the PR head on origin.
branch() { git checkout -q -B pr "$base"; }
publish() { git add -A && git commit -qm change && git push -qf origin pr:refs/pull/7/head && head=$(git rev-parse HEAD); }

# gate_check <body> <path or previous:path>...: check_gate_sweep on the PR at $head, with those files as GitHub lists them.
# Sets rc and out.
gate_check() {
  local text=$1 spec files=""
  shift
  for spec in "$@"; do
    if [[ $spec == *:* ]]; then
      files+="renamed"$'\t'"${spec#*:}"$'\t'"${spec%%:*}"$'\n'
    else
      files+="modified"$'\t'"$spec"$'\t'$'\n'
    fi
  done
  rc=0
  # shellcheck disable=SC2034 # the sourced lib reads them
  out=$(
    repo=pkeppeler/deepcharter
    # shellcheck source=/dev/null
    source "$tools/lib/pr-body-checks.sh"
    # The PR number is past the gate's first; its pull ref is #7's.
    pr=7 GATE_SWEEP_FIRST_PR=1 sha=$head body=$text pr_files=${files%$'\n'}
    check_gate_sweep 2>&1
  ) || rc=$?
}
hand="read the diff against #5 and #6; neither touches it"
line() { echo "Gate sweep (${head:0:12}): nothing swept ($1). Checked by hand: ${2-$hand}"; }
allowed() { if [[ $rc -eq 0 && -z $out ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi; }
refused() { # refused <name> <part of the reason>
  if [[ $rc -eq 1 && $out == *"REFUSED: PR #7 "*"$2"* ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi
}

export COMPARE=ahead
branch && echo 'on: pull_request' >"$flow" && publish
gate_check "$(line "$flow")" "$flow"
allowed "a workflow alone: the line passes"
gate_check "$(line "$flow")"$'\r' "$flow"
allowed "a CRLF body passes"
gate_check "" "$flow"
refused "no line, and nothing can be swept: names that line's form" "none of which can be swept, but its body has no 'Gate sweep (<sha>): nothing swept"
gate_check "" "$gate"
refused "no line, and a file that may be swept: names every form" "#M notified' line, or, when no gate file can be swept, 'Gate sweep (<sha>): nothing swept"
gate_check "Gate sweep (${head:0:12}): none affected" "$flow"
refused "'none affected' where nothing can be swept" "none of its gate files can be swept"
gate_check "Gate sweep (${head:0:12}): #5 fixed" "$flow"
refused "'#N fixed' where nothing can be swept" "none of its gate files can be swept"
gate_check "Gate sweep (${head:0:12}): nothing swept. I looked." "$flow"
refused "not the tool's form" "not of the form"
gate_check "$(line "$flow" "")" "$flow"
refused "nothing after 'Checked by hand:'" "under three words"
gate_check "$(line "$flow" "nothing")" "$flow"
refused "one word is not a check" "under three words"
gate_check "$(line "$flow" "<what you checked, and on which open PRs>")" "$flow"
refused "the tool's placeholder" "the tool's placeholder"
gate_check "$(line "$flow" "\`<what you checked, and on which open PRs>\`")" "$flow"
refused "the placeholder in backticks" "the tool's placeholder"
gate_check "$(line README.md)" "$flow"
refused "the gate file is not named" "does not name the gate file $flow"
gate_check "$(line "$flow-old")" "$flow"
refused "a longer name is not the file's" "does not name the gate file $flow"
gate_check "$(line "old/$flow")" "$flow"
refused "a longer path is not the file's" "does not name the gate file $flow"

COMPARE=diverged gate_check "$(line "$flow")" "$flow"
refused "a sha that is not an ancestor" "not an ancestor of the head"
COMPARE='' gate_check "$(line "$flow")" "$flow"
refused "an unreadable compare" "could not be verified"

# A tag or branch on origin named like the swept short sha, on a commit the head does have (#2805). The swept commit is one the
# branch was reset away from.
branch && echo 'on: workflow_dispatch' >"$flow" && publish
gone=$head
branch && echo 'on: pull_request' >"$flow" && publish
for kind in tags heads; do
  git push -q origin "$base:refs/$kind/${gone:0:12}"
  COMPARE=origin gate_check "Gate sweep (${gone:0:12}): nothing swept ($flow). Checked by hand: $hand" "$flow"
  refused "a name in refs/$kind like the short sha does not answer for it" "not an ancestor of the head"
  git push -q origin ":refs/$kind/${gone:0:12}"
  git tag -d "${gone:0:12}" >/dev/null 2>&1 || true
done
# A clone that has the tag reads the name as the tag, so the line names no commit it can trust.
git tag "${gone:0:12}" "$base"
COMPARE=origin gate_check "Gate sweep (${gone:0:12}): nothing swept ($flow). Checked by hand: $hand" "$flow"
refused "a local tag named like the short sha is not taken for it" "git here does not read that sha as one commit"
git tag -d "${gone:0:12}" >/dev/null
COMPARE=origin gate_check "$(line "$flow")" "$flow"
allowed "the head itself, by its short sha, passes"

branch && echo 'on: pull_request' >"$flow" && echo '# x' >>"$hook" && publish
gate_check "$(line "$flow, $hook")" "$flow" "$hook"
allowed "two files with nothing to run, both named"
gate_check "$(line "$flow")" "$flow" "$hook"
refused "one of two files is missing" "does not name the gate file $hook"

branch && echo 'on: pull_request' >"$odd" && publish
gate_check "$(line "$odd")" "$odd"
allowed "a name with parentheses and a non-ASCII letter"

# A tree entry git cannot show (a submodule with no commit here) stops the judgment, where an empty file would pass it.
branch && git update-index --add --cacheinfo 160000,1111111111111111111111111111111111111111,gradle/sub && echo 'on: pull_request' >"$flow" \
  && git add "$flow" && git commit -qm change && git push -qf origin pr:refs/pull/7/head && head=$(git rev-parse HEAD)
gate_check "$(line "$flow")" "$flow"
refused "a file that cannot be read" "could not read the gate files"
git reset -q --hard

# The line's claim is never trusted.
branch && echo 'on: pull_request' >"$flow" && echo '// x' >>"$gate" && publish
gate_check "$(line "$flow, $gate")" "$flow" "$gate"
refused "a gate script beside the workflow can be swept" "$gate can be swept"
gate_check "Gate sweep (${head:0:12}): none affected" "$flow" "$gate"
allowed "both kinds keep the swept line"
branch && echo '# x' >>"$scan" && publish
gate_check "$(line "$scan")" "$scan"
refused "a changed gate script under tools/ can be swept" "$scan can be swept"
branch && echo 'y' >>"$list" && publish
gate_check "$(line "$list")" "$list"
refused "a list a gate reads can be swept" "$list can be swept"
branch && git mv "$gate" gradle/old.txt && publish
gate_check "$(line "$gate")" "$gate:docs-gone.md"
allowed "a gate script that is gone has nothing to run"

# The judgment is on the head merged with main, as the sweep's is: here main gained the script that reads the list.
branch && echo 'z' >gradle/bar-allowlist.txt && publish
gate_check "$(line gradle/bar-allowlist.txt)" gradle/bar-allowlist.txt
allowed "a list no script reads has nothing to run"
git checkout -q main
printf '// gradle/bar-allowlist.txt\ntasks.register("checkBarGate") { }\n' >gradle/bar-gate.gradle.kts
git add -A && git commit -qm "main adds the gate" && git push -q origin main
gate_check "$(line gradle/bar-allowlist.txt)" gradle/bar-allowlist.txt
refused "a script main has since gained makes the list sweepable" "gradle/bar-allowlist.txt can be swept"

# What cannot be judged is refused.
branch && echo 'on: pull_request' >"$flow" && publish
git checkout -q main && echo 'on: release' >"$flow" && git commit -qam "main conflicts" && git push -q origin main
gate_check "$(line "$flow")" "$flow"
refused "a head that conflicts with main" "merge main into the branch"
git remote set-url origin "$work/nowhere.git"
gate_check "$(line "$flow")" "$flow"
refused "an origin that cannot be fetched" "could not fetch origin/main"

echo
echo "$cases cases, $failures failed"
[[ $failures -eq 0 ]]
