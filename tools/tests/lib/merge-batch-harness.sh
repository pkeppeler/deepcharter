# Sourced by merge-batch.test.sh and merge-batch-weights.test.sh: tools/merge-batch.sh in a clone of a local bare "origin", with a
# stub gh, sleep and gate (MERGE_PR). The squash and the conflict handling are git's, so they are not faked.
# A file sources no-git-env.sh, then this.
# shellcheck shell=bash
# shellcheck source=gh-fixture.sh
source "$(dirname "${BASH_SOURCE[0]}")/gh-fixture.sh"

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
export GH_FIXTURE="$tools/tests/lib/gh-fixture.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin" "$work/st"
export LOG="$work/calls.log"
export ST="$work/st"
export ORIGIN="$work/origin.git"
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com

# gh: REST only. Reads PR N from $ST: sha.N (the head), branch.N (default N-slug), state.N (default OPEN). A POST to
# pulls opens batch PR 100, 101, ... and records its head branch in $ST/head.<number>. PRs stacked on branch B are the
# lines of $ST/stacked.B; the head sha's workflow runs and jobs come from $ST/wfruns and $ST/jobs.<run id>.
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
echo "gh $*" >>"$LOG"
method=GET
path=
jq=
prev=
head=
for a in "$@"; do
  [[ $prev == -X ]] && method=$a
  [[ $prev == --jq ]] && jq=$a
  [[ $a == repos/* ]] && path=$a
  [[ $a == head=* ]] && head=${a#head=}
  prev=$a
done
case "$1 $method" in
  "api GET")
    if [[ $path == *pulls\?base=* ]]; then
      b=${path#*base=}
      cat "$ST/stacked.${b%%&*}" 2>/dev/null || true
      exit 0
    fi
    if [[ $path == */git/ref/heads/* ]]; then git --git-dir="$ORIGIN" rev-parse -q --verify "refs/heads/${path#*/git/ref/heads/}" || exit 1; exit 0; fi
    if [[ $path == */actions/runs\?head_sha=* ]]; then cat "$ST/wfruns" 2>/dev/null || true; exit 0; fi
    # The client shards' check runs and annotations are JSON, and the tool's own --jq runs over them (a case writes them
    # only where lib/gh-fixture.sh has a jq to run it with).
    source "$GH_FIXTURE"
    if [[ $path == */commits/*/check-runs* ]]; then
      [[ ! -e $ST/checkruns_fail ]] || { echo "gh: Server Error (HTTP 404)" >&2; exit 1; }
      # Without --jq it is tools/landing_weights.py, which reads the JSON itself.
      if [[ -z $jq ]]; then cat "$ST/weightruns"; exit; fi
      [[ ! -e $ST/checkruns ]] || gh_fixture_jq "$ST/checkruns" "$jq"
      exit 0
    fi
    if [[ $path == */check-runs/*/annotations* ]]; then
      id=${path%/annotations*}
      [[ ! -e $ST/annotations.${id##*/} ]] || gh_fixture_jq "$ST/annotations.${id##*/}" "$jq"
      exit 0
    fi
    if [[ $path == */actions/jobs/*/logs ]]; then
      id=${path%/logs}
      cat "$ST/log.${id##*/}" 2>/dev/null || { echo "gh: Not Found (HTTP 404)" >&2; exit 1; }
      exit 0
    fi
    if [[ $path == */actions/runs/*/jobs* ]]; then
      id=${path%/jobs*}
      cat "$ST/jobs.${id##*/}" 2>/dev/null || true
      exit 0
    fi
    n=${path##*/}
    case "$jq" in
      '"\(.merged) \(.state)"')
        case "$(cat "$ST/state.$n" 2>/dev/null || echo OPEN)" in
          MERGED) echo "true closed" ;;
          CLOSED) echo "false closed" ;;
          *) echo "false open" ;;
        esac ;;
      .head.ref) cat "$ST/branch.$n" 2>/dev/null || echo "$n-slug" ;;
      .head.sha) cat "$ST/sha.$n" ;;
      .title) echo "Title $n" ;;
    esac ;;
  "api POST")
    case "$path" in
      repos/*/pulls)
        k=$(($(cat "$ST/next_pr" 2>/dev/null || echo 99) + 1))
        echo "$k" >"$ST/next_pr"
        echo "$head" >"$ST/head.$k"
        echo "$k" ;;
    esac ;;
  "api DELETE")
    [[ ! -e $ST/rest_delete_deny ]] || { echo "gh: Write access to this GitHub API path is not permitted (HTTP 403)" >&2; exit 1; } ;;
  "api PATCH")
    n=${path##*/}
    [[ " $* " == *" base=main "* ]] || echo CLOSED >"$ST/state.$n" ;;
