"""The shard partitions CI computes, mirrored from gradle/gametest.gradle.kts (`GametestScan.shardOf`, `campaignUnits` and the scan's
class lists), so a tool or test can say how loaded each CI job is without running Gradle: ci_affected.py sizes the PR tier's shard
counts with it, and test_ci_budget.py checks the full tier's. The Gradle selection itself is tested in client_filter_gate_check.py
and server_shard_gate_check.py, which also check that this mirror picks the same shards on the real tree."""
import re
from dataclasses import dataclass
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
# Mirrors GametestScan's, whose comment says why this figure.
DEFAULT_CLIENT_WEIGHT = 60
DEFAULT_SERVER_WEIGHT = 6

LITERALS_AND_COMMENTS = re.compile(
    r"\"\"\"(?:\\.|.)*?\"\"\"|\"(?:\\.|[^\"\\\n])*\"|'(?:\\.|[^'\\\n])*'|/\*.*?\*/|//[^\n]*", re.S
)
_CLIENT_SIDE = re.compile(r"\bimplements\s+[^{]*\bFabricClientGameTest\b|\bextends\s+EvidenceScenario\b")
_ABSTRACT = re.compile(r"\babstract\s+class\s")
_GAME_TEST = re.compile(r"@GameTest\b")
_ENVIRONMENT_NAME = re.compile(r"""\bString\s+(\w+)\s*=\s*"deepcharter-test:campaign_""")
_ENVIRONMENT_USE = re.compile(r"\bCampaignEnvironments\s*\.\s*(\w+)")


def parse_weights(path: Path) -> dict[str, int]:
    weights = {}
    for raw in path.read_text().splitlines():
        line = raw.split("#")[0].strip()
        if line:
            name, seconds = line.split()
            weights[name] = int(seconds)
    return weights


# What ends a line that a landing measured from too few runs (tools/landing_weights.py), with the batches that went in, or one that a PR
# brought as a guess.
FIRST_GUESS = "# first guess, no batch yet"
_MARK = re.compile(rf"(?:# measured in batches((?: #\d+)+)|{FIRST_GUESS})\s*$")


def provisional(path: Path) -> dict[str, list[int]]:
    """The classes whose line no full count of runs bears out yet, with the batches that went in: none for a first guess."""
    return {
        line.split()[0]: [int(n) for n in (mark[1] or "").replace("#", "").split()]
        for line in path.read_text().splitlines()
        if (mark := _MARK.search(line)) and not line.startswith("#")
    }


def settled_weights(path: Path) -> dict[str, int]:
    """The weights without the provisional lines, whose classes count as the default as they did before the line."""
    marked = provisional(path)
    return {name: seconds for name, seconds in parse_weights(path).items() if name not in marked}


SCENARIO_CLIENT_WEIGHT = 1


def weight_of(name: str, weights: dict[str, int], default: int) -> int:
    simple = name.rsplit(".", 1)[-1]
    fallback = SCENARIO_CLIENT_WEIGHT if simple.endswith("Scenario") else default
    return weights.get(name, weights.get(simple, fallback))


def scan(root: Path = REPO) -> tuple[list[str], list[str], dict[str, set[str]]]:
    """(server classes, client classes, server class to the campaign environments it names), fully qualified."""
    java = root / "src/gametest/java"
    files = sorted(java.rglob("*.java"))
    environments = {
        m[1] for f in files if f.name == "CampaignEnvironments.java" for m in _ENVIRONMENT_NAME.finditer(f.read_text())
    }
    server, client, named = [], [], {}
    for source in files:
        name = ".".join(source.relative_to(java).with_suffix("").parts)
        text = LITERALS_AND_COMMENTS.sub(lambda m: " " if m[0].startswith("/") else '""', source.read_text())
        if _ABSTRACT.search(text):
            continue
        if _GAME_TEST.search(text) and not _CLIENT_SIDE.search(text):
            server.append(name)
            named[name] = {m[1] for m in _ENVIRONMENT_USE.finditer(text) if m[1] in environments}
        elif _CLIENT_SIDE.search(text):
            client.append(name)
    return server, client, named


def campaign_units(classes: list[str], environments: dict[str, set[str]]) -> list[list[str]]:
    """Classes that run a test in the same campaign environment form one unit, transitively; any other class is a unit of its own."""
    units: list[tuple[set[str], list[str]]] = []
    for name in sorted(classes):
        named = environments.get(name, set())
        joined = [u for u in units if u[0] & named]
        units = [u for u in units if u not in joined]
        units.append((named | {e for u in joined for e in u[0]}, [c for u in joined for c in u[1]] + [name]))
    return [sorted(u[1]) for u in units]


def shards(
    units: list[list[str]], count: int, weights: dict[str, int], default: int, max_unit: float = float("inf")
) -> list[list[str]]:
    """Longest-processing-time-first, as shardOf: the heaviest unit onto the lightest shard, ties by first class name. A unit heavier
    than `max_unit` seconds is broken into its classes first."""

    def weight(unit: list[str]) -> int:
        return sum(weight_of(c, weights, default) for c in unit)

    parts = [p for u in units for p in ([[c] for c in u] if len(u) > 1 and weight(u) > max_unit else [u])]
    loads = [0] * count
    out: list[list[str]] = [[] for _ in range(count)]
    for unit in sorted((sorted(u) for u in parts), key=lambda u: (-weight(u), u[0])):
        target = loads.index(min(loads))
        loads[target] += weight(unit)
        out[target].extend(unit)
    return out


def loads(parts: list[list[str]], weights: dict[str, int], default: int) -> list[int]:
    return [sum(weight_of(c, weights, default) for c in part) for part in parts]


def budgets(root: Path = REPO) -> dict[str, float]:
    """gradle/ci-budget.txt: `<name> <number>` lines."""
    found = {}
    for raw in (root / "gradle/ci-budget.txt").read_text().splitlines():
        line = raw.split("#")[0].strip()
        if line:
            name, number = line.split()
            found[name] = float(number)
    return found


@dataclass(frozen=True)
class Suite:
    """Where a suite's shard count, weights and budget are written, and how its jobs are named."""

    name: str
    workflow: str
    count_name: str
    job: str  # each shard's check run is `<job> <i>`
    default: int

    @property
    def weights_file(self) -> str:
        return f"gradle/{self.name}-test-weights.txt"

    @property
    def budget_name(self) -> str:
        return f"{self.name}-shard-seconds"


CLIENT = Suite("client", "client-tests.yml", "CLIENT_SHARDS", "client-gametest-shard", DEFAULT_CLIENT_WEIGHT)
SERVER = Suite("server", "ci.yml", "BUILD_SHARDS", "build-shard", DEFAULT_SERVER_WEIGHT)


def shard_count(suite: Suite, root: Path = REPO) -> int:
    """The suite's shard count, from its workflow."""
    match = re.search(rf"^\s+{suite.count_name}: (\d+)\s*$", (root / ".github/workflows" / suite.workflow).read_text(), re.M)
    if not match:
        raise ValueError(f"{suite.workflow} has no {suite.count_name}")
    return int(match[1])


def suite_loads(suite: Suite, count: int, classes: list[str], environments: dict[str, set[str]], weights: dict[str, int], limit: float) -> list[int]:
    """The seconds each of `count` shards of the suite holds, cut as Gradle cuts it, with `limit` seconds a shard."""
    if suite is CLIENT:
        parts = shards([[c] for c in classes], count, weights, suite.default)
    else:
        parts = shards(campaign_units(classes, environments), count, weights, suite.default, limit)
    return loads(parts, weights, suite.default)
