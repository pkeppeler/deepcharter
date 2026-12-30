#!/usr/bin/env python3
"""Usage: tools/py tools/snapshot_figures.py check|write   (#2622)

Holds the figures in docs/design/*.md to balance/snapshot.txt and balance/limits.txt. A figure is wrapped in a comment
that a reader of the rendered page does not see. A compared figure is named by the words beside it in its line, never
by its place, so a line that gains a figure moves none:

    <!--fig answer pace layer 2: ready after {} min-->60<!--/fig-->   the line, `: ` and words of it: `{}` is the figure
                                                                      and `*` any other figure
    <!--fig payoff_least-->5%<!--/fig-->        a line with one figure needs no words; a fraction may be a percentage
    <!--fig at #2428-->$239<!--/fig-->          measured or agreed then (an issue, a PR or a date): not compared
    <!--fig of balance/cave-ore.txt-->25<!--/fig-->    a value that file sets: not compared

`check` fails a figure that differs from its line, and words that a line holds not at all or twice. `write`
(tools/balance.sh runs it) puts the line's figure in. A rule of the model after `WARNING` cannot be quoted: the warning
may clear. No marker holds a `|`, which splits a table row even in a comment. In docs/design/balance.md, the page of
today's figures, `check` also fails a number with no wrapper; the numbers of layers, tiers, parts, issues and ADRs and
dates need none.

Not seen: a figure written in words ("half", "one time in twenty"), whether the words around a figure are still true,
whether an `at` or `of` figure is right, a number of a layer, tier or part before a unit that NO_UNIT does not list, and
an unwrapped quote of the snapshot outside balance.md.
"""
import re
import sys
from decimal import Decimal
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SNAPSHOT = "balance/snapshot.txt"
LIMITS = "balance/limits.txt"
CURRENT = "docs/design/balance.md"
FIX = "tools/py tools/snapshot_figures.py write"

FIGURE = re.compile(r"<!--fig (.*?)-->([^<]*)<!--/fig-->")
ONE = r"[+-]?\$?\d+(?:,\d{3})*(?:\.\d+)?%?"
NUMBER = re.compile(rf"(?<![\w.]){ONE}")
# A figure among the words of a marker: never a piece of a longer one.
WHOLE = rf"(?<![\w.$+-])(?<!\d,){ONE}(?![\d%]|[.,]\d)"
AT = re.compile(r"at (?:#\d+|\d{4}-\d\d-\d\d)")
# A number that a unit follows is a figure, whatever stands before it.
NO_UNIT = (r"(?![,.]?\d|\s*(?:%|(?:hours?|h|minutes?|min|seconds?|s|days?|ticks?|dives?|times|m|blocks?|slabs?|"
           r"bricks?|ores?|litres?|L|points?|starts|dollars?)\b))")
NUMBERED = rf"\d{NO_UNIT}"
# What holds a digit and is no figure.
NAMES = (
    re.compile(r"\]\([^)]*\)"),
    re.compile(r"`[^`]*`"),
    re.compile(r"\d{4}-\d\d-\d\d"),
    re.compile(r"(?:#|\bADR )\d+"),
    re.compile(r"^\s*\d+\. "),
    re.compile(rf"\b(?:[Ll]ayer|[Tt]ier|drill|liner|coolant|heat|pressure|air|hull|radiator) {NUMBERED}"),
    re.compile(rf"\b(?:[Ll]ayers|[Tt]iers) {NUMBERED}(?:(?: and | to |, ){NUMBERED})*"),
)


def facts(root: Path) -> dict[str, tuple[str, int, str]]:
    """Each line a marker can name, by its name: the file, the line number and what the line says after its name."""
    found: dict[str, tuple[str, int, str]] = {}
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
            found[name] = (path, number, value)
    return found


def shown(token: str, value: str) -> str:
    """The snapshot's figure as the doc writes it: as it is, or as a percentage where the doc has one for a fraction."""
    if value.endswith("%") and not token.endswith("%") and not token.startswith("$"):
        return f"{(Decimal(token) * 100).normalize():f}%"
    return token


def figures(words: str, text: str) -> list[tuple[str, int]]:
    """Every figure of `text` that stands at the `{}` of `words`, and where."""
    pieces = {"{}": f"({WHOLE})", "*": f"(?:{WHOLE})"}
    pattern = "".join(pieces.get(piece, re.escape(piece)) for piece in re.split(r"(\{\}|\*)", words))
    start = r"(?<![A-Za-z])" if words[:1].isalpha() else ""
    pattern += r"(?![A-Za-z])" if words[-1:].isalpha() else ""
    return [(match[1], match.start(1)) for match in re.finditer(f"{start}(?={pattern})", text)]


def lookup(source: str, value: str, lines: dict[str, tuple[str, int, str]], root: Path) -> tuple[str, str] | str | None:
    """(the figure it has to be, where it is from); None for one that is not compared; or why the marker is wrong."""
    if "|" in source:
        return f"`{source}` holds a `|`, which splits a table row even inside a comment: write `<line>: words {{}}`"
    if source.startswith(("at ", "of ")):
        if not NUMBER.fullmatch(value):
            return f"`{source}` wraps `{value}`, and a marker takes one number"
        if source.startswith("at "):
            return None if AT.fullmatch(source) else f"`{source}` is not `at #<issue or PR>` or `at <yyyy-mm-dd>`"
        return None if (root / source[3:]).is_file() else f"`{source}` names no file of the repo"
    name, colon, words = source.partition(": ")
    if name not in lines:
        return f"`{source}` names no line of {SNAPSHOT} or {LIMITS} (the words before the colon)"
    path, number, text = lines[name]
    if colon and words.count("{}") != 1:
        return f"`{source}`: the words after the line need one `{{}}`, where the figure is"
    found = figures(words, text) if colon else [(match[0], match.start()) for match in NUMBER.finditer(text)]
    if len(found) != 1:
        how = (f"those words are there {len(found)} times" if colon else
               f"the line holds {len(found)} figures: name one by the words beside it, as `{name}: words {{}}`")
        return f"`{source}`: {how}. {path}:{number} is `{name}: {text}`"
    token, place = found[0]
    if "WARNING" in text[:place]:
        return (f"`{source}` quotes a warning of {path}:{number}, which may clear: that is a rule of the model, so name "
                "its file with `of`")
    return shown(token, value), f"{path}:{number} `{name}`"


def problems(name: str, text: str, lines: dict[str, tuple[str, int, str]], root: Path) -> list[str]:
    found = []
    fenced = False
    for number, line in enumerate(text.splitlines(), 1):
        at = f"{name}:{number}"
        fence = line.lstrip().startswith("```")
        fenced ^= fence
        if FIGURE.search(line) and (fenced or fence or any("<!--fig" in span for span in re.findall(r"`[^`]*`", line))):
            found.append(f"{at}: a figure marker inside code shows as raw text: take it out of the code")
            continue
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
                found.append(f"{at}: {', '.join(bare)} with no marker. Wrap each as `<!--fig <line of {SNAPSHOT}>: "
                             "words {}-->value<!--/fig-->`, or `<!--fig at #<PR>-->` for one measured elsewhere")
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
