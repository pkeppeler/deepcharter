"""tools/server_weights.py writes gradle/server-test-weights.txt from build-shard logs (#2281). A class's seconds are what its
tests held the server thread plus, for each test, its environment's batch time per test."""
import sys
import tempfile
import unittest
from collections import Counter
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))

import server_weights  # noqa: E402

PACKAGE = "src/gametest/java/test"

ENVIRONMENTS = """class CampaignEnvironments {
    public static final String A = "deepcharter-test:campaign_a";
}
"""

ALPHA = """class AlphaTest {
    @GameTest
    public void firstThing(GameTestHelper h) {}

    // @GameTest in a comment is no test
    @GameTest(maxTicks = 10)
    public void inALayer(GameTestHelper h) {}
}
"""

GAMMA = """class GammaTest {
    @GameTest
    public void third(GameTestHelper h) {}
}
"""

BETA = """class BetaTest {
    @GameTest(environment = CampaignEnvironments.A, maxTicks = Math.max(1, 2))
    public void inTheCampaign(GameTestHelper h) {}

    @GameTest(environment = "deepcharter-test:pvp_off")
    public void elsewhere(GameTestHelper h) {}
}
"""


def stamp(seconds: int) -> str:
    return f"2026-12-23T17:{seconds // 60:02d}:{seconds % 60:02d}.5000000Z"


def batch(seconds: int, environment: str, tests: int) -> str:
    return f"{stamp(seconds)} (Minecraft) Running test environment '{environment}' batch 0 ({tests} tests)..."


def held(seconds: int, test: str, millis: int) -> str:
    return f"{stamp(seconds)} (SlowTests) [slow-test] deepcharter-test:{test} held the server thread {millis} ms in its tick 0"


def complete(seconds: int, suite: str) -> str:
    return f"{stamp(seconds)} (Minecraft) ========= 5 GAME TESTS COMPLETE IN {suite} ======================"


# Alpha: 2 tests in the default environment, which also holds vanilla's test. Beta: one campaign test, one pooled.
LOG = [
    f"{stamp(0)}   SHARD: 1/1",
    batch(10, "deepcharter-test:campaign_a", 1),
    batch(20, "deepcharter-test:pvp_off", 1),
    batch(22, "minecraft:default", 3),
    held(25, "alpha_test_in_alayer", 4000),
    held(26, "alpha_test_in_alayer", 1000),
    complete(36, "26.00 s"),
]


class ServerWeightsTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        files = {
            f"{PACKAGE}/AlphaTest.java": ALPHA,
            f"{PACKAGE}/BetaTest.java": BETA,
            f"{PACKAGE}/support/CampaignEnvironments.java": ENVIRONMENTS,
            "gradle/server-test-weights.txt": "AlphaTest 1\n",
            "gradle/ci-budget.txt": "server-shard-seconds 105\n",
        }
        for name, text in files.items():
            (root / name).parent.mkdir(parents=True, exist_ok=True)
            (root / name).write_text(text)
        self.root = root
        self.tree = server_weights.read_tree(root)

    def test_a_test_id_and_its_environment_come_from_the_source(self):
        self.assertEqual(
            self.tree.tests["test.AlphaTest"],
            [
                ("deepcharter-test:alpha_test_first_thing", "minecraft:default"),
                ("deepcharter-test:alpha_test_in_alayer", "minecraft:default"),
            ],
        )
        self.assertEqual(
            [environment for _, environment in self.tree.tests["test.BetaTest"]], ["deepcharter-test:campaign_a", "other"]
        )

    def test_a_class_takes_its_holds_and_its_share_of_each_environments_batches(self):
        seconds, finished = server_weights.run_seconds(self.tree, {"one.log": "\n".join(LOG)})
        # The default batch is 14 s wall less 5 s held, over 3 tests: 3 s each.
        self.assertAlmostEqual(seconds["test.AlphaTest"], 5 + 2 * 3)
        self.assertAlmostEqual(seconds["test.BetaTest"], 10 + 2)
        self.assertEqual([(name, suite) for name, _, suite in finished], [("one.log", 26)])

    def test_a_cut_off_shard_counts_only_the_classes_whose_batches_ended(self):
        seconds, finished = server_weights.run_seconds(self.tree, {"one.log": "\n".join(LOG[:-1])})
        self.assertEqual(list(seconds), ["test.BetaTest"])
        self.assertEqual(finished, [])

    def test_a_vanilla_tests_hold_is_no_class_of_ours_and_is_not_batch_time(self):
        vanilla = f"{stamp(30)} (SlowTests) [slow-test] minecraft:always_pass held the server thread 3000 ms in its tick 0"
        seconds = server_weights.run_seconds(self.tree, {"one.log": "\n".join(LOG[:-1] + [vanilla, LOG[-1]])})[0]
        # The default batch is 14 s wall less 5 s and 3 s held, over 3 tests: 2 s each.
        self.assertAlmostEqual(seconds["test.AlphaTest"], 5 + 2 * 2)

    def test_a_class_with_one_of_its_environments_cut_off_is_left_out(self):
        # The campaign batch ended when the pooled one began; the pooled one never did.
        self.assertEqual(server_weights.run_seconds(self.tree, {"one.log": "\n".join(LOG[:3])})[0], {})

    def test_the_time_per_test_is_the_mean_over_the_runs_shards_not_one_shards(self):
        (self.root / PACKAGE / "GammaTest.java").write_text(GAMMA)
        tree = server_weights.read_tree(self.root)
        # Default batches of 9 s over 3 tests and 14 s over 2 (each with vanilla's): 23 s over 5.
        logs = {
            name: "\n".join([
                f"{stamp(0)}   CLASSES: {cls}",
                f"{stamp(0)}   SHARD: 1/1",
                batch(10, "minecraft:default", tests),
                complete(10 + wall, f"{wall}.00 s"),
            ])
            for name, cls, tests, wall in (("one.log", "AlphaTest", 3, 9), ("two.log", "GammaTest", 2, 14))
        }
        seconds = server_weights.run_seconds(tree, logs)[0]
        self.assertAlmostEqual(seconds["test.AlphaTest"], 2 * 23 / 5)
        self.assertAlmostEqual(seconds["test.GammaTest"], 23 / 5)

    def test_a_cut_off_shard_holding_a_test_it_does_not_have_is_refused(self):
        log = "\n".join(LOG[:-1] + [held(30, "delta_test_new", 2000)])
        with self.assertRaisesRegex(ValueError, "delta_test_new.*wrong --tree"):
            server_weights.run_seconds(self.tree, {"one.log": log})

    def test_a_finished_shard_that_does_not_hold_the_trees_tests_is_refused(self):
        log = "\n".join(LOG).replace("(3 tests)", "(4 tests)")
        with self.assertRaisesRegex(ValueError, "wrong --tree"):
            server_weights.run_seconds(self.tree, {"one.log": log})

    def test_a_log_takes_the_classes_of_its_shard_and_class_filter(self):
        log = f"{stamp(0)}   CLASSES: BetaTest\n{stamp(0)}   SHARD: 1/1"
        self.assertEqual(server_weights.shard_classes(self.tree, log), ["test.BetaTest"])
        with self.assertRaisesRegex(ValueError, "no SHARD line"):
            server_weights.shard_classes(self.tree, "nothing")

    def test_a_log_takes_the_shard_it_names(self):
        # The heavier class (Beta, unlisted, so the default) is shard 1; Alpha is shard 2.
        self.assertEqual(server_weights.shard_classes(self.tree, f"{stamp(0)}   SHARD: 2/2"), ["test.AlphaTest"])

    def test_the_suite_time_is_read_in_minutes_too(self):
        self.assertEqual(server_weights.parse_log(complete(1, "2.5 min")).suite_seconds, 150)
        self.assertEqual(server_weights.parse_log(batch(1, "minecraft:default", 1)).holds, Counter())

    def test_weights_are_the_mean_of_the_runs_that_ran_a_class_at_least_one(self):
        runs = [{"a.XTest": 10, "a.YTest": 0.1}, {"a.XTest": 13}]
        self.assertEqual(server_weights.weights(runs), {"XTest": 12, "YTest": 1})

    def test_classes_that_share_a_simple_name_are_named_in_full(self):
        self.assertEqual(server_weights.weights([{"a.XTest": 2, "b.XTest": 3}]), {"a.XTest": 2, "b.XTest": 3})


if __name__ == "__main__":
    unittest.main()
