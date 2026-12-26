"""Tests tools/drifter.py (#973, #1204): the committed files are what it writes, each form is what the brief names, the
glow is sparse, and the animations are the ones the renderer asks for and move bones the model has."""
import json
import math
import re
import sys
import unittest
from dataclasses import dataclass
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import drifter  # noqa: E402
import drifter_forms.kit as kit  # noqa: E402
import libm_nudge  # noqa: E402
import pngio  # noqa: E402
from drifter_forms import chain, sac  # noqa: E402

BLOCK = 16
FORMS = tuple(drifter.FORMS)
# The share of the atlas that glows at full bright, at most: the glow is a few lights, not a sheet.
BRIGHT_SHARE = 0.12
# The most bones, cubes and faces drawn at rest a form may have, about a quarter over what each has, so that it stays cheap
# to draw: a frame pays for each face.
BUDGET = {"jellyfish": (52, 198, 585), "sac": (54, 380, 1055), "chain": (51, 80, 315)}


def bones(ident):
    return {name: bone for name, bone in form(ident)[0].bones.items()}


def form(ident):
    return drifter.form(ident)


def bell_cubes(held):
    """The bell's crown and its eight petals."""
    return [cube for name, bone in held.items() if name == "bell" or name.startswith("petal_") for cube in bone["cubes"]]


def bell_panels(held):
    """The membranes of the dome: its planes, not the lobes of its rim, which are drawn finer."""
    return [cube for cube in bell_cubes(held) if cube.size[2] == 0 and cube.density == 3.0]


def animation(ident, name):
    return json.loads(form(ident)[3])["animations"][f"animation.drifter_{ident}.{name}"]


def corners(cube):
    for dx in (0, 1):
        for dy in (0, 1):
            for dz in (0, 1):
                yield cube.world(tuple(cube.origin[i] + d * cube.size[i] for i, d in enumerate((dx, dy, dz))))


def reach(cubes, axis):
    """How far the cubes reach along an axis, from the lowest to the highest corner, once turned."""
    values = [corner[axis] for cube in cubes for corner in corners(cube)]
    return max(values) - min(values)


class CommittedFiles(unittest.TestCase):
    def test_the_committed_files_are_what_the_script_writes(self):
        for path, data in drifter.build().items():
            with self.subTest(path=path.name):
                self.assertTrue(path.exists(), f"{path} is missing: run tools/py tools/drifter.py")
                self.assertFalse(pngio.stale(path, data), f"{path} is stale: run tools/py tools/drifter.py")

    def test_the_script_writes_them_on_a_platform_that_rounds_libm_the_other_way(self):
        self.assertEqual([], libm_nudge.failed_checks("drifter.py"))

    def test_every_form_has_its_four_files(self):
        written = {path.name for path in drifter.build()}
        for ident in FORMS:
            self.assertEqual(
                {f"drifter_{ident}.geo.json", f"drifter_{ident}.animation.json", f"drifter_{ident}.png", f"drifter_{ident}_glowmask.png"},
                {name for name in written if f"drifter_{ident}." in name or f"drifter_{ident}_glowmask" in name},
            )


