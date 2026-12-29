"""tools/ci_affected.py: which GameTest classes a pull request's changed paths can affect, and when CI runs the suites whole (ADR 0116,
ADR 0122).

The mapping is tested on a small fixture tree (every rule, and the conservative fall-backs), then on the real tree for what must hold
whatever the code is: a docs change runs no GameTest, a batch PR runs everything, a change to a test class runs that class, no game file is
silent, a tuning value reaches the readers of that value only, and a known PR (#1699) selects what it should."""
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
from collections.abc import Callable
from pathlib import Path
from unittest import mock

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))
import ci_affected as affected  # noqa: E402
import ci_reach  # noqa: E402
import git_env  # noqa: E402

PKG = "src/gametest/java/io/x/test"
MAIN = "src/main/java/io/x"
CLIENT = "src/client/java/io/x/client"
GAME_TEST = "@GameTest public void t()"
FILES = {
    # main: AlphaTest and DepthTest call Core's two methods; Mid calls Core.speed and MidTest calls Mid; Far calls Mid and FarTest calls
    # Far (two game classes from Core); Island is used only by the test helper Helper.
    f"{MAIN}/Core.java": "public class Core { public static int speed() { return 4; } public static int depth() { return 2; } }\n",
    f"{MAIN}/Mid.java": "public class Mid { public int run() { return Core.speed(); } }\n",
    f"{MAIN}/Far.java": "public class Far { public int go() { return new Mid().run(); } }\n",
    f"{MAIN}/Island.java": "public class Island { public void visit() { } }\n",
    f"{MAIN}/mixin/CoreMixin.java": "public class CoreMixin { void hook() { Core.depth(); } }\n",
    f"{MAIN}/DeepCharter.java": "public class DeepCharter { void onInitialize() { PodInit.init(); } }\n",
    f"{MAIN}/PodInit.java": "public class PodInit { static void init() { } }\n",
    f"{MAIN}/Hint.java": 'public class Hint { static void init() { } static String key() { return "deepcharter.pod.hint"; } }\n',
    f"{MAIN}/sound/Sounds.java": 'public enum Sounds { BEEP("ui.beep"), HUM("ui.hum"); Sounds(String id) { } }\n',
    f"{CLIENT}/Screen.java": 'public class Screen { int draw() { return new Mid().run(); } String sprite() { return "hud/fuel"; } }\n',
    f"{PKG}/support/Helper.java": "public class Helper { public static void island() { new Island().visit(); } }\n",
    f"{PKG}/support/Unused.java": "public class Unused {}\n",
    f"{PKG}/AlphaTest.java": f"public class AlphaTest {{ {GAME_TEST} {{ Core.speed(); }} }}\n",
    f"{PKG}/DepthTest.java": f"public class DepthTest {{ {GAME_TEST} {{ Core.depth(); }} }}\n",
    f"{PKG}/MidTest.java": f"public class MidTest {{ {GAME_TEST} {{ new Mid().run(); }} }}\n",
    f"{PKG}/FarTest.java": f"public class FarTest {{ {GAME_TEST} {{ new Far().go(); }} }}\n",
    f"{PKG}/BetaTest.java": f"public class BetaTest {{ {GAME_TEST} {{ Helper.island(); }} }}\n",
    f"{PKG}/HintTest.java": f'public class HintTest {{ {GAME_TEST} {{ String k = "deepcharter.pod.hint"; }} }}\n',
    f"{PKG}/SoundTest.java": f"public class SoundTest {{ {GAME_TEST} {{ Sounds s = Sounds.BEEP; }} }}\n",
    f"{PKG}/LangTest.java": f'public class LangTest {{ {GAME_TEST} {{ String f = "lang/en_us"; }} }}\n',
    f"{PKG}/OneClientTest.java": "public class OneClientTest implements FabricClientGameTest { void runTest() { new Screen().draw(); new Screen().sprite(); } }\n",
    f"{PKG}/TwoClientTest.java": "public class TwoClientTest implements FabricClientGameTest { void runTest() { Helper.island(); } }\n",
    f"{PKG}/ThreeClientTest.java": "public class ThreeClientTest implements FabricClientGameTest { }\n",
    f"{PKG}/evidence/OneScenario.java": "public class OneScenario extends EvidenceScenario { void run() { new Mid().run(); } }\n",
    "gradle/server-test-weights.txt": "".join(f"{n}Test 10\n" for n in ("Alpha", "Depth", "Mid", "Far", "Beta", "Hint", "Sound", "Lang")),
    "gradle/client-test-weights.txt": "OneClientTest 40\nTwoClientTest 40\nThreeClientTest 40\n",
    "gradle/ci-budget.txt": "server-shard-seconds 100\nclient-shard-seconds 100\nfallback-server-shards 1\nfallback-client-shards 1\nserver-wave-shards 16\nclient-wave-shards 34\n",
}
FULL = {"server": 16, "client": 34}


def plan(
    changed: list[str],
    head_ref: str = "1-slug",
    labels: tuple[str, ...] = (),
    files: dict[str, str] | None = None,
    old: dict[str, str | None] | None = None,
    log: Callable[[str], None] = lambda _line: None,
) -> dict[str, str]:
    """Plans on the fixture tree (plus `files`). With `old`, the base's copies of the changed paths are those (a path missing from it is
    unchanged, None is a new file); without it there is no base."""
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for name, text in {**FILES, **(files or {})}.items():
            path = root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)

        def texts(path: str) -> tuple[str | None, str | None]:
            new = (root / path).read_text() if (root / path).is_file() else None
            return (old[path] if path in old else new), new  # type: ignore[index, operator]

        return affected.plan(changed, head_ref, set(labels), FULL["server"], FULL["client"], root, texts if old is not None else None, log)


def with_marked(marked: dict[str, int], read: Callable[[Path], dict[str, int]]) -> Callable[[Path], dict[str, int]]:
    """`read` over the repo's weights file as a landing would leave it that measured these classes for the first time."""

    def reader(path: Path) -> dict[str, int]:
        kept = [line for line in path.read_text().splitlines() if line.split(" ")[0] not in marked]
        with tempfile.TemporaryDirectory() as directory:
            landed = Path(directory) / path.name
            landed.write_text("\n".join(kept + [f"{name} {seconds} # measured in batches #1" for name, seconds in marked.items()]) + "\n")
            return read(landed)

    return reader


def names(result: dict[str, str], suite: str) -> list[str]:
    return [n for n in result[f"{suite}-classes"].split(",") if n]


def reaches_nothing(result: dict[str, str]) -> bool:
    """True when a change reaches no test through the graph: the balance model, which every change to the game runs (ADR 0222), is no
    sign that a file is tested."""
    return result["server-full"] == "false" and set(names(result, "server")) <= {"BalanceModelTest", "EconomyBalanceTest", "EconomyTest"} and result["client-count"] == "0"


