"""tools/server_weights.py writes gradle/server-test-weights.txt from build-shard logs (#2281). A class's seconds are what its
tests held the server thread plus, for each test, its share of its batch's time: each moment is split among the tests still running."""
import contextlib
import io
import sys
import tempfile
import unittest
from collections import Counter
from pathlib import Path
from unittest import mock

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


def bar(seconds: int, columns: str) -> str:
    return f"{stamp(seconds)} [17:00:00] [Server thread/INFO] (Minecraft) [{columns}]"


def complete(seconds: int, suite: str) -> str:
    return f"{stamp(seconds)} (Minecraft) ========= 5 GAME TESTS COMPLETE IN {suite} ======================"


# Alpha: 2 tests in the default environment, which also holds vanilla's test. Beta: one campaign test, one pooled.
LOG = [
    f"{stamp(0)}   SHARD: 1/1",
    batch(10, "deepcharter-test:campaign_a", 1),
    batch(20, "deepcharter-test:pvp_off", 1),
    batch(22, "minecraft:default", 3),
    bar(23, "++___"),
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
                ("deepcharter-test:alpha_test_first_thing", "minecraft:default", ""),
                ("deepcharter-test:alpha_test_in_alayer", "minecraft:default", ""),
            ],
        )
        self.assertEqual(
            [environment for _, environment, _ in self.tree.tests["test.BetaTest"]],
            ["deepcharter-test:campaign_a", "deepcharter-test:pvp_off"],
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
        log = [*LOG[:3], bar(21, "+_   ")]
        self.assertEqual(server_weights.run_seconds(self.tree, {"one.log": "\n".join(log)})[0], {})

    def one_batch(self, *lines: str) -> dict[str, float]:
        """The seconds of a shard of Alpha (2 tests) and Gamma (1) from a default batch of 20 s that logs these lines."""
        (self.root / PACKAGE / "GammaTest.java").write_text(GAMMA)
        log = [
            f"{stamp(0)}   CLASSES: AlphaTest,GammaTest",
            f"{stamp(0)}   SHARD: 1/1",
            batch(10, "minecraft:default", 4),
            *lines,
            complete(30, "20.00 s"),
        ]
        return server_weights.run_seconds(server_weights.read_tree(self.root), {"one.log": "\n".join(log)})[0]

    def test_a_batchs_wait_goes_to_the_tests_that_still_run(self):
        # Columns: vanilla's test, Alpha's two, Gamma's. 4 s of all four, 12 s of Gamma alone, then 4 s of clearing up for all.
        seconds = self.one_batch(bar(12, "____"), bar(14, "+++_"), bar(20, "+++_"), bar(26, "++++"))
        self.assertAlmostEqual(seconds["test.AlphaTest"], 2 * (1 + 1))
        self.assertAlmostEqual(seconds["test.GammaTest"], 1 + 12 + 1)

    def test_a_failed_test_has_ended(self):
        seconds = self.one_batch(bar(14, "+Xx_"), bar(30, "+Xx+"))
        self.assertAlmostEqual(seconds["test.AlphaTest"], 2 * 1)
        self.assertAlmostEqual(seconds["test.GammaTest"], 1 + 16)

    def test_a_hold_is_taken_off_the_time_it_ended_in_and_what_is_over_off_the_next(self):
        # The 6 s hold logged at 20 began before the bar at 16: 4 s of Gamma's come off by 20, the other 2 s off the time after.
        seconds = self.one_batch(bar(14, "+++_"), bar(16, "+++_"), held(20, "gamma_test_third", 6000), bar(20, "+++_"), bar(30, "++++"))
        self.assertAlmostEqual(seconds["test.GammaTest"], 6 + 1 + 2 + 0 + 8)
        self.assertAlmostEqual(seconds["test.AlphaTest"], 2 * 1)

    def test_a_later_batch_reads_its_own_columns_of_the_bar(self):
        (self.root / PACKAGE / "GammaTest.java").write_text(GAMMA)
        log = [
            f"{stamp(0)}   CLASSES: AlphaTest,GammaTest",
            f"{stamp(0)}   SHARD: 1/1",
            batch(10, "minecraft:default", 2),
            bar(11, "++  "),
            batch(12, "minecraft:default", 2).replace("batch 0", "batch 1"),
            bar(12, "++__"),
            bar(14, "+++_"),
            bar(24, "++++"),
            complete(24, "14.00 s"),
        ]
        seconds = server_weights.run_seconds(server_weights.read_tree(self.root), {"one.log": "\n".join(log)})[0]
        self.assertAlmostEqual(seconds["test.AlphaTest"], 1 + 1)
        self.assertAlmostEqual(seconds["test.GammaTest"], 1 + 10)

    def test_a_finished_shard_with_no_bar_to_read_is_refused(self):
        # Split evenly without a word, it would give the quick tests the slow ones' wait (#2636).
        renamed = bar(12, "+___").replace("(Minecraft)", "(Runner)")
        for name, lines in (("none", []), ("another logger", [renamed])):
            with self.subTest(name), self.assertRaisesRegex(ValueError, "one.log: no progress bar"):
                self.one_batch(*lines)

    def test_a_cut_off_shard_with_no_bar_to_read_is_refused(self):
        with self.assertRaisesRegex(ValueError, "one.log: no progress bar"):
            server_weights.run_seconds(self.tree, {"one.log": "\n".join(LOG[:4])})

    def test_a_log_cut_off_before_its_first_bar_is_refused(self):
        # No batch has ended: it would add nothing, and the file would be written without the shard's classes.
        for lines in (1, 2):
            with self.subTest(lines=lines), self.assertRaisesRegex(ValueError, "one.log: no progress bar"):
                server_weights.run_seconds(self.tree, {"one.log": "\n".join(LOG[:lines])})

    def test_a_batch_too_short_for_a_bar_is_split_evenly(self):
        seconds = server_weights.run_seconds(self.tree, {"one.log": "\n".join(LOG)})[0]
        self.assertAlmostEqual(seconds["test.BetaTest"], 10 + 2)

    def test_a_bar_with_an_unknown_character_or_no_end_is_refused(self):
        for line in (bar(12, "+~~~"), bar(12, "+___")[:-1]):
            with self.subTest(line), self.assertRaisesRegex(ValueError, "one.log: a progress bar it cannot read"):
                self.one_batch(bar(11, "____"), line)

    def test_another_line_in_brackets_is_no_bar(self):
        self.one_batch(bar(11, "____"), f"{stamp(12)} (Minecraft) [STDOUT]: [campaign-atmosphere] edge blend")

    def test_a_bar_that_does_not_fit_the_batch_is_refused(self):
        # A lost batch line shifts the columns: tests before the batch still run, or tests after it have begun.
        first, second = batch(10, "deepcharter-test:pvp_off", 1), batch(20, "deepcharter-test:campaign_a", 1)
        for name, lines in (("before", [first, second, bar(21, "_+")]), ("after", [first, bar(21, "+_")])):
            log = [f"{stamp(0)}   SHARD: 1/1", *lines]
            with self.subTest(name), self.assertRaisesRegex(ValueError, "one.log: a progress bar whose running tests are not"):
                server_weights.run_seconds(self.tree, {"one.log": "\n".join(log)})

    def test_a_batch_whose_first_is_lost_is_refused(self):
        log = [f"{stamp(0)}   SHARD: 1/1", batch(10, "minecraft:default", 1).replace("batch 0", "batch 1"), bar(11, "_ "), batch(20, "deepcharter-test:pvp_off", 1)]
        with self.assertRaisesRegex(ValueError, "one.log: minecraft:default batch 1 has no batch 0 before it"):
            server_weights.run_seconds(self.tree, {"one.log": "\n".join(log)})

    def test_a_bar_shorter_than_the_tests_that_ran_is_refused(self):
        with self.assertRaisesRegex(ValueError, "one.log: a progress bar of 3 tests"):
            self.one_batch(bar(12, "+__"))

    DELTA = """class DeltaTest {
    static final String SAMPLE = "deepcharter:sample";
    @GameTest(environment = CampaignEnvironments.A, dimension = SAMPLE)
    public void there(GameTestHelper h) {}
}
"""

    def dimension_seconds(self, here: int) -> dict[str, float]:
        """Epsilon has `here` tests in the campaign's own dimension, Delta one in another: a batch of 5 s each, then one of 9 s."""
        tests = "\n".join(f"    @GameTest(environment = CampaignEnvironments.A)\n    public void here{n}(H h) {{}}" for n in range(here))
        (self.root / PACKAGE / "DeltaTest.java").write_text(self.DELTA)
        (self.root / PACKAGE / "EpsilonTest.java").write_text(f"class EpsilonTest {{\n{tests}\n}}\n")
        log = [
            f"{stamp(0)}   CLASSES: DeltaTest,EpsilonTest",
            f"{stamp(0)}   SHARD: 1/1",
            batch(10, "minecraft:default", 1),
            bar(10, "_" + " " * (here + 1)),
            batch(11, "deepcharter-test:campaign_a", here),
            batch(16, "deepcharter-test:campaign_a", 1),
            complete(25, "15.00 s"),
        ]
        return server_weights.run_seconds(server_weights.read_tree(self.root), {"one.log": "\n".join(log)})[0]

    def test_an_environments_dimensions_batch_apart_and_are_told_by_their_size(self):
        self.assertEqual(self.dimension_seconds(2), {"test.DeltaTest": 9, "test.EpsilonTest": 5})

    def test_dimensions_with_as_many_tests_share(self):
        self.assertEqual(self.dimension_seconds(1), {"test.DeltaTest": 7, "test.EpsilonTest": 7})

    def test_an_id_splits_after_a_small_letter_only(self):
        self.assertEqual(server_weights.snake("theZonesOfLayers1And3Only"), "the_zones_of_layers1and3only")
        self.assertEqual(server_weights.snake("aPumpAndAProcessor"), "a_pump_and_aprocessor")

    def test_a_cut_off_shard_holding_a_test_it_does_not_have_is_refused(self):
        log = "\n".join(LOG[:-1] + [held(30, "delta_test_new", 2000)])
        with self.assertRaisesRegex(ValueError, "delta_test_new.*wrong --tree"):
            server_weights.run_seconds(self.tree, {"one.log": log})

    def test_a_finished_shard_that_does_not_hold_the_trees_tests_is_refused(self):
        log = "\n".join(LOG).replace("(3 tests)", "(4 tests)").replace("[++___]", "[++____]")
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
        self.assertEqual(server_weights.parse_log("\n".join([batch(1, "minecraft:default", 1), bar(1, "_"), complete(1, "2.5 min")])).suite_seconds, 150)
        self.assertEqual(server_weights.parse_log(f"{batch(1, 'minecraft:default', 1)}\n{bar(1, '_')}").holds, Counter())

    def test_weights_are_the_mean_of_the_runs_that_ran_a_class_at_least_one(self):
        runs = [{"a.XTest": 10, "a.YTest": 0.1}, {"a.XTest": 13}]
        self.assertEqual(server_weights.weights(runs), {"XTest": 12, "YTest": 1})

    def test_a_changed_class_counts_only_from_the_runs_named_for_it(self):
        runs = [{"x.Alpha": 90.0, "x.Beta": 4.0}, {"x.Alpha": 20.0, "x.Beta": 6.0}]
        server_weights.changed(["Alpha", "2"], ["1", "2"], runs)
        self.assertEqual({"Alpha": 20, "Beta": 5}, server_weights.weights(runs))

    def test_a_changed_class_with_no_run_named_gets_no_line(self):
        # No run has timed the new body: tools/landing_weights.py guesses it, and a landing measures it.
        runs = [{"x.Alpha": 90.0, "x.Beta": 4.0}, {"x.Alpha": 20.0, "x.Beta": 6.0}]
        server_weights.changed(["Alpha"], ["1", "2"], runs)
        self.assertEqual({"Beta": 5}, server_weights.weights(runs))

    def test_a_changed_class_that_no_named_run_timed_is_refused(self):
        # It would be written with no line at all, and count as the default.
        for args, message in (
            (["Gamma", "1"], "no run timed"),
            (["Alpha", "3"], "not given with --run"),
            (["Alpha", "2"], "no run timed"),
        ):
            with self.subTest(args), self.assertRaisesRegex(ValueError, message):
                server_weights.changed(args, ["1", "2"], [{"x.Alpha": 9.0}, {"x.Beta": 6.0}])

    def test_the_header_names_the_class_that_is_not_the_mean_of_every_run(self):
        labels = ["1 (a)", "2 (b)"]
        header = server_weights.render({"Alpha": 3}, labels, [["Alpha", "2 (b)"], ["Gone"], ["Beta", *labels]])
        self.assertIn("# Alpha counts only run 2 (b), not that mean: its body changed (--changed).\n", header)
        self.assertNotIn("Gone", header)
        self.assertNotIn("# Beta", header)

    def test_the_tool_drops_and_keeps_what_its_changed_arguments_say(self):
        log = self.root / "shard.log"
        log.write_text("\n".join(LOG) + "\n")
        out = self.root / "written.txt"

        def written(*changed: str) -> list[str]:
            argv = ["server_weights.py", "--out", str(out), "--tree", "1", str(self.root), *changed, "--run", "1", str(log)]
            with mock.patch.object(sys, "argv", argv), contextlib.redirect_stderr(io.StringIO()):
                server_weights.main()
            return [line.split()[0] for line in out.read_text().splitlines() if not line.startswith("#")]

        self.assertEqual(["AlphaTest", "BetaTest"], written())
        self.assertEqual(["BetaTest"], written("--changed", "AlphaTest"))
        self.assertEqual(["AlphaTest", "BetaTest"], written("--changed", "AlphaTest", "1"))
        with self.assertRaises(SystemExit):
            written("--changed", "AlphaTest", "2")

    def test_classes_that_share_a_simple_name_are_named_in_full(self):
        self.assertEqual(server_weights.weights([{"a.XTest": 2, "b.XTest": 3}]), {"a.XTest": 2, "b.XTest": 3})


if __name__ == "__main__":
    unittest.main()
