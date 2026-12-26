"""Tests the layers' rock and lava (#241) and the layer concept round (docs/design/layer-concepts-2.md, #447): the files that tools/layer_concepts/make.py writes.

The guards, in the order of the user's rules for the round: the written files are current; every rock texture tiles the way vanilla's do (the
seam check, with a red fixture for each way a texture fails it); a scene is a sealed box, so no still can show the void; every scene has what it is
shot at; no model culls a face (a stepped block shows through to the world if it does); the lava is animated and wraps, so no two blocks of it meet at a
seam; and the concept packs are test packs that nothing turns on by default.
"""
import functools
import json
import re
import sys
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOLS / "layer_concepts"))
sys.path.insert(0, str(TOOLS / "colony"))
sys.path.insert(0, str(TOOLS))

import make  # noqa: E402
import pngio  # noqa: E402
import scenes  # noqa: E402
import seams  # noqa: E402
import shapes  # noqa: E402
import grid  # noqa: E402
import art  # noqa: E402

ROOT = make.ROOT
LAYERS = scenes.LAYERS
SIZE = 16


@functools.cache
def outputs():
    return make.outputs()


def pixels(grid) -> bytes:
    return make.image(grid).pixels


def texture_path(pack: str, name: str) -> Path:
    return make.pack_dir(pack) / f"assets/deepcharter/textures/block/{name}.png"


SHIPPED_TEXTURES = make.MOD_ASSETS / "deepcharter/textures/block"


def shipped_path(name: str) -> Path:
    return SHIPPED_TEXTURES / f"{name}.png"


def rock_path(layer: int, name: str) -> Path:
    """Where the texture of a layer's rock or rubble is written: the mod for layers 1 and 2, the Grain pack for layer 3."""
    return shipped_path(name) if layer in make.SHIPPED_LAYERS else texture_path(make.GRAIN, name)


def tiling_textures(pack: str) -> dict[str, Path]:
    """The textures of a pack that tile as the rock does: the rock, rubble and crust of the natural rock, by name. Not a core (a body inside a
    block, never seen), a glow layer, or the Company's own things, which are stencilled and banded on purpose."""
    found = {p.stem: p for p in texture_path(pack, "x").parent.glob("lc_*.png")}
    return {name: path for name, path in sorted(found.items()) if re.fullmatch(r"lc_(rock|rubble)_\d_(\d|end|end_\d)|lc_crust_(side|top)", name)}


def measure(path: Path) -> seams.Seams:
    image = pngio.decode(path.read_bytes(), path.name)
    return seams.measure(image.pixels, image.width)


