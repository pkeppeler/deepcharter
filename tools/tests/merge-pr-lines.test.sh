#!/usr/bin/env bash
# Tests tools/merge-pr.sh and tools/mark-review-passed.sh with stub gh/git/uv executables on PATH: the lines a PR body owes
# (gate sweep, cost pair, balance, money), the preflight, the needs-signoff label and mark-review-passed.sh's own cases.
# Usage: tools/tests/merge-pr-lines.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"
# shellcheck source=lib/merge-pr-stubs.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/merge-pr-stubs.sh"

# The gate sweep (#1639): a PR that changes gate code says what its sweep found, with a `Gate sweep (<sha>):` body line whose sha is
# an ancestor of the head. A PR numbered below GATE_SWEEP_FIRST_PR is exempt (it was open before the rule).
gs_first=$(sed -n 's/^GATE_SWEEP_FIRST_PR=\([0-9][0-9]*\)$/\1/p' "$tools/lib/pr-body-checks.sh")
[[ -n $gs_first ]] || { echo "cannot read GATE_SWEEP_FIRST_PR from tools/lib/pr-body-checks.sh" >&2; exit 1; }
gate_files="STUB_FILES=$(files modified:gradle/keybind-gate.gradle.kts)"
gs_ok="Gate sweep (abc1234): none affected"
# gs_run <who> <pr> <body line or empty> [VAR=value ...]: a PR whose body is "Closes #12" plus the line. <who> is mark,
# merge (the direct merge) or preflight.
gs_run() {
  local who=$1 n=$2 line=$3 s=$script flag=(--direct)
  shift 3
  reset
  rc=0
  [[ $who != mark ]] || { s=$mark; flag=(); }
  [[ $who != preflight ]] || flag=(--preflight)
  out=$(env "STUB_BODY=Closes #12${line:+
$line}" "$@" PATH="$work/bin:$PATH" bash "$s" ${flag[@]+"${flag[@]}"} "$n" 2>&1) || rc=$?
}
gs_refused() { # <name> [message part]
  if [[ $rc -eq 1 && $out == *"${2:-has no 'Gate sweep (<sha>): none affected'}"* ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi
}
gs_allowed() { # <name>
  if [[ $out == *"Gate sweep"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  gs_run "$who" "$gs_first" "" "$gate_files"
  gs_refused "$who: a gate PR with no Gate sweep line is refused"
  printed "$who: names the sweep command" "tools/gate-sweep.sh $gs_first"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files"
  gs_allowed "$who: 'none affected' with a sha passes"
  logged_compare=$(grep -c "^gh api repos/pkeppeler/deepcharter/compare/abc1234...abc123 " "$LOG" || true)
  if [[ $logged_compare -eq 1 ]]; then pass "$who: the sweep sha is compared with the head"; else fail "$who: the sweep sha is compared with the head ($logged_compare)"; fi
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): #1546 fixed, #1542 notified" "$gate_files"
  gs_allowed "$who: a list of PRs passes"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): none affected."$'\r' "$gate_files"
  gs_allowed "$who: a trailing period and CRLF pass"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234):   " "$gate_files"
  gs_refused "$who: an empty Gate sweep line is refused"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): done" "$gate_files"
  gs_refused "$who: a Gate sweep line that names neither 'none affected' nor a PR is refused"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): #1546 mentioned" "$gate_files"
  gs_refused "$who: a PR that is neither fixed nor notified is refused"
  gs_run "$who" "$gs_first" "Gate sweep (abc1234): none affected, but see #5" "$gate_files"
  gs_refused "$who: 'none affected' with trailing prose is refused"
  gs_run "$who" "$gs_first" "Gate sweep: none affected" "$gate_files"
  gs_refused "$who: a line with no sha is refused"
  gs_run "$who" "$gs_first" "Gate sweep (xyz): none affected" "$gate_files"
  gs_refused "$who: a line whose sha is not hex is refused"
  gs_run "$who" "$gs_first" "- $gs_ok" "$gate_files"
  gs_refused "$who: a Gate sweep line not at line start is refused"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE=diverged
  gs_refused "$who: a sweep sha that is not an ancestor of the head is refused" "not an ancestor of the head"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE=behind
  gs_refused "$who: a sweep sha ahead of the head is refused" "not an ancestor of the head"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE=identical
  gs_allowed "$who: a sweep at the head itself passes"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE_FAIL=1
  gs_refused "$who: an unreadable compare is refused, not let through" "could not be verified"
  gs_run "$who" "$gs_first" "$gs_ok" "$gate_files" STUB_COMPARE=
  gs_refused "$who: an empty compare answer is refused, not let through" "could not be verified"
  if [[ $rc -ne 0 ]] && ! grep -q '^gh api -X PUT' "$LOG"; then pass "$who: an unverified sweep sha never reaches a merge"; else fail "$who: an unverified sweep sha reached a merge"; fi
  gs_run "$who" $((gs_first - 1)) "" "$gate_files"
  gs_allowed "$who: a PR below GATE_SWEEP_FIRST_PR is exempt"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:README.md modified:tools/merge-pr.sh)"
  gs_allowed "$who: a PR that changes no gate needs no line"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files renamed:docs/x.md:tools/old_gate.py)"
  gs_refused "$who: a PR that renames a gate away is a gate PR"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:gradle/keybind-allowlist.txt)"
  gs_refused "$who: a gate list change is a gate change"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:.githooks/pre-push)"
  gs_refused "$who: a pre-push hook change is a gate change" "has no 'Gate sweep (<sha>): nothing swept"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:gradle/gametest.gradle.kts)"
  gs_refused "$who: the gametest gates are gate code"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:tools/tests/conflict_markers.py)"
  gs_refused "$who: a repo-wide lint is gate code"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:.github/workflows/ci.yml)"
  gs_refused "$who: a workflow is gate code" "has no 'Gate sweep (<sha>): nothing swept"
  gs_run "$who" "$gs_first" "" "STUB_FILES=$(files modified:tools/tests/keybind_gate_check.py)"
  gs_allowed "$who: a gate's own fixture test is not gate code"
