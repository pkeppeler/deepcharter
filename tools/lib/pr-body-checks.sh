# Sourced by tools/merge-pr.sh and tools/mark-review-passed.sh: the one copy of the PR body and label checks
# (closing reference, sign-off, demo, map). The caller sets $repo and $pr first.
# Each failed check calls refuse, which prints one "REFUSED:" line naming the fix and exits 1.
# Compatible with bash 3.2.

# A local `git replace` would answer for a commit with another, so the gate's git calls follow none (#2805).
export GIT_NO_REPLACE_OBJECTS=1

refuse() {
  echo "REFUSED: PR #$pr $1" >&2
  exit 1
}

# shellcheck source=gh-rest.sh
source "$(dirname "${BASH_SOURCE[0]}")/gh-rest.sh"
# shellcheck source=gate-paths.sh
source "$(dirname "${BASH_SOURCE[0]}")/gate-paths.sh"
# shellcheck source=cost-paths.sh
source "$(dirname "${BASH_SOURCE[0]}")/cost-paths.sh"
# shellcheck source=cost-reach.sh
source "$(dirname "${BASH_SOURCE[0]}")/cost-reach.sh"

pr_field() { pr_get "$pr" "$1"; }

# The issues the body closes. REST has no closingIssuesReferences (it is GraphQL only, #788), so the body is read for
# GitHub's closing keywords by tools/closing_refs.py, the one grammar (tools/roadmap.py imports it too). One owner/repo#N
# per line; refs in this repo print as #N. Reads the body live, so merge-pr.sh calls it again right before the merge.
# Sets $closes.
closing_set() {
  local text refs here
  here=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
  text=$(pr_field '.body // ""') || refuse "has no readable closing references"
  refs=$(printf '%s\n' "$text" | "$here/py" "$here/closing_refs.py" "$repo") || refuse "has no readable closing references"
  closes=$(tr '\n' ' ' <<<"$refs")
  closes=${closes% }
}

