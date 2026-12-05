#!/usr/bin/env bash
# Tests tools/branch-sweep.sh (with tools/branch_sweep.py) and tools/lib/branch-delete.sh (#1852) over a local bare
# origin, with a stub gh serving the PR and open-issue pages as raw JSON. Never talks to GitHub.
# Usage: tools/tests/branch-sweep.test.sh
# shellcheck disable=SC2016 # the expected lines hold literal Markdown backticks
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com
export ST=$work/st LOG=$work/calls.log
mkdir -p "$ST" "$work/bin"
: >"$LOG"

failures=0
pass() { echo "ok   $1"; }
fail() { echo "FAIL $1"; failures=$((failures + 1)); }
printed() { if [[ $out == *"$2"* ]]; then pass "$1"; else fail "$1 (out: $out)"; fi; }
not_printed() { if [[ $out == *"$2"* ]]; then fail "$1 (found: $2)"; else pass "$1"; fi; }
exists() { git --git-dir="$work/origin.git" rev-parse -q --verify "refs/heads/$1" >/dev/null; }
gone() { if exists "$2"; then fail "$1"; else pass "$1"; fi; }
kept() { if exists "$2"; then pass "$1"; else fail "$1"; fi; }

# gh: `api <path>` prints $ST/pulls.<page> or $ST/issues.<page> (default []); a REST ref read prints the origin's tip;
# a REST DELETE is logged and fails when $ST/rest_deny exists.
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
echo "gh $*" >>"$LOG"
method=GET
[[ $2 != -X ]] || { method=$3; set -- "$1" "${@:4}"; }
path=$2
page=${path##*page=}
case "$method $path" in
  "DELETE "*) [[ ! -e $ST/rest_deny ]] || exit 1; git --git-dir="$ORIGIN" update-ref -d "refs/heads/${path#*/git/refs/heads/}" ;;
  "GET "*/git/ref/heads/*) git --git-dir="$ORIGIN" rev-parse -q --verify "refs/heads/${path#*/git/ref/heads/}" || exit 1 ;;
  "GET "*pulls\?state=all*) cat "$ST/pulls.$page" 2>/dev/null || echo '[]' ;;
  "GET "*issues\?state=open*) cat "$ST/issues.$page" 2>/dev/null || echo '[]' ;;
  *) exit 1 ;;
esac
STUB
chmod +x "$work/bin/gh"
export PATH="$work/bin:$PATH" ORIGIN=$work/origin.git

# The clone under test holds copies of the tools; the origin holds main and the fixture branches.
git init -q --bare -b main "$work/origin.git"
git clone -q "$work/origin.git" "$work/repo" 2>/dev/null
repo=$work/repo
mkdir -p "$repo/tools/lib"
cp "$tools/branch-sweep.sh" "$tools/branch_sweep.py" "$tools/py" "$repo/tools/"
cp "$tools/lib/branch-delete.sh" "$repo/tools/lib/"
cp "$tools/../.python-version" "$repo/"
git -C "$repo" add -A
git -C "$repo" commit -q -m seed
git -C "$repo" push -q origin HEAD:main 2>/dev/null

# branch <name> [<base>]: a new commit on <base> (default main's seed), pushed to the origin; prints its sha.
seed=$(git -C "$repo" rev-parse HEAD)
branch() {
  git -C "$repo" checkout -q -B "$1" "${2:-$seed}"
  git -C "$repo" commit -q --allow-empty -m "work on $1"
  git -C "$repo" push -q -f origin "$1:refs/heads/$1" 2>/dev/null
  git -C "$repo" rev-parse HEAD
}
# main: a commit per landed PR (subject "<title> (#n)") and a roadmap commit naming batch PR 50.
on_main() { git -C "$repo" checkout -q main; git -C "$repo" commit -q --allow-empty -m "$1"; }

s10=$(branch 10-landed)
s11a=$(branch 11-moved)
s11=$(branch 11-moved "$s11a") # pushed after its PR landed: PR 11's head is s11a
s12=$(branch 12-open-pr)
s13=$(branch 13-open-issue)
s15=$(branch 15-merged)
s16=$(branch 16-no-pr)
s17=$(branch 17-superseded)
sA=$(branch batch/A)
sB=$(branch batch/B)
branch batch/probe >/dev/null
branch pr-media >/dev/null
branch renovate/x >/dev/null
on_main "Landed ten (#10)"
on_main "Landed eleven (#11)"
on_main "Landed thirteen (#13)"
on_main "Regenerate roadmap after batch #50"
on_main "Landed seventeen's successor (#99)"
git -C "$repo" push -q origin main 2>/dev/null
s14=$(branch 14-on-main main) # its tip is main's head: on main
git -C "$repo" push -q -f origin "$s14:refs/heads/batch/fresh" 2>/dev/null # cut from main, its PR not open yet
git -C "$repo" push -q -f origin "$s14:refs/heads/main" 2>/dev/null
git -C "$repo" checkout -q main
git -C "$repo" fetch -q origin

