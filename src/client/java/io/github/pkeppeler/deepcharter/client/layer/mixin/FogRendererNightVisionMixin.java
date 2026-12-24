package io.github.pkeppeler.deepcharter.client.layer.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.pkeppeler.deepcharter.layer.LayerAttributes;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Night vision brightens the air fog's colour to a full channel. Under the surface that turns a near-black fog into bright
 * haze, and snaps to black where the fog is black, so the place says how much of it is left (#1201, ADR 0248).
 */
@Mixin(FogRenderer.class)
public class FogRendererNightVisionMixin {
    @ModifyExpressionValue(
            method = "computeFogColor",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/renderer/GameRenderer;nightVisionScale(Lnet/minecraft/world/entity/LivingEntity;F)F"))
    private float deepcharter$liftOnlyWhereThePlaceAllows(float scale, Camera camera, float partialTicks) {
        return scale * camera.attributeProbe().getValue(LayerAttributes.NIGHT_VISION_FOG_LIFT, partialTicks);
    }
}
