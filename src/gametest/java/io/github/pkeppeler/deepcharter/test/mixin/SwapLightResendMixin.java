package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.layer.SeamSender;
import io.github.pkeppeler.deepcharter.test.support.SwapLightOrder;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells {@link SwapLightOrder} where the resend of a carve is. Inert unless a test sets an order. */
@Mixin(value = SeamSender.class, remap = false)
public abstract class SwapLightResendMixin {
    @Inject(
            method = "resendCarved",
            at = @At(value = "INVOKE", target = "Lio/github/pkeppeler/deepcharter/layer/LightSync;seamSent"))
    private static void deepcharter$recording(
            List<ServerPlayer> riders, ServerLevel to, ChunkPos arrival, CallbackInfoReturnable<Boolean> cir) {
        SwapLightOrder.recordingSeam(to, arrival);
    }

    @Inject(method = "resendCarved", at = @At("RETURN"))
    private static void deepcharter$sent(
            List<ServerPlayer> riders, ServerLevel to, ChunkPos arrival, CallbackInfoReturnable<Boolean> cir) {
        SwapLightOrder.release(to, arrival);
    }
}
