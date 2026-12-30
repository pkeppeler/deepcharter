package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.test.mixin.EntityLoadStatusAccess;
import io.github.pkeppeler.deepcharter.test.mixin.ServerLevelEntitiesAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** A chunk whose blocks are there and whose entities are not yet, as for some ticks after it loads (#2760). */
public final class UnreadEntities {
    private UnreadEntities() {}

    /** Runs {@code body}, within one tick, while {@code level} says that {@code chunk}'s entities are not loaded. */
    public static void during(ServerLevel level, ChunkPos chunk, Runnable body) {
        Long2ObjectMap<Object> statuses = ((EntityLoadStatusAccess)
                        ((ServerLevelEntitiesAccess) level).deepcharter$entityManager())
                .deepcharter$chunkLoadStatuses();
        Object status = statuses.remove(chunk.pack());
        try {
            body.run();
        } finally {
            statuses.put(chunk.pack(), status);
        }
    }
}
