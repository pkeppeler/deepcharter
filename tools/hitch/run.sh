#!/usr/bin/env bash
# Plays the shipped dedicated server with bot pilots and records every tick (#1175).
# Usage: tools/hitch/run.sh <server dir> <world to copy> <out dir> <pilots 1-4> <stage> <minutes> [explorers]
# Linux only: it and the probe read the server's processor time and memory from /proc.
#   <server dir>  the unzipped server zip of tools/package-friends-build.sh, run once so its jars are there
#   <stage>       fresh, or a stage of /deepcharter start
#   [explorers]   how many pilots take new ground on every trip; all by default, the rest stay in dug shafts
set -euo pipefail
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
server=$(cd "$1" && pwd) world=$(cd "$2" && pwd) pilots=$4 stage=$5 minutes=$6 explorers=${7:-$4}
mkdir -p "$3"
out=$(cd "$3" && pwd)
java=${JAVA_HOME:?set JAVA_HOME to Java 25}/bin
cp=$(find "$server"/libraries "$server"/versions "$server"/.fabric/processedMods "$server"/mods -name '*.jar' | tr '\n' ':')
mkdir -p "$out/classes" "$out/run"
echo "$minutes" >"$out/minutes.txt"
"$java/javac" -nowarn -d "$out/classes" -cp "$cp" "$here/HitchProbe.java"
cp "$here/fabric.mod.json" "$out/classes/"
"$java/jar" cf "$out/hitch-probe.jar" -C "$out/classes" .
cp -r "$server"/{mods,libraries,versions,.fabric,eula.txt,server.properties} "$server"/fabric-server-*.jar "$out/run/"
rm -rf "$out/run/world" "$out/run/crash-reports"
cp -r "$world" "$out/run/world"
# A bot has no client to make it fall when the floor goes, and the server kicks a player who floats.
sed -i 's/^allow-flight=.*/allow-flight=true/' "$out/run/server.properties"
cd "$out/run"
# HITCH_JAVA_FLAGS replaces the flags of the shipped start.sh, to compare others.
read -ra flags <<<"${HITCH_JAVA_FLAGS:--Xms2G -Xmx4G}"
"$java/java" "${flags[@]}" "-Xlog:gc,safepoint:file=$out/gc.log:uptime" \
  "-Dfabric.addMods=$out/hitch-probe.jar" "-Dhitch.out=$out" "-Dhitch.pilots=$pilots" "-Dhitch.stage=$stage" \
  "-Dhitch.minutes=$minutes" "-Dhitch.explorers=$explorers" \
  -jar fabric-server-*.jar nogui </dev/null >"$out/server.log" 2>&1 &
server_pid=$!
trap 'kill "$server_pid" 2>/dev/null && wait "$server_pid" || true' EXIT
: >"$out/rss.txt"
while kill -0 "$server_pid" 2>/dev/null; do
  awk '/VmRSS/ {print $2}' "/proc/$server_pid/status" >>"$out/rss.txt" 2>/dev/null || true
  sleep 5
done
status=0
wait "$server_pid" || status=$?
# The server ends with 0 after a crash of its own.
if [[ $status -eq 0 ]] && compgen -G "$out/run/crash-reports/*" >/dev/null; then
  status=1
fi
if [[ $status -ne 0 ]]; then
  echo "the server crashed or was stopped ($status): $out/server.log" >&2
fi
exit "$status"
