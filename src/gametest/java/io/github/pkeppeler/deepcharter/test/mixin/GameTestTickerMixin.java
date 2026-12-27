package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.EntityTickingGate;
import io.github.pkeppeler.deepcharter.test.support.PendingWork;
import java.util.Collection;
import java.util.Objects;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.gametest.framework.GameTestTicker;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Releases a done test's pending work however it finished ({@code GameTestInfo.tick} returns early for a test finished
 * outside it), reports a test that finished outside its own tick, and scans the running tests with
 * {@code EntityTickingGate}. Gives {@code AbsoluteWrites} the running tests.
 */
@Mixin(value = GameTestTicker.class, remap = false)
public abstract class GameTestTickerMixin implements AbsoluteWrites.Running {
    @Shadow
    @Final
    private Collection<GameTestInfo> testInfos;

    @Shadow
    @Nullable
    private GameTestRunner runner;

    @Override
    public Collection<GameTestInfo> deepcharter$running() {
        return testInfos;
    }

    /** A batch started twice runs each of its tests twice at once and can still end green: stop the run (#2623). */
    @Inject(method = "add", at = @At("HEAD"))
    private void deepcharter$refuseASecondStart(GameTestInfo info, CallbackInfo ci) {
        if (testInfos.contains(info)) {
            throw new IllegalStateException(info.id() + " is already running: its batch was started twice");
        }
    }

    // After every info has ticked, so nothing clears a collection the info is iterating. The ticker drops done
    // infos next.
    @Inject(
            method = "tick",
            at = @At(value = "INVOKE", target = "Ljava/util/Collection;removeIf(Ljava/util/function/Predicate;)Z"))
    private void deepcharter$dropDonePendingWork(CallbackInfo ci) {
        for (GameTestInfo info : testInfos) {
            if (info.isDone()) {
                ((PendingWork) info).deepcharter$dropPendingWork();
            }
        }
        EntityTickingGate.scan(testInfos);
    }

    /**
     * Vanilla tells a test's listeners that it is done only in the test's own tick, and the runner starts the next
     * batch only from such a call. When the last test of a batch to finish did so outside its tick, no batch followed
     * and the run never ended (#2623).
     */
    @Inject(
            method = "tick",
            at = @At(value = "INVOKE", target = "Ljava/util/Collection;removeIf(Ljava/util/function/Predicate;)Z"))
    private void deepcharter$reportFinishedOutsideTick(CallbackInfo ci) {
        GameTestRunner running = Objects.requireNonNull(runner, "<tick returns early without one>");
        // A report can start the next batch, whose tests join the list. It is copied on write: this loop misses them.
        for (GameTestInfo info : testInfos) {
            ((PendingWork) info).deepcharter$reportUnheard(running);
        }
    }
}
