"""Tests tools/undertow.py (#922): the committed sprite is what it writes."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import undertow  # noqa: E402


class SiltTest(unittest.TestCase):
    def test_the_committed_sprite_is_what_it_writes(self):
        self.assertEqual(0, undertow.main(["--check"]))


if __name__ == "__main__":
    unittest.main()
