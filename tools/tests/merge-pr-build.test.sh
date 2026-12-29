#!/usr/bin/env bash
# Tests tools/merge-pr.sh and tools/mark-review-passed.sh with stub gh/git/uv executables on PATH: the build's jobs, the merge
# itself and its roadmap, a carried review pass, --check and the px-reviewed label.
# Usage: tools/tests/merge-pr-build.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"
# shellcheck source=lib/merge-pr-stubs.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/merge-pr-stubs.sh"

# The build runs as `build-shard <i>` jobs and `build-checks` beside the `build` aggregate (#1327). The gate reads the merged-main
# notice of each passing shard, of build-checks and of the aggregate, which records the main all of them agreed on.
bs_specs=("build:2:success" "tool-tests:3:success" "build-shard 1:11:success" "build-shard 2:12:success" "build-checks:13:success")
annotations_of() { echo "gh api repos/pkeppeler/deepcharter/check-runs/$1/annotations?per_page=100 --paginate --jq .[] | select(.title == \"merged-main\") | .message"; }
run_script "STUB_RUNS=$(runs "${bs_specs[@]}")"
exited "build shards: all passed and merged the current main merges" 0
logged "build shards: the aggregate's annotations read" "$(annotations_of 2)"
logged "build shards: shard 1's annotations read" "$(annotations_of 11)"
logged "build shards: shard 2's annotations read" "$(annotations_of 12)"
logged "build shards: build-checks's annotations read" "$(annotations_of 13)"
refusal "build shards: one shard failed" "build-shard 2 (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 2:14:failure")"
# A newer skipped run (a re-run whose matrix never started) does not hide the older failed one.
refusal "build shards: a skipped run over a failed shard" "build-shard 2 (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 2:14:failure" "build-shard 2:15:skipped")"
refusal "build shards: one shard cancelled" "build-shard 1 (newest non-skipped run: cancelled)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 1:14:cancelled")"
refusal "build shards: one shard still running" "build-shard 1 (newest non-skipped run: in_progress)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 1:14:in_progress")"
refusal "build shards: build-checks failed" "build-checks (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-checks:14:failure")"
refusal "build shards: one shard merged an older main" "build-shard 2 run 12 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_12=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build shards: a shard merging an older main is stale-base" "$stale_hint" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_12=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build shards: build-checks merged an older main" "build-checks run 13 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_13=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build shards: a shard with no record" "build-shard 1 run 11 recorded no merged main sha" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_11="
refusal "build shards: the aggregate's stale notice still refuses" "build run 2 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${bs_specs[@]}")" "STUB_MERGED_MAIN_2=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build shards: a shard only skipped" "has a build shard that was only skipped: build-shard 3" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-shard 3:14:skipped")"
refusal "build shards: shards passed but build-checks never ran" "build-checks did not pass" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-shard 1:11:success")"
refusal "build shards: build-checks only skipped" "build-checks did not pass" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-checks:14:skipped" | grep -v $'^build-checks\t[^\t]*\t13\t')"
refusal "build shards: build-checks passed but no shard did" "no build-shard run passed" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success)"
# shellcheck disable=SC2016 # a literal template, not an expansion
refusal "build shards: only a never-started template shard beside the aggregate" "no build-shard run passed" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success build-checks:13:success 'build-shard ${{ matrix.shard }}:14:cancelled')"
# shellcheck disable=SC2016 # a literal template, not an expansion
run_script "STUB_RUNS=$(runs "${bs_specs[@]}" 'build-shard ${{ matrix.shard }}:14:cancelled')"
exited "build shards: passing shards beside a never-started template shard merge" 0
refusal "build shards: shards passed but the aggregate never ran" "lacks required check: build" \
  "STUB_RUNS=$(runs tool-tests:3:success "build-shard 1:11:success" build-checks:13:success)"
