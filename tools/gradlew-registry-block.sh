#!/usr/bin/env bash
# Re-adds Deep Charter's #1120 block (one daemon registry per checkout) to gradlew after `gradle wrapper` regenerates it.
# A Gradle wrapper upgrade, Renovate's included, rewrites gradlew from Gradle's template and drops the block;
# tools/tests/gradle-worktree-isolation.test.sh fails until it is back. renovate.json runs it after a wrapper update. Idempotent: a gradlew that already has the block is left alone.
# Usage: tools/gradlew-registry-block.sh [path/to/gradlew]   (default: the repo's gradlew)
set -euo pipefail

gradlew=${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/gradlew}
marker='org.gradle.daemon.registry.base'
if grep -qF -- "$marker" "$gradlew"; then
  echo "$gradlew already has the #1120 block"
  exit 0
fi

# The block goes right after the line that sets APP_HOME, which it reads.
# shellcheck disable=SC2016 # a literal line of gradlew, not an expansion
anchor='APP_HOME=$( cd -P'
if ! grep -qF -- "$anchor" "$gradlew"; then
  echo "$gradlew has no line starting '$anchor': Gradle changed its template; put the block after the line that sets APP_HOME by hand" >&2
  exit 1
fi

# Not $(cat <<'B'): bash 3.2 (macOS) cannot parse a case pattern inside $( ).
IFS= read -r -d '' block <<'B' || true

# Deep Charter (#1120): one daemon registry per checkout. Why, and what breaks it: tools/tests/gradle-worktree-isolation.test.sh
case "${GRADLE_OPTS-}" in
  *org.gradle.daemon.registry.base*) ;; # a caller that set its own registry keeps it
  *) GRADLE_OPTS="${GRADLE_OPTS:+$GRADLE_OPTS }\"-Dorg.gradle.daemon.registry.base=$APP_HOME/.gradle/daemon-registry\""
     export GRADLE_OPTS ;;
esac
B
block=${block%$'\n'}
tmp=$(mktemp "$gradlew.XXXXXX")
ANCHOR=$anchor BLOCK=$block awk '{ print } !done && index($0, ENVIRON["ANCHOR"]) == 1 { print ENVIRON["BLOCK"]; done = 1 }' "$gradlew" >"$tmp"
chmod --reference="$gradlew" "$tmp" 2>/dev/null || chmod 755 "$tmp"
mv "$tmp" "$gradlew"
echo "restored the #1120 block in $gradlew"