class Look(unittest.TestCase):
    def test_the_jellyfish_is_what_the_brief_names(self):
        held = bones("jellyfish")
        bell = bell_cubes(held)
        panels = bell_panels(held)
        self.assertAlmostEqual(1.6 * BLOCK, reach(panels, 0), delta=2.0, msg="the bell is about 1.6 blocks across")
        self.assertLess(reach(bell, 0), 1.9 * BLOCK, "with the lobes flared at its rim")
        domed = [cube for cube in bell if cube.size[1] > 0]
        self.assertAlmostEqual(1.0 * BLOCK, max(c.origin[1] + c.size[1] for c in domed) - 22.0, delta=2.0, msg="and about 1 block tall")
        self.assertEqual(6, sum(1 for name in held if name.endswith("_a") and name.startswith("tendril_")))
        self.assertEqual(30, sum(1 for name in held if name.startswith("tendril_")), "six tendrils of five segments")
        self.assertEqual(4, sum(1 for name in held if name.startswith("arm_") and name.count("_") == 1), "four oral arms")
        self.assertEqual(8, sum(1 for name in held if name.startswith("arm_")), "of two segments each")
        lobes = [cube for cube in bell if cube.density == 4.0]
        self.assertEqual(16, len(lobes), "two rings of eight lobes round the rim")
        runs = []
        for i in range(6):
            run = sum(held[f"tendril_{i}_{k}"]["cubes"][0].size[1] for k in "abcde")
            runs.append(round(run, 1))
            self.assertTrue(2.0 * BLOCK <= run <= 3.2 * BLOCK, f"tendril {i} is {run / BLOCK} blocks")
        self.assertGreaterEqual(len(set(runs)), 5, "the tendrils are of different lengths")

    def test_the_jellyfish_tendrils_taper_and_curl(self):
        held = bones("jellyfish")
        for i in range(6):
            cubes = [held[f"tendril_{i}_{k}"]["cubes"][0] for k in "abcde"]
            widths = [cube.size[0] for cube in cubes]
            self.assertEqual(sorted(widths, reverse=True), widths, f"tendril {i} thins towards its tip")
            self.assertLess(widths[-1], widths[0] * 0.5)
            first, last = (kit.unit(kit.sub(cube.world((0, cube.origin[1] + cube.size[1], 0)), cube.world((0, cube.origin[1], 0)))) for cube in (cubes[0], cubes[-1]))
            self.assertGreater(math.degrees(math.acos(max(-1.0, min(1.0, abs(sum(a * b for a, b in zip(first, last))))))), 30.0, f"tendril {i} curls")

    def test_the_jellyfish_organ_is_soft_and_small(self):
        model, _, glow, _ = form("jellyfish")
        brightest = 0
        for cube in model.bones["core"]["cubes"]:
            for face in cube.faces:
                x, y, w, h = cube.uv[face]
                brightest = max(brightest, *(glow.pixels[(j * glow.size + i) * 4 + 3] for j in range(y, y + h) for i in range(x, x + w)))
        self.assertLess(brightest, 220, "the organ is a soft glow, not a solid block of light")
        self.assertLess(reach(model.bones["core"]["cubes"], 0), 1.0 * BLOCK, "and smaller than a block across")

    def test_the_jellyfish_bell_is_a_faint_translucent_sheet(self):
        # The membrane is drawn by the glowmask, which adds light: a skin that writes depth hid the core and the
        # tendrils behind it (#1204).
        model, skin, glow, _ = form("jellyfish")
        alphas = []
        for cube in bell_panels(model.bones):
            x, y, w, h = cube.uv["north"]
            for j in range(y, y + h):
                alphas.extend(glow.pixels[(j * glow.size + i) * 4 + 3] for i in range(x, x + w))
                self.assertTrue(all(skin.pixels[(j * skin.size + i) * 4 + 3] == 0 for i in range(x, x + w)))
        mean = sum(alphas) / len(alphas) / 255
        self.assertTrue(0.15 <= mean <= 0.4, f"the bell's membrane glows at {mean:.2f}, not a faint third")

    def test_the_sac_is_what_the_brief_names(self):
        held = bones("sac")
        slabs = [cube for cube in held["bag"]["cubes"] if cube.faces[:2] == ("north", "south")]
        self.assertAlmostEqual(1.8 * BLOCK, reach(slabs, 0), delta=0.35 * BLOCK, msg="about 1.8 blocks across")
        self.assertEqual(24, len(held["gills"]["cubes"]), "a ring of gills and a shorter ring inside it")
        self.assertEqual(18, sum(1 for name in held if name.startswith("thread_")), "six threads of three segments")
        self.assertTrue(all(c.size[2] == 0 for c in held["gills"]["cubes"]), "the gills are planes")
        self.assertEqual({"lip_l", "lip_r"}, {name for name in held if name.startswith("lip_")}, "a seam that parts")

    def test_the_sac_sags_to_one_side_and_the_fringe_hangs_low(self):
        held = bones("sac")
        slabs = [cube for cube in held["bag"]["cubes"] if cube.size[1] <= 1.6]
        low, high = min(slabs, key=lambda c: c.pivot[1]), max(slabs, key=lambda c: c.pivot[1])
        shift = abs(low.pivot[0] - high.pivot[0])
        self.assertGreater(shift, 4.0, "the bottom of the bag hangs off the line of its top")
        floor = min(c.origin[1] for c in held["bag"]["cubes"])
        hang = max(floor - min(c.origin[1] for name, b in held.items() if name.startswith("thread_") for c in b["cubes"]), 0)
        self.assertGreater(hang, 1.4 * BLOCK, "the threads hang well below the body")

    def test_the_sac_pulses_unevenly(self):
        beat = json.loads(form("sac")[3])["animations"]["animation.drifter_sac.idle"]["bones"]["body"]["scale"]
        axes = list(zip(*beat.values()))
        self.assertNotEqual(axes[0], axes[1], "the body does not swell the same way along every axis")
        self.assertNotEqual(axes[0], axes[2])

    def test_the_chain_is_what_the_brief_names(self):
        held = bones("chain")
        self.assertEqual(8, sum(1 for name in held if name.startswith("bulb_")))
        centres = [chain_centre(i) for i in range(8)]
        along = sum(math.dist(a, b) for a, b in zip(centres, centres[1:]))
        self.assertAlmostEqual(3.5 * BLOCK, along, delta=0.5 * BLOCK, msg="about 3.5 blocks long")
        radii = [drifter.chain.radius(i) for i in range(8)]
        self.assertEqual(sorted(radii, reverse=True), radii, "the links taper towards the tail")
        self.assertLess(radii[-1], radii[0] / 2.5)
        self.assertEqual(2, sum(1 for name in held if name.startswith("feeler_") and name.endswith("_a")), "two hooked feelers")
        self.assertTrue(any(cube.faces[0] == "up" and cube.size[1] == 0 for cube in held["link_0"]["cubes"]), "a maw on the head")

    def test_the_chains_halos_do_not_wash_out_its_links(self):
        glow = form("chain")[2]
        model = form("chain")[0]
        found = False
        for i in range(8):
            for cube in model.bones[f"halo_{i}"]["cubes"]:
                if cube.size[2] == 0 and cube.density == 3.0 and cube.paint.__qualname__.startswith("halo_painter"):
                    found = True
                    x, y, w, h = cube.uv[cube.faces[0]]
                    peak = max(glow.pixels[(j * glow.size + k) * 4 + 3] for j in range(y, y + h) for k in range(x, x + w))
                    self.assertLessEqual(peak, 135, f"the halo of link {i} is a light, not a cloud")
        self.assertTrue(found, "the halo painters were found")

    def test_the_glowmask_is_sparse(self):
        for ident in FORMS:
            with self.subTest(form=ident):
                glow = pngio.decode(drifter.build()[drifter.paths(ident)["glowmask"]])
                alphas = [glow.pixels[i] for i in range(3, len(glow.pixels), 4)]
                bright = sum(1 for a in alphas if a >= 200)
                self.assertGreater(bright, 0, "something glows")
                self.assertLess(bright / len(alphas), BRIGHT_SHARE, "the bright texels are the lights, not the sheet")

    def test_the_textures_are_painted_not_flat_boxes(self):
        for ident in FORMS:
            with self.subTest(form=ident):
                built = drifter.build()
                painted = set()
                for key in ("texture", "glowmask"):
                    image = pngio.decode(built[drifter.paths(ident)[key]])
                    painted |= {image.pixels[i:i + 4] for i in range(0, len(image.pixels), 4)}
                self.assertGreater(len(painted), 300, "gradients, veins and speckle, not a few flat colours")


