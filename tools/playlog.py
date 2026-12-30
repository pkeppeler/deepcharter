#!/usr/bin/env python3
"""Reads the server's play log (#2317) and prints what a session says about the balance model.

Usage:
  tools/py tools/playlog.py <world>/deepcharter-playlog.jsonl

The older file beside it (`.1`) is read first. Every minute in the report is a player's own play time: "at N min" is
counted from the start of their first dive, which is where the model's clock starts. The model's figures come from
`balance/snapshot.txt` and are left out when it is not there. The line format is ADR 0231. "Nothing they could buy"
means the account is under the price of the next tier of every part, as the model prices them.

A world started at a later stage (`/deepcharter start`, ADR 0232) says so first. Its clock then starts at the minute the
model gives a crew to get to that stage, so that "at N min" still stands beside the model's.
"""
import argparse
import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VERSION = 1
# The keys each kind of line carries, with their types, and those it may leave out. `test_playlog_lines.py` holds both
# to what the game writes.
NUMBER = (int, float)
FIELDS = {
    "dive": {"player": int, "crew": list, "minutes": NUMBER, "start_minutes": NUMBER, "seconds": int, "chassis": str,
             "parts": dict, "layer": int, "zone": str, "depth": int, "litres": NUMBER, "hull": dict, "ores": dict,
             "dollars": int, "carried": int, "result": str},
    "money": {"way": str, "parts": list, "account_change": int, "debt_change": int, "account": int, "debt": int},
    "loss": {"player": int, "minutes": NUMBER, "chassis": str, "parts": dict, "layer": int, "zone": str, "depth": int,
             "at_home": bool, "dollars_lost": int},
    "back": {"player": int, "minutes": NUMBER, "chassis": str, "layer": int, "zone": str, "at_home": bool,
             "outcome": str, "dollars": int, "after_minutes": NUMBER},
    "session": {"player": int, "start_minutes": NUMBER, "minutes": NUMBER, "layer": int, "zone": str, "account": int,
                "debt": int, "chassis": str, "parts": dict, "last": str},
    "pod": {"why": str, "chassis": str},
    "moved": {"in": dict, "out": dict},
    "start": {"stage": str, "crew": int, "model_minutes": int},
}
# Keys a kind has gained since it was first written, which an old log's lines lack.
ADDED = {"dive": {"in": dict, "out": dict, "beats": dict}}
# A charge no terminal action claimed names no player and no time.
OPTIONAL = {
    "dive": {"ended": str},
    "money": {"player": int, "minutes": NUMBER},
    "session": {"after_minutes": NUMBER},
}
# Kinds the game wrote once and writes no longer: an old log still reads.
RETIRED = {"purchase": {"kind": str, "what": str}}
PART = {"entry": str, "units": NUMBER, "dollars": int, "list": int}
UPGRADE = re.compile(r"^upgrade (\S+) (\d+): \$([\d,]+), (.*)$")
DIVE = re.compile(r"^dive (\S+): ([\d.]+) minutes, \d+ ores for (\$[\d,]*\d)")


def read(log: Path) -> tuple[list[dict], int, int]:
    """The lines of the log, oldest first, how many are broken and how many are of a kind this tool does not know."""
    lines: list[dict] = []
    skipped = unknown = 0
    for path in (Path(f"{log}.1"), log):
        if not path.is_file():
            continue
        for text in path.read_text(encoding="utf-8", errors="replace").splitlines():
            line = parse(text)
            if line is not None:
                lines.append(line)
            elif of_a_newer_kind(text):
                unknown += 1
            else:
                skipped += 1
    return lines, skipped, unknown


def decode(text: str) -> dict | None:
    try:
        line = json.loads(text)
    except ValueError:
        return None
    return line if isinstance(line, dict) and line.get("v") == VERSION else None


def parse(text: str) -> dict | None:
    line = decode(text)
    if line is None:
        return None
    kind = str(line.get("type"))
    fields = FIELDS.get(kind, RETIRED.get(kind))
    if kind == "money" and not all(
            isinstance(part, dict) and all(isinstance(part.get(name), want) for name, want in PART.items())
            for part in line.get("parts") or []):
        return None
    if fields is None or any(not isinstance(line.get(name), kind) for name, kind in fields.items()):
        return None
    if any(name in line and not isinstance(line[name], kind)
           for name, kind in (OPTIONAL.get(line["type"], {}) | ADDED.get(line["type"], {})).items()):
        return None
    return line


def of_a_newer_kind(text: str) -> bool:
    line = decode(text)
    return line is not None and isinstance(line.get("type"), str) and line["type"] not in FIELDS.keys() | RETIRED.keys()


