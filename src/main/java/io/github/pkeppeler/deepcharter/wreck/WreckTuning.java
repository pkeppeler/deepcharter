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
 * @param convoyTicks ticks between two looks at the head of Convoy Nine (#2550), and at the Badger's shrine (#2551),
 *     which goes by this and the next three as well
 * @param convoyNear a player this near the head, in blocks, has the Hauler set there: past the locator's first tier
 * @param convoyUnseen a later Hauler is set only with nobody this near the head, past where the road's water hides it
 * @param convoyHeld ticks for which a find that was towed from the head, and is not restored yet, keeps the next from
 *     being set: 20 minutes, a tow home and a stop on the way
 * @param convoyFloor rows of the Drowned Road's floor over the zone's lowest, about: what a locator says of a head
 *     nobody has been to
 * @param convoyAnswers a ping this near the head, in blocks across, is answered with the hymn
 * @param convoyHymnNear a player this near the head hears the hymn from it with no sonar
 * @param convoyHymnTicks how long the hymn plays, which must match its file (test_soundgen.py)
 * @param convoyRestTicks ticks of quiet between two rounds of it at the head
 */
public record WreckTuning(
        List<Integer> locatorRanges,
        int locatorOwnAndUnownedTiers,
        int locatorScanTicks,
        int convoyTicks,
        double convoyNear,
        double convoyUnseen,
        int convoyHeld,
        int convoyFloor,
        int convoyAnswers,
        double convoyHymnNear,
        int convoyHymnTicks,
        int convoyRestTicks) {
    public static final WreckTuning DEFAULT =
            new WreckTuning(List.of(128, 256), 1, 20, 20, 128, 48, 24_000, 10, 192, 48, 332, 200);

    public WreckTuning {
        locatorRanges = List.copyOf(locatorRanges);
        if (locatorScanTicks < 1) {
            throw new IllegalArgumentException("a locator reads at least every tick, got " + locatorScanTicks);
        }
        if (convoyTicks < 1 || !(convoyUnseen < convoyNear)) {
            throw new IllegalArgumentException(
                    "a Hauler is set out of sight of a player who is near: " + convoyUnseen + " against " + convoyNear);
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