done
gs_run mark "$gs_first" "" "$gate_files"
not_logged "mark refuses a gate PR with no sweep line before writing anything" "^gh api -X POST"
# The paired cost gate (ADR 0124): a PR that changes a worldgen path (tools/cost-paths.txt) carries tools/cost-pair.sh's
# `Cost pair (<sha>):` body line, whose sha is an ancestor of the head with no worldgen change after it, or an accepted
# cost with a reason. A PR numbered below COST_PAIR_FIRST_PR is exempt. gs_run serves for it: it only sets the body line.
cp_first=$(sed -n 's/^COST_PAIR_FIRST_PR=\([0-9][0-9]*\)$/\1/p' "$tools/lib/pr-body-checks.sh")
[[ -n $cp_first ]] || { echo "cannot read COST_PAIR_FIRST_PR from tools/lib/pr-body-checks.sh" >&2; exit 1; }
wg_files="STUB_FILES=$(files modified:src/main/java/io/github/pkeppeler/deepcharter/ore/ZoneFillFeature.java)"
cp_ok="Cost pair (abc1234): every band within, 10 pairs against 3310c5fe73a3"
# Worldgen paths are in-game code, so each case also carries the demo check's no-demo label and line.
cp_run() { # cp_run <who> <pr> <cost line or empty> [VAR=value ...]
  local who=$1 n=$2 line=$3
  shift 3
  gs_run "$who" "$n" "No demo: worldgen cost only${line:+
$line}" "STUB_LABELS=$nodemo_labels" "$@"
}
cp_refused() { gs_refused "$1" "${2:-but its body has no}"; }
cp_allowed() { # <name>
  if [[ $out == *"Cost pair"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  cp_run "$who" "$cp_first" "" "$wg_files"
  cp_refused "$who: a worldgen PR with no Cost pair line is refused"
  printed "$who: names the cost-pair command" "tools/cost-pair.sh"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files"
  cp_allowed "$who: the within line with a sha passes"
  cp_run "$who" "$cp_first" "$cp_ok."$'\r' "$wg_files"
  cp_allowed "$who: a trailing period and CRLF pass"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): over, accepted: the halls' lava light is the point" "$wg_files"
  cp_allowed "$who: an accepted cost with a reason passes"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): over, accepted: fine" "$wg_files"
  cp_refused "$who: an accepted cost with a one-word reason is refused"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): over, accepted: <why, for the reviewer>" "$wg_files"
  cp_refused "$who: the tool's unfilled template is refused"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): over" "$wg_files"
  cp_refused "$who: a bare over is refused"
  cp_run "$who" "$cp_first" "Cost pair (abc1234): every band within" "$wg_files"
  cp_refused "$who: a within line without its pairs and base is refused"
  cp_run "$who" "$cp_first" "Cost pair: every band within, 8 pairs against 3310c5fe73a3" "$wg_files"
  cp_refused "$who: a line with no sha is refused"
  cp_run "$who" "$cp_first" "- $cp_ok" "$wg_files"
  cp_refused "$who: a line not at line start is refused"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE=diverged
  cp_refused "$who: a measured sha that is not an ancestor of the head is refused" "not an ancestor of the head"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE=identical
  cp_allowed "$who: a measurement at the head itself passes"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE_FILES="README.md tools/cost-pair.sh"
  cp_allowed "$who: a later change outside worldgen keeps the measurement"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" \
    STUB_COMPARE_FILES="README.md src/main/resources/data/deepcharter/worldgen/density_function/claim_caves.json"
  cp_refused "$who: a later worldgen change voids the measurement" "the worldgen path src/main/resources/data/deepcharter/worldgen/density_function/claim_caves.json changed after it"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE_FAIL=1
  cp_refused "$who: an unreadable compare is refused, not let through" "could not be verified"
  cp_run "$who" $((cp_first - 1)) "" "$wg_files"
  cp_allowed "$who: a PR below COST_PAIR_FIRST_PR is exempt"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files modified:src/main/java/io/github/pkeppeler/deepcharter/pod/Pod.java)"
  cp_allowed "$who: a PR that changes no worldgen path needs no line"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files renamed:docs/x.md:src/main/resources/data/minecraft/dimension/overworld.json)"
  cp_refused "$who: a PR that renames a worldgen file away is a worldgen PR"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files added:src/main/resources/data/deepcharter/worldgen/placed_feature/x.json)"
  cp_refused "$who: an added worldgen file is a worldgen change"
  # The colony's pieces, which no chunk places, owe nothing (#2248); every other structure file still does.
  piece=src/main/resources/data/deepcharter/structure/colony/gate.nbt
  other=src/main/resources/data/deepcharter/structure/halls/gate.nbt
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "modified:$piece")"
  cp_allowed "$who: a PR whose only listed file is a colony piece needs no line"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "modified:$other")"
  cp_refused "$who: another structure file still owes a line" "changes worldgen ($other)"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "modified:$piece" "modified:$other")"
  cp_refused "$who: a PR with a colony piece and another structure file owes a line" "changes worldgen ($other)"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "renamed:$piece:$other")"
  cp_refused "$who: a structure file moved out of the colony's folder owes a line"
  cp_run "$who" "$cp_first" "" "STUB_FILES=$(files "renamed:$other:$piece")"
  cp_refused "$who: a structure file moved into the colony's folder owes a line"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE_FILES="$piece"
  cp_allowed "$who: a later colony piece change keeps the measurement"
  printf '{"status":"ahead","files":[{"filename":"%s","previous_filename":"%s"}]}' "$piece" "$other" >"$work/compare.json"
  cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_FIXTURE_COMPARE="$work/compare.json"
  cp_refused "$who: a later move of a structure file into the colony's folder voids the measurement" "the worldgen path $other changed after it"
  for n in 299 300; do
    cp_run "$who" "$cp_first" "$cp_ok" "$wg_files" STUB_COMPARE_FILES="$(seq -s ' ' "$n")"
    if [[ $n == 299 ]]; then
      cp_allowed "$who: $n files after the measurement are all read"
    else
      cp_refused "$who: a full compare list of $n files is refused when git lists nothing" "git could not list them whole"
    fi
  done
