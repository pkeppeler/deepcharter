#!/usr/bin/env bash
# Tests tools/ci-gl-sources.sh on deb822 fixtures: it keeps only the -updates suites and the main component of the
# enabled `deb` stanzas, with their other fields. On every failure (no -updates suite, an unreadable file, a directory
# it cannot write or that has whitespace, a source parts directory that is not empty) it prints only the Translation
# option, says why, and exits 0, so the caller's update still runs, fetching everything.
# Usage: tools/tests/ci-gl-sources.test.sh
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
failures=0

fail() {
  echo "FAIL: $1" >&2
  failures=$((failures + 1))
}

# expect_file <label> <want> <file>
expect_file() {
  if [[ $(cat "$3" 2>/dev/null) != "$2" ]]; then
    fail "$1: got"$'\n'"$(cat "$3" 2>/dev/null)"$'\n'"want"$'\n'"$2"
  fi
}

# The GitHub runner's layout: one mirror-list stanza with every suite, a folded Suites line, a disabled stanza, a
# deb-src stanza and a stanza with no -updates suite.
cat >"$work/runner.sources" <<'EOF'
# A header comment paragraph.

Types: deb
URIs: mirror+file:/etc/apt/apt-mirrors.txt
Suites: resolute resolute-updates
 resolute-backports resolute-security
Components: main universe restricted multiverse
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

Types: deb
Enabled: no
URIs: http://old.example/ubuntu/
Suites: old-updates
Components: main

Types: deb-src
URIs: http://src.example/ubuntu/
Suites: src-updates
Components: main

Types: deb
URIs: http://security.ubuntu.com/ubuntu/
Suites: resolute-security
Components: main universe
EOF
out=$(GL_SOURCES=$work/runner.sources bash "$root/tools/ci-gl-sources.sh" "$work/a")
want="-o Acquire::Languages=none -o Dir::Etc::SourceList=$work/a/gl.sources -o Dir::Etc::SourceParts=$work/a/parts -o APT::Get::List-Cleanup=0"
[[ $out == "$want" ]] || fail "runner options: got '$out', want '$want'"
expect_file "runner sources" "Types: deb
URIs: mirror+file:/etc/apt/apt-mirrors.txt
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg
Suites: resolute-updates
Components: main" "$work/a/gl.sources"
[[ -d $work/a/parts && -z $(ls -A "$work/a/parts") ]] || fail "the source parts directory is not an empty directory"

# A URI replaces the mirror list (#2157), folded URIs lines included, so a second update can skip a slow mirror.
printf 'Types: deb\nURIs: http://one.example/ubuntu/\n http://two.example/ubuntu/\nSuites: resolute-updates\nComponents: main\n' \
  >"$work/folded.sources"
for src in runner folded; do
  GL_SOURCES=$work/$src.sources bash "$root/tools/ci-gl-sources.sh" "$work/uri-$src" http://archive.ubuntu.com/ubuntu/ \
    >/dev/null
done
expect_file "runner sources with a URI" "Types: deb
URIs: http://archive.ubuntu.com/ubuntu/
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg
Suites: resolute-updates
Components: main" "$work/uri-runner/gl.sources"
expect_file "folded URIs with a URI" "Types: deb
URIs: http://archive.ubuntu.com/ubuntu/
Suites: resolute-updates
Components: main" "$work/uri-folded/gl.sources"
# With a URI, a failure means no update, not a full one from the mirror that just failed (#2157 review).
rc=0
out=$(GL_SOURCES=$work/missing.sources bash "$root/tools/ci-gl-sources.sh" "$work/uri-none" http://archive.ubuntu.com/ubuntu/ \
  2>"$work/err") || rc=$?
((rc == 1)) || fail "a URI with no sources to read: exit $rc, not 1"
[[ -z $out ]] || fail "a URI with no sources to read printed '$out'"
grep -qF "no update from http://archive.ubuntu.com/ubuntu/" "$work/err" || fail "a URI failure: no warning"

# --with-image: the image's source parts (.list and .sources) and gl.sources, in a directory of their own.
mkdir -p "$work/image"
cp "$work/runner.sources" "$work/image/ubuntu.sources"
echo "deb http://ppa.example/ubuntu resolute main" >"$work/image/ppa.list"
touch "$work/image/README"
out=$(GL_SOURCE_PARTS=$work/image bash "$root/tools/ci-gl-sources.sh" --with-image "$work/uri-runner")
[[ $out == "-o Dir::Etc::SourceParts=$work/uri-runner/with-image" ]] || fail "--with-image options: got '$out'"
listing=$(find "$work/uri-runner/with-image" -mindepth 1 -printf '%f\n' | sort | paste -sd' ')
[[ $listing == "ppa.list ubuntu.sources zz-gl-updates.sources" ]] || fail "--with-image copied '$listing'"
cmp -s "$work/uri-runner/gl.sources" "$work/uri-runner/with-image/zz-gl-updates.sources" \
  || fail "--with-image: gl.sources was not copied as it is"
