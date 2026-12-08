#!/usr/bin/env bash
# Tests tools/ci-gl-fetch.sh with stub apt-get, curl and sudo on PATH: a trickling host gives way to the next mirror,
# which resumes the partial file; a file whose hash differs from the index is never staged; a plain URI is fetched
# from its own host. The stub curl serves files from a local tree, by host: `slow` serves half of what is left and
# fails as curl's speed limit does (28), `bad` serves garbage, `gone` 404s (22), any other host serves the rest.
# Then it runs the client action's install script on a stale image index (#2157), with stub apt-get, dpkg and tools.
# Usage: tools/tests/ci-gl-fetch.test.sh
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/bin" "$work/srv/pool/main/m/mesa"

cat >"$work/bin/sudo" <<'EOF'
#!/usr/bin/env bash
exec "$@"
EOF
cat >"$work/bin/apt-get" <<'EOF'
#!/usr/bin/env bash
cat "$STUB_URIS"
EOF
cat >"$work/bin/curl" <<'EOF'
#!/usr/bin/env bash
out= url=
while [[ $# -gt 0 ]]; do
  case $1 in
    -o) out=$2; shift ;;
    --connect-timeout | --speed-limit | --speed-time | -C) shift ;;
    -*) ;;
    *) url=$1 ;;
  esac
  shift
done
host=$(cut -d/ -f3 <<<"$url")
echo "$host" >>"$STUB_LOG"
src=$STUB_SRV/pool/${url#*/pool/}
have=$(stat -c %s "$out" 2>/dev/null || echo 0)
left=$(($(stat -c %s "$src") - have))
case $host in
  gone) exit 22 ;;
  slow) tail -c +$((have + 1)) "$src" | head -c $((left / 2)) >>"$out"; exit 28 ;;
  bad) head -c "$left" /dev/zero >>"$out" ;;
  *) tail -c +$((have + 1)) "$src" >>"$out" ;;
esac
EOF
chmod +x "$work/bin/"*

deb=$work/srv/pool/main/m/mesa/mesa-libgallium_1_amd64.deb
head -c 100000 /dev/urandom >"$deb"
size=$(stat -c %s "$deb")
hash=$(sha256sum <"$deb" | cut -d' ' -f1)

fail=0
check() { # check <description> <condition...>
  local desc=$1
  shift
  if "$@"; then echo "ok   $desc"; else echo "FAIL $desc"; fail=1; fi
}

# run <mirror hosts, one per line> <uri prefix> <hash field> [file name]: prints the fetcher's status; its output is in
# $work/out. The stub apt-get prints one --print-uris line built from these, standing in for apt's local index.
run() {
  printf '%s\n' "$1" | sed 's|.*|http://&/ubuntu/\tpriority:1|' >"$work/mirrors.txt"
  echo "'$2/pool/main/m/mesa/mesa-libgallium_1_amd64.deb' ${4:-mesa-libgallium_1_amd64.deb} $size $3" >"$work/uris"
  rm -rf "$work/a" "$work/log" "$work/escaped.deb"
  mkdir -p "$work/a/archives"
  : >"$work/log"
  local status=0
  PATH="$work/bin:$PATH" STUB_URIS=$work/uris STUB_SRV=$work/srv STUB_LOG=$work/log GL_FETCH_DIR=$work/a/fetch \
    GL_FETCH_ARCHIVES=$work/a/archives GL_FETCH_ATTEMPTS=4 bash "$root/tools/ci-gl-fetch.sh" pkg >"$work/out" 2>&1 \
    || status=$?
  echo "$status"
}
# shellcheck disable=SC2329 # check calls it
staged() { cmp -s "$deb" "$work/a/archives/mesa-libgallium_1_amd64.deb"; }
# shellcheck disable=SC2329 # check calls it
hosts() { [[ $(paste -sd' ' "$work/log") == "$1" ]]; }

