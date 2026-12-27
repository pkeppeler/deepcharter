#!/usr/bin/env bash
# Tests tools/merge-pr.sh and tools/mark-review-passed.sh with stub gh/git/uv executables on PATH: the state, the closing set,
# ADR numbers, the demo, client-suite and map gates, the required checks, the stale base and the tiers.
# Usage: tools/tests/merge-pr.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"
# shellcheck source=lib/merge-pr-stubs.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/merge-pr-stubs.sh"

# --- the production jq filters over recorded REST responses ---
# STUB_FIXTURE_PR / STUB_FIXTURE_COMMENTS: the stub evaluates the script's own --jq on a file from
# tools/tests/fixtures/gh-rest (README.md there says which files are recorded and which hand-edited). Needs jq.
if gh_fixture_available; then
  open_pr=$FIXTURES/pulls-open.json
  fx_sha=$(jq -r .head.sha "$FIXTURES/pulls-merged.json")
  fx_pr() { echo "STUB_FIXTURE_PR=$FIXTURES/$1"; }
  fx_comments() { echo "STUB_FIXTURE_COMMENTS=$FIXTURES/$1"; }
  refusal "fixture: a recorded merged PR is MERGED" "(state: MERGED)" "$(fx_pr pulls-merged.json)"
  refusal "fixture: a recorded open PR passes the state read" "lacks the review-passed label" "$(fx_pr pulls-open.json)"
  reviewed=pulls-open-reviewed
  refusal "fixture: mergeable null is UNKNOWN" "(mergeable: UNKNOWN)" "$(fx_pr $reviewed.mergeable-null.hand-edited.json)" \
    "$(fx_comments issue-comments.json)" "STUB_SHA=$fx_sha"
  refusal "fixture: mergeable false is CONFLICTING" "(mergeable: CONFLICTING)" "$(fx_pr $reviewed.mergeable-false.hand-edited.json)" \
    "$(fx_comments issue-comments.json)" "STUB_SHA=$fx_sha"
  refusal "fixture: a foreign login's review-passed comment does not count" "has no 'review-passed $fx_sha' comment" \
    "$(fx_pr $reviewed.hand-edited.json)" "$(fx_comments issue-comments.foreign-login.hand-edited.json)" "STUB_SHA=$fx_sha"
  run_script "$(fx_pr $reviewed.hand-edited.json)" "$(fx_comments issue-comments.json)" "STUB_SHA=$fx_sha"
  exited "fixture: the recorded comment with its proxy footer passes the gate" 0
  fx_title=$(jq -r .title "$open_pr")
  fx_body_first=$(jq -r '.body | split("\n")[0]' "$open_pr")
  logged "fixture: the merge is pinned to the recorded head sha and sends its title and the body's first line" \
    "gh api -X PUT repos/pkeppeler/deepcharter/pulls/7/merge -f merge_method=squash -f sha=$fx_sha -f commit_title=$fx_title (#7) -f commit_message=$fx_body_first"
  open_sha=$(jq -r .head.sha "$open_pr")
  SCRIPT=$mark run_script "$(fx_pr pulls-open.json)" "STUB_SHA=$open_sha"
  exited "fixture: mark reads the head sha and ref from the recorded PR" 0
  logged "fixture: mark comments on the recorded head sha" "gh api -X POST repos/pkeppeler/deepcharter/issues/7/comments -f body=review-passed $open_sha"
else
  echo "SKIP fixture cases (no jq: tools/tests/lib/gh-fixture.sh needs it; CI runs them)"
fi

refusal "closed PR" "REFUSED: PR #7 is not open" STUB_STATE=CLOSED
refusal "merged PR" "REFUSED: PR #7 is not open" STUB_STATE=MERGED
refusal "draft PR" "REFUSED: PR #7 is a draft" STUB_DRAFT=true
# Closing set: REST has no closingIssuesReferences, so the gate reads the body for closing keywords
# (STUB_BODY in the stub). It must be exactly {this repo's branch issue}. The default stub is branch
# 12-some-slug with the body "Closes #12".
mismatch="but branch 12-some-slug is for issue #12 only"
me=pkeppeler/deepcharter
refusal "closes another issue" "$mismatch" "STUB_BODY=Closes #13"
refusal "no closing reference" "has no closing reference (put 'Closes #12' in the body)" "STUB_BODY=No keyword here, see #12."
refusal "closing set changes before the merge" "closing set changed during the gate (was #12, now #12 #13); re-run" \
  "STUB_BODY_LATER=Closes #12${nl}Closes #13"
refusal "closing set emptied before the merge" "closing set changed during the gate (was #12, now empty)" STUB_BODY_LATER=
refusal "closes branch issue and another" "closes #12 #13 but branch 12-some-slug is for issue #12 only (the closing set must be exactly {#12}): mention any other issue in prose, not after a closing keyword, and close it by hand after the merge" \
  "STUB_BODY=Closes #12${nl}Closes #13"
refusal "closes two others" "closes #13 #14 but" "STUB_BODY=Closes #13${nl}Closes #14"
refusal "closes the same number in another repo" "closes owner/repo#12 but" "STUB_BODY=Closes owner/repo#12"
refusal "closes branch issue and another repo's" "closes #12 owner/repo#54 but" "STUB_BODY=Closes #12${nl}Closes owner/repo#54"
refusal "closing references unreadable" "has no readable closing references" STUB_BODY_FAIL_AT=2
refusal "body unreadable" "has no readable body" STUB_BODY_FAIL_AT=1
# GitHub closes only for a PR into the default branch.
refusal "base other than main" "REFUSED: PR #7 targets 'release', not main" STUB_BASE=release
refusal "base unreadable" "has no readable base branch" STUB_BASE_FAIL=1
refusal "branch without issue number" "has head branch 'main-fix', not <issue>-<slug>" STUB_BRANCH=main-fix
refusal "branch number without slug" "not <issue>-<slug>" STUB_BRANCH=12
# A Renovate branch names the replacement-PR route: Renovate rewrites its own body, so the gate
# cannot hold on it (#758).
refusal "renovate branch names the replacement route" "push Renovate's commits to <issue>-<slug>" STUB_BRANCH=renovate/foo-1.x
# GitHub's keywords, in any case, with an optional colon, and the issue URL form, all count.
for body in "Fixes #12" "resolved #12" "CLOSED: #12" "Closes https://github.com/$me/issues/12" "Closes $me#12" "Summary${nl}${nl}Resolves #12${nl}${nl}More text."; do
  run_script "STUB_BODY=$body"
  exited "closing form [${body//$'\n'/ }] merges" 0
