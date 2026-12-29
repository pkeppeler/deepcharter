#!/usr/bin/env python3
"""What tools/merge-batch.sh reads from a green batch's own logs about the test weights (#2780).

add    writes a line for each test class of the tree that has none in gradle/client-test-weights.txt or
       gradle/server-test-weights.txt, so no class counts as a default for longer than one landing. One run is too rough to move a
       line, so the lines there and the header stay as they are. The seconds are those client_weights.py and server_weights.py read
       from a log, times one factor for the suite: what the file says of the classes it shares with the run, over what the run took
       for them. The line ends in `# one run: batch #<n>` until a full measurement writes the file anew. No class without a line,
       no fetch. Then it says when the suite no longer fits its shards.
drift  names each class whose line is far below what the batch measured (FAR_BELOW). It reads every log, so the merge tool runs it
       after the landing.

A suite is measured from the logs of all its shards or not at all: a class left out is measured by the next landing. Every failure is
one line of output and exit 0, never a stop. All fetches together end within DEADLINE seconds.

Usage: tools/py tools/landing_weights.py add|drift --batch N --sha SHA --logs DIR
  Run it from the tree the batch tested (it reads its own checkout). SHA is the batch's head; DIR keeps the logs from one call to the next.
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
import time
from collections import Counter
from collections.abc import Callable
from concurrent.futures import ThreadPoolExecutor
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
SUITES = (ci_shards.CLIENT, ci_shards.SERVER)
# (times the line, seconds over it) from which a line is far below one run. Both must hold. Over the seven green batches of
# 2026-12-28 and 29 no client class was 25 s over at 1.5 times. A server class takes its share of whatever its shard waits for, so
# one run says less: single runs of a sound line were up to 48 s over, and the two classes at 50 were over in most of the seven.
FAR_BELOW = {"client": (1.5, 25), "server": (1.5, 50)}


def simple(name: str) -> str:
    return name.rsplit(".", 1)[-1]


def line_of(name: str, weights: dict[str, int]) -> int | None:
    """The seconds the file has for a class, or None when it counts as the default."""
    return weights.get(name, weights.get(simple(name)))


def unlisted(classes: list[str], weights: dict[str, int]) -> list[str]:
    """The classes without a line. A scenario returns at once in the suite and has a weight of its own."""
    return [c for c in classes if line_of(c, weights) is None and not c.endswith("Scenario")]


def scale(measured: dict[str, float], weights: dict[str, int]) -> float:
    """What the run's seconds are multiplied by to compare with the file's."""
    shared = {c: line for c in measured if (line := line_of(c, weights)) is not None}
    ran = sum(measured[c] for c in shared)
    if ran <= 0:
        raise ValueError("the run shares no class with the file, so its seconds cannot be scaled")
    return sum(shared.values()) / ran


def with_lines(text: str, seconds: dict[str, int], batch: int) -> str:
    """The file's text with a line for each class, each before the first line of a later name; every other byte as it was."""
    lines = text.splitlines(keepends=True)
    if lines and not lines[-1].endswith("\n"):
        lines[-1] += "\n"
    for name, value in seconds.items():
        entries = ((i, line.split("#")[0].split()) for i, line in enumerate(lines))
        at = next((i for i, entry in entries if entry and entry[0] > name), len(lines))
        lines.insert(at, f"{name} {value} # one run: batch #{batch}\n")
    return "".join(lines)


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
                kept.write_bytes(self.get(f"{API}/actions/jobs/{passed[name]}/logs"))
            return kept.read_text(errors="replace")

        with ThreadPoolExecutor(FETCHES) as pool:
            return dict(zip(names, pool.map(fetch, names)))