# The PR must close exactly the issue its branch (<issue>-<slug>) is named for.
# Sets $branch, $issue, $body and $closes (not in a subshell, so a refusal exits the script).
check_closing_reference() {
  branch=$(pr_field .head.ref) || refuse "has no readable head branch"
  if [[ $branch == renovate/* ]]; then
    refuse "has head branch '$branch', not <issue>-<slug>: Renovate rewrites its body. File an issue, push Renovate's commits to <issue>-<slug> (regenerate locks and gradle/verification-metadata.xml if a Gradle version changed), open a PR that closes it, close this one with a pointer"
  fi
  [[ $branch =~ ^([0-9]+)- ]] || refuse "has head branch '$branch', not <issue>-<slug>"
  issue=${BASH_REMATCH[1]}
  body=$(pr_field '.body // ""') || refuse "has no readable body"
  closing_set
  [[ -n $closes ]] || refuse "has no closing reference (put 'Closes #$issue' in the body)"
  [[ $closes == "#$issue" ]] \
    || refuse "body closes $closes but branch $branch is for issue #$issue only (the closing set must be exactly {#$issue}): mention any other issue in prose, not after a closing keyword, and close it by hand after the merge"
}

# Another player's ticket waits for the user's sign-off (#2258, .claude/CLAUDE.md "Backlog and state"), so no PR may close
# an issue labelled needs-signoff. These are the closing ISSUE's labels, not the PR's. Fails closed. Needs $issue.
check_signoff() {
  local issue_labels
  gh_list issue_labels "repos/$repo/issues/$issue/labels?per_page=100" '.[].name' \
    || refuse "could not read the labels of issue #$issue, so its sign-off is unknown: $gh_list_err"
  ! grep -qxF needs-signoff <<<"$issue_labels" \
    || refuse "closes #$issue, which is labelled 'needs-signoff': another player filed it and the user has not signed off. Ask the user; once they accept it, record a **User decision (<date>)** comment on #$issue and swap the label for 'signed-off'"
}

# Sets $labels; has_label <name> tests it.
load_labels() { labels=$(pr_field '.labels[].name') || refuse "has no readable labels"; }
has_label() { grep -qxF -- "$1" <<<"$labels"; }

# Sets $pr_files: one status, path and previous path (or empty) per line.
load_pr_files() {
  gh_list pr_files "repos/$repo/pulls/$pr/files?per_page=100" '.[] | [.status, .filename, (.previous_filename // "")] | @tsv' \
    || refuse "could not read its changed files: $gh_list_err"
}

# In-game code (src/main/, src/client/, src/lang/) needs a demo: the `demo` label and a
# pr-media/<n>/ image in the body, or the `no-demo` label and a `No demo: <reason>`
# line. Linked or embedded pr-media media needs the `demo` label, so the label stays true.
# Needs $pr_files, $labels and $body.
check_demo() {
  local demo_fix media_any media_own in_game path previous
  demo_fix="record with tools/record-evidence.sh and tools/pr-media.sh, embed the pr-media/$pr/ image in the body and label it 'demo'; or label it 'no-demo' and add a body line 'No demo: <reason>'"
  media_any='pr-media/[0-9]+/[^[:space:]()]+\.(gif|png)'
  media_own="pr-media/$pr/[^[:space:]()]+\\.(gif|png)"
  if grep -qE "$media_any" <<<"$body" && ! has_label demo; then
    refuse "links or embeds pr-media media but lacks the 'demo' label (label it 'demo', or remove the media)"
  fi
  in_game=
  while IFS=$'\t' read -r _ path previous; do
    if [[ $path =~ ^src/(main|client|lang)/ || $previous =~ ^src/(main|client|lang)/ ]]; then
      in_game=$path
      break
    fi
  done <<<"$pr_files"
  [[ -n $in_game ]] || return 0
  if has_label demo && has_label no-demo; then
    refuse "changes in-game code ($in_game) but has both the 'demo' and 'no-demo' labels; keep one"
  elif has_label demo; then
    grep -qE "$media_own" <<<"$body" \
      || refuse "changes in-game code ($in_game) with the 'demo' label but its body embeds no pr-media/$pr/ .gif or .png: $demo_fix"
  elif has_label no-demo; then
    grep -qE '^No demo:[[:space:]]*[^[:space:]]' <<<"$body" \
      || refuse "changes in-game code ($in_game) with the 'no-demo' label but its body has no 'No demo: <reason>' line"
  else
    refuse "changes in-game code ($in_game) with no demo: $demo_fix"
  fi
}

no_map_change() { grep -qE '^No map change:[[:space:]]*[^[:space:]]' <<<"$body"; }

# A `gameplay` PR changes what the game has, so it must change the feature map
# (docs/feature-map/map.json, #510) or say why not with a body line `No map change: <reason>`.
# Needs $pr_files, $labels and $body.
check_map_change() {
  local map_changed path
  has_label gameplay || return 0
  map_changed=
  while IFS=$'\t' read -r _ path _; do
    [[ $path == docs/feature-map/map.json ]] && map_changed=1
  done <<<"$pr_files"
  if [[ -z $map_changed ]]; then
    no_map_change \
      || refuse "is labelled 'gameplay' but does not change docs/feature-map/map.json: update the map (skill .claude/skills/feature-map/SKILL.md) or add a body line 'No map change: <reason>'"
  fi
}

# The map's content must not go stale (#510): a node whose refs cite the issue this PR closes (or the PR itself) must be
# `built` in the map at the PR head, so whoever merges a feature also flips its node. A body line `No map change: <reason>`
# skips this. A branch from before the map exists has no map.json at its head and is not checked. The gh --jq filter runs on
# the file's JSON; the stub in the tests answers with the lines it would print: node id, status, the ref that matched.
# Needs $sha, $issue and $body.
check_map_fresh() {
  local cited_any map_read stale_nodes stale_id stale_status stale_ref
  ! no_map_change || return 0
  cited_any=". == \"#$issue\" or . == \"#$pr\""
  map_read=0
  stale_nodes=$(gh api "repos/$repo/contents/docs/feature-map/map.json?ref=$sha" -H "Accept: application/vnd.github.raw+json" \
    --jq ".nodes[] | select(.status != \"built\") | select(any(.refs[]?; $cited_any)) | [.id, .status, (.refs | map(select($cited_any)) | .[0])] | @tsv" 2>&1) \
    || map_read=1
  if [[ $map_read -eq 1 ]]; then
    [[ $stale_nodes == *"HTTP 404"* ]] || refuse "has no readable docs/feature-map/map.json at $sha: $stale_nodes"
  elif [[ -n $stale_nodes ]]; then
    IFS=$'\t' read -r stale_id stale_status stale_ref <<<"$(head -1 <<<"$stale_nodes")"
    refuse "has the feature map node '$stale_id' citing $stale_ref, which this PR closes or is, but the node is still $stale_status: set it built in docs/feature-map/map.json (skill .claude/skills/feature-map/SKILL.md), drop the ref, or add a body line 'No map change: <reason>'"
  fi
}

# A `gameplay` PR numbered PX_REVIEW_FIRST_PR or above also needs the label `px-reviewed`, set after the
# player-experience reviewer's cycle-2 PASS (skill .claude/skills/player-experience/SKILL.md). A lower number, a PR that
# was open when this check merged, is exempt, with no lookup that could fail open. The label is not pinned to a sha:
# cycle 2 re-judges after any push. Needs $pr.
PX_REVIEW_FIRST_PR=1588
check_px_review() {
  has_label gameplay || return 0
  [[ $pr -ge $PX_REVIEW_FIRST_PR ]] || return 0
  ! has_label px-reviewed || return 0
  refuse "is labelled 'gameplay' but lacks the 'px-reviewed' label: run player-experience-reviewer (cycle 1, cycle 2) and label the PR after its PASS"
}

# A PR that changes gate code (tools/gate-map.txt says which paths) must say what `tools/gate-sweep.sh <pr>` found among the open
# PRs, so a new or tightened gate does not break review-passed PRs after it lands (#1639): a body line
# `Gate sweep (<sha>): none affected` or `Gate sweep (<sha>): #N fixed, #M notified`, where <sha> is the PR head the sweep ran
# at and must be an ancestor of (or be) the current head. A PR with no gate file that can be swept has a line of its own
# instead (check_nothing_swept). When the map alone says that of every gate file, a swept line is refused: no sweep can print
# one. A file that has nothing to run only because of what the tree holds (a script that registers no check, a list no script
# names, a removed file) is not judged on a swept line: that would take a fetch on every gate PR. The line is a prompt to
# look, not proof the sweep ran. A PR numbered below GATE_SWEEP_FIRST_PR was open before the rule and is exempt. Needs
# $pr_files, $pr, $sha and $body.
GATE_SWEEP_FIRST_PR=1643
NOTHING_SWEPT_FORM="'$(nothing_swept_line '<sha>' '<file>, <file>')'"
SWEPT_FORMS="'Gate sweep (<sha>): none affected' or 'Gate sweep (<sha>): #N fixed, #M notified'"
check_gate_sweep() {
  local path previous swept unswept_line map_unswept=1
  local pr_ref='#[0-9]+ (fixed|notified)'
  local -a gate_files=()
  [[ $pr -ge $GATE_SWEEP_FIRST_PR ]] || return 0
  while IFS=$'\t' read -r _ path previous; do
    ! is_gate_path "$path" || gate_files+=("$path")
    ! is_gate_path "$previous" || gate_files+=("$previous")
  done <<<"$pr_files"
  [[ ${#gate_files[@]} -gt 0 ]] || return 0
  for path in "${gate_files[@]}"; do
    gate_map_unswept "$path" || map_unswept=
  done
  swept=$(sed -nE "s/^Gate sweep \(([0-9a-f]{7,40})\): (none affected|$pr_ref(, $pr_ref)*)[[:space:].]*\$/\1/p" <<<"$body" | head -1)
  unswept_line=$(sed -nE '/^Gate sweep \([0-9a-f]{7,40}\): nothing swept/p' <<<"$body" | head -1)
  if [[ -n $swept ]]; then
    [[ -z $map_unswept ]] \
      || refuse "has a 'Gate sweep' line that says a sweep ran, but none of its gate files can be swept (first ${gate_files[0]}): replace it with $NOTHING_SWEPT_FORM, as tools/gate-sweep.sh $pr prints it"
    check_sweep_sha "$swept"
  elif [[ -n $unswept_line ]]; then
    check_nothing_swept "$unswept_line" "${gate_files[@]}"
  elif [[ -n $map_unswept ]]; then
    refuse "changes gate code (${gate_files[0]}), none of which can be swept, but its body has no $NOTHING_SWEPT_FORM line: run tools/gate-sweep.sh $pr, check by hand what it lists, and finish the line it prints"
  else
    refuse "changes gate code (${gate_files[0]}) but its body has no $SWEPT_FORMS line, or, when no gate file can be swept, $NOTHING_SWEPT_FORM: run tools/gate-sweep.sh $pr, fix or notify each PR it lists, and paste the line it prints"
  fi
}

# full_sha <short sha>: sets $full to the commit git here reads it as. A tag or branch named like a short sha wins over it,
# in git and at GitHub, so a body line's sha is resolved once and only the full sha is used from then on. Fails when the
# name is not read as a commit that starts with it.
full_sha() {
  full=$(git rev-parse --verify -q "$1^{commit}" 2>/dev/null) || full=
  [[ $full == "$1"* ]]
}

# check_sweep_sha <sha>: the sha of a Gate sweep line is the head $sha or an ancestor of it. Fails closed: a compare that
# cannot be read leaves the sha unverified, and an unverified sha is not let through. Needs $pr and $sha.
check_sweep_sha() {
  local status full fetch_doubt=
  if ! full_sha "$1"; then
    fetch_main_and_head || refuse "has a 'Gate sweep ($1)' line that cannot be checked: $fetch_doubt; fix that and retry"
    full_sha "$1" \
      || refuse "has a 'Gate sweep ($1)' line, but git here does not read that sha as one commit (it is not a commit of this PR, or a tag or branch has its name): retry, and if it persists write the full sha in the line, or run tools/gate-sweep.sh $pr again and update the line"
  fi
  status=$(gh api "repos/$repo/compare/$full...$sha" --jq .status 2>/dev/null) || status=
  [[ -n $status ]] \
    || refuse "has a 'Gate sweep ($1)' line, but the sweep sha could not be verified against the head $sha (GitHub did not answer the compare, or the sha is not a commit of this PR): retry, and if it persists run tools/gate-sweep.sh $pr again and update the line"
  [[ $status == identical || $status == ahead ]] \
    || refuse "has a 'Gate sweep ($1)' line for a commit that is not an ancestor of the head $sha (compare: $status): the branch was rebased or reset since the sweep; run tools/gate-sweep.sh $pr again and update the line"
}

# check_nothing_swept <line> <gate file>...: the line of a PR whose gate files have nothing to run (nothing_swept_line in
# tools/lib/gate-paths.sh). The line's claim is not trusted: the files are judged here (sets $unswept_files), and it must name
# every one. Needs $pr, $sha and $body.
check_nothing_swept() {
  local line=$1 measured named hand path sweepable=
  shift
  # A file name may hold parentheses, so the list ends at `). Checked by hand:`.
  [[ $line =~ ^Gate\ sweep\ \(([0-9a-f]+)\):\ nothing\ swept\ \((.*)\)\.\ Checked\ by\ hand:(.*)$ ]] \
    || refuse "has a 'nothing swept' line that is not of the form $NOTHING_SWEPT_FORM: run tools/gate-sweep.sh $pr and paste the line it prints"
  measured=${BASH_REMATCH[1]}
  named=", ${BASH_REMATCH[2]}, "
  hand=${BASH_REMATCH[3]}
  [[ $hand != *"$NOTHING_SWEPT_HAND"* && $(wc -w <<<"$hand") -ge 3 ]] \
    || refuse "has a 'nothing swept' line with the tool's placeholder, or under three words, after 'Checked by hand:': do the manual steps tools/gate-sweep.sh $pr lists, then finish $NOTHING_SWEPT_FORM with what you checked, on that same line"
  check_sweep_sha "$measured"
  judge_unswept "$@"
  for path in "$@"; do
    [[ $'\n'"$unswept_files"$'\n' == *$'\n'"$path"$'\n'* ]] || sweepable=$path
  done
  [[ -z $sweepable ]] \
    || refuse "has a 'nothing swept' line, but the gate file $sweepable can be swept: run tools/gate-sweep.sh $pr and replace the line with the $SWEPT_FORMS line it prints"
  while IFS= read -r path; do
    [[ $named == *", $path, "* ]] \
      || refuse "has a 'nothing swept' line that does not name the gate file $path: check it by hand too, then list it in $NOTHING_SWEPT_FORM, as tools/gate-sweep.sh $pr prints it"
  done <<<"$unswept_files"
}

# judge_unswept <gate file>...: sets $unswept_files to those with nothing to run, judged as tools/gate-sweep.sh judges them: on
# the head $sha merged with origin/main. Only what the judgment reads is written out: gradle/ and the files themselves.
judge_unswept() {
  local merged dir files path ok=1 fetch_doubt=
  fetch_main_and_head || refuse "has a 'nothing swept' line that cannot be checked: $fetch_doubt; fix that and retry"
  merged=$(git merge-tree --write-tree origin/main "$sha" 2>&1) \
    || refuse "has a 'nothing swept' line that cannot be checked: git could not merge $sha with origin/main (${merged//$'\n'/ }): merge main into the branch, push, and run tools/gate-sweep.sh $pr again"
  merged=${merged%%$'\n'*}
  # shellcheck disable=SC2015 # either command failing is the refusal
  files=$(git -c core.quotePath=false ls-tree -r --name-only "$merged" -- gradle "$@") && dir=$(mktemp -d) \
    || refuse "has a 'nothing swept' line that cannot be checked: could not list the merged tree into a temporary directory; retry"
  while IFS= read -r path; do
    [[ -n $path ]] || continue
    mkdir -p "$dir/$(dirname "$path")" && git show "$merged:$path" >"$dir/$path" || ok=
  done <<<"$files"
  [[ -z $ok ]] || unswept_files=$(gate_unswept_files "$dir" "$@") || ok=
  rm -rf "${dir:?}"
  [[ -n $ok ]] || refuse "has a 'nothing swept' line that cannot be checked: could not read the gate files of $sha; retry"
}

# cost_code_untouched <old rev> <new rev> <path>...: 0 only when tools/cost_inert.py proves that neither a listed path
# nor any other worldgen path that differs between the two revisions differs in anything a generating chunk reads: Java in
# comments alone (#2219, ADR 0247), a biome file in the keys that tool lists (#2442). The other paths come from git, so once
# GitHub lists one worldgen path, what its list leaves out is still judged. Returns 1 on any doubt, the reason in
# $cost_doubt. $cost_note says why when a biome file differed, for the caller's NOTE line.
cost_code_untouched() {
  local old=$1 new=$2 changed path out tools errors reason status=0
  local -a paths
  shift 2
  cost_note=
  paths=("$@")
  tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
  changed=$(git -c core.quotePath=false diff --name-only --no-renames "$old" "$new" --) \
    || { cost_doubt="git could not list what changed from $old to $new"; return 1; }
  while IFS= read -r path; do
    # git quotes a name with a quote or a control character in it, which no glob would match.
    [[ $path != \"* ]] || { cost_doubt="a changed path has a name git quotes: $path"; return 1; }
    ! is_cost_path "$path" || paths+=("$path")
  done <<<"$changed"
  # stdout is the verdict and stderr the reason: apart, so a warning from uv cannot spoil a verdict.
  errors=$(mktemp) || { cost_doubt="could not create a temporary file"; return 1; }
  out=$("$tools/py" "$tools/cost_inert.py" "$old" "$new" "${paths[@]}" 2>"$errors") || status=$?
  reason=$(grep '^semantic change: ' "$errors" || tail -n 1 "$errors")
  rm -f "$errors"
  [[ $status -eq 0 ]] || { cost_doubt=${reason:-tools/cost_inert.py exited $status}; return 1; }
  if [[ $out =~ ^unread-biome-keys\ ([0-9]+)\ (.+)$ ]]; then
    cost_note="${BASH_REMATCH[1]} changed biome file(s) (first ${BASH_REMATCH[2]}) differ at most in attributes and effects that generating a chunk does not read (tools/cost_inert.py)"
  elif [[ $out != comment-only ]]; then
    cost_doubt="tools/cost_inert.py did not answer 'comment-only': ${out:-$reason}"
    return 1
  fi
}

# fetch_main_and_head: fetches origin/main and the PR head without writing FETCH_HEAD, which a running tools/merge-batch.sh
# reads, and names origin/main's refspec, since a clone's own may not cover main. A shallow clone (a cloud session's) has no
# merge base to trust, so it gets its history first, which can take minutes. Fails with $fetch_doubt set. Needs $pr.
fetch_main_and_head() {
  local -a deepen=()
  [[ $(git rev-parse --is-shallow-repository 2>/dev/null) != true ]] || deepen=(--unshallow)
  git fetch -q --no-write-fetch-head ${deepen[@]+"${deepen[@]}"} origin \
    +refs/heads/main:refs/remotes/origin/main "refs/pull/$pr/head" >/dev/null 2>&1 \
    || { fetch_doubt="could not fetch origin/main and the PR head${deepen[0]+ with the older history of this shallow clone}"; return 1; }
  [[ $(git rev-parse --is-shallow-repository 2>/dev/null) != true ]] \
    || { fetch_doubt="this clone is still shallow, so its merge base cannot be trusted"; return 1; }
}

# cost_pr_untouched <path>...: cost_code_untouched between the PR head $sha and its merge base with origin/main, which is
# the PR's own change: main's tip would add what others landed. Needs $pr and $sha.
cost_pr_untouched() {
  local base fetch_doubt=
  fetch_main_and_head || { cost_doubt=$fetch_doubt; return 1; }
  base=$(git merge-base --all origin/main "$sha" 2>/dev/null) || base=
  [[ $base =~ ^[0-9a-f]{40}$ ]] || { cost_doubt="found no single merge base of origin/main and $sha"; return 1; }
  cost_code_untouched "$base" "$sha" "$@"
}

# A PR that changes worldgen (tools/cost-paths.txt says which paths) must carry the paired cost gate's verdict (ADR 0124): a
# body line `Cost pair (<sha>): every band within, N pairs against <base sha>` as tools/cost-pair.sh prints it, or, for a
# cost the PR means to add, `Cost pair (<sha>): over, accepted: <why>` with a reason of three words or more for the reviewer
# to judge. Either names the bands judged, which must hold every band the change reaches (cost_line_covers). <sha> is the head
# the gate measured; it must be an ancestor of (or be) the current head, and no worldgen path
# may change between the two. A worldgen change that no generating chunk reads counts as none, both for the PR as a whole,
# which then owes no line, and after the measured sha (cost_code_untouched). The line is a prompt to measure, not proof the run
# happened. A PR numbered below COST_PAIR_FIRST_PR was open before the rule and is exempt. Needs $pr_files, $pr, $sha and
# $body.
COST_PAIR_FIRST_PR=1738
check_cost_pair() {
  local path previous line measured verdict full answer status listed names cost_doubt="" cost_note=""
  local -a cost_files=() later=()
  [[ $pr -ge $COST_PAIR_FIRST_PR ]] || return 0
  while IFS=$'\t' read -r _ path previous; do
    ! is_cost_path "$path" || cost_files+=("$path")
    ! is_cost_path "$previous" || cost_files+=("$previous")
  done <<<"$pr_files"
  [[ ${#cost_files[@]} -gt 0 ]] || return 0
  if cost_pr_untouched "${cost_files[@]}"; then
    [[ -z $cost_note ]] || echo "NOTE: PR #$pr owes no cost pair: $cost_note"
    return 0
  fi
  line=$(grep -E '^Cost pair \([0-9a-f]{7,40}\): ' <<<"$body" | head -1 | tr -d '\r' || true)
  measured=$(sed -nE 's/^Cost pair \(([0-9a-f]{7,40})\): .*/\1/p' <<<"$line")
  verdict=${line#*): }
  verdict=${verdict%%[[:space:].]}
  if [[ ! $verdict =~ ^every\ band\ within,\ [0-9]+\ pairs\ against\ [0-9a-f]{7,40}(,\ judged(\ [a-z0-9_]+)+)?$ ]] \
    && ! { [[ $verdict =~ ^over,(\ judged(\ [a-z0-9_]+)+,)?\ accepted:\ ([^\<].*)$ ]] && [[ $(wc -w <<<"${BASH_REMATCH[3]}") -ge 3 ]]; }; then
    measured=
  fi
  [[ -n $measured ]] \
    || refuse "changes worldgen (${cost_files[0]}) but its body has no 'Cost pair (<sha>): every band within, N pairs against <sha>, judged <band> ...' or 'Cost pair (<sha>): over, judged <band> ..., accepted: <why, three words or more>' line: run tools/cost-pair.sh at the head on a quiet machine and paste the body line it prints (a change that no generating chunk reads needs none, but this one is not proved so: $cost_doubt)"
  full_sha "$measured" \
    || refuse "has a 'Cost pair ($measured)' line, but git here does not read that sha as one commit (it is not a commit of this PR, it could not be fetched, or a tag or branch has its name): retry, and if it persists write the full sha in the line, or run tools/cost-pair.sh again at the head and update the line"
  # Fail closed, as the gate sweep's check does: an unreadable compare leaves the sha unverified.
  answer=$(gh api "repos/$repo/compare/$full...$sha" --jq '.status, (.files // [] | length), (.files[]? | .filename, .previous_filename // empty)' 2>/dev/null) || answer=
  status=$(head -1 <<<"$answer")
  [[ -n $status ]] \
    || refuse "has a 'Cost pair ($measured)' line, but that sha could not be verified against the head $sha (GitHub did not answer the compare, or the sha is not a commit of this PR): retry, and if it persists run tools/cost-pair.sh again and update the line"
  [[ $status == identical || $status == ahead ]] \
    || refuse "has a 'Cost pair ($measured)' line for a commit that is not an ancestor of the head $sha (compare: $status): run tools/cost-pair.sh again at the head and update the line"
  cost_line_covers "$verdict" "$full" \
    || refuse "has a 'Cost pair ($measured)' line that does not cover what the change reaches: $cost_doubt"
  listed=$(tail -n +3 <<<"$answer")
  # GitHub's compare lists at most 300 files, so a full list may hide a worldgen change: git has them all (#2797). The two
  # commits are here, fetched by cost_pr_untouched. GitHub's names are judged too, in case git lists too little.
  if [[ $(sed -n 2p <<<"$answer") -ge 300 ]]; then
    names=$(git -c core.quotePath=false diff --name-only --no-renames --no-relative "$full" "$sha" -- 2>/dev/null) || names=
    [[ -n $names ]] \
      || refuse "has a 'Cost pair ($measured)' line, but there are too many files since it for GitHub's compare, and git could not list them whole: retry, and if it persists run tools/cost-pair.sh again at the head and update the line"
    [[ $'\n'$names != *$'\n"'* ]] \
      || refuse "has a 'Cost pair ($measured)' line, but a file changed since it has a name git quotes, which no worldgen path can be matched with: run tools/cost-pair.sh again at the head and update the line"
    listed=$names$'\n'$listed
  fi
  while IFS= read -r path; do
    ! is_cost_path "$path" || later+=("$path")
  done <<<"$listed"
  [[ ${#later[@]} -gt 0 ]] || return 0
  cost_code_untouched "$full" "$sha" "${later[@]}" \
    || refuse "has a 'Cost pair ($measured)' line, but the worldgen path ${later[0]} changed after it: run tools/cost-pair.sh again at the head and update the line (not proved to be something no generating chunk reads: $cost_doubt)"
  [[ -z $cost_note ]] || echo "NOTE: PR #$pr needs no new cost pair for the changes since $measured: $cost_note"
}

# A PR that moves the game's balance says so (#2294, ADR 0222). balance/snapshot.txt is the progression model's answer, so a
# change to it is a change a player feels, whatever file caused it: the body needs `Balance change: <what and why>`, three
# words or more for the reviewer to judge. Needs $pr_files and $body.
check_balance_change() {
  local path previous reason
  while IFS=$'\t' read -r _ path previous; do
    if [[ $path == balance/snapshot.txt || $previous == balance/snapshot.txt ]]; then
      reason=$(sed -nE 's/^Balance change:[[:space:]]*([^<[:space:]].*)$/\1/p' <<<"$body" | head -1)
      [[ $(wc -w <<<"$reason") -ge 3 ]] \
        || refuse "changes the balance (balance/snapshot.txt) but its body has no 'Balance change: <what and why>' line of three words or more: read the file's diff and say what moves for a player and why it should"
    fi
  done <<<"$pr_files"
}

# A PR that changes what the balance has to keep to links the user's decision (#2315, ADR 0229): balance/limits.txt is the
# user's, and an agent whose price does not fit changes the price. The link has to be to a comment of this repo that starts
# with **User decision. It cannot be told whether the user wrote it: every session posts as them. Adding the file is no
# change to a limit, and a known miss that shrinks or is mended needs no link (only_mends_misses).
# Needs $repo, $pr, $pr_files and $body.
check_balance_limits() {
  local link answer patch
  changes_file balance/limits.txt || return 0
  gh_list patch "repos/$repo/pulls/$pr/files?per_page=100" \
    '.[] | select(.filename == "balance/limits.txt" and .status == "modified") | .patch // ""' \
    || refuse "could not read what it changes in balance/limits.txt: $gh_list_err"
  if only_mends_misses "$patch"; then return 0; fi
  link=$(sed -nE "s#^User decision: (https://github\.com/$repo/(issues|pull)/[0-9]+\#issuecomment-[0-9]+)([^0-9].*)?\$#\1#p" <<<"$body" | head -1)
  [[ -n $link ]] \
    || refuse "changes a limit of the balance (balance/limits.txt) but its body has no 'User decision: <link to the user's comment>' line: the limits are the user's, so change the price, its effect or its place instead, or ask the user"
  answer=$(gh api "repos/$repo/issues/comments/${link##*-}" --jq '.html_url + "\n" + .body' 2>/dev/null) || answer=
  [[ $answer == "$link"$'\n''**User decision'* ]] \
    || refuse "links $link as the user's decision on balance/limits.txt, but that is no comment here that starts with '**User decision' (or GitHub did not answer: retry)"
}

# only_mends_misses <patch>: true when the patch of balance/limits.txt only takes out `miss` lines (#2316), or moves their
# figure towards the range: up for what is too soon, too cheap or a payoff, down for what is too late or too dear.
only_mends_misses() {
  awk '
    /^(@@| |\\|$)/ { next }
    /^[-+]miss .+: [0-9]+(\.[0-9]+)?$/ {
      changed = 1
      figure = $NF
      what = substr($0, 7, length($0) - 6 - length(figure) - 2)
      if (/^-/) was[what] = figure; else is[what] = figure
      next
    }
    { other = 1 }
    END {
      for (what in is) {
        if (!(what in was)) { other = 1; continue }
        low = what ~ /^payoff / || what ~ /too (soon|cheap)$/
        high = what ~ /too (late|dear)$/
        if (is[what] + 0 < was[what] + 0 && !high) other = 1
        if (is[what] + 0 > was[what] + 0 && !low) other = 1
      }
      exit !(changed && !other)
    }' <<<"$1"
}

# A PR that changes the balance model, or where money moves, says why in words a reviewer reads (#2315, ADR 0229). It is
# every file of the model: a judgment, a danger or what counts as stated can mend a miss of balance/limits.txt with no
# value of the game moved (#2316). Adding a file is no change. Needs $pr_files and $body.
check_balance_rules() {
  local state path previous file reason changed='' support=src/gametest/java/io/github/pkeppeler/deepcharter/test/support
  while IFS=$'\t' read -r state path previous; do
    [[ $state != added ]] || continue
    for file in "$path" "$previous"; do
      case $file in
        balance/money-moves.txt | "$support"/balance/* | "$support"/MoneyMoves.java | "$support"/EarlyRunModel.java)
          changed+=" ${file##*/}"
          break ;;
      esac
    done
  done <<<"$pr_files"
  [[ -n $changed ]] || return 0
  reason=$(sed -nE 's/^Balance rules:[[:space:]]*([^<[:space:]].*)$/\1/p' <<<"$body" | head -1)
  [[ $(wc -w <<<"$reason") -ge 3 ]] \
    || refuse "changes how the balance model places a price or answers for it, or where money moves ($changed ) but its body has no 'Balance rules: <why>' line of three words or more: name each new place where money moves, anything the model counted that it now leaves out, and any answer that moves with no value of the game"
}

# changes_file <path>: true when the PR changes, removes or moves the file, false when it adds it. Needs $pr_files.
changes_file() {
  local state path previous
  while IFS=$'\t' read -r state path previous; do
    if [[ $state != added && ( $path == "$1" || $previous == "$1" ) ]]; then return 0; fi
  done <<<"$pr_files"
  return 1
}

# The body, label and file checks, in the order tools/mark-review-passed.sh runs them. check_closing_reference comes first: it
# sets $branch, $issue and $body. PR_LATER_CHECK is the one that is not due until after the last review cycle.
PR_BODY_CHECKS=(check_closing_reference check_signoff check_demo check_map_change check_map_fresh check_px_review
  check_gate_sweep check_cost_pair check_balance_change check_balance_limits check_balance_rules)
PR_LATER_CHECK=check_px_review

# What the merge would refuse on the body, labels and files as they are now, for tools/mark-ready.sh (#2219): every check
# of PR_BODY_CHECKS but PR_LATER_CHECK, each in a subshell so one refusal does not hide the next. Prints the REFUSED lines,
# and an "UNCHECKED: <check>: <output>" line for a check that failed without refusing. Needs $repo, $pr and $sha.
preview_body_checks() {
  local check out
  load_labels
  load_pr_files
  body=$(pr_field '.body // ""') || refuse "has no readable body"
  branch=$(pr_field .head.ref) || refuse "has no readable head branch"
  issue=
  [[ ! $branch =~ ^([0-9]+)- ]] || issue=${BASH_REMATCH[1]}
  for check in "${PR_BODY_CHECKS[@]}"; do
    [[ $check != "$PR_LATER_CHECK" ]] || continue
    # No issue to read: check_closing_reference refuses the branch, and check_map_fresh asks about the PR alone.
    [[ $check != check_signoff || -n $issue ]] || continue
    if out=$("$check" 2>&1) || [[ $out == *"REFUSED: PR #$pr "* ]]; then
      printf '%s\n' "$out"
    else
      echo "UNCHECKED: $check: $(tr '\n' ' ' <<<"$out")"
    fi
  done
}

# All the body and label checks, for a caller that does not need them interleaved with others
# (tools/mark-review-passed.sh). Needs $sha.
check_pr_body_and_labels() {
  local check
  load_labels
  load_pr_files
  for check in "${PR_BODY_CHECKS[@]}"; do
    "$check"
  done
}
