package io.github.pkeppeler.deepcharter.layer;

import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** What {@link SiteChunks} says of a chunk, for a test. */
public final class TestSiteChunks {
    private TestSiteChunks() {}

    public static Optional<Boolean> isFinished(ServerLevel level, ChunkPos chunk) {
        return SiteChunks.isFinished(level, chunk);
    }
}
