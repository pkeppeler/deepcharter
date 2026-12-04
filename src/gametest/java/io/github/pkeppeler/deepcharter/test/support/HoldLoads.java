package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Puts ore in a pod's hold the way the drill does, through {@link PodCargo#tryAdd}, and says whether it went in, read
 * from the slots the hold holds: a test checks what the hold kept, not a value production never reads.
 */
public final class HoldLoads {
    private HoldLoads() {}

    /** Puts {@code ore} in the hold at its own mass; whether the hold took it. */
    public static boolean add(PodEntity pod, ItemStack ore) {
        int before = pod.cargo().occupied();
        pod.cargo().tryAdd(pod, ore);
        return pod.cargo().occupied() > before;
    }

    /** Puts {@code ore} in the hold at {@code mass}; whether the hold took it. */
    public static boolean add(PodEntity pod, ItemStack ore, float mass) {
        int before = pod.cargo().occupied();
        pod.cargo().tryAdd(pod, ore, mass);
        return pod.cargo().occupied() > before;
    }
}
