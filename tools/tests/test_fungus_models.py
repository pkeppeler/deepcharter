"""Tests the giant fungi's block models and blockstates (#1202), the files tools/fungus/make.py writes: they are current, every element stays
in the span 26.3 reads (-16 to 32 pixels), every state of every block names a model that exists, and the rod pieces are RodPiece's."""
import importlib.util
import json
import math
import re
import sys
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOLS))
import libm_nudge  # noqa: E402
import pngio  # noqa: E402
# Loaded under its own name: tools/layer_concepts has a make.py too, and the test run shares one module table.
_SPEC = importlib.util.spec_from_file_location("fungus_make", TOOLS / "fungus/make.py")
make = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(make)

ROD_PIECE = make.ROOT / "src/main/java/io/github/pkeppeler/deepcharter/surface/RodPiece.java"
BLOCKS = make.ROOT / "src/main/java/io/github/pkeppeler/deepcharter/surface/GiantFungusBlocks.java"


def lumas(texture: str) -> list[float]:
    """The brightness of each pixel of a block texture, row by row, 0 to 1."""
    pixels = pngio.decode((make.ASSETS / f"textures/block/{texture}.png").read_bytes(), texture).pixels
    return [(0.2126 * pixels[i] + 0.7152 * pixels[i + 1] + 0.0722 * pixels[i + 2]) / 255 for i in range(0, len(pixels), 4)]


def mean_luma(texture: str) -> float:
    """The mean brightness of a block texture, 0 to 1."""
    luma = lumas(texture)
    return sum(luma) / len(luma)


def turned(element: dict, point: tuple[float, float, float]) -> tuple[float, float, float]:
    """Where an element's rotation puts a point: about x, then y, then z, as the game applies the three."""
    rotation = element.get("rotation")
    if not rotation:
        return point
    angles = {rotation["axis"]: rotation["angle"]} if "axis" in rotation else {axis: rotation[axis] for axis in "xyz"}
    x, y, z = (p - o for p, o in zip(point, rotation["origin"]))
    a, b, c = (math.radians(angles.get(axis, 0)) for axis in "xyz")
    y, z = y * math.cos(a) - z * math.sin(a), y * math.sin(a) + z * math.cos(a)
    x, z = x * math.cos(b) + z * math.sin(b), -x * math.sin(b) + z * math.cos(b)
    x, y = x * math.cos(c) - y * math.sin(c), x * math.sin(c) + y * math.cos(c)
    return tuple(p + o for p, o in zip((x, y, z), rotation["origin"]))


def corners(element: dict, height: str) -> list[tuple[float, float, float]]:
    """The four corners of an element's top (`to`) or bottom (`from`) face, where its rotation puts them."""
    (x0, _, z0), (x1, _, z1) = element["from"], element["to"]
    return [turned(element, (x, element[height][1], z)) for x in (x0, x1) for z in (z0, z1)]


def looks(variant) -> list[dict]:
    """The models a blockstate's variant draws: one, or a list to pick from."""
    return variant if isinstance(variant, list) else [variant]


def column_lumas(texture: str) -> list[float]:
    """The mean brightness of each column of a 16 x 16 block texture, 0 to 1."""
    luma = lumas(texture)
    return [sum(luma[x::16]) / 16 for x in range(16)]