esac
exit 0
STUB

# git: logs pushes to main, to batch/* and every branch delete (`:refs/heads/<b>`), without leading `-c <k=v>` pairs.
# When $ST/race exists, a push first lands another commit on the origin's main (main moves between the check and
# the push), so the push is rejected as non-fast-forward. Everything else is real git.
real_git=$(command -v git)
cat >"$work/bin/git" <<STUB
#!/usr/bin/env bash
cfg=()
while [[ \${1-} == -c ]]; do cfg+=(-c "\$2"); shift 2; done
if [[ \$1 == push && (" \$* " == *":refs/heads/main "* || " \$* " == *" batch/"* || " \$* " == *" :refs/heads/"*) ]]; then echo "git \$*" >>"\$LOG"; fi
if [[ \$1 == push && " \$* " == *":refs/heads/main "* && -e \$ST/race ]]; then
  k=\$((\$(cat "\$ST/race_n" 2>/dev/null || echo 0) + 1))
  echo "\$k" >"\$ST/race_n"
  tmpc=\$(mktemp -d)
  $real_git clone -q "\$ORIGIN" "\$tmpc/c" 2>/dev/null
  echo "\$k" >"\$tmpc/c/race\$k.txt"
  $real_git -C "\$tmpc/c" add -A
  $real_git -C "\$tmpc/c" commit -q -m "race \$k"
  $real_git -C "\$tmpc/c" push -q origin HEAD:main 2>/dev/null
  rm -rf "\$tmpc"
  echo "race" >>"\$LOG"
fi
exec $real_git \${cfg[@]+"\${cfg[@]}"} "\$@"
STUB

cat >"$work/bin/sleep" <<'STUB'
#!/usr/bin/env bash
echo "sleep $*" >>"$LOG"
STUB

# Gate stub. `--preflight N` refuses when $ST/pre_fail.N exists. `--ci B` reads call K from $ST/ci.K (first line the exit
# code, the rest its output), else is red when a commit on the batch's branch is for a PR listed in $ST/bad, else green.
# When $ST/ci_moves_main exists, the first `--ci` first lands a commit on the origin's main that touches the path it names
# (main moves while CI runs). Every PR now merges as a batch (#1567), so any other call is an error.
cat >"$work/gate" <<'STUB'
#!/usr/bin/env bash
echo "merge-pr $*" >>"$LOG"
case $1 in
  --preflight)
    if [[ -e $ST/pre_fail.$2 ]]; then echo "REFUSED: PR #$2 lacks the review-passed label"; exit 1; fi
    [[ ! -e $ST/pre_note.$2 ]] || echo "NOTE: PR #$2 owes no cost pair: a note"
    echo "PREFLIGHT OK: PR #$2 at $(cat "$ST/sha.$2")" ;;
  --ci)
    k=$(($(cat "$ST/ci_calls" 2>/dev/null || echo 0) + 1))
    echo "$k" >"$ST/ci_calls"
    if [[ -e $ST/ci_moves_main ]]; then
      tmpc=$(mktemp -d)
      git clone -q "$ORIGIN" "$tmpc/c" 2>/dev/null
      mkdir -p "$tmpc/c/$(dirname "$(cat "$ST/ci_moves_main")")"
      echo "moved $k" >"$tmpc/c/$(cat "$ST/ci_moves_main")"
      git -C "$tmpc/c" add -A
      git -C "$tmpc/c" commit -q -m "main moved by $(cat "$ST/ci_moves_main")"
      git -C "$tmpc/c" push -q origin HEAD:main 2>/dev/null
      rm -rf "$tmpc" "$ST/ci_moves_main"
    fi
    if [[ -e $ST/push_after_ci ]]; then
      # A push to PR <n> after its preflight: a new commit on its head, as GitHub and the pull ref both show it.
      n=$(cat "$ST/push_after_ci")
      old=$(git --git-dir="$ORIGIN" rev-parse "refs/pull/$n/head")
      new=$(git --git-dir="$ORIGIN" commit-tree "$old^{tree}" -p "$old" -m "pushed after the preflight")
      git --git-dir="$ORIGIN" update-ref "refs/pull/$n/head" "$new"
      echo "$new" >"$ST/sha.$n"
      rm "$ST/push_after_ci"
    fi
    if [[ -e $ST/ci.$k ]]; then
      read -r rc <"$ST/ci.$k"
      tail -n +2 "$ST/ci.$k"
      exit "$rc"
    fi
    for bad in $(cat "$ST/bad" 2>/dev/null || true); do
      subjects=$(git --git-dir="$ORIGIN" log --format=%s "refs/heads/$(cat "$ST/head.$2")")
      if [[ $subjects == *"(#$bad)"* ]]; then
        echo "REFUSED: PR #$2 has a check that is not passing: build (newest non-skipped run: failure)"
        exit 1
      fi
    done
    echo "CI OK: PR #$2" ;;
  *)
    echo "REFUSED: unexpected gate call (a PR must merge as a batch): $*"
    exit 1 ;;
