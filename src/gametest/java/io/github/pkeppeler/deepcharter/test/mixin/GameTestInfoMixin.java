package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.BlockingLoads;
import io.github.pkeppeler.deepcharter.test.support.ColumnCost;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.ItemSpawns;
import io.github.pkeppeler.deepcharter.test.support.LeftoverGuard;
import io.github.pkeppeler.deepcharter.test.support.PendingSequences;
import io.github.pkeppeler.deepcharter.test.support.PendingWork;
import io.github.pkeppeler.deepcharter.test.support.SlowTests;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TownBayGuard;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.Collection;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The runner retains finished infos, so clear what their callbacks capture; the ticker calls this for every done info. Also names the
 * tests that hold the server thread ({@link SlowTests}).
 */
@Mixin(value = GameTestInfo.class, remap = false)
public abstract class GameTestInfoMixin implements PendingWork, AbsoluteWrites.Hooked {
    @Shadow
    @Final
    private Collection<GameTestSequence> sequences;

    @Shadow
    @Final
    private Object2LongMap<Runnable> runAtTickTimeMap;

    @Unique
    private long deepcharter$tickStartNanos;

    @Unique
    private int deepcharter$afterTicks;

    @Unique
    private boolean deepcharter$ticking;

    @Unique
    private boolean deepcharter$heard;

    @Override
    public int deepcharter$afterTicks() {
        return deepcharter$afterTicks;
    }

    @Override
    public void deepcharter$countAfterTick() {
        deepcharter$afterTicks++;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void deepcharter$startTick(GameTestRunner runner, CallbackInfo ci) {
        deepcharter$tickStartNanos = System.nanoTime();
        deepcharter$ticking = true;
        AbsoluteWrites.enter((GameTestInfo) (Object) this);
        TownBayGuard.enter((GameTestInfo) (Object) this);
        LeftoverGuard.enter((GameTestInfo) (Object) this);
    }

    /**
     * Vanilla's {@code GameTestInfo.tick} calls {@code finish} for a failed test on its next tick and then still calls
     * {@code tickInternal}: a body that runs every tick ran again on what its own cleanup had discarded, and that
     * second failure was the one reported (#2610).
     */
    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/gametest/framework/GameTestInfo;tickInternal()V"))
    private void deepcharter$leaveFailedTestAlone(GameTestInfo info, Operation<Void> tickInternal) {
        if (!info.isDone()) {
            tickInternal.call(info);
        }
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void deepcharter$reportSlowTick(GameTestRunner runner, CallbackInfo ci) {
        deepcharter$ticking = false;
        AbsoluteWrites.exit();
        TownBayGuard.exit();
        LeftoverGuard.exit((GameTestInfo) (Object) this);
        SlowTests.tick((GameTestInfo) (Object) this, System.nanoTime() - deepcharter$tickStartNanos);
    }

    /**
     * Judges a test that has succeeded in this tick for blocks left changed outside its structure ({@link
     * AbsoluteWrites#afterTick}), then for a sequence left unfinished ({@link PendingSequences#judge}): after the
     * tick's test code, so its {@code finally} blocks, its cleanups and every sequence have run, and before the runner
     * reports the result, which then reports the failure.
     */
    @Inject(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/gametest/framework/GameTestInfo;tickInternal()V",
                            shift = At.Shift.AFTER))
    private void deepcharter$judgeSuccess(GameTestRunner runner, CallbackInfo ci) {
        AbsoluteWrites.afterTick((GameTestInfo) (Object) this);
        PendingSequences.judge((GameTestInfo) (Object) this);
        deepcharter$heard = ((GameTestInfo) (Object) this).isDone();
    }

    @Inject(method = "finish", at = @At("TAIL"))
    private void deepcharter$reportSlowTest(CallbackInfo ci) {
        SlowTests.finished((GameTestInfo) (Object) this);
    }

    @Inject(method = "finish", at = @At("TAIL"))
    private void deepcharter$releaseForcedChunks(CallbackInfo ci) {
        GameTestInfo info = (GameTestInfo) (Object) this;
        AABB bounds;
        try {
            bounds = info.getStructureBounds();
        } catch (IllegalStateException noTestBlock) {
            // The runner finishes a test whose block entity is missing; it never ran its body, so it holds no chunk. Do
            // not mask its failure.
            AbsoluteWrites.finish(info);
            return;
        }
        // The cleanups and the guard's put-back write blocks: they run while the test's chunks are still held.
        TestCleanups.run(bounds);
        AbsoluteWrites.finish(info);
        FarChunks.release(bounds);
        BlockingLoads.release(bounds);
        ItemSpawns.release(bounds);
        ColumnCost.release(bounds);
    }

    /**
     * A test that succeeds outside its own tick gets no sequence turn after it, and no {@link
     * #deepcharter$judgeSuccess}: it is judged as it finishes, before the server can report the run.
     */
    @Inject(method = "finish", at = @At("TAIL"))
    private void deepcharter$judgeOutsideTick(CallbackInfo ci) {
        if (!deepcharter$ticking) {
            PendingSequences.judge((GameTestInfo) (Object) this);
        }
    }

    @Override
    public Collection<GameTestSequence> deepcharter$sequences() {
        return sequences;
    }

    @Override
    public void deepcharter$dropPendingWork() {
        sequences.clear();
        runAtTickTimeMap.clear();
    }

    @Override
    public void deepcharter$reportUnheard(GameTestRunner runner) {
        GameTestInfo info = (GameTestInfo) (Object) this;
        if (deepcharter$heard || !info.isDone()) {
            return;
        }
        deepcharter$heard = true;
        info.getListeners().forEach(listener -> {
            if (info.hasFailed()) {
                listener.testFailed(info, runner);
            } else {
                listener.testPassed(info, runner);
            }
        });
    }
}