# with_image_refuses <label> <dir> <warning>: exit 1, nothing printed, the reason on stderr.
with_image_refuses() {
  local out rc=0
  out=$(GL_SOURCE_PARTS=$work/image bash "$root/tools/ci-gl-sources.sh" --with-image "$2" 2>"$work/err") || rc=$?
  ((rc == 1)) || fail "--with-image $1: exit $rc, not 1"
  [[ -z $out ]] || fail "--with-image $1: printed '$out'"
  grep -qF -- "$3" "$work/err" || fail "--with-image $1: no '$3' warning, got '$(cat "$work/err")'"
}
with_image_refuses "with no gl.sources" "$work/none" "no $work/none/gl.sources to add"
with_image_refuses "run twice" "$work/uri-runner" "cannot make an empty $work/uri-runner/with-image"
with_image_refuses "whitespace" "$work/with space" "has whitespace"
if bash "$root/tools/ci-gl-sources.sh" --with-image >/dev/null 2>&1; then
  fail "--with-image with no directory was accepted"
fi

for bad in "http://a.example/ b" "file:/etc/x" "-o"; do
  if bash "$root/tools/ci-gl-sources.sh" "$work/bad" "$bad" >/dev/null 2>&1; then
    fail "the URI '$bad' was accepted"
  fi
done

# Two stanzas with -updates suites, as Ubuntu's own default file has (security on its own host) plus a second mirror.
cat >"$work/two.sources" <<'EOF'
Types: deb deb-src
URIs: http://archive.ubuntu.com/ubuntu/
Suites: noble noble-updates noble-backports
Components: main universe
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

Types: deb
URIs: http://mirror.example/ubuntu/
Suites: noble-updates
Components: universe
EOF
GL_SOURCES=$work/two.sources bash "$root/tools/ci-gl-sources.sh" "$work/b" >/dev/null
expect_file "two stanzas" "Types: deb
URIs: http://archive.ubuntu.com/ubuntu/
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg
Suites: noble-updates
Components: main

Types: deb
URIs: http://mirror.example/ubuntu/
Suites: noble-updates
Components: main" "$work/b/gl.sources"

# Every failure: the Translation option alone, the reason on stderr, exit 0, and no sources file in the directory.
# full_update <label> <sources> <dir> <warning>
full_update() {
  local out rc=0
  out=$(GL_SOURCES=$2 bash "$root/tools/ci-gl-sources.sh" "$3" 2>"$work/err") || rc=$?
  ((rc == 0)) || fail "$1: exit $rc, not 0"
  [[ $out == "-o Acquire::Languages=none" ]] || fail "$1: got '$out'"
  grep -qF -- "$4" "$work/err" || fail "$1: no '$4' warning, got '$(cat "$work/err")'"
  [[ ! -e $3/gl.sources ]] || fail "$1: wrote a sources file"
}
printf 'Types: deb\nURIs: http://x.example/\nSuites: stable\nComponents: main\n' >"$work/none.sources"
full_update "no -updates suite" "$work/none.sources" "$work/none" "no -updates suite in $work/none.sources"
full_update "no file" "$work/missing.sources" "$work/missing" "cannot read $work/missing.sources"
# The caller word-splits the options, so a directory with whitespace takes the full update.
full_update "whitespace" "$work/runner.sources" "$work/with space" "has whitespace"
# A directory that cannot be made: a file stands where it would go.
touch "$work/blocked"
full_update "unwritable directory" "$work/runner.sources" "$work/blocked/x" "cannot make an empty $work/blocked/x/parts"
# A sources file that cannot be written: a directory stands where it would go.
mkdir -p "$work/taken/gl.sources"
out=$(GL_SOURCES=$work/runner.sources bash "$root/tools/ci-gl-sources.sh" "$work/taken" 2>"$work/err")
[[ $out == "-o Acquire::Languages=none" ]] || fail "unwritable sources file: got '$out'"
grep -qF "cannot write $work/taken/gl.sources" "$work/err" || fail "unwritable sources file: no warning"
# Leftover source parts would add their lists back to the update.
mkdir -p "$work/stale/parts" && touch "$work/stale/parts/extra.sources"
full_update "stale parts" "$work/runner.sources" "$work/stale" "cannot make an empty $work/stale/parts"

if bash "$root/tools/ci-gl-sources.sh" >/dev/null 2>&1; then
  fail "no directory was accepted"
fi

if ((failures > 0)); then
  echo "ci-gl-sources: $failures failure(s)" >&2
  exit 1
fi
echo "ci-gl-sources: all checks passed"