class MappingTest(unittest.TestCase):
    def test_a_change_runs_the_tests_that_call_what_it_touched(self):
        result = plan([f"{MAIN}/Core.java"], old={f"{MAIN}/Core.java": FILES[f"{MAIN}/Core.java"].replace("return 4", "return 5")})
        self.assertEqual(["AlphaTest", "MidTest"], names(result, "server"), "speed() changed: its caller, and the caller of Mid.run")
        self.assertEqual([], names(result, "client"), "Screen is a second game class from Core, so OneClientTest is out of reach")

    def test_without_a_base_a_change_is_the_whole_file(self):
        self.assertEqual(["AlphaTest", "DepthTest", "MidTest"], names(plan([f"{MAIN}/Core.java"]), "server"))

    def test_a_change_is_followed_through_one_game_class_and_any_test_helper(self):
        self.assertEqual(["FarTest", "MidTest"], names(plan([f"{MAIN}/Mid.java"]), "server"))
        self.assertEqual(["OneClientTest"], names(plan([f"{MAIN}/Mid.java"]), "client"))
        island = plan([f"{MAIN}/Island.java"])
        self.assertEqual(["BetaTest"], names(island, "server"), "Island reaches BetaTest through the helper, which costs no hop")
        self.assertEqual(["TwoClientTest"], names(island, "client"))

    def test_a_changed_test_class_runs_itself_only(self):
        self.assertEqual(["AlphaTest"], names(plan([f"{PKG}/AlphaTest.java"]), "server"))
        self.assertEqual(["ThreeClientTest"], names(plan([f"{PKG}/ThreeClientTest.java"]), "client"))

    def test_an_unused_support_class_runs_no_test(self):
        result = plan([f"{PKG}/support/Unused.java"])
        self.assertEqual(("0", "0"), (result["server-count"], result["client-count"]))

    def test_a_deleted_file_reaches_what_still_names_it(self):
        gone = {f"{MAIN}/Island.java": ""}
        with tempfile.TemporaryDirectory() as tmp:
            for name, text in FILES.items():
                if name in gone:
                    continue
                path = Path(tmp) / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text)
            result = affected.plan([f"{MAIN}/Island.java"], "1-x", set(), 15, 30, Path(tmp))
        self.assertEqual(["BetaTest"], names(result, "server"))

    def test_a_scenario_is_never_listed(self):
        self.assertNotIn("OneScenario", plan([f"{MAIN}/Mid.java"])["client-classes"])

    def test_a_package_info_change_runs_nothing(self):
        result = plan([f"{MAIN}/package-info.java"], files={f"{MAIN}/package-info.java": "package io.x;\n"})
        self.assertEqual(("0", "0"), (result["server-count"], result["client-count"]))

    def test_the_game_and_a_balance_file_always_run_the_balance_model(self):
        # ADR 0222: a value the graph does not follow to the model still moves the balance.
        files = {f"{PKG}/{n}.java": f"public class {n} {{ {GAME_TEST} {{ }} }}\n" for n in ("BalanceModelTest", "CaveOreSurveyTest", "EconomyBalanceTest", "EconomyTest")}
        for path in (f"{MAIN}/Island.java", "balance/snapshot.txt", "balance/limits.txt"):
            with self.subTest(path):
                result = names(plan([path], files=files), "server")
                self.assertIn("BalanceModelTest", result)
                self.assertIn("EconomyBalanceTest", result)
                self.assertIn("EconomyTest", result)
                self.assertNotIn("CaveOreSurveyTest", result)
        self.assertEqual(["BalanceModelTest", "CaveOreSurveyTest", "EconomyBalanceTest", "EconomyTest"], names(plan(["balance/cave-ore.txt"], files=files), "server"))
        for path in ("docs/design/a.md", f"{CLIENT}/Screen.java", f"{MAIN}/package-info.java"):
            with self.subTest(path):
                self.assertNotIn("BalanceModelTest", names(plan([path], files={**files, f"{MAIN}/package-info.java": "package io.x;\n"}), "server"))

    def test_docs_tools_weights_and_gates_run_no_game_test(self):
        for path in (
            "docs/design/a.md", "README.md", "tools/merge-pr.sh", ".claude/CLAUDE.md", "gradle/client-test-weights.txt", "gradle/client-overhead.txt",
            "gradle/ci-budget.txt", "gradle/keybind-gate.gradle.kts", "gradle/keybind-allowlist.txt", "gradle/literals.gradle.kts",
        ):
            with self.subTest(path):
                result = plan([path])
                self.assertEqual(("false", "false", "0", "0"), (result["server-full"], result["client-full"], result["server-count"], result["client-count"]))
                self.assertEqual("[]", result["server-matrix"])
        self.assertEqual("true", plan(["gradle/keybind-gate.gradle.kts"])["build-needed"], "a gate runs in check, which build-checks runs")

    def test_the_run_log_gate_and_its_list_run_both_suites_whole(self):
        for path in ("gradle/log-gate.gradle.kts", "gradle/log-gate-allow.txt"):
            with self.subTest(path):
                result = plan([path])
                self.assertEqual(("true", "true"), (result["server-full"], result["client-full"]))

    def test_the_count_is_the_fewest_shards_that_fit_the_budget_and_never_more_than_a_full_run(self):
        # Four server classes of 10 s fit one shard under a 100 s budget; under a 15 s budget they need four, capped at the full count.
        changed = [f"{PKG}/AlphaTest.java", f"{PKG}/DepthTest.java", f"{PKG}/MidTest.java", f"{PKG}/FarTest.java"]
        files = {"gradle/ci-budget.txt": "server-shard-seconds 15\nclient-shard-seconds 100\n", f"{PKG}/HeavyTest.java": f"public class HeavyTest {{ {GAME_TEST} {{ }} }}\n"}
        files["gradle/server-test-weights.txt"] = FILES["gradle/server-test-weights.txt"] + "HeavyTest 400\n"
        result = plan(changed, files=files)
        self.assertEqual(["AlphaTest", "DepthTest", "FarTest", "MidTest"], names(result, "server"))
        self.assertEqual("4", result["server-count"])
        with mock.patch.dict(FULL, {"server": 3}):
            self.assertEqual("3", plan(changed, files=files)["server-count"])

    def test_the_log_says_how_each_class_was_reached(self):
        lines: list[str] = []
        with tempfile.TemporaryDirectory() as tmp:
            for name, text in FILES.items():
                (Path(tmp) / name).parent.mkdir(parents=True, exist_ok=True)
                (Path(tmp) / name).write_text(text)
            affected.plan([f"{MAIN}/Mid.java"], "1-x", set(), 16, 34, Path(tmp), log=lines.append)
        self.assertIn("FarTest <- Far <- Mid", lines)


class SameNameTest(unittest.TestCase):
    """A changed game class always runs the tests of its name (#2174): one may reach it only through an event."""

    # The game calls Lamp.tick through what it registered: LampTest and LampClientTest name none of its members, LampTest only a link in
    # Javadoc. SizeTest calls size(), so a change that touches it reaches a test and owes no fall-back to the package's tests.
    LAMP = f"{MAIN}/Lamp.java"
    LAMP_TEXT = (
        "public class Lamp { static void init() { Events.TICK.register(Lamp::tick); } static void tick() { int lit = 1; } "
        "public static int size() { return 3; } record Glow(int level) { } }\n"
    )
    FILES = {
        LAMP: LAMP_TEXT,
        f"{MAIN}/Events.java": "public class Events { public static Events TICK; public void register(Runnable r) { } public void fire() { } }\n",
        f"{PKG}/SizeTest.java": f"public class SizeTest {{ {GAME_TEST} {{ Lamp.size(); }} }}\n",
        f"{PKG}/LampTest.java": f"/** {{@link Lamp}} */\npublic class LampTest {{ {GAME_TEST} {{ Events.TICK.fire(); }} }}\n",
        f"{PKG}/LampClientTest.java": "public class LampClientTest implements FabricClientGameTest { void runTest() { Events.TICK.fire(); } }\n",
        # Light ones, so that a selection of them stays under half a suite.
        "gradle/server-test-weights.txt": FILES["gradle/server-test-weights.txt"] + "LampTest 10\nSizeTest 10\n",
        "gradle/client-test-weights.txt": FILES["gradle/client-test-weights.txt"] + "LampClientTest 10\n",
    }

    def test_a_test_that_reaches_its_class_only_through_a_listener_runs(self):
        for old, new in (("lit = 1", "lit = 2"), ("int level", "long level")):
            with self.subTest(new):
                lines: list[str] = []
                before = self.LAMP_TEXT.replace(new, old).replace("return 3", "return 4")
                result = plan([self.LAMP], files=self.FILES, old={self.LAMP: before}, log=lines.append)
                self.assertEqual("", result["why-full"], "no fall-back: the change reaches SizeTest")
                self.assertIn("LampTest", names(result, "server"))
                self.assertIn("LampClientTest", names(result, "client"))
                self.assertIn("LampTest (same name as a changed class)", lines)
                self.assertIn("LampClientTest (same name as a changed class)", lines)

    def test_a_client_class_runs_the_server_and_the_client_test_of_its_name(self):
        lamp = f"{CLIENT}/Lamp.java"
        files = {**self.FILES, lamp: "public class Lamp { void draw() { } }\n"}
        del files[self.LAMP]
        result = plan([lamp], files=files)
        self.assertIn("LampTest", names(result, "server"))
        self.assertIn("LampClientTest", names(result, "client"))

    def test_a_change_of_comments_alone_picks_nothing_by_name(self):
        lines: list[str] = []
        plan([self.LAMP], files=self.FILES, old={self.LAMP: "// was\n" + self.LAMP_TEXT}, log=lines.append)
        self.assertEqual([], [line for line in lines if "same name" in line])

    def test_a_deleted_class_and_test_code_pick_nothing_by_name(self):
        files = {name: text for name, text in self.FILES.items() if name != self.LAMP}
        lines: list[str] = []
        result = plan([self.LAMP], files=files, log=lines.append)
        self.assertNotIn("LampTest", names(result, "server"))
        helper = f"{PKG}/support/Lamp.java"
        plan([helper], files={**files, helper: "public class Lamp { }\n"}, log=lines.append)
        self.assertEqual([], [line for line in lines if "same name" in line])

    def test_the_output_and_the_log_do_not_depend_on_the_hash_seed(self):
        # Several files between Core and the test: which one a chain names, and the seeds of a deleted file, come from sets.
        users = [f"User{i}" for i in range(8)]
        files = {f"{MAIN}/{u}.java": f"public class {u} {{ int u() {{ return Core.speed() + Gone.x(); }} }}\n" for u in users}
        files[f"{PKG}/ManyTest.java"] = f"public class ManyTest {{ {GAME_TEST} {{ {' '.join(f'new {u}().u();' for u in users)} }} }}\n"
        # One sound file that several events play, each named by a class of its own.
        events = [f"e{i}" for i in range(6)]
        assets = "src/main/resources/assets/deepcharter"
        files[f"{assets}/sounds.json"] = json.dumps({e: {"sounds": ["deepcharter:x/y"]} for e in events})
        files.update({f"{MAIN}/Ev{e}.java": f'public class Ev{e} {{ String id() {{ return "{e}"; }} }}\n' for e in events})
        files[f"{PKG}/RingTest.java"] = f"public class RingTest {{ {GAME_TEST} {{ {' '.join(f'new Ev{e}().id();' for e in events)} }} }}\n"
        # One key several tests name, and one file that names several others.
        keys = [f"K{i}Test" for i in range(8)]
        files[f"{MAIN}/Keys.java"] = 'public class Keys { String k() { return "deepcharter.many.key"; } }\n'
        files.update({f"{PKG}/{k}.java": f'public class {k} {{ {GAME_TEST} {{ String k = "deepcharter.many.key"; }} }}\n' for k in keys})
        files[f"{MAIN}/Wire.java"] = f"public class Wire {{ void w() {{ {' '.join(f'new {u}();' for u in users)} }} }}\n"
        script = (
            "import sys; from pathlib import Path; sys.path.insert(0, sys.argv[1]); import ci_affected as a\n"
            "for changed in (['{m}/Core.java'], ['{m}/Gone.java'], ['{s}/x/y.ogg']):\n"
            "    print(a.plan(changed, '1-x', set(), 16, 34, Path(sys.argv[2]), log=print))\n"
            # The order in which the walk offers a key's tests, and the order of the files changed lines name.
            "g = a.reach.graph(Path(sys.argv[2]), frozenset('{p}/' + k + '.java' for k in {k}))\n"
            "via = {{}}\n"
            "g.reach({{'{m}/Keys.java': frozenset(['k'])}}, via)\n"
            "print(list(via))\n"
            "print(list(g.changed_line_targets('{m}/Wire.java', None, (Path(sys.argv[2]) / '{m}/Wire.java').read_text())))\n"
        ).format(m=MAIN, s=f"{assets}/sounds", p=PKG, k=keys)
        with tempfile.TemporaryDirectory() as tmp:
            for name, text in {**FILES, **files}.items():
                (Path(tmp) / name).parent.mkdir(parents=True, exist_ok=True)
                (Path(tmp) / name).write_text(text)
            outputs = {
                subprocess.run(
                    [sys.executable, "-c", script, str(REPO / "tools"), tmp],
                    env={**os.environ, "PYTHONHASHSEED": str(seed)}, capture_output=True, text=True, check=True,
                ).stdout
                for seed in range(6)
            }
        self.assertEqual(1, len(outputs), "\n---\n".join(sorted(outputs)))


