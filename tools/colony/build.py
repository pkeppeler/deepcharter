#!/usr/bin/env python3
"""Writes every file of the colony kit and the colony town from the Python sources in this directory.

Usage: tools/colony/build.py [--check]

  - the kit's blockstates, block models and item definitions (kit.py, sculptures.py, signs.py) under
    src/main/resources/assets/deepcharter/
  - the sign tiles' texture recipes, tools/textures/recipes/colony_signs.json; the textures themselves are drawn by
    tools/textures/texgen.py from those and colony_kit.json
  - the kit's English names in src/lang/en_us/colony.json. Other keys there are kept, but the name of a block with no
    blockstate (a kit block deleted since) is dropped and listed; one that ColonyBlocks or the kit still registers fails the build
  - the town's structure pieces (.nbt) and its layout file, data/deepcharter/colony/layout.json, under src/main/resources/ (town.py):
    ColonyBuilder places the pieces and reads the anchors and the way each terminal faces from the layout when it builds the colony

A file whose content already matches is not rewritten; a structure file matches when the NBT inside it does, whatever bytes
the local zlib would deflate it to. --check writes nothing: it exits 1 and lists every file that differs from what the sources
make, and every file in a generated directory that no source makes. Standard library only.
"""
import argparse
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import horizon  # noqa: E402
import kit  # noqa: E402
import lander  # noqa: E402
import lander_blocks  # noqa: E402
import road  # noqa: E402
import nbt  # noqa: E402
import signs  # noqa: E402
import town  # noqa: E402

ROOT = HERE.parent.parent
ASSETS = ROOT / "src/main/resources/assets/deepcharter"
DATA = ROOT / "src/main/resources/data/deepcharter"
SIGN_RECIPES = ROOT / "tools/textures/recipes/colony_signs.json"
LANG = ROOT / "src/lang/en_us/colony.json"
# Directories every file of which comes from here.
OWNED = (ASSETS / "models/block/colony", DATA / "structure/colony", DATA / "colony")


COLONY_BLOCKS = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/colony/ColonyBlocks.java"
BLOCK_KEY = "block.deepcharter."


def _has_blockstate(block: str, files: dict[Path, bytes]) -> bool:
    path = ASSETS / f"blockstates/{block}.json"
    return path in files or path.is_file()


def dropped_names(files: dict[Path, bytes]) -> list[str]:
    """The keys of the lang file that name a block with no blockstate, which the build drops: the names of kit blocks deleted
    since. Fails for a block that ColonyBlocks or the kit still registers, so a missing blockstate cannot erase its name."""
    lang = json.loads(LANG.read_text()) if LANG.is_file() else {}
    dropped = sorted(key for key in lang if key.startswith(BLOCK_KEY) and not _has_blockstate(key[len(BLOCK_KEY):], files))
    registered = set(re.findall(r'register(?:Block)?\("([a-z_]+)"', COLONY_BLOCKS.read_text())) | set(kit.CATALOGUE)
    kept = [key for key in dropped if key[len(BLOCK_KEY):] in registered]
    if kept:
        raise ValueError(f"{LANG} names {kept}, which ColonyBlocks or the kit registers, but no blockstate file "
                         "exists for them: restore the blockstate, or fix the block's name")
    return dropped


def _json(body) -> bytes:
    return (json.dumps(body, indent=2) + "\n").encode()


