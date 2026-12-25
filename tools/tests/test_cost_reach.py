"""tools/cost_reach.py: which bands a change reaches, and that it is never too few (#2451, ADR 0124).

The proof against the running game is CostReachTest, over src/gametest/resources/cost-reach.tsv; the first test here
holds that file equal to the tool. The rest are the rules on a small tree in a real git repo: each kind of reference is
followed, and each doubt reaches every band.
"""

import contextlib
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import cost_reach as c  # noqa: E402
from git_env import clean_env  # noqa: E402

MAIN = "src/main/resources/data"
GAMETEST = "src/gametest/resources/data"
GEN = f"{MAIN}/deepcharter/worldgen"
JAVA = "src/main/java/io/github/pkeppeler/deepcharter"
ALL = {"campaign_surface", "campaign_layer_1", "campaign_layer_2"}
L1 = {"campaign_layer_1"}


def bands_source(**extra):
    return {
        "type": "deepcharter:bands",
        "surface_min_y": 0,
        "surface": {"biomes": [{"biome": "deepcharter:plains"}]},
        "layers": [
            {"min_y": -64, "height": 64, "biomes": ["deepcharter:one"]},
            {"min_y": -128, "height": 64, "biomes": ["deepcharter:two"], "floor_crust": "normal"},
        ],
        "unbuilt": "deepcharter:unbuilt",
        **extra,
    }


def fixture():
    """A world of a surface and two layers; everything in layer 1 hangs off biome `one`."""
    files = {
        c.COST_TEST: "".join(
            f'            new Window(CampaignBands.X, "{w}", "{w}_floor"),\n' for w in sorted(ALL)
        ),
        c.STEPS: "# step\tindex\tfeature\n1\t0\tdeepcharter:ores\n6\t0\tdeepcharter:growth\n",
        c.PRESET: {
            "dimensions": {
                f"deepcharter:{w}{floor}": {"$from": "minecraft:overworld", "type": f"deepcharter:{w}{floor}"}
                for w in ALL
                for floor in ("", "_floor")
            }
        },
        f"{MAIN}/minecraft/dimension/overworld.json": {
            "type": "minecraft:overworld",
            "generator": {"type": "minecraft:noise", "biome_source": bands_source(), "settings": "deepcharter:campaign"},
        },
        f"{GEN}/noise_settings/campaign.json": {"noise_router": {"final": "deepcharter:caves"}},
        f"{GEN}/density_function/caves.json": {"type": "minecraft:noise", "noise": "deepcharter:growth"},
        f"{GEN}/noise/growth.json": {"amplitudes": [1.0]},
        f"{GEN}/biome/plains.json": {"features": [["deepcharter:growth"]]},
        f"{GEN}/biome/one.json": {"features": [["deepcharter:ores"]], "carvers": ["deepcharter:ravine"]},
        f"{GEN}/biome/two.json": {"features": ["#deepcharter:deep"]},
        f"{GEN}/biome/unbuilt.json": {"features": []},
        f"{GEN}/placed_feature/ores.json": {"feature": "deepcharter:ore", "placement": []},
        f"{GEN}/placed_feature/growth.json": {"feature": "deepcharter:growth"},
        f"{GEN}/feature/ore.json": {"to_place": "deepcharter:rock", "other": {"deepcharter:keyed": 1}},
        f"{GEN}/feature/growth.json": {"type": "minecraft:tree"},
        f"{GEN}/feature/keyed.json": {"type": "deepcharter:x"},
        f"{GEN}/feature/orphan.json": {"type": "deepcharter:x"},
        f"{GEN}/feature/deep.json": {"type": "deepcharter:x"},
        f"{GEN}/block_state_provider/rock.json": {"type": "minecraft:simple"},
        f"{GEN}/carver/ravine.json": {"type": "minecraft:canyon"},
        f"{MAIN}/deepcharter/tags/worldgen/placed_feature/deep.json": {"values": ["deepcharter:deep"]},
        f"{MAIN}/deepcharter/tags/block/soft.json": {"values": ["minecraft:dirt"]},
        f"{MAIN}/deepcharter/loot_table/crate.json": {"pools": []},
        f"{JAVA}/layer/gen/FloodFeature.java": "class FloodFeature {}\n",
        f"{JAVA}/pod/Pod.java": "class Pod {}\n",
    }
    rows = {"campaign_surface": (0, 128), "campaign_layer_1": (-64, 64), "campaign_layer_2": (-128, 64)}
    for world, (low, height) in rows.items():
        files[f"{GAMETEST}/deepcharter/dimension_type/{world}.json"] = {"min_y": low, "height": height}
        files[f"{GAMETEST}/deepcharter/dimension_type/{world}_floor.json"] = {"min_y": low, "height": 16}
    return files


