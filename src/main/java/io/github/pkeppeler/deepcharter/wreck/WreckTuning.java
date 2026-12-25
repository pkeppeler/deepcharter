package io.github.pkeppeler.deepcharter.wreck;

import java.util.List;

/**
 * Tunables for the wreck feature, read as {@code WreckTuning.DEFAULT.thing()}. Add one component per tunable and give
 * it its value where {@code DEFAULT} is built.
 *
 * @param locatorRanges the wreck locator's reach in blocks, straight-line from the pod, for tiers 1 and up (#1676)
 * @param locatorOwnAndUnownedTiers the locator tiers that find only the wrecks of the pod's own charter and nobody's;
 *     the tiers above find any, and read its hold
 * @param locatorScanTicks ticks between two readings of a locator
 */
public record WreckTuning(List<Integer> locatorRanges, int locatorOwnAndUnownedTiers, int locatorScanTicks) {
    public static final WreckTuning DEFAULT = new WreckTuning(List.of(128, 256), 1, 20);

    public WreckTuning {
        locatorRanges = List.copyOf(locatorRanges);
        if (locatorScanTicks < 1) {
            throw new IllegalArgumentException("a locator reads at least every tick, got " + locatorScanTicks);
        }
    }

    /** The locator's reach at {@code tier} (1 or more), in blocks. */
    public int locatorRange(int tier) {
        if (tier < 1 || tier > locatorRanges.size()) {
            throw new IllegalArgumentException("a locator has tier 1 to " + locatorRanges.size() + ", got " + tier);
        }
        return locatorRanges.get(tier - 1);
    }

    /** Whether a locator of {@code tier} finds another charter's wrecks too, and reads a wreck's hold. */
    public boolean locatorFindsAny(int tier) {
        return tier > locatorOwnAndUnownedTiers;
    }
}