done
# GitHub links nothing from code or comments, so the gate reads none.
refusal "keyword in a fenced block does not count" "has no closing reference" "STUB_BODY=\`\`\`${nl}Closes #12${nl}\`\`\`"
refusal "keyword in an HTML comment does not count" "has no closing reference" "STUB_BODY=<!-- Closes #12 -->"
# A bare '#N' with no keyword is not a closing reference.
refusal "issue number without a keyword does not count" "has no closing reference" "STUB_BODY=Part of #12"
# Known limit of reading the body ourselves: prose such as "the same fix #252 verified" holds a keyword.
refusal "keyword in prose counts as a closing reference" "closes #12 #252 but" \
  "STUB_BODY=Closes #12${nl}Uses the same fix #252 verified."
logged "closing references read from the PR body" 'gh api repos/pkeppeler/deepcharter/pulls/7 --jq .body // ""'
run_script
exited "matching closing reference is merged" 0
logged "matching close merge invocation" "$merge_line"
count "merge sends the title and body from the PR" "^gh api -X PUT .*commit_title=A title (#7) -f commit_message=Closes #12\$" 1

# REST mappings: state is open/closed plus a merged flag, and mergeable null means GitHub is still computing it.
refusal "closed PR is reported with its state" "(state: CLOSED)" STUB_STATE=CLOSED
refusal "merged PR is detected from the merged flag" "(state: MERGED)" STUB_STATE=MERGED
refusal "mergeable null is the UNKNOWN wait path" "is not mergeable (mergeable: UNKNOWN)" STUB_MERGEABLE=null
refusal "mergeable false is a conflict" "(mergeable: CONFLICTING); merge origin/main into the branch" STUB_MERGEABLE=false
refusal "stale-base refusal carries the stable marker" "[stale-base]" "STUB_MERGED_MAIN=$OLD_MAIN" STUB_DIFF=src/A.java

# ADR numbers: a PR may not ADD docs/adr/NNNN-*.md when NNNN is already on
# origin/main (any slug). Main's default ADRs are 0007 and 0018; next free is 0019.
adr_msg="adds docs/adr/0007-new-slug.md but ADR 0007 already exists on origin/main (docs/adr/0007-seven.md); the next free number is 0019"
refusal "ADR number clash" "$adr_msg" "STUB_FILES=$(files added:docs/adr/0007-new-slug.md)"
refusal "ADR clash beside other files" "ADR 0007 already exists" \
  "STUB_FILES=$(files modified:README.md added:docs/adr/0007-new-slug.md)"
refusal "ADR rename to a number held by a different ADR" "ADR 0007 already exists" \
  "STUB_FILES=$(files renamed:docs/adr/0007-new-slug.md:docs/adr/0018-eighteen.md)"
refusal "two added ADRs with one new number" "adds docs/adr/0019-b.md but also adds docs/adr/0019-a.md with ADR 0019" \
  "STUB_FILES=$(files added:docs/adr/0019-a.md added:docs/adr/0019-b.md)"
run_script "STUB_FILES=$(files renamed:docs/adr/0018-renamed.md:docs/adr/0018-eighteen.md)"
exited "same-number ADR rename merges" 0
run_script "STUB_FILES=$(files removed:docs/adr/0018-eighteen.md added:docs/adr/0018-new.md)"
exited "removed ADR and added ADR of the same number merges" 0
refusal "next free number counts the PR's own ADRs" "the next free number is 0021" \
  "STUB_FILES=$(files added:docs/adr/0020-mine.md added:docs/adr/0007-new-slug.md)"
refusal "ADR file list unreadable" "could not read its changed files: gh exited nonzero with no error text" \
  STUB_FILES_FAILS=1 STUB_FILES_ERR=
refusal "changed files failing on a later page refuse" "could not read its changed files: gh: Server Error (HTTP 500)" \
  STUB_FILES_FAILS=3 "STUB_FILES_PAGE1=$(files modified:docs/a.md)" "STUB_FILES_ERR=gh: Server Error (HTTP 500)"
run_script STUB_FILES_FAILS=1 "STUB_FILES=$(files modified:docs/a.md modified:src/main/java/A.java)"
printed "changed files read after a 502 decide on the full list" "changes in-game code (src/main/java/A.java) with no demo"
count "the failed changed-files listing was read again" "/pulls/7/files" 2
refusal "origin/main fetch fails" "could not read origin/main (fetch failed)" STUB_FETCH_FAIL=1
refusal "origin/main ADR list unreadable" "could not read the ADR list on origin/main" STUB_MAIN_ADRS_FAIL=1
refusal "origin/main ADR list empty" "could not read the ADR list on origin/main" STUB_MAIN_ADRS=
run_script "STUB_FILES=$(files added:docs/adr/0019-free.md)"
exited "new ADR with a free number merges" 0
merged_via_rest "ADR merge invocation"
logged "ADR list read from origin/main" "git ls-tree --name-only origin/main docs/adr/"
run_script "STUB_FILES=$(files added:README.md modified:tools/merge-pr.sh)"
exited "PR with no ADR merges" 0
run_script STUB_FILES=
exited "PR with no files merges" 0
run_script "STUB_FILES=$(files added:docs/adr/README.md added:docs/adr/0007-seven.md.bak added:docs/adr/sub/0007-x.md)"
exited "non-ADR files under docs/adr merge" 0
run_script "STUB_FILES=$(files modified:docs/adr/0007-seven.md removed:docs/adr/0018-eighteen.md)"
exited "PR modifying or removing an existing ADR merges" 0