def later_start(name: str, stage: str, crew: str) -> tuple[str, str]:
    return (
        f"{PKG}/LaterStart{name}ClientTest.java",
        f"public class LaterStart{name}ClientTest implements FabricClientGameTest {{ LaterStart{name}ClientTest() {{ super(Stage.{stage}, {crew}); }} }}\n",
    )


class WalkedTest(unittest.TestCase):
    """A test that walks what changed without naming it (#2735)."""

    DRILL = "src/main/java/io/github/pkeppeler/deepcharter/pod/PodDrill.java"
    BAG = f"{CLIENT}/BagScreen.java"
    STARTS = dict(
        later_start(name, stage, crew)
        for name, stage, crew in (
            ("LowSolo", "LOW", "1"), ("LowCrew", "LOW", "4"), ("DeepSolo", "DEEP", "1"), ("DeepCrew", "DEEP", "StageKits.CREW"),
        )
    )
    FILES = {
        DRILL: "public class PodDrill { int cut() { return 1; } }\n",
        BAG: "public class BagScreen extends CrtMenuScreen<BagMenu> { int rows() { return 1; } }\n",
        affected._STAGE_FILE: 'public enum Stage {\n    LOW("low", 3, false),\n    DEEP("deep", 4, true);\n}\n',
        **STARTS,
        # So that the drill's change reaches a test, and no fall-back picks among these.
        f"{PKG}/PodDrillTest.java": f"public class PodDrillTest {{ {GAME_TEST} {{ new PodDrill().cut(); }} }}\n",
        f"{PKG}/ScreenLayoutClientTest.java": "public class ScreenLayoutClientTest implements FabricClientGameTest { }\n",
        "gradle/client-test-weights.txt": FILES["gradle/client-test-weights.txt"]
        + "".join(f"{Path(path).stem} 1\n" for path in STARTS) + "ScreenLayoutClientTest 1\n",
    }
    PICKED = {"LaterStartLowCrewClientTest", "LaterStartDeepSoloClientTest"}
    ALL = {Path(path).stem for path in STARTS} | {"ScreenLayoutClientTest"}

    def run_plan(self, path: str, old: str) -> set[str]:
        return set(names(plan([path], files=self.FILES, old={path: old}), "client")) & self.ALL

    def test_a_pod_move_over_a_hole_runs_one_later_start_a_stage(self):
        self.assertEqual(self.PICKED, self.run_plan(self.DRILL, self.FILES[self.DRILL].replace("1", "2")))

    def test_a_container_screen_runs_the_layout_walk(self):
        self.assertEqual({"ScreenLayoutClientTest"}, self.run_plan(self.BAG, self.FILES[self.BAG].replace("1", "2")))

    def test_comments_alone_run_neither(self):
        for path in (self.DRILL, self.BAG):
            with self.subTest(path):
                self.assertEqual(set(), self.run_plan(path, "// was\n" + self.FILES[path]))

    def test_every_stage_of_the_game_has_one_later_start(self):
        _, client, _ = affected.scanned(REPO)
        stages = dict(affected._STAGE.findall((REPO / affected._STAGE_FILE).read_text()))
        self.assertEqual(set(stages), set(affected.later_starts(REPO, client)), "a stage with no later-start class a push runs")
        stage_file = (REPO / affected._STAGE_FILE).read_text()
        self.assertEqual(set(re.findall(r'^    ([A-Z0-9_]+)\("', stage_file, re.M)), set(stages), "a Stage that _STAGE cannot read")
        for name in client:
            source = (REPO / "src/gametest/java" / f"{name.replace('.', '/')}.java").read_text()
            if re.search(r"\bextends\s+LaterStartCases\b", source):
                # One it cannot read is dropped from its stage's choice in silence.
                self.assertRegex(source, affected._STARTS, f"{name}: _STARTS cannot read its super(...)")
        cases = (REPO / "src/gametest/java/io/github/pkeppeler/deepcharter/test/LaterStartCases.java").read_text()
        self.assertIn(f"stage.layer() >= {affected._WIDE_DROP_LAYER} && crew == 1", cases, "the wide pod's drop moved: see _WIDE_DROP_LAYER")

    def test_what_a_pod_file_runs_fits_one_wave_of_client_jobs(self):
        wave = int(affected.shards.budgets(REPO)["client-wave-shards"])
        # Over the wave before #2735, at 11: its change reaches every later start by name. The room is for a new stage's classes or a
        # weight refresh, so that neither fails an unrelated PR. Layer 6's two classes (#2717) took it from 12 to 14: still two waves.
        over = {"PodMovement": 14}
        for path in affected._POD_OVER_HOLE:
            with self.subTest(path):
                self.assertTrue((REPO / path).is_file(), f"{path}: moved or renamed, so name its new place in _POD_OVER_HOLE")
                self.assertLessEqual(self.client_jobs(path, affected.shards.settled_weights), over.get(Path(path).stem, wave))

    def client_jobs(self, path: str, read_weights: Callable[[Path], dict[str, int]]) -> int:
        return int(affected.plan([path], "1-x", set(), 16, 34, REPO, read_weights=read_weights)["client-count"])

    def test_marked_lines_that_would_not_fit_the_wave_leave_it_alone(self):
        path = affected._POD_OVER_HOLE[0]
        marked = {c.rsplit(".", 1)[-1]: 100 for c in affected.scanned(REPO)[1] if not c.endswith("Scenario")}
        self.assertGreater(self.client_jobs(path, with_marked(marked, affected.shards.parse_weights)), int(affected.shards.budgets(REPO)["client-wave-shards"]))
        # Without a line each counts as the default, as it did before a landing measured it.
        unlisted = self.client_jobs(path, lambda file: {n: s for n, s in affected.shards.parse_weights(file).items() if n not in marked})
        self.assertEqual(unlisted, self.client_jobs(path, with_marked(marked, affected.shards.settled_weights)))

    def test_the_container_rule_reads_the_real_screen_and_menu(self):
        _, client, _ = affected.scanned(REPO)
        self.assertIn(affected._CONTAINER_TEST, {c.rsplit(".", 1)[-1] for c in client})
        for name in ("client/java/io/github/pkeppeler/deepcharter/client/pod/PodScreen", "main/java/io/github/pkeppeler/deepcharter/pod/PodMenu"):
            self.assertRegex((REPO / f"src/{name}.java").read_text(), affected._CONTAINER, f"{name} no longer reads as a container")


class ClientCompileTest(unittest.TestCase):
    """client-compile (#1788, ADR 0128): a change to the Java any client shard compiles misses the build cache in every shard that compiles
    for itself, so those shards take the compile job's output instead; a change that leaves every source set cached does not wait for it."""

    def test_a_change_to_compiled_java_sends_the_client_shards_to_the_compile_job(self):
        for path in (f"{CLIENT}/Screen.java", f"{MAIN}/Core.java", f"{MAIN}/package-info.java", f"{PKG}/OneClientTest.java", f"{PKG}/support/Helper.java"):
            with self.subTest(path):
                self.assertEqual("true", plan([path], files={f"{MAIN}/package-info.java": "package io.x;\n"})["client-compile"])
        result = plan([f"{CLIENT}/Screen.java"])
        self.assertEqual(("false", ["OneClientTest"]), (result["client-full"], names(result, "client")), "a PR-tier run, not a full one")

    def test_a_deleted_or_renamed_file_counts_by_its_paths(self):
        # CI diffs with --no-renames, so a rename is the deleted old path and the added new one; a deleted file is not in the tree.
        self.assertEqual("true", plan([f"{MAIN}/Gone.java"])["client-compile"])
        self.assertEqual("true", plan([f"{MAIN}/Old.java", f"{MAIN}/New.java"], files={f"{MAIN}/New.java": "public class New {}\n"})["client-compile"])

    def test_a_full_run_always_takes_the_compile_job(self):
        for head_ref, labels in (("batch/1-2", ()), ("1-slug", ("full-ci",))):
            with self.subTest(head_ref=head_ref, labels=labels):
                self.assertEqual("true", plan(["docs/a.md"], head_ref=head_ref, labels=labels)["client-compile"])

    def test_lang_asset_and_docs_changes_let_a_shard_compile_for_itself(self):
        for path in ("src/lang/en_us/pod.json", "src/main/resources/assets/deepcharter/textures/hud/fuel.png", "docs/a.md"):
            with self.subTest(path):
                self.assertEqual("false", plan([path], files={"src/lang/en_us/pod.json": "{}\n"})["client-compile"])


