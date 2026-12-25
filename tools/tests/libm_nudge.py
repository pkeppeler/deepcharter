"""Runs a generator as a platform with another C math library would (#2191).

macOS and Linux round the last digit of the libm functions differently. Linux CI cannot run macOS's, so the generator
is run with its own moved by one unit in the last place, up or down, and has to make the committed files.
"""
import json
import subprocess
import sys
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent
# What a platform may round either way. The rest is fixed to the last digit by IEEE 754 or by the arithmetic.
NUDGED = ("acos", "asin", "atan", "atan2", "cos", "dist", "exp", "hypot", "log", "pow", "sin", "tan")
# Runs in its own process: the nudge has to be in place before a generator computes its module constants.
RUN = """
import importlib, json, math, sys
tools, name, direction, nudged = sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4:]
def moved(real):
    return lambda *args: math.nextafter(real(*args), direction * math.inf)
for function in nudged:
    setattr(math, function, moved(getattr(math, function)))
sys.path.insert(0, tools)
import pngio
built = importlib.import_module(name).build()
print(json.dumps(sorted(path.name for path, data in built.items() if pngio.stale(path, data))))
"""


def stale(name: str, direction: int) -> list[str]:
    """The files the generator `name` builds that differ from the committed ones, with libm moved up (1) or down (-1)."""
    run = subprocess.run(
        [sys.executable, "-c", RUN, str(TOOLS), name, str(direction), *NUDGED],
        capture_output=True, text=True,
    )
    if run.returncode:
        raise AssertionError(f"{name} failed with libm nudged {direction:+}:\n{run.stderr}")
    return json.loads(run.stdout)