# Demo gate: in-game code (src/main/, src/client/, src/lang/) needs the `demo` label plus an
# embedded pr-media/7/ image, or the `no-demo` label plus a `No demo:` line.
# Embedded pr-media needs the `demo` label. Default labels: infra, review-passed.
game=$(files modified:src/main/java/Foo.java)
gif="Closes #12${nl}![demo](https://github.com/pkeppeler/deepcharter/blob/pr-media/7/run.gif?raw=true)"
png="Closes #12${nl}![shot](https://github.com/pkeppeler/deepcharter/blob/pr-media/7/shot.png?raw=true)"
demo_labels="infra${nl}review-passed${nl}demo"
refusal "in-game change with no demo" "changes in-game code (src/main/java/Foo.java) with no demo" "STUB_FILES=$game"
refusal "refusal names the recorder" "tools/record-evidence.sh" "STUB_FILES=$game"
refusal "refusal names the no-demo fix" "label it 'no-demo' and add a body line 'No demo: <reason>'" "STUB_FILES=$game"
refusal "client change with no demo" "changes in-game code (src/client/java/Bar.java)" \
  "STUB_FILES=$(files modified:README.md added:src/client/java/Bar.java)"
refusal "assets change with no demo" "changes in-game code (src/main/resources/assets/x/lang/en_us.json)" \
  "STUB_FILES=$(files modified:src/main/resources/assets/x/lang/en_us.json)"
refusal "lang fragment change with no demo" "changes in-game code (src/lang/en_us/x.json)" \
  "STUB_FILES=$(files modified:src/lang/en_us/x.json)"
refusal "no-demo reason empty under CRLF" "no 'No demo: <reason>' line" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" \
  "STUB_BODY=Closes #12"$'\r'"${nl}No demo:"$'\r'
refusal "rename out of in-game code with no demo" "changes in-game code" \
  "STUB_FILES=$(files renamed:docs/Foo.java:src/main/java/Foo.java)"
refusal "demo label without media" "label but its body embeds no pr-media/7/" "STUB_FILES=$game" "STUB_LABELS=$demo_labels"
refusal "demo label with other PR's media" "embeds no pr-media/7/" "STUB_FILES=$game" "STUB_LABELS=$demo_labels" \
  "STUB_BODY=Closes #12${nl}pr-media/8/run.gif"
refusal "demo label with non-image media" "embeds no pr-media/7/" "STUB_FILES=$game" "STUB_LABELS=$demo_labels" \
  "STUB_BODY=Closes #12${nl}pr-media/7/run.mp4"
refusal "no-demo label without a reason line" "no 'No demo: <reason>' line" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels"
refusal "no-demo reason line is empty" "no 'No demo: <reason>' line" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" \
  "STUB_BODY=Closes #12${nl}No demo:   "
refusal "no-demo reason not at line start" "no 'No demo: <reason>' line" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" \
  "STUB_BODY=Closes #12${nl}- No demo: tooling only"
refusal "both demo and no-demo labels" "both the 'demo' and 'no-demo' labels" "STUB_FILES=$game" \
  "STUB_LABELS=$demo_labels${nl}no-demo" "STUB_BODY=$gif${nl}No demo: x"
refusal "media without the demo label" "links or embeds pr-media media but lacks the 'demo' label" "STUB_BODY=$gif"
refusal "media without the demo label on in-game change" "links or embeds pr-media media but lacks the 'demo' label" \
  "STUB_BODY=$png" "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels"
refusal "demo label lookalike does not count" "with no demo" "STUB_FILES=$game" "STUB_LABELS=infra${nl}review-passed${nl}demos"
refusal "labels unreadable" "has no readable labels" "STUB_FILES=$game" STUB_LABELS_FAIL=1
run_script "STUB_FILES=$game" "STUB_LABELS=$demo_labels" "STUB_BODY=$gif"
exited "in-game change with demo label and gif merges" 0
merged_via_rest "demo merge invocation"
run_script "STUB_FILES=$game" "STUB_LABELS=$demo_labels" "STUB_BODY=$png"
exited "in-game change with demo label and png merges" 0
run_script "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" "STUB_BODY=Closes #12${nl}No demo: logic only, nothing visible."
exited "in-game change with no-demo reason merges" 0
run_script "STUB_FILES=$game" "STUB_LABELS=$nodemo_labels" "STUB_BODY=Closes #12"$'\r'"${nl}No demo: logic only"$'\r'
exited "no-demo reason line with CRLF merges" 0
run_script "STUB_FILES=$(files modified:src/client/java/Bar.java)" "STUB_LABELS=$demo_labels" "STUB_BODY=$gif"
exited "client change with demo merges" 0
run_script "STUB_LABELS=$demo_labels" "STUB_BODY=$gif"
exited "non-game PR with demo label and media merges" 0
run_script "STUB_FILES=$(files modified:tools/merge-pr.sh added:src/test/java/T.java added:src/mainly/x.java)"
exited "non-game files need no demo" 0

# Client-suite gate: when the changed paths (a rename's old path too) or the `gameplay` label make
# tools/ci-client-needed.sh print true, `client-gametest` needs a non-skipped passing run on the head sha.
client_msg="changes game code or is labelled gameplay but has no passing client-gametest run"
cg_labels="infra${nl}review-passed${nl}no-demo"
cg_body="Closes #12${nl}No demo: x"
# client_args <runs> <files> [labels]: the STUB_* arguments shared by the client-gate cases.
client_args() { client_vars=("STUB_RUNS=$1" "STUB_FILES=$2" "STUB_LABELS=${3-$cg_labels}" "STUB_BODY=$cg_body"); }
docs_files=$(files modified:README.md added:tools/x.sh)
client_args "$(runs "${required_pass_specs[@]}")" "$game"
refusal "game path, no client run" "$client_msg" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:skipped)" "$game"
refusal "game path, client run only skipped" "$client_msg" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:failure)" "$game"
refusal "game path, client run failed" "client-gametest (newest non-skipped run: failure)" "${client_vars[@]}"
# A failed shard refuses by name, even when the aggregate is absent or passed.
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:failure")" "$game"
refusal "game path, one shard failed" "client-gametest-shard 2 (newest non-skipped run: failure)" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:cancelled")" "$game"
refusal "game path, one shard cancelled, no aggregate" "client-gametest-shard 2 (newest non-skipped run: cancelled)" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:in_progress")" "$game"
refusal "game path, one shard still running" "client-gametest-shard 2 (newest non-skipped run: in_progress)" "${client_vars[@]}"
# [client-only] (#1451; conditions in merge-pr.sh's header).
# client_only <name> <expect: yes|no> <runs>: refuses either way; the marker is there exactly when expected.
client_only() {
  client_args "$3" "$game"
  run_script "${client_vars[@]}"
  if [[ $rc -ne 0 && $out == *"REFUSED:"* && ( ($2 == yes && $out == *"[client-only]"*) || ($2 == no && $out != *"[client-only]"*) ) ]]; then
    pass "$1"
  else
    fail "$1 (rc=$rc out=$out)"
  fi
}
client_only "client-only: a failed shard and aggregate carry the marker" yes \
  "$(runs "${required_pass_specs[@]}" client-gametest:3:failure "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:failure")"