class SeamCheckTest(unittest.TestCase):
    """A texture tiles when it runs on across its wrap seams and has no edge of its own (seams.py)."""

    @staticmethod
    def outlined_square(border: int) -> bytes:
        """A texture with a dark border `border` pixels wide and a flat middle: every block it covers is an outlined square."""
        rows = [["shale1.3"] * SIZE for _ in range(SIZE)]
        for y in range(SIZE):
            for x in range(SIZE):
                if min(x, y, SIZE - 1 - x, SIZE - 1 - y) < border:
                    rows[y][x] = "shale1.0"
                else:
                    rows[y][x] = "shale1.3" if (x * 7 + y * 3) % 5 else "shale1.4"
        return pixels(rows)

    @staticmethod
    def not_wrapping() -> bytes:
        """Beds that step down the face and do not come back up: the top of a block is not the bottom of the one above."""
        return pixels([[f"shale1.{min(5, y // 3)}"] * SIZE for y in range(SIZE)])

    def test_an_outlined_square_fails_the_rim_check_with_a_border_of_one_pixel_or_two(self):
        for border in (1, 2):
            found = seams.measure(self.outlined_square(border), SIZE)
            with self.subTest(border=border):
                self.assertGreater(found.rim_ratio, 1 + seams.MARGIN, found)
                self.assertFalse(found.seamless())

    def test_a_texture_that_does_not_wrap_fails_the_wrap_check(self):
        found = seams.measure(self.not_wrapping(), SIZE)
        self.assertGreater(found.wrap_ratio, 1 + seams.MARGIN, found)
        self.assertFalse(found.seamless())

    def test_every_rock_texture_tiles_at_a_contrast_near_vanillas(self):
        shipped = {p.stem: p for p in [*SHIPPED_TEXTURES.glob("*_shale*.png"), *SHIPPED_TEXTURES.glob("hardpan*.png")]}
        strata = len(make.STRATA) * (make.ROCK_VARIANTS[1] + make.END_VARIANTS)
        self.assertEqual(2 * (make.ROCK_VARIANTS[1] + make.END_VARIANTS + make.RUBBLE_VARIANTS + 1) + strata, len(shipped))
        groups = {"mod": shipped} | {pack: tiling_textures(pack) for pack in make.PACKS}
        for pack, textures in groups.items():
            self.assertTrue(textures, f"{pack} has no rock texture to check")
            for name, path in textures.items():
                found = measure(path)
                ceiling = seams.MAX_INSIDE if re.fullmatch(r"(lc_rock_\d|(packed|green|black)_shale|hardpan)_(\d|end_\d)", name) else seams.MAX_RUBBLE_INSIDE
                with self.subTest(pack=pack, texture=name):
                    self.assertLessEqual(found.wrap_ratio, 1 + seams.MARGIN, "does not run on across its wrap seams")
                    self.assertLessEqual(found.rim_ratio, 1 + seams.MARGIN, "has an edge of its own")
                    self.assertGreaterEqual(found.inside, seams.MIN_INSIDE, "flatter than vanilla stone")
                    self.assertLessEqual(found.inside, ceiling, "busier than vanilla's rock")

    def test_the_written_textures_are_the_pixels_the_sources_draw(self):
        """A PNG is compared by its pixels, not its bytes: another zlib on another machine writes other bytes of the same image."""
        for layer in LAYERS:
            for name, grid in make.rock_grids(layer).items():
                with self.subTest(layer=layer, texture=name):
                    decoded = pngio.decode(rock_path(layer, name).read_bytes(), name)
                    self.assertEqual(make.image(grid), decoded)

    def test_the_shared_noise_of_every_layer_tiles(self):
        """The edges of a layer's variants are drawn from one noise, so it must tile itself: the seeds the user's pick was made with."""
        for (layer, top), base in make.SHARED_NOISE.items():
            plain = make.image(art.grained(make.SHADES[layer], base, make.MID[layer]))
            with self.subTest(layer=layer, top=top):
                self.assertTrue(seams.measure(plain.pixels, SIZE).seamless())
        for block, (ramp, side, end, _) in make.STRATA.items():
            for base in (side, end):
                plain = make.image(art.grained(art.ramp(ramp, 6), base, make.MID[1]))
                with self.subTest(stratum=block, base=base):
                    self.assertTrue(seams.measure(plain.pixels, SIZE).seamless())


