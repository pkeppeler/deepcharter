package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.outpost.RatingTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;

/**
 * Tunables for a pod in water and its cab's seals (#2163), read as {@code PodWaterTuning.DEFAULT.thing()}. The rules
 * are in mechanics.md, The pod under water.
 *
 * @param sealByHullTier   the pressure rating the cab's seals hold, for each hull tier from the stock hull (index 0) to
 *                         the track's top; the depth's pressure ({@code RatingTuning}) above it leaks the cab
 * @param leakHullShare    the share of the pod's most hull under which the seals leak at any depth
 * @param leakAirShare     how fast a leaking cab lets a submerged rider's air run down, as a share of open water's rate
 * @param driveShare       the share of its drive a pod keeps while it touches water
 * @param urgentAirSeconds the seconds of air left at and under which the HUD's air line turns urgent
 * @param cueQuietSeconds  the seconds a leak, or a red air line, has to be gone before its sound plays again
 */
public record PodWaterTuning(
        List<Integer> sealByHullTier,
        float leakHullShare,
        float leakAirShare,
        float driveShare,
        int urgentAirSeconds,
        int cueQuietSeconds) {
    /**
     * (A) The stock hull seals to pressure 2, all of layer 3 (RatingTuning), and so does every hull a Mole can fit.
     * Hull tier 3, a Prospector's best, seals to 3, one step above layer 3 as each layer's rock has been one above the
     * last; tier 5 seals to 4 and tier 6, the top, to the highest level a depth can ask. Under a quarter of its hull a
     * pod leaks anywhere. A leaking cab floods at half open water's rate: 30 s of air, not 15, and the last 10 of them
     * are urgent. In water a pod drives at 60%. A pod that
     * bobs at the surface is out of the water for a second or two at a time, so a cue waits 10 s before it plays again.
     */
    public static final PodWaterTuning DEFAULT =
            new PodWaterTuning(List.of(2, 2, 2, 3, 3, 4, 5), 0.25f, 0.5f, 0.6f, 10, 10);

    public PodWaterTuning {
        sealByHullTier = List.copyOf(sealByHullTier);
        if (sealByHullTier.size() != ComponentTrack.HULL.maxTier() + 1) {
            throw new IllegalArgumentException("the seals need a rating for the stock hull and each of the "
                    + ComponentTrack.HULL.maxTier() + " hull tiers, got " + sealByHullTier.size());
        }
        if (sealByHullTier.getFirst() < 0) {
            throw new IllegalArgumentException("a seal rating is not negative, got " + sealByHullTier.getFirst());
        }
        for (int i = 1; i < sealByHullTier.size(); i++) {
            if (sealByHullTier.get(i) < sealByHullTier.get(i - 1)) {
                throw new IllegalArgumentException("a better hull never seals less: tier " + i + " seals "
                        + sealByHullTier.get(i) + ", tier " + (i - 1) + " " + sealByHullTier.get(i - 1));
            }
        }
        if (sealByHullTier.getLast() < RatingTuning.DEFAULT.maxLevel()) {
            throw new IllegalArgumentException("the top hull must seal every depth, level "
                    + RatingTuning.DEFAULT.maxLevel() + ", got " + sealByHullTier.getLast());
        }
        if (!(leakHullShare >= 0f && leakHullShare < 1f)) {
            throw new IllegalArgumentException("the leak's hull share is from 0 to under 1, got " + leakHullShare);
        }
        if (!(leakAirShare > 0f && leakAirShare <= 1f)) {
            throw new IllegalArgumentException(
                    "a leak lets air out above 0 and at most open water's rate, got " + leakAirShare);
        }
        if (!(driveShare > 0f && driveShare <= 1f)) {
            throw new IllegalArgumentException(
                    "the drive's share in water is above 0 and at most 1, got " + driveShare);
        }
        if (urgentAirSeconds < 0) {
            throw new IllegalArgumentException("the urgent air seconds are not negative, got " + urgentAirSeconds);
        }
        if (cueQuietSeconds < 0) {
            throw new IllegalArgumentException("the cue's quiet seconds are not negative, got " + cueQuietSeconds);
        }
    }

    /** The pressure the seals of a pod with a hull of {@code tier} (0 for the stock hull) hold. */
    public int seal(int tier) {
        return sealByHullTier.get(tier);
    }

    /**
     * The lowest hull tier whose seals hold {@code pressure}.
     *
     * @throws IllegalArgumentException for a pressure above every tier's seal, which no depth asks: the top tier seals
     *     the highest level a tag can give
     */
    public int tierSealing(int pressure) {
        for (int tier = 0; tier < sealByHullTier.size(); tier++) {
            if (sealByHullTier.get(tier) >= pressure) {
                return tier;
            }
        }
        throw new IllegalArgumentException("no hull tier seals pressure " + pressure);
    }
}
