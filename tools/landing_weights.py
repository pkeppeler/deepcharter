#!/usr/bin/env python3
"""What tools/merge-batch.sh reads from a green batch's own logs about the test weights (#2780).

add    writes a line for each test class of the tree that has none in gradle/client-test-weights.txt or
       gradle/server-test-weights.txt, so no class counts as a default for longer than one landing. The seconds are those
       client_weights.py and server_weights.py read from a log, times one factor for the suite: what the file says of the classes it
       shares with the run, over what the run took for them. One run is rough, so the line ends in `# measured in batches #<n>`: the
       shards are cut by it at once, and the JUDGES still count the class as the default. Each later landing
       measures a marked class again, takes the mean and adds its batch. With RUNS batches the mark goes, if the tests that bound
       something by these files (JUDGES) pass on the tree as it would land. Else it stays, and every landing says why. No other line
       and no header changes. No class without a line and no mark, no fetch.
guess  writes a first line for a slow new class, so that its first full run does not count it as the default. The first landing puts what
       it measured in its place.
drift  names each class whose line is far below what the batch measured (FAR_BELOW). It reads every log, so the merge tool runs it
       after the landing.

A suite is measured from the logs of all its shards or not at all: a class left out is measured by the next landing. Every failure is
one line of output and exit 0, never a stop. All fetches together end within DEADLINE seconds, the JUDGES within JUDGE_LIMIT.

Usage: tools/py tools/landing_weights.py add|drift --batch N --sha SHA --logs DIR
       tools/py tools/landing_weights.py guess CLASS SECONDS
  Run it from the tree the batch tested (it reads its own checkout). SHA is the batch's head; DIR keeps the logs from one call to the next.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import time
from collections import Counter
from collections.abc import Callable
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import ci_shards  # noqa: E402
import client_weights  # noqa: E402
import server_weights  # noqa: E402

API = "repos/pkeppeler/deepcharter"
DEADLINE = 60
CALL_TIMEOUT = 20
FETCHES = 8
PAGE = 100
# The batches after which a line counts in full: as many runs as the tools ask for.
RUNS = 3
# The tool tests that bound something computed from the repo's own weights files. They leave marked lines out, so only a mark that
# goes can fail them. tools/tests/test_weights_readers.py fails when another test reads the files.
JUDGES = ("test_ci_budget.py", "test_ci_affected.py")
JUDGE_LIMIT = 180
SUITES = (ci_shards.CLIENT, ci_shards.SERVER)
# (times the line, seconds over it) from which a line is far below one run. Both must hold. Neither was reached in any of the eight
# green batches of 2026-12-28 and 29, against the weights before #2780 or after it: at 1.5 times, a client class was under 25 s
# over, a server class 56. A server class takes its share of whatever its shard waits for, so one run says less of it.
FAR_BELOW = {"client": (1.5, 25), "server": (1.5, 60)}


def simple(name: str) -> str:
    return name.rsplit(".", 1)[-1]


def line_names(classes: list[str]) -> dict[str, str]:
    """The name each class has in the file: its simple one, or the full one where two classes share the simple one."""
    count = Counter(map(simple, classes))
    return {c: simple(c) if count[simple(c)] == 1 else c for c in classes}


def lines_of(names: dict[str, str], weights: dict[str, int]) -> dict[str, int]:
    """The seconds the file has for each class that has a line. A simple name that two classes share is neither's."""
    return {c: weights[key] for c, name in names.items() for key in [c if c in weights else name] if key in weights}


def scale(measured: dict[str, float], lines: dict[str, int]) -> float:
    """What the run's seconds are multiplied by to compare with the file's lines."""
    shared = {c: lines[c] for c in measured if c in lines}
    ran = sum(measured[c] for c in shared)
    if ran <= 0:
        raise ValueError("the run shares no class with the file, so its seconds cannot be scaled")
    return sum(shared.values()) / ran


# A line's seconds and the batches of its mark: an empty list for a first guess, None for no mark.
Line = tuple[int, list[int] | None]


