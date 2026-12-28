package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import io.github.pkeppeler.deepcharter.test.support.WholeRock;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Study of #233, throwaway: times the three passes of the terrain step. */
@Mixin(value = NoiseBasedChunkGenerator.class, remap = false)
@SuppressWarnings("UnusedMethod")
public abstract class StageTerrainMixin {
    @WrapMethod(method = "doFill")
    private void deepcharter$fill(NoiseChunk noise, ChunkAccess chunk, Operation<Void> original) {
        StageClock.burn();
        StageClock.time(WholeRock.stage("terrain.fill", chunk), original, noise, chunk);
    }

    @WrapOperation(
            method = "doFill",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/densityfunction/DensitySampler$Bound;sampleVolume(Lnet/minecraft/world/level/levelgen/densityfunction/DensityVolume;)Lnet/minecraft/world/level/levelgen/densityfunction/ScopedDensityBuffer;"))
    private ScopedDensityBuffer deepcharter$density(
            DensitySampler.Bound bound, DensityVolume volume, Operation<ScopedDensityBuffer> original) {
        long from = StageClock.now();
        ScopedDensityBuffer buffer = original.call(bound, volume);
        StageClock.add("terrain.fill.density", from);
        return buffer;
    }

    @WrapMethod(method = "buildSurface")
    private void deepcharter$surface(
            ChunkAccess chunk,
            NoiseChunk noise,
            RandomState random,
            BiomeManager biomes,
            Set<Holder<Biome>> possible,
            MaterialRule rule,
            Operation<Void> original) {
        StageClock.time(
                WholeRock.stage("terrain.surface", chunk), original, chunk, noise, random, biomes, possible, rule);
    }

    @WrapMethod(method = "generateCarvers")
    private void deepcharter$carvers(
            ChunkAccess chunk,
            Blender blender,
            NoiseChunk noise,
            RandomState random,
            BiomeManager biomes,
            @Nullable WorldGenRegion region,
            MaterialRule rule,
            Operation<Void> original) {
        StageClock.time("terrain.carvers", original, chunk, blender, noise, random, biomes, region, rule);
    }
}
