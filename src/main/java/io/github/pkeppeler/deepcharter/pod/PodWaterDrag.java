package io.github.pkeppeler.deepcharter.pod;

/**
 * Water drags a pod's drive (#2163): while any of its box is in water it keeps {@link PodWaterTuning#driveShare} of
 * its speed, through the stats, as the sprint boost changes it. The fall, the rotor and the drill are left as they are.
 */
public final class PodWaterDrag {
    private PodWaterDrag() {}

    public static void init() {
        PodStats.MODIFY.register((pod, stats) -> pod.isInWater()
                ? stats.withHorizontalSpeed(stats.horizontalSpeed() * PodWaterTuning.DEFAULT.driveShare())
                : stats);
    }
}
