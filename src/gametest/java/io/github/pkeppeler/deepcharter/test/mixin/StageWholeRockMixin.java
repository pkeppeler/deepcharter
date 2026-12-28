package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import io.github.pkeppeler.deepcharter.test.support.WholeRock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Study of #233, throwaway: writes sections of the default block whole ({@link WholeRock}), and no block of them after. */
@Mixin(value = NoiseBasedChunkGenerator.class, remap = false, priority = 900)
@SuppressWarnings("UnusedMethod")
public abstract class StageWholeRockMixin {
    @WrapOperation(
            method = "doFill",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/densityfunction/DensitySampler$Bound;sampleVolume(Lnet/minecraft/world/level/levelgen/densityfunction/DensityVolume;)Lnet/minecraft/world/level/levelgen/densityfunction/ScopedDensityBuffer;"))
    private ScopedDensityBuffer deepcharter$wholeRock(
            DensitySampler.Bound bound,
            DensityVolume volume,
            Operation<ScopedDensityBuffer> original,
            @Local(argsOnly = true) ChunkAccess chunk,
            @Share("whole") LocalRef<boolean @Nullable []> whole) {
        ScopedDensityBuffer buffer = original.call(bound, volume);
        if (WholeRock.ON) {
            whole.set(WholeRock.write(
                    ((NoiseBasedChunkGenerator) (Object) this).generatorSettings(), chunk, volume, buffer));
        }
        return buffer;
    }

    @WrapOperation(
            method = "doFill",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/Aquifer;computeSubstance(IIID)Lnet/minecraft/world/level/block/state/BlockState;"))
    private @Nullable BlockState deepcharter$skip(
            Aquifer aquifer,
            int x,
            int y,
            int z,
            double density,
            Operation<@Nullable BlockState> original,
            @Local(argsOnly = true) ChunkAccess chunk,
            @Share("whole") LocalRef<boolean @Nullable []> whole) {
        boolean[] sections = whole.get();
        if (sections != null && sections[chunk.getSectionIndex(y)]) {
            if (density <= 0) {
                StageClock.count("rock.wrong", 1);
            }
            return Blocks.AIR.defaultBlockState();
        }
        return original.call(aquifer, x, y, z, density);
    }
}
