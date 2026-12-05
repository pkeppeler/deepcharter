# shellcheck shell=bash
# find_jdk25 (#1632): finds a JDK 25 or newer for the steps that run java and javac from PATH (the gate fixture checks), so a
# machine whose system java is older (a cloud container's 21) needs no manual PATH step. Gradle itself needs no help: its daemon
# JVM comes from gradle/gradle-daemon-jvm.properties.
#
# Looks, in order, at: java on PATH; then each JDK Gradle provisioned under ${GRADLE_USER_HOME:-~/.gradle}/jdks (Linux layout
# <dir>/bin/java, macOS layout <dir>/Contents/Home/bin/java), lowest version first. It never downloads one.
# On success it sets jdk25_home: empty when PATH's java already qualifies, else the JDK's home, to put first on PATH
# ("$jdk25_home/bin") and in JAVA_HOME. On failure it prints what it found and every place it looked, and returns 1.

jdk25_major() { # jdk25_major <java>: prints the major version java -version reports, or nothing
  "$1" -version 2>&1 | sed -nE 's/.*version "([0-9]+).*/\1/p' | head -n 1
}

find_jdk25() {
  jdk25_home=
  local java major found=() jdks=${GRADLE_USER_HOME:-$HOME/.gradle}/jdks
  if java=$(command -v java 2>/dev/null); then
    major=$(jdk25_major "$java")
    [[ -n $major && $major -ge 25 ]] && return 0
    found+=("java on PATH ($java) is ${major:-of unknown version}")
  else
    found+=("no java on PATH")
  fi
  local candidates=() home
  for java in "$jdks"/*/bin/java "$jdks"/*/Contents/Home/bin/java; do
    [[ -x $java ]] || continue
    major=$(jdk25_major "$java")
    [[ -n $major ]] || continue
    candidates+=("$major ${java%/bin/java}")
  done
  if [[ ${#candidates[@]} -gt 0 ]]; then
    while read -r major home; do
      if [[ $major -ge 25 ]]; then jdk25_home=$home; return 0; fi
      found+=("$home is $major")
    done < <(printf '%s\n' "${candidates[@]}" | sort -n)
  fi
  {
    printf 'no JDK 25 found: '
    printf '%s; ' "${found[@]}"
    echo
    echo "  looked at: java on PATH, $jdks/*/bin/java, $jdks/*/Contents/Home/bin/java"
    echo "  put a JDK 25 on PATH, or run any ./gradlew task once so Gradle provisions the daemon's JDK 25 into $jdks"
  } >&2
  return 1
}
