#!/usr/bin/env bash
# Runs the client GameTests for .github/actions/client-gametest and ends the run with a message before the job limit would.
# It starts COMMAND with its output in LOG, streams LOG, and dumps threads when LOG goes silent (tools/ci-stall-watch.sh).
# MAX_SECONDS is what the job's deadline leaves the run, a restart included.
#
# A client that has a window but has started no test after CLIENT_HANG_WAIT seconds is hung (#2323: fabric-client-gametest-api can
# deadlock the render thread against the test thread at start-up). The run is then killed by the PID this script started (Gradle
# cancels the build, which ends the game) and started once more, if CLIENT_RESTART_NEEDS seconds are left. A hang after the first
# CLIENT-GAMETEST START line is never restarted: it is inside a test.
#
# Usage: tools/ci-client-run.sh LOG MAX_SECONDS COMMAND...
# Env (defaults are CI's; tools/tests/ci-client-run.test.sh shortens them):
#   CLIENT_HANG_WAIT      30   seconds with a window and no test. Over 261 shard jobs of 12-23 the first START line came at most
#                              9.5 s after the window (p99 8.9), and a slow runner is 1.3 times slower.
#   CLIENT_RESTART_NEEDS  140  seconds a restart needs to be worth trying: about 30 to the first test and 110 for a mean shard.
#   CLIENT_NO_WINDOW      120  seconds from a start with no window at all.
#   CLIENT_EXIT_WAIT      20   seconds for a killed run's game process to end.
#   CLIENT_POLL           2    seconds between checks.
set -euo pipefail

usage="usage: ci-client-run.sh LOG MAX_SECONDS COMMAND..."
log=${1:?$usage}
max_seconds=${2:?$usage}
shift 2
[[ $# -gt 0 ]] || { echo "$usage" >&2; exit 2; }

hang_wait=${CLIENT_HANG_WAIT:-30}
restart_needs=${CLIENT_RESTART_NEEDS:-140}
no_window=${CLIENT_NO_WINDOW:-120}
exit_wait=${CLIENT_EXIT_WAIT:-20}
poll=${CLIENT_POLL:-2}
tools=$(cd "$(dirname "$0")" && pwd)

run_pid=
watch_pid=
printed=0
restarted=
trap '[[ -z $watch_pid ]] || kill "$watch_pid" 2>/dev/null || true' EXIT

# Prints what LOG gained since the last call.
stream() {
  local size
  size=$(wc -c <"$log" | tr -d ' ')
  if ((size > printed)); then
    tail -c "+$((printed + 1))" "$log" | head -c "$((size - printed))"
    printed=$size
  fi
}

start_run() {
  : >"$log"
  printed=0
  started=$SECONDS
  window_at=
  "$@" >>"$log" 2>&1 &
  run_pid=$!
  # Thread dump of the client JVM (it hosts TwoPlayerServer too) when the log is silent for 60 s. A dump during a long world load
  # or a dedicated-server start is expected noise, not a failure. It exits when the run does; the trap is the backstop.
  "$tools/ci-stall-watch.sh" "$log" "$run_pid" 60 &
  watch_pid=$!
}

end_run() {
  kill "$run_pid" 2>/dev/null || true
  kill "$watch_pid" 2>/dev/null || true
  wait "$run_pid" 2>/dev/null || true
  wait "$watch_pid" 2>/dev/null || true
  stream
}

fail() {
  stream
  echo "::error::$1"
  end_run
  exit 1
}

game_running() {
  jps -l 2>/dev/null | grep -E 'devlaunchinjector|launch\.knot\.Knot' >/dev/null
}

# The hung state: a window, no test. Ends the script, or starts the run again.
restart_hung_run() {
  local hung left since
  hung="Client GameTests hung before the first test: a window for $hang_wait s and no CLIENT-GAMETEST START line. The known cause is a start-up deadlock between the Render thread (Minecraft.postRunTasks) and the Test thread (ThreadingImpl.enterPhase), #2323: check both in the thread dump above"
  stream
  "$tools/ci-stall-watch.sh" --dump "$log" || true
  [[ -z $restarted ]] || fail "$hung. It hung again after one restart"
  left=$((max_seconds - SECONDS))
  ((left >= restart_needs)) || fail "$hung. Did not try to restart: $left s are left and a restart needs $restart_needs"
  echo "::warning::Client GameTests hung before the first test (Render thread in Minecraft.postRunTasks, Test thread in ThreadingImpl.enterPhase, #2323): starting the client again, once, with $left s left"
  end_run
  since=$SECONDS
  while game_running; do
    ((SECONDS - since < exit_wait)) || fail "$hung. Did not restart: the hung game process was still running $exit_wait s after its run was killed"
    sleep "$poll"
  done
  restarted=1
  start_run "$@"
}

warn_seconds=$((max_seconds * 8 / 10))
warned=
start_run "$@"
while kill -0 "$run_pid" 2>/dev/null; do
  stream
  if grep -q 'Failed to create backend' "$log"; then
    fail "Minecraft could not create a graphics backend"
  fi
  if ((SECONDS >= warn_seconds)) && [[ -z $warned ]]; then
    warned=1
    echo "::warning::Client GameTests passed 80% of the $max_seconds seconds the job deadline left them: rebalance gradle/client-test-weights.txt or add a shard (gradle/ci-budget.txt)"
  fi
  if ((SECONDS >= max_seconds)); then
    fail "Client GameTests out of time: setup left the run $max_seconds s of the job deadline${restarted:+, part of them lost to a hung first start}, and the tests ran past it (setup, shard weight or runner speed: gradle/ci-budget.txt)"
  fi
  if ! grep -q 'Created window using SDL video driver' "$log"; then
    ((SECONDS - started < no_window)) || fail "No Minecraft window after $no_window seconds"
  elif ! grep -q 'CLIENT-GAMETEST START ' "$log"; then
    window_at=${window_at:-$SECONDS}
    if ((SECONDS - window_at >= hang_wait)); then
      restart_hung_run "$@"
      continue
    fi
  fi
  sleep "$poll"
done
status=0
wait "$run_pid" || status=$?
wait "$watch_pid" || true
stream
if ((status != 0)); then
  exit "$status"
fi
if ! grep -q 'Using graphics backend OpenGL' "$log"; then
  echo "::error::The client did not use the OpenGL backend that options.txt asks for"
  exit 1
fi
