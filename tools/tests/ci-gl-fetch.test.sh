#!/usr/bin/env bash
# Tests tools/ci-gl-fetch.sh with stub apt-get, curl and sudo on PATH: a trickling host gives way to the next mirror,
# which resumes the partial file; a file whose hash differs from the index is never staged; a plain URI is fetched
# from its own host. The stub curl serves files from a local tree, by host: `slow` serves half of what is left and
# fails as curl's speed limit does (28), `bad` serves garbage, `gone` 404s (22), any other host serves the rest.
# Then it runs the client action's install script on a stale image index (#2157), and on an install cut off while its
# dpkg holds the lock (#2815), with stub apt and dpkg.
# Usage: tools/tests/ci-gl-fetch.test.sh
# Linux only: its stubs use GNU stat. setsid and numfmt stand for that: macOS ships neither, so the hook skips it there aloud.
# repo-lint: needs setsid numfmt mapfile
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
[[ -z ${STUB_CURL_FAIL:-} ]] || exit 7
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

# The client action's install script (.github/actions/client-gametest), run as written with the real
# ci-gl-sources.sh and ci-gl-fetch.sh, on an image whose index names a mesa the pool dropped (#2157). The stub apt keeps
# one list per source (URI and suite), and each call reads only the sources its options name, as apt does: the image's
# sources by default. `update` writes the fresh lists of the sources it reads, unless a host in STUB_DOWN serves one,
# which fails it as the update's timeout does (124). libegl1 is only in the release suite, mesa in -updates.
script=$(sed -n "/setsid nohup bash -c '\$/,/^ *' > \"\$RUNNER_TEMP\/apt.log\"/p" "$root/.github/actions/client-gametest/action.yml" \
  | sed '1d;$d')
c=$work/chain
mkdir -p "$c/bin" "$c/repo/tools" "$c/etc" "$c/fresh" "$c/srv/pool"
cp "$root/tools/ci-gl-sources.sh" "$root/tools/ci-gl-fetch.sh" "$c/repo/tools/"
printf 'http://mirror/ubuntu/\tpriority:1\n' >"$c/mirrors.txt"
printf 'Types: deb\nURIs: mirror+file:%s\nSuites: resolute resolute-updates\nComponents: main\n' "$c/mirrors.txt" \
  >"$c/etc/ubuntu.sources"
printf 'libegl1 1\n' >"$c/fresh/resolute"
printf 'libegl-mesa0 2\nlibgl1-mesa-dri 2\n' >"$c/fresh/resolute-updates"
for deb in libegl1_1 libegl-mesa0_2 libgl1-mesa-dri_2; do head -c 2000 /dev/urandom >"$c/srv/pool/$deb.deb"; done
cat >"$c/bin/apt-get" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
list= parts=$STUB_PARTS mode= nodl= print= again= fix= pkgs=()
for a in "$@"; do
  case $a in
    Dir::Etc::SourceList=*) list=${a#*=} ;;
    Dir::Etc::SourceParts=*) parts=${a#*=} ;;
    update | install) mode=$a ;;
    --no-download) nodl=1 ;;
    --print-uris) print=1 ;;
    --reinstall) again=1 ;;
    -f) fix=1 ;;
    lib*) pkgs+=("$a") ;;
  esac
done
# One `<uri> <suite>` line per source the call reads.
view() {
  local f
  for f in $list "$parts"/*.sources; do
    [[ ! -f $f ]] || awk -v RS= '{
      m = split($0, l, "\n"); u = ""; ss = ""
      for (i = 1; i <= m; i++) { if (l[i] ~ /^URIs:/) u = l[i]; if (l[i] ~ /^Suites:/) ss = l[i] }
      sub(/^URIs:[ \t]*/, "", u); sub(/^Suites:[ \t]*/, "", ss)
      k = split(ss, s, /[ \t]+/); for (j = 1; j <= k; j++) print u, s[j]
    }' "$f"
  done
}
key() { printf '%s_%s' "$1" "$2" | tr -c 'A-Za-z0-9' _; }
label() { if [[ $1 == mirror+file:* ]]; then echo mirror; else cut -d/ -f3 <<<"$1"; fi; }
# The repair's `-f` call names no package, so which sources it reads is recorded apart.
[[ -z $fix ]] || view | while read -r uri suite; do label "$uri"; done >"$STUB_STATE/fix-sources"
if [[ $mode == update ]]; then
  while read -r uri suite; do
    echo "apt-get update $(label "$uri") $suite" >>"$CHAIN_LOG"
    [[ " $STUB_DOWN " != *" $(label "$uri") "* ]] || exit 124
    cp "$STUB_FRESH/$suite" "$STUB_STATE/lists/$(key "$uri" "$suite")"
  done < <(view)
  exit 0
