package io.github.pkeppeler.deepcharter.transmission;

/**
 * When Hal speaks, read as {@code RadioTuning.DEFAULT.thing()}.
 *
 * @param drivingSpeed horizontal blocks per tick at which a pod that is not flying counts as driving
 * @param sightBlocks how near the colony's centre, along the ground, the dark town is in sight
 * @param earshotBlocks how near their first pod a player on foot still hears its radio
 */
public record RadioTuning(double drivingSpeed, int sightBlocks, int earshotBlocks) {
    public static final RadioTuning DEFAULT = new RadioTuning(0.05, 96, 24);

    public RadioTuning {
        if (drivingSpeed <= 0 || sightBlocks <= 0 || earshotBlocks <= 0) {
            throw new IllegalArgumentException(
                    "radio tuning must be positive: " + drivingSpeed + ", " + sightBlocks + ", " + earshotBlocks);
        }
    }
}