pr() { # pr <number> <ref> <sha> <state> [<merged_at>] [<head repo>]
  printf '{"number":%s,"state":"%s","head":{"ref":"%s","sha":"%s","repo":{"full_name":"%s"}},"merged_at":%s}' \
    "$1" "$4" "$2" "$3" "${6:-pkeppeler/deepcharter}" "${5:-null}"
}
# Page 1 is 100 filler PRs, so the fixtures sit on page 2: the tool must read past a full page.
{
  echo '['
  for i in $(seq 1001 1100); do pr "$i" "filler-$i" 0000 closed; [[ $i == 1100 ]] || echo ','; done
  echo ']'
} >"$ST/pulls.1"
cat >"$ST/pulls.2" <<EOF
[$(pr 10 10-landed "$s10" closed), $(pr 11 11-moved "$s11a" closed), $(pr 12 12-open-pr "$s12" open),
 $(pr 13 13-open-issue "$s13" closed), $(pr 15 15-merged "$s15" closed '"2026-12-01T00:00:00Z"'),
 $(pr 17 17-superseded "$s17" closed), $(pr 50 batch/A "$sA" closed), $(pr 51 batch/B "$sB" closed),
 $(pr 60 16-no-pr "$s16" closed '"2026-12-01T00:00:00Z"' someone/fork)]
EOF
echo '[{"number":13},{"number":98},{"number":16,"pull_request":{}}]' >"$ST/issues.1"

# --- the dry run: plans, prints both lists with reasons, deletes nothing ---
out=$(bash "$repo/tools/branch-sweep.sh" 2>&1)
printed "dry: a landed PR's branch at its head is deleted" '`10-landed`: PR #10 landed; the tip is its head'
printed "dry: a branch pushed past its landed PR's head is kept" "\`11-moved\`: PR #11 landed, but the tip ${s11:0:9} is past its head ${s11a:0:9}"
printed "dry: a branch with an open PR is kept" '`12-open-pr`: open PR #12'
printed "dry: a branch whose issue is open is kept, though its PR landed" '`13-open-issue`: issue #13 is open'
printed "dry: a tip on main is deleted" '`14-on-main`: the tip is on main'
printed "dry: a PR GitHub merged is landed" '`15-merged`: PR #15 landed'
printed "dry: no PR and off main is kept (a fork's merged PR of the same name is not ours)" '`16-no-pr`: no PR, and the tip is not on main'
printed "dry: a PR closed without landing keeps its branch" '`17-superseded`: PR #17 closed without landing'
printed "dry: a landed batch is deleted" '`batch/A`: PR #50 landed'
printed "dry: a retired batch at its PR's head is deleted" '`batch/B`: batch PR #51 closed without landing'
printed "dry: a batch branch with no PR is kept" '`batch/probe`: batch branch with no closed batch PR'
printed "dry: main is protected" '`main`: protected'
printed "dry: pr-media is protected" '`pr-media`: protected'
printed "dry: renovate/* is protected" '`renovate/x`: protected'
printed "dry: a fresh branch on main with no PR is kept" '`batch/fresh`: no PR, tip on main, may be new'
printed "dry: the delete list has its count" '### Delete (5)'
printed "dry: the keep list has its count" '### Keep (10)'
printed "dry: it says nothing was deleted" 'Dry run: nothing deleted'
kept "dry: 10-landed is still on the origin" 10-landed
kept "dry: batch/A is still on the origin" batch/A

# --- --delete: deletes exactly the planned branches, keeps the rest ---
out=$(bash "$repo/tools/branch-sweep.sh" --delete 2>&1)
for b in 10-landed 14-on-main 15-merged batch/A batch/B; do gone "delete: $b is deleted" "$b"; done
for b in 11-moved 12-open-pr 13-open-issue 16-no-pr 17-superseded batch/probe batch/fresh main pr-media renovate/x; do
  kept "delete: $b is kept" "$b"
done
printed "delete: the summary counts" 'sweep: deleted 5, already gone 0, left 0'
if grep -q -- '-X DELETE' "$LOG"; then fail "delete: git push did it, no REST"; else pass "delete: git push did it, no REST"; fi

