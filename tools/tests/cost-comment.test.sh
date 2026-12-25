#!/usr/bin/env bash
# Tests the exemptions of the cost gate (check_cost_pair in tools/lib/pr-body-checks.sh): comment-only Java (#2219, ADR 0247)
# and biome keys no generating chunk reads (#2442, tools/cost_inert.py), over
# real git: a bare "origin" with refs/pull/7/head, a clone, a PR branch whose worldgen changes are comments, code, a rename,
# a deleted or added file, JSON, biomes, or something tools/semantic_diff.py cannot parse. A stub gh answers the compare. Never
# talks to GitHub.
# Usage: tools/tests/cost-comment.test.sh
set -euo pipefail
# shellcheck source=/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/lib/no-git-env.sh"

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com
export COMPARE="$work/compare"

# gh: the compare prints what the gate's --jq would: the status, the file count, then the file names in $COMPARE.
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
[[ $1 == api && $2 == */compare/* ]] || exit 1
echo ahead
grep -c . "$COMPARE" || true
cat "$COMPARE"
STUB
chmod +x "$work/bin/gh"
export PATH="$work/bin:$PATH"

dir=src/main/java/io/github/pkeppeler/deepcharter/ore
fill=$dir/ZoneFillFeature.java
hosts=$dir/ZoneFillHosts.java
data=src/main/resources/data/deepcharter/worldgen/noise/x.json

java_file() { # java_file <class>
  printf 'package p;\n\n/** Doc. */\nclass %s {\n    int rows = 1; // the rows\n}\n' "$1"
}

git init -q --bare -b main "$work/origin.git"
git clone -q "$work/origin.git" "$work/r" 2>/dev/null
cd "$work/r"
mkdir -p "$dir" "$(dirname "$data")"
java_file ZoneFillFeature >"$fill"
java_file ZoneFillHosts >"$hosts"
printf '{"a": 1}\n' >"$data"
echo readme >README.md
git add -A && git commit -qm base && git push -q origin main
base=$(git rev-parse HEAD)

cases=0
failures=0
pass() { cases=$((cases + 1)); echo "ok   $1"; }
fail() { cases=$((cases + 1)); failures=$((failures + 1)); echo "FAIL $1"; }

# The edits, each on a file in the work tree.
comment() { sed -i.bak 's/the rows/how many rows/; s/Doc\./A longer doc./' "$1" && rm "$1.bak"; }
code() { sed -i.bak 's/rows = 1/rows = 2/' "$1" && rm "$1.bak"; }

# branch: a fresh PR branch off the first commit. publish: commits the tree and makes it the PR head on origin.
branch() { git checkout -q -B pr "$base"; }
publish() { git add -A && git commit -qm "${1:-change}" && git push -qf origin pr:refs/pull/7/head && head=$(git rev-parse HEAD); }

# gate <body> <path or previous:path>...: check_cost_pair on PR 2000 as #7's head, with those files as GitHub lists them.
# Sets rc and out.
gate() {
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
    pr=7 COST_PAIR_FIRST_PR=1 sha=$head body=$text pr_files=${files%$'\n'}
    check_cost_pair 2>&1
  ) || rc=$?
}
allowed() { if [[ $rc -eq 0 ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi; }
refused() { # refused <name> <part of the reason>
  if [[ $rc -eq 1 && $out == *"$2"* ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi
}

# --- the PR's own change against its merge base ---
branch && comment "$fill" && publish
gate "" "$fill"
allowed "comment-only: a worldgen PR owes no line"
git checkout -q main && code "$hosts" && git commit -qam "main moves" && git push -q origin main
gate "" "$fill"
allowed "comment-only: what main landed since the branch point is not the PR's"
git checkout -q pr && git merge -q --no-edit main && git push -qf origin pr:refs/pull/7/head && head=$(git rev-parse HEAD)
gate "" "$fill"
allowed "comment-only: after a merge of main that changed another worldgen file"
git push -qf origin "$base:main"

branch && code "$fill" && publish
gate "" "$fill"
refused "code: asks for the run" "the code, a literal or a comment a gate or tool reads differs"

branch && comment "$fill" && code "$hosts" && publish
gate "" "$fill" "$hosts"
refused "mixed: one comment-only file and one code change" "ZoneFillHosts.java: the code"
gate "" "$fill"
refused "mixed: a worldgen change GitHub's list leaves out still counts" "ZoneFillHosts.java: the code"

branch && comment "$fill" && git mv "$hosts" "$dir/ZoneFillOther.java" && publish
gate "" "$fill" "$hosts:$dir/ZoneFillOther.java"
refused "rename: asks for the run" "added, removed, renamed"

branch && git rm -q "$hosts" && publish
gate "" "$hosts"
refused "deleted: asks for the run" "added, removed, renamed"

gen=src/main/java/io/github/pkeppeler/deepcharter/layer/gen
branch && mkdir -p "$gen" && java_file New >"$gen/New.java" && publish
gate "" "$gen/New.java"
refused "added: asks for the run" "added, removed, renamed"

branch && printf '{"a": 2}\n' >"$data" && publish
gate "" "$data"
refused "JSON: asks for the run" "not a Java file"

branch && printf '// \\u000a\n' >>"$fill" && publish
gate "" "$fill"
refused "unparseable: a unicode escape asks for the run" "a unicode escape"

branch && printf '/* never closed\n' >>"$fill" && publish
gate "" "$fill"
refused "unparseable: an open comment asks for the run" "unterminated comment"

branch && chmod +x "$fill" && comment "$fill" && publish
gate "" "$fill"
refused "mode change: asks for the run" "mode or type changed"

branch && comment "$fill" && publish
gate "" "$fill" "$hosts"
refused "a listed file that git does not show as changed asks for the run" "does not differ"

branch && comment "$fill" && mkdir -p "$gen" && java_file Odd >"$gen/Od\"d.java" && publish
gate "" "$fill"
refused "a quoted name GitHub's list leaves out asks for the run" "a name git quotes"

# Two merge bases: main and the PR each merge the same two commits, in their own merge commit.
git checkout -q -B side "$base" && echo x >x.txt && git add -A && git commit -qm x
x=$(git rev-parse HEAD)
git checkout -q -B side "$base" && echo y >y.txt && git add -A && git commit -qm y
y=$(git rev-parse HEAD)
git checkout -q -B side "$x" && git merge -q --no-edit -m "main merges y" "$y" && git push -qf origin side:main
git checkout -q -B pr "$y" && git merge -q --no-edit -m "pr merges x" "$x" && comment "$fill" && publish
gate "" "$fill"
refused "two merge bases: asks for the run" "found no single merge base"
git push -qf origin "$base:main"

# A clone whose refspec does not cover main: its origin/main is stale, and the PR reverts what main changed since.
branch && code "$fill" && git commit -qam "main changes worldgen" && git push -qf origin pr:main
ahead=$(git rev-parse HEAD)
git update-ref refs/remotes/origin/main "$base"
git config remote.origin.fetch '+refs/heads/other:refs/remotes/origin/other'
git checkout -q -B pr "$ahead" && git show "$base:$fill" >"$fill" && comment "$fill" && publish
gate "" "$fill"
refused "narrow refspec: a revert of main's change is not judged against a stale origin/main" "the code, a literal"
git config remote.origin.fetch '+refs/heads/*:refs/remotes/origin/*'
git push -qf origin "$base:main" && git fetch -q origin

branch && comment "$fill" && publish
echo sentinel >.git/FETCH_HEAD
gate "" "$fill"
allowed "FETCH_HEAD: a comment-only PR passes"
if [[ $(cat .git/FETCH_HEAD) == sentinel ]]; then pass "FETCH_HEAD: left as it was"; else fail "FETCH_HEAD: overwritten"; fi

# --- doubt about git or the tool ---
git remote set-url origin "$work/nowhere.git"
gate "" "$fill"
refused "no origin: asks for the run" "could not fetch origin/main and the PR head"
git remote set-url origin "$work/origin.git"

git checkout -q --orphan lone && git commit -qm unrelated && git push -qf origin lone:refs/pull/7/head && head=$(git rev-parse HEAD)
gate "" "$fill"
refused "no merge base: asks for the run" "found no single merge base"
git checkout -qf pr

branch && comment "$fill" && publish
git remote rename origin elsewhere && git remote add origin "$work/nowhere.git"
gate "" "$fill"
refused "no origin/main: asks for the run" "could not fetch origin/main"
git remote remove origin && git remote rename elsewhere origin

# A shallow clone, as a cloud session's is: the check gets the history itself.
git clone -q --depth 1 "file://$work/origin.git" "$work/shallow" 2>/dev/null
git clone -q --depth 1 "file://$work/origin.git" "$work/stuck" 2>/dev/null
cd "$work/shallow"
gate "" "$fill"
allowed "shallow clone: unshallowed, and a comment-only PR passes"
if [[ $(git rev-parse --is-shallow-repository) == false ]]; then pass "shallow clone: has its history"; else fail "shallow clone: still shallow"; fi
# A shallow origin: the unshallow succeeds and leaves the clone shallow.
git clone -q --bare --depth 1 "file://$work/origin.git" "$work/thin.git" 2>/dev/null
git -C "$work/thin.git" fetch -q --depth 1 origin refs/pull/7/head:refs/pull/7/head
git clone -q "file://$work/thin.git" "$work/thin" 2>/dev/null
cd "$work/thin"
gate "" "$fill"
refused "a clone that stays shallow: asks for the run" "this clone is still shallow"
cd "$work/stuck"
git remote set-url origin "$work/nowhere.git"
gate "" "$fill"
refused "shallow clone that cannot be unshallowed: asks for the run" "older history of this shallow clone"
cd "$work/r"

real_tools=$tools
tools=$work/broken
cp -R "$real_tools" "$tools"
printf '#!/usr/bin/env bash\necho "boom" >&2\nexit 3\n' >"$tools/py"
gate "" "$fill"
refused "a tool that fails: asks for the run" "boom"
printf '#!/usr/bin/env bash\nexit 0\n' >"$tools/py"
gate "" "$fill"
refused "a tool that answers nothing: asks for the run" "did not answer 'comment-only'"
tools=$real_tools

# --- biome keys no generating chunk reads (#2442) ---
biome=src/main/resources/data/deepcharter/worldgen/biome/b.json
# biome_json <water colour> <feature> [<extra attribute>]
biome_json() {
  printf '{"attributes": {"minecraft:visual/fog_color": "%s"%s}, "effects": {"water_color": "%s"}, "features": [["%s"]]}\n' \
    "$1" "${3:-}" "$1" "$2"
}
git checkout -q -B biomes "$base" && mkdir -p "$(dirname "$biome")" && biome_json '#111111' a >"$biome" && git add -A && git commit -qm biome
git push -qf origin biomes:main
plain=$base
base=$(git rev-parse HEAD)
note="NOTE: PR #7 owes no cost pair"
noted() { if [[ $rc -eq 0 && $out == "$note"*"$biome"*"does not read"* && $out != *$'\n'* ]]; then pass "$1"; else fail "$1 (rc=$rc out=$out)"; fi; }

branch && biome_json '#222222' a >"$biome" && publish
gate "" "$biome"
noted "biome: a colour change owes no line and says so in one line"

branch && printf '{"features": [["a"]],\n "effects": {"water_color": "#111111"},\n "attributes": {"minecraft:visual/fog_color": "#111111"}}\n' >"$biome" && publish
gate "" "$biome"
noted "biome: a reordered file owes no line"

branch && biome_json '#222222' a >"$biome" && comment "$fill" && publish
gate "" "$biome" "$fill"
noted "biome: a colour change beside comment-only Java owes no line"

branch && biome_json '#111111' b >"$biome" && publish
gate "" "$biome"
refused "biome: a feature change asks for the run" "\`features\` differs"

branch && biome_json '#222222' b >"$biome" && publish
gate "" "$biome"
refused "biome: a colour and a feature change ask for the run" "\`features\` differs"

branch && biome_json '#111111' a ', "minecraft:gameplay/natural_mob_spawns": {}' >"$biome" && publish
gate "" "$biome"
refused "biome: an attribute off the list asks for the run" "natural_mob_spawns\` differs"

branch && biome_json '#222222' a >"${biome%b.json}new.json" && publish
gate "" "${biome%b.json}new.json"
refused "biome: an added biome asks for the run" "added, removed, renamed"

branch && git rm -q "$biome" && publish
gate "" "$biome"
refused "biome: a removed biome asks for the run" "added, removed, renamed"

branch && git mv "$biome" "${biome%b.json}c.json" && publish
gate "" "$biome:${biome%b.json}c.json"
refused "biome: a renamed biome asks for the run" "added, removed, renamed"

branch && printf '{"features": [\n' >"$biome" && publish
gate "" "$biome"
refused "biome: unreadable JSON asks for the run" "unreadable JSON"

branch && biome_json '#222222' a >"$biome" && printf '{"a": 2}\n' >"$data" && publish
gate "" "$biome"
refused "biome: another worldgen file GitHub's list leaves out still counts" "not a Java file"

branch && code "$fill" && publish
measured=$head
biome_json '#222222' a >"$biome" && publish after
echo "$biome" >"$COMPARE"
gate "Cost pair ($measured): every band within, 10 pairs against ${base:0:12}" "$fill" "$biome"
note="NOTE: PR #7 needs no new cost pair for the changes since $measured"
noted "after the run: a colour commit keeps the measurement, and says so"
biome_json '#222222' b >"$biome" && publish later
gate "Cost pair ($measured): every band within, 10 pairs against ${base:0:12}" "$fill" "$biome"
refused "after the run: a feature commit voids it" "changed after it"
base=$plain
git push -qf origin "$base:main" && git fetch -q origin

# --- commits after the measured sha ---
line() { echo "Cost pair ($measured): every band within, 10 pairs against ${base:0:12}"; }
branch && code "$fill" && publish
measured=$head
comment "$fill" && publish after
echo "$fill" >"$COMPARE"
gate "$(line)" "$fill"
allowed "after the run: a comment-only commit keeps the measurement"
code "$hosts" && publish later
printf '%s\n%s\n' "$fill" "$hosts" >"$COMPARE"
gate "$(line)" "$fill" "$hosts"
refused "after the run: a code change voids it" "changed after it"
git reset -q --hard "$measured" && git mv "$fill" "$dir/ZoneFillMoved.java" && publish moved
printf '%s\n%s\n' "$dir/ZoneFillMoved.java" "$fill" >"$COMPARE"
gate "$(line)" "$fill:$dir/ZoneFillMoved.java"
refused "after the run: a rename voids it" "added, removed, renamed"

echo
echo "$cases cases, $failures failed"
[[ $failures -eq 0 ]]
