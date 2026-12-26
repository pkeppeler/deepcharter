#!/usr/bin/env python3
"""Writes the layers' rock and lava (the shipped blocks of layers 1 and 2, #241, and of layer 3, #972), the layer concept packs and scenes (docs/design/layer-concepts-2.md,
#447; round 1 was #241) from the Python sources in this directory.

Usage: tools/layer_concepts/make.py [--check]
       tools/py tools/textures/texgen.py            draws the shipped textures from the recipes written here
       tools/py tools/textures/texgen.py --variant layer_grain   (and layer_form_1, _2, _3): draws a test pack's textures

  - the shipped rock of layers 1 to 3, the user's pick of round 2 (Grain): the texgen recipes tools/textures/recipes/layer_rock.json, and the
    blockstates, models and item definitions of its blocks in the mod's assets: packed shale and green shale and their rubble, cubes, and the hardpan
    and black shale of layer 1's strata (#1277), cubes too; layer 3's
    columnar basalt, round 1's hexagonal columns in Grain, which line the faces open to its caverns, and the dark basalt core between them (#504)
  - the lava of every layer, minecraft:block/lava_still and lava_flow, animated, under the mod's assets/minecraft (the one block texture of vanilla
    that the mod redraws)
  - three kinds of test pack under src/gametest/resources/resourcepacks/layer_concept_<pack>/:
      grain, the rock and rubble of layer 3 as round 2 drew it, on vanilla andesite and diorite, for the scenes;
      a layer's form (form_1, form_2, form_3): the Company Rock and the breach crust of that layer, in the formation the user assigned it. One block
      has one blockstate, so the scenario turns on the form of the layer it shoots
  - the atmosphere of the scenes, shared by all packs: one biome per layer and kind of light, under
    src/gametest/resources/data/deepcharter-test/worldgen/biome/ (the scenario puts the scene's box in the biome with /fillbiome, so no file
    of src/main changes)
  - the scene of each layer, as a structure file under src/gametest/resources/data/deepcharter-test/structure/layer_concepts/, and the cameras
    of the evidence scenario in layer_concepts/scenes.json beside them (scenes.py)

A file whose content already matches is not rewritten. --check writes nothing: it exits 1 and lists every file that differs from what the
sources make, and every file in a generated directory that no source makes. The textures themselves are texgen's, and its own --check
covers them. A PNG is compared by its pixels, so another zlib on another machine does not fail it. Standard library only.
"""
import argparse
import json
import re
import sys
from dataclasses import replace
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent / "colony"))
sys.path.insert(0, str(HERE.parent))

import art  # noqa: E402
import nbt  # noqa: E402
import pngio  # noqa: E402
import scenes  # noqa: E402
import seams  # noqa: E402
import shapes  # noqa: E402

ROOT = HERE.parent.parent
DATA = ROOT / "src/gametest/resources/data/deepcharter-test"
STRUCTURES = DATA / "structure/layer_concepts"
SCENES = DATA / "layer_concepts/scenes.json"
MOD_ASSETS = ROOT / "src/main/resources/assets"
SHIPPED_RECIPES = ROOT / "tools/textures/recipes/layer_rock.json"
# The user's pick of round 2 (2026-10-11) was Grain for all three layers. The rock of layers 1 to 3 is the mod's own blocks; the scenes still draw layer
# 3's on the test pack of that name.
GRAIN = "grain"
# The fixed form of each layer: its formation's Company Rock and breach crust.
FORMS = tuple(f"form_{layer}" for layer in scenes.LAYERS)
PACKS = (GRAIN,) + FORMS
PACK_FORMAT = 97
BIOMES = DATA / "worldgen/biome"

# Section 6 of docs/design/art-direction.md, as the tryouts (docs/design/tryouts, art-direction-options.md section 4) used it: the original
# game's depth-band fog colours, darkened (layer 1 brown going black, layer 2 a near-black green), near-black ambient light (the layers' own dimension-type values), and fog that
# starts at 2 blocks and ends at 40 (layer 1) or 28 (layer 2). Layer 3 does not exist yet and section 6 does not cover it: its fog is an
# assumption, a near-black blue a little closer than layer 2's, with ambient light as dark as layer 2's.
ATMOSPHERE = {
    1: {"fog_color": "#24160e", "ambient_light_color": "#1c1814", "fog_start": 2.0, "fog_end": 40.0},
    2: {"fog_color": "#0a150e", "ambient_light_color": "#0c0a09", "fog_start": 2.0, "fog_end": 28.0},
    3: {"fog_color": "#080d16", "ambient_light_color": "#090a0c", "fog_start": 2.0, "fog_end": 24.0},
}
# block_light_tint is one value at the camera (the lightmap has one tint), so a view is shot under one kind of light: sodium amber for the
# Company's lamps, cold for the deep's own light (the breach chamber, lit by the crust).
TINTS = {"company": "#ffbf6a", "deep": "#b4d2ff"}


