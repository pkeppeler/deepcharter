"""The events of sounds.json that still play a vanilla sound are a closed list that only shrinks (#1700).

`gradle/vanilla-sound-standins.txt` names each event, the vanilla id it plays and why it may wait. This fails on an event that names a
`minecraft:` id with no line (a new stand-in), itself or through another event of ours; on a line whose event no longer plays that id (delete
it); on a line with no reason; and on a list that is not LEFT, event and id both, so a new stand-in, another id for an old one, or one that was
retired cannot be let in by writing it a line. `checkVanillaSoundGate` bans some vanilla sounds outright, whatever is listed here.
"""
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LIST = ROOT / "gradle/vanilla-sound-standins.txt"
SOUNDS = ROOT / "src/main/resources/assets/deepcharter/sounds.json"
MIN_REASON_WORDS = 3
# The (event, vanilla id) pairs still left. Take one out with its line. Never add or change one: make the sound.
LEFT = frozenset(
    {
        ("cargo.jettison", "minecraft:entity.item.pickup"),
        ("creature.alarm_drone", "minecraft:block.beacon.ambient"),
        ("creature.death", "minecraft:particle.soul_escape"),
        ("creature.drifter_burst", "minecraft:entity.puffer_fish.blow_out"),
        ("creature.drifter_hiss", "minecraft:block.fire.extinguish"),
        ("creature.hurt", "minecraft:block.sculk_sensor.clicking"),
        ("pod.glaze_burn", "minecraft:block.fire.ambient"),
        ("pod.hull_burning", "minecraft:entity.generic.burn"),
        ("pod.lining_place", "minecraft:block.deepslate_bricks.place"),
        ("pod.seep_hiss", "minecraft:block.fire.extinguish"),
        ("pod.signal_crackle", "minecraft:block.sculk_sensor.clicking"),
        ("pod.signal_lost", "minecraft:entity.warden.heartbeat"),
        ("transmission.menace", "minecraft:entity.wither.ambient"),
    }
)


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


def problems(sounds: dict, listing: str, left: frozenset) -> list[str]:
    found = []
    listed = set()
    for number, line in enumerate(listing.splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        event, sound, *reason = line.split()
        listed.add((event, sound))
        if len(reason) < MIN_REASON_WORDS:
            found.append(f"line {number}: {event} needs a reason of at least {MIN_REASON_WORDS} words")
        if (event, sound) not in left:
            found.append(f"line {number}: {event} with {sound} is new, and the list only shrinks: make a sound of our own in tools/sounds")
    now = played(sounds)
    found += [f"{event} plays {sound}: make a sound of our own in tools/sounds" for event, sound in sorted(now - listed)]
    found += [f"{event} no longer plays {sound}: delete its line" for event, sound in sorted(listed - now)]
    found += [f"{event} with {sound} has no line any more: take it out of LEFT, so it cannot come back" for event, sound in sorted(left - listed)]
    return found


def slot(*names: str) -> dict:
    return {"sounds": [{"name": name, "type": "event"} for name in names]}


class VanillaStandinsTest(unittest.TestCase):
    PAIR = ("creature.hurt", "minecraft:block.stone.hit")
    LINE = "creature.hurt  minecraft:block.stone.hit  waits for its voice\n"
    SOUNDS = {"creature.hurt": slot("minecraft:block.stone.hit")}

    def judge(self, sounds: dict, listing: str, left=frozenset({PAIR})) -> list[str]:
        return problems(sounds, listing, left)

    def test_the_shipped_sounds_match_the_list(self):
        self.assertEqual([], problems(json.loads(SOUNDS.read_text()), LIST.read_text(), LEFT))

    def test_a_listed_stand_in_and_a_sound_of_ours_pass(self):
        sounds = {**self.SOUNDS, "pod.crash": {"sounds": [{"name": "deepcharter:pod/crash"}]}}
        self.assertEqual([], self.judge(sounds, "# a comment\n\n" + self.LINE))

    def test_a_new_stand_in_fails_with_no_line_and_with_one(self):
        sounds = {**self.SOUNDS, "pod.horn": slot("minecraft:block.bell.use")}
        [unlisted] = self.judge(sounds, self.LINE)
        self.assertIn("pod.horn plays minecraft:block.bell.use", unlisted)
        [listed] = self.judge(sounds, self.LINE + "pod.horn  minecraft:block.bell.use  it is only a horn\n")
        self.assertIn("the list only shrinks", listed)

    def test_a_listed_event_moved_to_another_vanilla_sound_fails_though_its_line_moved_too(self):
        found = self.judge({"creature.hurt": slot("minecraft:entity.cat.hurt")}, "creature.hurt  minecraft:entity.cat.hurt  waits for its voice\n")
        self.assertIn("creature.hurt with minecraft:entity.cat.hurt is new", found[0])

    def test_a_retired_stand_in_cannot_come_back(self):
        # Retired: its sound, its line and its pair are gone. Restoring the sound and the line is not enough.
        [back] = self.judge(self.SOUNDS, self.LINE, frozenset())
        self.assertIn("the list only shrinks", back)

    def test_a_pair_left_behind_by_its_line_fails(self):
        [behind] = self.judge({}, "")
        self.assertIn("take it out of LEFT", behind)

    def test_an_event_that_plays_a_stand_in_through_another_event_fails(self):
        [alias] = self.judge({**self.SOUNDS, "pod.horn": slot("deepcharter:creature.hurt")}, self.LINE)
        self.assertIn("pod.horn plays minecraft:block.stone.hit", alias)

    def test_events_that_name_each_other_are_read_once(self):
        self.assertEqual([], self.judge({**self.SOUNDS, "a": slot("deepcharter:b"), "b": slot("deepcharter:a")}, self.LINE))

    def test_a_vanilla_name_written_short_fails(self):
        self.assertEqual(1, len(self.judge({**self.SOUNDS, "pod.horn": {"sounds": ["random/bow"]}}, self.LINE)))

    def test_a_line_whose_event_has_its_own_sound_now_fails(self):
        [stale] = self.judge({"creature.hurt": {"sounds": [{"name": "deepcharter:creature/hurt"}]}}, self.LINE)
        self.assertIn("delete its line", stale)

    def test_a_line_with_no_reason_fails(self):
        [bare] = self.judge(self.SOUNDS, "creature.hurt  minecraft:block.stone.hit\n")
        self.assertIn("needs a reason", bare)
