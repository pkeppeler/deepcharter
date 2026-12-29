package io.github.pkeppeler.deepcharter.pod;

import java.util.List;

/**
 * Tunables for rock that is hot to cut ({@link HotRock}, ADR 0311), read as {@code HotRockTuning.DEFAULT.thing()}.
 *
 * @param hullPerSlab hull that a slab of it costs the pod that bores it, by the tier of its radiator, 0 for none first
 * @param mostShare   the most of a whole hull that a slab costs a pod with no radiator, so a thin one is not gone at
 *                    the first cuts; a radiator cuts that by as much as it cuts the rest
 * @param lowSlabs    slabs the hull has left at which every slab warns the pilot, and says how much is left
 * @param tellTicks   ticks between two lines on the bar that say so while a pilot goes on boring
 * @param diveTicks   ticks with no hot rock bored after which the next slab counts as a new dive: a pod that takes no
 *                    better radiator reads the line once a dive
 */
public record HotRockTuning(List<Float> hullPerSlab, float mostShare, int lowSlabs, int tellTicks, int diveTicks) {
    /** Hull a slab, by the radiator's tier. Up to tier 4 it helps a little: the part for this rock is the fifth. */
    private static final List<Float> BY_RADIATOR = List.of(110f, 106f, 102f, 96f, 80f, 20f);

    public static final HotRockTuning DEFAULT = new HotRockTuning(BY_RADIATOR, 0.1f, 4, 200, 6_000);

    public HotRockTuning {
        hullPerSlab = List.copyOf(hullPerSlab);
        for (int tier = 0; tier < hullPerSlab.size(); tier++) {
            if (!(hullPerSlab.get(tier) > 0f) || (tier > 0 && hullPerSlab.get(tier) > hullPerSlab.get(tier - 1))) {
                throw new IllegalArgumentException("a better radiator pays no more for hot rock, got " + hullPerSlab);
            }
        }
        if (hullPerSlab.isEmpty()
                || !(mostShare > 0f && mostShare < 1f)
                || lowSlabs < 1
                || tellTicks < 1
                || diveTicks < 1) {
            throw new IllegalArgumentException(
                    "hot rock costs a share of the hull at most, and is told of now and then");
        }
    }

    /** What a slab costs a hull of {@code maxHull} points behind a radiator of {@code tier}. */
    public float cost(int tier, float maxHull) {
        float bare = hullPerSlab.getFirst();
        float kept = hullPerSlab.get(Math.clamp(tier, 0, hullPerSlab.size() - 1)) / bare;
        return Math.min(bare, maxHull * mostShare) * kept;
    }
}