status=$(run $'slow\nfast' "mirror+file:$work/mirrors.txt" "SHA256:$hash")
check "a trickle moves to the next mirror and the file is staged" [ "$status" = 0 ]
check "the staged file is the served one" staged
check "the next mirror resumed after the slow one" hosts "slow fast"
check "the stopped attempt logs where it stopped and curl's exit" grep -q "from http://slow/ubuntu/ stopped at $((size / 2)) of $size bytes (curl exit 28)" "$work/out"

status=$(run $'gone\nslow\nfast' "mirror+file:$work/mirrors.txt" "SHA256:$hash")
check "a 404 and a trickle still end on the good mirror" [ "$status" = 0 ]
check "the hosts were tried in the list's order" hosts "gone slow fast"

status=$(run $'bad' "mirror+file:$work/mirrors.txt" "SHA256:$hash")
check "a wrong file is dropped and fetched again from archive.ubuntu.com" [ "$status" = 0 ]
check "the staged file is the right one, not the wrong one" staged
check "archive.ubuntu.com is tried after the list" hosts "bad archive.ubuntu.com"

status=$(run fast "http://own.example/debian" "SHA256:$hash")
check "a plain URI is fetched from its own host" [ "$status" = 0 ]
check "only its own host, no Ubuntu fallback outside Ubuntu" hosts "own.example"

status=$(run fast "mirror+file:$work/mirrors.txt" "SHA256:0000")
check "a file that never matches the index fails the run" [ "$status" != 0 ]
check "and is never staged" [ ! -e "$work/a/archives/mesa-libgallium_1_amd64.deb" ]
check "the failure names the file" grep -q "mesa-libgallium_1_amd64.deb failed after 4 attempts" "$work/out"

status=$(run fast "http://gone/debian" "SHA256:$hash")
check "a host that 404s until the attempts run out fails the run" [ "$status" != 0 ]
check "every attempt was made" hosts "gone gone gone gone"

# A name from the index that would leave the fetch dir and archives (#2086 review) is refused before any write.
status=$(run fast "mirror+file:$work/mirrors.txt" "SHA256:$hash" "../../escaped.deb")
check "a file name with a path is refused" [ "$status" != 0 ]
check "nothing is written outside the fetch dir or archives" [ ! -e "$work/escaped.deb" ]
check "nothing was downloaded" hosts ""
check "the refusal names the file" grep -qF "refusing the file name '../../escaped.deb'" "$work/out"
status=$(run fast "mirror+file:$work/mirrors.txt" "SHA256:$hash" ".hidden.deb")
check "a file name with a leading dot is refused" [ "$status" != 0 ]

status=$(run fast "mirror+file:$work/mirrors.txt" "MD5Sum:abc")
check "an index line without SHA256 fails the run" [ "$status" != 0 ]
check "and names the file" grep -q "mesa-libgallium_1_amd64.deb has no SHA256 in the index (MD5Sum:abc)" "$work/out"

status=$(run fast "mirror+file:$work/missing.txt" "SHA256:$hash")
check "an unreadable mirror list fails the run" [ "$status" != 0 ]
check "and says so, with no division by zero" grep -q "cannot read the mirror list $work/missing.txt" "$work/out"
check "and names the file it could not fetch" grep -q "no host to fetch mesa-libgallium_1_amd64.deb" "$work/out"

usage=0
bash "$root/tools/ci-gl-fetch.sh" >/dev/null 2>&1 || usage=$?
check "no package is a usage error" [ "$usage" = 2 ]

# The client action's install script (.github/actions/client-gametest), run as written on an image whose index names a
# mesa the pool dropped (#2157): an install from that index 404s. The stubs log each call; `update` freshens the index
# unless its URI is in STUB_DOWN, which fails it as the update's timeout does (124); the fetch needs a fresh index.
script=$(sed -n "/setsid nohup bash -c '\$/,/^ *' > \"\$RUNNER_TEMP\/apt.log\"/p" "$root/.github/actions/client-gametest/action.yml" \
  | sed '1d;$d')
