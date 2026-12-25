package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Whether a structure site's chunk has been finished in this world, told without loading or generating it: a loaded
 * chunk has, and for any other the saved chunk is read off the server thread, once. Server thread.
 */
final class SiteChunks {
    private static final CompletableFuture<Optional<Boolean>> FINISHED =
            CompletableFuture.completedFuture(Optional.of(true));

    /** One server's answers, each pending until the saved chunk is read. */
    private static Map<GlobalPos, CompletableFuture<Optional<Boolean>>> answers = new HashMap<>();

    private SiteChunks() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> answers = new HashMap<>());
        // A chunk asked about that loads later, or while its saved data is still being read. A chunk never asked about
        // is read from disk when it is.
        ServerChunkEvents.CHUNK_LOAD.register(
                (level, chunk, newlyGenerated) -> answers.replace(key(level, chunk.getPos()), FINISHED));
    }

    /** Whether {@code chunk} is finished; empty while its saved data is still being read. */
    static Optional<Boolean> isFinished(ServerLevel level, ChunkPos chunk) {
        GlobalPos key = key(level, chunk);
        if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null) {
            answers.put(key, FINISHED);
            return Optional.of(true);
        }
        CompletableFuture<Optional<Boolean>> answer = answers.get(key);
        if (answer == null) {
            answers.put(key, read(level, chunk));
            return Optional.empty();
        }
        return answer.getNow(Optional.empty());
    }

    /** A read that fails answers empty for good: the chunk is asked no more this run, and the site is not shown. */
    private static CompletableFuture<Optional<Boolean>> read(ServerLevel level, ChunkPos chunk) {
        return level.getChunkSource()
                .chunkMap
                .read(chunk)
                .thenApply(saved -> Optional.of(saved.map(SiteChunks::isFull).orElse(false)))
                .exceptionally(error -> {
                    DeepCharter.LOGGER.error("Could not read the saved chunk {}", chunk, error);
                    return Optional.empty();
                });
    }

    /** A saved chunk that never finished generating (a neighbour of generated ground) has no structures yet. */
    private static boolean isFull(CompoundTag saved) {
        return saved.getStringOr("Status", "").equals("minecraft:full");
    }

    private static GlobalPos key(ServerLevel level, ChunkPos chunk) {
        return GlobalPos.of(level.dimension(), chunk.getWorldPosition());
    }
}
