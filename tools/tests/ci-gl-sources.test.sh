#!/usr/bin/env bash
# Tests tools/ci-gl-sources.sh on deb822 fixtures: it keeps only the -updates suites and the main component of the
# enabled `deb` stanzas, with their other fields; with none, or no file, it prints only the Translation option and the
# update fetches everything; a directory with whitespace is refused, since the caller word-splits the options.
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

# No -updates suite, or no file: the Translation option alone, a warning, and no sources file.
printf 'Types: deb\nURIs: http://x.example/\nSuites: stable\nComponents: main\n' >"$work/none.sources"
for case in none missing; do
  out=$(GL_SOURCES=$work/$case.sources bash "$root/tools/ci-gl-sources.sh" "$work/$case" 2>"$work/err")
  [[ $out == "-o Acquire::Languages=none" ]] || fail "$case: got '$out'"
  grep -q 'no -updates suite' "$work/err" || fail "$case: no warning"
  [[ ! -e $work/$case/gl.sources ]] || fail "$case: wrote a sources file"
done

# The caller word-splits the options, so a directory with whitespace is refused.
if GL_SOURCES=$work/runner.sources bash "$root/tools/ci-gl-sources.sh" "$work/with space" >/dev/null 2>&1; then
  fail "a directory with whitespace was accepted"
fi
if bash "$root/tools/ci-gl-sources.sh" >/dev/null 2>&1; then
  fail "no directory was accepted"
fi

if ((failures > 0)); then
  echo "ci-gl-sources: $failures failure(s)" >&2
  exit 1
fi
echo "ci-gl-sources: all checks passed"