refusal "build shards: shards passed but the aggregate failed" "build (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" build:14:failure)"
# A stalled job's second try runs under the first one's name in the same run (#2697, ADR 0303): the gate judges it, and reads its notice.
# Beside it every other second try is listed as skipped, a matrix one under its template name.
# again_runs <build state> <stalled job> <second try's state>: the runs of a head whose stalled job GitHub cancelled at its limit.
again_runs() {
  # shellcheck disable=SC2016 # a literal template, not an expansion
  runs "build-shard 1:11:success" "build-shard 2:12:success" "build-checks:13:success" "tool-tests-gates 20:14:success" "$2:20:cancelled" \
    ci-stalls:21:success 'build-shard ${{ matrix.shard }}:22:skipped' build-checks:23:skipped 'tool-tests-gates ${{ matrix.part }}:24:skipped' \
    "$2:25:$3" "build:26:$1" tool-tests:27:success
}
for stalled in "build-shard 2" build-checks "tool-tests-gates 20"; do
  run_script "STUB_RUNS=$(again_runs success "$stalled" success)"
  exited "second try: a stalled $stalled whose second try passed merges" 0
  refusal "second try: a stalled $stalled whose second try failed" "not passing: build" \
    "STUB_RUNS=$(again_runs failure "$stalled" failure)"
  refusal "second try: a stalled $stalled whose second try stalled too" "$stalled (newest non-skipped run: cancelled)" \
    "STUB_RUNS=$(again_runs success "$stalled" cancelled)"
done
run_script "STUB_RUNS=$(again_runs success "build-shard 2" success)"
logged "second try: its own merged main is read" "$(annotations_of 25)"
not_logged "second try: the stalled run's merged main is not" "$(annotations_of 20)"
refusal "second try: it merged an older main" "$stale_hint" \
  "STUB_RUNS=$(again_runs success "build-shard 2" success)" "STUB_MERGED_MAIN_25=$OLD_MAIN" "STUB_DIFF=src/A.java"
# A matrix job that never started, cancelled with its run, is no failed gate check.
# shellcheck disable=SC2016 # a literal template, not an expansion
run_script "STUB_RUNS=$(runs "${bs_specs[@]}" "tool-tests-gates 20:14:success" 'tool-tests-gates ${{ matrix.part }}:15:cancelled')"
exited "second try: passing gate checks beside a never-started template one merge" 0
# A red ci-stalls job of the first attempt does not outlive a green re-run of the whole run, which skips it.
run_script "STUB_RUNS=$(runs "build-shard 1:4:cancelled" ci-stalls:5:failure build:6:failure tool-tests:7:success "build-shard 1:11:success" \
  build-checks:13:success ci-stalls:14:skipped build:15:success tool-tests:16:success)"
exited "second try: a green re-run after a red ci-stalls job merges" 0
# buildHealth runs in its own `build-health` job (#2020): once the head has a run of it, it must pass like build-checks, and its notice is read.
bh_specs=("${bs_specs[@]}" "build-health:15:success")
run_script "STUB_RUNS=$(runs "${bh_specs[@]}")"
exited "build-health: passing beside build-checks and the shards merges" 0
logged "build-health: its annotations read" "$(annotations_of 15)"
logged "build-health: build-checks's annotations still read" "$(annotations_of 13)"
refusal "build-health: failed" "build-health (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${bh_specs[@]}" "build-health:16:failure")"
refusal "build-health: only skipped while build-checks passed" "build-health did not pass" \
  "STUB_RUNS=$(runs "${bs_specs[@]}" "build-health:15:skipped")"
refusal "build-health: merged an older main" "build-health run 15 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${bh_specs[@]}")" "STUB_MERGED_MAIN_15=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build-health: alone, with no build-checks run, still needs build-checks" "build-checks did not pass" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-shard 1:11:success" "build-health:15:success")"
run_check "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-checks:13:skipped" "build-health:15:skipped")" STUB_GRADLE=skipped STUB_TIER=pr
exited "build-health: skipped with build-checks on a push no Gradle task reads is accepted by --check" 0
refusal "build-health: skipped with build-checks and no ci-gradle notice is refused" "build-checks did not pass" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-checks:13:skipped" "build-health:15:skipped")"
# checkstyleGametest and Spotless run in their own `build-style` job (#2524), under the same rule as build-health.
st_specs=("${bh_specs[@]}" "build-style:17:success")
run_script "STUB_RUNS=$(runs "${st_specs[@]}")"
exited "build-style: passing beside the other checks jobs and the shards merges" 0
logged "build-style: its annotations read" "$(annotations_of 17)"
logged "build-style: build-health's annotations still read" "$(annotations_of 15)"
refusal "build-style: failed" "build-style (newest non-skipped run: failure)" \
  "STUB_RUNS=$(runs "${st_specs[@]}" "build-style:18:failure")"
