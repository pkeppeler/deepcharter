"""Tests tools/recovery_unit.py and tools/warden.py (#930): the committed files are what it writes, the poses the renderer asks for are in
them, and the model keeps to its place."""
import json
import math
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import company_machine  # noqa: E402
import libm_nudge  # noqa: E402
import recovery_unit  # noqa: E402
import warden  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
ASSETS_JAVA = ROOT / "src/client/java/io/github/pkeppeler/deepcharter/client/creature/machine/MachineAssets.java"
MACHINES = {"recovery_unit": recovery_unit, "warden": warden}


class CompanyMachines(unittest.TestCase):
    def test_the_committed_files_are_what_the_scripts_write(self):
        for name, script in MACHINES.items():
            for path, data in script.build().items():
                with self.subTest(path=path.name):
                    self.assertTrue(path.exists(), f"{path} is missing: run tools/py tools/{name}.py")
                    self.assertFalse(company_machine.pngio.stale(path, data), f"{path} is stale: run tools/py tools/{name}.py")

    def test_the_files_are_the_same_with_another_c_library(self):
        for name in MACHINES:
            self.assertEqual([], libm_nudge.failed_checks(f"{name}.py"))

    def test_the_poses_the_renderer_asks_for_are_the_ones_written(self):
        java = re.sub(r"\s+", " ", ASSETS_JAVA.read_text())
        asked = dict(re.findall(r'new MachineAssets\( ?"(\w+)", List\.of\(([^)]*)\)', java))
        self.assertEqual(set(MACHINES), set(asked))
        for name, script in MACHINES.items():
            poses = {f"animation.{name}.{pose}" for pose in re.findall(r'"(\w+)"', asked[name])}
            file = next(data for path, data in script.build().items() if path.name.endswith(".animation.json"))
            self.assertEqual(poses, set(json.loads(file)["animations"]))

    def test_an_animation_of_a_bone_the_model_lacks_is_refused(self):
        with self.assertRaises(ValueError):
            company_machine.files(recovery_unit.crawler(), {"a": (1.0, {"tail": {}})})

    def test_a_unit_fits_the_bore_and_shows_its_lamp_from_below(self):
        model = recovery_unit.crawler()
        across, up, _ = company_machine.bounds(model)
        self.assertLessEqual(max(-across[0], across[1]), recovery_unit.HALF)
        self.assertEqual(0, up[0])
        self.assertLessEqual(up[1], recovery_unit.HEIGHT)
        lamps = [cube for _, cube in model.cubes() if cube.material == "amber"]
        self.assertTrue(any(cube.size[1] == 1 and min(cube.size[0], cube.size[2]) >= 3 for cube in lamps))

    def test_its_feet_stay_down_as_it_squats(self):
        for pose in ("grip", "drink"):
            hold = recovery_unit.animations()[f"animation.recovery_unit.{pose}"][1]
            sunk = hold["body"]["position"]["0.00"][1]
            legs = [channels for bone, channels in hold.items() if bone.startswith("leg_")]
            self.assertEqual(6, len(legs))
            for leg in legs:
                self.assertEqual(-sunk, leg["position"]["0.00"][1])

    def test_a_lamp_is_red_where_it_was_amber(self):
        for script in MACHINES.values():
            glows = {path.name: data for path, data in script.build().items() if "glowmask" in path.name}
            self.assertEqual(2, len(glows))
            self.assertEqual(2, len(set(glows.values())))
        for red, amber in zip(company_machine.RED, company_machine.AMBER):
            self.assertLess(red[1], amber[1] / 1.9)

    def test_the_windscreens_are_where_the_pods_have_them(self):
        java = (ASSETS_JAVA.parent / "RecoveryUnitRenderer.java").read_text()
        held = {name.lower(): float(at) for name, at in re.findall(r"Chassis\.(\w+), ([\d.]+)", java)}
        self.assertEqual({"mole", "prospector", "badger", "hauler"}, set(held))
        for name, at in held.items():
            pod = company_machine.pc.PODS[name]()
            frame = min(cube.origin[2] for bone, cube in pod.cubes() if bone.name == "canopy" and cube.size[0] > 5)
            self.assertEqual(-frame, at, f"the windscreen of the {name}")

    def test_a_warden_keeps_to_its_box_and_its_arm_to_the_cull(self):
        model = warden.turnstile()
        across, up, _ = company_machine.bounds(model)
        self.assertLessEqual(max(-across[0], across[1]), warden.HALF)
        self.assertEqual(0, up[0])
        self.assertLessEqual(up[1], warden.HEIGHT)
        arm = next(bone for bone in model.bones if bone.name == "arm")
        reach = max(math.dist(arm.pivot, point) for bone, cube in model.cubes() if bone.name in ("arm", "hand")
                    for point in company_machine.pc.corners(model, bone, cube))
        java = (ASSETS_JAVA.parent / "MachineRenderer.java").read_text()
        cull = float(re.search(r"CULL_REACH = ([0-9.]+);", java).group(1))
        self.assertLessEqual(arm.pivot[0] + reach, 16 * cull)

    def test_its_arm_hangs_goes_up_and_waves_to_its_own_side(self):
        model = warden.turnstile()
        arm, hand = (next(bone for bone in model.bones if bone.name == name) for name in ("arm", "hand"))
        fingers = (10.5, 49, -21)
        places = {}
        for pose, (_, bones) in warden.animations().items():
            arm.rotation, hand.rotation = (tuple(bones[name]["rotation"]["0.00"]) for name in ("arm", "hand"))
            places[pose.rsplit(".", 1)[1]] = company_machine.pc.world_point(model, hand, fingers)
        self.assertLess(places["rest"][1], 16)
        self.assertGreater(places["refuse"][1], 45)
        self.assertGreater(places["wave"][0], 30, "the wave begins on the side of the arm, not through the coat")


if __name__ == "__main__":
    unittest.main()