def with_lines(text: str, lines: dict[str, Line]) -> str:
    """The file's text with these lines, each in place of the class's own line, or before the first line of a later name. Every other
    byte stays."""
    kept = text.splitlines(keepends=True)
    if kept and not kept[-1].endswith("\n"):
        kept[-1] += "\n"
    for name, (seconds, batches) in lines.items():
        mark = "" if batches is None else f" # measured in batches {' '.join(f'#{n}' for n in batches)}" if batches else f" {ci_shards.FIRST_GUESS}"
        entries = {entry[0]: i for i, line in reversed(list(enumerate(kept))) if (entry := line.split("#")[0].split())}
        own = entries.get(name)
        at = next((i for i in sorted(entries.values()) if kept[i].split()[0] > name), len(kept)) if own is None else own
        kept[at : at + (own is not None)] = [f"{name} {seconds}{mark}\n"]
    return "".join(kept)


def write_whole(path: Path, content: bytes) -> None:
    """Writes the file or leaves it as it was, never half of it."""
    beside = path.with_name(f"{path.name}.new")
    try:
        beside.write_bytes(content)
        os.replace(beside, path)
    finally:
        beside.unlink(missing_ok=True)


class Logs:
    """The job logs of one batch head, fetched once into a directory."""

    def __init__(self, sha: str, directory: Path) -> None:
        self.sha = sha
        self.directory = directory
        self.end = time.monotonic() + DEADLINE
        self.runs: list[dict] | None = None

    def get(self, path: str) -> bytes:
        for last in (False, True):
            left = self.end - time.monotonic()
            if left <= 0:
                raise ValueError(f"the logs were not all read within {DEADLINE} s")
            try:
                return subprocess.run(["gh", "api", path], capture_output=True, check=True, timeout=min(left, CALL_TIMEOUT)).stdout
            except subprocess.TimeoutExpired:
                why = "no answer in time"
            except subprocess.CalledProcessError as e:
                why = " ".join(e.stderr.decode(errors="replace").split()) or f"gh exited {e.returncode}"
            if last:
                raise ValueError(f"{path.removeprefix(API + '/')}: {why}")
        raise AssertionError("unreachable")

    def check_runs(self) -> list[dict]:
        if self.runs is None:
            found: list[dict] = []
            page = 1
            while True:
                answer = json.loads(self.get(f"{API}/commits/{self.sha}/check-runs?filter=all&per_page={PAGE}&page={page}"))
                found += answer["check_runs"]
                if len(found) >= answer["total_count"]:
                    break
                if not answer["check_runs"]:
                    raise ValueError(f"only {len(found)} of {answer['total_count']} check runs were listed")
                page += 1
            self.runs = found
        return self.runs

    def read(self, suite: ci_shards.Suite, count: int) -> dict[str, str]:
        """The log of each of the suite's shards, by the shard's name: of its newest run that passed."""
        passed: dict[str, int] = {}
        for run in self.check_runs():
            if run["conclusion"] == "success":
                passed[run["name"]] = max(run["id"], passed.get(run["name"], 0))
        names = [f"{suite.job} {i}" for i in range(1, count + 1)]
        missing = [name for name in names if name not in passed]
        if missing:
            raise ValueError(f"{len(missing)} of the {count} {suite.job} jobs did not pass or did not run")

        def fetch(name: str) -> str:
            kept = self.directory / f"{passed[name]}.log"
            if not kept.exists():
                write_whole(kept, self.get(f"{API}/actions/jobs/{passed[name]}/logs"))
            return kept.read_text(errors="replace")

        with ThreadPoolExecutor(FETCHES) as pool:
            return dict(zip(names, pool.map(fetch, names)))