class GameJavaTest(unittest.TestCase):
    """game-java (#2020, ADR 0176): a change to game Java sends ci.yml's jobs through its compile job; unlike client-compile, a full run
    alone does not set it (ci.yml's compile job runs for a full run on its own)."""

    def test_a_change_to_compiled_java_is_game_java(self):
        for path in (f"{CLIENT}/Screen.java", f"{MAIN}/Core.java", f"{PKG}/OneClientTest.java", f"{MAIN}/Gone.java"):
            with self.subTest(path):
                self.assertEqual("true", plan([path])["game-java"])

    def test_lang_asset_docs_and_a_full_run_alone_are_not(self):
        for path in ("src/lang/en_us/pod.json", "src/main/resources/assets/deepcharter/textures/hud/fuel.png", "docs/a.md"):
            with self.subTest(path):
                self.assertEqual("false", plan([path], files={"src/lang/en_us/pod.json": "{}\n"})["game-java"])
        self.assertEqual("false", plan(["docs/a.md"], head_ref="batch/1-2")["game-java"])


class MemberTest(unittest.TestCase):
    """A change passes on the members it touched, not its whole file."""

    def test_a_tuning_value_reaches_the_readers_of_that_component_only(self):
        tune = "public record Tune(int speed, int depth) { public static final Tune DEFAULT = new Tune(4, 2); }\n"
        files = {
            f"{MAIN}/Tune.java": tune,
            f"{PKG}/SpeedTest.java": f"public class SpeedTest {{ {GAME_TEST} {{ Tune.DEFAULT.speed(); }} }}\n",
            f"{PKG}/DepthTuneTest.java": f"public class DepthTuneTest {{ {GAME_TEST} {{ Tune.DEFAULT.depth(); }} }}\n",
        }
        result = plan([f"{MAIN}/Tune.java"], files=files, old={f"{MAIN}/Tune.java": tune.replace("new Tune(4, 2)", "new Tune(4, 3)")})
        self.assertEqual(["DepthTuneTest"], names(result, "server"))

    def test_an_override_runs_every_class_that_names_its_file(self):
        mid = "public class Mid extends Base { public int run() { return Core.speed(); } @Override public void tick() { } }\n"
        result = plan([f"{MAIN}/Mid.java"], files={f"{MAIN}/Mid.java": mid}, old={f"{MAIN}/Mid.java": mid.replace("tick() { }", "tick() { run(); }")})
        self.assertEqual(["FarTest", "MidTest"], names(result, "server"), "the game calls tick(): whoever uses a Mid may see it")

    def test_a_hub_passes_on_only_what_its_change_touched_and_a_hub_reached_stops_at_the_tests_that_use_it(self):
        users = {f"{MAIN}/User{i}.java": f"public class User{i} {{ int u() {{ return Core.speed(); }} }}\n" for i in range(4)}
        with mock.patch.object(ci_reach, "HUB_FAN_IN", 3):
            result = plan([f"{MAIN}/Island.java"], files={**users, f"{MAIN}/Island.java": "public class Island { public void visit() { Core.depth(); } }\n"})
            self.assertEqual(["BetaTest"], names(result, "server"))
            # Core is a hub now: a change to depth() runs DepthTest (it calls depth), not AlphaTest or MidTest.
            core = FILES[f"{MAIN}/Core.java"]
            touched = plan([f"{MAIN}/Core.java"], files=users, old={f"{MAIN}/Core.java": core.replace("return 2", "return 3")})
            self.assertEqual(["DepthTest"], names(touched, "server"))


class SilentChangeTest(unittest.TestCase):
    """A change the graph follows to no test (#2332) runs the tests of its package, and says so."""

    BLOCK = f"{MAIN}/feature/Block.java"
    TEXT = (
        "public class Block extends Base { public static int size() { return 1; } "
        "@Override public int use() { return 2; } }\n"
    )
    BLOCK_TEST = f"{PKG}/BlockTest.java"

    def files(self, referrers: int) -> dict[str, str]:
        """Block with this many files referring to it: BlockTest and main users."""
        users = {f"{MAIN}/User{i}.java": f"public class User{i} {{ int u() {{ return Block.size(); }} }}\n" for i in range(referrers - 1)}
        test = f"public class BlockTest {{ {GAME_TEST} {{ Block.size(); }} }}\n"
        return {**users, self.BLOCK: self.TEXT, self.BLOCK_TEST: test}

    def change(self, referrers: int, old: str, new: str) -> dict[str, str]:
        return plan([self.BLOCK], files=self.files(referrers), old={self.BLOCK: self.TEXT.replace(new, old)})

    def test_forty_referrers_is_no_hub_and_its_override_runs_what_names_the_file(self):
        result = self.change(40, "return 3;", "return 2;")
        self.assertIn("BlockTest", names(result, "server"))
        self.assertEqual("", result["why-full"])

    def test_forty_one_referrers_and_an_override_body_runs_the_package_tests_and_says_why(self):
        result = self.change(41, "return 3;", "return 2;")
        self.assertEqual(["BlockTest"], names(result, "server"))
        self.assertIn("Block.java: its change reaches no test", result["why-full"])

    def test_forty_one_referrers_and_a_header_change_runs_the_package_tests_and_says_why(self):
        result = self.change(41, "extends Old", "extends Base")
        self.assertEqual(["BlockTest"], names(result, "server"))
        self.assertIn("Block.java: its change reaches no test", result["why-full"])

    def test_a_change_of_comments_and_layout_alone_runs_nothing(self):
        result = plan([self.BLOCK], files=self.files(41), old={self.BLOCK: "// was\n" + self.TEXT.replace("{ return 2", "{\n    return 2")})
        self.assertEqual([], names(result, "server"))
        self.assertEqual("", result["why-full"])

    def test_a_package_with_no_test_widens_to_the_packages_above(self):
        files = {f"{MAIN}/feature/inner/Lone.java": "public class Lone { int a() { return 1; } }\n", **self.files(2)}
        lone = f"{MAIN}/feature/inner/Lone.java"
        result = plan([lone], files=files, old={lone: files[lone].replace("return 1", "return 2")})
        self.assertEqual(["BlockTest"], names(result, "server"))

    def test_no_test_anywhere_above_is_said(self):
        lone = f"{CLIENT}/lone/Lone.java"
        files = {lone: "public class Lone { int a() { return 1; } }\n"}
        with mock.patch.dict(FILES, {f"{PKG}/OneClientTest.java": "public class OneClientTest implements FabricClientGameTest { }\n"}):
            result = plan([lone], files=files, old={lone: files[lone].replace("return 1", "return 2")})
        self.assertEqual(("0", "0"), (result["server-count"], result["client-count"]))
        self.assertIn("Lone.java: its change reaches no test, and no test refers to its packages", result["why-full"])

    def test_the_fallback_stops_at_its_shards_and_takes_the_tests_that_name_the_file_most(self):
        files = self.files(41)
        for n, mentions in (("Aaa", 1), ("Bbb", 3), ("Ccc", 2)):
            files[f"{PKG}/{n}Test.java"] = f"public class {n}Test {{ {GAME_TEST} {{ {'Block.size(); ' * mentions}}} }}\n"
        files["gradle/server-test-weights.txt"] = FILES["gradle/server-test-weights.txt"] + "AaaTest 50\nBbbTest 50\nCccTest 50\nBlockTest 50\nAlphaTest 500\n"
        result = plan([self.BLOCK], files=files, old={self.BLOCK: self.TEXT.replace("return 2", "return 3")})
        self.assertEqual(["BbbTest", "BlockTest", "CccTest"], names(result, "server"), "one shard of 100 s holds the two that name Block most; BlockTest has its name")
        self.assertEqual("2", result["server-count"])

    def test_every_silent_file_gets_a_test_however_full_the_fallback_is(self):
        files = self.files(41)
        other = f"{MAIN}/other/Plate.java"
        files[other] = "public class Plate { int a() { return 1; } }\n"
        files[f"{PKG}/PlateTest.java"] = f"public class PlateTest {{ {GAME_TEST} {{ Plate p; }} }}\n"
        files["gradle/server-test-weights.txt"] = FILES["gradle/server-test-weights.txt"] + "PlateTest 100\nBlockTest 100\nAlphaTest 500\n"
        result = plan(
            [self.BLOCK, other],
            files=files,
            old={self.BLOCK: self.TEXT.replace("return 2", "return 3"), other: files[other].replace("return 1", "return 2")},
        )
        self.assertEqual(["BlockTest", "PlateTest"], names(result, "server"))

    def test_a_hub_that_reaches_one_suite_only_still_runs_the_other(self):
        files = self.files(41)
        files[f"{PKG}/BlockClientTest.java"] = "public class BlockClientTest implements FabricClientGameTest { void runTest() { Block b; } }\n"
        result = plan([self.BLOCK], files=files, old={self.BLOCK: self.TEXT.replace("return 1", "return 5")})
        self.assertIn("BlockTest", names(result, "server"), "size() is called by the server test")
        self.assertEqual(["BlockClientTest"], names(result, "client"))
        self.assertIn("Block.java: its change reaches no client test", result["why-full"])

    def test_the_fallback_has_its_own_shards_beside_what_is_chosen_within_one_wave(self):
        files = self.files(41)
        files[f"{PKG}/BigTest.java"] = f"public class BigTest {{ {GAME_TEST} {{ Core.speed(); }} }}\n"
        files[f"{PKG}/BbbTest.java"] = f"public class BbbTest {{ {GAME_TEST} {{ Block.size(); Block.size(); }} }}\n"
        files[f"{PKG}/CccTest.java"] = f"public class CccTest {{ {GAME_TEST} {{ Block.size(); }} }}\n"
        files["gradle/server-test-weights.txt"] = FILES["gradle/server-test-weights.txt"] + "BigTest 100\nBbbTest 30\nBlockTest 30\nCccTest 30\nLangTest 900\n"
        changed = [self.BLOCK, f"{PKG}/BigTest.java"]
        old = {self.BLOCK: self.TEXT.replace("return 2", "return 3")}
        result = plan(changed, files=files, old=old)
        self.assertEqual(["BbbTest", "BigTest", "BlockTest", "CccTest"], names(result, "server"), "BigTest fills a shard; the fall-back has its own")
        files["gradle/ci-budget.txt"] = FILES["gradle/ci-budget.txt"].replace("server-wave-shards 16", "server-wave-shards 1")
        self.assertEqual(["BbbTest", "BigTest", "BlockTest"], names(plan(changed, files=files, old=old), "server"), "no room in the wave: the best one only, and BlockTest by its name")

    def test_the_log_names_the_tests_the_cap_left_out(self):
        files = self.files(41)
        for n in range(20):
            files[f"{PKG}/T{n:02}Test.java"] = f"public class T{n:02}Test {{ {GAME_TEST} {{ Block.size(); }} }}\n"
        files["gradle/server-test-weights.txt"] = FILES["gradle/server-test-weights.txt"] + "".join(f"T{n:02}Test 50\n" for n in range(20)) + "LangTest 9000\n"
        lines: list[str] = []
        plan([self.BLOCK], files=files, old={self.BLOCK: self.TEXT.replace("return 2", "return 3")}, log=lines.append)
        left = [line for line in lines if "left out by the fall-back cap" in line]
        self.assertEqual(1, len(left), lines)
        count, _, listed = left[0].removeprefix("server: ").partition(" tests left out by the fall-back cap: ")
        kept = names(plan([self.BLOCK], files=files, old={self.BLOCK: self.TEXT.replace("return 2", "return 3")}), "server")
        self.assertEqual(int(count), len(listed.split(", ")))
        self.assertEqual({f"T{n:02}Test" for n in range(20)} | {"BlockTest"}, set(listed.split(", ")) | set(kept))

    def test_a_package_info_runs_nothing_and_says_why(self):
        path = f"{MAIN}/feature/package-info.java"
        lines: list[str] = []
        result = plan([path], files={path: "package io.x.feature;\n"}, log=lines.append)
        self.assertEqual("0", result["client-count"])
        self.assertIn(f"{path}: a package-info.java holds only annotations and Javadoc, so no test", lines)

    def test_evidence_code_runs_nothing_and_says_so(self):
        shot = f"{PKG}/evidence/OneScenario.java"
        lines: list[str] = []
        result = plan([shot], old={shot: FILES[shot].replace(".run()", ".go()")}, log=lines.append)
        self.assertEqual(("0", "0"), (result["server-count"], result["client-count"]))
        self.assertIn("OneScenario.java: evidence code, which no GameTest runs", lines)

    def test_a_support_file_nothing_refers_to_runs_nothing_and_says_why(self):
        result = plan([f"{PKG}/support/Unused.java"])
        self.assertEqual(("0", "0"), (result["server-count"], result["client-count"]))
        self.assertIn("Unused.java: its change reaches no test: nothing refers to it", result["why-full"])

    def test_a_deleted_file_nothing_names_runs_its_package(self):
        gone = f"{MAIN}/feature/Gone.java"
        result = plan([gone], files=self.files(2), old={gone: "public class Gone { }\n"})
        self.assertEqual(["BlockTest"], names(result, "server"))
        self.assertIn("Gone.java: its change reaches no test", result["why-full"])


