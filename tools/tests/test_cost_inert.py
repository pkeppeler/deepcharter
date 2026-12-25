#!/usr/bin/env python3
"""tools/cost_inert.py says which biome changes owe no cost pair (#2442, ADR 0124)."""

import json
import re
import sys
import tomllib
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import cost_inert  # noqa: E402
import semantic_diff  # noqa: E402

PATH = "src/main/resources/data/deepcharter/worldgen/biome/basin.json"

BIOME = {
    "attributes": {
        "minecraft:visual/fog_color": "#101010",
        "minecraft:gameplay/creature_world_gen_spawn_probability": 0.0,
    },
    "carvers": [],
    "downfall": 0.0,
    "effects": {"water_color": "#3f76e4"},
    "features": [["deepcharter:fungal_stalks"]],
    "has_precipitation": False,
    "temperature": 0.5,
}


def changed(**edits: object) -> str:
    biome = json.loads(json.dumps(BIOME))
    for dotted, value in edits.items():
        key, _, name = dotted.partition("__")
        if name:
            biome[key][name] = value
        else:
            biome[key] = value
    return json.dumps(biome)


class Compare(unittest.TestCase):
    def passes(self, new: str, old: str = json.dumps(BIOME)) -> None:
        cost_inert.compare_biome(PATH, old, new)

    def refused(self, new: str, why: str, old: str = json.dumps(BIOME)) -> None:
        with self.assertRaisesRegex(semantic_diff.Void, why):
            cost_inert.compare_biome(PATH, old, new)

    def test_colours_and_sounds_pass(self) -> None:
        self.passes(changed(effects__water_color="#000000"))
        self.passes(changed(**{"attributes__minecraft:visual/fog_color": "#ffffff"}))
        self.passes(changed(**{"attributes__minecraft:audio/ambient_sounds": {"loop": "a:b"}}))

    def test_a_reordered_and_reindented_file_passes(self) -> None:
        self.passes(json.dumps(dict(reversed(BIOME.items())), indent=4))

    def test_what_generation_reads_is_refused(self) -> None:
        self.refused(changed(features=[[]]), "`features` differs")
        self.refused(changed(temperature=0.6), "`temperature` differs")
        self.refused(changed(temperature=1), "`temperature` differs")
        self.refused(changed(has_precipitation=0), "`has_precipitation` differs")
        self.refused(changed(spawners={}), "`spawners` differs")
        spawn = "minecraft:gameplay/creature_world_gen_spawn_probability"
        self.refused(changed(**{f"attributes__{spawn}": 0.5}), "creature_world_gen_spawn_probability` differs")

    def test_a_listed_and_an_unlisted_change_together_are_refused(self) -> None:
        self.refused(changed(effects__water_color="#000000", features=[[]]), "`features` differs")

    def test_an_unknown_attribute_or_effect_is_refused(self) -> None:
        self.refused(changed(**{"attributes__minecraft:visual/new_thing": 1}), "new_thing` differs")
        self.refused(changed(effects__new_thing=1), "new_thing` differs")

    def test_unreadable_json_is_refused(self) -> None:
        for text in ("{", "", "\ufeff" + changed(), changed()[:-1] + ',"temperature": 0.5}', '{"downfall": NaN}', "[" * 100000):
            self.refused(text, "unreadable JSON")
            self.refused(changed(), "unreadable JSON", old=text)
        self.refused("[]", "not a JSON object")
        self.refused(changed(attributes=[]), "`attributes` is not an object")

    def test_only_biome_files_are_read_as_biomes(self) -> None:
        self.assertTrue(cost_inert.BIOME.fullmatch(PATH))
        for path in (
            "src/main/resources/data/deepcharter/worldgen/placed_feature/x.json",
            "src/main/resources/data/deepcharter/dimension_type/biome/x.json",
            "src/main/resources/data/deepcharter/worldgen/biome/x.nbt",
        ):
            self.assertFalse(cost_inert.BIOME.fullmatch(path), path)


TAKE_IT_OFF = (
    "take the key it reads off UNREAD in tools/cost_inert.py if a generating chunk or a spawner can reach this read;"
    " otherwise leave this file out here, with why neither can"
)


class TheModReadsNoListedKey(unittest.TestCase):
    """The list was proved against the jar alone. A mod class or data file that reads a listed key could read it while a
    chunk generates, and then the key has to come off the list."""

    def test_the_list_was_checked_against_this_minecraft(self) -> None:
        catalog = tomllib.loads((ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8"))
        version = catalog.get("versions", {}).get("minecraft")
        self.assertEqual(
            cost_inert.CHECKED_MINECRAFT,
            version,
            f"Minecraft is {version} now: check in its jar what reads each key of UNREAD in tools/cost_inert.py, take off "
            "any that a generating chunk or a spawner reads, then raise CHECKED_MINECRAFT",
        )

    def test_no_server_java_reads_one(self) -> None:
        names = [name.rsplit("/", 1)[1].upper() for name in cost_inert.UNREAD["attributes"]]
        reads = re.compile(
            rf"EnvironmentAttributes\s*\.\s*({'|'.join(names)})\b"
            r"|import\s+static\s+net\.minecraft\.world\.attribute\.EnvironmentAttributes\s*\.\s*\*"
            r"|\bget(Water|Foliage|DryFoliage|Grass)Color\b|getSpecialEffects\b"
        )
        found = [
            f"{path.relative_to(ROOT)} reads {match.group(0)}"
            for path in (ROOT / "src/main/java").rglob("*.java")
            for match in reads.finditer(path.read_text(encoding="utf-8"))
        ]
        self.assertEqual(found, [], TAKE_IT_OFF)

    def test_no_data_names_an_attribute_to_read(self) -> None:
        found = [
            f"{path.relative_to(ROOT)} has {match.group(0)}"
            for path in (ROOT / "src/main/resources/data").rglob("*.json")
            for match in re.finditer(r'"[^"]*environment_attribute[^"]*"', path.read_text(encoding="utf-8"))
        ]
        self.assertEqual(found, [], TAKE_IT_OFF)


if __name__ == "__main__":
    unittest.main()
