"""Runs the gate checks: one Gradle invocation for the fixture trees of the source-text gates, and javac plus the gate itself for the test-only and constant-parameter gates.

Needs the repo's Gradle wrapper on JDK 25. Its name misses the test_*.py glob of the tool-tests job, which has no JDK 25; the build-checks CI
job and the pre-push hook run it. A failing check names itself: a failing test is <check>_gate_check.<Class>.<method>.
A passing run leaves the mod json in build/generated/gametest-resources untouched: the fixtures never reach the generation task.
A run also fails when a fixture case is never read by an assertion (gate_batch.unread_message).
Usage: tools/py tools/tests/gate_checks.py [--except] [room_carver] [world_data] [world_clock] [tick_wait] [drawn_wait] [light_wait] [reads_light] [await_budget] [await_expect] [light_settled] [arrived] [client_filter] [hud_toggle] [testonly] [enum_switch] [entity_query] [each_tick] [fixed_pos] [record_holder] [keep_clear] [orphan_comment] [keybind] [vanilla_sound] [null_marked] [force] [one_shot] [failure_copy] [campaign_environment] [constant_param] [sync_load] [server_shard] [site_table] [mirror_allow_list] [pod_door] [build_jobs] [log]   (no argument runs all; --except runs every check but the ones named, which CI uses to split the run in two)
"""
import importlib
import re
import subprocess
import sys
import unittest
from pathlib import Path

if sys.version_info < (3, 10):
    sys.exit(f"gate_checks: {sys.executable} is Python {sys.version.split()[0]}; the tools need 3.10 or newer. Run it through tools/py.")

CHECKS = ("room_carver", "world_data", "world_clock", "tick_wait", "drawn_wait", "light_wait", "reads_light", "await_budget", "await_expect", "light_settled", "arrived", "client_filter", "hud_toggle", "testonly", "enum_switch", "entity_query", "each_tick", "fixed_pos", "record_holder", "keep_clear", "orphan_comment", "keybind", "vanilla_sound", "null_marked", "force", "one_shot", "failure_copy", "campaign_environment", "constant_param", "sync_load", "server_shard", "site_table", "mirror_allow_list", "pod_door", "build_jobs", "log")
# The checks that call the `java` and `javac` found on PATH; the others go through Gradle, which finds its own JDK.
PATH_JDK_CHECKS = frozenset({"testonly", "enum_switch", "constant_param", "pod_door"})


def java_on_path() -> str:
    """What `java -version` prints; nothing when there is no `java` on PATH."""
    try:
        return subprocess.run(["java", "-version"], capture_output=True, text=True, check=False).stderr
    except FileNotFoundError:
        return ""


def main(selected: list[str]) -> int:
    inverted = selected[:1] == ["--except"]
    named = selected[1:] if inverted else selected
    unknown = [name for name in named if name not in CHECKS]
    if unknown:
        print(f"gate_checks: unknown check {unknown}; expected any of {list(CHECKS)}", file=sys.stderr)
        return 2
    if inverted:
        if not named:
            print("gate_checks: --except needs at least one check to leave out", file=sys.stderr)
            return 2
        selected = [name for name in CHECKS if name not in named]
    if PATH_JDK_CHECKS & set(selected or CHECKS):
        found = re.search(r'version "(\d+)', java_on_path())
        if found is None or int(found.group(1)) < 25:
            print(f"gate_checks: {sorted(PATH_JDK_CHECKS)} call `java` and `javac` from PATH, so this needs JDK 25 first on PATH "
                  f"(found version {found.group(1) if found else 'unknown'}). Gradle's own copy is under ~/.gradle/jdks.", file=sys.stderr)
            return 2
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    gate_batch = importlib.import_module("gate_batch")
    modules = [importlib.import_module(f"{name}_gate_check") for name in (selected or CHECKS)]
    cases = {f"{module.__name__}/{label}": case for module in modules for label, case in module.CASES.items()}
    print(f"gate_checks: {len(cases)} fixture trees from {len(modules)} checks, one Gradle run", file=sys.stderr)
    gate_batch.RESULTS = gate_batch.run(cases)
    loader = unittest.TestLoader()
    suite = unittest.TestSuite(loader.loadTestsFromModule(module) for module in modules)
    if not unittest.TextTestRunner(verbosity=1).run(suite).wasSuccessful():
        return 1
    unread = gate_batch.unread_message(cases)
    if unread:
        print(unread, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