class JsonWiredTest(unittest.TestCase):
    """A test mixin, or a test entrypoint, is named by JSON only and can change what every test does (#2332)."""

    def test_no_class_the_test_mods_json_names_selects_nothing(self):
        template = json.loads((REPO / "src/gametest/fabric.mod.template.json").read_text())
        entrypoints = [n for names_ in template["entrypoints"].values() for n in names_ if not n.startswith("@")]
        mixins = json.loads((REPO / "src/gametest/resources/deepcharter-test.mixins.json").read_text())
        named = entrypoints + [f"{mixins['package']}.{n}" for n in mixins["mixins"] + mixins["client"]]
        self.assertGreater(len(named), 30)
        for name in named:
            path = f"src/gametest/java/{name.replace('.', '/')}.java"
            with self.subTest(name):
                self.assertTrue((REPO / path).is_file())
                result = affected.plan([path], "1-slug", set(), 16, 34, read_weights=affected.shards.settled_weights)
                self.assertEqual(("true", "true"), (result["server-full"], result["client-full"]))


class WiringTest(unittest.TestCase):
    """Init and registration code, which no test names, runs what its changed lines register."""

    def test_init_code_runs_what_it_newly_registers(self):
        init = "public class PodInit { static void init() { Hint.init(); } }\n"
        result = plan([f"{MAIN}/PodInit.java"], files={f"{MAIN}/PodInit.java": init}, old={f"{MAIN}/PodInit.java": FILES[f"{MAIN}/PodInit.java"]})
        self.assertEqual(["HintTest"], names(result, "server"), "HintTest names Hint's lang key, so it tests Hint")
        self.assertEqual("false", result["server-full"])

    def test_init_code_registering_what_no_test_reaches_runs_its_package_or_its_side_whole(self):
        pod = "src/main/java/io/x/pod"
        files = {
            f"{pod}/PodInit.java": "public class PodInit { static void init() { Lonely.init(); } }\n",
            f"{pod}/Lonely.java": "public class Lonely { static void init() { } }\n",
            f"{pod}/PodThing.java": "public class PodThing { static void thing() { } }\n",
            f"{PKG}/PodThingTest.java": f"public class PodThingTest {{ {GAME_TEST} {{ PodThing.thing(); }} }}\n",
            f"{MAIN}/DeepCharter.java": "public class DeepCharter { void onInitialize() { PodInit.init(); } }\n",
        }
        before = {f"{pod}/PodInit.java": "public class PodInit { static void init() { } }\n"}
        self.assertEqual(["PodThingTest"], names(plan([f"{pod}/PodInit.java"], files=files, old=before), "server"))
        del files[f"{PKG}/PodThingTest.java"]
        result = plan([f"{pod}/PodInit.java"], files=files, old=before)
        self.assertEqual(("true", "true"), (result["server-full"], result["client-full"]))
        self.assertIn("PodInit.java: init or registry code", result["why-full"])

    def test_a_client_init_with_nothing_to_test_runs_the_client_suite_not_the_server_one(self):
        files = {
            f"{CLIENT}/DeepCharterClient.java": "public class DeepCharterClient { void onInitializeClient() { BeepInit.init(); } }\n",
            f"{CLIENT}/beep/BeepInit.java": "public class BeepInit { static void init() { Beep.init(); } }\n",
            f"{CLIENT}/beep/Beep.java": "public class Beep { static void init() { } }\n",
        }
        before = {f"{CLIENT}/beep/BeepInit.java": "public class BeepInit { static void init() { } }\n"}
        result = plan([f"{CLIENT}/beep/BeepInit.java"], files=files, old=before)
        self.assertEqual(("false", "true"), (result["server-full"], result["client-full"]))

    def test_a_new_file_is_left_to_the_tests_the_pr_changes(self):
        result = plan([f"{MAIN}/Hint.java", f"{PKG}/HintTest.java"], old={f"{MAIN}/Hint.java": None, f"{PKG}/HintTest.java": None})
        self.assertEqual(["HintTest"], names(result, "server"))


