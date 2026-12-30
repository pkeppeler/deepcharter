package io.github.pkeppeler.deepcharter.pod;

import net.minecraft.core.BlockPos;

/** Puts a crack in a lining, and its waiting, where a test needs them: they are the pod's own business. */
public final class CrackProbe {
    private CrackProbe() {}

    /** A crack of the brick at {@code brick} is at work beside {@code pod}, {@code ticks} after its hairline. */
    public static void crack(PodEntity pod, BlockPos brick, int ticks) {
        pod.setAttached(LiningStrain.CRACK, new LiningStrain.Crack(brick, ticks, 0, 0));
    }

    /** The wall beside {@code pod} has waited {@code ticks} for the Scabs. */
    public static void waited(PodEntity pod, int ticks) {
        pod.setAttached(LiningStrain.WAITS, pod.level().getGameTime() - ticks);
    }
}