def model(snapshot: Path) -> tuple[dict[str, str], dict[str, str], dict[tuple[str, int], int]]:
    """The model's figures by part (`drill_1`) and by zone, and the price of each tier of each part, all empty when
    there is no snapshot."""
    upgrades: dict[str, str] = {}
    prices: dict[tuple[str, int], int] = {}
    dives: dict[str, str] = {}
    if snapshot.is_file():
        for text in snapshot.read_text(encoding="utf-8").splitlines():
            if found := UPGRADE.match(text):
                times = [part for part in found[4].split(", ") if not part.startswith("straight down")]
                prices[(found[1], int(found[2]))] = int(found[3].replace(",", ""))
                upgrades[f"{found[1]}_{found[2]}"] = re.sub(r" \([^)]*\)", "", ", ".join(times))
            elif found := DIVE.match(text):
                dives[found[1]] = f"{found[2]} min, {found[3]}"
    return upgrades, dives, prices


def beside(figure: str | None) -> str:
    return f" | model: {figure}" if figure else ""


def count(number: int, noun: str, plural: str | None = None) -> str:
    return f"{number} {noun if number == 1 else plural or noun + 's'}"


def by_player(lines: list[dict]) -> list[tuple[str, list[dict]]]:
    """The lines of each player, then of the crew, which is all of them."""
    players = sorted({line["player"] for line in lines})
    return [(f"player {player}", [line for line in lines if line["player"] == player]) for player in players] + [
        ("crew", lines)]


def by_zone(dives: list[dict]) -> list[tuple[str, list[dict]]]:
    zones = sorted({d["zone"] for d in dives})
    return [(zone, [d for d in dives if d["zone"] == zone]) for zone in zones]


def purchases(lines: list[dict]) -> list[dict]:
    """The lines with each part a player bought as a `purchase` line, which is how an old log says it."""
    found: list[dict] = []
    for line in lines:
        found.append(line)
        if line["type"] == "money" and "player" in line:
            found += [{"type": "purchase", "kind": "part", "what": part["entry"].removeprefix("part/"),
                       "player": line["player"], "minutes": line["minutes"]}
                      for part in line["parts"] if part["entry"].startswith("part/")]
    return found


def money_lines(lines: list[dict]) -> list[str]:
    """Money in and out by entry of the economy, beside what the entry is registered at, which the model reads."""
    totals: dict[tuple[str, str], list] = {}
    for line in lines:
        if line["type"] != "money":
            continue
        way = line["way"]
        for part in line["parts"]:
            total = totals.setdefault((way, part["entry"]), [0, 0.0, 0, part["list"]])
            total[0] += 1
            total[1] += part["units"]
            total[2] += part["dollars"]
            total[3] = part["list"]
    out = ["## Money, by entry"]
    if not totals:
        return [*out, "no money line"]
    for (way, entry), (times, units, paid, listed) in sorted(totals.items()):
        # An operator's amount is its own list price, which says nothing.
        figure = ", put in by hand" if entry.startswith("operator/") else f" | model: ${listed:,} each"
        out.append(f"{way} {entry}: {count(times, 'time')}, {units:g} units, ${paid:,}{figure}")
    for way in ("in", "out", "refund"):
        out.append(f"{way}: ${sum(total[2] for (of, _), total in totals.items() if of == way):,}")
    return out


def upgrade_lines(lines: list[dict], figures: dict[str, str], ahead: float) -> list[str]:
    """`ahead` is how many of the model's minutes lie before the world's own beginning."""
    started: dict[int, float] = {}
    for line in lines:
        if line["type"] == "dive":
            started[line["player"]] = min(line["start_minutes"], started.get(line["player"], line["start_minutes"]))
    bought: dict[str, dict[int, float]] = defaultdict(dict)
    for line in lines:
        if line["type"] == "purchase" and line["kind"] == "part" and line["player"] in started:
            bought[line["what"]].setdefault(
                line["player"], ahead + max(0.0, line["minutes"] - started[line["player"]]))
    out = ["## Minutes to each upgrade, from the first dive"]
    for part, times in sorted(bought.items(), key=lambda item: min(item[1].values())):
        each = ", ".join(f"player {player} at {at:.1f} min" for player, at in sorted(times.items()))
        crew = f"; crew first {min(times.values()):.1f}, all {max(times.values()):.1f}" if len(times) > 1 else ""
        out.append(f"{part}: {each}{crew}{beside(figures.get(part))}")
    return out


