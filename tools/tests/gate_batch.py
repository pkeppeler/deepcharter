"""Runs every gate-check fixture tree through one Gradle invocation (checkGametestFixtures in gradle/gametest.gradle.kts).

Each *_gate_check.py module declares its fixtures as CASES; gate_checks.py gathers them, calls run once and publishes the outcome in
RESULTS, which the modules' tests assert on. The stub files and helpers more than one check builds its cases from live here too.
"""
import json
import subprocess
import sys
import tempfile
from collections.abc import Mapping
from dataclasses import dataclass, fields
from pathlib import Path
from typing import Literal

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))
import ci_shards  # noqa: E402

PACKAGE = "io/github/pkeppeler/deepcharter/test"
EXCHANGE = REPO / "build/gate-checks"
SERVER_TEST = """
public class FixtureTest {
    @GameTest
    public void passes(GameTestHelper helper) {
    }
}
"""
CLIENT_SCENARIO = """
public class FixtureScenario extends EvidenceScenario {
}
"""


def fixture(clean: Mapping[str, str], extra: Mapping[str, str], client_scenario: str = CLIENT_SCENARIO) -> dict[str, str]:
    """A case's tree: a passing server test and an evidence scenario, then the check's clean files and the case's own, which may replace any of them."""
    return {"FixtureTest.java": SERVER_TEST, "FixtureScenario.java": client_scenario, **clean, **extra}


def client_wait_source(class_line: str, statement: str) -> str:
    """A client-side class whose one method takes the test context and runs `statement`; the statement is on line 4."""
    return f"""
{class_line} {{
    void wait(ClientGameTestContext context) {{
        {statement}
    }}
}}
"""


@dataclass(frozen=True)
class Case:
    """One tree for the scan: `files` (relative to the test package) are written into a fresh tree, or a Path is scanned where it is.
    `gate` names a gate to run over the tree instead of the gametest entrypoint scan (`entity_query`, `reads_light`, `fixed_pos`, `record_holder`, `keep_clear`, `orphan_comment`, `keybind`, `vanilla_sound`, `null_marked`, `null_marked_roots`, `run_log`)."""
    files: Mapping[str, str | bytes] | Path
    client_tests: str | None
    gate: Literal["entity_query", "reads_light", "fixed_pos", "record_holder", "keep_clear", "orphan_comment", "keybind", "vanilla_sound", "null_marked", "null_marked_roots", "run_log"] | None = None
    client_shard: str | None = None
    client_weights: Mapping[str, int] | None = None
    server_filter: str | None = None
    server_shard: str | None = None
    server_weights: Mapping[str, int] | None = None
    # Seconds above which a campaign group is broken into its classes (gradle/ci-budget.txt's server-shard-seconds for the real tree).
    server_unit_limit: int | None = None
    # A tree of the entrypoint scan gets a generated test/support/TestSiteTable.java exempting each of its classes (replacing any table the case brings), so the fixed-site gate (#1182)
    # judges only the site_table fixtures; those say site_table=False where the table is part of the case.
    site_table: bool = True


def checked_in_weights(file_name: str) -> dict[str, int]:
    """gradle/<file_name>, a shard weight file, without the lines a landing has only marked: those change with no CI run, and one
    heavy class alone in its campaign environment would fail a real-tree case (#2780). Else the case is the one CI runs."""
    return ci_shards.settled_weights(REPO / "gradle" / file_name)


@dataclass(frozen=True)
class Result:
    ok: bool
    message: str
    server: tuple[str, ...]
    client: tuple[str, ...]


RESULTS: Mapping[str, Result] | None = None
READ: set[str] = set()
FIELDS = frozenset(field.name for field in fields(Result))


class Observed(Result):
    """A Result that records its case in READ on the first access to one of its fields, so fetching a case without asserting on it does not count."""

    def __init__(self, name: str, wrapped: Result):
        super().__init__(wrapped.ok, wrapped.message, wrapped.server, wrapped.client)
        object.__setattr__(self, "_name", name)

    def __getattribute__(self, attribute: str):
        if attribute in FIELDS:
            READ.add(object.__getattribute__(self, "_name"))
        return super().__getattribute__(attribute)


def result(name: str) -> Result:
    if RESULTS is None:
        raise RuntimeError("no gate-check results yet; run through tools/tests/gate_checks.py")
    return Observed(name, RESULTS[name])


def outcome(module: str, label: str) -> Result:
    """result() of the case `label` in the CASES of the gate-check module named `module`."""
    return result(f"{module}/{label}")


def unread_message(cases: Mapping[str, Case]) -> str | None:
    """Names each case whose result no assertion read: a fixture that is built and run but proves nothing."""
    unread = [name for name in cases if name not in READ]
    if not unread:
        return None
    lines = [f"  {name.partition('/')[0]}: {name.partition('/')[2]}" for name in unread]
    return "gate_checks: fixture cases no assertion reads (assert each, or delete it):\n" + "\n".join(lines)


def run(cases: Mapping[str, Case]) -> Mapping[str, Result]:
    with tempfile.TemporaryDirectory() as directory:
        work = Path(directory)
        manifest = []
        for index, (name, case) in enumerate(cases.items()):
            if isinstance(case.files, Path):
                root = case.files
            else:
                root = work / f"tree{index}"
                files = dict(case.files)
                if case.site_table and case.gate is None:
                    exempts = "".join(f'        exempt("{Path(relative).stem}", "a fixture of another gate");\n' for relative in files if relative != "support/TestSiteTable.java")
                    files["support/TestSiteTable.java"] = f"final class TestSiteTable {{\n    static void fill() {{\n{exempts}    }}\n}}\n"
                for relative, body in files.items():
                    path = root / PACKAGE / relative
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_bytes(body) if isinstance(body, bytes) else path.write_text(body)
            manifest.append({"name": name, "root": str(root), "clientTests": case.client_tests, "clientShard": case.client_shard, "clientWeights": case.client_weights, "serverFilter": case.server_filter, "serverShard": case.server_shard, "serverWeights": case.server_weights, "serverUnitLimit": case.server_unit_limit, "gate": case.gate})
        # Fixed paths: the properties are inputs of Gradle's configuration cache, so a new path each run would add a cache entry each run.
        cases_file = EXCHANGE / "cases.json"
        results_file = EXCHANGE / "results.json"
        EXCHANGE.mkdir(parents=True, exist_ok=True)
        results_file.unlink(missing_ok=True)
        cases_file.write_text(json.dumps(manifest))
        done = subprocess.run(
            ["./gradlew", "-q", "checkGametestFixtures", f"-PfixtureCases={cases_file}", f"-PfixtureResults={results_file}"],
            cwd=REPO, capture_output=True, text=True, check=False)
        if done.returncode != 0:
            raise RuntimeError(f"checkGametestFixtures failed:\n{done.stdout}{done.stderr}")
        results = {
            name: Result(entry["ok"], entry["message"], tuple(entry["server"]), tuple(entry["client"]))
            for name, entry in json.loads(results_file.read_text()).items()}
    missing = set(cases) - set(results)
    if missing:
        raise RuntimeError(f"checkGametestFixtures returned no result for {sorted(missing)}")
    return results
