"""The events of sounds.json that still play a vanilla sound are a closed list that only shrinks (#1700).

`gradle/vanilla-sound-standins.txt` names each event, the vanilla id it plays and why it may wait. This fails on an event that names a
`minecraft:` id with no line (a new stand-in), on a line whose event no longer plays that id (delete it), on a line with no reason, and on a
line for an event outside FIRST, so a new stand-in cannot be let in by writing it a line. `checkVanillaSoundGate` bans some vanilla sounds
outright, whatever is listed here.
"""
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LIST = ROOT / "gradle/vanilla-sound-standins.txt"
SOUNDS = ROOT / "src/main/resources/assets/deepcharter/sounds.json"
MIN_REASON_WORDS = 3
# The stand-ins there were when the list was closed. Never add one: make the sound.
FIRST = frozenset(
    {
        "cargo.jettison", "creature.alarm_drone", "creature.death", "creature.drifter_burst", "creature.drifter_hiss", "creature.hurt",
        "pod.glaze_burn", "pod.hull_burning", "pod.lining_place", "pod.seep_hiss", "pod.signal_crackle", "pod.signal_lost",
        "transmission.menace",
    }
)


def played(sounds: dict) -> set[tuple[str, str]]:
    """Each (event, vanilla id) of a sounds.json. A name with no namespace is vanilla's too."""
    found = set()
    for event, slot in sounds.items():
        for entry in slot["sounds"]:
            name = entry if isinstance(entry, str) else entry["name"]
            if name.startswith("minecraft:") or ":" not in name:
                found.add((event, name))
    return found


def problems(sounds: dict, listing: str) -> list[str]:
    found = []
    listed = set()
    for number, line in enumerate(listing.splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        event, sound, *reason = line.split()
        listed.add((event, sound))
        if len(reason) < MIN_REASON_WORDS:
            found.append(f"line {number}: {event} needs a reason of at least {MIN_REASON_WORDS} words")
        if event not in FIRST:
            found.append(f"line {number}: {event} is a new stand-in, and the list only shrinks: make a sound of our own in tools/sounds")
    now = played(sounds)
    found += [f"{event} plays {sound}: make a sound of our own in tools/sounds" for event, sound in sorted(now - listed)]
    found += [f"{event} no longer plays {sound}: delete its line" for event, sound in sorted(listed - now)]
    return found


def slot(*names: str) -> dict:
    return {"sounds": [{"name": name, "type": "event"} for name in names]}


class VanillaStandinsTest(unittest.TestCase):
    HURT = "creature.hurt  minecraft:block.stone.hit  waits for its voice\n"

    def test_the_shipped_sounds_match_the_list(self):
        self.assertEqual([], problems(json.loads(SOUNDS.read_text()), LIST.read_text()))

    def test_a_listed_stand_in_and_a_sound_of_ours_pass(self):
        sounds = {"creature.hurt": slot("minecraft:block.stone.hit"), "pod.crash": slot("deepcharter:pod/crash")}
        self.assertEqual([], problems(sounds, "# a comment\n\n" + self.HURT))

    def test_a_new_stand_in_fails_with_no_line_and_with_one(self):
        sounds = {"pod.horn": slot("minecraft:block.bell.use")}
        [unlisted] = problems(sounds, "")
        self.assertIn("pod.horn plays minecraft:block.bell.use", unlisted)
        [listed] = problems(sounds, "pod.horn  minecraft:block.bell.use  it is only a horn\n")
        self.assertIn("the list only shrinks", listed)

    def test_a_listed_event_that_plays_another_vanilla_sound_fails(self):
        found = problems({"creature.hurt": slot("minecraft:block.stone.hit", "minecraft:entity.cat.hurt")}, self.HURT)
        self.assertEqual(["creature.hurt plays minecraft:entity.cat.hurt: make a sound of our own in tools/sounds"], found)

    def test_a_vanilla_name_written_short_fails(self):
        self.assertEqual(1, len(problems({"pod.horn": {"sounds": ["random/bow"]}}, "")))

    def test_a_line_whose_event_has_its_own_sound_now_fails(self):
        [stale] = problems({"creature.hurt": slot("deepcharter:creature/hurt")}, self.HURT)
        self.assertIn("delete its line", stale)

    def test_a_line_with_no_reason_fails(self):
        [bare] = problems({"creature.hurt": slot("minecraft:block.stone.hit")}, "creature.hurt  minecraft:block.stone.hit\n")
        self.assertIn("needs a reason", bare)
