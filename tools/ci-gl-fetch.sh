#!/usr/bin/env bash
# Downloads the .deb files `apt-get install` would fetch for the packages named and stages them in apt's archives, so
# the client action's GL install (.github/actions/client-gametest) then runs with --no-download (#2084). apt's own
# download has no speed floor: its timeout fires only after 15 s of silence, and azure.archive.ubuntu.com trickles the
# 12.9 MB mesa upgrade without going silent (#1873; 9 of 82 shards on batch PR #2081). Here an attempt that runs slower
# than GL_FETCH_MIN_RATE bytes a second for GL_FETCH_SLOW_SECONDS aborts, and the next attempt goes to the next mirror
# host and resumes the partial file. A file is staged only once its SHA256 matches the index's, because apt trusts a
# file of the right size in its archives without hashing it (apt 2.8). No overall deadline of its own: the caller
# bounds the run with `timeout`.
# Usage: tools/ci-gl-fetch.sh <package>...
# Env: GL_FETCH_DIR (download dir, default $RUNNER_TEMP/gl-fetch), GL_FETCH_ARCHIVES (default /var/cache/apt/archives),
#      GL_FETCH_ATTEMPTS per file (default 6), GL_FETCH_MIN_RATE (default 512000), GL_FETCH_SLOW_SECONDS (default 3).
#      GL_FETCH_APT_OPTS (apt-get options, word-split, for the index to read: tools/ci-gl-sources.sh --with-image).
set -euo pipefail

if [[ $# -eq 0 ]]; then
  echo "usage: ci-gl-fetch.sh <package>..." >&2
  exit 2
fi
dir=${GL_FETCH_DIR:-${RUNNER_TEMP:?}/gl-fetch}
archives=${GL_FETCH_ARCHIVES:-/var/cache/apt/archives}
attempts=${GL_FETCH_ATTEMPTS:-6}
min_rate=${GL_FETCH_MIN_RATE:-512000}
slow_seconds=${GL_FETCH_SLOW_SECONDS:-3}
mkdir -p "$dir"

# The hosts a URI can come from: a mirror list's entries in its order (`mirror+file:<list>/pool/...`, the runner's
# sources), or the URI's own base, then archive.ubuntu.com for an Ubuntu pool.
bases() {
  local uri=$1 list line
  if [[ $uri == mirror+file:* ]]; then
    list=${uri#mirror+file:}
    list=${list%%/pool/*}
    [[ -r $list ]] || { echo "gl-fetch: cannot read the mirror list $list" >&2; return 1; }
    while read -r line _; do
      [[ -z $line || $line == \#* ]] && continue
      echo "${line%/}/"
    done <"$list"
  else
    echo "${uri%%pool/*}"
  fi
  [[ $uri == *.ubuntu.com/ubuntu/pool/* || $uri == mirror+file:* ]] && echo "http://archive.ubuntu.com/ubuntu/"
  return 0
}

hash_of() { sha256sum <"$1" | cut -d' ' -f1; }

# fetch <uri> <file> <size> <SHA256:hex>
fetch() {
  local uri=$1 file=$2 size=$3 want=${4#SHA256:} part=$dir/$2 rel=pool/${1#*/pool/} hosts attempt base have rc
  # The name becomes a path under $dir and, as root, under $archives: a plain archive name (name_version_arch.deb, an
  # epoch as %3a) has no slash and no leading dot, so it cannot leave either.
  if [[ ! $file =~ ^[A-Za-z0-9][A-Za-z0-9.+_%~-]*\.deb$ ]]; then
    echo "gl-fetch: refusing the file name '$file' from the index" >&2
    return 1
  fi
  [[ $size =~ ^[0-9]+$ ]] || { echo "gl-fetch: $file has no size in the index ($size)" >&2; return 1; }
  [[ $4 == SHA256:* ]] || { echo "gl-fetch: $file has no SHA256 in the index ($4)" >&2; return 1; }
  mapfile -t hosts < <(bases "$uri" | awk '!seen[$0]++')
  ((${#hosts[@]} > 0)) || { echo "gl-fetch: no host to fetch $file from ($uri)" >&2; return 1; }
  for ((attempt = 0; attempt < attempts; attempt++)); do
    base=${hosts[attempt % ${#hosts[@]}]}
    have=$(stat -c %s "$part" 2>/dev/null || echo 0)
    if ((have < size)); then
      rc=0
      curl -fsS --connect-timeout 5 --speed-limit "$min_rate" --speed-time "$slow_seconds" -C - -o "$part" "$base$rel" || rc=$?
      have=$(stat -c %s "$part" 2>/dev/null || echo 0)
      ((rc == 0)) || echo "gl-fetch: $file from $base stopped at $have of $size bytes (curl exit $rc)"
    fi
    if ((have == size)) && [[ $(hash_of "$part") == "$want" ]]; then
      sudo install -m 644 "$part" "$archives/$file"
      echo "gl-fetch: $file ($size bytes) from $base"
      return 0
    fi
    # A file too long or with the wrong hash cannot be resumed.
    ((have < size)) || rm -f "$part"
  done
  echo "gl-fetch: $file failed after $attempts attempts" >&2
  return 1
}

# One line per file still to fetch: 'URI' file size SHA256:hex. Reads the local index only: no network, no lock.
# GL_FETCH_APT_OPTS is word-split on purpose: `-o Dir::Etc::SourceParts=...`.
# shellcheck disable=SC2086
uris=$(apt-get ${GL_FETCH_APT_OPTS:-} -o Acquire::ForceHash=SHA256 install --print-uris -qq --no-install-recommends "$@")
while read -r uri file size hash; do
  [[ -n $uri ]] || continue
  uri=${uri#\'}
  fetch "${uri%\'}" "$file" "$size" "$hash"
done <<<"$uris"