def recipes_path(pack: str) -> Path:
    return ROOT / f"tools/textures/variants/layer_{pack}/recipes/layers.json"


def pack_dir(pack: str) -> Path:
    return ROOT / f"src/gametest/resources/resourcepacks/layer_concept_{pack}"


# How many models of the rock block each layer has. Layer 1's beds are the likeliest to read as ruled courses, so no two neighbours should match.
ROCK_VARIANTS = {1: 10, 2: 10, 3: 6}
RUBBLE_VARIANTS = 2
# How many textures a layer's rock has for its top and bottom: a floor or a roof is one texture, and four of them keep it from repeating at the size
# of a block.
END_VARIANTS = 4
# The mod's rock block of layers 1 and 2 and its rubble, which the formation pass of worldgen will place.
BLOCKS = {1: ("packed_shale", "packed_shale_rubble"), 2: ("green_shale", "green_shale_rubble")}
SHIPPED_LAYERS = tuple(BLOCKS)
# Layer 3's rock and rubble: the vanilla blocks that stand in for them in the test pack, and the stem of their textures and models.
LAYER_3 = ("andesite", "diorite")
LAYER_3_STEMS = ("lc_rock_3", "lc_rubble_3")
# Layer 3's own blocks (#972): the columns that line its caverns, and the dark core between them (#504).
COLUMNS = "columnar_basalt"
CORE = "basalt_core"
# The texture of the dark body behind the columns (column_faces), the core block's first look in basalt's own ramp (#1551 made the core block's textures grey).
COLUMN_CORE = "columnar_basalt_core"
# How many pixels behind an open side the dark body of layer 3's rock stands (ColumnFacesModel): past every column's flat side.
GROOVE = 7.0
# The seed of the core of the Grain pack (lc_core_3), the first of the shipped core's.
CORE_SEED = 309

# The colour ramp of each layer's rock: rust-brown shale, grey-green shale, and the cold basalt of the columns.
SHADES = {1: art.ramp("shale1", 6), 2: art.ramp("shale2", 6), 3: art.ramp("basalt3", 6)}
# The middle shade of each ramp. Round 1 sat at 2 and the stills were nearly black; 3 is as light as the lit rock can be and stay a near-black
# layer. Layer 2's shale is darker and its steps smaller, so its texture sits one shade higher again for the same contrast.
MID = {1: 3, 2: 4, 3: 4}

CRUST = art.ramp("crust", 6)
# The seed of layer 3's crust plates, which the glow of their cracks must match.
CRUST_SEED = 61


# ---------------------------------------------------------------------------------------------------------------- textures

# The noise that all the variants of a layer's rock share at their edges (art.soft), by layer and whether it is the top and bottom, so that a block of one
# variant meets a block of another where the noise meets itself: the first seed whose own grain tiles (round 2 chose the first whose grain and whose
# mottles both did, so these are the seeds the user saw and picked).
SHARED_NOISE = {(1, False): 90100, (1, True): 90107, (2, False): 90200, (2, True): 93207, (3, False): 91300, (3, True): 95307}

# The rock of layers 1 to 3 is drawn in one neutral grey ramp and tinted at render time (#1551): layer 1's packed shale, hardpan and black shale,
# layer 2's green shale and layer 3's basalt core multiply it by RockTint's colour for their depth, so each zone has its colour and the rock gives
# way from one to the next with no block between. The ramp's middle shade times a rock's home tint is that rock's old middle shade (palette.json,
# claim_grey). Layer 3's columns keep their own ramp: only the core behind them is tinted.
CLAIM_GREY = "claim_grey"

