"""Tests the crate block models (#1939): every element that stands on the floor of the block (from y 0) has a `down` face culled
against the block below, so a crate is solid seen from underneath (on a ledge, over a bore, or once the ground under it is dug
out) and the face still costs nothing on the ground. The salvage crate's body and posts once had no bottom, and a player looked up
through the crate to the underside of its lid. The test packs' crate shapes are checked too, since a pack restyles the crate."""
import json
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODEL_DIRS = [ROOT / "src/main/resources/assets/deepcharter/models/block"] + sorted(
    ROOT.glob("src/gametest/resources/resourcepacks/*/assets/deepcharter/models/block"))


def crate_models():
    return sorted(path for folder in MODEL_DIRS for path in folder.glob("*crate*.json"))


def open_bottoms(path):
    """The floor-standing elements of a model with no `down` face culled against the block below, as `<index> <from>`."""
    found = []
    for index, element in enumerate(json.loads(path.read_text()).get("elements", [])):
        if element["from"][1] != 0:
            continue
        down = element.get("faces", {}).get("down")
        if down is None or down.get("cullface") != "down":
            found.append(f"element {index} from {element['from']}")
    return found


class CrateModelTest(unittest.TestCase):
    def test_the_crate_models_are_found(self):
        names = {path.stem for path in crate_models()}
        for name in ("salvage_crate", "supply_crate", "cave_crate", "salvage_crate_b"):
            self.assertIn(name, names, f"no {name} model found: the crate models moved, so teach crate_models where")

    def test_every_floor_standing_element_has_a_culled_bottom(self):
        failures = [f"{path.relative_to(ROOT)}: {where}" for path in crate_models() for where in open_bottoms(path)]
        self.assertEqual([], failures, "a crate element at y 0 needs a down face with cullface down, or the crate is see-through from below")

    def test_the_check_catches_an_open_bottom(self):
        with tempfile.TemporaryDirectory() as scratch:
            probe = Path(scratch) / "open_crate.json"
            probe.write_text(json.dumps({"elements": [
                {"from": [1, 0, 1], "to": [15, 13, 15], "faces": {"north": {"texture": "#side"}}},
                {"from": [0, 0, 0], "to": [2, 13, 2], "faces": {"down": {"texture": "#side"}}},
                {"from": [0, 13, 0], "to": [16, 16, 16], "faces": {"up": {"texture": "#top"}}},
            ]}))
            self.assertEqual(["element 0 from [1, 0, 1]", "element 1 from [0, 0, 0]"], open_bottoms(probe))


if __name__ == "__main__":
    unittest.main()
