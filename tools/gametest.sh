#!/usr/bin/env bash
# Usage: tools/gametest.sh [--reverse] <filter>
#        tools/gametest.sh --client <class[,class...]>
#
# Runs the server GameTests whose id matches <filter>: a full id or a prefix
# ending in `*` (for example `pod_drill_test*`). A leading `deepcharter-test:`
# is accepted and not doubled. Runs from the repo root this script lives in,
# and keeps any JAVA_TOOL_OPTIONS already set. Fails when no test matches.
# Refuses a filter with an uppercase letter before Gradle starts (ids are lowercase; PodDrillTest* is the usual slip).
# --reverse runs the server test classes in reverse name order (-PgametestOrder=reverse), to catch a leak from one class
# into another. The tests within a class keep their order, so a filter that matches one class runs the same either way.
#
# --client runs ./gradlew runClientGameTest -PclientTests=<list>: only the client
# test classes matching a comma-separated list of simple names or globs
# (`HangarClientTest`, `Pod*ClientTest`). gradle/gametest.gradle.kts fails the build
# when a term matches no class. Opens a game window and takes a client lock slot.
set -euo pipefail

if [[ ${1-} == --client ]]; then
  clients=${2-}
  if [[ $clients == --reverse || ${3-} == --reverse ]]; then
    echo "gametest.sh: --reverse is for the server tests, not --client" >&2
    exit 2
  fi
  if [[ $# -ne 2 || -z $clients || $clients == -* ]]; then
    echo "usage: tools/gametest.sh --client <class[,class...]>   (e.g. 'HangarClientTest')" >&2
    exit 2
  fi
  if [[ ! $clients =~ ^[A-Za-z0-9_.*,-]+$ ]]; then
    echo "gametest.sh: client filter may contain only letters, digits, _ . - , *" >&2
    exit 2
  fi
  cd "$(dirname "${BASH_SOURCE[0]}")/.."
  exec ./gradlew runClientGameTest "-PclientTests=$clients"
fi

order=()
if [[ ${1-} == --reverse ]]; then
  order=(-PgametestOrder=reverse)
  shift
fi

filter=${1-}
filter=${filter#deepcharter-test:}
if [[ $# -ne 1 || -z $filter ]]; then
  echo "usage: tools/gametest.sh [--reverse] <filter>   (e.g. 'pod_drill_test*')" >&2
  exit 2
fi
# The JVM splits JAVA_TOOL_OPTIONS on whitespace, so a space would become extra JVM options.
if [[ ! $filter =~ ^[A-Za-z0-9_:*.-]+$ ]]; then
  echo "gametest.sh: filter may contain only letters, digits, _ . - : *" >&2
  exit 2
fi

# Fabric reports "found no tests" only after about 45 s of server start, so refuse such a filter up front.
if [[ $filter =~ [A-Z] ]]; then
  snake=$(printf %s "$filter" | sed -E 's/([a-z0-9])([A-Z])/\1_\2/g' | tr '[:upper:]' '[:lower:]')
  echo "gametest.sh: filter '$filter' has uppercase letters, but GameTest ids are lowercase snake_case, so it matches nothing." >&2
  echo "gametest.sh: did you mean '$snake'?" >&2
  exit 2
fi

cd "$(dirname "${BASH_SOURCE[0]}")/.."

export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Dfabric-api.gametest.filter=deepcharter-test:$filter"

log=$(mktemp)
trap 'rm -f "$log"' EXIT

set +e
./gradlew runGameTest ${order[@]+"${order[@]}"} 2>&1 | tee "$log"
status=${PIPESTATUS[0]}
set -e

# Real output: `Test selection matcher (...) found no tests`; the run then exits 255.
if grep -qiF 'found no tests' "$log"; then
  echo "gametest.sh: filter 'deepcharter-test:$filter' matched no GameTests" >&2
  exit 1
fi
exit "$status"