# The strata of layer 1 (#1277): each zone of The Claim has a rock of its own, so a descent reads as progress in the wall and on the
# scanner. Stone Benches keeps the packed shale; over it lies the pale, warm hardpan of Topsoil Claims and under it the cold black shale
# of Deep Claim, which leads on to layer 2's grey-green. Each is layer 1's Grain in a ramp of its own, as many variants and ends as the
# packed shale. By block: its ramp, the shared noise of its sides and of its ends (the first seeds from 91100 and 91300 that tile), and
# the first seed of its variants.
# The tint (0xRRGGBB) that gives each tinted rock its home colour from the grey ramp: its old middle shade over the ramp's, as RockTint.java has
# it (test_layer_concepts holds the two equal). The scanner and the item model use the same numbers.
HOME_TINT = {"packed_shale": 0xD2805A, "hardpan": 0xC7EA68, "black_shale": 0x9FAFD4, "green_shale": 0x69937C, "basalt_core": 0x6E84B1}
STRATA = {"hardpan": (CLAIM_GREY, 91101, 91102, 1100), "black_shale": (CLAIM_GREY, 91300, 91302, 1300)}


def stems(layer: int) -> tuple[str, str]:
    """The name of the rock and of the rubble of a layer, the stem of its textures and models."""
    return BLOCKS[layer] if layer in BLOCKS else LAYER_3_STEMS


def rock_grids(layer: int) -> dict[str, art.Grid]:
    """Every tiling texture of the rock of one layer, by name: the rock and its end, the rubble and its end."""
    rock, rubble = stems(layer)
    shades, mid = SHADES[layer], MID[layer]
    rock_shades = art.ramp(CLAIM_GREY, 6) if layer in SHIPPED_LAYERS else shades
    side, end = SHARED_NOISE[layer, False], SHARED_NOISE[layer, True]
    seed = 100 * layer
    out: dict[str, art.Grid] = {}
    for i in range(ROCK_VARIANTS[layer]):
        out[f"{rock}_{i}"] = fitted(lambda s: art.grained(rock_shades, s, mid, side), seed + i)
    for j in range(END_VARIANTS):
        out[f"{rock}_end_{j}"] = fitted(lambda s: art.grained(rock_shades, s, mid, end), seed + 15 + j)
    for i in range(RUBBLE_VARIANTS):
        out[f"{rubble}_{i}"] = fitted(lambda s: art.shards(shades, s), seed + 20 + i, seams.MAX_RUBBLE_INSIDE)
    out[f"{rubble}_end"] = fitted(lambda s: art.shards(shades, s), seed + 22, seams.MAX_RUBBLE_INSIDE)
    return out


def stratum_grids(block: str) -> dict[str, art.Grid]:
    """Every tiling texture of one stratum of layer 1, by name: its sides and its ends."""
    ramp, side, end, seed = STRATA[block]
    shades, mid = art.ramp(ramp, 6), MID[1]
    out = {f"{block}_{i}": fitted(lambda s: art.grained(shades, s, mid, side), seed + i) for i in range(ROCK_VARIANTS[1])}
    for j in range(END_VARIANTS):
        out[f"{block}_end_{j}"] = fitted(lambda s: art.grained(shades, s, mid, end), seed + 15 + j)
    return out


def fitted(draw, seed: int, ceiling: float = seams.MAX_INSIDE) -> art.Grid:
    """The first texture that draw(seed), draw(seed + 1000), ... makes that tiles (the seam numbers of seams.py) at a contrast and density near
    vanilla's. A texture is a pure function of its seed, so the choice is the same on every machine; it fails when 50 seeds give none, rather than
    keep a texture that does not tile."""
    for attempt in range(50):
        grid = draw(seed + 1000 * attempt)
        found = seams.measure(image(grid).pixels, art.SIZE)
        if found.seamless() and seams.MIN_INSIDE <= found.inside <= ceiling:
            return grid
    raise ValueError(f"no seed from {seed} gives a texture that tiles")


def form_grids(layer: int) -> dict[str, art.Grid]:
    """Every tiling texture of one layer's Company Rock and breach crust, apart from the glow of layer 3's seams."""
    out: dict[str, art.Grid] = {"lc_core": art.core(SHADES[layer], 9)}
    if layer == 1:
        out["lc_crust_side"] = fitted(lambda s: art.bedded(CRUST, s, 3, mid=3), 31, seams.MAX_RUBBLE_INSIDE)
        out["lc_crust_top"] = fitted(lambda s: art.ledge(CRUST, s, mid=3), 32, seams.MAX_RUBBLE_INSIDE)
    elif layer == 2:
        for name, seed in (("lc_crust_side", 41), ("lc_crust_top", 42)):
            out[name] = fitted(lambda s: art.breccia(CRUST, s, cells=5, aspect=1.3, shear=0.4, mid=3, seam_gap=1.0, seam_p=0.8), seed, seams.MAX_RUBBLE_INSIDE)
    else:
        plates, _ = art.crust_plates(CRUST_SEED)
        out["lc_crust_side"] = plates
        out["lc_crust_top"] = plates
    return out


