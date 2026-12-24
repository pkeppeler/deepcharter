package io.github.pkeppeler.deepcharter.layer.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pkeppeler.deepcharter.layer.gen.SpansRule;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Ends the surface pass at the lowest row the material rule lays (#1406). Target: {@code MaterialSystem.buildSurface},
 * its one call to {@code ChunkAccess.getMinY()}, the row each column's walk ends at. Why the world stays the same:
 * ADR 0239.
 */
@Mixin(MaterialSystem.class)
public abstract class MaterialSystemMixin {
    @WrapOperation(
            method = "buildSurface",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkAccess;getMinY()I"))
    private int deepcharter$stopAtTheRulesFloor(
            ChunkAccess chunk, Operation<Integer> original, @Local(argsOnly = true) MaterialRule rule) {
        return SpansRule.floorOf(rule, original.call(chunk));
    }
}