class Files:
    """A tree in memory, for the rules; test_covers_names_the_bands_a_line_left_out reads real commits."""

    def __init__(self, files):
        self.entries = {path: v if isinstance(v, str) else json.dumps(v) for path, v in files.items()}

    def preload(self, paths):
        pass

    def read(self, path):
        return self.entries[path]


class ReachTest(unittest.TestCase):
    def setUp(self):
        self.base_files = fixture()

    @staticmethod
    def git(*args):
        config = ("-c", "user.name=t", "-c", "user.email=t@example.com")
        return subprocess.run(["git", *config, *args], capture_output=True, text=True, check=True).stdout.strip()

    def commit(self, files):
        for path, text in Files(files).entries.items():
            Path(path).parent.mkdir(parents=True, exist_ok=True)
            Path(path).write_text(text, encoding="utf-8")
        self.git("add", "-A")
        self.git("commit", "-q", "--allow-empty", "-m", "x")
        return self.git("rev-parse", "HEAD")

    def reach(self, change, drop=(), base=None):
        """The reach of a change to the fixture: files set to new values, and files dropped."""
        base = self.base_files if base is None else base
        return c.reach(Files(base), Files({**{p: v for p, v in base.items() if p not in drop}, **change}))

    def reached(self, change, drop=(), base=None):
        return {window for window, (is_reached, _) in self.reach(change, drop, base).items() if is_reached}

    def every(self, why, change, drop=(), base=None):
        found = self.reach(change, drop, base)
        self.assertEqual({w for w, (is_reached, _) in found.items() if is_reached}, ALL)
        self.assertIn(why, found["campaign_layer_2"][1])

    def test_each_kind_of_reference_is_followed_to_its_band_alone(self):
        for path in (
            "biome/one", "placed_feature/ores", "feature/ore", "block_state_provider/rock", "carver/ravine", "feature/keyed",
        ):
            with self.subTest(path):
                self.assertEqual(self.reached({f"{GEN}/{path}.json": {"changed": 1}}), L1)
        self.assertEqual(self.reached({f"{GEN}/feature/growth.json": {"changed": 1}}), {"campaign_surface"})

    def test_a_tag_of_features_is_followed(self):
        self.assertEqual(self.reached({f"{GEN}/feature/deep.json": {"changed": 1}}), {"campaign_layer_2"})

    def test_what_the_one_generator_reads_reaches_every_window(self):
        for path in ("noise_settings/campaign", "density_function/caves", "noise/growth"):
            with self.subTest(path):
                self.assertEqual(self.reached({f"{GEN}/{path}.json": {"changed": 1}}), ALL)

    def test_a_noise_field_does_not_reach_a_feature_of_the_same_id_but_an_unknown_field_does(self):
        # The density function names the noise `growth`; the placed feature `growth` stays the surface's.
        path = f"{GEN}/placed_feature/growth.json"
        self.assertEqual(self.reached({path: {"changed": 1}}), {"campaign_surface"})
        base = {**self.base_files, f"{GEN}/density_function/caves.json": {"argument": "deepcharter:growth"}}
        self.assertEqual(self.reached({path: {"changed": 1}}, base=base), ALL)
        # With no noise of that id, a `noise` field is followed like any other.
        base = {**self.base_files}
        del base[f"{GEN}/noise/growth.json"]
        self.assertEqual(self.reached({path: {"changed": 1}}, base=base), ALL)

    def test_a_structure_set_and_what_hangs_off_it_reach_every_window(self):
        base = {
            **self.base_files,
            f"{GEN}/structure_set/halls.json": {"structures": [{"structure": "deepcharter:hall"}]},
            f"{GEN}/structure/hall.json": {"start_pool": "deepcharter:hall_rooms", "biomes": []},
            f"{GEN}/template_pool/hall_rooms.json": {"processors": "deepcharter:worn"},
            f"{GEN}/processor_list/worn.json": {"processors": []},
        }
        self.assertEqual(self.reached({f"{GEN}/processor_list/worn.json": {"changed": 1}}, base=base), ALL)

    def test_a_vanilla_file_of_ours_is_followed_for_every_window(self):
        base = {
            **self.base_files,
            f"{MAIN}/minecraft/worldgen/density_function/depth.json": {"argument": "deepcharter:orphan"},
        }
        self.assertEqual(self.reached({f"{GEN}/feature/orphan.json": {"changed": 1}}, base=base), ALL)

    def test_an_added_file_is_placed_by_the_branch_and_a_dropped_one_by_the_base(self):
        added = {
            f"{GEN}/biome/one.json": {"features": [["deepcharter:ores", "deepcharter:more"]]},
            f"{GEN}/placed_feature/more.json": {"feature": "deepcharter:ore"},
        }
        self.assertEqual(self.reached(added), L1)
        dropped = {f"{GEN}/biome/one.json": {"features": [[]], "carvers": []}}
        self.assertEqual(self.reached(dropped, drop=[f"{GEN}/carver/ravine.json"]), L1)

    def test_a_file_only_the_base_refers_to_counts(self):
        # The branch takes the carver out of biome two and changes the carver, which only layer 1 names now.
        base = {**self.base_files, f"{GEN}/biome/two.json": {"carvers": ["deepcharter:ravine"]}}
        change = {f"{GEN}/carver/ravine.json": {"changed": 1}, f"{GEN}/biome/two.json": {"carvers": []}}
        self.assertEqual(self.reached(change, base=base), {"campaign_layer_1", "campaign_layer_2"})

    def test_a_renamed_file_is_both_of_its_names(self):
        old = f"{GEN}/carver/ravine.json"
        moved = {
            f"{GEN}/carver/gully.json": self.base_files[old],
            f"{GEN}/biome/one.json": {"features": [["deepcharter:ores"]], "carvers": ["deepcharter:gully"]},
        }
        self.assertEqual(self.reached(moved, drop=[old]), L1)
        # Renamed and named by nothing: not placed.
        self.every("no window's world", {f"{GEN}/carver/gully.json": self.base_files[old]}, drop=[old])

    def test_two_bands_changed_are_both_reached_and_the_third_says_why_not(self):
        found = self.reach({f"{GEN}/feature/ore.json": {"a": 1}, f"{GEN}/biome/two.json": {"features": []}})
        self.assertEqual([found[w][0] for w in sorted(ALL)], [True, True, False])
        self.assertIn("none of the 2 changed generation files", found["campaign_surface"][1])
        self.assertIn(
            "worldgen/feature/ore.json <- deepcharter/worldgen/placed_feature/ores.json"
            " <- deepcharter/worldgen/biome/one.json <- the biomes of rows -64 to -1",
            found["campaign_layer_1"][1],
        )

    def test_code_and_what_the_walk_cannot_place_reach_every_band(self):
        layer1 = {f"{GEN}/feature/ore.json": {"changed": 1}}
        for path, why in {
            f"{JAVA}/layer/gen/FloodFeature.java": "code that generation runs",
            f"{JAVA}/pod/mixin/PodMixin.java": "a mixin",
            "src/main/resources/deepcharter.layer.mixins.json": "names the mixins",
            "gradle/libs.versions.toml": "versions",
            "build.gradle.kts": "the build",
            c.COST_TEST: "does the measuring",
            f"{GEN}/feature/orphan.json": "no window's world",
            f"{GEN}/new_registry/thing.json": "no window's world",
            f"{MAIN}/deepcharter/tags/block/soft.json": "a tag",
            f"{MAIN}/deepcharter/tags/fluid/wet.json": "a tag",
            f"{MAIN}/deepcharter/new_folder/thing.json": "does not know",
            f"{MAIN}/deepcharter/structure/hall/room.nbt": "no JSON",
            f"{MAIN}/minecraft/worldgen/noise/offset.json": "a vanilla file",
            f"{MAIN}/deepcharter/dimension_type/layer_1.json": "no window's world",
        }.items():
            with self.subTest(path):
                text = self.base_files.get(path, "") + "// more\n" if path == c.COST_TEST else "{}"
                self.every(why, {**layer1, path: text})

    def test_what_no_chunk_reads_reaches_nothing_beside_a_band(self):
        layer1 = {f"{GEN}/feature/ore.json": {"changed": 1}}
        for path in (
            f"{JAVA}/pod/Pod.java", "docs/x.md", "src/lang/en_us/pod.json", "gradle/server-test-weights.txt",
            f"{MAIN}/deepcharter/loot_table/crate.json", f"{MAIN}/deepcharter/tags/item/ores.json",
            f"{MAIN}/deepcharter/structure/colony/gate.nbt", "src/gametest/java/x/PodTest.java",
        ):
            with self.subTest(path):
                self.assertEqual(self.reached({**layer1, path: "{}"}), L1)

    def test_a_change_that_generates_nothing_is_measured_whole(self):
        self.every("nothing narrows it", {"docs/x.md": "x"})

    def test_a_tree_that_cannot_be_read_reaches_every_band(self):
        self.every("is no JSON", {f"{GEN}/feature/ore.json": "{"})
        broken = {**self.base_files, f"{GEN}/feature/ore.json": "{"}
        self.every("is no JSON", {f"{GEN}/feature/ore.json": {}}, base=broken)
        self.every("cannot be read", {}, drop=[c.PRESET])
        self.every("cannot be read", {}, drop=[f"{GAMETEST}/deepcharter/dimension_type/campaign_layer_2.json"])
        self.every("cannot be read", {c.PRESET: {"dimensions": {}}})

    def test_a_biome_source_it_does_not_know_whole_keeps_every_biome(self):
        dimension = f"{MAIN}/minecraft/dimension/overworld.json"
        layers = bands_source()["layers"]
        for source in (
            {"type": "deepcharter:zones", "biomes": ["deepcharter:one", "deepcharter:two", "deepcharter:plains"]},
            bands_source(blend="deepcharter:two"),
            bands_source(layers=[{**layers[0], "accent": "deepcharter:two"}, layers[1]]),
            bands_source(layers=[{**layers[0], "min_y": -62, "height": 62}, layers[1]]),
        ):
            with self.subTest(source):
                base = {**self.base_files, dimension: {"type": "x:y", "generator": {"biome_source": source}}}
                self.assertEqual(self.reached({f"{GEN}/feature/ore.json": {"changed": 1}}, base=base), ALL)

    def test_the_unbuilt_biome_counts_for_a_window_with_rows_of_none(self):
        source = bands_source(layers=bands_source()["layers"][:1])
        dimension = {"type": "x:y", "generator": {"biome_source": source}}
        base = {**self.base_files, f"{MAIN}/minecraft/dimension/overworld.json": dimension}
        self.assertEqual(self.reached({f"{GEN}/biome/unbuilt.json": {"a": 1}}, base=base), {"campaign_layer_2"})

    def test_a_feature_that_moves_in_its_step_reaches_every_band_and_a_new_line_does_not(self):
        ore = {f"{GEN}/feature/ore.json": {"changed": 1}}
        steps = self.base_files[c.STEPS]
        self.assertEqual(self.reached({**ore, c.STEPS: steps + "10\t0\tdeepcharter:more\n"}), L1)
        self.every("reseeds", {**ore, c.STEPS: steps.replace("6\t0", "6\t1")})

    def test_a_window_only_the_branch_has_is_reached_with_the_measuring(self):
        more = self.base_files[c.COST_TEST] + '            new Window(X, "campaign_layer_3", "campaign_layer_3_floor"));\n'
        self.assertEqual(self.reached({c.COST_TEST: more}), {*ALL, "campaign_layer_3"})

    def test_covers_names_the_bands_a_line_left_out(self):
        repo = self.enterContext(tempfile.TemporaryDirectory())
        self.enterContext(contextlib.chdir(repo))
        # The tool under test runs git too, so the whole environment is scrubbed, not one call's.
        self.enterContext(mock.patch.dict(os.environ, clean_env(Path(repo)), clear=True))
        self.git("init", "-q")
        old = self.commit(self.base_files)
        new = self.commit({**self.base_files, f"{GEN}/feature/ore.json": {"changed": 1}})
        for named, status, text in (("layer_1", 0, ""), ("surface layer_1", 0, ""), ("surface", 1, "layer_1 (")):
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(c.main(["x", "--covers", named, old, new]), status)
            self.assertTrue(out.getvalue().startswith(text) and bool(out.getvalue()) == bool(text), out.getvalue())
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(c.main(["x", "--covers", "layer_1", old, "nowhere"]), 2)
            self.assertEqual(c.main(["x", old]), 2)


