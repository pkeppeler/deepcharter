"""Tests tools/pod_sight.py, and holds every pod of tools/pod_concepts.py to it (#2726): no two faces flicker, and the pilot sees the bore."""
import functools
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import convoy_models  # noqa: E402
import pod_concepts as pc  # noqa: E402
import pod_sight as ps  # noqa: E402

# The most of the middle of its pilot's picture that a pod may cover while it drives, with any cutter at any angle (ADR 0319). Past it a
# pilot no longer sees the end of the bore over the drill.
MOST_COVERED = 0.55
# The least of the same picture that each part of the bore has to fill, for a pilot to see where the pod goes.
LEAST_SEEN = 0.01
# How much of where a rider aims the heads before them may cover, for a seat in a second row.
MOST_CROWDED = 0.10


@functools.cache
def pod(name):
    return pc.PODS[name]()


def plain():
    model = pc.Model("plain")
    model.bone("body")
    return model


class Flickers(unittest.TestCase):
    def test_no_two_faces_of_a_pod_flicker(self):
        for name in pc.PODS:
            with self.subTest(pod=name):
                self.assertEqual([], ps.flickers(pod(name)), "set one of each two a pod_concepts.HAIR off the other's plane")

    def test_no_two_faces_of_a_drowned_pod_flicker(self):
        for made in (convoy_models.drowned, convoy_models.mole_0117):
            with self.subTest(pod=made.__name__):
                self.assertEqual([], ps.flickers(made()))

    def test_two_boxes_that_end_in_one_plane_flicker_until_they_are_set_apart(self):
        for off, found in ((0, 1), (pc.HAIR, 0), (-pc.HAIR, 0)):
            model = plain()
            model.bones[0].box(0, 0, 0, 4, 4, 4, "paint").box(2, 1 + off, 1, 8, 4 + off, 3, "iron")
            with self.subTest(off=off):
                self.assertEqual(["top"] * found, [kind for _, _, kind, _ in ps.flickers(model)])

    def test_faces_that_only_touch_or_lie_inside_a_third_box_do_not_flicker(self):
        model = plain()
        model.bones[0].box(0, 0, 0, 4, 4, 4, "paint").box(4, 0, 0, 8, 4, 4, "iron")
        self.assertEqual([], ps.flickers(model), "side by side")
        model = plain()
        model.bones[0].box(0, 0, 0, 4, 4, 4, "paint").box(1, 1, 1, 3, 4, 3, "iron").box(-1, 3, -1, 5, 6, 5, "trim")
        self.assertEqual([], ps.flickers(model), "under a lid")

    def test_boxes_turned_alike_flicker_too(self):
        model = plain()
        model.bones[0].centred(0, 4, 0, 6, 2, 4, "paint", (0, 0, 30)).centred(0, 4, 0, 4, 2, 2, "iron", (0, 0, 30))
        self.assertEqual(["bottom", "top"], sorted(kind for _, _, kind, _ in ps.flickers(model)))

    def test_a_box_against_a_pane_flickers_through_the_glass_and_one_against_a_box_does_not(self):
        for material, found in (("pane", 1), ("paint", 0)):
            model = plain()
            model.bones[0].box(-4, 0, 0, 4, 8, 1, material).box(-2, 2, 1, 2, 6, 3, "brass")
            with self.subTest(material=material):
                self.assertEqual(found, len(ps.flickers(model)))

    def test_a_cutter_is_looked_at_as_it_points_down(self):
        model = plain()
        model.bones[0].box(-8, 0, -6, 8, 4, 6, "paint")
        # Hinged at the origin: the plate's back, 4 pixels behind the hinge, turns up into the plane of the hull's top.
        model.bone("drill_mount", "body")
        model.bone("drill_head", "drill_mount").box(-2, -2, 1, 2, 2, 4, "drill")
        self.assertEqual([("top", 90)], [(kind, mount) for _, _, kind, (_, mount, _, _) in ps.flickers(model)])

    def test_looking_leaves_the_model_at_rest(self):
        model = plain()
        rest = [(10, 0, 0), (0, 0, 20), (0, 30, 0)]
        model.bone("drill_mount", "body", rotation=rest[0])
        model.bone("drill_head", "drill_mount", rotation=rest[1])
        model.bone("blade_l", "body", (1, 0, 0), rest[2])
        ps.posed(model, None, mount=90, spin=13)
        self.assertEqual(rest, [bone.rotation for bone in model.bones[1:]])


