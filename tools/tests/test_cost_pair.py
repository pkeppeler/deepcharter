import contextlib
import io
import math
import re
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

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
L2 = "campaign_layer_2"
REF = "tall_layer"


def readings(tree, run_marginals, rounds=2, floor_cpu=5.0, heights=HEIGHTS, start=0, columns=289):
    """Readings whose every run of every world reads its band's marginal per row exactly, over a constant floor."""
    out = []
    for index, marginals in enumerate(run_marginals, start):
        run = f"{tree}-run{index}"
        for world, marginal in marginals.items():
            floor = world + c.FLOOR
            rows = heights[world] - heights[floor]
            for _ in range(rounds):
                out.append(c.Reading(run, tree, columns, world, heights[world], floor_cpu + marginal * rows))
                out.append(c.Reading(run, tree, columns, floor, heights[floor], floor_cpu))
    return out


def pool(name, run_marginals, **kwargs):
    return c.Pool(name, readings(name, run_marginals, **kwargs))


def layer1(*values, reference=0.05):
    """Runs of layer 1 at each value, beside the reference at 0.05 (layer 1 at 0.06 is 1.2x it)."""
    return [{L1: v, REF: reference} for v in values]


def judge(base, branch, reach=None, full=None, new=(), **kwargs):
    """The judge's verdict where every band of the branch is reached, so its pairs' runs started every world."""
    return c.judge(base, branch, reach or {band: (True, "") for band in branch.bands()}, full, new, **kwargs)


def lacks(base, branch, reach, full, new=()):
    return c.missing_runs(base, branch, reach, full, new)


# Where layer 1 is new, the pairs hold layer 2 and the reference alone.
OLD = [{L2: 0.06, REF: 0.05}] * 10
WITH_NEW = {L1: (True, ""), L2: (True, "")}


def old_pairs():
    return pool("a", OLD), pool("b", OLD)


def bands(layer_1, layer_2=0.06, reference=0.05):
    """A run of every world of a tree of two bands."""
    return {L1: layer_1, L2: layer_2, REF: reference}


FOUR = dict(HEIGHTS, campaign_layer_3=256, campaign_layer_3_floor=16)


def full(*ratios, heights=HEIGHTS, tree="b", rounds=2, columns=289):
    """Runs of every world of `heights`, layer 1 at each ratio to the reference."""
    worlds = [w for w in heights if not w.endswith(c.FLOOR) and w not in (L1, REF)]
    runs = [{L1: 0.05 * ratio, REF: 0.05, **{w: 0.06 for w in worlds}} for ratio in ratios]
    return pool(tree, runs, heights=heights, rounds=rounds, start=100, columns=columns)


# Layer 1 is reached and layer 2 is not, so pairs of layer 1 and the reference are a short list.
SHORT = {L1: (True, "its ore"), L2: (False, "none of it")}