class StyleTest(unittest.TestCase):
    def test_the_variants_of_a_layer_agree_more_on_their_outermost_ring_than_inside(self):
        """The edge pixels of the variants of a layer's rock are drawn mostly from one shared noise (art.soft), so a block next to a block of another variant
        meets it nearly where a texture meets its own wrap, and not where two textures that have nothing to do with each other meet: that is a line at
        every block. Not all from it, because the shared edge would be one pattern that comes back at every block."""
        ring = [(x, y) for x in range(SIZE) for y in range(SIZE) if min(x, y, SIZE - 1 - x, SIZE - 1 - y) == 0]
        inside = [(x, y) for x in range(SIZE) for y in range(SIZE) if min(x, y, SIZE - 1 - x, SIZE - 1 - y) >= 4]

        def share(images, places):
            pairs = [(a, b) for i, a in enumerate(images) for b in images[i + 1:]]
            same = sum(a.pixels[4 * (y * SIZE + x):4 * (y * SIZE + x) + 4] == b.pixels[4 * (y * SIZE + x):4 * (y * SIZE + x) + 4]
                       for a, b in pairs for x, y in places)
            return same / (len(pairs) * len(places))

        shares = []
        for layer in LAYERS:
            rock = make.stems(layer)[0]
            images = [pngio.decode(rock_path(layer, f"{rock}_{i}").read_bytes(), rock) for i in range(make.ROCK_VARIANTS[layer])]
            self.assertGreater(len(images), 3)
            shares.append((share(images, ring), share(images, inside)))
            with self.subTest(layer=layer):
                self.assertLess(shares[-1][0], 0.9, "the edges are one pattern")
        self.assertGreater(sum(r for r, _ in shares) / len(shares), sum(i for _, i in shares) / len(shares) + 0.05)

    def test_layer_1_and_2_rock_is_a_plain_cube_and_layer_3_is_the_column(self):
        self.assertEqual({1: "a", 2: "b", 3: "c"}, scenes.FORMATIONS)
        files, _ = outputs()
        models = {p.stem: json.loads(b) for p, b in files.items() if p.parent.name == "block" and p.parent.parent.name == "models"}
        for layer in make.SHIPPED_LAYERS:
            for block in make.BLOCKS[layer]:
                with self.subTest(layer=layer, block=block):
                    self.assertTrue(all("elements" not in models[name] for name in models if re.fullmatch(rf"{block}_\d", name)))
        self.assertTrue(all("elements" in models[name] for name in models if name.startswith("lc_rock_3_")), "layer 3 is the hexagonal column")

    def test_a_cube_is_never_turned_or_mirrored_because_its_textures_share_their_edges_only_so(self):
        files, _ = outputs()
        for layer in make.SHIPPED_LAYERS:
            entries = json.loads(files[make.MOD_ASSETS / f"deepcharter/blockstates/{make.BLOCKS[layer][0]}.json"])["variants"][""]
            with self.subTest(layer=layer):
                self.assertFalse([e for e in entries if "x" in e or "y" in e])
                self.assertEqual(make.ROCK_VARIANTS[layer], len(entries))

    def test_a_rock_block_has_many_ways_to_look(self):
        files, _ = outputs()
        for layer in make.SHIPPED_LAYERS:
            entries = json.loads(files[make.MOD_ASSETS / f"deepcharter/blockstates/{make.BLOCKS[layer][0]}.json"])["variants"][""]
            with self.subTest(layer=layer):
                self.assertGreaterEqual(len(entries), 6, "the rock repeats at the size of a block")


class ModelGuardTest(unittest.TestCase):
    """The models of natural rock have no element outside the block and no face inside it (shapes.faults): a recess between two blocks is a dark line
    round each, and a lip at every block's edge is a row of them. The Company Rock is a placed object with a form of its own (studs, chamfers, a
    collared column), layer 3's columns have open joints between them as their formation, and layer 3's crust has a layer of glow 0.02 pixel
    over its cracks; all are exempt by name."""

    EXEMPT = re.compile(r"lc_company_rock_\d|lc_(rock|rubble)_3_\d|columnar_basalt_\d")
    GLOW_CRUST = ("layer_concept_form_3", "lc_breach_crust_0")

    @staticmethod
    def element(lo, hi, faces=("north", "south", "west", "east", "up", "down")):
        return {"elements": [{"from": lo, "to": hi, "faces": {face: {} for face in faces}}]}

    def test_a_model_with_an_element_outside_the_block_fails(self):
        self.assertTrue(shapes.faults(self.element([0, 0, 0], [16, 16, 17])))

    def test_a_model_with_a_face_recessed_into_the_block_fails(self):
        self.assertTrue(shapes.faults(self.element([0, 0, 1], [16, 16, 16], ("north",))))
        self.assertTrue(shapes.faults(self.element([1, 0, 0], [15, 16, 16])))

    def test_a_model_that_is_not_a_cube_fails_and_a_full_cube_passes(self):
        self.assertTrue(shapes.faults({"parent": "minecraft:block/slab"}))
        self.assertEqual([], shapes.faults(self.element([0, 0, 0], [16, 16, 16])))

    def test_every_natural_rock_model_passes(self):
        files, _ = outputs()
        checked = 0
        for path, body in files.items():
            if "/models/block/" in path.as_posix() and not self.EXEMPT.fullmatch(path.stem) and not (
                    self.GLOW_CRUST[0] in path.as_posix() and path.stem == self.GLOW_CRUST[1]):
                checked += 1
                with self.subTest(model=f"{path.parent.parent.parent.parent.name}/{path.name}"):
                    self.assertEqual([], shapes.faults(json.loads(body)))
        self.assertGreaterEqual(checked, 24, "the 24 models of the mod's rock and rubble")