done
# From 300 files on, the names come from git (#2797). Real git here, with only gh stubbed: an origin with refs/pull/7/head, whose
# compare lists 300 names that are never the worldgen path.
mkdir "$work/gh-only"
ln -s "$work/bin/gh" "$work/gh-only/gh"
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com
long=$work/long
wg_dir=src/main/resources/data/deepcharter/worldgen/noise
wg_java=src/main/java/io/github/pkeppeler/deepcharter/ore/ZoneFillFeature.java
git init -q --bare -b main "$work/long.git"
git clone -q "$work/long.git" "$long" 2>/dev/null
long_git() { git -C "$long" "$@"; }
mkdir -p "$long/$wg_dir" "$long/$(dirname "$wg_java")" "$long/tools"
echo '{"a": 1}' >"$long/$wg_dir/x.json"
echo '{"b": 1}' >"$long/$wg_dir/y.json"
printf 'class ZoneFillFeature {\n    int rows = 1; // the rows\n}\n' >"$long/$wg_java"
long_git add -A && long_git commit -qm base && long_git push -q origin HEAD:main
echo '{"a": 2}' >"$long/$wg_dir/x.json"
long_git commit -qam "the PR's worldgen change"
long_measured=$(long_git rev-parse HEAD)
# long_head [command...]: a PR head 305 files past the measured commit (or past $long_from), one of them not ASCII, with the command run in its tree.
long_head() {
  local n
  long_git checkout -q -B pr "${long_from-$long_measured}"
  mkdir -p "$long/docs"
  for n in {1..304} é; do echo "$n" >"$long/docs/$n.md"; done
  [[ $# -eq 0 ]] || (cd "$long" && "$@")
  long_git add -A && long_git commit -qm later && long_git push -qf origin pr:refs/pull/7/head
  long_sha=$(long_git rev-parse HEAD)
}
# long_gate [VAR=value ...]: check_cost_pair in $long on the PR at $long_sha, measured at $long_measured; sets rc and out.
long_gate() {
  rc=0
  # shellcheck disable=SC2034 # the sourced lib reads them
  out=$(
    cd "$long"
    export STUB_COMPARE_FILES="${long_listed-$(seq -s ' ' 300)}" ${1+"$@"}
    repo=pkeppeler/deepcharter
    # shellcheck source=/dev/null
    source "$tools/lib/pr-body-checks.sh"
    pr=7 COST_PAIR_FIRST_PR=1 sha=$long_sha pr_files="modified"$'\t'"$wg_dir/x.json"$'\t'
    body="Cost pair (${long_measured:0:12}): every band within, 10 pairs against 3310c5fe73a3"
    PATH="$work/gh-only:$PATH" check_cost_pair 2>&1
  ) || rc=$?
}
long_allowed() { if [[ $rc -eq 0 ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi; }
long_unlisted="git could not list them whole"
long_unresolved="git here does not read that sha as one commit"

long_head
long_gate
long_allowed "long list: no worldgen path among 305 files keeps the measurement"
long_gate STUB_COMPARE=diverged
cp_refused "long list: a sha that is not an ancestor of the head is refused" "not an ancestor of the head"
long_gate STUB_COMPARE_FAIL=1
cp_refused "long list: an unreadable compare is refused" "could not be verified"
# A clone without the PR's commits gets them from origin; when origin cannot be read, the line is refused.
git clone -q --single-branch --branch main "file://$work/long.git" "$work/fresh"
long=$work/fresh long_gate
long_allowed "long list: a clone without the PR's commits fetches them"
git clone -q --single-branch --branch main "file://$work/long.git" "$work/cut-off"
git -C "$work/cut-off" remote set-url origin "$work/gone.git"
long=$work/cut-off long_gate
cp_refused "long list: commits that cannot be fetched are refused" "$long_unresolved"
long_sha=$(printf 'f%.0s' {1..40}) long_gate
cp_refused "long list: a head git does not have is refused" "$long_unlisted"
# shellcheck disable=SC2329 # check_cost_pair calls it
git() { # a diff that fails midway
  [[ $* != *" diff "* ]] || { echo docs/1.md; return 128; }
  command git "$@"
}
long_gate
unset -f git
cp_refused "long list: a list git broke off is refused" "$long_unlisted"
long_sha=$long_measured long_gate
cp_refused "long list: an empty list is refused" "$long_unlisted"
long_listed="$(seq -s ' ' 299) $wg_dir/y.json" long_gate
cp_refused "long list: a worldgen path only GitHub lists is refused" "the worldgen path $wg_dir/y.json changed after it"
long_docs=$long_sha

touch_last() { echo '{"b": 2}' >"$wg_dir/y.json"; }
long_head touch_last
if [[ $(long_git diff --name-only "$long_measured" "$long_sha" | tail -1) == "$wg_dir/y.json" ]]; then
  pass "long list: the worldgen path is the last one"
else
  fail "long list: the worldgen path is the last one"
fi
long_gate
cp_refused "long list: a worldgen change that is the last file is refused" "the worldgen path $wg_dir/y.json changed after it"
long_git replace "$long_sha" "$long_docs"
long_gate
long_git replace -d "$long_sha" >/dev/null
cp_refused "long list: a local git replace hides no worldgen change" "the worldgen path $wg_dir/y.json changed after it"
long_git config diff.relative true
long=$long/docs long_gate
long_git config --unset diff.relative
cp_refused "long list: diff.relative in a subdirectory hides no worldgen change" "the worldgen path $wg_dir/y.json changed after it"
# A tag on origin named like the short sha, on a later worldgen commit: the gate's own fetch brings it into a fresh clone.
long_git checkout -q --detach "$long_measured"
(cd "$long" && touch_last)
long_git commit -qam "a worldgen change after the measurement"
long_from=$(long_git rev-parse HEAD) long_head
long_git push -q origin "$long_sha~1:refs/tags/${long_measured:0:12}"
git clone -q --single-branch --no-tags --branch main "file://$work/long.git" "$work/tagged"
git -C "$work/tagged" config --unset remote.origin.tagOpt
long=$work/tagged long_gate
if [[ -n $(git -C "$work/tagged" tag) ]]; then pass "long list: the gate's fetch brings the tag"; else fail "long list: the gate's fetch brings the tag"; fi
cp_refused "long list: a tag named like the short sha is not taken for it" "$long_unresolved"
long_git push -q origin ":refs/tags/${long_measured:0:12}"
long_head git mv "$wg_dir/y.json" docs/y.json
long_gate
cp_refused "long list: a worldgen file moved away is refused" "the worldgen path $wg_dir/y.json changed after it"
long_head git rm -q "$wg_dir/y.json"
long_gate
cp_refused "long list: a deleted worldgen file is refused" "the worldgen path $wg_dir/y.json changed after it"
long_head touch "$wg_dir/a\"b.json"
long_gate
cp_refused "long list: a name git quotes, which no glob matches, is refused" "a name git quotes"
reword() { sed -i.bak 's/the rows/how many rows/' "$wg_java" && rm "$wg_java.bak"; }
long_head reword
long_gate
long_allowed "long list: a comment-only worldgen change keeps the measurement"
# The bands are still checked: a commit that has tools/cost_reach.py prints them.
long_git checkout -q --detach "$long_measured"
echo "# the tool" >"$long/tools/cost_reach.py"
long_git add -A && long_git commit -qm "with the tool"
long_measured=$(long_git rev-parse HEAD)
long_head
long_gate
cp_refused "long list: a line that does not cover the bands is refused" "names no bands"

cp_run mark "$cp_first" "" "$wg_files"
not_logged "mark refuses a worldgen PR with no Cost pair line before writing anything" "^gh api -X POST"
# The balance (#2294): a PR that changes balance/snapshot.txt carries `Balance change: <what and why>`.
# gs_run serves for it: it only sets the body line.
ba_snapshot="STUB_FILES=$(files modified:balance/snapshot.txt)"
ba_allowed() { # <name>
  if [[ $out == *"Balance "* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  gs_run "$who" 7 "" "$ba_snapshot"
  gs_refused "$who: a PR that moves the balance with no line is refused" "no 'Balance change:"
  gs_run "$who" 7 "Balance change: tier 2 parts cost twice as much, so the Mole lasts an hour" "$ba_snapshot"
  ba_allowed "$who: a line with what and why passes"
  gs_run "$who" 7 "Balance change: rebalance" "$ba_snapshot"
  gs_refused "$who: a one-word reason is refused" "no 'Balance change:"
  gs_run "$who" 7 "Balance change: <what and why>" "$ba_snapshot"
  gs_refused "$who: the unfilled template is refused" "no 'Balance change:"
  gs_run "$who" 7 "- Balance change: tier 2 parts cost twice as much" "$ba_snapshot"
  gs_refused "$who: a line not at line start is refused" "no 'Balance change:"
  gs_run "$who" 7 "" "STUB_FILES=$(files renamed:docs/old.txt:balance/snapshot.txt)"
  gs_refused "$who: moving the snapshot away is a change to it" "no 'Balance change:"
  gs_run "$who" 7 "" "STUB_FILES=$(files modified:balance/cave-ore.txt)"
  ba_allowed "$who: the survey alone needs no line"
done
gs_run mark 7 "" "$ba_snapshot"
not_logged "mark refuses a balance PR with no line before writing anything" "^gh api -X POST"
# The limits of the balance (#2315): a PR that changes balance/limits.txt links a comment that is a user decision.
bl_limits="STUB_FILES=$(files modified:balance/limits.txt)"
bl_link="https://github.com/pkeppeler/deepcharter/issues/2267#issuecomment-123"
bl_allowed() { # <name>
  if [[ $out == *"user's decision"* || $out == *"User decision"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  gs_run "$who" 7 "" "$bl_limits"
  gs_refused "$who: a PR that changes a limit with no decision is refused" "no 'User decision:"
  gs_run "$who" 7 "User decision: they said it is fine" "$bl_limits"
  gs_refused "$who: a decision with no link is refused" "no 'User decision:"
  gs_run "$who" 7 "User decision: https://github.com/pkeppeler/other/issues/1#issuecomment-1" "$bl_limits"
  gs_refused "$who: a link to another repo is refused" "no 'User decision:"
  gs_run "$who" 7 "User decision: $bl_link" "$bl_limits" "STUB_DECISION=$bl_link${nl}**User decision (2026-12-24)**${nl}raise it"
  bl_allowed "$who: a linked decision passes"
  gs_run "$who" 7 "User decision: $bl_link" "$bl_limits" "STUB_DECISION=$bl_link${nl}I think we may raise it"
  gs_refused "$who: a link to any other comment is refused" "no comment here that starts with"
  gs_run "$who" 7 "User decision: $bl_link" "$bl_limits" "STUB_DECISION=${bl_link/2267/9}${nl}**User decision**"
  gs_refused "$who: a comment of another issue than the link says is refused" "no comment here that starts with"
  gs_run "$who" 7 "User decision: $bl_link" "$bl_limits"
  gs_refused "$who: a comment that is not there is refused" "no comment here that starts with"
  gs_run "$who" 7 "" "STUB_FILES=$(files removed:balance/limits.txt)"
  gs_refused "$who: taking the limits away is a change to them" "no 'User decision:"
  gs_run "$who" 7 "" "STUB_FILES=$(files added:balance/limits.txt)"
  bl_allowed "$who: the first limits need no decision"
done
# A known miss that is mended or shrinks needs no decision (#2316); every other change to the file does.
bl_patch() { # <allowed|refused> <name> <changed line>...
  local want=$1 name=$2 patch='@@ -1,3 +1,3 @@ limits' line
  shift 2
  for line in ' # a comment' "$@" ' payoff_least 0.05'; do patch+=$nl$line; done
  gs_run mark 7 "" "$bl_limits" "STUB_LIMITS_PATCH=$patch"
  if [[ $want == allowed ]]; then bl_allowed "$name"; else gs_refused "$name" "no 'User decision:"; fi
}
bl_patch allowed "a mended miss needs no decision" '-miss payoff engine 1: 0.04'
bl_patch allowed "a payoff nearer its range needs none" '-miss payoff engine 1: 0.04' '+miss payoff engine 1: 0.045'
bl_patch allowed "a pace less too soon needs none" '-miss pace layer 2, too soon: 30' '+miss pace layer 2, too soon: 40'
bl_patch allowed "a loss less too dear needs none" '-miss stakes layer 3, a tow, too dear: 10.3' '+miss stakes layer 3, a tow, too dear: 9'
bl_patch refused "a payoff further from its range" '-miss payoff engine 1: 0.04' '+miss payoff engine 1: 0.03'
bl_patch refused "a loss that is dearer" '-miss stakes layer 3, a tow, too dear: 9' '+miss stakes layer 3, a tow, too dear: 10.3'
bl_patch refused "a new miss" '+miss payoff engine 2: 0.01'
bl_patch refused "a miss under another name" '-miss payoff engine 1: 0.04' '+miss payoff engine 2: 0.04'
bl_patch refused "a mended miss beside a wider range" '-miss payoff engine 1: 0.04' '-payoff_least 0.05' '+payoff_least 0.03'
bl_patch refused "a changed comment" '-# the user' '+# anyone'
# The rules of the balance model and the list of where money moves (#2315): a PR that changes one says why.
br_rules=src/gametest/java/io/github/pkeppeler/deepcharter/test/support/balance/Rules.java
br_allowed() { # <name>
  if [[ $out == *"Balance rules"* ]]; then fail "$1 (out: $out)"; else pass "$1"; fi
}
for who in mark merge preflight; do
  for file in balance/money-moves.txt "$br_rules" "${br_rules%/*}"/{Buy,Assumption,Effect,Ready,Hazards}.java \
    "${br_rules%/balance/*}"/{MoneyMoves,EarlyRunModel}.java; do
    gs_run "$who" 7 "" "STUB_FILES=$(files "modified:$file")"
    gs_refused "$who: a change to ${file##*/} with no line is refused" "no 'Balance rules:"
    gs_run "$who" 7 "Balance rules: because" "STUB_FILES=$(files "modified:$file")"
    gs_refused "$who: a one-word reason for ${file##*/} is refused" "no 'Balance rules:"
    gs_run "$who" 7 "Balance rules: the flare gun is a choice, bought once" "STUB_FILES=$(files "modified:$file")"
    br_allowed "$who: a change to ${file##*/} that says why passes"
  done
  gs_run "$who" 7 "" "STUB_FILES=$(files "added:$br_rules")"
  br_allowed "$who: the first rules need no line"
  gs_run "$who" 7 "" "STUB_FILES=$(files "removed:${br_rules%/*}/Stakes.java")"
  gs_refused "$who: taking a file of the model away is a change to it" "no 'Balance rules:"
  gs_run "$who" 7 "" "STUB_FILES=$(files "renamed:${br_rules%/balance/*}/Stakes.java:${br_rules%/*}/Stakes.java")"
  gs_refused "$who: moving a file out of the model is a change to it" "no 'Balance rules:"
  gs_run "$who" 7 "" "STUB_FILES=$(files "modified:${br_rules%/balance/*}/OreBlocks.java")"
  br_allowed "$who: another file of the test support needs no line"
done
# The user's sign-off (#2258): a PR whose closing issue carries needs-signoff is refused. The labels are the ISSUE's
# (#12, from the branch), not the PR's. gs_run serves: it runs mark, the merge or the preflight.
so_refused() { # <name> <message part>
  if [[ $rc -eq 1 && $out == *"$2"* ]] && ! grep -qE '^gh api -X (PUT|POST)' "$LOG"; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi
}
for who in mark merge preflight; do
  gs_run "$who" 7 "" "STUB_ISSUE_LABELS=playtest-feedback
needs-signoff"
  so_refused "$who: a PR that closes a needs-signoff issue is refused" "closes #12, which is labelled 'needs-signoff'"
  printed "$who: says what to do about a needs-signoff issue" "swap the label for 'signed-off'"
  gs_run "$who" 7 "" "STUB_ISSUE_LABELS=playtest-feedback
signed-off"
  exited "$who: a PR that closes a signed-off issue passes" 0
  count "$who: reads the labels of the closing issue" "^gh api repos/pkeppeler/deepcharter/issues/12/labels?per_page=100 " 1
  gs_run "$who" 7 "" STUB_ISSUE_LABELS_FAIL=1
  so_refused "$who: issue labels that cannot be read are refused" "could not read the labels of issue #12"
done
gs_run mark 7 "" "STUB_LABELS=signed-off" "STUB_ISSUE_LABELS=needs-signoff"
so_refused "mark: a signed-off label on the PR does not stand for the issue's" "labelled 'needs-signoff'"
run_check STUB_ISSUE_LABELS=needs-signoff
exited "check refuses a needs-signoff issue" 1
# merge-pr.sh calls the lib's steps one at a time, interleaved with its other checks, and mark calls them through
# check_pr_body_and_labels, its loads and then PR_BODY_CHECKS: the two lists must hold the same steps.
lib=$tools/lib/pr-body-checks.sh
wrapped=$(sed -n '/^check_pr_body_and_labels() {$/,/^}$/p' "$lib" | sed -n 's/^  \(load_[a-z_]*\)$/\1/p'
  sed -n '/^PR_BODY_CHECKS=(/,/)$/p' "$lib" | grep -oE 'check_[a-z_]+')
# check_ci_gate and check_client_suite_ran are the CI half (tools/lib/ci-gate.sh), which mark never runs.
called=$(grep -oE '^(check|load)_[a-z_]+' "$script" | grep -vE '^check_(ci_gate|client_suite_ran)$' || true)
[[ -n $wrapped ]] || { echo "cannot read check_pr_body_and_labels from $lib" >&2; exit 1; }
if [[ $(sort <<<"$wrapped") == "$(sort -u <<<"$called")" ]]; then
  pass "merge-pr.sh and check_pr_body_and_labels call the same steps"
else
  fail "keep the two lists in step: check_pr_body_and_labels calls [$(tr '\n' ' ' <<<"$wrapped")] but merge-pr.sh calls [$(sort -u <<<"$called" | tr '\n' ' ')]"
fi

# mark runs the merge gate's closing-reference, demo and map checks (tools/lib/pr-body-checks.sh), and never waits for CI.
SCRIPT=$mark run_script STUB_SHA=def456 STUB_REMOTE_SHA=abc123
exited "mark refuses a head that lags the pushed branch" 1
printed "mark names both shas and the fix" "head def456 on GitHub but origin/12-some-slug is at abc123 (wait and retry)"
not_logged "mark stale head refused before commenting" "^gh api -X POST"
SCRIPT=$mark run_script STUB_REMOTE_SHA=
exited "mark refuses a branch missing on origin" 1
printed "mark names the missing branch" "origin has no branch 12-some-slug"
SCRIPT=$mark run_script STUB_LSREMOTE_FAIL=1
exited "mark refuses when origin is unreadable" 1
printed "mark names the unreadable origin" "could not read origin/12-some-slug"
SCRIPT=$mark run_script
logged "mark reads the branch tip" "git ls-remote origin refs/heads/12-some-slug"
SCRIPT=$mark run_script "STUB_BODY=nothing closes"
exited "mark refuses a body with no closing reference" 1
printed "mark names the closing fix" "has no closing reference (put 'Closes #12' in the body)"
not_logged "mark refused before writing anything" "^gh api -X POST"
SCRIPT=$mark run_script STUB_FILES="$(files modified:src/main/A.java)" STUB_LABELS=infra
exited "mark refuses an in-game PR with no demo" 1
printed "mark names the demo fix" "changes in-game code (src/main/A.java) with no demo"
SCRIPT=$mark run_script STUB_LABELS=gameplay STUB_BODY="Closes #12"
exited "mark refuses a gameplay PR with no map change line" 1
printed "mark names the map fix" "No map change: <reason>"
SCRIPT=$mark run_script STUB_LABELS=gameplay STUB_BODY="Closes #12
No map change: tooling only"
exited "mark passes a gameplay PR with a map change line" 0
SCRIPT=$mark run_script STUB_MAP_STALE="$(printf 'n1\tplanned\t#12')"
exited "mark refuses a stale map node" 1
printed "mark names the stale node" "the node is still planned"
SCRIPT=$mark run_script
not_logged "mark does not wait for CI" "check-runs"
SCRIPT=$mark run_script STUB_ORIGIN=git@github.com:someone/else.git
exited "mark refuses wrong origin" 1
not_logged "mark wrong origin calls no gh" "^gh"
reset
rc=0
out=$(PATH="$work/bin:$PATH" bash "$mark" "7 --x" 2>&1) || rc=$?
exited "mark rejects bad argument" 2
not_logged "mark bad argument calls no gh" "^gh"

finish