class Tree:
    """The checkout the batch tested."""

    def __init__(self, root: Path) -> None:
        self.root = root
        server, client, self.environments = ci_shards.scan(root)
        self.classes = {"client": client, "server": server}
        self.names = {suite: line_names(classes) for suite, classes in self.classes.items()}
        self.budgets = ci_shards.budgets(root)
        self.weights = {suite.name: ci_shards.parse_weights(root / suite.weights_file) for suite in SUITES}
        self.settled = {suite.name: ci_shards.settled_weights(root / suite.weights_file) for suite in SUITES}

    def measured(self, suite: ci_shards.Suite, logs: Logs) -> dict[str, float]:
        """The scaled seconds of each class the batch ran, by its full name."""
        texts = logs.read(suite, ci_shards.shard_count(suite, self.root))
        if suite is ci_shards.SERVER:
            seconds, finished = server_weights.run_seconds(server_weights.read_tree(self.root), texts)
            if len(finished) < len(texts):
                raise ValueError("the log of a shard that passed has no end of its suite")
        else:
            ran: dict[str, float] = {}
            for name, text in texts.items():
                found, unfinished = client_weights.class_seconds(text)
                if unfinished:
                    raise ValueError(f"{name}: {unfinished} has no end in the log of a shard that passed")
                ran.update(found)
            # The log has simple names only: of two classes with one name neither is told apart.
            seconds = {c: ran[name] for c, name in self.names["client"].items() if name in ran}
        factor = scale(seconds, lines_of(self.names[suite.name], self.settled[suite.name]))
        return {name: value * factor for name, value in seconds.items()}

    def fits(self, suite: ci_shards.Suite, weights: dict[str, int], shards: int) -> bool:
        limit = self.budgets[suite.budget_name]
        return max(ci_shards.suite_loads(suite, shards, self.classes[suite.name], self.environments, weights, limit)) <= limit

    def fit(self, suite: ci_shards.Suite, weights: dict[str, int]) -> list[str]:
        """The shards or classes over the budget if these were the suite's weights, as lines for the summary."""
        classes = self.classes[suite.name]
        limit = self.budgets[suite.budget_name]
        count = ci_shards.shard_count(suite, self.root)
        heavy = [f"{simple(c)} ({w} s)" for c in classes if (w := ci_shards.weight_of(c, weights, suite.default)) > limit]
        if heavy:
            return [f"{', '.join(heavy)} is over the {limit:.0f} s a {suite.name} shard holds: split it, no number of shards fits it"]
        if not self.fits(suite, weights, count):
            enough = next(n for n in range(count + 1, count + len(classes) + 1) if self.fits(suite, weights, n))
            return [f"{suite.count_name}={count} no longer fits the {suite.name} weights, {enough} would: raise it in {suite.workflow}"]
        return []


@dataclass
class Said:
    """What one suite has for the summary, and what its file needs for the judges: its text before this landing, each line of this
    landing with its mark, and the classes whose mark may go."""

    lines: list[str]
    text: str = ""
    marked: dict[str, tuple[int, list[int]]] = field(default_factory=dict)
    ready: list[str] = field(default_factory=list)

    def without_marks(self, names: set[str]) -> bytes:
        """The file with this landing's lines, those of `names` without their mark."""
        return with_lines(self.text, {name: (seconds, None if name in names else batches) for name, (seconds, batches) in self.marked.items()}).encode()


