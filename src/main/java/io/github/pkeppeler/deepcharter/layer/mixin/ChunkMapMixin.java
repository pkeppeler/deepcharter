package io.github.pkeppeler.deepcharter.layer.mixin;

import io.github.pkeppeler.deepcharter.layer.SeamSender;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips the send of a chunk a seam crossing's rider holds already (#1185, ADR 0089). Targets, each at its head:
 * {@code ChunkMap.markChunkPendingToSend(ServerPlayer, ChunkPos)}, which vanilla calls for each chunk of the new view
 * when the player joins the level; {@code ChunkMap.markChunkPendingToSend(ServerPlayer, LevelChunk)}, which it also
 * calls for a chunk of the view that comes to tick later (#1694); and {@code ChunkMap.dropChunk(ServerPlayer,
 * ChunkPos)}, where the client forgets a chunk it held.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {
    @Shadow
    @Final
    private ServerLevel level;

    @Inject(
            method =
                    "markChunkPendingToSend(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/ChunkPos;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void deepcharter$skipPreSent(ServerPlayer player, ChunkPos pos, CallbackInfo ci) {
        if (SeamSender.takePreSent(player, level, pos)) {
            ci.cancel();
        }
    }

    @Inject(
            method =
                    "markChunkPendingToSend(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/chunk/LevelChunk;)V",
            at = @At("HEAD"),
            cancellable = true)
    private static void deepcharter$skipHeld(ServerPlayer player, LevelChunk chunk, CallbackInfo ci) {
        if (SeamSender.takeHeldWhenReady(player, chunk)) {
            ci.cancel();
        }
    }

    @Inject(method = "dropChunk", at = @At("HEAD"))
    private static void deepcharter$forgetHeld(ServerPlayer player, ChunkPos pos, CallbackInfo ci) {
        SeamSender.dropped(player, pos);
    }
}