refusal "build-style: only skipped while the others passed" "build-style did not pass" \
  "STUB_RUNS=$(runs "${bh_specs[@]}" "build-style:17:skipped")"
refusal "build-style: merged an older main" "build-style run 17 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs "${st_specs[@]}")" "STUB_MERGED_MAIN_17=$OLD_MAIN" "STUB_DIFF=src/A.java"
refusal "build-style: alone, with no build-checks run, still needs build-checks" "build-checks did not pass" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-shard 1:11:success" "build-style:17:success")"
run_check "STUB_RUNS=$(runs build:2:success tool-tests:3:success "build-checks:13:skipped" "build-health:15:skipped" "build-style:17:skipped")" \
  STUB_GRADLE=skipped STUB_TIER=pr
exited "build-style: skipped with the others on a push no Gradle task reads is accepted by --check" 0
# CI from before #1327: one `build` job, no shard run, its own notice decides (the default runs are this shape).
run_script "STUB_RUNS=$(runs build:2:success tool-tests:3:success)"
exited "legacy single build job merges" 0
refusal "legacy single build job merged an older main" "build run 2 merged main bbbbbbbbb" \
  "STUB_RUNS=$(runs build:2:success tool-tests:3:success)" "STUB_MERGED_MAIN_2=$OLD_MAIN" "STUB_DIFF=src/A.java"
if command -v jq >/dev/null; then
  # The recorded annotations of a real run (fixtures/gh-rest/README.md): the script's own filter reads its sha.
  run_script STUB_FIXTURE_ANNOTATIONS="$FIXTURES/check-run-annotations.json" "STUB_MAIN_SHA=$(gh_fixture_jq "$FIXTURES/check-run-annotations.json" '.[] | select(.title == "merged-main") | .message')"
  exited "the recorded annotation of a real run reads as its main sha" 0
  refusal "a recorded real run is stale once main moves" "$stale_hint" STUB_FIXTURE_ANNOTATIONS="$FIXTURES/check-run-annotations.json" "STUB_MAIN_SHA=$OLD_MAIN" "STUB_DIFF=src/A.java"
  refusal "a recorded run with no merged-main annotation is stale" "recorded no merged main sha" STUB_FIXTURE_ANNOTATIONS="$FIXTURES/check-run-annotations.no-record.hand-edited.json"
else
  echo "SKIP the recorded annotation cases (jq missing)"
fi

# Happy path: roadmap changed, so it is committed and pushed.
run_script STUB_ROADMAP_CHANGED=1
exited "happy path exits 0" 0
merged_via_rest "happy path merge invocation"
logged "labels read from pinned repo" "gh api repos/pkeppeler/deepcharter/pulls/7 --jq .labels[].name"
logged "roadmap regenerated" "$roadmap_line"
logged "worktree of origin/main" "git worktree add --detach $(wt) origin/main"
logged "roadmap commit message" "git -C $(wt) commit -m Regenerate roadmap after #7"
logged "roadmap pushed to main" "git -C $(wt) push origin HEAD:main"
logged "worktree removed" "git worktree remove --force $(wt)"
logged "worktree pruned" "git worktree prune"

# A skipped non-required check is fine (the default runs include one); the
# unchanged roadmap is not committed. Runs are read from the pinned sha, all pages.
run_script
exited "skipped non-required check merges" 0
merged_via_rest "skipped non-required merge invocation"
logged "check-runs read for pinned sha" "gh api repos/pkeppeler/deepcharter/commits/abc123/check-runs?filter=all&per_page=100 --paginate --jq .check_runs[] | [.name, (.started_at // \"9999-12-31T23:59:59Z\"), (.id | tostring), .status, (.conclusion // \"\")] | @tsv"
refusal "every check skipped" "required check that was only skipped" "STUB_RUNS=$(runs "${skipped_required_specs[@]}")"
not_logged "unchanged roadmap not committed" "git -C .* commit"

