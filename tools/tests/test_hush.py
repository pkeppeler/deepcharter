"""Tests tools/hush.py (#920): the committed textures are what it writes, on any machine, and each tiles."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import hush  # noqa: E402
import libm_nudge  # noqa: E402
import pngio  # noqa: E402


class HushTextureTest(unittest.TestCase):
    def test_the_committed_files_are_what_it_writes_whichever_way_a_platform_rounds_libm(self):
        self.assertEqual([], libm_nudge.failed_checks("hush.py"))

    def test_a_skin_joins_itself_at_its_edges(self):
        """A seam is no sharper than the steps inside the skin."""
        for name in hush.LOOKS:
            image = pngio.decode((hush.OUT / f"hush_{name}.png").read_bytes(), name)

            def step(a, b):
                total = 0
                for y in range(image.height):
                    at, to = (4 * (y * image.width + x) for x in (a, b))
                    total += sum(abs(image.pixels[at + c] - image.pixels[to + c]) for c in range(3))
                return total / image.height

            inside = sum(step(x, x + 1) for x in range(0, image.width - 1, 8)) / len(range(0, image.width - 1, 8))
            self.assertLess(step(image.width - 1, 0), 2 * inside + 6, name)


if __name__ == "__main__":
    unittest.main()