class BaseReadTest(unittest.TestCase):
    """The base's copy of a path: absent is None, and a read that fails is an error, never `absent`. A changed init file read as absent
    would pass for a new file and skip its package and whole-suite fall-backs."""

    def setUp(self):
        # The tool's own git calls inherit the environment: a hook's GIT_DIR would point them at the real repository.
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        env = mock.patch.dict(os.environ, git_env.clean_env(Path(self.tmp.name)), clear=True)
        env.start()
        self.addCleanup(env.stop)

    def repo(self, tmp: str) -> tuple[Path, str]:
        root = Path(tmp)
        git = ["git", "-C", tmp, "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false"]
        subprocess.run([*git[:3], "init", "-q"], check=True)
        (root / "a.txt").write_text("before\n")
        subprocess.run([*git, "add", "a.txt"], check=True)
        subprocess.run([*git, "commit", "-qm", "base"], check=True)
        base = subprocess.run([*git[:3], "rev-parse", "HEAD"], capture_output=True, text=True, check=True).stdout.strip()
        (root / "a.txt").write_text("after\n")
        (root / "b.txt").write_text("new\n")
        return root, base

    def test_present_absent_and_unreadable(self):
        with self.tmp as tmp:
            root, base = self.repo(tmp)
            texts = affected.working_tree_texts(root, base, ["a.txt", "b.txt"])
            self.assertEqual(("before\n", "after\n"), texts("a.txt"))
            self.assertEqual((None, "new\n"), texts("b.txt"))
            with self.assertRaises(affected.BaseUnreadable):
                affected.working_tree_texts(root, "0" * 40)("a.txt")

    def test_a_listed_copy_that_cannot_be_shown_is_an_error(self):
        # As a blobless clone whose fetch fails: the tree lists the path, the blob does not come.
        real = subprocess.run

        def failing_show(args, **kwargs):
            if "show" in args:
                return subprocess.CompletedProcess(args, 128, "", "fatal: could not fetch")
            return real(args, **kwargs)

        with self.tmp as tmp:
            root, base = self.repo(tmp)
            with mock.patch.object(affected.subprocess, "run", side_effect=failing_show):
                with self.assertRaises(affected.BaseUnreadable):
                    affected.working_tree_texts(root, base)("a.txt")

    def test_an_unreadable_base_plans_every_changed_file_whole(self):
        pod = "src/main/java/io/x/pod"
        files = {
            f"{pod}/PodInit.java": "public class PodInit { static void init() { Lonely.init(); } }\n",
            f"{pod}/Lonely.java": "public class Lonely { static void init() { } }\n",
            f"{pod}/PodThing.java": "public class PodThing { static void thing() { } }\n",
            f"{PKG}/PodThingTest.java": f"public class PodThingTest {{ {GAME_TEST} {{ PodThing.thing(); }} }}\n",
            f"{MAIN}/DeepCharter.java": "public class DeepCharter { void onInitialize() { PodInit.init(); } }\n",
        }
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name, text in {**FILES, **files}.items():
                (root / name).parent.mkdir(parents=True, exist_ok=True)
                (root / name).write_text(text)

            def unreadable(path: str) -> tuple[str | None, str | None]:
                raise affected.BaseUnreadable(path)

            lines: list[str] = []
            result = affected.plan([f"{pod}/PodInit.java"], "1-x", set(), 16, 34, root, unreadable, log=lines.append)
            whole = affected.plan([f"{pod}/PodInit.java"], "1-x", set(), 16, 34, root)
        self.assertEqual(whole, result, "read whole, as with no base")
        self.assertEqual(["PodThingTest"], names(result, "server"), "the package fall-back still runs: the file is not taken for new")
        self.assertTrue(any("cannot be read" in line for line in lines))


class ResourceTest(unittest.TestCase):
    """Lang keys, sounds and assets reach the Java members that name them."""

    LANG = "src/lang/en_us/pod.json"
    SOUNDS = "src/main/resources/assets/deepcharter/sounds.json"

    def test_a_lang_key_runs_the_tests_that_reach_its_name_and_the_tests_that_read_the_language(self):
        new = '{"deepcharter.pod.hint": "Tow her home", "deepcharter.pod.other": "x"}'
        result = plan([self.LANG], files={self.LANG: new}, old={self.LANG: new.replace("Tow her", "Bring her")})
        self.assertEqual(["HintTest", "LangTest"], names(result, "server"))
        self.assertEqual("false", result["server-full"])

    def test_a_key_still_in_the_file_that_no_java_names_runs_everything(self):
        new = '{"deepcharter.pod.nobody": "x"}'
        result = plan([self.LANG], files={self.LANG: new}, old={self.LANG: "{}"})
        self.assertEqual(("true", "true"), (result["server-full"], result["client-full"]))
        self.assertIn("deepcharter.pod.nobody", result["why-full"])

    def test_a_removed_key_no_java_names_runs_only_the_tests_that_read_the_language(self):
        result = plan([self.LANG], files={self.LANG: "{}"}, old={self.LANG: '{"deepcharter.pod.gone": "x"}'})
        self.assertEqual(["LangTest"], names(result, "server"))

    def test_a_broken_lang_file_runs_everything(self):
        result = plan([self.LANG], files={self.LANG: "{"}, old={self.LANG: "{}"})
        self.assertEqual("true", result["server-full"])

    def test_a_sound_event_and_its_file_reach_the_members_that_name_it(self):
        sounds = '{"ui.beep": {"sounds": [{"name": "deepcharter:ui/beep"}]}, "ui.hum": {"sounds": ["deepcharter:ui/hum"]}}'
        changed = plan([self.SOUNDS], files={self.SOUNDS: sounds}, old={self.SOUNDS: sounds.replace("ui/beep", "ui/old")})
        self.assertEqual(["SoundTest"], names(changed, "server"), "BEEP changed; SoundTest uses BEEP")
        ogg = "src/main/resources/assets/deepcharter/sounds/ui/hum.ogg"
        hum = plan([ogg], files={self.SOUNDS: sounds, ogg: "x"}, old={})
        self.assertEqual([], names(hum, "server"), "HUM plays ui/hum; no test uses HUM")
        self.assertEqual("true", hum["client-full"], "no client test uses HUM either (#2376)")
        self.assertIn("no client test refers to their packages", hum["why-full"])

    def test_an_asset_reaches_the_members_that_name_it_and_one_nothing_names_runs_the_client_suite(self):
        sprite = "src/main/resources/assets/deepcharter/textures/gui/sprites/hud/fuel.png"
        self.assertEqual(["OneClientTest"], names(plan([sprite], old={}), "client"))
        self.assertEqual(["DeltaTest"], names(plan([sprite], old={}, files={f"{PKG}/DeltaTest.java": f'public class DeltaTest {{ {GAME_TEST} {{ String s = "assets/x/y.png"; }} }}\n'}), "server"))
        unnamed = plan(["src/main/resources/assets/deepcharter/textures/block/rock.png"], old={})
        self.assertEqual(("true", "false"), (unnamed["client-full"], unnamed["server-full"]))


class RepeatedWordsTest(unittest.TestCase):
    """A test that repeats words of a changed lang value runs, though it names no key (#2374)."""

    LANG = "src/lang/en_us/pod.json"
    OLD = '{"deepcharter.pod.hint": "Stow the load in your pod to walk freely"}'

    def select(self, new: str, extra: dict[str, str]) -> list[str]:
        return names(plan([self.LANG], files={self.LANG: new, **extra}, old={self.LANG: self.OLD}), "server")

    def test_a_test_with_the_old_words_runs_wrapped_or_not(self):
        words = 'String s = "Stow the load in your pod " + "to walk freely";'
        files = {f"{PKG}/WordsTest.java": f"public class WordsTest {{ {GAME_TEST} {{ {words} }} }}\n"}
        self.assertIn("WordsTest", self.select(self.OLD.replace("Stow the load", "Put it all"), files))

    def test_a_value_with_a_sentence_added_still_runs_the_test_that_repeats_it(self):
        files = {f"{PKG}/WordsTest.java": f'public class WordsTest {{ {GAME_TEST} {{ String s = "Stow the load in your pod to walk freely"; }} }}\n'}
        self.assertIn("WordsTest", self.select(self.OLD.replace("freely", "freely. Or tow it."), files))

    def test_words_in_a_test_helper_run_the_tests_that_use_it(self):
        files = {
            f"{PKG}/support/Words.java": 'public class Words { public static String tip() { return "Stow the load in your pod to walk freely"; } }\n',
            f"{PKG}/UsesWordsTest.java": f"public class UsesWordsTest {{ {GAME_TEST} {{ Words.tip(); }} }}\n",
        }
        self.assertIn("UsesWordsTest", self.select(self.OLD.replace("Stow the load", "Put it all"), files))


