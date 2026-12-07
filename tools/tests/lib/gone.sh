# shellcheck shell=bash
# Sourced by tools/tests/cost-run.test.sh and cost-pair.test.sh, whose TERM cases check a stopped process is gone.
# gone <pid>: within 2 s, no such process, or a zombie no one reaped (a container's init may not).
gone() {
  local stat i
  for ((i = 0; i < 20; i++)); do
    stat=$(ps -o stat= -p "$1" 2>/dev/null || true)
    [[ -z $stat || $stat == Z* ]] && return 0
    /bin/sleep 0.1
  done
  return 1
}
