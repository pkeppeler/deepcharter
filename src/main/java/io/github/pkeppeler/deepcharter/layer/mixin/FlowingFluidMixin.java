package io.github.pkeppeler.deepcharter.layer.mixin;

import io.github.pkeppeler.deepcharter.layer.BreachWater;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps the Basin's water over its breach ({@link BreachWater}, ADR 0286). Every step a fluid takes, looks for or is fed
 * by asks this one method whether the two cells are joined, so a wall there is a wall to all of it. The row is asked
 * first, so anywhere else a fluid pays two comparisons.
 */
@Mixin(FlowingFluid.class)
abstract class FlowingFluidMixin {
    @Inject(method = "canPassThroughWall", at = @At("HEAD"), cancellable = true)
    private static void deepcharter$holdTheBreachWater(
            Direction direction,
            BlockGetter level,
            BlockPos from,
            BlockState fromState,
            BlockPos to,
            BlockState toState,
            CallbackInfoReturnable<Boolean> cir) {
        if (BreachWater.holdsBack(level, from, to)) {
            cir.setReturnValue(false);
        }
    }
}
