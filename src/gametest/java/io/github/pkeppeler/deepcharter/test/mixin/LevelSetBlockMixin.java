package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hands every block write to {@link AbsoluteWrites} before it lands, so a test that leaves a block changed outside its
 * structure fails (#1970). In 26.3 every other {@code setBlock} overload of {@code Level}, {@code setBlockAndUpdate},
 * {@code removeBlock} and {@code destroyBlock} call this one; a {@code ServerLevel} does not override it.
 */
@Mixin(value = Level.class, remap = false)
public abstract class LevelSetBlockMixin {
    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"))
    private void deepcharter$recordWrite(
            BlockPos pos, BlockState state, int flags, int updateLimit, CallbackInfoReturnable<Boolean> result) {
        AbsoluteWrites.beforeWrite((Level) (Object) this, pos, state);
    }
}
