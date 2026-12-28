package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.LightThreadHold;
import java.util.concurrent.locks.ReentrantLock;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Gives each light engine a lock its runs take, for {@link LightThreadHold}. Uncontended unless a test holds it. */
@Mixin(ThreadedLevelLightEngine.class)
public abstract class LightThreadHoldMixin implements LightThreadHold {
    @Unique
    private final ReentrantLock deepcharter$running = new ReentrantLock();

    @Inject(method = "runUpdate", at = @At("HEAD"))
    private void deepcharter$enter(CallbackInfo ci) {
        deepcharter$running.lock();
    }

    @Inject(method = "runUpdate", at = @At("RETURN"))
    private void deepcharter$leave(CallbackInfo ci) {
        deepcharter$running.unlock();
    }

    @Override
    public void deepcharter$hold() {
        deepcharter$running.lock();
    }

    @Override
    public void deepcharter$release() {
        if (deepcharter$running.isHeldByCurrentThread()) {
            deepcharter$running.unlock();
        }
    }
}
