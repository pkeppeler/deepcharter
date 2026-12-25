import contextlib
import io
import math
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import cost_pair as c  # noqa: E402

HEIGHTS = {
    "campaign_layer_1": 192,
    "campaign_layer_1_floor": 16,
    "campaign_layer_2": 256,
    "campaign_layer_2_floor": 16,
    "tall_layer": 2048,
    "tall_layer_floor": 16,
}
L1 = "campaign_layer_1"
REF = "tall_layer"


def readings(tree, run_marginals, rounds=2, floor_cpu=5.0, heights=HEIGHTS):
    """Readings whose every run of every world reads its band's marginal per row exactly, over a constant floor."""
    out = []
    for index, marginals in enumerate(run_marginals):
        run = f"{tree}-run{index}"
        for world, marginal in marginals.items():
            floor = world + c.FLOOR
            rows = heights[world] - heights[floor]
            for _ in range(rounds):
                out.append(c.Reading(run, tree, 289, world, heights[world], floor_cpu + marginal * rows))
                out.append(c.Reading(run, tree, 289, floor, heights[floor], floor_cpu))
    return out


def pool(name, run_marginals, **kwargs):
    return c.Pool(name, readings(name, run_marginals, **kwargs))


def layer1(*values, reference=0.05):
    """Runs of layer 1 at each value, beside the reference at 0.05 (layer 1 at 0.06 is 1.2x it)."""
    return [{L1: v, REF: reference} for v in values]


