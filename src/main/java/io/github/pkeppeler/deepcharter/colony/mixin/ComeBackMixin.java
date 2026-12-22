package io.github.pkeppeler.deepcharter.colony.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.colony.ColonySpawns;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A player sent to the world spawn, as after a death with no bed, stands where {@link ColonySpawns#comeBack} says (ADR
 * 0205).
 */
@Mixin(ServerPlayer.class)
public abstract class ComeBackMixin {
    @WrapOperation(
            method = "adjustSpawnLocation",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/PlayerSpawnFinder;findSpawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Vec3> deepcharter$comeBackInTheColony(
            ServerLevel level, BlockPos worldSpawn, Operation<CompletableFuture<Vec3>> vanilla) {
        return ColonySpawns.comeBack(level, worldSpawn)
                .map(CompletableFuture::completedFuture)
                .orElseGet(() -> vanilla.call(level, worldSpawn));
    }
}
