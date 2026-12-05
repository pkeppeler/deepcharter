"""tools/find_set_models.py (#1878): the committed trophy models are what it makes, and every box fits a block model."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import find_set_models  # noqa: E402


class FindSetModelsTest(unittest.TestCase):
    def test_the_committed_models_are_what_the_source_makes(self):
        self.assertEqual(0, find_set_models.main(["--check"]))

    def test_every_find_has_a_model_and_the_skull_its_jaw(self):
        made = find_set_models.models()
        finds = Path(__file__).resolve().parents[2] / "src/main/java/io/github/pkeppeler/deepcharter/ore/Find.java"
        names = [line.split('"')[1] for line in finds.read_text().splitlines() if "(FindKind." in line]
        self.assertEqual(sorted(names + ["fossil_jaw"]), sorted(name[: -len(".json")] for name in made))

    def test_a_box_outside_a_block_models_reach_is_refused(self):
        with self.assertRaises(SystemExit):
            find_set_models.check_bounds({"x.json": {"elements": [find_set_models.box((0, 0, 0), (33, 1, 1))]}})


if __name__ == "__main__":
    unittest.main()