class ThisTreeTest(unittest.TestCase):
    def test_the_committed_table_is_the_tools(self):
        committed = (c.ROOT / "src/gametest/resources/cost-reach.tsv").read_text(encoding="utf-8")
        self.assertEqual(
            committed.splitlines(),
            c.table(c.FolderTree(c.ROOT)).splitlines(),
            "run tools/py tools/cost_reach.py --table > src/gametest/resources/cost-reach.tsv and commit it",
        )

    def test_no_window_is_wide_and_each_layer_has_files_of_its_own(self):
        bands = [line.split("\t")[1] for line in c.table(c.FolderTree(c.ROOT)).splitlines() if "\t" in line]
        for band in ("surface", "layer_1", "layer_2", "layer_3", "layer_4"):
            self.assertIn(band, bands)

    def test_generation_code_looks_up_no_worldgen_entry_but_the_campaigns_settings(self):
        # A registry entry Java asks for by name is in no file the walk reads. StrataPrefill's is the generator's own
        # settings, which every window holds. Another needs a root of its own in cost_reach.Walk before it goes here.
        lookup = re.compile(r"ResourceKey\.create\(\s*Registries\.(\w+)")
        named = set()
        globs = c.cost_globs()
        for file in (c.ROOT / "src/main/java").rglob("*.java"):
            path = file.relative_to(c.ROOT).as_posix()
            if c.is_listed(path, globs):
                named.update((file.name, registry) for registry in lookup.findall(file.read_text(encoding="utf-8")))
        self.assertEqual(
            named,
            {
                ("StrataPrefill.java", "NOISE_SETTINGS"),
                ("LayerChain.java", "DIMENSION"),
                ("LayerChain.java", "DIMENSION_TYPE"),
                # A wreck's crates are given the name of their loot; nothing is rolled while a chunk generates.
                ("ProspectorWrecks.java", "LOOT_TABLE"),
            },
        )


if __name__ == "__main__":
    unittest.main()
