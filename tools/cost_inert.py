#!/usr/bin/env python3
"""Decide whether a worldgen change is one that no generating chunk can read, so it owes no cost pair (#2442, ADR 0124).

Usage: tools/py tools/cost_inert.py <old rev> <new rev> <path>...

Exit 0 and one line on stdout when every path that differs is either Java that changes only comments (tools/semantic_diff.py,
ADR 0247) or a biome file whose parsed JSON differs only in the keys of UNREAD:
  comment-only                        no biome file differs
  unread-biome-keys <n> <first path>  <n> biome files differ, only in those keys or in the order of their text
Exit 1 and the reason on stderr otherwise: a biome added, removed or renamed, any other key, JSON that cannot be read
strictly, any other file. The check fails closed. tools/lib/pr-body-checks.sh calls it.
"""

import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # tools/py runs isolated (-I)

import semantic_diff  # noqa: E402

# The biome keys that generating a chunk and spawning read nothing of, each with what reads it in the 26.3 jar (classes of
# net.minecraft). The one copy of the list. A key that is not here owes a pair, an attribute vanilla or a later version
# adds too.
#
# Besides these, the server reads a biome's attributes in two places. The mod's layer/LayerAtmosphere reads the keys
# every biome sets when a level is built, which costs no chunk anything; of the visual/* and audio/* ones that a
# timeline or the weather drives too, it checks the modifier in the biomes the level's generator can place. The loot
# predicate EnvironmentAttributeCheck and the number provider EnvironmentAttributeValue read the attribute their data
# names: no data of vanilla's or the mod's uses either (tools/tests/test_cost_inert.py holds the mod's to that, and its
# Java to naming none of these). EnvironmentAttributeSystem builds a layer for every attribute a biome sets, and
# evaluates one only when it is asked for.
CHECKED_MINECRAFT = "26.3"  # the version whose jar the readers below were read in
_FOG = "client/renderer/fog/environment/AtmosphericFogEnvironment"
_SKY = "client/renderer/SkyRenderer"
_LIGHT = "client/renderer/LightmapRenderStateExtractor"
_ITEM_TIME = "client/renderer/item/properties/numeric/Time"
_TINT = "read only through world/level/biome/Biome, by client/renderer/BiomeColors"
UNREAD = {
    "attributes": {
        "minecraft:audio/ambient_sounds": "client/resources/sounds/BiomeAmbientSoundsHandler",
        "minecraft:audio/background_music": "client/Minecraft.getSituationalMusic",
        "minecraft:audio/music_volume": "client/Minecraft.getMusicVolume",
        "minecraft:visual/ambient_light_color": _LIGHT,
        "minecraft:visual/ambient_particles": "client/multiplayer/ClientLevel.doAnimateTick",
        "minecraft:visual/fog_color": _FOG,
        "minecraft:visual/fog_end_distance": _FOG,
        "minecraft:visual/fog_start_distance": _FOG,
        "minecraft:visual/moon_angle": _SKY,
        "minecraft:visual/sky_color": f"{_SKY}, {_FOG}, client/multiplayer/ClientLevel",
        "minecraft:visual/sky_fog_end_distance": _FOG,
        "minecraft:visual/sky_light_factor": f"{_LIGHT}, client/multiplayer/ClientLevel",
        "minecraft:visual/star_brightness": _SKY,
        # The server's one reader is a player's daylight detector, which is neither generation nor a spawner.
        "minecraft:visual/sun_angle": f"{_SKY}, {_FOG}, {_ITEM_TIME}, world/level/block/DaylightDetectorBlock",
        "minecraft:visual/sunrise_sunset_color": f"{_SKY}, {_FOG}",
        "minecraft:visual/water_fog_color": "client/renderer/fog/environment/WaterFogEnvironment",
        "minecraft:visual/water_fog_end_distance": "client/renderer/fog/environment/WaterFogEnvironment",
    },
    "effects": {
        "water_color": _TINT,
        "foliage_color": _TINT,
        "dry_foliage_color": _TINT,
        "grass_color": _TINT,
        "grass_color_modifier": _TINT,
    },
}

BIOME = re.compile(r"src/main/resources/data/[^/]+/worldgen/biome/.+\.json")


def _object(pairs: list) -> dict:
    out = dict(pairs)
    if len(out) != len(pairs):
        raise semantic_diff.Void("a key twice in one object")
    return out


def _constant(name: str) -> None:
    raise semantic_diff.Void(f"{name} is not JSON")


def read_part(path: str, text: str) -> dict:
    """The biome without its UNREAD entries, each value as canonical text, so that 1, 1.0 and true stay apart."""
    try:
        biome = json.loads(text, object_pairs_hook=_object, parse_constant=_constant)
    except (ValueError, RecursionError, semantic_diff.Void) as err:
        raise semantic_diff.Void(f"{path}: unreadable JSON ({err})") from err
    if not isinstance(biome, dict):
        raise semantic_diff.Void(f"{path}: not a JSON object")
    out = {}
    for key, value in biome.items():
        if key not in UNREAD:
            out[key] = json.dumps(value, sort_keys=True)
            continue
        if not isinstance(value, dict):
            raise semantic_diff.Void(f"{path}: `{key}` is not an object")
        for name, entry in value.items():
            if name not in UNREAD[key]:
                out[f"{key} {name}"] = json.dumps(entry, sort_keys=True)
    return out


def differing_keys(path: str, old: str, new: str) -> set[str]:
    """What differs between two texts of one biome file, the UNREAD entries aside."""
    before, after = read_part(path, old), read_part(path, new)
    return {key for key in before.keys() | after.keys() if before.get(key) != after.get(key)}


def compare_biome(path: str, old: str, new: str) -> None:
    """Return when the change to one biome file is one no generating chunk reads, else raise Void."""
    differ = differing_keys(path, old, new)
    if differ:
        raise semantic_diff.Void(f"{path}: `{min(differ)}` differs, which is not on the list of tools/cost_inert.py")


def classify(old: str, new: str, only: list[str]) -> str:
    biomes: list[str] = []

    def judge(path: str, before: str, after: str) -> None:
        if BIOME.fullmatch(path):
            compare_biome(path, before, after)
            biomes.append(path)
        else:
            semantic_diff.compare(path, before, after)

    semantic_diff.classify(old, new, only, judge)
    return f"unread-biome-keys {len(biomes)} {biomes[0]}" if biomes else "comment-only"


def main(argv: list[str]) -> int:
    if len(argv) < 4:
        print(__doc__, file=sys.stderr)
        return 2
    try:
        print(classify(argv[1], argv[2], argv[3:]))
    except (semantic_diff.Void, ValueError) as err:
        print(f"semantic change: {err}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