# --- the lib: lease, already gone, refused push with a REST fallback, both refused ---
cd "$repo"
# shellcheck source=/dev/null
source tools/lib/branch-delete.sh
out=$(delete_remote_branch 16-no-pr "$s10" 2>&1)
printed "lib: a moved tip is left with a warning" "warning: left branch 16-no-pr: its tip moved past ${s10:0:9}"
kept "lib: the leased branch stays" 16-no-pr
out=$(delete_remote_branch 10-landed 2>&1)
# git may answer "remote ref does not exist" or succeed for an absent branch: either way no warning.
printed "lib: an absent branch is fine" "branch 10-landed"
not_printed "lib: and is not a warning" "warning"
# A leased delete of an absent branch is refused as stale info by git: it is "already gone", not "tip moved".
out=$(delete_remote_branch 10-landed "$s10" 2>&1)
printed "lib: a leased delete of an absent branch is already gone" "branch 10-landed is already gone"
not_printed "lib: and is not a warning" "warning"
# A pre-receive hook refuses every delete: the REST fallback runs, behind a read of the tip.
cat >"$work/origin.git/hooks/pre-receive" <<'HOOK'
#!/usr/bin/env bash
while read -r _ new _; do [[ $new != 0000000000000000000000000000000000000000 ]] || { echo "deletes refused" >&2; exit 1; }; done
HOOK
chmod +x "$work/origin.git/hooks/pre-receive"
out=$(delete_remote_branch 17-superseded "$s17" 2>&1)
printed "lib: a refused push falls back to REST" "deleted branch 17-superseded (REST)"
gone "lib: the REST delete removed it" 17-superseded
: >"$ST/rest_deny"
out=$(delete_remote_branch 16-no-pr "$s16" 2>&1; echo "rc=$?")
printed "lib: both refused is a warning naming git's reason" "warning: could not delete branch 16-no-pr: remote: deletes refused"
printed "lib: and never fails the caller" "rc=0"
kept "lib: the branch stays" 16-no-pr

# --- #1912: the delete push under push.negotiate=true (the cloud containers' /root/.gitconfig sets it) ---
# A git wrapper logs the push.negotiate value each delete push runs with. With $ST/http_403 it answers a delete as the
# cloud proxy does (HTTP 403 on the push), git's negotiate noise first when negotiation is on, as real git prints it.
real_git=$(command -v git)
cat >"$work/bin/git" <<STUB
#!/usr/bin/env bash
pre=()
while [[ \${1-} == -c ]]; do pre+=(-c "\$2"); shift 2; done
if [[ \${1-} == push && " \$* " == *" :refs/heads/"* ]]; then
  neg=\$($real_git \${pre[@]+"\${pre[@]}"} config --bool --get push.negotiate || echo unset)
  echo "delete push negotiate=\$neg" >>"\$LOG"
  if [[ -e \$ST/http_403 ]]; then
    if [[ \$neg == true ]]; then
      echo "fatal: --negotiate-only needs one or more --negotiation-tip=*" >&2
      echo "warning: push negotiation failed; proceeding anyway with push" >&2
    fi
    printf '%s\n' "error: RPC failed; HTTP 403 curl 22 The requested URL returned error: 403" \
      "send-pack: unexpected disconnect while reading sideband packet" "fatal: the remote end hung up unexpectedly" \
      "Everything up-to-date" >&2
    exit 1
  fi
fi
exec $real_git \${pre[@]+"\${pre[@]}"} "\$@"
STUB
chmod +x "$work/bin/git"
hash -r # this shell has run git already: drop the cached path so the wrapper is found
rm -f "$work/origin.git/hooks/pre-receive" "$ST/rest_deny"
git config push.negotiate true
s18=$(branch 18-negotiate)
: >"$LOG"
out=$(delete_remote_branch 18-negotiate "$s18" 2>&1)
printed "negotiate: the delete succeeds with push.negotiate=true set" "deleted branch 18-negotiate"
not_printed "negotiate: by git, not the REST fallback" "(REST)"
gone "negotiate: the branch is gone" 18-negotiate
if grep -qxF "delete push negotiate=false" "$LOG"; then pass "negotiate: the delete push runs with push.negotiate off"; else fail "negotiate: the delete push runs with push.negotiate off ($(cat "$LOG"))"; fi
: >"$ST/http_403"
: >"$ST/rest_deny"
out=$(delete_remote_branch 16-no-pr "$s16" 2>&1)
printed "proxy 403: the warning names the HTTP refusal, not git's noise" "warning: could not delete branch 16-no-pr: error: RPC failed; HTTP 403"
not_printed "proxy 403: no negotiate line in the warning" "negotiat"
kept "proxy 403: the branch stays" 16-no-pr
# The reason is one line under the caller's pipefail (this file sets it), even when the output runs long past it:
# a `grep -m1` reading a pipe exits early, its writer dies of SIGPIPE, and a `|| fallback` printed a second line.
long=$(printf '%s\n' "error: RPC failed; HTTP 403 curl 22 The requested URL returned error: 403"; seq 1 20000 | sed 's/^/fatal: the remote end hung up /')
why=$(_bd_why "$long")
if [[ $why == "error: RPC failed; HTTP 403 curl 22 The requested URL returned error: 403" ]]; then pass "pipefail: a long output gives one reason line"; else fail "pipefail: a long output gives one reason line ($(wc -l <<<"$why") lines: ${why:0:200})"; fi
rm -f "$ST/http_403" "$ST/rest_deny" "$work/bin/git"
hash -r
git config --unset push.negotiate
[[ $failures -eq 0 ]] || { echo "$failures failure(s)"; exit 1; }
echo "all passed"
