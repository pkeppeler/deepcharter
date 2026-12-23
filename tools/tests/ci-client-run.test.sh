#!/usr/bin/env bash
# Tests tools/ci-client-run.sh with a stub client command and stub jps/jstack on PATH: a hang before the first test restarts the run
# once, a second hang fails with the hang message, a hang after the first test does not restart, and a restart that cannot fit is
# not tried (#2323). An ordinary run, a crash, a missing window and the OpenGL check behave as before.
# Usage: tools/tests/ci-client-run.test.sh
set -euo pipefail

tools=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
work=$(mktemp -d)
bystander=""
trap '[[ -z $bystander ]] || kill "$bystander" 2>/dev/null || true; rm -rf "$work"' EXIT

mkdir -p "$work/bin"
cat >"$work/bin/jps" <<'S'
#!/usr/bin/env bash
[[ ! -e $CLIENT_WORK/lingering ]] || echo "222 net.fabricmc.devlaunchinjector.Main"
echo "111 org.gradle.launcher.daemon.bootstrap.GradleDaemon"
S
cat >"$work/bin/jstack" <<'S'
#!/usr/bin/env bash
echo "FAKE-STACK for $1"
S
# The stub client: attempt n behaves as the n-th word of its arguments, and records its PID.
cat >"$work/bin/client" <<'S'
#!/usr/bin/env bash
n=$(($(cat "$CLIENT_WORK/attempts" 2>/dev/null || echo 0) + 1))
echo "$n" >"$CLIENT_WORK/attempts"
echo "$$" >"$CLIENT_WORK/pid-$n"
mode=${!n:-ok}
window='[Render thread/INFO] (Minecraft) Created window using SDL video driver: offscreen'
start='[Test thread/INFO] (ClientTestLog) CLIENT-GAMETEST START AlphaClientTest'
backend='[Render thread/INFO] (Minecraft) Using graphics backend OpenGL'
echo "attempt $n starts"
case $mode in
  ok) printf '%s\n' "$window" "$backend" "$start" ;;
  slow) echo "$window"; sleep 1; printf '%s\n' "$backend" "$start"; sleep 3 ;;
  hang) printf '%s\n' "$window" "$backend"; exec sleep 100 ;;
  hang-in-test) printf '%s\n' "$window" "$backend" "$start"; exec sleep 100 ;;
  no-window) exec sleep 100 ;;
  crash) printf '%s\n' "$window"; exit 3 ;;
  no-backend) printf '%s\n' "$window" "$start" ;;
  bad-backend) echo "Failed to create backend"; exec sleep 100 ;;
esac
echo "attempt $n ends"
S
chmod +x "$work/bin/jps" "$work/bin/jstack" "$work/bin/client"

failures=0
check() { # check <description> <expected> <actual>
  if [[ $2 == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: expected [$2] got [$3]"; failures=$((failures + 1)); fi
}
count() { grep -c -- "$1" "$out" || true; }
attempts() { cat "$work/attempts" 2>/dev/null || echo 0; }

# run <max seconds> <restart needs> <mode>...
run() {
  local max=$1 needs=$2
  shift 2
  rm -f "$work/attempts" "$work"/pid-*
  out=$work/run.out
  status=0
  PATH="$work/bin:$PATH" CLIENT_WORK=$work CLIENT_HANG_WAIT=2 CLIENT_RESTART_NEEDS=$needs CLIENT_NO_WINDOW=2 CLIENT_EXIT_WAIT=1 \
    CLIENT_POLL=0.2 STALL_POLL=0.2 bash "$tools/ci-client-run.sh" "$work/client.log" "$max" client "$@" >"$out" 2>&1 || status=$?
}

sleep 300 &
bystander=$!

run 60 5 hang ok
check "a hang before the first test: the second start passes" 0 "$status"
check "it restarts once" 2 "$(attempts)"
check "the restart is a warning" 1 "$(count '^::warning::Client GameTests hung before the first test')"
check "no error on a run that recovered" 0 "$(count '^::error::')"
check "the hung run's threads are dumped" 1 "$(count 'Thread dump: .*client hung before its first test')"
check "both runs' logs are streamed" 2 "$(count '^attempt . starts')"
check "the hung run is killed" dead "$(kill -0 "$(cat "$work/pid-1")" 2>/dev/null && echo alive || echo dead)"
check "another process is left alone" alive "$(kill -0 "$bystander" 2>/dev/null && echo alive || echo dead)"

run 60 5 hang hang ok
check "a second hang fails" 1 "$status"
check "there is no third start" 2 "$(attempts)"
check "one error line" 1 "$(count '^::error::')"
check "it names the hang and both threads" 1 "$(count '^::error::Client GameTests hung before the first test.*Render thread.*Test thread.*again after one restart')"
check "it is not the out-of-time message" 0 "$(count 'out of time')"
check "the second hung run is killed" dead "$(kill -0 "$(cat "$work/pid-2")" 2>/dev/null && echo alive || echo dead)"

run 6 2 hang-in-test ok
check "a hang after the first test fails" 1 "$status"
check "and does not restart" 1 "$(attempts)"
check "it is reported as out of time" 1 "$(count '^::error::Client GameTests out of time')"
check "not as the start-up hang" 0 "$(count 'hung before')"

run 30 60 hang ok
check "too little time for a restart fails" 1 "$status"
check "without starting again" 1 "$(attempts)"
check "and says it did not try" 1 "$(count '^::error::Client GameTests hung before the first test.*Did not try to restart')"

touch "$work/lingering"
run 60 5 hang ok
rm "$work/lingering"
check "a game that outlives its run is not joined by a second" 1 "$(attempts)"
check "and the run fails saying so" 1 "$(count '^::error::.*hung game process was still running')"

run 30 5 slow
check "a slow start within the wait passes" 0 "$status"
check "and is not restarted" 1 "$(attempts)"

run 30 5 no-window
check "no window fails" 1 "$status"
check "with its own message" 1 "$(count '^::error::No Minecraft window after 2 seconds')"
check "and no restart" 1 "$(attempts)"

run 30 5 crash
check "a crash keeps its exit status" 3 "$status"
check "and is not restarted" 1 "$(attempts)"

run 30 5 no-backend
check "a run without the OpenGL backend fails" 1 "$status"
check "saying why" 1 "$(count '^::error::The client did not use the OpenGL backend')"

run 30 5 bad-backend
check "a failed backend fails at once" 1 "$(count '^::error::Minecraft could not create a graphics backend')"

exit "$((failures > 0))"
