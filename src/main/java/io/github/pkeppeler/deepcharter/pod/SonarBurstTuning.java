package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables of the navigator's sonar burst (#928), read as {@code SonarBurstTuning.DEFAULT.thing()}.
 *
 * @param powerLitres   litres a burst takes from the tank
 * @param cooldownTicks ticks after one before the next
 * @param stunBlocks    how far off a Listener is stunned
 * @param stunTicks     ticks it is stunned
 * @param noiseBlocks   how far the burst is heard by everything else that hears a ping, and by drifters
 * @param wakeTicks     ticks that drifters go on hearing it
 * @param holdTicks     ticks the ping key is held for one
 */
public record SonarBurstTuning(
        float powerLitres,
        int cooldownTicks,
        int stunBlocks,
        int stunTicks,
        int noiseBlocks,
        int wakeTicks,
        int holdTicks) {
    /** (A) Five pings' power, every half minute, for five seconds: enough for the last ore, not for a shift. */
    public static final SonarBurstTuning DEFAULT = new SonarBurstTuning(2f, 600, 24, 100, 64, 200, 20);

    public SonarBurstTuning {
        if (!(powerLitres > 0f)
                || cooldownTicks <= stunTicks
                || stunBlocks < 1
                || stunTicks < 1
                || noiseBlocks <= stunBlocks
                || wakeTicks < 1
                || holdTicks < 1) {
            throw new IllegalArgumentException(
                    "a burst costs power, is heard farther than it stuns, and does not hold anything for good");
        }
    }
}