mkdir -p "$work/chain/bin" "$work/chain/repo/tools"
cat >"$work/chain/bin/apt-get" <<'EOF'
#!/usr/bin/env bash
uri= nodl=
for a in "$@"; do
  case $a in Stub::Uri=*) uri=${a#Stub::Uri=} ;; --no-download) nodl=" --no-download" ;; esac
done
case " $* " in
  *" update "*)
    echo "apt-get update $uri" >>"$STUB_LOG"
    [[ " $STUB_DOWN " != *" $uri "* ]] || exit 124
    echo fresh >"$STUB_STATE/index" ;;
  *" install "*)
    echo "apt-get install$nodl" >>"$STUB_LOG"
    if [[ -n $nodl ]]; then [[ -e $STUB_STATE/fetched ]]; exit; fi
    [[ $(cat "$STUB_STATE/index") == fresh ]] || { echo "E: Failed to fetch libegl-mesa0_old.deb  404  Not Found"; exit 100; } ;;
esac
EOF
cat >"$work/chain/bin/dpkg" <<'EOF'
#!/usr/bin/env bash
echo "dpkg" >>"$STUB_LOG"
EOF
cat >"$work/chain/repo/tools/ci-gl-sources.sh" <<'EOF'
#!/usr/bin/env bash
echo "sources ${2:-mirror}" >>"$STUB_LOG"
echo "-o Stub::Uri=${2:-mirror}"
EOF
cat >"$work/chain/repo/tools/ci-gl-fetch.sh" <<'EOF'
#!/usr/bin/env bash
echo "fetch" >>"$STUB_LOG"
[[ $(cat "$STUB_STATE/index") == fresh && -z ${STUB_FETCH_FAIL:-} ]] && touch "$STUB_STATE/fetched"
EOF
cp "$work/bin/sudo" "$work/chain/bin/"
chmod +x "$work/chain/bin/"* "$work/chain/repo/tools/"*

# install <down URIs> [fetch fails]: runs the script; prints its apt.status, its calls are in $work/chain/log, and its
# output is in $work/chain/out.
install() {
  local c=$work/chain
  rm -rf "$c/state" "$c/rt" && mkdir -p "$c/state" "$c/rt" && echo stale >"$c/state/index" && : >"$c/log"
  (cd "$c/repo" && PATH="$c/bin:$PATH" STUB_LOG=$c/log STUB_STATE=$c/state STUB_DOWN=$1 STUB_FETCH_FAIL=${2:-} \
    JOB_START=$(date +%s) RUNNER_TEMP=$c/rt bash -c "$script" >"$c/out" 2>&1)
  cat "$c/rt/apt.status"
}
# shellcheck disable=SC2329 # check calls it
calls() { [[ $(paste -sd'|' "$work/chain/log") == "$1" ]]; }

check "the install script was found in the action" [ -n "$script" ]
status=$(install "")
check "a stale image index installs" [ "$status" = 0 ]
check "the update comes first: no install from the stale index, no 404" \
  calls "sources mirror|apt-get update mirror|fetch|apt-get install --no-download"
check "and its log never shows the 404" bash -c "! grep -q 404 '$work/chain/out'"

status=$(install "mirror")
check "a mirror whose update fails gives way to archive.ubuntu.com" [ "$status" = 0 ]
check "the second update reads archive.ubuntu.com, then the fetch runs" calls \
  "sources mirror|apt-get update mirror|sources http://archive.ubuntu.com/ubuntu/|apt-get update http://archive.ubuntu.com/ubuntu/|fetch|apt-get install --no-download"
check "the second update is logged as a phase" grep -q "apt phase: update from archive.ubuntu.com" "$work/chain/out"

status=$(install "" fail)
check "a failed fetch falls back to the mirror install, on the fresh index" [ "$status" = 0 ]
check "the fallback finishes dpkg first" calls "sources mirror|apt-get update mirror|fetch|dpkg|apt-get install"

status=$(install "mirror http://archive.ubuntu.com/ubuntu/")
check "with every update down the stale index still 404s, and the status says so" [ "$status" = 100 ]
check "the fallback was tried" grep -q "apt phase: fallback: install from the mirror" "$work/chain/out"

exit "$fail"
