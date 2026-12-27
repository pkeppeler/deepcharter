#!/usr/bin/env python3
"""Usage: tools/py tools/tool_test_weights.py run MODULE...                      (a Python part of the tool tests, by tools/ci-tool-tests.sh)
       tools/py tools/tool_test_weights.py stale PART LOG FILE...              (the end of every part, by tools/ci-tool-tests.sh)
       tools/py tools/tool_test_weights.py write [--out FILE] --run LABEL LOG... [--run LABEL LOG...]...

run    runs the test modules in one unittest run and prints the seconds of each as it ends, `tool-test-seconds: <file> <seconds>`. The shell
       parts print the same line. A module's seconds are its import, its fixtures and its tests; what two modules import counts to the first.
stale  adds up those lines in LOG for the part's test files FILE..., and prints a `::warning::` when they pass STALE_FACTOR times the
       part's load by weight. It names the files most over their weight. It only warns: it exits 0 whatever it finds, and
       tools/merge-batch.sh repeats the warning. A part that fails or runs out of time never gets here (#2686).
write  writes tools/tests/ci-tool-test-weights.txt from those lines in the logs of the `tool-tests-part` jobs: for each test file in this
       tree the slowest of the runs, in whole seconds, at least 1. LABEL names a run in the file's header, for example "52156029829 (edca0cb8)".
       A file with no line in any log is refused, and nothing is written: a guess would be read as a measurement. A log cut off at the
       limit counts for the files it finished.

  Fetch a job's log with: gh api repos/pkeppeler/deepcharter/actions/jobs/<job id>/logs > part1.log"""
import argparse
import re
import sys
import time
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # tools/py runs isolated (-I)

import ci_tool_parts  # noqa: E402

LINE = re.compile(r"(?:^|\s)tool-test-seconds: (\S+) (\d+\.\d+)\s*$", re.M)
STALE_FACTOR = 1.3
STALE_NAMED = 3
# tools/merge-batch.sh looks for these words (near-deadline-words.test.sh).
STALE_WORDS = "Tool tests ran past their weights"
HEADER = """\
# Seconds each tool-test file takes on a CI runner, for tools/ci_tool_parts.py (`<file name> <seconds>`; a file not
# listed counts DEFAULT_SECONDS there). The tool tests run as parallel parts so that none outruns its five minutes
# (#1574; budget in gradle/ci-budget.txt, checked by test_tool_test_parts.py).
# Written by tools/tool_test_weights.py: for each file the slowest of the runs below. Do not edit by hand, but for a file
# a PR adds or makes slower.
{runs}
"""


class Timed(unittest.TestSuite):
    """One module's tests; says how long they took, the import included."""

    def __init__(self, module: str) -> None:
        self.file = f"{module}.py"
        start = time.monotonic()
        super().__init__([unittest.defaultTestLoader.loadTestsFromName(module)])
        self.imported = time.monotonic() - start

    def run(self, result: unittest.TestResult, debug: bool = False) -> unittest.TestResult:
        start = time.monotonic()
        super().run(result, debug)
        print(f"\ntool-test-seconds: {self.file} {self.imported + time.monotonic() - start:.1f}", flush=True)
        return result


def run(modules: list[str]) -> int:
    sys.path.insert(0, str(ci_tool_parts.TESTS))
    result = unittest.TextTestRunner().run(unittest.TestSuite(Timed(module) for module in modules))
    return 0 if result.wasSuccessful() else 1


def stale(part: str, log: str, files: list[str]) -> str | None:
    """The warning for a part whose files took more than STALE_FACTOR times their weights together, or None."""
    names = {Path(file).name for file in files}
    took = {name: float(seconds) for name, seconds in LINE.findall(log) if name in names}
    known = ci_tool_parts.weights()
    weight = {name: known.get(name, ci_tool_parts.DEFAULT_SECONDS) for name in took}
    total, load = sum(took.values()), sum(weight.values())
    if total <= STALE_FACTOR * load:
        return None
    over = sorted((name for name in took if took[name] > weight[name]), key=lambda name: weight[name] - took[name])[:STALE_NAMED]
    named = ", ".join(f"{name} {took[name]:.0f} s (weight {weight[name]})" for name in over)
    return (f"::warning::{STALE_WORDS}: part {part} took {total:.0f} s, its weights say {load}. Most over: {named}. Write"
            " tools/tests/ci-tool-test-weights.txt again with tools/tool_test_weights.py")


def measured(logs: list[str], files: list[str]) -> dict[str, int]:
    slowest: dict[str, float] = {}
    for log in logs:
        for name, seconds in LINE.findall(log):
            slowest[name] = max(slowest.get(name, 0.0), float(seconds))
    if missing := [name for name in files if name not in slowest]:
        raise SystemExit(f"no log has the seconds of {', '.join(missing)}: give every part's log of a run of this tree; nothing was written")
    return {name: max(1, round(slowest[name])) for name in files}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("run").add_argument("modules", nargs="+")
    check = commands.add_parser("stale")
    check.add_argument("part")
    check.add_argument("log", type=Path)
    check.add_argument("files", nargs="+")
    write = commands.add_parser("write")
    write.add_argument("--out", type=Path, default=ci_tool_parts.TESTS / "ci-tool-test-weights.txt")
    write.add_argument("--run", dest="runs", nargs="+", action="append", required=True, metavar=("LABEL", "LOG"))
    args = parser.parse_args(argv)
    if args.command == "run":
        return run(args.modules)
    if args.command == "stale":
        if warning := stale(args.part, args.log.read_text(errors="replace"), args.files):
            print(warning)
        return 0
    if bare := [label for label, *paths in args.runs if not paths]:
        parser.error(f"--run {bare[0]} names no log")
    log_paths = [Path(log) for _, *paths in args.runs for log in paths]
    if absent := [str(path) for path in log_paths if not path.is_file()]:
        parser.error(f"no log file at {', '.join(absent)}")
    files = [path.name for pattern in ci_tool_parts.KINDS.values() for path in sorted(ci_tool_parts.TESTS.glob(pattern))]
    logs = [path.read_text(errors="replace") for path in log_paths]
    weights = measured(logs, files)
    lines = "".join(f"{name} {seconds}\n" for name, seconds in weights.items())
    args.out.write_text(HEADER.format(runs="\n".join(f"# {label}" for label, *_ in args.runs)) + lines)
    print(f"Wrote {len(weights)} weights, {sum(weights.values())} s in all, to {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
