package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.colony.ColonyBuilder;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import java.util.Optional;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Builds a client GameTest's worlds without the Haul Road and the crashed lander, for the time they take, unless
 * {@link HaulRoadPins} asks for them. Test code only: this mixin is in the gametest mod and never ships.
 */
@Mixin(ColonyBuilder.class)
public abstract class ColonyRoadSkipMixin {
    @Inject(
            method = {"haulRoadPlan", "crashSitePlan"},
            at = @At("HEAD"),
            cancellable = true)
    private static void deepcharter$leaveTheRoadAndTheLanderOut(CallbackInfoReturnable<Optional<?>> cir) {
        if (System.getProperty("fabric.client.gametest") != null && !HaulRoadPins.built) {
            cir.setReturnValue(Optional.empty());
        }
    }
}
