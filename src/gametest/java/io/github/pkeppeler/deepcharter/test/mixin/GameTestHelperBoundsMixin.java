package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.HelperBounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Checks each of the helper's {@code setBlock}s against the test's structure with {@link HelperBounds} (#1889). The
 * two state-taking overloads are the ones every other {@code setBlock} overload calls.
 */
@Mixin(value = GameTestHelper.class, remap = false)
public abstract class GameTestHelperBoundsMixin {
    @Shadow
    @Final
    private GameTestInfo testInfo;

    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutside(BlockPos relative, BlockState state, CallbackInfo ci) {
        HelperBounds.requireInside((GameTestHelper) (Object) this, testInfo.id().getPath(), relative, state);
    }

    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/Direction;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutsideFacing(
            BlockPos relative, BlockState state, Direction facing, CallbackInfo ci) {
        HelperBounds.requireInside((GameTestHelper) (Object) this, testInfo.id().getPath(), relative, state);
    }
}
