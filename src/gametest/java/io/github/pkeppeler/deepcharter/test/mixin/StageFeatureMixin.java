package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.placement.FeaturePlacer;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Study of #233, throwaway: times each placed feature by name. */
@Mixin(value = FeaturePlacer.class, remap = false)
@SuppressWarnings("UnusedMethod")
public abstract class StageFeatureMixin {
    @Unique
    private static final Map<PlacedFeature, String> NAMES = new ConcurrentHashMap<>();

    @Shadow
    @Final
    private WorldGenLevel level;

    @WrapMethod(method = "placeWithBiomeCheck")
    private boolean deepcharter$feature(
            PlacedFeature feature, RandomSource random, BlockPos origin, Operation<Boolean> original) {
        long from = StageClock.now();
        boolean placed = original.call(feature, random, origin);
        StageClock.add(
                NAMES.computeIfAbsent(
                        feature,
                        key -> "features."
                                + level.registryAccess()
                                        .lookupOrThrow(Registries.PLACED_FEATURE)
                                        .getKey(key)),
                from);
        return placed;
    }
}
