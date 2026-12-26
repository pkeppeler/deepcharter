package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for hand lining (#313), read as {@code PodLiningTuning.DEFAULT.thing()}. A drill keeps one spoil for each block of waste
 * rock it bores; the ore processor fuses spoil into slag brick, for no money (#363); a seated pilot places the brick round the pod's slab.
 *
 * @param spoilCapacity  the most spoil a pod's bay keeps; a drill past it loses the rock, as it does ore past a full bay
 * @param spoilPerBrick  spoil the processor takes for one slag brick
 * @param bricksPerSlot  the most slag brick one slot of the rack holds; the rack's tier says how much it holds in all
 *                       ({@link PodLining#rackSize}, #2311), and so how many slots it has
 * @param ticksPerBrick  server ticks the pilot takes to place one brick, during which the pod holds still
 * @param spoilMass      pod mass of one spoil, which cuts lift like ore does
 * @param brickMass      pod mass of one brick in the rack
 */
public record PodLiningTuning(
        int spoilCapacity, int spoilPerBrick, int bricksPerSlot, int ticksPerBrick, float spoilMass, float brickMass) {
    /** A slot holds 24 bricks, all of a stock rack, so a bay's 32 bricks fill that and 8 go to the pack (#442). */
    public static final PodLiningTuning DEFAULT = new PodLiningTuning(64, 2, 24, 8, 0.1f, 0.2f);

    public PodLiningTuning {
        if (spoilCapacity < 1 || spoilPerBrick < 1 || bricksPerSlot < 1 || ticksPerBrick < 1) {
            throw new IllegalArgumentException("lining capacities, ratio and time must be at least 1");
        }
        if (!(spoilMass >= 0f) || !(brickMass >= 0f)) {
            throw new IllegalArgumentException("lining masses must be numbers, not negative");
        }
    }
}
