"""Tests tools/textures/containers.py: the committed container screens are what it draws, and every slot well sits where vanilla's
screens draw an item, so nothing moves under the restyle (#1421, #1835, #1837, #1838)."""
import sys
import unittest
from pathlib import Path

TEXTURES = Path(__file__).resolve().parent.parent / "textures"
sys.path.insert(0, str(TEXTURES.parent))
sys.path.insert(0, str(TEXTURES))

import containers  # noqa: E402
import pngio  # noqa: E402


def screen(name: str):
    return containers.screen_panel(containers.SCREENS[name])


# The size vanilla 26.3 reads each output at, by its path under textures/gui/: a sheet is 256 x 256, and a sprite is read at its
# own size, so a sprite drawn any other size is stretched or cut.
VANILLA_SIZES = {
    "container/": (256, 256),
    **{f"sprites/container/{name}/lit_progress.png": (14, 14) for name in containers.FURNACES},
    **{f"sprites/container/{name}/burn_progress.png": (24, 16) for name in containers.FURNACES},
    "sprites/container/slot/": (16, 16),
    "sprites/container/anvil/text_field": (110, 16),
    "sprites/container/anvil/error.png": (28, 21),
    "sprites/container/smithing/error.png": (28, 21),
    "sprites/container/creative_inventory/tab_": (26, 32),
    "sprites/container/creative_inventory/scroller": (12, 15),
}


