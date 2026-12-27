#!/usr/bin/env bash
# Usage: tools/ci-shard-main.sh <dir> <shard-count>   (run by the build and tool-tests aggregate jobs, from main)
#
# <dir> holds the `main-sha-<i>` files the shards uploaded (.github/actions/upload-merged-main). SHARD_KIND (build or tool)
# names them in messages; its default, client, is for a re-run of a Client tests run from before #1116, which sets none.
# Succeeds only when all <shard-count> hold a sha and they agree: then it prints a `merged-main` notice for it (and writes
# `main-sha=<sha>` to $GITHUB_OUTPUT when set).
set -euo pipefail

if [[ $# -ne 2 || ! $2 =~ ^[1-9][0-9]*$ ]]; then
  echo "usage: tools/ci-shard-main.sh <dir> <shard-count>" >&2
  exit 2
fi
dir=$1
count=$2
kind=${SHARD_KIND:-client}
[[ $kind =~ ^[a-z]+$ ]] || { echo "SHARD_KIND must be a lowercase word, not '$kind'" >&2; exit 2; }

agreed=
for ((i = 1; i <= count; i++)); do
  sha=
  [[ ! -f $dir/main-sha-$i ]] || read -r sha <"$dir/main-sha-$i" || true
  [[ $sha =~ ^[0-9a-f]{40}$ ]] \
    || { echo "::error::The $kind shard $i recorded no merged main sha"; exit 1; }
  if [[ -z $agreed ]]; then
    agreed=$sha
  elif [[ $sha != "$agreed" ]]; then
    echo "::error::The $kind shards merged different mains: shard 1 $agreed, shard $i $sha"
    exit 1
  fi
done

echo "Every $kind shard merged origin/main $agreed"
echo "::notice title=merged-main::$agreed"
[[ -z ${GITHUB_OUTPUT-} ]] || echo "main-sha=$agreed" >>"$GITHUB_OUTPUT"
