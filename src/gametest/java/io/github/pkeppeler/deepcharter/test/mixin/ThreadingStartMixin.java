package io.github.pkeppeler.deepcharter.test.mixin;

import net.fabricmc.fabric.impl.client.gametest.threading.ThreadingImpl;
import org.spongepowered.asm.mixin.Mixin;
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
    @Inject(method = "runTestThread", at = @At("TAIL"))
    private static void deepcharter$waitForTheTestThreadToJoin(Runnable testRunner, CallbackInfo ci) {
        Thread started = ThreadingImpl.testThread;
        // The render thread is one party; the test thread is the second. A thread that died before joining must not
        // hold the game.
        while (started != null && started.isAlive() && ThreadingImpl.PHASER.getRegisteredParties() < 2) {
            Thread.onSpinWait();
        }
    }
}
