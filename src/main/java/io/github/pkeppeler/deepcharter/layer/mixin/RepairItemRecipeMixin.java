package io.github.pkeppeler.deepcharter.layer.mixin;

import io.github.pkeppeler.deepcharter.layer.HandDrill;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RepairItemRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The crafting grid does not repair a drill with another (#1647, ADR 0131), as the anvil and the grindstone do not.
 * Target: {@code RepairItemRecipe.canCombine(ItemStack, ItemStack)}, at its head.
 */
@Mixin(RepairItemRecipe.class)
public abstract class RepairItemRecipeMixin {
    @Inject(method = "canCombine", at = @At("HEAD"), cancellable = true)
    private static void deepcharter$noDrillRepair(
            ItemStack first, ItemStack second, CallbackInfoReturnable<Boolean> cir) {
        if (HandDrill.bothDrills(first, second)) {
            cir.setReturnValue(false);
        }
    }
}
