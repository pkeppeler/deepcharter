package io.github.pkeppeler.deepcharter.test.mixin;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.TicketStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * For {@code SeamStreamingTest}: the tickets vanilla holds for a level, so a test reads them and not the mod's own
 * record of them. For {@code WreckLocatorTest}: makes the holders a new ticket asks for, with none of the chunk work
 * run.
 */
@Mixin(value = ServerChunkCache.class, remap = false)
public interface ServerChunkCacheAccess {
    @Accessor("ticketStorage")
    TicketStorage deepcharter$ticketStorage();

    @Invoker("runDistanceManagerUpdates")
    boolean deepcharter$runDistanceManagerUpdates();
}