fi
echo "apt-get install${fix:+ -f}${print:+ --print-uris}${nodl:+ --no-download}${again:+ --reinstall ${pkgs[*]}}" >>"$CHAIN_LOG"
for p in "${pkgs[@]}"; do
  best= from=
  while read -r uri suite; do
    f=$STUB_STATE/lists/$(key "$uri" "$suite")
    [[ -f $f ]] || continue
    v=$(awk -v p="$p" '$1 == p { print $2 }' "$f")
    if [[ -n $v ]] && { [[ -z $best ]] || ((v > best)); }; then best=$v from=${uri%/}; fi
  done < <(view)
  [[ -n $best ]] || { echo "E: Unable to locate package $p"; exit 100; }
  deb=${p}_$best.deb
  src=$STUB_SRV/pool/$deb
  if [[ -n $print ]]; then
    echo "'$from/pool/$deb' $deb $(stat -c %s "$src") SHA256:$(sha256sum <"$src" | cut -d' ' -f1)"
  elif [[ -n $nodl ]]; then
    # Cut off at its bound, with its dpkg left at work for STUB_HELD seconds (`ever`: it never ends).
    if [[ -n ${STUB_HELD:-} ]]; then
      : >"$STUB_STATE/lock"
      echo "iHR|libegl-mesa0" >"$STUB_STATE/half"
      [[ $STUB_HELD == ever ]] || { sleep "$STUB_HELD" && rm "$STUB_STATE/lock"; } >/dev/null 2>&1 &
      exit 124
    fi
    [[ -f $STUB_ARCHIVES/$deb ]] || { echo "E: $deb is not in the archives (--no-download)"; exit 100; }
  else
    [[ -f $src ]] || { echo "E: Failed to fetch $from/pool/$deb  404  Not Found"; exit 100; }
  fi
done
EOF
cat >"$c/bin/dpkg" <<'EOF'
#!/usr/bin/env bash
echo "dpkg" >>"$CHAIN_LOG"
if [[ -f $STUB_STATE/lock ]]; then
  echo "dpkg: error: dpkg database lock was locked by /usr/bin/dpkg process with pid 3084" >&2
  exit 2
fi
if [[ -n ${STUB_DPKG_BROKEN:-} ]]; then
  echo "dpkg: error processing package libegl1 (--configure):" >&2
  exit 1
fi
EOF
cat >"$c/bin/dpkg-query" <<'EOF'
#!/usr/bin/env bash
echo "ii |libegl1"
cat "$STUB_STATE/half" 2>/dev/null || true
EOF
cp "$work/bin/sudo" "$c/bin/"
chmod +x "$c/bin/"* "$c/repo/tools/"*

# install <down hosts> [curl fails] [seconds into the job]: runs the script on the image's stale lists; prints its apt.status. Its apt and dpkg
# calls are in $c/log, the hosts the fetch asked in $c/curl.log, and its output in $c/out.
install() {
  rm -rf "$c/state" "$c/rt" "$c/archives" && mkdir -p "$c/state/lists" "$c/rt" "$c/archives"
  printf 'libegl1 1\n' >"$c/state/lists/$(printf '%s_%s' "mirror+file:$c/mirrors.txt" resolute | tr -c 'A-Za-z0-9' _)"
  printf 'libegl-mesa0 1\nlibgl1-mesa-dri 1\n' \
    >"$c/state/lists/$(printf '%s_%s' "mirror+file:$c/mirrors.txt" resolute-updates | tr -c 'A-Za-z0-9' _)"
  : >"$c/log" && : >"$c/curl.log"
  (cd "$c/repo" && PATH="$c/bin:$work/bin:$PATH" CHAIN_LOG=$c/log STUB_LOG=$c/curl.log STUB_STATE=$c/state \
    STUB_PARTS=$c/etc STUB_FRESH=$c/fresh STUB_SRV=$c/srv STUB_ARCHIVES=$c/archives STUB_DOWN=$1 \
    STUB_CURL_FAIL=${2:-} GL_SOURCES=$c/etc/ubuntu.sources GL_SOURCE_PARTS=$c/etc GL_FETCH_ARCHIVES=$c/archives \
    GL_FETCH_ATTEMPTS=2 JOB_START=$(($(date +%s) - ${3:-0})) RUNNER_TEMP=$c/rt timeout 30 bash -c "$script" >"$c/out" 2>&1)
  cat "$c/rt/apt.status" 2>/dev/null || echo "no status: the script ran past 30 s"
}
# shellcheck disable=SC2329 # check calls it
calls() { [[ $(paste -sd'|' "$c/log") == "$1" ]]; }

