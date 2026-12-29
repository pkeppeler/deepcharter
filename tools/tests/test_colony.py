import contextlib
import gzip
import io
import json
import math
import re
import sys
import tempfile
import unittest
import zlib
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent.parent
sys.path.insert(0, str(ROOT / "tools/colony"))

import build  # noqa: E402
import libm_nudge  # noqa: E402
import kit  # noqa: E402
import nbt  # noqa: E402
import preview  # noqa: E402
import sculptures  # noqa: E402
import town  # noqa: E402
from sculpt import Bone  # noqa: E402

JAVA = ROOT / "src/main/java/io/github/pkeppeler/deepcharter/colony"
LAYOUT = ROOT / "src/main/resources/data/deepcharter/colony/layout.json"
# Above this a silhouette has both arms out past the trunk in one row of the upper body (preview.crossbar).
CROSS = 2.0


def arms_out(reach: float = 1.0) -> Bone:
    """A standing figure with its arms straight out at the shoulders, reach times a full span: the cross the user rejected."""
    figure = Bone((0.0, 0.0, 0.0))
    figure.box((-6, 0, -3), (6, 36, 3))
    figure.box((-3, 36, -3), (3, 44, 3))
    figure.box((-22 * reach, 31, -2), (22 * reach, 35, 2))
    return figure



def in_hatch(x: int, z: int) -> bool:
    """Whether the column is under the hangar's hatch (#2279)."""
    ax, _, az = town.ANCHORS["hangar"]
    return abs(x - ax) <= town.HATCH_HALF and abs(z - az) <= town.HATCH_HALF


