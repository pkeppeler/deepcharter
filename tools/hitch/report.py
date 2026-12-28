#!/usr/bin/env python3
"""Reads the runs of tools/hitch/run.sh: how often, how long and why a pilot's client got no move (#1175).

Usage: tools/py tools/hitch/report.py <out dir>... [--causes N] [--skip RUN:FROM-TO]...

A stretch is the time between two server ticks that both moved a pilot's pod. The pilot's client ticks every 50 ms, so a
stretch of T ms holds T/50 of its ticks, one of which draws the move: T/50 - 1 are moveless. Where the client's tick falls
against the server's is chance, so a stretch that lies between two whole numbers counts to each by its share.
"""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict
from pathlib import Path

TICK_MS = 50.0
LINES = (3, 6, 7, 10, 20, 40)


def share_at_least(gap_ms: float, moveless: int) -> float:
    """How likely a stretch of gap_ms leaves the client at least that many ticks without a move."""
    return min(1.0, max(0.0, gap_ms / TICK_MS - moveless))


class Run:
    def __init__(self, folder: Path, skips: list[tuple[float, float]]):
        self.folder = folder
        self.skips = skips
        self.ticks = [line.split("\t") for line in (folder / "ticks.tsv").read_text().splitlines()]
        self.stacks: dict[int, list[tuple[int, str, str]]] = defaultdict(list)
        for line in (folder / "stacks.tsv").read_text().splitlines():
            tick, at, state, frames = line.split("\t")
            self.stacks[int(tick)].append((int(at), state, frames))

    def stretches(self):
        """(label, gap ms, pod moved, row before, row after) of each pilot over each pair of ticks in a row."""
        for before, after in zip(self.ticks, self.ticks[1:]):
            gap = (int(after[2]) - int(before[2])) / 1e6
            if any(start <= int(after[2]) / 1e9 <= end for start, end in self.skips):
                continue
            for old, new in zip(before[8:], after[8:]):
                was, now = old.split(","), new.split(",")
                if now[0] != "join":
                    yield now[0], gap, was[1] == "1" and now[1] == "1", before, after


def table(runs: list[Run], moving: bool) -> None:
    """Counts by situation; with moving, only the stretches a pod moved through, which are the ones a pilot sees."""
    hours: Counter[str] = Counter()
    counts: dict[str, Counter[int]] = defaultdict(Counter)
    worst: dict[str, float] = defaultdict(float)
    for run in runs:
        for label, gap, moved, *_ in run.stretches():
            for key in (label, "all"):
                hours[key] += gap / 3.6e6
                if moved or not moving:
                    worst[key] = max(worst[key], gap)
                    for line in LINES:
                        counts[key][line] += share_at_least(gap, line)
    print("| situation | hours of play | " + " | ".join(f">= {n}" for n in LINES) + " | longest ms |")
    print("|---" * (len(LINES) + 3) + "|")
    for key in sorted(hours, key=lambda name: (name == "all", name)):
        cells = " | ".join(f"{counts[key][n]:.1f} ({counts[key][n] / hours[key]:.1f}/h)" for n in LINES)
        print(f"| {key} | {hours[key]:.2f} | {cells} | {worst[key]:.0f} |")
    print()


def lengths(run: Run) -> None:
    rows = run.ticks
    inside = sorted((int(r[2]) - int(r[1])) / 1e6 for r in rows)
    cpu = sorted((int(b[3]) - int(a[3])) / 1e6 for a, b in zip(rows, rows[1:]))
    waited = sum(int(b[4]) - int(a[4]) for a, b in zip(rows, rows[1:])) / 1e6
    span = (int(rows[-1][2]) - int(rows[0][2])) / 1e9
    cores = (int(rows[-1][6]) - int(rows[0][6])) / 1e9 / span

    def at(values: list[float], q: float) -> str:
        return f"{values[min(len(values) - 1, int(len(values) * q))]:.1f}"

    print(f"{run.folder.name}: {len(rows)} ticks in {span:.0f} s; a tick p50 {at(inside, .5)}, p95 {at(inside, .95)}, p99 {at(inside, .99)}, "
          f"longest {inside[-1]:.0f} ms; server thread's processor time a tick p50 {at(cpu, .5)}, p99 {at(cpu, .99)}, most {cpu[-1]:.0f} ms; "
          f"it waited {waited:.0f} ms for a core; the process used {cores:.2f} cores")


def causes(run: Run, least: int) -> None:
    seen = set()
    for _label, gap, _moved, before, after in run.stretches():
        tick = int(after[0])
        if share_at_least(gap, least) <= 0 or tick in seen:
            continue
        seen.add(tick)
        cpu = (int(after[3]) - int(before[3])) / 1e6
        waited = (int(after[4]) - int(before[4])) / 1e6
        gc = int(after[5]) - int(before[5])
        busy = (int(after[6]) - int(before[6])) / 1e6 / gap
        labels = ",".join(cell.split(",")[0] for cell in after[8:])
        print(f"{run.folder.name} tick {tick} [{labels}]: {gap:.0f} ms, server thread ran {cpu:.0f}, waited for a core {waited:.0f}, "
              f"gc {gc}, process {busy:.1f} cores, {int(after[7]) - int(before[7]):+d} chunks")
        tops: Counter[str] = Counter()
        ours: Counter[str] = Counter()
        for _, state, frames in run.stacks[tick]:
            stack = frames.split(";")
            tops[state + " " + " < ".join(stack[:4])] += 1
            mine = [f for f in stack if "!" in f and not f.startswith("HitchProbe")]
            ours[mine[0] if mine else "-"] += 1
        for name, counter in (("top", tops), ("ours", ours)):
            print(f"    {name}: " + "; ".join(f"{n}x {what}" for what, n in counter.most_common(4)))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("runs", nargs="+", type=Path)
    parser.add_argument("--causes", type=int, metavar="N", help="also name what held each stretch of N or more moveless ticks")
    parser.add_argument("--skip", action="append", default=[], metavar="RUN:FROM-TO",
                        help="leave out a stretch of a run, in seconds of the machine's uptime, when something else ran beside it")
    args = parser.parse_args()
    skips: dict[str, list[tuple[float, float]]] = defaultdict(list)
    for skip in args.skip:
        name, _, span = skip.partition(":")
        start, _, end = span.partition("-")
        skips[name].append((float(start), float(end)))
    unknown = set(skips) - {folder.name for folder in args.runs}
    if unknown:
        parser.error(f"--skip names no run given: {', '.join(sorted(unknown))}")
    runs = [Run(folder, skips[folder.name]) for folder in args.runs]
    for run in runs:
        lengths(run)
    print("\nMoveless ticks while the pod moved, pilots' hours:\n")
    table(runs, moving=True)
    print("Moveless ticks whether the pod moved or not, pilots' hours:\n")
    table(runs, moving=False)
    if args.causes:
        for run in runs:
            causes(run, args.causes)


if __name__ == "__main__":
    main()