def chain_centre(i):
    return drifter.chain.centre(i)


class Budget(unittest.TestCase):
    def test_no_form_is_over_its_bone_and_cube_budget(self):
        for ident, (most_bones, most_cubes, most_faces) in BUDGET.items():
            with self.subTest(form=ident):
                model = form(ident)[0]
                self.assertLessEqual(len(model.bones), most_bones)
                self.assertLessEqual(len(model.cubes()), most_cubes)
                # What hangs from the torn bone is not drawn at rest.
                torn = {kit.TORN}
                for name, bone in model.bones.items():
                    if bone["parent"] in torn:
                        torn.add(name)
                whole = [cube for name, bone in model.bones.items() if name not in torn for cube in bone["cubes"]]
                self.assertLessEqual(sum(len(cube.faces) for cube in whole), most_faces)


class Body(unittest.TestCase):
    TUNING = drifter.ROOT / "src/main/java/io/github/pkeppeler/deepcharter/creature/DrifterTuning.java"

    def test_the_game_hits_the_box_the_generator_builds_round_each_body(self):
        found = re.findall(r"new Body\(([\d.]+), ([\d.]+), ([\d.]+), [\d.]+\)", self.TUNING.read_text())
        self.assertEqual(
            [f.BOX for f in drifter.FORMS.values()], [kit.Box(*map(float, body)) for body in found]
        )

    def test_the_box_stands_round_the_drawn_body(self):
        bodies = {
            "jellyfish": bell_cubes,
            "sac": lambda held: held["bag"]["cubes"] + held["gills"]["cubes"],
        }
        for ident, cubes in bodies.items():
            with self.subTest(form=ident):
                box = drifter.FORMS[ident].BOX
                heights = [corner[1] / BLOCK - box.hang for cube in cubes(bones(ident)) for corner in corners(cube)]
                self.assertAlmostEqual(0, min(heights), delta=0.1, msg="its lowest is the bottom of the box")
                self.assertAlmostEqual(box.height, max(heights), delta=0.12, msg="and its highest the top")

    def test_the_file_stands_the_body_on_the_floor_of_its_box(self):
        for ident in FORMS:
            with self.subTest(form=ident):
                model = form(ident)[0]
                written = {bone["name"]: bone for bone in model.geo()["minecraft:geometry"][0]["bones"]}
                for name, bone in model.bones.items():
                    self.assertAlmostEqual(bone["pivot"][1] - drifter.FORMS[ident].BOX.hang * BLOCK, written[name]["pivot"][1], places=5)


