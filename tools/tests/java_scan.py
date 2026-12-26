"""The Java and lang scanning the translatable-call gates share (`test_money_args.py`, `test_translatable_args.py`) and other source gates.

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
    """How many arguments a lang value needs: its highest slot, where the k-th `%s` is slot k and `%<n>$s` is slot n.

    The two numberings share slots, as in the game: `%s %1$s` needs one argument, `%3$s` alone needs three.
    """
    sequential = 0
    highest = 0
    for match in PLACEHOLDER.finditer(value):
        if match.group(0) == "%%":
            continue
        if match.group(2):
            highest = max(highest, int(match.group(2)))
        else:
            sequential += 1
    return max(sequential, highest)


def skip_quoted(text: str, start: int) -> int:
    """The index just past the string, text block or char literal that opens at `start`."""
    if text.startswith('"""', start):
        index = start + 3
        while index < len(text) and not text.startswith('"""', index):
            index += 2 if text[index] == "\\" else 1
        return min(index + 3, len(text))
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


def expression_end(text: str, start: int) -> int:
    """The index of the first `,`, `;` or closing bracket at or after `start` outside the expression's own brackets,
    literals and type arguments, or the length of `text`.
    """
    depth = 0
    index = start
    while index < len(text):
        char = text[index]
        if char in "\"'":
            index = skip_quoted(text, index)
            continue
        if char == "<":
            index = max(index + 1, skip_type_arguments(text, index))
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            if depth == 0:
                return index
            depth -= 1
        elif char in ",;" and depth == 0:
            return index
        index += 1
    return len(text)


def arguments(inner: str) -> list[str]:
    """`inner` split at its top-level commas (none in brackets, literals or type arguments), each part stripped."""
    parts = []
    start = 0
    while True:
        end = expression_end(inner, start)
        parts.append(inner[start:end].strip())
        if end >= len(inner):
            return parts
        start = end + 1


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