# Stacked PRs: an open PR based on this PR's head branch is retargeted to this PR's
# base before the merge call, because GitHub deletes the head branch on merge and that would close it (#663).
run_script "STUB_STACKED=21
22
"
exited "stacked PRs merge" 0
logged "stacked PRs listed by base" "gh api repos/pkeppeler/deepcharter/pulls?base=12-some-slug&state=open&per_page=100 --paginate --jq .[].number"
logged "first stacked PR retargeted" "gh api -X PATCH repos/pkeppeler/deepcharter/pulls/21 -f base=main"
logged "second stacked PR retargeted" "gh api -X PATCH repos/pkeppeler/deepcharter/pulls/22 -f base=main"
printed "retarget is announced" "Retargeted PR #21 to main"
retarget_at=$(grep -n '^gh api -X PATCH .*pulls/22 ' "$LOG" | cut -d: -f1)
merge_at=$(grep -n '^gh api -X PUT .*/merge' "$LOG" | cut -d: -f1)
if [[ -n $retarget_at && -n $merge_at && $retarget_at -lt $merge_at ]]; then
  pass "retarget happens before the merge call"
else
  fail "retarget happens before the merge call (edit line '$retarget_at', merge line '$merge_at')"
fi
refusal "failed retarget refuses the merge" "REFUSED: PR #7 cannot retarget stacked PR #21 to main" STUB_STACKED=21 STUB_EDIT_FAIL=1
refusal "unreadable stacked list refuses the merge" "REFUSED: PR #7 could not list the PRs stacked on 12-some-slug" STUB_LIST_FAIL=1
run_script
not_logged "no stacked PR means no retarget" "^gh api -X PATCH"
logged "the merged head branch is deleted, leased on the merged sha (#1852)" "git -c push.negotiate=false push --force-with-lease=refs/heads/12-some-slug:abc123 origin :refs/heads/12-some-slug"
printed "the delete is logged" "deleted branch 12-some-slug"
not_logged "no REST delete" "DELETE"

# The merge request fails after GitHub merged (a timeout): the PR's real state decides.
run_script STUB_MERGE_RC=1
exited "merged-despite-error continues to roadmap" 0
printed "merged-despite-error warns" "the merge request failed but PR #7 is MERGED"
logged "merged-despite-error ran roadmap" "$roadmap_line"
run_script STUB_MERGE_RC=1 STUB_STATE_AFTER=OPEN
exited "failed merge exits nonzero" 1
printed "failed merge says not merged" "PR #7 is not merged"
not_logged "failed merge skips roadmap" "^uv"

# The API's refusal text reaches the output (#1007).
run_script STUB_MERGE_RC=1 STUB_STATE_AFTER=OPEN "STUB_MERGE_ERR=gh: Merge refused: commit_message contains a URL (HTTP 403)"
printed "failed merge prints the API's error" "Merge refused: commit_message contains a URL (HTTP 403)"

