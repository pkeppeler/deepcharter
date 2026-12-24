#!/usr/bin/env python3
"""Reworded-lang gate (#2374): a GameTest does not repeat words a branch took out of src/lang.

A PR push runs the GameTests its change can reach, and a lang key reaches a test by its name, not by its words, so a test that asserts a
sentence word for word goes red only in the merge batch. For each value the branch changed or removed since the merge base of --base and
--head, the old words are split at the placeholders, and each part of at least MIN_LETTERS letters that no value has any more is looked for
in the string literals of src/gametest. A sentence wrapped over literals is read as one when they are joined by `+` (a parenthesis or a char
literal between included) or `.concat(`, and `%%` in a test's format string counts as `%`. With no --head the working tree is read. CI and the
pre-push hook pass --head, so they read commits only.

Not seen: a sentence a test builds any other way (String.join or format, a StringBuilder, a ternary inside it), holds through a constant or a
variable, or makes of pieces shorter than MIN_LETTERS; and an old value that is still inside the new one (a sentence added after it), which
an equality check would still fail. tools/ci_affected.py runs the tests that repeat any part of a changed value, so the push shows that last
case.

Usage: tools/py tools/lang_repeat_gate.py [--base origin/main] [--head <commit>]
"""

from __future__ import annotations

import argparse
import dataclasses
import json
import re
import subprocess
import sys
from collections.abc import Iterable
from dataclasses import dataclass
from pathlib import Path

LANG = "src/lang/en_us"
TESTS = "src/gametest/java"
MIN_LETTERS = 15
_PLACEHOLDER = re.compile(r"(%%|%(?:\d+\$)?[a-zA-Z])")
# Comments are matched so that a quote in one opens no literal, char literals so that '"' opens none.
_TOKEN = re.compile(
    r"(?P<skip>/\*.*?\*/|//[^\n]*|\s+)"
    r"|(?P<block>\"\"\"(?:\\.|.)*?\"\"\")"
    r"|(?P<string>\"(?:\\.|[^\"\\\n])*\")"
    r"|(?P<char>'(?:\\.|[^'\\\n])*')"
    r"|(?P<plus>\+(?![+=]))"
    r"|(?P<concat>\.concat\b)"
    r"|(?P<other>[()]|\.|[^\s\"'/+().]+|.)",
    re.S,
)
# For the cheap look at a whole file before it is lexed: where one literal ends and the next is joined on.
_GAP = r"(?:\s|//[^\n]*\n|/\*.*?\*/)*"
_CHARS = r"(?:'((?:\\.|[^'\\\n]))')"  # the char a join puts in, which stays in the joined text
_JOIN = re.compile(
    '"' + _GAP + r"(?:\)" + _GAP + r")*(?:\+|\.concat" + _GAP + r"\()" + _GAP + r"(?:\(" + _GAP + r")*(?:" + _CHARS + _GAP + r"\+" + _GAP + ')?"',
    re.S,
)
_ESCAPE = re.compile(r"\\(u[0-9a-fA-F]{4}|[0-7]{1,3}|\r?\n|.)", re.S)
_ESCAPES = {"n": "\n", "t": "\t", "s": " ", "b": "\b", "f": "\f", "r": "\r", "\n": "", "\r\n": ""}


@dataclass(frozen=True)
class Piece:
    line: int
    raw: str | None  # as written between the quotes, which is what ci_reach hashes; None for a char literal
    text: str  # what the literal holds when run


@dataclass(frozen=True)
class Repeat:
    path: str
    line: int
    key: str
    words: str
    raws: frozenset[str]
    removed: bool = False  # the key is gone, so reading it would show the raw key

    def message(self) -> str:
        said = f"{self.path}:{self.line}: repeats \"{self.words}\", which "
        if self.removed:
            return said + f"{self.key} said before it was removed: drop or rewrite the assertion"
        return said + f"{self.key} no longer says: read the line with Component.translatable(\"{self.key}\") or write its new words"


def _unescape(body: str) -> str:
    def replace(m: re.Match[str]) -> str:
        code = m[1]
        if code[0] == "u" and len(code) == 5:
            return chr(int(code[1:], 16))
        if code[0] in "01234567":
            return chr(int(code, 8))
        return _ESCAPES.get(code, code)

    return _ESCAPE.sub(replace, body)


