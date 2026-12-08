"""The Java and lang scanning the translatable-call gates share (`test_money_args.py`, `test_translatable_args.py`).

A text scan, not a parser: it knows strings, chars, comments, brackets and type arguments, which is enough to cut a
call into its top-level arguments. Pure Python, so the CI `tool-tests` job (no JDK) runs it.
"""
import json
import re
from pathlib import Path

CALL = re.compile(r"\btranslatable\s*\(")
# What Minecraft's `TranslatableContents` reads as a slot: `%%`, or `%` with an optional `<n>$` and a conversion letter.
# Any letter counts, as the game takes one (it renders an unsupported one raw); the lang files use only `s` today. The
# optional `$` before it is a money figure (`test_money_args.py`).
PLACEHOLDER = re.compile(r"%%|(\$?)%(?:(\d+)\$)?[A-Za-z]")
TYPE_ARGUMENTS = re.compile(r"[\w\s,.?&\[\]]*")


def lang_values(root: Path) -> dict[str, str]:
    """Every lang key in `src/lang/en_us` with its value."""
    values = {}
    for path in sorted((root / "src/lang/en_us").glob("*.json")):
        values.update(json.loads(path.read_text(encoding="utf-8")))
    return values


def placeholder_count(value: str) -> int:
    """How many argument slots a lang value has: each `%s` in order, an explicit `%<n>$s` once per distinct n."""
    sequential = 0
    explicit: set[int] = set()
    for match in PLACEHOLDER.finditer(value):
        if match.group(0) == "%%":
            continue
        if match.group(2):
            explicit.add(int(match.group(2)))
        else:
            sequential += 1
    return sequential + len(explicit)


def skip_quoted(text: str, start: int) -> int:
    """The index just past the string or char literal that opens at `start`."""
    quote = text[start]
    index = start + 1
    while index < len(text) and text[index] != quote:
        index += 2 if text[index] == "\\" else 1
    return index + 1


def skip_type_arguments(text: str, start: int) -> int:
    """The index just past the `<...>` type arguments that open at `start`, or `start` when it is not one.

    A `<` is a type argument only straight after a name or a dot (`Map<K, V>`, `List.<T>of`) and only when what it
    encloses is type text; palantir spaces a comparison (`a < b`), so a comparison is never taken for one.
    """
    if start == 0 or not (text[start - 1].isalnum() or text[start - 1] in "_."):
        return start
    depth = 0
    index = start
    while index < len(text):
        char = text[index]
        if char == "<":
            depth += 1
        elif char == ">":
            depth -= 1
            if depth == 0:
                return index + 1
        elif not TYPE_ARGUMENTS.fullmatch(char):
            return start
        index += 1
    return start


def balanced(text: str, open_paren: int) -> int:
    """The index just past the parenthesis that closes the one at `open_paren`, skipping strings and chars."""
    depth = 0
    index = open_paren
    while index < len(text):
        char = text[index]
        if char in "\"'":
            index = skip_quoted(text, index)
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
            if depth == 0:
                return index + 1
        index += 1
    return len(text)


def arguments(inner: str) -> list[str]:
    """`inner` split at its top-level commas, each part stripped; commas in brackets, literals and type arguments stay."""
    parts = []
    depth = 0
    start = 0
    index = 0
    while index < len(inner):
        char = inner[index]
        if char in "\"'":
            index = skip_quoted(inner, index)
            continue
        if char == "<":
            index = max(index + 1, skip_type_arguments(inner, index))
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
        elif char == "," and depth == 0:
            parts.append(inner[start:index].strip())
            start = index + 1
        index += 1
    parts.append(inner[start:].strip())
    return parts


def strip_comments(text: str) -> str:
    """`text` with `//` and block comments blanked to spaces, keeping offsets and newlines."""
    out = list(text)
    index = 0
    while index < len(text):
        char = text[index]
        if char in "\"'":
            index = skip_quoted(text, index)
        elif text.startswith("//", index):
            end = text.find("\n", index)
            end = len(text) if end < 0 else end
            out[index:end] = " " * (end - index)
            index = end
        elif text.startswith("/*", index):
            end = text.find("*/", index + 2)
            end = len(text) if end < 0 else end + 2
            out[index:end] = [c if c == "\n" else " " for c in text[index:end]]
            index = end
        else:
            index += 1
    return "".join(out)
