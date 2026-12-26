package io.github.pkeppeler.deepcharter.scanner;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * For work that is done once and never looked at again, near ground that may still be on its way (#2584): the work
 * waits, tick by tick, and the server does not. Work that comes round again asks {@link LoadedBlocks} and leaves it at
 * a no. Server thread only; what still waits when the server stops is dropped.
 */
public final class LateGround {
    private record Waiting(ServerLevel level, BlockPos min, BlockPos max, Runnable work) {
        boolean isDue() {
            return !LoadedBlocks.isOnItsWay(level, min, max);
        }
    }

    private static final List<Waiting> WAITING = new ArrayList<>();

    private LateGround() {}

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(LateGround::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(
                server -> WAITING.removeIf(waiting -> waiting.level().getServer() == server));
    }

    /**
     * Runs {@code work} now, or, while a chunk over the columns from {@code min} to {@code max} is on its way, at the
     * end of the first tick when none is. A chunk nobody has asked for is not waited for, so {@code work} still asks
     * {@link LoadedBlocks} before it reads.
     */
    public static void whenHere(ServerLevel level, BlockPos min, BlockPos max, Runnable work) {
        Waiting waiting = new Waiting(level, min.immutable(), max.immutable(), work);
        if (waiting.isDue()) {
            work.run();
        } else {
            WAITING.add(waiting);
        }
    }

    private static void tick(MinecraftServer server) {
        if (WAITING.isEmpty()) {
            return;
        }
        List<Waiting> due = WAITING.stream()
                .filter(waiting -> waiting.level().getServer() == server && waiting.isDue())
                .toList();
        // Out of the list first: the work may add to it.
        WAITING.removeAll(due);
        due.forEach(waiting -> waiting.work().run());
    }
}
