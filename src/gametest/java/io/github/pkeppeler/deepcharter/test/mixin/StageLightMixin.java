package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;

/** Study of #233, throwaway: times the light engine's batches. */
@Mixin(value = ThreadedLevelLightEngine.class, remap = false)
@SuppressWarnings("UnusedMethod")
public abstract class StageLightMixin {
    @WrapMethod(method = "runUpdate")
    private void deepcharter$update(Operation<Void> original) {
        StageClock.time("light.engine", original);
    }
}