# Long URLs in the body are shortened in the commit message only (#1007).
adr_path=docs/adr/0074-pods-stay-server-authoritative-and-the-client-slides-them-over-two-ticks.md
adr_url=https://github.com/pkeppeler/deepcharter/blob/961-smooth-pod-driving/$adr_path
run80=$(printf 'a%.0s' {1..80})
short_url=https://github.com/pkeppeler/deepcharter/blob/main/docs/SPEC.md
sent() { cat "$LOG.message"; }
sent_is() { if [[ $(sent) == "$2" ]]; then pass "$1"; else fail "$1 (sent: $(sent))"; fi; }
sent_has_no_tripping_url() {
  local tripping
  tripping=$(tools/py tools/merge_message.py --list <"$LOG.message")
  if [[ -z $tripping ]]; then pass "$1"; else fail "$1 (sent: $(sent))"; fi
}
sent_title_has_no_tripping_url() {
  local tripping
  tripping=$(tools/py tools/merge_message.py --list <"$LOG.title")
  if [[ -z $tripping ]]; then pass "$1"; else fail "$1 (sent: $(cat "$LOG.title"))"; fi
}
run_script "STUB_BODY=Closes #12${nl}ADR: [74]($adr_url) and $adr_url"
exited "a 150-character ADR blob link: merged" 0
sent_is "the ADR blob link is sent as its backticked path" "Closes #12${nl}ADR: 74 (\`$adr_path\`) and \`$adr_path\`"
sent_has_no_tripping_url "the sent message has no tripping URL (ADR link)"
run_script "STUB_BODY=Closes #12${nl}Clip https://example.com/m/$run80.mp4 end"
sent_is "a URL with an 80-character run is removed" "Closes #12${nl}Clip  end"
sent_has_no_tripping_url "the sent message has no tripping URL (long run)"
run_script "STUB_BODY=Closes #12${nl}[spec]($short_url) https://example.com/a?b=c"
sent_is "short URLs are kept" "Closes #12${nl}[spec]($short_url) https://example.com/a?b=c"
run_script "STUB_TITLE=Fix $adr_url"
if [[ $(cat "$LOG.title") == "Fix \`$adr_path\` (#7)" ]]; then pass "a tripping URL in the title is rewritten"; else fail "a tripping URL in the title is rewritten (sent: $(cat "$LOG.title"))"; fi
run_script "STUB_TITLE=Fix https://example.com/m/$run80"
sent_title_has_no_tripping_url "the sent title has no tripping URL"
run_check "STUB_BODY=Closes #12${nl}ADR $adr_url"
exited "--check with a long URL still passes" 0
printed "--check warns about a long URL" "WARNING: the title or body holds 1 URL(s) the merge proxy refuses"
printed "--check says the merge rewrites it" "the merge rewrites them in the commit message"
run_check STUB_BODY="Closes #12${nl}[spec]($short_url)"
if [[ $out == *"merge proxy refuses"* ]]; then fail "--check is quiet about a short URL"; else pass "--check is quiet about a short URL"; fi

# Roadmap script missing on main: warn, still succeed.
run_script STUB_ROADMAP_PRESENT=0
exited "missing roadmap.py exits 0" 0
printed "missing roadmap.py warns" "WARNING: tools/roadmap.py not on origin/main"
not_logged "missing roadmap.py runs nothing" "^uv"

# Roadmap failure after merge: loud, nonzero, and no push.
run_script STUB_ROADMAP_RC=1 STUB_ROADMAP_CHANGED=1
exited "roadmap failure exits nonzero" 1
printed "roadmap failure says merged" "is MERGED, but the roadmap regeneration FAILED"
merged_via_rest "roadmap failure still merged"
not_logged "roadmap failure not pushed" "git -C .* push"
logged "roadmap failure removes worktree" "git worktree remove --force $(wt)"

# Push race: one retry from the new origin/main, then loud failure.
run_script STUB_ROADMAP_CHANGED=1 STUB_PUSH_FAILS=1
exited "push rejected once recovers" 0
count "retry pushed twice" "push origin HEAD:main" 2
count "retry reran roadmap.py" "^uv" 2
logged "retry reset worktree to origin/main" "git -C $(wt) reset --hard origin/main"
run_script STUB_ROADMAP_CHANGED=1 STUB_PUSH_FAILS=2
exited "push rejected twice fails" 1
printed "push rejected twice says merged" "is MERGED, but the roadmap regeneration FAILED"
count "no third push" "push origin HEAD:main" 2

# --- a review pass carried across a clean merge of origin/main (#1568; the rules over real git: pass-carry.test.sh) ---
carried_p=$(printf 'c%.0s' {1..40})
carried_m=$(printf 'd%.0s' {1..40})
carry_env=("STUB_COMMENT=review-passed $carried_p" STUB_FETCH_HEAD=abc123 "STUB_REVLIST=abc123 $carried_p $carried_m" STUB_MTREE=tree1 STUB_TREE=tree1)
run_check "${carry_env[@]}"
exited "carry: a clean merge of main on a passed head passes the gate" 0
printed "carry: the check says where the pass came from" "review-passed: yes (carried from ccccccccc across: clean merge of origin/main)"
run_script "${carry_env[@]}"
exited "carry: the merge goes ahead" 0
merged_via_rest "carry: merged through the pinned sha"
refusal "carry voided: a conflicted merge (merge-tree exits 1)" "has no 'review-passed abc123' comment" "${carry_env[@]}" STUB_MTREE_RC=1
refusal "carry voided: a tree that merge-tree does not reproduce" "has no 'review-passed abc123' comment" "${carry_env[@]}" STUB_TREE=tree2
refusal "carry voided: a head that is not a merge" "has no 'review-passed abc123' comment" "${carry_env[@]}" "STUB_REVLIST=abc123 $carried_p"
refusal "carry voided: an octopus merge" "has no 'review-passed abc123' comment" "${carry_env[@]}" "STUB_REVLIST=abc123 $carried_p $carried_m $carried_m"
refusal "carry voided: a second parent that is not on origin/main" "has no 'review-passed abc123' comment" "${carry_env[@]}" STUB_MERGE_BASE_RC=1
refusal "carry voided: a fetched head that is not the PR's head" "has no 'review-passed abc123' comment" "${carry_env[@]}" STUB_FETCH_HEAD=999999
refusal "carry voided: the pass is for another commit" "has no 'review-passed abc123' comment" "${carry_env[@]}" "STUB_COMMENT=review-passed $carried_m"