def form_textures(layer: int) -> dict[str, dict]:
    """Every texture recipe of one layer's form, by key (block/<name>)."""
    out = {f"block/{name}": art.recipe(grid) for name, grid in form_grids(layer).items()}

    def put(name: str, grid, **kw) -> None:
        out[f"block/{name}"] = art.recipe(grid, **kw)

    if layer == 1:
        put("lc_company_rock_0", art.basalt_plug(11, (7, 7)))
        put("lc_company_rock_1", art.basalt_plug(12, (5, 9)))
        put("lc_company_rock_end", art.basalt_plug(13, None))
    elif layer == 2:
        # The Company's shotcrete in the mod's own colony wall blocks, over the colony kit's pale concrete, so the wall is not the palest thing in a frame.
        put("colony/concrete_footing", art.shotcrete())
        put("colony/concrete_footing_cracked", art.shotcrete(cracked=True))
        put("lc_company_rock_0", art.stencilled_concrete(21, "CO"))
        put("lc_company_rock_1", art.stencilled_concrete(22, "07"))
        put("lc_company_rock_end", art.stencilled_concrete(23, "", band=False))
    else:
        put("lc_company_rock_0", art.brass_collar_plug(51))
        put("lc_company_rock_1", art.brass_collar_plug(52))
        put("lc_company_rock_end", art.hex_cap(art.ramp("plug", 6), 53))
        _, crack = art.crust_plates(CRUST_SEED)
        put("lc_crust_seam_glow", art.seam_glow(crack, 62), kind="cutout", glow_over="block/lc_crust_top")
    return out


# The variants that have a cross-joint, and the texture row of its crack. Two of them: with more, the cracks of columns side by
# side line up across a wall and look ruled.
CRACK_ROWS = {1: 3, 3: 11}


def cracked(side: art.Grid, row: int) -> art.Grid:
    """A column's side with a cross-joint drawn on it as a crack: one joined line, a shade darker than the grain and fading at its ends,
    that steps a texel down half way. It lies where every side of the column shows at least four of its texels, so none is left as a lone
    square. Only the texture shows the joint: the column itself is one piece (shapes.prism)."""
    out = [list(at) for at in side]
    for x in range(5, 11):
        out[row + (x > 7)][x] = SHADES[3][2]
    out[row + 1][7] = SHADES[3][2]
    return out


def column_grids() -> dict[str, art.Grid]:
    """The textures of layer 3's own blocks, by name: the Grain pack's column sides and ends, the textures the user picked, and the core in as
    many sides and ends as a rock of layers 1 and 2 has, so an ore has the same number of looks in it (overlays.json). Core 0 is the pack's."""
    rock, _ = LAYER_3_STEMS
    columns = {name.replace(rock, COLUMNS): grid for name, grid in rock_grids(3).items() if name.startswith(rock)}
    # The rows are far apart, so the cracks of columns side by side do not line up into one stripe along a wall.
    for i, row in CRACK_ROWS.items():
        columns[f"{COLUMNS}_{i}"] = cracked(columns[f"{COLUMNS}_{i}"], row)
    grey = art.ramp(CLAIM_GREY, 6)
    core = {f"{CORE}_{i}": art.core(grey, CORE_SEED + i) for i in range(ROCK_VARIANTS[1])}
    ends = {f"{CORE}_end_{j}": art.core(grey, CORE_SEED + ROCK_VARIANTS[1] + j) for j in range(END_VARIANTS)}
    # The columns' own core, in basalt's ramp: the core block is grey and tinted by depth, and a column is not.
    return columns | core | ends | {COLUMN_CORE: art.core(SHADES[3], CORE_SEED)}


def shipped_recipes() -> dict[str, dict]:
    """The texgen recipes of the mod's rock of layers 1 to 3, by key (block/<name>): tools/textures/recipes/layer_rock.json."""
    grids = {name: grid for layer in SHIPPED_LAYERS for name, grid in rock_grids(layer).items()} | column_grids()
    grids |= {name: grid for block in STRATA for name, grid in stratum_grids(block).items()}
    return {f"block/{name}": art.recipe(grid) for name, grid in grids.items()}