check "the install script was found in the action" [ -n "$script" ]
status=$(install "")
check "a stale image index installs" [ "$status" = 0 ]
check "the update comes first: no install from the stale index" \
  calls "apt-get update mirror resolute-updates|apt-get install --print-uris|apt-get install --no-download"
check "and its log never shows a 404" bash -c "! grep -q 404 '$c/out'"

status=$(install "mirror")
check "a mirror whose update fails gives way to archive.ubuntu.com, and installs" [ "$status" = 0 ]
check "the fetch and the install read the archive's -updates list beside the image's sources" calls \
  "apt-get update mirror resolute-updates|apt-get update archive.ubuntu.com resolute-updates|apt-get install --print-uris|apt-get install --no-download"
check "the fresh mesa and the release suite's libegl1 were staged" \
  bash -c "[ -f '$c/archives/libegl-mesa0_2.deb' ] && [ -f '$c/archives/libegl1_1.deb' ]"
check "the second update is logged as a phase" grep -q "apt phase: update from archive.ubuntu.com" "$c/out"

status=$(install "" fail)
check "a failed fetch falls back to the mirror install, on the fresh index" [ "$status" = 0 ]
check "the fallback finishes dpkg first" \
  calls "apt-get update mirror resolute-updates|apt-get install --print-uris|dpkg|apt-get install"

status=$(install "mirror" fail)
check "after the archive update, the fallback install reads its list too" [ "$status" = 0 ]

status=$(install "mirror archive.ubuntu.com")
check "with every update down the stale index still 404s, and the status says so" [ "$status" = 100 ]
check "the fallback was tried" grep -q "apt phase: fallback: install from the mirror" "$c/out"

STUB_HELD=3
export STUB_HELD
status=$(install "")
check "an install cut off while its dpkg holds the lock waits for it, and installs" [ "$status" = 0 ]
check "the log says how long it waited" grep -qE "apt phase: lock wait ended after [1-9][0-9]* s at" "$c/out"
# shellcheck disable=SC2329 # check calls it
repaired() { [[ $(tail -n 4 "$c/log" | paste -sd'|') == "dpkg|apt-get install -f|apt-get install|apt-get install --reinstall libegl-mesa0" ]]; }
check "after the wait, apt fixes mesa, installs all three, then reinstalls what the killed dpkg left half installed" repaired

# Three seconds before the bound, so the wait ends soon.
lock_deadline=$(sed -n 's/^ *lock_deadline=//p' "$root/.github/actions/client-gametest/action.yml")
STUB_HELD=ever
status=$(install "" "" $((lock_deadline - 3)))
check "a lock that is never let go fails" [ "$status" = 2 ]
check "with an error that says the lock was held" grep -q "::error::The package database lock was still held" "$c/out"
check "and dpkg naming the lock and its holder" grep -q "database lock was locked by /usr/bin/dpkg process with pid" "$c/out"
check "nothing is installed over the lock" [ "$(tail -n 1 "$c/log")" = dpkg ]
unset STUB_HELD

STUB_DPKG_BROKEN=1
export STUB_DPKG_BROKEN
status=$(install "" fail)
check "a dpkg that fails for another reason ends the fallback with its status" [ "$status" = 1 ]
check "after one call" [ "$(grep -c '^dpkg$' "$c/log")" = 1 ]
check "and no wait for a lock" bash -c "! grep -q 'wait for the package database lock' '$c/out'"
check "and no install over it" [ "$(tail -n 1 "$c/log")" = dpkg ]

# An unpacked package waits on the half installed one, so dpkg fails until that one is reinstalled.
STUB_HELD=3
export STUB_HELD
status=$(install "")
check "a dpkg that fails over a half installed package does not end the fallback" [ "$status" = 0 ]
check "which reinstalls it" repaired

# The same with the mirror down: the repair's calls read the archive's list, as the installs before them do.
status=$(install "mirror")
check "a cut install repairs with the mirror down" [ "$status" = 0 ]
check "and its -f call reads the archive's list" grep -qx archive.ubuntu.com "$c/state/fix-sources"
unset STUB_HELD STUB_DPKG_BROKEN

exit "$fail"
