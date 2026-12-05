package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.HelperBounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Checks each helper method that writes a block against the test's structure with {@link HelperBounds} (#1889). In
 * 26.3 every other {@code setBlock} overload and {@code pulseRedstone} call the two state-taking {@code setBlock}s;
 * {@code placeAt} and {@code placeBlock} place through the item instead, so they are checked on their own, at the cell
 * they click. {@code tools/tests/test_helper_bounds_shape.py} keeps these four targets here.
 */
@Mixin(value = GameTestHelper.class, remap = false)
public abstract class GameTestHelperBoundsMixin {
    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutside(BlockPos relative, BlockState state, CallbackInfo ci) {
        HelperBounds.requireInside((GameTestHelper) (Object) this, relative, state);
    }

    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/Direction;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutsideFacing(
            BlockPos relative, BlockState state, Direction facing, CallbackInfo ci) {
        HelperBounds.requireInside((GameTestHelper) (Object) this, relative, state);
    }

    /** {@code placeAt} clicks the cell beside {@code relative} on {@code face}, where a block item places. */
    @Inject(
            method = "placeAt(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutsidePlaceAt(
            Player player, ItemStack stack, BlockPos relative, Direction face, CallbackInfo ci) {
        HelperBounds.requireInside((GameTestHelper) (Object) this, relative.relative(face), stack);
    }

    @Inject(
            method = "placeBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;"
                    + "Lnet/minecraft/core/Direction;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutsidePlaceBlock(
            BlockPos relative, Block block, Direction facing, CallbackInfo ci) {
        HelperBounds.requireInside((GameTestHelper) (Object) this, relative, block);
    }
}