class ColumnTest(unittest.TestCase):
    """#2510: a column runs unbroken from end to end of its block, or the backdrop shows through where it breaks; its overlapping end caps
    are a hair apart in height, or they fight."""

    def columns(self):
        files, _ = outputs()
        found = {p.stem: json.loads(b) for p, b in files.items() if re.fullmatch(rf"{make.COLUMNS}_\d", p.stem) and p.parent.name == "block"}
        self.assertEqual(make.ROCK_VARIANTS[3], len(found))
        return found

    def test_the_flanks_of_a_column_run_the_full_height_of_the_block(self):
        for name, model in self.columns().items():
            flanks = [e for e in model["elements"] if {"north", "south"} & set(e["faces"])]
            with self.subTest(model=name):
                self.assertEqual(set(shapes.HEX_ROTATIONS), {e.get("rotation", {}).get("y", 0.0) for e in flanks})
                self.assertEqual(3, len(flanks), "a column is one drum")
                self.assertEqual({(0, 16)}, {(e["from"][1], e["to"][1]) for e in flanks})

    def test_the_three_caps_at_each_end_of_a_column_are_at_three_heights(self):
        for name, model in self.columns().items():
            for face, corner, end in (("up", "to", 16), ("down", "from", 0)):
                heights = [e[corner][1] for e in model["elements"] if face in e["faces"]]
                with self.subTest(model=name, cap=face):
                    self.assertEqual(3, len(heights))
                    self.assertTrue(all(abs(y - end) < 0.1 for y in heights), "a cap inside the block, where nothing sees it")
                    self.assertEqual(3, len(set(heights)), "two caps lie in one plane")

    def test_the_cross_joints_are_cracks_at_rows_of_their_own(self):
        rows = list(make.CRACK_ROWS.values())
        self.assertEqual(len(rows), len(set(rows)), "two cracks at one height make a stripe along a wall")
        grids = make.column_grids()
        plain = make.rock_grids(3)
        for variant, row in make.CRACK_ROWS.items():
            grid, before = grids[f"{make.COLUMNS}_{variant}"], plain[f"{make.LAYER_3_STEMS[0]}_{variant}"]
            changed = {y for y in range(SIZE) if grid[y] != before[y]}
            with self.subTest(variant=variant):
                self.assertTrue(changed, "no crack")
                self.assertLessEqual(changed, {row - 1, row, row + 1})


class GridTest(unittest.TestCase):
    """The rendered check (grid.py): noise passes, and a line that comes back every block does not, wherever it comes from."""

    @staticmethod
    def wall(lines: bool) -> list[list[float]]:
        pitch = grid.WALL["pixels"]
        return [[40.0 + 30.0 * art.hashf(7, x, y) - (45.0 if lines and (x % pitch) < 2.0 else 0.0) for x in range(854)] for y in range(480)]

    def test_noise_scores_low_and_a_seam_at_every_block_scores_high(self):
        quiet = grid.wall_score(self.wall(False))
        seamed = grid.wall_score(self.wall(True))
        self.assertLess(quiet, 0.3)
        self.assertGreater(seamed, 1.0 + quiet)

    def test_the_scale_is_the_projection_of_a_block_at_the_distance_of_each_view(self):
        """The wide wall is 9.9 blocks from its camera and the reference 9.6, and a block covers pixels * distance / distance of them."""
        scene = scenes.build(1)
        views = {v.name: v for v in scene.views}
        distances = {name: abs(views[name].eye[2] - views[name].target[2]) for name in ("wide-wall", "vanilla-reference")}
        focal = grid.REFERENCE["pixels"] * distances["vanilla-reference"]
        self.assertAlmostEqual(grid.WALL["pixels"], focal / distances["wide-wall"], delta=0.3)