class CostPairTest(unittest.TestCase):
    def test_equal_trees_are_within(self):
        lines, over = c.judge(pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.06] * 10)))
        self.assertFalse(over)
        self.assertIn("1.000x the base", lines[0])
        self.assertIn("tall_layer ratio 1.200x pooled, at least 1.200x of the 1.400x ceiling (within)", lines[0])

    def test_the_geometric_mean_of_the_pairs_is_judged(self):
        base = pool("a", layer1(*[0.06] * 10))
        # Pairs read 1.0 and 1.12 in turn: geometric mean sqrt(1.12) = 1.058, over 1.05.
        branch = pool("b", layer1(*[0.06, 0.0672] * 5))
        lines, over = c.judge(base, branch)
        self.assertTrue(over)
        self.assertIn(f"{math.sqrt(1.12):.3f}x", lines[0])
        _, within = c.judge(base, branch, limit=1.06)
        self.assertFalse(within)

    def test_a_pair_is_its_own_runs_whatever_the_level_of_another_pair(self):
        # The machine is 20% slower for pairs 6 to 10; each pair's two runs see the same machine, so the bands match.
        runs = [{L1: 0.06, REF: 0.05}] * 5 + [{L1: 0.072, REF: 0.06}] * 5
        _, over = c.judge(pool("a", runs), pool("b", runs))
        self.assertFalse(over)

    def test_a_ten_percent_slower_band_is_over(self):
        lines, over = c.judge(pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.066] * 10)))
        self.assertTrue(over)
        self.assertIn("1.100x", lines[0])
        self.assertTrue(lines[0].endswith("(over)"))

    def test_a_band_over_its_ceiling_is_over_however_it_pairs(self):
        # Layer 1 at 1.5x the reference in both trees: no change against main, but over the 1.40x ceiling.
        dear = layer1(*[0.075] * 10)
        lines, over = c.judge(pool("a", dear), pool("b", dear))
        self.assertTrue(over)
        self.assertIn("1.000x the base", lines[0])
        self.assertIn("at least 1.500x of the 1.400x ceiling (over)", lines[0])

    def test_the_ceiling_is_judged_on_the_runs_lower_bound(self):
        # Runs at 1.2x and 1.6x the reference in turn: the mean 1.4x is over the ceiling, but the runs disagree.
        runs = layer1(*[0.06, 0.08] * 5)
        _, over = c.judge(pool("a", runs), pool("b", runs))
        self.assertFalse(over)

    def test_a_ratcheted_band_has_its_own_ceiling(self):
        heights_runs = [{"campaign_layer_2": 0.08, REF: 0.05}] * 10
        lines, over = c.judge(pool("a", heights_runs), pool("b", heights_runs))
        self.assertFalse(over)
        self.assertIn("at least 1.600x of the 1.837x ceiling (within)", lines[0])

    def test_too_few_pairs_are_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "8 pairs; the gate judges 10"):
            c.judge(pool("a", layer1(*[0.06] * 8)), pool("b", layer1(*[0.06] * 8)))

    def test_an_odd_number_of_pairs_is_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "11 pairs: an even number"):
            c.judge(pool("a", layer1(*[0.06] * 11)), pool("b", layer1(*[0.06] * 11)))

    def test_pools_of_other_run_counts_do_not_pair(self):
        with self.assertRaisesRegex(c.Unjudged, "12 and 10 runs"):
            c.judge(pool("a", layer1(*[0.06] * 12)), pool("b", layer1(*[0.06] * 10)))

    def test_unequal_rounds_are_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "rounds across the runs"):
            c.judge(pool("a", layer1(*[0.06] * 10), rounds=2), pool("b", layer1(*[0.06] * 10), rounds=4))

    def test_an_odd_number_of_rounds_is_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "odd number of rounds"):
            c.judge(pool("a", layer1(*[0.06] * 10), rounds=3), pool("b", layer1(*[0.06] * 10), rounds=3))

    def test_a_band_of_another_height_in_the_branch_is_not_judged(self):
        taller = dict(HEIGHTS, campaign_layer_1=208)
        with self.assertRaisesRegex(c.Unjudged, "campaign_layer_1 is 192 rows in the base and 208 in the branch"):
            c.judge(pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.06] * 10), heights=taller))

    def test_a_band_the_branch_lost_is_not_judged(self):
        base = pool("a", [{L1: 0.06, "campaign_layer_2": 0.08, REF: 0.05}] * 10)
        with self.assertRaisesRegex(c.Unjudged, "no readings of campaign_layer_2"):
            c.judge(base, pool("b", layer1(*[0.06] * 10)))

    def test_a_branch_without_the_reference_is_not_judged(self):
        bare = [{L1: 0.06}] * 10
        with self.assertRaisesRegex(c.Unjudged, "no tall_layer"):
            c.judge(pool("a", bare), pool("b", bare))

    def test_a_round_order_effect_cancels_in_the_mean(self):
        # Every run reads each world 15% dearer in its odd rounds; the mean of an even number weighs both alike.
        def skewed(tree):
            out = []
            for r in readings(tree, layer1(*[0.06] * 10), rounds=4):
                odd = sum(1 for o in out if (o.run, o.world) == (r.run, r.world)) % 2 == 0
                out.append(c.Reading(r.run, r.tree, r.columns, r.world, r.height, r.cpu * (1.15 if odd else 1.0)))
            return c.Pool(tree, out)

        lines, over = c.judge(skewed("a"), skewed("b"))
        self.assertFalse(over)
        self.assertIn("1.000x the base", lines[0])

    def test_a_pool_of_two_trees_is_refused(self):
        mixed = readings("a", layer1(*[0.06] * 3)) + readings("x", layer1(*[0.06] * 3))
        with self.assertRaisesRegex(c.Unjudged, "2 trees"):
            c.Pool("base", mixed)

    def test_a_new_band_is_held_to_the_reference_bar(self):
        base = pool("a", [{REF: 0.05}] * 10)
        lines, over = c.judge(base, pool("b", layer1(*[0.05] * 10)))
        self.assertFalse(over)
        self.assertIn("campaign_layer_1: new band", lines[0])
        _, over = c.judge(base, pool("b", layer1(*[0.06] * 10)))
        self.assertTrue(over)

    def test_the_lower_bound_takes_the_t_of_ten_or_more_runs(self):
        values = [1.0, 1.2] * 6
        mean = sum(values) / len(values)
        sd = math.sqrt(sum((v - mean) ** 2 for v in values) / (len(values) - 1))
        self.assertAlmostEqual(c.lower_bound(values), mean - c.T90_LIMIT * sd / math.sqrt(len(values)))
        self.assertAlmostEqual(c.lower_bound([1.0, 1.2]), 1.1 - c.T90[0] * math.sqrt(0.02) / math.sqrt(2))
        self.assertEqual(c.lower_bound([1.3]), 1.3)

    def test_a_band_not_reached_is_printed_and_not_judged(self):
        def runs(layer_2):
            return [{L1: 0.06, "campaign_layer_2": layer_2, REF: 0.05}] * 10

        base, branch = pool("a", runs(0.06)), pool("b", runs(0.0672))
        self.assertTrue(c.judge(base, branch)[1])
        reach = {L1: (True, "its ore"), "campaign_layer_2": (False, "none of it"), "campaign_layer_3": (False, "nor it")}
        lines, over = c.judge(base, branch, reach=reach)
        self.assertFalse(over)
        self.assertEqual(lines[1], "campaign_layer_2: not reached: none of it (read 1.120x, not judged)")
        self.assertEqual(lines[2], "campaign_layer_3: not reached: nor it")
        lines, over = c.judge(base, branch, reach={L1: (False, "no"), "campaign_layer_2": (True, "yes")})
        self.assertTrue(over)

    def test_a_reached_band_the_pools_lack_is_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "reaches campaign_layer_2, which the pools do not hold"):
            c.judge(
                pool("a", layer1(*[0.06] * 10)),
                pool("b", layer1(*[0.06] * 10)),
                reach={L1: (True, ""), "campaign_layer_2": (True, "")},
            )

    def test_a_measured_band_the_reach_does_not_name_is_judged(self):
        base, branch = pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.066] * 10))
        _, over = c.judge(base, branch, reach={"campaign_layer_2": (False, "no")})
        self.assertTrue(over)

    def test_a_mean_near_the_limit_says_so_and_what_would_settle_it(self):
        base = pool("a", layer1(*[0.06] * 10))

        def judged(low, high):
            return c.judge(base, pool("b", layer1(*[0.06 * low, 0.06 * high] * 5)))

        # Pairs of 0.95 and 1.13: mean 1.036x, sd 0.0914, standard error 0.0289, and 1.05x is 0.0133 off.
        (line,), over = judged(0.95, 1.13)
        self.assertFalse(over)
        self.assertIn("sd of log 0.091, standard error 0.029; 1.05x is within one standard error of the mean", line)
        self.assertIn("a new run of about 48 pairs would settle it at this scatter", line)
        # The verdict does not ease on the far side of the limit.
        (line,), over = judged(0.97, 1.15)
        self.assertTrue(over)
        self.assertIn("within one standard error", line)
        (line,), _ = judged(0.95, 1.1604)
        self.assertIn("no run of 200 pairs or fewer would settle it", line)
        (line,), _ = judged(0.99, 1.01)
        self.assertNotIn("within one standard error", line)

    def test_a_reach_file_that_does_not_read_is_not_judged(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "reach"
            path.write_text("campaign_layer_1\treached\tits ore\n", encoding="utf-8")
            self.assertEqual(c.read_reach(path), {L1: (True, "its ore")})
            for bad in ("campaign_layer_1\tmaybe\twhy\n", "campaign_layer_1\n", "campaign_layer_1\tnot reached\tno\n", ""):
                path.write_text(bad, encoding="utf-8")
                with self.assertRaises(c.Unjudged):
                    c.read_reach(path)

    def test_main_prints_every_band_and_exits_by_the_verdict(self):
        with tempfile.TemporaryDirectory() as tmp:
            files = []
            for name, value in (("a", 0.06), ("b", 0.066)):
                path = Path(tmp) / f"{name}.tsv"
                rows = readings(name, layer1(*[value] * 10))
                path.write_text(
                    "".join(f"{r.run}\t{r.tree}\t{r.columns}\t{r.world}\t{r.height}\t{r.cpu}\n" for r in rows),
                    encoding="utf-8")
                files.append(str(path))
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(c.main(["cost_pair.py", *files]), 1)
                self.assertEqual(c.main(["cost_pair.py", files[0], files[0]]), 0)
                self.assertEqual(c.main(["cost_pair.py", files[0], str(Path(tmp) / "missing.tsv")]), 2)
                reach = Path(tmp) / "reach"
                reach.write_text("campaign_layer_1\treached\tits ore\ncampaign_layer_2\tnot reached\tnone\n", encoding="utf-8")
                self.assertEqual(c.main(["cost_pair.py", *files, str(reach)]), 1)
            self.assertIn("[cost-pair] campaign_layer_2: not reached: none", out.getvalue())
            self.assertIn("[cost-pair] judged: over", out.getvalue())
            self.assertIn("[cost-pair] not judged:", out.getvalue())


if __name__ == "__main__":
    unittest.main()