def add(tree: Tree, suite: ci_shards.Suite, logs: Logs, batch: int) -> Said:
    path = tree.root / suite.weights_file
    weights, settled, marked = tree.weights[suite.name], tree.settled[suite.name], ci_shards.provisional(path)
    names = tree.names[suite.name]
    listed = lines_of(names, weights)
    # A scenario returns at once in the suite and has a weight of its own.
    new = {c: name for c, name in names.items() if c not in listed and not c.endswith("Scenario")}
    said = []
    if suite is ci_shards.CLIENT and (twins := sorted(c for c, name in new.items() if name != simple(c))):
        counted = ", ".join(f"{c} ({ci_shards.weight_of(c, weights, suite.default)} s)" for c in twins)
        said.append(f"test weights (warning): a log cannot tell {counted} apart: rename one. Until then each counts the seconds beside it")
        new = {c: name for c, name in new.items() if c not in twins}
    # A mark whose class is gone stays as it is.
    again = {c: key for c, name in names.items() for key in (name, c) if key in marked}
    if not new and not again:
        return Said(said)
    measured = tree.measured(suite, logs)
    lines: dict[str, tuple[int, list[int]]] = {}
    for c, name in (new | again).items():
        if c in measured:
            before = marked.get(name, [])
            mean = (weights.get(name, 0) * len(before) + measured[c]) / (len(before) + 1)
            lines[name] = (max(1, round(mean)), [*before, batch])
    weights = weights | {name: seconds for name, (seconds, _) in lines.items()}
    # The cheap first pass of the judges, one line after another, so that one that does not fit keeps no other from its place.
    blocked: list[str] = []
    ready: list[str] = []
    for name, (seconds, batches) in lines.items():
        if len(batches) >= RUNS:
            if problems := tree.fit(suite, settled | {name: seconds}):
                blocked = problems
            else:
                settled = settled | {name: seconds}
                ready.append(name)
    done = Said(said, path.read_text(), lines, ready)
    if lines:
        write_whole(path, done.without_marks(set()))
        first = {name for name, (_, batches) in lines.items() if batches == [batch]}
        for what, which in (("added to", first), ("measured again in", lines.keys() - first)):
            if entries := ", ".join(f"{name} {seconds}" for name, (seconds, _) in lines.items() if name in which):
                said.append(f"test weights: {what} {suite.weights_file}: {entries}")
    unseen = [name for c, name in (new | again).items() if c not in measured]
    if unseen:
        said.append(f"test weights (warning): no seconds in batch #{batch} for {', '.join(unseen)}")
    said += [f"test weights (warning): {problem}" for problem in tree.fit(suite, weights) or blocked]
    return done


def red_test(root: Path, judge: str, end: float) -> str | None:
    """Why this judge does not pass on the tree as it stands: its first red test, or None when all are green."""
    command = [sys.executable, "-I", "-m", "unittest", "discover", "-s", "tools/tests", "-p", judge]
    try:
        ran = subprocess.run(command, cwd=root, capture_output=True, text=True, errors="replace", timeout=max(1, end - time.monotonic()))
    except subprocess.TimeoutExpired:
        return f"{judge} did not end within {JUDGE_LIMIT} s"
    if ran.returncode == 0:
        return None
    red = re.search(r"^(?:FAIL|ERROR): (\S+)", ran.stderr, re.M)
    return f"{judge} would fail{f' ({red[1]})' if red else ''}"


def judge(tree: Tree, done: dict[ci_shards.Suite, Said]) -> list[str]:
    """Takes the mark off each line that is ready and that JUDGES pass without it, on the files as they would land: all at once, and
    where that is red, one line after another. So a file always holds what the judges passed, and one line they refuse holds up no other."""
    ready = [(suite, name) for suite, said in done.items() for name in said.ready]
    if not ready:
        return []
    end = time.monotonic() + JUDGE_LIMIT

    def write(lines: list[tuple[ci_shards.Suite, str]]) -> None:
        for suite in {suite for suite, _ in ready}:
            write_whole(tree.root / suite.weights_file, done[suite].without_marks({name for of, name in lines if of is suite}))

    def red(lines: list[tuple[ci_shards.Suite, str]]) -> str:
        write(lines)
        with ThreadPoolExecutor(len(JUDGES)) as pool:
            return " and ".join(why for why in pool.map(lambda name: red_test(tree.root, name, end), JUDGES) if why)

    why = red(ready)
    if not why:
        return []
    passed: list[tuple[ci_shards.Suite, str]] = []
    said = []
    left = list(ready)
    while left and time.monotonic() < end:
        # Of a single line that is ready the first run has said it.
        why = red([*passed, left[0]]) if len(ready) > 1 else why
        if time.monotonic() >= end:
            break
        line = left.pop(0)
        if why:
            said.append(f"test weights (warning): {line[1]} stays marked after {RUNS} batches or more: without the mark {why}")
        else:
            passed.append(line)
    write(passed)
    if left:
        names = ", ".join(name for _, name in left)
        said.append(f"test weights (warning): {' and '.join(JUDGES)} did not end within {JUDGE_LIMIT} s, so these lines keep their mark unjudged: {names}")
    return said


