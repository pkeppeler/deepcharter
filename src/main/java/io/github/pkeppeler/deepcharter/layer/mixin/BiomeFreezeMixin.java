package io.github.pkeppeler.deepcharter.layer.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Open water in the campaign world does not freeze (#2481, ADR 0266). Vanilla cools a biome by its height over the
 * level's sea level, and the campaign's sea level is its {@code min_y} (ADR 0029), far below the surface.
 * Target: the {@code getSeaLevel()} call in {@code Biome.shouldFreeze(LevelReader, BlockPos, boolean)}, which no
 * Fabric event reaches.
 */
@Mixin(Biome.class)
public abstract class BiomeFreezeMixin {
    @ModifyExpressionValue(
            method = "shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/LevelReader;getSeaLevel()I"))
    private int deepcharter$coolFromTheGround(int seaLevel, @Local(argsOnly = true) LevelReader reader) {
        // A ServerLevel and, at generation, a WorldGenRegion. No client code calls shouldFreeze.
        return reader instanceof ServerLevelAccessor accessor && LayerChain.isCampaign(accessor.getLevel())
                ? LayerTuning.DEFAULT.seaLevel()
                : seaLevel;
    }
}
