package io.github.pkeppeler.deepcharter.creature.warden;

/**
 * Tunables of Checkpoint's wardens, read as {@code WardenTuning.DEFAULT.thing()} (#930).
 *
 * @param watchBlocks blocks within which one turns to whoever is nearest
 * @param haltBlocks  blocks within which it refuses somebody, once for each time they come near
 * @param refuseTicks ticks its palm is up
 * @param waveTicks   ticks it then waves them through
 * @param turnDegrees the most it turns in a tick
 */
public record WardenTuning(double watchBlocks, double haltBlocks, int refuseTicks, int waveTicks, float turnDegrees) {
    public static final WardenTuning DEFAULT = new WardenTuning(24, 16, 50, 70, 5f);

    public WardenTuning {
        if (haltBlocks <= 0
                || watchBlocks < haltBlocks
                || refuseTicks < 1
                || waveTicks < 1
                || !(turnDegrees > 0 && turnDegrees <= 180)) {
            throw new IllegalArgumentException("a warden is out of range: " + this);
        }
    }
}
