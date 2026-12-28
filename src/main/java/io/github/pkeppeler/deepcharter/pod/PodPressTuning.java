package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for the brick press (#2508), read as {@code PodPressTuning.DEFAULT.thing()}. What a brick takes of spoil is
 * the ore processor's ({@link PodLiningTuning#spoilPerBrick}).
 *
 * @param batch         the most slag bricks one press of the button makes
 * @param ticksPerBrick server ticks a brick takes, during which the pod has to stand still
 */
public record PodPressTuning(int batch, int ticksPerBrick) {
    /** (A) 8 bricks fill a third of a stock rack, and four batches empty a full hopper: 3.2 seconds each. */
    public static final PodPressTuning DEFAULT = new PodPressTuning(8, 8);

    public PodPressTuning {
        if (batch < 1 || ticksPerBrick < 1) {
            throw new IllegalArgumentException("a batch and its time must be at least 1");
        }
    }

    /** The seconds a whole batch takes. */
    public float batchSeconds() {
        return batch * ticksPerBrick / 20f;
    }
}
