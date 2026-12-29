package io.github.pkeppeler.deepcharter.creature;

import java.util.List;

/**
 * Tunables of how limpets come (#921), read as {@code LimpetTuning.DEFAULT.thing()}. What one does to a hull is {@code
 * PodLimpetTuning}'s and to a suit {@code SuitLimpetTuning}'s.
 *
 * @param warmTicks       ticks of drilling under water, since the pod came into the layer, before the first can come
 * @param checkTicks      ticks of drilling between two rolls
 * @param perMinute       limpets a minute of drilling draws, by zone of the layer from the top
 * @param digTicks        ticks of drilling that one block dug by hand under water counts as
 * @param coming          limpets on their way to one pod or person at once
 * @param areaCap         limpets at large, off any hull or suit, within {@code areaBlocks} of the drill, whoever drew
 *                        them: many pods in one place share it
 * @param areaBlocks      the reach of {@code areaCap}
 * @param minBlocks       how near the drill, at least, one appears on the rock
 * @param maxBlocks       how far off, at most
 * @param stirTicks       ticks it stirs on the rock, open and lit, before it lets go of it
 * @param speed           blocks a tick it swims
 * @param quietTicks      ticks without drilling after which one on its way stops where it is, listening
 * @param calmTicks       ticks without drilling after which it gives up
 * @param swimTicks       ticks it swims at most
 * @param reachBlocks     how near a hull or a suit it takes hold
 * @param personBlocks    how near one on its way to a pod turns to a person on foot in the water instead
 * @param shutTicks       ticks a shut one sinks before it is gone
 * @param convoyBlocks    blocks across from a wreck of Convoy Nine within which none is set out or seals on
 */
public record LimpetTuning(
        int warmTicks,
        int checkTicks,
        List<Double> perMinute,
        int digTicks,
        int coming,
        int areaCap,
        double areaBlocks,
        double minBlocks,
        double maxBlocks,
        int stirTicks,
        double speed,
        int quietTicks,
        int calmTicks,
        int swimTicks,
        double reachBlocks,
        double personBlocks,
        int shutTicks,
        double convoyBlocks) {
    /**
     * (A) 8 s of drilling under water before the first, so a pod that has just come down is left alone. A good pod's
     * dive there drills for about half a minute, by the balance model: at these rates it meets about one limpet in two
     * dives in the Seep and one a dive in the Basin. It swims 3 blocks a second: a pod's cruise in water is 2.4, its
     * sprint 4.8 and its climb 6.4, so leaving outruns it. Nothing hunts near the dead: 36 blocks is where the Drowned
     * Road's water fog ends, so no limpet comes where one view holds it and a wreck's lamps.
     */
    public static final LimpetTuning DEFAULT = new LimpetTuning(
            160, 100, List.of(1.2, 1.5, 1.8, 2.2), 40, 1, 6, 48, 8, 16, 60, 0.15, 20, 200, 600, 0.7, 5, 100, 36);

    private static final double TICKS_PER_MINUTE = 1200;

    public LimpetTuning {
        perMinute = List.copyOf(perMinute);
        if (warmTicks < 0
                || checkTicks < 1
                || perMinute.isEmpty()
                || perMinute.stream().anyMatch(rate -> !(rate > 0) || rate * checkTicks > TICKS_PER_MINUTE)
                || digTicks < 1
                || coming < 1
                || areaCap < coming
                || areaBlocks < maxBlocks
                || minBlocks <= 0
                || maxBlocks < minBlocks
                || stirTicks < 1
                || speed <= 0
                || quietTicks < 1
                || calmTicks < quietTicks
                || swimTicks < 1
                || reachBlocks <= 0
                || personBlocks <= 0
                || shutTicks < 1
                || !(convoyBlocks > 0)) {
            throw new IllegalArgumentException("limpet tuning out of range: " + perMinute);
        }
    }

    /** The chance that one roll in {@code zone} (0 is the top) sends one. */
    public double chance(int zone) {
        return perMinute.get(Math.min(zone, perMinute.size() - 1)) * checkTicks / TICKS_PER_MINUTE;
    }
}