class GeneratedFilesTest(unittest.TestCase):
    def test_the_committed_files_are_what_the_sources_make(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = build.main(["--check"])
        self.assertEqual(code, 0, out.getvalue())

    def test_a_platform_that_rounds_the_last_digit_either_way_makes_the_committed_files(self):
        self.assertEqual([], libm_nudge.failed_checks("colony/build.py"))

    def structure(self) -> bytes:
        """The bytes the sources make for one of the structure files."""
        return next(d for p, d in build.outputs().items() if p.suffix == ".nbt")

    def written(self, data: bytes) -> Path:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        path = Path(folder.name) / "piece.nbt"
        path.write_bytes(data)
        return path

    def test_a_structure_file_deflated_by_another_python_or_zlib_still_matches(self):
        data = self.structure()
        # Python 3.12's gzip.compress(mtime=0) hands the file to zlib, which writes its own header (the build's OS byte).
        other = zlib.compress(gzip.decompress(data), 6, wbits=31)
        self.assertNotEqual(other, data)
        self.assertTrue(build.holds(self.written(other), data))

    def test_a_structure_file_whose_nbt_changed_fails_the_check(self):
        data = self.structure()
        root = nbt.decode(data)
        first = root["blocks"].items[0]
        moved = dict(first, pos=nbt.ints(*(v.value + 1 for v in first["pos"].items)))
        root["blocks"] = nbt.compounds((moved,) + root["blocks"].items[1:])
        self.assertFalse(build.holds(self.written(nbt.encode(root)), data))


class LangNamesTest(unittest.TestCase):
    def names(self, keys: list[str]):
        """A lang file of keys, and an assets folder with no blockstates, in place of the real ones."""
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        lang = Path(folder.name) / "colony.json"
        lang.write_text(json.dumps({key: "A Name" for key in keys}))
        for name, value in (("LANG", lang), ("ASSETS", Path(folder.name))):
            patcher = mock.patch.object(build, name, value)
            patcher.start()
            self.addCleanup(patcher.stop)

    def test_the_name_of_a_deleted_block_is_dropped_and_listed(self):
        self.names(["block.deepcharter.roof_peak", "item.deepcharter.kept"])
        self.assertEqual(build.dropped_names({}), ["block.deepcharter.roof_peak"])

    def test_a_block_that_is_still_registered_keeps_its_name_or_fails(self):
        self.names(["block.deepcharter.conduit"])
        with self.assertRaisesRegex(ValueError, "conduit"):
            build.dropped_names({})


class ModelUvTest(unittest.TestCase):
    def test_a_face_shows_the_texels_under_it_in_minecraft_order(self):
        from models import Box
        block = Box((0, 0, 0), (16, 16, 16), {"*": "#t"}).element("block")["faces"]
        self.assertEqual(block["north"]["uv"], [0, 0, 16, 16])
        pipe = Box((5, 0, 5), (11, 16, 11), {"*": "#t"}).element("pipe")["faces"]
        self.assertEqual(pipe["south"]["uv"], [5, 0, 11, 16])
        self.assertEqual(pipe["up"]["uv"], [5, 5, 11, 11])
        self.assertEqual(pipe["north"]["uv"], [5, 0, 11, 16])


class SteelBeamJoinTest(unittest.TestCase):
    """A steel beam is inset from the sides of its block, so a beam that meets another at a right angle stopped short of it (#241): its profile runs
    on past each end into the next block, and the run has no cap."""

    def elements(self):
        return kit.i_beam().json("steel beam")["elements"]

    def test_the_profile_runs_on_past_both_ends_by_the_reach_and_the_beam_itself_still_spans_its_block(self):
        elements = self.elements()
        self.assertEqual(3 + 6, len(elements))
        for y0, y1 in ((-kit.BEAM_REACH, 0), (16, 16 + kit.BEAM_REACH)):
            self.assertEqual(3, sum(1 for e in elements if (e["from"][1], e["to"][1]) == (y0, y1)))
        self.assertEqual(3, sum(1 for e in elements if (e["from"][1], e["to"][1]) == (0, 16)))

    def test_the_run_has_no_cap_and_shows_the_rows_of_texture_that_the_next_beam_shows_there(self):
        for e in self.elements():
            if e["from"][1] < 0 or e["to"][1] > 16:
                self.assertTrue(e["faces"].keys().isdisjoint({"up", "down"}), "a cap inside the channel of the beam above")
                for face in e["faces"].values():
                    rows = face["uv"][1::2]
                    self.assertEqual([0.0, kit.BEAM_REACH] if e["from"][1] < 0 else [16 - kit.BEAM_REACH, 16.0], rows)


class KitAgreesWithJavaTest(unittest.TestCase):
    def test_the_kit_registers_exactly_the_blocks_the_catalogue_draws(self):
        source = (JAVA / "ColonyKit.java").read_text()
        registered = set(re.findall(r'(?:cube|facing|light|pillar|register|registerBlock)\(\s*"([a-z_]+)"', source))
        self.assertEqual(registered, set(kit.CATALOGUE))

    def test_the_sculpture_pieces_and_sign_tiles_match(self):
        pieces = re.search(r"enum Piece implements StringRepresentable \{\s*([A-Z_,\s]+);", (JAVA / "KitSculptureBlock.java").read_text())
        self.assertEqual([p.strip().lower() for p in pieces.group(1).split(",")], list(sculptures.PIECES))
        tiles = re.search(r"static final int TILES = (\d+);", (JAVA / "KitSignBlock.java").read_text())
        self.assertEqual(int(tiles.group(1)), kit.SIGN_TILES)

    def test_checkpoints_sign_is_the_tiles_its_hall_sets(self):
        import signs
        source = (JAVA.parent / "layer/gen/CheckpointFeature.java").read_text()
        for name, row in (("checkpoint_have", "SIGN_TOP"), ("checkpoint_authorised", "SIGN_BOTTOM")):
            first, tiles = (int(re.search(rf"int {row}{part} = (\d+);", source).group(1)) for part in ("", "_TILES"))
            with self.subTest(name):
                self.assertEqual(signs.SIGNS[name].rows, (tuple(range(first, first + tiles)),))


class FounderSilhouetteTest(unittest.TestCase):
    def test_no_founder_concept_reads_as_a_cross_from_any_side(self):
        for name, figure in sculptures.FIGURES.items():
            for yaw, pitch, score in preview.crossbar_scores([figure()]):
                with self.subTest(figure=name, yaw=yaw, pitch=pitch):
                    self.assertLess(score, CROSS)

    def test_arms_straight_out_do_read_as_a_cross(self):
        front = [score for yaw, pitch, score in preview.crossbar_scores([arms_out()]) if yaw == 0 and pitch == 0]
        self.assertGreater(front[0], CROSS + 1)

    def test_arms_out_at_seven_tenths_of_a_span_still_read_as_a_cross(self):
        front = [score for yaw, pitch, score in preview.crossbar_scores([arms_out(0.7)]) if yaw == 0 and pitch == 0]
        self.assertGreater(front[0], CROSS)

    def test_the_host_does_not_read_as_a_cross_from_where_players_stand(self):
        placed = statues()
        self.assertEqual({round(height) for _, _, _, height in placed}, {town.HOST})
        for name, plinth_top, scale, height in placed:
            figure = sculptures.FIGURES[name]()
            for yaw, distance, score in preview.square_crossbar_scores([figure], plinth_top, scale):
                with self.subTest(figure=name, height=round(height), yaw=yaw, distance=distance):
                    self.assertLess(score, CROSS)

    def test_arms_straight_out_read_as_a_cross_from_the_square(self):
        scores = preview.square_crossbar_scores([arms_out()], town.PLINTH_TOP, town.HOST * 16 / 44)
        self.assertGreater(max(score for _, _, score in scores), CROSS + 1)


def placed() -> list[tuple[str, object]]:
    """Every piece the town places, and the pieces a work order places later, with the piece's path."""
    built = town.build()
    return [(path, piece) for path, piece in built.pieces + built.later + built.road]


def statues() -> set[tuple[str, int, float, float]]:
    """Each Founder the town stands: its figure, the top of its plinth (the block under its body's display), its display scale
    and its height in blocks."""
    found = set()
    for _, piece in placed():
        for display in piece.displays:
            figure = display["nbt"]["block_state"].get("properties", {}).get("piece")
            if figure in sculptures.FIGURES:
                scale = display["nbt"]["transformation"]["scale"].items[1].value
                lo, hi = sculptures.figure_bounds(figure)
                found.add((figure, int(display["at"][1]) - 1, scale, (hi[1] - lo[1]) * scale / 16))
    return found


class KitIsAllUsedTest(unittest.TestCase):
    """The kit holds only what the town builds with: a block, a sculpture piece, a texture or a sign nothing uses is deleted.
    A new one arrives in the same change as a piece that uses it."""

    def test_every_kit_block_and_sculpture_piece_is_built_by_some_piece(self):
        blocks, pieces = set(), set()
        for _, piece in placed():
            blocks |= {name for name, _ in piece.blocks.values()}
            for display in piece.displays:
                state = display["nbt"]["block_state"]
                blocks.add(state["id"])
                pieces.add(state.get("properties", {}).get("piece"))
        unused = sorted({b.id for b in kit.CATALOGUE.values()} - blocks)
        self.assertEqual(unused, [], f"kit block(s) {unused} are built by no piece: place them in a piece in "
                         "tools/colony/town.py, or delete them from tools/colony/kit.py, ColonyKit.java, the motion tag and "
                         "their textures. A new kit block arrives with a piece that uses it.")
        unused = sorted(set(sculptures.PIECES) - pieces)
        self.assertEqual(unused, [], f"sculpture piece(s) {unused} are drawn by no piece: place them in a piece in "
                         "tools/colony/town.py, or delete them from tools/colony/sculptures.py and KitSculptureBlock.Piece. "
                         "A new sculpture piece arrives with a town piece that uses it.")

    def test_every_colony_texture_is_drawn_by_a_kit_model(self):
        drawn = set()
        for block in kit.CATALOGUE.values():
            for model in block.models().values():
                drawn |= {t.split(":", 1)[1] for t in model.textures.values()}
        recipes = json.loads((ROOT / "tools/textures/recipes/colony_kit.json").read_text())["recipes"]
        unused = sorted(set(recipes) - drawn)
        self.assertEqual(unused, [], f"texture recipe(s) {unused} in tools/textures/recipes/colony_kit.json are drawn by no kit "
                         "model: use them in a model in tools/colony/kit.py or sculptures.py, or delete the recipe and its PNG "
                         "and run tools/textures/texgen.py.")

    def test_every_sign_is_hung_somewhere(self):
        import signs
        hung = {int(props["tile"]) for _, piece in placed() for name, props in piece.blocks.values() if name == "deepcharter:enamel_sign"}
        for name, sign in signs.SIGNS.items():
            if name.startswith("checkpoint_"):
                continue  # Layer 6's hall hangs them: test_checkpoints_sign_is_the_tiles_its_hall_sets.
            with self.subTest(sign=name):
                self.assertTrue({t for row in sign.rows for t in row} <= hung,
                                f"sign {name!r} hangs on no piece: hang it on a piece in tools/colony/town.py (parts.sign "
                                "or parts.wall_sign), or delete it from tools/colony/signs.py. A new sign arrives "
                                "with a piece that hangs it.")


def java_constants(name: str, pattern: str) -> tuple[int, ...]:
    return tuple(int(v) for v in re.search(pattern, (JAVA / name).read_text()).groups())


FACING = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}
TOUCHING = [(dx, dy, dz) for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1) if abs(dx) + abs(dy) + abs(dz) in (1, 2)]
TRACK = ("deepcharter:mine_track", "deepcharter:ore_car")
TERMINALS = ("fuel_pump", "ore_processor", "upgrade_terminal", "repair_station", "contract_terminal")


