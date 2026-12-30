"""Tests that every block model a blockstate uses resolves its `particle` texture (#1298), directly or through its parent chain.
Without one, breaking or landing on the block shows the missing-texture particle and the game logs a missing reference."""
import json
import sys
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOLS / "textures"))

import texgen  # noqa: E402

ASSETS = texgen.ROOT / "src/main/resources/assets/deepcharter"
CONNECTED = "deepcharter:connected"
COLUMN_FACES = "deepcharter:column_faces"
ZONE_LOOK = "deepcharter:zone_look"
WATCHING_EYE = "deepcharter:watching_eye"
# The vanilla parents our models use, with the textures they define, from the 26.3 jar.
VANILLA = {
    "minecraft:block/block": {},
    "minecraft:block/cube": {},
    "minecraft:block/cube_all": {"particle": "#all"},
    "minecraft:block/cube_column": {"particle": "#side"},
    "minecraft:block/cube_bottom_top": {"particle": "#side"},
    "minecraft:block/cross": {"particle": "#cross"},
    "minecraft:block/orientable": {"particle": "#front", "bottom": "#top"},
    "minecraft:block/slab": {"particle": "#side"},
    "minecraft:block/slab_top": {"particle": "#side"},
    "minecraft:block/stairs": {"particle": "#side"},
    "minecraft:block/inner_stairs": {"particle": "#side"},
    "minecraft:block/outer_stairs": {"particle": "#side"},
    "minecraft:block/door_bottom_left": {"particle": "#bottom"},
    "minecraft:block/door_bottom_left_open": {"particle": "#bottom"},
    "minecraft:block/door_bottom_right": {"particle": "#bottom"},
    "minecraft:block/door_bottom_right_open": {"particle": "#bottom"},
    "minecraft:block/door_top_left": {"particle": "#top"},
    "minecraft:block/door_top_left_open": {"particle": "#top"},
    "minecraft:block/door_top_right": {"particle": "#top"},
    "minecraft:block/door_top_right_open": {"particle": "#top"},
    "minecraft:block/button": {"particle": "#texture"},
    "minecraft:block/button_pressed": {"particle": "#texture"},
    "minecraft:block/fence_post": {"particle": "#texture"},
    "minecraft:block/fence_side": {"particle": "#texture"},
    "minecraft:block/pressure_plate_up": {"particle": "#texture"},
    "minecraft:block/pressure_plate_down": {"particle": "#texture"},
    "minecraft:block/template_fence_gate": {"particle": "#texture"},
    "minecraft:block/template_fence_gate_open": {"particle": "#texture"},
    "minecraft:block/template_fence_gate_wall": {"particle": "#texture"},
    "minecraft:block/template_fence_gate_wall_open": {"particle": "#texture"},
    "minecraft:block/template_trapdoor_bottom": {"particle": "#texture"},
    "minecraft:block/template_trapdoor_open": {"particle": "#texture"},
    "minecraft:block/template_trapdoor_top": {"particle": "#texture"},
    "minecraft:block/template_sign_rot_0": {},
    "minecraft:block/template_sign_rot_1": {},
    "minecraft:block/template_sign_rot_2": {},
    "minecraft:block/template_sign_rot_3": {},
    "minecraft:block/template_wall_sign": {},
}


def read(path):
    return json.loads(path.read_text())


def split_id(name):
    return name.split(":") if ":" in name else ("minecraft", name)


def textures(name):
    if name in VANILLA:
        return dict(VANILLA[name])
    namespace, path = split_id(name)
    assert namespace == "deepcharter", f"{name}: a vanilla model or parent missing from VANILLA; add its textures"
    model = read(ASSETS / "models" / f"{path}.json")
    return {**(textures(model["parent"]) if "parent" in model else {}), **model.get("textures", {})}


def resolve(name):
    """The texture id `particle` ends at, or None when a reference in the chain is undefined."""
    mapping, seen = textures(name), set()
    value = mapping.get("particle")
    while value is not None and value.startswith("#") and value not in seen:
        seen.add(value)
        value = mapping.get(value[1:])
    return None if value is None or value.startswith("#") else value


def blockstate_models():
    models = set()
    for path in sorted((ASSETS / "blockstates").glob("*.json")):
        state = read(path)
        entries = list(state.get("variants", {}).values()) + [part["apply"] for part in state.get("multipart", [])]
        for entry in entries:
            for variant in entry if isinstance(entry, list) else [entry]:
                # A deepcharter:connected variant (the conduit) names tile textures, not a model; its Java model picks the particle.
                if variant.get("fabric:type") == CONNECTED:
                    continue
                parts = [variant]
                # A deepcharter:column_faces variant (layer 3's basalt, ADR 0259) names two looks, each one model or a list.
                if variant.get("fabric:type") == COLUMN_FACES:
                    parts = [variant["plain"], variant["columns"]]
                # A deepcharter:zone_look variant (layers 5 and 6, #2563) names a look for each zone, each one model or a list.
                # A deepcharter:watching_eye variant (layer 7, #2813) names one shut and one open.
                elif variant.get("fabric:type") in (ZONE_LOOK, WATCHING_EYE):
                    parts = [part for key, part in variant.items() if key != "fabric:type"]
                looks = [look for part in parts for look in (part if isinstance(part, list) else [part])]
                for look in looks:
                    assert "model" in look, f"{path.name}: a variant with no model: {look}"
                    models.add(look["model"])
    return sorted(models)


class BlockModelParticleTests(unittest.TestCase):
    def test_the_blockstates_are_found(self):
        self.assertIn("deepcharter:block/fuel_pump_active", blockstate_models())

    def test_every_blockstate_model_resolves_particle_to_a_texture_that_exists(self):
        for name in blockstate_models():
            with self.subTest(name):
                texture = resolve(name)
                self.assertIsNotNone(texture, f"{name}: particle does not resolve")
                namespace, path = split_id(texture)
                if namespace == "deepcharter":
                    self.assertTrue((ASSETS / "textures" / f"{path}.png").exists(), f"{name}: {texture} has no png")


if __name__ == "__main__":
    unittest.main()
