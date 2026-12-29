#!/usr/bin/env bash
# Tests check_cost_pair (tools/lib/pr-body-checks.sh) from 300 files after the measured sha on, where GitHub's compare lists no more
# and the names come from git too (#2797). Real git, with only gh stubbed: an origin with refs/pull/7/head, whose compare
# lists 300 names that are not the worldgen path unless a case says so. merge-pr-lines.test.sh has the shorter lists.
# Usage: tools/tests/cost-long-list.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"
# shellcheck source=lib/merge-pr-stubs.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/merge-pr-stubs.sh"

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
# long_head [command...]: a PR head 305 files past the measured commit (or past $long_from), one of them not
# ASCII, with the command run in its tree.
long_head() {
  local n
  long_git checkout -q -B pr "${long_from-$long_measured}"
  mkdir -p "$long/docs"
  for n in {1..304} é; do echo "$n" >"$long/docs/$n.md"; done
  [[ $# -eq 0 ]] || (cd "$long" && "$@")
  long_git add -A && long_git commit -qm later && long_git push -qf origin pr:refs/pull/7/head
  long_sha=$(long_git rev-parse HEAD)
}
# long_gate [VAR=value ...]: check_cost_pair in $long on the PR at $long_sha, measured at $long_measured, or with the body
# $long_body and the worldgen file $long_file; sets rc and out.
long_gate() {
  rc=0
  # shellcheck disable=SC2034 # the sourced lib reads them
  out=$(
    cd "$long"
    export STUB_COMPARE_FILES="${long_listed-$(seq -s ' ' 300)}" ${1+"$@"}
    repo=pkeppeler/deepcharter
    # shellcheck source=/dev/null
    source "$tools/lib/pr-body-checks.sh"
    pr=7 COST_PAIR_FIRST_PR=1 sha=$long_sha pr_files="modified"$'\t'"${long_file-$wg_dir/x.json}"$'\t'
    body=${long_body-"Cost pair (${long_measured:0:12}): every band within, 10 pairs against 3310c5fe73a3"}
    PATH="$work/gh-only:$PATH" check_cost_pair 2>&1
  ) || rc=$?
}
refused() { # refused <name> <part of the reason>
  if [[ $rc -eq 1 && $out == *"$2"* ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi
}
allowed() { if [[ $rc -eq 0 ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi; }
long_unlisted="git could not list them whole"
long_unresolved="git here does not read that sha as one commit"

long_head
long_gate
allowed "no worldgen path among 305 files keeps the measurement"
long_gate STUB_COMPARE=diverged
refused "a sha that is not an ancestor of the head is refused" "not an ancestor of the head"
long_gate STUB_COMPARE_FAIL=1
refused "an unreadable compare is refused" "could not be verified"
# A clone without the PR's commits gets them from origin; when origin cannot be read, the line is refused.
git clone -q --single-branch --branch main "file://$work/long.git" "$work/fresh"
long=$work/fresh long_gate
allowed "a clone without the PR's commits fetches them"
git clone -q --single-branch --branch main "file://$work/long.git" "$work/cut-off"
git -C "$work/cut-off" remote set-url origin "$work/gone.git"
long=$work/cut-off long_gate
refused "commits that cannot be fetched are refused" "$long_unresolved"
long_sha=$(printf 'f%.0s' {1..40}) long_gate
refused "a head git does not have is refused" "$long_unlisted"
# shellcheck disable=SC2329 # check_cost_pair calls it
git() { # a diff that fails midway
  [[ $* != *" diff "* ]] || { echo docs/1.md; return 128; }
  command git "$@"
}
long_gate
unset -f git
refused "a list git broke off is refused" "$long_unlisted"
long_sha=$long_measured long_gate
refused "an empty list is refused" "$long_unlisted"
long_listed="$(seq -s ' ' 299) $wg_dir/y.json" long_gate
refused "a worldgen path only GitHub lists is refused" "the worldgen path $wg_dir/y.json changed after it"
long_docs=$long_sha

touch_last() { echo '{"b": 2}' >"$wg_dir/y.json"; }
long_head touch_last
if [[ $(long_git diff --name-only "$long_measured" "$long_sha" | tail -1) == "$wg_dir/y.json" ]]; then
  pass "the worldgen path is the last one"
else
  fail "the worldgen path is the last one"
fi
long_gate
refused "a worldgen change that is the last file is refused" "the worldgen path $wg_dir/y.json changed after it"
long_git replace "$long_sha" "$long_docs"
long_gate
long_git replace -d "$long_sha" >/dev/null
refused "a local git replace hides no worldgen change" "the worldgen path $wg_dir/y.json changed after it"
long_git config diff.relative true
long=$long/docs long_gate
long_git config --unset diff.relative
refused "diff.relative in a subdirectory hides no worldgen change" "the worldgen path $wg_dir/y.json changed after it"
# A tag on origin named like the short sha, on a later worldgen commit: the gate's own fetch brings it into a fresh clone.
long_git checkout -q --detach "$long_measured"
(cd "$long" && touch_last)
long_git commit -qam "a worldgen change after the measurement"
long_from=$(long_git rev-parse HEAD) long_head
long_git push -q origin "$long_sha~1:refs/tags/${long_measured:0:12}"
git clone -q --single-branch --no-tags --branch main "file://$work/long.git" "$work/tagged"
git -C "$work/tagged" config --unset remote.origin.tagOpt
long=$work/tagged long_gate
if [[ -n $(git -C "$work/tagged" tag) ]]; then pass "the gate's fetch brings the tag"; else fail "the gate's fetch brings the tag"; fi
refused "a tag named like the short sha is not taken for it" "$long_unresolved"
long_git push -q origin ":refs/tags/${long_measured:0:12}"
long_head git mv "$wg_dir/y.json" docs/y.json
long_gate
refused "a worldgen file moved away is refused" "the worldgen path $wg_dir/y.json changed after it"
long_head git rm -q "$wg_dir/y.json"
long_gate
refused "a deleted worldgen file is refused" "the worldgen path $wg_dir/y.json changed after it"
long_head touch "$wg_dir/a\"b.json"
long_gate
refused "a name git quotes, which no glob matches, is refused" "a name git quotes"
reword() { sed -i.bak 's/the rows/how many rows/' "$wg_java" && rm "$wg_java.bak"; }
long_head reword
long_gate
allowed "a comment-only worldgen change keeps the measurement"
# The older git calls of the check, which judge whether the PR owes a line at all, follow no replacement either (#2805): a head
# that changes code, replaced here by one that only rewords a comment.
recode() { sed -i.bak 's/rows = 1/rows = 2/' "$wg_java" && rm "$wg_java.bak"; }
long_from=origin/main long_head reword
reworded=$long_sha
long_from=origin/main long_head recode
long_body='' long_file=$wg_java long_gate
refused "a worldgen code change with no line is refused" "its body has no 'Cost pair"
long_git replace "$long_sha" "$reworded"
long_body='' long_file=$wg_java long_gate
long_git replace -d "$long_sha" >/dev/null
refused "a local git replace does not free a worldgen PR of its line" "its body has no 'Cost pair"
# The bands are still checked: a commit that has tools/cost_reach.py prints them.
long_git checkout -q --detach "$long_measured"
echo "# the tool" >"$long/tools/cost_reach.py"
long_git add -A && long_git commit -qm "with the tool"
long_measured=$(long_git rev-parse HEAD)
long_head
long_gate
refused "a line that does not cover the bands is refused" "names no bands"

finish
