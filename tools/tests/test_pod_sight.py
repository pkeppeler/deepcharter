"""Tests tools/pod_sight.py, and holds every pod of tools/pod_concepts.py to it (#2726): no two faces flicker, and the pilot sees the bore."""
import functools
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import pod_concepts as pc  # noqa: E402
import pod_sight as ps  # noqa: E402

# The most of the middle of its pilot's picture that a pod may cover while it drives, with any cutter. The Badger, the Hauler and the
# Prospector covered 60% to 82% of it before #2726, and their pilots saw one wall and a strip of floor. At half, a pilot sees the end of the
# bore over the drill, as a Mole's always has. The limit leaves the worst of today's pods, at 53%, room for a hair and no more.
MOST_COVERED = 0.55
# The least of the same picture that each part of the bore has to fill, for a pilot to see where the pod goes.
LEAST_SEEN = 0.01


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
        model = pc.mole()
        rest = [bone.rotation for bone in model.bones]
        ps.flickers(model)
        ps.covers(model, mount=90)
        self.assertEqual(rest, [bone.rotation for bone in model.bones])


class Sight(unittest.TestCase):
    def test_no_pod_covers_more_of_its_pilots_view_than_the_limit(self):
        for name in pc.PODS:
            for cutter, share in ps.covers(pod(name)).items():
                with self.subTest(pod=name, cutter=cutter):
                    self.assertLessEqual(share, MOST_COVERED, "lower or thin what stands before the pilot: tools/pod_sight.py --parts names it")

    def test_a_hauler_pilot_sees_the_ground_ahead_and_both_walls(self):
        for cutter in pc.CUTTERS:
            seen = ps.bore(pod("hauler"), cutter)
            for part in ("floor", "left", "right"):
                with self.subTest(cutter=cutter, part=part):
                    self.assertGreaterEqual(seen[part], LEAST_SEEN)

    def test_the_view_is_shared_out_between_the_pod_and_the_bore(self):
        for name in pc.PODS:
            seen = ps.bore(pod(name), pod(name).cutters()[0] if pod(name).cutters() else None)
            self.assertAlmostEqual(1, sum(seen.values()))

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

    def test_the_pods_left_is_on_the_left_of_the_picture_and_a_look_down_shows_the_floor(self):
        model = self.seat((1, 0, -11, 40, 60, -10, "paint"))
        row = ps.picture(model)[0]
        self.assertIsNotNone(row[0])
        self.assertIsNone(row[-1])
        floor = self.seat((-40, 0, -60, 40, 1, 40, "iron"))
        self.assertLess(ps.cover(floor), ps.cover(floor, down=30))


if __name__ == "__main__":
    unittest.main()
