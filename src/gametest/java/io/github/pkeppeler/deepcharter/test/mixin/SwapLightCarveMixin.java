package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.layer.BreachService;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.test.support.SwapLightOrder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@link SwapLightOrder} that a crossing is about to carve. Inert unless a test sets an order. */
@Mixin(value = BreachService.class, remap = false)
public abstract class SwapLightCarveMixin {
    @Inject(method = "carve", at = @At("HEAD"))
    private static void deepcharter$carving(ServerLevel level, BlockPos bottom, LayerTuning tuning, CallbackInfo ci) {
        SwapLightOrder.carving(level, ChunkPos.containing(bottom));
    }
}