def textures(pack: str) -> dict[str, dict]:
    """Every texture recipe of a pack, by key (block/<name>)."""
    if pack == GRAIN:
        return {f"block/{name}": art.recipe(grid) for name, grid in rock_grids(3).items()} | {
            "block/lc_core_3": art.recipe(art.core(SHADES[3], 309))}
    return form_textures(int(pack.removeprefix("form_")))


# ---------------------------------------------------------------------------------------------------------------- models

def shipped_models(layer: int) -> dict[str, dict]:
    """The models of the mod's rock and rubble of a layer, by name: plain cubes, each texture with the end texture of the next of its few."""
    rock, rubble = BLOCKS[layer]
    out = {f"{rock}_{i}": shapes.cube(f"{rock}_{i}", f"{rock}_end_{i % END_VARIANTS}", tinted=rock in HOME_TINT)
           for i in range(ROCK_VARIANTS[layer])}
    return out | {f"{rubble}_{i}": shapes.cube(f"{rubble}_{i}", f"{rubble}_end") for i in range(RUBBLE_VARIANTS)}


def column_models() -> dict[str, dict]:
    """The models of layer 3's own blocks, by name: the columns of the Grain pack, on the mod's textures, and plain cubes of the core."""
    out = {}
    for i in range(ROCK_VARIANTS[3]):
        m = shapes.prism(i)
        # The body behind the columns (column_faces) stands in for the pack's core box, the first. Each other box is one of the three
        # rectangles of a hexagon, whose east and west sides lie inside the other two, where nothing sees them.
        m.boxes = [replace(box, textures=box.textures | {"east": None, "west": None}) for box in m.boxes[1:]]
        m.textures = {name: at for name, at in shapes.rock_textures(f"{COLUMNS}_{i}", f"{COLUMNS}_end_{i % END_VARIANTS}", COLUMN_CORE).items()
                      if name != "core"}
        out[f"{COLUMNS}_{i}"] = m.json(f"layer 3 {COLUMNS} {i}")
    return out | {f"{CORE}_{i}": shapes.cube(f"{CORE}_{i}", f"{CORE}_end_{i % END_VARIANTS}", tinted=True) for i in range(ROCK_VARIANTS[1])}


def column_faces(plain: list[dict], columns: list[dict]) -> dict:
    """A blockstate variant drawn by the client's ColumnFacesModel (#504, ADR 0259): columns on the open sides, before a body nothing shows through."""
    return {"fabric:type": "deepcharter:column_faces", "plain": plain, "columns": columns, "body": shapes.tex(COLUMN_CORE), "groove": GROOVE}


def grain_models() -> dict[str, dict]:
    """Every model of the Grain pack, by name: the hexagonal columns of layer 3's rock and rubble."""
    rock, rubble = LAYER_3_STEMS
    out = {}
    for stem, count in ((rock, ROCK_VARIANTS[3]), (rubble, RUBBLE_VARIANTS)):
        for i in range(count):
            m = shapes.prism(i if stem == rock else i + 1)
            end = f"{rock}_end_{i % END_VARIANTS}" if stem == rock else f"{rubble}_end"
            m.textures = shapes.rock_textures(f"{stem}_{i}", end, "lc_core_3")
            out[f"{stem}_{i}"] = m.json(f"layer 3 {stem} {i}")
    return out


def form_models(layer: int) -> dict[str, dict]:
    """Every model of a layer form's pack, by name: the Company Rock in two variants and the breach crust, a plain cube in layers 1 and 2 and a
    cube with a layer of glow over its cracks in layer 3."""
    formation = scenes.FORMATIONS[layer]
    out = {}
    for i in range(2):
        m = {"a": shapes.plug_a, "b": shapes.concrete_b}.get(formation, lambda: shapes.prism(0, collar=True))()
        m.textures = shapes.rock_textures(f"lc_company_rock_{i}", "lc_company_rock_end", "lc_core")
        out[f"lc_company_rock_{i}"] = m.json(f"layer {layer} company rock {i}")
    if formation == "c":
        m = shapes.crust_c()
        m.textures = {"side": shapes.tex("lc_crust_side"), "top": shapes.tex("lc_crust_top"), "glow": shapes.tex("lc_crust_seam_glow"),
                      "particle": shapes.tex("lc_crust_side")}
        out["lc_breach_crust_0"] = m.json(f"layer {layer} crust")
    else:
        out["lc_breach_crust_0"] = shapes.cube("lc_crust_side", "lc_crust_top")
    return out