printed "client-only: the refusal still names the first failed check" "not passing: client-gametest (newest non-skipped run: failure)"
printed "client-only: the refusal says to re-run the whole run" "re-run the whole Client tests run"
client_only "client-only: a timed-out shard carries the marker" yes \
  "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:5:timed_out")"
client_only "client-only: a cancelled aggregate carries the marker" yes "$(runs "${required_pass_specs[@]}" client-gametest:3:cancelled)"
client_only "client-only: a shard still running has no marker" no \
  "$(runs "${required_pass_specs[@]}" client-gametest:3:failure "client-gametest-shard 2:6:in_progress")"
client_only "client-only: a failed build beside a failed shard has no marker" no \
  "$(runs build:2:failure tool-tests:2:success client-gametest:3:failure "client-gametest-shard 1:5:failure")"
printed "client-only: a failed build is named" "not passing: build (newest non-skipped run: failure)"
client_only "client-only: failed tool-tests beside a failed aggregate has no marker" no \
  "$(runs build:2:success tool-tests:2:failure client-gametest:3:failure)"
client_only "client-only: a skipped required check beside a failed aggregate has no marker" no \
  "$(runs build:2:success tool-tests:2:skipped client-gametest:3:failure)"
client_only "client-only: another failed check beside a failed shard has no marker" no \
  "$(runs "${required_pass_specs[@]}" lint:4:failure "client-gametest-shard 1:5:failure")"
client_only "client-only: a failed stalls job beside a failed shard does not hide the marker" yes \
  "$(runs "${required_pass_specs[@]}" client-gametest:3:failure "client-gametest-shard 1:5:failure" client-gametest-stalls:6:failure)"
client_only "client-only: a lookalike name has no marker" no \
  "$(runs "${required_pass_specs[@]}" client-gametest-extra:4:failure)"
# Only the shard template is dropped: another template-named check that failed still refuses.
# shellcheck disable=SC2016 # a literal template, not an expansion
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}" 'other-job ${{ matrix.x }}:7:failure')" "$game"
# shellcheck disable=SC2016 # a literal template, not an expansion
refusal "game path, a different template-named check failed" 'other-job ${{ matrix.x }} (newest non-skipped run: failure)' "${client_vars[@]}"
# A cancelled matrix job that never started keeps its template name; it must not refuse a passing suite.
# shellcheck disable=SC2016 # a literal template, not an expansion
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}" 'client-gametest-shard ${{ matrix.shard }}:7:cancelled')" "$game"
run_script "${client_vars[@]}"
exited "game path, passing shards beside a never-started cancelled matrix job merges" 0
# A stalled shard's second try runs under the first one's name in the same run (#2670, ADR 0303): its pass takes the place of the red one.
for first in failure cancelled; do
  client_args "$(runs "${required_pass_specs[@]}" client-gametest:9:success "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:$first" \
    client-gametest-stalls:7:success "client-gametest-shard 2:8:success")" "$game"
  run_script "${client_vars[@]}"
  exited "game path, a stalled shard ($first) whose second try passed merges" 0
  client_args "$(runs "${required_pass_specs[@]}" client-gametest:9:failure "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:$first" \
    client-gametest-stalls:7:success "client-gametest-shard 2:8:failure")" "$game"
  refusal "game path, a stalled shard ($first) whose second try failed" "[client-only]" "${client_vars[@]}"
done
# A red stalls job of the first attempt does not outlive a green re-run of the whole run, which skips it.
client_args "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:4:failure" client-gametest-stalls:5:failure client-gametest:6:failure \
  "client-gametest-shard 1:7:success" client-gametest-stalls:8:skipped client-gametest:9:success)" "$game"
run_script "${client_vars[@]}"
exited "game path, a green re-run after a red stalls job merges" 0
# A PR-tier run can select no client class: no shard runs, and the aggregate's notice is the record.
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success)" "$game"
run_check STUB_TIER_3=pr "${client_vars[@]}"
exited "game path, a PR-tier aggregate with no shard passes --check" 0
logged "shardless client-gametest run's annotations read" "gh api repos/pkeppeler/deepcharter/check-runs/3/annotations?per_page=100 --paginate --jq .[] | select(.title == \"merged-main\") | .message"
refusal "aggregate passed, no shard and no notice" "client-gametest run 3 recorded no merged main sha" STUB_TIER_3=pr "STUB_MERGED_MAIN_3=" "${client_vars[@]}"
refusal "shardless aggregate merged an older main" "client-gametest run 3 merged main" STUB_TIER_3=pr "STUB_MERGED_MAIN_3=$OLD_MAIN" "STUB_DIFF=src/A.java" "${client_vars[@]}"
refusal "a PR-tier aggregate with no shard is not landable" "[pr-tier]" STUB_TIER_3=pr "${client_vars[@]}"
refusal "a full-tier aggregate with no shard run" "client-gametest passed but no client-gametest-shard run did" "${client_vars[@]}"
# A passing shard's own notice is read, so the aggregate's is not.
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}")" "$game"
run_script "STUB_MERGED_MAIN_3=$OLD_MAIN" "STUB_DIFF=src/A.java" "${client_vars[@]}"
exited "aggregate with a notice plus passing shards merges on the shards' notices" 0
# A never-started template shard is no passing shard.
# shellcheck disable=SC2016 # a literal template, not an expansion
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success 'client-gametest-shard ${{ matrix.shard }}:7:cancelled')" "$game"
refusal "aggregate with a notice beside only a template shard" "client-gametest passed but no client-gametest-shard run did" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success "client-gametest-shard 1:5:failure")" "$game"
refusal "aggregate with a notice beside a failed shard" "client-gametest-shard 1 (newest non-skipped run: failure)" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:success "client-gametest-shard 1:5:skipped")" "$game"
refusal "aggregate with a notice beside only a skipped shard" "client-gametest passed but no client-gametest-shard run did" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" "client-gametest-shard 1:5:success" "client-gametest-shard 2:6:success")" "$game"
refusal "game path, shards passed but the aggregate never ran" "$client_msg" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}" client-gametest:4:skipped)" "$game"
run_script "${client_vars[@]}"
exited "game path, client passed then skipped later merges" 0
client_args "$(runs "${required_pass_specs[@]}" client-gametest:3:skipped "client-gametest-shard 1:5:skipped")" "$docs_files"
run_script "${client_vars[@]}"
exited "docs/tools-only, client skipped merges" 0
client_args "$(runs "${required_pass_specs[@]}")" "$docs_files"
run_script "${client_vars[@]}"
exited "docs/tools-only, no client run merges" 0
client_args "$(runs "${required_pass_specs[@]}" "${cg_pass_specs[@]}")" "$(files modified:README.md)" "$cg_labels${nl}gameplay"
run_script "${client_vars[@]}" "STUB_BODY=$cg_body${nl}No map change: x"
exited "gameplay label, client passed merges" 0
client_args "$(runs "${required_pass_specs[@]}")" "$(files modified:README.md)" "$cg_labels${nl}gameplay"
refusal "gameplay label, no client run" "$client_msg" "${client_vars[@]}" "STUB_BODY=$cg_body${nl}No map change: x"
client_args "$(runs "${required_pass_specs[@]}")" "$(files renamed:docs/Foo.java:src/main/java/Foo.java)"
refusal "rename into game path, no client run" "$client_msg" "${client_vars[@]}"
client_args "$(runs "${required_pass_specs[@]}")" "$(files renamed:docs/Foo.java:src/main/java/Foo.java | awk -F'\t' -v OFS='\t' '{print $1, $3, $2}')"
refusal "rename out of game path, no client run" "$client_msg" "${client_vars[@]}"

