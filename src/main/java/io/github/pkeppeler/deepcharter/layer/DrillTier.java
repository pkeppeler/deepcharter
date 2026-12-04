package io.github.pkeppeler.deepcharter.layer;

import java.util.List;

/**
 * One drill of the hand tool ladder ({@link HandDrill}, #1647).
 *
 * @param uses          blocks it breaks before it wears out: its durability, one point a block
 * @param ticksPerLayer ticks it takes on any natural rock of each layer it reaches, layer 1 first; a deeper layer
 *     is beyond its reach and refuses it
 */
public record DrillTier(int uses, List<Integer> ticksPerLayer) {
    public DrillTier {
        ticksPerLayer = List.copyOf(ticksPerLayer);
        if (uses < 1 || ticksPerLayer.isEmpty()) {
            throw new IllegalArgumentException("a drill needs a use and a layer it reaches");
        }
        for (int ticks : ticksPerLayer) {
            if (ticks < 1) {
                throw new IllegalArgumentException("a drill takes at least a tick a block, got " + ticks);
            }
        }
    }

    /** The deepest layer it cuts. */
    public int reach() {
        return ticksPerLayer.size();
    }
}