class Sight(unittest.TestCase):
    def test_no_pod_covers_more_of_its_pilots_view_than_the_limit(self):
        for name in pc.PODS:
            for cutter, share in ps.covers(pod(name)).items():
                with self.subTest(pod=name, cutter=cutter):
                    self.assertLessEqual(share, MOST_COVERED, "lower or thin what stands before the pilot: tools/pod_sight.py --parts names it")

    def test_a_hauler_and_a_crawler_pilot_see_the_ground_ahead_and_both_walls(self):
        for name in ("hauler", "crawler"):
            for cutter in pc.CUTTERS:
                seen = ps.sights(pod(name), cutter)
                for part in ("floor", "left", "right"):
                    with self.subTest(pod=name, cutter=cutter, part=part):
                        self.assertGreaterEqual(min(sight[part] for sight in seen), LEAST_SEEN)

    def test_a_second_row_aims_past_the_heads_of_the_first(self):
        """#713: from each seat behind another, straight ahead and down at the ground before the pod."""
        rows = {name: [bone.name.removeprefix("seat_") for bone in pod(name).bones
                       if bone.name.startswith("seat_") and ps.riders(pod(name), bone.name.removeprefix("seat_"))] for name in pc.PODS}
        self.assertEqual({"crawler": ["operator", "fitter"]}, {name: seats for name, seats in rows.items() if seats})
        for name, seats in rows.items():
            for seat in seats:
                for down in (0, 30):
                    with self.subTest(pod=name, seat=seat, down=down):
                        self.assertLessEqual(ps.crowd(pod(name), seat, down), MOST_CROWDED)

    def test_a_head_straight_before_the_eye_fills_the_aim(self):
        model = self.seat()
        model.bone("seat_operator", "body", (0, 0, 15))
        self.assertGreater(ps.crowd(model, "operator"), 0.9)
        model.bone("seat_fitter", "body", (60, 0, 15))
        self.assertEqual(0, ps.crowd(model, "fitter"))

    def test_the_cover_is_the_most_at_any_angle_of_the_cutter(self):
        model = self.seat()
        # A block over the top of the picture that comes into it from the side as the cutter turns.
        model.bone("drill_mount", "body")
        model.bone("drill_head_block", "drill_mount", (0, ps.EYE, -10)).centred(0, ps.EYE + 5, -10, 1, 1, 1, "drill")
        self.assertEqual(0, ps.bore(model, "block")["pod"])
        self.assertGreater(ps.cover(model, "block"), 0)
        self.assertEqual(max(ps.bore(model, "block", spin)["pod"] for spin in ps.SPINS), ps.cover(model, "block"))

    def test_what_a_pilot_sees_of_a_bore_is_shared_out_by_where_each_ray_ends(self):
        # The eye is as far from each wall as from the floor, so the floor is the triangle under it, and a lid hides the upper half.
        model = self.seat((-60, ps.EYE + 0.1, -60, 60, ps.EYE + 4.1, 0, "paint"))
        model.bore = ps.EYE
        floor = 1 / (4 * ps.SHAPE)
        for part, share in {"pod": 0.5, "roof": 0, "floor": floor, "left": (0.5 - floor) / 2, "right": (0.5 - floor) / 2}.items():
            with self.subTest(part=part):
                self.assertAlmostEqual(share, ps.bore(model)[part], delta=0.01)

    def seat(self, *boxes):
        model = plain()
        model.bone("seat_pilot", "body", (0, 0, 0))
        for box in boxes:
            model.bones[0].box(*box)
        return model

    def test_a_wall_before_the_eye_covers_all_and_glass_none(self):
        wall = (-40, 0, -11, 40, 60, -10)
        self.assertEqual(1, ps.cover(self.seat((*wall, "paint"))))
        self.assertEqual(0, ps.cover(self.seat((*wall, "pane"))))
        self.assertEqual(0, ps.cover(self.seat((-40, 0, 10, 40, 60, 11, "paint"))), "behind the pilot")

    def test_a_ray_along_a_box_hits_it_from_inside_its_planes_and_misses_it_from_outside(self):
        model = plain()
        model.bones[0].box(-2, -2, -12, 2, 2, -8, "paint")
        solid, = ps.posed(model, None)
        for start, met in (((0, 0, 0), 8), ((3, 0, 0), None), ((0, -3, 0), None)):
            with self.subTest(start=start):
                self.assertEqual(met, ps._hit(list(ps._slabs(solid, start)), (0, 0, -1)))

    def test_the_pods_left_is_on_the_left_of_the_picture(self):
        row = ps.picture(self.seat((1, 0, -11, 40, 60, -10, "paint")))[0]
        self.assertIsNotNone(row[0])
        self.assertIsNone(row[-1])


if __name__ == "__main__":
    unittest.main()
