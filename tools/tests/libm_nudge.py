"""Runs a generator as a platform with another C math library would (#2191).

macOS and Linux round the last digit of the libm functions differently. Linux CI cannot run macOS's, so the generator
is run with its own moved by one unit in the last place, up or down, and has to make the committed files.
"""
import json
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent
# What a platform may round either way. The rest is fixed to the last digit by IEEE 754 or by the arithmetic.
NUDGED = ("acos", "asin", "atan", "atan2", "cos", "dist", "exp", "hypot", "log", "pow", "sin", "tan", "tanh")
# Runs in its own process: the nudge has to be in place before a generator computes its module constants.
NUDGE = """
import json, math, sys
def moved(real):
    def nudged(*args):
        value = real(*args)
        # A zero is exact on every platform (C fixes sin(0), atan2(0, 1), log(1) and the like), its sign too.
        return value if value == 0 else math.nextafter(value, direction * math.inf)
    return nudged
def nudge(toward, functions):
    global direction
    direction = toward
    for function in functions:
        setattr(math, function, moved(getattr(math, function)))
"""
STALE = NUDGE + """
import importlib
tools, name, toward, nudged = sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4:]
nudge(toward, nudged)
sys.path.insert(0, tools)
import pngio
built = importlib.import_module(name).build()
print(json.dumps(sorted(path.name for path, data in built.items() if pngio.stale(path, data))))
"""
CHECK = NUDGE + """
import os, runpy
script, toward, nudged, args = sys.argv[1], int(sys.argv[2]), json.loads(sys.argv[3]), sys.argv[4:]
nudge(toward, nudged)
sys.path.insert(0, os.path.dirname(script))
sys.argv = [script, "--check", *args]
runpy.run_path(script, run_name="__main__")
"""


def stale(name: str, direction: int) -> list[str]:
    """The files the generator `name` builds that differ from the committed ones, with libm moved up (1) or down (-1)."""
    run = subprocess.run(
        [sys.executable, "-c", STALE, str(TOOLS), name, str(direction), *NUDGED],
        capture_output=True, text=True,
    )
    if run.returncode:
        raise AssertionError(f"{name} failed with libm nudged {direction:+}:\n{run.stderr}")
    return json.loads(run.stdout)


def failed_checks(script: str, *variants: tuple[str, ...]) -> list[str]:
    """What `script --check`, the generator's own comparison with the committed files, reports with libm moved up and down: one
    entry for each run that failed, empty when all pass. `script` is a path under tools/; each of `variants` is more arguments
    for a run of its own, and with none the script runs as it is."""

    def run(job):
        direction, args = job
        done = subprocess.run(
            [sys.executable, "-c", CHECK, str(TOOLS / script), str(direction), json.dumps(NUDGED), *args],
            capture_output=True, text=True,
        )
        return f"{script} {' '.join(args)} nudged {direction:+}:\n{done.stdout}{done.stderr}" if done.returncode else None

    with ThreadPoolExecutor(max_workers=4) as pool:
        return [report for report in pool.map(run, [(d, a) for a in variants or [()] for d in (1, -1)]) if report]
