package io.github.pkeppeler.deepcharter.pod;

import java.util.Collections;
import java.util.List;

/**
 * Tunables for the strain on a lining that holds lava back (#715), read as {@code LiningStrainTuning.DEFAULT.thing()}.
 *
 * @param limitSeconds  seconds a crewed pod spends beside such a lining until a brick cracks, by layer from the first;
 *                      0 for a layer where none does. A layer below the last entry has the last one's
 * @param lookTicks     ticks between two looks at the lining round a pod
 * @param fusedSlower   how many times as long a lining of fused brick alone takes
 * @param runOff        times as fast as strain grows that it runs off, away from every such lining
 * @param fusingTier    the liner tier from which a pod fuses the brick it lays
 * @param stillSpeed    blocks a tick at which a pod off the ground still counts as beside the lining, at most
 * @param placeReach    blocks from the first brick re-lined at a place within which a pod is still there, and from a
 *                      cracking one within which a person on foot is told
 * @param mostDoublings times that re-lining a place doubles its limit, at most
 * @param warnTicks     ticks from the hairline to the warning
 * @param weepTicks     ticks from the hairline to the first spit of lava
 * @param spitEvery     ticks from one spit to the next
 * @param spitTicks     ticks a spit lasts
 * @param returnTicks   ticks from when somebody climbs in beside a cracked brick to the next spit, at least, if nobody
 *                      had been aboard for as long
 * @param closeTicks    ticks from one look whether a pod still works an open crack to the next
 * @param aloneTicks    ticks from the hairline for which a crack keeps the Scabs (#931) from setting out, at most
 * @param waitTicks     ticks that a wall about to crack waits for the Scabs and their lid, at most: a lid lies for 4000
 *                      once they have gone
 * @param spitDamage    health a spit takes from a person on foot in it, once
 */
public record LiningStrainTuning(
        List<Integer> limitSeconds,
        int lookTicks,
        int fusedSlower,
        int runOff,
        int fusingTier,
        double stillSpeed,
        int placeReach,
        int mostDoublings,
        int warnTicks,
        int weepTicks,
        int spitEvery,
        int spitTicks,
        int returnTicks,
        int closeTicks,
        int aloneTicks,
        int waitTicks,
        float spitDamage) {
    /**
     * (A) None in layers 1 to 4. A straight bore spends about 41 s beside lava that its lining holds in layer 5 and
     * 17 s in layer 6 (rows measured, at 1.7 s a slab), so 60 and 20 make about one crack on the way down. The warning
     * stands 6 s before the first lava.
     */
    public static final LiningStrainTuning DEFAULT = new LiningStrainTuning(
            List.of(0, 0, 0, 0, 60, 20), 20, 2, 2, 2, 0.2, 8, 4, 120, 240, 60, 30, 60, 40, 1200, 4800, 4f);

    /** The least time a warning stands before lava, in ticks. */
    private static final int LEAST_WARNING = 100;

    public LiningStrainTuning {
        limitSeconds = List.copyOf(limitSeconds);
        if (limitSeconds.isEmpty() || limitSeconds.stream().anyMatch(seconds -> seconds < 0)) {
            throw new IllegalArgumentException("a layer's limit is 0 seconds or more, got " + limitSeconds);
        }
        if (lookTicks < 1
                || fusedSlower < 1
                || runOff < 1
                || fusingTier < 1
                || !(stillSpeed >= 0)
                || placeReach < 0
                || mostDoublings < 0
                || warnTicks < 0
                || weepTicks - warnTicks < LEAST_WARNING
                || spitTicks < 1
                || spitEvery <= spitTicks
                || returnTicks < 0
                || closeTicks < 1
                || aloneTicks < weepTicks
                || waitTicks < 0
                || !(spitDamage >= 0f)) {
            throw new IllegalArgumentException("lining strain tuning out of range");
        }
    }

    /** Ticks away from every such lining in which a whole limit's strain runs off, in {@code layer}. */
    int runOffTicks(int layer) {
        int limit = limitTicks(layer, 0);
        // Where nothing strains, as where it takes longest.
        return (limit > 0 ? limit : Collections.max(limitSeconds) * 20) / runOff;
    }

    /** Ticks beside a lining until a brick cracks, at a place re-lined {@code relined} times; 0 where none does. */
    public int limitTicks(int layer, int relined) {
        if (layer < 1) {
            return 0;
        }
        return (limitSeconds.get(Math.min(layer, limitSeconds.size()) - 1) * 20) << Math.min(relined, mostDoublings);
    }
}
