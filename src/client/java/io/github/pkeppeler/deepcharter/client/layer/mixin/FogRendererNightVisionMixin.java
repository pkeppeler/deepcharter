package io.github.pkeppeler.deepcharter.client.layer.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.pkeppeler.deepcharter.layer.LayerAttributes;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Scales night vision's brightening of the air fog by {@link LayerAttributes#NIGHT_VISION_FOG_LIFT}. */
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
