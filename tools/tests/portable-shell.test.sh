#!/usr/bin/env bash
# Lint: forbid BSD-only shell forms in tools/, .githooks/ and .claude/hooks/ (CI runs on GNU/Linux, dev runs on macOS).
#   stat -f             GNU: filesystem status, exits 0, so a `|| stat -c` fallback never runs
#   sed -i '' / sed -i ""  GNU sed reads '' as the script's file argument and fails
#   date -j / date -v   BSD date only
#   mkfile              BSD only
#   shasum              perl script, absent on minimal Linux; needs a sha<N>sum fallback on
#                       the same line or the next
#   grep '\|', '\+', '\b' in a basic (no -E, -P or -F) grep, continuation lines included, checked only in the tests the pre-push hook runs ('# repo-lint'),
#                       which a Mac must pass
# A line may opt out with a trailing: # portable: <reason>   (reason required)
# Detection is line-based and errs toward over-flagging. Full-line comments are skipped.
# repo-lint
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)

# scan FILE...: print file:line for each unannotated BSD-only form.
scan() {
  local f
  for f in "$@"; do
    awk '
      # True when a grep command in text has no -E, -P or -F and a \|, \+ or \b in a word of its own. A command ends at an
      # unquoted | ; & < > or ) , so the words of a neighbour (a printf, say) are not judged.
      function basic_grep(text,    rest, n, i, c, quote, word, extended, gnu) {
        rest = text
        while (match(rest, /(^|[^[:alnum:]_.-])grep[ \t]/)) {
          rest = substr(rest, RSTART + RLENGTH)
          n = length(rest); quote = ""; word = ""; extended = 0; gnu = 0
          for (i = 1; i <= n + 1; i++) {
            c = i <= n ? substr(rest, i, 1) : ";"
            if (quote == "" && index(" \t|;&<>)", c)) {
              if (word ~ /^-[A-Za-z]*[EPF]/ || word ~ /^--(extended-regexp|perl-regexp|fixed-strings)$/) extended = 1
              if (word ~ /\\[|+b]/) gnu = 1
              word = ""
              if (c == " " || c == "\t") continue
              break
            }
            if (c == "\\" && quote != "\047") { word = word c substr(rest, i + 1, 1); i++; continue }
            if (quote == "" && (c == "\047" || c == "\"")) quote = c
            else if (c == quote) quote = ""
            word = word c
          }
          if (gnu && !extended) return 1
        }
        return 0
      }
      function check(text, nexttext) {
        if (text ~ /# portable: [^ ]/) return 0
        if (text ~ /(^|[^[:alnum:]_.-])stat[ \t]+-f/) return 1
        if (text ~ /(^|[^[:alnum:]_.-])sed[ \t]+(-[A-Za-z]+[ \t]+)*(-[A-Za-z]*i[ \t]*|--in-place=)(\047\047|"")/) return 1
        if (text ~ /(^|[^[:alnum:]_.-])date[ \t]+-[jv]/) return 1
        if (text ~ /(^|[^[:alnum:]_.-])mkfile([^[:alnum:]_-]|$)/) return 1  # portable: lint pattern, not a call
        if (text ~ /(^|[^[:alnum:]_.-])shasum([^[:alnum:]_-]|$)/) {  # portable: lint pattern, not a call
          if ((text " " nexttext) ~ /sha([0-9]+|\\?\$[{]?[A-Za-z0-9_]+[}]?)sum/) return 0
          return 1
        }
        return 0
      }
      { lines[FNR] = $0 }
      /^# repo-lint(:|$)/ && !/not-run/ { marked = 1 }
      END {
        for (i = 1; i <= FNR; i++) {
          if (lines[i] ~ /^[ \t]*#/) continue
          nxt = (i < FNR && lines[i + 1] !~ /^[ \t]*#/) ? lines[i + 1] : ""
          if (check(lines[i], nxt)) hit[i] = 1
        }
        # grep reads a command whole, so lines joined by a trailing backslash are judged together and named by the first.
        for (i = 1; i <= FNR; i = last + 1) {
          last = i
          whole = lines[i]
          while (lines[i] !~ /^[ \t]*#/ && whole ~ /\\$/ && last < FNR) whole = substr(whole, 1, length(whole) - 1) " " lines[++last]
          if (marked && lines[i] !~ /^[ \t]*#/ && whole !~ /# portable: [^ ]/ && basic_grep(whole)) hit[i] = 1
        }
        for (i = 1; i <= FNR; i++) if (i in hit) print FILENAME ":" i
      }
    ' "$f"
  done
}

fail=0
check() { # check NAME EXPECTED_OUTPUT ACTUAL_OUTPUT
  if [[ $2 == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: expected [$2] got [$3]"; fail=1; fi
}

# --- the lint itself, on fixtures (commands are built from variables so this file has no hit) ---
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
st=stat sd=sed dt=date mk=mk""file sh=sha""sum q="'"
{
  echo "n=\$($st -f %z f)"
  echo "$sd -i $q$q /x/d f"
  echo "$sd -i \"\" /x/d f"
  echo "$sd -E -i $q$q /x/d f"
  echo "$dt -j -f %s 1 +%F"
  echo "$dt -v-1d +%F"
  echo "$mk 1m f"
  echo "$sh -a 256 f"
  echo "x | $sh"
  echo "/usr/bin/$st -f %z f"
  echo "$sd -Ei $q$q /x/d f"
  echo "$sd -ni $q$q /x/d f"
  echo "$sd --in-place=$q$q /x/d f"
} >"$tmp/positive.sh"
check "positive: every BSD-only form is caught" "$(printf '%s\n' "$tmp/positive.sh:"{1..13})" "$(scan "$tmp/positive.sh")"

{
  echo "n=\$($st -c %s f)"
  echo "$sd -i.bak /x/d f"
  echo "$sd -i -e /x/d f"
  echo "$sd -n 1p f"
  echo "$dt +%F"
  echo "$dt -u +%F"
  echo "# $st -f %z f"
  echo "  # $sh -a 256 f"
  echo "echo my-$mk"
  echo "echo xshasumx"
  echo "$sh -a 256 f || sha256sum f"
  echo "if command -v $sh; then $sh -a \"\$1\" f; else \"sha\$1sum\" f; fi"
} >"$tmp/negative.sh"
check "negative: portable lines are not flagged" "" "$(scan "$tmp/negative.sh")"

{
  echo "$sh -a 256 f \\"
  echo "  || sha256sum f"
  echo "$sh -a 256 f"
  echo "echo unrelated"
  echo "$sh -a 256 f"
  echo "# sha256sum f"
} >"$tmp/fallback.sh"
check "fallback: sha<N>sum on the same or next line passes; comment line does not" "$(printf '%s\n' "$tmp/fallback.sh:"{3,5})" "$(scan "$tmp/fallback.sh")"

{
  echo "$st -f %z f # portable: macOS-only branch guarded by uname"
  echo "$st -f %z f # portable:"
  echo "$st -f %z f # portable: "
  echo "$st -f %z f # portable"
} >"$tmp/annotated.sh"
check "annotated: reason required, reasoned line passes" "$(printf '%s\n' "$tmp/annotated.sh:"{2,3,4})" "$(scan "$tmp/annotated.sh")"

gp="grep"
# shellcheck disable=SC2028 # the backslashes are the fixture
{
  echo "# repo-lint"
  echo "$gp -q 'a\\|b' f"
  echo "if $gp -q \"x\\b\" f; then :; fi"
  echo "$gp -qE 'a|b' f"
  echo "$gp -rnE '\\bx' d"
  echo "$gp -q ab f"
  echo "$gp -A 3 -E 'a|\\bx' f"
  echo "printf 'a\\|b\\n' | $gp -q ab"
  echo "$gp -q 'ab\\+' f"
  echo "$gp -q \\"
  echo "  'a\\|b' f"
  echo "$gp -q 'a|b;\\|c' f; echo done"
} >"$tmp/marked.sh"
check "marked test: a basic grep with an alternation or a word boundary is caught" "$(printf '%s\n' "$tmp/marked.sh:"{2,3,9,10,12})" "$(scan "$tmp/marked.sh")"
sed 's/^# repo-lint$/# repo-lint: not-run it is not run by the hook/' "$tmp/marked.sh" >"$tmp/unrun.sh"
check "a test the hook does not run may use them" "" "$(scan "$tmp/unrun.sh")"

# --- the repo ---
files=()
while IFS= read -r f; do files+=("$f"); done < <(find "$root/tools" -name '*.sh' -type f | sort)
for hook in "$root"/.githooks/* "$root"/.claude/hooks/*.sh; do [[ -f $hook ]] && files+=("$hook"); done
check "repo: scan covers shell files" "yes" "$([[ ${#files[@]} -gt 0 ]] && echo yes || echo no)"
hits=$(scan "${files[@]}")
if [[ -n $hits ]]; then
  echo "FAIL repo: BSD-only shell form (breaks on CI's GNU userland); use a portable form or add '# portable: <reason>':"
  while IFS= read -r hit; do echo "  ${hit#"$root"/}"; done <<<"$hits"
  fail=1
else
  echo "ok   repo: no unannotated BSD-only shell forms"
fi

exit "$fail"