class FungusModelsTest(unittest.TestCase):
    def test_a_platform_that_rounds_the_last_digit_either_way_makes_the_committed_files(self):
        self.assertEqual([], libm_nudge.failed_checks("fungus/make.py"))

    @classmethod
    def setUpClass(cls):
        cls.files = make.outputs()

    def test_every_file_is_what_make_py_makes(self):
        self.assertEqual([], make.problems(self.files))

    def test_every_element_stays_in_the_span_a_model_may_draw(self):
        for name, body in make.all_models().items():
            for element in body.get("elements", []):
                for value in element["from"] + element["to"]:
                    with self.subTest(model=name):
                        self.assertTrue(-16 <= value <= 32, f"{element['from']} to {element['to']}")

    def test_every_state_names_a_model_that_exists(self):
        models = set(make.all_models())
        for block, body in make.blockstates().items():
            for key, variant in body["variants"].items():
                for look in looks(variant):
                    with self.subTest(block=block, state=key):
                        self.assertIn(look["model"].removeprefix("deepcharter:block/giant/"), models)

    def test_the_glow_is_drawn_on_the_rims_gills_tips_and_stems_and_nowhere_else(self):
        glowing = {name for name, body in make.all_models().items()
                   if any(element.get("light_emission") for element in body.get("elements", []))}
        self.assertTrue(glowing)
        for name in glowing:
            with self.subTest(model=name):
                self.assertTrue(name.startswith(("rim_", "gills", "tip_", "stem_")) or name == "ring", name)
        for name in make.all_models():
            if name.startswith(("rim_", "tip_")):
                self.assertIn(name, glowing)

    def test_the_gills_under_a_cap_read_in_a_dark_cave(self):
        """#1218: every gill face under a cap, in the gill blocks and under the rims, is drawn at full light and unshaded, on a texture
        bright enough to show. At emission 7 on a near-black texture only a few specks showed in the cave's real light."""
        faces = 0
        for name, body in make.all_models().items():
            for element in body.get("elements", []):
                face = element["faces"].get("down")
                if face is None or face["texture"] != "#gills":
                    continue
                faces += 1
                with self.subTest(model=name):
                    self.assertEqual(15, element.get("light_emission"))
                    self.assertIs(False, face.get("shade"))
        self.assertGreater(faces, 0)
        for texture in ("parasol_gills", "parasol_gills_diagonal"):
            with self.subTest(texture=texture):
                self.assertGreaterEqual(mean_luma(texture), 0.25)
                # Every gill glows at full light, so a gill lamp stands out by its brighter gills (and its real light).
                self.assertGreater(mean_luma(texture.replace("gills", "gills_lamp")), mean_luma(texture))

    def test_the_glow_under_a_cap_is_dark_between_the_gills_and_brightest_at_the_rim(self):
        """#1329: the glow was one even tone. Between two gills it is nearly dark, and from the cap's own gills it steps up to the lip."""
        for texture in ("parasol_gills", "parasol_gills_diagonal"):
            with self.subTest(texture=texture):
                pixels = pngio.decode((make.ASSETS / f"textures/block/{texture}.png").read_bytes(), texture).pixels
                greens = [pixels[i + 1] for i in range(0, len(pixels), 4)]
                dark = sum(1 for green in greens if green < 60) / len(greens)
                self.assertTrue(0.35 <= dark <= 0.65, f"{dark} of it is dark")
                self.assertGreater(max(greens), 180)
        rim = column_lumas("parasol_gills_rim")
        self.assertAlmostEqual(mean_luma("parasol_gills"), sum(rim[:4]) / 4, delta=0.03, msg="the rim's gills start as the cap's end")
        self.assertGreater(sum(rim[12:]) / 4, 1.6 * sum(rim[:4]) / 4)
        for name, body in make.all_models().items():
            if name.startswith("rim_"):
                self.assertEqual("deepcharter:block/parasol_gills_rim", body["textures"]["gills"], name)

    def test_a_cap_thins_to_its_edge(self):
        """#1329: the gills under a rim start at the bottom of the cap's own gills, or the bare side of a gill cell shows under them as a
        dark band a block high, and rise to a lip three pixels thick."""
        rims = {name: body for name, body in make.all_models().items() if name.startswith("rim_")}
        self.assertEqual(42, len(rims))
        for name, body in rims.items():
            top = next(e for e in body["elements"] if e["faces"].get("up", {}).get("texture") == "#top")
            gills = next(e for e in body["elements"] if e["faces"].get("down", {}).get("texture") == "#gills")
            # Outward is east for an edge, and the corner between east and south for a corner.
            outward = (lambda p: p[0] + p[2]) if name.startswith("rim_corner") else (lambda p: p[0])
            under, over = sorted(corners(gills, "from"), key=outward), sorted(corners(top, "to"), key=outward)
            with self.subTest(model=name):
                for _, y, _ in under[:2]:
                    self.assertAlmostEqual(0, y, delta=0.1)
                for (_, low, _), (_, high, _) in zip(under[2:], over[2:]):
                    self.assertAlmostEqual(3, high - low, delta=0.1)

    def test_no_side_of_a_gill_cell_is_dark_under_the_cap(self):
        """#1329: beside a rim's corner a wedge of a gill cell's side shows under the cap. Dark, it read as a hole in the glow."""
        for name, body in make.all_models().items():
            if name.startswith("gills"):
                drawn = {side: (face["texture"], element.get("light_emission", 0)) for element in body["elements"]
                         for side, face in element["faces"].items()}
                for side in ("north", "south", "east", "west", "down"):
                    with self.subTest(model=name, side=side):
                        self.assertEqual(("#gills", 15), drawn[side])

    def test_the_end_of_a_rims_lip_is_lit(self):
        """#1329: the end of the plate, behind the teeth of the skirt, was a black bar over the lit gills."""
        for name, body in make.all_models().items():
            if name.startswith("rim_"):
                outward = "south" if name.startswith("rim_corner") else "east"
                ends = [(e["faces"][outward]["texture"], e.get("light_emission", 0)) for e in body["elements"] if outward in e["faces"]]
                with self.subTest(model=name):
                    self.assertEqual([("#skirt", 12), ("#gills", 15)], ends)
                    strip = body["elements"][-1]["faces"][outward]
                    self.assertGreaterEqual(strip["uv"][0], 12, "the strip is not of the bright end of the gills")

    def test_the_glow_brightens_outward_on_every_rim(self):
        """The rim's gill texture brightens toward u = 16: that side of the face is the lip's, on an edge and on a corner."""
        for name, body in make.all_models().items():
            if not name.startswith("rim_"):
                continue
            gills = next(e for e in body["elements"] if e["faces"].get("down", {}).get("texture") == "#gills")
            face = gills["faces"]["down"]
            u0, v0, u1, v1 = face["uv"]
            # The game's order of a down face's corners, and of the texture's under them, a quarter turn a step.
            (x0, y, z0), (x1, _, z1) = gills["from"], gills["to"]
            places = [(x0, y, z1), (x0, y, z0), (x1, y, z0), (x1, y, z1)]
            us = [u0, u0, u1, u1]
            step = face.get("rotation", 0) // 90
            outward = (lambda p: p[0] + p[2]) if name.startswith("rim_corner") else (lambda p: p[0])
            reach = [(outward(turned(gills, place)), us[(i + step) % 4]) for i, place in enumerate(places)]
            with self.subTest(model=name):
                self.assertEqual([0, 0, 16, 16], [u for _, u in sorted(reach)])

    def test_a_parasols_foot_is_roots_that_climb_to_the_stem(self):
        """#1329: the outer ring of the foot was a wedge 6 pixels high, lost in the dark. Each root rises over its own cell, to 10
        pixels at most so a player sinks into it only a little, and climbs on over the tall flare beside it, on a pale texture."""
        roots = {name: body for name, body in make.all_models().items() if "_low_" in name}
        self.assertEqual(6, len(roots))
        heights = set()
        for name, body in roots.items():
            tip, middle, inner = body["elements"]
            peak = max(y for _, y, _ in corners(inner, "to"))
            heights.add(round(peak, 1))
            with self.subTest(model=name):
                self.assertLess(min(y for _, y, _ in corners(tip, "to")), 0.5, "it starts in the floor")
                self.assertLessEqual(max(y for _, y, _ in corners(middle, "to")), 10)
                self.assertTrue(8 <= peak <= 18, peak)
        self.assertGreater(len(heights), 3, "the roots are all of a height")
        self.assertGreater(mean_luma("parasol_root"), 1.3 * mean_luma("fungal_flare"))
        # The spires' mound is ringed with the tall flares, which stay as they were.
        tall = make.all_models()["flare_edge_tall"]
        self.assertEqual("deepcharter:block/fungal_flare", tall["textures"]["flare"])
        self.assertAlmostEqual(14, max(y for _, y, _ in corners(tall["elements"][0], "to")), delta=0.1)

    def test_a_stem_glows_in_dim_veins_from_cap_to_ground(self):
        """#1329: the stem was black in the cave. Every cell of it, core, arm and ring, leaning or not, draws the same dim veins down its
        ribs, the turned prism of each rod; its bark is dark. A cell reads nothing round it, so a stump shows as the whole stem does."""
        cells = {name: body for name, body in make.all_models().items() if name.startswith("stem_") or name == "ring"}
        self.assertEqual(66, len(cells))
        for name, body in cells.items():
            rods = [e for e in body["elements"] if e["faces"].get("north", {}).get("texture") in ("#stem", "#veins")]
            with self.subTest(model=name):
                self.assertEqual("deepcharter:block/parasol_stem_veins", body["textures"]["veins"])
                self.assertTrue(rods)
                self.assertEqual([("#stem", 0), ("#veins", 15)] * (len(rods) // 2),
                                 [(rod["faces"]["north"]["texture"], rod.get("light_emission", 0)) for rod in rods])
        # Dimmer than the gills over it by its texture, as both are drawn at full light, and its veins run the whole height.
        self.assertLess(mean_luma("parasol_stem_veins"), 0.6 * mean_luma("parasol_gills"))
        pixels = pngio.decode((make.ASSETS / "textures/block/parasol_stem_veins.png").read_bytes(), "veins").pixels
        for y in range(16):
            row = [pixels[(y * 16 + x) * 4 + 1] for x in range(16)]
            for rib in (row[:6], row[10:]):
                self.assertTrue(any(green > 70 for green in rib), f"row {y} of a rib has no vein")

    def test_the_stem_is_drawn_as_wide_as_the_blocks_bump(self):
        """The stem's widths in the models are the ones GiantFungusBlocks gives its boxes (#1218)."""
        java = BLOCKS.read_text()
        for name in ("STEM_WIDTH", "ARM_WIDTH", "ARM_OFFSET"):
            with self.subTest(constant=name):
                found = re.search(rf"static final double {name} = ([0-9.]+);", java)
                self.assertIsNotNone(found, name)
                self.assertEqual(float(found.group(1)), getattr(make, name))

    def test_the_rod_pieces_are_rodpieces(self):
        java = ROD_PIECE.read_text()
        constants = [name.lower() for name in re.findall(r"^\s{4}([A-Z0-9_]+)\(", java, re.M)]
        self.assertEqual(sorted(constants), sorted(make.PIECES))

    def test_a_lean_moves_one_cell_and_joins_without_a_step(self):
        for rows in (1, 3, 5):
            steps = [name for name in make.PIECES if name.startswith(f"s{rows}_")]
            moved = sum(1 for name in steps if name.endswith("lo"))
            self.assertEqual(1, moved)
            self.assertEqual(0, make.PIECES[steps[0]][2], "a lean starts at the middle of its cell")
            self.assertEqual(0, make.PIECES[steps[-1]][3], "a lean ends at the middle of its cell")

    def test_blockstates_are_json(self):
        for path, body in self.files.items():
            with self.subTest(path=path.name):
                json.loads(body)


if __name__ == "__main__":
    unittest.main()