# Map gate (#510): a `gameplay` PR must change docs/feature-map/map.json or carry a `No map change: <reason>` body line.
gameplay_labels="infra${nl}review-passed${nl}gameplay"
refusal "gameplay PR with no map change" "does not change docs/feature-map/map.json" "STUB_LABELS=$gameplay_labels"
refusal "refusal names the skill and the escape" "or add a body line 'No map change: <reason>'" "STUB_LABELS=$gameplay_labels"
refusal "generated map files alone are not a map change" "does not change docs/feature-map/map.json" "STUB_LABELS=$gameplay_labels" \
  "STUB_FILES=$(files modified:docs/FEATURE-MAP.md modified:docs/feature-map/index.html)"
refusal "no-map-change reason empty" "does not change docs/feature-map/map.json" "STUB_LABELS=$gameplay_labels" "STUB_BODY=Closes #12${nl}No map change:   "
refusal "no-map-change reason not at line start" "does not change docs/feature-map/map.json" "STUB_LABELS=$gameplay_labels" \
  "STUB_BODY=Closes #12${nl}- No map change: tooling only"
run_script "STUB_LABELS=$gameplay_labels" "STUB_FILES=$(files modified:docs/feature-map/map.json)"
exited "gameplay PR that changes the map merges" 0
run_script "STUB_LABELS=$gameplay_labels" "STUB_BODY=Closes #12${nl}No map change: a tuning number, no new feature."
exited "gameplay PR with a no-map-change reason merges" 0
run_script "STUB_LABELS=$gameplay_labels" "STUB_BODY=Closes #12"$'\r'"${nl}No map change: tuning"$'\r'
exited "no-map-change reason line with CRLF merges" 0
run_script "STUB_LABELS=infra${nl}review-passed${nl}gameplays"
exited "gameplay label lookalike needs no map change" 0
run_script "STUB_FILES=$(files modified:README.md)"
exited "PR without the gameplay label needs no map change" 0

# Stale-node gate (#510): a map node that cites the PR's issue or the PR must be built at the PR head.
stale=$'retained-kill\tin-progress\t#12'
refusal "node citing the closed issue is not built" "the feature map node 'retained-kill' citing #12, which this PR closes or is, but the node is still in-progress" "STUB_MAP_STALE=$stale"
refusal "stale-node refusal names the escape" "or add a body line 'No map change: <reason>'" "STUB_MAP_STALE=$stale"
refusal "node citing the PR itself is not built" "citing #7" "STUB_MAP_STALE=$(printf 'scanner-t1\tplanned\t#7')"
refusal "map unreadable at the PR head" "has no readable docs/feature-map/map.json" STUB_MAP_FAIL=500
run_script "STUB_MAP_STALE=$stale" "STUB_BODY=Closes #12${nl}No map change: the node is flipped in a follow-up."
exited "no-map-change line skips the stale-node check" 0
run_script "STUB_MAP_STALE="
exited "no stale node merges" 0
run_script STUB_MAP_FAIL=404
exited "branch with no map at its head merges" 0

refusal "missing label" "REFUSED: PR #7 lacks the review-passed label" STUB_LABELS=infra
refusal "no labels at all" "REFUSED: PR #7 lacks the review-passed label" STUB_LABELS=
refusal "similar label only" "REFUSED: PR #7 lacks the review-passed label" STUB_LABELS=review-passed-ish
refusal "no review marker" "has no 'review-passed abc123' comment" STUB_COMMENT=
# The cloud proxy appends a footer to every comment it posts: the first line is the marker. Only the trusted account counts.
footer=$'\n\n---\n_Generated by [Claude Code](https://claude.ai/code)_'
run_script "STUB_COMMENT=review-passed abc123$footer"
exited "marker with the proxy footer passes" 0
refusal "footer after a different sha" "has no 'review-passed abc123' comment" "STUB_COMMENT=review-passed 999999$footer"
refusal "marker on the second line only" "has no 'review-passed abc123' comment" "STUB_COMMENT=hello${nl}review-passed abc123"
refusal "exact marker from another login" "has no 'review-passed abc123' comment" STUB_COMMENT_USER=someone-else
run_check STUB_COMMENT_USER=someone-else
printed "check reports the pass as missing for another login" "review-passed: no"
refusal "stale review marker" "has no 'review-passed abc123' comment" STUB_COMMENT="review-passed 999999"
refusal "marker with extra text" "has no 'review-passed abc123' comment" "STUB_COMMENT=review-passed abc123 please"
refusal "zero checks" "REFUSED: PR #7 has no checks reported" STUB_RUNS=
refusal "pending check" "REFUSED: PR #7 has a check that is not passing: lint (newest non-skipped run: in_progress)" \
  "STUB_RUNS=$(runs build:1:success lint:2:in_progress)"
