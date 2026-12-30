package io.github.pkeppeler.deepcharter.client.pod.mixin;

import io.github.pkeppeler.deepcharter.client.pod.CrewNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws no name over who rides in the player's own pod (#713, ADR 0100): from a second row, and on the hull in the
 * chase view, a name lies over the crosshair. The renderer works out the name in its state, so it is taken out there.
 */
@Mixin(AvatarRenderer.class)
public abstract class CrewNamesMixin {
    @Inject(
            method =
                    "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"))
    private void deepcharter$noNameAboard(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        if (CrewNames.hides(Minecraft.getInstance(), avatar)) {
            state.nameTag = null;
            state.scoreText = null;
        }
    }
}