def between_lines(lines: list[dict]) -> list[str]:
    """Dives before each part bought: a player's own, and the crew's by everyone's between any two buys."""
    since: Counter = Counter()
    gaps: dict[str, list[int]] = defaultdict(list)
    # The log is in the order things happened, which is the only order two players' clocks share.
    for line in lines:
        if line["type"] == "dive":
            since[f"player {line['player']}"] += 1
            since["crew"] += 1
        elif line["type"] == "purchase" and line["kind"] == "part":
            for who in (f"player {line['player']}", "crew"):
                gaps[who].append(since.pop(who, 0))
    each = "; ".join(f"{who}: {', '.join(map(str, found))}" for who, found in sorted(
        gaps.items(), key=lambda item: (item[0] == "crew", item[0])))
    return [f"dives between part purchases: {each or 'no part bought'}"]


def dive_lines(dives: list[dict], figures: dict[str, str]) -> list[str]:
    out = ["## Dives"]
    for name, found in by_player(dives):
        results = Counter(d["result"] for d in found)
        ended = Counter(d["ended"] for d in found if "ended" in d)
        out.append(f"{name}: {count(len(found), 'dive')}; ended: {tally(ended)}; result: {tally(results)}")
    for zone, found in by_zone(dives):
        minutes = sum(d["seconds"] for d in found) / 60 / len(found)
        sales = [d["dollars"] - d["carried"] for d in found if d["result"] == "sale"]
        earned = f", ${sum(sales) / len(sales):,.0f} a sale" if sales else ""
        out.append(f"{zone}: {count(len(found), 'dive')}, {minutes:.1f} min{earned}{beside(figures.get(zone))}")
    return out


def tally(found: Counter) -> str:
    return ", ".join(f"{name} {times}" for name, times in sorted(found.items())) or "none"


def causes(dives: list[dict]) -> str:
    lost: Counter = Counter()
    for dive in dives:
        lost.update(dive["hull"])
    return ", ".join(f"{cause} {amount:.0f}" for cause, amount in lost.most_common()) or "none"


def beat_lines(dives: list[dict]) -> list[str]:
    """How many of the beats of layer 7 a drill met were missed: the balance model's `beats_missed`, by breach brace."""
    met: dict[int, Counter] = {}
    for dive in dives:
        if dive.get("beats"):
            met.setdefault(dive["parts"].get("brace", 0), Counter()).update(dive["beats"])
    out = ["## Beats of the bone"]
    for brace, beats in sorted(met.items()):
        share = beats["jarred"] / beats.total()
        out.append(f"brace {brace}: {beats['jarred']} of {beats.total()} beats missed, {share:.0%}")
    return out if met else [*out, "none met"]


def hull_lines(dives: list[dict]) -> list[str]:
    out = ["## Hull lost, by cause"]
    out += [f"{name}: {causes(found)}" for name, found in by_player(dives)]
    out += [f"{zone}: {causes(found)}" for zone, found in by_zone(dives)]
    return out


def loss_lines(lines: list[dict], dives: list[dict]) -> list[str]:
    out = ["## Losses and the way back"]
    backs = [line for line in lines if line["type"] == "back"]
    totals: dict[int, list[float]] = {}
    for back in backs:
        own = [d for d in dives if d["player"] == back["player"]]
        seconds = sum(d["seconds"] for d in own)
        dollars = sum(d["dollars"] for d in own)
        digging = back["dollars"] / (dollars / seconds * 60) if dollars and seconds else 0.0
        total = totals.setdefault(back["player"], [0.0, 0.0])
        total[0] += back["after_minutes"]
        total[1] += digging
        price = f" ({digging:.1f} min of digging)" if dollars and seconds else ""
        out.append(f"player {back['player']}, {back['chassis']} in {back['zone'] or 'the surface'}: "
                   f"{back['outcome']}, ${back['dollars']:,}{price}, {back['after_minutes']:.1f} min to the next dive")
    for player, (away, digging) in sorted(totals.items()):
        out.append(f"player {player}: {away:.1f} min to dive again, {digging:.1f} min of digging paid")
    if totals:
        away, digging = (sum(column) for column in zip(*totals.values()))
        out.append(f"crew: {away:.1f} min to dive again, {digging:.1f} min of digging paid")
    lost = Counter(line["player"] for line in lines if line["type"] == "loss")
    lost.subtract(Counter(back["player"] for back in backs))
    for player, number in sorted(lost.items()):
        if number > 0:
            out.append(f"player {player}: {count(number, 'loss', 'losses')} with no dive since")
    return out


def pod_lines(lines: list[dict]) -> list[str]:
    """What happened to pods: made, removed, wrecked and brought back."""
    pods = Counter((line["chassis"], line["why"]) for line in lines if line["type"] == "pod")
    found = sorted({chassis for chassis, _ in pods})
    each = [f"{chassis}: {tally(Counter({why: n for (of, why), n in pods.items() if of == chassis}))}" for chassis in found]
    return ["## Pods", *(each or ["no pod line"])]


