package io.github.pkeppeler.deepcharter.pod;

import net.minecraft.world.level.block.state.BlockState;

/**
 * What {@link HotRock} does after a slab, for a test that counts its lines over a time no drill has to bore through.
 */
public final class TestHotRock {
    private TestHotRock() {}

    public static void bored(PodEntity pod, BlockState rock) {
        HotRock.bored(pod, rock);
    }
}
