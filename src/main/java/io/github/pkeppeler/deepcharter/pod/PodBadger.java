package io.github.pkeppeler.deepcharter.pod;

/**
 * The Badger's lean toward the drill (#2164, SPEC section 7): every slab takes {@link BadgerTuning#drillTimeShare} of
 * the time it would take another chassis. A multiplier, so it registers in {@link PodStats#BASE} and scales the drill
 * part's own time, whatever its tier.
 */
public final class PodBadger {
    private PodBadger() {}

    static void init() {
        PodStats.MODIFY.register(
                PodStats.BASE,
                (pod, stats) -> pod.chassis().equals(Chassis.BADGER)
                        ? stats.withTicksPerHardness(stats.ticksPerHardness() * BadgerTuning.DEFAULT.drillTimeShare())
                        : stats);
    }
}
