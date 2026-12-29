package io.github.pkeppeler.deepcharter.layer;

import java.util.List;

/**
 * Tunables of the beat in layer 7 (#2813, ADR 0339), read as {@code BeatTuning.DEFAULT.thing()}.
 *
 * @param periods   ticks from one beat to the next in each zone of the layer, top first: it quickens on the way down
 * @param stroke    ticks that a beat lasts: a drill that turns in bone during them jars the hull
 * @param forgiven  ticks of a stroke that a drill may turn and pay nothing, for a hand and a connection that are late
 * @param swell     ticks before a beat that it is seen and heard coming
 * @param grace     ticks that a slab of bone keeps its cut while the drill rests: over the stroke, with time to spare
 * @param hull      hull that one jar takes, by the tier of the breach brace, stock first
 * @param mostShare the most of a whole hull that a jar takes
 */
public record BeatTuning(
        List<Integer> periods, int stroke, int forgiven, int swell, int grace, List<Float> hull, float mostShare) {
    /**
     * (A) A beat every 12 s in the vaults and every 6 on the Floor of Bones. A pilot who hears it lets go for a second.
     * Brace 2 makes a missed beat a scratch in the upper zones, brace 3 lets a pod dig through it.
     */
    public static final BeatTuning DEFAULT =
            new BeatTuning(List.of(240, 200, 160, 120), 14, 4, 40, 50, List.of(400f, 360f, 110f, 25f), 0.12f);

    public BeatTuning {
        periods = List.copyOf(periods);
        hull = List.copyOf(hull);
        if (stroke < 1 || forgiven < 0 || forgiven >= stroke || swell < 1 || grace <= stroke) {
            throw new IllegalArgumentException(
                    "a slab keeps its cut for longer than a stroke, and a stroke is longer" + " than what it forgives");
        }
        for (int zone = 0; zone < periods.size(); zone++) {
            if (periods.get(zone) <= swell + stroke || (zone > 0 && periods.get(zone) > periods.get(zone - 1))) {
                throw new IllegalArgumentException("the beat quickens on the way down, got " + periods);
            }
        }
        for (int tier = 0; tier < hull.size(); tier++) {
            if (!(hull.get(tier) > 0f) || (tier > 0 && hull.get(tier) > hull.get(tier - 1))) {
                throw new IllegalArgumentException("a better brace pays no more for a beat, got " + hull);
            }
        }
        if (periods.isEmpty() || hull.isEmpty() || !(mostShare > 0f && mostShare < 1f)) {
            throw new IllegalArgumentException("a beat needs a period, a cost and a share under a whole hull");
        }
    }

    /** What a jar takes from a hull of {@code maxHull} points behind a brace of {@code tier}. */
    public float jar(int tier, float maxHull) {
        float bare = hull.getFirst();
        return Math.min(bare, maxHull * mostShare) * hull.get(Math.clamp(tier, 0, hull.size() - 1)) / bare;
    }
}
