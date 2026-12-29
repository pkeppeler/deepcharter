package io.github.pkeppeler.deepcharter.client.creature.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.pkeppeler.deepcharter.creature.recovery.Shackle;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A Recovery unit's shackle leaves the view as wide as it was (#930, ADR 0322): the game works the field of view out
 * from the walking speed, which the shackle sets to nothing.
 */
@Mixin(AbstractClientPlayer.class)
abstract class ShackledViewMixin {
    @ModifyExpressionValue(
            method = "getFieldOfViewModifier",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/player/AbstractClientPlayer;getAttributeValue(Lnet/minecraft/core/Holder;)D"))
    private double deepcharter$withoutTheShackle(double speed) {
        return Shackle.speedForTheView((AbstractClientPlayer) (Object) this, speed);
    }
}
