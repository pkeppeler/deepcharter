package io.github.pkeppeler.deepcharter.test.mixin;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fails a server GameTest that sets a block through its helper outside its own structure (#1889). The runner reuses
 * the same grid for every batch and clears only each test's structure and padding, so a block set past them stays
 * there and lands in whatever test the next batch builds on it. A case that needs more room asks for a larger
 * structure. Only the helper's {@code setBlock} is checked: a write straight to the level is also how a test stages
 * at a far site of the shared worlds, which {@code TestSites} guards instead.
 */
@Mixin(value = GameTestHelper.class, remap = false)
public abstract class GameTestHelperBoundsMixin {
    @Inject(
            method =
                    "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutside(BlockPos relative, BlockState state, CallbackInfo ci) {
        deepcharter$requireInside(relative, state);
    }

    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/Direction;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutsideFacing(
            BlockPos relative, BlockState state, Direction facing, CallbackInfo ci) {
        deepcharter$requireInside(relative, state);
    }

    @Unique
    private void deepcharter$requireInside(BlockPos relative, BlockState state) {
        GameTestHelper helper = (GameTestHelper) (Object) this;
        if (!helper.getBounds().contains(Vec3.atCenterOf(helper.absolutePos(relative)))) {
            throw failure(
                    helper,
                    "setBlock(%s, %s) is outside the test's structure %s: the runner never clears it, so it lands in a"
                            + " later batch's test; give the test a structure large enough",
                    relative,
                    state,
                    helper.getRelativeBounds());
        }
    }
}