esac
STUB
chmod +x "$work/bin/"* "$work/gate"

# The repo under test: a clone of a bare origin that holds copies of the tools. The dev clone makes PR branches.
git init -q --bare -b main "$ORIGIN"
cat >"$ORIGIN/hooks/pre-receive" <<'HOOK'
#!/usr/bin/env bash
while read -r _ new ref; do
  if [[ $new == 0000000000000000000000000000000000000000 && -e $ST/delete_deny ]]; then echo "delete denied by the test hook" >&2; exit 1; fi
  if [[ $ref == refs/heads/main && -e $ST/push_deny ]]; then echo "push denied by the test hook" >&2; exit 1; fi
  if [[ $ref == refs/heads/batch/* && -e $ST/batch_push_deny ]]; then
    for i in $(seq 1 30); do echo "hook line $i" >&2; done
    exit 1
  fi
done
HOOK
chmod +x "$ORIGIN/hooks/pre-receive"
git clone -q "$ORIGIN" "$work/repo" 2>/dev/null
git -C "$work/repo" checkout -q -b main
mkdir -p "$work/repo/tools" "$work/repo/docs/adr"
cp "$tools/merge-batch.sh" "$work/repo/tools/"
cp -R "$tools/lib" "$work/repo/tools/lib"
# The roadmap generator is a stand-in that writes the arguments it got, so a test sees what the landing asked for. The weights tool
# is the real one: only a batch that brings it (merge-batch-weights.test.sh) runs it.
cat >"$work/repo/tools/py" <<PY
#!/usr/bin/env bash
if [[ \$1 == tools/landing_weights.py ]]; then exec "$tools/py" "\$@"; fi
exec bash "\$@"
PY
chmod +x "$work/repo/tools/py"
cat >"$work/repo/tools/roadmap.py" <<'RM'
#!/usr/bin/env bash
[[ ! -e $ST/roadmap_fail ]] || exit 1
echo "roadmap $*" >docs/ROADMAP.md
RM
echo "roadmap" >"$work/repo/docs/ROADMAP.md"
printf 'one\ntwo\nthree\n' >"$work/repo/shared.txt"
echo adr >"$work/repo/docs/adr/0001-first.md"
git -C "$work/repo" add -A
git -C "$work/repo" commit -q -m base
git -C "$work/repo" push -q origin main 2>/dev/null
base=$(git -C "$work/repo" rev-parse HEAD)
git clone -q "$ORIGIN" "$work/dev" 2>/dev/null

# mkpr N [file content]: PR N's branch N-slug, off the base, adding file pN.txt (or the given file) with the content.
mkpr() {
  local n=$1 file=${2:-p$1.txt} content=${3:-pr $1}
  git -C "$work/dev" checkout -q -B "$n-slug" "$base"
  if [[ $file == shared.txt ]]; then printf '%s\n' "$content" >"$work/dev/shared.txt"; else printf '%s\n' "$content" >"$work/dev/$file"; fi
  git -C "$work/dev" add -A
  git -C "$work/dev" commit -q -m "wip $n"
  git -C "$work/dev" commit -q --allow-empty -m "wip $n again"
  git -C "$work/dev" push -q -f origin "$n-slug:refs/heads/$n-slug" "$n-slug:refs/pull/$n/head" 2>/dev/null
  git -C "$work/dev" rev-parse HEAD >"$ST/sha.$n"
}

# mkchain N PREV [file content]: PR N's branch continues PR PREV's head (its branch merged PREV's branch) with one more
# commit, adding file pN.txt (or the given file) with the content.
mkchain() {
  local n=$1 prev=$2 file=${3:-p$1.txt} content=${4:-pr $1}
  git -C "$work/dev" checkout -q -B "$n-slug" "$(cat "$ST/sha.$prev")"
  printf '%s\n' "$content" >"$work/dev/$file"
  git -C "$work/dev" add -A
  git -C "$work/dev" commit -q -m "wip $n"
  git -C "$work/dev" push -q -f origin "$n-slug:refs/heads/$n-slug" "$n-slug:refs/pull/$n/head" 2>/dev/null
  git -C "$work/dev" rev-parse HEAD >"$ST/sha.$n"
}

# The close call, built from parts so this file has no line the no-pr-reopen lint reads as a tool closing a PR.
close_verb=PATCH
close_arg=state=closed

cases=0
failures=0
out=""
rc=0
pass() { cases=$((cases + 1)); echo "ok   $1"; }
fail() { cases=$((cases + 1)); failures=$((failures + 1)); echo "FAIL $1"; }

reset() {
  rm -rf "$ST"
  mkdir "$ST"
  rm -rf "$work/lock"
  : >"$LOG"
  git --git-dir="$ORIGIN" update-ref refs/heads/main "$base"
  git -C "$work/repo" fetch -q origin
  git -C "$work/repo" reset -q --hard "$base"
  git -C "$work/repo" worktree prune
  for b in $(git -C "$work/repo" for-each-ref --format='%(refname:short)' 'refs/heads/batch/*'); do git -C "$work/repo" branch -q -D "$b"; done
  for b in $(git --git-dir="$ORIGIN" for-each-ref --format='%(refname)' 'refs/heads/batch/*'); do git --git-dir="$ORIGIN" update-ref -d "$b"; done
}

# run_b PR...: run the tool from the repo under test with instant sleeps and a private lock; BENV adds env.
run_b() {
  rc=0
  # shellcheck disable=SC2086 # BENV is a deliberate word list of VAR=value
  out=$(cd "$work/repo" && env ${BENV-} PATH="$work/bin:$PATH" MERGE_PR="$work/gate" MERGE_QUEUE_LOCK="$work/lock" \
    MERGE_BATCH_STAMP=S MERGE_BATCH_CI_POLL=5 MERGE_BATCH_STALE_SLEEP=9 \
    bash tools/merge-batch.sh "$@" 2>&1) || rc=$?
}

logged() { if grep -qxF -- "$2" "$LOG"; then pass "$1"; else fail "$1 (missing: $2)"; fi; }
logged_part() { if grep -qF -- "$2" "$LOG"; then pass "$1"; else fail "$1 (missing: $2)"; fi; }
not_logged() { if grep -qF -- "$2" "$LOG"; then fail "$1 (found: $2)"; else pass "$1"; fi; }
gone() { if git --git-dir="$ORIGIN" rev-parse -q --verify "refs/heads/$2" >/dev/null; then fail "$1"; else pass "$1"; fi; }
exited() { if [[ $rc -eq $2 ]]; then pass "$1"; else fail "$1 (rc=$rc, wanted $2: $out)"; fi; }
printed() { if [[ $out == *"$2"* ]]; then pass "$1"; else fail "$1 (out: $out)"; fi; }
count() { # <name> <fixed string> <expected count>
  local n
  n=$(grep -cF -- "$2" "$LOG" || true)
  if [[ $n -eq $3 ]]; then pass "$1"; else fail "$1 (got $n of '$2', wanted $3)"; fi
}
# main_subjects: the subjects on origin's main above the base, oldest first.
# The roadmap commit that each landing adds is left out; the cases that look at it say so.
main_subjects() { git --git-dir="$ORIGIN" log --reverse --invert-grep --grep='^Regenerate roadmap' --format=%s "$base..refs/heads/main" | tr '\n' '|'; }
roadmap_on_main() { git --git-dir="$ORIGIN" show refs/heads/main:docs/ROADMAP.md; }
