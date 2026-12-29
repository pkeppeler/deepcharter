package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for rock that asks for a better drill ({@link HardRock}, ADR 0289), read as {@code
 * HardRockTuning.DEFAULT.thing()}.
 *
 * @param drillTier the drill tier, as the chassis' cap leaves it, from which a drill cuts hornfels as any other rock
 * @param scoriaTier the same for scoria: a tier lower, so that the pod found in layer 6 digs there (#713)
 * @param slower    how many times as long a drill under that tier takes
 */
public record HardRockTuning(int drillTier, int scoriaTier, int slower) {
    /**
     * (A) A tier 4 Badger takes about 12 s a slab at layer 5's depth, against 1.7 s for other rock. The balance model
     * chose the figure: that pod earns in layer 5 about what it earns in layer 4, so it looks round and leaves, and a
     * tier 5 drill is what makes the layer a living.
     */
    public static final HardRockTuning DEFAULT = new HardRockTuning(5, 4, 7);

    public HardRockTuning {
        if (drillTier < 1 || scoriaTier < 1 || slower < 1) {
            throw new IllegalArgumentException("hard rock needs drill tiers and a factor of 1 or more, got " + drillTier
                    + ", " + scoriaTier + " and " + slower);
        }
    }
}