class UnseenAssetTest(unittest.TestCase):
    """An asset whose naming files reach no client test runs the client tests of their packages (#2376)."""

    ASSETS = "src/main/resources/assets/deepcharter"
    # Look names the assets and Draw, a hub, is all that uses them, as PanelLook.BUTTON is drawn through CrtDraw.
    FILES = {
        f"{CLIENT}/theme/Look.java": 'public class Look { static final String BUTTON = "panel/button"; static final String AREA = "theme/panel"; }\n',
        f"{CLIENT}/draw/Draw.java": "public class Draw { static void draw() { String a = Look.BUTTON + Look.AREA; Sounds s = Sounds.BEEP; } }\n",
        **{f"{CLIENT}/draw/User{i}.java": f"public class User{i} {{ void u() {{ Draw.draw(); }} }}\n" for i in range(4)},
        f"{MAIN}/sound/Other.java": "public class Other {}\n",
        f"{PKG}/LookClientTest.java": "public class LookClientTest implements FabricClientGameTest { void runTest() { Look l; Other o; } }\n",
    }

    def select(self, asset: str, contents: str = "x", old: str | None = None) -> tuple[dict[str, str], list[str]]:
        path = f"{self.ASSETS}/{asset}"
        lines: list[str] = []
        with mock.patch.object(ci_reach, "HUB_FAN_IN", 3):
            result = plan([path], files={**self.FILES, path: contents}, old={} if old is None else {path: old}, log=lines.append)
        return result, lines

    def assert_fallback(self, result: dict[str, str], lines: list[str], asset: str):
        self.assertEqual(("false", ["LookClientTest"]), (result["client-full"], names(result, "client")))
        self.assertIn(f"{asset}: the files that name it", result["why-full"])
        self.assertTrue(any(line.startswith(f"{asset}: the files that name it") and "reach no client test" in line for line in lines), lines)

    def test_a_gui_sprite(self):
        asset = "textures/gui/sprites/panel/button.png"
        self.assert_fallback(*self.select(asset), asset)

    def test_a_theme_file(self):
        self.assert_fallback(*self.select("theme/panel.json", "{}"), "theme/panel.json")

    def test_a_sound(self):
        sounds = '{"ui.beep": {"sounds": ["deepcharter:ui/beep"]}}'
        self.assert_fallback(*self.select("sounds.json", sounds, sounds.replace("ui/beep", "ui/old")), "sounds.json event ui.beep")

    def test_a_sounds_json_that_changes_no_event_runs_nothing(self):
        sounds = '{"ui.beep": {"sounds": ["deepcharter:ui/beep"]}, "ui.hum": {"sounds": ["deepcharter:ui/hum"]}}'
        moved = '{\n  "ui.hum": {"sounds": ["deepcharter:ui/hum"]},\n  "ui.beep": {"sounds": ["deepcharter:ui/beep"]}\n}'
        result, _ = self.select("sounds.json", moved, sounds)
        self.assertEqual(("false", "0", ""), (result["client-full"], result["client-count"], result["why-full"]))

    def test_a_seen_event_hides_no_unseen_one_of_the_same_change(self):
        sounds = '{"ui.beep": {"sounds": ["deepcharter:ui/beep"]}, "ui.hum": {"sounds": ["deepcharter:ui/hum"]}}'
        seen = f"{PKG}/HumClientTest.java"
        files = {seen: 'public class HumClientTest implements FabricClientGameTest { void runTest() { Sounds s = Sounds.HUM; } }\n'}
        files["gradle/client-test-weights.txt"] = FILES["gradle/client-test-weights.txt"] + "LookClientTest 1\nHumClientTest 1\n"
        with mock.patch.dict(self.FILES, files):
            result, _ = self.select("sounds.json", sounds, sounds.replace("ui/beep", "ui/a").replace("ui/hum", "ui/b"))
        self.assertEqual(["HumClientTest", "LookClientTest"], names(result, "client"))
        self.assertIn("sounds.json event ui.beep: the files that name it", result["why-full"])
        self.assertNotIn("event ui.hum", result["why-full"])

    def test_no_client_test_anywhere_above_runs_the_client_suite(self):
        path = f"{self.ASSETS}/textures/gui/sprites/hud/gone.png"
        files = {f"{CLIENT}/Name.java": 'public class Name { String s = "hud/gone"; }\n', path: "x"}
        with mock.patch.dict(FILES, {n: "public class Empty { }\n" for n in FILES if n.endswith("ClientTest.java")}):
            result = plan([path], files=files, old={})
        self.assertEqual("true", result["client-full"])
        self.assertIn("no client test refers to their packages", result["why-full"])

    def test_an_asset_a_client_test_sees_runs_no_fallback(self):
        result = plan([f"{self.ASSETS}/textures/gui/sprites/hud/fuel.png"], old={})
        self.assertEqual((["OneClientTest"], ""), (names(result, "client"), result["why-full"]))


class BuildNeededTest(unittest.TestCase):
    def needed(self, *paths: str, **kwargs: object) -> str:
        return plan(list(paths), **kwargs)["build-needed"]  # type: ignore[arg-type]

    def test_docs_tools_and_prose_need_no_gradle_job(self):
        for path in ("docs/a.md", "README.md", "tools/merge-pr.sh", "tools/tests/test_x.py", ".claude/CLAUDE.md", ".papercuts.jsonl"):
            with self.subTest(path):
                self.assertEqual("false", self.needed(path))

    def test_anything_else_needs_one(self):
        for path in ("src/main/java/io/x/Island.java", "gradle/libs.versions.toml", "build.gradle.kts", "gradle.properties", "extras/new.txt", "src/lang/en_us/pod.json"):
            with self.subTest(path):
                self.assertEqual("true", self.needed(path))

    def test_a_tool_a_gradle_gate_runs_needs_one(self):
        for path in ("tools/TestOnlyGate.java", "tools/tests/gate_checks.py", "tools/tests/room_carver_gate_check.py"):
            with self.subTest(path):
                self.assertEqual("true", self.needed(path))

    def test_the_workflows_and_a_batch_need_one(self):
        self.assertEqual("true", self.needed(".github/workflows/ci.yml"))
        self.assertEqual("true", self.needed("docs/a.md", head_ref="batch/20261127T101500Z"))

    def test_a_tool_that_picks_what_code_the_jobs_run_is_not_left_to_the_pr_tier(self):
        # tools/ci-gradle-actions.sh holds the pin of gradle/actions: a bump of it is run by its own PR's CI only if it runs everything.
        self.assertTrue(any(pattern.match("tools/ci-gradle-actions.sh") for pattern in affected._EVERYTHING))
        seed = (REPO / ".github/workflows/cache-seed.yml").read_text()
        self.assertIn("      - tools/ci-gradle-actions.sh\n", seed)

    def test_the_deny_list_is_the_fingerprints(self):
        script = (REPO / "tools/ci-reuse-compiled.sh").read_text()
        shell = re.search(r"^DENY=\$'\^\[\^\\t\]\*\\t\((.*)\)'$", script, re.M)[1].replace("\\\\", "\\")
        self.assertEqual(shell, affected._DENY.pattern[len("^("):-1])


class GradleToolPathsTest(unittest.TestCase):
    """The tools a Gradle task or a gate check runs make a push build-needed (W2): derived from what they import and name."""

    def read_paths(self) -> set[str]:
        found = set()
        texts = [p for p in (REPO / "tools/tests").glob("*.py") if "gate_check" in p.name or p.name.startswith("gate_")]
        texts += [REPO / "build.gradle.kts", *(REPO / "gradle").glob("*.kts")]
        for path in texts:
            text = path.read_text()
            # A path in a string literal, which the code opens or runs; a path in a comment or a docstring only describes.
            found |= set(re.findall(r"""["'](tools/[A-Za-z0-9_./-]*[A-Za-z0-9_])["']""", text))
            for module in re.findall(r"^(?:import|from) (\w+)", text, re.M):
                for candidate in (REPO / "tools" / f"{module}.py", REPO / "tools/tests" / f"{module}.py"):
                    if candidate.exists():
                        found.add(str(candidate.relative_to(REPO)))
        # The gate checks run through tools/py.
        found.add("tools/py")
        return {p for p in found if (REPO / p).is_file()}

    def test_every_tool_a_gradle_task_or_gate_check_reads_is_build_needed(self):
        paths = self.read_paths()
        self.assertIn("tools/ci_shards.py", paths)
        self.assertIn("tools/TestOnlyGate.java", paths)
        missing = sorted(p for p in paths if not affected.needs_gradle([p]))
        self.assertEqual([], missing, "a push changing these would skip the Gradle jobs that read them")

    def test_the_shared_library_directory_is_build_needed(self):
        self.assertTrue(affected.needs_gradle(["tools/lib/ci-gate.sh"]))

    def test_credits_and_the_license_are_jar_inputs_so_they_need_gradle(self):
        for path in ("CREDITS.md", "LICENSE"):
            with self.subTest(path):
                self.assertTrue(affected.needs_gradle([path]))
        self.assertFalse(affected.needs_gradle(["README.md"]))


class FallBackTest(unittest.TestCase):
    def assert_full(self, result: dict[str, str]):
        for suite in ("server", "client"):
            self.assertEqual("true", result[f"{suite}-full"])
            self.assertEqual(str(FULL[suite]), result[f"{suite}-count"])
            self.assertEqual("", result[f"{suite}-classes"])
            self.assertEqual(list(range(1, FULL[suite] + 1)), json.loads(result[f"{suite}-matrix"]))

    def test_a_batch_pr_runs_everything(self):
        self.assert_full(plan(["docs/a.md"], head_ref="batch/20261127T101500Z"))

    def test_the_full_ci_label_runs_everything(self):
        self.assert_full(plan(["docs/a.md"], labels=("full-ci",)))

    def test_what_can_reach_every_test_runs_everything(self):
        for path in (
            "build.gradle.kts", "gradle/libs.versions.toml", "gradle/gametest.gradle.kts", "gradle.lockfile",
            ".github/workflows/ci.yml", ".github/actions/client-gametest/action.yml", f"{MAIN}/mixin/CoreMixin.java",
            "src/main/resources/data/deepcharter/loot_table/x.json", "src/main/resources/deepcharter.mixins.json",
            "src/gametest/resources/x.json", "src/lang/en_us/nested/pod.json", "src/main/unknown/file.txt",
        ):
            with self.subTest(path):
                result = plan([path])
                self.assert_full(result)
                self.assertIn(path, result["why-full"])

    def test_an_affected_set_over_half_the_suite_runs_the_suite_whole(self):
        # Five of eight server classes (50 of 80 s) is over half.
        tests = [f"{PKG}/{n}Test.java" for n in ("Alpha", "Depth", "Mid", "Far", "Beta")]
        result = plan(tests)
        self.assertEqual("true", result["server-full"])
        self.assertEqual("false", result["client-full"])