class RockTintTest(unittest.TestCase):
    """#1551: the layers' rock is drawn in one grey and the client multiplies it by RockTint's colour for the depth, so the numbers of the
    tooling, the Java and the data must be one set."""

    JAVA = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/layer/RockTint.java"
    LAYER_BLOCKS = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/layer/LayerBlocks.java"
    STRATA_RULE = ROOT / "src/main/resources/data/deepcharter/worldgen/material_rule/claim_strata.json"
    OLD_RAMP = {"hardpan": "hardpan_rock", "packed_shale": "shale1", "black_shale": "shale_black", "green_shale": "shale2",
                "basalt_core": "basalt3"}
    # Green shale and the basalt core take their home colour from the zone they head, the Upper Levels and the Garden.
    JAVA_NAME = {"hardpan": "HARDPAN", "packed_shale": "PACKED_SHALE", "black_shale": "BLACK_SHALE", "green_shale": "UPPER_LEVELS",
                 "basalt_core": "GARDEN"}
    # The shade a rock's texture sits on: a layer's MID, and the core's middle tone (art.core draws shades 1 to 3).
    MID_SHADE = {"hardpan": make.MID[1], "packed_shale": make.MID[1], "black_shale": make.MID[1], "green_shale": make.MID[2], "basalt_core": 2}

    def test_the_tints_of_the_tooling_are_the_javas(self):
        text = self.JAVA.read_text()
        for block, tint in make.HOME_TINT.items():
            found = re.search(rf"static final int {self.JAVA_NAME[block]} = 0x([0-9A-F]{{6}});", text)
            self.assertIsNotNone(found, block)
            self.assertEqual(tint, int(found.group(1), 16), block)

    def test_a_rocks_grey_times_its_home_tint_is_the_middle_shade_it_had(self):
        colours = make.palette()

        def rgb(name):
            return [int(colours[name].lstrip("#")[i:i + 2], 16) for i in (0, 2, 4)]

        for block, tint in make.HOME_TINT.items():
            grey = rgb(f"{make.CLAIM_GREY}.{self.MID_SHADE[block]}")
            old = rgb(f"{self.OLD_RAMP[block]}.{self.MID_SHADE[block]}")
            tinted = [round(grey[c] * ((tint >> (16 - 8 * c)) & 0xFF) / 255) for c in range(3)]
            with self.subTest(block=block):
                for got, want in zip(tinted, old):
                    self.assertLessEqual(abs(got - want), 2, f"{tinted} against {old}")

    def test_no_tint_brightens_a_channel_and_every_strata_texture_is_grey(self):
        for block, tint in make.HOME_TINT.items():
            self.assertLessEqual(max(tint >> 16, (tint >> 8) & 0xFF, tint & 0xFF), 255, block)
        for name in [f"{b}_{i}" for b in make.HOME_TINT for i in range(make.ROCK_VARIANTS[1])]:
            image = pngio.decode((SHIPPED_TEXTURES / f"{name}.png").read_bytes(), name)
            for at in range(0, len(image.pixels), 4):
                r, g, b = image.pixels[at:at + 3]
                self.assertTrue(r == g == b, f"{name} has a coloured pixel {(r, g, b)}")
        # A column is not tinted, so the core inside it keeps basalt's own ramp.
        image = pngio.decode((SHIPPED_TEXTURES / f"{make.COLUMN_CORE}.png").read_bytes(), make.COLUMN_CORE)
        self.assertTrue(any(len(set(image.pixels[at:at + 3])) > 1 for at in range(0, len(image.pixels), 4)), "the columns' core is grey")

    def test_the_gradient_length_of_the_data_is_the_javas(self):
        found = re.search(r"CLAIM_GRADIENT_LENGTH = (\d+);", self.LAYER_BLOCKS.read_text())
        self.assertIsNotNone(found)
        contacts = json.loads(self.STRATA_RULE.read_text())["contacts"]
        self.assertEqual(["long_gradient", "long_gradient", "short_gradient"], [c["style"] for c in contacts])
        self.assertEqual([int(found.group(1))] * 2, [c["length"] for c in contacts[:2]])


class LayerConceptsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.files, cls.structures = outputs()
        cls.built = {layer: scenes.build(layer) for layer in LAYERS}

    def test_every_file_is_what_make_py_makes(self):
        self.assertEqual([], make.problems(self.files, self.structures))

    def test_the_layers_differ_in_the_rock_they_place_and_in_their_dressing(self):
        for i, first in enumerate(LAYERS):
            for second in LAYERS[i + 1:]:
                a, b = self.built[first].piece.blocks, self.built[second].piece.blocks
                differing = sum(1 for k in a.keys() | b.keys() if a.get(k) != b.get(k))
                with self.subTest(layers=(first, second)):
                    self.assertGreater(differing / len(a.keys() | b.keys()), 0.04, "the scenes are nearly the same blocks")

    def test_a_scene_is_a_sealed_box_of_rock_so_no_still_can_show_the_void(self):
        for layer, scene in self.built.items():
            blocks = scene.piece.blocks
            box = [(x, y, z) for x in range(scenes.X) for y in range(scenes.Y) for z in range(scenes.Z)]
            shell = [p for p in box if p[0] in (0, scenes.X - 1) or p[1] in (0, scenes.Y - 1) or p[2] in (0, scenes.Z - 1)]
            with self.subTest(layer=layer):
                self.assertEqual([], [p for p in shell if p not in blocks], "a hole in the shell of the box")
                for p in shell:
                    self.assertNotIn(blocks[p][0], {"minecraft:light", "minecraft:lava"})

    def test_every_scene_has_a_lamp_a_company_rock_a_crust_and_lava_in_air_and_cameras_in_air(self):
        for layer, scene in self.built.items():
            names = [state[0] for state in scene.piece.blocks.values()]
            with self.subTest(layer=layer):
                self.assertIn("minecraft:light", names)
                self.assertGreaterEqual(names.count("deepcharter:company_rock"), 3)
                self.assertGreaterEqual(names.count("deepcharter:breach_crust"), 100)
                self.assertNotIn("minecraft:lava", names, "lava is placed by the scenario when the camera arrives, so it flows while it is watched")
                self.assertGreaterEqual(len(scene.lava), 3)
                for x, y, z in scene.lava:
                    self.assertNotIn((x, y, z), scene.piece.blocks, "a lava source inside a block")
                self.assertEqual(["silhouette", "lamp-lit", "fog-edge", "company-rock", "lava-flow", "breach-crust", "close-up", "wide-wall",
                                  "vanilla-reference", "cave"] + (["beam-corner"] if layer == 1 else []), [v.name for v in scene.views])
                for view in scene.views:
                    x, y, z = (int(v // 1) for v in view.eye)
                    self.assertNotIn((x, y, z), scene.piece.blocks, f"the camera of {view.name} is in a block")

    def test_layer_3_is_shown_in_layer_2s_dimension_and_adds_no_layer(self):
        body = json.loads(self.files[make.SCENES])
        self.assertEqual({1: 1, 2: 2, 3: 2}, {layer: body["scenes"][f"layer_{layer}"]["dimension"] for layer in LAYERS})
        main = ROOT / "src/main"
        self.assertEqual([], [p for p in main.rglob("layer_3*")], "layer 3 waits for the art overhaul: no dimension, no worldgen")

    def test_the_hall_holds_vanilla_stone_and_deepslate_beside_the_layers_rock_and_the_wall_is_flat(self):
        for layer, scene in self.built.items():
            blocks = scene.piece.blocks
            wall = scenes.HALL_NORTH_WALL
            with self.subTest(layer=layer):
                for (x0, x1), vanilla in zip(scenes.HALL_PANELS[1:], scenes.REFERENCE):
                    names = {blocks[x, y, wall][0] for x in range(x0, x1 + 1) for y in range(scenes.BASE, scenes.BASE + scenes.HALL_HEIGHT)}
                    self.assertEqual({vanilla}, names)
                south = scenes.CZ + 6
                x0, x1 = scenes.HALL_PANELS[0][0], scenes.HALL_PANELS[-1][1]
                names = {blocks[x, y, south][0] for x in range(x0, x1 + 1) for y in range(scenes.BASE, scenes.BASE + scenes.HALL_HEIGHT)}
                self.assertEqual({scenes.ROCKS[layer][0]}, names, "the wide wall is one block")
                for y in range(scenes.BASE, scenes.BASE + scenes.HALL_HEIGHT):
                    for x in range(x0, x1 + 1):
                        self.assertNotIn((x, y, south - 1), blocks, "the wide wall is not flat: a block stands out of it")

    def test_the_layers_have_blocks_of_their_own_and_the_packs_redraw_only_what_they_must(self):
        """The mod's rock is its own blocks (no vanilla file is redrawn), layer 3's included (#972); the scenes' stand-ins for layer 3 are vanilla
        andesite and diorite, and stone and deepslate, which the hall of each scene shows untouched, are never redrawn."""
        shipped = {p.relative_to(make.MOD_ASSETS).as_posix() for p in self.files if p.is_relative_to(make.MOD_ASSETS) and "/blockstates/" in p.as_posix()}
        blocks = {block for pair in make.BLOCKS.values() for block in pair} | {make.COLUMNS, make.CORE} | set(make.STRATA)
        self.assertEqual({f"deepcharter/blockstates/{block}.json" for block in blocks}, shipped)
        redrawn_by_grain = {f"minecraft/blockstates/{n}.json" for n in make.LAYER_3}
        pack = make.pack_dir(make.GRAIN) / "assets"
        redrawn = {p.relative_to(pack).as_posix() for p in self.files if p.is_relative_to(pack) and "/blockstates/" in p.as_posix()}
        self.assertEqual(redrawn_by_grain, redrawn)
        self.assertTrue({"minecraft/blockstates/stone.json", "minecraft/blockstates/deepslate.json"}.isdisjoint(redrawn_by_grain))
        for form in make.FORMS:
            pack = make.pack_dir(form) / "assets"
            redrawn = {p.relative_to(pack).as_posix() for p in self.files if p.is_relative_to(pack) and "/blockstates/" in p.as_posix()}
            self.assertEqual({"deepcharter/blockstates/company_rock.json", "deepcharter/blockstates/breach_crust.json"}, redrawn)

    def test_no_model_culls_a_face_so_a_stepped_block_never_shows_through(self):
        """A face is culled by its neighbour's occlusion shape and not by its model: with cullface, the gap between two stepped blocks is open
        to the world behind them."""
        for path, body in self.files.items():
            # The tinted cube's parent keeps vanilla cube_column's culling: a rock block's faces on its neighbours are never drawn.
            if "/models/block/" in path.as_posix() and path.name != "tinted_cube_column.json":
                with self.subTest(model=path.name):
                    self.assertNotIn("cullface", body.decode())

    def test_the_concept_packs_are_test_packs_that_nothing_turns_on_by_default(self):
        main = (ROOT / "src/main/resources").rglob("*")
        self.assertEqual([], [p for p in main if "layer_concept" in p.as_posix()], "a concept pack ships in the mod")
        java = (ROOT / "src/gametest/java/io/github/pkeppeler/deepcharter/test/support/TestPacks.java").read_text()
        for pack in make.PACKS:
            self.assertRegex(java, rf'LAYER_CONCEPT_{pack.upper()} = "layer_concept_{pack}"')
        self.assertIn("PackActivationType.NORMAL", java)
        self.assertNotIn("DEFAULT_ENABLED", java)

    def test_every_layer_is_shot_under_the_atmosphere_of_section_6(self):
        """The decided look of section 6 of the art direction (fog, ambient colour, lamp tint) is one biome per layer and kind of light, shared by
        the three; the packs carry none of it, and neither does src/main."""
        for layer in LAYERS:
            bodies = {light: json.loads(self.files[make.BIOMES / f"lc_layer_{layer}_{light}.json"]) for light in make.TINTS}
            for light, body in bodies.items():
                attributes = body["attributes"]
                with self.subTest(layer=layer, light=light):
                    for key in ("fog_color", "ambient_light_color", "block_light_tint", "fog_start_distance", "fog_end_distance"):
                        self.assertIn(f"minecraft:visual/{key}", attributes)
                    self.assertEqual(make.TINTS[light], attributes["minecraft:visual/block_light_tint"])
                    self.assertEqual(make.ATMOSPHERE[layer]["fog_color"], attributes["minecraft:visual/fog_color"])
            company, deep = (b["attributes"] for b in bodies.values())
            changed = {k for k in company if company[k] != deep[k]}
            self.assertEqual({"minecraft:visual/block_light_tint"}, changed, "the two kinds of light differ only in the lamp tint")
        self.assertEqual(len(LAYERS), len({a["fog_color"] for a in make.ATMOSPHERE.values()}))
        for pack in make.PACKS:
            assets = [p for p in self.files if make.pack_dir(pack) in p.parents and "biome" in p.relative_to(ROOT).as_posix()]
            self.assertEqual([], assets, "a pack must not carry its own atmosphere")
        self.assertEqual([], [p for p in (ROOT / "src/main/resources").rglob("lc_layer_*")], "the atmosphere ships in the mod")

    def test_the_lava_is_animated_in_lava_colours_and_wraps_so_no_two_blocks_meet_at_a_seam(self):
        """The renderer shows a flowing face as a window of half the 32 x 32 sprite, so two neighbours meet at the window's edge: only a pattern that repeats
        every 16 pixels has no seam there. The frames loop, and a skin of cooled lava is dark red, never grey."""
        ramp = {make.palette()[f"lavaglow.{i}"] for i in range(6)}
        for name, size, frames in (("lava_still", 16, art.LAVA_STILL_FRAMES), ("lava_flow", 32, art.LAVA_FLOW_FRAMES)):
            image = pngio.decode(self.files[make.LAVA_DIR / f"{name}.png"], name)
            with self.subTest(texture=name):
                self.assertEqual((size, size * frames), (image.width, image.height))
                self.assertEqual({"animation": {"frametime": make.LAVA_FRAMETIME[name]}}, json.loads(self.files[make.LAVA_DIR / f"{name}.png.mcmeta"]))
                rows = [[tuple(image.pixels[4 * (y * size + x):4 * (y * size + x) + 3]) for x in range(size)] for y in range(image.height)]
                colours = {"#%02x%02x%02x" % c for row in rows for c in row}
                self.assertLessEqual(colours, ramp, "a pixel is not in the lava ramp")
                made = [rows[f * size:(f + 1) * size] for f in range(frames)]
                for frame in made:
                    for y in range(size):
                        for x in range(size):
                            self.assertEqual(frame[y][x], frame[y % 16][x % 16], "the frame does not repeat on the 16-pixel block")
                self.assertEqual(frames, len({str(f) for f in made}), "two frames are the same")
                steps = [sum(a != b for ra, rb in zip(made[i], made[(i + 1) % frames]) for a, b in zip(ra, rb)) for i in range(frames)]
                self.assertLess(max(steps), 0.5 * size * size, "a frame jumps to the next, loop included")

    def test_the_close_up_is_two_blocks_from_the_rock_and_the_hall_views_look_at_flat_walls_from_mid_range(self):
        for layer, scene in self.built.items():
            views = {v.name: v for v in scene.views}
            with self.subTest(layer=layer):
                close = views["close-up"]
                self.assertAlmostEqual(2.0, abs(close.eye[2] - close.target[2]), places=3)
                self.assertGreater(close.lamp, 0, "the pod lamp is at the camera")
                self.assertEqual("deep", views["breach-crust"].light)
                for name in ("wide-wall", "vanilla-reference"):
                    distance = abs(views[name].eye[2] - views[name].target[2])
                    self.assertTrue(8.0 <= distance <= 11.0, f"{name} is {distance} blocks from its wall, not mid range")
                    self.assertEqual(0, views[name].lamp, "the hall's own lights light the wall alike across its panels")

    def test_the_page_names_every_option_and_its_references(self):
        page = (ROOT / "docs/design/layer-concepts-2.md").read_text()
        for name in ("Grain", "Bedded", "Mottled"):
            self.assertRegex(page, rf"(?m)^#+ .*{name}")
        self.assertGreaterEqual(len(re.findall(r"https://", page)), 6, "the options need real references")


if __name__ == "__main__":
    unittest.main()
