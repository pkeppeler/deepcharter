"""Every worldgen feature that runs after an air-face lining in its layer is known to it (#2717, ADR 0309).

A lining reads the chunks beside its own, and a feature after it may have changed their cells or not, by luck. One that turns a
cave's air into rock, or rock into air, goes in the lining's `before` and says what it draws (`DrawsAfterLining`). One that does
not reach a cell the lining reads stands in HARMLESS, with why. A new feature is in neither, and fails here.
"""
import json
import unittest
from pathlib import Path

WORLDGEN = Path(__file__).resolve().parents[2] / "src/main/resources/data/deepcharter/worldgen"

GROWS = "grows into air, as blocks of the tag open_to_lining"
EDGE = "opens nothing within a lining's reach of its chunk's sides (CrateCaveFeature.EDGE)"
HARMLESS = {
    ("line_hollows", "fungal_stalk_hollows"): GROWS,
    ("line_hollows", "glowcap"): GROWS,
    ("line_hollows", "giant_fungus_garden"): GROWS,
    ("line_hollows", "giant_fungus_spore_fields"): GROWS,
    ("line_hollows", "giant_fungus_quiet"): GROWS,
    ("line_hollows", "badger_shrine"): EDGE,
    ("line_hollows", "crate_caves"): EDGE,
    ("line_drowned_deep", "flood_drowned_deep"): "turns air into water, which the tag open_to_lining holds",
    ("line_drowned_deep", "lymphium_node"): EDGE,
    ("line_drowned_deep", "convoy_nine"): EDGE,
    ("line_drowned_deep", "crate_caves"): EDGE,
    ("line_lattice", "crystal_spires"): "grows into air, as crystal that the lining still counts as open (LatticeCrystalBlock.isGrown)",
    ("line_lattice", "crystal_threads"): GROWS,
    ("line_lattice", "crate_caves"): EDGE,
    ("line_magma", "lava_blisters"): "turns rock into lava, both closed, inside its own chunk",
    ("line_magma", "magma_crate_caves"): EDGE,
    ("line_ossuary", "ossuary_crate_caves"): EDGE,
}


def load(folder):
    return {file.stem: json.loads(file.read_text(encoding="utf-8")) for file in sorted((WORLDGEN / folder).glob("*.json"))}


def layers():
    """The zone biomes of each layer: a chunk holds all of a layer's, and the game runs every one's features in it."""
    level = json.loads((WORLDGEN.parents[1] / "minecraft/dimension/overworld.json").read_text(encoding="utf-8"))
    return [[name.split(":")[-1] for name in band["biomes"]] for band in level["generator"]["biome_source"]["layers"]]


def after_linings(bands, biomes, placed, features):
    """Each (lining, feature) of one layer where the feature may run later than the lining, whose `before` does not name it."""
    found = set()
    for band in bands:
        places = {}  # feature: its (step, place in the step) in each biome of the layer that has it
        for biome in band:
            for step, entries in enumerate(biomes[biome]["features"]):
                for place, entry in enumerate([entries] if isinstance(entries, str) else entries):
                    name = placed.get(entry.split(":")[-1], {}).get("feature", entry)
                    name = name.removeprefix("deepcharter:") if isinstance(name, str) else entry
                    places.setdefault(name, {})[biome] = (step, place)
        for lining, at in places.items():
            if features.get(lining, {}).get("type") != "deepcharter:air_face_lining":
                continue
            first = min(step for step, _ in at.values())
            for name, there in places.items():
                # Two biomes' lists give an order only where one of them has both.
                later = any(step > first or (step == first and (biome not in at or (step, place) > at[biome])) for biome, (step, place) in there.items())
                if name != lining and later and f"deepcharter:{name}" not in features[lining].get("before", []):
                    found.add((lining, name))
    return found


class LiningOrderTest(unittest.TestCase):
    def test_each_feature_after_a_lining_is_known_to_it(self):
        self.assertEqual(
            set(HARMLESS),
            after_linings(layers(), load("biome"), load("placed_feature"), load("feature")),
            "name a feature that closes or opens cells in the lining's `before` and make it a DrawsAfterLining, or say in "
            "HARMLESS why the lining never reads what it draws; take out a pair that is gone",
        )

    def test_what_is_seen(self):
        features = {"line": {"type": "deepcharter:air_face_lining", "before": ["deepcharter:river"]}, "river": {}, "new": {}, "old": {}}
        biomes = {
            "a": {"features": [[], ["deepcharter:old", "deepcharter:line", "deepcharter:river", "deepcharter:new"]]},
            "b": {"features": [[], ["deepcharter:line", "deepcharter:river"], ["deepcharter:deep"]]},
            "c": {"features": [["deepcharter:first"], ["deepcharter:alone"]]},
            "d": {"features": [[], ["deepcharter:elsewhere"]]},
        }
        self.assertEqual(
            {("line", "new"), ("line", "deep"), ("line", "alone")}, after_linings([["a", "b", "c"], ["d"]], biomes, {}, features)
        )


if __name__ == "__main__":
    unittest.main()
