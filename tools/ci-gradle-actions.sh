#!/usr/bin/env bash
# Usage: tools/ci-gradle-actions.sh [<repository> <commit>]   (the step before `uses: ./.ci-actions/gradle/<action>`)
#
# Puts the files of gradle/actions that we run, at the pinned commit, into .ci-actions/gradle. The runner's own download of
# the action is 18 MB, waits 100 s for a transfer that stands still, and no setting of ours reaches that (#2755). This one
# gives a transfer up after 15 s under 200,000 bytes a second or 45 s in all, and tries 4 times. git checks every object it
# receives against
# its id, so what lands is what the pinned commit holds. The source maps are left out. Renovate moves the pin (renovate.json).
# The arguments are for the test.
set -euo pipefail

repository=${1:-https://github.com/gradle/actions.git}
pin=${2:-8da46b539cd8fe6ab27ca75128919a18d757604c} # v6.4.1
dir=.ci-actions/gradle
files=(
  /setup-gradle/
  /wrapper-validation/
  '/dist/setup-gradle/**/index.js'
  '/dist/wrapper-validation/**/index.js'
  /sources/vendor/
  /sources/src/resources/
)

export GIT_HTTP_LOW_SPEED_LIMIT=${GIT_HTTP_LOW_SPEED_LIMIT:-200000}
export GIT_HTTP_LOW_SPEED_TIME=${GIT_HTTP_LOW_SPEED_TIME:-15}
try_seconds=${CI_FETCH_TRY_SECONDS:-45}

# A Mac has no `timeout`; the runners do.
limited() {
  if command -v timeout >/dev/null; then timeout -k 5 "$try_seconds" "$@"; else "$@"; fi
}

fetch() {
  rm -rf "$dir" \
    && git init -q "$dir" \
    && git -C "$dir" remote add origin "$repository" \
    && git -C "$dir" sparse-checkout set --no-cone "${files[@]}" \
    && limited git -C "$dir" fetch -q --depth 1 --no-tags --filter=blob:none origin "$pin" \
    && limited git -C "$dir" checkout -q "$pin"
}

attempts=4
for ((attempt = 1; ; attempt++)); do
  fetch && break
  if ((attempt == attempts)); then
    echo "::error::Network failure: could not fetch gradle/actions at $pin in $attempts attempts (the last error is above)"
    exit 1
  fi
  delay=$((5 << (attempt - 1)))
  echo "::warning::fetching gradle/actions failed (attempt $attempt of $attempts); retrying in ${delay}s"
  sleep "$delay"
done
echo "gradle/actions $pin is in $dir after $SECONDS s"