def _text_block(body: str) -> str:
    """A text block's content without its indentation, close enough to javac's for a search."""
    lines = body.split("\n")[1:]
    indents = [len(x) - len(x.lstrip()) for i, x in enumerate(lines) if x.strip() or i == len(lines) - 1]
    cut = min(indents, default=0)
    return _unescape("\n".join(x[cut:].rstrip() for x in lines))


def literals(java: str) -> list[list[Piece]]:
    """Each string literal of a Java file, those joined by `+` or `.concat(` with nothing else between as one run, with the char literals
    and the parentheses of the join."""
    runs: list[list[Piece]] = []
    after_piece = False  # the last token ended a part of the run: a literal, or a parenthesis opened inside the join
    joining = concat = False
    calls: list[bool] = []  # the open parentheses: True for a call's, whose value is not the literal inside it
    before = ""
    line = 1
    for m in _TOKEN.finditer(java):
        kind, token = m.lastgroup, m[0]
        if kind == "skip":
            line += token.count("\n")
            continue
        if kind in ("string", "block") or kind == "char" and joining:
            quotes = 3 if kind == "block" else 1
            raw = token[quotes:-quotes]
            piece = Piece(line, None if kind == "char" else raw, _text_block(raw) if kind == "block" else _unescape(raw))
            if joining:
                runs[-1].append(piece)
            else:
                runs.append([piece])
            after_piece, joining, concat = True, False, False
            before = token
        elif kind == "plus" and after_piece:
            after_piece, joining, concat = False, True, False
            before = token
        elif kind == "concat" and after_piece:
            after_piece, joining, concat = False, False, True
            before = token
        elif token == "(":
            call = not concat and (before[-1:].isalnum() or before[-1:] in ("_", ")", "]"))
            calls.append(call)
            # The parenthesis of `.concat(` or a group inside the join keeps the run open.
            joining, concat = joining or concat, False
            after_piece = False
        elif token == ")":
            call = calls.pop() if calls else True
            after_piece = after_piece and not call
            joining = concat = False
        else:
            after_piece = joining = concat = False
        before = token
        line += token.count("\n")
    return runs


def parts(value: str) -> list[str]:
    """The stretches of a lang value between its placeholders that are long enough to tell it by, `%%` read as the `%` it shows."""
    stretches = [""]
    for i, piece in enumerate(_PLACEHOLDER.split(value)):
        if i % 2 and piece != "%%":
            stretches.append("")
        else:
            stretches[-1] += "%" if i % 2 else piece
    return [s for s in stretches if sum(c.isalpha() for c in s) >= MIN_LETTERS]


def reworded(old: dict[str, str], new: dict[str, str]) -> dict[str, list[str]]:
    """Each key whose value changed or went, to the long parts of its old value."""
    return {k: found for k, v in sorted(old.items()) if new.get(k) != v and (found := parts(v))}


def gone(changed: dict[str, list[str]], new: dict[str, str]) -> dict[str, list[str]]:
    """Of `reworded`, the parts that no value has any more."""
    values = "\0".join("\0".join(parts(v)) + "\0" + v for v in new.values())
    return {k: left for k, found in changed.items() if (left := [p for p in found if p not in values])}


def _needles(stretch: str) -> list[str]:
    """The stretch as a test shows it, and as its format string writes it."""
    return [stretch, stretch.replace("%", "%%")] if "%" in stretch else [stretch]


def repeats(sources: Iterable[tuple[str, str]], words: dict[str, list[str]]) -> list[Repeat]:
    """Each place where a literal of (path, Java text) holds one of the words of a key."""
    found = []
    if not words:
        return found
    wanted = [n for stretches in words.values() for s in stretches for n in _needles(s)]
    for path, java in sources:
        if not may_hold(java, wanted):
            continue
        for run in literals(java):
            text = "".join(p.text for p in run)
            for key, stretches in words.items():
                for stretch in stretches:
                    for needle in _needles(stretch):
                        if (at := text.find(needle)) >= 0:
                            break
                    else:
                        continue
                    covering = []
                    end = 0
                    for p in run:
                        start, end = end, end + len(p.text)
                        if start < at + len(needle) and end > at:
                            covering.append(p)
                    found.append(Repeat(path, covering[0].line, key, stretch, frozenset(p.raw for p in covering if p.raw is not None)))
                    break
    return found