class Motion(unittest.TestCase):
    def test_no_more_than_three_flashes_in_any_second(self):
        # A flash is a rise of the light and its fall. The flicker loops, so a second may span its seam; the burst is one.
        for ident in FORMS:
            with self.subTest(form=ident):
                flicker = animation(ident, "flicker")
                length = flicker["animation_length"]
                beats = sorted((float(t), v[1]) for t, v in flicker["bones"]["glow"]["scale"].items())
                self.assertEqual(beats[0][1], beats[-1][1], "it loops without a jump")
                values = [v for _, v in beats[:-1]]
                peaks = [beats[i][0] for i in range(len(values)) if values[i - 1] < values[i] > values[(i + 1) % len(values)]]
                self.assertTrue(peaks, "it flickers")
                peaks += [p + length for p in peaks]
                for start in peaks:
                    self.assertLessEqual(sum(1 for p in peaks if start <= p < start + 1), 3)
                flare = [v[1] for _, v in sorted(animation(ident, "burst")["bones"]["glow"]["scale"].items())]
                top = flare.index(max(flare))
                self.assertEqual(flare, sorted(flare[:top]) + sorted(flare[top:], reverse=True), "one flash at the pop")

    def test_the_swell_starts_at_rest_and_only_grows(self):
        for ident, bone in (("jellyfish", "bell"), ("sac", "body"), ("chain", "root")):
            with self.subTest(form=ident):
                swell = animation(ident, "swell")
                self.assertEqual(3.0, swell["animation_length"], "the three seconds of the tell")
                for name, channels in swell["bones"].items():
                    for channel, frames in channels.items():
                        rest = [1.0, 0.0, 1.0] if name == "glow" else [1.0] * 3 if channel == "scale" else [0.0] * 3
                        self.assertEqual(rest, frames["0.000"], f"{name} {channel}: no snap from the loops")
                wide = [frame[0] for _, frame in sorted(swell["bones"][bone]["scale"].items())]
                self.assertEqual(sorted(wide), wide)
                self.assertGreaterEqual(wide[-1], 1.2, "it is seen to grow")

    def test_the_burst_ends_with_nothing_left_to_see(self):
        for ident in FORMS:
            burst = animation(ident, "burst")
            self.assertEqual(0.5, burst["animation_length"], "the ten ticks of the husk")
            self.assertEqual([0.0, 0.0, 0.0], burst["bones"]["glow"]["scale"]["0.500"])

    def test_the_jellyfish_tears_into_its_eight_petals(self):
        self.assertEqual(8, sum(1 for name in bones("jellyfish") if name.startswith("petal_")))
        burst = animation("jellyfish", "burst")["bones"]
        ends = {tuple(burst[f"petal_{i}"]["position"]["0.500"]) for i in range(8)}
        self.assertEqual(8, len(ends), "no two the same way")

    def test_the_sac_breathes_slowly_and_pants_when_drawn(self):
        idle, drawn = animation("sac", "idle"), animation("sac", "drawn")
        self.assertEqual(4.0, idle["animation_length"], "a breath takes four seconds")
        self.assertLess(drawn["animation_length"], 1.2, "and about one when it pants")
        wide = {float(t): v[0] for t, v in idle["bones"]["body"]["scale"].items()}
        fullest = max(wide, key=wide.get)
        self.assertGreater(wide[fullest], 1.08, "it is seen to fill")
        emptied = min((t for t in wide if t > fullest), key=wide.get)
        self.assertGreater(fullest, emptied - fullest, "it fills slower than it empties")
        for name, loop in (("idle", idle), ("drawn", drawn)):
            wide = {float(t): v[0] for t, v in loop["bones"]["body"]["scale"].items()}
            puffs = [float(t) for t in loop["particle_effects"]]
            self.assertTrue(puffs, name)
            for at in puffs:
                before, after = max(t for t in wide if t <= at), min(t for t in wide if t > at)
                self.assertGreater(wide[before], wide[after], f"{name}: the puff at {at} leaves on the out-breath")

    def test_the_sac_holds_its_breath_as_it_swells(self):
        left = [v[0] for _, v in sorted(animation("sac", "swell")["bones"]["loops"]["scale"].items())]
        self.assertEqual([1.0, 0.0], [left[0], left[-1]])
        self.assertEqual(0.0, left[1], "within a third of a second")
        moved = set(animation("sac", "swell")["bones"])
        for name in ("idle", "drawn"):
            self.assertLessEqual(set(animation("sac", name)["bones"]), moved, f"what {name} moves is stilled")

    def test_the_sacs_skin_takes_the_place_of_the_bag_as_it_tears(self):
        held = bones("sac")
        under = [name for name in held if name == kit.TORN or name.startswith("petal_")]
        self.assertEqual(1 + 2 * sac.PETALS, len(under))
        whole = held["bag"]["cubes"]
        skin = [cube for name in under for cube in held[name]["cubes"]]
        for axis in (0, 1, 2):
            self.assertAlmostEqual(reach(whole, axis), reach(skin, axis), delta=3.0, msg="it is as large as the bag")
        burst = animation("sac", "burst")["bones"]
        self.assertEqual([0.0] * 3, burst["bag"]["scale"]["0.050"], "the bag is gone in a tick")

    def test_the_sac_tears_into_petals_that_fall(self):
        burst = animation("sac", "burst")["bones"]
        turns = {tuple(burst[f"petal_{k}"]["rotation"]["0.500"]) for k in range(sac.PETALS)}
        self.assertEqual(sac.PETALS, len(turns), "no two the same way")
        heights = [v[1] for _, v in sorted(burst["body"]["position"].items())]
        self.assertGreater(max(heights), 12, "the skin is thrown up")
        self.assertAlmostEqual(0, heights[-1], places=2, msg="and drops to where the bag hung, not into the ground")

    def test_the_tendrils_trail_the_bell_joint_by_joint(self):
        for name in ("idle", "drawn"):
            held = animation("jellyfish", name)["bones"]
            tightest = min(held["bell"]["scale"].items(), key=lambda frame: frame[1][0])
            self.assertLess(tightest[1][0], 1.0, "the bell draws in")
            self.assertNotEqual(held["tendril_0_a"]["rotation"], held["tendril_0_e"]["rotation"])

    def test_outward_swings_a_hanging_bone_towards_its_heading(self):
        for heading in (0.0, 45.0, 200.0):
            turn = kit.outward(heading, 30.0)
            matrix = kit.rotation_matrix(*(turn[i] * kit.TURN[i] for i in range(3)))
            tip = kit.apply(matrix, (0.0, -1.0, 0.0))
            want = (0.5 * math.sin(math.radians(heading)), -math.cos(math.radians(30)), 0.5 * math.cos(math.radians(heading)))
            for a, b in zip(want, tip):
                self.assertAlmostEqual(a, b, places=6)


