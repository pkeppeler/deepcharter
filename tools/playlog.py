#!/usr/bin/env python3
"""Reads the server's play log (#2317) and prints what a session says about the balance model.

Usage:
  tools/py tools/playlog.py <world>/deepcharter-playlog.jsonl

The older file beside it (`.1`) is read first. Every minute in the report is a player's own play time: "at N min" is
counted from the start of their first dive, which is where the model's clock starts. The model's figures come from
`balance/snapshot.txt` and are left out when it is not there. The line format is ADR 0231.
"""
import argparse
import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VERSION = 1
# The fields each kind of line must carry, with their types.
NUMBER = (int, float)
FIELDS = {
    "dive": {"player": int, "minutes": NUMBER, "seconds": int, "zone": str, "hull": dict, "dollars": int,
             "ended": str},
    "purchase": {"player": int, "minutes": NUMBER, "kind": str, "what": str},
    "loss": {"player": int},
    "back": {"player": int, "chassis": str, "zone": str, "outcome": str, "dollars": int, "after_minutes": NUMBER},
}
UPGRADE = re.compile(r"^upgrade (\S+) (\d+): \$[\d,]+, (.*)$")
DIVE = re.compile(r"^dive (\S+): ([\d.]+) minutes, \d+ ores for (\$[\d,]*\d)")


def read(log: Path) -> tuple[list[dict], int]:
    """The lines of the log, oldest first, and how many could not be used."""
    lines: list[dict] = []
    skipped = 0
    for path in (Path(f"{log}.1"), log):
        if not path.is_file():
            continue
        for text in path.read_text(encoding="utf-8", errors="replace").splitlines():
            line = parse(text)
            if line is None:
                skipped += 1
            else:
                lines.append(line)
    return lines, skipped


def parse(text: str) -> dict | None:
    try:
        line = json.loads(text)
    except ValueError:
        return None
    if not isinstance(line, dict) or line.get("v") != VERSION:
        return None
    fields = FIELDS.get(str(line.get("type")))
    if fields is None or any(not isinstance(line.get(name), kind) for name, kind in fields.items()):
        return None
    return line


def model(snapshot: Path) -> tuple[dict[str, str], dict[str, str]]:
    """The model's figures by part (`drill_1`) and by zone, empty when there is no snapshot."""
    upgrades: dict[str, str] = {}
    dives: dict[str, str] = {}
    if snapshot.is_file():
        for text in snapshot.read_text(encoding="utf-8").splitlines():
            if found := UPGRADE.match(text):
                times = [part for part in found[3].split(", ") if not part.startswith("straight down")]
                upgrades[f"{found[1]}_{found[2]}"] = re.sub(r" \([^)]*\)", "", ", ".join(times))
            elif found := DIVE.match(text):
                dives[found[1]] = f"{found[2]} min, {found[3]}"
    return upgrades, dives


def beside(figure: str | None) -> str:
    return f" | model: {figure}" if figure else ""


def count(number: int, noun: str, plural: str | None = None) -> str:
    return f"{number} {noun if number == 1 else plural or noun + 's'}"


def upgrade_lines(lines: list[dict], figures: dict[str, str]) -> list[str]:
    started: dict[int, float] = {}
    for line in lines:
        if line["type"] == "dive":
            began = line["minutes"] - line["seconds"] / 60
            started[line["player"]] = min(began, started.get(line["player"], began))
    bought: dict[str, dict[int, float]] = defaultdict(dict)
    for line in lines:
        if line["type"] == "purchase" and line["kind"] == "part" and line["player"] in started:
            bought[line["what"]].setdefault(line["player"], max(0.0, line["minutes"] - started[line["player"]]))
    out = ["## Minutes to each upgrade, from the first dive"]
    for part, times in sorted(bought.items(), key=lambda item: min(item[1].values())):
        each = ", ".join(f"player {player} at {at:.1f} min" for player, at in sorted(times.items()))
        crew = f"; crew first {min(times.values()):.1f}, all {max(times.values()):.1f}" if len(times) > 1 else ""
        out.append(f"{part}: {each}{crew}{beside(figures.get(part))}")
    return out


