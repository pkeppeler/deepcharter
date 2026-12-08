"""Tests the crate block models (#1939): every element that stands on the floor of the block (from y 0) has a `down` face culled
against the block below, so a crate is solid seen from underneath (on a ledge, over a bore, or once the ground under it is dug
out) and the face still costs nothing on the ground. The salvage crate's body and posts once had no bottom, and a player looked up
through the crate to the underside of its lid. The test packs' crate shapes are checked too, since a pack restyles the crate.

The double supply crate (#1842) is one crate drawn in two halves: each half, doors shut, fills vanilla's half of the double
chest's outline (1 to 15 across, 14 high, running to the join; the corner castings stand half a pixel proud, as the single
crate's do), and neither half draws a face on the join, which would show as a seam.

The trapped chest and the copper chests draw looks of the same crate (#1836, #1843): each look has a child of every supply crate
model that only gives its own textures, so its shape is the crate's and SupplyCrateRenderer finds every part it draws."""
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


BLOCK_MODELS = ROOT / "src/main/resources/assets/deepcharter/models/block"
# Each half of the double crate, drawn facing north, with its door: vanilla's half shape there (ChestBlock.HALF_SHAPES), and the
# x of the join, where the half meets its partner.
DOUBLE_HALVES = {
    "supply_crate_double_west": ("supply_crate_door_long_west", ((1, 0, 1), (16, 14, 15)), 16),
    "supply_crate_double_east": ("supply_crate_door_long_east", ((0, 0, 1), (15, 14, 15)), 0),
}
CASTING_PROUD = 0.5


def elements(name):
    return json.loads((BLOCK_MODELS / f"{name}.json").read_text())["elements"]


def bounds(boxes):
    return (tuple(min(box["from"][axis] for box in boxes) for axis in range(3)),
            tuple(max(box["to"][axis] for box in boxes) for axis in range(3)))


def join_faces(boxes, join):
    """The faces drawn on the plane of the join, facing across it, as `<index> <side>`."""
    side = "east" if join == 16 else "west"
    edge = "to" if join == 16 else "from"
    return [f"element {index} {side}" for index, box in enumerate(boxes) if box[edge][0] == join and side in box["faces"]]


# The parts of the crate SupplyCrateRenderer draws, by their models' suffix, and the looks that are children of the supply crate's.
CRATE_PARTS = ("", "_door_west", "_door_east", "_double_west", "_double_east", "_door_long_west", "_door_long_east")
LOOKS = ("trapped_crate", "copper_crate", "exposed_copper_crate", "weathered_copper_crate", "oxidized_copper_crate")
TEXTURES = ROOT / "src/main/resources/assets/deepcharter/textures"
# The textures every look gives itself, so no part falls back to the plain crate's: a door its door, a body its panels.
OWN_TEXTURES = {"door": ("door",), "body": ("panel", "stencil")}


def look_problems(look, models=BLOCK_MODELS):
    """What is wrong with a look's models: a missing part, a part that is not a child of the crate's, that has shapes of its own,
    that leaves its own door or panels to the plain crate's, or that names a texture the mod does not ship or a key its parent
    never uses."""
    problems = []
    for suffix in CRATE_PARTS:
        path = models / f"{look}{suffix}.json"
        if not path.exists():
            problems.append(f"{path.name} is missing")
            continue
        model = json.loads(path.read_text())
        for key in OWN_TEXTURES["door" if "door" in suffix else "body"]:
            if key not in model.get("textures", {}):
                problems.append(f"{path.name} draws the plain crate's {key}")
        if model.get("parent") != f"deepcharter:block/supply_crate{suffix}":
            problems.append(f"{path.name} is not a child of supply_crate{suffix}")
        if "elements" in model:
            problems.append(f"{path.name} has shapes of its own")
        keys = set(json.loads((BLOCK_MODELS / f"supply_crate{suffix}.json").read_text())["textures"])
        for key, texture in model.get("textures", {}).items():
            if key not in keys:
                problems.append(f"{path.name} gives {key}, which supply_crate{suffix} does not use")
            if not (TEXTURES / f"{texture.removeprefix('deepcharter:')}.png").exists():
                problems.append(f"{path.name} names {texture}, which is not shipped")
    return problems


class CrateModelTest(unittest.TestCase):
    def test_each_look_is_a_retextured_child_of_every_crate_part(self):
        self.assertEqual([], [problem for look in LOOKS for problem in look_problems(look)])

    def test_the_look_check_catches_a_missing_part(self):
        self.assertIn("no_such_crate_door_west.json is missing", look_problems("no_such_crate"))

    def test_the_look_check_catches_a_door_left_to_the_plain_crate(self):
        with tempfile.TemporaryDirectory() as scratch:
            for suffix in CRATE_PARTS:
                textures = {} if suffix == "_door_long_east" else {"door": "deepcharter:block/supply_crate_door",
                                                                    "panel": "deepcharter:block/supply_crate_panel",
                                                                    "stencil": "deepcharter:block/supply_crate_stencil"}
                Path(scratch, f"probe_crate{suffix}.json").write_text(json.dumps(
                    {"parent": f"deepcharter:block/supply_crate{suffix}", "textures": textures}))
            self.assertIn("probe_crate_door_long_east.json draws the plain crate's door", look_problems("probe_crate", Path(scratch)))


    def test_each_double_crate_half_fills_vanillas_half_shape(self):
        for body, (door, (low, high), join) in DOUBLE_HALVES.items():
            drawn_low, drawn_high = bounds(elements(body) + elements(door))
            for axis in range(3):
                self.assertGreaterEqual(drawn_low[axis], low[axis] - CASTING_PROUD, f"{body} pokes out of its outline: {drawn_low}")
                self.assertLessEqual(drawn_high[axis], high[axis] + CASTING_PROUD, f"{body} pokes out of its outline: {drawn_high}")
            # Along the crate it runs exactly to the join, so the two halves meet with no gap and no overlap.
            self.assertIn(join, (drawn_low[0], drawn_high[0]), f"{body} stops short of the join")

    def test_no_double_crate_half_draws_a_face_on_the_join(self):
        for body, (_door, _, join) in DOUBLE_HALVES.items():
            self.assertEqual([], join_faces(elements(body), join), f"{body} draws a seam at the join")

    def test_the_join_check_catches_a_face(self):
        boxes = [{"from": [3, 0, 1], "to": [16, 2, 3], "faces": {"east": {"texture": "#frame"}, "up": {"texture": "#frame"}}}]
        self.assertEqual(["element 0 east"], join_faces(boxes, 16))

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
