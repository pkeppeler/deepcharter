"""No event of a sounds.json plays a vanilla sound (#1700, #2448).

This fails on an event that names a `minecraft:` id, or a name with no namespace, itself or through another event of ours: make a sound of our
own in tools/sounds. `checkVanillaSoundGate` holds the Java calls.
"""
import json
import unittest
from pathlib import Path

RESOURCES = Path(__file__).resolve().parents[2] / "src/main/resources"


def played(sounds: dict) -> set[tuple[str, str]]:
    """Each (event, vanilla id) of a sounds.json. A name with no namespace is vanilla's too, and an entry that plays another event of ours
    plays what that one does."""

    def ids(event: str, seen: frozenset) -> set[str]:
        found = set()
        for entry in sounds.get(event, {"sounds": []})["sounds"]:
            name = entry if isinstance(entry, str) else entry["name"]
            if not name.startswith("deepcharter:"):
                found.add(name)
            elif isinstance(entry, dict) and entry.get("type") == "event" and (alias := name.removeprefix("deepcharter:")) not in seen:
                found |= ids(alias, seen | {alias})
        return found

    return {(event, sound) for event in sounds for sound in ids(event, frozenset({event}))}


def slot(*names: str) -> dict:
    return {"sounds": [{"name": name, "type": "event"} for name in names]}


class VanillaStandinsTest(unittest.TestCase):
    SOUNDS = {"creature.hurt": slot("minecraft:block.stone.hit")}
    PAIR = ("creature.hurt", "minecraft:block.stone.hit")

    def test_the_shipped_sounds_play_no_vanilla_sound(self):
        files = sorted(RESOURCES.rglob("sounds.json"))
        self.assertIn(RESOURCES / "assets/deepcharter/sounds.json", files)
        slots = [slot for path in files for slot in json.loads(path.read_text()).items()]
        self.assertEqual(len(slots), len(dict(slots)), "two sounds.json files name one event")
        self.assertEqual(set(), played(dict(slots)), "make a sound of our own in tools/sounds")

    def test_a_vanilla_sound_is_found_and_a_sound_of_ours_is_not(self):
        sounds = {**self.SOUNDS, "pod.crash": {"sounds": [{"name": "deepcharter:pod/crash"}]}}
        self.assertEqual({self.PAIR}, played(sounds))

    def test_an_event_that_plays_a_vanilla_sound_through_another_event_is_found(self):
        sounds = {**self.SOUNDS, "pod.horn": slot("deepcharter:creature.hurt")}
        self.assertEqual({self.PAIR, ("pod.horn", "minecraft:block.stone.hit")}, played(sounds))

    def test_events_that_name_each_other_are_read_once(self):
        self.assertEqual(set(), played({"a": slot("deepcharter:b"), "b": slot("deepcharter:a")}))

    def test_a_vanilla_name_written_short_is_found(self):
        self.assertEqual({("pod.horn", "random/bow")}, played({"pod.horn": {"sounds": ["random/bow"]}}))


if __name__ == "__main__":
    unittest.main()
