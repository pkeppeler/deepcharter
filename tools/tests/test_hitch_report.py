"""tools/hitch/report.py: how a late server tick counts, and what it reads out of a run's collector log (#1175)."""
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools" / "hitch"))
import report  # noqa: E402

GC_LOG = """[1.000s] GC(0) Pause Young (Normal) (G1 Evacuation Pause) 1024M->100M(2048M) 20.000ms
[2.000s] GC(1) Pause Remark 300M->300M(2048M) 5.000ms
[3.000s] GC(2) Pause Full (G1 Compaction Pause) 2348M->500M(4096M) 400.000ms
[3.000s] GC(2) Concurrent Mark Cycle 900.000ms
"""


def region(world, used):
    folder = world / "dimensions" / "region"
    folder.mkdir(parents=True)
    (folder / "r.0.0.mca").write_bytes(b"\0\0\2\1" * used + bytes(4096 - 4 * used) + b"\1" * 4096)


class HitchReportTest(unittest.TestCase):
    def test_a_gap_counts_to_the_line_it_reaches_by_its_share(self):
        self.assertEqual(report.share_at_least(350, 6), 1.0)
        self.assertAlmostEqual(report.share_at_least(325, 6), 0.5)
        self.assertEqual(report.share_at_least(300, 6), 0.0)

    def test_the_collector_table_counts_pauses_gaps_and_new_columns(self):
        with tempfile.TemporaryDirectory() as temp:
            start, run = Path(temp, "start"), Path(temp, "run-1")
            region(start, 10)
            region(run / "run" / "world", 1010)
            (run / "gc.log").write_text(GC_LOG)
            (run / "rss.txt").write_text("1048576\n2097152\n3145728\n")
            (run / "stacks.tsv").write_text("")
            pod = "drill_down,1,0,0,0,0.2"
            ends = (0, 50, 450)
            (run / "ticks.tsv").write_text("".join(
                f"{n}\t0\t{end * 1_000_000}\t0\t0\t0\t{n * 50_000_000_000}\t9\t{pod}\n" for n, end in enumerate(ends)))
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                report.collector([report.Run(run, [])], start)
        self.assertEqual(out.getvalue().splitlines()[2],
                         "| run-1 | 1000 | 3 | 1 | 1 | 400 | 0.4 | 1 | 1 | 100 | 2.0 / 3.0 |")


if __name__ == "__main__":
    unittest.main()
