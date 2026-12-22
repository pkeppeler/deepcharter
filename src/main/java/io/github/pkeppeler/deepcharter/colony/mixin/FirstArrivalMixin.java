package io.github.pkeppeler.deepcharter.colony.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.colony.ColonySpawns;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.config.PrepareSpawnTask;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A player who has never been on the server arrives where {@link ColonySpawns#firstArrival} says (ADR 0205). */
@Mixin(PrepareSpawnTask.class)
public abstract class FirstArrivalMixin {
    // lambda$start$3 is the supplier of the spawn position of a player with no saved one.
    @WrapOperation(
            method = "lambda$start$3",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/PlayerSpawnFinder;findSpawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)Ljava/util/concurrent/CompletableFuture;"))
    private static CompletableFuture<Vec3> deepcharter$arriveInTheColony(
            ServerLevel level, BlockPos worldSpawn, Operation<CompletableFuture<Vec3>> vanilla) {
        return ColonySpawns.firstArrival(level, worldSpawn)
                .map(CompletableFuture::completedFuture)
                .orElseGet(() -> vanilla.call(level, worldSpawn));
    }
}
