package io.github.pkeppeler.deepcharter.colony.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The time the server's next tick was due, which a dedicated server's watchdog measures from. {@code
 * ColonyBuilder.stillBuilding} moves it on.
 */
@Mixin(MinecraftServer.class)
public interface TickClockAccessor {
    @Accessor("nextTickTimeNanos")
    void deepcharter$setNextTickTimeNanos(long nanos);
}