def pack_models(pack: str) -> dict[str, dict]:
    return grain_models() if pack == GRAIN else form_models(int(pack.removeprefix("form_")))


def blockstates(pack: str, models: dict[str, dict]) -> dict[str, dict]:
    """The blockstates of a pack, by path under assets/."""
    def listed(names, y_turns=shapes.HEX_Y_TURNS):
        return {"variants": {"": shapes.variants(names, y_turns)}}

    if pack == GRAIN:
        return {f"minecraft/blockstates/{block}.json": listed([n for n in models if n.startswith(f"{stem}_")])
                for block, stem in zip(LAYER_3, LAYER_3_STEMS)}
    crusts = [n for n in models if n.startswith("lc_breach_crust_")]
    return {
        "deepcharter/blockstates/company_rock.json": listed([f"lc_company_rock_{i}" for i in range(2)]),
        "deepcharter/blockstates/breach_crust.json": listed(crusts),
    }


def item_model(block: str, model: str) -> dict:
    """The item definition's model of a block: a tinted rock's item carries its home tint, as the block does where no depth tells (RockTint)."""
    body: dict = {"type": "minecraft:model", "model": shapes.model_id(model)}
    if block in HOME_TINT:
        body["tints"] = [{"type": "minecraft:constant", "value": HOME_TINT[block]}]
    return body


def map_icons() -> dict[Path, bytes]:
    """The feature map icons of the tinted rock (#1551): the first texture of each rock times its home tint, since the rock's own textures are
    neutral grey. One PNG each, under textures/map/."""
    grids = rock_grids(1) | rock_grids(2) | column_grids() | {name: grid for block in STRATA for name, grid in stratum_grids(block).items()}
    out: dict[Path, bytes] = {}
    for block, tint in HOME_TINT.items():
        grey = image(grids[f"{block}_0"])
        pixels = bytearray(grey.pixels)
        for at in range(0, len(pixels), 4):
            for channel in range(3):
                pixels[at + channel] = round(pixels[at + channel] * ((tint >> (16 - 8 * channel)) & 0xFF) / 255)
        out[MOD_ASSETS / f"deepcharter/textures/map/{block}_tinted.png"] = pngio.encode(pngio.Rgba(grey.width, grey.height, bytes(pixels)))
    return out


def shipped_files() -> dict[Path, bytes]:
    """The files of the mod's rock blocks of layers 1 to 3 under src/main: the recipes of their textures, and each block's blockstate (a plain cube,
    never turned or mirrored: see the model guard; layer 3's columns are hexagons, turned about the vertical as the Grain pack turns them), its
    models and its item."""
    files = {SHIPPED_RECIPES: _json({"recipes": shipped_recipes()}), **map_icons()}
    for layer in SHIPPED_LAYERS:
        models = shipped_models(layer)
        for name, body in models.items():
            files[MOD_ASSETS / f"deepcharter/models/block/{name}.json"] = _json(body)
        for block in BLOCKS[layer]:
            names = [n for n in models if re.fullmatch(rf"{block}_\d", n)]
            files[MOD_ASSETS / f"deepcharter/blockstates/{block}.json"] = _json({"variants": {"": shapes.variants(names, (0,))}})
            files[MOD_ASSETS / f"deepcharter/items/{block}.json"] = _json({"model": item_model(block, f"{block}_0")})
    for block in STRATA:
        names = [f"{block}_{i}" for i in range(ROCK_VARIANTS[1])]
        for i, name in enumerate(names):
            files[MOD_ASSETS / f"deepcharter/models/block/{name}.json"] = _json(
                shapes.cube(name, f"{block}_end_{i % END_VARIANTS}", tinted=True))
        files[MOD_ASSETS / f"deepcharter/blockstates/{block}.json"] = _json({"variants": {"": shapes.variants(names, (0,))}})
        files[MOD_ASSETS / f"deepcharter/items/{block}.json"] = _json({"model": item_model(block, names[0])})
    files[MOD_ASSETS / "deepcharter/models/block/tinted_cube_column.json"] = _json(shapes.tinted_cube_column())
    models = column_models()
    for name, body in models.items():
        files[MOD_ASSETS / f"deepcharter/models/block/{name}.json"] = _json(body)
    columns = [n for n in models if n.startswith(f"{COLUMNS}_")]
    cores = [n for n in models if n.startswith(f"{CORE}_")]
    turned = shapes.variants(columns, shapes.HEX_Y_TURNS)
    for block, plain in ((COLUMNS, turned), (CORE, shapes.variants(cores, (0,)))):
        files[MOD_ASSETS / f"deepcharter/blockstates/{block}.json"] = _json({"variants": {"": column_faces(plain, turned)}})
    for block, model in ((COLUMNS, columns[0]), (CORE, cores[0])):
        files[MOD_ASSETS / f"deepcharter/items/{block}.json"] = _json({"model": item_model(block, model)})
    return files


