# Sourced by tools/cost-pair.sh and tools/cost-run.sh: runs a long child (a build, a cost run) so a signal to the
# script stops it at once (#2059, #2062). Bash defers a trap until a foreground child ends, which for these is
# minutes; a `wait` is cut short instead. The child gets a process group of its own (`set -m`), so stop_child can stop
# its whole tree, and stdin /dev/null, so it never reads the terminal from outside the foreground group.

child=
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
# stop_child: stops the running child's whole group, if there is one, and waits for it. For the script's EXIT trap.
stop_child() {
  if [[ -n $child ]]; then
    kill -TERM -- "-$child" 2>/dev/null || true
    wait "$child" 2>/dev/null || true
    child=
  fi
}