class CostPairTest(unittest.TestCase):
    def test_equal_trees_are_within(self):
        lines, over = judge(pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.06] * 10)))
        self.assertFalse(over)
        self.assertIn("1.000x the base", lines[0])
        self.assertIn(f"tall_layer ratio over 10 runs of every world 1.200x pooled (runs {' '.join(['1.200'] * 10)}), at least 1.200x of the 1.400x ceiling (within)", lines[0])

    def test_the_geometric_mean_of_the_pairs_is_judged(self):
        base = pool("a", layer1(*[0.06] * 10))
        # Pairs read 1.0 and 1.12 in turn: geometric mean sqrt(1.12) = 1.058, over 1.05.
        branch = pool("b", layer1(*[0.06, 0.0672] * 5))
        lines, over = judge(base, branch)
        self.assertTrue(over)
        self.assertIn(f"{math.sqrt(1.12):.3f}x", lines[0])
        _, within = judge(base, branch, limit=1.06)
        self.assertFalse(within)

    def test_a_pair_is_its_own_runs_whatever_the_level_of_another_pair(self):
        # The machine is 20% slower for pairs 6 to 10; each pair's two runs see the same machine, so the bands match.
        runs = [{L1: 0.06, REF: 0.05}] * 5 + [{L1: 0.072, REF: 0.06}] * 5
        _, over = judge(pool("a", runs), pool("b", runs))
        self.assertFalse(over)

    def test_a_ten_percent_slower_band_is_over(self):
        lines, over = judge(pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.066] * 10)))
        self.assertTrue(over)
        self.assertIn("1.100x", lines[0])
        self.assertTrue(lines[0].endswith("(over)"))

    def test_a_band_over_its_ceiling_is_over_however_it_pairs(self):
        # Layer 1 at 1.5x the reference in both trees: no change against main, but over the 1.40x ceiling.
        dear = layer1(*[0.075] * 10)
        lines, over = judge(pool("a", dear), pool("b", dear))
        self.assertTrue(over)
        self.assertIn("1.000x the base", lines[0])
        self.assertIn("at least 1.500x of the 1.400x ceiling (over)", lines[0])

    def test_the_ceiling_is_judged_on_the_runs_lower_bound(self):
        # Runs at 1.2x and 1.6x the reference in turn: the mean 1.4x is over the ceiling, but the runs disagree.
        runs = layer1(*[0.06, 0.08] * 5)
        _, over = judge(pool("a", runs), pool("b", runs))
        self.assertFalse(over)

    def test_a_ratcheted_band_has_its_own_ceiling(self):
        heights_runs = [{"campaign_layer_2": 0.068, REF: 0.05}] * 10
        lines, over = judge(pool("a", heights_runs), pool("b", heights_runs))
        self.assertFalse(over)
        self.assertIn("at least 1.360x of the 1.393x ceiling (within)", lines[0])

    def test_each_ratchet_of_the_cost_test_is_a_ceiling_of_its_figure_plus_15_percent(self):
        source = Path(__file__).resolve().parents[2] / (
            "src/gametest/java/io/github/pkeppeler/deepcharter/test/CampaignCostTest.java"
        )
        ratchets = re.findall(r"new Ratchet\(CampaignBands\.(\w+), ([\d.]+), \d+\)", source.read_text(encoding="utf-8"))
        ceilings = {f"campaign_{band.lower()}": round(float(measured) * c.BAR, 3) for band, measured in ratchets}
        self.assertEqual(c.CEILINGS, ceilings)

    def test_too_few_pairs_are_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "8 pairs; the gate judges 10"):
            judge(pool("a", layer1(*[0.06] * 8)), pool("b", layer1(*[0.06] * 8)))

    def test_an_odd_number_of_pairs_is_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "11 pairs: an even number"):
            judge(pool("a", layer1(*[0.06] * 11)), pool("b", layer1(*[0.06] * 11)))

    def test_pools_of_other_run_counts_do_not_pair(self):
        with self.assertRaisesRegex(c.Unjudged, "12 and 10 runs"):
            judge(pool("a", layer1(*[0.06] * 12)), pool("b", layer1(*[0.06] * 10)))

    def test_unequal_rounds_are_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "rounds across the runs"):
            judge(pool("a", layer1(*[0.06] * 10), rounds=2), pool("b", layer1(*[0.06] * 10), rounds=4))

    def test_an_odd_number_of_rounds_is_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "odd number of rounds"):
            judge(pool("a", layer1(*[0.06] * 10), rounds=3), pool("b", layer1(*[0.06] * 10), rounds=3))

    def test_a_band_of_another_height_in_the_branch_is_not_judged(self):
        taller = dict(HEIGHTS, campaign_layer_1=208)
        with self.assertRaisesRegex(c.Unjudged, "campaign_layer_1 is 192 rows in the base and 208 in the branch"):
            judge(pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.06] * 10), heights=taller))

    def test_a_world_that_one_tree_alone_ran_in_a_pair_is_not_judged(self):
        both, one = [bands(0.06)] * 10, layer1(*[0.06] * 10)
        # The reach names no layer 2, or names it as new: neither lets pairs through that ran other worlds.
        for base, branch in ((one, both), (both, one), (both, [*both[:9], one[0]])):
            for new in ((), (L2,)):
                with self.subTest(base=len(base[-1]), branch=len(branch[-1]), new=new), self.assertRaisesRegex(
                    c.Unjudged, r"pair (1|10) ran campaign_layer_2, campaign_layer_2_floor in one tree alone"
                ):
                    judge(pool("a", base), pool("b", branch), {L1: (True, "")}, full(*[1.0] * 10), new)

    def test_a_pair_that_ran_its_worlds_in_two_orders_is_not_judged(self):
        turned = [{REF: 0.05, L1: 0.06}] * 10
        with self.assertRaisesRegex(c.Unjudged, "pair 1 ran its worlds in another order in each tree"):
            judge(pool("a", layer1(*[0.06] * 10)), pool("b", turned))

    def test_a_branch_without_the_reference_is_not_judged(self):
        bare = [{L1: 0.06}] * 10
        with self.assertRaisesRegex(c.Unjudged, "no tall_layer"):
            judge(pool("a", bare), pool("b", bare))

    def test_a_round_order_effect_cancels_in_the_mean(self):
        # Every run reads each world 15% dearer in its odd rounds; the mean of an even number weighs both alike.
        def skewed(tree):
            out = []
            for r in readings(tree, layer1(*[0.06] * 10), rounds=4):
                odd = sum(1 for o in out if (o.run, o.world) == (r.run, r.world)) % 2 == 0
                out.append(c.Reading(r.run, r.tree, r.columns, r.world, r.height, r.cpu * (1.15 if odd else 1.0)))
            return c.Pool(tree, out)

        lines, over = judge(skewed("a"), skewed("b"))
        self.assertFalse(over)
        self.assertIn("1.000x the base", lines[0])

    def test_a_pool_of_two_trees_is_refused(self):
        mixed = readings("a", layer1(*[0.06] * 3)) + readings("x", layer1(*[0.06] * 3))
        with self.assertRaisesRegex(c.Unjudged, "2 trees"):
            c.Pool("base", mixed)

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
        self.assertTrue(judge(base, branch)[1])
        reach = {L1: (True, "its ore"), "campaign_layer_2": (False, "none of it"), "campaign_layer_3": (False, "nor it")}
        lines, over = judge(base, branch, reach, full(*[1.2] * c.FULL_RUNS, heights=FOUR))
        self.assertFalse(over)
        self.assertEqual(lines[1], "campaign_layer_2: not reached: none of it (read 1.120x, not judged)")
        self.assertEqual(lines[2], "campaign_layer_3: not reached: nor it")
        lines, over = judge(base, branch, reach={L1: (False, "no"), "campaign_layer_2": (True, "yes")})
        self.assertTrue(over)

    def test_a_reached_band_the_pools_lack_is_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "reaches campaign_layer_2, which the pools do not hold"):
            judge(
                pool("a", layer1(*[0.06] * 10)),
                pool("b", layer1(*[0.06] * 10)),
                reach={L1: (True, ""), "campaign_layer_2": (True, "")},
            )

    def test_a_measured_band_the_reach_does_not_name_is_judged(self):
        base, branch = pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.066] * 10))
        runs = pool("b", [bands(0.066)] * c.FULL_RUNS, start=50)
        _, over = judge(base, branch, {"campaign_layer_2": (False, "no")}, runs)
        self.assertTrue(over)

    def test_the_ceiling_of_a_short_list_is_judged_on_the_full_list_runs(self):
        # Main's figures of #2516: 1.54x with 4 worlds started, 0.97x with every one.
        base, branch = pool("a", layer1(*[0.077] * 10)), pool("b", layer1(*[0.077] * 10))
        lines, over = judge(base, branch, SHORT, full(0.96, 0.97, 0.98))
        self.assertFalse(over)
        self.assertIn("tall_layer ratio over 3 runs of every world 0.970x pooled (runs 0.960 0.970 0.980), each at most"
                      " 0.980x of the 1.400x ceiling (within)", lines[0])
        # A full list over the ceiling is over, however well the short one reads.
        cheap = pool("b", layer1(*[0.077] * 10, reference=0.08))
        lines, over = judge(base, cheap, SHORT, full(*[1.5] * 10))
        self.assertTrue(over)
        self.assertIn("at least 1.500x of the 1.400x ceiling (over)", lines[0])

    def test_the_paired_rule_stays_on_the_pairs(self):
        base, branch = pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.066] * 10))
        lines, over = judge(base, branch, SHORT, full(0.97, 0.97, 0.97))
        self.assertTrue(over)
        self.assertIn("1.100x the base per filled row (geometric mean of 10 pairs", lines[0])

    def test_a_short_list_without_its_full_list_runs_is_not_judged(self):
        short = pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.06] * 10))
        for runs in (None, full(1.2), full(1.2, 1.2)):
            taken = len(runs.runs) if runs else 0
            with self.assertRaisesRegex(c.Unjudged, f"holds {taken} of the 3 .*campaign_layer_1.*cost-pair.sh --resume"):
                judge(*short, SHORT, runs)
            self.assertEqual(lacks(*short, SHORT, runs), 3 - taken)
        self.assertEqual(lacks(*short, SHORT, full(1.2, 1.2, 1.2)), 0)
        # Pairs that started every world are full-list runs themselves.
        every = pool("a", [bands(0.06)] * 10), pool("b", [bands(0.06)] * 10)
        self.assertEqual(lacks(*every, SHORT, None), 0)
        self.assertFalse(judge(*every, SHORT)[1])

    def test_three_runs_settle_the_ceiling_only_when_each_is_under_it(self):
        short = pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.06] * 10))
        self.assertFalse(judge(*short, SHORT, full(1.2, 1.3, 1.39))[1])
        # All over 1.40x, and their lower bound is under it: the ten are taken, the three among them.
        dear = (1.42, 1.43, 1.58)
        self.assertLess(c.lower_bound(dear), c.CEILING)
        for taken, missing in ((dear, 7), ((1.2, 1.2, 1.41), 7), ((1.2,) * 4, 6), ((1.2,) * 9, 1)):
            with self.subTest(taken=taken):
                self.assertEqual(lacks(*short, SHORT, full(*taken)), missing)
                with self.assertRaisesRegex(c.Unjudged, f"holds {len(taken)} of the 10 runs of every world"):
                    judge(*short, SHORT, full(*taken))
        # A band truly 5% over its ceiling, its runs scattering by 5%, is over on the ten, as it was before #2516.
        lines, over = judge(*short, SHORT, full(*dear, 1.38, 1.52, 1.47, 1.40, 1.55, 1.44, 1.51))
        self.assertTrue(over)
        self.assertIn("(runs 1.420 1.430 1.580", lines[0])
        # One dear run of ten is not.
        self.assertFalse(judge(*short, SHORT, full(1.41, *[1.2] * 9))[1])

    def test_a_new_band_is_held_to_its_bar_on_the_full_list_runs(self):
        pairs = old_pairs()

        def verdict(*ratios):
            return judge(*pairs, WITH_NEW, full(*ratios), (L1,))

        lines, over = verdict(*[1.1] * 10)
        self.assertFalse(over)
        self.assertIn("campaign_layer_1: new band, tall_layer ratio over 10 runs of every world 1.100x", lines[0])
        self.assertIn("at least 1.100x of 1.15x (within)", lines[0])
        self.assertIn("campaign_layer_2: 1.000x the base", lines[1])
        lines, over = verdict(*[1.2] * 10)
        self.assertTrue(over)
        self.assertIn("of 1.15x (over)", lines[0])
        # Three runs settle it when each is at or under the bar, as they do a ceiling; one over it asks for the ten.
        lines, over = verdict(1.1, 1.1, 1.14)
        self.assertFalse(over)
        self.assertIn("each at most 1.140x of 1.15x (within)", lines[0])
        for ratios, more in (((), 3), ((1.1, 1.1), 1), ((1.1, 1.1, 1.14), 0), ((1.1, 1.1, 1.16), 7), ((1.1,) * 9, 1)):
            with self.subTest(ratios=ratios):
                self.assertEqual(lacks(*pairs, WITH_NEW, full(*ratios) if ratios else None, (L1,)), more)
        with self.assertRaisesRegex(c.Unjudged, "holds 3 of the 10 runs"):
            verdict(1.1, 1.1, 1.16)

    def test_a_ceilings_entry_holds_a_new_band_too(self):
        pairs = old_pairs()

        def new_band(ratio):
            lines, over = judge(*pairs, WITH_NEW, full(*[ratio] * 10), (L1,))
            return lines[0], over

        with mock.patch.dict(c.CEILINGS, {L1: 1.5}):
            line, over = new_band(1.45)
            self.assertFalse(over)
            self.assertIn("at least 1.450x of 1.50x (within)", line)
            self.assertTrue(new_band(1.55)[1])
        # With no entry a new band is held to the bar, and a band of both trees to the ceiling.
        line, over = new_band(1.2)
        self.assertTrue(over)
        self.assertIn("of 1.15x (over)", line)
        self.assertEqual([c.ceiling_of(b, (L1,)) for b in (L1, L2, "campaign_layer_3")], [c.BAR, 1.393, c.CEILING])

    def test_a_new_band_is_only_one_the_caller_names_and_the_pairs_lack(self):
        # A band of both trees that was left out of the pairs would pass as new without its paired rule.
        with self.assertRaisesRegex(c.Unjudged, "reaches campaign_layer_1, which the pools do not hold"):
            judge(*old_pairs(), WITH_NEW, full(*[1.0] * 10))
        with self.assertRaisesRegex(c.Unjudged, "campaign_layer_1 is called new, and the base's runs hold it"):
            judge(pool("a", [bands(0.05)] * 10), pool("b", [bands(0.05)] * 10), WITH_NEW, None, (L1,))
        # Full-list runs without the new band are not runs of every world.
        with self.assertRaisesRegex(c.Unjudged, "did not start campaign_layer_1, campaign_layer_1_floor"):
            judge(*old_pairs(), WITH_NEW, pool("b", OLD, start=100), (L1,))

    def test_full_list_runs_that_are_not_what_they_say_are_refused(self):
        short = pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.06] * 10))
        for runs, why in (
            (pool("b", layer1(*[0.06] * 3), start=100), "did not start campaign_layer_2, campaign_layer_2_floor"),
            (full(1.2, 1.2, 1.2, heights=FOUR), "started campaign_layer_3, campaign_layer_3_floor beside"),
            (full(1.2, 1.2, 1.2, tree="x"), "2 trees"),
            (full(1.2, 1.2, 1.2, rounds=4), r"\[4\] rounds of a world"),
            (full(1.2, 1.2, 1.2, columns=121), r"of \[121\] columns, the pairs' of \[289\]"),
            (full(1.2, 1.2, 1.2, heights=dict(HEIGHTS, campaign_layer_1=208)), "two heights"),
        ):
            with self.subTest(why=why), self.assertRaisesRegex(c.Unjudged, f"{why}.*move <dir>/full.tsv away"):
                judge(*short, SHORT, runs)
        # The pairs' own runs again are no new readings.
        every = pool("a", [bands(0.06)] * 10), pool("b", [bands(0.06)] * 10)
        with self.assertRaisesRegex(c.Unjudged, "b-run0 is in both"):
            judge(*every, SHORT, every[1])

    def test_pairs_that_cannot_be_judged_ask_for_no_full_list_run(self):
        with self.assertRaisesRegex(c.Unjudged, "8 pairs"):
            lacks(pool("a", layer1(*[0.06] * 8)), pool("b", layer1(*[0.06] * 8)), SHORT, None)
        with self.assertRaisesRegex(c.Unjudged, "reaches campaign_layer_2"):
            lacks(pool("a", layer1(*[0.06] * 10)), pool("b", layer1(*[0.06] * 10)), {L2: (True, "")}, None)

    def test_a_mean_near_the_limit_says_so_and_what_would_settle_it(self):
        base = pool("a", layer1(*[0.06] * 10))

        def judged(low, high):
            return judge(base, pool("b", layer1(*[0.06 * low, 0.06 * high] * 5)))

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
            def write(name, rows):
                path = Path(tmp) / name
                path.write_text(
                    "".join(f"{r.run}\t{r.tree}\t{r.columns}\t{r.world}\t{r.height}\t{r.cpu}\n" for r in rows),
                    encoding="utf-8")
                return str(path)

            a, b = (write(name, readings(name, layer1(*[value] * 10))) for name, value in (("a", 0.06), ("b", 0.066)))
            reach = Path(tmp) / "reach"
            reach.write_text("campaign_layer_1\treached\tits ore\ncampaign_layer_2\tnot reached\tnone\n", encoding="utf-8")
            full_a, full_b = (write(f"full-{name}", full(1.2, 1.2, 1.2, tree=name).readings) for name in "ab")
            absent = str(Path(tmp) / "missing.tsv")

            def run(*args):
                out = io.StringIO()
                with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
                    return c.main(["cost_pair.py", *args]), out.getvalue()

            status, out = run(a, b, str(reach), full_b)
            self.assertEqual(status, 1)
            self.assertIn("[cost-pair] campaign_layer_2: not reached: none", out)
            self.assertIn("[cost-pair] judged: over", out)
            self.assertEqual(run(a, a, str(reach), full_a)[0], 0)
            status, out = run(a, a, str(reach), absent)
            self.assertEqual(status, 2)
            self.assertIn("[cost-pair] not judged:", out)
            self.assertNotIn("within", out)
            self.assertEqual(run(a, absent, str(reach), full_a)[0], 2)
            mixed = write("mixed", full(1.2, tree="a").readings + full(1.2, tree="b").readings)
            status, out = run(a, a, str(reach), mixed)
            self.assertEqual(status, 2)
            self.assertRegex(out, "2 trees.*move <dir>/full.tsv away")
            self.assertEqual(run("--missing", a, a, str(reach), absent), (0, "3\n"))
            self.assertEqual(run("--missing", a, a, str(reach), full_a), (0, "0\n"))
            self.assertEqual(run("--missing", a, absent, str(reach), full_a)[0], 2)
            self.assertEqual(run(a, b)[0], 2)
            # The words after the pools name the new bands.
            old = write("old", readings("a", OLD))
            reach.write_text("campaign_layer_1\treached\tnew\ncampaign_layer_2\treached\tany\n", encoding="utf-8")
            ten = write("ten", full(*[1.1] * 10, tree="a").readings)
            self.assertEqual(run("--missing", old, old, str(reach), absent, L1), (0, "3\n"))
            status, out = run(old, old, str(reach), ten, L1)
            self.assertEqual(status, 0)
            self.assertIn("campaign_layer_1: new band", out)


if __name__ == "__main__":
    unittest.main()
