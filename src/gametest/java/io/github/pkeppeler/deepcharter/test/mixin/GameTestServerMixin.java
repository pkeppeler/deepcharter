package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.test.support.ProgressLines;
import net.minecraft.gametest.framework.GameTestServer;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Logs the periodic progress bar only when {@link ProgressLines} says so; the last one of the run is always logged. */
@Mixin(value = GameTestServer.class, remap = false)
public abstract class GameTestServerMixin {
    @Unique
    private final ProgressLines deepcharter$progress = new ProgressLines();

    @WrapOperation(
            method = "tickServer",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lorg/slf4j/Logger;info(Ljava/lang/String;Ljava/lang/Object;)V",
                            ordinal = 0))
    private void deepcharter$skipRepeatedProgress(Logger logger, String format, Object bar, Operation<Void> info) {
        if (deepcharter$progress.due(String.valueOf(bar), System.nanoTime())) {
            info.call(logger, format, bar);
        }
    }
}