# mark --carry re-pins the pass to the head, and only when it carries.
run_carry_mark() {
  reset
  rc=0
  out=$(env "$@" PATH="$work/bin:$PATH" bash "$mark" --carry 7 2>&1) || rc=$?
}
run_carry_mark "${carry_env[@]}"
exited "mark --carry: a carriable head is marked" 0
printed "mark --carry: names the carried pass" "Carrying the pass of ccccccccc to abc123 across: clean merge of origin/main"
logged "mark --carry: comments the head's own pass" "gh api -X POST repos/pkeppeler/deepcharter/issues/7/comments -f body=review-passed abc123"
run_carry_mark "${carry_env[@]}" STUB_MTREE_RC=1
exited "mark --carry: a conflicted merge is refused" 1
printed "mark --carry: says it needs a review" "cannot carry a review pass to abc123"
not_logged "mark --carry: a refused carry writes nothing" "^gh api -X POST"
reset
rc=0
out=$(PATH="$work/bin:$PATH" bash "$mark" --carry 2>&1) || rc=$?
exited "mark --carry without a PR is a usage error" 2

# With --solo the PR merges as a batch of one (#1567): the script hands the PR and the reason to the batch tool and touches
# neither GitHub nor git itself. Without a flag it refuses (#1723: review-passed PRs merge in batches of at most 5). MERGE_BATCH
# is the test seam.
cat >"$work/batch" <<'STUB'
#!/usr/bin/env bash
echo "batch $*" >>"$LOG"
exit "${STUB_BATCH_RC:-0}"
STUB
chmod +x "$work/batch"
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --solo "P0 crash fix" 7 2>&1) || rc=$?
exited "solo: merges as a batch of one" 0
logged "solo: the batch tool gets the reason and the PR" "batch --solo P0 crash fix 7"
not_logged "solo: the script itself calls neither gh nor git" "^gh\|^git"
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" STUB_BATCH_RC=1 PATH="$work/bin:$PATH" bash "$script" --solo "unblocks #9" 7 2>&1) || rc=$?
exited "solo: the batch tool's refusal is the exit status" 1
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" 7 2>&1) || rc=$?
exited "no flag: refused" 2
printed "no flag: names the batch rule" "at most 5 review-passed PRs a batch"
not_logged "no flag: never reaches the batch tool" "^batch"
for bad in "" " "; do
  reset
  rc=0
  out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --solo "$bad" 7 2>&1) || rc=$?
  exited "solo '$bad': a blank reason is a usage error" 2
  not_logged "solo '$bad': never reaches the batch tool" "^batch"
done
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --solo "P0" --check 7 2>&1) || rc=$?
exited "solo with --check: a usage error" 2
not_logged "solo with --check: never reaches the batch tool" "^batch"
# A flag in the reason's place is not a reason: `--solo --check 7` must not merge 7 with "--check" as the reason.
for flag in --check --direct --preflight --ci --solo; do
  reset
  rc=0
  out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --solo "$flag" 7 2>&1) || rc=$?
  exited "solo $flag 7: a flag as the reason is a usage error" 2
  printed "solo $flag 7: says why" "not a flag"
  not_logged "solo $flag 7: never reaches the batch tool" "^batch"
  not_logged "solo $flag 7: never calls gh" "^gh"