def read(frames, time):
    """A channel of the file at a moment, on the straight line between two keyframes."""
    line = sorted((float(at), value) for at, value in frames.items())
    return [kit.fading([(at, value[i]) for at, value in line], max(time, line[0][0])) for i in range(3)]


def drawn_bones(ident, *layers):
    """How the game places each bone of a form with `layers`, pairs of a motion and a moment of it, laid on one another:
    a function from a point of the model at rest to where it is drawn. A motion over a loop stills it as `DrifterMotion`
    does. A bone moves, turns about its pivot and grows, in that order (GeckoLib 5.5.7's `prepMatrixForBone`)."""
    model, pose = form(ident)[0], {}
    for name, time in layers:
        moved = animation(ident, name)["bones"]
        left = read(moved[kit.LOOPS]["scale"], time)[0] if kit.LOOPS in moved else 1.0
        for bone, channels in moved.items():
            was = pose.get(bone, {})
            turn = [a * left for a in was.get("rotation", (0, 0, 0))]
            place = [a * left for a in was.get("position", (0, 0, 0))]
            size = [1 + (a - 1) * left for a in was.get("scale", (1, 1, 1))]
            pose[bone] = {
                "rotation": kit.add(turn, read(channels["rotation"], time)) if "rotation" in channels else turn,
                "position": kit.add(place, read(channels["position"], time)) if "position" in channels else place,
                "scale": [a * b for a, b in zip(size, read(channels["scale"], time))] if "scale" in channels else size,
            }

    def placed(name):
        if name is None:
            return lambda point: point
        bone, held, outer = model.bones[name], pose.get(name, {}), placed(model.bones[name]["parent"])
        matrix = kit.rotation_matrix(*(a * s for a, s in zip(held.get("rotation", (0, 0, 0)), kit.TURN)))
        size, stands = held.get("scale", (1, 1, 1)), kit.add(bone["pivot"], held.get("position", (0, 0, 0)))

        def place(point):
            local = tuple((point[i] - bone["pivot"][i]) * size[i] for i in range(3))
            return outer(kit.add(stands, kit.apply(matrix, local)))

        return place

    return {name: placed(name) for name in model.bones}


