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
drift  names each class whose line is far below what the batch measured (FAR_BELOW). It reads every log, so the merge tool runs it
       after the landing.

A suite is measured from the logs of all its shards or not at all: a class left out is measured by the next landing. Every failure is
one line of output and exit 0, never a stop. All fetches together end within DEADLINE seconds, the JUDGES within JUDGE_LIMIT.

Usage: tools/py tools/landing_weights.py add|drift --batch N --sha SHA --logs DIR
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


def with_lines(text: str, lines: dict[str, tuple[int, list[int]]]) -> str:
    """The file's text with these lines (class to its seconds and the batches of its mark, none for no mark): each in place of the
    class's own line, or before the first line of a later name. Every other byte stays."""
    kept = text.splitlines(keepends=True)
    if kept and not kept[-1].endswith("\n"):
        kept[-1] += "\n"
    for name, (seconds, batches) in lines.items():
        mark = f" # measured in batches {' '.join(f'#{n}' for n in batches)}" if batches else ""
        entries = ((i, line.split("#")[0].split()) for i, line in enumerate(kept))
        at, there = next(((i, entry[0]) for i, entry in entries if entry and entry[0] >= name), (len(kept), None))
        kept[at : at + (there == name)] = [f"{name} {seconds}{mark}\n"]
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
    """What one suite has for the summary, and the file with every mark kept if the marks that went are not to go after all."""

    lines: list[str]
    marked: bytes | None = None
    settled: list[str] = field(default_factory=list)


def add(tree: Tree, suite: ci_shards.Suite, logs: Logs, batch: int) -> Said:
    path = tree.root / suite.weights_file
    weights, settled, marked = tree.weights[suite.name], tree.settled[suite.name], ci_shards.provisional(path)
    names = tree.names[suite.name]
    listed = lines_of(names, weights)
    # A scenario returns at once in the suite and has a weight of its own.
    new = {c: name for c, name in names.items() if c not in listed and not c.endswith("Scenario")}
    said = []
    if suite is ci_shards.CLIENT and (twins := sorted(c for c, name in new.items() if name != simple(c))):
        said.append(f"test weights (warning): a log cannot tell {', '.join(twins)} apart: rename one, each counts {suite.default} s until then")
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
    in_full: dict[str, tuple[int, list[int]]] = {}
    for name, (seconds, batches) in lines.items():
        if len(batches) >= RUNS:
            if problems := tree.fit(suite, settled | {name: seconds}):
                blocked = problems
            else:
                settled = settled | {name: seconds}
                in_full[name] = (seconds, [])
    kept = None
    if lines:
        text = path.read_text()
        kept = with_lines(text, lines).encode()
        write_whole(path, with_lines(text, lines | in_full).encode())
        for what, which in (("added to", set(new.values())), ("measured again in", set(again.values()))):
            if done := ", ".join(f"{name} {seconds}" for name, (seconds, _) in lines.items() if name in which):
                said.append(f"test weights: {what} {suite.weights_file}: {done}")
    unseen = [name for c, name in (new | again).items() if c not in measured]
    if unseen:
        said.append(f"test weights (warning): no seconds in batch #{batch} for {', '.join(unseen)}")
    said += [f"test weights (warning): {problem}" for problem in tree.fit(suite, weights) or blocked]
    return Said(said, kept, list(in_full))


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
    """Runs JUDGES on the files as they would land. One that is not green gives every line of this landing its mark back."""
    went = [name for said in done.values() for name in said.settled]
    if not went:
        return []
    end = time.monotonic() + JUDGE_LIMIT
    with ThreadPoolExecutor(len(JUDGES)) as pool:
        red = [why for why in pool.map(lambda name: red_test(tree.root, name, end), JUDGES) if why]
    if not red:
        return []
    for suite, said in done.items():
        if said.settled and said.marked is not None:
            write_whole(tree.root / suite.weights_file, said.marked)
    return [f"test weights (warning): {', '.join(went)} stays marked after {RUNS} batches or more: without the mark {' and '.join(red)}"]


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
    parser.add_argument("action", choices=ACTIONS)
    parser.add_argument("--batch", type=int, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--logs", type=Path, required=True)
    args = parser.parse_args()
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