done
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --direct 7 2>&1) || rc=$?
not_logged "--direct never reaches the batch tool" "^batch"
reset
rc=0
out=$(env MERGE_BATCH="$work/batch" PATH="$work/bin:$PATH" bash "$script" --check 7 2>&1) || rc=$?
not_logged "--check never reaches the batch tool" "^batch"

# Argument validation: exit 2, and gh is never called.
check_args() { # <name> <args...>
  local name=$1
  shift
  reset
  rc=0
  out=$(PATH="$work/bin:$PATH" bash "$script" "$@" 2>&1) || rc=$?
  if [[ $rc -eq 2 && $out == *"usage:"* ]] && ! grep -q '^gh' "$LOG"; then
    pass "$name"
  else
    fail "$name (rc=$rc out=$out)"
  fi
}
check_args "no argument"
check_args "extra flag in one argument" "7 --admin"
check_args "two arguments" 7 --admin
check_args "non-numeric argument" abc
check_args "trailing newline" $'7\n'

# merge-pr.sh --check <n>: the gate's verdict, read-only.
run_check
exited "check passes a PR the gate would merge" 0
if [[ $out != *"this clone is shallow"* ]]; then pass "check says nothing of a full clone's history"; else fail "check says nothing of a full clone's history (out: $out)"; fi
run_check STUB_SHALLOW=true
printed "check says a shallow clone's cost check may fetch the history" "this clone is shallow"
printed "check prints a required check's state" "check build: pass"
printed "check prints the main a run merged" "merged main build (run 2): $MAIN_SHA"
printed "check says the gate passes" "GATE OK: PR #7 at abc123 passes the merge gate"
not_logged "check never merges" "^gh api -X PUT"
not_logged "check never edits or retargets" "^gh api -X PATCH"
not_logged "check never comments or labels" "^gh api -X POST"
not_logged "check never retargets (no stacked-PR listing)" "pulls?base="
not_logged "check never pushes" "push"
run_check "STUB_LABELS=infra" "STUB_COMMENT=nope"
exited "check passes before the review pass is marked" 0
printed "check notes the missing review pass" "review-passed: no"
if grep -qxF "review-passed: no (lacks the review-passed label)" <<<"$out"; then pass "check prints the missing-pass reason once"; else fail "check prints the missing-pass reason once (out: $out)"; fi
run_check
if grep -qxF "review-passed: yes" <<<"$out"; then pass "check prints yes for a marked pass"; else fail "check prints yes for a marked pass (out: $out)"; fi
run_check "STUB_LABELS=infra" "STUB_COMMENT=nope"
last_line_is "check's last line names the missing review pass" "GATE OK except: no review pass (the merge would refuse until then)"
run_check STUB_DRAFT=true
exited "check passes a draft" 0
printed "check notes the draft" "draft: yes"
last_line_is "check's last line names the draft" "GATE OK except: draft (the merge would refuse until then)"
run_check STUB_DRAFT=true "STUB_LABELS=infra"
last_line_is "check's last line names both" "GATE OK except: draft, no review pass (the merge would refuse until then)"
run_check STUB_DRAFT_FAIL=1
exited "check refuses an unreadable draft flag" 1
printed "check keeps the one-line contract on an unreadable draft flag" "REFUSED: PR #7 could not read isDraft"
run_check "STUB_BODY=nothing closes"
exited "check refuses a body with no closing reference" 1
printed "check names the closing fix" "has no closing reference (put 'Closes #12' in the body)"
run_check "STUB_RUNS=$(runs build:1:failure build:2:skipped tool-tests:3:success)"
exited "check refuses a failed run hidden by a later skipped run" 1
printed "check names the failing check" "not passing: build (newest non-skipped run: failure)"
printed "check lists the passing check beside the failing one" "check tool-tests: pass"
printed "check lists the failing check" "check build: failure"
run_check "STUB_RUNS=$(runs build:1:failure build:2:skipped tool-tests:3:success)" STUB_MERGEABLE=false
exited "check refuses a conflicting PR" 1
run_check "STUB_RUNS=$(runs build:1:success tool-tests:2:in_progress)"
exited "check refuses a running required check" 1
printed "check shows the running state" "check tool-tests: in_progress"
run_check "STUB_RUNS=$(runs build:1:success)"
exited "check refuses a missing required check" 1
printed "check names the missing check" "lacks required check: tool-tests"
run_check STUB_ORIGIN=git@github.com:someone/else.git
exited "check refuses wrong origin" 1
reset
rc=0
out=$(PATH="$work/bin:$PATH" bash "$script" --check 7 8 2>&1) || rc=$?
exited "check with two PRs is a usage error" 2
rc=0
out=$(PATH="$work/bin:$PATH" bash "$script" --check 2>&1) || rc=$?
exited "check without a PR is a usage error" 2
rc=0
out=$(PATH="$work/bin:$PATH" bash "$script" --verify 7 2>&1) || rc=$?
exited "unknown flag is a usage error" 2

