"""Floats that a generator writes the same on every platform (#2191).

The C math library rounds the last digit of sin, cos, atan2, pow and the like differently on macOS and Linux, so a
generator that writes a float in full writes other bytes on the other platform. A generator whose committed output is
compared with what it makes rounds its numbers with `stable`, and writes JSON with `dumps`.

Round where a number enters the model, not only where it is written: a size that is one digit off can also turn
a later `round` or comparison the other way.
"""
import json

# 0.000001 of a model pixel: nothing in game shows it.
DECIMALS = 6


def stable(value):
    """`value` with every float in it, through lists, tuples and dicts, rounded to DECIMALS places. An int stays an
    int, so it is written without a point."""
    if isinstance(value, float):
        # -0.0 and 0.0 are written differently, and which one a tiny value rounds to depends on its last digit.
        return round(value, DECIMALS) + 0.0
    if isinstance(value, (list, tuple)):
        return type(value)(stable(item) for item in value)
    if isinstance(value, dict):
        return {key: stable(item) for key, item in value.items()}
    return value


def dumps(body, **options):
    """`json.dumps` of the stable `body`, with a closing newline."""
    return json.dumps(stable(body), **options) + "\n"
