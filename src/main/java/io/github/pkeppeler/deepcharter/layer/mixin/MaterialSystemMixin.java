package io.github.pkeppeler.deepcharter.layer.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.pkeppeler.deepcharter.layer.gen.SpansRule;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.BlockColumn;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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

    @Inject(method = "buildSurface", at = @At("HEAD"))
    private void deepcharter$findIdleRows(
            CallbackInfo ci,
            @Local(argsOnly = true) MaterialRule rule,
            @Share("idle") LocalRef<SpansRule.@Nullable IdleRows> idle) {
        idle.set(SpansRule.idleRows(rule));
    }

    /** Both reads of a column: the walk's own, and its look down for the ground's lower side. */
    @WrapOperation(
            method = "buildSurface",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/chunk/BlockColumn;getBlock(I)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState deepcharter$passOverIdleRows(
            BlockColumn column,
            int y,
            Operation<BlockState> original,
            @Share("idle") LocalRef<SpansRule.@Nullable IdleRows> idle) {
        SpansRule.IdleRows rows = idle.get();
        return rows != null && rows.contains(y) ? Blocks.AIR.defaultBlockState() : original.call(column, y);
    }
}
