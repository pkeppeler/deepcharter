# shellcheck shell=bash
# Sourced by tools/cost-pair.sh and tools/cost-run.sh: runs a long child (a build, a cost run) so a signal to the
# script stops it at once (#2059, #2062). Bash defers a trap until a foreground child ends, which for these is
# minutes; a `wait` is cut short instead. The child gets a process group of its own (`set -m`), so stop_child can stop
# its whole tree, and stdin /dev/null, so it never reads the terminal from outside the foreground group.

child=
# The seconds stop_child gives the group after its TERM before it sends KILL.
child_grace=${DEEPCHARTER_CHILD_GRACE:-5}
# run_child <command...>: runs it in a process group of its own and waits; returns its status.
run_child() {
  local status=0
  set -m
  "$@" </dev/null &
  child=$!
  set +m
  wait "$child" || status=$?
  child=
  return "$status"
}
# group_alive <pgid>: some process of the group is still running. A zombie does not count: the group leader stays one
# until it is waited for, and an orphan stays one where init does not reap (a container).
group_alive() {
  ps -A -o pgid=,stat= | awk -v g="$1" '$1 == g && $2 !~ /^Z/ { found = 1 } END { exit !found }'
}
# stop_child: stops the running child's whole group, if there is one, and waits for it. For the script's EXIT trap.
# A group still running child_grace seconds after the TERM (a JVM that defers it) gets KILL, so the trap is bounded.
stop_child() {
  [[ -n $child ]] || return 0
  local i
  kill -TERM -- "-$child" 2>/dev/null || true
  for ((i = 0; i < child_grace * 10; i++)); do
    group_alive "$child" || break
    sleep 0.1
  done
  kill -KILL -- "-$child" 2>/dev/null || true
  wait "$child" 2>/dev/null || true
  child=
}
