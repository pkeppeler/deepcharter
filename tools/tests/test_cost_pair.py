import contextlib
import io
import math
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import cost_pair as c  # noqa: E402

HEIGHTS = {"campaign_layer_1": 192, "campaign_layer_1_floor": 16, "tall_layer": 2048, "tall_layer_floor": 16}


def readings(tree, run_marginals, worlds=("campaign_layer_1",), rounds=2, floor_cpu=5.0):
    """Readings whose every run of every world reads its band's marginal per row exactly, over a constant floor."""
    out = []
    for index, marginals in enumerate(run_marginals):
        run = f"{tree}-run{index}"
        for world in worlds:
            floor = world + c.FLOOR
            rows = HEIGHTS[world] - HEIGHTS[floor]
            for _ in range(rounds):
                out.append(c.Reading(run, tree, 289, world, HEIGHTS[world], floor_cpu + marginals[world] * rows))
                out.append(c.Reading(run, tree, 289, floor, HEIGHTS[floor], floor_cpu))
    return out


def pool(name, run_marginals, **kwargs):
    return c.Pool(name, readings(name, run_marginals, **kwargs))


def layer1(*values):
    return [{"campaign_layer_1": v} for v in values]


class CostPairTest(unittest.TestCase):
    def test_equal_trees_are_within(self):
        lines, over = c.judge(pool("a", layer1(*[0.06] * 6)), pool("b", layer1(*[0.06] * 6)))
        self.assertFalse(over)
        self.assertIn("1.000x the base", lines[0])

    def test_the_geometric_mean_of_the_pairs_is_judged(self):
        base = pool("a", layer1(*[0.06] * 6))
        # Pairs read 1.0 and 1.12 in turn: geometric mean sqrt(1.12) = 1.058, over 1.05.
        branch = pool("b", layer1(*[0.06, 0.0672] * 3))
        lines, over = c.judge(base, branch)
        self.assertTrue(over)
        self.assertIn(f"{math.sqrt(1.12):.3f}x", lines[0])
        _, within = c.judge(base, branch, limit=1.06)
        self.assertFalse(within)

    def test_a_pair_is_its_own_runs_whatever_the_level_of_another_pair(self):
        # The machine is 20% slower for pairs 4 to 6; each pair's two runs see the same machine, so the bands match.
        values = [0.06] * 3 + [0.072] * 3
        _, over = c.judge(pool("a", layer1(*values)), pool("b", layer1(*values)))
        self.assertFalse(over)

    def test_a_ten_percent_slower_band_is_over(self):
        lines, over = c.judge(pool("a", layer1(*[0.06] * 6)), pool("b", layer1(*[0.066] * 6)))
        self.assertTrue(over)
        self.assertIn("1.100x", lines[0])
        self.assertTrue(lines[0].endswith("(over)"))

    def test_too_few_pairs_are_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "5 pairs; the gate judges 6"):
            c.judge(pool("a", layer1(*[0.06] * 5)), pool("b", layer1(*[0.06] * 5)))

    def test_pools_of_other_run_counts_do_not_pair(self):
        with self.assertRaisesRegex(c.Unjudged, "7 and 6 runs"):
            c.judge(pool("a", layer1(*[0.06] * 7)), pool("b", layer1(*[0.06] * 6)))

    def test_unequal_rounds_are_not_judged(self):
        with self.assertRaisesRegex(c.Unjudged, "rounds across the runs"):
            c.judge(pool("a", layer1(*[0.06] * 6), rounds=2), pool("b", layer1(*[0.06] * 6), rounds=3))

    def test_a_pool_of_two_trees_is_refused(self):
        mixed = readings("a", layer1(*[0.06] * 3)) + readings("x", layer1(*[0.06] * 3))
        with self.assertRaisesRegex(c.Unjudged, "2 trees"):
            c.Pool("base", mixed)

    def test_a_new_band_is_held_to_the_reference_bar(self):
        both = ("campaign_layer_1", "tall_layer")
        base = pool("a", [{"tall_layer": 0.05}] * 6, worlds=("tall_layer",))
        cheap = pool("b", [{"campaign_layer_1": 0.05, "tall_layer": 0.05}] * 6, worlds=both)
        lines, over = c.judge(base, cheap)
        self.assertFalse(over)
        self.assertIn("campaign_layer_1: new band", lines[0])
        dear = pool("b", [{"campaign_layer_1": 0.07, "tall_layer": 0.05}] * 6, worlds=both)
        _, over = c.judge(base, dear)
        self.assertTrue(over)

    def test_a_new_band_without_the_reference_is_not_judged(self):
        base = pool("a", [{"tall_layer": 0.05}] * 6, worlds=("tall_layer",))
        with self.assertRaisesRegex(c.Unjudged, "is new"):
            c.judge(base, pool("b", layer1(*[0.05] * 6)))

    def test_the_reference_ratio_is_tracked_not_judged(self):
        both = ("campaign_layer_1", "tall_layer")
        # Each tree reads layer 1 at 1.4x the reference: over ADR 0086's bar, but the gate is the pair.
        runs = [{"campaign_layer_1": 0.07, "tall_layer": 0.05}] * 6
        lines, over = c.judge(pool("a", runs, worlds=both), pool("b", runs, worlds=both))
        self.assertFalse(over)
        self.assertIn("tall_layer ratio (tracked) 1.400x, base 1.400x", lines[0])

    def test_main_prints_every_band_and_exits_by_the_verdict(self):
        with tempfile.TemporaryDirectory() as tmp:
            files = []
            for name, value in (("a", 0.06), ("b", 0.066)):
                path = Path(tmp) / f"{name}.tsv"
                rows = readings(name, layer1(*[value] * 6))
                path.write_text(
                    "".join(f"{r.run}\t{r.tree}\t{r.columns}\t{r.world}\t{r.height}\t{r.cpu}\n" for r in rows),
                    encoding="utf-8")
                files.append(str(path))
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(c.main(["cost_pair.py", *files]), 1)
                self.assertEqual(c.main(["cost_pair.py", files[0], files[0]]), 0)
                self.assertEqual(c.main(["cost_pair.py", files[0], str(Path(tmp) / "missing.tsv")]), 2)
            self.assertIn("[cost-pair] judged: over", out.getvalue())
            self.assertIn("[cost-pair] not judged:", out.getvalue())


if __name__ == "__main__":
    unittest.main()