class TownTest(unittest.TestCase):
    """The town the colony builds fits its pad, has nothing floating, and leaves the doors, the bays and the places other features
    stand things open."""

    @classmethod
    def setUpClass(cls):
        cls.built = town.build()
        cls.cells = town.world(cls.built)

    def free(self, x: int, y: int, z: int) -> bool:
        """Nothing stands there but, at most, a light block: invisible, no collision (the dim glow of a dark room, parts.dim_glow)."""
        return self.cells.get((x, y, z), ("minecraft:light",))[0] == "minecraft:light"

    def test_the_pad_the_game_flattens_is_the_pad_the_town_is_drawn_for(self):
        size, height = java_constants("ColonyTuning.java", r"DEFAULT =\s*new ColonyTuning\(\s*(\d+), (\d+),")
        self.assertEqual(size // 2, town.PAD_HALF)
        self.assertEqual(height, town.CLEAR_HEIGHT)

    def test_the_colony_phonograph_has_the_counter_under_it_and_air_in_it(self):
        # ColonyPhonograph sets the colony's phonograph at the bar's anchor + (0, 2, 5): on the back counter, in free air.
        x, y, z = town.ANCHORS["lamp_and_pick"]
        self.assertFalse(self.free(x, y + 1, z + 5), "no counter under the phonograph")
        self.assertTrue(self.free(x, y + 2, z + 5), "the phonograph's cell is not free")

    def test_every_block_and_display_is_inside_the_pad_and_the_cleared_height(self):
        half = town.PAD_HALF
        points = list(self.cells) + [tuple(math.floor(v) for v in d["at"]) for _, piece in self.built.pieces + self.built.later
                                     for d in piece.displays]
        for x, y, z in points:
            self.assertTrue(-half <= x < half and -half <= z < half, f"{(x, y, z)} is outside the {2 * half} x {2 * half} pad")
            self.assertTrue(0 <= y <= town.CLEAR_HEIGHT, f"{(x, y, z)} is outside the cleared height {town.CLEAR_HEIGHT}")

    def test_no_block_floats(self):
        """Every block above the ground row joins the ground, the Conduit's casing (which the game builds under the collar) or a
        block that does, by a face or along an edge (a lattice brace runs diagonally from girder to girder): nothing hangs in the
        air or overhangs the pad."""
        x0, z0, x1, z1 = town.CONDUIT
        # A light block is invisible and holds no place in the air: the dim glow of a dark room (parts.dim_glow).
        cells = {pos: s for pos, s in self.cells.items() if s[0] != "minecraft:light"}
        supported = {pos for pos in cells if pos[1] <= 1}
        supported |= {(x, y, z) for (x, y, z) in cells if x0 <= x <= x1 and z0 <= z <= z1 and y == town.CONDUIT_TOP + 1}
        frontier = list(supported)
        while frontier:
            x, y, z = frontier.pop()
            for dx, dy, dz in TOUCHING:
                near = (x + dx, y + dy, z + dz)
                if near in cells and near not in supported:
                    supported.add(near)
                    frontier.append(near)
        floating = sorted(set(cells) - supported)
        self.assertEqual(floating, [], f"{len(floating)} block(s) hang in the air, the first at {floating[:1]}: join them to a wall or a post")

    def test_every_room_is_a_box_of_air_under_a_roof_and_over_a_floor(self):
        """The rooms the layout lists (ColonyInteriorLightTest reads their light) hold no window, and have a floor under every column
        and a roof over it, but for the hangar's hatch."""
        rooms = self.built.rooms()
        self.assertGreaterEqual(len(rooms), 10)
        for path, (x0, y0, z0), (x1, y1, z1), _ in rooms:
            with self.subTest(room=path, at=(x0, z0)):
                for x in range(x0, x1 + 1):
                    for z in range(z0, z1 + 1):
                        self.assertIn((x, y0 - 1, z), self.cells, f"no floor under {(x, y0, z)}")
                        if not (path == "hangar" and in_hatch(x, z)):
                            self.assertIn((x, y1 + 1, z), self.cells, f"no roof over {(x, y1, z)}")
                        for y in range(y0, y1 + 1):
                            block = self.cells.get((x, y, z))
                            self.assertTrue(block is None or "window" not in block[0], f"a window stands inside the room at {(x, y, z)}")

    def room_blocks(self, low: tuple[int, int, int], high: tuple[int, int, int]) -> list[tuple[str, dict]]:
        return [block for x in range(low[0], high[0] + 1) for y in range(low[1], high[1] + 1) for z in range(low[2], high[2] + 1)
                if (block := self.cells.get((x, y, z)))]

    def test_a_few_rooms_are_lit_and_most_stay_dark(self):
        """A town of lit rooms with nobody in them is eerie, so only the buildings named in town.LIT_PIECES have lamps inside; every
        other room is marked dark, which ColonyInteriorLightTest holds to the dim glow's ceiling. Every room still has light (the glow)."""
        rooms = self.built.rooms()
        lit = {path for path, _, _, dark in rooms if not dark}
        dim = {path for path, _, _, dark in rooms if dark}
        self.assertEqual(lit, set(town.LIT_PIECES))
        self.assertGreater(len(dim), len(lit), f"dark {sorted(dim)} must outnumber lit {sorted(lit)}")
        for path, (x0, y0, z0), (x1, y1, z1), dark in rooms:
            with self.subTest(room=path, at=(x0, z0)):
                names = {block[0] for block in self.room_blocks((x0, y0, z0), (x1, y1, z1))}
                if dark:
                    self.assertNotIn("deepcharter:wall_lamp", names, f"{path}: a lamp inside a dark room")
                self.assertEqual("minecraft:light" in names, dark, f"{path}: the dim glow belongs to dark rooms only")
        for path in town.LIT_PIECES:
            lamps = {block[0] for p, low, high, _ in rooms if p == path for block in self.room_blocks(low, high)}
            self.assertIn("deepcharter:wall_lamp", lamps, f"{path} is named lit but holds no lamp")

    def test_the_power_switches_every_light_the_kit_has(self):
        """town.SWITCHED is what TownLights turns out: each block the kit registers as a light, and the Company Lamp."""
        kit = (JAVA / "ColonyKit.java").read_text()
        lights = {f"deepcharter:{name}" for name in re.findall(r'=\s*light\("([a-z_]+)"', kit)}
        self.assertEqual(set(town.SWITCHED), lights | {"deepcharter:company_lamp"})

    def test_nothing_blue_shows_through_a_window(self):
        """The cold-blue glints (#874) were drawn on the glass itself, so every pane showed dots over the room. No kit texture that
        uses the palette's cold blue may be the glass, or sit in the cell behind it."""
        recipes = json.loads((ROOT / "tools/textures/recipes/colony_kit.json").read_text())["recipes"]

        def cold(value) -> bool:
            if isinstance(value, str):
                return value.startswith("cold.")
            children = value.values() if isinstance(value, dict) else value if isinstance(value, list) else ()
            return any(cold(child) for child in children)

        blue = {key.rsplit("/", 1)[1] for key, recipe in recipes.items() if cold(recipe)}
        self.assertNotIn("window_glass", blue)
        for (x, y, z), (name, props) in self.cells.items():
            if name == "deepcharter:window_glass":
                dx, dz = FACING[props["facing"]]
                behind = self.cells.get((x - dx, y, z - dz), ("", {}))[0]
                self.assertNotIn(behind.removeprefix("deepcharter:"), blue, f"{behind} stands behind the window at {(x, y, z)}")

    def test_every_building_with_a_door_or_bay_has_a_room(self):
        """ColonyInteriorLightTest checks only the rooms a piece records, so a building that bypasses works_hall, cabin and
        machine_house must still record its own (Piece.room). A door's lintel is the block over its opening, one step inside from
        the cell outside it: the piece that holds it is the building."""
        roomed = {path for path, _, _, _ in self.built.rooms()}
        for door in self.built.doors:
            with self.subTest(door=door.building):
                dx, dz = FACING[door.facing]
                x, y, z = door.outside
                lintel = (x - dx, y + door.height, z - dz)
                owners = [path for path, piece in self.built.pieces if lintel in piece.blocks]
                self.assertEqual(len(owners), 1, f"the lintel of {door.building} at {lintel} is in {owners}")
                self.assertIn(owners[0], roomed, f"{owners[0]} has a door but records no room (Piece.room)")

    def test_every_door_and_bay_is_open_to_its_height_with_a_clear_line_of_sight_out(self):
        self.assertGreaterEqual(len(self.built.doors), 10)
        for door in self.built.doors:
            with self.subTest(door=door.building):
                dx, dz = FACING[door.facing]
                x, y, z = door.outside
                along = (1, 0) if door.facing in ("north", "south") else (0, 1)
                # The opening, the cell inside it and the way out for 6 blocks: a player's height for a door, a pod's for a bay.
                for width in range(door.width):
                    for step in range(-2, 7):
                        for height in range(door.height):
                            at = (x + dx * step + along[0] * width, y + height, z + dz * step + along[1] * width)
                            # Mine track lies flat and ore cars stand on it, in the bay's own track lane: a pod flies by them.
                            # A shut building's shutter is its door: it is gone once the fuse is in.
                            open_ = self.free(*at) or self.cells[at][0] in TRACK + ("deepcharter:shutter",)
                            self.assertTrue(open_, f"{door.building}: {at} blocks the door")

    def test_a_pod_fits_the_hangars_bay_and_the_works_bay(self):
        """Each bay is 4 wide and 4 high through its wall and two blocks either side of it: the Prospector's 2.9 passes."""
        x_wall = town.HANGAR_BOX[2]
        z_wall = -11
        for name, cells in (("the hangar", [(x_wall + d, y, a) for d in range(-2, 3) for y in range(1, 5) for a in range(town.HANGAR_BAY[0], town.HANGAR_BAY[1] + 1)]),
                            ("the works", [(a, y, z_wall + d) for d in range(-2, 3) for y in range(1, 5) for a in range(10, 14)])):
            with self.subTest(bay=name):
                # Mine track lies flat and a pod passes over it (it has no collision, ColonyKit).
                blocked = [at for at in cells if not self.free(*at) and self.cells[at][0] != "deepcharter:mine_track"]
                self.assertEqual(blocked, [], f"{name}'s bay is narrowed at {blocked[:1]}")

    def test_the_hangar_has_room_for_the_pods_and_the_console(self):
        x0, z0, x1, z1 = town.HANGAR_BOX
        ax, ay, az = town.ANCHORS["hangar"]
        # Hangar.freeSlot looks 6 blocks round the anchor in steps of 3; a slot inside the walls needs a 2 x 2 x 2 box.
        for dx in (-6, -3, 0, 3, 6):
            for dz in (-6, -3, 0, 3, 6):
                if x0 + 1 <= ax + dx - 1 and ax + dx <= x1 - 1 and z0 + 1 <= az + dz - 1 and az + dz <= z1 - 1:
                    for x in (ax + dx - 1, ax + dx):
                        for z in (az + dz - 1, az + dz):
                            for y in (1, 2):
                                self.assertTrue(self.free(x, y, z), f"the hangar slot at {(ax + dx, ay, az + dz)} is blocked at {(x, y, z)}")
        console = tuple(a + b for a, b in zip((ax, ay, az), town.CONSOLE_OFFSET))
        self.assertTrue(self.free(*console) and self.free(console[0], console[1] + 1, console[2]), f"the console's cell {console} is not open")
        self.assertIn((console[0], 0, console[2]), self.cells, "the console has no floor")

    def test_the_hangars_roof_has_an_open_hatch_with_a_luminous_frame_and_a_lamp_on_each_corner(self):
        """#2279: a tow comes down through 5 x 5 over the bay's middle, wide enough for the widest chassis (3.9) and what hangs
        under it, with a frame of luminous paint and warning lamps so it reads as a hatch from above."""
        ax, _, az = town.ANCHORS["hangar"]
        roof = town.HANGAR_ROOF_Y
        self.assertEqual((town.HATCH_HALF * 2 + 1, roof), (5, 9))
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                for y in range(1, town.CLEAR_HEIGHT):
                    self.assertTrue(self.free(ax + dx, y, az + dz), f"the hatch's column is blocked at {(ax + dx, y, az + dz)}")
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                if max(abs(dx), abs(dz)) == 3:
                    self.assertEqual(self.cells[(ax + dx, roof, az + dz)][0], "deepcharter:lume_band", f"no frame at {(dx, dz)}")
        for dx in (-3, 3):
            for dz in (-3, 3):
                self.assertEqual(self.cells[(ax + dx, roof + 1, az + dz)][0], "deepcharter:company_lamp", f"no lamp at {(dx, dz)}")

    def test_the_bay_has_a_place_for_every_chassis_clear_of_the_hatch(self):
        """Hangar.java puts the bay's places on a ring 4.5 from the anchor's middle when the roof has a hatch: the ring's
        corners and sides hold a pod of each footprint clear of the walls, and of the hatch's 5 x 5."""
        ax, _, az = town.ANCHORS["hangar"]
        x0, z0, x1, z1 = town.HANGAR_BOX
        for width in (0.95, 1.9, 2.9, 3.9):
            for dx, dz in ((-4.5, -4.5), (-4.5, 4.5), (4.5, -4.5), (4.5, 4.5), (-4.5, 0.0), (0.0, -4.5), (0.0, 4.5)):
                with self.subTest(width=width, at=(dx, dz)):
                    cx, cz = ax + 0.5 + dx, az + 0.5 + dz
                    low_x, high_x, low_z, high_z = cx - width / 2, cx + width / 2, cz - width / 2, cz + width / 2
                    self.assertTrue(low_x >= x0 + 1 and high_x <= x1 and low_z >= z0 + 1 and high_z <= z1, "in a wall")
                    self.assertTrue(abs(dx) - width / 2 >= 2.5 or abs(dz) - width / 2 >= 2.5, "under the hatch")

    def test_the_gates_breaker_and_fuse_box_stand_outside_it_beside_the_road_under_a_lamp(self):
        """#2253: seen from the road before the gate, on foot or in a pod, with the road left clear for the widest pod."""
        x0, z0, x1, z1 = town.WEST_ROAD
        for part, at in (("breaker", town.BREAKER), ("fuse box", town.FUSE_RACK)):
            with self.subTest(part=part):
                self.assertLess(at[0], town.GATE_X, f"the {part} is not on the gate's outer side")
                self.assertGreater(at[2], z1, f"the {part} stands in the road")
                self.assertLessEqual(at[2] - z1, 3, f"the {part} is far from the road")
                self.assertTrue(self.free(at[0] - 1, 1, at[2]) and self.free(at[0] - 1, 2, at[2]), "no room to stand at it")
        lamp = town.GATE_LAMP
        self.assertEqual(self.cells[lamp][0], "deepcharter:wall_lamp")
        self.assertIn((lamp[0] + 1, lamp[1], lamp[2]), self.cells, "the lamp hangs on nothing")
        self.assertNotIn(lamp, [pos for pos, _, _ in town.lights(self.built)], "the power switches the gate's lamp")
        for z in range(z0, z1 + 1):
            for y in range(1, 4):
                self.assertTrue(self.free(town.GATE_X - 1, y, z), f"the road is blocked at {(y, z)}")

    def test_the_anchors_are_where_a_player_or_a_terminal_can_stand(self):
        for name, (x, y, z) in town.ANCHORS.items():
            with self.subTest(anchor=name):
                if name in TERMINALS:
                    # The game stands the terminal here, two blocks high, on the ground.
                    self.assertEqual(1, y, "a terminal stands on the ground")
                    self.assertTrue(self.free(x, y, z) and self.free(x, y + 1, z), "no room for both halves")
                    self.assertIn((x, y - 1, z), self.cells, "no ground under the terminal")
                elif name == "statue":
                    self.assertIn((x, y - 1, z), self.cells, "no plinth under the statue")
                elif name == "conduit":
                    self.assertEqual((x, y, z), (-4, 1, -14))
                elif name == "chapel_candle":
                    self.assertEqual(self.cells[(x, y, z)][0], "minecraft:candle")
                else:
                    self.assertTrue(self.free(x, y, z) and self.free(x, y + 1, z), f"{name} is not open at {(x, y, z)}")
                    self.assertIn((x, y - 1, z), self.cells, f"{name} has no floor")

    def test_the_service_apron_serves_a_parked_mole_from_all_four_terminals(self):
        """#1435: a Mole parked on the apron is in reach of the pump, the processor, the repair station and the upgrade
        terminal (#2198), each faces it, and
        the lane from the west road to the parking spot is clear for its box. Measured as Terminals.inReach does: from the
        pod's box to the terminal block's middle, and from the pod's middle. ServiceApronTest drives a real Mole through it."""
        reach, parked = (float(v) for v in re.search(
            r"DEFAULT = new TerminalTuning\(([\d.]+), ([\d.]+)\)",
            (ROOT / "src/main/java/io/github/pkeppeler/deepcharter/terminal/TerminalTuning.java").read_text()).groups())
        width = float(re.search(r'MOLE = new Chassis\("mole", \d+, \d+, ([\d.]+)f',
                                (ROOT / "src/main/java/io/github/pkeppeler/deepcharter/pod/Chassis.java").read_text()).group(1))
        px, pz = town.APRON_PARK
        half = width / 2
        for name in ("fuel_pump", "ore_processor", "repair_station", "upgrade_terminal"):
            with self.subTest(terminal=name):
                (x, y, z), facing = town.TERMINALS[name]
                cx, cz = x + 0.5, z + 0.5
                dx = max(abs(cx - px) - half, 0.0)
                dz = max(abs(cz - pz) - half, 0.0)
                # The terminal's middle is 0.5 over the ground, inside the box's height: only X and Z count for the box.
                self.assertLessEqual(math.hypot(dx, dz), reach, "out of reach of the box")
                self.assertLessEqual(math.hypot(cx - px, y - 0.5, cz - pz), parked, "the pod is not parked at it")
                # #1908 turned #1435's bay without moving a terminal against the parking spot: 2.55 blocks to each middle.
                self.assertAlmostEqual(math.hypot(cx - px, cz - pz), 2.55, places=2)
                fx, fz = FACING[facing]
                self.assertGreater(fx * (px - cx) + fz * (pz - cz), 0, f"{name} faces {facing}, away from the apron")
        # The lane: every cell the box sweeps from the middle of the west road north to the parking spot, its height up, is
        # open over ground.
        x0, z0, x1, z1 = town.APRON
        road_z = (town.WEST_ROAD[1] + town.WEST_ROAD[3]) // 2
        for z in range(int(math.floor(pz - half)), road_z + 1):
            for x in range(int(math.floor(px - half)), int(math.floor(px + half)) + 1):
                with self.subTest(cell=(x, z)):
                    self.assertIn((x, 0, z), self.cells, "no ground under the lane")
                    for y in (1, 2, 3):
                        self.assertTrue(self.free(x, y, z), f"the lane is blocked at {(x, y, z)}")
        self.assertGreater(pz - half, z0, "the parked Mole's nose is past the stop line")
        self.assertEqual(z1 + 1, town.WEST_ROAD[1], "the apron's mouth does not open on the west road")

    def owner(self, x: int, y: int, z: int) -> list[str]:
        return [path for path, piece in self.built.pieces if (x, y, z) in piece.blocks]

    def pipe_ends(self, pos: tuple[int, int, int]) -> set[str]:
        """The ways a brass pipe's cell joins its neighbours: both ways along a straight pipe's axis, a joint's arms; none for
        any other cell."""
        name, props = self.cells.get(pos, ("minecraft:air", {}))
        if name == "deepcharter:pipe_brass":
            return {way for way, axis in town.AXIS_OF.items() if axis == props["axis"]}
        if name == "deepcharter:pipe_brass_joint":
            return {way for way in town.AXIS_OF if props[way] == "true"}
        return set()

    def test_the_processors_pipe_joins_the_conduits_casing_to_the_processor(self):
        """#1938: from the casing's south face, every cell of the processor's pipe joins the next and is joined back, and the run
        ends in the back of the processor's monitor: no stub ends in the ground or the air at either end."""
        step = {way: delta for delta, way in town.DIRECTIONS.items()}
        opposite = {way: town.DIRECTIONS[tuple(-v for v in delta)] for delta, way in town.DIRECTIONS.items()}
        x0, z0, x1, z1 = town.CONDUIT
        at = town.PIPE_RUN[0]
        self.assertTrue(x0 <= at[0] <= x1 and at[2] == z1 + 1 and 0 < at[1] <= town.CONDUIT_TOP,
                        f"the run starts at {at}, not against the casing's south face")
        self.assertIn("north", self.pipe_ends(at), f"no pipe leaves the casing's south face at {at}")
        came = "north"
        (px, py, pz), facing = town.TERMINALS["ore_processor"]
        seen = {at}
        while True:
            onward = self.pipe_ends(at) - {came}
            self.assertEqual(len(onward), 1, f"the pipe at {at} joins {sorted(onward)} onward, not one way")
            way = onward.pop()
            dx, dy, dz = step[way]
            near = (at[0] + dx, at[1] + dy, at[2] + dz)
            if (near[0], near[2]) == (px, pz) and near[1] in (py, py + 1):
                self.assertEqual((near, way), ((px, py + 1, pz), facing),
                                 f"the run ends at {at} running {way}, not into the back of the processor's monitor")
                break
            self.assertIn(opposite[way], self.pipe_ends(near), f"the pipe at {at} runs {way} into {near}, which does not join it")
            self.assertNotIn(near, seen, f"the pipe loops back at {near}")
            seen.add(near)
            at, came = near, opposite[way]
        self.assertEqual(set(town.pipe_cells(town.PIPE_RUN)), seen, "the run's cells are not the ones walked")
        self.assertFalse(any(y == 0 for _, y, _ in seen), "the pipe runs in the ground")

    def test_a_pod_passes_under_the_pipe_where_it_crosses_the_west_street(self):
        """#1938: the pipe spans the west street overhead, with no post on its paving and a 4-high bay's room under it."""
        sx0, sz0, sx1, sz1 = town.WEST_STREET
        cells = town.pipe_cells(town.PIPE_RUN)
        crossing = [(x, y, z) for x, y, z in cells if sx0 <= x <= sx1 and sz0 <= z <= sz1]
        self.assertEqual(len(crossing), sx1 - sx0 + 1, "the pipe does not cross the west street once, straight across")
        for x, y, z in crossing:
            self.assertEqual(y, town.PIPE_RUN_Y, f"the pipe crosses the street at {(x, y, z)}, not overhead")
            self.assertEqual(self.cells[(x, 0, z)][0], "deepcharter:concrete_footing", f"{(x, z)} is not the street's paving")
            for h in range(1, town.PIPE_RUN_Y):
                self.assertTrue(self.free(x, h, z), f"{(x, h, z)} under the pipe is not open")
        self.assertGreaterEqual(town.PIPE_RUN_Y - 1, 4, "a 4-high bay does not fit under the pipe")
        for x, z in town.PIPE_POSTS:
            self.assertFalse(sx0 <= x <= sx1 and sz0 <= z <= sz1, f"a post at {(x, z)} stands on the west street")
            self.assertFalse(town.WEST_ROAD[0] <= x <= town.WEST_ROAD[2] and town.WEST_ROAD[1] <= z <= town.WEST_ROAD[3],
                             f"a post at {(x, z)} stands on the road")

    def test_every_post_carries_the_pipe_on_steel_from_its_footing(self):
        """#1938: each post is steel from the ground row to the pipe, on a concrete footing, or on the square's hazard band where it
        stands on the square, and the pipe runs over it."""
        cells = set(town.pipe_cells(town.PIPE_RUN))
        for x, z in town.PIPE_POSTS:
            with self.subTest(post=(x, z)):
                for y in range(1, town.PIPE_RUN_Y):
                    self.assertEqual(self.cells.get((x, y, z)), town.state("steel_beam", axis="y"), f"no steel at {(x, y, z)}")
                footing = "deepcharter:hazard_band" if town.on_square(x, z) else "deepcharter:concrete_footing"
                self.assertEqual(self.cells[(x, 0, z)][0], footing, f"the post at {(x, z)} stands on the wrong block")
                self.assertIn((x, town.PIPE_RUN_Y, z), cells, f"the post at {(x, z)} carries no pipe")

    def test_no_service_terminal_stands_on_a_street_the_road_or_the_square(self):
        """#1908: the old apron stood its processor in the square, in the walk to the north terminals. Each service terminal now
        stands on the apron's own footing, off every street, the road and the square."""
        for name in ("fuel_pump", "ore_processor", "repair_station"):
            with self.subTest(terminal=name):
                (x, y, z), _ = town.TERMINALS[name]
                self.assertEqual(self.owner(x, 0, z), ["apron"])
                self.assertFalse(-10 <= x <= 10 and -10 <= z <= 10, "on the square")

    def test_the_apron_gave_its_corner_of_the_square_back(self):
        square = dict(self.built.pieces)["square"]
        for x in range(-9, -4):
            for z in range(-8, -4):
                self.assertEqual(self.cells[(x, 0, z)], square.blocks[(x, 0, z)], f"{(x, z)} is not the square's paving")
                self.assertTrue(self.free(x, 1, z), f"{(x, 1, z)} is not open")

    def test_a_pod_drives_on_paving_from_the_gate_to_the_square(self):
        """#1908: from the road's middle at the pad's west edge, paved cells with a pod's height of air over them join the square."""
        x0, z0, x1, z1 = town.WEST_ROAD
        start = (x0, (z0 + z1) // 2)
        paved = {(x, z) for (x, y, z) in self.cells if y == 0 and all(self.free(x, h, z) for h in (1, 2, 3))}
        seen, frontier = {start}, [start]
        while frontier:
            x, z = frontier.pop()
            for dx, dz in FACING.values():
                near = (x + dx, z + dz)
                if near in paved and near not in seen:
                    seen.add(near)
                    frontier.append(near)
        self.assertIn(start, paved)
        self.assertTrue(any(-10 <= x <= 10 and -10 <= z <= 10 for x, z in seen), "the road does not reach the square")

    def test_the_road_leaves_the_pad_from_the_west_road_and_fades_out_within_its_length(self):
        """The layout's road (ColonyBuilder lays it past the pad) starts at the pad's edge across the west road's width, and its
        bands run full, cracked, scattered, then out, by about 100 blocks (the user's pick, 2026-12-05)."""
        (road,) = town.ROADS
        x0, z0, x1, z1 = town.WEST_ROAD
        self.assertEqual(road["out"], "west")
        self.assertEqual(x0, -town.PAD_HALF, "the west road stops short of the pad's edge")
        self.assertEqual((road["low"], road["high"]), (z0, z1))
        self.assertTrue(0 < road["full"] < road["cracked"] < road["scattered"] < road["length"] <= 100, road)
        self.assertEqual(road["full"], 16)
        # A lamp on the pad's edge north of the road; south of it the gate's own (#2253), and the old street lamp there is
        # retired, still switched in a colony that has it.
        self.assertEqual(self.cells[(x0, 1, z0 - 1)][0], "deepcharter:company_lamp", "no gate lamp north of the road")
        self.assertNotIn((x0, 1, z1 + 1), self.cells)
        layout = json.loads(LAYOUT.read_text())
        self.assertEqual(layout["power"]["retired_lights"], [{"at": [x0, 1, z1 + 1], "block": "deepcharter:company_lamp"}])
        self.assertEqual(layout["roads"], town.ROADS)

    def test_the_dig_yard_is_bare_regolith_marked_by_a_hazard_band_beside_the_apron_and_the_road(self):
        """#1908: nothing is built in the dig yard, so its ground is the pad's diggable regolith, clear of the Conduit's undiggable
        casing. A hazard band edges its three open sides (the fourth is the pad's edge) with a lamp on each of the band's corners,
        the band on its south side runs along the road, and the apron is beside it."""
        x0, z0, x1, z1 = town.DIG_YARD
        self.assertEqual((x1 - x0 + 1, z1 - z0 + 1), (14, 18))
        self.assertEqual(x0, -town.PAD_HALF, "the dig yard's open west side is not the pad's edge")
        for (x, y, z), s in self.cells.items():
            if x0 <= x <= x1 and z0 <= z <= z1:
                self.fail(f"{s[0]} at {(x, y, z)} in the dig yard")
        band = [(x, z) for x in range(x0, x1 + 2) for z in range(z0 - 1, z1 + 2) if x == x1 + 1 or z in (z0 - 1, z1 + 1)]
        for x, z in band:
            self.assertEqual(self.cells.get((x, 0, z), ("none",))[0], "deepcharter:hazard_band", f"no hazard band at {(x, z)}")
        for x, z in ((x0, z0 - 1), (x1 + 1, z0 - 1), (x0, z1 + 1), (x1 + 1, z1 + 1)):
            self.assertEqual(self.cells.get((x, 1, z), ("none",))[0], "deepcharter:company_lamp", f"no lamp on the band's corner {(x, z)}")
        cx0, cz0, cx1, cz1 = town.CONDUIT
        self.assertTrue(x1 < cx0 or x0 > cx1 or z1 < cz0 or z0 > cz1, "the dig yard holds the Conduit")
        self.assertEqual(z1 + 2, town.WEST_ROAD[1], "the road does not run along the dig yard's band")
        self.assertLessEqual(town.APRON[0] - x1, 4, "the dig yard is not beside the apron")
        layout = json.loads(LAYOUT.read_text())
        self.assertEqual(layout["dig_yard"], {"from": [x0, z0], "to": [x1, z1]})

    def test_the_four_notes_lie_at_their_buildings(self):
        notes = {int(s[1]["note"]): pos for pos, s in self.cells.items() if s[0] == "deepcharter:note"}
        self.assertEqual(set(notes), {1, 2, 3, 4})
        near = {1: "personnel_office", 2: "pay_office", 3: "chapel_candle", 4: "continuity_office"}
        for number, anchor in near.items():
            ax, _, az = town.ANCHORS[anchor]
            x, _, z = notes[number]
            self.assertLessEqual(math.hypot(x - ax, z - az), 6, f"N0{number} is too far from the {anchor}")

    def test_the_bar_faces_the_square_across_a_street(self):
        bar = next(d for d in self.built.doors if d.building == "the Lamp and Pick")
        x, y, z = bar.outside
        # Straight out from its door: the street, and the square's own south edge 3 blocks on, with nothing between.
        for step in range(1, 4):
            self.assertTrue(self.free(x, 1, z - step) and self.free(x, 2, z - step))
        self.assertEqual(self.cells[(x, 0, z - 3)][0], "deepcharter:hazard_band", "the square's south edge is not 3 blocks from the bar")

    def test_the_statue_stands_at_ten_blocks_without_his_hands(self):
        (name, plinth_top, scale, height), = statues()
        self.assertAlmostEqual(height, 10, places=6)
        self.assertEqual(plinth_top, town.PLINTH_TOP)
        self.assertEqual(town.ANCHORS["statue"], (0, town.PLINTH_TOP + 1, 0))
        body = [d for _, piece in self.built.pieces for d in piece.displays if d["nbt"]["block_state"].get("properties", {}).get("piece") == name]
        hands = [d for _, piece in self.built.later for d in piece.displays]
        self.assertEqual(len(body), 1)
        self.assertEqual([d["nbt"]["block_state"]["properties"]["piece"] for d in hands], [name + "_hands"])
        self.assertEqual(hands[0]["at"], body[0]["at"])
        self.assertEqual(hands[0]["nbt"]["transformation"], body[0]["nbt"]["transformation"])

    def test_the_plinth_has_a_plate_where_the_game_keeps_the_state_of_the_hands(self):
        """FounderStatue keeps the state of the Host's hands in a block 3 under his feet: the plinth must have a plate there."""
        ax, ay, az = town.ANCHORS["statue"]
        self.assertEqual(self.cells[(ax, ay - 3, az)][0], "deepcharter:riveted_plate_red")

    def test_the_anchors_are_the_ones_the_game_names(self):
        names = re.findall(r"^ {4}([A-Z_]+)[,;]", (JAVA / "ColonyAnchor.java").read_text(), re.MULTILINE)
        self.assertEqual(sorted(n.lower() for n in names), sorted(town.ANCHORS))


if __name__ == "__main__":
    unittest.main()