def may_hold(java: str, stretches: list[str]) -> bool:
    """False when no literal of the file can hold any of these, without lexing it: the joins taken out and the escapes read."""
    if '"""' in java:
        return True
    joined = _JOIN.sub(lambda m: m[1] or "", java)
    if "\\" in joined:
        joined = _unescape(joined)
    return any(s in joined for s in stretches)


def git(root: Path, *args: str) -> str:
    done = subprocess.run(["git", "-C", str(root), "-c", "core.quotepath=false", *args], capture_output=True, text=True, check=False)
    if done.returncode != 0:
        raise SystemExit(f"lang_repeat_gate: git {' '.join(args)} failed: {done.stderr.strip()}")
    return done.stdout


def read(root: Path, commit: str | None, directory: str, suffix: str) -> list[tuple[str, str]]:
    """(path, text) of the files under `directory` at `commit`, or in the working tree when it is None."""
    if commit is None:
        return [(str(f.relative_to(root)), f.read_text(encoding="utf-8")) for f in sorted((root / directory).rglob(f"*{suffix}"))]
    entries = [e.split("\t", 1) for e in git(root, "ls-tree", "-r", "-z", commit, "--", directory).split("\0") if e]
    wanted = [(path, info.split()[2]) for info, path in entries if path.endswith(suffix)]
    batch = subprocess.run(
        ["git", "-C", str(root), "cat-file", "--batch"], input="".join(f"{sha}\n" for _, sha in wanted).encode(),
        capture_output=True, check=False,
    )
    if batch.returncode != 0:
        raise SystemExit(f"lang_repeat_gate: git cat-file failed: {batch.stderr.decode(errors='replace').strip()}")
    out, data, at = [], batch.stdout, 0
    for path, sha in wanted:
        end = data.index(b"\n", at)
        fields = data[at:end].split()
        if len(fields) != 3:
            raise SystemExit(f"lang_repeat_gate: cannot read {path} ({sha}) at {commit}")
        size = int(fields[2])
        out.append((path, data[end + 1 : end + 1 + size].decode("utf-8")))
        at = end + size + 2
    return out


def lang(files: Iterable[tuple[str, str]]) -> dict[str, str]:
    """The lang values of every fragment, one map: a key that moved between fragments did not change."""
    values: dict[str, str] = {}
    for path, text in files:
        try:
            values.update(json.loads(text))
        except (json.JSONDecodeError, TypeError, ValueError) as error:
            raise SystemExit(f"lang_repeat_gate: {path} is not a JSON object: {error}") from error
    return values


def violations(root: Path, base: str, head: str | None) -> list[Repeat]:
    found = subprocess.run(["git", "-C", str(root), "merge-base", base, head or "HEAD"], capture_output=True, text=True, check=False)
    merge_base = found.stdout.strip()
    if not merge_base:
        reason = found.stderr.strip() or "a shallow clone or unrelated histories"
        raise SystemExit(
            f"lang_repeat_gate: no merge base of {base} and {head or 'HEAD'} ({reason}): "
            "run `git fetch origin main`, with `--unshallow` in a shallow clone"
        )
    new = lang(read(root, head, LANG, ".json"))
    words = gone(reworded(lang(read(root, merge_base, LANG, ".json")), new), new)
    hits = repeats(read(root, head, TESTS, ".java"), words) if words else []
    return [dataclasses.replace(r, removed=r.key not in new) for r in hits]


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--base", default="origin/main")
    parser.add_argument("--head", help="a commit to read; omitted, the working tree")
    args = parser.parse_args(argv)
    root = Path(git(Path.cwd(), "rev-parse", "--show-toplevel").strip())
    found = violations(root, args.base, args.head)
    for repeat in found:
        print(repeat.message(), file=sys.stderr)
    if found:
        print(f"lang_repeat_gate: {len(found)} test line(s) repeat words src/lang no longer has.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
