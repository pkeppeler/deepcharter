package io.github.pkeppeler.deepcharter.test.support;

import net.minecraft.gametest.framework.GameTestHelper;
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
    private LateChunk() {}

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
            throw helper.assertionException(
                    "chunk %d, %d should be asked for and not there yet, it is %s",
                    chunkX, chunkZ, cache.hasChunk(chunkX, chunkZ) ? "there" : "not asked for");
        }
    }
}
