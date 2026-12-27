package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Study of #233, throwaway: times the steps that run in the calling thread. */
@Mixin(value = ChunkStatusTasks.class, remap = false)
@SuppressWarnings("UnusedMethod")
public abstract class StageStatusMixin {
    @WrapMethod(method = "generateStructureStarts")
    private static CompletableFuture<ChunkAccess> deepcharter$starts(
            WorldGenContext context,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> chunks,
            ChunkAccess chunk,
            Operation<CompletableFuture<ChunkAccess>> original) {
        return deepcharter$timed("structure_starts", context, step, chunks, chunk, original);
    }

    @WrapMethod(method = "generateStructureReferences")
    private static CompletableFuture<ChunkAccess> deepcharter$references(
            WorldGenContext context,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> chunks,
            ChunkAccess chunk,
            Operation<CompletableFuture<ChunkAccess>> original) {
        return deepcharter$timed("structure_references", context, step, chunks, chunk, original);
    }

    @WrapMethod(method = "generateFeatures")
    private static CompletableFuture<ChunkAccess> deepcharter$features(
            WorldGenContext context,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> chunks,
            ChunkAccess chunk,
            Operation<CompletableFuture<ChunkAccess>> original) {
        return deepcharter$timed("features", context, step, chunks, chunk, original);
    }

    @WrapMethod(method = "initializeLight")
    private static CompletableFuture<ChunkAccess> deepcharter$initLight(
            WorldGenContext context,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> chunks,
            ChunkAccess chunk,
            Operation<CompletableFuture<ChunkAccess>> original) {
        return deepcharter$timed("light.sources", context, step, chunks, chunk, original);
    }

    @WrapOperation(
            method = "*",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/Heightmap;primeHeightmaps(Lnet/minecraft/world/level/chunk/ChunkAccess;Ljava/util/Set;)V"))
    private static void deepcharter$heightmaps(
            ChunkAccess chunk, Set<Heightmap.Types> types, Operation<Void> original) {
        StageClock.time("heightmaps", original, chunk, types);
    }

    private static CompletableFuture<ChunkAccess> deepcharter$timed(
            String stage,
            WorldGenContext context,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> chunks,
            ChunkAccess chunk,
            Operation<CompletableFuture<ChunkAccess>> original) {
        long from = StageClock.now();
        CompletableFuture<ChunkAccess> done = original.call(context, step, chunks, chunk);
        StageClock.add(stage, from);
        return done;
    }
}