class ChainMotion(unittest.TestCase):
    LINKS = range(chain.BULBS)

    def loops(self, name, looks=16):
        """Moments of a loop, on its keyframes and between them."""
        length = animation("chain", name)["animation_length"]
        return [(name, length * k / (2 * looks)) for k in range(2 * looks)]

    def joints(self, *layers):
        """Where the links are drawn, from the head."""
        placed = drawn_bones("chain", *layers)
        return [placed[f"link_{i}"](chain_centre(i)) for i in self.LINKS]

    def test_every_link_stays_on_its_filament_until_the_burst(self):
        held = bones("chain")
        poses = [[look] for name in ("idle", "drawn") for look in self.loops(name)]
        poses += [[loop, ("swell", 0.1 * k)] for name in ("idle", "drawn") for loop in self.loops(name, 2) for k in range(31)]
        for layers in poses:
            placed = drawn_bones("chain", *layers)
            for i in self.LINKS[:-1]:
                (strut,) = held[f"string_{i}"]["cubes"]
                ends = [
                    placed[f"string_{i}"](strut.world((strut.pivot[0], strut.origin[1] + k * strut.size[1], strut.pivot[2])))
                    for k in (0, 1)
                ]
                for link, end, reach in ((i, ends[0], 0.55 * chain.radius(i)), (i + 1, ends[1], 0.55 * chain.radius(i + 1))):
                    middle = placed[f"link_{link}"](chain_centre(link))
                    grown = math.dist(middle, placed[f"link_{link}"](kit.add(chain_centre(link), (1.0, 0.0, 0.0))))
                    self.assertLess(math.dist(end, middle), reach * grown, f"filament {i} has left link {link} at {layers}")

    def test_a_wave_travels_down_the_chain(self):
        rest = [chain_centre(i) for i in self.LINKS]
        frames = [self.joints(look) for look in self.loops("idle")]
        crests = []
        for i in self.LINKS[1:]:
            lifts = [(at[i][1] - at[i - 1][1]) - (rest[i][1] - rest[i - 1][1]) for at in frames]
            crests.append(lifts.index(max(lifts)))
        late = [(b - a) % len(frames) for a, b in zip(crests, crests[1:])]
        self.assertTrue(all(2 <= lag <= 6 for lag in late), f"each link follows the one before it by an eighth: {crests}")

    def test_the_chain_straightens_when_drawn(self):
        def taut(at):
            return math.dist(at[0], at[-1]) / sum(math.dist(a, b) for a, b in zip(at, at[1:]))

        self.assertLess(max(taut(self.joints(look)) for look in self.loops("idle")), 0.93, "at rest it hangs in an S")
        self.assertGreater(min(taut(self.joints(look)) for look in self.loops("drawn")), 0.93, "drawn, it is all but straight")
        for look in self.loops("drawn"):
            at = self.joints(look)
            self.assertLess(at[0][2], min(place[2] for place in at[1:]), "head first")

    def test_the_middle_of_the_chain_stays_in_its_box(self):
        box = chain.BOX
        for layers in [[look] for name in ("idle", "drawn") for look in self.loops(name)] + [[("swell", 0.1 * k)] for k in range(31)]:
            at = self.joints(*layers)
            middle = [sum(place[i] for place in at) / len(at) / BLOCK for i in range(3)]
            self.assertLess(max(abs(middle[0]), abs(middle[2])), box.width / 4, str(layers))
            self.assertLess(abs(middle[1] - box.hang - box.height / 2), box.height / 4, str(layers))

    def test_a_bulge_of_light_runs_down_the_chain_from_the_head(self):
        swell = animation("chain", "swell")["bones"]
        # How large a link and its halo are as the light passes, and what they keep.
        for part, most, left in (("link", 1.28, 0.88), ("halo", 1.5, 1.0)):
            sizes = [{float(t): v[0] for t, v in swell[f"{part}_{i}"]["scale"].items()} for i in self.LINKS]
            crests = [max(held, key=held.get) for held in sizes]
            self.assertEqual(sorted(crests), crests, f"{part}: link after link")
            self.assertGreater(crests[-1] - crests[0], 1.5, "it is seen to run")
            self.assertGreater(sizes[0][0.3], 1.0, "the head shows it at once")
            for i in self.LINKS:
                self.assertGreater(max(sizes[i].values()), kit.lerp(1, most, 0.7), f"{part} {i} swells as it passes")
                self.assertAlmostEqual(left, sizes[i][3.0], delta=0.01, msg=f"{part} {i} is a light of its own at the end")
        self.assertAlmostEqual(1.2, swell["root"]["scale"]["3.000"][0], msg="while the whole chain grows by a fifth")

    def test_a_swollen_chain_reaches_no_further_than_a_third_past_its_rest(self):
        held = {name: bone for name, bone in bones("chain").items() if not name.startswith("halo_")}

        def reaches(*layers):
            placed = drawn_bones("chain", *layers)
            points = [placed[name](corner) for name, bone in held.items() for cube in bone["cubes"] for corner in corners(cube)]
            middle = (0, (chain.BOX.hang + chain.BOX.height / 2) * BLOCK, 0)
            return [sign * (max(sign * p[i] for p in points) - sign * middle[i]) for i in range(3) for sign in (1, -1)]

        rest = [abs(r) for r in reaches()]
        for k in range(1, 11):
            for way, (most, now) in enumerate(zip(rest, reaches(("swell", 0.3 * k)))):
                self.assertLessEqual(abs(now), 1.32 * most, f"at {0.3 * k:.1f} s, along {'xyz'[way // 2]}")

    def test_the_chain_shivers_in_the_last_half_second_and_only_then(self):
        for i in self.LINKS:
            frames = {float(t): v for t, v in animation("chain", "swell")["bones"][f"bulb_{i}"]["rotation"].items()}
            self.assertTrue(all(v == [0.0] * 3 for t, v in frames.items() if t <= 2.5), f"link {i} holds still first")
            sides = [v[1] for t, v in sorted(frames.items()) if v[1]]
            self.assertGreaterEqual(sum(1 for a, b in zip(sides, sides[1:]) if a * b < 0), 4, "to and fro")
            self.assertEqual(sorted(map(abs, sides)), [abs(side) for side in sides], "wider and wider")
            self.assertEqual([0.0] * 3, frames[3.0], "a full swell that is held is no longer astir")

    def test_a_swelling_chain_holds_still_for_its_loops(self):
        moved = set(animation("chain", "swell")["bones"])
        for name in ("idle", "drawn"):
            self.assertLessEqual(set(animation("chain", name)["bones"]), moved, f"what {name} moves is stilled")
        left = [v[0] for _, v in sorted(animation("chain", "swell")["bones"]["loops"]["scale"].items())]
        self.assertEqual([1.0, 0.0], left[:2], "within a third of a second")

    def test_the_chain_snaps_scatters_and_pops_from_the_head_down(self):
        burst = animation("chain", "burst")
        for i in self.LINKS[:-1]:
            self.assertEqual([0.0] * 3, burst["bones"][f"string_{i}"]["scale"]["0.050"], "the filaments are gone in a tick")
        gone = []
        for i in self.LINKS:
            gone.append(min(float(t) for t, v in burst["bones"][f"link_{i}"]["scale"].items() if v[0] == 0))
        for a, b in zip(gone, gone[1:]):
            self.assertAlmostEqual(0.05, b - a, places=6, msg="a tick apart, from the head")
        self.assertLessEqual(gone[-1], 0.45, "all within the ten ticks of the husk")
        swollen, late = self.joints(("swell", 3.0)), self.joints(("swell", 3.0), ("burst", 0.4))
        ways = [kit.sub(b, a) for a, b in zip(swollen, late)]
        for i, way in enumerate(ways):
            # Its own throw, and not those of the links before it as well: to one side and the other by turns.
            aside = kit.unit(kit.cross(kit.sub(chain_centre(min(i + 1, 7)), chain_centre(min(i, 6))), (0.0, 1.0, 0.0)))
            side = dot(way, aside) * (1 if i % 2 else -1)
            self.assertTrue(0.4 * BLOCK < side < 2.0 * BLOCK, f"link {i} flies {side / BLOCK:.2f} blocks to its side")
        puffs = sorted((float(t), effect["locator"]) for t, effect in burst["particle_effects"].items())
        self.assertEqual([f"bulb_{i}" for i in self.LINKS], [bone for _, bone in puffs], "each lets out its puff")
        for (at, _), end in zip(puffs, gone):
            self.assertAlmostEqual(end - 0.05, at, places=6, msg="as it pops")


