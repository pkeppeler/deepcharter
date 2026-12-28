"""Every worldgen feature that runs after an air-face lining in its step is known to it (#2717, ADR 0309).

A lining reads the chunks beside its own, and a feature after it may have changed their cells or not, by luck. One that turns a
cave's air into rock, or rock into air, goes in the lining's `before` and says what it draws (`DrawsAfterLining`). One that does
not reach a cell the lining reads stands in HARMLESS, with why. A new feature is in neither, and fails here.
"""
import json
import unittest
from pathlib import Path

WORLDGEN = Path(__file__).resolve().parents[2] / "src/main/resources/data/deepcharter/worldgen"

HARMLESS = {
    ("line_lattice", "crystal_spires"): "grows into air, as crystal that the lining still counts as open (LatticeCrystalBlock.isGrown)",
    ("line_lattice", "crystal_threads"): "grows into air, as blocks of the tag open_to_lining",
    ("line_magma", "lava_blisters"): "turns rock into lava, both closed, inside its own chunk",
    ("line_magma", "magma_crate_caves"): "keeps its air further from its chunk's sides than a lining reads (CrateCaveFeature.EDGE)",
}


def load(folder):
    return {file.stem: json.loads(file.read_text(encoding="utf-8")) for file in sorted((WORLDGEN / folder).glob("*.json"))}


def after_linings(biomes, placed, features):
    """Each (lining, feature) where the feature runs later in a step and the lining's `before` does not name it."""
    found = set()
    for biome in biomes.values():
        for step in biome["features"]:
            linings = []
            for entry in [step] if isinstance(step, str) else step:
                name = placed.get(entry.split(":")[-1], {}).get("feature", entry)
                if not isinstance(name, str) or not name.startswith("deepcharter:"):
                    found.update((lining, entry) for lining in linings)
                    continue
                name = name.split(":")[-1]
                found.update((lining, name) for lining in linings if f"deepcharter:{name}" not in features[lining].get("before", []))
                if features.get(name, {}).get("type") == "deepcharter:air_face_lining":
                    linings.append(name)
    return found


class LiningOrderTest(unittest.TestCase):
    def test_each_feature_after_a_lining_is_known_to_it(self):
        self.assertEqual(
            set(HARMLESS),
            after_linings(load("biome"), load("placed_feature"), load("feature")),
            "name a feature that closes or opens cells in the lining's `before` and make it a DrawsAfterLining, or say in "
            "HARMLESS why the lining never reads what it draws; take out a pair that is gone",
        )

    def test_what_is_seen(self):
        features = {"line": {"type": "deepcharter:air_face_lining", "before": ["deepcharter:river"]}, "river": {}, "new": {}, "old": {}}
        steps = [[], ["deepcharter:old", "deepcharter:line", "deepcharter:river", "deepcharter:new"], ["deepcharter:old"]]
        self.assertEqual({("line", "new")}, after_linings({"b": {"features": steps}}, {}, features))


if __name__ == "__main__":
    unittest.main()
