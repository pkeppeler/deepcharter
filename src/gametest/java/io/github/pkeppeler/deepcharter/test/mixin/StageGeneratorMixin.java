package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;

/** Study of #233, throwaway: times the biome step. */
@Mixin(value = ChunkGenerator.class, remap = false)
@SuppressWarnings("UnusedMethod")
public abstract class StageGeneratorMixin {
    @WrapMethod(method = "doCreateBiomes")
    private void deepcharter$biomes(Blender blender, RandomState random, ChunkAccess chunk, Operation<Void> original) {
        StageClock.time("biomes", original, blender, random, chunk);
    }
}