refusal "queued check" "(newest non-skipped run: queued)" "STUB_RUNS=$(runs build:1:success lint:2:queued)"
refusal "failing check" "(newest non-skipped run: failure)" "STUB_RUNS=$(runs build:1:success lint:2:failure)"
refusal "cancelled check" "(newest non-skipped run: cancelled)" "STUB_RUNS=$(runs build:1:cancelled lint:2:success)"
refusal "timed out check" "(newest non-skipped run: timed_out)" "STUB_RUNS=$(runs lint:1:timed_out)"
refusal "action required check" "(newest non-skipped run: action_required)" "STUB_RUNS=$(runs lint:1:action_required)"
refusal "stale check" "(newest non-skipped run: stale)" "STUB_RUNS=$(runs lint:1:stale)"

# Same-name runs: a later skipped run (a label event) must not hide a real result.
refusal "failed run then newer skipped run" "lint (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs lint:1:failure lint:2:skipped)"
refusal "in-progress run then newer skipped run" "lint (newest non-skipped run: in_progress)" \
  "STUB_RUNS=$(runs lint:1:in_progress lint:2:skipped)"
refusal "newer skipped run listed first" "lint (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs lint:2:skipped lint:1:failure)"
refusal "newer failure after success" "lint (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs lint:1:success lint:2:failure)"
# #1754: two runs of one workflow on one head; the concurrency group cancels the older. GitHub stamps the cancelled job
# with a start time at its cancellation, so it sorts newest by time, yet a later-created (higher id) run of the same
# name supersedes it: the gate judges the survivor (waits while it runs, passes when it passes).
refusal "a concurrency-cancelled duplicate waits on the surviving run" "client-changes (newest non-skipped run: in_progress)" \
  "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:9:cancelled:20 client-changes:5:in_progress:21)"
run_script "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:9:cancelled:20 client-changes:5:success:21)"
exited "a concurrency-cancelled duplicate beside a passing survivor merges" 0
refusal "a cancelled run with the highest id still refuses" "client-changes (newest non-skipped run: cancelled)" \
  "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:5:success:20 client-changes:9:cancelled:21)"
refusal "a cancelled run beside a newer failure refuses on the failure" "client-changes (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:9:cancelled:20 client-changes:5:failure:21)"
refusal "a cancelled run superseded only by a skipped run still refuses" "client-changes (newest non-skipped run: cancelled)" \
  "STUB_RUNS=$(runs build:1:success tool-tests:1:success client-changes:5:cancelled:20 client-changes:3:skipped:21)"
run_script "STUB_RUNS=$(runs build:1:success tool-tests:1:success lint:1:failure lint:2:success lint:3:skipped)"
exited "failed run then newer success merges" 0
merged_via_rest "merge after re-run"
refusal "conflicting PR" "REFUSED: PR #7 is not mergeable" STUB_MERGEABLE=false
refusal "unknown mergeability" "REFUSED: PR #7 is not mergeable" STUB_MERGEABLE=null
refusal "conflicting PR says to merge origin/main" "merge origin/main into the branch" STUB_MERGEABLE=false
refusal "PR read fails silently" "REFUSED: PR #7 could not be read" STUB_VIEW_FAIL=1
refusal "unreadable check runs include gh's error" "could not read every check run of abc123: gh: Not Found (HTTP 404)" \
  STUB_RUNS_FAILS=1 "STUB_RUNS_ERR=gh: Not Found (HTTP 404)"

# A listing that fails on a later page has printed the pages before it; a failing check on the lost page must not
# pass unseen (#1484). The first page here is all green.
refusal "check runs failing on a later page refuse" "could not read every check run of abc123: gh: Server Error (HTTP 502)" \
  STUB_RUNS_FAILS=3 "STUB_RUNS_PAGE1=$DEFAULT_RUNS"
count "a transient check-run failure is retried up to 3 times" "/check-runs?filter=all" 3
refusal "a non-transient check-run failure on a later page refuses at once" "could not read every check run of abc123: gh: Forbidden (HTTP 403)" \
  STUB_RUNS_FAILS=1 "STUB_RUNS_PAGE1=$DEFAULT_RUNS" "STUB_RUNS_ERR=gh: Forbidden (HTTP 403)"
count "a non-transient check-run failure is not retried" "/check-runs?filter=all" 1
run_script STUB_RUNS_FAILS=1 "STUB_RUNS_PAGE1=$(runs build:2:success)" "STUB_RUNS=$(runs build:2:success tool-tests:2:success lint:3:failure)"
printed "a check-run listing retried after a 502 decides on the full listing" "lint (newest non-skipped run: failure)"
count "the check-run listing was read twice" "/check-runs?filter=all" 2
run_script STUB_RUNS_FAILS=2 "STUB_RUNS_ERR=Get \"https://api.github.com/x\": net/http: TLS handshake timeout"
exited "check runs read after two timeouts merge" 0
printed "a retry says why" "failed (attempt 1 of 3, retrying)"
# A body cut off mid-response is transient too (#2145): it cost batch #2144.
run_script STUB_RUNS_FAILS=1 "STUB_RUNS_ERR=unexpected end of JSON input" "STUB_RUNS_PAGE1=$(runs build:2:success)" "STUB_RUNS=$(runs build:2:success tool-tests:2:success lint:3:failure)"
printed "a check-run listing cut off once is retried and decides on the full listing" "lint (newest non-skipped run: failure)"
count "the cut-off check-run listing was read twice" "/check-runs?filter=all" 2
refusal "a rate-limited check-run listing refuses at once" "could not read every check run of abc123: gh: API rate limit exceeded (HTTP 429)" \
  STUB_RUNS_FAILS=1 "STUB_RUNS_ERR=gh: API rate limit exceeded (HTTP 429)"
count "a rate-limited check-run listing is not retried" "/check-runs?filter=all" 1
refusal "a secondary-limit 403 refuses at once" "could not read every check run of abc123: gh: You have exceeded a secondary rate limit (HTTP 403)" \
  STUB_RUNS_FAILS=1 "STUB_RUNS_ERR=gh: You have exceeded a secondary rate limit (HTTP 403)"
