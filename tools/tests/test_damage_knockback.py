"""Every damage type of ours says whether its hit shoves a person (#2693).

Minecraft knocks a hurt person back even with no attacker: with no source position it picks a random direction, with a hop from the
ground, which can throw them down a shaft. A type in `minecraft:no_knockback` does not. So each type under
`data/deepcharter/damage_type/` is in that tag, or is in SHOVES below with why its hit is meant to push. Pure Python, so every push runs
it.
"""
import json
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DATA = Path("src/main/resources/data")
TYPES = DATA / "deepcharter/damage_type"
TAG = DATA / "minecraft/tags/damage_type/no_knockback.json"

# Damage type id -> why its hit shoves. A type named here is not in the tag.
SHOVES: dict[str, str] = {}


def violations(root: Path, shoves: dict[str, str]) -> list[str]:
    folder = root / TYPES
    types = {f"deepcharter:{path.relative_to(folder).with_suffix('').as_posix()}" for path in folder.rglob("*.json")}
    tag = json.loads((root / TAG).read_text(encoding="utf-8"))
    # An entry is an id, or an object that holds one.
    tagged = {entry["id"] if isinstance(entry, dict) else entry for entry in tag["values"]}
    replaces = [f"{TAG}: \"replace\": true throws away vanilla's own list, so drowning would shove again"]
    found = replaces if tag.get("replace") else []
    found += [
        f"{name}: add it to {TAG}, or name it in SHOVES in tools/tests/test_damage_knockback.py with why its hit shoves"
        for name in sorted(types - tagged - shoves.keys())
    ]
    found += [f"{name}: in SHOVES and in {TAG}" for name in sorted(shoves.keys() & tagged)]
    found += [f"{name}: in SHOVES, but there is no such damage type" for name in sorted(shoves.keys() - types)]
    found += [f"{name}: in SHOVES with no reason" for name, reason in sorted(shoves.items()) if not reason.strip()]
    return found


class DamageKnockbackTest(unittest.TestCase):
    def test_every_type_of_ours_says_which_it_is(self):
        self.assertTrue(list((ROOT / TYPES).rglob("*.json")), "no damage type found: the scan path is wrong")
        self.assertEqual([], violations(ROOT, SHOVES))


class GateFixturesTest(unittest.TestCase):
    def scan(self, types: list[str], tagged: list[object], shoves: dict[str, str], replace: bool = False) -> list[str]:
        """A name in `tagged` is one of our types; anything else is written to the tag as it is."""
        values = [f"deepcharter:{entry}" if isinstance(entry, str) else entry for entry in tagged]
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / TYPES).mkdir(parents=True)
            (root / TAG).parent.mkdir(parents=True)
            for name in types:
                (root / TYPES / f"{name}.json").write_text("{}", encoding="utf-8")
            (root / TAG).write_text(json.dumps({"replace": replace, "values": values}), encoding="utf-8")
            return violations(root, shoves)

    def test_tagged_and_named_types_pass(self):
        self.assertEqual([], self.scan(["quiet", "ram"], ["quiet"], {"deepcharter:ram": "a ram throws what it hits"}))

    def test_a_planted_type_fails(self):
        found = self.scan(["quiet", "planted"], ["quiet"], {})
        self.assertEqual(1, len(found))
        self.assertTrue(found[0].startswith("deepcharter:planted: add it to"), found)

    def test_an_entry_written_as_an_object_counts(self):
        self.assertEqual([], self.scan(["quiet"], [{"id": "deepcharter:quiet", "required": True}], {}))

    def test_a_tag_that_replaces_vanillas_fails(self):
        found = self.scan(["quiet"], ["quiet"], {}, replace=True)
        self.assertEqual(1, len(found))
        self.assertIn('"replace": true', found[0])

    def test_a_type_both_tagged_and_named_fails(self):
        self.assertEqual(
            [f"deepcharter:quiet: in SHOVES and in {TAG}"],
            self.scan(["quiet"], ["quiet"], {"deepcharter:quiet": "it shoves"}),
        )

    def test_a_name_with_no_type_fails(self):
        self.assertEqual(
            ["deepcharter:gone: in SHOVES, but there is no such damage type"],
            self.scan(["quiet"], ["quiet"], {"deepcharter:gone": "it shoves"}),
        )

    def test_a_name_with_no_reason_fails(self):
        self.assertEqual(["deepcharter:ram: in SHOVES with no reason"], self.scan(["ram"], [], {"deepcharter:ram": " "}))


if __name__ == "__main__":
    unittest.main()