def outputs() -> dict[Path, bytes]:
    files: dict[Path, bytes] = {}
    for block in kit.CATALOGUE.values():
        files[ASSETS / f"blockstates/{block.name}.json"] = _json(block.blockstate())
        for name, model in block.models().items():
            files[ASSETS / f"models/block/colony/{name}.json"] = _json(model.json(f"{block.name} model {name}"))
        if block.name != "colony_sculpture":
            files[ASSETS / f"items/{block.name}.json"] = _json({"model": {"type": "minecraft:model", "model": block.item_model}})
    states, models = lander_blocks.files()
    files.update({ASSETS / f"blockstates/{name}.json": _json(body) for name, body in states.items()})
    files.update({ASSETS / f"models/block/colony/{name}.json": _json(body) for name, body in models.items()})
    files[SIGN_RECIPES] = (json.dumps({"recipes": signs.recipes()}, indent=1) + "\n").encode()
    lang = json.loads(LANG.read_text()) if LANG.is_file() else {}
    # A block's name goes with its blockstate: the names of kit blocks deleted since are dropped.
    dropped = set(dropped_names(files))
    lang = {key: name for key, name in lang.items() if key not in dropped}
    lang.update({f"{BLOCK_KEY}{b.name}": b.english for b in kit.CATALOGUE.values()})
    files[LANG] = _json(dict(sorted(lang.items())))
    built = town.build()
    files[ASSETS / "horizon/town.json"] = _json(horizon.drawing(built, town.lights(built)))
    pieces, later, road_pieces, lander_pieces = [], [], [], []
    fallen = [("lander", lander.lander()), ("mast", lander.mast())]
    for path, piece in built.pieces + built.later + built.road + fallen:
        root, origin = piece.to_nbt()
        data = nbt.encode(root)
        file = DATA / f"structure/colony/{path}.nbt"
        if files.setdefault(file, data) != data:
            raise ValueError(f"{path} is built two ways")
        placed = {"structure": f"deepcharter:colony/{path}", "offset": list(origin), "blocks": len(piece.blocks), "displays": len(piece.displays)}
        (later if (path, piece) in built.later else road_pieces if (path, piece) in built.road else lander_pieces
         if (path, piece) in fallen else pieces).append(placed)
    files[DATA / "colony/layout.json"] = _json({"pieces": pieces, "later": later,
                                                "anchors": {name: list(at) for name, at in sorted(built.anchors.items())},
                                                "facings": {name: facing for name, (_, facing) in sorted(town.TERMINALS.items())},
                                                "roads": town.ROADS,
                                                "haul_road": road.layout(road_pieces),
                                                "lander": lander.layout(lander_pieces, [piece for _, piece in fallen]),
                                                "dig_yard": {"from": list(town.DIG_YARD[:2]), "to": list(town.DIG_YARD[2:])},
                                                "doors": [door.json() for door in built.doors],
                                                "power": {"breaker": list(town.BREAKER), "fuse_rack": list(town.FUSE_RACK),
                                                          "glow_level": town.GLOW_LEVEL,
                                                          "lights": [{"at": list(pos), "block": name,
                                                                      **({"building": building} if building else {})}
                                                                     for pos, name, building in town.lights(built)],
                                                          "retired_lights": [{"at": list(pos), "block": name}
                                                                             for pos, name in town.RETIRED_LAMPS],
                                                          "buildings": {
                                                              name: {"breaker": list(site["breaker"]), "facing": site["facing"],
                                                                     "door": [list(at) for at in site["door"]],
                                                                     **({"terminal": list(site["terminal"])}
                                                                        if "terminal" in site else {}),
                                                                     **({"house_before": True} if site.get("house_before") else {})}
                                                              for name, site in sorted(town.SITES.items())}},
                                                "rooms": [{"piece": path, "from": list(low), "to": list(high), "dark": dark}
                                                          for path, low, high, dark in built.rooms()]})
    return files


def holds(path: Path, data: bytes) -> bool:
    """Whether the file at path already holds data. A structure file is compared by the NBT inside its gzip, because another
    zlib build deflates the same NBT to other bytes; every other file byte for byte."""
    if not path.is_file():
        return False
    held = path.read_bytes()
    if path.suffix == ".nbt":
        try:
            return nbt.decode(held) == nbt.decode(data)
        except (OSError, EOFError, ValueError):
            return False
    return held == data


def strays(files: dict[Path, bytes]) -> list[Path]:
    found = []
    for directory in OWNED:
        if directory.is_dir():
            found += [p for p in sorted(directory.rglob("*")) if p.is_file() and p not in files]
    return found


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args(argv)
    files = outputs()
    changed = [p for p, data in files.items() if not holds(p, data)]
    stray = strays(files)
    dropped = dropped_names(files)
    if args.check:
        problems = [f"differs from its source: {p.relative_to(ROOT)}" for p in changed]
        problems += [f"no source makes it: {p.relative_to(ROOT)}" for p in stray]
        problems += [f"names a block with no blockstate, which the build drops: {key} in {LANG.relative_to(ROOT)}" for key in dropped]
        if problems:
            print(f"colony build --check: {len(problems)} problem(s); run tools/colony/build.py\n  " + "\n  ".join(problems), file=sys.stderr)
            return 1
        print(f"colony build --check: {len(files)} files match their sources")
        return 0
    for path in stray:
        path.unlink()
    for path in changed:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(files[path])
    print(f"colony build: {len(files)} files, {len(changed)} written, {len(stray)} stray removed"
          + (f", the names of blocks with no blockstate dropped: {', '.join(dropped)}" if dropped else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
