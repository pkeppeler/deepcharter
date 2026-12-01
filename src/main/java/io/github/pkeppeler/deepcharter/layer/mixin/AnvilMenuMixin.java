package io.github.pkeppeler.deepcharter.layer.mixin;

import io.github.pkeppeler.deepcharter.layer.HandDrill;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An anvil does not combine two drills (#1647, ADR 0131): a drill's uses are what it was bought for, and vanilla would
 * merge two worn ones into one with a bonus. Target: {@code AnvilMenu.createResult()}, at its head; no Fabric event
 * reaches it. Renaming a single drill still works.
 */
@Mixin(AnvilMenu.class)
public abstract class AnvilMenuMixin {
    @Shadow
    @Final
    private DataSlot cost;

    @Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
    private void deepcharter$noDrillCombining(CallbackInfo ci) {
        ItemCombinerMenuAccess menu = (ItemCombinerMenuAccess) this;
        Container inputs = menu.deepcharter$inputSlots();
        if (HandDrill.bothDrills(inputs.getItem(0), inputs.getItem(1))) {
            menu.deepcharter$resultSlots().setItem(0, ItemStack.EMPTY);
            cost.set(0);
            ci.cancel();
        }
    }
}
