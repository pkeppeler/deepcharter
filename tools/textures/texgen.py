#!/usr/bin/env python3
"""Builds every block and item texture from its recipe, and the reference sheet of palette and style.

Usage: tools/textures/texgen.py [--palette FILE ...] [--recipes DIR ...] [--out DIR] [--sheet FILE] [--check]
       tools/textures/texgen.py --variant NAME [--check]

The default palette (tools/textures/palette.json) and recipes (tools/textures/recipes/) always load first. Each --palette file
is merged over them key by key, and each --recipes directory replaces recipes and templates by name, so a skin is one palette
file plus any recipes it redraws (docs/design/skins.md). Textures go to --out (default: the mod's
src/main/resources/assets/deepcharter/textures), one PNG per recipe and a .png.mcmeta for each animated one; the reference
sheet (palette swatches and every texture at light levels 0, 3, 7 and 15) is written only when --sheet FILE asks for it. No sheet
is committed: it changes with every recipe, so a tracked copy conflicts between parallel PRs (#372). tools/texture-sheet.sh
publishes it to pr-media/readme/.

--variant builds one test pack named in variants.json (docs/design/texture-density.md): its palettes and recipe directories load
over the default ones, and only the textures those directories define are written, into the pack (with --sheet, a sheet of them alone). A
pack with overlays (docs/design/texture-density-2.md) also gets the blockstates and models of its ore blocks, each the host's own
texture with an overlay over it. It owns every blockstate and model in it, and its assets/minecraft/: --check lists any file there
that it does not make, since an overlay pack replaces nothing of vanilla.

The default run (no --palette, --recipes or --out) also writes the blockstates and models of the mod's ore blocks
(overlays.json, docs/design/ores.md), each the host's own texture, by reference, with the ore art over it, and its --check fails
on any file under the mod's assets/minecraft/ block or item textures, models, blockstates or items, since the mod overrides
no vanilla block or item but the furnaces, chests, barrel, workstations and armour stand it restyles (RESTYLED, ADR 0134).

A file whose pixels already match is not rewritten, so a build on another zlib does not churn the repo. --check writes nothing:
it exits 1 and lists every texture or .mcmeta that differs from what the recipes make, and every PNG under the managed
directories (block/, item/, mob_effect/) that no recipe makes. Art drawn or curated by hand is a PNG under sources/ beside the recipes
directory, which a recipe's source op draws, so it is checked like the rest. Standard library only.
"""
import argparse
import json
import sys
from collections.abc import Mapping
from dataclasses import dataclass, replace
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent))

import pngio  # noqa: E402
import sheet  # noqa: E402
from canvas import Canvas  # noqa: E402
from overlays import Overlays  # noqa: E402
from recipe import Book, Palette, RecipeError  # noqa: E402

ROOT = HERE.parent.parent
DEFAULT_PALETTE = HERE / "palette.json"
DEFAULT_RECIPES = HERE / "recipes"
DEFAULT_OUT = ROOT / "src/main/resources/assets/deepcharter/textures"
VARIANTS = HERE / "variants.json"
# The mod's ore blocks: each draws the host block's texture, by reference, with a cutout overlay of our ore art over it
# (docs/design/ores.md). The blockstates and models are generated into the mod's assets, beside DEFAULT_OUT.
OVERLAYS = HERE / "overlays.json"
MOD_ASSETS = ROOT / "src/main/resources/assets"
# The parts of the vanilla namespace in the mod's assets where no file may be: the mod draws vanilla stone by name and overrides no
# block or item texture or model but those of RESTYLED. (The sky's sun texture, ADR 0030, and the lava of the layers, #241, which
# tools/layer_concepts/make.py draws as animated strips, are the vanilla files it ships, and test_texture_packs pins them.)
MOD_OWNED = tuple(MOD_ASSETS / "minecraft" / part for part in ("textures/block", "textures/item", "models", "blockstates", "items"))
LAVA = tuple(MOD_ASSETS / f"minecraft/textures/block/{name}{suffix}" for name in ("lava_still", "lava_flow") for suffix in (".png", ".png.mcmeta"))
# The vanilla furnaces, chests, barrel, workstations and armour stand in the Company look (#1421, #1835, #1836, #1837, #1843, ADR 0134): their
# models point at the mod's own models and textures, which the recipes draw, and each chest item draws its crate. test_texture_packs
# pins them too.
COPPER_CHESTS = tuple(f"{stage}copper_chest" for stage in ("", "exposed_", "weathered_", "oxidized_"))
RESTYLED = tuple(MOD_ASSETS / f"minecraft/{path}" for path in (
    *(f"models/block/{name}{state}.json" for name in ("furnace", "smoker", "blast_furnace") for state in ("", "_on")),
    "models/block/barrel.json", "models/block/barrel_open.json",
    *(f"models/block/{name}.json" for name in ("crafting_table", "smithing_table", "anvil", "chipped_anvil", "damaged_anvil")),
    "models/item/armor_stand.json",
    *(f"models/block/{name}.json" for name in ("chest", "trapped_chest", *COPPER_CHESTS)),
    *(f"items/{name}.json" for name in ("chest", "trapped_chest", *COPPER_CHESTS, *(f"waxed_{name}" for name in COPPER_CHESTS)))))
