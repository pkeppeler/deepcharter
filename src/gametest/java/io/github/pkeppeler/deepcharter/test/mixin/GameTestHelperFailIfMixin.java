package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.SequenceProgress;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Vanilla's {@code failIf} makes a sequence that fails the test if its criterion ever passes, so a test that succeeds
 * leaves it unfinished, as meant.
 */
@Mixin(value = GameTestHelper.class, remap = false)
public abstract class GameTestHelperFailIfMixin {
    @Redirect(
            method = "failIf",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/gametest/framework/GameTestInfo;createSequence()Lnet/minecraft/gametest/framework/GameTestSequence;"))
    private GameTestSequence deepcharter$watch(GameTestInfo info) {
        GameTestSequence sequence = info.createSequence();
        ((SequenceProgress) sequence).deepcharter$watch();
        return sequence;
    }
}