class EngineUv(unittest.TestCase):
    def test_every_face_lies_where_geckolib_puts_it(self):
        # Expected values come from GeckoLib 5.5.7's VertexSet and GeometryQuadUvs, the loader they were checked
        # against.
        cube = kit.Cube((0, 0, 0), (2, 4, 6), None)
        expected = {
            "north": ((0.5, 3, 0), (0, 0, -1)),
            "south": ((1.5, 3, 6), (0, 0, 1)),
            "east": ((0, 3, 4.5), (-1, 0, 0)),
            "west": ((2, 3, 1.5), (1, 0, 0)),
            "up": ((0.5, 4, 4.5), (0, 1, 0)),
            "down": ((0.5, 0, 1.5), (0, -1, 0)),
        }
        for face, want in expected.items():
            with self.subTest(face=face):
                self.assertEqual(want, cube.face_point(face, 0.25, 0.25))


def engine_corners(written, drop):
    """The corners of a cube of the model file where the game puts them, as this generator's own space has them:
    GeckoLib 5.5.7's `GeometryCube.bake` mirrors x and turns the cube about its pivot by the file's (-x, -y, z)."""
    turn = written.get("rotation", (0, 0, 0))
    matrix = kit.rotation_matrix(-turn[0], -turn[1], turn[2])
    px, py, pz = written.get("pivot", (0, 0, 0))
    for corner in range(8):
        x, y, z = (written["origin"][i] + (corner >> (2 - i) & 1) * written["size"][i] for i in range(3))
        x, y, z = kit.add((-px, py, pz), kit.apply(matrix, (px - x, y - py, z - pz)))
        yield -x, y + drop, z


class EngineShape(unittest.TestCase):
    def test_every_cube_stands_where_the_generator_means_it(self):
        for ident in FORMS:
            with self.subTest(form=ident):
                model = form(ident)[0]
                written = {bone["name"]: bone.get("cubes", []) for bone in model.geo()["minecraft:geometry"][0]["bones"]}
                worst = max(
                    # A plane with a skin is written a leaf thick, half to each side.
                    abs(math.dist(meant, drawn) - (LEAF / 2 if cube.leaf else 0))
                    for name, bone in model.bones.items()
                    for cube, held in zip(bone["cubes"], written[name], strict=True)
                    for meant, drawn in zip(corners(cube), engine_corners(held, model.drop))
                )
                self.assertLess(worst, 0.001, "pixels between the shape built here and the one in the game")


# How thick a plane with a skin is written, in pixels, and the alpha a texel of the skin needs for the game to draw it.
LEAF = 0.005
ALPHA_CUT = 25
# The corners of each face of a cube, in the order `engine_corners` gives them, one after the other round it.
SIDES = {"east": (0, 1, 3, 2), "west": (4, 5, 7, 6), "down": (0, 1, 5, 4), "up": (2, 3, 7, 6), "north": (0, 2, 6, 4), "south": (1, 3, 7, 5)}


def dot(a, b):
    return sum(p * q for p, q in zip(a, b))


def overlap(one, other):
    """What two flat, convex outlines share, each a list of (x, y): its area, and its outline."""

    def turn(a, b, p):
        return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])

    def area(outline):
        return sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(outline, outline[1:] + outline[:1])) / 2

    left = one
    other = other if area(other) > 0 else other[::-1]
    for a, b in zip(other, other[1:] + other[:1]):
        kept = []
        for p, q in zip(left, left[1:] + left[:1]):
            here, there = turn(a, b, p), turn(a, b, q)
            if here >= 0:
                kept.append(p)
            if (here >= 0) != (there >= 0):
                t = here / (here - there)
                kept.append((p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t))
        left = kept
        if not left:
            return 0.0, []
    return abs(area(left)), left


@dataclass
class Side:
    """A face with a skin of a committed model: its cube, its corners in the game and the way it looks."""

    cube: kit.Cube
    face: str
    corners: list

    def __post_init__(self):
        a, b, _, d = self.corners
        self.across = kit.unit(kit.sub(b, a))
        # The way out of the cube, whichever way round the corners run.
        normal = kit.unit(kit.cross(self.across, kit.sub(d, a)))
        out = kit.apply(self.cube.matrix, self.cube.face_point(self.face, 0.5, 0.5)[1])
        self.normal = normal if dot(normal, out) > 0 else kit.scale(normal, -1)
        self.down = kit.cross(self.normal, self.across)

    def __str__(self):
        return f"{self.cube.paint.__qualname__.split('.')[0]} {self.face}"

    def flat(self, points):
        return [(dot(kit.sub(p, self.corners[0]), self.across), dot(kit.sub(p, self.corners[0]), self.down)) for p in points]

    def colour(self, place):
        """What its painter gives the skin at a place of the model."""
        start, along, up = (self.cube.world(self.cube.face_point(self.face, *at)[0]) for at in ((0, 0), (1, 0), (0, 1)))
        u, v = kit.sub(along, start), kit.sub(up, start)
        way = kit.sub(place, start)
        return self.cube.paint(kit.Texel(*place, *self.normal, dot(way, u) / dot(u, u), dot(way, v) / dot(v, v)))[0]