# Where a variant pack keeps its textures, under its pack directory.
PACK_TEXTURES = Path("assets/deepcharter/textures")
# A placeable sign's texture and the edit screen's picture of it, cut from the same art so the two never drift.
SIGNS = {"block/stalk_sign": "gui/signs/stalk"}
# Directories of --out whose every PNG must come from a recipe.
MANAGED = ("block", "item", "mob_effect")
# The directories of an overlay pack's assets/ where every file must be one it makes: its blockstates and models, and vanilla's
# namespace, which it leaves alone.
OVERLAY_OWNED = ("deepcharter/blockstates", "deepcharter/models", "minecraft")


@dataclass(frozen=True)
class Target:
    """What one run makes: the recipes it writes (keys), from which book, into out, and the sheet of them if asked for; and the blockstates and
    models it writes, by path, with the directories where every file must be one of them (an overlay pack's, or none)."""

    book: Book
    keys: tuple[str, ...]
    out: Path
    sheet: Path | None
    models: Mapping[Path, bytes]
    owned: tuple[Path, ...]


def load(palettes: list[Path], recipes: list[Path]) -> Book:
    return Book(Palette.load([DEFAULT_PALETTE, *palettes]), [DEFAULT_RECIPES, *recipes])


def shipped() -> Target:
    """The mod's own textures, and the blockstates and models of its ore blocks (overlays.json) over the host's own texture."""
    book = load([], [])
    body = json.loads(OVERLAYS.read_text())
    files = Overlays.parse(body, str(OVERLAYS)).files(book, tuple(book.recipes))
    return Target(book, tuple(book.recipes), DEFAULT_OUT, None, {MOD_ASSETS / path: text for path, text in files.items()},
                  MOD_OWNED)


def variants() -> dict[str, dict]:
    """The test packs of variants.json by name, each {palettes: [file, ...], recipes: [dir, ...], pack: dir} and
    optionally overlays, paths from the repo root."""
    body = json.loads(VARIANTS.read_text())
    if set(body) != {"description", "variants"}:
        raise RecipeError(f"{VARIANTS}: the keys are description and variants, found {sorted(body)}")
    required = {"palettes", "recipes", "pack"}
    for name, entry in body["variants"].items():
        if not required <= set(entry) <= required | {"overlays"} or not entry["recipes"]:
            raise RecipeError(f"{VARIANTS}: variant {name} has palettes, recipes (a non-empty list), pack and optionally "
                              f"overlays, found {sorted(entry)}")
    return body["variants"]


def variant(name: str) -> Target:
    """The test pack: its palettes and recipe directories over the default ones, writing only the recipes they define, and with
    overlays, its ore blocks' blockstates and models."""
    known = variants()
    if name not in known:
        raise RecipeError(f"no variant {name!r} in {VARIANTS}; the variants are {sorted(known)}")
    entry = known[name]
    directories = [ROOT / directory for directory in entry["recipes"]]
    book = load([ROOT / palette for palette in entry["palettes"]], directories)
    keys = tuple(key for key, recipe in book.recipes.items() if recipe.origin in directories)
    pack = ROOT / entry["pack"]
    if "overlays" not in entry:
        return Target(book, keys, pack / PACK_TEXTURES, None, {}, ())
    files = Overlays.parse(entry["overlays"], f"{VARIANTS}: variant {name}").files(book, keys)
    assets = pack / "assets"
    return Target(book, keys, pack / PACK_TEXTURES, None, {assets / path: body for path, body in files.items()},
                  tuple(assets / directory for directory in OVERLAY_OWNED))


def edit_face(sign: Canvas) -> Canvas:
    """The sign as its edit screen draws it, 24 x 26: the front of the board over the front of the post, as vanilla's is."""
    face = Canvas.blank(24, 26)
    for y in range(12):
        for x in range(24):
            face.put(x, y, sign.get(x, y + 2))
    for y in range(14):
        for x in range(2):
            face.put(x + 11, y + 12, sign.get(x + 28, y))
    return face


def outputs(target: Target) -> dict[str, bytes | pngio.Rgba]:
    """Every file the target's recipes make, relative to its out: an Rgba image per PNG, the text of each .mcmeta."""
    book = target.book
    files: dict[str, bytes | pngio.Rgba] = {}
    for key in target.keys:
        recipe = book.recipes[key]
        files[f"{key}.png"] = book.image(key).to_rgba()
        if key in SIGNS:
            files[f"{SIGNS[key]}.png"] = edit_face(book.image(key)).to_rgba()
        if recipe.animation:
            body = {"animation": {"frametime": recipe.animation.frametime}}
            files[f"{key}.png.mcmeta"] = (json.dumps(body, indent=2) + "\n").encode()
    return files