count "a secondary-limit 403 is not retried" "/check-runs?filter=all" 1
# The review-passed read goes through gh_list too: a cut-off comment listing is read again and finds the pass, and one
# that stays unreadable refuses with gh's error, not as a missing pass.
run_script STUB_COMMENTS_FAILS=1 "STUB_COMMENTS_ERR=unexpected end of JSON input"
exited "a comment listing cut off once still finds the pass and merges" 0
count "the cut-off comment listing was read twice" "/issues/7/comments" 2
refusal "an unreadable comment listing refuses with gh's error" "could not read its comments: gh: Forbidden (HTTP 403)" \
  STUB_COMMENTS_FAILS=1 "STUB_COMMENTS_ERR=gh: Forbidden (HTTP 403)"
refusal "a bad GH_LIST_ATTEMPTS refuses with the reason" "could not read its comments: GH_LIST_ATTEMPTS and GH_LIST_SLEEP must be whole numbers" \
  GH_LIST_ATTEMPTS=x
refusal "a bad GH_LIST_SLEEP refuses with the reason" "GH_LIST_ATTEMPTS and GH_LIST_SLEEP must be whole numbers" \
  GH_LIST_SLEEP=1.5
refusal "a leading-zero GH_LIST_SLEEP refuses before a retry could abort the files check" "GH_LIST_ATTEMPTS and GH_LIST_SLEEP must be whole numbers" \
  GH_LIST_SLEEP=08 STUB_FILES_FAILS=1
refusal "wrong origin" "REFUSED: origin is" STUB_ORIGIN=git@github.com:someone/else.git

# A relative $0 (./merge-pr.sh from tools/) must still find tools/lib/adr.sh after the script's cd.
reset
rc=0
out=$(cd "$tools" && env PATH="$work/bin:$PATH" ./merge-pr.sh --direct 7 2>&1) || rc=$?
exited "runs as ./merge-pr.sh from tools/" 0

# Required checks: a copy of the script with the array filled in (the production
# script has no override seam).
mkdir "$work/tools"
cp -R "$tools/lib" "$work/tools/lib"
cp "$tools/py" "$tools/closing_refs.py" "$tools/merge_message.py" "$tools/ci-client-needed.sh" "$work/tools/"
cp "$tools/../.python-version" "$work/.python-version"
cp "$script" "$work/tools/merge-pr.sh"
sed -i.bak 's/^REQUIRED_CHECKS=(.*)$/REQUIRED_CHECKS=(build lint)/' "$work/tools/lib/ci-gate.sh"
grep -q 'REQUIRED_CHECKS=(build lint)' "$work/tools/lib/ci-gate.sh" || fail "required-checks copy was not patched"
SCRIPT=$work/tools/merge-pr.sh refusal "required check absent" "lacks required check: lint" \
  "STUB_RUNS=$(runs build:1:success)"
SCRIPT=$work/tools/merge-pr.sh refusal "required check name is exact" "lacks required check: build" \
  "STUB_RUNS=$(runs prebuild:1:success lint:1:success)"
SCRIPT=$work/tools/merge-pr.sh refusal "required check only skipped" "required check that was only skipped: lint" \
  "STUB_RUNS=$(runs build:1:success lint:1:skipped lint:2:skipped)"
SCRIPT=$work/tools/merge-pr.sh run_script "STUB_RUNS=$(runs build:1:success lint:1:success)"
exited "all required checks present merges" 0
merged_via_rest "required-checks merge invocation"

# The production names: dropping any one of them is refused.
for name in $required; do
  others=(docs:1:skipped)
  for other in $required; do
    [[ $other == "$name" ]] || others+=("$other:2:success")
  done
  refusal "production check $name absent" "lacks required check: $name" "STUB_RUNS=$(runs "${others[@]}")"
  refusal "production check $name only skipped" "required check that was only skipped: $name" \
    "STUB_RUNS=$(runs "${others[@]}" "$name:3:skipped")"
done

# Stale base (#979): CI records the main sha it merged in a `merged-main` annotation on each job's check run; the gate
# refuses unless the deciding run of every required job (and of each passing client-gametest-shard) recorded the current origin/main.
# Default stubs: every run recorded $MAIN_SHA, which is origin/main.
run_script
exited "runs that merged the current main pass" 0
logged "main fetched before comparing" "git fetch origin main"
logged "build run's annotations read" "gh api repos/pkeppeler/deepcharter/check-runs/2/annotations?per_page=100 --paginate --jq .[] | select(.title == \"merged-main\") | .message"
logged "client-gametest-shard run's annotations read" "gh api repos/pkeppeler/deepcharter/check-runs/5/annotations?per_page=100 --paginate --jq .[] | select(.title == \"merged-main\") | .message"
not_logged "equal sha needs no file comparison" "^git diff"
refusal "a run that merged an older main is stale" "$stale_hint" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=src/main/java/Charters.java"
refusal "refusal names the run, both shas and the moved path" "build run 2 merged main bbbbbbbbb but origin/main is aaaaaaaaa: src/main/java/Charters.java changed since" \
  "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=src/main/java/Charters.java"
refusal "a run with no record is stale (a run from before CI recorded it)" "recorded no merged main sha" "STUB_MERGED_MAIN="
refusal "a run with no record carries the marker" "$stale_hint" "STUB_MERGED_MAIN="
refusal "a record that is not a sha is stale" "recorded no merged main sha" "STUB_MERGED_MAIN=main"
refusal "annotations unreadable" "could not read the annotations of build run 2: gh exited nonzero with no error text" \
  STUB_ANN_FAILS=1 STUB_ANN_ERR=
refusal "annotations failing on a later page refuse" "could not read the annotations of build run 2: gh: Server Error (HTTP 503)" \
  STUB_ANN_FAILS=3 "STUB_ANN_PAGE1=$MAIN_SHA" "STUB_ANN_ERR=gh: Server Error (HTTP 503)"
run_script STUB_ANN_FAILS=1
exited "annotations read after a 502 merge" 0
# build and tool-tests share run id 2 in the default runs: two reads, plus the retry, plus the read of the build run's ci-tier notice.
count "the failed annotations listing was read again" "/check-runs/2/annotations" 4
refusal "only a client shard merged an older main" "client-gametest-shard 2 run 6 merged main" "STUB_MERGED_MAIN_6=$OLD_MAIN" "STUB_DIFF=src/A.java"
not_logged "with passing shards the aggregate's annotations are not read" "check-runs/3/annotations"
refusal "a client shard with no record" "client-gametest-shard 2 run 6 recorded no merged main sha" "STUB_MERGED_MAIN_6="
refusal "only tool-tests merged an older main" "tool-tests run 4 merged main" "STUB_DIFF=src/A.java" \
  "STUB_RUNS=$(runs build:1:success tool-tests:4:success)" "STUB_MERGED_MAIN_1=$MAIN_SHA" "STUB_MERGED_MAIN_4=$OLD_MAIN"