class FallBackBudgetTest(unittest.TestCase):
    def test_the_fallback_is_at_most_one_wave_of_jobs(self):
        budget = affected.shards.budgets(REPO)
        for suite, workflow in (("server", "ci.yml"), ("client", "client-tests.yml")):
            waves = [int(n) for n in re.findall(r"^\s*max-parallel: (\d+)", (REPO / ".github/workflows" / workflow).read_text(), re.M)]
            with self.subTest(suite):
                # Both client shard jobs, the second try of stalled ones too (ADR 0303), hold to the wave.
                self.assertEqual({budget[f"{suite}-wave-shards"]}, set(waves))
                self.assertLessEqual(budget[f"fallback-{suite}-shards"], budget[f"{suite}-wave-shards"])


class RealTreeSelectionTest(unittest.TestCase):
    """Over the real tree: no main or client file escapes the mapping unseen. A change the graph follows selects what it reaches; one it
    cannot follow runs `nearby_tests` (#2332). So the property that holds for every change of every file is that those are never empty; whole
    plans, which take too long for every file, check the wiring of the two on a sample."""

    SAMPLE_EVERY = 25

    @classmethod
    def setUpClass(cls):
        cls.files = sorted(
            str(p.relative_to(REPO))
            for root in ("src/main/java", "src/client/java")
            for p in (REPO / root).rglob("*.java")
            if p.name != "package-info.java" and "/mixin/" not in str(p)
        )
        server, client, _ = affected.scanned(REPO)
        cls.graph = ci_reach.graph(REPO, affected.test_paths(server, [c for c in client if not c.endswith("Scenario")]))

    def test_every_main_and_client_file_has_tests_to_fall_back_to(self):
        self.assertEqual([], [p for p in self.files if not self.graph.nearby_tests(p)])

    def test_a_sample_selects_a_test_however_it_changes(self):
        silent, fell_back = [], 0
        for path in self.files[:: self.SAMPLE_EVERY]:
            new = (REPO / path).read_text()
            end = new.rindex("}")
            # No base, so the file is read whole; and an old side with one member more, which nothing names, so no change travels.
            for old in (None, f"{new[:end]} int ciReachUnused; {new[end:]}"):
                result = affected.plan([path], "1-slug", set(), 16, 34, texts=lambda p: (old if p == path else None, new))
                fell_back += f"{Path(path).name}: its change reaches no" in result["why-full"]
                if reaches_nothing(result):
                    silent.append(path)
        self.assertEqual([], silent)
        self.assertGreater(fell_back, 10, "the probe no longer exercises the fall-back")


class RealTreeTest(unittest.TestCase):
    full = (16, 34)

    def real(
        self,
        changed: list[str],
        head_ref: str = "1-slug",
        old: dict[str, str] | None = None,
        read_weights: Callable[[Path], dict[str, int]] = affected.shards.settled_weights,
    ) -> dict[str, str]:
        def texts(path: str) -> tuple[str | None, str | None]:
            new = (REPO / path).read_text() if (REPO / path).is_file() else None
            return (old or {}).get(path, new), new

        return affected.plan(changed, head_ref, set(), *self.full, texts=texts if old is not None else None, read_weights=read_weights)

    def test_a_docs_change_runs_no_game_test(self):
        result = self.real(["docs/design/mechanics.md"])
        self.assertEqual(("0", "0"), (result["server-count"], result["client-count"]))

    def test_the_balance_classes_ci_names_exist(self):
        self.assertEqual("BalanceModelTest,EconomyBalanceTest,EconomyTest", self.real(["balance/snapshot.txt"])["server-classes"])
        self.assertEqual("BalanceModelTest,CaveOreSurveyTest,EconomyBalanceTest,EconomyTest", self.real(["balance/cave-ore.txt"])["server-classes"])

    def test_java_that_shapes_a_layer_or_places_its_ore_runs_the_cave_survey(self):
        game = "src/main/java/io/github/pkeppeler/deepcharter"
        for path in ("layer/gen/CaveOreFeature.java", "layer/gen/LayerRowsPlacement.java", "ore/ZoneFillFeature.java", "layer/Zones.java"):
            with self.subTest(path):
                self.assertTrue((REPO / game / path).is_file(), path)
                result = self.real([f"{game}/{path}"])
                self.assertTrue(result["server-full"] == "true" or "CaveOreSurveyTest" in names(result, "server"))
        # Not every class of the two packages: a find's price places nothing (the import graph still leads there).
        self.assertTrue(affected._places_rock_or_ore(f"{game}/layer/Zones.java", REPO))
        for path in ("ore/FindKind.java", "market/MarketTuning.java"):
            self.assertFalse(affected._places_rock_or_ore(f"{game}/{path}", REPO), path)

    def test_a_batch_runs_every_shard(self):
        result = self.real(["docs/design/mechanics.md"], head_ref="batch/20261127T101500Z")
        self.assertEqual(("16", "34"), (result["server-count"], result["client-count"]))

    def test_a_changed_server_test_class_runs_at_least_that_class(self):
        test = next((REPO / "src/gametest/java").rglob("PodDrillTest.java"))
        result = self.real([str(test.relative_to(REPO))])
        self.assertIn("PodDrillTest", result["server-classes"].split(","))
        self.assertEqual("false", result["server-full"])

    def test_a_tuning_value_runs_far_fewer_tests_than_name_its_record(self):
        path = "src/main/java/io/github/pkeppeler/deepcharter/pod/PodTuning.java"
        text = (REPO / path).read_text()
        default = re.search(r"Movement DEFAULT = new Movement\(([^)]*)\)", text)
        assert default, "PodTuning.Movement.DEFAULT is built from arguments"
        first = default[1].split(",")[0]
        result = self.real([path], old={path: text.replace(default[0], default[0].replace(first, first + "1", 1))})
        self.assertEqual(("false", "false"), (result["server-full"], result["client-full"]))
        whole = self.real([path])
        selected = len(names(result, "server")) + len(names(result, "client"))
        everyone = len(names(whole, "server")) + len(names(whole, "client")) if whole["server-full"] == "false" else 10**6
        self.assertLess(selected, everyone / 2, "horizontalSpeed changed: its readers, not every test that names PodTuning")

    def low_fuel_alarm(self, read_weights: Callable[[Path], dict[str, int]]) -> dict[str, str]:
        # #1699's shape on today's tree: it pointed two sound events at new files and changed which alarm the beep plays. The old side is
        # synthetic (today's files with those two edits undone), so the figures are today's, not #1699's; its real ones, planned on the
        # tree it landed, are in ADR 0122's table (4 server shards and 6 client shards: 27 jobs, from 59, at today's 40 client shards).
        sounds = "src/main/resources/assets/deepcharter/sounds.json"
        beep = "src/client/java/io/github/pkeppeler/deepcharter/client/pod/LowFuelBeep.java"
        events = json.loads((REPO / sounds).read_text())
        before = {k: v for k, v in events.items() if k not in ("fuel.low", "alarm.fuel_critical")}
        beep_text = (REPO / beep).read_text()
        old = {sounds: json.dumps(before), beep: beep_text.replace("ALARM_FUEL_CRITICAL", "FUEL_LOW")}
        return self.real([sounds, beep], old=old, read_weights=read_weights)

    # 4 server shards and 3 client: since the measure of #2805 SoundWiringClientTest (99 s) fills a shard by itself.
    LOW_FUEL_ALARM_JOBS = 7

    def test_a_known_pr_the_low_fuel_alarm_1699_selects_its_sound_tests(self):
        result = self.low_fuel_alarm(affected.shards.settled_weights)
        self.assertIn("SoundEventsTest", names(result, "server"))
        self.assertIn("SoundWiringClientTest", names(result, "client"))
        self.assertEqual(("false", "false"), (result["server-full"], result["client-full"]))
        self.assertLessEqual(int(result["client-count"]) + int(result["server-count"]), self.LOW_FUEL_ALARM_JOBS)

    def test_marked_lines_that_would_cost_the_low_fuel_alarm_a_job_leave_it_alone(self):
        marked = {"AmbienceClientTest": 100, "CockpitHudClientTest": 100}

        def jobs(read_weights: Callable[[Path], dict[str, int]]) -> int:
            result = self.low_fuel_alarm(read_weights)
            return int(result["client-count"]) + int(result["server-count"])

        settled = jobs(with_marked(marked, affected.shards.settled_weights))
        self.assertGreater(jobs(with_marked(marked, affected.shards.parse_weights)), settled)
        # As many as before a landing measured them, which CI has seen green.
        self.assertEqual(settled, jobs(lambda file: {n: s for n, s in affected.shards.settled_weights(file).items() if n not in marked}))

    def test_the_panel_button_sprite_runs_client_tests(self):
        result = self.real(["src/main/resources/assets/deepcharter/textures/gui/sprites/panel/button.png"])
        self.assertEqual("false", result["client-full"])
        self.assertIn("UiThemeClientTest", names(result, "client"))
        self.assertIn("reach no client test", result["why-full"])

    def test_every_listed_class_exists_and_the_matrix_matches_the_count(self):
        server, client, _ = affected.scanned(REPO)
        known = {c.rsplit(".", 1)[-1] for c in server + client}
        for path in ("src/main/java/io/github/pkeppeler/deepcharter/pod/PodSonar.java", "src/main/java/io/github/pkeppeler/deepcharter/colony/Colony.java"):
            if not (REPO / path).exists():
                continue
            with self.subTest(path):
                result = self.real([path])
                for suite in ("server", "client"):
                    listed = [n for n in result[f"{suite}-classes"].split(",") if n]
                    self.assertLessEqual(set(listed), known)
                    self.assertEqual(int(result[f"{suite}-count"]), len(json.loads(result[f"{suite}-matrix"])))


if __name__ == "__main__":
    unittest.main()