class NoFlicker(unittest.TestCase):
    def sides(self, model, skin, committed):
        for bone in committed:
            held = []
            for cube, written in zip(model.bones[bone["name"]]["cubes"], bone.get("cubes", []), strict=True):
                at = list(engine_corners(written, model.drop))
                for face in written["uv"]:
                    x, y, w, h = cube.uv[face]
                    if any(skin.pixels[(j * skin.size + i) * 4 + 3] > ALPHA_CUT for j in range(y, y + h) for i in range(x, x + w)):
                        held.append(Side(cube, face, [at[k] for k in SIDES[face]]))
            yield bone["name"], held

    def fights(self, model, skin, committed):
        """The pairs of faces of one bone that flicker: they lie on one another, and it shows which is drawn. The skin is
        drawn from both sides, so of two faces in one plane chance shows one or the other, texel by texel."""
        found = []
        for name, held in self.sides(model, skin, committed):
            for i, one in enumerate(held):
                for other in held[:i]:
                    facing = dot(one.normal, other.normal)
                    if abs(facing) < 0.9999 or max(abs(dot(one.normal, kit.sub(p, one.corners[0]))) for p in other.corners) > 0.002:
                        continue
                    if other.cube is not one.cube and facing < 0 and 0 not in one.cube.size + other.cube.size:
                        # Two solids that touch: what they share is shut in between them.
                        continue
                    area, outline = overlap(one.flat(one.corners), one.flat(other.corners))
                    if area < 0.05:
                        continue
                    if other.cube is not one.cube:
                        # The strips of a round slab are painted by where a texel lies: the same colour, whichever is drawn.
                        spots = [*outline, tuple(sum(p[k] for p in outline) / len(outline) for k in (0, 1))]
                        places = [kit.add(one.corners[0], kit.add(kit.scale(one.across, x), kit.scale(one.down, y))) for x, y in spots]
                        if all(max(abs(a - b) for a, b in zip(one.colour(at), other.colour(at))) < 2 for at in places):
                            continue
                    found.append(f"{name}: {one} on {other}")
        return found

    def committed(self, ident):
        return json.loads(drifter.paths(ident)["model"].read_text())["minecraft:geometry"][0]["bones"]

    def test_no_two_faces_with_a_skin_lie_on_one_another(self):
        for ident in FORMS:
            with self.subTest(form=ident):
                model, skin, _, _ = form(ident)
                self.assertEqual([], self.fights(model, skin, self.committed(ident)))

    def test_strips_of_a_slab_may_share_a_plane_only_in_one_colour(self):
        model, skin, _, _ = form("sac")
        strip = next(cube for cube in model.bones["bag"]["cubes"] if "up" in cube.faces and cube.paint.__qualname__ == "paint_skin")
        painted = strip.paint
        strip.paint = lambda texel: ((255, 0, 0, 255), None)
        try:
            self.assertTrue(self.fights(model, skin, self.committed("sac")), "a strip in another colour is seen to flicker")
        finally:
            strip.paint = painted


class Files(unittest.TestCase):
    def test_every_face_has_a_rectangle_inside_the_texture_and_no_two_overlap(self):
        for ident in FORMS:
            with self.subTest(form=ident):
                model = form(ident)[0]
                taken = {}
                for cube in model.cubes():
                    for face in cube.faces:
                        x, y, w, h = cube.uv[face]
                        self.assertTrue(0 <= x and 0 <= y and x + w <= model.size and y + h <= model.size, f"{face} {cube.uv[face]}")
                        taken.setdefault((x, y, w, h), 0)
                rects = list(taken)
                for i, (x, y, w, h) in enumerate(rects):
                    for ox, oy, ow, oh in rects[i + 1:]:
                        self.assertFalse(x < ox + ow and ox < x + w and y < oy + oh and oy < y + h, f"{(x, y, w, h)} overlaps {(ox, oy, ow, oh)}")

    def test_the_animations_the_renderer_asks_for_exist_and_move_bones_the_model_has(self):
        for ident in FORMS:
            with self.subTest(form=ident):
                model = form(ident)[0]
                held = json.loads(form(ident)[3])["animations"]
                self.assertEqual({f"animation.drifter_{ident}.{name}" for name in ("idle", "drawn", "swell", "burst", "flicker")}, set(held))
                for name, animation in held.items():
                    once = name.endswith((".swell", ".burst"))
                    self.assertEqual("hold_on_last_frame" if once else True, animation["loop"], name)
                    missing = set(animation["bones"]) - set(model.bones)
                    self.assertFalse(missing, f"{name} moves bones the model lacks: {missing}")

    def test_every_bone_has_its_parent(self):
        for ident in FORMS:
            with self.subTest(form=ident):
                model = form(ident)[0]
                for name, bone in model.bones.items():
                    self.assertTrue(bone["parent"] is None or bone["parent"] in model.bones, name)

    def test_what_is_inside_a_translucent_skin_is_drawn_before_it(self):
        # The skin writes depth: a core drawn after the shell it sits in would not show through it.
        order = list(form("jellyfish")[0].bones)
        self.assertLess(order.index("core"), order.index("bell"))
        order = list(form("chain")[0].bones)
        self.assertLess(order.index("link_0"), order.index("veil"))


if __name__ == "__main__":
    unittest.main()