# mark-review-passed.sh
SCRIPT=$mark run_script STUB_SHA=def456 STUB_SHALLOW=true
printed "mark says a shallow clone's cost check may fetch the history" "this clone is shallow"
SCRIPT=$mark run_script STUB_SHA=def456
exited "mark-review-passed exits 0" 0
logged "mark reads head sha and branch in one call" "gh api repos/pkeppeler/deepcharter/pulls/7 --jq .head.sha + \" \" + .head.ref"
logged "mark comments exact body" "gh api -X POST repos/pkeppeler/deepcharter/issues/7/comments -f body=review-passed def456"
logged "mark adds label" "gh api -X POST repos/pkeppeler/deepcharter/issues/7/labels -f labels[]=review-passed"
# The player-experience pass (#1555): a gameplay PR numbered PX_REVIEW_FIRST_PR or above needs the px-reviewed label; a lower number is exempt.
px_first=$(sed -n 's/^PX_REVIEW_FIRST_PR=\([0-9][0-9]*\)$/\1/p' "$tools/lib/pr-body-checks.sh")
[[ -n $px_first ]] || { echo "cannot read PX_REVIEW_FIRST_PR from tools/lib/pr-body-checks.sh" >&2; exit 1; }
# px_run <script> <pr> [VAR=value ...]
px_run() {
  local s=$1 n=$2 flag=(--direct)
  shift 2
  reset
  rc=0
  [[ $s == "$script" ]] || flag=() # the merge is the direct one (#1567); mark takes no flag
  out=$(env STUB_BODY="Closes #12
No map change: test" "$@" PATH="$work/bin:$PATH" bash "$s" ${flag[@]+"${flag[@]}"} "$n" 2>&1) || rc=$?
}
gpl="STUB_LABELS=gameplay
demo
review-passed"
gpx="STUB_LABELS=gameplay
demo
review-passed
px-reviewed"
for who in mark merge; do
  if [[ $who == mark ]]; then s=$mark; else s=$script; fi
  px_run "$s" $((px_first - 1)) "$gpl" "STUB_BRANCH=12-some-slug"
  if [[ $out == *"px-reviewed"* ]]; then fail "$who: a gameplay PR below PX_REVIEW_FIRST_PR is exempt (out: $out)"; else pass "$who: a gameplay PR below PX_REVIEW_FIRST_PR is exempt"; fi
  px_run "$s" "$px_first" "$gpl"
  exited "$who: a gameplay PR at PX_REVIEW_FIRST_PR without the label is refused" 1
  printed "$who: names the px fix" "lacks the 'px-reviewed' label"
  px_run "$s" $((px_first + 5)) "$gpl"
  exited "$who: a gameplay PR above PX_REVIEW_FIRST_PR without the label is refused" 1
  px_run "$s" "$px_first" "$gpx"
  if [[ $out == *"px-reviewed"* ]]; then fail "$who: px-reviewed lets a gameplay PR through (out: $out)"; else pass "$who: px-reviewed lets a gameplay PR through"; fi
  px_run "$s" "$px_first" STUB_LABELS=infra
  if [[ $out == *"px-reviewed"* ]]; then fail "$who: a non-gameplay PR is unaffected (out: $out)"; else pass "$who: a non-gameplay PR is unaffected"; fi
done
px_run "$mark" "$px_first" "$gpl"
not_logged "mark refuses a gameplay PR without px-reviewed before writing anything" "^gh api -X POST"
px_run "$mark" "$px_first" "$gpx"
exited "mark allows a gameplay PR with px-reviewed" 0
count "the px check reads no comments (no lookup that can fail open)" "comments?per_page" 0

finish