def differs(path: Path, want: bytes | pngio.Rgba) -> bool:
    return pngio.stale(path, want if isinstance(want, bytes) else pngio.encode(want))


def strays(target: Target) -> list[str]:
    made = {f"{key}.png" for key in target.keys}
    found = []
    for directory in MANAGED:
        for path in sorted((target.out / directory).rglob("*.png")):
            name = path.relative_to(target.out).as_posix()
            if name not in made:
                found.append(name)
    return found


def unmade(target: Target) -> list[str]:
    """Every file in the target's owned directories that it does not make, by its path from the repo root."""
    return [path.relative_to(ROOT).as_posix() for directory in target.owned for path in sorted(directory.rglob("*"))
            if path.is_file() and path not in target.models and path not in LAVA + RESTYLED]


def unmade_help(files: list[str]) -> str:
    """What to do about a file in an overlay pack's blockstates, models or assets/minecraft/ that the generator does not make."""
    return (f"texgen: {len(files)} file(s) in an overlay pack are not made by its overlays in tools/textures/variants.json. Name the "
            "block in the variant's overlays, or delete the file: an overlay pack replaces no vanilla file, and its models are "
            "generated.\n  " + "\n  ".join(files))


def stray_help(stray: list[str]) -> str:
    """What to do about PNGs that no recipe makes: a rebuild cannot reproduce them, so the build and --check refuse them."""
    return (f"texgen: {len(stray)} PNG(s) have no recipe. Give each a recipe in tools/textures/recipes/blocks.json (a block/ texture) "
            "or items.json (an item/ texture), or effects.json (a mob_effect/ icon), named by its path without .png. For art drawn or curated by hand, put the PNG under "
            "tools/textures/sources/ and use the source op. See docs/design/skins.md#textures.\n  " + "\n  ".join(stray))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--palette", type=Path, action="append", default=[])
    parser.add_argument("--recipes", type=Path, action="append", default=[])
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--sheet", type=Path, help="also write the reference sheet here (not with --check)")
    parser.add_argument("--variant")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args(argv)
    if args.variant and (args.palette or args.recipes or args.out != DEFAULT_OUT):
        parser.error("--variant takes its palette, recipes and pack from variants.json; give none of them with it")
    if args.check and args.sheet:
        parser.error("--check compares no sheet: the sheet is generated on request and never committed")
    try:
        if args.variant:
            target = variant(args.variant)
        elif args.out == DEFAULT_OUT and not args.palette and not args.recipes:
            target = shipped()
        else:
            # A skin build writes textures only: the models and blockstates are the mod's, and a skin inherits them by name.
            book = load(args.palette, args.recipes)
            target = Target(book, tuple(book.recipes), args.out, None, {}, ())
        target = replace(target, sheet=args.sheet)
        files = outputs(target)
        reference = sheet.render(target.book, list(target.keys)).to_rgba() if target.sheet else None
    except RecipeError as error:
        print(f"texgen: {error}", file=sys.stderr)
        return 2

    changed = [name for name, want in files.items() if differs(target.out / name, want)]
    changed_models = [path for path, want in target.models.items() if differs(path, want)]
    sheet_changed = target.sheet is not None and differs(target.sheet, reference)
    stray = strays(target)
    foreign = unmade(target)
    if stray:
        print(stray_help(stray), file=sys.stderr)
    if foreign:
        print(unmade_help(foreign), file=sys.stderr)
    if args.check:
        stale = changed + [path.relative_to(ROOT).as_posix() for path in changed_models]
        if stale:
            print(f"texgen --check: {len(stale)} file(s) differ from what their recipes make; run tools/textures/texgen.py to rebuild them:\n  "
                  + "\n  ".join(stale), file=sys.stderr)
        if stale or stray or foreign:
            return 1
        print(f"texgen --check: {len(files) + len(target.models)} files match {len(target.keys)} recipes")
        return 0
    if stray or foreign:
        return 1
    for name in changed:
        path = target.out / name
        path.parent.mkdir(parents=True, exist_ok=True)
        want = files[name]
        path.write_bytes(want if isinstance(want, bytes) else pngio.encode(want))
    for path in changed_models:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(target.models[path])
    if sheet_changed:
        target.sheet.parent.mkdir(parents=True, exist_ok=True)
        target.sheet.write_bytes(pngio.encode(reference))
    written = len(changed) + len(changed_models)
    print(f"texgen: {len(target.keys)} recipes, {written} file(s) written{', reference sheet written' if sheet_changed else ''}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
