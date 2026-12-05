#!/usr/bin/env bash
# Tests tools/lib/jdk25.sh (#1632) with stub JDKs: 25 on PATH, 25 only in Gradle's jdks dir (Linux and macOS layouts), the lowest
# qualifying one first, and none at all (a loud failure naming where it looked).
# Usage: tools/tests/jdk25.test.sh
set -euo pipefail

repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
# shellcheck source=../lib/jdk25.sh
source "$repo/tools/lib/jdk25.sh"

failures=0
check() { # check <description> <expected> <actual>
  if [[ $2 == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: expected [$2] got [$3]"; failures=$((failures + 1)); fi
}

# stub_java <bin dir> <version>: a java that reports <version> the way a JDK does, after a JAVA_TOOL_OPTIONS line as in a container
stub_java() {
  mkdir -p "$1"
  printf '#!/usr/bin/env bash\necho "Picked up JAVA_TOOL_OPTIONS: -Dx=1" >&2\necho "openjdk version \\"%s\\" 2026-10-20" >&2\n' "$2" >"$1/java"
  chmod +x "$1/java"
}

# run <PATH> <GRADLE_USER_HOME>: prints "<status>:<jdk25_home>", stderr in $work/err.
# PATH holds only the stub java and links to the commands the lib runs, so the system's own java is never seen.
base_path=$work/coreutils
mkdir -p "$base_path"
for c in sed sort head bash; do ln -s "$(command -v "$c")" "$base_path/$c"; done
run() {
  local status=0
  jdk25_home='unset'
  PATH="$1:$base_path" GRADLE_USER_HOME="$2" find_jdk25 2>"$work/err" || status=$?
  echo "$status:$jdk25_home"
}

stub_java "$work/path25" 25.0.1
stub_java "$work/path21" 21.0.9
stub_java "$work/path26" 26
mkdir -p "$work/empty"

check "JDK 25 on PATH: used as is, nothing to prepend" "0:" "$(run "$work/path25" "$work/nogradle")"
check "JDK 26 on PATH counts too (the checks need 25 or newer)" "0:" "$(run "$work/path26" "$work/nogradle")"

g=$work/gradle1
stub_java "$g/jdks/eclipse_adoptium-21-amd64-linux.2/bin" 21.0.9
stub_java "$g/jdks/eclipse_adoptium-25-amd64-linux.2/bin" 25.0.4.1
check "JDK 21 on PATH, 25 only in Gradle's jdks dir: that JDK's home" "0:$g/jdks/eclipse_adoptium-25-amd64-linux.2" "$(run "$work/path21" "$g")"
check "no java on PATH, 25 in Gradle's jdks dir: that JDK's home" "0:$g/jdks/eclipse_adoptium-25-amd64-linux.2" "$(run "$work/empty" "$g")"

g=$work/gradle2
stub_java "$g/jdks/zulu-26/bin" 26
stub_java "$g/jdks/adoptium-25-aarch64-os_x.2/Contents/Home/bin" 25.0.4
check "macOS layout, and the lowest qualifying version before a newer one" "0:$g/jdks/adoptium-25-aarch64-os_x.2/Contents/Home" "$(run "$work/path21" "$g")"

g=$work/gradle3
stub_java "$g/jdks/eclipse_adoptium-21-amd64-linux/bin" 21.0.9
mkdir -p "$g/jdks/broken/bin"
check "none at all: fails" "1:" "$(run "$work/path21" "$g")"
err=$(cat "$work/err")
check "the failure says what PATH's java is" "yes" "$([[ $err == *"java on PATH ($work/path21/java) is 21"* ]] && echo yes || echo no)"
check "the failure names each JDK it rejected" "yes" "$([[ $err == *"$g/jdks/eclipse_adoptium-21-amd64-linux is 21"* ]] && echo yes || echo no)"
check "the failure names every place it looked" "yes" "$([[ $err == *"looked at: java on PATH, $g/jdks/*/bin/java, $g/jdks/*/Contents/Home/bin/java"* ]] && echo yes || echo no)"
check "no java anywhere: fails and says so" "1:" "$(run "$work/empty" "$work/nogradle")"
check "the failure says there is no java on PATH" "yes" "$([[ $(cat "$work/err") == *"no java on PATH"* ]] && echo yes || echo no)"
out=$( (unset GRADLE_USER_HOME; HOME=$work/home PATH="$work/empty:$base_path" find_jdk25 2>&1 || true))
check "GRADLE_USER_HOME unset: looks under ~/.gradle" "yes" "$([[ $out == *"$work/home/.gradle/jdks/*/bin/java"* ]] && echo yes || echo no)"

if [[ $failures -gt 0 ]]; then
  echo "$failures check(s) failed"
  exit 1
fi
echo "all checks passed"