# ---------------------------------------------------------------------------------------------------------------- scenes

def structure_bytes(scene: scenes.Scene) -> bytes:
    root, origin = scene.piece.to_nbt()
    if origin != (0, 0, 0):
        raise ValueError(f"scene of layer {scene.layer}: its lowest corner is at {origin}, not 0,0,0; the scene is not a box from the origin")
    return nbt.encode(root)


def scene_body(all_scenes: dict[int, scenes.Scene]) -> dict:
    return {
        "size": [scenes.X, scenes.Y, scenes.Z],
        "scenes": {
            f"layer_{layer}": {"structure": f"deepcharter-test:layer_concepts/layer_{layer}",
                               "dimension": scenes.DIMENSION[layer],
                               "lava": [list(at) for at in scene.lava],
                               "views": [{"name": v.name, "eye": list(v.eye), "target": list(v.target), "wait": v.wait, "light": v.light, "lamp": v.lamp} for v in scene.views]}
            for layer, scene in all_scenes.items()
        },
    }


# ---------------------------------------------------------------------------------------------------------------- lava

LAVA_DIR = MOD_ASSETS / "minecraft/textures/block"
# Ticks to a frame: the still lava (24 frames) swells and fades over 4 seconds, and the flow (16 frames, one pixel a frame) slides one block in 2.4.
LAVA_FRAMETIME = {"lava_still": 4, "lava_flow": 3}


def palette() -> dict[str, str]:
    """The colour of every ramp entry, `name.index`: texgen's default palette with the layer palette over it."""
    colours: dict[str, str] = {}
    for path in (ROOT / "tools/textures/palette.json", ROOT / "tools/textures/variants/layers/palette.json"):
        for name, value in json.loads(path.read_text())["colours"].items():
            if isinstance(value, list):
                colours.update({f"{name}.{i}": hexa for i, hexa in enumerate(value)})
            else:
                colours[name] = value
    return colours


def image(grid) -> pngio.Rgba:
    """A grid of palette names as an image."""
    colours = palette()
    out = bytearray()
    for row in grid:
        for name in row:
            hexa = colours[name].lstrip("#")
            out += bytes(int(hexa[i:i + 2], 16) for i in (0, 2, 4)) + b"\xff"
    return pngio.Rgba(len(grid[0]), len(grid), bytes(out))


def lava() -> dict[Path, bytes]:
    """The lava of every layer, minecraft:block/lava_still and lava_flow, as the vertical strips of frames that the game animates, with their .mcmeta
    (a PNG without one is a single frame). The flow is 32 x 32 a frame, as vanilla's is, and both wrap on a 16-pixel block (art.py), so no two blocks of lava
    meet at a seam. One texture for both layers, because lava's shape is the axis and its texture is not."""
    out: dict[Path, bytes] = {}
    for name, frames in (("lava_still", art.lava_still(7)), ("lava_flow", art.lava_flow(9))):
        out[LAVA_DIR / f"{name}.png"] = pngio.encode(image([row for frame in frames for row in frame]))
        out[LAVA_DIR / f"{name}.png.mcmeta"] = _json({"animation": {"frametime": LAVA_FRAMETIME[name]}})
    return out


# ---------------------------------------------------------------------------------------------------------------- atmosphere

