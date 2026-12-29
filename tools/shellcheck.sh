#!/usr/bin/env bash
# Single source of truth for the shellcheck pin and the files it checks. CI and .githooks/pre-push both call this.
# Usage: tools/shellcheck.sh            lint the repo's shell scripts; warns if the local version is not the pin
#        tools/shellcheck.sh --list     print the scripts it lints
#        tools/shellcheck.sh install DIR  download the pinned release and put the binary at DIR/shellcheck (CI only)
set -euo pipefail

SHELLCHECK_VERSION=0.11.0
# Official release asset from github.com/koalaman/shellcheck. The sha256 matches the digest GitHub lists for the asset.
SHELLCHECK_URL="https://github.com/koalaman/shellcheck/releases/download/v${SHELLCHECK_VERSION}/shellcheck-v${SHELLCHECK_VERSION}.linux.x86_64.tar.xz"
SHELLCHECK_SHA256=8c3be12b05d5c177a04c29e3c78ce89ac86f1595681cab149b65b97c4e227198

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)

# Every `*.sh` and every file with a shell shebang that git tracks or would add, but the vendored tools under tooling/, which
# change only with a new audit, and Gradle's own wrapper.
scripts() {
  cd "$root"
  {
    git ls-files --cached --others --exclude-standard -- '*.sh'
    # git grep answers 1 for no match.
    { git grep --untracked -I -n -E '^#!.*[/ ](ba)?sh( |$)' || [[ $? -eq 1 ]]; } | awk -F: '$2 == 1 { print $1 }'
  } | grep -vE '^(tooling/|gradlew$)' | sort -u | while IFS= read -r file; do
    # git still lists a tracked file that was deleted and not staged.
    if [[ -f $file ]]; then printf '%s\n' "$file"; fi
  done
}

if [[ ${1:-} == --list ]]; then
  scripts
  exit 0
fi

if [[ ${1:-} == install ]]; then
  dest=${2:?usage: tools/shellcheck.sh install DIR}
  mkdir -p "$dest"
  curl -fsSL --retry 3 -o "$dest/shellcheck.tar.xz" "$SHELLCHECK_URL"
  echo "$SHELLCHECK_SHA256  $dest/shellcheck.tar.xz" | sha256sum -c -
  tar -xJf "$dest/shellcheck.tar.xz" -C "$dest" --strip-components=1 "shellcheck-v${SHELLCHECK_VERSION}/shellcheck"
  rm "$dest/shellcheck.tar.xz"
  exit 0
fi

if ! command -v shellcheck >/dev/null 2>&1; then
  echo "shellcheck: not installed; CI installs the pinned version with 'tools/shellcheck.sh install DIR'" >&2
  exit 1
fi

local_version=$(shellcheck --version | sed -n 's/^version: //p')
if [[ -z $local_version ]]; then
  echo "shellcheck: could not read the local shellcheck version; CI pins $SHELLCHECK_VERSION" >&2
elif [[ $local_version != "$SHELLCHECK_VERSION" ]]; then
  echo "shellcheck: local version is $local_version but CI pins $SHELLCHECK_VERSION; results may differ from CI" >&2
fi

cd "$root"
# A file with no shebang is sourced: it reads and sets its caller's variables, which shellcheck cannot see from the file alone
# (SC2154, SC2034).
listed=$(scripts)
run=()
sourced=()
while IFS= read -r file; do
  if [[ $(head -c 2 "$file") == '#!' ]]; then run+=("$file"); else sourced+=("$file"); fi
done <<<"$listed"
status=0
[[ ${#run[@]} -eq 0 ]] || shellcheck -x -P SCRIPTDIR "${run[@]}" || status=1
[[ ${#sourced[@]} -eq 0 ]] || shellcheck -x -P SCRIPTDIR -s bash -e SC2154,SC2034 "${sourced[@]}" || status=1
exit "$status"
