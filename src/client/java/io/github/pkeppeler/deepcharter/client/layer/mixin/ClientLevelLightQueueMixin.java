package io.github.pkeppeler.deepcharter.client.layer.mixin;

import io.github.pkeppeler.deepcharter.client.layer.LightQueueRecheck;
import java.util.Deque;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands {@link LightQueueRecheck} each block the server sets and each entry of the client's light queue (#1890, ADR
 * 0155). Targets, each at its head: {@code setServerVerifiedBlockState(BlockPos, BlockState, int)V}, which every block
 * the server sends goes through ({@code handleBlockUpdate}, {@code handleChunkBlocksUpdate}), and {@code
 * queueLightUpdate(Runnable)V}, the one way into the queue.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelLightQueueMixin {
    @Shadow
    @Final
    private Deque<Runnable> lightUpdateQueue;

    @Inject(
            method =
                    "setServerVerifiedBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)V",
            at = @At("HEAD"))
    private void deepcharter$recheckBehindQueue(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
        LightQueueRecheck.serverSet((ClientLevel) (Object) this, pos, lightUpdateQueue.isEmpty());
    }

    @Inject(method = "queueLightUpdate(Ljava/lang/Runnable;)V", at = @At("HEAD"))
    private void deepcharter$closeBatch(Runnable update, CallbackInfo ci) {
        LightQueueRecheck.queued((ClientLevel) (Object) this);
    }
}
