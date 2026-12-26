package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.test.mixin.ChunkMapAccess;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/**
 * A chunk that has been asked for and is not there yet, as the ground ahead of a player is (#2584). The state is set,
 * not waited for: a chunk becomes full only in work the server thread does between ticks, so it cannot arrive while
 * the caller's step runs.
 */
public final class LateChunk {
    private static final List<Runnable> AT_TICK_START = new ArrayList<>();

    static {
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            List<Runnable> due = List.copyOf(AT_TICK_START);
            AT_TICK_START.clear();
            due.forEach(Runnable::run);
        });
    }

    private LateChunk() {}

    /**
     * As {@link #ask}, at the start of the next server tick, so the chunk is still on its way when the levels tick in
     * it. The chunk must be {@link #isGone}.
     */
    public static void askAtTickStart(GameTestHelper helper, ServerLevel level, int chunkX, int chunkZ) {
        if (!isGone(level, chunkX, chunkZ)) {
            throw failure(helper, "chunk %d, %d is still in memory, so it would not come late", chunkX, chunkZ);
        }
        AT_TICK_START.add(TestSites.attributed(() -> ask(helper, level, chunkX, chunkZ)));
    }

    /**
     * Asks for a chunk alone, and returns whether it is there: {@link FarChunks#force} would bring the chunks beside it
     * too. The ticket lapses, so call it each tick until the chunk is there and use it in that tick.
     */
    public static boolean loadAlone(ServerLevel level, int chunkX, int chunkZ) {
        ServerChunkCache cache = level.getChunkSource();
        var _ = cache.addTicketAndLoadWithRadius(TicketType.SPAWN_SEARCH, new ChunkPos(chunkX, chunkZ), 0);
        return cache.getChunkNow(chunkX, chunkZ) != null;
    }

    /**
     * Asks for the chunk, holds it until {@code helper}'s test finishes, and returns with it still on its way. Fails
     * the test if the chunk is there already. Claim its columns in {@code TestSiteTable}.
     */
    public static void ask(GameTestHelper helper, ServerLevel level, int chunkX, int chunkZ) {
        ServerChunkCache cache = level.getChunkSource();
        FarChunks.force(helper, level, chunkX, chunkZ);
        // Unlike a bare ticket, this one makes the chunk's holder at once, which is all hasChunk looks at.
        var _ = cache.addTicketAndLoadWithRadius(TicketType.SPAWN_SEARCH, new ChunkPos(chunkX, chunkZ), 0);
        if (!cache.hasChunk(chunkX, chunkZ) || cache.getChunkNow(chunkX, chunkZ) != null) {
            throw failure(
                    helper,
                    "chunk %d, %d should be asked for and not there yet, it is %s",
                    chunkX,
                    chunkZ,
                    cache.hasChunk(chunkX, chunkZ) ? "there" : "not asked for");
        }
    }

    /**
     * Whether the server has let the chunk go from memory. One that is only unloaded is still held there until it is
     * saved, and is there again at once when it is asked for.
     */
    public static boolean isGone(ServerLevel level, int chunkX, int chunkZ) {
        ChunkMap map = level.getChunkSource().chunkMap;
        long chunk = ChunkPos.pack(chunkX, chunkZ);
        return map.getUpdatingChunkIfPresent(chunk) == null
                && ((ChunkMapAccess) map).deepcharter$visibleHolder(chunk) == null
                && !((ChunkMapAccess) map).deepcharter$pendingUnloads().containsKey(chunk);
    }
}
