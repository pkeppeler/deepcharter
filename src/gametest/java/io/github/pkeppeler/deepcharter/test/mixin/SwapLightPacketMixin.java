package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.test.support.SwapLightOrder;
import java.util.function.Supplier;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells {@link SwapLightOrder} when a packet with light is built and recorded. Inert unless a test sets an order. */
@Mixin(value = LightSync.class, remap = false)
public abstract class SwapLightPacketMixin {
    @Inject(
            method = "printed",
            at = @At(value = "INVOKE", target = "Ljava/util/function/Supplier;get()Ljava/lang/Object;"))
    private static void deepcharter$building(
            ServerLevel level, ChunkPos chunk, Supplier<?> build, CallbackInfoReturnable<?> cir) {
        SwapLightOrder.building(level, chunk);
    }

    @Inject(method = "seamSent", at = @At("HEAD"))
    private static void deepcharter$recordingSeam(
            ServerPlayer player, ServerLevel level, ChunkPos chunk, LightSync.Printed<?> sent, CallbackInfo ci) {
        SwapLightOrder.recordingSeam(level, chunk);
    }

    @Inject(method = "seamSent", at = @At("RETURN"))
    private static void deepcharter$recordedSeam(
            ServerPlayer player, ServerLevel level, ChunkPos chunk, LightSync.Printed<?> sent, CallbackInfo ci) {
        SwapLightOrder.recordedSeam(level, chunk);
    }

    @Inject(method = "sendLight", at = @At("HEAD"))
    private static void deepcharter$recordingLight(
            ServerPlayer player, LightSync.Printed<ClientboundLightUpdatePacket> sent, CallbackInfo ci) {
        SwapLightOrder.recordingLight(
                player.level(), new ChunkPos(sent.packet().x(), sent.packet().z()));
    }
}
