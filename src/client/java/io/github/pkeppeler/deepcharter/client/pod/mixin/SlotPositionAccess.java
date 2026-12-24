package io.github.pkeppeler.deepcharter.client.pod.mixin;

import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Moves a slot of the client's menu: the pod screen's narrow layout (#2365) puts the same slots elsewhere. A slot's
 * place only says where the client draws and clicks it; the server goes by the slot's index.
 */
@Mixin(Slot.class)
public interface SlotPositionAccess {
    @Mutable
    @Accessor("x")
    void deepcharter$setX(int x);

    @Mutable
    @Accessor("y")
    void deepcharter$setY(int y);
}
