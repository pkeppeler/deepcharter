#!/usr/bin/env python3
"""Usage: tools/py tools/snapshot_figures.py check|write   (#2622)

Holds the figures in docs/design/*.md to balance/snapshot.txt and balance/limits.txt. A figure is wrapped in a comment
that a reader of the rendered page does not see:

    <!--fig answer pace layer 2 #1-->60<!--/fig-->     figure 1 after the colon of that snapshot line
    <!--fig payoff_least #1-->5%<!--/fig-->            a limits line; a fraction may be shown as a percentage
    <!--fig at #2428-->$239<!--/fig-->                 measured or agreed then (an issue, a PR or a date): not compared
    <!--fig of balance/cave-ore.txt-->25<!--/fig-->    a value that file sets: not compared

`check` fails a figure that differs from its line. `write` (tools/balance.sh runs it) puts the line's figure in. In
docs/design/balance.md, the page of today's figures, `check` also fails a number with no wrapper; the numbers of layers,
tiers, parts, issues and ADRs and dates need none. In docs/design/mechanics.md, a log, a section with a table of money
names its issue in its heading, which dates the table.

Not seen: a figure written in words ("half", "one time in twenty"), whether the words around a figure are still true,
whether an `at` or `of` figure is right, and an unwrapped quote of the snapshot outside balance.md.
"""
import re
import sys
from decimal import Decimal
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SNAPSHOT = "balance/snapshot.txt"
LIMITS = "balance/limits.txt"
CURRENT = "docs/design/balance.md"
LOG = "docs/design/mechanics.md"
FIX = "tools/py tools/snapshot_figures.py write"

FIGURE = re.compile(r"<!--fig (.*?)-->([^<]*)<!--/fig-->")
NUMBER = re.compile(r"(?<![\w.])[+-]?\$?\d+(?:,\d{3})*(?:\.\d+)?%?")
OF_A_LINE = re.compile(r"(.+) #([1-9]\d*)")
AT = re.compile(r"at (?:#\d+|\d{4}-\d\d-\d\d)")
# What holds a digit and is no figure.
NAMES = (
    re.compile(r"\]\([^)]*\)"),
    re.compile(r"`[^`]*`"),
    re.compile(r"\d{4}-\d\d-\d\d"),
    re.compile(r"(?:#|\bADR )\d+"),
    re.compile(r"^\s*\d+\. "),
    re.compile(r"\b(?:[Ll]ayers?|[Tt]iers?|drill|liner|coolant|heat|pressure|air|hull|radiator) \d(?![\d,.%]\d|%)"
               r"(?:(?: and | to |, )\d(?![\d%]|[,.]\d))*"),
)


def facts(root: Path) -> dict[str, tuple[str, int, list[str]]]:
    """Each line a marker can name, by its name: the file, the line number and the line's figures in order."""
    found: dict[str, tuple[str, int, list[str]]] = {}
    for path in (SNAPSHOT, LIMITS):
        for number, line in enumerate((root / path).read_text(encoding="utf-8").splitlines(), 1):
            if line.startswith("#") or not line.strip():
                continue
            if path == SNAPSHOT:
                name, colon, value = line.partition(": ")
            else:
                name, colon, value = line.rpartition(" ")
                if not NUMBER.fullmatch(value) or name.startswith("miss "):
                    continue
            if not colon:
                continue
            if name in found:
                raise SystemExit(f"{path}:{number}: a second line named `{name}`, so no marker can say which it means")
            found[name] = (path, number, NUMBER.findall(value))
    return found


def shown(token: str, value: str) -> str:
    """The snapshot's figure as the doc writes it: as it is, or as a percentage where the doc has one for a fraction."""
    if value.endswith("%") and not token.endswith("%") and not token.startswith("$"):
        return f"{(Decimal(token) * 100).normalize():f}%"
    return token