class Tree:
    """The checkout the batch tested."""

    def __init__(self, root: Path) -> None:
        self.root = root
        server, client, self.environments = ci_shards.scan(root)
        self.classes = {"client": client, "server": server}
        self.budgets = ci_shards.budgets(root)
        self.weights = {suite.name: ci_shards.parse_weights(root / suite.weights_file) for suite in SUITES}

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
            shared = Counter(map(simple, self.classes["client"]))
            seconds = {c: ran[simple(c)] for c in self.classes["client"] if simple(c) in ran and shared[simple(c)] == 1}
        factor = scale(seconds, self.weights[suite.name])
        return {name: value * factor for name, value in seconds.items()}

    def fit(self, suite: ci_shards.Suite) -> list[str]:
        """What tools/tests/test_ci_budget.py would fail on for the suite's weights as they are now."""
        classes, weights = self.classes[suite.name], self.weights[suite.name]
        limit, spare = self.budgets[suite.budget_name], int(self.budgets["spare-shards"])
        count = ci_shards.shard_count(suite, self.root)

        def fits(shards: int) -> bool:
            return max(ci_shards.suite_loads(suite, shards, classes, self.environments, weights, limit)) <= limit

        heavy = [f"{simple(c)} ({w} s)" for c in classes if (w := ci_shards.weight_of(c, weights, suite.default)) > limit]
        if heavy:
            return [f"{', '.join(heavy)} is over the {limit:.0f} s a {suite.name} shard holds: split it, no number of shards fits it"]
        if not fits(count):
            enough = next(n for n in range(count + 1, count + len(classes) + 1) if fits(n))
            return [f"{suite.count_name}={count} no longer fits the {suite.name} weights, {enough} would: raise it and the matrix in {suite.workflow}"]
        if count - 1 - spare > 0 and fits(count - 1 - spare):
            return [f"{suite.count_name}={count} is more than {spare} over what the {suite.name} weights need: lower it and the matrix in {suite.workflow}"]
        return []


def add(tree: Tree, suite: ci_shards.Suite, logs: Logs, batch: int) -> list[str]:
    weights = tree.weights[suite.name]
    names = unlisted(tree.classes[suite.name], weights)
    if not names:
        return []
    measured = tree.measured(suite, logs)
    shared = Counter(map(simple, tree.classes[suite.name]))
    seconds = {(simple(c) if shared[simple(c)] == 1 else c): max(1, round(measured[c])) for c in names if c in measured}
    said = []
    if seconds:
        path = tree.root / suite.weights_file
        path.write_text(with_lines(path.read_text(), seconds, batch))
        weights.update(seconds)
        said.append(f"test weights: added to {suite.weights_file}: {', '.join(f'{name} {value}' for name, value in seconds.items())}")
    unseen = [simple(c) for c in names if c not in measured]
    if unseen:
        said.append(f"test weights (warning): no seconds in batch #{batch} for {', '.join(unseen)}: each still counts {suite.default} s")
    return said + [f"test weights (warning): {problem}" for problem in tree.fit(suite)]


def drift(tree: Tree, suite: ci_shards.Suite, logs: Logs, batch: int) -> list[str]:
    times, over = FAR_BELOW[suite.name]
    far = []
    for name, seconds in tree.measured(suite, logs).items():
        line = line_of(name, tree.weights[suite.name])
        if line is not None and seconds >= times * line and seconds - line >= over:
            far.append((seconds - line, f"{simple(name)} counts {line} s and took {seconds:.0f}"))
    if not far:
        return []
    return [
        f"test weights (warning): {suite.weights_file} is far below batch #{batch}: {', '.join(text for _, text in sorted(far, reverse=True))}."
        f" Measure anew from three green runs: tools/py tools/{suite.name}_weights.py --run '<run id> (<sha>)' <log of each shard>... --run ..."
    ]


ACTIONS: dict[str, Callable[[Tree, ci_shards.Suite, Logs, int], list[str]]] = {"add": add, "drift": drift}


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
    for suite in SUITES:
        try:
            said = ACTIONS[args.action](tree, suite, logs, args.batch)
        except (ValueError, KeyError, OSError) as e:
            said = [f"test weights (warning): batch #{args.batch} was not measured for {suite.weights_file}: {e}"]
        print("".join(f"{line}\n" for line in said), end="")


if __name__ == "__main__":
    main()
