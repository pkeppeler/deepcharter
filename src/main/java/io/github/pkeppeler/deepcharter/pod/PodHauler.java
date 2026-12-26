package io.github.pkeppeler.deepcharter.pod;

/**
 * The Hauler's lean toward cargo (#2550, SPEC section 7): its frame bears more of what is in the hold, so {@link
 * HaulerTuning#oreWeightShare} of what another chassis would lift with the same bay is on its rotor. A multiplier, so
 * it registers in {@link PodStats#BASE} and scales the bay's own share, whatever its tier. Its hull is thicker by
 * {@link HaulerTuning#hullTimes}, for the longer dives that fill such a hold.
 */
public final class PodHauler {
    private PodHauler() {}

    static void init() {
        PodStats.MODIFY.register(
                PodStats.BASE,
                (pod, stats) -> pod.chassis().equals(Chassis.HAULER)
                        ? stats.withOreWeightShare(stats.oreWeightShare() * HaulerTuning.DEFAULT.oreWeightShare())
                                .withMaxHull(stats.maxHull() * HaulerTuning.DEFAULT.hullTimes())
                        : stats);
    }
}
