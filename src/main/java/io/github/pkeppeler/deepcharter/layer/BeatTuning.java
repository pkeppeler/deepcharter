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
 * @param jar       the share of a whole hull that one jar takes, by the tier of the breach brace, stock first
 */
public record BeatTuning(List<Integer> periods, int stroke, int forgiven, int swell, int grace, List<Float> jar) {
    /**
     * (A) A beat every 12 s in the vaults and every 4 on the Floor of Bones. A pilot who hears it lets go for a second
     * and pays nothing, whatever the brace. Two misses end a whole pod and one never does, and the first brace, which
     * is for the crusts, changes nothing. Brace 2 makes a miss one to feel and live with, and brace 3 digs through.
     */
    public static final BeatTuning DEFAULT =
            new BeatTuning(List.of(240, 200, 108, 80), 14, 4, 40, 50, List.of(0.5f, 0.5f, 0.032f, 0.008f));

    public BeatTuning {
        periods = List.copyOf(periods);
        jar = List.copyOf(jar);
        if (stroke < 1 || forgiven < 0 || forgiven >= stroke || swell < 1 || grace <= stroke) {
            throw new IllegalArgumentException(
                    "a slab keeps its cut for longer than a stroke, and a stroke is longer than what it forgives");
        }
        for (int zone = 0; zone < periods.size(); zone++) {
            if (periods.get(zone) <= swell + stroke || (zone > 0 && periods.get(zone) > periods.get(zone - 1))) {
                throw new IllegalArgumentException("the beat quickens on the way down, got " + periods);
            }
        }
        for (int tier = 0; tier < jar.size(); tier++) {
            if (!(jar.get(tier) > 0f) || (tier > 0 && jar.get(tier) > jar.get(tier - 1))) {
                throw new IllegalArgumentException("a better brace pays no more for a beat, got " + jar);
            }
        }
        if (periods.isEmpty() || jar.isEmpty() || !(jar.getFirst() < 1f)) {
            throw new IllegalArgumentException("a beat needs a period, a cost and a share under a whole hull");
        }
    }

    /** The share of a whole hull that a jar takes behind a brace of {@code tier}. */
    public float share(int tier) {
        return jar.get(Math.clamp(tier, 0, jar.size() - 1));
    }
}
