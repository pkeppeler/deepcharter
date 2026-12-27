package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The listener {@code GameTestRunner.runBatch} gives a batch starts the next one on every report it hears once the
 * whole batch is done. Two tests can be done before the first is reported, when one finished outside its tick
 * ({@code GameTestTickerMixin}), and the next batch then started twice (#2623). A batch ends once.
 */
@Mixin(targets = "net.minecraft.gametest.framework.GameTestRunner$1", remap = false)
public abstract class GameTestBatchEndMixin {
    @Unique
    private boolean deepcharter$ended;

    @ModifyExpressionValue(
            method = "testCompleted",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/gametest/framework/MultipleTestTracker;isDone()Z"))
    private boolean deepcharter$endOnce(boolean done) {
        boolean ends = done && !deepcharter$ended;
        deepcharter$ended |= done;
        return ends;
    }
}
