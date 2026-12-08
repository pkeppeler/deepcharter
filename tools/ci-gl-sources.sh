#!/usr/bin/env bash
# Prints the apt-get options that keep the client action's GL update (.github/actions/client-gametest) to what the GL
# packages need (#2095): no Translation files, and, from the image's Ubuntu sources, only the main component of the
# -updates suites, written as a sources file of its own under <dir>. The update otherwise fetches every component of
# every suite and the third-party lists, over 5.4 MB; a mirror at about 120 kB/s ran that past the update's bound, so the
# fetch never ran and the fallback install 404'd on the stale index. Keeping the other lists (APT::Get::List-Cleanup=0)
# is sound because Ubuntu copies each -security upload into -updates, and a pool file is removed only once no index
# names it, so the version a fresh -updates index names is always in the pool. With no -updates suite in the sources it
# prints the Translation option alone, a warning goes to stderr, and the update fetches everything, as before #2095; so
# does every other failure (an unreadable sources file, a directory it cannot write), and it still exits 0, because the
# caller chains the update after it with && and a non-zero exit would skip the update for the fallback on a stale index.
# With a <uri>, each kept stanza's URIs field becomes that one URI, so a second update can skip a mirror whose update
# failed (#2157: a mirror at 6 kB/s ran the update past its bound). The full-update fallback ignores it.
# Usage: tools/ci-gl-sources.sh <dir> [<uri>]
# Env: GL_SOURCES (the sources file to read, default /etc/apt/sources.list.d/ubuntu.sources).
set -euo pipefail

if [[ $# -lt 1 || $# -gt 2 ]]; then
  echo "usage: ci-gl-sources.sh <dir> [<uri>]" >&2
  exit 2
fi
dir=$1
uri=${2:-}
if [[ -n $uri && ! $uri =~ ^https?://[^[:space:]]+$ ]]; then
  echo "usage: ci-gl-sources.sh <dir> [<uri>]: '$uri' is not one http or https URI" >&2
  exit 2
fi
sources=${GL_SOURCES:-/etc/apt/sources.list.d/ubuntu.sources}
options="-o Acquire::Languages=none"

# full <why>: the update fetches every list.
full() {
  echo "gl-sources: $1; the update fetches every list" >&2
  echo "$options"
  exit 0
}

# The options are word-split by the caller.
[[ ! $dir =~ [[:space:]] ]] || full "the directory '$dir' has whitespace"
[[ -r $sources ]] || full "cannot read $sources"

# deb822 stanzas: keep each `deb` stanza that is enabled and names a -updates suite, with only those suites and `main`
# (and with `uri` as its only URI, when one is given). Comment lines are dropped; a continuation line (leading
# whitespace) belongs to the field above it.
slim=$(awk -v RS= -v uri="$uri" '
  {
    n = split($0, line, "\n"); out = ""; suites = ""; field = ""; deb = 0; enabled = 1
    for (i = 1; i <= n; i++) {
      l = line[i]
      if (l ~ /^#/) continue
      if (l ~ /^[ \t]/) {
        val = l
      } else {
        field = tolower(substr(l, 1, index(l, ":") - 1)); val = substr(l, index(l, ":") + 1)
        if (field == "types") { if (val ~ /(^|[ \t])deb([ \t]|$)/) deb = 1; continue }
        if (field == "enabled" && tolower(val) ~ /no/) enabled = 0
      }
      if (field == "suites") {
        m = split(val, s, /[ \t]+/)
        for (j = 1; j <= m; j++) if (s[j] ~ /-updates$/) suites = suites " " s[j]
      } else if (field == "uris" && uri != "") {
        if (l !~ /^[ \t]/) out = out "URIs: " uri "\n"
      } else if (field != "components" && field != "types") {
        out = out l "\n"
      }
    }
    if (deb && enabled && suites != "") printf "Types: deb\n%sSuites:%s\nComponents: main\n\n", out, suites
  }' "$sources") || full "awk could not read $sources"

[[ -n $slim ]] || full "no -updates suite in $sources"
mkdir -p "$dir/parts" 2>/dev/null && [[ -z $(ls -A "$dir/parts") ]] || full "cannot make an empty $dir/parts"
{ printf '%s\n' "$slim" >"$dir/gl.sources"; } 2>/dev/null || full "cannot write $dir/gl.sources"
echo "$options -o Dir::Etc::SourceList=$dir/gl.sources -o Dir::Etc::SourceParts=$dir/parts -o APT::Get::List-Cleanup=0"
