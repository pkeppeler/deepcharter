# Sourced by tools/merge-batch.sh, tools/merge-pr.sh and tools/branch-sweep.sh: delete a remote branch, log what
# happened, and never fail the caller (#1852). The caller may set $repo and a `say` function.
#
# Why git first: the cloud sessions' GitHub proxy refuses a REST `DELETE git/refs/...` with HTTP 403, and the batch
# tool used to swallow that, so every landed branch stayed (217 by 12-04). A delete-only push goes through the git
# proxy, and .githooks/pre-push skips it. REST is the fallback for a checkout whose git push is refused.
# The cloud proxy refuses the delete push too (#1912); what to do then is in merging.md ("Batches", Merge).
#
# Each call appends the branch to one of three arrays the caller may print: branches_deleted, branches_gone (already
# absent) and branches_left (a failure or a moved tip).

branches_deleted=()
branches_gone=()
branches_left=()

_bd_say() { if declare -F say >/dev/null; then say "$*"; else echo "$*"; fi; }

# _bd_why <git push output>: the line that says why, not git's closing "failed to push some refs".
# The remote's own words first, then the first refusal line: an HTTP refusal (`error: RPC failed; HTTP 403`) comes
# before the "fatal:" lines that follow it, and a push.negotiate line is never the reason (#1912: it hid the proxy's
# 403). Else the last line. One awk, no pipe: under a caller's pipefail a `grep -m1` pipe can print twice.
_bd_why() {
  awk '/^remote: / { print; done = 1; exit }
    /--negotiate-only|push negotiation failed/ { next }
    why == "" && /rejected|error: (RPC failed|unable|src refspec)|fatal:/ { why = $0 }
    { last = $0 }
    END { if (!done) print (why != "" ? why : last) }' <<<"$1"
}

# delete_remote_branch <branch> [<expected tip sha>]: with a sha, the branch is deleted only while its tip is still
# that sha (a lease), so a push since the caller read it is kept. Returns 0 always.
delete_remote_branch() {
  local b=$1 sha=${2:-} out lease=() tip
  [[ -n $b ]] || return 0
  [[ -z $sha ]] || lease=("--force-with-lease=refs/heads/$b:$sha")
  # ${lease[@]+...}: an empty array under set -u is an error on bash 3.2, the Mac's.
  # push.negotiate off: a delete sends no objects, so there is nothing to negotiate, and under push.negotiate=true (the
  # cloud containers' /root/.gitconfig) git prints a "fatal: --negotiate-only" line before the real answer (#1912).
  if out=$(git -c push.negotiate=false push ${lease[@]+"${lease[@]}"} origin ":refs/heads/$b" 2>&1); then
    branches_deleted+=("$b")
    _bd_say "deleted branch $b"
    return 0
  fi
  if [[ $out == *"remote ref does not exist"* ]]; then
    branches_gone+=("$b")
    _bd_say "branch $b is already gone"
    return 0
  fi
  if [[ $out == *"stale info"* ]]; then
    # A leased delete of a branch that is already gone (delete_branch_on_merge) is refused as stale too: look.
    if tip=$(git ls-remote --heads origin "refs/heads/$b" 2>/dev/null) && [[ -z $tip ]]; then
      branches_gone+=("$b")
      _bd_say "branch $b is already gone"
    else
      branches_left+=("$b")
      _bd_say "warning: left branch $b: its tip moved past ${sha:0:9}"
    fi
    return 0
  fi
  # git push was refused for another reason (no push access from this checkout): try REST, keeping the lease by hand.
  # REST cannot lease, so a push that lands between the read and the delete is lost; the window is one round trip.
  if [[ -n $sha ]]; then
    tip=$(gh api "repos/${repo:-pkeppeler/deepcharter}/git/ref/heads/$b" --jq .object.sha 2>/dev/null || true)
    if [[ $tip != "$sha" ]]; then
      branches_left+=("$b")
      _bd_say "warning: left branch $b: git push failed ($(_bd_why "$out")) and its tip reads '${tip:-unreadable}', not ${sha:0:9}"
      return 0
    fi
  fi
  if gh api -X DELETE "repos/${repo:-pkeppeler/deepcharter}/git/refs/heads/$b" >/dev/null 2>&1; then
    branches_deleted+=("$b")
    _bd_say "deleted branch $b (REST)"
    return 0
  fi
  branches_left+=("$b")
  _bd_say "warning: could not delete branch $b: $(_bd_why "$out")"
  return 0
}
