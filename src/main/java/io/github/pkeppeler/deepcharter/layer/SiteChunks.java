package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
    /** One server's answers. A read that ends after the server stopped writes into the old one. */
    private static final class Answers {
        final Map<GlobalPos, Boolean> finished = new HashMap<>();
        final Set<GlobalPos> reading = new HashSet<>();
    }

    private static Answers answers = new Answers();

    private SiteChunks() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> answers = new Answers());
        // A chunk asked about that loads later, or while its saved data is still being read. A chunk never asked about
        // is read from disk when it is.
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newlyGenerated) -> {
            GlobalPos key = key(level, chunk.getPos());
            if (answers.reading.contains(key)) {
                answers.finished.put(key, true);
            }
        });
    }

    /** Whether {@code chunk} is finished; empty while its saved data is still being read. */
    static Optional<Boolean> isFinished(ServerLevel level, ChunkPos chunk) {
        Answers now = answers;
        GlobalPos key = key(level, chunk);
        if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null) {
            now.finished.put(key, true);
            return Optional.of(true);
        }
        Boolean known = now.finished.get(key);
        if (known != null) {
            return Optional.of(known);
        }
        if (now.reading.add(key)) {
            var _ = level.getChunkSource()
                    .chunkMap
                    .read(chunk)
                    .whenCompleteAsync(
                            (saved, error) -> {
                                if (error != null) {
                                    // Left unread: it is asked no more this run, and the site is not shown.
                                    DeepCharter.LOGGER.error("Could not read the saved chunk {}", chunk, error);
                                    return;
                                }
                                now.finished.merge(
                                        key,
                                        saved.map(SiteChunks::isFull).orElse(false),
                                        (drawn, read) -> drawn || read);
                            },
                            level.getServer());
        }
        return Optional.empty();
    }

    /** A saved chunk that never finished generating (a neighbour of generated ground) has no structures yet. */
    private static boolean isFull(CompoundTag saved) {
        return saved.getStringOr("Status", "").equals("minecraft:full");
    }

    private static GlobalPos key(ServerLevel level, ChunkPos chunk) {
        return GlobalPos.of(level.dimension(), chunk.getWorldPosition());
    }
}
