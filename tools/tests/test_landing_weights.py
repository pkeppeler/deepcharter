"""tools/landing_weights.py adds the missing test weights at a landing and names the lines far below what the batch measured (#2780).
merge-batch-weights.test.sh runs it from the merge tool; the log formats are tested with the tools that own them."""
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "tools"))

import ci_shards  # noqa: E402
import landing_weights  # noqa: E402
from ci_shards import CLIENT, SERVER  # noqa: E402

FILE = "# a header\nAlphaTest 3\nDeltaTest 5\n"


class LinesTest(unittest.TestCase):
    def test_a_line_goes_in_its_place_and_every_other_byte_stays(self):
        text = landing_weights.with_lines(FILE, {"ZetaTest": (9, [7]), "BetaTest": (4, [7, 8]), "AaTest": (1, [7]), "DeltaTest": (6, [])})
        self.assertEqual(
            text,
            "# a header\nAaTest 1 # measured in batches #7\nAlphaTest 3\nBetaTest 4 # measured in batches #7 #8\nDeltaTest 6\n"
            "ZetaTest 9 # measured in batches #7\n",
        )

    def test_the_parser_reads_a_marked_line_and_the_budget_test_leaves_it_out(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "weights.txt"
            path.write_text("# X 1 # measured in batches #1\n" + landing_weights.with_lines(FILE, {"BetaTest": (4, [7, 8])}))
            self.assertEqual(ci_shards.parse_weights(path), {"AlphaTest": 3, "BetaTest": 4, "DeltaTest": 5})
            self.assertEqual(ci_shards.settled_weights(path), {"AlphaTest": 3, "DeltaTest": 5})
            self.assertEqual(ci_shards.provisional(path), {"BetaTest": [7, 8]})

    def test_a_scenario_and_a_class_listed_under_either_name_miss_no_line(self):
        weights = {"AlphaTest": 3, "b.BetaTest": 4}
        classes = ["a.AlphaTest", "b.BetaTest", "c.BetaTest", "d.TourScenario"]
        self.assertEqual(landing_weights.unlisted(classes, weights), ["c.BetaTest"])

    def test_a_run_is_scaled_by_the_classes_it_shares_with_the_file(self):
        self.assertEqual(landing_weights.scale({"a.AlphaTest": 6, "a.DeltaTest": 10, "a.NewTest": 90}, {"AlphaTest": 3, "DeltaTest": 5}), 0.5)

    def test_a_run_that_shares_no_class_is_refused(self):
        with self.assertRaisesRegex(ValueError, "shares no class"):
            landing_weights.scale({"a.NewTest": 90}, {"AlphaTest": 3})


class LogsTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.logs = landing_weights.Logs("abc", Path(directory.name))
        self.runs = [{"id": 5, "name": "build-shard 1", "conclusion": "success"}]
        self.asked: list[str] = []
        self.failures = 0

    def answer(self, command, **_options):
        self.asked.append(command[2])
        if self.failures:
            self.failures -= 1
            raise subprocess.CalledProcessError(1, command, stderr=b"gh: Bad Gateway\n(HTTP 502)")
        if "/check-runs" in command[2]:
            page = int(command[2].rsplit("=", 1)[1])
            size = landing_weights.PAGE
            body = json.dumps({"total_count": len(self.runs), "check_runs": self.runs[(page - 1) * size : page * size]}).encode()
        else:
            body = command[2].encode()
        return subprocess.CompletedProcess(command, 0, stdout=body)

    def read(self, count: int) -> dict[str, str]:
        with mock.patch.object(landing_weights.subprocess, "run", self.answer):
            return self.logs.read(SERVER, count)

    def test_the_newest_run_that_passed_is_read(self):
        self.runs += [
            {"id": 9, "name": "build-shard 1", "conclusion": "success"},
            {"id": 11, "name": "build-shard 1", "conclusion": "cancelled"},
            {"id": 3, "name": "build-shard 1", "conclusion": "failure"},
        ]
        self.assertEqual(self.read(1), {"build-shard 1": f"{landing_weights.API}/actions/jobs/9/logs"})

    def test_every_page_is_listed(self):
        self.runs = [{"id": i, "name": f"build-shard {i}", "conclusion": "success"} for i in range(1, 131)]
        self.assertEqual(len(self.read(130)), 130)

    def test_a_shard_that_did_not_pass_refuses_the_suite(self):
        with self.assertRaisesRegex(ValueError, "1 of the 2 build-shard jobs did not pass"):
            self.read(2)

    def test_one_failed_call_is_tried_again_and_two_are_not(self):
        self.failures = 1
        self.assertEqual(len(self.read(1)), 1)
        self.logs.runs = None
        self.failures = 2
        with self.assertRaisesRegex(ValueError, r"check-runs.*Bad Gateway \(HTTP 502\)"):
            self.read(1)

    def test_a_kept_log_is_not_fetched_again(self):
        self.read(1)
        self.asked.clear()
        self.read(1)
        self.assertEqual(self.asked, [])

    def test_nothing_is_asked_after_the_deadline(self):
        self.logs.end = 0
        with self.assertRaisesRegex(ValueError, "not all read within"):
            self.read(1)
        self.assertEqual(self.asked, [])


class TreeTest(unittest.TestCase):
    def tree(self, client: dict[str, int | str | None], shards: int, spare: int = 3) -> landing_weights.Tree:
        """A tree of these client classes (class to what its line says, None for no line) and no server class, in `shards` client shards."""
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        java = root / "src/gametest/java"
        for path in (java, root / "gradle", root / ".github/workflows"):
            path.mkdir(parents=True)
        for name in client:
            path = java / Path(*name.split(".")).with_suffix(".java")
            path.parent.mkdir(exist_ok=True)
            path.write_text("class X implements FabricClientGameTest {}")
        (root / CLIENT.weights_file).write_text("".join(f"{name} {line}\n" for name, line in client.items() if line is not None))
        (root / SERVER.weights_file).write_text("")
        (root / "gradle/ci-budget.txt").write_text(f"client-shard-seconds 100\nserver-shard-seconds 100\nspare-shards {spare}\n")
        (root / ".github/workflows" / CLIENT.workflow).write_text(f"env:\n  {CLIENT.count_name}: {shards}\n")
        return landing_weights.Tree(root)

    def run_of(self, seconds: dict[str, float]):
        """The batch measured these scaled seconds."""
        return mock.patch.object(landing_weights.Tree, "measured", lambda *_: seconds)

    LOGS = landing_weights.Logs("abc", Path("unused"))

    def add(self, tree: landing_weights.Tree) -> list[str]:
        return landing_weights.add(tree, CLIENT, self.LOGS, 7)

    def test_a_line_that_fills_a_shard_is_written_and_the_count_that_fits_is_named(self):
        tree = self.tree({"AClientTest": 60, "BClientTest": 60, "NewClientTest": None}, 2)
        with self.run_of({"NewClientTest": 90.4}):
            said = self.add(tree)
        self.assertEqual(ci_shards.parse_weights(tree.root / CLIENT.weights_file)["NewClientTest"], 90)
        self.assertEqual(said[1:], ["test weights (warning): CLIENT_SHARDS=2 no longer fits the client weights, 3 would: raise it in client-tests.yml"])

    def test_a_class_heavier_than_a_shard_is_named_to_be_split(self):
        tree = self.tree({"NewClientTest": None}, 1)
        with self.run_of({"NewClientTest": 120}):
            self.assertIn("NewClientTest (120 s) is over the 100 s a client shard holds: split it", self.add(tree)[1])

    def test_a_line_that_leaves_too_many_shards_keeps_its_mark_and_is_not_named(self):
        for spare, mark in ((1, " # measured in batches #5 #6 #7"), (2, "")):
            with self.subTest(spare):
                tree = self.tree({"AClientTest": 60, "NewClientTest": "5 # measured in batches #5 #6"}, 3, spare)
                with self.run_of({"NewClientTest": 5}):
                    said = self.add(tree)
                self.assertEqual(said, [f"test weights: measured again in {CLIENT.weights_file}: NewClientTest 5"])
                self.assertEqual(self.text(tree), f"AClientTest 60\nNewClientTest 5{mark}\n")

    def test_a_class_the_batch_did_not_run_gets_no_line_and_is_named(self):
        tree = self.tree({"AClientTest": 60, "NewClientTest": None}, 2)
        with self.run_of({"AClientTest": 60}):
            self.assertEqual(self.add(tree), ["test weights (warning): no seconds in batch #7 for NewClientTest"])
        self.assertNotIn("NewClientTest", (tree.root / CLIENT.weights_file).read_text())

    def test_of_two_classes_with_one_name_the_line_has_the_full_name(self):
        tree = self.tree({"a.NewClientTest": None, "b.NewClientTest": 20}, 1)
        with self.run_of({"a.NewClientTest": 30}):
            self.assertIn("a.NewClientTest 30", self.add(tree)[0])

    def text(self, tree: landing_weights.Tree) -> str:
        return (tree.root / CLIENT.weights_file).read_text()

    def test_a_marked_line_takes_the_mean_and_the_batch(self):
        tree = self.tree({"AClientTest": 60, "NewClientTest": "90 # measured in batches #5"}, 2)
        with self.run_of({"NewClientTest": 61}):
            self.assertEqual(self.add(tree), [f"test weights: measured again in {CLIENT.weights_file}: NewClientTest 76"])
        self.assertEqual(self.text(tree), "AClientTest 60\nNewClientTest 76 # measured in batches #5 #7\n")

    def test_the_third_batch_takes_the_mark_away(self):
        tree = self.tree({"AClientTest": 60, "NewClientTest": "90 # measured in batches #5 #6"}, 2)
        with self.run_of({"NewClientTest": 60}):
            self.add(tree)
        self.assertEqual(self.text(tree), "AClientTest 60\nNewClientTest 80\n")

    def test_the_mark_stays_while_the_budget_test_would_fail_and_goes_with_enough_shards(self):
        for shards, line in ((2, "NewClientTest 80 # measured in batches #5 #6 #7\n"), (3, "NewClientTest 80\n")):
            with self.subTest(shards):
                tree = self.tree({"AClientTest": 60, "BClientTest": 60, "NewClientTest": "80 # measured in batches #5 #6"}, shards)
                with self.run_of({"NewClientTest": 80}):
                    said = self.add(tree)
                self.assertTrue(self.text(tree).endswith(line), self.text(tree))
                self.assertEqual(len(said), 2 if shards == 2 else 1)

    def test_a_marked_class_over_a_shard_is_named_to_be_split_at_each_landing(self):
        tree = self.tree({"NewClientTest": "111 # measured in batches #4 #5 #6"}, 1)
        with self.run_of({"NewClientTest": 111}):
            self.assertIn("NewClientTest (111 s) is over the 100 s a client shard holds: split it", self.add(tree)[1])
        self.assertIn("# measured in batches #4 #5 #6 #7", self.text(tree))

    def test_a_marked_line_whose_class_is_gone_stays_and_reads_nothing(self):
        tree = self.tree({"AClientTest": 60}, 1)
        path = tree.root / CLIENT.weights_file
        path.write_text("AClientTest 60\nGoneClientTest 9 # measured in batches #5\n")
        with mock.patch.object(landing_weights.Tree, "measured", side_effect=AssertionError("read")):
            self.assertEqual(self.add(landing_weights.Tree(tree.root)), [])
        self.assertIn("GoneClientTest 9 # measured in batches #5\n", path.read_text())

    def test_no_missing_line_reads_nothing(self):
        with mock.patch.object(landing_weights.Tree, "measured", side_effect=AssertionError("read")):
            self.assertEqual(self.add(self.tree({"AClientTest": 60}, 1)), [])

    def test_a_line_is_far_below_only_past_both_figures(self):
        times, over = landing_weights.FAR_BELOW["client"]
        tree = self.tree({"LongClientTest": 80, "ShortClientTest": 4, "LowClientTest": 40, "NewClientTest": None, "MarkedClientTest": "9 # measured in batches #5"}, 2)
        ran = {"LongClientTest": 80 * times - 1, "ShortClientTest": 4 + over - 1, "LowClientTest": 40 + max(over, 40 * (times - 1)), "NewClientTest": 500, "MarkedClientTest": 500}
        with self.run_of(ran):
            said = landing_weights.drift(tree, CLIENT, self.LOGS, 7)
        self.assertEqual(len(said), 1)
        self.assertIn(f"far below batch #7: LowClientTest counts 40 s and took {ran['LowClientTest']:.0f}. Measure anew", said[0])


if __name__ == "__main__":
    unittest.main()