def between_lines(lines: list[dict]) -> list[str]:
    since: Counter = Counter()
    gaps: dict[int, list[int]] = defaultdict(list)
    for line in sorted(lines, key=lambda one: (one["player"], one.get("minutes", 0))):
        if line["type"] == "dive":
            since[line["player"]] += 1
        elif line["type"] == "purchase" and line["kind"] == "part":
            gaps[line["player"]].append(since.pop(line["player"], 0))
    each = "; ".join(f"player {player}: {', '.join(map(str, found))}" for player, found in sorted(gaps.items()))
    return [f"dives between part purchases: {each or 'no part bought'}"]


def dive_lines(dives: list[dict], figures: dict[str, str]) -> list[str]:
    out = ["## Dives"]
    groups = [(f"player {player}", [d for d in dives if d["player"] == player])
              for player in sorted({d["player"] for d in dives})]
    for name, found in [*groups, ("crew", dives)]:
        ended = Counter(d["ended"] for d in found)
        out.append(f"{name}: {count(len(found), 'dive')}; ended: "
                   + ", ".join(f"{why} {times}" for why, times in sorted(ended.items())))
    for zone in sorted({d["zone"] for d in dives}):
        found = [d for d in dives if d["zone"] == zone]
        minutes = sum(d["seconds"] for d in found) / 60 / len(found)
        dollars = sum(d["dollars"] for d in found) / len(found)
        out.append(f"{zone}: {count(len(found), 'dive')}, {minutes:.1f} min, ${dollars:,.0f} a dive"
                   f"{beside(figures.get(zone))}")
    return out


def hull_lines(dives: list[dict]) -> list[str]:
    zones: dict[str, Counter] = defaultdict(Counter)
    for dive in dives:
        zones[dive["zone"]].update(dive["hull"])
    out = ["## Hull lost, by zone and cause"]
    for zone, causes in sorted(zones.items()):
        if causes:
            out.append(f"{zone}: " + ", ".join(f"{cause} {amount:.0f}" for cause, amount in causes.most_common()))
    return out


def loss_lines(lines: list[dict], dives: list[dict]) -> list[str]:
    out = ["## Losses and the way back"]
    backs = [line for line in lines if line["type"] == "back"]
    for back in backs:
        own = [d for d in dives if d["player"] == back["player"]]
        seconds = sum(d["seconds"] for d in own)
        dollars = sum(d["dollars"] for d in own)
        digging = f" ({back['dollars'] / (dollars / seconds * 60):.1f} min of digging)" if dollars and seconds else ""
        out.append(f"player {back['player']}, {back['chassis']} in {back['zone'] or 'the surface'}: "
                   f"{back['outcome']}, ${back['dollars']:,}{digging}, {back['after_minutes']:.1f} min to the next dive")
    lost = Counter(line["player"] for line in lines if line["type"] == "loss")
    lost.subtract(Counter(back["player"] for back in backs))
    for player, number in sorted(lost.items()):
        if number > 0:
            out.append(f"player {player}: {count(number, 'loss', 'losses')} with no dive since")
    return out


def report(log: Path, snapshot: Path) -> str:
    lines, skipped = read(log)
    upgrades, zones = model(snapshot)
    dives = [line for line in lines if line["type"] == "dive"]
    out = [f"{count(len(lines), 'line')} read, skipped {count(skipped, 'line')}"]
    for part in (upgrade_lines(lines, upgrades), between_lines(lines), dive_lines(dives, zones), hull_lines(dives),
                 loss_lines(lines, dives)):
        out += ["", *part]
    return "\n".join(out)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("log", type=Path)
    log = parser.parse_args().log
    if not log.is_file() and not Path(f"{log}.1").is_file():
        print(f"playlog: no log at {log}", file=sys.stderr)
        return 1
    print(report(log, ROOT / "balance/snapshot.txt"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
