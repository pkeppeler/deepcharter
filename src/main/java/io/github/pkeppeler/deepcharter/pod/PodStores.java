package io.github.pkeppeler.deepcharter.pod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * Everything a pod holds as items, in one place, for whoever ends a pod: the hold, the fuel slot, the spoil hopper,
 * the slag rack and the strongbox. A new store is added here, so that no site that discards a pod can forget it.
 */
public final class PodStores {
    private PodStores() {}

    /**
     * Server only: empties every store of {@code pod} and returns what they held. A store whose saved data cannot be
     * read is left as it is; {@code Wrecks.holdsUnreadable} holds back whoever must not destroy one.
     */
    public static List<ItemStack> takeAll(PodEntity pod, HoldReason why) {
        List<ItemStack> held = new ArrayList<>();
        if (pod.cargo().isReadable()) {
            held.addAll(pod.cargo().takeAll(pod, why));
        }
        if (PodFuelSlot.isReadable(pod)) {
            Container slot = PodFuelSlot.container(pod);
            ItemStack fuel = slot.removeItemNoUpdate(0);
            slot.setChanged();
            if (!fuel.isEmpty()) {
                held.add(fuel);
            }
        }
        held.addAll(PodLining.takeStores(pod));
        if (PodStrongbox.readable(pod).isPresent()) {
            held.addAll(PodStrongbox.takeAll(pod));
        }
        return held;
    }

    /** Whether every store of {@code pod} can be read and holds nothing. */
    public static boolean isEmpty(PodEntity pod) {
        return pod.cargo().isReadable()
                && pod.cargo().occupied() == 0
                && PodFuelSlot.isReadable(pod)
                && PodFuelSlot.container(pod).isEmpty()
                && PodLining.readable(pod)
                        .filter(state -> state.spoil() == 0 && state.bricks() == 0)
                        .isPresent()
                && PodStrongbox.readable(pod)
                        .filter(box -> !box.holdsAnything())
                        .isPresent();
    }
}