class ContainersTest(unittest.TestCase):
    def test_the_committed_screens_are_what_the_tool_draws(self):
        for path, canvas in containers.outputs().items():
            with self.subTest(path=path.name):
                self.assertFalse(pngio.stale(path, pngio.encode(canvas.to_rgba())),
                                 f"{path} is out of date: run tools/py tools/textures/containers.py")

    def test_each_slot_is_a_dark_cornered_well_at_vanillas_place(self):
        """Vanilla draws an item at a slot's corner plus one: the furnace's (56, 17), (56, 53) and (116, 35), which the smoker and
        blast furnace share, the chest's rows from (8, 18), and the player's rows from (8, 84) in the furnaces and (8, 140) in the
        chest sheet."""
        furnaces = [containers.furnace_panel(seed) for seed in containers.FURNACES.values()]
        chest = screen("generic_54")
        dark = containers.C["steel.1"]
        well = containers.C["steel.4"]
        expected = [(furnace, x, y) for furnace in furnaces for x, y in ((55, 16), (55, 52), (111, 30))]
        for column in range(9):
            x = 7 + 18 * column
            expected += [(furnace, x, y) for furnace in furnaces for y in (83, 101, 119, 141)]
            expected += [(chest, x, 17 + 18 * row) for row in range(6)]
            expected += [(chest, x, y) for y in (139, 157, 175, 197)]
        for canvas, x, y in expected:
            with self.subTest(x=x, y=y):
                self.assertEqual(dark, canvas.get(x, y))
                self.assertEqual(well, canvas.get(x + 1, y + 1))

    def test_the_other_screens_wells_sit_at_vanillas_slots(self):
        """The corners vanilla 26.3's own textures put their slots at: the inventory's armour, offhand, 2x2 grid, result and
        rows; the hopper's row of five; the dispenser's 3x3; the shulker box's three rows; the creative tabs' grids from x = 8.
        The crafting table's 3x3 from (29, 16) and its 26-wide result well at (119, 30), the smithing table's template, base,
        addition and result, and the anvil's two inputs and result. They are a copy measured from the 26.3 client jar, pinned
        here: a Minecraft update must measure them again."""
        player = [(7, y) for y in (83, 101, 119, 141)]
        # Each screen's single slots, then the first slot of each row of nine, whose other eight follow 18 apart.
        expected = {
            "inventory": ([(7, 7), (7, 25), (7, 43), (7, 61), (76, 61), (97, 17), (115, 17), (97, 35), (115, 35), (153, 27)],
                          player),
            "hopper": ([(43 + 18 * c, 19) for c in range(5)], [(7, y) for y in (50, 68, 86, 108)]),
            "dispenser": ([(61 + 18 * c, 16 + 18 * r) for r in range(3) for c in range(3)], player),
            "shulker": ([], [(7, 17 + 18 * r) for r in range(3)] + player),
            "items": ([], [(8, y) for y in (17, 35, 53, 71, 89, 111)]),
            "inventory tab": ([(53, 5), (107, 5), (53, 32), (107, 32), (34, 19)], [(8, y) for y in (53, 71, 89, 111)]),
        }
        expected |= {
            "crafting table": ([(29 + 18 * c, 16 + 18 * r) for r in range(3) for c in range(3)] + [(119, 30)], player),
            "smithing": ([(7, 47), (25, 47), (43, 47), (97, 47)], player),
            "anvil": ([(26, 46), (75, 46), (133, 46)], player),
        }
        canvases = {"crafting table": screen("crafting_table"), "smithing": screen("smithing"), "anvil": screen("anvil"),
                    "inventory": screen("inventory"), "hopper": screen("hopper"),
                    "dispenser": screen("dispenser"), "shulker": screen("shulker_box"),
                    "items": screen("creative_inventory/tab_items"), "inventory tab": screen("creative_inventory/tab_inventory")}
        dark = containers.C["steel.1"]
        well = containers.C["steel.4"]
        for name, (singles, rows) in expected.items():
            canvas = canvases[name]
            for x, y in [*singles, *((x + 18 * c, y) for x, y in rows for c in range(9))]:
                with self.subTest(screen=name, x=x, y=y):
                    self.assertEqual(dark, canvas.get(x, y))
                    self.assertEqual(well, canvas.get(x + 1, y + 1))

    def test_the_players_window_is_dark_where_vanilla_draws_the_figure(self):
        """InventoryScreen draws the player from (26, 8) to (75, 78); the creative inventory tab from (73, 6) to (105, 49)."""
        for canvas, (x0, y0, x1, y1) in ((screen("inventory"), (26, 8, 75, 78)),
                                          (screen("creative_inventory/tab_inventory"), (73, 6, 105, 49))):
            self.assertEqual({containers.C["steel.2"]}, {canvas.get(x, y) for x in range(x0, x1) for y in range(y0, y1)})

    def test_the_search_box_is_dark_under_vanillas_white_text(self):
        canvas = screen("creative_inventory/tab_item_search")
        self.assertEqual({containers.C["steel.2"]}, {canvas.get(x, y) for x in range(81, 169) for y in range(5, 15)})

    def test_a_selected_tab_opens_into_the_panel(self):
        """The rows a selected tab lays over the panel's frame are face, not frame, between its walls, so the tab and the panel read
        as one; an unselected tab is framed all round."""
        enamel = {containers.C["enamel.2"], containers.C["enamel.1"]}
        for column in range(containers.TAB_COLUMNS):
            for top in (True, False):
                with self.subTest(column=column, top=top):
                    selected = containers.tab(top, True, column)
                    joined = range(28, 32) if top else range(0, 4)
                    self.assertTrue({selected.get(x, y) for x in range(4, 22) for y in joined} <= enamel)
                    unselected = containers.tab(top, False, column)
                    self.assertEqual(containers.C["steel.0"], unselected.get(12, 2 if top else 29))

    def test_the_slot_hints_are_light_outlines(self):
        """Vanilla draws its hints in dark grey for grey wells; on the steel wells they are light steel, 16 x 16."""
        for name in containers.SLOT_HINTS:
            with self.subTest(hint=name):
                hint = containers.slot_hint(name)
                colours = {hint.get(x, y) for x in range(16) for y in range(16)}
                self.assertEqual({(0, 0, 0, 0), containers.C["steel.6"]}, colours)

    def test_every_output_is_the_size_vanilla_reads_it_at(self):
        for path, canvas in containers.outputs().items():
            name = path.relative_to(containers.GUI).as_posix()
            sizes = [size for prefix, size in VANILLA_SIZES.items() if name.startswith(prefix)]
            with self.subTest(output=name):
                self.assertEqual(1, len(sizes), "one vanilla size per output: add it to VANILLA_SIZES")
                self.assertEqual(sizes[0], (canvas.width, canvas.height))

    def test_the_crafting_arrow_points_from_the_grid_to_the_result(self):
        """Vanilla's arrow fills (135, 29) to (150, 41): the shaft starts at its left edge, the point is its right edge's middle."""
        canvas = screen("inventory")
        arrow = containers.C["steel.5"]
        self.assertEqual(arrow, canvas.get(135, 35))
        self.assertEqual(arrow, canvas.get(150, 35))
        self.assertNotEqual(arrow, canvas.get(150, 30))
        self.assertNotEqual(arrow, canvas.get(151, 35))
        self.assertEqual(arrow, canvas.get(144, 29))

    def test_the_workstations_arrows_sit_where_vanillas_did(self):
        """Vanilla's crafting_table.png draws its arrow over (90, 35) to (111, 49), smithing.png over (68, 49) to (89, 63) and
        anvil.png over (102, 48) to (123, 62), and the anvil's plus over (53, 49) to (65, 61): ours cover each middle row's ends."""
        arrow = containers.C["steel.5"]
        for name, (x0, y0, x1, y1) in {"crafting_table": (90, 35, 111, 49), "smithing": (68, 49, 89, 63),
                                       "anvil": (102, 48, 123, 62)}.items():
            canvas = screen(name)
            middle = (y0 + y1) // 2
            with self.subTest(screen=name):
                self.assertEqual(arrow, canvas.get(x0, middle))
                self.assertEqual(arrow, canvas.get(x1, middle))
                self.assertNotEqual(arrow, canvas.get(x1 + 2, middle))
        anvil = screen("anvil")
        for x, y in ((53, 55), (65, 55), (59, 49), (59, 61)):
            self.assertEqual(arrow, anvil.get(x, y))

    def test_the_name_field_is_a_dark_well_under_vanillas_white_text(self):
        """AnvilScreen draws the name field sprite at (59, 20) and the name in white: the field and the panel under it are dark."""
        x, y, w, h = containers.NAME_FIELD
        anvil = screen("anvil")
        for enabled in (True, False):
            field = containers.name_field(enabled)
            inside = {field.get(dx, dy) for dx in range(1, w - 1) for dy in range(1, h - 1)}
            self.assertEqual({containers.C["steel.2" if enabled else "steel.1"]}, inside)
        self.assertEqual({containers.C["steel.2"]}, {anvil.get(x + dx, y + dy) for dx in range(1, w - 1) for dy in range(1, h - 1)})

    def test_the_refusal_cross_leaves_the_arrow_showing(self):
        """The error sprite lies over the arrow: it is clear but for the red cross, so no grey square shows on the enamel."""
        cross = containers.refused()
        colours = {cross.get(x, y) for x in range(cross.width) for y in range(cross.height)}
        self.assertEqual({(0, 0, 0, 0), containers.C["signal.3"], containers.C["signal.2"]}, colours)

    def test_the_destroy_slot_is_a_red_well_crossed(self):
        canvas = screen("creative_inventory/tab_inventory")
        x, y = containers.DESTROY
        self.assertEqual(containers.C["steel.1"], canvas.get(x, y))
        self.assertEqual(containers.C["company.1"], canvas.get(x + 2, y + 9))
        for dx, dy in ((4, 4), (13, 13), (13, 4), (4, 13), (9, 9)):
            with self.subTest(dx=dx, dy=dy):
                self.assertEqual(containers.C["steel.0"], canvas.get(x + dx, y + dy))

    def test_the_scroller_is_ridged_and_greys_out_when_disabled(self):
        enabled, disabled = containers.scroller(True), containers.scroller(False)
        self.assertEqual(containers.C["steel.5"], enabled.get(5, 1))
        self.assertEqual(containers.C["steel.3"], enabled.get(5, 2))
        self.assertEqual(containers.C["steel.3"], disabled.get(5, 1))
        self.assertEqual(containers.C["steel.2"], disabled.get(5, 2))

    def test_the_panels_are_their_screens_size_and_clear_round_them(self):
        panels = (*((containers.furnace_panel(seed), 176, 166) for seed in containers.FURNACES.values()),
                  (screen("generic_54"), 176, 222),
                  (screen("inventory"), 176, 166), (screen("hopper"), 176, 133),
                  *((screen(name), 176, 166) for name in ("crafting_table", "smithing", "anvil")),
                  (screen("dispenser"), 176, 166), (screen("shulker_box"), 176, 166),
                  *((screen(f"creative_inventory/{kind}"), 195, 136) for kind in ("tab_items", "tab_item_search", "tab_inventory")))
        for canvas, width, height in panels:
            self.assertEqual(0, canvas.get(width, 0)[3])
            self.assertEqual(0, canvas.get(0, height)[3])
            self.assertEqual(255, canvas.get(width - 1, height - 2)[3])


if __name__ == "__main__":
    unittest.main()
