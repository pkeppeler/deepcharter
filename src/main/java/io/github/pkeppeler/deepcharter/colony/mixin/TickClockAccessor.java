package io.github.pkeppeler.deepcharter.colony.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The time the server's next tick was due, which a dedicated server's watchdog measures from. The colony's build runs
 * on the server thread after the watchdog is armed (#2200), so it moves this on as each chunk arrives.
 */
@Mixin(MinecraftServer.class)
public interface TickClockAccessor {
    @Accessor("nextTickTimeNanos")
    void deepcharter$setNextTickTimeNanos(long nanos);
}