def ore_lines(lines: list[dict]) -> list[str]:
    """Ore mined, sold, dumped and lost to a wreck in each layer's dives, and every other way it left a hold."""
    layers: dict[int, Counter] = defaultdict(Counter)
    outside: Counter = Counter()
    gained: Counter = Counter()
    for line in lines:
        if line["type"] == "moved":
            for key, number in line["in"].items():
                gained[key.split("/")[0]] += number
            outside.update({key.split("/")[0]: number for key, number in line["out"].items()})
        elif line["type"] == "dive" and "in" in line:
            found = layers[line["layer"]]
            for key, number in line["in"].items():
                if key.startswith("mined/"):
                    found["mined"] += number
            for key, number in line["out"].items():
                found[key.split("/")[0]] += number
            if line["result"] == "wreck":
                found["lost"] += sum(line["ores"].values())
    out = ["## Ore, by layer"]
    for layer, found in sorted(layers.items()):
        others = Counter({why: n for why, n in found.items() if why not in ("mined", "sold", "dumped", "lost")})
        also = f"; also out: {tally(others)}" if others else ""
        out.append(f"layer {layer}: mined {found['mined']}, sold {found['sold']}, dumped {found['dumped']}, "
                   f"lost {found['lost']}{also}")
    if gained:
        out.append(f"into a hold outside dives: {tally(gained)}")
    if outside:
        out.append(f"out of a hold outside dives: {tally(outside)}")
    if len(out) == 1:
        return [*out, "no dive says what moved"]
    return [*out, "a strongbox is not counted: ore put in one reads as out by_hand"]


def cannot_buy(session: dict, prices: dict[tuple[str, int], int]) -> bool:
    fitted = session["parts"]
    tracks = {track for track, _ in prices}
    next_tiers = [prices[key] for track in tracks if (key := (track, fitted.get(track, 0) + 1)) in prices]
    return not next_tiers or session["account"] < min(next_tiers)


def came_before(session: dict) -> str:
    if session["last"] == "none":
        return "left with nothing before"
    return f"left {session.get('after_minutes', 0):.1f} min after a {session['last']}"


def session_lines(lines: list[dict], prices: dict[tuple[str, int], int]) -> list[str]:
    out = ["## Sessions, and what came before each player left"]
    # A crash can have a stay written twice: the last says it.
    sessions = list({(s["player"], s["start_minutes"]): s for s in lines if s["type"] == "session"}.values())
    players = {line["player"] for line in lines if "player" in line}
    out.append(f"{count(len(players), 'player')}: a hint, not proof")
    if not sessions:
        return [*out, "no session line"]
    for found in sessions:
        broke = "; nothing they could buy" if prices and cannot_buy(found, prices) else ""
        out.append(f"player {found['player']}: session of {found['minutes'] - found['start_minutes']:.1f} min, "
                   f"{came_before(found)}{broke}")
    for player in sorted({s["player"] for s in sessions}):
        own = [s for s in sessions if s["player"] == player]
        minutes = sum(s["minutes"] - s["start_minutes"] for s in own)
        out.append(f"player {player}: {count(len(own), 'session')}, {minutes:.1f} min")
    out.append(f"last before leaving: {tally(Counter(s['last'] for s in sessions))}")
    total = count(len(sessions), "session")
    out.append(f"left after a loss: {sum(s['last'] == 'loss' for s in sessions)} of {total}")
    if prices:
        out.append(f"left with nothing they could buy: {sum(cannot_buy(s, prices) for s in sessions)} of {total}")
    return out


def report(log: Path, snapshot: Path) -> str:
    lines, skipped, unknown = read(log)
    upgrades, zones, prices = model(snapshot)
    bought = purchases(lines)
    dives = [line for line in lines if line["type"] == "dive"]
    newer = f", and {unknown} of a kind it does not know" if unknown else ""
    out = [f"{count(len(lines), 'line')} read, skipped {count(skipped, 'line')}{newer}"]
    start = next((line for line in lines if line["type"] == "start"), None)
    ahead = start["model_minutes"] if start else 0.0
    if start:
        out.append(f"started at {start['stage']} by a crew of {start['crew']}: every minute below counts from the model's"
                   f" minute {ahead:.0f}, and nobody's first quarter hour is in here")
    elif Path(f"{log}.1").is_file():
        # The game keeps two files, so the first lines of a long log are gone, a `start` line among them.
        out.append("the log was rotated and has no start line: if this world was started late, its minutes below are"
                   " too low, and they count from the first dive still in the log")
    for part in (upgrade_lines(bought, upgrades, ahead), between_lines(bought), dive_lines(dives, zones), hull_lines(dives),
                 beat_lines(dives), loss_lines(lines, dives), money_lines(lines), ore_lines(lines), pod_lines(lines),
                 session_lines(lines, prices)):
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
