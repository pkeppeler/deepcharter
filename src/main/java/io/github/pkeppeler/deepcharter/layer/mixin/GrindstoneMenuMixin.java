package io.github.pkeppeler.deepcharter.layer.mixin;

import io.github.pkeppeler.deepcharter.layer.HandDrill;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A grindstone does not combine two drills (#1647, ADR 0131), as the anvil does not ({@code AnvilMenuMixin}). Target:
 * {@code GrindstoneMenu.mergeItems(ItemStack, ItemStack)}, at its head: an empty merge leaves no result.
 */
@Mixin(GrindstoneMenu.class)
public abstract class GrindstoneMenuMixin {
    @Inject(method = "mergeItems", at = @At("HEAD"), cancellable = true)
    private void deepcharter$noDrillMerging(ItemStack first, ItemStack second, CallbackInfoReturnable<ItemStack> cir) {
        if (HandDrill.bothDrills(first, second)) {
            cir.setReturnValue(ItemStack.EMPTY);
        }
    }
}
