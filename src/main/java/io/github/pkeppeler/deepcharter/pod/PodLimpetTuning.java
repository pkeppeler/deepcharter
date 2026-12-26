package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;

/**
 * Tunables of limpets on a pod's hull (#921), read as {@code PodLimpetTuning.DEFAULT.thing()}. How they come is {@code
 * LimpetTuning}'s, and what a leak does is {@link PodWaterTuning}'s: a limpet only takes a level off the seals.
 *
 * @param most              limpets on one hull at most
 * @param crackSeconds      seconds a limpet sits on the hull of a pod under water with a person aboard before the seal
 *                          under it cracks
 * @param firstCrackSeconds the same for the first limpet a pod's crew has ever had on a hull
 * @param pressSeconds      seconds from when the cracks first leave the seals short until the water presses in and
 *                          costs hull
 * @param hullPerSecond     hull points a second each limpet costs from then, where the cracks leave the seals short
 * @param drySeconds        seconds out of the water after which every limpet lets go
 * @param airRows           rows of open water straight over a pod, at most, for its readout to name leaving the water
 * @param heatSeconds       seconds of sprint that heat the hull until every limpet lets go, by radiator tier; 0 for a
 *                          radiator that cannot, the stock one
 * @param armTicks          ticks the operator's arm takes from the press until it has a limpet off
 * @param armReloadTicks    ticks from the press until the arm can take the next
 */
public record PodLimpetTuning(
        int most,
        int crackSeconds,
        int firstCrackSeconds,
        int pressSeconds,
        float hullPerSecond,
        int drySeconds,
        int airRows,
        List<Integer> heatSeconds,
        int armTicks,
        int armReloadTicks) {
    /**
     * (A) 48 rows are 7 s of a stock engine's climb. Half a minute from the knock to the leak and half a minute more to
     * the first hull lost, so a pilot who reads the first line and goes about it at once pays nothing. 1.5 hull a
     * second for each is half a drifter's cloud, for as long as it is left: three on a tier 3 hull take 750 points in
     * under three minutes, and one on a stock Mole takes its 100 in about one.
     */
    public static final PodLimpetTuning DEFAULT =
            new PodLimpetTuning(3, 30, 60, 30, 1.5f, 3, 48, List.of(0, 8, 6, 5, 4, 3), 20, 40);

    public PodLimpetTuning {
        heatSeconds = List.copyOf(heatSeconds);
        if (most < 1
                || most > HullSpot.values().length
                || crackSeconds < 1
                || firstCrackSeconds < crackSeconds
                || pressSeconds < 1
                || !(hullPerSecond > 0f)
                || drySeconds < 1
                || airRows < 1
                || armTicks < 1
                || armReloadTicks <= armTicks) {
            throw new IllegalArgumentException("limpet tuning out of range");
        }
        if (heatSeconds.size() != ComponentTrack.RADIATOR.maxTier() + 1 || heatSeconds.getFirst() != 0) {
            throw new IllegalArgumentException(
                    "a hot hull needs a time for each radiator tier, and none for the stock one, got " + heatSeconds);
        }
        for (int tier = 1; tier < heatSeconds.size(); tier++) {
            if (heatSeconds.get(tier) < 1 || (tier > 1 && heatSeconds.get(tier) > heatSeconds.get(tier - 1))) {
                throw new IllegalArgumentException("a better radiator never heats the hull slower, got " + heatSeconds);
            }
        }
    }
}
