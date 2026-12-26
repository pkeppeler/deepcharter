package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.SequenceProgress;
import java.util.List;
import net.minecraft.gametest.framework.GameTestEvent;
import net.minecraft.gametest.framework.GameTestSequence;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts the steps a sequence has run: the runner removes each from {@code events} as it passes. */
@Mixin(value = GameTestSequence.class, remap = false)
public abstract class GameTestSequenceMixin implements SequenceProgress {
    @Shadow
    @Final
    private List<GameTestEvent> events;

    @Unique
    private int deepcharter$ran;

    @Unique
    private boolean deepcharter$watches;

    @Inject(method = "tick(I)V", at = @At(value = "INVOKE", target = "Ljava/util/Iterator;remove()V"))
    private void deepcharter$countStep(int tick, CallbackInfo ci) {
        deepcharter$ran++;
    }

    @Override
    public int deepcharter$ran() {
        return deepcharter$ran;
    }

    @Override
    public int deepcharter$pending() {
        return events.size();
    }

    @Override
    public void deepcharter$watch() {
        deepcharter$watches = true;
    }

    @Override
    public boolean deepcharter$watches() {
        return deepcharter$watches;
    }
}