def guess(tree: Tree, name: str, seconds: int) -> list[str]:
    """Writes a first guess for a class of this checkout that has no line. Raises ValueError when it may not have one."""
    found = [(suite, c) for suite in SUITES for c in tree.classes[suite.name] if name in (c, simple(c))]
    if not found:
        raise ValueError(f"no test class {name} in src/gametest/java")
    if len(found) > 1:
        raise ValueError(f"{name} is {' and '.join(c for _, c in found)}: give the full name")
    suite, c = found[0]
    entry = tree.names[suite.name][c]
    if c.endswith("Scenario"):
        raise ValueError(f"{name} is a scenario, which returns at once in the suite")
    if suite is ci_shards.CLIENT and entry != simple(c):
        raise ValueError(f"another client class is called {simple(c)} too, and a log cannot tell them apart: rename one")
    if c in lines_of(tree.names[suite.name], tree.weights[suite.name]):
        raise ValueError(f"{name} has a line in {suite.weights_file} already")
    limit = int(tree.budgets[suite.budget_name])
    if not 1 <= seconds <= limit:
        raise ValueError(f"{seconds} s is not between 1 and {limit}, the most a {suite.name} shard holds")
    path = tree.root / suite.weights_file
    write_whole(path, with_lines(path.read_text(), {entry: (seconds, [])}).encode())
    said = [f"{suite.weights_file}: {entry} {seconds} {ci_shards.FIRST_GUESS}"]
    return said + [f"warning: {problem}" for problem in tree.fit(suite, tree.weights[suite.name] | {entry: seconds})]


def drift(tree: Tree, suite: ci_shards.Suite, logs: Logs, batch: int) -> Said:
    times, over = FAR_BELOW[suite.name]
    lines = lines_of(tree.names[suite.name], tree.settled[suite.name])
    far = [
        (seconds - lines[name], f"{simple(name)} counts {lines[name]} s and took {seconds:.0f}")
        for name, seconds in tree.measured(suite, logs).items()
        if name in lines and seconds >= times * lines[name] and seconds - lines[name] >= over
    ]
    if not far:
        return Said([])
    return Said([
        f"test weights (warning): {suite.weights_file} is far below batch #{batch}: {', '.join(text for _, text in sorted(far, reverse=True))}."
        f" Measure anew from three green runs: tools/py tools/{suite.name}_weights.py --run '<run id> (<sha>)' <log of each shard>... --run ..."
    ])


ACTIONS: dict[str, Callable[[Tree, ci_shards.Suite, Logs, int], Said]] = {"add": add, "drift": drift}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    actions = parser.add_subparsers(dest="action", required=True)
    for name in ACTIONS:
        action = actions.add_parser(name)
        action.add_argument("--batch", type=int, required=True)
        action.add_argument("--sha", required=True)
        action.add_argument("--logs", type=Path, required=True)
    action = actions.add_parser("guess")
    action.add_argument("test_class", metavar="CLASS")
    action.add_argument("seconds", metavar="SECONDS", type=int)
    args = parser.parse_args()
    if args.action == "guess":
        try:
            print("\n".join(guess(Tree(ci_shards.REPO), args.test_class, args.seconds)))
        except ValueError as e:
            parser.error(str(e))
        return
    args.logs.mkdir(parents=True, exist_ok=True)
    tree = Tree(ci_shards.REPO)
    logs = Logs(args.sha, args.logs)
    done: dict[ci_shards.Suite, Said] = {}
    for suite in SUITES:
        try:
            done[suite] = ACTIONS[args.action](tree, suite, logs, args.batch)
        except (ValueError, KeyError, OSError) as e:
            done[suite] = Said([f"test weights (warning): batch #{args.batch} was not measured for {suite.weights_file}: {e}"])
    # A failure in here ends the tool: the merge tool then takes back what it wrote.
    judged = judge(tree, done)
    print("".join(f"{line}\n" for line in [*(line for said in done.values() for line in said.lines), *judged]), end="")


if __name__ == "__main__":
    main()