def lookup(source: str, value: str, lines: dict[str, tuple[str, int, list[str]]], root: Path) -> tuple[str, str] | str | None:
    """(the figure it has to be, where it is from); None for one that is not compared; or why the marker is wrong."""
    if source.startswith("at "):
        return None if AT.fullmatch(source) else f"`{source}` is not `at #<issue or PR>` or `at <yyyy-mm-dd>`"
    if source.startswith("of "):
        return None if (root / source[3:]).is_file() else f"`{source}` names no file of the repo"
    named = OF_A_LINE.fullmatch(source)
    if not named or named[1] not in lines:
        return f"`{source}` names no line of {SNAPSHOT} or {LIMITS} (the words before the colon, then ` #<which figure>`)"
    path, number, tokens = lines[named[1]]
    if int(named[2]) > len(tokens):
        return f"`{source}`: {path}:{number} has only {len(tokens)} figures"
    return shown(tokens[int(named[2]) - 1], value), f"{path}:{number} `{named[1]}` #{named[2]}"


def problems(name: str, text: str, lines: dict[str, tuple[str, int, list[str]]], root: Path) -> list[str]:
    found = []
    heading, money = "", set()
    for number, line in enumerate(text.splitlines(), 1):
        at = f"{name}:{number}"
        for source, value in FIGURE.findall(line):
            result = lookup(source, value, lines, root)
            if isinstance(result, str):
                found.append(f"{at}: {result}")
            elif result and result[0] != value:
                found.append(f"{at}: the doc says {value}, {result[1]} says {result[0]}. Run `{FIX}`, then read the "
                             "sentence around it: its words may be out of date too")
        rest = FIGURE.sub(" ", line)
        if "<!--fig" in rest or "<!--/fig" in rest:
            found.append(f"{at}: a figure marker that is not `<!--fig SOURCE-->value<!--/fig-->` on one line")
        if re.match(r"\s*(?:[-*+] |\d+\. )?<!--", line) and FIGURE.search(line):
            found.append(f"{at}: a line starts with a figure marker, so markdown shows the whole line as raw text: put "
                         "a word before it")
        if name == CURRENT:
            for pattern in NAMES:
                rest = pattern.sub(" ", rest)
            bare = NUMBER.findall(rest)
            if bare:
                found.append(f"{at}: {', '.join(bare)} with no marker. Wrap each as `<!--fig <line of {SNAPSHOT}> "
                             "#<which figure>-->value<!--/fig-->`, or `<!--fig at #<PR>-->` for one measured elsewhere")
        if line.startswith("## "):
            heading = line
        if name == LOG and line.startswith("|") and re.search(r"\$\d", line) and not re.search(r"#\d", heading):
            money.add(heading)
    found += [f"{name}: the section `{title}` has a table of money and no issue in its heading, so nothing dates it. "
              "Name the issue, as in `(#123)`" for title in sorted(money)]
    return found


def documents(root: Path) -> list[Path]:
    return sorted((root / "docs" / "design").glob("*.md"))


def check(root: Path) -> list[str]:
    lines = facts(root)
    return [problem for path in documents(root)
            for problem in problems(path.relative_to(root).as_posix(), path.read_text(encoding="utf-8"), lines, root)]


def write(root: Path) -> list[str]:
    """Rewrites every figure that has a line, and answers the files it changed."""
    lines = facts(root)

    def put(marker: re.Match[str]) -> str:
        result = lookup(marker[1], marker[2], lines, root)
        return f"<!--fig {marker[1]}-->{result[0]}<!--/fig-->" if isinstance(result, tuple) else marker[0]

    changed = []
    for path in documents(root):
        before = path.read_bytes().decode("utf-8")
        after = FIGURE.sub(put, before)
        if after != before:
            path.write_bytes(after.encode("utf-8"))
            changed.append(path.relative_to(root).as_posix())
    return changed


def main(argv: list[str]) -> int:
    if argv not in (["check"], ["write"]):
        print("usage: tools/py tools/snapshot_figures.py check|write", file=sys.stderr)
        return 2
    if argv == ["write"]:
        for name in write(ROOT):
            print(f"snapshot figures rewritten in {name}: read the sentences around them")
    found = check(ROOT)
    for problem in found:
        print(problem, file=sys.stderr)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
