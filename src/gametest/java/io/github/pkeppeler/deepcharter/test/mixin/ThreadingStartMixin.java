package io.github.pkeppeler.deepcharter.test.mixin;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.impl.client.gametest.threading.ThreadingImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Closes a start-up race in fabric-client-gametest-api (#2323) that hung a client run before its first test.
 *
 * <p>{@code ThreadingImpl.runTestThread} starts the test thread and returns to the render thread at once, but the new
 * thread joins the phaser itself, when it first runs. If the render thread reaches {@code Minecraft.postRunTasks}
 * first, it passes the phaser alone, sees a test thread and waits for its semaphore; the test thread then joins and
 * waits in {@code enterPhase} for the render thread. Neither moves. Holding the render thread until the test thread has
 * joined removes the window. Test code only: this mixin is in the gametest mod.
 */
@Mixin(value = ThreadingImpl.class, remap = false)
public abstract class ThreadingStartMixin {
    /** The join takes microseconds, a loaded runner's scheduling included: past this the wait is a hang of its own. */
    @Unique
    private static final long JOIN_SECONDS = 60;

    @Inject(method = "runTestThread", at = @At("TAIL"))
    private static void deepcharter$waitForTheTestThreadToJoin(Runnable testRunner, CallbackInfo ci) {
        Thread started = ThreadingImpl.testThread;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(JOIN_SECONDS);
        // The render thread is one party, the test thread the second. A test thread that died must not hold the game.
        while (started != null && started.isAlive() && ThreadingImpl.PHASER.getRegisteredParties() < 2) {
            if (System.nanoTime() - deadline > 0) {
                throw new IllegalStateException("The test thread did not join the phaser in " + JOIN_SECONDS
                        + " s: render thread " + Thread.currentThread().getState() + " (in this wait), test thread "
                        + started.getState() + " at " + Arrays.toString(started.getStackTrace()));
            }
            Thread.onSpinWait();
        }
    }
}