refusal "a recorded sha off origin/main is stale" "which is not on origin/main" "STUB_MERGED_MAIN=$OLD_MAIN" STUB_MERGE_BASE_RC=1
refusal "files changed since unreadable" "could not list the files changed on origin/main since" "STUB_MERGED_MAIN=$OLD_MAIN" STUB_DIFF_FAIL=1
refusal "origin/main sha unreadable" "could not read the sha of origin/main" STUB_REVPARSE_FAIL=1
refusal "refusal lists only the first paths" "(+2 more)" "STUB_MERGED_MAIN=$OLD_MAIN" \
  "STUB_DIFF=a.java${nl}b.java${nl}c.java${nl}d.java${nl}e.java${nl}f.java${nl}g.java"
# Roadmap and papercut commits land on main after each merge and no required job reads those two files, so a main
# that moved only by them is the same base. Anything else, a lookalike path included, is not.
run_script "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=docs/ROADMAP.md${nl}.papercuts.jsonl"
exited "main moved only by the roadmap and papercuts is the same base" 0
logged "that comparison reads the changed files" "git diff --name-only --no-renames $OLD_MAIN $MAIN_SHA"
refusal "another docs file moving is not neutral" "$stale_hint" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=docs/ROADMAP.md${nl}docs/SPEC.md"
refusal "code beside the roadmap is not neutral" "tools/merge-pr.sh" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=docs/ROADMAP.md${nl}tools/merge-pr.sh"
refusal "nested papercuts lookalike is not neutral" "$stale_hint" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=sub/.papercuts.jsonl"
refusal "nested roadmap lookalike is not neutral" "$stale_hint" "STUB_MERGED_MAIN=$OLD_MAIN" "STUB_DIFF=sub/docs/ROADMAP.md"
# Two tiers (ADR 0116): the `build` and `client-gametest` aggregates record a `ci-tier` notice. Landing a PR, and a batch PR's CI
# verdict (--ci), need `full`; --check takes `pr` and says so; no notice is CI from before the tiers, which ran everything.
tier_hint="[pr-tier] has CI of the PR tier only"
run_script STUB_TIER=full
exited "tier: a full-tier head merges" 0
run_script STUB_TIER=
exited "tier: a head with no ci-tier notice (before the tiers) merges" 0
refusal "tier: a PR-tier head is refused" "$tier_hint" STUB_TIER=pr
refusal "tier: the refusal names the way to land it" "tools/merge-batch.sh 7" STUB_TIER=pr
refusal "tier: a PR-tier server suite alone is refused" "server suite pr, client suite full" STUB_TIER_2=pr
run_check STUB_TIER=pr
exited "tier: --check accepts a PR-tier head" 0
printed "tier: --check says which tier ran" "ci tier: pr (server suite: pr, client suite: pr)"
run_check STUB_TIER=full
printed "tier: --check says a full tier" "ci tier: full (server suite: full, client suite: full)"
reset
rc=0
out=$(env STUB_TIER=pr PATH="$work/bin:$PATH" bash "$script" --ci 7 2>&1) || rc=$?
if [[ $rc -ne 0 && $out == *"$tier_hint"* ]]; then pass "tier: --ci (a batch PR's CI) refuses a PR-tier head"; else fail "tier: --ci refuses a PR-tier head (rc=$rc out=$out)"; fi
reset
rc=0
out=$(env STUB_TIER=full PATH="$work/bin:$PATH" bash "$script" --ci 7 2>&1) || rc=$?
exited "tier: --ci takes a full-tier head" 0
# A PR-tier run that selected no server class has no build-shard job: the aggregate's notice is the record, and `build` passing is enough.
refusal "tier: no shard passed and the build ran the full tier" "no build-shard run passed" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success)" STUB_TIER=full
run_check "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success)" STUB_TIER=pr
exited "tier: --check accepts a PR-tier build that ran no server shard" 0
refusal "tier: that PR-tier build is still not landable" "$tier_hint" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success)" STUB_TIER=pr
run_check STUB_TIER=pr
printed "tier: --check's last line says a PR-tier head lands only as a batch" "ci tier: pr, lands only as a batch (tools/merge-batch.sh 7 <n>..., or --solo <reason> 7)"
run_check STUB_TIER=
printed "tier: a head with no ci-tier notice is logged as [pre-tier]" "[pre-tier]"
run_check STUB_TIER=full
if [[ $out == *"[pre-tier]"* ]]; then fail "tier: a head with a notice is not logged as [pre-tier]"; else pass "tier: a head with a notice is not logged as [pre-tier]"; fi
# The library lands unless told otherwise: a caller that sets nothing refuses a PR-tier head.
refusal "tier: landing is the default" "[pr-tier]" STUB_TIER=pr
# A push that changes nothing a Gradle task reads (docs, tools) runs no Gradle job: build-checks and the shards are only skipped, and the
# `build` aggregate's ci-gradle notice says why (ADR 0116). Without the notice the same runs are refused.
no_gradle_runs=$(runs build:2:success tool-tests:3:success "build-checks:13:skipped")
run_script "STUB_RUNS=$no_gradle_runs" STUB_GRADLE=skipped STUB_TIER=pr
exited "gradle skipped: a PR-tier head with no Gradle job is refused only for landing, by its tier" 1
printed "gradle skipped: the refusal is the tier's" "[pr-tier]"
run_check "STUB_RUNS=$no_gradle_runs" STUB_GRADLE=skipped STUB_TIER=pr
exited "gradle skipped: --check accepts it" 0
printed "gradle skipped: --check says the tier" "ci tier: pr"
refusal "gradle skipped: no notice, no build-checks, refused" "build-checks did not pass" "STUB_RUNS=$no_gradle_runs"
refusal "gradle skipped: a notice that says anything else is refused" "build-checks did not pass" "STUB_RUNS=$no_gradle_runs" STUB_GRADLE=ran

finish