def biome_body(layer: int, light: str) -> dict:
    """A biome that carries only atmosphere: no features, no spawns. The scenario sets a scene's box to it."""
    a = ATMOSPHERE[layer]
    return {
        "attributes": {
            "minecraft:visual/fog_color": a["fog_color"],
            "minecraft:visual/fog_start_distance": a["fog_start"],
            "minecraft:visual/fog_end_distance": a["fog_end"],
            "minecraft:visual/ambient_light_color": a["ambient_light_color"],
            "minecraft:visual/block_light_tint": TINTS[light],
        },
        "carvers": [],
        "downfall": 0.0,
        "effects": {"water_color": "#3f76e4"},
        "features": [[] for _ in range(11)],
        "has_precipitation": False,
        "temperature": 0.5,
    }


# ---------------------------------------------------------------------------------------------------------------- the files

def _json(body) -> bytes:
    return (json.dumps(body, indent=2) + "\n").encode()


DESCRIPTIONS = {
    GRAIN: "Grain, the rock of layer 3",
    **{form: f"the Company Rock and breach crust of layer {form.removeprefix('form_')}" for form in FORMS},
}


def outputs() -> tuple[dict[Path, bytes], dict[Path, bytes]]:
    """(files compared by bytes, structure files compared by their NBT) of every pack and scene."""
    files: dict[Path, bytes] = {}
    structures: dict[Path, bytes] = {}
    built = {layer: scenes.build(layer) for layer in scenes.LAYERS}
    for pack in PACKS:
        files[recipes_path(pack)] = _json({"recipes": textures(pack)})
        root = pack_dir(pack)
        files[root / "pack.mcmeta"] = _json({"pack": {
            "description": f"Deep Charter test pack: layer concept, {DESCRIPTIONS[pack]} (issue 447)",
            "min_format": PACK_FORMAT, "max_format": PACK_FORMAT}})
        models = pack_models(pack)
        for name, body in models.items():
            files[root / f"assets/deepcharter/models/block/{name}.json"] = _json(body)
        for path, body in blockstates(pack, models).items():
            files[root / "assets" / path] = _json(body)
    files |= shipped_files() | lava()
    for layer in scenes.LAYERS:
        for light in TINTS:
            files[BIOMES / f"lc_layer_{layer}_{light}.json"] = _json(biome_body(layer, light))
    for layer, scene in built.items():
        structures[STRUCTURES / f"layer_{layer}.nbt"] = structure_bytes(scene)
    files[SCENES] = _json(scene_body(built))
    return files, structures


def problems(files: dict[Path, bytes], structures: dict[Path, bytes]) -> list[str]:
    out = []
    for path, body in files.items():
        if pngio.stale(path, body):
            out.append(f"{path.relative_to(ROOT)}: differs from what make.py makes")
    for path, body in structures.items():
        if not path.is_file() or nbt.decode(path.read_bytes()) != nbt.decode(body):
            out.append(f"{path.relative_to(ROOT)}: differs from what make.py makes")
    for pack in PACKS:
        assets = pack_dir(pack) / "assets"
        made = {p for p in files if assets in p.parents}
        for path in sorted(list(assets.glob("*/models/block/*.json")) + list(assets.glob("*/blockstates/*.json"))):
            if path not in made:
                out.append(f"{path.relative_to(ROOT)}: no source makes it")
    for block in (*(name for pair in BLOCKS.values() for name in pair), *STRATA, COLUMNS, CORE):
        for path in sorted([*MOD_ASSETS.glob(f"deepcharter/*/{block}*.json"), *MOD_ASSETS.glob(f"deepcharter/models/block/{block}_*.json")]):
            if path not in files:
                out.append(f"{path.relative_to(ROOT)}: no source makes it")
    for path in BIOMES.glob("lc_layer_*.json"):
        if path not in files:
            out.append(f"{path.relative_to(ROOT)}: no source makes it")
    for path in STRUCTURES.glob("*.nbt"):
        if path not in structures:
            out.append(f"{path.relative_to(ROOT)}: no source makes it")
    return out


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--check", action="store_true", help="write nothing; exit 1 and list the files that differ")
    args = parser.parse_args()
    files, structures = outputs()
    if args.check:
        found = problems(files, structures)
        for line in found:
            print(line)
        return 1 if found else 0
    for path, body in files.items():
        if pngio.stale(path, body):
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(body)
    for path, body in structures.items():
        if not path.is_file() or nbt.decode(path.read_bytes()) != nbt.decode(body):
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(body)
    for line in problems(files, structures):
        if "no source makes it" in line:
            (ROOT / line.split(":")[0]).unlink()
            print("removed", line.split(":")[0])
    return 0


if __name__ == "__main__":
    sys.exit(main())
