package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Whether a structure site's chunk has been finished in this world, told without loading or generating it: a finished
 * chunk in memory is known, and for any other the saved chunk is read off the server thread, once. Server thread.
 */
final class SiteChunks {
    /**
     * The finished chunks in memory, loaded or not: one on its way out, or kept just past the loaded ground, is not on
     * disk yet. A chunk is here before {@code getChunkNow} can return it.
     */
    private static Set<GlobalPos> inMemory = new HashSet<>();

    /** One server's saved chunks, each answer pending until its read ends. */
    private static Map<GlobalPos, CompletableFuture<Optional<Boolean>>> answers = new HashMap<>();

    private SiteChunks() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            inMemory = new HashSet<>();
            answers = new HashMap<>();
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newlyGenerated) -> {
            GlobalPos key = key(level, chunk.getPos());
            inMemory.add(key);
            // What was read, or is still being read, may be from before the chunk was finished.
            answers.remove(key);
        });
        // Fired in the step that saves the chunk, and a read asked for after that step sees what it saved.
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> inMemory.remove(key(level, chunk.getPos())));
    }

    /** Whether {@code chunk} is finished; empty while its saved data is still being read. */
    static Optional<Boolean> isFinished(ServerLevel level, ChunkPos chunk) {
        GlobalPos key = key(level, chunk);
        if (inMemory.contains(key)) {
            return Optional.of(true);
        }
        CompletableFuture<Optional<Boolean>> answer = answers.get(key);
        if (answer == null) {
            answers.put(key, read(level, chunk));
            return Optional.empty();
        }
        return answer.getNow(Optional.empty());
    }

    /** Whether {@code chunk}'s saved data could not be read, so that {@link #isFinished} stays empty until the chunk loads. */
    static boolean isUnreadable(ServerLevel level, ChunkPos chunk) {
        CompletableFuture<Optional<Boolean>> answer = answers.get(key(level, chunk));
        return answer != null && answer.isDone() && answer.join().isEmpty();
    }

    /**
     * A read that fails answers empty, and the chunk is not read again until it has loaded, which drops the answer:
     * until then the site is not shown.
     */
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
