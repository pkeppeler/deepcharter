package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for the navigator's passive listening (#1028), read as {@code ListeningTuning.DEFAULT.thing()}. The part
 * costs no power and makes no noise: what it pays for is its price and that it hears only what moves, and only close.
 *
 * @param rangeBlocks how far from the pod a moving creature is heard, measured to the creature's feet: shorter than a
 *     ping's
 * @param intervalTicks ticks between two listens; a creature that moves is heard within this many ticks of coming in
 *     range
 * @param holdTicks ticks a contact stays on the scope after it was last heard, at the place it was last heard, so a
 *                      creature that pauses between steps does not blink out; at least {@code intervalTicks}, so one
 *                      heard on every listen never does
 * @param maxContacts   the most contacts the pod holds, the nearest first
 * @param sensorRangeBlocks how far the listener hears with the fossil sensor fitted (#1878): farther than alone, and
 *                      still short of a ping, which sees what stands still
 */
public record ListeningTuning(
        int rangeBlocks, int intervalTicks, int holdTicks, int maxContacts, int sensorRangeBlocks) {
    /**
     * (A) #1878: the fossil sensor lets the listener hear 20 blocks, two thirds of the way from its own 12 to a ping's
     * 24, so the reward is felt (a Drifter drawn by the drill is heard about 4 s sooner) and the ping keeps its reach.
     */
    private static final int SENSOR_RANGE = 20;

    /**
     * (A) The listener hears 12 blocks, half a ping's 24: a Drifter drawn by the drill is heard 11.7 blocks out, about
     * 6 s from the hull of a pod that has stopped (PodListeningTest, mechanics.md "Passive listening"), and the ping
     * still sees ore and caves the listener never does. It listens twice a second, and holds a contact 2 s after its
     * last sound.
     */
    public static final ListeningTuning DEFAULT = new ListeningTuning(12, 10, 40, 16, SENSOR_RANGE);


    public ListeningTuning {
        if (rangeBlocks < 1 || rangeBlocks >= SonarTuning.DEFAULT.rangeBlocks()) {
            throw new IllegalArgumentException("the listener hears 1 block or more and less far than a ping sees ("
                    + SonarTuning.DEFAULT.rangeBlocks() + "), got " + rangeBlocks);
        }
        if (sensorRangeBlocks <= rangeBlocks || sensorRangeBlocks >= SonarTuning.DEFAULT.rangeBlocks()) {
            throw new IllegalArgumentException("the fossil sensor hears farther than the listener alone ("
                    + rangeBlocks + ") and less far than a ping sees, got " + sensorRangeBlocks);
        }
        if (intervalTicks < 1 || holdTicks < intervalTicks || maxContacts < 1) {
            throw new IllegalArgumentException(
                    "the listener listens every tick or less often, holds a contact at least that long, and holds 1 or more");
        }
    }
}
