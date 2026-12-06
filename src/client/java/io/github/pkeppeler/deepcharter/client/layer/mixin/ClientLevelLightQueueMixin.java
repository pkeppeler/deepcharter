package io.github.pkeppeler.deepcharter.client.layer.mixin;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Deque;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps the client's light right for a block the server changes while light it was sent earlier is still queued
 * (#1890, ADR 0155). The client sets a packet's blocks at once but queues its light, and {@code pollLightUpdates}
 * drains that queue a share a frame (the larger of 10 entries and a tenth of the queue, or all of it at 1,000 entries).
 * The server read that light before the change, and when it is applied it replaces what the client's light engine made
 * of the change. A chunk whose light is still queued has its light off, so the engine drops a check in it outright
 * ({@code checkNode} returns while the section stores no light). Vanilla sends light packets only to players at the
 * edge of their view, so nothing corrects the client.
 *
 * <p>So a block the server sets while the queue holds anything is checked again from the back of the queue: the queue
 * runs in order, so the check runs after every light the client was sent before the change. It first runs the light
 * engine, which stores that light only after the checks of a run, then recomputes the block's light from what the
 * client holds, as the server's engine did. Blocks set one after another, with nothing else
 * queued between them, share one entry. With the queue empty the engine's own check of the block stands.
 *
 * <p>Targets, each at its head: {@code setServerVerifiedBlockState(BlockPos, BlockState, int)V}, which every block the
 * server sends goes through ({@code handleBlockUpdate}, {@code handleChunkBlocksUpdate}), and {@code
 * queueLightUpdate(Runnable)V}, the one way into the queue. Client thread only.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelLightQueueMixin {
    @Shadow
    @Final
    private Deque<Runnable> lightUpdateQueue;

    /** The batch at the back of the queue, which a block set now joins; null once anything else is queued. */
    @Unique
    private @Nullable LongSet deepcharter$openBatch;

    @Inject(
            method =
                    "setServerVerifiedBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)V",
            at = @At("HEAD"))
    private void deepcharter$recheckBehindQueue(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
        if (lightUpdateQueue.isEmpty()) {
            return;
        }
        LongSet open = deepcharter$openBatch;
        if (open == null) {
            LongSet batch = new LongOpenHashSet();
            ClientLevel level = (ClientLevel) (Object) this;
            level.queueLightUpdate(() -> deepcharter$check(level, batch));
            deepcharter$openBatch = batch; // after the queueing, which closes the batch before it
            open = batch;
        }
        open.add(pos.asLong());
    }

    @Inject(method = "queueLightUpdate(Ljava/lang/Runnable;)V", at = @At("HEAD"))
    private void deepcharter$closeBatch(Runnable update, CallbackInfo ci) {
        deepcharter$openBatch = null;
    }

    @Unique
    private void deepcharter$check(ClientLevel level, LongSet batch) {
        // Closing a later batch instead only costs a block set after it one more entry, behind this one.
        deepcharter$openBatch = null;
        LevelLightEngine engine = level.getLightEngine();
        // The light polled ahead of this entry is only stored once the engine runs, and a run stores it after it
        // checks blocks (markNewInconsistencies follows the checks): run it first, or that light lands on the check.
        var _ = engine.runLightUpdates();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        batch.forEach(packed -> engine.checkBlock(pos.set(packed)));
    }
}
